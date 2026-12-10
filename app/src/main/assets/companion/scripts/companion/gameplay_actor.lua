--------------------------------------------------------------------------------
-- OpenMW-DS gameplay options, actor half: ARROWS STICK IN ENEMIES, GUARANTEED ARROW HITS and
-- GUARANTEED MELEE HITS (the melee half added Dec 10 2026, not part of Stealth Archer).
--
-- Ported Dec 9 2026 from the developer's own Stealth Archer mod (actor.lua), keeping ONLY the two
-- parts original to it. Bullseye's distance/headshot/sneak damage scaling, its ammo-retrieval
-- dials, Arrow Stick's terrain sticking and Impact Effects are deliberately NOT here. The full
-- reasoning behind every engine reference below lives in that mod's actor.lua and CLAUDE.md.
--
-- The options come from gameplay_options.lua, written by the launcher before the game starts.
-- They never change in game, so they are read once.
--
-- DAMAGE SCALING (developer's decision, Dec 10 2026): with a guaranteed hit, EVERY hit (natural or
-- converted) deals its damage multiplied by the hit chance the engine would have rolled against, so
-- the average damage over a fight matches vanilla but no swing or shot is wasted. A 40% chance means
-- every hit lands for 40%. No floor, by decision. See hitChance below for the formula.
--
-- EXCEPTIONS (developer's intent, Dec 10 2026: "same number of presses to kill as vanilla, but it
-- always hits; ranged headshots and stealth are the exception"):
--   * SNEAK ATTACKS (player sneaking, victim not in combat) are never scaled down, and a converted
--     one gets the engine's own critical multiplier (melee fCombatCriticalStrikeMult x4, ranged
--     fCombatKODamageMult x1.5) plus its sound/message, which the miss path skips.
--     A NATURAL sneak hit also gets the critical if the engine's own awareness roll denied it
--     (detected by recomputing the deterministic pre-critical damage and comparing), so sneaking at
--     a target that is not fighting ALWAYS crits, whatever the hit roll did (developer, Dec 10 2026).
--   * RANGED HEADSHOTS by the player (top 15% of the bounding box, the same test Bullseye and
--     Stealth Archer use) are never scaled down, and deal x1.5 with the "critical damage" sound, on
--     targets that have a head (HAS_HEAD below). Done here rather than by Bullseye because
--     Bullseye's actor script keeps its "headshottable" flag in memory only (no onSave/onLoad), so
--     after any save load its headshots never fire (found on device Dec 10 2026). The Bullseye
--     preset sets Bullseye's own headshot bonus to 0 so the two never stack.
--
-- DO NOT run this alongside the standalone Stealth Archer mod with these options on: both would
-- stick an arrow per hit. (The mod is unreleased, so no launcher warning exists for it.)
--------------------------------------------------------------------------------

local anim  = require('openmw.animation')
local core  = require('openmw.core')
local self  = require('openmw.self')
local types = require('openmw.types')
local util  = require('openmw.util')

local options = require('scripts.companion.gameplay_options')
local STICK = options.stickArrows == true
local CONVERT = options.guaranteedHit == true
local CONVERT_MELEE = options.guaranteedMeleeHit == true
local I = require('openmw.interfaces')
local storage = require('openmw.storage')
local sharedState = storage.globalSection('CompanionGameplay_State')

--------------------------------------------------------------------------------
-- Tunables (Stealth Archer's shipped values)
--------------------------------------------------------------------------------

-- Hard cap on stuck arrows per actor. Not cosmetic: every attached VFX permanently flips
-- `mHasMagicEffects`, so the engine scans that actor's subtree every frame while it exists.
local MAX_ARROWS_PER_ACTOR = 10
-- Units pushed along the flight direction so the head buries instead of floating on the skin.
local EMBED_DEPTH = 4.0
-- Sign of the pitch rotation (rotateX turns around NEGATIVE X; arrow meshes are nose-forward).
local PITCH_SIGN = -1
-- How far off centre (fraction of half-width) a hit counts as a limb rather than the torso.
local LIMB_LATERAL_THRESHOLD = 0.45
-- Seconds between "was ammo looted off this corpse?" checks; simulation time, so it stands still
-- while the loot window is open and arrows vanish the moment it closes.
local LOOT_POLL_INTERVAL = 1.0

-- Engine settings with no Lua binding; these mirror settings-default.cfg. See Stealth Archer.
local ENCHANTED_WEAPONS_ARE_MAGICAL = true
local ONLY_APPROPRIATE_AMMO_BYPASSES_RESISTANCE = false

--------------------------------------------------------------------------------
-- Bone tables (standard Bip01 rig; every name is probed, since addVfx THROWS on an unknown bone)
--------------------------------------------------------------------------------

local BONE_GROUPS = {
    head    = { 'Bip01 Head', 'Bip01 Neck' },
    chest   = { 'Bip01 Spine2', 'Bip01 Spine1', 'Bip01 Neck' },
    armL    = { 'Bip01 L UpperArm', 'Bip01 L Forearm', 'Bip01 L Clavicle' },
    armR    = { 'Bip01 R UpperArm', 'Bip01 R Forearm', 'Bip01 R Clavicle' },
    abdomen = { 'Bip01 Spine1', 'Bip01 Spine' },
    pelvis  = { 'Bip01 Pelvis', 'Bip01 Spine' },
    legL    = { 'Bip01 L Thigh', 'Bip01 L Calf' },
    legR    = { 'Bip01 R Thigh', 'Bip01 R Calf' },
}
local BONE_FALLBACKS = { 'Bip01 Spine1', 'Bip01 Spine', 'Bip01 Pelvis', 'Bip01', 'Root Bone' }

--------------------------------------------------------------------------------
-- State. Deliberately NOT persisted: attachments are never serialized, cell reload restores only
-- real magic particles, and resting clears every effect, so arrows do not survive any of those.
--------------------------------------------------------------------------------

local stuck = {}        -- { id = vfxId, ammo = recordId }, oldest first
local stickCounter = 0
local ammoBaseline = {} -- ammo recordId -> count last seen, diffed by pollLooting
local lootPollTimer = 0

local atan2 = math.atan2 or function(y, x) return math.atan(y, x) end

local function clamp(v, lo, hi)
    if v < lo then return lo elseif v > hi then return hi else return v end
end

--------------------------------------------------------------------------------
-- Arrows stick in enemies
--------------------------------------------------------------------------------

local function firstExistingBone(names)
    for _, name in ipairs(names) do
        if anim.hasBone(self, name) then return name end
    end
    for _, name in ipairs(BONE_FALLBACKS) do
        if anim.hasBone(self, name) then return name end
    end
    return nil
end

-- normHeight: 0 at the feet, 1 at the top of the bounding box. lateral: fraction of half-width,
-- positive towards the actor's right.
local function chooseBoneGroup(normHeight, lateral)
    local limb = math.abs(lateral) > LIMB_LATERAL_THRESHOLD
    if normHeight >= 0.85 then
        return 'head'
    elseif normHeight >= 0.55 then
        if limb then return lateral > 0 and 'armR' or 'armL' end
        return 'chest'
    elseif normHeight >= 0.40 then
        return 'abdomen'
    elseif normHeight >= 0.28 then
        return 'pelvis'
    else
        return lateral > 0 and 'legR' or 'legL'
    end
end

-- World vector in the actor's frame. Yaw convention: forward is (sin yaw, cos yaw, 0).
local function toActorFrame(worldVec, yaw)
    local fx, fy =  math.sin(yaw),  math.cos(yaw)
    local rx, ry =  math.cos(yaw), -math.sin(yaw)
    return {
        right   = worldVec.x * rx + worldVec.y * ry,
        forward = worldVec.x * fx + worldVec.y * fy,
        up      = worldVec.z,
    }
end

-- The single removal path. Always one tracked id: removeVfx(self, '') would strip every effect on
-- the actor, the engine's own magic VFX included.
local function removeOldestStuck()
    local oldest = table.remove(stuck, 1)
    if oldest and oldest.id and oldest.id ~= '' then
        anim.removeVfx(self, oldest.id)
        return oldest
    end
    return nil
end

local function refreshAmmoBaseline()
    local inv = types.Actor.inventory(self.object)
    ammoBaseline = {}
    for _, entry in ipairs(stuck) do
        if entry.ammo and ammoBaseline[entry.ammo] == nil then
            ammoBaseline[entry.ammo] = inv:countOf(entry.ammo)
        end
    end
end

-- No inventory-change event exists, so looting is observed by polling, and only acted on once the
-- actor is DEAD (a living archer spends its own arrows; a pickpocket would otherwise strip them).
local function pollLooting()
    if #stuck == 0 then return end
    if not types.Actor.isDead(self.object) then
        refreshAmmoBaseline()
        return
    end
    local inv = types.Actor.inventory(self.object)
    local taken = 0
    local seen = {}
    for _, entry in ipairs(stuck) do
        local ammoId = entry.ammo
        if ammoId and not seen[ammoId] then
            seen[ammoId] = true
            local now = inv:countOf(ammoId)
            local before = ammoBaseline[ammoId]
            if before and now < before then taken = taken + (before - now) end
            ammoBaseline[ammoId] = now
        end
    end
    for _ = 1, math.min(taken, #stuck) do removeOldestStuck() end
end

local function stickArrow(data)
    local record = types.Weapon.records[data.ammo]
    if not record then return end
    local model = record.model
    if not model or model == '' then return end

    local box = self.object:getBoundingBox()
    local half = box.halfSize
    if half.z <= 0 then return end

    local yaw = self.object.rotation:getYaw()
    local rel = data.hitPos - box.center
    local local_ = toActorFrame(rel, yaw)
    local normHeight = clamp((rel.z + half.z) / (2 * half.z), 0, 1)
    local lateral = 0
    if half.x > 0 then lateral = clamp(local_.right / half.x, -1, 1) end
    local bone = firstExistingBone(BONE_GROUPS[chooseBoneGroup(normHeight, lateral)])

    -- Flight direction from attacker to impact (the Hit event carries no velocity).
    local dir = util.vector3(0, 1, 0)
    if data.attacker then
        local d, len = (data.hitPos - data.attacker.position):normalize()
        if len > 0 then dir = d end
    end
    local pitch = math.asin(clamp(dir.z, -1, 1))
    -- Bone frame approximated by the actor frame (Lua cannot read bone transforms), which is why
    -- the offset stays small.
    local localYaw = atan2(dir.x, dir.y) - yaw
    local rotation = util.transform.rotateZ(localYaw) * util.transform.rotateX(PITCH_SIGN * pitch)
    local dirLocal = toActorFrame(dir, yaw)
    local offset = util.vector3(dirLocal.right * EMBED_DEPTH, dirLocal.forward * EMBED_DEPTH,
        dirLocal.up * EMBED_DEPTH)

    stickCounter = stickCounter + 1
    -- Unique per arrow, and unlike any magic effect id so death-time cleanup leaves it alone.
    local vfxId = 'openmwds_arrow_' .. tostring(self.id) .. '_' .. stickCounter

    while #stuck >= MAX_ARROWS_PER_ACTOR do
        if not removeOldestStuck() then break end
    end

    anim.addVfx(self, model, {
        vfxId = vfxId,
        boneName = bone or '',
        loop = true,            -- a static mesh has no controllers; non-looping masks itself off
        autoTransform = false,  -- we supply the transform; skip the creature auto-scale heuristic
        transform = util.transform.move(offset) * rotation,
        useAmbientLight = false,
    })

    stuck[#stuck + 1] = { id = vfxId, ammo = data.ammo }
    -- Re-baseline now: the engine's retrieval roll may just have added this very arrow.
    refreshAmmoBaseline()
end

--------------------------------------------------------------------------------
-- Guaranteed hit: a projectile that physically connects but failed the hit roll is turned into a
-- real hit. On the miss path the engine bails before computing damage, so this reproduces the
-- pre-Lua half of the pipeline in engine order (chop rolls, adjustWeaponDamage,
-- resistNormalWeapon, werewolf silver). Armour, difficulty, sound, blood and stat application
-- still happen in the engine afterwards. Known gaps, as in Stealth Archer: no native x1.5 sneak
-- multiplier on converted shots, and weapon condition wear already ran as a miss.
--------------------------------------------------------------------------------

local function rollChopDamage(record, strength)
    if not record then return 0 end
    local lo = record.chopMinDamage or 0
    local hi = record.chopMaxDamage or lo
    return lo + (hi - lo) * strength
end

local function launcherHasHealth(record)
    if not record then return false end
    local t = record.type
    return t == types.Weapon.TYPE.MarksmanBow or t == types.Weapon.TYPE.MarksmanCrossbow
end

-- nil, not 0, when unreadable: 0 would silently zero the whole hit. itemData is USERDATA, so test
-- the field rather than the container type.
local function conditionRatio(obj, record)
    if not obj or not record then return nil end
    local maxHealth = record.health or 0
    if maxHealth == 0 then return nil end
    local ok, itemData = pcall(types.Item.itemData, obj)
    if not ok or not itemData then return nil end
    local condition = itemData.condition
    if type(condition) ~= 'number' then return nil end
    return condition / maxHealth
end

local function attackerStrength(attacker)
    if not attacker then return 0 end
    local ok, stat = pcall(function() return types.Actor.stats.attributes.strength(attacker) end)
    if not ok or not stat then return 0 end
    local value = stat.modified
    if type(value) ~= 'number' then return 0 end
    return value
end

local function ownEffectMagnitude(effectId)
    local ok, effects = pcall(types.Actor.activeEffects, self)
    if not ok or not effects then return 0 end
    local ok2, effect = pcall(effects.getEffect, effects, effectId)
    if not ok2 or not effect then return 0 end
    local magnitude = effect.magnitude
    if type(magnitude) ~= 'number' then return 0 end
    return magnitude
end

local function isNormalWeapon(record)
    if not record then return false end
    if record.isSilver or record.isMagical then return false end
    local enchanted = record.enchant ~= nil and record.enchant ~= ''
    return (not enchanted) or (not ENCHANTED_WEAPONS_ARE_MAGICAL)
end

local function weaponRecordOf(obj)
    if not obj or not obj.recordId then return nil end
    return types.Weapon.records[obj.recordId]
end

local function computeConvertedDamage(data)
    local ammoRecord = types.Weapon.records[data.ammo]
    if not ammoRecord then return nil end
    local strength = data.strength or 0
    local weaponObj = data.weapon
    local weaponRecord = weaponRecordOf(weaponObj)

    -- Launcher and projectile each roll their own chop range and are summed; for a thrown weapon
    -- they are the same record, so it counts twice. That is engine behaviour: do not deduplicate.
    local damage = rollChopDamage(weaponRecord, strength) + rollChopDamage(ammoRecord, strength)

    if launcherHasHealth(weaponRecord) then
        local ratio = conditionRatio(weaponObj, weaponRecord)
        if ratio then damage = damage * ratio end
    end
    damage = damage * (core.getGMST('fDamageStrengthBase')
        + attackerStrength(data.attacker) * core.getGMST('fDamageStrengthMult') * 0.1)

    local launcherIsProjectile = weaponObj ~= nil and weaponObj.recordId == data.ammo
    local gate = launcherIsProjectile or ONLY_APPROPRIATE_AMMO_BYPASSES_RESISTANCE
        or isNormalWeapon(weaponRecord)
    if gate and isNormalWeapon(ammoRecord) then
        local net = ownEffectMagnitude(core.magic.EFFECT_TYPE.ResistNormalWeapons) / 100
            - ownEffectMagnitude(core.magic.EFFECT_TYPE.WeaknessToNormalWeapons) / 100
        if net > 1 then net = 1 end
        damage = damage * (1 - net)
    end

    if damage > 0 and ammoRecord.isSilver and types.NPC.objectIsInstance(self.object) then
        local ok, isWerewolf = pcall(types.NPC.isWerewolf, self.object)
        if ok and isWerewolf then
            damage = damage * core.getGMST('fWereWolfSilverWeaponDamageMult')
        end
    end

    if damage < 0 then damage = 0 end
    return damage
end

-- The engine skips the projectile's CastOnStrike enchantment on the miss path, so a converted hit
-- re-fires it (no VFX, no area, as documented in Stealth Archer).
local function castOnStrikeEnchantment(data)
    local ammoRecord = types.Weapon.records[data.ammo]
    if not ammoRecord then return false end
    local enchantId = ammoRecord.enchant
    if not enchantId or enchantId == '' then return false end
    local enchantment = core.magic.enchantments[enchantId]
    if not enchantment or enchantment.type ~= core.magic.ENCHANTMENT_TYPE.CastOnStrike then
        return false
    end
    local effects = enchantment.effects
    if not effects or #effects == 0 then return false end
    local indexes = {}
    for i = 1, #effects do indexes[i] = i - 1 end -- the binding takes 0-based indexes
    types.Actor.activeSpells(self):add({ id = data.ammo, effects = indexes, caster = data.attacker })
    return true
end

-- Mutates `data` only once the damage is known, so a failure never leaves a half-converted event.
local function convertMiss(data)
    local damage = computeConvertedDamage(data)
    if type(damage) ~= 'number' then return false end
    data.damage = data.damage or {}
    data.damage.health = damage -- always a number; nil would break later handlers
    data.successful = true
    return true
end

-- The engine stores the projectile in its victim at fProjectileThrownStoreChance, but only on the
-- SUCCESS path, so a converted hit would otherwise never leave an arrow to loot. Roll the same
-- vanilla chance here, so a converted hit behaves like a natural one. Enchanted ammo that fired is
-- never stored by the engine, so it is skipped here too.
local function retrieveLikeVanilla(data)
    local ammoRecord = types.Weapon.records[data.ammo]
    if not ammoRecord then return end
    if ammoRecord.enchant and ammoRecord.enchant ~= '' then return end
    local chance = (core.getGMST('fProjectileThrownStoreChance') or 0) / 100
    if chance <= 0 or math.random() > chance then return end
    core.sendGlobalEvent('CompanionGameplay_RetrieveAmmo', { actor = self.object, ammoId = data.ammo })
end

--------------------------------------------------------------------------------
-- Hit chance, as the engine computes it (combat.cpp getHitChance, creaturestats.cpp getEvasion and
-- getFatigueTerm). Read from Lua, with one approximation: the engine's "victim is unaware of the
-- player" test (awarenessCheck) has no binding, so a victim that is not yet in combat counts as
-- unaware when the attacker is the player (its evasion then drops out, as the engine does). Knocked
-- down is not readable either; Paralyze is.
--------------------------------------------------------------------------------

-- Lua skill id for a weapon record (Actor.getEquipmentSkill has no binding). nil weapon = melee
-- fists, which this script never handles.
local WEAPON_SKILL = {}
do
    local T = types.Weapon.TYPE
    WEAPON_SKILL[T.ShortBladeOneHand] = 'shortblade'
    WEAPON_SKILL[T.LongBladeOneHand] = 'longblade'
    WEAPON_SKILL[T.LongBladeTwoHand] = 'longblade'
    WEAPON_SKILL[T.BluntOneHand] = 'bluntweapon'
    WEAPON_SKILL[T.BluntTwoClose] = 'bluntweapon'
    WEAPON_SKILL[T.BluntTwoWide] = 'bluntweapon'
    WEAPON_SKILL[T.SpearTwoWide] = 'spear'
    WEAPON_SKILL[T.AxeOneHand] = 'axe'
    WEAPON_SKILL[T.AxeTwoHand] = 'axe'
    WEAPON_SKILL[T.MarksmanBow] = 'marksman'
    WEAPON_SKILL[T.MarksmanCrossbow] = 'marksman'
    WEAPON_SKILL[T.MarksmanThrown] = 'marksman'
    WEAPON_SKILL[T.Arrow] = 'marksman'
    WEAPON_SKILL[T.Bolt] = 'marksman'
end

local function num(v) return type(v) == 'number' and v or 0 end

local function attributeOf(actor, name)
    local ok, stat = pcall(function() return types.Actor.stats.attributes[name](actor) end)
    return ok and stat and num(stat.modified) or 0
end

local function effectOf(actor, effectId)
    local ok, effects = pcall(types.Actor.activeEffects, actor)
    if not ok or not effects then return 0 end
    local ok2, effect = pcall(effects.getEffect, effects, effectId)
    if not ok2 or not effect then return 0 end
    return num(effect.magnitude)
end

-- creaturestats.cpp getFatigueTerm.
local function fatigueTerm(actor)
    local ok, stat = pcall(function() return types.Actor.stats.dynamic.fatigue(actor) end)
    local normalised = 1
    if ok and stat then
        local max = num(stat.base) + num(stat.modifier)
        if math.floor(max) ~= 0 then normalised = math.max(0, num(stat.current) / max) end
    end
    return core.getGMST('fFatigueBase') - core.getGMST('fFatigueMult') * (1 - normalised)
end

-- NPC: the skill itself. Creature: its Combat / Magic / Stealth rating by the skill's
-- specialisation (Creature::getSkill). NOTE Marksman and Short Blade are STEALTH skills.
local function skillValue(actor, skillId)
    if types.NPC.objectIsInstance(actor) then
        local ok, stat = pcall(function() return types.NPC.stats.skills[skillId](actor) end)
        return ok and stat and num(stat.modified) or 0
    end
    local okR, rec = pcall(types.Creature.record, actor)
    if not okR or not rec then return 0 end
    local okS, skillRec = pcall(function() return core.stats.Skill.records[skillId] end)
    local spec = okS and skillRec and skillRec.specialization or 'combat'
    if spec == 'magic' then return num(rec.magicSkill) end
    if spec == 'stealth' then return num(rec.stealthSkill) end
    return num(rec.combatSkill)
end

local function victimInCombat()
    local ok, targets = pcall(I.AI.getTargets, 'Combat')
    return ok and type(targets) == 'table' and #targets > 0
end

-- The engine's sneak-attack condition, minus its awareness roll (no binding): the player attacks
-- while sneaking and this actor is not fighting anyone yet.
-- A sneak attack = the sneak icon is showing (sneaking AND undetected) and the target is not
-- fighting. The engine applies the same rule to its own critical when a guaranteed-hit option is on
-- (companion-gameplay-combat.patch). Falls back to "sneaking" on an engine without the patch.
local function playerHidden()
    local ok, hidden = pcall(function() return types.Actor._companionSneakHidden() end)
    if ok and type(hidden) == 'boolean' then return hidden end
    return sharedState:get('playerSneaking') == true
end

local function isSneakAttack(attacker)
    if not attacker or not types.Player.objectIsInstance(attacker) then return false end
    if not playerHidden() then return false end
    return not victimInCombat()
end

-- A NATURAL sneak hit: did the engine already apply its critical? Engine weapon damage has no
-- random part (min + (max - min) * draw strength), so recompute the plain figure and compare. A
-- ratio near 1 means its awareness roll said "noticed" and no critical was applied; then apply it
-- here, so sneaking always crits. 0 damage (blocked, resisted) is left alone.
local function ensureSneakCritical(data, plainDamage, mult, melee)
    if type(plainDamage) ~= 'number' or plainDamage <= 0 then return end
    local actual = type(data.damage) == 'table' and data.damage.health
    if type(actual) ~= 'number' or actual <= 0 then return end
    if actual / plainDamage >= (1 + mult) / 2 then return end -- already critical
    data.damage.health = actual * mult
    data.attacker:sendEvent('CompanionGameplay_Critical', { melee = melee })
end

local HEADSHOT_MULT = 1.5

-- Which targets have a head: Bullseye's rule (headshotConfig/parser.lua + vanilla.yaml): every NPC,
-- creatures of type Humanoid / Daedra / Undead, plus named vanilla models, minus its blacklist.
local HEAD_MODELS = {
    almalexia = true, almalexia_warrior = true, byagram = true, cr_draugr = true,
    draugrlord = true, frostgiant = true, goblin01 = true, goblin02 = true, goblin03 = true,
    ['golden saint'] = true, ['ice troll'] = true, iceminion = true, icemraider = true,
    ['kwama warrior'] = true, lordvivec = true, sphere_centurions = true, spherearcher = true,
    spriggan = true, steam_centurions = true, udyrfrykte = true, skinnpc = true,
}
local NO_HEAD_MODELS = { undeadwolf_2 = true }

local hasHeadCache = nil
local function hasHead()
    if hasHeadCache ~= nil then return hasHeadCache end
    local result = false
    if types.NPC.objectIsInstance(self.object) then
        result = true
    else
        local ok, rec = pcall(types.Creature.record, self.object)
        if ok and rec then
            local stem = tostring(rec.model or ''):lower():match('([^/\\]+)%.nif$') or ''
            local T = types.Creature.TYPE
            if NO_HEAD_MODELS[stem] then
                result = false
            elseif rec.type == T.Humanoid or rec.type == T.Daedra or rec.type == T.Undead
                or HEAD_MODELS[stem] then
                result = true
            end
        end
    end
    hasHeadCache = result
    return result
end

-- Bullseye's / Stealth Archer's headshot test: the hit lands in the top 15% of the bounding box.
local function isHeadshot(hitPos)
    if not hitPos then return false end
    local box = self.object:getBoundingBox()
    local half = box.halfSize
    if half.z <= 0 then return false end
    return (hitPos.z - box.center.z + half.z) / (2 * half.z) > 0.85
end

-- 0..1, the chance the engine's roll0to99 would have passed.
local function hitChance(attacker, skillId)
    local E = core.magic.EFFECT_TYPE
    local defense = 0
    local victimFatigue = types.Actor.stats.dynamic.fatigue(self)
    if num(victimFatigue.current) >= 0 then
        local unaware = isSneakAttack(attacker)
        if not (unaware or effectOf(self, E.Paralyze) > 0) then
            defense = (attributeOf(self, 'agility') / 5 + attributeOf(self, 'luck') / 10)
                * fatigueTerm(self) + math.min(100, effectOf(self, E.Sanctuary))
        end
        local inviso = core.getGMST('fCombatInvisoMult')
        defense = defense + math.min(100, inviso * effectOf(self, E.Chameleon))
            + math.min(100, inviso * effectOf(self, E.Invisibility))
    end
    local attack = (skillValue(attacker, skillId) + attributeOf(attacker, 'agility') / 5
        + attributeOf(attacker, 'luck') / 10) * fatigueTerm(attacker)
        + effectOf(attacker, E.FortifyAttack) - effectOf(attacker, E.Blind)
    local chance = math.floor(attack - defense + 0.5) / 100
    if chance < 0 then return 0 end
    if chance > 1 then return 1 end
    return chance
end

local function scaleByHitChance(data, skillId)
    if not data.attacker or type(data.damage) ~= 'table' then return end
    if type(data.damage.health) ~= 'number' then return end
    data.damage.health = data.damage.health * hitChance(data.attacker, skillId)
end

--------------------------------------------------------------------------------
-- Guaranteed melee hits (player, weapons only, by decision). The melee miss path (Npc::hit with
-- success false) sends the same Hit event with successful = false and NO damage, and the engine
-- re-reads both after the handlers, so the damage is rebuilt here in engine order: the attack
-- type's range by draw strength, condition, strength, resistNormalWeapon, werewolf silver.
-- Not rebuilt (all on the engine's success branch, unreachable from Lua): shield block, the
-- unaware x4 critical, the knocked-down multiplier, elemental shields, disease, and (by decision)
-- the on-strike enchantment.
--------------------------------------------------------------------------------

local ATTACK_RANGE = { [0] = 'chop', [1] = 'slash', [2] = 'thrust' }

local function computeMeleeDamage(data, weaponRecord)
    local kind = ATTACK_RANGE[data.type] or 'chop'
    local lo = num(weaponRecord[kind .. 'MinDamage'])
    local hi = weaponRecord[kind .. 'MaxDamage'] or lo
    local damage = lo + (num(hi) - lo) * num(data.strength)
    local ratio = conditionRatio(data.weapon, weaponRecord) -- every melee weapon has health
    if ratio then damage = damage * ratio end
    damage = damage * (core.getGMST('fDamageStrengthBase')
        + attackerStrength(data.attacker) * core.getGMST('fDamageStrengthMult') * 0.1)
    if isNormalWeapon(weaponRecord) then
        local net = ownEffectMagnitude(core.magic.EFFECT_TYPE.ResistNormalWeapons) / 100
            - ownEffectMagnitude(core.magic.EFFECT_TYPE.WeaknessToNormalWeapons) / 100
        if net > 1 then net = 1 end
        damage = damage * (1 - net)
    end
    if damage > 0 and weaponRecord.isSilver and types.NPC.objectIsInstance(self.object) then
        local ok, isWerewolf = pcall(types.NPC.isWerewolf, self.object)
        if ok and isWerewolf then damage = damage * core.getGMST('fWereWolfSilverWeaponDamageMult') end
    end
    if damage < 0 then damage = 0 end
    return damage
end

local function onMeleeHit(data)
    if not data.attacker or not types.Player.objectIsInstance(data.attacker) then return end
    local weaponRecord = weaponRecordOf(data.weapon)
    if not weaponRecord then return end -- fists keep the vanilla roll
    local skillId = WEAPON_SKILL[weaponRecord.type]
    if not skillId or skillId == 'marksman' then return end

    local sneak = isSneakAttack(data.attacker)
    if not data.successful then
        local ok, damage = pcall(computeMeleeDamage, data, weaponRecord)
        if not ok or type(damage) ~= 'number' then return end
        if sneak then
            damage = damage * core.getGMST('fCombatCriticalStrikeMult')
            pcall(function() data.attacker:sendEvent('CompanionGameplay_Critical', { melee = true }) end)
        end
        data.damage = data.damage or {}
        data.damage.health = damage
        data.successful = true
        -- The engine withholds weapon XP on a miss; the converted hit earns it.
        pcall(function()
            data.attacker:sendEvent('CompanionGameplay_ConvertedHitXP', { skill = skillId })
        end)
    elseif sneak then
        local ok, plain = pcall(computeMeleeDamage, data, weaponRecord)
        if ok then
            pcall(ensureSneakCritical, data, plain, core.getGMST('fCombatCriticalStrikeMult'), true)
        end
    end
    if not sneak then pcall(scaleByHitChance, data, skillId) end
end

--------------------------------------------------------------------------------

local function onHit(data)
    if data.sourceType == 'melee' then
        if CONVERT_MELEE and not types.Player.objectIsInstance(self.object) then onMeleeHit(data) end
        return
    end
    if data.sourceType ~= 'ranged' then return end
    if not data.ammo or not data.hitPos then return end
    -- Never the player: converting the player's own incoming misses was never asked for.
    if types.Player.objectIsInstance(self.object) then return end

    local sneak = CONVERT and isSneakAttack(data.attacker)
    local convertedHit = false
    if CONVERT and not data.successful then
        local ok = pcall(convertMiss, data)
        if ok and data.successful and sneak and type(data.damage.health) == 'number' then
            data.damage.health = data.damage.health * core.getGMST('fCombatKODamageMult')
            pcall(function() data.attacker:sendEvent('CompanionGameplay_Critical', { melee = false }) end)
        end
        if ok and data.successful then
            convertedHit = true
            pcall(castOnStrikeEnchantment, data)
            pcall(retrieveLikeVanilla, data)
            -- The engine withholds Marksman XP on a miss; the player earns it for a converted hit.
            if data.attacker and types.Player.objectIsInstance(data.attacker) then
                pcall(function()
                    data.attacker:sendEvent('CompanionGameplay_ConvertedHitXP', { skill = 'marksman' })
                end)
            end
        end
    end
    if sneak and data.successful and not convertedHit then
        local ok, plain = pcall(computeConvertedDamage, data) -- the same formula the engine used
        if ok then
            pcall(ensureSneakCritical, data, plain, core.getGMST('fCombatKODamageMult'), false)
        end
    end
    local headshot = data.attacker and types.Player.objectIsInstance(data.attacker) and CONVERT
        and data.successful and hasHead() and isHeadshot(data.hitPos)
    -- Body shots AND non-sneak headshots are scaled by hit chance; a headshot is then x1.5 of that
    -- (developer, Dec 10 2026: "1.5x a body shot"). Sneak shots are never scaled.
    -- Skill is the launcher's (or the thrown weapon's), as combat.cpp uses.
    if CONVERT and data.successful and data.attacker and not sneak then
        local rec = weaponRecordOf(data.weapon) or types.Weapon.records[data.ammo]
        local skill = rec and WEAPON_SKILL[rec.type] or 'marksman'
        pcall(scaleByHitChance, data, skill)
    end
    if headshot and type(data.damage) == 'table' and type(data.damage.health) == 'number' then
        data.damage.health = data.damage.health * HEADSHOT_MULT
        -- One crit sound per shot: a sneak shot already played it.
        if not sneak then
            pcall(function() data.attacker:sendEvent('CompanionGameplay_Critical', { melee = false }) end)
        end
    end
    -- Stagger only on sneak crits and headshots: any other projectile hit skips the engine's
    -- knockdown / hit recovery (companionStagger is read by Actor._onHit, the patch above).
    if CONVERT and data.successful then
        data.companionStagger = (sneak or headshot) and true or false
    end
    if not STICK or not data.successful then return end
    if not anim.hasAnimation(self) then return end -- addVfx throws without an Animation
    pcall(stickArrow, data)
end

local function onUpdate(dt)
    if #stuck == 0 then return end
    lootPollTimer = lootPollTimer + dt
    if lootPollTimer < LOOT_POLL_INTERVAL then return end
    lootPollTimer = 0
    pcall(pollLooting)
end

local function onDied()
    if #stuck == 0 then return end
    pcall(refreshAmmoBaseline)
end

-- No option on: register nothing, so the script costs nothing at all.
if not STICK and not CONVERT and not CONVERT_MELEE then
    return {}
end

return {
    engineHandlers = { onUpdate = onUpdate },
    -- `Hit` as a raw local event (not I.Combat.addOnHitHandler) so this runs before every Combat
    -- handler and the armour/difficulty pass sees the converted damage. Returns nil on every path.
    eventHandlers = { Died = onDied, Hit = onHit },
}
