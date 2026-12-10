--------------------------------------------------------------------------------
-- OpenMW-DS gameplay options, player half: SNEAK MOVEMENT SPEED, and the Marksman XP that a
-- guaranteed hit earns.
--
-- Ported Dec 9 2026 from the developer's own Stealth Archer mod (sneak.lua). The movement half
-- only: the mod's "detection" bonus (extra Sneak skill for a high Speed attribute) is not part of
-- this option.
--
-- Vanilla sneak speed is a flat `walkSpeed * fSneakSpeedMultiplier` (0.75): the Sneak skill does
-- nothing for it. Here it scales with Sneak and Speed, never below vanilla and never faster than
-- walking:
--     sneakMult = 0.75 + 0.01 * Sneak * 0.15 + 0.01 * Speed * 0.15, clamped to [0.75, 1.0]
-- It writes the Speed attribute MODIFIER (controls.movement cannot speed you up: the engine clamps
-- it to 1.0), and only while sneaking.
--
-- !! The modifier field is SHARED with Fortify/Drain Speed, so this always writes
--    `current - ours + new` and persists `ours` with the save. Writing an absolute value would wipe
--    an active Fortify, and leave a permanent debuff when it expired.
--
-- This script ALWAYS runs, even with the option off: then it simply hands back anything it still
-- owns, so switching the option off in the launcher can never strand a bonus in a save.
--------------------------------------------------------------------------------

local core  = require('openmw.core')
local self  = require('openmw.self')
local types = require('openmw.types')
local I     = require('openmw.interfaces')
local ambient = require('openmw.ambient')
local ui    = require('openmw.ui')

local options = require('scripts.companion.gameplay_options')
local SNEAK_SPEED = options.sneakSpeed == true
-- The actor script needs to know when the player is sneaking (sneak attacks), and only the player's
-- own script can read controls.sneak, so it is published on change through the global script.
local PUBLISH_SNEAK = options.guaranteedHit == true or options.guaranteedMeleeHit == true
local lastSneak = nil

-- Stealth Archer's shipped values.
local SNEAK_BASE = 0.75
local SNEAK_SKILL_BONUS = 0.15
local SNEAK_SPEED_BONUS = 0.15
local SNEAK_SPEED_CEILING = 1.0

local function gmst(name, fallback)
    local ok, value = pcall(core.getGMST, name)
    if not ok or type(value) ~= 'number' then return fallback end
    return value
end

local MIN_WALK      = gmst('fMinWalkSpeed', 100)
local MAX_WALK      = gmst('fMaxWalkSpeed', 200)
local VANILLA_SNEAK = gmst('fSneakSpeedMultiplier', 0.75)
local SPEED_TO_WALK = 0.01 * (MAX_WALK - MIN_WALK)

local applied = 0 -- Speed points this script currently contributes to the modifier

local function speedStat()
    return types.Actor.stats.attributes.speed(self)
end

local function contribute(delta)
    delta = math.floor(delta + 0.5)
    if delta == applied then return end
    local ok, stat = pcall(speedStat)
    if not ok or not stat then return end
    local current = stat.modifier
    if type(current) ~= 'number' then return end
    stat.modifier = current - applied + delta
    applied = delta
end

-- Speed points needed so the engine's `walkSpeed * fSneakSpeedMultiplier` lands on
-- `walkSpeed * targetMult`. Encumbrance scales both sides equally, so it cancels.
local function speedDeltaFor(targetMult, naturalSpeed)
    if SPEED_TO_WALK <= 0 or VANILLA_SNEAK <= 0 then return 0 end
    local walkSpeed = MIN_WALK + SPEED_TO_WALK * naturalSpeed
    return walkSpeed * (targetMult - VANILLA_SNEAK) / (SPEED_TO_WALK * VANILLA_SNEAK)
end

local function onUpdate(dt)
    if PUBLISH_SNEAK then
        local sneaking = self.controls.sneak and true or false
        if sneaking ~= lastSneak then
            lastSneak = sneaking
            core.sendGlobalEvent('CompanionGameplay_SetSneaking', sneaking)
        end
    end
    if dt <= 0 then return end
    if not SNEAK_SPEED or not self.controls.sneak then
        contribute(0)
        return
    end
    -- NOTE: skills are on NPC stats, not Actor stats (types.Actor.stats.skills is nil).
    local okSpeed, speed = pcall(speedStat)
    local okSneak, sneak = pcall(function() return types.NPC.stats.skills.sneak(self) end)
    if not okSpeed or not speed or not okSneak or not sneak
        or type(speed.modified) ~= 'number' or type(sneak.modified) ~= 'number' then
        contribute(0)
        return
    end
    local naturalSpeed = speed.modified - applied -- what the player has WITHOUT us
    local mult = SNEAK_BASE + 0.01 * sneak.modified * SNEAK_SKILL_BONUS
        + 0.01 * naturalSpeed * SNEAK_SPEED_BONUS
    if mult < VANILLA_SNEAK then mult = VANILLA_SNEAK end
    if mult > SNEAK_SPEED_CEILING then mult = SNEAK_SPEED_CEILING end
    contribute(speedDeltaFor(mult, naturalSpeed))
end

return {
    engineHandlers = {
        onUpdate = onUpdate,
        -- Persist the contribution together with the modifier it is part of; do NOT hand it back
        -- before saving (stat writes land later in the frame, which could strand a debuff).
        onSave = function() return { applied = applied } end,
        onLoad = function(saved) applied = (saved and saved.applied) or 0 end,
    },
    eventHandlers = {
        -- From gameplay_actor.lua: a converted (guaranteed) hit earns the weapon-skill XP the engine
        -- withholds on a miss ({ skill = id }, Marksman when absent).
        -- From gameplay_actor.lua: a converted SNEAK hit got the engine's critical multiplier, so give
        -- the engine's feedback too: the "critical damage" sound, plus the melee message.
        CompanionGameplay_Critical = function(e)
            pcall(function() ambient.playSound('critical damage') end)
            if type(e) == 'table' and e.melee then
                pcall(function() ui.showMessage(core.getGMST('sTargetCriticalStrike')) end)
            end
        end,
        CompanionGameplay_ConvertedHitXP = function(e)
            local skill = (type(e) == 'table' and type(e.skill) == 'string') and e.skill or 'marksman'
            pcall(function()
                I.SkillProgression.skillUsed(skill, {
                    useType = I.SkillProgression.SKILL_USE_TYPES.Weapon_SuccessfulHit,
                })
            end)
        end,
    },
}
