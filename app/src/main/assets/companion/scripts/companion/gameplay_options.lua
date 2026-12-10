-- OpenMW-DS gameplay options, set in the LAUNCHER (Settings > Gameplay).
--
-- The launcher REWRITES this file on every Play (GameplayOptions.writeLuaFile), so an edit made
-- here by hand is lost the next time the game starts. This bundled copy only supplies the defaults
-- for the very first launch, before the launcher has written it: everything off.
--
-- Deliberately a plain Lua module read once at script load, rather than a storage section or an
-- in-game settings page: these are launcher-only options by design, never changed in game.
return {
    stickArrows = false,
    guaranteedHit = false,
    guaranteedMeleeHit = false,
    sneakSpeed = false,
    bullseyePreset = '',
}
