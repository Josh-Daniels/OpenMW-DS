-- OpenMW-DS gameplay options, global half.
--  * Only global scripts may create objects, so the actor script's "store the arrow in the victim
--    like a natural hit would" lands here.
--  * Only global scripts may WRITE a global storage section, so the launcher's Bullseye preset
--    buttons (Dec 10 2026) are applied here.
local storage = require('openmw.storage')
local world = require('openmw.world')
local types = require('openmw.types')

local options = require('scripts.companion.gameplay_options')

--------------------------------------------------------------------------------
-- Bullseye preset. The launcher writes `bullseyePreset = '<mode>:<stamp>'` (mode 'recommended' or
-- 'defaults', stamp = when the button was pressed). It is applied ONCE: the last applied value is
-- remembered in our own global section, so changes the player makes afterwards on Bullseye's own
-- settings page are never overwritten.
--
-- Bullseye's groups are `permanentStorage = true` global sections, and the settings framework only
-- seeds a default when a value is nil (omw/settings/common.lua), so values written here persist
-- and show on Bullseye's page. Keys verified against Bullseye's settingsGlobal.lua.
--
-- 'recommended' (revised Dec 10 2026 to the developer's intent: body hits cost the same presses as
-- vanilla, ranged headshots and stealth are the bonus): NO distance scaling (base 1, both distance
-- terms 0), Bullseye headshot bonus 0 (OpenMW-DS applies headshots itself, see gameplay_actor.lua),
-- ammo retrieval topping the engine's 25%
-- up to a 75% total, no movement debuff / sneak buff, no per-shot multiplier message. The first
-- draft copied Stealth Archer's 0.48 -> 0.175 distance curve; that cut damage twice on top of the
-- hit-chance scaling, so it was dropped.
--------------------------------------------------------------------------------

local PRESETS = {
    recommended = {
        SettingsBullseye_damageMult = {
            baseMult = 1, defaultDmgMinDistance = 0, defaultDmgMaxDistance = 0,
            distanceDamageFalloff = 0, distanceDamageBuildup = 0, headshotMultiplier = 0,
            maxTotalMult = 3, minTotalMult = 0.25, showMultMessage = false,
        },
        SettingsBullseye_ammoRetrieval = { ammoRetrievalChance = 0.67, thrownRetrievalChance = 0.67 },
        SettingsBullseye_playerStats = { movementDebuff = 0, sneakBuff = 0 },
    },
    defaults = {
        SettingsBullseye_damageMult = {
            baseMult = 1, defaultDmgMinDistance = 800, defaultDmgMaxDistance = 1500,
            distanceDamageFalloff = 1, distanceDamageBuildup = 0.25, headshotMultiplier = 0.5,
            maxTotalMult = 3, minTotalMult = 0.25, showMultMessage = true,
        },
        SettingsBullseye_ammoRetrieval = { ammoRetrievalChance = 0.25, thrownRetrievalChance = 0.75 },
        SettingsBullseye_playerStats = { movementDebuff = 15, sneakBuff = 10 },
    },
}

local applied = storage.globalSection('CompanionGameplay_Applied')
-- Bump whenever PRESETS changes: a player who already pressed a button gets the new values applied
-- once more, automatically, instead of having to press it again.
local PRESET_VERSION = 2

-- Player sneak state for the actor script (see gameplay_player.lua). Session-only: the player
-- script republishes it on the first frame after every load.
local state = storage.globalSection('CompanionGameplay_State')
state:setLifeTime(storage.LIFE_TIME.GameSession)
local checked = false

local function applyBullseyePreset()
    local request = options.bullseyePreset
    if type(request) ~= 'string' or request == '' then return end
    local marker = request .. '#' .. PRESET_VERSION
    if applied:get('bullseyePreset') == marker then return end
    local preset = PRESETS[request:match('^(%a+):')]
    if not preset then return end
    for section, values in pairs(preset) do
        local s = storage.globalSection(section)
        for key, value in pairs(values) do s:set(key, value) end
    end
    applied:set('bullseyePreset', marker)
    print('[OpenMW-DS] applied Bullseye preset ' .. marker)
end

return {
    engineHandlers = {
        -- First frame of a loaded game, so every mod's settings group is registered by then.
        onUpdate = function()
            if checked then return end
            checked = true
            pcall(applyBullseyePreset)
            -- With a guaranteed-hit option on, the player's sneak critical (and the "unaware" part of
            -- the hit chance) follows the sneak icon instead of the engine's per-hit awareness roll
            -- (companion-gameplay-combat.patch). Native default is OFF, so with both options off this
            -- explicitly keeps vanilla.
            pcall(function()
                types.Actor._companionSetIconCrits(options.guaranteedHit == true
                    or options.guaranteedMeleeHit == true)
            end)
        end,
    },
    eventHandlers = {
        CompanionGameplay_SetSneaking = function(sneaking)
            state:set('playerSneaking', sneaking and true or false)
        end,
        CompanionGameplay_RetrieveAmmo = function(e)
            if not e or not e.actor or not e.ammoId then return end
            world.createObject(e.ammoId, 1):moveInto(e.actor)
        end,
    },
}
