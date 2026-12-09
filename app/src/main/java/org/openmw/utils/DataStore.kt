package org.openmw.utils

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import org.openmw.Constants
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.catch
import java.io.IOException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.openmw.ui.controls.UIStateManager

// Singleton instance to avoid multiple DataStore instances for the same file
private var dataStoreInstance: DataStore<Preferences>? = null
private val dataStoreLock = Any()

val Context.dataStore: DataStore<Preferences>
    get() = synchronized(dataStoreLock) {
        dataStoreInstance ?: PreferenceDataStoreFactory.create(
            produceFile = {
                // mkdirs FIRST. This store lives on EXTERNAL storage, not in the app's own data
                // dir, so nothing has necessarily created `/OpenMW-DS/` by the time the first read
                // or write arrives -- on a genuinely first launch the folder does not exist at all
                // until UserManageAssets.onFirstLaunch runs, and that itself waits on the user
                // granting MANAGE_EXTERNAL_STORAGE. Failure is ignored on purpose: without the
                // permission it cannot succeed, and [prefsData] is what makes that survivable.
                runCatching { File(Constants.USER_FILE_STORAGE).mkdirs() }
                File(Constants.USER_FILE_STORAGE, "game_files_prefs.preferences_pb")
            }
        ).also { dataStoreInstance = it }
    }

/**
 * The preferences stream, with the FIRST-LAUNCH read failure neutralised. **Use this for every read;
 * never collect `dataStore.data` directly.**
 *
 * A DataStore read that fails throws into its COLLECTOR, and this store is collected all over the
 * app by `collectAsState` inside composables that have no way to handle it — so one IOException
 * takes the process down. That is not hypothetical: a first launch crashed here with
 * `java.io.IOException: Inoperable file: canonical[/OpenMW-DS/game_files_prefs.preferences_pb]`
 * during the first Play, and only on a first launch, because that is the one moment when the file
 * does not exist yet, the folder may not either, and MANAGE_EXTERNAL_STORAGE has only just been
 * granted mid-session. There had never been any IOException handling on any of the ~52 read sites.
 *
 * Emitting `emptyPreferences()` is DataStore's own documented recovery, and it degrades correctly
 * here: every accessor below already supplies a default for a missing key, so a failed read reads as
 * "nothing stored yet" — which on a first launch is also the truth. A non-IO exception is rethrown,
 * so a genuine programming error still surfaces rather than being silently swallowed.
 */
internal val Context.prefsData: Flow<Preferences>
    get() = dataStore.data.catch { e ->
        if (e is IOException) {
            Log.w("GameFilesPreferences", "preferences read failed; using defaults", e)
            emit(emptyPreferences())
        } else {
            throw e
        }
    }

object GameFilesPreferences {
    val GAME_FILES_URI_KEY = stringPreferencesKey("game_files_uri")
    val NEXUS_API_KEY = stringPreferencesKey("nexus_api_key")
    val IS_NEXUS_PREMIUM = booleanPreferencesKey("nexus_is_premium")
    val IS_NEXUS_VALIDATED = booleanPreferencesKey("nexus_is_validated")
    val UI_HIDDEN_STATE_KEY = stringPreferencesKey("ui_hidden_state")
    // One-shot marker for the Alpha3-overlay removal (see [resetLegacyTouchOverlayOnce]).
    val LEGACY_OVERLAY_RESET_KEY = booleanPreferencesKey("alpha3_overlay_reset_done")
    val VIBRATION_STATE_KEY = stringPreferencesKey("vibration_state")
    val MATCH_ICON_COLOR_KEY = stringPreferencesKey("match_icon_color")
    val ICON_GLOW_KEY = booleanPreferencesKey("icon_glow")
    val ARG_LINE_KEY = stringPreferencesKey("argLine")
    val ENV_LINE_KEY = stringPreferencesKey("envLine")
    val USER_OPTIONS_KEY = stringPreferencesKey("userOptions")
    val AUTO_MOUSE_MODE_KEY = stringPreferencesKey("autoMouseMode")
    val AVOID_16_BITS_KEY = booleanPreferencesKey("avoid16bits")
    val USE_ANGLE = booleanPreferencesKey("enableANGLE")
    val USE_SPIRV = booleanPreferencesKey("enableSPIRV")
    val USE_VIRTUAL_KB = booleanPreferencesKey("virtualKB")
    val TEXTURE_SHRINKING_KEY = stringPreferencesKey("textureShrinking")
    val CODE_GROUP_KEY = stringPreferencesKey("whichGame")
    val BUTTON_GROUP_SWITCH_KEY = booleanPreferencesKey("button_group_switch")
    val SELECTED_ANIMATION_KEY = stringPreferencesKey("selected_animation")
    val SELECTED_MOUSE_KEYS = stringPreferencesKey("selected_mouse")
    val ALLOWED_TO_TEXT_EDITOR = stringPreferencesKey("allowed_to_edit")
    val NEW_FEATURE_ENABLED_KEY = booleanPreferencesKey("new_feature_enabled")
    val TRANSLATION_ENABLED_KEY = booleanPreferencesKey("translation_enabled")
    // Which launcher home screen MainActivity renders: false = the Alpha3 launcher (default,
    // existing behaviour), true = the simplified OpenMW-DS launcher.
    val SIMPLIFIED_LAUNCHER_KEY = booleanPreferencesKey("simplified_launcher")
    // One-shot marker for the Alpha3-launcher removal (see [forceSimplifiedLauncherOnce]).
    val SIMPLIFIED_LAUNCHER_FORCED_KEY = booleanPreferencesKey("simplified_launcher_forced")
    val LAUNCHER_GAME_FONT_KEY = booleanPreferencesKey("launcher_game_font")
    // Version of the update whose home-screen banner the user dismissed, e.g. "0.9.0".
    // Deliberately stores the VERSION STRING rather than a boolean: dismissing the banner for
    // 0.9.0 must not also suppress it once 0.10.0 appears. Absent/empty = never dismissed.
    // Only the banner reads this — the Settings-icon badge is intentionally NOT mutable, so it
    // keeps reflecting update availability directly.
    val UPDATE_BANNER_DISMISSED_KEY = stringPreferencesKey("update_banner_dismissed_version")
    // App version whose Tamriel Rebuilt launch-time notice the user dismissed, e.g. "1.0.0".
    // Same VERSION-STRING shape as UPDATE_BANNER_DISMISSED_KEY above, and for the same reason:
    // the notice must stay dismissed across restarts but come back after the app updates, so a
    // rewritten or expanded notice is seen again. Absent/empty = never dismissed.
    val TR_NOTICE_DISMISSED_KEY = stringPreferencesKey("tr_notice_dismissed_version")
    // Which physical display plays the GAME role and which plays the COMPANION role. Holds a
    // DisplayRoles.PROFILE_* id, not a boolean, so a third device profile can be added without a
    // migration. Absent = DisplayRoles.PROFILE_DEFAULT (AYN Thor, i.e. today's behaviour).
    //
    // In the DataStore rather than SharedPreferences DELIBERATELY: this store lives on external
    // storage and survives a reinstall, and a user who needed the non-default profile to see the
    // game at all must not silently lose it and be handed a swapped screen again.
    val DISPLAY_PROFILE_KEY = stringPreferencesKey("display_profile")
    // Single Screen Device touch controls (GitHub issue, Dec 2026): "auto" (shown while no gamepad is
    // connected), "on" or "off". Read ONLY under DisplayRoles.PROFILE_SINGLE; see TouchControls.
    // Beside DISPLAY_PROFILE_KEY because it belongs to that profile and must survive a reinstall too.
    val TOUCH_CONTROLS_MODE_KEY = stringPreferencesKey("touch_controls_mode")
    // The two screens chosen under the Custom display profile (DisplayRoles.PROFILE_CUSTOM), as
    // DisplayRoles screen DESCRIPTORS ("<id>|<name>|<w>x<h>"), not bare ids, so a choice can still
    // be found if the OS numbers a secondary display differently next boot. The companion one may
    // be DisplayRoles.CUSTOM_NONE. Absent = not chosen yet; read ONLY by the Custom profile.
    val CUSTOM_GAME_DISPLAY_KEY = stringPreferencesKey("custom_game_display")
    val CUSTOM_COMPANION_DISPLAY_KEY = stringPreferencesKey("custom_companion_display")

    // Render-resolution tier, stored as a TARGET HEIGHT in pixels (0 = Native).
    //
    // **A HEIGHT, never a width x height pair, and that is the whole safety property.** The width
    // is recomputed from the live game display's real aspect ratio on every
    // `applyGameScreenResolution()` (see `resolveTieredGameResolution`), so `settings.cfg` stays a
    // DERIVED artifact and never becomes the source of truth. A stored absolute would go stale the
    // moment the Device profile or the hardware changed, which is exactly the stuck-resolution
    // failure this system exists to prevent: `updateResolutionInConfig` stays authoritative every
    // launch, and this only changes what it is authoritative ABOUT.
    //
    // In the DataStore beside DISPLAY_PROFILE_KEY, and for the same reason: the two are one
    // subject (which display holds the game role, and how many pixels render on it), and both must
    // survive a reinstall alongside the `settings.cfg` they derive.
    val RESOLUTION_TIER_KEY = intPreferencesKey("resolution_tier_height")

    // The player's `[GUI] scaling factor` AS IT APPLIES AT NATIVE resolution, i.e. the base the
    // Resolution tier scales down from.
    //
    // **Needed because the derived value must never be read back as its own input.** MyGUI lays out
    // on a logical canvas of `resolution / scaling factor`, so a tier that cuts the resolution
    // without cutting the scaling shrinks that canvas and vanilla windows stop fitting (reported at
    // 720p, Sep 10 2026). The fix writes `scaling = base * appliedHeight / nativeHeight`, which
    // holds the logical canvas exactly constant — but unlike the resolution write that is NOT a
    // fixed point: re-deriving from the file's current value would compound every launch
    // (2.0 -> 1.333 -> 0.889 -> ...). So the base lives here, and `settings.cfg` is output only.
    //
    // SEEDED ONCE from `settings.cfg`, not hardcoded, so an existing customisation survives the
    // change and a future change to the shipped default is picked up. Losing this store cannot
    // corrupt the base: the tier lives in the SAME store, so they are lost together, and a lost
    // tier means Native, at which point the file's value IS the base again.
    val GUI_SCALING_BASE_KEY = floatPreferencesKey("gui_scaling_base")
    // (SINGLE_SCREEN_OVERLAY_KEY, "single_screen_overlay", was here: the Single Screen Device
    // keyboard on/off switch. Removed Sep 10 2026, the keyboard button is now always on for that
    // profile. A value already stored under that name is inert and nothing reads it.)
    private val _gameFilesUri = MutableStateFlow<String?>(null)
    val BACKGROUND_ANIMATION_KEY = stringPreferencesKey("background_animation")
    val LANGUAGE_KEY = stringPreferencesKey("language")
    val SUPPORTED_LANGUAGES = stringPreferencesKey("supported_languages")
    val WHATS_NEW_KEY = booleanPreferencesKey("whats_new")
    val AUTO_RUN = booleanPreferencesKey("auto_run")
    val HIDE_SYSTEM_BARS = booleanPreferencesKey("hide_system_bars")
    val SCREEN_STAY_ON = booleanPreferencesKey("screen_stay_on")
    val TUTORIAL_KEY = booleanPreferencesKey("tutorial_enable")
    val MENU_CORNER_KEY = intPreferencesKey("menu_corner")

    val USER_SET_GPU_KEY = stringPreferencesKey("user_set_gpu")
    val USER_SET_TEMP_KEY = stringPreferencesKey("user_set_temp")
    val USER_SET_GPU_TEMP_KEY = stringPreferencesKey("user_set_gpu_temp")

    val KEYBOARD_BACKLIGHT = floatPreferencesKey("keyboard_backlight")
    val KEYBOARD_THEME = stringPreferencesKey("keyboard_theme")
    val KEYBOARD_WIDTH = floatPreferencesKey("keyboard_width")
    val KEYBOARD_HEIGHT = floatPreferencesKey("keyboard_height")

    // Android 15 bug where game files not detected when launching
    val BYPASS_GAME_FILES_KEY = booleanPreferencesKey("bypass_game_files_check")

    // Developer Options
    val AVOID_RESOLUTION_INSERTION = booleanPreferencesKey("avoidInsertion")

    // Version of the tuned performance defaults last written into settings.cfg by
    // applyTunedPerformanceSettings(). 0 / absent means never applied. See TUNED_PERF_SETTINGS_VERSION.
    val TUNED_PERF_SETTINGS_KEY = intPreferencesKey("tuned_perf_settings_version")

    // Mouse Settings
    val OFFSET_X_MOUSE = floatPreferencesKey("offset_x_mouse")
    val OFFSET_Y_MOUSE = floatPreferencesKey("offset_y_mouse")
    val SENSITIVITY_MOUSE = floatPreferencesKey("sensitivity_mouse")

    val SENSITIVITY_RT = floatPreferencesKey("sensitivity_right_thumb")

    val BUTTON_SHAPE = stringPreferencesKey("button_shape")

    // Enable Virtual Left Thumbstick
    val VIRTUAL_LEFT_THUMBSTICK = booleanPreferencesKey("enable_virtual_left_thumbstick")
    val VIRTUAL_RIGHT_THUMBSTICK = booleanPreferencesKey("enable_virtual_right_thumbstick")

    fun getNexusAPIFlow(context: Context): Flow<String?> {
        return context.prefsData.map { settings ->
            settings[NEXUS_API_KEY]
        }
    }

    fun loadIsPremiumTier(context: Context): Flow<Boolean?> {
        return context.prefsData
            .map { preferences ->
                preferences[IS_NEXUS_PREMIUM]
            }
    }

    fun getVirtualRightThumbstick(context: Context): Flow<Boolean> {
        return context.prefsData
            .map { preferences ->
                preferences[VIRTUAL_RIGHT_THUMBSTICK] ?: false
            }
    }

    suspend fun writeVirtualRightThumbstick(context: Context, enableVirtualRight: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[VIRTUAL_RIGHT_THUMBSTICK] = enableVirtualRight
        }
    }

    fun getVirtualLeftThumbstick(context: Context): Flow<Boolean> {
        return context.prefsData
            .map { preferences ->
                preferences[VIRTUAL_LEFT_THUMBSTICK] ?: true
            }
    }

    suspend fun writeVirtualLeftThumbstick(context: Context, enableVirtualLeft: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[VIRTUAL_LEFT_THUMBSTICK] = enableVirtualLeft
        }
    }

    fun initialize(context: Context) {
        // Collect DataStore changes to update UIStateManager.languageSet
        CoroutineScope(Dispatchers.Main).launch {
            context.prefsData
                .map { preferences ->
                    preferences[LANGUAGE_KEY] ?: "en"
                }
                .collect { newLanguage ->
                    if (UIStateManager.languageSet != newLanguage) {
                        Log.d("LanguageDebug", "Updating UIStateManager.languageSet to: $newLanguage")
                        UIStateManager.languageSet = newLanguage
                    }
                }
        }

        CoroutineScope(Dispatchers.Main).launch {
            context.prefsData.collect { preferences ->
                UIStateManager.userSetGPU = preferences[USER_SET_GPU_KEY] ?: "kgsl-3d0"
                UIStateManager.userSetTemp = preferences[USER_SET_TEMP_KEY] ?: "thermal_zone0"
                UIStateManager.userSetGPUTemp = preferences[USER_SET_GPU_TEMP_KEY] ?: "thermal_zone32"
            }
        }
    }

    suspend fun setOffsetXMouse(context: Context, offsetX: Float) {
        context.dataStore.edit { preferences ->
            preferences[OFFSET_X_MOUSE] = offsetX
        }
    }

    suspend fun setOffsetYMouse(context: Context, offsetY: Float) {
        context.dataStore.edit { preferences ->
            preferences[OFFSET_Y_MOUSE] = offsetY
        }
    }

    fun getOffsetXMouse(context: Context): Flow<Float?> {
        return context.prefsData.map { preferences ->
            preferences[OFFSET_X_MOUSE]
        }
    }

    fun getOffsetYMouse(context: Context): Flow<Float?> {
        return context.prefsData.map { preferences ->
            preferences[OFFSET_Y_MOUSE]
        }
    }

    suspend fun setSensitivityMouse(context: Context, sensitivity: Float) {
        context.dataStore.edit { preferences ->
            preferences[SENSITIVITY_MOUSE] = sensitivity
        }
    }

    fun getSensitivityMouse(context: Context): Flow<Float?> {
        return context.prefsData.map { preferences ->
            preferences[SENSITIVITY_MOUSE]
        }
    }

    suspend fun setSensitivityRT(context: Context, sensitivityRT: Float) {
        context.dataStore.edit { preferences ->
            preferences[SENSITIVITY_RT] = sensitivityRT
        }
    }

    fun getSensitivityRT(context: Context): Flow<Float?> {
        return context.prefsData.map { preferences ->
            preferences[SENSITIVITY_RT]
        }
    }

    suspend fun setLanguage(context: Context, language: String) {
        context.dataStore.edit { preferences ->
            preferences[LANGUAGE_KEY] = language
            println("DataStore set to: $language")
        }
    }

    fun getLanguageFlow(context: Context): StateFlow<String> {
        return context.prefsData.map { preferences ->
            preferences[LANGUAGE_KEY] ?: "en"
        }.stateIn(
            scope = CoroutineScope(Dispatchers.Main),
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = "en"
        )
    }

    suspend fun saveButtonShape(context: Context, buttonShape: String) {
        context.dataStore.edit { preferences ->
            preferences[BUTTON_SHAPE] = buttonShape
        }
    }

    fun loadButtonShape(context: Context): Flow<String> {
        return context.prefsData.map { preferences ->
            preferences[BUTTON_SHAPE] ?: "CircleShape"
        }
    }

    suspend fun setSupportedLanguages(context: Context, languages: String) {
        context.dataStore.edit { preferences ->
            preferences[SUPPORTED_LANGUAGES] = languages
            println("Supported languages set to: $languages")
        }
    }

    fun getSupportedLanguagesFlow(context: Context): Flow<List<String>> {
        return context.prefsData.map { preferences ->
            preferences[SUPPORTED_LANGUAGES]?.split(",")?.map { it.trim() } ?: run {
                val defaultLanguages = "en,ru,hr,fr,es,de,it,pt,ja,zh,ar,hi,pl,uk,vi,ko,th,bn,ta,ur,cs"
                context.dataStore.edit { prefs ->
                    prefs[SUPPORTED_LANGUAGES] = defaultLanguages
                    println("Initialized supported languages: $defaultLanguages")
                }
                defaultLanguages.split(",").map { it.trim() }
            }
        }
    }

    fun getGameFilesUri(context: Context): String? {
        val dataStoreKey = GAME_FILES_URI_KEY
        return runBlocking {
            val preferences = context.prefsData.first()
            preferences[dataStoreKey]?.also {
                _gameFilesUri.value = it
            }
        }
    }

    fun getGameFilesUriState(context: Context): Flow<String?> {
        val dataStoreKey = GAME_FILES_URI_KEY
        return context.prefsData.map { preferences ->
            preferences[dataStoreKey]
        }
    }

    suspend fun storeGameFilesPath(context: Context, path: String) {
        context.dataStore.edit { preferences ->
            preferences[GAME_FILES_URI_KEY] = path
        }
        _gameFilesUri.value = path
    }

    // Synchronous function to get env line string from DataStore
    fun getENVLine(context: Context): String? {
        return runBlocking {
            context.prefsData.first()[ENV_LINE_KEY]
        }
    }

    // Function to save env line string to DataStore
    suspend fun saveENVLine(context: Context, envLine: String) {
        context.dataStore.edit { preferences ->
            preferences[ENV_LINE_KEY] = envLine
        }
    }

    suspend fun saveUIState(context: Context, isHidden: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[UI_HIDDEN_STATE_KEY] = isHidden.toString()
        }
    }

    fun loadUIState(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[UI_HIDDEN_STATE_KEY]?.toBoolean() ?: false
        }
    }

    /**
     * One-shot repair for the Alpha3-overlay removal: force the legacy on-screen touch controls
     * back off, once, for anyone who had turned them on.
     *
     * WHY THIS IS NEEDED AT ALL. [UI_HIDDEN_STATE_KEY] drives BOTH halves of the legacy overlay, in
     * OPPOSITE directions once a controller is attached — which on the AYN Thor is always. The gear
     * cluster showed on `!isHidden`, while DynamicButtons/DynamicRightThumbstick short-circuit to
     * `visibilityFinal = isUIHidden` when a controller is connected. So turning the gear menu's "UI
     * is visible" switch on put the device in the one state that shows the touch buttons and hides
     * the gear that turns them off, with no other in-game route back: the simplified launcher (the
     * default) carries no copy of that switch, so the reported fix was deleting the whole
     * preferences file. The gear cluster is gone as of the Alpha3-overlay removal, so nothing can
     * reach that state again, but the stored `true` outlives the removal and would leave those
     * users with permanently stuck touch controls.
     *
     * ONE-SHOT, not a per-launch force. The Alpha3 launcher's Settings -> Interface page still
     * carries the same switch and is still a legitimate way to ask for the touch controls; a
     * per-launch reset would make that switch look live while doing nothing, which this project
     * treats as worse than the setting itself. The guard key lives in this DataStore rather than in
     * SharedPreferences so it shares the lifetime of the value it guards (SharedPreferences is
     * wiped by a reinstall while this file is not, which would silently re-run the reset).
     *
     * Both writes happen inside a single `edit` block, so the check and the reset cannot interleave
     * with another writer.
     */
    suspend fun resetLegacyTouchOverlayOnce(context: Context) {
        context.dataStore.edit { preferences ->
            if (preferences[LEGACY_OVERLAY_RESET_KEY] != true) {
                preferences[LEGACY_OVERLAY_RESET_KEY] = true
                preferences[UI_HIDDEN_STATE_KEY] = false.toString()
            }
        }
    }

    /**
     * Version of the tuned performance defaults already written into `settings.cfg`, or 0 if none.
     *
     * Read at launcher startup and compared against `TUNED_PERF_SETTINGS_VERSION`; see
     * `applyTunedPerformanceSettings` for why this is versioned rather than a boolean, and why the
     * guard belongs in this store (external storage, same lifetime as `settings.cfg`) rather than in
     * SharedPreferences.
     */
    suspend fun readTunedPerfSettingsVersion(context: Context): Int =
        context.prefsData.map { preferences -> preferences[TUNED_PERF_SETTINGS_KEY] ?: 0 }.first()

    /**
     * Record that the tuned performance defaults of [version] have been written.
     *
     * Called only AFTER the file write succeeds, so a failure part-way leaves the stored version
     * behind and the write is simply retried on the next launch — the write is idempotent, so a
     * repeat costs nothing. Wrapped in `runCatching` for the same reason the other one-shot repairs
     * are: a migration must never be able to take startup down.
     */
    suspend fun setTunedPerfSettingsVersion(context: Context, version: Int) {
        runCatching {
            context.dataStore.edit { preferences ->
                preferences[TUNED_PERF_SETTINGS_KEY] = version
            }
        }
    }

    suspend fun saveVibrationState(context: Context, isVibrate: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[VIBRATION_STATE_KEY] = isVibrate.toString()
        }
    }

    fun loadVibrationState(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[VIBRATION_STATE_KEY]?.toBoolean() ?: true  // ON by default since Dec 9 2026 (player-action rumble)
        }
    }

    /** Switch between the Alpha3 launcher (false) and the simplified launcher (true), and persist.
     *
     *  NO LONGER CALLED FROM ANY UI (Aug 25 2026) — the switch that drove it was removed from both
     *  settings screens, so the simplified launcher is the only one a player can reach. Kept, along
     *  with the whole Alpha3 launcher, because the removal is deliberately non-destructive: nothing
     *  was deleted, only the way in. */
    suspend fun saveSimplifiedLauncher(context: Context, enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[SIMPLIFIED_LAUNCHER_KEY] = enabled
        }
    }

    /** Whether the simplified launcher is in use. Defaults to true (simplified) — keep every
     *  `collectAsState(initial = true)` call site in step with this fallback, so an unset
     *  preference never flashes the wrong launcher for a frame.
     *
     *  Since the Alpha3-launcher removal nothing can store `false` any more and
     *  [forceSimplifiedLauncherOnce] clears any that was already stored, so in practice this is
     *  always true. The branch that reads it is kept as the backstop for the one case that can
     *  still produce a stored `false`: a device where that one-shot has not run yet, or failed. */
    fun loadSimplifiedLauncher(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[SIMPLIFIED_LAUNCHER_KEY] ?: true  // simplified launcher by default
        }
    }

    /**
     * One-shot for the Alpha3-launcher removal: move anyone still on the Alpha3 launcher over to
     * the simplified one, so the next launch opens the launcher they will actually be able to
     * configure.
     *
     * Needed because the preference DEFAULTS to simplified: a player on Alpha3 got there by
     * explicitly storing `false`, which outlives the removal of the switch that stored it. Without
     * this they would keep booting into a launcher whose only route back has just been taken away.
     *
     * ONE-SHOT rather than a per-launch force, for the same reason as
     * [resetLegacyTouchOverlayOnce]: the value is still meaningful, and the app should be able to
     * honour a `false` written by hand (or by a future opt-out) rather than silently overwriting it
     * on every boot. The guard key sits in this same DataStore so it shares the lifetime of the
     * value it guards. Both writes happen in one `edit` block, so check and write cannot interleave.
     */
    suspend fun forceSimplifiedLauncherOnce(context: Context) {
        context.dataStore.edit { preferences ->
            if (preferences[SIMPLIFIED_LAUNCHER_FORCED_KEY] != true) {
                preferences[SIMPLIFIED_LAUNCHER_FORCED_KEY] = true
                preferences[SIMPLIFIED_LAUNCHER_KEY] = true
            }
        }
    }

    /** Use the game's typeface (MysticCards) for the SIMPLIFIED launcher, and persist. Applies to
     *  that launcher only — the Alpha3 launcher is deliberately untouched, as with every other
     *  simplified-launcher change. */
    suspend fun saveLauncherGameFont(context: Context, enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[LAUNCHER_GAME_FONT_KEY] = enabled
        }
    }

    /** Whether the simplified launcher uses the game's typeface. Defaults to true — it is the
     *  intended look, matching the companion screens, and the setting exists to turn it OFF. Keep
     *  every `collectAsState(initial = true)` call site in step with this fallback, so an unset
     *  preference never flashes the wrong font for a frame. */
    fun loadLauncherGameFont(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[LAUNCHER_GAME_FONT_KEY] ?: true  // game font by default
        }
    }

    /** Record that the home-screen update banner was dismissed for [version] (the plain version,
     *  no `v` prefix — compare against [UpdateInfo.version], not the git tag). Persists across
     *  restarts, so the banner stays gone for as long as that version remains the latest. */
    suspend fun saveDismissedUpdateBanner(context: Context, version: String) {
        context.dataStore.edit { preferences ->
            preferences[UPDATE_BANNER_DISMISSED_KEY] = version
        }
    }

    /** The version whose update banner was dismissed, or "" if none. Callers compare this against
     *  the CURRENT latest version, so a newer release re-shows the banner automatically. */
    fun loadDismissedUpdateBanner(context: Context): Flow<String> {
        return context.prefsData.map { preferences ->
            preferences[UPDATE_BANNER_DISMISSED_KEY] ?: ""
        }
    }

    /** Record that the home-screen Tamriel Rebuilt notice was dismissed while running [version]
     *  (pass [org.openmw.BuildConfig.RELEASE_VERSION]). Persists across restarts. */
    suspend fun saveDismissedTamrielRebuiltNotice(context: Context, version: String) {
        context.dataStore.edit { preferences ->
            preferences[TR_NOTICE_DISMISSED_KEY] = version
        }
    }

    /** The app version the Tamriel Rebuilt notice was dismissed under, or "" if never. Callers
     *  compare it against the RUNNING version, so the notice returns after an app update — the
     *  same self-clearing shape as [loadDismissedUpdateBanner], keyed on our version rather than
     *  on a release being offered. */
    fun loadDismissedTamrielRebuiltNotice(context: Context): Flow<String> {
        return context.prefsData.map { preferences ->
            preferences[TR_NOTICE_DISMISSED_KEY] ?: ""
        }
    }

    /** Persist the device display profile (a `DisplayRoles.PROFILE_*` id). */
    suspend fun saveDisplayProfile(context: Context, profileId: String) {
        context.dataStore.edit { preferences ->
            preferences[DISPLAY_PROFILE_KEY] = profileId
        }
    }

    /** The stored display profile, or the default when unset. Keep every `collectAsState` initial
     *  value in step with this fallback so an unset preference never shows the wrong option for a
     *  frame. */
    fun loadDisplayProfile(context: Context): Flow<String> {
        return context.prefsData.map { preferences ->
            preferences[DISPLAY_PROFILE_KEY] ?: DisplayRoles.PROFILE_DEFAULT
        }
    }

    /** Persist the Single Screen touch-controls mode (a `TouchControls.MODE_*` id). */
    suspend fun saveTouchControlsMode(context: Context, mode: String) {
        context.dataStore.edit { preferences ->
            preferences[TOUCH_CONTROLS_MODE_KEY] = mode
        }
    }

    /** The stored touch-controls mode, default `TouchControls.MODE_AUTO`. */
    fun loadTouchControlsMode(context: Context): Flow<String> {
        return context.prefsData.map { preferences ->
            preferences[TOUCH_CONTROLS_MODE_KEY] ?: org.openmw.ui.controls.TouchControls.MODE_AUTO
        }
    }

    /** The Custom profile's two screen choices (descriptors, or null when never chosen). */
    suspend fun saveCustomDisplays(context: Context, game: String, companion: String) {
        context.dataStore.edit { preferences ->
            preferences[CUSTOM_GAME_DISPLAY_KEY] = game
            preferences[CUSTOM_COMPANION_DISPLAY_KEY] = companion
        }
    }

    fun loadCustomGameDisplay(context: Context): Flow<String?> =
        context.prefsData.map { it[CUSTOM_GAME_DISPLAY_KEY] }

    fun loadCustomCompanionDisplay(context: Context): Flow<String?> =
        context.prefsData.map { it[CUSTOM_COMPANION_DISPLAY_KEY] }

    /** Render-resolution tier as a target height in pixels; 0 = Native (no downscale). */
    fun loadResolutionTier(context: Context): Flow<Int> {
        return context.prefsData.map { preferences ->
            preferences[RESOLUTION_TIER_KEY] ?: 0
        }
    }

    suspend fun saveResolutionTier(context: Context, targetHeight: Int) {
        context.dataStore.edit { preferences ->
            preferences[RESOLUTION_TIER_KEY] = targetHeight
        }
    }

    /** The GUI scaling factor as it applies at Native, or null if never seeded. See
     *  [GUI_SCALING_BASE_KEY]. */
    fun loadGuiScalingBase(context: Context): Flow<Float?> {
        return context.prefsData.map { preferences -> preferences[GUI_SCALING_BASE_KEY] }
    }

    suspend fun saveGuiScalingBase(context: Context, base: Float) {
        context.dataStore.edit { preferences ->
            preferences[GUI_SCALING_BASE_KEY] = base
        }
    }

    suspend fun saveMatchIconColorState(context: Context, isEnabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[MATCH_ICON_COLOR_KEY] = isEnabled.toString()
        }
    }

    fun loadMatchIconColorState(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[MATCH_ICON_COLOR_KEY]?.toBoolean() ?: false
        }
    }
    suspend fun getAllPreferences(context: Context): Map<String, String> {
        val preferences = context.prefsData.first()
        return preferences.asMap().mapKeys { it.key.name }.mapValues { it.value.toString() }
    }

    suspend fun saveIconGlow(context: Context, iconGlow: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[ICON_GLOW_KEY] = iconGlow
        }
    }

    fun loadIconGlow(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[ICON_GLOW_KEY] ?: true
        }
    }

    suspend fun saveBypassGameCheck(context: Context, byPass: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[BYPASS_GAME_FILES_KEY] = byPass
        }
    }

    fun loadBypassGameCheck(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[BYPASS_GAME_FILES_KEY] ?: false
        }
    }

    suspend fun saveARGLine(context: Context, argLine: String) {
        context.dataStore.edit { preferences ->
            preferences[ARG_LINE_KEY] = argLine
        }
    }

    fun getARGLine(context: Context): Flow<String?> {
        return context.prefsData.map { settings ->
            settings[ARG_LINE_KEY]
        }
    }

    suspend fun saveUserOptions(context: Context, options: Set<String>) {
        val existingOptions = getUserOptions(context).first().filterNot { it.isEmpty() }
        val allOptions = (existingOptions + options).filterNot { it.isEmpty() }
        context.dataStore.edit { preferences ->
            preferences[USER_OPTIONS_KEY] = allOptions.joinToString(",")
        }
    }

    fun getUserOptions(context: Context): Flow<Set<String>> {
        return context.prefsData.map { preferences ->
            preferences[USER_OPTIONS_KEY]?.split(",")?.filterNot { it.isEmpty() }?.toSet() ?: emptySet()
        }
    }

    suspend fun deleteUserOption(context: Context, option: String) {
        val existingOptions = getUserOptions(context).first()
        val updatedOptions = existingOptions - option
        context.dataStore.edit { preferences ->
            preferences[USER_OPTIONS_KEY] = updatedOptions.joinToString(",")
        }
    }

    suspend fun saveAutoMouseMode(context: Context, autoMouseMode: String) {
        context.dataStore.edit { preferences ->
            preferences[AUTO_MOUSE_MODE_KEY] = autoMouseMode
        }
    }

    fun loadAutoMouseMode(context: Context): Flow<String> {
        return context.prefsData.map { preferences ->
            preferences[AUTO_MOUSE_MODE_KEY] ?: "Hybrid"
        }
    }

    fun readAvoid16Bits(context: Context): Flow<Boolean> {
        return context.prefsData
            .map { preferences ->
                preferences[AVOID_16_BITS_KEY] ?: true
            }
    }

    suspend fun writeAvoid16Bits(context: Context, avoid16bits: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[AVOID_16_BITS_KEY] = avoid16bits
        }
    }

    fun readSPIRV(context: Context): Flow<Boolean> {
        return context.prefsData
            .map { preferences ->
                preferences[USE_SPIRV] ?: false
            }
    }

    suspend fun writeSPIRV(context: Context, useSPIRV: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[USE_SPIRV] = useSPIRV
        }
    }

    fun readAngle(context: Context): Flow<Boolean> {
        return context.prefsData
            .map { preferences ->
                preferences[USE_ANGLE] ?: false
            }
    }

    suspend fun writeAngle(context: Context, useAngle: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[USE_ANGLE] = useAngle
        }
    }

    fun useVirtualKeyboard(context: Context): Flow<Boolean> {
        return context.prefsData
            .map { preferences ->
                preferences[USE_VIRTUAL_KB] ?: true
            }
    }

    suspend fun setVirtualKeyboard(context: Context, virtualKB: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[USE_VIRTUAL_KB] = virtualKB
        }
    }

    fun readResolutionInsertion(context: Context): Flow<Boolean> {
        return context.prefsData
            .map { preferences ->
                preferences[AVOID_RESOLUTION_INSERTION] ?: false
            }
    }

    suspend fun writeResolutionInsertion(context: Context, avoidInsertion: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[AVOID_RESOLUTION_INSERTION] = avoidInsertion
        }
    }

    fun readTextureShrinkingOption(context: Context): Flow<String> {
        return context.prefsData
            .map { preferences ->
                preferences[TEXTURE_SHRINKING_KEY] ?: "None"
            }
    }

    suspend fun writeTextureShrinkingOption(context: Context, option: String) {
        context.dataStore.edit { preferences ->
            preferences[TEXTURE_SHRINKING_KEY] = option
        }
    }

    fun readCodeGroup(context: Context): Flow<String> {
        return context.prefsData
            .map { preferences ->
                preferences[CODE_GROUP_KEY] ?: "OpenMW"
            }
    }

    suspend fun setCodeGroup(context: Context, option: String) {
        context.dataStore.edit { preferences ->
            preferences[CODE_GROUP_KEY] = option
        }
    }

    fun getButtonGroupSwitch(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[BUTTON_GROUP_SWITCH_KEY] ?: false
        }
    }

    suspend fun setButtonGroupSwitch(context: Context, value: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[BUTTON_GROUP_SWITCH_KEY] = value
        }
    }

    fun getSelectedAnimation(context: Context): Flow<String> {
        return context.prefsData.map { preferences ->
            preferences[SELECTED_ANIMATION_KEY] ?: "None"
        }
    }

    suspend fun setSelectedAnimation(context: Context, animation: String) {
        context.dataStore.edit { preferences ->
            preferences[SELECTED_ANIMATION_KEY] = animation
        }
    }

    fun getSelectedKeycodes(context: Context): Flow<String> {
        return context.prefsData.map { preferences ->
            preferences[SELECTED_MOUSE_KEYS] ?: "54,111"
        }
    }

    suspend fun setSelectedKeycodes(context: Context, animation: String) {
        context.dataStore.edit { preferences ->
            preferences[SELECTED_MOUSE_KEYS] = animation
        }
    }

    fun getExtensionAllowedToEdit(context: Context): Flow<String> {
        return context.prefsData.map { preferences ->
            preferences[ALLOWED_TO_TEXT_EDITOR] ?: "sh,txt,db,xml,cfg,json,py,yaml,lua,omwscripts,log,frag,vert,layout,glsl,omwfx"
        }
    }

    suspend fun setExtensionAllowedToEdit(context: Context, extensions: String) {
        context.dataStore.edit { preferences ->
            preferences[ALLOWED_TO_TEXT_EDITOR] = extensions
        }
    }

    suspend fun saveNewFeatureEnabledState(context: Context, isEnabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[NEW_FEATURE_ENABLED_KEY] = isEnabled
        }
    }

    fun loadNewFeatureEnabledState(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[NEW_FEATURE_ENABLED_KEY] ?: false
        }
    }

    suspend fun saveTranslationState(context: Context, isEnabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[TRANSLATION_ENABLED_KEY] = isEnabled
        }
    }

    fun loadTranslationState(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[TRANSLATION_ENABLED_KEY] ?: false
        }
    }

    fun getBackgroundAnimationFlow(context: Context): Flow<String> {
        return context.prefsData.map { preferences ->
            preferences[BACKGROUND_ANIMATION_KEY] ?: "BouncingBackground"
        }
    }

    suspend fun setBackgroundAnimation(context: Context, animation: String) {
        context.dataStore.edit { preferences ->
            preferences[BACKGROUND_ANIMATION_KEY] = animation
        }
    }

    suspend fun setWhatsNew(context: Context, isEnabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[WHATS_NEW_KEY] = isEnabled
        }
    }

    fun getWhatsNew(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            // Default OFF: the first-launch "Welcome to OpenMW-DS!" / Getting Started tutorial dialog
            // is gated on this in MainActivity, so an unset key (fresh install) must NOT show it.
            preferences[WHATS_NEW_KEY] == true
        }
    }

    suspend fun setAutoRun(context: Context, isEnabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[AUTO_RUN] = isEnabled
        }
    }

    fun getAutoRun(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[AUTO_RUN] != false
        }
    }

    suspend fun setSystemBars(context: Context, isEnabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[HIDE_SYSTEM_BARS] = isEnabled
        }
    }

    fun getSystemBars(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[HIDE_SYSTEM_BARS] != true
        }
    }

    suspend fun setScreenStayOn(context: Context, isEnabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[SCREEN_STAY_ON] = isEnabled
        }
    }

    fun getScreenStayOn(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[SCREEN_STAY_ON] != true
        }
    }

    suspend fun setTutorial(context: Context, isEnabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[TUTORIAL_KEY] = isEnabled
        }
    }

    fun getTutorial(context: Context): Flow<Boolean> {
        return context.prefsData.map { preferences ->
            preferences[TUTORIAL_KEY] != false
        }
    }

    suspend fun setMenuCorner(context: Context, corner: Int) {
        context.dataStore.edit { preferences ->
            preferences[MENU_CORNER_KEY] = corner
        }
    }

    fun getMenuCorner(context: Context): Flow<Int> {
        return context.prefsData.map { preferences ->
            preferences[MENU_CORNER_KEY] ?: 1 // Default to TopLeft
        }
    }

    suspend fun setUserSetGPU(context: Context, value: String) {
        context.dataStore.edit { preferences ->
            preferences[USER_SET_GPU_KEY] = value
        }
    }

    suspend fun setUserSetTemp(context: Context, value: String) {
        context.dataStore.edit { preferences ->
            preferences[USER_SET_TEMP_KEY] = value
        }
    }

    suspend fun setUserSetGPUTemp(context: Context, value: String) {
        context.dataStore.edit { preferences ->
            preferences[USER_SET_GPU_TEMP_KEY] = value
        }
    }

    fun getKeyboardBacklight(context: Context): Flow<Float> = context.prefsData.map { it[KEYBOARD_BACKLIGHT] ?: 1f }

    suspend fun setKeyboardBacklight(context: Context, value: Float) {
        context.dataStore.edit { it[KEYBOARD_BACKLIGHT] = value }
    }

    fun getKeyboardTheme(context: Context): Flow<String> = context.prefsData.map { it[KEYBOARD_THEME] ?: "lightMode" }

    suspend fun setKeyboardTheme(context: Context, value: String) {
        context.dataStore.edit { it[KEYBOARD_THEME] = value }
    }

    fun getKeyboardWidth(context: Context): Flow<Float?> = context.prefsData.map { it[KEYBOARD_WIDTH] }

    suspend fun setKeyboardWidth(context: Context, value: Float) {
        context.dataStore.edit { it[KEYBOARD_WIDTH] = value }
    }

    fun getKeyboardHeight(context: Context): Flow<Float?> = context.prefsData.map { it[KEYBOARD_HEIGHT] }

    suspend fun setKeyboardHeight(context: Context, value: Float) {
        context.dataStore.edit { it[KEYBOARD_HEIGHT] = value }
    }
}
