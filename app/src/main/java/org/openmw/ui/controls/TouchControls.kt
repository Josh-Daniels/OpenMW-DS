@file:OptIn(InternalCoroutinesApi::class) // EngineActivity is marked @InternalCoroutinesApi

package org.openmw.ui.controls

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.openmw.EngineActivity
import org.openmw.isControllerConnected
import org.openmw.utils.DisplayRoles
import org.openmw.utils.GameFilesPreferences

/**
 * Whether the legacy Alpha3 on-screen touch controls (the two thumbsticks and the button layout in
 * `<game>/ui/button_configs.json`) may be shown. GitHub issue, Dec 2026: "Add touch control for one
 * screen device".
 *
 * **The ONE gate.** `ResizableDraggableThumbstick`, `ResizableDraggableRightThumbstick` and
 * `ResizableDraggableButton` used to decide this themselves from `isControllerConnected()` (read
 * once, at composition) and the `ui_hidden_state` pref, which INVERTED when a controller was
 * attached (the landmine `GameFilesPreferences.resetLegacyTouchOverlayOnce` documents). They now
 * ask [allowed] and keep only their own in-game rules (e.g. the left stick hiding in menus).
 *
 * Rules:
 * - **Single Screen Device only.** Every other profile has a second screen and, in practice, a
 *   controller; on Custom the game screen may not even take touch (a TV), so the controls stay off.
 * - [MODE_AUTO] (default): shown while NO gamepad is connected. Built-in handheld controls count
 *   as a gamepad, which is right: a device with built-in controls does not need touch ones.
 * - [MODE_ON] / [MODE_OFF]: the player's override.
 *
 * While they show, the engine's controller button-hint bar is hidden (see [recompute]).
 *
 * Controller presence is LIVE: an InputManager listener re-checks on every add/remove/change, so a
 * Bluetooth pad that connects or dies mid-game flips the controls without a restart.
 */
object TouchControls {
    const val MODE_AUTO = "auto"
    const val MODE_ON = "on"
    const val MODE_OFF = "off"

    private const val TAG = "TouchControls"

    /** Read by the three legacy control composables. */
    var allowed by mutableStateOf(false)
        private set

    /**
     * CUSTOM profile with a companion screen: whether the companion uses its TOUCH layout (shrunk
     * to the middle of its screen with sticks and buttons either side, see CompanionTouchLayout)
     * rather than filling the screen. Same mode rule as [allowed]. Read live by CompanionActivity
     * and by EngineActivity's pause overlay.
     */
    var companionTouchLayout by mutableStateOf(false)
        private set

    private var singleScreen = false
    private var customCompanion = false
    private var mode = MODE_AUTO
    private var controllerConnected = false

    private var inputManager: InputManager? = null
    private var modeJob: Job? = null
    private val listener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = refreshController()
        override fun onInputDeviceRemoved(deviceId: Int) = refreshController()
        override fun onInputDeviceChanged(deviceId: Int) = refreshController()
    }
    private var appContext: Context? = null

    /** Call from EngineActivity.onCreate. Idempotent across activity recreation via [stop]. */
    fun start(context: Context, scope: CoroutineScope) {
        stop()
        val app = context.applicationContext
        appContext = app
        singleScreen = DisplayRoles.singleScreen(context)
        customCompanion = !singleScreen && DisplayRoles.isCustom(context) &&
            DisplayRoles.companionDisplay(context) != null
        controllerConnected = isControllerConnected(app)
        recompute()
        if (!singleScreen && !customCompanion) return // never shown elsewhere; nothing to watch

        inputManager = (app.getSystemService(Context.INPUT_SERVICE) as InputManager).also {
            it.registerInputDeviceListener(listener, Handler(Looper.getMainLooper()))
        }
        modeJob = scope.launch {
            GameFilesPreferences.loadTouchControlsMode(app).collect {
                mode = it
                recompute()
            }
        }
    }

    /** Call from EngineActivity.onDestroy. */
    fun stop() {
        inputManager?.unregisterInputDeviceListener(listener)
        inputManager = null
        modeJob?.cancel()
        modeJob = null
    }

    private fun refreshController() {
        val ctx = appContext ?: return
        controllerConnected = isControllerConnected(ctx)
        recompute()
    }

    private fun recompute() {
        val wanted = when (mode) {
            MODE_ON -> true
            MODE_OFF -> false
            else -> !controllerConnected
        }
        val nextLayout = customCompanion && wanted
        if (nextLayout != companionTouchLayout) {
            Log.i(TAG, "companion touch layout ${if (nextLayout) "ON" else "OFF"} " +
                "(mode=$mode controller=$controllerConnected)")
        }
        companionTouchLayout = nextLayout
        val next = singleScreen && wanted
        if (next != allowed) {
            Log.i(TAG, "touch controls ${if (next) "SHOWN" else "HIDDEN"} " +
                "(singleScreen=$singleScreen mode=$mode controller=$controllerConnected)")
        }
        allowed = next
        // Controller button hints ("A Ask, B Goodbye") are the opposite of the touch controls on
        // this profile (Dec 2026, developer's call): they describe a controller the player is not
        // using. Uses the engine's existing live gate for that bar (g_companionHudControllerTooltips,
        // which leaves the console's own exit hint alone). Single Screen only: on the other profiles
        // the companion's HUD options own that switch (controllerTooltipsEffectiveFlow), and this
        // profile never runs those collectors, so nothing else writes it here.
        if (singleScreen) {
            try {
                EngineActivity.setCompanionHudControllerTooltips(!next)
                // And the console / post-processing "Press Start" hints, which the tooltips switch
                // deliberately does not cover (they are the signposted exit on a controller).
                EngineActivity.setCompanionTouchControls(next)
            } catch (t: Throwable) {
                Log.w(TAG, "controller tooltips push failed", t)
            }
        }
    }
}
