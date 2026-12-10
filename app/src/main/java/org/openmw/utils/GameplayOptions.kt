package org.openmw.utils

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.openmw.Constants
import java.io.File

/**
 * Launcher-only gameplay options (Dec 9 2026), ported from the developer's own Stealth Archer mod:
 * arrows stick in enemies, guaranteed hit on contact, and sneak movement speed. All OFF by default.
 *
 * Deliberately LAUNCHER ONLY: no in-game menu row, no CMP command. They are handed to the game by
 * [writeLuaFile], which rewrites `gameplay_options.lua` inside the installed companion mod on every
 * Play, AFTER resourcePrepare (whose stamp-gated asset copy would otherwise overwrite it with the
 * bundled all-off defaults). The Lua scripts (`gameplay_actor.lua`, `gameplay_player.lua`) read it
 * once when they load, so a change applies from the next game start, on every device profile.
 */
object GameplayOptions {
    private const val PREFS = "gameplay_options"
    const val STICK_ARROWS = "stick_arrows"
    const val GUARANTEED_HIT = "guaranteed_hit"
    const val GUARANTEED_MELEE_HIT = "guaranteed_melee_hit"
    const val SNEAK_SPEED = "sneak_speed"

    var stickArrows by mutableStateOf(false); private set
    var guaranteedHit by mutableStateOf(false); private set
    var guaranteedMeleeHit by mutableStateOf(false); private set
    var sneakSpeed by mutableStateOf(false); private set

    /**
     * Pending Bullseye preset, `"<mode>:<stamp>"` (mode `recommended` or `defaults`), or "".
     * gameplay_global.lua applies it ONCE on the next game load and remembers the stamp, so the
     * player's later changes on Bullseye's own page are kept. A new press = a new stamp.
     */
    var bullseyePreset by mutableStateOf(""); private set
    private const val BULLSEYE_PRESET = "bullseye_preset"

    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        stickArrows = p.getBoolean(STICK_ARROWS, false)
        guaranteedHit = p.getBoolean(GUARANTEED_HIT, false)
        guaranteedMeleeHit = p.getBoolean(GUARANTEED_MELEE_HIT, false)
        sneakSpeed = p.getBoolean(SNEAK_SPEED, false)
        bullseyePreset = p.getString(BULLSEYE_PRESET, "") ?: ""
        loaded = true
    }

    fun set(context: Context, key: String, value: Boolean) {
        load(context)
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(key, value).apply()
        when (key) {
            STICK_ARROWS -> stickArrows = value
            GUARANTEED_HIT -> guaranteedHit = value
            GUARANTEED_MELEE_HIT -> guaranteedMeleeHit = value
            SNEAK_SPEED -> sneakSpeed = value
        }
    }

    fun requestBullseyePreset(context: Context, mode: String) {
        load(context)
        val value = "$mode:${System.currentTimeMillis()}"
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(BULLSEYE_PRESET, value).apply()
        bullseyePreset = value
    }

    /** True when Bullseye.omwscripts is ENABLED in the player's load order. */
    fun bullseyeEnabled(): Boolean = runCatching {
        File(Constants.USER_OPENMW_CFG).readLines().any {
            val t = it.trim()
            t.startsWith("content=") && t.substringAfter("=").trim().equals("Bullseye.omwscripts", true)
        }
    }.getOrDefault(false)

    /** Write the current choices into the installed companion mod. Call after resourcePrepare. */
    fun writeLuaFile(context: Context) {
        load(context)
        val file = File(
            "${Constants.USER_FILE_STORAGE}/OpenMW/Mods/companion/scripts/companion/gameplay_options.lua"
        )
        val text = """
            |-- Written by the OpenMW-DS launcher on every Play (Settings > Gameplay). Edits here are lost.
            |return {
            |    stickArrows = $stickArrows,
            |    guaranteedHit = $guaranteedHit,
            |    guaranteedMeleeHit = $guaranteedMeleeHit,
            |    sneakSpeed = $sneakSpeed,
            |    bullseyePreset = '${bullseyePreset.filter { it.isLetterOrDigit() || it == ':' }}',
            |}
            |""".trimMargin()
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(text)
        }.onFailure { Log.w("GameplayOptions", "could not write ${file.path}", it) }
    }
}
