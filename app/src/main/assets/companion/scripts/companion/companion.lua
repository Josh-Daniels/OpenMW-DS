local types = require('openmw.types')
local self = require('openmw.self')
-- openmw.ui is no longer required: its only use was ui.setConsoleMode("Companion") in onActive,
-- removed because it hijacked the real console for the whole session (see the note there). Kept as
-- a comment rather than silently dropped so the absence reads as deliberate.
local core = require('openmw.core')
local ambient = require('openmw.ambient')
local camera = require('openmw.camera')
local nearby = require('openmw.nearby')
local util = require('openmw.util')
local interfaces = require('openmw.interfaces')
-- openmw.debug is a PLAYER-context package (luabindings.cpp initPlayerPackages), which this
-- script is, so the require succeeds — but it is only used by the Developer Tools actions, so
-- guard it rather than letting a future context change break the whole script at load time.
local debugApi = nil
pcall(function() debugApi = require('openmw.debug') end)

local statsTimer = 0
local slowTimer = 0
local journalTimer = 0
local STATS_INTERVAL = 0.1
local SLOW_INTERVAL = 0.2
local JOURNAL_INTERVAL = 5.0

-- Engine equipment-slot number -> companion slot label.
--
-- These are MWWorld::InventoryStore::Slot_* (inventorystore.hpp:33-51) — NOT an arbitrary
-- list. types.Actor.getEquipment() returns a table keyed by these numbers and setEquipment()
-- consumes the same numbering, so they must match the engine exactly. Max valid slot is 18:
-- setEquipment's loop (mwlua/types/actor.cpp) iterates 0..Slots-1, so any higher key is
-- silently dropped. (Entries [19]/[20] used to exist here and could never match anything.)
--
-- Slots 16/17 are really CarriedRight/CarriedLeft; kept labelled "weapon"/"shield" because
-- that is what they hold in practice and the HUD reads state.equipment["weapon"].
--
-- Keep in sync with slotForItem below — both describe the same engine slots, and a fix to
-- one alone desyncs COMPANION_EQUIPMENT's labels from what is actually equipped.
local SLOT_NAMES = {
    [0] = "helmet", [1] = "cuirass", [2] = "greaves", [3] = "left_pauldron",
    [4] = "right_pauldron", [5] = "left_gauntlet", [6] = "right_gauntlet", [7] = "boots",
    [8] = "shirt", [9] = "pants", [10] = "skirt", [11] = "robe",
    [12] = "left_ring", [13] = "right_ring", [14] = "amulet", [15] = "belt",
    [16] = "weapon", [17] = "shield", [18] = "ammo"
}

-- Ring-slot recency. Rings are the only item with TWO valid slots (12 = LeftRing,
-- 13 = RightRing), so when both are full something has to decide which one a newly equipped
-- ring evicts. We replace the LEAST recently equipped, which needs recency the engine does not
-- track for us.
--
-- lastRingSlot = the slot filled most recently; the other slot is therefore the older one.
-- nil means "unknown" (e.g. both rings were already on when the script loaded).
-- ringOccupants is the last-seen occupant per ring slot, used to notice a change — updated
-- from exportEquipment on the slow tick so rings equipped through the VANILLA menu update
-- recency too, not just ones equipped from the companion.
local lastRingSlot = nil
local ringOccupants = { [12] = nil, [13] = nil }

local function noteRingEquipped(slot)
    if slot == 12 or slot == 13 then lastRingSlot = slot end
end

local function jsonEscape(s)
    s = string.gsub(s, '\\', '\\\\')
    s = string.gsub(s, '"', '\\"')
    s = string.gsub(s, '\n', '\\n')
    s = string.gsub(s, '\r', '\\r')
    s = string.gsub(s, '\t', '\\t')
    -- strip remaining ASCII control characters (0x00-0x1F except already handled)
    s = string.gsub(s, '%c', '')
    return s
end

local function isCastable(spellId)
    local rec = core.magic.spells.records[spellId]
    if not rec then return false end
    local ST = core.magic.SPELL_TYPE
    return rec.type == ST.Spell or rec.type == ST.Power
end

local function itemName(item)
    local ok, rec = pcall(function() return item.type.record(item) end)
    local nm = (ok and rec and rec.name) or nil
    if nm and nm ~= "" then return nm end
    return item.recordId
end

-- Returns the enchantment record id on an item (rings/amulets/clothing/weapons/
-- books), or nil if the item is not enchanted. Wrapped in pcall because the
-- .enchant field only exists on enchantable record types.
local function itemEnchantId(item)
    local ok, enchId = pcall(function()
        local rec = item.type.record(item)
        return rec and rec.enchant
    end)
    if ok and enchId and enchId ~= "" then return enchId end
    return nil
end

-- ===== Exporters (outbounD) =====

-- All companion output goes straight to Kotlin (GameStateRepository) via the native
-- core.companionPush binding (androidmain.cpp companionPushLine → the onCompanionLine JNI
-- method), NOT through print()/Log(). This is the whole point of the disk-logging change:
-- companion lines never get written to openmw.log (print() → Log(Info) → the engine's file
-- sink used to write + flush every line to disk). Kotlin receives each line identically to
-- the old path, one line per call, so streamed exports (START/ITEM/END) are unchanged.
-- Single choke point so a future fallback/heartbeat decision (Phase 3) only touches here.
local function emit(line)
    core.companionPush(line)
end

-- ===== Save identity (COMPANION_SAVE_ID) =====
--
-- A token minted per PLAYTHROUGH and stored INSIDE the save file, giving the companion true
-- per-save identity for the first time.
--
-- Everything save-scoped on the companion side has until now been keyed by CHARACTER NAME
-- (FavouritesRepository, QuestPrefsRepository), because the character name was the only identity
-- the companion had — so two saves of the same character share one bucket. That is merely untidy
-- for a favourites slot, but it would be plainly WRONG for manual journal entries: entries from
-- one playthrough would surface, dated to days that never happened, inside a parallel save of the
-- same character.
--
-- MECHANISM: onSave/onLoad are engine handlers (components/lua/scriptscontainer.cpp — the returned
-- table is serialized into the .omwsave and handed straight back on load), so the token travels
-- with the save FILE. That also means it survives an app uninstall for the same reason the saves
-- themselves do: they live under /storage/emulated/0/OpenMW-DS/, not in app-private storage.
--
-- KNOWN AND ACCEPTED: a save branched from another (save-as, or a copied file) inherits the token,
-- so two branches of one playthrough share a bucket. That is usually the desired reading of "the
-- same playthrough", and is strictly better than keying on character name in either case.
--
-- KNOWN AND ONE-TIME: for a save created BEFORE this feature existed, onLoad is NOT called (the
-- script did not exist when that game was saved — see the engine_handlers docs) and onInit runs
-- instead, minting a fresh token. That token only becomes durable at the next save, so notes
-- written in that first session before saving end up under a bucket the following load will not
-- reuse. One-time cost per pre-existing save, and nothing is destroyed — those entries remain in
-- the JSON, just unreferenced.
local saveId = nil

-- math.random is seeded ONCE by the engine at startup from std::time(nullptr), after which
-- randomseed is deliberately stubbed out (components/lua/luastate.cpp) — so it is usable here but
-- must never be re-seeded. os.time() is pinned in as well: the sandbox exposes only os.date /
-- os.difftime / os.time, and the wall-clock prefix means two characters created in the same
-- session cannot collide even if the RNG stream were to repeat.
local function mintSaveId()
    local parts = {}
    for _ = 1, 4 do parts[#parts + 1] = string.format('%04x', math.random(0, 0xffff)) end
    -- Guarded: a missing `os` would raise "attempt to index global 'os'" and take the whole script
    -- down at load time. Four random chunks are unique enough on their own if it ever comes to it.
    local stamp = 0
    pcall(function() stamp = os.time() end)
    return string.format('%x-%s', stamp, table.concat(parts))
end

-- Emitted from onActive, which fires both at game start and on the freshly recreated player script
-- after every load — so Kotlin always learns the live save's token without polling for it.
local function emitSaveId()
    if saveId then emit('COMPANION_SAVE_ID:' .. saveId) end
end

local function onInit()
    saveId = mintSaveId()
end

local function onSave()
    return { saveId = saveId }
end

local function onLoad(data)
    -- A save written by an older companion build carries no token; mint one now so the rest of the
    -- feature always has an identity to key on.
    saveId = (data and data.saveId) or mintSaveId()
end

-- Change-detection: only emit (→ JNI → parse) when the line actually changed.
-- Same pattern as exportCharacter/exportContainer/etc. During genuinely static play
-- (standing still, full stats) this skips the whole 10 Hz emit; movement/regen still
-- re-emit promptly because pos/rotZ/stat values are in the string.
local lastStatsStr = nil

local function exportStats()
    local health = types.Actor.stats.dynamic.health(self)
    local magicka = types.Actor.stats.dynamic.magicka(self)
    local fatigue = types.Actor.stats.dynamic.fatigue(self)
    local cell = self.cell and self.cell.name or ""
    if cell == "" and self.cell then
        pcall(function()
            local regionId = self.cell.region
            if regionId then
                local reg = core.regions.records[regionId]
                if reg and reg.name and reg.name ~= "" then cell = reg.name end
            end
        end)
    end
    local pos = self.position

    local isExt = self.cell and self.cell.isExterior or false
    local gx, gy = 0, 0
    if isExt then
        pcall(function() gx = self.cell.gridX end)
        pcall(function() gy = self.cell.gridY end)
    end

    local rotZ = 0
    pcall(function() rotZ = self.rotation:getYaw() end)

    -- Gold (count of the Gold_001 record) + encumbrance/capacity for the inventory header.
    local gold = 0
    pcall(function() gold = types.Actor.inventory(self):countOf("gold_001") end)
    local encumbrance, capacity = 0, 0
    pcall(function() encumbrance = types.Actor.getEncumbrance(self) end)
    pcall(function() capacity = types.Actor.getCapacity(self) end)

    local line = string.format(
        'COMPANION_STATS:{"health":{"current":%.1f,"max":%.1f},"magicka":{"current":%.1f,"max":%.1f},"fatigue":{"current":%.1f,"max":%.1f},"cell":"%s","pos":{"x":%.1f,"y":%.1f,"z":%.1f},"cellExt":%s,"cellGX":%d,"cellGY":%d,"rotZ":%.5f,"gold":%d,"encumbrance":%.1f,"capacity":%.1f}',
        health.current, health.base,
        magicka.current, magicka.base,
        fatigue.current, fatigue.base,
        jsonEscape(cell),
        pos.x, pos.y, pos.z,
        isExt and "true" or "false",
        gx, gy,
        rotZ,
        gold, encumbrance, capacity
    )
    if line == lastStatsStr then return end
    lastStatsStr = line
    emit(line)
end

local lastSpellsStr = nil

-- First-effect DESCRIPTION + school for a spell/enchantment effects list (effects[1]). The
-- description is the fuller "<name> <mag>pts for <dur>s (<range>)" form (e.g. "Frost Damage 25pts
-- for 1s (touch)"), not just the effect name. Either return may be "" when unavailable. Defined
-- here (before exportSpells) so it's visible to it; the magnitude/duration/range formatting mirrors
-- formatEffect (which is defined later in the file and so can't be referenced from here).
local function firstEffectInfo(effects)
    local text, school = "", ""
    pcall(function()
        local e1 = effects and effects[1]
        if not e1 then return end
        local name = ""
        if e1.effect and e1.effect.name and e1.effect.name ~= "" then name = e1.effect.name end
        local mrec = core.magic.effects.records[e1.id]
        if mrec then
            if name == "" and mrec.name and mrec.name ~= "" then name = mrec.name end
            if mrec.school and mrec.school ~= "" then school = tostring(mrec.school) end
        end
        -- Affected attribute/skill suffix (e.g. "Fortify Attribute Strength").
        local function cap(s) s = tostring(s); return s:sub(1, 1):upper() .. s:sub(2) end
        if e1.affectedAttribute then name = name .. " " .. cap(e1.affectedAttribute) end
        if e1.affectedSkill then name = name .. " " .. cap(e1.affectedSkill) end
        text = name
        -- Magnitude (omitted for no-magnitude effects like Water Walking where both are 0).
        local mn = math.floor((e1.magnitudeMin or 0) + 0.5)
        local mx = math.floor((e1.magnitudeMax or 0) + 0.5)
        if mn > 0 or mx > 0 then
            if mn == mx then text = string.format("%s %dpts", text, mn)
            else text = string.format("%s %d-%dpts", text, mn, mx) end
        end
        -- Duration.
        local dur = math.floor((e1.duration or 0) + 0.5)
        if dur > 0 then text = text .. string.format(" for %ds", dur) end
        -- Range.
        local R = core.magic.RANGE
        local rn = nil
        if R then
            if e1.range == R.Self then rn = "self"
            elseif e1.range == R.Touch then rn = "touch"
            elseif e1.range == R.Target then rn = "target" end
        end
        if rn then text = text .. " (" .. rn .. ")" end
    end)
    return text, school
end

-- How many effects the spell/enchantment has in total. The row summary above describes effects[1]
-- ONLY, so the UI needs this to say "+N more" for the rest; the info popup already lists them all.
-- pcall-guarded like firstEffectInfo — a record with no effects list reports 0, which the UI reads
-- as "nothing to indicate" (same as 1).
local function effectCount(effects)
    local n = 0
    pcall(function() n = #(effects or {}) end)
    return n
end

-- The set of spell ids the player cannot delete: every spell granted by their RACE or BIRTHSIGN.
--
-- Transcribes SpellWindow::askDeleteSpell's rule, whose other half (type == Power) is applied at the
-- call site below. Both lists come from the SAME engine helper the native check reads
-- (createReadOnlyRefIdTable over rec.mPowers.mList -- see the race/birthsign blocks in
-- exportCharacterDetail), so the two cannot disagree about what is inherent.
--
-- This is only what HIDES the menu entry. The delete bridge re-runs the real check natively before
-- removing anything, so a wrong answer here can hide a deletable spell but can never delete a
-- protected one. Built once per export rather than per spell.
local function inherentSpellIds()
    local out = {}
    pcall(function()
        local npcRec = types.NPC.record(self)
        local r = npcRec and types.NPC.races.records[npcRec.race]
        if r and r.spells then
            for _, id in ipairs(r.spells) do out[id] = true end
        end
    end)
    pcall(function()
        local signId = types.Player.getBirthSign(self)
        if signId and signId ~= "" then
            local b = types.Player.birthSigns.records[signId]
            if b and b.spells then
                for _, id in ipairs(b.spells) do out[id] = true end
            end
        end
    end)
    return out
end

local function exportSpells()
    local parts = {}
    local inherent = inherentSpellIds()

    for _, spell in ipairs(types.Actor.spells(self)) do
        if isCastable(spell.id) then
            local rec = core.magic.spells.records[spell.id]
            local typeStr = (rec and rec.type == core.magic.SPELL_TYPE.Power) and "power" or "spell"
            local nm = (rec and rec.name and rec.name ~= "") and rec.name or spell.id
            -- Spell records carry no icon of their own; use the first effect's
            -- icon, matching what the in-game spell menu shows.
            local icon = ""
            pcall(function()
                local effs = rec and rec.effects
                if effs and effs[1] and effs[1].effect then
                    icon = effs[1].effect.icon or ""
                end
            end)
            -- Extra stats for the spell row: first-effect name, school, magicka cost.
            local effName, school = firstEffectInfo(rec and rec.effects)
            local cost = 0
            pcall(function() cost = math.floor((rec.cost or 0) + 0.5) end)
            -- Deletable exactly when vanilla's Delete button would allow it: a normal spell (not a
            -- Power) that is not granted by race or birthsign. Only emitted when TRUE, so scroll and
            -- enchanted-item lines stay byte-identical and older parses are unaffected.
            local deletable = (typeStr == "spell") and not inherent[spell.id]
            table.insert(parts, string.format(
                '{"id":"%s","name":"%s","type":"%s","icon":"%s","effect":"%s","school":"%s","cost":%d,"effectCount":%d%s}',
                jsonEscape(spell.id), jsonEscape(nm), typeStr, jsonEscape(icon),
                jsonEscape(effName), jsonEscape(school), cost, effectCount(rec and rec.effects),
                deletable and ',"deletable":true' or ''))
        end
    end

    for _, item in ipairs(types.Actor.inventory(self):getAll(types.Book)) do
        local rec = types.Book.record(item)
        if rec.isScroll and rec.enchant and rec.enchant ~= "" then
            -- Scrolls: effect only (no magicka cost / school — they're items, not learned spells).
            local effName = ""
            local nEff = 0
            pcall(function()
                local ench = core.magic.enchantments.records[rec.enchant]
                if ench then effName = firstEffectInfo(ench.effects); nEff = effectCount(ench.effects) end
            end)
            table.insert(parts, string.format(
                '{"id":"%s","name":"%s","type":"scroll","icon":"%s","effect":"%s","effectCount":%d}',
                jsonEscape(item.recordId), jsonEscape(itemName(item)),
                jsonEscape(rec.icon or ""), jsonEscape(effName), nEff))
        end
    end

    -- Cast-on-use enchanted items (rings, amulets, clothing, weapons whose
    -- enchantment is "cast when used"). These are the "magic items" the vanilla
    -- magic menu lists alongside spells and scrolls. Cast-on-strike and
    -- constant-effect items are excluded (they fire automatically), and scrolls
    -- (CastOnce) are already handled by the loop above. Emitted with type
    -- "scroll" so they land in the UI's existing usable-item section, plus an
    -- isItem flag and charge/maxCharge for future charge display.
    local ENCH = core.magic.ENCHANTMENT_TYPE
    for _, item in ipairs(types.Actor.inventory(self):getAll()) do
        local enchId = itemEnchantId(item)
        if enchId then
            local ench = core.magic.enchantments.records[enchId]
            if ench and ench.type == ENCH.CastOnUse then
                local maxCharge = ench.charge or 0
                local charge = maxCharge
                pcall(function()
                    local d = types.Item.itemData(item)
                    if d and d.enchantmentCharge ~= nil then charge = d.enchantmentCharge end
                end)
                local rec = item.type.record(item)
                local icon = (rec and rec.icon) or ""
                -- Enchanted items: effect + charge (already exported); no cost/school.
                local effName = firstEffectInfo(ench.effects)
                table.insert(parts, string.format(
                    '{"id":"%s","name":"%s","type":"scroll","icon":"%s","isItem":true,"charge":%d,"maxCharge":%d,"effect":"%s","effectCount":%d}',
                    jsonEscape(item.recordId), jsonEscape(itemName(item)),
                    jsonEscape(icon),
                    math.floor(charge + 0.5), math.floor(maxCharge + 0.5), jsonEscape(effName),
                    effectCount(ench.effects)))
            end
        end
    end

    -- Streamed START / ITEM* / END (one small line each) instead of a single array line: the
    -- spell list can grow unbounded (a mage with many spells), and the added per-spell stats
    -- pushed the single line toward the 4096-byte stdout-flush truncation limit. Change-detected
    -- on the joined signature so an unchanged tick emits nothing.
    local sig = table.concat(parts, ',')
    if sig == lastSpellsStr then return end
    lastSpellsStr = sig
    emit('COMPANION_SPELLS_START')
    for _, p in ipairs(parts) do emit('COMPANION_SPELLS_ITEM:' .. p) end
    emit('COMPANION_SPELLS_END')
end


local lastSpellChancesStr = nil

-- Per-spell success CHANCE (whole percent) — the second half of the vanilla magic menu's
-- "Cost/Chance" column. Streamed id|chance, one small line each.
--
-- WHY ITS OWN EXPORT rather than another field on COMPANION_SPELLS_ITEM: chance is DYNAMIC in a way
-- the rest of a spell row is not. It scales with the fatigue term, so it changes continuously while
-- the player runs or fights, and it drops to 0 the moment magicka falls below the spell's cost.
-- Folding it into exportSpells would make that batch's change-detection signature differ on almost
-- every tick, re-streaming the whole spell list — names, icons, effect descriptions and all — at up
-- to 5 Hz. Here the same event re-streams only id|chance pairs. Same reasoning as
-- COMPANION_EQUIPPED_CHARGE, and the streaming (rather than one line) follows the standing rule
-- against any COMPANION_ line that can grow unbounded: the count is the player's learned-spell
-- total, which mods can push arbitrarily high.
--
-- LEARNED SPELLS ONLY (SPELL_TYPE.Spell), matching vanilla exactly:
--   * POWERS get no chance. getSpellSuccessChance does answer for them (canUsePower and 100 or 0),
--     but MWGui::SpellModel leaves a power's cost column EMPTY, and inventing a number vanilla
--     chooses not to show would read as a once-per-day power being "0% likely to work".
--   * Enchanted items and scrolls have no chance either — vanilla's column is Cost/CHARGE for them,
--     which the companion already renders as the charge bar.
-- The value comes from the engine (types.Actor.getSpellSuccessChance, companion-spell-success-chance
-- .patch), not a Lua re-derivation, so it cannot drift from what the vanilla screen shows.
local function exportSpellChances()
    local parts = {}
    pcall(function()
        for _, spell in ipairs(types.Actor.spells(self)) do
            local rec = core.magic.spells.records[spell.id]
            if rec and rec.type == core.magic.SPELL_TYPE.Spell then
                local ok, chance = pcall(function()
                    return types.Actor.getSpellSuccessChance(self, spell.id)
                end)
                if ok and chance then
                    parts[#parts + 1] = string.format('%s|%d', jsonEscape(spell.id), chance)
                end
            end
        end
    end)

    local sig = table.concat(parts, ',')
    if sig == lastSpellChancesStr then return end
    lastSpellChancesStr = sig
    emit('COMPANION_SPELL_CHANCES_START')
    for _, p in ipairs(parts) do emit('COMPANION_SPELL_CHANCE:' .. p) end
    emit('COMPANION_SPELL_CHANCES_END')
end

local lastSelectedSpellStr = nil

local function exportSelectedSpell()
    local line
    local spell = types.Actor.getSelectedSpell(self)
    if spell then
        line = 'COMPANION_SELECTED_SPELL:"' .. jsonEscape(spell.id) .. '"'
    else
        local item = types.Actor.getSelectedEnchantedItem(self)
        if item then
            line = 'COMPANION_SELECTED_SPELL:"' .. jsonEscape(item.recordId) .. '"'
        else
            line = 'COMPANION_SELECTED_SPELL:null'
        end
    end
    if line == lastSelectedSpellStr then return end
    lastSelectedSpellStr = line
    emit(line)
end

local function itemCategory(item)
    if types.Weapon.objectIsInstance(item) then
        local wt = types.Weapon.record(item).type
        local WT = types.Weapon.TYPE
        if wt == WT.Arrow or wt == WT.Bolt then return "ammo" end
        return "weapon"
    elseif types.Armor.objectIsInstance(item) then
        local t = types.Armor.record(item).type
        local AT = types.Armor.TYPE
        local map = {
            [AT.Helmet]="helmet", [AT.Cuirass]="cuirass",
            [AT.LPauldron]="left_pauldron", [AT.RPauldron]="right_pauldron",
            [AT.Greaves]="greaves", [AT.Boots]="boots",
            [AT.LGauntlet]="left_gauntlet", [AT.RGauntlet]="right_gauntlet",
            [AT.Shield]="shield", [AT.LBracer]="left_gauntlet",
            [AT.RBracer]="right_gauntlet",
        }
        return map[t] or "armor"
    elseif types.Clothing.objectIsInstance(item) then
        local t = types.Clothing.record(item).type
        local CT = types.Clothing.TYPE
        local map = {
            [CT.Amulet]="amulet", [CT.Ring]="left_ring",
            [CT.Shirt]="shirt", [CT.Pants]="pants", [CT.Skirt]="skirt",
            [CT.Robe]="robe", [CT.Shoes]="boots",
            [CT.LGlove]="left_gauntlet", [CT.RGlove]="right_gauntlet",
        }
        return map[t] or "clothing"
    elseif types.Lockpick.objectIsInstance(item) then return "lockpick"
        elseif types.Probe.objectIsInstance(item) then return "probe"
            elseif types.Light.objectIsInstance(item) then return "carried_left"
            elseif types.Book.objectIsInstance(item) then
                local rec = types.Book.record(item)
                if rec.isScroll then return "scroll" end
                return "book"
    elseif types.Potion.objectIsInstance(item) then return "potion"
    elseif types.Ingredient.objectIsInstance(item) then return "ingredient"
    -- Apparatus (mortar/retort/…) and Repair tools (hammers/prongs) are NOT worn —
    -- their native use() opens the Alchemy / Repair menu (ActionAlchemy/ActionRepair),
    -- so the UI routes a tap on them to CMP:use, not CMP:equip. Give them distinct
    -- categories so they're separable from generic misc.
    elseif types.Apparatus.objectIsInstance(item) then return "apparatus"
    elseif types.Repair.objectIsInstance(item) then return "repair"
    -- Keys out of the generic misc bucket: they accumulate all game and are pure clutter
    -- among plates/cups/gems. isKey is a real record flag (ESM::Miscellaneous::Key) and the
    -- engine ALSO sets it at load for anything a door/container actually references as its
    -- key (esmstore.cpp), so it catches mod keys whose record flag was never set. Gold is
    -- Miscellaneous too but is not a key, so it still falls through to misc.
    elseif types.Miscellaneous.objectIsInstance(item) and types.Miscellaneous.record(item).isKey then
        return "key"
    else return "misc" end
end

-- Returns a stable per-stack instance identifier (distinct from recordId so
-- two stacks of the same item type can be told apart). Uses item.id (OpenMW
-- instance RefId). Falls back to "" if the API is unavailable.
local function stackId(item)
    local ok, v = pcall(function() return tostring(item.id) end)
    if ok and v and v ~= "" then return v end
    return ""
end

local lastActiveEffectsStr = nil
local lastCharacterStr = nil

-- Attribute and skill IDs used as second param for parameterized effects.
local ATTR_IDS = {"strength","intelligence","willpower","agility","speed","endurance","personality","luck"}
local SKILL_IDS = {
    "acrobatics","alchemy","alteration","armorer","athletics","axe","block","bluntweapon",
    "conjuration","destruction","enchant","handtohand","heavyarmor","illusion","lightarmor",
    "longblade","marksman","mediumarmor","mercantile","mysticism","restoration","security",
    "shortblade","sneak","spear","speechcraft","unarmored"
}
-- Resolve the affected attribute/skill display name for a parameterized effect
-- (e.g. "Strength" for Fortify Attribute). Returns nil for plain effects.
local function effectArgName(e)
    local attr = e.affectedAttribute
    if attr then
        local arec = core.stats.Attribute.records[attr]
        return (arec and arec.name and arec.name ~= '') and arec.name or attr
    end
    local skill = e.affectedSkill
    if skill then
        local srec = core.stats.Skill.records[skill]
        return (srec and srec.name and srec.name ~= '') and srec.name or skill
    end
    return nil
end

-- Remaining time on a timed effect, QUANTIZED to the granularity the UI actually draws:
-- whole seconds under a minute, whole minutes above (matching the engine's own
-- ToolTips::getDurationString unit convention, which truncates rather than rounds).
--
-- The quantization is load-bearing, not cosmetic. exportActiveEffects is change-detected on the
-- joined effect string, so emitting the raw float would make that string differ on EVERY 0.2s slow
-- tick for as long as any timed effect is active — defeating change detection entirely and putting
-- a 5 Hz emit + GameState churn on the wire to express a countdown nothing can read faster than
-- 1 Hz. Quantized, the string changes only when a DISPLAYED value changes (~1 Hz typical, and 0 Hz
-- when only permanent effects are active). Sampling still happens at the normal slow tick, so a
-- newly-applied effect still appears within ~200ms; only emission is gated.
--
-- Returns nil for anything that must NOT show a timer. That test is the engine's, not ours:
-- ActiveSpellEffect.durationLeft (magicbindings.cpp) already returns nil when the effect's
-- mDuration < 0 — which is how abilities, diseases/blight/curses and constant-effect worn
-- enchantments are stored — or when the effect record carries the NoDuration flag. Do NOT
-- reimplement this from the spell-level `fromEquipment`/`temporary` flags: those are per-SPELL, so
-- they would wrongly suppress the timer on a cast-on-strike enchantment's effect, which is timed
-- even though its source is a worn item.
local function quantizeRemaining(secs)
    if secs == nil then return nil end
    -- mTimeLeft is decremented by the frame dt and can dip slightly below zero in the frame before
    -- the effect is removed; clamp so the last tick reads "0s" rather than a negative.
    if secs < 0 then secs = 0 end
    if secs < 60 then return math.floor(secs) end
    return math.floor(secs / 60) * 60
end

-- Active magic effects for the HUD/Stats display. We iterate ACTIVE SPELLS
-- (types.Actor.activeSpells — the spells/abilities/enchantments/potions currently
-- in force), NOT the aggregate types.Actor.activeEffects query object. activeSpells
-- is exactly what the vanilla magic menu reads: it exposes each source's display
-- name (params.name, e.g. "Warwyrd") and each individual effect's own magnitude,
-- attribute/skill target, and icon. This lets us render "Fortify Attack —
-- Warwyrd: 10 pts" like the game does, which the query object cannot (it only
-- gives aggregate magnitude per effect id, with no source).
local function exportActiveEffects()
    local parts = {}

    pcall(function()
        for _, params in pairs(types.Actor.activeSpells(self)) do
            local source = ''
            pcall(function() source = params.name or '' end)
            for _, e in ipairs(params.effects) do
                pcall(function()
                    local rec = core.magic.effects.records[e.id]
                    local name = (rec and rec.name and rec.name ~= '') and rec.name or tostring(e.id)
                    local arg = effectArgName(e)
                    if arg and arg ~= '' then name = name .. ' ' .. arg end
                    local harmful = (rec and rec.harmful) or false
                    local icon = (rec and rec.icon) or ''
                    -- ActiveSpellEffect exposes the current magnitude as
                    -- `magnitudeThisFrame` (there is NO `.magnitude` on this usertype);
                    -- it's nil for NoMagnitude effects (water walking, etc.) → 0 = no "pts".
                    local mag = math.floor((e.magnitudeThisFrame or 0) + 0.5)
                    -- Remaining time, OMITTED entirely for permanent effects (see
                    -- quantizeRemaining) so those lines stay byte-identical to before — the same
                    -- convention the optional `ench` object uses on item lines.
                    local remaining = quantizeRemaining(e.durationLeft)
                    local remainingJson = remaining and
                        string.format(',"remaining":%d', remaining) or ''
                    parts[#parts+1] = string.format(
                        '{"name":"%s","source":"%s","harmful":%s,"icon":"%s","magnitude":%d%s}',
                        jsonEscape(name), jsonEscape(source),
                        harmful and 'true' or 'false', jsonEscape(icon), mag, remainingJson)
                end)
            end
        end
    end)

    local str = table.concat(parts, ',')
    if str == lastActiveEffectsStr then return end
    lastActiveEffectsStr = str
    emit('COMPANION_ACTIVE_EFFECTS:['..str..']')
end

-- Character header, attributes and skills for the Stats screen.
-- Verified against real OpenMW 0.52 Lua API (files/lua_api/openmw/types.lua,
-- files/lua_api/openmw/core.lua):
--   types.NPC.record(self)              -> NpcRecord {name, race, class, ...}
--   types.NPC.races.records[raceId]     -> RaceRecord {name, ...}
--   types.NPC.classes.records[classId]  -> ClassRecord {name, majorSkills, minorSkills, ...}
--   types.Player.getBirthSign(self)     -> birth sign id string
--   types.Player.birthSigns.records[id] -> BirthSignRecord {name, ...}
--   types.Actor.stats.level(self)       -> LevelStat {current, progress}
--   types.Actor.stats.attributes[id](self) -> AttributeStat {base, modified, modifier, damage}
--   types.NPC.stats.skills[id](self)       -> SkillStat {base, modified, modifier, damage, progress}
--   core.stats.Attribute.records[id]    -> AttributeRecord {name, ...}
--   core.stats.Skill.records[id]        -> SkillRecord {name, ...}
local function exportCharacter()
    local npcRec = types.NPC.record(self)
    local name = (npcRec and npcRec.name) or ""

    local raceName = ""
    pcall(function()
        local r = types.NPC.races.records[npcRec.race]
        if r and r.name and r.name ~= "" then raceName = r.name end
    end)

    local className = ""
    local majorSet, minorSet = {}, {}
    pcall(function()
        local c = types.NPC.classes.records[npcRec.class]
        if c then
            if c.name and c.name ~= "" then className = c.name end
            for _, s in ipairs(c.majorSkills or {}) do majorSet[s] = true end
            for _, s in ipairs(c.minorSkills or {}) do minorSet[s] = true end
        end
    end)

    local birthSignName = ""
    pcall(function()
        local signId = types.Player.getBirthSign(self)
        if signId and signId ~= "" then
            local b = types.Player.birthSigns.records[signId]
            if b and b.name and b.name ~= "" then birthSignName = b.name end
        end
    end)

    local level = 0
    pcall(function() level = math.floor(types.Actor.stats.level(self).current) end)

    local attrParts = {}
    for _, attrId in ipairs(ATTR_IDS) do
        local ok, stat = pcall(function() return types.Actor.stats.attributes[attrId](self) end)
        if ok and stat then
            local rec = core.stats.Attribute.records[attrId]
            local nm = (rec and rec.name and rec.name ~= "") and rec.name or attrId
            -- NOTE: icon is emitted on the streamed CHARDETAIL_ATTR line, NOT here,
            -- to keep this single COMPANION_CHARACTER line under the 4096-byte
            -- stdout-flush limit (see CLAUDE.md). Only the dynamic `progress`
            -- lives inline (small, and must update live).
            table.insert(attrParts, string.format(
                '{"id":"%s","name":"%s","current":%.1f,"base":%.1f}',
                jsonEscape(attrId), jsonEscape(nm), stat.modified, stat.base))
        end
    end

    local skillParts = {}
    for _, skillId in ipairs(SKILL_IDS) do
        local ok, stat = pcall(function() return types.NPC.stats.skills[skillId](self) end)
        if ok and stat then
            local rec = core.stats.Skill.records[skillId]
            local nm = (rec and rec.name and rec.name ~= "") and rec.name or skillId
            local cat = "misc"
            if majorSet[skillId] then cat = "major"
            elseif minorSet[skillId] then cat = "minor" end
            -- icon streamed on CHARDETAIL_SKILL (see attr note above); progress inline.
            local prog = stat.progress or 0
            table.insert(skillParts, string.format(
                '{"id":"%s","name":"%s","value":%.1f,"cat":"%s","progress":%.4f}',
                jsonEscape(skillId), jsonEscape(nm), stat.modified, cat, prog))
        end
    end

    local str = string.format(
        '{"name":"%s","race":"%s","class":"%s","birthSign":"%s","level":%d,"attributes":[%s],"skills":[%s]}',
        jsonEscape(name), jsonEscape(raceName), jsonEscape(className), jsonEscape(birthSignName),
        level, table.concat(attrParts, ','), table.concat(skillParts, ','))

    if str == lastCharacterStr then return end
    lastCharacterStr = str
    emit('COMPANION_CHARACTER:' .. str)
end

-- Description / metadata for the tappable Stats popups. Verified against the
-- OpenMW 0.52 Lua API (files/lua_api/openmw/{core,types}.lua):
--   core.stats.Attribute.records[id] -> {name, description, icon}
--   core.stats.Skill.records[id]     -> {name, description, icon,
--                                        specialization (combat/magic/stealth),
--                                        attribute (governing attribute id)}
--   types.NPC.races.records[id]      -> {description, skills (map id->bonus),
--                                        spells (inherent ability ids)}
--   types.NPC.classes.records[id]    -> {description, specialization,
--                                        attributes (favored), majorSkills, minorSkills}
--   types.Actor.stats.level(self)    -> {current, progress}; total per level from
--                                        the iLevelUpTotal GMST.
--   Health/Magicka/Fatigue tooltips  -> the sHealthDesc / sMagDesc / sFatDesc GMSTs
--                                        (the localized ESM strings, not hardcoded).
--
-- This payload is large (many long paragraphs) so it CANNOT be one line — the
-- engine's stdout sink flushes at 4096 bytes and only the first chunk keeps its
-- COMPANION_ prefix. It is streamed START / <one record per line> / END, exactly
-- like the inventory and journal exports, and change-detected as a whole so it
-- only re-emits when something actually changes (e.g. a level-up).
local lastCharacterDetailStr = nil
local function exportCharacterDetail()
    local function capFirst(s)
        if not s or s == "" then return "" end
        return s:sub(1, 1):upper() .. s:sub(2)
    end

    local npcRec = types.NPC.record(self)

    -- Governed skills per attribute + one line per skill (desc/attr/spec).
    local governed = {}
    for _, aid in ipairs(ATTR_IDS) do governed[aid] = {} end
    local skillLines = {}
    for _, sid in ipairs(SKILL_IDS) do
        local ok, rec = pcall(function() return core.stats.Skill.records[sid] end)
        if ok and rec then
            local gov = rec.attribute or ""
            local govName = gov
            pcall(function()
                local arec = core.stats.Attribute.records[gov]
                if arec and arec.name and arec.name ~= "" then govName = arec.name end
            end)
            local nm = (rec.name and rec.name ~= "" and rec.name) or sid
            if governed[gov] then table.insert(governed[gov], nm) end
            skillLines[#skillLines + 1] = string.format(
                'COMPANION_CHARDETAIL_SKILL:{"id":"%s","desc":"%s","attr":"%s","spec":"%s","icon":"%s"}',
                jsonEscape(sid), jsonEscape(rec.description or ""),
                jsonEscape(govName), jsonEscape(capFirst(tostring(rec.specialization or ""))),
                jsonEscape(rec.icon or ""))
        end
    end

    -- One line per attribute (desc + the list of skills it governs).
    local attrLines = {}
    for _, aid in ipairs(ATTR_IDS) do
        local ok, rec = pcall(function() return core.stats.Attribute.records[aid] end)
        if ok and rec then
            local skJson = {}
            for _, snm in ipairs(governed[aid] or {}) do
                skJson[#skJson + 1] = '"' .. jsonEscape(snm) .. '"'
            end
            attrLines[#attrLines + 1] = string.format(
                'COMPANION_CHARDETAIL_ATTR:{"id":"%s","desc":"%s","skills":[%s],"icon":"%s"}',
                jsonEscape(aid), jsonEscape(rec.description or ""),
                table.concat(skJson, ','), jsonEscape(rec.icon or ""))
        end
    end

    -- Health / Magicka / Fatigue descriptions from the ESM string GMSTs.
    local dynLines = {}
    local dynMap = { health = "sHealthDesc", magicka = "sMagDesc", fatigue = "sFatDesc" }
    for _, id in ipairs({ "health", "magicka", "fatigue" }) do
        local desc = ""
        pcall(function() desc = tostring(core.getGMST(dynMap[id]) or "") end)
        dynLines[#dynLines + 1] = string.format(
            'COMPANION_CHARDETAIL_DYN:{"id":"%s","desc":"%s"}', id, jsonEscape(desc))
    end

    -- Race: description, skill bonuses, and inherent abilities (by display name).
    local raceLine = ""
    pcall(function()
        local r = types.NPC.races.records[npcRec.race]
        if r then
            local skJson = {}
            if r.skills then
                for skid, bonus in pairs(r.skills) do
                    local srec = core.stats.Skill.records[skid]
                    local snm = (srec and srec.name and srec.name ~= "") and srec.name or skid
                    skJson[#skJson + 1] = '"' ..
                        jsonEscape(string.format("%s +%d", snm, math.floor((bonus or 0) + 0.5))) .. '"'
                end
            end
            local abJson = {}
            if r.spells then
                for _, spid in ipairs(r.spells) do
                    local sprec = core.magic.spells.records[spid]
                    local spnm = (sprec and sprec.name and sprec.name ~= "") and sprec.name or spid
                    abJson[#abJson + 1] = '"' .. jsonEscape(spnm) .. '"'
                end
            end
            raceLine = string.format(
                'COMPANION_CHARDETAIL_RACE:{"desc":"%s","skills":[%s],"abilities":[%s]}',
                jsonEscape(r.description or ""), table.concat(skJson, ','), table.concat(abJson, ','))
        end
    end)

    -- Birthsign: description + inherent power/ability display names. The
    -- `spells` table is built by the SAME engine helper as race abilities
    -- (createReadOnlyRefIdTable over rec.mPowers.mList — verified
    -- birthsignbindings.cpp:41 / racebindings.cpp:58), so it is a 1-based numeric
    -- array of serialized spell-id strings, iterated with ipairs exactly like the
    -- race block above. Static text → lives on this CHARDETAIL stream, NOT inline
    -- on COMPANION_CHARACTER (4096-byte stdout-flush limit).
    local birthSignLine = ""
    pcall(function()
        local signId = types.Player.getBirthSign(self)
        if signId and signId ~= "" then
            local b = types.Player.birthSigns.records[signId]
            if b then
                local spJson = {}
                pcall(function()
                    if b.spells then
                        for _, spid in ipairs(b.spells) do
                            local sprec = core.magic.spells.records[spid]
                            local spnm = (sprec and sprec.name and sprec.name ~= "") and sprec.name or spid
                            spJson[#spJson + 1] = '"' .. jsonEscape(spnm) .. '"'
                        end
                    end
                end)
                -- The sign's portrait art. `b.texture` is already run through
                -- correctTexturePath (birthsignbindings.cpp:38) so it comes back as a
                -- uniform VFS path (e.g. textures/tx_bm_apprentice.dds) — feed straight
                -- to exportIconToPng/rememberItemIcon like every other icon.
                local tex = ""
                pcall(function() tex = b.texture or "" end)
                birthSignLine = string.format(
                    'COMPANION_CHARDETAIL_BIRTHSIGN:{"desc":"%s","texture":"%s","spells":[%s]}',
                    jsonEscape(b.description or ""), jsonEscape(tex), table.concat(spJson, ','))
            end
        end
    end)

    -- Class: description, specialization, favored attributes, major/minor skills.
    local classLine = ""
    pcall(function()
        local c = types.NPC.classes.records[npcRec.class]
        if c then
            local function skillNames(list)
                local out = {}
                for _, sid in ipairs(list or {}) do
                    local srec = core.stats.Skill.records[sid]
                    local snm = (srec and srec.name and srec.name ~= "") and srec.name or sid
                    out[#out + 1] = '"' .. jsonEscape(snm) .. '"'
                end
                return table.concat(out, ',')
            end
            local function attrNames(list)
                local out = {}
                for _, aid in ipairs(list or {}) do
                    local arec = core.stats.Attribute.records[aid]
                    local anm = (arec and arec.name and arec.name ~= "") and arec.name or aid
                    out[#out + 1] = '"' .. jsonEscape(anm) .. '"'
                end
                return table.concat(out, ',')
            end
            classLine = string.format(
                'COMPANION_CHARDETAIL_CLASS:{"desc":"%s","spec":"%s","attrs":[%s],"major":[%s],"minor":[%s]}',
                jsonEscape(c.description or ""), jsonEscape(capFirst(tostring(c.specialization or ""))),
                attrNames(c.attributes), skillNames(c.majorSkills), skillNames(c.minorSkills))
        end
    end)

    -- Level progress toward the next level.
    local levelLine = ""
    pcall(function()
        local lvl = types.Actor.stats.level(self)
        local prog = math.floor((lvl.progress or 0) + 0.5)
        local total = 10
        pcall(function() total = math.floor(core.getGMST("iLevelUpTotal")) end)
        levelLine = string.format('COMPANION_CHARDETAIL_LEVEL:{"progress":%d,"total":%d}', prog, total)
    end)

    local all = {}
    for _, l in ipairs(attrLines) do all[#all + 1] = l end
    for _, l in ipairs(skillLines) do all[#all + 1] = l end
    for _, l in ipairs(dynLines) do all[#all + 1] = l end
    if raceLine ~= "" then all[#all + 1] = raceLine end
    if birthSignLine ~= "" then all[#all + 1] = birthSignLine end
    if classLine ~= "" then all[#all + 1] = classLine end
    if levelLine ~= "" then all[#all + 1] = levelLine end

    -- Change-detect the whole batch so it only streams when something changed.
    local blob = table.concat(all, '\n')
    if blob == lastCharacterDetailStr then return end
    lastCharacterDetailStr = blob

    emit('COMPANION_CHARDETAIL_START:' .. #all)
    for _, l in ipairs(all) do emit(l) end
    emit('COMPANION_CHARDETAIL_END:' .. #all)
end

-- Display name of the first parameter of a MagicEffectWithParams entry.
-- Tries the referenced MagicEffect object first, then the effects registry.
local function magicEffectName(eff)
    local nm
    pcall(function()
        if eff.effect and eff.effect.name and eff.effect.name ~= "" then nm = eff.effect.name end
    end)
    if not nm or nm == "" then
        pcall(function()
            local mrec = core.magic.effects.records[eff.id]
            if mrec and mrec.name and mrec.name ~= "" then nm = mrec.name end
        end)
    end
    if nm and nm ~= "" then return nm end
    return nil
end

-- The weapon's CLASS, which is what every damage-display decision actually keys on.
-- Mirrors the engine's own per-type table (mwmechanics/weapontype.cpp mWeaponClass), whose
-- tooltip code (mwclass/weapon.cpp getToolTipInfo) branches on exactly this:
--   melee  -> all THREE attacks (chop/slash/thrust) are real and are all shown
--   thrown -> a single attack, chop x2 (the weapon is its own ammo)
--   ranged -> a single attack, stored in chop (bows/crossbows have thrust = 0)
--   ammo   -> likewise a single attack in chop (arrows/bolts)
-- Shared by itemStats and exportInfo so the two can never disagree about which weapons have
-- one attack and which have three -- they drifted apart once already (Jul 28 2026 fixed the
-- arrow rows by making the popup copy itemStats' single-stat logic wholesale, which silently
-- collapsed every SWORD in the popup from three rows to one; fixed Aug 19 2026).
local function weaponClass(weaponType)
    local WT = types.Weapon.TYPE
    if weaponType == WT.Arrow or weaponType == WT.Bolt then return "ammo" end
    if weaponType == WT.MarksmanThrown then return "thrown" end
    if weaponType == WT.MarksmanBow or weaponType == WT.MarksmanCrossbow then return "ranged" end
    return "melee"
end

-- Returns (statVal, statKey, cond) for an inventory item.
--   statVal / statKey  short pre-formatted display strings ("" = no stat)
--   cond               0..1 condition ratio, or nil when no durability
-- Field names verified against openmw_types.html / mwlua source:
--   WeaponRecord.{chop,slash,thrust}{Min,Max}Damage, .type, .health
--   ArmorRecord.baseArmor, .health   Lockpick/ProbeRecord.quality, .maxCondition
--   per-instance condition: types.Item.itemData(item).condition
local function itemStats(item, cat)
    local okr, rec = pcall(function() return item.type.record(item) end)
    if not okr or not rec then return "", "", nil end

    -- Per-instance condition against a record max. A nil instance condition
    -- means the item is pristine (never modified) => treat as full.
    local function condRatio(maxHealth)
        if not maxHealth or maxHealth <= 0 then return nil end
        local cur = maxHealth
        pcall(function()
            local data = types.Item.itemData(item)
            if data and data.condition ~= nil then cur = data.condition end
        end)
        local r = cur / maxHealth
        if r < 0 then r = 0 elseif r > 1 then r = 1 end
        return r
    end

    if cat == "weapon" or cat == "ammo" then
        local WT = types.Weapon.TYPE
        local t = rec.type
        local cls = weaponClass(t)
        local key, mn, mx
        -- ONE stat only -- this is the narrow list column, not the info popup. For a weapon with a
        -- single attack that is simply it; for a MELEE weapon (which really has three) we show its
        -- PRIMARY attack, the one the vanilla stat block leads with per weapon type. The popup shows
        -- all three for melee, matching the vanilla tooltip -- see exportInfo. Marksman/ammo store
        -- their damage in CHOP with thrust = 0, and thrown is chop x2 (it is its own ammo); keying
        -- those off THRUST is what once displayed "THRUST 0-0" on every bow and arrow.
        if cls == "ranged" or cls == "ammo" then
            key, mn, mx = "DMG", rec.chopMinDamage, rec.chopMaxDamage
        elseif cls == "thrown" then
            key = "DMG"
            mn, mx = (rec.chopMinDamage or 0) * 2, (rec.chopMaxDamage or 0) * 2
        elseif t == WT.SpearTwoWide then
            key, mn, mx = "THRUST", rec.thrustMinDamage, rec.thrustMaxDamage
        elseif t == WT.BluntOneHand or t == WT.BluntTwoClose or t == WT.BluntTwoWide
            or t == WT.AxeOneHand or t == WT.AxeTwoHand then
            key, mn, mx = "CHOP", rec.chopMinDamage, rec.chopMaxDamage
        else
            key, mn, mx = "SLASH", rec.slashMinDamage, rec.slashMaxDamage
        end
        mn = math.floor((mn or 0) + 0.5)
        mx = math.floor((mx or 0) + 0.5)
        return string.format("%d-%d", mn, mx), key, condRatio(rec.health)
    elseif types.Armor.objectIsInstance(item) then
        return string.format("%d", math.floor((rec.baseArmor or 0) + 0.5)), "ARMOR", condRatio(rec.health)
    elseif cat == "lockpick" or cat == "probe" then
        -- No quality stat for lockpicks/probes (not gameplay-relevant); keep the uses-left bar.
        return "", "", condRatio(rec.maxCondition)
    elseif cat == "potion" then
        local eff = rec.effects and rec.effects[1]
        if eff then
            local nm = magicEffectName(eff)
            if nm then
                local mag = 0
                pcall(function() mag = math.floor((eff.magnitudeMax or eff.magnitudeMin or 0) + 0.5) end)
                return string.format("%d", mag), string.upper(nm), nil
            end
        end
    elseif cat == "ingredient" then
        local n = 0
        pcall(function()
            if rec.effects then for _ in ipairs(rec.effects) do n = n + 1 end end
        end)
        if n > 0 then return tostring(n), "EFFECTS", nil end
    end
    return "", "", nil
end

-- Enchantment JSON fragment for the item info popup, appended to itemJson (and mirrored by the
-- native barter export). Shape: ,"ench":{"id","type","effects":[{"id","n","mag","dur","area",
-- "ic","h"}...]}. Returns "" when the item is not enchanted (so non-enchanted item lines stay
-- byte-identical → backward compatible). Self-contained (only earlier helpers) because itemJson
-- is defined before formatEffect/rangeName/capitalize.
local ENCH_TYPE_LABELS = nil
local function enchantJson(item)
    local enchId = itemEnchantId(item)
    if not enchId then return "" end
    local out = ""
    pcall(function()
        local ench = core.magic.enchantments.records[enchId]
        if not ench then return end
        if ENCH_TYPE_LABELS == nil then
            local ET = core.magic.ENCHANTMENT_TYPE
            ENCH_TYPE_LABELS = {
                [ET.CastOnce] = "Cast Once", [ET.CastOnStrike] = "Cast on Strike",
                [ET.CastOnUse] = "Cast on Use", [ET.ConstantEffect] = "Constant Effect",
            }
        end
        local typeLabel = ENCH_TYPE_LABELS[ench.type] or "Cast Once"
        local effs = {}
        for _, eff in ipairs(ench.effects or {}) do
            local nm = magicEffectName(eff) or "?"
            pcall(function()
                if eff.affectedAttribute then
                    nm = nm .. " " .. (tostring(eff.affectedAttribute):gsub("^%l", string.upper))
                end
                if eff.affectedSkill then
                    nm = nm .. " " .. (tostring(eff.affectedSkill):gsub("^%l", string.upper))
                end
            end)
            local mn = math.floor((eff.magnitudeMin or 0) + 0.5)
            local mx = math.floor((eff.magnitudeMax or 0) + 0.5)
            local mag = (mn == mx) and tostring(mn) or string.format("%d-%d", mn, mx)
            local dur = math.floor((eff.duration or 0) + 0.5)
            local area = math.floor((eff.area or 0) + 0.5)
            local ic, harmful, effId = "", false, ""
            pcall(function()
                effId = tostring(eff.id or "")
                if eff.effect then
                    ic = eff.effect.icon or ""
                    if eff.effect.harmful then harmful = true end
                end
            end)
            table.insert(effs, string.format(
                '{"id":"%s","n":"%s","mag":"%s","dur":%d,"area":%d,"ic":"%s","h":%s}',
                jsonEscape(effId), jsonEscape(nm), jsonEscape(mag), dur, area,
                jsonEscape(ic), harmful and "true" or "false"))
        end
        out = string.format(',"ench":{"id":"%s","type":"%s","effects":[%s]}',
            jsonEscape(tostring(enchId)), jsonEscape(typeLabel), table.concat(effs, ','))
    end)
    return out
end

-- Streamed as START / ITEM* / END (one item per line) rather than one giant
-- JSON array line. The engine's stdout sink flushes in 4096-byte chunks and
-- only the first chunk keeps its COMPANION_ prefix, so a single long inventory
-- line arrives truncated on the app side. Per-item lines stay well under that.
-- Serialize a single inventory/container item to the shared item JSON shape
-- (exactly the fields Kotlin's parseInventoryItem understands). Used by both the
-- player inventory export and the container/looting export.
local function itemJson(item)
    local ok, rec = pcall(function() return item.type.record(item) end)
    local icon = (ok and rec and rec.icon) or ""
    local weight = (ok and rec and rec.weight) or 0   -- for the loot overlay's optimistic encumbrance
    -- Base record value in gold, for the inventory tab's Price sort. Base (not condition- or
    -- merchant-adjusted) on purpose: it matches the vanilla tooltip's "Value", and barter's own
    -- per-item value is exported separately by the NATIVE barter path — this field never feeds a
    -- transaction, only the sort order.
    local value = (ok and rec and rec.value) or 0
    local sid = stackId(item)
    local cat = itemCategory(item)
    local statVal, statKey, cond = itemStats(item, cat)
    local condField = ""
    if cond ~= nil then condField = string.format(',"cond":%.3f', cond) end
    return string.format(
        '{"id":"%s","sid":"%s","name":"%s","count":%d,"cat":"%s","icon":"%s","weight":%.2f,"value":%d,' ..
            '"statVal":"%s","statKey":"%s"%s%s}',
        jsonEscape(item.recordId), jsonEscape(sid), jsonEscape(itemName(item)),
        item.count, cat, jsonEscape(icon), weight, value,
        jsonEscape(statVal), jsonEscape(statKey), condField, enchantJson(item))
end

local lastInventoryStr = nil

local function exportInventory()
    local all = types.Actor.inventory(self):getAll()
    -- Build the itemJson batch ONCE, change-detect against the last emit, and skip the
    -- whole streamed export (START/ITEM*/END) when nothing changed. itemJson carries
    -- id/sid/count/cat/condition/enchant/weight/etc., so any add/remove/quantity/identity/
    -- condition change alters the batch. Same pattern as exportContainer (lastContainerJson).
    -- Highest-value change-detect: skips the per-item JSON build + ~N JNI calls per tick on
    -- the engine thread, not just the log write.
    local parts = {}
    for _, item in ipairs(all) do
        parts[#parts + 1] = itemJson(item)
    end
    local batch = table.concat(parts, '\n')
    if batch == lastInventoryStr then return end
    lastInventoryStr = batch
    emit('COMPANION_INVENTORY_START:' .. #all)
    for _, p in ipairs(parts) do
        emit('COMPANION_INVENTORY_ITEM:' .. p)
    end
    emit('COMPANION_INVENTORY_END:' .. #all)
end

-- ===== Container / looting =====
-- containerObj is the open container/corpse/NPC (from the UiModeChanged -> Container
-- transition); nil when no container window is open. moveInto/split are
-- global-script-only, so take/put/take-all are dispatched as CompanionContainerTransfer
-- events to companion_global.lua (mirrors the CompanionDropItem pattern).
local containerObj = nil
local containerIsCorpse = false
-- Living-NPC pickpocket flag (true = conscious/living actor, not a corpse or chest);
-- drives the per-item Sneak hiding and the "Nothing you can lift" empty state.
local containerIsPickpocket = false
-- {[sid]=true} set of items hidden by the pickpocket Sneak roll (living NPC only),
-- rolled ONCE at open and cached for the session; nil = nothing hidden.
local containerHiddenSids = nil
-- >0 = re-enumerate the container for a few ticks after a transfer. A transfer's
-- moveInto runs as a queued (async) action, so the new contents aren't readable on
-- the same frame; we re-export a couple of times afterward. Change-detection
-- (lastContainerJson) means an unchanged batch still prints nothing.
-- CRITICAL: the container GUI PAUSES the game, so onUpdate is called with dt=0 and
-- the whole slow tick (incl. exportInventory + this re-export) freezes while the
-- overlay is open. The re-export is therefore driven from onFrame (which DOES fire
-- while paused — luamanagerimp.cpp), throttled by containerRefreshTimer.
local containerReexportTicks = 0
local containerRefreshTimer = 0
local CONTAINER_REFRESH_INTERVAL = 0.08
local lastContainerJson = nil
-- true = Take All / Dispose queued a bulk transfer and is keeping the container OPEN for the
-- refresh window (scheduleContainerRefresh) so the DEFERRED item:moveInto actions land, then
-- closing it from onFrame once the window elapses. Closing in the SAME frame the transfer was
-- queued raced the deferred add and silently no-oped it (the "Take All does nothing on first
-- use" bug — item:moveInto is a queued LuaManager action, objectbindings.cpp). Also a reentrancy
-- flag: while set, further take/put/take-all/dispose are ignored so we don't double-queue or
-- close before the first batch lands. Reset on container open/close.
local containerCloseAfterRefresh = false

-- Schedule a post-transfer refresh burst (consumed by onFrame). Resets the throttle
-- so the first refresh waits a full interval, giving the async moveInto time to land.
local function scheduleContainerRefresh()
    containerReexportTicks = 3
    containerRefreshTimer = 0
end

local function containerInventory()
    if not containerObj then return nil end
    local ok, inv = pcall(function()
        if types.Actor.objectIsInstance(containerObj) then
            return types.Actor.inventory(containerObj)
        elseif types.Container.objectIsInstance(containerObj) then
            return types.Container.content(containerObj)
        end
        return nil
    end)
    if ok then return inv end
    return nil
end

-- Find a container item by its instance stack id (tostring(item.id)) — same identity scheme
-- companion_global.findBySid uses, so the sound matches the exact stack being taken.
local function containerItemBySid(sid)
    local inv = containerInventory()
    if not inv then return nil end
    local ok, found = pcall(function()
        for _, it in ipairs(inv:getAll()) do
            if tostring(it.id) == sid then return it end
        end
        return nil
    end)
    if ok then return found end
    return nil
end

-- First item in the open container (for Take All's one-sound-per-batch, matching vanilla
-- container.cpp which plays only the first object's sound, not one per item).
local function firstContainerItem()
    local inv = containerInventory()
    if not inv then return nil end
    local ok, first = pcall(function() return inv:getAll()[1] end)
    if ok then return first end
    return nil
end

local function containerDisplayName(obj)
    local ok, rec = pcall(function() return obj.type.record(obj) end)
    if ok and rec and rec.name and rec.name ~= "" then return rec.name end
    return tostring(obj.recordId)
end

-- Replicate vanilla's ContainerItemModel::onDropItem gate for PUTTING an item INTO a
-- container: block (with the matching vanilla GMST message) when the target is an ORGANIC
-- container, has no capacity, or would overflow its weight capacity. Order + messages mirror
-- the engine exactly: organic -> sContentsMessage2; capacity <= 0 -> sContentsMessage3;
-- current-contents-weight + incoming-weight > capacity -> sContentsMessage3. Only genuine
-- ESM::Container targets are gated — corpses/living NPCs (Actors) have NO put restriction
-- (vanilla `return true`s early for non-containers). capacity = the container record weight
-- limit (types.Container.getCapacity = mBase.mWeight); encumbrance = current contents weight
-- (types.Container.getEncumbrance = store weight). Returns the resolved message to show +
-- block, or nil to allow. This is the authoritative Lua backstop; Kotlin also gates
-- client-side (so no command normally reaches here when blocked). Take is never gated.
local function containerPutBlockMessage(item, count)
    if not (containerObj and types.Container.objectIsInstance(containerObj)) then
        return nil                                   -- corpse / NPC / none → puts unrestricted
    end
    local organic = false
    pcall(function() organic = types.Container.record(containerObj).isOrganic end)
    if organic then return core.getGMST('sContentsMessage2') end
    local capacity = 0
    pcall(function() capacity = types.Container.getCapacity(containerObj) end)
    if capacity <= 0 then return core.getGMST('sContentsMessage3') end
    local encumbrance = 0
    pcall(function() encumbrance = types.Container.getEncumbrance(containerObj) end)
    local itemWeight = 0
    pcall(function()
        local rec = item.type.record(item)
        itemWeight = (rec and rec.weight) or 0
    end)
    if encumbrance + itemWeight * (count or 1) > capacity then
        return core.getGMST('sContentsMessage3')     -- too heavy (vanilla nextafter slack ≈ strict >)
    end
    return nil
end

-- One-time export of the two vanilla GMST strings the Kotlin banner needs for the client-side
-- put gate (organic = sContentsMessage2, capacity/weight = sContentsMessage3). Static, so
-- emit once per session (first container open), guarded by this flag.
local companionGmstExported = false

-- Emit the container's item list. announce=true prints COMPANION_CONTAINER_OPEN first
-- (new session header: name + isCorpse). Re-emits (announce=false) are change-detected
-- against the last batch so an unchanged container prints nothing. Streamed one item
-- per line (4096-byte flush safety), same as the player inventory export.
-- For a LIVING NPC (pickpocket) the native UI hides items the NPC is wearing, so
-- the companion overlay must too. Returns a set of equipped instance-ids to skip,
-- keyed by tostring(item.id) (matches the sid used in itemJson). nil for corpses
-- and plain containers (nothing to filter). types.Actor.getEquipment reads any
-- actor (verified against actor.cpp getAllEquipment(const Object&)); wrapped in
-- pcall so a failure just means "don't filter" rather than an empty overlay.
local function equippedItemIds()
    if containerIsCorpse then return nil end
    if not (containerObj and types.Actor.objectIsInstance(containerObj)) then return nil end
    local ok, eq = pcall(function() return types.Actor.getEquipment(containerObj) end)
    if not ok or not eq then return nil end
    local set = {}
    for _, witem in pairs(eq) do
        if witem then set[tostring(witem.id)] = true end
    end
    return set
end

-- Per-item Sneak-based hiding for a LIVING NPC pickpocket, mirroring OpenMW's
-- PickpocketItemModel: for each non-equipped item, hide it when a fresh roll(0..99)
-- exceeds the player's modified Sneak. Rolled ONCE at open and cached
-- (containerHiddenSids) so items don't flicker across refreshes; nil for corpses and
-- plain containers. math.random is pre-seeded per game launch by the engine
-- (luastate.cpp — randomseed is a no-op there), so we just roll. (Native also skips
-- hiding for a KNOCKED-DOWN actor; that state isn't exposed to Lua, so hiding applies
-- to any living NPC here — a rare edge case.)
local function computeHiddenSids()
    if not containerIsPickpocket then return nil end
    local inv = containerInventory()
    if not inv then return nil end
    local ok, all = pcall(function() return inv:getAll() end)
    if not ok or not all then return nil end
    local sneak = 0
    pcall(function() sneak = types.NPC.stats.skills.sneak(self).modified or 0 end)
    local worn = equippedItemIds()
    local hidden = {}
    for _, item in ipairs(all) do
        local sid = tostring(item.id)
        if not (worn and worn[sid]) and math.random(0, 99) > sneak then
            hidden[sid] = true
        end
    end
    return hidden
end

-- Snapshot the hidden set as an array so it can ride the CompanionContainerTransfer
-- event to the global script — Take All / Dispose skip the same items the display hides.
local function hiddenSidList()
    local list = {}
    if containerHiddenSids then
        for sid, _ in pairs(containerHiddenSids) do list[#list + 1] = sid end
    end
    return list
end

local function exportContainer(force)
    local inv = containerInventory()
    if not inv then return end
    local ok, all = pcall(function() return inv:getAll() end)
    if not ok or not all then return end
    -- Filter out worn items (living NPC) AND items hidden by the Sneak roll; nil sets
    -- = no filtering (corpse/chest).
    local worn = equippedItemIds()
    local shown = {}
    local parts = {}
    for _, item in ipairs(all) do
        local sid = tostring(item.id)
        if not (worn and worn[sid]) and not (containerHiddenSids and containerHiddenSids[sid]) then
            shown[#shown + 1] = item
            parts[#parts + 1] = itemJson(item)
        end
    end
    local batch = table.concat(parts, '\n')
    if not force and batch == lastContainerJson then return end
    lastContainerJson = batch
    -- Always emit OPEN, not just on the first open. The Kotlin side then rebuilds the
    -- session atomically on EVERY refresh, identical to the initial open (the known-
    -- working path): the OPEN branch force-resets the item buffer, so a refresh can't
    -- be corrupted by a stale/partial buffer left behind if an END was ever dropped.
    -- `force` now only bypasses change-detection (the first open); refreshes remain
    -- change-detected so an unchanged container still prints nothing.
    -- One-time: ship the vanilla GMST strings the Kotlin put-gate banner uses (static).
    if not companionGmstExported then
        companionGmstExported = true
        emit(string.format('COMPANION_GMST:{"putOrganic":"%s","putFull":"%s"}',
            jsonEscape(core.getGMST('sContentsMessage2')), jsonEscape(core.getGMST('sContentsMessage3'))))
    end
    -- Put-restriction data for the client-side gate: organic flag + weight capacity (mBase.mWeight).
    -- Container-only (Actors have no put restriction) → organic=false, capacity=-1 (sentinel = no
    -- limit) for corpses/NPCs so the Kotlin gate skips them.
    local organic, capacity = false, -1
    if types.Container.objectIsInstance(containerObj) then
        pcall(function() organic = types.Container.record(containerObj).isOrganic end)
        pcall(function() capacity = types.Container.getCapacity(containerObj) end)
    end
    emit(string.format('COMPANION_CONTAINER_OPEN:{"name":"%s","isCorpse":%s,"pickpocket":%s,"organic":%s,"capacity":%s}',
        jsonEscape(containerDisplayName(containerObj)), tostring(containerIsCorpse),
        tostring(containerIsPickpocket), tostring(organic), tostring(capacity)))
    for _, item in ipairs(shown) do
        emit('COMPANION_CONTAINER_ITEM:' .. itemJson(item))
    end
    emit('COMPANION_CONTAINER_END:' .. #shown)
end

local lastEquipmentStr = nil

local function exportEquipment()
    local equipped = types.Actor.getEquipment(self)
    local parts = {}
    for slot, item in pairs(equipped) do
        local slotName = SLOT_NAMES[slot] or ("slot" .. tostring(slot))
        local sid = stackId(item)
        -- Prefer instance id so Kotlin can match the exact equipped stack;
        -- fall back to recordId so the slot is never empty.
        local slotVal = (sid ~= "") and sid or item.recordId
        table.insert(parts, string.format(
            '"%s":"%s"', slotName, jsonEscape(slotVal)))
    end

    -- Watch the two ring slots for occupancy changes so a ring equipped from the VANILLA menu
    -- also updates recency — otherwise "least recently equipped" would only ever reflect
    -- companion equips and would evict the wrong ring after any vanilla change. Runs before the
    -- change-detection early-return below so it is never skipped.
    for _, rslot in ipairs({ 12, 13 }) do
        local item = equipped[rslot]
        local occupant = nil
        if item then
            local sid = stackId(item)
            occupant = (sid ~= "") and sid or item.recordId
        end
        if occupant ~= ringOccupants[rslot] then
            ringOccupants[rslot] = occupant
            -- Only a slot becoming filled counts as "equipped"; clearing one does not.
            if occupant ~= nil then noteRingEquipped(rslot) end
        end
    end

    local line = 'COMPANION_EQUIPMENT:{' .. table.concat(parts, ',') .. '}'
    if line == lastEquipmentStr then return end
    lastEquipmentStr = line
    emit(line)
end

-- The ammo type a weapon FIRES, or nil if it uses no separate ammo. Mirrors the engine's
-- per-weapon-type `mAmmoType` table (mwmechanics/weapontype.cpp): MarksmanBow -> Arrow,
-- MarksmanCrossbow -> Bolt, and EVERYTHING else -> None.
--
-- MarksmanThrown is the case worth stating explicitly: throwing stars/knives are Marksman-skill
-- ranged weapons, so they look like they should qualify, but the engine gives them ammo type None
-- because a thrown weapon consumes ITSELF from its own stack — there is no ammo slot involved and
-- nothing to count separately. Arrow/Bolt records are likewise not ammo USERS, they are the ammo.
local function weaponAmmoType(weapon)
    if weapon == nil then return nil end
    local ok, wt = pcall(function() return types.Weapon.record(weapon).type end)
    if not ok or wt == nil then return nil end
    local WT = types.Weapon.TYPE
    if wt == WT.MarksmanBow then return WT.Arrow end
    if wt == WT.MarksmanCrossbow then return WT.Bolt end
    return nil
end

local lastAmmoStr = nil

-- The EQUIPPED ammo stack for the HUD's ammo counter: `{"id","count"}`, or `{}` whenever no
-- counter should be shown.
--
-- Deliberately reads the ammo SLOT object (slot 18) and reports that one stack's own `count` —
-- not a sum over every arrow in the pack. A player carrying three kinds of arrow has three
-- separate stacks; only the one in the slot is the one that will actually be loosed, so summing
-- them would report a number the next shot does not draw from.
--
-- Emits `{}` — i.e. no counter — in every case where a count would be misleading:
--   * the equipped weapon fires no ammo (melee, thrown, unarmed, or no weapon at all);
--   * the ammo slot is empty (reachable: firing the last arrow removes the stack and clears it);
--   * the equipped ammo does not MATCH the weapon (also reachable — arrows equip into slot 18
--     regardless of what is in the weapon slot, so longsword+arrows and bow+bolts are both real
--     states). This is the same `ammoType != None && slot occupied && record type == ammoType`
--     test the engine itself applies before letting an attack go through
--     (character.cpp), so the counter is present exactly when a shot is actually possible.
--
-- Change-detected like every other slow-tick export, so it costs one ~40-byte line per actual
-- change (i.e. per shot) rather than five a second. No new tick and no throttle of its own: the
-- count is bounded by how fast a bow can fire, which is far below the 0.2s sampling interval.
local function exportAmmo()
    local str = '{}'
    pcall(function()
        local equipped = types.Actor.getEquipment(self)
        local want = weaponAmmoType(equipped[16])
        if want == nil then return end
        local ammo = equipped[18]
        if ammo == nil or not types.Weapon.objectIsInstance(ammo) then return end
        if types.Weapon.record(ammo).type ~= want then return end
        str = string.format('{"id":"%s","count":%d}',
            jsonEscape(ammo.recordId), ammo.count)
    end)

    if str == lastAmmoStr then return end
    lastAmmoStr = str
    emit('COMPANION_AMMO:' .. str)
end

local lastEquippedChargeStr = nil

-- Enchantment charge of the item in the WEAPON slot (16 = CarriedRight — the item the HUD's
-- equipped-item icon shows), as `{"charge":N,"maxCharge":M}`, or `{}` when no charge meter
-- should be drawn.
--
-- Its own small line rather than a field on the streamed inventory items, for the same reason
-- COMPANION_AMMO is one: enchantment charge REGENERATES continuously (the engine tops every
-- enchanted item in the pack up a little each frame), so carrying it on itemJson would make the
-- inventory batch differ on nearly every tick and defeat exportInventory's change detection —
-- the dominant cost this export path was optimised for. Here a change costs one ~40-byte line.
--
-- Emits `{}` unless the equipped item's enchantment actually CONSUMES charge, i.e. Cast on
-- Strike or Cast on Use. Cast Once (scrolls) is spent whole and Constant Effect never drains, so
-- a meter for either would sit permanently full and say nothing. As with COMPANION_AMMO, the
-- PRESENCE of a payload is the "draw a meter" signal — the app does not re-derive which
-- enchantments are charge-bearing.
--
-- Read from the equipped object itself, so it is per-STACK correct — unlike the spells export's
-- charge, which is keyed by recordId.
local function exportEquippedCharge()
    local str = '{}'
    pcall(function()
        local item = types.Actor.getEquipment(self)[16]
        if item == nil then return end
        local enchId = itemEnchantId(item)
        if not enchId then return end
        local ench = core.magic.enchantments.records[enchId]
        if not ench then return end
        local ENCH = core.magic.ENCHANTMENT_TYPE
        if ench.type ~= ENCH.CastOnStrike and ench.type ~= ENCH.CastOnUse then return end
        local maxCharge = ench.charge or 0
        if maxCharge <= 0 then return end
        local charge = maxCharge
        pcall(function()
            local d = types.Item.itemData(item)
            if d and d.enchantmentCharge ~= nil then charge = d.enchantmentCharge end
        end)
        -- Whole points, matching the spells export so the two can never disagree on screen.
        -- Quantizing also protects the change detection above: the raw value is a float that
        -- creeps up every frame while recharging, which nothing reads that finely.
        str = string.format('{"charge":%d,"maxCharge":%d}',
            math.floor(charge + 0.5), math.floor(maxCharge + 0.5))
    end)

    if str == lastEquippedChargeStr then return end
    lastEquippedChargeStr = str
    emit('COMPANION_EQUIPPED_CHARGE:' .. str)
end

-- Lazy per-questId QUEST NAME lookup from core.dialogue.journal.records.
--
-- This is MWDialogue::Quest::getName() (quest.cpp) exactly: the `questName` property scans the
-- journal dialogue record's infos for the one flagged QS_Name and returns its response, or nil.
-- An EMPTY RESULT IS MEANINGFUL, not a lookup failure -- see exportQuests below.
--
-- THERE IS DELIBERATELY NO FALLBACK TO THE RECORD ID. There used to be one (r.name, the ESM's
-- original id string), and it is what put phantom rows like "Blades Gildan2" / "Book History" in
-- the DS quest list: vanilla's journal window SKIPS a quest with no QS_Name outright ("Morrowind
-- .esm has no quest names, since the quest book was added with Tribunal ... I'm assuming those
-- are not supposed to appear in the quest book" -- journalviewmodel.cpp), so inventing a name for
-- one manufactures a quest the game does not have.
local questNameCache = {}
local journalRecords = nil

local function getQuestName(questId)
    local cached = questNameCache[questId]
    if cached ~= nil then return cached end
    local name = ""
    pcall(function()
        if not journalRecords then
            journalRecords = core.dialogue.journal.records
        end
        local r = journalRecords[questId]
        if r then
            local qn = nil
            pcall(function() qn = r.questName end)
            if qn and qn ~= "" then name = qn end
        end
    end)
    questNameCache[questId] = name
    return name
end

local journalExportedCount = -1
local function exportJournal()
    local ok, err = pcall(function()
        local j = types.Player.journal(self)
        local entries = j.journalTextEntries
        local count = #entries
        if count == journalExportedCount then return end

        emit('COMPANION_JOURNAL_START:' .. count)
        for i = 1, count do
            -- Protect each entry individually so one bad entry can't abort the whole export.
            local ok2, err2 = pcall(function()
                local e = entries[i]
                if not e then return end
                local qid = tostring(e.questId or "")
                local name = getQuestName(qid)
                emit(string.format(
                    'COMPANION_JOURNAL_ENTRY:{"q":"%s","n":"%s","t":"%s","d":%d,"m":%d,"dom":%d}',
                    jsonEscape(qid), jsonEscape(name), jsonEscape(e.text or ""),
                    e.day or 0, e.month or 0, e.dayOfMonth or 0))
            end)
            if not ok2 then
                emit("COMPANION_DEBUG: entry " .. i .. " err=" .. tostring(err2))
            end
        end
        emit('COMPANION_JOURNAL_END:' .. count)
        -- Marked exported only AFTER the closing END is away. The Kotlin side only commits the
        -- batch on END (it buffers from START), so recording the count up-front meant a batch lost
        -- part-way left the app showing the previous journal with the tick convinced it was current
        -- — no retry until the entry count happened to change again. Now a throw anywhere above
        -- leaves the count stale and the next tick redoes the whole export.
        journalExportedCount = count
    end)
    if not ok then
        emit("COMPANION_DEBUG: journal error: " .. tostring(err))
    end
end

-- ===== Quest list export (COMPANION_QUESTS_*) =====
--
-- The DS Quests tab USED TO derive its list from the journal's TEXT ENTRIES, grouping them by
-- questId. That is not where vanilla gets its list from, and it diverged in both directions.
-- This mirrors JournalViewModelImpl::visitQuestNames (journalviewmodel.cpp), which is the whole
-- of vanilla's derivation:
--
--   * THE SOURCE IS journal->getQuests(), NOT the text entries. A quest lands there via
--     getOrStartQuest, which Journal::addEntry AND Journal::setJournalIndex both call -- so a
--     quest advanced by MWScript SetJournalIndex, or whose entries so far carry empty text
--     (addEntry only pushes to mJournal `if (!entry.getText().empty())`), is in vanilla's list
--     with no text entry to its name. Deriving from entries silently dropped those.
--   * A QUEST WITH NO QS_Name IS SKIPPED ENTIRELY. See getQuestName above.
--   * QUESTS ARE IDENTIFIED BY NAME, NOT ID -- "several different quest IDs can end up in the
--     same quest log. A quest log should be considered finished when any quest ID in that log is
--     finished." The dedupe-by-name and the finished-by-name roll-up are done on the KOTLIN side,
--     which needs the id->name mapping anyway to attach journal entries to a row; this export
--     stays raw, one line per quest id.
--
-- HOW THE STARTED SET IS READ. types.Player.quests(player) is the Lua view of getQuests()
-- (mwlua/types/player.cpp), and the old note here claiming quest state is not exposed to Lua was
-- simply looking in the wrong place -- it had been sought on types.Player.journal, which indeed
-- carries only text entries, while the accessor is on types.Player itself.
--
-- BUT ONLY ITS INDEX FORM IS USABLE. That usertype also has a pairs metamethod, which would walk
-- getQuests() directly and be the obvious thing to use here -- except that it returns a bare C++
-- lambda, and sol3 has no pusher for a callable object: unqualified_pusher falls through to
-- as_value_tag and pushes it as plain userdata whose metatable (set_undefined_methods_on) has no
-- __call. So `for id in pairs(types.Player.quests(self))` errors on the first iteration. The
-- sibling journal.topics binding wraps its iterator in sol::as_function for exactly this reason;
-- this one does not. Only `quests[id].started` is documented, and it is what is used below.
--
-- So the walk is inverted: enumerate the game's JOURNAL RECORDS once (immutable game data), keep
-- the ones with a QS_Name, and ask each whether it has started. The result set is identical to
-- filtering getQuests() by name -- a quest is in getQuests() iff it has started -- and it is built
-- on the one binding that is actually contracted.
--
-- Completion is NOT sent here. It already arrives as COMPANION_JOURNAL_FINISHED_* (the native
-- exportFinishedQuests, on demand via CMP:questStatus) and a second source would be one more
-- thing to keep in step.
--
-- Streamed one small line each, per the standing no-unbounded-line rule: the count is the
-- player's started-quest total, which a content mod can push arbitrarily high.

-- Every journal record in the game that carries a QS_Name, {id, name}, built once. The record
-- store is content-file data and cannot change during a session, so this never needs rebuilding
-- -- which is what keeps the per-export cost down to one `started` lookup per candidate.
local namedQuestRecords = nil
local function namedQuestList()
    if namedQuestRecords then return namedQuestRecords end
    local out = {}
    pcall(function()
        if not journalRecords then
            journalRecords = core.dialogue.journal.records
        end
        -- The store answers both integer (1-based, ordinal) and string (by id) indexing; this is
        -- the ordinal form. getQuestName caches, so the QS_Name scan is paid once per record here
        -- and is free for the journal-entry export afterwards.
        for i = 1, #journalRecords do
            local r = journalRecords[i]
            if r then
                local id = r.id
                local name = getQuestName(id)
                if name ~= "" then out[#out + 1] = { id = id, name = name } end
            end
        end
    end)
    -- Sorted by id purely so the change-detection signature below is stable. Display order is the
    -- Kotlin side's business.
    table.sort(out, function(a, b) return a.id < b.id end)
    namedQuestRecords = out
    return out
end

local questsExportedSig = nil
local function exportQuests()
    local ok, err = pcall(function()
        local candidates = namedQuestList()
        local quests = types.Player.quests(self)
        local rows = {}
        for i = 1, #candidates do
            local c = candidates[i]
            local started = false
            pcall(function()
                local q = quests[c.id]
                started = (q ~= nil) and q.started
            end)
            if started then rows[#rows + 1] = c end
        end

        local parts = {}
        for i = 1, #rows do parts[i] = rows[i].id .. "\1" .. rows[i].name end
        local sig = table.concat(parts, "\2")
        if sig == questsExportedSig then return end

        emit('COMPANION_QUESTS_START:' .. #rows)
        for i = 1, #rows do
            emit(string.format('COMPANION_QUEST:{"id":"%s","name":"%s"}',
                jsonEscape(rows[i].id), jsonEscape(rows[i].name)))
        end
        emit('COMPANION_QUESTS_END:' .. #rows)
        -- Recorded only AFTER the closing END is away, for the same reason exportJournal records
        -- its count there: Kotlin buffers from START and commits on END, so a batch lost part-way
        -- must leave this stale and be redone on the next tick.
        questsExportedSig = sig
    end)
    if not ok then
        emit("COMPANION_DEBUG: quests error: " .. tostring(err))
    end
end




-- ===== Combat target export (concept (b): true combat target) =====
--
-- The combat target is reported to us by companion_actor.lua, a NPC,CREATURE-
-- context script that watches each actor's active-Combat AI package and, when
-- it targets the player, sends a `CompanionCombatTarget` event carrying that
-- actor + a health snapshot. A player script cannot read this itself:
-- openmw.interfaces.AI is @context local (AI.getTargets("Combat") reads the
-- attached actor's AI sequence) and the player has no combat AI package — so
-- each actor must report itself. This replaced the old crosshair raycast
-- (concept a) July 2026; see CLAUDE.md "Combat target" and companion_actor.lua.
--
-- The event handler (onCombatTarget below) stores the latest report and refills
-- a short timeout; exportTarget ages that timeout down each slow tick and
-- clears the target once the actor stops reporting (combat ended / unloaded).
local COMBAT_TARGET_TIMEOUT = 3.0  -- clear if no update within this many seconds
local combatTarget = nil           -- { actor = <GameObject>, health = {current,max} }
local combatTargetTimer = 0.0      -- seconds until the stored target is cleared
local targetIsFocused = false      -- true only when combatTarget was set by a
                                   -- player ATTACK (reason='hit'). A focused
                                   -- target owns the bar: ambient reports from
                                   -- OTHER actors and being-hit by OTHER actors
                                   -- cannot displace it (see onPlayerHit).
local lastTargetStr = nil

-- Build the COMPANION_TARGET JSON from the stored combat target. Reads name +
-- health FRESH from the live actor object when possible (so the bar stays
-- current between the actor's ~0.2s reports), falling back to the health
-- snapshot carried in the event. Returns nil when there's nothing to show.
local function targetJson()
    if not combatTarget or not combatTarget.actor then return nil end
    local obj = combatTarget.actor
    local nm = ""
    pcall(function()
        local rec = obj.type.record(obj)
        if rec and rec.name and rec.name ~= "" then nm = rec.name end
    end)
    if nm == "" then nm = obj.recordId or "?" end
    local cur, mx
    pcall(function()
        local hp = types.Actor.stats.dynamic.health(obj)
        cur, mx = hp.current, hp.base
    end)
    if cur == nil and combatTarget.health then
        cur, mx = combatTarget.health.current, combatTarget.health.max
    end
    if cur == nil then return nil end
    return string.format(
        '{"name":"%s","health":{"current":%.1f,"max":%.1f}}',
        jsonEscape(nm), cur, mx)
end

local function exportTarget()
    -- Age out the stored target if the actor script has gone quiet.
    if combatTargetTimer > 0 then
        combatTargetTimer = combatTargetTimer - SLOW_INTERVAL
        if combatTargetTimer <= 0 then
            combatTarget = nil
            combatTargetTimer = 0.0
            targetIsFocused = false
        end
    end
    local str = targetJson() or '{}'
    -- Change-detection: only print when the target or its health changed.
    if str == lastTargetStr then return end
    lastTargetStr = str
    emit('COMPANION_TARGET:' .. str)
end

-- Priority of the three ways the bar's target gets set (highest first):
--   1. player ATTACKS an actor  (onCombatTarget, reason='hit')  → FOCUSED
--   2. player is HIT by an actor (onPlayerHit)                  → weak
--   3. actor's Combat AI targets the player (reason='ai')       → weak, ambient
-- A FOCUSED target (you're actively swinging at it) owns the bar: neither a
-- different enemy's ambient report nor being hit by a different enemy can pull
-- the bar off it. This keeps the display on the enemy you're fighting during a
-- group brawl instead of flicking to whatever fast attacker last chipped you.
-- Focus is only ever set by an attack, and is dropped when the target ages out.
local function sameAsCurrentTarget(actor)
    if not combatTarget or not combatTarget.actor then return false end
    local same = false
    pcall(function() same = (combatTarget.actor.id == actor.id) end)
    return same
end

local function onCombatTarget(data)
    if not data or not data.actor then return end
    if data.reason == 'hit' then
        -- The player attacked this actor: it becomes the FOCUSED target.
        combatTarget = data
        combatTargetTimer = COMBAT_TARGET_TIMEOUT
        targetIsFocused = true
        return
    end
    -- Ambient AI report: seed if empty, or refresh the same actor (preserving
    -- the focus flag); otherwise leave the current target in place.
    if combatTarget == nil then
        combatTarget = data
        combatTargetTimer = COMBAT_TARGET_TIMEOUT
        targetIsFocused = false
    elseif sameAsCurrentTarget(data.actor) then
        combatTarget = data
        combatTargetTimer = COMBAT_TARGET_TIMEOUT
    end
end

-- The player was hit ("Hit" is a local event delivered to the victim — us).
-- Being hit is a WEAK signal: it must NOT drag the bar off the enemy the player
-- is actively attacking (a focused target). So it only seeds/updates when there
-- is no focused target — or when the attacker already IS the current target
-- (it's hitting you back, so just refresh it). It never sets focus itself; only
-- attacking does. This is the "only fire if I don't already have a focused
-- target" rule, and also covers the window before an attacker's own onUpdate
-- tick reports it when you have no target yet.
local function onPlayerHit(data)
    if not (data and data.attacker) then return end
    if targetIsFocused and not sameAsCurrentTarget(data.attacker) then return end
    local hp
    pcall(function()
        local h = types.Actor.stats.dynamic.health(data.attacker)
        hp = { current = h.current, max = h.base }
    end)
    combatTarget = { actor = data.attacker, health = hp }
    combatTargetTimer = COMBAT_TARGET_TIMEOUT
end

-- Player standing: reputation, crime bounty, and faction memberships for the
-- Stats screen. Small payload, single line (a handful of factions at most, well
-- under the 4096-byte stdout-flush limit), change-detected. Verified against
-- OpenMW 0.52 mwlua source:
--   reputation:  types.NPC.stats.reputation(self).current   (stats.cpp:660 — on
--                the NPC stats table, NOT types.Actor)
--   bounty:      types.Player.getCrimeLevel(self)            (player.cpp:425 → int)
--   factions:    types.NPC.getFactions(self)                 (npc.cpp:494 → array of
--                serializeText faction ids)
--   rank:        types.NPC.getFactionRank(self, id)          (npc.cpp:311 → 1-based
--                Lua index, so it indexes .ranks directly)
--   name / rank title: core.factions.records[id].name /
--                core.factions.records[id].ranks[rank].name  (factionbindings.cpp:
--                57/61/100 — ranks is a 1-indexed array; rank from getFactionRank
--                is already 1-based, so ranks[rank] is the matching entry)
local lastPlayerStatusStr = nil
local function exportPlayerStatus()
    local reputation = 0
    pcall(function()
        reputation = math.floor((types.NPC.stats.reputation(self).current or 0) + 0.5)
    end)

    local bounty = 0
    pcall(function() bounty = types.Player.getCrimeLevel(self) or 0 end)

    local factionParts = {}
    pcall(function()
        for _, fid in ipairs(types.NPC.getFactions(self)) do
            local name, rank, rankName = fid, 0, ""
            pcall(function()
                local frec = core.factions.records[fid]
                if frec then
                    if frec.name and frec.name ~= "" then name = frec.name end
                    rank = types.NPC.getFactionRank(self, fid) or 0
                    local rankRec = frec.ranks and frec.ranks[rank]
                    if rankRec and rankRec.name and rankRec.name ~= "" then
                        rankName = rankRec.name
                    end
                end
            end)
            factionParts[#factionParts + 1] = string.format(
                '{"id":"%s","name":"%s","rank":%d,"rankName":"%s"}',
                jsonEscape(fid), jsonEscape(name), rank, jsonEscape(rankName))
        end
    end)

    local str = string.format('{"reputation":%d,"bounty":%d,"factions":[%s]}',
        reputation, bounty, table.concat(factionParts, ','))
    if str == lastPlayerStatusStr then return end
    lastPlayerStatusStr = str
    emit('COMPANION_PLAYER_STATUS:' .. str)
end

-- Door markers for the companion minimap: the teleport doors near the player (interior doors,
-- or doors in nearby exterior cells) with their world position + destination cell name. This is
-- the same data the native map's clickable square markers use (World::getDoorMarkers), but the
-- companion map is zoomed in so the squares are finger-sized. Streamed one per line (a town cell
-- can have many) and change-detected so it only emits on cell transitions. No fog-of-war gating —
-- we show all nearby teleport doors (the companion map has no fog data).
local lastDoorMarkersStr = nil
local function exportDoorMarkers()
    local parts = {}
    pcall(function()
        for _, door in ipairs(nearby.doors) do
            if types.Door.isTeleport(door) then
                local name = ""
                pcall(function()
                    local dc = types.Door.destCell(door)
                    if dc then
                        if dc.name and dc.name ~= "" then
                            name = dc.name
                        elseif dc.region then
                            local reg = core.regions.records[dc.region]
                            if reg and reg.name and reg.name ~= "" then name = reg.name end
                        end
                    end
                end)
                local pos = door.position
                parts[#parts + 1] = string.format('{"x":%.1f,"y":%.1f,"name":"%s"}',
                    pos.x, pos.y, jsonEscape(name))
            end
        end
    end)
    local joined = table.concat(parts, '|')
    if joined == lastDoorMarkersStr then return end
    lastDoorMarkersStr = joined
    emit('COMPANION_DOORMARKER_START:' .. #parts)
    for _, p in ipairs(parts) do
        emit('COMPANION_DOORMARKER_ITEM:' .. p)
    end
    emit('COMPANION_DOORMARKER_END:' .. #parts)
end

-- Play the material/type-specific "pick up" (up) or "put down" (down) UI sound for an item,
-- matching what the native inventory/container/barter windows play. The DS data paths
-- (setEquipment / moveInto / split-teleport) bypass those native windows, which is where the
-- sound normally fires, so we trigger it ourselves. The exact vanilla sound id (e.g.
-- "Item Armor Heavy Up", "Item Weapon Blunt Down") comes from the native binding
-- types.Item.getUpSoundId / getDownSoundId (added in companion-ui-sounds.patch), which returns
-- Class::getUp/DownSoundId(item) — the same per-mwclass mapping vanilla uses. Returns "" if none.
local function playItemSound(item, up)
    if not item then return end
    local ok, err = pcall(function()
        local soundId = up and types.Item.getUpSoundId(item) or types.Item.getDownSoundId(item)
        if soundId and soundId ~= "" then
            ambient.playSound(soundId)
        end
    end)
    if not ok then
        emit("COMPANION_DEBUG: sound error: " .. tostring(err))
    end
end

-- ===== Inbound actions =====

-- Slot lookup for equipping. Numbers are MWWorld::InventoryStore::Slot_* — see the SLOT_NAMES
-- comment at the top of this file; keep the two in sync.
--
-- WHY THIS MATTERS MORE THAN IT LOOKS: a wrong slot number here does NOT fail loudly. The
-- engine's setEquipment (mwlua/types/actor.cpp) silently falls back to the item's first
-- *allowed* slot that it hasn't already marked used, so a wrong number still equips correctly
-- as long as the real slot is free. The mismatch only surfaces once that slot is occupied,
-- where it degrades into a silent no-op. Helmet/amulet/ring were all wrong this way until
-- Jul 2026 (helmet said 12=LeftRing, amulet 13=RightRing, rings 14/15=Amulet/Belt), which is
-- why "equip a second amulet" did nothing while the first one always worked.
local function slotForItem(item, currentEquip)
    if types.Weapon.objectIsInstance(item) then
        local wt = types.Weapon.record(item).type
        local WT = types.Weapon.TYPE
        if wt == WT.Arrow or wt == WT.Bolt then
            return 18
        end
        return 16
    elseif types.Lockpick.objectIsInstance(item) then
        return 16  -- carried_right, used with attack button
    elseif types.Probe.objectIsInstance(item) then
        return 16  -- carried_right, used with attack button
    elseif types.Light.objectIsInstance(item) then
        return 17  -- Slot_CarriedLeft (torches, lanterns). NOTE: must be 17, not 19 —
                   -- setEquipment's loop only iterates slots 0..(Slots-1)=0..18 and
                   -- looks up equipment[slot], so a key of 19 is silently dropped and
                   -- the torch never equips. 17 = InventoryStore::Slot_CarriedLeft.
    elseif types.Armor.objectIsInstance(item) then
        local t = types.Armor.record(item).type
        local AT = types.Armor.TYPE
        local map = {
            [AT.Helmet]=0, [AT.Cuirass]=1, [AT.LPauldron]=3, [AT.RPauldron]=4,
            [AT.Greaves]=2, [AT.Boots]=7, [AT.LGauntlet]=5, [AT.RGauntlet]=6,
            [AT.Shield]=17, [AT.LBracer]=5, [AT.RBracer]=6,
        }
        return map[t]
    elseif types.Clothing.objectIsInstance(item) then
        local t = types.Clothing.record(item).type
        local CT = types.Clothing.TYPE
        if t == CT.Ring then
            -- The only item with TWO valid slots: 12 = Slot_LeftRing, 13 = Slot_RightRing.
            -- Fill whichever is actually free. (The old condition tested currentEquip[14],
            -- which is the AMULET slot, so it never described ring occupancy at all — the
            -- engine's fallback was placing both rings by accident.)
            if currentEquip[12] == nil then return 12 end
            if currentEquip[13] == nil then return 13 end
            -- Both occupied: replace the ring equipped LEAST recently. Returning a real ring
            -- slot here is what makes this a replace rather than a no-op — the slot is allowed
            -- for a ring, so the engine equips into it and unequips the previous occupant.
            -- lastRingSlot is the most recently filled slot, so the other one is the older.
            if lastRingSlot == 12 then return 13 end
            if lastRingSlot == 13 then return 12 end
            -- Recency unknown (both rings already on before the script started tracking).
            -- Fall back to the left ring, matching which slot we fill first when both are free.
            return 12
        end
        local map = {
            [CT.Amulet]=14, [CT.Belt]=15, [CT.Shirt]=8, [CT.Pants]=9, [CT.Skirt]=10,
            [CT.Robe]=11, [CT.Shoes]=7, [CT.LGlove]=5, [CT.RGlove]=6,
        }
        return map[t]
    end
    return nil
end

-- Beast races cannot wear footwear (GitHub issue, Dec 2026). types.Actor.setEquipment bypasses the
-- engine's Class::canBeEquipped, so the DS inventory let an Argonian put on Common Shoes. Returns the
-- GMST the engine would show, or nil when the item is allowed.
--
-- The engine decides from the item's BODY PARTS (PRT_LFoot/PRT_RFoot -> armour sNotifyMessage14,
-- clothing sNotifyMessage15; PRT_Head -> sNotifyMessage13). The Lua Armor/Clothing records expose
-- no parts (verified against mwlua/types/armor.cpp + clothing.cpp), so this goes by TYPE: Boots and
-- Shoes are the only types that carry foot parts in practice. HELMETS cannot be decided here (open
-- and closed helms share Armor.TYPE.Helmet; only the head part tells them apart), so equipItem
-- hands a beast race's helmet to the ENGINE instead -- see beastHelmet below.
-- RaceRecord.isBeast is the ESM::Race::Beast flag (mwlua/racebindings.cpp).
local function playerIsBeast()
    local isBeast = false
    pcall(function()
        local npcRec = types.NPC.record(self)
        local r = npcRec and types.NPC.races.records[npcRec.race]
        isBeast = r ~= nil and r.isBeast == true
    end)
    return isBeast
end

local function beastEquipRefusal(item)
    if not playerIsBeast() then return nil end
    if types.Armor.objectIsInstance(item) then
        if types.Armor.record(item).type == types.Armor.TYPE.Boots then return "sNotifyMessage14" end
    elseif types.Clothing.objectIsInstance(item) then
        if types.Clothing.record(item).type == types.Clothing.TYPE.Shoes then return "sNotifyMessage15" end
    end
    return nil
end

local function equipItem(arg)
    -- arg is preferably a per-stack instance id (from stackId()); fall back to
    -- recordId so old clients still work.
    local found = nil
    for _, item in ipairs(types.Actor.inventory(self):getAll()) do
        if stackId(item) == arg then
            found = item
            break
        end
    end
    if not found then
        -- Fallback: find by recordId (matches first stack when arg is a recordId).
        found = types.Actor.inventory(self):find(arg)
    end
    if not found then
        emit("COMPANION_DEBUG: equip - not found: " .. arg)
        return
    end
    -- A BEAST RACE'S HELMET goes through the engine's own UseItem action (Dec 8 2026, decided after
    -- device test: an Argonian could wear an Iron Helmet from the DS but not natively, while an open
    -- Imperial Chain Coif is legal). ActionEquip runs Class::canBeEquipped, so a closed helm gets the
    -- engine's sNotifyMessage13 refusal and an open one equips, with the native equip sound (hence no
    -- playItemSound here). Narrow on purpose: UseItem cannot UNEQUIP and ignores slotForItem, which is
    -- why every other equip stays on setEquipment (see "Equip vs use sounds" in CLAUDE_LUA.md). A
    -- helmet has one slot and the DS only offers Equip on an unworn item, so neither limit bites.
    -- The global event is deferred, so the exports right after this call can be a tick stale; the
    -- slow tick catches up, as it does for CMP:use.
    if types.Armor.objectIsInstance(found)
        and types.Armor.record(found).type == types.Armor.TYPE.Helmet
        and playerIsBeast() then
        core.sendGlobalEvent('UseItem', { object = found, actor = self.object })
        emit("COMPANION_DEBUG: equip - beast helmet handed to engine UseItem: " .. arg)
        return
    end
    local refusal = beastEquipRefusal(found)
    if refusal then
        -- Shown the way the engine shows it (a transient message on the game screen), with the
        -- engine's own GMST text, then nothing is equipped.
        pcall(function() require('openmw.ui').showMessage(core.getGMST(refusal)) end)
        emit("COMPANION_DEBUG: equip - refused for beast race (" .. refusal .. "): " .. arg)
        return
    end
    local equip = types.Actor.getEquipment(self)
    local slot = slotForItem(found, equip)
    if slot == nil then
        emit("COMPANION_DEBUG: equip - no slot for: " .. arg)
        return
    end
    equip[slot] = found
    types.Actor.setEquipment(self, equip)
    -- Record ring recency immediately rather than waiting for exportEquipment's next slow tick,
    -- so two taps in quick succession don't both see the same stale "most recent" slot and
    -- evict the same ring twice.
    noteRingEquipped(slot)
    playItemSound(found, true)
    emit("COMPANION_DEBUG: equipped " .. arg .. " -> slot " .. slot)
end

local function unequipItem(arg)
    local equip = types.Actor.getEquipment(self)
    local changed = false
    local unequipped = nil  -- the item removed, for its material-specific "put down" sound
    for slot, item in pairs(equip) do
        local sid = stackId(item)
        -- Match by instance id first; fall back to recordId for old clients.
        if sid == arg or (sid == "" and item.recordId == arg) then
            unequipped = item
            equip[slot] = nil
            changed = true
        end
    end
    if changed then
        types.Actor.setEquipment(self, equip)
        playItemSound(unequipped, false)
        emit("COMPANION_DEBUG: unequipped " .. arg)
    else
        emit("COMPANION_DEBUG: unequip - not worn: " .. arg)
    end
end

-- "Use" an item exactly like the native inventory (double-click / drag onto the
-- paper doll): potion → drink, ingredient → eat, apparatus → alchemy menu, repair
-- tool → repair menu. There is NO local :use() binding — the only way to trigger
-- the per-type MWWorld::Action is the stock ItemUsage `UseItem` GLOBAL event
-- (omw/usehandlers.lua → world._runStandardUseAction → WindowManager::useItem →
-- item.class.use()). Its doc explicitly supports "any script": sendGlobalEvent(
-- 'UseItem', {object = item, actor = player}). arg is a per-stack instance id
-- (preferred) or a recordId (fallback), same as equipItem.
local function useItem(arg)
    local found = nil
    for _, item in ipairs(types.Actor.inventory(self):getAll()) do
        if stackId(item) == arg then found = item; break end
    end
    if not found then found = types.Actor.inventory(self):find(arg) end
    if not found then
        emit("COMPANION_DEBUG: use - not found: " .. arg)
        return
    end
    core.sendGlobalEvent('UseItem', { object = found, actor = self.object })
    emit("COMPANION_DEBUG: use " .. arg)
end

-- ===== On-demand item / spell info (CMP:info) =====

local function capitalize(s)
    if not s or s == "" then return s end
    return s:sub(1, 1):upper() .. s:sub(2)
end

local function rangeName(r)
    local R = core.magic.RANGE
    if R then
        if r == R.Self then return "Self"
        elseif r == R.Touch then return "Touch"
        elseif r == R.Target then return "Target" end
    end
    return nil
end

-- Formats a MagicEffectWithParams as "<name> <mag> pts for <dur>s on <range>".
-- Returns (text, harmful). range suffix only when includeRange is true.
local function formatEffect(eff, includeRange)
    local name = magicEffectName(eff) or (eff.id and tostring(eff.id)) or "?"
    pcall(function()
        if eff.affectedAttribute then name = name .. " " .. capitalize(tostring(eff.affectedAttribute)) end
        if eff.affectedSkill then name = name .. " " .. capitalize(tostring(eff.affectedSkill)) end
    end)
    local mn = math.floor((eff.magnitudeMin or 0) + 0.5)
    local mx = math.floor((eff.magnitudeMax or 0) + 0.5)
    local text
    if mn == mx then text = string.format("%s %d pts", name, mn)
    else text = string.format("%s %d-%d pts", name, mn, mx) end
    local dur = eff.duration or 0
    if dur and dur > 0 then text = text .. string.format(" for %ds", math.floor(dur + 0.5)) end
    if includeRange then
        local rn = rangeName(eff.range)
        if rn then text = text .. " on " .. rn end
    end
    local harmful = false
    pcall(function()
        local mrec = core.magic.effects.records[eff.id]
        if mrec and mrec.harmful then harmful = true end
    end)
    return text, harmful
end

local function appendEffectList(effList, out, includeRange)
    pcall(function()
        for _, eff in ipairs(effList or {}) do
            local text, harmful = formatEffect(eff, includeRange)
            table.insert(out, string.format('{"t":"%s","h":%s}',
                jsonEscape(text), harmful and "true" or "false"))
        end
    end)
end

local function appendEnchantEffects(enchantId, out)
    if not enchantId or enchantId == "" then return end
    pcall(function()
        local ench = core.magic.enchantments.records[enchantId]
        if ench and ench.effects then appendEffectList(ench.effects, out, true) end
    end)
end

-- Ingredient alchemy effects with vanilla "reveal" gating: the i-th effect is only shown once
-- Alchemy skill >= fWortChanceValue * i, otherwise it shows as "Unknown" (matches the tooltip).
local function appendIngredientEffects(rec, out)
    local alchemy = 0
    pcall(function() alchemy = types.NPC.stats.skills.alchemy(self).modified end)
    local wort = 15
    pcall(function() wort = core.getGMST("fWortChanceValue") end)
    pcall(function()
        local i = 0
        for _, eff in ipairs(rec.effects or {}) do
            i = i + 1
            if alchemy >= wort * i then
                local text, harmful = formatEffect(eff, false)
                table.insert(out, string.format('{"t":"%s","h":%s}',
                    jsonEscape(text), harmful and "true" or "false"))
            else
                table.insert(out, '{"t":"Unknown","h":false}')
            end
        end
    end)
end

-- Readable weapon type label ("Long Blade, One-Handed" / "Marksman (Bow)" / …) from the record's
-- weapon type enum, for the info popup's "Type" row. Mirrors the vanilla tooltip's skill + handedness.
local WEAPON_TYPE_LABELS = nil
local function weaponTypeStr(rec)
    local label
    pcall(function()
        if WEAPON_TYPE_LABELS == nil then
            local WT = types.Weapon.TYPE
            WEAPON_TYPE_LABELS = {
                [WT.ShortBladeOneHand] = "Short Blade, One-Handed",
                [WT.LongBladeOneHand] = "Long Blade, One-Handed",
                [WT.LongBladeTwoHand] = "Long Blade, Two-Handed",
                [WT.BluntOneHand] = "Blunt, One-Handed",
                [WT.BluntTwoClose] = "Blunt, Two-Handed",
                [WT.BluntTwoWide] = "Blunt, Two-Handed",
                [WT.SpearTwoWide] = "Spear, Two-Handed",
                [WT.AxeOneHand] = "Axe, One-Handed",
                [WT.AxeTwoHand] = "Axe, Two-Handed",
                [WT.MarksmanBow] = "Marksman (Bow)",
                [WT.MarksmanCrossbow] = "Marksman (Crossbow)",
                [WT.MarksmanThrown] = "Thrown",
                [WT.Arrow] = "Arrow",
                [WT.Bolt] = "Bolt",
            }
        end
        label = WEAPON_TYPE_LABELS[rec.type]
    end)
    return label
end

local function fmtNum(n)
    if n == nil then return nil end
    if math.floor(n) == n then return string.format("%d", n) end
    return string.format("%.1f", n)
end

-- Morrowind armor class (Light/Medium/Heavy) is not stored on the record; it's
-- derived by comparing the piece's weight to a per-slot base GMST scaled by the
-- fLightMaxMod / fMedMaxMod multipliers. Mirrors OpenMW's Armor::getEquipmentSkill.
local ARMOR_WEIGHT_GMST = nil
-- The armour rating VANILLA DISPLAYS, which is skill-adjusted rather than the record's base value.
-- Mirrors Armor::getSkillAdjustedArmorRating's engine path:
--     weight == 0  ->  base rating, unscaled (unenchantable "clothing-like" armour)
--     otherwise    ->  baseArmor * <player's governing armour skill> / iBaseArmorSkill
-- The governing skill comes from the same Light/Medium/Heavy classification armorWeightClass
-- already derives for the Weight row's suffix, so the two can never disagree about a piece's class.
-- (The engine first tries a Lua `Combat.getSkillAdjustedArmorRating` interface override and only
-- falls back to this; the stock interface implements this same formula, so replicating the fallback
-- matches an unmodded game. A mod that overrides that interface would diverge here.)
local ARMOR_CLASS_SKILL = { Light = "lightarmor", Medium = "mediumarmor", Heavy = "heavyarmor" }
local function armorRatingFor(rec)
    local base = rec.baseArmor or 0
    if (rec.weight or 0) == 0 then return base end
    local out = base
    pcall(function()
        local cls = armorWeightClass(rec)
        local skillId = cls and ARMOR_CLASS_SKILL[cls]
        if not skillId then return end
        local skill = types.NPC.stats.skills[skillId](self).modified
        local iBase = core.getGMST("iBaseArmorSkill")
        if not skill or not iBase or iBase == 0 then return end
        out = base * skill / iBase
    end)
    return out
end

local function armorWeightClass(rec)
    if ARMOR_WEIGHT_GMST == nil then
        local AT = types.Armor.TYPE
        ARMOR_WEIGHT_GMST = {
            [AT.Helmet] = "iHelmWeight", [AT.Cuirass] = "iCuirassWeight",
            [AT.LPauldron] = "iPauldronWeight", [AT.RPauldron] = "iPauldronWeight",
            [AT.Greaves] = "iGreavesWeight", [AT.Boots] = "iBootsWeight",
            [AT.LGauntlet] = "iGauntletWeight", [AT.RGauntlet] = "iGauntletWeight",
            [AT.LBracer] = "iGauntletWeight", [AT.RBracer] = "iGauntletWeight",
            [AT.Shield] = "iShieldWeight",
        }
    end
    local cls
    pcall(function()
        local gmst = ARMOR_WEIGHT_GMST[rec.type]
        if not gmst then return end
        local iWeight = math.floor(core.getGMST(gmst))
        local lightMax = core.getGMST("fLightMaxMod")
        local medMax = core.getGMST("fMedMaxMod")
        local w = rec.weight or 0
        local epsilon = 0.0005
        if w <= iWeight * lightMax + epsilon then cls = "Light"
        elseif w <= iWeight * medMax + epsilon then cls = "Medium"
        else cls = "Heavy" end
    end)
    return cls
end

local function addRow(rows, k, v)
    if v ~= nil and v ~= "" then
        table.insert(rows, string.format('{"k":"%s","v":"%s"}', jsonEscape(k), jsonEscape(tostring(v))))
    end
end

-- Display name of a MagicEffect's school, resolved the way VANILLA does it.
--
-- ToolTips::createMagicEffectToolTip prints
--   Skill.find(effect->mData.mSchool)->mSchool->mName
-- i.e. the effect's school field is a SKILL id, and the string shown is that skill's MAGIC SCHOOL
-- name -- not the skill id and not the skill's own name. The Lua shape mirrors that exactly:
-- core.stats.Skill.records[<skill id>].school is a MagicSchoolData with a .name.
--
-- The spell branch of exportInfo used to print capitalize(<skill id>) instead, which reads close
-- enough for the vanilla five ("Destruction") to have gone unnoticed, but is the raw id and would
-- diverge outright for a modded school. Both callers now share this (fixed Aug 21 2026).
-- Returns "" when the effect has no school or anything in the chain is missing.
local function schoolName(mrec)
    if not mrec then return "" end
    local skillId = mrec.school
    if not skillId or skillId == "" then return "" end
    local ok, resolved = pcall(function()
        local srec = core.stats.Skill.records[skillId]
        local sch = srec and srec.school
        return sch and sch.name or nil
    end)
    if ok and resolved and resolved ~= "" then return resolved end
    -- Fallback to the old behaviour rather than showing nothing, so a binding change degrades to
    -- a slightly-wrong label instead of a blank row.
    return capitalize(tostring(skillId))
end

local function exportInfo(arg)
    local kind, id = string.match(arg, "^(%a+):(.+)$")
    if not kind or not id then
        emit("COMPANION_DEBUG: info - bad arg: " .. tostring(arg))
        return
    end

    local name, rows, effects = "", {}, {}
    -- Free-text description. MAGIC EFFECTS only -- every other kind leaves it "" and the popup
    -- draws no paragraph.
    local desc = ""
    -- Enchantment charge for the popup's charge bar, mirroring vanilla's "Charges" bar. Emitted
    -- ONLY for the two enchantment types that actually drain (Cast When Strikes / Cast When Used);
    -- vanilla draws no bar for Cast Once or Constant Effect either. Carried on this ON-DEMAND reply
    -- rather than on the streamed item lines on purpose: enchantment charge regenerates every frame,
    -- so putting it on itemJson would break exportInventory's change detection (see
    -- COMPANION_EQUIPPED_CHARGE for the same trade-off). A popup is opened by hand, so a snapshot
    -- taken at open time is exactly right and costs nothing.
    local infoCharge, infoMaxCharge = 0, 0

    if kind == "spell" then
        local rec = core.magic.spells.records[id]
        if not rec then emit("COMPANION_DEBUG: info - spell not found: " .. id); return end
        name = (rec.name and rec.name ~= "" and rec.name) or id
        addRow(rows, "Magicka Cost", fmtNum(rec.cost))
        pcall(function()
            local e1 = rec.effects and rec.effects[1]
            if e1 then
                local mrec = core.magic.effects.records[e1.id]
                if mrec then addRow(rows, "School", schoolName(mrec)) end
            end
        end)
        appendEffectList(rec.effects, effects, true)

    elseif kind == "effect" then
        -- A MAGIC EFFECT record, for the enchanting browse list's R3 / long-press. Mirrors vanilla's
        -- ToolTips::createMagicEffectToolTip, which shows exactly: icon, name, "School: <school>"
        -- and the description. Deliberately NOT the base cost -- vanilla does not show it, and this
        -- popup is held to the same parity rule as the item rows (see FULL VANILLA ROW PARITY).
        local rec = core.magic.effects.records[id]
        if not rec then emit("COMPANION_DEBUG: info - effect not found: " .. id); return end
        name = (rec.name and rec.name ~= "" and rec.name) or id
        local sch = schoolName(rec)
        if sch ~= "" then addRow(rows, "School", sch) end
        desc = rec.description or ""

    elseif kind == "item" then
        local item = nil
        for _, it in ipairs(types.Actor.inventory(self):getAll()) do
            if it.recordId == id then item = it; break end
        end
        if not item then item = types.Actor.inventory(self):find(id) end
        -- Resolve the record. A player item gives both an instance (for live condition) and
        -- a record; a VENDOR's barter item is NOT in the player inventory, so fall back to
        -- probing the item record stores by id so buying-side Info still works (record-level
        -- only — the Condition rows, which need an instance, are omitted). foundType lets the
        -- type checks below work with or without an instance.
        local rec, foundType = nil, nil
        if item then
            local okr; okr, rec = pcall(function() return item.type.record(item) end)
            if okr and rec then foundType = item.type else rec = nil end
        end
        if not rec then
            for _, ty in ipairs({ types.Weapon, types.Armor, types.Clothing, types.Potion,
                                  types.Ingredient, types.Lockpick, types.Probe, types.Book,
                                  types.Apparatus, types.Repair, types.Light, types.Miscellaneous }) do
                local ok, r = pcall(function() return ty.records[id] end)
                if ok and r then rec = r; foundType = ty; break end
            end
        end
        if not rec then emit("COMPANION_DEBUG: info - no record: " .. id); return end
        local function isType(ty) return foundType == ty or (item ~= nil and ty.objectIsInstance(item)) end
        name = (rec.name and rec.name ~= "" and rec.name) or id

        -- Remaining USES for lockpicks/probes/repair hammers: a bare count, which is what vanilla
        -- shows (getItemHealth), NOT the current/max pair Condition uses. A pristine item has no
        -- stored condition, so it reads as full; a vendor item has no instance at all, likewise.
        local function usesLeft(maxCondition)
            if not maxCondition or maxCondition <= 0 then return nil end
            local cur = maxCondition
            if item then
                pcall(function()
                    local data = types.Item.itemData(item)
                    if data and data.condition ~= nil then cur = data.condition end
                end)
            end
            return string.format("%d", math.floor(cur + 0.5))
        end

        -- Instance condition (current / max), not the record's max health. nil when there is
        -- no instance (vendor items), which omits the Condition row.
        local function condStr(maxHealth)
            if not maxHealth or maxHealth <= 0 or not item then return nil end
            local cur = maxHealth
            pcall(function()
                local data = types.Item.itemData(item)
                if data and data.condition ~= nil then cur = data.condition end
            end)
            return string.format("%d / %d", math.floor(cur + 0.5), math.floor(maxHealth + 0.5))
        end

        -- Weight, with an armor class suffix for armor pieces, e.g. "16 (Heavy)".
        local weightStr = fmtNum(rec.weight)
        if weightStr and isType(types.Armor) then
            local cls = armorWeightClass(rec)
            if cls then weightStr = weightStr .. " (" .. cls .. ")" end
        end
        -- Type-specific stat rows FIRST (vanilla tooltip order), then Weight/Value LAST. Enchantment
        -- is NOT emitted here — it rides the streamed item exports (itemJson "ench") and the popup
        -- renders it from local state, so `effects` here carries only intrinsic potion/ingredient
        -- alchemy effects (avoids showing enchant effects twice).
        -- ROWS ARE VANILLA-PARITY, per class, in vanilla's order (mwclass/*.cpp getToolTipInfo).
        -- Verified against the engine Aug 19 2026. Three "verbose" settings gate rows and ALL THREE
        -- ship false (engine default AND app/settings.fallback.cfg), so their rows are simply absent
        -- here rather than conditional -- Lua cannot read engine settings, so if any is ever turned
        -- on, vanilla will show a row we do not:
        --   show melee info        -> weapon Reach + Attack Speed   (we used to show these ALWAYS)
        --   show projectile damage -> ammo Type + damage
        --   show effect duration   -> light Duration
        if isType(types.Weapon) then
            -- AMMO (arrows/bolts) gets NO type and NO damage row: vanilla wraps both in
            -- `weaponClass != Ammo || show projectile damage`, so by default an arrow tooltip is
            -- just condition/weight/value.
            local cls = weaponClass(rec.type)
            if cls ~= "ammo" then
                addRow(rows, "Type", weaponTypeStr(rec))
                local function dmgRow(label, mn, mx)
                    addRow(rows, label, string.format("%d-%d",
                        math.floor((mn or 0) + 0.5), math.floor((mx or 0) + 0.5)))
                end
                if cls == "melee" then
                    dmgRow("Chop", rec.chopMinDamage, rec.chopMaxDamage)
                    dmgRow("Slash", rec.slashMinDamage, rec.slashMaxDamage)
                    dmgRow("Thrust", rec.thrustMinDamage, rec.thrustMaxDamage)
                elseif cls == "thrown" then
                    dmgRow("Damage", (rec.chopMinDamage or 0) * 2, (rec.chopMaxDamage or 0) * 2)
                else
                    dmgRow("Damage", rec.chopMinDamage, rec.chopMaxDamage)
                end
            end
            addRow(rows, "Condition", condStr(rec.health))
        elseif isType(types.Armor) then
            -- SKILL-ADJUSTED rating, as vanilla shows (Armor::getSkillAdjustedArmorRating):
            -- baseArmor * <governing armor skill> / iBaseArmorSkill, with a weightless piece
            -- reporting its base rating unscaled. The raw baseArmor shown here before is a
            -- different number from the one the game puts on screen.
            addRow(rows, "Armor Rating", fmtNum(armorRatingFor(rec)))
            addRow(rows, "Condition", condStr(rec.health))
        elseif isType(types.Potion) then
            appendEffectList(rec.effects, effects, false)
        elseif isType(types.Ingredient) then
            appendIngredientEffects(rec, effects)
        elseif isType(types.Lockpick) or isType(types.Probe) or isType(types.Repair) then
            -- Vanilla order is Uses then Quality, and Uses is the REMAINING count on its own
            -- (getItemHealth), not a current/max pair like Condition.
            addRow(rows, "Uses", usesLeft(rec.maxCondition))
            addRow(rows, "Quality", fmtNum(rec.quality))
        elseif isType(types.Apparatus) then
            addRow(rows, "Quality", fmtNum(rec.quality))
        end
        -- Clothing, Book, Light and Miscellaneous intentionally have NO rows of their own --
        -- vanilla shows weight and value and nothing else for all four. In particular:
        --   * no "Enchant Pts" anywhere (NO vanilla tooltip shows enchant capacity; it used to be
        --     emitted here for weapons, armour and clothing);
        --   * no "Skill" row on skill books (vanilla never shows which skill a book teaches).
        -- Charge snapshot for the bar (see infoCharge above). Instance charge when we have the
        -- item; for a vendor's item there is no instance, and vanilla treats that same -1 case as
        -- "full", so max is the right fallback rather than 0.
        pcall(function()
            local enchId = rec.enchant
            if not enchId or enchId == "" then return end
            local ench = core.magic.enchantments.records[enchId]
            if not ench then return end
            local ET = core.magic.ENCHANTMENT_TYPE
            if ench.type ~= ET.CastOnStrike and ench.type ~= ET.CastOnUse then return end
            local maxC = ench.charge or 0
            if maxC <= 0 then return end
            local cur = maxC
            if item then
                local d = types.Item.itemData(item)
                if d and d.enchantmentCharge ~= nil then cur = d.enchantmentCharge end
            end
            infoCharge, infoMaxCharge = math.floor(cur + 0.5), math.floor(maxC + 0.5)
        end)
        -- Weight (with armor-class suffix for armor) and Value LAST, matching the vanilla tooltip.
        addRow(rows, "Weight", weightStr)
        addRow(rows, "Value", fmtNum(rec.value))
    else
        emit("COMPANION_DEBUG: info - unknown kind: " .. tostring(kind))
        return
    end

    emit(string.format(
        'COMPANION_INFO:{"name":"%s","rows":[%s],"effects":[%s],"charge":%d,"maxCharge":%d,"desc":"%s"}',
        jsonEscape(name), table.concat(rows, ','), table.concat(effects, ','), infoCharge, infoMaxCharge,
        jsonEscape(desc)))
end

-- =============================== Developer Tools ===============================
-- Cheats / test helpers behind the companion's "Developer mode" option (CMP:dev_*).
--
-- These deliberately use ordinary Lua APIs rather than raw console commands. Every stat setter
-- in mwlua/stats.cpp calls ObjectVariant::asSelfObject(), which throws for a global-script
-- object ("Allowed only in local scripts for 'openmw.self'") — so the stat writes MUST live
-- here in the player script, not in companion_global.lua. The one thing Lua genuinely cannot do
-- from this context is delegated: item creation (world.createObject is global-only →
-- CompanionDevGiveItems). There is no raw-console-command channel and deliberately so.
--
-- Every dev action now lands here; nothing is intercepted natively. The sole exception used to be
-- dev_resurrect (MechanicsManager::resurrect has no Lua binding), removed Aug 11 2026 — it needed
-- the game paused to reach, and that interaction left the session broken afterwards.
--
-- Stat writes are DELAYED (cached and applied at the end of the frame, see SelfObject::cacheStat),
-- so a read immediately after a write still returns the old value. Nothing here depends on that.

-- Two gold amounts, not one, because they answer different test questions: 10,000 is a plausible
-- wealthy-player purse (merchant gold limits still bite, prices still mean something), while
-- 100,000 exists to push six-digit values through the gold display, barter and encumbrance.
-- Both are additive per press, like every other dev give.
-- 1,000 and 5,000 (Sep 25 2026) are early-game purses: enough for a few purchases or a training
-- session without making money meaningless.
local DEV_GOLD_AMOUNTS = { gold1k = 1000, gold5k = 5000, gold10k = 10000, gold = 100000 }
local DEV_MAX_VITAL = 99999
-- How much the attribute / skill buttons ADD per press. Deliberately additive rather than a set-to
-- ceiling: pressing repeatedly keeps stacking, which is what makes the buttons useful for pushing a
-- character far past vanilla limits to test UI at extreme values. 100 is vanilla's ordinary cap, so
-- one press on a fresh character lands roughly there and behaves like the old "max" button did.
-- Nothing clamps this — MWMechanics::AttributeValue::setBase is a plain assignment and the Lua
-- binding calls it directly — so values well above 100 stick.
local DEV_STAT_INCREMENT = 100
-- Floor for the three set-to-a-number cheats (level, one attribute, one skill). 1 rather than 0: a
-- level of 0 breaks every level formula, and an attribute or skill of 0 is not a state the game can
-- reach. There is deliberately NO ceiling, for the same reason DEV_STAT_INCREMENT stacks without
-- one -- testing how the UI copes with values far past vanilla's limits is half the point.
local DEV_SET_MIN = 1
-- NpcStats::getLevelupAttributeMultiplier does min(10, count) to pick iLevelUp<NN>Mult, so 10 is
-- the top tier (x5 in vanilla). Without this every attribute on the level-up screen reads x1.
local DEV_SKILL_INCREASES = 10
-- How many spells each of the two magic buttons grabs, and how many items the bulk button adds.
-- Clock settings for the two time-of-day buttons. Midday and late evening, i.e. unambiguously
-- lit and unambiguously dark — these exist mainly to exercise lighting-dependent behaviour such
-- as adaptive dimming, so the two ends matter more than the exact hours.
local DEV_DAY_HOUR = 12
local DEV_NIGHT_HOUR = 22
local DEV_SPELLKIT_PER_SCHOOL = 2
-- 24 (was 12, doubled Oct 29 2026) to fill the native HUD's effects box when testing what it
-- collides with, e.g. the Single Screen quick slot row.
local DEV_STACK_EFFECT_COUNT = 24
local DEV_BULK_PER_TYPE = 6

-- Change-detected god-mode / noclip state for the options pills. Both are real ENGINE flags
-- (not preferences), so they can also be changed from the console or by another mod — polling
-- them on the slow tick is what keeps the pills honest. Costs nothing when nothing changes.
local lastDevState = nil
local function exportDevState()
    if not debugApi then return end
    local god, noclip = false, false
    pcall(function() god = debugApi.isGodMode() and true or false end)
    -- Reported as noclip (the button's wording) = the INVERSE of collision being enabled.
    pcall(function() noclip = (not debugApi.isCollisionEnabled()) and true or false end)
    local line = (god and "1" or "0") .. "|" .. (noclip and "1" or "0")
    if line ~= lastDevState then
        lastDevState = line
        emit("COMPANION_DEV_STATE:" .. line)
    end
end

-- Hand a list of { id = recordId, count = n } to the global script, which owns world.createObject
-- + moveInto (both global-only). Same shape as the existing drop / container-transfer events.
local function devGiveItems(items)
    if #items == 0 then
        emit("COMPANION_DEBUG: dev give - nothing to add")
        return
    end
    core.sendGlobalEvent('CompanionDevGiveItems', { actor = self.object, items = items })
    emit("COMPANION_DEBUG: dev give " .. #items .. " item stack(s)")
end

-- Pick up to `perGroup` record ids per group from a record store, using `groupOf(rec)` to bucket
-- and `accept(rec)` to filter. Records are chosen by their properties at runtime rather than from
-- a hardcoded id list: a wrong id would silently add nothing, and hardcoding also breaks on any
-- load order whose base game is not plain Morrowind.esm.
local function devPickRecords(store, accept, groupOf, perGroup, limit)
    local picked, counts, total = {}, {}, 0
    local ok = pcall(function()
        for _, rec in ipairs(store) do
            if total >= (limit or math.huge) then break end
            if (not accept) or accept(rec) then
                local group = groupOf and groupOf(rec) or ""
                if group ~= nil then
                    counts[group] = counts[group] or 0
                    if counts[group] < perGroup then
                        counts[group] = counts[group] + 1
                        total = total + 1
                        picked[#picked + 1] = rec
                    end
                end
            end
        end
    end)
    if not ok then return {} end
    return picked
end

-- Learnable spells (not powers/abilities/diseases), grouped by the school of their first effect,
-- cheapest first within each school so the kit is actually castable at low level.
local function devSpellCandidates()
    local spells = {}
    pcall(function()
        for _, rec in ipairs(core.magic.spells.records) do
            if rec.type == core.magic.SPELL_TYPE.Spell and rec.effects and rec.effects[1] then
                spells[#spells + 1] = rec
            end
        end
    end)
    table.sort(spells, function(a, b)
        local ca, cb = a.cost or 0, b.cost or 0
        if ca ~= cb then return ca < cb end
        return tostring(a.id) < tostring(b.id)
    end)
    return spells
end

local function devSchoolOf(rec)
    local school = nil
    pcall(function() school = rec.effects[1].effect.school end)
    return school and tostring(school) or "other"
end

local function devAddSpellKit()
    local known = {}
    pcall(function()
        for _, s in ipairs(types.Actor.spells(self)) do known[tostring(s.id)] = true end
    end)
    local added = 0
    local counts = {}
    for _, rec in ipairs(devSpellCandidates()) do
        local id = tostring(rec.id)
        local school = devSchoolOf(rec)
        counts[school] = counts[school] or 0
        if not known[id] and counts[school] < DEV_SPELLKIT_PER_SCHOOL then
            counts[school] = counts[school] + 1
            if pcall(function() types.Actor.spells(self):add(id) end) then added = added + 1 end
        end
    end
    exportSpells()
    emit("COMPANION_DEBUG: dev spell kit added " .. added .. " spell(s)")
end

-- Stack a pile of DIFFERENT active effects, for testing the effects summary / dropdown with
-- realistic volume. activeSpells:add applies the effect directly — no magicka cost, no fail
-- chance, no VFX — which is what makes it deterministic where repeated real casts are not.
-- Only spells whose first effect actually LASTS are usable: the API docs warn that an effect
-- with no duration expires instantly (that is what rules out abilities/instant damage here).
local function devStackEffects()
    local added = 0
    -- One spell per distinct first effect (effect id + its attribute/skill). Several cheap spells
    -- share an effect, and the HUD shows ONE icon per effect, so without this the count overstated
    -- how full the effects box gets.
    local seen = {}
    for _, rec in ipairs(devSpellCandidates()) do
        if added >= DEV_STACK_EFFECT_COUNT then break end
        local dur, harmful, key = 0, true, nil
        pcall(function()
            local eff = rec.effects[1]
            dur = eff.duration or 0
            harmful = eff.effect.harmful and true or false
            key = tostring(eff.id) .. "|" .. tostring(eff.affectedAttribute) .. "|" .. tostring(eff.affectedSkill)
        end)
        -- Beneficial + lasting only, so the test pile can't kill the player it is testing on.
        if dur > 0 and not harmful and key and not seen[key] then
            seen[key] = true
            -- effects indexes are 0-BASED here (they index the record's effect list directly via
            -- .at(index) in magicbindings.cpp), unlike most OpenMW Lua list APIs.
            local ok = pcall(function()
                types.Actor.activeSpells(self):add({
                    id = tostring(rec.id), effects = { 0 }, stackable = true,
                })
            end)
            if ok then added = added + 1 end
        end
    end
    exportActiveEffects()
    emit("COMPANION_DEBUG: dev stacked " .. added .. " active effect(s)")
end

-- Enchanted ring + amulet pair, a torch, and one item per remaining equipment-slot family —
-- the shapes the inventory/HUD code paths special-case (enchant backdrop, charge meter, the
-- two-ring slot logic, carried-left light).
local function devRegressionKit()
    local items = {}
    local function addAll(recs, count)
        for _, rec in ipairs(recs) do items[#items + 1] = { id = tostring(rec.id), count = count or 1 } end
    end

    local T = types.Clothing.TYPE
    local enchanted = function(rec) return rec.enchant ~= nil and rec.enchant ~= "" end
    -- One enchanted ring and one enchanted amulet (grouped by clothing type, one each).
    addAll(devPickRecords(types.Clothing.records,
        function(rec) return enchanted(rec) and (rec.type == T.Ring or rec.type == T.Amulet) end,
        function(rec) return rec.type end, 1))
    -- Torch / lantern (carried_left, and the only item type with a burn-time condition).
    addAll(devPickRecords(types.Light.records, nil, function() return "light" end, 1))
    -- One armour piece per slot family, one weapon, plus shirt/pants for the clothing slots.
    addAll(devPickRecords(types.Armor.records, nil, function(rec) return rec.type end, 1))
    addAll(devPickRecords(types.Weapon.records, nil, function(rec) return rec.type end, 1))
    addAll(devPickRecords(types.Clothing.records,
        function(rec) return rec.type == T.Shirt or rec.type == T.Pants or rec.type == T.Shoes end,
        function(rec) return rec.type end, 1))
    devGiveItems(items)
end

-- A larger varied spread for inventory stress-testing (scrolling, sorting, category tabs).
local function devBulkItems()
    local items = {}
    local function addAll(recs, count)
        for _, rec in ipairs(recs) do items[#items + 1] = { id = tostring(rec.id), count = count or 1 } end
    end
    addAll(devPickRecords(types.Potion.records, nil, function() return "potion" end, DEV_BULK_PER_TYPE), 5)
    addAll(devPickRecords(types.Ingredient.records, nil, function() return "ingredient" end, DEV_BULK_PER_TYPE), 10)
    addAll(devPickRecords(types.Book.records, nil, function() return "book" end, DEV_BULK_PER_TYPE))
    addAll(devPickRecords(types.Miscellaneous.records, nil, function() return "misc" end, DEV_BULK_PER_TYPE), 3)
    addAll(devPickRecords(types.Weapon.records, nil, function(rec) return rec.type end, 1))
    addAll(devPickRecords(types.Armor.records, nil, function(rec) return rec.type end, 1))
    addAll(devPickRecords(types.Apparatus.records, nil, function() return "apparatus" end, 2))
    addAll(devPickRecords(types.Lockpick.records, nil, function() return "lockpick" end, 2))
    addAll(devPickRecords(types.Probe.records, nil, function() return "probe" end, 2))
    addAll(devPickRecords(types.Repair.records, nil, function() return "repair" end, 2))
    devGiveItems(items)
end

-- ---------------------------------------------------------------------------------------------
-- Enchanting test kit (three buttons). Enchanting branches on more record properties than any
-- other DS screen -- five item categories with different cast-type cycling rules, seven
-- range/slider combinations, and a duplicate rule that behaves differently for skill/attribute
-- effects -- and none of that is reachable on an ordinary low-level character. Every record here
-- is chosen by its PROPERTIES at runtime rather than from a hardcoded id list, for the same reason
-- devPickRecords does: a wrong id silently adds nothing, and hardcoded ids break on any load order
-- whose base game is not plain Morrowind.esm.

-- How many soul gems the kit tries to add.
local DEV_SOULGEM_KINDS = 3

-- Soul gem RECORDS. MWClass::Miscellaneous::isSoulGem is a RefId PREFIX test --
-- `getRefId().startsWith("misc_soulgem")` -- not a record flag, so this mirrors the engine's own
-- (only) definition rather than guessing. NOTE the enchanting soul picker does not actually
-- require this: Filter_OnlyChargedSoulstones accepts ANY Miscellaneous carrying a valid soul. Real
-- gems are used anyway so the kit looks like something a player could have.
local function devSoulGemRecords()
    local gems = {}
    pcall(function()
        for _, rec in ipairs(types.Miscellaneous.records) do
            local id = tostring(rec.id)
            if string.sub(id, 1, 12) == "misc_soulgem" then gems[#gems + 1] = rec end
        end
    end)
    table.sort(gems, function(a, b) return tostring(a.id) < tostring(b.id) end)
    return gems
end

-- Pick creature souls by STRENGTH. The number that matters everywhere in enchanting is the
-- creature's own mData.mSoul (exposed as `soulValue`): Enchanting::getGemCharge() reads the SOUL's
-- value, NOT the gem's capacity, so a petty soul in a grand gem still charges as petty.
--
-- The threshold is read live from iSoulAmountForConstantEffect rather than assuming vanilla's 400,
-- because that GMST is what nextCastStyle() actually compares against and a mod can move it.
local function devPickSouls()
    local threshold = 400
    pcall(function() threshold = core.getGMST("iSoulAmountForConstantEffect") or 400 end)

    local souls = {}
    pcall(function()
        for _, rec in ipairs(types.Creature.records) do
            local v = rec.soulValue or 0
            if v > 0 then souls[#souls + 1] = { id = tostring(rec.id), value = v, name = rec.name } end
        end
    end)
    if #souls == 0 then return {}, threshold end
    table.sort(souls, function(a, b)
        if a.value ~= b.value then return a.value < b.value end
        return a.id < b.id
    end)

    -- WEAKEST: the low-charge end.
    local weak = souls[1]
    -- POWERFUL: the SMALLEST soul at or above the threshold, so it proves the threshold rather than
    -- blowing past it -- a soul of 400 unlocking Constant Effect is the actual thing being tested.
    -- Falls back to the strongest available if nothing in this load order reaches it.
    local powerful = nil
    for _, s in ipairs(souls) do
        if s.value >= threshold then powerful = s break end
    end
    powerful = powerful or souls[#souls]
    -- MID: whichever soul sits closest to half the threshold, for ordinary variety.
    local mid, bestGap = souls[1], math.huge
    for _, s in ipairs(souls) do
        local gap = math.abs(s.value - threshold / 2)
        if gap < bestGap then mid, bestGap = s, gap end
    end

    return { weak, mid, powerful }, threshold
end

local function devSoulGemKit()
    local gems = devSoulGemRecords()
    if #gems == 0 then
        emit("COMPANION_DEBUG: dev soul gems - no misc_soulgem records found")
        return
    end
    local souls, threshold = devPickSouls()
    if #souls == 0 then
        emit("COMPANION_DEBUG: dev soul gems - no creature records with a soul value")
        return
    end

    -- One entry per soul, each count = 1: a soul is per-instance CellRef state, so gems carrying
    -- different souls must be separate objects. Gem records are cycled so the three are visually
    -- distinct; if fewer gem records exist than souls, the first is reused (harmless -- the gem
    -- record contributes nothing but the icon and the name).
    local items = {}
    local summary = {}
    for i, soul in ipairs(souls) do
        if i > DEV_SOULGEM_KINDS then break end
        local gem = gems[math.min(i, #gems)]
        items[#items + 1] = { id = tostring(gem.id), count = 1, soul = soul.id }
        summary[#summary + 1] = (soul.name or soul.id) .. "=" .. soul.value
    end
    devGiveItems(items)
    emit("COMPANION_DEBUG: dev soul gems " .. table.concat(summary, ", ")
        .. " (constant-effect threshold " .. threshold .. ")")
end

-- One item per category the cast-type state machine treats differently, so every branch of
-- Enchanting::nextCastStyle()'s table can be reached:
--   armour / clothing -> When Used <-> Constant Effect (Constant only with a powerful soul)
--   melee weapon      -> When Strikes -> When Used -> (Constant) -> When Strikes
--   bow / crossbow    -> When Used only (+ Constant with a powerful soul); When Strikes unreachable
--   ammo / thrown     -> When Strikes only, never Constant
--   scroll            -> Cast Once only, no cycling
--
-- Everything is filtered to be ELIGIBLE in the first place: SortFilterItemModel's
-- Filter_OnlyEnchantable rejects anything already enchanted, and accepts a Book only when it is a
-- scroll. enchantCapacity > 0 is required as well -- a zero-capacity item is technically eligible
-- but gives "Enchantment 0 / 0", which tests nothing.
local function devEnchantItemKit()
    local items = {}
    local missing = {}
    local function unenchanted(rec)
        return (rec.enchant == nil or rec.enchant == "") and (rec.enchantCapacity or 0) > 0
    end
    local function take(label, recs)
        if recs[1] then items[#items + 1] = { id = tostring(recs[1].id), count = 1 }
        else missing[#missing + 1] = label end
    end

    local WT = types.Weapon.TYPE
    local meleeTypes = {
        [WT.ShortBladeOneHand] = true, [WT.LongBladeOneHand] = true, [WT.LongBladeTwoHand] = true,
        [WT.BluntOneHand] = true, [WT.BluntTwoClose] = true, [WT.BluntTwoWide] = true,
        [WT.SpearTwoWide] = true, [WT.AxeOneHand] = true, [WT.AxeTwoHand] = true,
    }
    local rangedTypes = { [WT.MarksmanBow] = true, [WT.MarksmanCrossbow] = true }
    -- MarksmanThrown sits with Arrow/Bolt here because nextCastStyle groups them: its weapon CLASS
    -- is Thrown, which is excluded from Constant Effect alongside Ammo.
    local ammoTypes = { [WT.Arrow] = true, [WT.Bolt] = true, [WT.MarksmanThrown] = true }

    take("armour", devPickRecords(types.Armor.records, unenchanted, function() return "armor" end, 1))
    -- Clothing is the same branch as armour in nextCastStyle, but included separately so an
    -- edge case in one would not be hidden by the other passing.
    take("clothing", devPickRecords(types.Clothing.records, unenchanted, function() return "clothing" end, 1))
    take("melee weapon", devPickRecords(types.Weapon.records,
        function(rec) return unenchanted(rec) and meleeTypes[rec.type] end,
        function() return "melee" end, 1))
    take("bow/crossbow", devPickRecords(types.Weapon.records,
        function(rec) return unenchanted(rec) and rangedTypes[rec.type] end,
        function() return "ranged" end, 1))
    -- Ammo comes as a stack: a thrown weapon or arrow is enchanted in bulk, and getEnchantItemsCount
    -- only has something to count when more than one is carried.
    local ammo = devPickRecords(types.Weapon.records,
        function(rec) return unenchanted(rec) and ammoTypes[rec.type] end,
        function() return "ammo" end, 1)
    if ammo[1] then items[#items + 1] = { id = tostring(ammo[1].id), count = 20 }
    else missing[#missing + 1] = "ammo/thrown" end
    -- A SCROLL specifically, not an ordinary book: Filter_OnlyEnchantable rejects a Book unless
    -- isScroll. Most vanilla scrolls already CARRY an enchantment (that is what makes them
    -- castable), which the same filter also rejects — so an unenchanted one may genuinely not
    -- exist in this load order. Reported rather than substituted, so an empty scroll row reads as
    -- "none exists" instead of looking like a bug in the picker.
    take("unenchanted scroll", devPickRecords(types.Book.records,
        function(rec) return rec.isScroll and unenchanted(rec) end,
        function() return "scroll" end, 1))

    devGiveItems(items)
    if #missing > 0 then
        emit("COMPANION_DEBUG: dev enchant items - none found for: " .. table.concat(missing, ", "))
    end
end

-- Teach spells chosen so their EFFECTS populate the Magic Effects browse list with the full spread
-- of range / slider combinations.
--
-- The browse list is the union of every effect appearing in any ST_Spell the player knows, filtered
-- to AllowEnchanting -- so what is taught is a spell, but what is being selected for is an EFFECT.
-- Each case below is matched against the MagicEffect record's own flags (onSelf / onTouch /
-- onTarget / hasMagnitude / hasDuration / hasSkill / hasAttribute, all exposed on
-- core.magic.effects.records), which is exactly what the editor's visibility rules read.
local function devMagicCraftSpellKit()
    local cases = {
        -- Self-only, no magnitude, no duration -> the editor shows the Range control and NOTHING
        -- else. This is the Almsivi Intervention shape.
        { name = "self/no-mag/no-dur", test = function(e)
            return e.onSelf and not e.onTouch and not e.onTarget
                and not e.hasMagnitude and not e.hasDuration
        end },
        -- Touch+Target with NO Self -> the one combination whose opening range diverges from vanilla.
        { name = "touch+target", test = function(e)
            return not e.onSelf and e.onTouch and e.onTarget
        end },
        -- Duration but no Area: Area is keyed to the RANGE, not to a flag, so "no area" means an
        -- effect that can sit at Self.
        { name = "self+duration", test = function(e)
            return e.onSelf and e.hasDuration and not e.hasSkill and not e.hasAttribute
        end },
        -- Reaches a non-Self range, so the Area slider appears.
        { name = "area-capable", test = function(e)
            return (e.onTouch or e.onTarget) and e.hasMagnitude
        end },
        -- The two that bypass the duplicate check entirely and open the extra selector popup first.
        { name = "target-skill", test = function(e) return e.hasSkill end },
        { name = "target-attribute", test = function(e) return e.hasAttribute end },
    }

    -- BOTH crafting screens are served by ONE kit, because EffectEditorBase::startEditing is
    -- literally the same function for both: the same known-ST_Spell pool, the same dedupe, the same
    -- name sort -- the ONLY difference is
    --     requiredFlags = (mType == Spellmaking) ? AllowSpellmaking : AllowEnchanting
    -- so an effect carrying one flag but not the other appears on one screen and is invisible on
    -- the other. Teaching a spell for one screen therefore guarantees nothing about the other, and
    -- which effects carry which flag is content-defined (both are "originally modifiable" flags in
    -- loadmgef.hpp, so a mod can move them) -- it is not something to hardcode a table for.
    local flags = {
        { name = "enchant", test = function(e) return e.allowsEnchanting and true or false end },
        { name = "spellmaking", test = function(e) return e.allowsSpellmaking and true or false end },
    }

    local known = {}
    pcall(function()
        for _, s in ipairs(types.Actor.spells(self)) do known[tostring(s.id)] = true end
    end)

    -- Effect record for a spell's effect entry, or nil.
    local function effectRecord(entry)
        local rec = nil
        pcall(function() rec = core.magic.effects.records[entry.id] end)
        return rec
    end

    -- Cheapest known-castable spell carrying an effect that satisfies BOTH predicates, or nil.
    local function findSpell(caseTest, flagTest)
        for _, spell in ipairs(devSpellCandidates()) do
            local hit = false
            pcall(function()
                for _, entry in ipairs(spell.effects) do
                    local eff = effectRecord(entry)
                    if eff and flagTest(eff) and caseTest(eff) then hit = true break end
                end
            end)
            if hit then return spell end
        end
        return nil
    end

    local added = 0
    local function learn(spell)
        if not spell then return end
        local id = tostring(spell.id)
        if known[id] then return end
        if pcall(function() types.Actor.spells(self):add(id) end) then
            known[id] = true
            added = added + 1
        end
    end

    -- Per case, prefer ONE spell whose effect carries both flags -- that covers both screens with a
    -- single spell and is the common outcome, since most effects allow both. Only when no such
    -- effect exists does this fall back to a spell per screen.
    local misses = {}
    for _, case in ipairs(cases) do
        local both = findSpell(case.test, function(e) return flags[1].test(e) and flags[2].test(e) end)
        if both then
            learn(both)
        else
            for _, flag in ipairs(flags) do
                local spell = findSpell(case.test, flag.test)
                learn(spell)
                if not spell then misses[#misses + 1] = case.name .. "/" .. flag.name end
            end
        end
    end

    exportSpells()
    emit("COMPANION_DEBUG: dev craft spells added " .. added .. " spell(s)"
        .. (#misses > 0 and ("; NO effect exists for: " .. table.concat(misses, ", "))
            or "; all cases covered for enchanting and spellmaking"))
end

local function devDispatch(action)
    if string.sub(action, 1, 8) == "weather_" then
        -- Dev weather setter. Encoded in the ACTION NAME rather than as an argument so it stays
        -- inside the existing no-arg `dev_` branch and the command grammar is untouched.
        --
        -- `core.weather.changeWeather` takes a REGION and the weather RECORD, so this resolves the
        -- record by name (the same `weather.name` string the ambient floors key on) and passes the
        -- player's current region. It is NOT global-script-only: unlike teleport/split, the binding
        -- carries no context gate, so the player script may call it directly.
        --
        -- TWO THINGS IT CANNOT DO, both inherent to the engine rather than to this button:
        --  * It does nothing in an INTERIOR -- there is no region, and `changeWeather` does an
        --    ESMStore `.find()` on the region id which THROWS when it is empty. Hence the pcall.
        --  * It does not snap. This is vanilla's `ChangeWeather`, which starts a TRANSITION:
        --    `mTransitionFactor` decays by `elapsedRealSeconds * transitionDelta` of the TARGET
        --    weather, so with the shipped deltas it takes ~29s real to reach Ashstorm, ~25s for
        --    Blight and ~67s for Clear. That is why `exportWeather` exists -- without a progress
        --    readout a half-minute of nothing looks like a dead button.
        local want = string.sub(action, 9)
        local ok = pcall(function()
            local region = self.cell.region
            if not region or tostring(region) == "" then
                emit("COMPANION_DEBUG: dev weather needs an exterior cell (no region)")
                return
            end
            for _, w in pairs(core.weather.records) do
                if string.lower(tostring(w.name)) == string.lower(want) then
                    core.weather.changeWeather(tostring(region), w)
                    emit("COMPANION_DEBUG: dev weather -> " .. tostring(w.name)
                        .. " in region " .. tostring(region))
                    return
                end
            end
            emit("COMPANION_DEBUG: dev weather: no record named " .. tostring(want))
        end)
        if not ok then emit("COMPANION_DEBUG: dev weather failed") end
        return

    elseif DEV_GOLD_AMOUNTS[action] then
        -- createObject lowercases ESM3 ids, so 'gold_001' is the canonical form of Gold_001.
        -- One branch for every amount, mirroring the day/night pair below: the only difference is
        -- the count, so splitting them would duplicate the id comment and the give call.
        devGiveItems({ { id = 'gold_001', count = DEV_GOLD_AMOUNTS[action] } })

    elseif action == "maxhealth" or action == "maxmagicka" or action == "maxfatigue" then
        -- One button per vital (health / magicka / fatigue are independently useful when testing).
        -- .base is the one that matters: it raises the MAX (this mirrors OpenMW's own SetHealth
        -- opcode, which sets base then fills current). Setting only .current would regenerate away.
        local vital = string.sub(action, 4)
        pcall(function()
            local stat = types.Actor.stats.dynamic[vital](self)
            stat.base = DEV_MAX_VITAL
            stat.current = DEV_MAX_VITAL
        end)
        emit("COMPANION_DEBUG: dev max " .. vital)

    elseif action == "addattributes" then
        -- Read-then-add, so each press stacks on the last. Safe despite stat writes being DELAYED
        -- (cached and applied at end of frame): each attribute is a separate stat, and successive
        -- presses are frames apart, so the read always sees the previous press's value.
        for _, attrId in ipairs(ATTR_IDS) do
            pcall(function()
                local stat = types.Actor.stats.attributes[attrId](self)
                stat.base = stat.base + DEV_STAT_INCREMENT
                stat.damage = 0
            end)
        end
        emit("COMPANION_DEBUG: dev add " .. DEV_STAT_INCREMENT .. " attributes")

    elseif action == "addskills" then
        -- Same shape as addattributes: .base is the trained value and .damage is separate
        -- (drain/absorb), so both have to be written for the skill to actually read the new total.
        -- SKILL_IDS is the same list the stats export walks, so this covers exactly the skills
        -- the Stats screen shows. Each write is pcall'd individually — a single unexpected id
        -- must not abort the other 26.
        for _, skillId in ipairs(SKILL_IDS) do
            pcall(function()
                local stat = types.NPC.stats.skills[skillId](self)
                stat.base = stat.base + DEV_STAT_INCREMENT
                stat.damage = 0
            end)
        end
        emit("COMPANION_DEBUG: dev add " .. DEV_STAT_INCREMENT .. " skills")

    elseif action == "god" then
        if debugApi then
            pcall(function() debugApi.toggleGodMode() end)
            exportDevState()
            emit("COMPANION_DEBUG: dev god mode toggled")
        end

    elseif action == "noclip" then
        if debugApi then
            pcall(function() debugApi.toggleCollision() end)
            exportDevState()
            emit("COMPANION_DEBUG: dev noclip toggled")
        end

    elseif string.sub(action, 1, 9) == "setlevel_" then
        -- dev_setlevel_<n>. The value rides in the ACTION NAME, like dev_weather_*, so it stays
        -- inside the no-arg `dev_` grammar.
        --
        -- The level write alone is the console's SetLevel (both only call CreatureStats::setLevel),
        -- which leaves max health where it was: health only grows inside NpcStats::levelUp, by
        -- Endurance x fLevelUpHealthEndMult per level. So health is RECOMPUTED here with vanilla's
        -- own formula, as if every level-up had happened at today's Endurance:
        --   floor((Strength + Endurance) / 2)        -- NpcStats::updateHealth, the chargen value
        --   + (level - 1) * Endurance * fLevelUpHealthEndMult
        -- BASE attributes, as both engine functions use. Current health is filled to the new max.
        -- Like the old Set Level 20 it SKIPS the level-up screen and its attribute increases.
        local n = tonumber(string.sub(action, 10))
        if not n then
            emit("COMPANION_DEBUG: dev set level: bad value " .. tostring(action))
            return
        end
        local level = math.max(DEV_SET_MIN, math.floor(n))
        pcall(function() types.Actor.stats.level(self).current = level end)
        local ok = pcall(function()
            local str = types.Actor.stats.attributes.strength(self).base
            local endu = types.Actor.stats.attributes.endurance(self).base
            local mult = 0.1
            pcall(function() mult = core.getGMST("fLevelUpHealthEndMult") end)
            local health = math.floor(0.5 * (str + endu)) + (level - 1) * endu * mult
            local stat = types.Actor.stats.dynamic.health(self)
            stat.base = health
            stat.current = health
        end)
        emit("COMPANION_DEBUG: dev set level " .. level .. (ok and "" or " (health recompute failed)"))

    elseif string.sub(action, 1, 8) == "setattr_" or string.sub(action, 1, 9) == "setskill_" then
        -- dev_setattr_<id>_<n> / dev_setskill_<id>_<n>: set ONE stat's base to exactly <n>, and
        -- clear its damage so the new value is what the Stats screen reads. No attribute or skill
        -- id contains an underscore, so the last `_` separates the id from the value.
        --
        -- Deliberately raw: a skill set this way does NOT fill the level bar (only
        -- I.SkillProgression.skillLevelUp does, one point and one message box at a time), and
        -- Strength/Endurance do NOT change max health (NpcStats::updateHealth runs only at
        -- chargen). Intelligence is the exception the engine makes itself: setting it rescales
        -- max magicka at once (CreatureStats::setAttribute -> recalculateMagicka).
        local isSkill = string.sub(action, 1, 9) == "setskill_"
        local id, n = string.match(action, "^set%a+_(%a+)_(%d+)$")
        local ids = isSkill and SKILL_IDS or ATTR_IDS
        local known = false
        for _, k in ipairs(ids) do if k == id then known = true break end end
        if not known or not tonumber(n) then
            emit("COMPANION_DEBUG: dev set stat: bad action " .. tostring(action))
            return
        end
        local value = math.max(DEV_SET_MIN, math.floor(tonumber(n)))
        local ok = pcall(function()
            local stat = isSkill and types.NPC.stats.skills[id](self)
                or types.Actor.stats.attributes[id](self)
            stat.base = value
            stat.damage = 0
        end)
        emit("COMPANION_DEBUG: dev set " .. id .. " " .. value .. (ok and "" or " FAILED"))

    elseif action == "levelup" then
        -- Fill the level-up bar, then open the real screen. Normally the dialog is pushed by
        -- WaitDialog::onWaitingFinished when a REST ends with progress >= iLevelUpTotal; opening
        -- the mode directly avoids depending on rest being allowed (combat / underwater / no bed).
        local total = 10
        pcall(function() total = math.floor(core.getGMST("iLevelUpTotal")) end)
        pcall(function() types.NPC.stats.level(self).progress = total end)
        -- Without these the screen's attribute multipliers all read x1 (see DEV_SKILL_INCREASES).
        for _, attrId in ipairs(ATTR_IDS) do
            pcall(function()
                types.NPC.stats.level(self).skillIncreasesForAttribute[attrId] = DEV_SKILL_INCREASES
            end)
        end
        -- The stat writes above are DELAYED (applied at the end of this frame), and AddUiMode is
        -- itself deferred, so the dialog opens after they have landed.
        self:sendEvent('AddUiMode', { mode = 'LevelUp' })
        emit("COMPANION_DEBUG: dev level up (progress " .. total .. ")")

    elseif action == "spellkit" then
        devAddSpellKit()

    elseif action == "stackeffects" then
        devStackEffects()

    elseif action == "regressionkit" then
        devRegressionKit()

    elseif action == "soulgems" then
        devSoulGemKit()

    elseif action == "enchantitems" then
        devEnchantItemKit()

    elseif action == "craftspells" then
        devMagicCraftSpellKit()

    elseif action == "bulkitems" then
        devBulkItems()

    elseif action == "day" or action == "night" then
        -- Global variables are global-script-only. Writing 'gamehour' routes through
        -- World::setGlobalFloat -> DateTimeManager::updateGlobalFloat -> setHour, i.e. the exact
        -- same path the console's "set gamehour to 22" takes.
        local hour = (action == "day") and DEV_DAY_HOUR or DEV_NIGHT_HOUR
        core.sendGlobalEvent('CompanionDevSetHour', { hour = hour })
        emit("COMPANION_DEBUG: dev set " .. action .. " (hour " .. hour .. ")")

    else
        emit("COMPANION_DEBUG: dev unknown action " .. tostring(action))
    end
end


-- ===== Exterior night ambient floor =====
--
-- Raises the AMBIENT light of exterior NIGHT so dark outdoor scenes are not pitch black, without
-- touching daytime at all. Companion to the engine's own `Shaders/minimum interior brightness`,
-- which does the same job for interiors and cannot reach exteriors: interior ambient comes from
-- RenderingManager::configureAmbient (cell mood), exterior ambient from the weather system, and
-- configureAmbient is simply never called for an exterior cell.
--
-- WHY THIS IS FLOOR-ONLY BY CONSTRUCTION, not by tuning. Each weather record carries FOUR separate
-- ambient colours (sunrise/day/sunset/night) in a TimeOfDayInterpolator, and its getValue() returns
-- a bare `mDayValue` for the whole day window. So a change to the NIGHT value provably cannot reach
-- midday — there is no blend between them to leak through. Dawn and dusk lerp between the sunrise/
-- sunset value and night, so the lift tapers smoothly across those windows and has vanished by the
-- midpoint where the lerp switches over to the day value.
--
-- WHY IT COMPOSES WITH ADAPTIVE DIMMING FOR FREE: the values written here feed
-- WeatherManager::update -> RenderingManager::setAmbientColour, which is the exact function
-- companion-ambient-export.patch reads COMPANION_AMBIENT from. So a brighter night automatically
-- reports a higher luminance and the companion dims itself LESS, with no extra plumbing. (A
-- post-processing shader would have changed the picture without changing that signal, leaving the
-- bottom screen dimmed for a darkness that is no longer on screen — which is why it was rejected.)
--
-- SEMANTICS: a hue-preserving additive LIFT of the night ambient's Rec.709 relative luminance --
-- scale the colour by (lum + lift)/lum, so the RATIO between channels is untouched. Two properties
-- are deliberate:
--   * Hue-preserving. Adding a flat grey instead would wash the blue out of moonlight, which is
--     exactly what "losing the moonlit look" means in practice. Verified: the b/r ratio is
--     bit-identical before and after at every lift value.
--   * A LIFT, not a hard floor (which is what the interior setting uses). Measured across the ten
--     vanilla weathers, night ambient luminance only spans 0.126 (Blight) to 0.213 (Snow) -- so any
--     floor big enough to be useful would clamp eight or nine of them to the SAME value and erase
--     night weather variety altogether. A lift moves them together and keeps their spacing exact.
-- A lift of 0 leaves every weather bit-identical to vanilla, so the feature is fully off at 0.
local nightLift = 0.0
-- The vanilla night colour is read from the `fallback=` parameter every time
-- (Weather_<Name>_Ambient_Night_Color), NOT snapshotted from the live record.
--
-- THIS IS THE FIX FOR A REAL COMPOUNDING BUG (Aug 19 2026): the first version cached the "original"
-- in a Lua local the first time it ran. But a game LOAD destroys the player script while
-- WeatherManager SURVIVES -- it is only rebuilt in World::init and World::startNewGame, and
-- WeatherManager::clear() never touches the ambient interpolators. So after a load the script
-- re-snapshotted the ALREADY-LIFTED value as "original" and applied the lift on top of it again:
-- nights got brighter with every load. Reading the immutable content value instead makes this
-- stateless and idempotent -- applying it any number of times, in any order, lands on the same
-- colour, and lowering the slider genuinely lowers it.
local nightLiftVerified = nil   -- nil = not yet probed, true/false = read-back result

-- Parses a fallback colour ("r,g,b", 0-255) the way Fallback::Map::getColour does. Returns nil when
-- the parameter is missing or malformed; the caller then leaves that weather ALONE, because the
-- engine substitutes middle grey in that case and writing that back would wreck the night.
local function fallbackColour(name)
    local raw = nil
    pcall(function() raw = core.getFallback(name) end)
    if type(raw) ~= "string" then return nil end
    local r, g, b = string.match(raw, "^%s*(%-?%d+)%s*,%s*(%-?%d+)%s*,%s*(%-?%d+)%s*$")
    if not r then return nil end
    return { r = tonumber(r) / 255, g = tonumber(g) / 255, b = tonumber(b) / 255, a = 1 }
end

local function relLuminance(c)
    return 0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b
end

-- Applies `nightLift` to every weather record. Safe to call repeatedly.
local function applyNightAmbientFloor()
    local ok, err = pcall(function()
        for _, weather in pairs(core.weather.records) do
            local interp = weather.ambientColor
            -- weather.name is the same string the engine builds this key from (Weather::Weather
            -- stores mName and reads Weather_<name>_Ambient_Night_Color).
            local orig = fallbackColour("Weather_" .. tostring(weather.name) .. "_Ambient_Night_Color")
            if interp and orig then
                local lum = relLuminance(orig)
                local target = orig
                if nightLift > 0 then
                    if lum > 0.0001 then
                        local k = (lum + nightLift) / lum
                        target = { r = orig.r * k, g = orig.g * k, b = orig.b * k, a = orig.a }
                    else
                        -- Pure black night: no hue to preserve, so a neutral grey is the only
                        -- sensible target. Mirrors configureAmbient's own black special case.
                        target = { r = nightLift, g = nightLift, b = nightLift, a = orig.a }
                    end
                end
                interp.night = util.color.rgba(
                    math.min(target.r, 1), math.min(target.g, 1), math.min(target.b, 1), target.a)

                -- READ-BACK PROBE (one-shot, first weather record only). The engine hands weather
                -- records to Lua as `const MWWorld::Weather*` while the interpolator's setters take
                -- a non-const ref, so whether sol permits this write at all is worth PROVING at
                -- runtime rather than assuming. (Static answer: sol3's pointer pusher keys the
                -- metatable on meta::unqualified_t<T>, which strips const, so the write is allowed.
                -- This confirms it on the actual device.)
                -- Only meaningful when the write actually CHANGES something: at lift 0 the value
                -- written equals the value already there, so a read-back would compare the original
                -- against itself and report success even if the write silently did nothing. Skip
                -- until a lift is set (at which point the very next application probes).
                if nightLiftVerified == nil and math.abs(math.min(target.r, 1) - orig.r) > 0.0005 then
                    local back = interp.night
                    local want = math.min(target.r, 1)
                    nightLiftVerified = math.abs(back.r - want) < 0.002
                    emit('COMPANION_NIGHT_AMBIENT_OK:' .. tostring(nightLiftVerified))
                    emit(string.format(
                        'COMPANION_DEBUG: night ambient lift %.3f - %s: lum %.4f -> %.4f (wrote r=%.4f, read r=%.4f)',
                        nightLift, tostring(weather.name), lum, relLuminance(back), want, back.r))
                end
            end
        end
    end)
    if not ok then
        emit('COMPANION_DEBUG: night ambient lift FAILED: ' .. tostring(err))
        if nightLiftVerified == nil then
            nightLiftVerified = false
            emit('COMPANION_NIGHT_AMBIENT_OK:false')
        end
    end
end

local function setNightLift(value)
    local v = tonumber(value)
    if v == nil then return end
    if v < 0 then v = 0 elseif v > 1 then v = 1 end
    nightLift = v
    applyNightAmbientFloor()
end

-- ===== Exterior DAY ambient floor (per weather) =====
--
-- Raises the DAY ambient of individual weathers that are genuinely too dark to play in, leaving
-- every other weather bit-identical to vanilla. Keyed by weather NAME, so only the weathers the
-- player has a slider for are ever touched.
--
-- WHY THIS IS A FLOOR AND THE NIGHT ONE IS A LIFT -- the opposite choice to `applyNightAmbientFloor`,
-- on purpose. Night ambient spans only 0.126..0.213 across the ten weathers, so a floor there would
-- clamp nearly all of them to one value and erase night weather variety; a lift moves them together.
-- Day is the reverse case: the spread is 0.212 (Ashstorm) to 0.566 (Cloudy), and the whole point is
-- to raise ONLY the two outliers without touching the eight normal ones. A lift applied per-weather
-- would need the player to know each weather's starting value to pick a sensible amount; a floor is
-- stated as the brightness you want that weather to reach, which is the question actually being
-- asked. A floor also cannot overshoot: a weather already above it is left completely alone.
--
-- WHY IT REACHES VIVEC'S CANTONS, which nothing else does (verified in the engine, not assumed):
-- `World::updateWeather` computes `isExterior = isCellExterior() || isCellQuasiExterior()`, and
-- `WeatherManager::update` returns early ONLY when that is false. So a quasi-exterior runs the full
-- `calculateWeatherResult` -> `mRendering.setAmbientColour(mResult.mAmbientColor)` path, i.e. its
-- ambient comes from exactly the interpolator this rewrites. The engine's interior floor cannot help
-- there because `configureAmbient` is gated on `!isExterior && !isQuasiExterior` and is never even
-- called for a canton.
--
-- Same statelessness as the night lift, and for the same hard-won reason: the vanilla colour is
-- re-read from the immutable `fallback=` parameter on every application rather than snapshotted,
-- because a game LOAD destroys this script while WeatherManager SURVIVES. Snapshotting would
-- re-snapshot an already-floored value as "original" and compound it on every load.
local dayFloors = {}   -- weather name -> target luminance (absent or 0 = leave that weather alone)

local function applyDayAmbientFloor()
    local ok, err = pcall(function()
        for _, weather in pairs(core.weather.records) do
            local interp = weather.ambientColor
            local name = tostring(weather.name)
            local orig = fallbackColour("Weather_" .. name .. "_Ambient_Day_Color")
            if interp and orig then
                local floor = dayFloors[name] or 0
                local lum = relLuminance(orig)
                local target = orig
                -- Strictly below only: a weather already at or above the floor is untouched, which
                -- is what keeps Clear/Cloudy/Rain/Foggy exactly vanilla at any slider position.
                if floor > 0 and lum < floor then
                    if lum > 0.0001 then
                        local k = floor / lum
                        target = { r = orig.r * k, g = orig.g * k, b = orig.b * k, a = orig.a }
                    else
                        target = { r = floor, g = floor, b = floor, a = orig.a }
                    end
                end
                interp.day = util.color.rgba(
                    math.min(target.r, 1), math.min(target.g, 1), math.min(target.b, 1), target.a)
            end
        end
    end)
    if not ok then
        emit("COMPANION_DEBUG: day ambient floor failed: " .. tostring(err))
    end
end

-- `CMP:day_brightness <WeatherName>|<floor>`. One weather per command, so the set of weathers with
-- sliders lives entirely on the Kotlin side and adding another needs no change here.
local function setDayFloor(arg)
    local name, value = string.match(tostring(arg), "^([^|]+)|(.+)$")
    if not name then return end
    local v = tonumber(value)
    if v == nil then return end
    if v < 0 then v = 0 elseif v > 1 then v = 1 end
    dayFloors[name] = v
    applyDayAmbientFloor()
end

-- ===== Exterior night weight =====
--
-- How much of the CURRENT exterior ambient colour is the weather's NIGHT value: 1 deep at night,
-- tapering through dawn and dusk, 0 across the day window (and 0 wherever the weather system does
-- not own the lighting at all).
--
-- WHY THIS EXISTS. The companion's screen dimming ramps purely on the exported ambient luminance,
-- and `applyNightAmbientFloor` above deliberately raises the night ambient — so the same number now
-- describes two very different scenes. At a 0.15 lift the two genuinely CROSS OVER for part of the
-- weather table: lifted Overcast night reports 0.384 against Overcast day's 0.377, i.e. night is
-- measured as BRIGHTER than day of the same weather. No luminance threshold can separate those
-- (Thunderstorm day is 0.353, below both), so the dimming ramp needs an independent "is it night"
-- signal to pick its bright-end ceiling. That is this. (0.15 shipped for part of Aug 20 2026, which
-- is how this was found; the lift now defaults to 0, so at stock settings there is no overlap and
-- this export is what keeps the night ceiling right for anyone who raises the slider.)
--
-- It is a WEIGHT, not a boolean, on purpose: it is the exact interpolation factor the engine gives
-- mNightValue, so the companion's ceiling crossfades on the game's own dawn/dusk curve instead of
-- snapping at some hour we picked.

-- Reads a numeric `fallback=` parameter. Same shape as fallbackColour above (core.getFallback is
-- our own binding — companion-core-fallback.patch — because these are NOT in the GMST store).
-- `default` is returned when the parameter is missing or unparseable.
local function fallbackNumber(name, default)
    local raw = nil
    pcall(function() raw = core.getFallback(name) end)
    if type(raw) ~= "string" then return default end
    return tonumber(raw) or default
end

-- The engine's TimeOfDaySettings, plus the AMBIENT transition window (WeatherSetting).
--
-- Cached: these come from Morrowind.ini and cannot change at runtime, and re-reading eight
-- fallbacks on every slow tick would be pure waste.
--
-- The four boundaries are built exactly as WeatherManager's constructor builds them
-- (weather.cpp:638-641), and the four transition times are the "Ambient" prefix specifically --
-- TimeOfDaySettings::getSetting(prefix) is per-CONSUMER, and Sky/Fog/Sun each have their own,
-- differently-valued set. Using the wrong prefix would taper on the wrong curve.
--
-- The per-parameter default is 1, which is what getSetting() itself falls back to for an unknown
-- prefix ({1,1,1,1}, weather.hpp:82) -- NOT 0. In the shipped config these are present and are
-- 0.5 / 2 / 1 / 1.25, giving ambient bands of night <5.5 or >21.25, sunrise 5.5-10, day 10-17,
-- sunset 17-21.25.
local todSettings = nil
local function timeOfDaySettings()
    if todSettings then return todSettings end
    local sunrise = fallbackNumber("Weather_Sunrise_Time", 6)
    local sunset = fallbackNumber("Weather_Sunset_Time", 18)
    todSettings = {
        nightEnd = sunrise,
        dayStart = sunrise + fallbackNumber("Weather_Sunrise_Duration", 2),
        dayEnd = sunset,
        nightStart = sunset + fallbackNumber("Weather_Sunset_Duration", 2),
        preSunrise = fallbackNumber("Weather_Ambient_Pre-Sunrise_Time", 1),
        postSunrise = fallbackNumber("Weather_Ambient_Post-Sunrise_Time", 1),
        preSunset = fallbackNumber("Weather_Ambient_Pre-Sunset_Time", 1),
        postSunset = fallbackNumber("Weather_Ambient_Post-Sunset_Time", 1),
    }
    return todSettings
end

-- A line-by-line transcription of TimeOfDayInterpolator<T>::getValue (weather.cpp:65-133),
-- returning the weight it gives mNightValue instead of the interpolated colour.
--
-- Kept in the engine's own branch ORDER and with its own degenerate-duration behaviour, because
-- both are load-bearing: the sunrise fade-in initialises its factor to 0 and the sunset fade-out
-- to 1, so a zero-length band resolves to "not night" at dawn and "night" at dusk rather than to
-- one shared value. The clamps are ours -- the engine lets the factor sit exactly on 0/1 at the
-- band edges and never overshoots, but we are producing a weight a UI multiplies by, so pinning
-- the range costs nothing.
local function nightWeightForHour(hour)
    local s = timeOfDaySettings()
    local sunriseBegin = s.nightEnd - s.preSunrise
    local sunriseEnd = s.dayStart + s.postSunrise
    local sunsetBegin = s.dayEnd - s.preSunset
    local sunsetEnd = s.nightStart + s.postSunset

    -- night
    if hour < sunriseBegin or hour > sunsetEnd then return 1 end
    -- sunrise: night -> sunrise for the first half, sunrise -> day for the second
    if hour <= sunriseEnd then
        local duration = sunriseEnd - sunriseBegin
        if duration <= 0 then return 0 end
        local middle = sunriseBegin + duration / 2
        if hour > middle then return 0 end
        local f = (middle - hour) / duration * 2
        return math.max(0, math.min(1, f))
    end
    -- day
    if hour < sunsetBegin then return 0 end
    -- sunset: day -> sunset for the first half, sunset -> night for the second
    local duration = sunsetEnd - sunsetBegin
    if duration <= 0 then return 1 end
    local middle = sunsetBegin + duration / 2
    if hour <= middle then return 0 end
    local f = (hour - middle) / duration * 2
    return math.max(0, math.min(1, f))
end

-- Quantum for the emitted weight. Coarse on purpose: the consumer crossfades a dimming ceiling
-- over ~800ms, so finer steps would only put more lines on the wire. At the default timescale a
-- full dawn sweep is ~9 real minutes, so this is one line every ~27 real seconds while the sun is
-- actually moving, and nothing at all the rest of the time.
local NIGHT_WEIGHT_QUANTUM = 0.05
local lastNightWeightStr = nil

-- ===== Current weather (Developer Tools readout) =====
--
-- Exists because `dev_weather_*` starts a TRANSITION rather than snapping (see devDispatch): with
-- the shipped Transition_Delta values a change takes ~25-67 real seconds, so without a progress
-- readout the button looks broken. `getCurrent` keeps reporting the OLD weather for that whole
-- time -- it only flips when mTransitionFactor reaches 0 -- which is exactly the thing that needs
-- explaining on screen.
--
-- Quantized to 0.05 and change-detected, the same treatment quantizeRemaining gives the effect
-- timers and for the same reason: the raw factor moves every frame, and emitting it unquantized
-- would put a 5 Hz line on the wire for a bar nothing reads that finely. Between transitions the
-- string is constant, so this costs one comparison per slow tick.
local lastWeatherStr = nil

local function exportWeather()
    local ok = pcall(function()
        local cell = self.cell
        if not cell then return end
        local cur = core.weather.getCurrent(cell)
        if not cur then
            -- Interior, or an inactive cell: the binding returns nil rather than throwing. Emit an
            -- empty payload so the UI can say "indoors" instead of showing a stale weather.
            if lastWeatherStr ~= "{}" then
                lastWeatherStr = "{}"
                emit("COMPANION_WEATHER:{}")
            end
            return
        end
        local nxt = core.weather.getNext(cell)
        local t = core.weather.getTransition(cell) or 0
        t = math.floor(t * 20 + 0.5) / 20
        local line = string.format('{"name":"%s","next":"%s","transition":%.2f}',
            tostring(cur.name), nxt and tostring(nxt.name) or "", t)
        if line ~= lastWeatherStr then
            lastWeatherStr = line
            emit("COMPANION_WEATHER:" .. line)
        end
    end)
    if not ok then lastWeatherStr = nil end
end

local function exportNightWeight()
    -- WHICH AMBIENT PATH OWNS THIS CELL. This is the predicate worldimp.cpp:3305 uses to decide
    -- whether WeatherManager::update runs -- `isCellExterior() || isCellQuasiExterior()` -- and it
    -- must match, because quasi-exteriors (Vivec cantons, and similar roofed-but-outdoor cells) DO
    -- get weather ambient and therefore DO have a night. The COMPANION_STATS `cellExt` field is
    -- isExterior ALONE and would file them as interior; do not reuse it here.
    --
    -- Interiors report 0 because their ambient comes from configureAmbient (cell mood past the
    -- minimum-interior-brightness clamp), which the night lift cannot reach and time of day does
    -- not touch -- so they must keep ramping on the daytime ceiling.
    --
    -- Two separate pcalls: hasTag is a method call and isExterior a property, and folding them into
    -- one block would let a failure on the second silently discard the first.
    local isExt, isQuasi = false, false
    pcall(function() isExt = self.cell and self.cell.isExterior or false end)
    pcall(function() isQuasi = self.cell and self.cell:hasTag("QuasiExterior") or false end)

    local weight = 0
    if isExt or isQuasi then
        -- core.getGameTime() is (mDaysPassed * 24 + mGameHour) * 3600, so this is exactly the
        -- time.getHour() WeatherManager passes to getValue. The whole-days term is integral, so
        -- the modulo recovers mGameHour without drift.
        local hour = nil
        pcall(function() hour = (core.getGameTime() / 3600) % 24 end)
        if hour then weight = nightWeightForHour(hour) end
    end

    local q = math.floor(weight / NIGHT_WEIGHT_QUANTUM + 0.5) * NIGHT_WEIGHT_QUANTUM
    local line = string.format('COMPANION_NIGHT_WEIGHT:%.2f', math.max(0, math.min(1, q)))
    if line == lastNightWeightStr then return end
    lastNightWeightStr = line
    emit(line)
end

local function dispatchCommand(command)
    if string.sub(command, 1, 4) ~= "CMP:" then return end
    local payload = string.sub(command, 5)
    -- no-arg commands first
    if payload == "journal" then
        journalExportedCount = -1
        exportJournal()
        -- The Quests tab is one tap from the Journal tab and both are refreshed by this single
        -- command, so force the quest list out too rather than leaving it up to 5s stale.
        questsExportedSig = nil
        exportQuests()
        return
    end
    if payload == "openmap" then
        -- 'Map' is a WINDOW of the 'Interface' mode (GM_Inventory), not a mode
        -- itself. Open Interface showing only the Map window (same as the ui.lua
        -- doc example I.UI.setMode('Interface', {windows = {'Map'}})). Reuses the
        -- AddUiMode event already used by the 'read' handler.
        -- TOGGLE: if the Interface mode (the map view) is already the active mode,
        -- a second minimap tap closes it instead of re-opening (mirrors B/Back).
        if interfaces.UI.getMode() == interfaces.UI.MODE.Interface then
            pcall(function() interfaces.UI.removeMode(interfaces.UI.MODE.Interface) end)
            -- DS map: the CLOSE edge is NOT emitted here. It is emitted from onUiModeChanged
            -- below, which already covers this path -- removeMode goes through
            -- ui._setUiModeStack, so it fires UiModeChanged exactly like controller B or Escape.
            -- Lua still owns the edge (Kotlin cannot infer it from the tap, since the same tap
            -- both opens and closes); this is only about WHEN.
            --
            -- WHY IT MOVED (Sep 10 2026, the "map replacer flashes on close" report): emitting
            -- here beat the event by TWO Lua updates. removeMode's _setUiModeStack is a delayed
            -- action; the engine's uiModeChanged then lands while mApplyingDelayedActions is set,
            -- so it is deferred again into mDelayedUiModeChangedArg; and ui.lua's handler
            -- re-broadcasts it as a sendEvent, delivered on the update after that. Any OTHER
            -- player script that hides a Lua UI window on UiModeChanged -- which is how every
            -- OpenMW UI mod does it -- therefore still had its window on the TOP screen for those
            -- two updates, while our opaque MapDsTopOverlay had already been torn down by this
            -- emit. That gap IS the reported flash of a third-party map right after closing ours.
            -- Emitting from the shared handler puts our unmount in the same event batch as their
            -- hide, and our path is strictly longer (emit -> push channel -> StateFlow ->
            -- recompose -> removeView), so their window is down first.
            --
            -- The OPEN edge below is deliberately NOT symmetric: it still emits immediately, so
            -- the overlay is up BEFORE the mode exists. That is the anti-flicker fix -- see the
            -- suppression-flag note in companion-map-export.patch. Early is right on open and
            -- wrong on close.
        else
            -- Guard: only OPEN the map once the character is created. During character creation the
            -- in-game inventory/map GUI isn't available, and forcing it (AddUiMode Interface) wedges
            -- the game (the top-screen map can't render). The first journal entry is the reliable
            -- "character created" signal. The close branch above is never gated (if the map is open,
            -- the character already exists). The Kotlin map tap gates on this too — defence in depth.
            local ready = false
            pcall(function() ready = #types.Player.journal(self).journalTextEntries > 0 end)
            if ready then
                self:sendEvent('AddUiMode', { mode = 'Interface', windows = { 'Map' } })
                -- DS map: the OPEN edge. Gated by `ready` exactly like the open itself, so a
                -- char-gen-suppressed tap reports nothing and the DS map never mounts over a
                -- window that was never opened.
                emit("COMPANION_MAPMODE:1")
            end
        end
        return
    end
    if payload == "container_take_all" then
        -- Reentrancy: ignore if a bulk take-all/dispose close is already pending (its deferred
        -- transfer is still landing) so we don't double-queue or race the pending close.
        if containerObj and not containerCloseAfterRefresh then
            core.sendGlobalEvent('CompanionContainerTransfer',
                { container = containerObj, player = self.object, dir = 'takeall',
                  hiddenSids = hiddenSidList() })
            -- Do NOT removeMode this frame. item:moveInto is a DEFERRED LuaManager action
            -- (objectbindings.cpp) that only adds/removes on a later update(); closing the container
            -- in the same frame tore it down before the add ran, silently no-oping the transfer.
            -- The GLOBAL script sends CompanionContainerClose back AFTER queuing the transfer, and we
            -- close on that event (onContainerCloseRequest). Event-driven, NOT an onFrame timer,
            -- because dt is 0 / frames don't advance while the container is open and idle, so a timed
            -- close never fired. The flag blocks a second take-all/dispose/take/put until we close.
            containerCloseAfterRefresh = true
            -- One "pick up" sound per Take-All batch (vanilla container.cpp plays only the
            -- first object's sound), captured now while the container still holds the items.
            playItemSound(firstContainerItem(), true)
            emit("COMPANION_DEBUG: container take all (await close)")
        end
        return
    end
    -- Developer Tools (CMP:dev_<action>). All no-arg, so they are matched here alongside the
    -- other no-arg commands, before the "<action> <arg>" split below.
    if string.sub(payload, 1, 4) == "dev_" then
        devDispatch(string.sub(payload, 5))
        return
    end
    if payload == "container_close" then
        -- close the container window without taking anything
        pcall(function() interfaces.UI.removeMode(interfaces.UI.MODE.Container) end)
        emit("COMPANION_DEBUG: container close")
        return
    end
    if payload == "container_dispose" then
        -- dispose = take all + REMOVE the corpse (dir='dispose', handled in companion_global.lua).
        -- Same deferred-transfer race as take-all (the moveInto loop AND the container:remove are
        -- queued LuaManager actions), so defer the close the same way instead of removeMode-ing this
        -- frame. Reentrancy-guarded like take-all.
        if containerObj and not containerCloseAfterRefresh then
            core.sendGlobalEvent('CompanionContainerTransfer',
                { container = containerObj, player = self.object, dir = 'dispose',
                  hiddenSids = hiddenSidList() })
            -- Same event-driven close as take-all (see container_take_all). Global sends
            -- CompanionContainerClose after queuing the transfer + corpse removal.
            containerCloseAfterRefresh = true
            playItemSound(firstContainerItem(), true)  -- one up sound per batch (see take-all)
            emit("COMPANION_DEBUG: container dispose (await close)")
        end
        return
    end
    local action, arg = string.match(payload, "^(%S+)%s+(.+)$")
    if not action then return end

    if action == "night_brightness" then
        -- Exterior night ambient lift (0 = off, exact vanilla). Pushed from the DS options slider; also
        -- re-sent on load, so this is the only place the value enters Lua.
        setNightLift(arg)
        return
    elseif action == "day_brightness" then
        -- Per-weather DAY ambient floor, "<WeatherName>|<floor>" (0 = off, exact vanilla). Same
        -- push-on-change-and-on-load path as night_brightness above.
        setDayFloor(arg)
        return
    elseif action == "spell" then
        local spell = core.magic.spells.records[arg]
        if spell then
            types.Actor.setSelectedSpell(self, spell)
            ambient.playSound("Menu Click")
            emit("COMPANION_DEBUG: selected spell " .. arg)
        else
            local item = types.Actor.inventory(self):find(arg)
            -- Scrolls AND cast-on-use enchanted items (rings/amulets/etc.) both
            -- select via setSelectedEnchantedItem; accept any enchanted item.
            if item and itemEnchantId(item) ~= nil then
                types.Actor.setSelectedEnchantedItem(self, item)
                ambient.playSound("Menu Click")
                emit("COMPANION_DEBUG: selected enchanted item " .. arg)
            else
                emit("COMPANION_DEBUG: spell/enchanted item not found: " .. arg)
            end
        end
        exportSelectedSpell()
    elseif action == "equip" then
        equipItem(arg)
        exportEquipment()
        exportInventory()
    elseif action == "unequip" then
        unequipItem(arg)
        exportEquipment()
        exportInventory()
    elseif action == "use" then
        -- potion/ingredient/apparatus/repair — consume or open the alchemy/repair
        -- menu via the native use() action (see useItem). Re-export so a consumed
        -- potion/ingredient drops out of the list promptly (the slow tick would too).
        useItem(arg)
        exportInventory()
    elseif action == "drop" then
        local id, countStr = string.match(arg, "^(.+)|(%d+)$")
        if id then
            core.sendGlobalEvent('CompanionDropItem',
                { actor = self.object, itemId = id, count = tonumber(countStr) })
            -- Dropping to the world plays the item's material-specific "put down" (down) sound.
            -- Resolve the same item the global drop resolves (inventory:find(id)); still present
            -- here since the actual teleport is a deferred global action.
            playItemSound(types.Actor.inventory(self):find(id), false)
            emit("COMPANION_DEBUG: drop " .. id .. " x" .. countStr)
            exportInventory()
        end
    elseif action == "read" then
        local item = types.Actor.inventory(self):find(arg)
        if item and types.Book.objectIsInstance(item) then
            self:sendEvent('AddUiMode', { mode = 'Book', target = item })
            emit("COMPANION_DEBUG: reading " .. arg)
        else
            emit("COMPANION_DEBUG: read - book not found: " .. arg)
        end
    elseif action == "info" then
        exportInfo(arg)
    elseif action == "container_take" then
        local sid, countStr = string.match(arg, "^(.+)|(%d+)$")
        -- Ignore while a bulk take-all/dispose close is pending (its deferred transfer is landing).
        if sid and containerObj and not containerCloseAfterRefresh then
            core.sendGlobalEvent('CompanionContainerTransfer',
                { container = containerObj, player = self.object, sid = sid,
                  count = tonumber(countStr), dir = 'take' })
            scheduleContainerRefresh()
            playItemSound(containerItemBySid(sid), true)  -- material-specific "pick up" sound
            emit("COMPANION_DEBUG: container take " .. sid .. " x" .. countStr)
        end
    elseif action == "container_put" then
        local sid, countStr = string.match(arg, "^(.+)|(%d+)$")
        if sid and containerObj and not containerCloseAfterRefresh then
            -- The item is in the player's own inventory (needed for the sound AND the capacity check).
            local putItem = nil
            for _, i in ipairs(types.Actor.inventory(self):getAll()) do
                if tostring(i.id) == sid then putItem = i; break end
            end
            local wantCount = tonumber(countStr) or 1
            -- Vanilla container-put gate (organic / capacity / weight) — authoritative backstop.
            -- Kotlin gates client-side too (so normally no blocked put reaches here); if one does,
            -- emit the vanilla message for the banner and DO NOT transfer. Take is never gated.
            local blockMsg = putItem and containerPutBlockMessage(putItem, wantCount) or nil
            if blockMsg then
                emit('COMPANION_PUT_BLOCKED:' .. blockMsg)
            else
                core.sendGlobalEvent('CompanionContainerTransfer',
                    { container = containerObj, player = self.object, sid = sid,
                      count = wantCount, dir = 'put' })
                scheduleContainerRefresh()
                -- Vanilla plays the up ("pick up") sound for a container transfer in either direction.
                playItemSound(putItem, true)
            end
            emit("COMPANION_DEBUG: container put " .. sid .. " x" .. countStr)
        end
    end
end

local function onConsoleCommand(mode, command)
    if mode ~= "Companion" then return end
    dispatchCommand(command)
end


-- ===== Level up (DS screen) =====
--
-- Read-only display data for the bottom-screen level-up window. The native LevelupDialog stays the
-- source of truth for SELECTION state, the coin-count gate and the whole commit (see
-- companion-levelup-export.patch and CMP:levelup_*); nothing here changes how levelling works.
--
-- Emitted once when GM_Levelup opens (onUiModeChanged), never on a tick: the underlying values
-- cannot move while the screen is up -- the game is paused and only the player's picks change, and
-- picks are echoed by the NATIVE COMPANION_LEVELUP_SELECTION line rather than re-derived here.

-- Multiplier table, read LIVE from the GMSTs rather than hardcoded. iLevelUp01Mult..iLevelUp10Mult
-- are content data: OpenCS's built-in defaults do NOT match Morrowind.esm's shipped values, and a
-- mod can change them, so any baked-in table would be wrong somewhere. Cached per session because
-- GMSTs cannot change mid-session.
local levelUpMultCache = nil
local function levelUpMultiplierFor(count)
    if count == nil or count <= 0 then return 1 end
    if levelUpMultCache == nil then
        levelUpMultCache = {}
        for i = 1, 10 do
            local v = 1
            pcall(function() v = math.floor(core.getGMST(string.format("iLevelUp%02dMult", i))) end)
            levelUpMultCache[i] = v
        end
    end
    -- Engine: num = min(10, count), then look up iLevelUp<NN>Mult. A table lookup keyed by the
    -- count and capped at 10 -- not a formula.
    local num = count
    if num > 10 then num = 10 end
    return levelUpMultCache[num] or 1
end

-- Replicates MWGui::LevelupDialog::getLevelupClassImage. The three switches run in SEQUENCE and
-- each may overwrite the result, so stealth wins over magic wins over combat where they overlap --
-- order is load-bearing, do not collapse them into elseifs.
-- NOTE the two `== 3` tests compare the RAW increase counts, not the fractions, unlike everything
-- around them. That asymmetry is vanilla's; it is replicated deliberately.
local function levelUpClassImage(combatIncreases, magicIncreases, stealthIncreases)
    local ret = "acrobat"
    local total = combatIncreases + magicIncreases + stealthIncreases
    if total == 0 then return ret end

    -- int() truncation, matching the C++ static_cast<int>.
    local combatFraction = math.floor(combatIncreases / total * 10)
    local magicFraction = math.floor(magicIncreases / total * 10)
    local stealthFraction = math.floor(stealthIncreases / total * 10)

    if combatFraction > 7 then ret = "warrior"
    elseif magicFraction > 7 then ret = "mage"
    elseif stealthFraction > 7 then ret = "thief" end

    if combatFraction == 7 then ret = "warrior"
    elseif combatFraction == 6 then
        if stealthFraction == 1 then ret = "barbarian"
        elseif stealthFraction == 3 then ret = "crusader"
        else ret = "knight" end
    elseif combatFraction == 5 then
        if stealthFraction == 3 then ret = "scout" else ret = "archer" end
    elseif combatFraction == 4 then ret = "rogue" end

    if magicFraction == 7 then ret = "mage"
    elseif magicFraction == 6 then
        if combatFraction == 2 then ret = "sorcerer"
        elseif combatIncreases == 3 then ret = "healer"
        else ret = "battlemage" end
    elseif magicFraction == 5 then ret = "witchhunter"
    elseif magicFraction == 4 then ret = "spellsword" end

    if stealthFraction == 7 then ret = "thief"
    elseif stealthFraction == 6 then
        if magicFraction == 1 then ret = "agent"
        elseif magicIncreases == 3 then ret = "assassin"
        else ret = "acrobat" end
    elseif stealthFraction == 5 then
        if magicIncreases == 3 then ret = "monk" else ret = "pilgrim" end
    elseif stealthFraction == 3 then
        if magicFraction == 3 then ret = "bard" end
    end

    return ret
end

local function exportLevelUp()
    local ok, err = pcall(function()
        local levelStat = types.NPC.stats.level(self)
        -- The level being ASCENDED TO, matching the native caption (getLevel() + 1).
        local newLevel = math.floor(levelStat.current) + 1

        -- Flavour text: Level_Up_Level<N>, falling back to Level_Up_Default. These are fallback=
        -- parameters, not GMSTs proper, but core.getGMST reads those too (documented in core.lua).
        -- Deterministic per level -- not race, class or random.
        -- core.getFallback, NOT core.getGMST: these are `fallback=` parameters and are NOT in the
        -- GMST store, so getGMST returns nil for them (its doc comment implies otherwise; nothing
        -- merges the fallback map in, and the engine's own getFallbacks() is on openmw.content,
        -- which exists only in the load context). Same order the native window uses.
        local flavour = ""
        pcall(function() flavour = core.getFallback("Level_Up_Level" .. newLevel) or "" end)
        if flavour == "" then
            pcall(function() flavour = core.getFallback("Level_Up_Default") or "" end)
        end

        -- Class image, from the SPECIALIZATION counters. Unlike the per-attribute counters these
        -- accumulate over the whole game and are never reset at level-up.
        local spec = { combat = 0, magic = 0, stealth = 0 }
        pcall(function()
            local s = levelStat.skillIncreasesForSpecialization
            spec.combat = math.floor(s.combat or 0)
            spec.magic = math.floor(s.magic or 0)
            spec.stealth = math.floor(s.stealth or 0)
        end)
        local image = levelUpClassImage(spec.combat, spec.magic, spec.stealth)

        emit(string.format(
            'COMPANION_LEVELUP_START:{"level":%d,"flavour":"%s","image":"%s",' ..
                '"combat":%d,"magic":%d,"stealth":%d}',
            newLevel, jsonEscape(flavour), jsonEscape(image), spec.combat, spec.magic, spec.stealth))

        -- One line per attribute. Iterated from the RECORD STORE, so a mod that adds attributes is
        -- carried through instead of being cut off at a hardcoded 8.
        for _, rec in ipairs(core.stats.Attribute.records) do
            local id = rec.id
            local base, count = 0, 0
            pcall(function() base = math.floor(types.Actor.stats.attributes[id](self).base) end)
            pcall(function() count = math.floor(levelStat.skillIncreasesForAttribute[id] or 0) end)

            local mult = levelUpMultiplierFor(count)
            -- Engine clamps the DISPLAYED multiplier to what is actually reachable, so an attribute
            -- at 98 shows x2 even if the raw table says x5.
            local room = 100 - base
            if mult > room then mult = room end
            if mult < 0 then mult = 0 end
            local disabled = (base >= 100)

            -- Which skills GOVERN this attribute, for the info panel. Deliberately NOT a per-skill
            -- contribution breakdown: the engine stores only a bare per-attribute count, so naming
            -- which skills actually fed it is not recoverable and would be invented.
            local skills = {}
            for _, srec in ipairs(core.stats.Skill.records) do
                if srec.attribute == id then
                    skills[#skills + 1] = string.format('"%s"', jsonEscape(srec.name or srec.id))
                end
            end

            emit(string.format(
                'COMPANION_LEVELUP_ATTR:{"id":"%s","name":"%s","desc":"%s","icon":"%s",' ..
                    '"base":%d,"count":%d,"mult":%d,"disabled":%s,"skills":[%s]}',
                jsonEscape(id), jsonEscape(rec.name or id), jsonEscape(rec.description or ""),
                jsonEscape(rec.icon or ""), base, count, mult,
                disabled and "true" or "false", table.concat(skills, ',')))
        end

        emit('COMPANION_LEVELUP_END')
    end)
    if not ok then
        emit('COMPANION_DEBUG: level up export FAILED: ' .. tostring(err))
    end
end

-- Container open/close, driven by the omw/ui.lua UiModeChanged event
-- ({oldMode, newMode, arg}). arg is the container/corpse/NPC being opened.
local function onUiModeChanged(data)
    -- GM_MainMenu ("MainMenu") is the pause/options menu (Start button). It is
    -- distinct from Container/Dialogue/Barter/etc., so it uniquely identifies the
    -- pause menu opening and closing.
    pcall(function()
        local MM = interfaces.UI.MODE.MainMenu
        if data.newMode == MM then
            emit('COMPANION_PAUSE_MENU_OPEN:')
        elseif data.oldMode == MM and data.newMode ~= MM then
            emit('COMPANION_PAUSE_MENU_CLOSED:')
        end
    end)

    -- DS map: the CLOSE edge for EVERY exit -- the minimap tap's own removeMode, controller B,
    -- Escape, or anything else that pops the Interface mode. This is what stops the DS map being
    -- left mounted (and the native map suppressed) after the player backed out with B.
    --
    -- Sep 10 2026: the minimap tap used to emit its own close edge inline in the openmap handler,
    -- two Lua updates ahead of this one. It no longer does -- see the long note there. This is now
    -- the SINGLE close-edge emitter, which is what keeps our unmount in step with third-party Lua
    -- UI windows that hide on this same event. Do not re-add an inline emit to a close path.
    -- (The OPEN edge is still emitted inline, on purpose.)
    pcall(function()
        local IF = interfaces.UI.MODE.Interface
        if data.oldMode == IF and data.newMode ~= IF then
            emit('COMPANION_MAPMODE:0')
        end
    end)

    -- Level up. Reuses this same UiModeChanged mechanism rather than adding a native open/closed
    -- signal: GM_Levelup maps to the 'LevelUp' Lua UI mode, and both edges reach here (pushGuiMode
    -- and popGuiMode both call uiModeChanged). The CLOSE edge covers every exit -- the native
    -- commit's removeGuiMode as well as anything else that pops the mode -- so the bottom screen
    -- can never be left showing a level-up that is already over.
    pcall(function()
        local LU = interfaces.UI.MODE.LevelUp
        if data.newMode == LU then
            exportLevelUp()
        elseif data.oldMode == LU and data.newMode ~= LU then
            emit('COMPANION_LEVELUP_CLOSED:')
        end
    end)

    local isContainer = false
    local ok = pcall(function()
        isContainer = (data.newMode == interfaces.UI.MODE.Container)
    end)
    if not ok then return end
    if isContainer and data.arg then
        containerObj = data.arg
        containerIsCorpse = false
        pcall(function()
            containerIsCorpse = types.Actor.objectIsInstance(data.arg)
                and types.Actor.isDead(data.arg)
        end)
        -- pickpocket = a living (non-corpse) actor; excludes corpses AND plain chests.
        containerIsPickpocket = false
        pcall(function()
            containerIsPickpocket = types.Actor.objectIsInstance(data.arg) and not containerIsCorpse
        end)
        containerHiddenSids = computeHiddenSids()   -- roll the Sneak-hidden set ONCE
        lastContainerJson = nil
        containerReexportTicks = 0
        containerCloseAfterRefresh = false
        exportContainer(true)
    elseif containerObj ~= nil and not isContainer then
        containerObj = nil
        containerIsPickpocket = false
        containerHiddenSids = nil
        lastContainerJson = nil
        containerReexportTicks = 0
        containerCloseAfterRefresh = false
        emit('COMPANION_CONTAINER_CLOSED:')
    end
end

-- ===== Handlers =====

local function onUpdate(dt)
    statsTimer = statsTimer + dt
    if statsTimer >= STATS_INTERVAL then
        statsTimer = 0
        exportStats()
    end
    slowTimer = slowTimer + dt
    if slowTimer >= SLOW_INTERVAL then
        slowTimer = 0
        exportSpells()
        exportSpellChances()
        exportSelectedSpell()
        exportInventory()
        exportEquipment()
        exportAmmo()
        exportEquippedCharge()
        exportActiveEffects()
        exportCharacter()
        exportCharacterDetail()
        exportTarget()
        exportPlayerStatus()
        exportDoorMarkers()
        exportNightWeight()
        exportWeather()
        exportDevState()
    end
    journalTimer = journalTimer + dt
    if journalTimer >= JOURNAL_INTERVAL then
        journalTimer = 0
        exportJournal()
        -- Rides the journal tick rather than the 0.2s slow one: the quest list changes about as
        -- often as the journal does, and both are change-detected, so an unchanged tick costs one
        -- walk of getQuests() every 5s instead of every 0.2s.
        exportQuests()
    end
end

-- Fires every real frame, INCLUDING while the game is paused (luamanagerimp.cpp
-- calls onFrame with the real frame duration regardless of pause, whereas onUpdate
-- gets dt=0 when paused). The container GUI pauses the game, so this is the ONLY
-- place a post-transfer refresh can run while the looting overlay is open. Only
-- does work when a container is open and a transfer is pending, so it's free
-- otherwise. Refreshes BOTH sides: exportContainer (the container list, change-
-- detected) and exportInventory (the player list, which is otherwise frozen by the
-- paused slow tick). Throttled so a transfer emits ~3 refreshes over ~0.24s, which
-- covers the async moveInto completing (~1-2 frames).
local function onFrame(dt)
    if containerObj and containerReexportTicks > 0 then
        containerRefreshTimer = containerRefreshTimer + dt
        if containerRefreshTimer >= CONTAINER_REFRESH_INTERVAL then
            containerRefreshTimer = 0
            containerReexportTicks = containerReexportTicks - 1
            exportContainer(false)
            exportInventory()
        end
    end
end

local function onActive()
    -- NOTE: we deliberately do NOT call ui.setConsoleMode("Companion") here any more.
    --
    -- That set the REAL console's persistent mode for the whole session, and console.cpp keys three
    -- behaviours off a non-empty mode: it echoes "<mode> <command>" instead of "> <command>", it
    -- routes EVERY typed command to Lua and `return`s before the MWScript path, and it disables Tab
    -- completion. Net effect for a player: typing anything into the console printed
    -- "Companion <command>" and then silently did nothing, because our onConsoleCommand accepted it
    -- (mode matched) and dispatchCommand dropped it for lacking the "CMP:" prefix. It also broke
    -- OpenMW's own Lua console (omw/console/player.lua only recognises `lua`/`luap`/... when
    -- mode == ''), and stomped the Lua[...] modes that script sets for itself.
    --
    -- The CMP: channel does NOT depend on this. Commands injected from Kotlin arrive via
    -- drainCompanionCommands -> handleConsoleCommand("Companion", cmd, ptr), which passes that
    -- string as a literal ARGUMENT; LuaManager::handleConsoleCommand forwards its parameter
    -- straight to PlayerScripts::consoleCommand -> the onConsoleCommand engine handlers, never
    -- reading the console window's own mConsoleMode. So the `mode ~= "Companion"` guard below still
    -- matches injected commands, and now correctly ignores anything the player types.
    exportJournal()
    exportQuests()
    -- Re-apply the exterior night ambient floor. Weather records are engine data rebuilt from
    -- content files on every game start and are NOT stored in the .omwsave, so the write has to be
    -- redone each session; onActive also fires on the script recreated after a load. Kotlin pushes
    -- the current slider value right after this, which is what actually sets a non-zero floor --
    -- this call re-establishes whatever value this Lua state already knows about.
    applyNightAmbientFloor()
    -- ...and ask Kotlin to re-push it. This script's locals do NOT survive a load (LuaManager::
    -- clear() destroys the player script and a fresh one is built), so nightLift is back at 0 here
    -- and the call above would otherwise silently restore vanilla nights until the slider is next
    -- touched. Kotlin answers with CMP:night_brightness.
    emit('COMPANION_REQUEST_SETTINGS:')
    -- Force-dismiss the bottom-screen options overlay after a game LOAD.
    -- Loading from the pause menu tears down GM_MainMenu, but the resulting
    -- UiModeChanged Lua event is queued via sendEvent and then wiped by the
    -- same-frame loadGame -> LuaManager::clear() (mLuaEvents.clear()), so our
    -- UiModeChanged handler never fires COMPANION_PAUSE_MENU_CLOSED and the
    -- overlay sticks. onActive fires on the freshly re-created player script
    -- after load (objectAddedToScene -> OnActive), which is exactly the moment
    -- to clear stale pause-menu state. Unconditional emit is safe: onActive
    -- can't fire while idle in the pause menu, and CLOSED-when-already-closed
    -- is a no-op on the Kotlin side. (A tracking boolean would not survive the
    -- load — clear() destroys this script instance, so locals reset.)
    emit('COMPANION_PAUSE_MENU_CLOSED:')
    -- Tell Kotlin which save this is. onActive is the right moment: it runs after onInit/onLoad
    -- (script creation always precedes activation), and it fires again on the recreated script
    -- after every load, so switching saves at runtime re-buckets the manual journal automatically.
    emitSaveId()
end

-- Global-script callback: the bulk transfer (take-all / dispose) has been queued in
-- companion_global.lua, so close the container window NOW. Driven by an event (not an onFrame
-- timer) so it fires reliably — while a container is open the game is paused and frames don't
-- advance dt / don't render while idle, so any timed close would stall until the next input.
-- Sent AFTER the moveInto loop, so the transfer's deferred adds are already queued (and run in
-- applyDelayedActions) before this closes. removeMode -> UiModeChanged clears containerObj + the flag.
local function onContainerCloseRequest()
    containerCloseAfterRefresh = false
    pcall(function() interfaces.UI.removeMode(interfaces.UI.MODE.Container) end)
end

return {
    engineHandlers = {
        onUpdate = onUpdate,
        onFrame = onFrame,
        onActive = onActive,
        onConsoleCommand = onConsoleCommand,
        -- Save-identity token (see mintSaveId): minted on a new game, round-tripped through the
        -- .omwsave on save/load. Backs the per-save bucketing of manual journal entries.
        onInit = onInit,
        onSave = onSave,
        onLoad = onLoad,
    },
    eventHandlers = {
        CompanionCombatTarget = onCombatTarget,
        Hit = onPlayerHit,
        UiModeChanged = onUiModeChanged,
        CompanionContainerClose = onContainerCloseRequest,
    },
}