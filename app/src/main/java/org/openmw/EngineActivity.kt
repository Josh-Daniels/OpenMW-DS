@file:OptIn(DelicateCoroutinesApi::class)

package org.openmw

// For OpenMW-DS
import android.app.Presentation
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import org.openmw.companion.AdaptiveDimmedWindow
import org.openmw.companion.DAY_FLOOR_WEATHERS
import org.openmw.companion.BarterTopOverlay
import org.openmw.companion.CombatTargetTopOverlay
import org.openmw.companion.CompanionScreen
import org.openmw.companion.ConversationHistoryOverlay
import org.openmw.companion.TopScreenQuickSlots
import org.openmw.companion.GameStateRepository
import org.openmw.companion.OptionsMenuOverlay
import org.openmw.companion.UiSounds
import org.openmw.companion.ConversationLocation
import org.openmw.companion.GameUiMode
import org.openmw.companion.AlchemyTopOverlay
import org.openmw.companion.EnchantingTopOverlay
import org.openmw.companion.SpellmakingTopOverlay
import org.openmw.companion.MapDsTopOverlay
import org.openmw.companion.LevelUpTopOverlay
import org.openmw.companion.LootingTopOverlay
import org.openmw.companion.ManualJournalDraftTopOverlay
import org.openmw.companion.PersuasionLocation
import org.openmw.companion.PersuasionTopOverlay
import org.openmw.companion.PlayerCombatTopOverlay
import org.openmw.companion.FpsTopOverlay
import org.openmw.companion.ProvideTopPanelOpacity
import org.openmw.companion.ScreenLocation
import org.openmw.companion.TargetHealthLocation
import org.openmw.companion.UiPreferences

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.PixelFormat
import android.app.ActivityOptions
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import android.view.Choreographer
import android.view.KeyEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.Display
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandIn
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.libsdl.app.SDLActivity
import org.openmw.ui.controls.HapticEffect
import org.openmw.ui.controls.TouchControls
import org.openmw.ui.controls.CompanionFrame
import org.openmw.ui.controls.ScaledCompanion
import org.openmw.ui.controls.MouseIcon
import org.openmw.ui.controls.ResizableDraggableButton
import org.openmw.ui.controls.ResizableDraggableRightThumbstick
import org.openmw.ui.controls.ResizableDraggableThumbstick
import org.openmw.ui.controls.ScrollWheelIndicator
import org.openmw.ui.controls.UIKeyboard
import org.openmw.ui.controls.UIStateManager
import org.openmw.ui.controls.UIStateManager.configureControls
import org.openmw.ui.controls.UIStateManager.containerGlobalHeight
import org.openmw.ui.controls.UIStateManager.containerGlobalWidth
import org.openmw.ui.controls.UIStateManager.editMode
import org.openmw.ui.controls.UIStateManager.enableQuickSlot
import org.openmw.ui.controls.UIStateManager.enableRightThumb
import org.openmw.ui.controls.UIStateManager.gridAlpha
import org.openmw.ui.controls.UIStateManager.gridVisible
import org.openmw.ui.controls.UIStateManager.isCursorVisible
import org.openmw.ui.controls.UIStateManager.isRadialMenuExpanded
import org.openmw.ui.controls.UIStateManager.launchedActivity
import org.openmw.ui.controls.UIStateManager.offsetXFlow
import org.openmw.ui.controls.UIStateManager.offsetYFlow
import org.openmw.ui.controls.UIStateManager.soundHaptics
import org.openmw.ui.controls.UIStateManager.uqmJNI
import org.openmw.ui.controls.VirtualKeyboard
import org.openmw.ui.overlay.ExpandableCircleButton
import org.openmw.ui.overlay.SingleScreenKeyboardButton
import org.openmw.ui.overlay.TopScreenKeyboardButton
import org.openmw.ui.view.readGameResolutionFromConfig
import org.openmw.utils.sendKeyEvent
import org.openmw.ui.overlay.GridOverlay
import org.openmw.ui.overlay.HiddenMenu
import org.openmw.ui.view.BackgroundAnimation
import org.openmw.ui.view.NavmeshScreen
import org.openmw.ui.view.addCustomLog
import org.openmw.ui.view.enableLogcat
import org.openmw.ui.view.vibrateHelper
import org.openmw.utils.DebugOverlayBox
import org.openmw.utils.GameFilesPreferences
import org.openmw.utils.GameFilesPreferences.getENVLine
import org.openmw.utils.GameFilesPreferences.loadAutoMouseMode
import org.openmw.utils.GameFilesPreferences.readAngle
import org.openmw.utils.GameFilesPreferences.readSPIRV
import org.openmw.utils.DisplayRoles
import org.openmw.utils.topScreenLaunchOptions
import kotlin.math.roundToInt

@Suppress("DEPRECATION")
@InternalCoroutinesApi
@AndroidEntryPoint
class EngineActivity : SDLActivity() {
    private lateinit var sdlView: View
    private external fun getPathToJni(path_global: String, path_user: String)

    // For OpenMW-DS
    private var companionPresentation: Presentation? = null
    // True while the companion Presentation is currently hidden by us (see
    // updateCompanionForWindowState). Our own flag because Dialog.hide() does NOT clear
    // isShowing(), so we can't rely on it to detect the state.
    private var companionHiddenForShrink = false
    // True while the app has been backgrounded (home gesture / recents / app switch) — the
    // PRIMARY reason we hide the companion. Set in onStop, cleared in onStart.
    private var companionBackgrounded = false

    /** True when the companion is hosted by [CompanionActivity] rather than by a Presentation. */
    private var companionActivityHost = false

    // Full-screen options/display-settings overlay on the bottom-screen Presentation,
    // shown while the in-game pause/options menu is open.
    private var pauseOverlayView: View? = null

    /** How long to wait before acting on the companion Activity's own background, so this
     *  activity's onStop has a chance to run first when the WHOLE app is being put away. See
     *  [reassertCompanionActivity]. */
    private val COMPANION_REASSERT_DELAY_MS = 400L

    // Loop guard. Re-asserting responds to the companion being backgrounded, and the companion
    // being re-asserted can itself end in it being backgrounded again — on hardware or an OEM
    // policy that refuses to keep it foreground, that is an unbounded ping-pong at ~2.5Hz with a
    // flicker on screen and no way for the player to stop it. After this many attempts in quick
    // succession it gives up until the game is next brought to the foreground, which is both the
    // natural reset and the point at which the situation may genuinely have changed.
    private val COMPANION_REASSERT_MAX = 4
    private val COMPANION_REASSERT_RETRY_MS = 800L

    // Read-only conversation-history overlay on the TOP screen (this activity's own
    // window / Display 0), shown while a conversation is active AND the Conversation
    // element is routed to the top screen (the split-conversation mode).
    private var conversationTopView: View? = null

    // INTERACTIVE persuasion popup on the TOP screen (this activity's own window / Display 0), shown
    // while the persuasion popup is open AND the Persuasion Screen Layout location == TOP.
    private var persuasionTopView: View? = null

    // Read-only combat overlays on the TOP screen (this activity's own window / Display 0), shown
    // while a combat target exists. Target health (top-centre) is gated on the "Target health"
    // Screen Layout option == TOP; player vitals (top-left) on the "Player status in combat" == On.
    private var combatTargetTopView: View? = null
    private var playerCombatTopView: View? = null
    private var fpsTopView: View? = null
    private var manualJournalTopView: View? = null
    private var levelUpTopView: View? = null
    private var alchemyTopView: View? = null
    private var enchantingTopView: View? = null
    private var spellmakingTopView: View? = null
    private var mapDsTopView: View? = null

    // INTERACTIVE looting grids on the TOP screen (this activity's own window / Display 0), shown
    // while a container session is active AND Looting is routed to SPLIT (game_ui_looting == DS).
    private var lootingTopView: View? = null

    // INTERACTIVE barter grids on the TOP screen, shown while a barter session is active AND
    // Bartering is routed to SPLIT (game_ui_bartering == DS).
    private var barterTopView: View? = null

    external fun getLastResourceName(): String
    external fun initAlpha3()
    private external fun installCompanionSink()

    init {
        System.loadLibrary("Alpha3")
        setEnvironmentVariables(this@EngineActivity)
    }

    @SuppressLint("UnsafeDynamicallyLoadedCode")
    override fun getLibraries(): Array<String> {
        val jniLibsArray = when (UIStateManager.tempCodeGroup) {
            "OpenMW" -> arrayOf("SDL2", "ng_gl4es", "c++_shared", "openal", "openmw")
            "UQM" -> arrayOf("SDL2", "ng_gl4es", "c++_shared", "openal", "uqm")
            "Dethrace" -> arrayOf("SDL2", "ng_gl4es", "c++_shared", "openal", "dethrace")
            else -> emptyArray()
        }

        jniLibsArray.forEach { libName ->
            System.loadLibrary(libName)
        }
        return jniLibsArray
    }

    override fun getMainSharedObject(): String {
        val sharedObjectName = when (UIStateManager.tempCodeGroup) {
            "OpenMW" -> OPENMW_MAIN_LIB
            "UQM" -> UQM_MAIN_LIB
            "Dethrace" -> DETHRACE_MAIN_LIB
            else -> ""
        }

        return sharedObjectName
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars(this) // fix sometimes systemBars will show again
        // Also from onResume, not just onStart: at onStart the task may not yet count as
        // foreground to ActivityTaskManager, and a start refused for that reason is silently
        // dropped. Harmless to call twice — ensureCompanionForeground returns immediately once the
        // companion is actually up.
        ensureCompanionForeground("onResume")
    }

    // OpenMW-DS: the companion lives on a SEPARATE physical display with no automatic tie to
    // this activity's foreground/window state, so it would otherwise keep showing on the
    // bottom screen after the user has left the app. Two independent triggers hide/show it:
    //
    //  (1) PRIMARY — backgrounding via onStop/onStart. The reported case is the standard
    //      Android home gesture (swipe up), which BACKGROUNDS the whole app (returns the top
    //      screen to the launcher) WITHOUT changing the window size / multi-window state.
    //      We use onStop (not onPause): onStop fires only once the activity is genuinely no
    //      longer visible, so a transient interruption that merely pauses us — pulling down
    //      the notification shade, a system dialog — does NOT hide the companion (no flicker).
    //      onStart is the mirror (activity becoming visible again).
    //
    //  (2) BELT-AND-SUSPENDERS — onMultiWindowModeChanged / onConfigurationChanged, for
    //      genuine freeform/desktop windowing if the Thor ever does it. These never fire for
    //      the home gesture, so they're harmless here; kept in case real multi-window resize
    //      happens separately.
    //
    // SDLActivity overrides all four callbacks (it pauses/resumes the native render thread),
    // so every override below calls super first.
    override fun onStop() {
        super.onStop()
        companionBackgrounded = true
        updateCompanionForWindowState("onStop")
        // Keep the two tasks in lockstep: the game going away takes the second screen with it,
        // rather than leaving a live companion task on the other display with nothing behind it.
        if (companionActivityHost) CompanionActivity.moveToBack()
    }

    override fun onStart() {
        super.onStart()
        companionBackgrounded = false
        updateCompanionForWindowState("onStart")
        // The companion's task is separate and excluded from recents, so restoring the game does
        // not restore it — this is what brings the second screen back with the game. Allowed where
        // the post-home re-assert was not, because coming back from recents is a foreground,
        // user-initiated action and the app-switch lock does not apply.
        ensureCompanionForeground("onStart")
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        updateCompanionForWindowState("onMultiWindowModeChanged=$isInMultiWindowMode")
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        // Keep SDLActivity's own handling (it resizes the top-screen game surface).
        super.onConfigurationChanged(newConfig)
        updateCompanionForWindowState("onConfigurationChanged")
    }

    /**
     * Reconcile the companion Presentation's visibility with the app's current state: hide
     * it while the app is backgrounded OR the game window is shrunk, show it otherwise.
     * Idempotent + guarded: no-ops if the Presentation isn't created yet, and never crashes
     * startup/shutdown (fire-and-forget).
     */
    /**
     * Bring the companion Activity to the front on its own display, retrying until it is actually
     * there.
     *
     * **The retry is not padding.** A blocked activity start is invisible to the caller —
     * `startActivity` neither throws nor reports anything when the system refuses it — so the only
     * way to know whether a launch landed is to look at whether the activity actually started.
     * Without this, a single refused launch is lost silently and the second screen stays dark with
     * no way back, which is exactly what happened on the first attempt at this.
     *
     * Self-terminating: it stops as soon as [CompanionActivity.started] is true, so the normal case
     * is one pass. It gives up after [COMPANION_REASSERT_MAX] rather than looping forever on
     * hardware that will not keep the window up.
     */
    private fun ensureCompanionForeground(reason: String, attempt: Int = 0) {
        if (!companionActivityHost) return
        if (isFinishing || isDestroyed) return
        // The game itself must be foreground; companionBackgrounded is this activity's own onStop
        // flag, so this is precisely the "was the whole app put away" test.
        if (companionBackgrounded) {
            Log.d(TAG, "Second-screen: re-assert skipped ($reason); app is backgrounded")
            return
        }
        if (CompanionActivity.started) return
        if (attempt >= COMPANION_REASSERT_MAX) {
            Log.w(TAG, "Second-screen: gave up bringing the companion forward ($reason)")
            return
        }

        val displayId = DisplayRoles.companionDisplay(this)?.displayId ?: return
        Log.d(TAG, "Second-screen: bringing companion forward ($reason, attempt ${attempt + 1})")
        startCompanionActivity(displayId)
        window.decorView.postDelayed(
            { ensureCompanionForeground(reason, attempt + 1) },
            COMPANION_REASSERT_RETRY_MS
        )
    }

    /**
     * The companion's own task went to the background (the per-display home gesture on its screen).
     *
     * **Follows it rather than fighting it.** Relaunching the companion here is refused by the
     * system's post-home app-switch lock and silently dropped, so instead the GAME's task is sent
     * to the back as well. That leaves the app uniformly backgrounded — which is what the same
     * gesture does on the default arrangement anyway, where the companion is a window of the game's
     * activity and cannot be dismissed on its own — and, crucially, leaves it RECOVERABLE: bringing
     * the game back from recents restores the companion with it, because that is a foreground,
     * user-initiated start that the lock does not apply to.
     *
     * Delayed so that this activity's own onStop has a chance to run first when the whole app is
     * being put away; in that case there is nothing to do, since both are already going.
     */
    private fun onCompanionBackgrounded() {
        window.decorView.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            if (companionBackgrounded) return@postDelayed  // whole app already going away
            if (CompanionActivity.started) return@postDelayed  // came back on its own
            Log.d(TAG, "Second-screen: companion dismissed; backgrounding the game to match")
            runCatching { moveTaskToBack(true) }
        }, COMPANION_REASSERT_DELAY_MS)
    }

    private fun updateCompanionForWindowState(reason: String) {
        val presentation = companionPresentation
        // Either host, or neither (no companion running) — in which case there is nothing to do.
        if (presentation == null && CompanionActivity.instance == null) return
        val shouldHide = companionBackgrounded || isGameWindowShrunk()
        try {
            if (shouldHide && !companionHiddenForShrink) {
                // The Activity host composes its content away rather than removing its window,
                // which is the closest analogue of Presentation.hide(): the window stays put, so
                // coming back does not mean relaunching an activity onto another display.
                if (presentation != null) presentation.hide() else CompanionActivity.setVisible(false)
                companionHiddenForShrink = true
                Log.d(TAG, "Companion hidden via $reason")
            } else if (!shouldHide && companionHiddenForShrink) {
                if (presentation != null) presentation.show() else CompanionActivity.setVisible(true)
                companionHiddenForShrink = false
                Log.d(TAG, "Companion re-shown via $reason")
            }
        } catch (e: Throwable) {
            Log.w(TAG, "updateCompanionForWindowState failed (ignored)", e)
        }
    }

    /**
     * Shrunk = Android reports multi-window, OR (backstop, API 30+) the activity window is
     * meaningfully smaller than the display's full-screen bounds — the case an OEM
     * freeform-float gesture can produce without setting isInMultiWindowMode.
     */
    private fun isGameWindowShrunk(): Boolean {
        if (isInMultiWindowMode) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val current = windowManager.currentWindowMetrics.bounds
                val max = windowManager.maximumWindowMetrics.bounds
                // Small slack for insets/rounding so a full-screen window isn't misread.
                if (current.width() < max.width() - 8 || current.height() < max.height() - 8) {
                    return true
                }
            } catch (e: Throwable) {
                // Metrics unavailable — fall back to the multi-window flag only.
            }
        }
        return false
    }

    override fun onDestroy() {
        super.onDestroy()
        TouchControls.stop()

        hidePauseOverlay()
        hideConversationTopOverlay()
        hidePersuasionTopOverlay()
        hideCombatTargetTopOverlay()
        hidePlayerCombatTopOverlay()
        hideFpsTopOverlay()
        hideManualJournalTopOverlay()
        hideLevelUpTopOverlay()
        hideAlchemyTopOverlay()
        hideEnchantingTopOverlay()
        hideMapDsTopOverlay()
        hideLootingTopOverlay()
        hideBarterTopOverlay()

        // OpenMW-DS. Both hosts are torn down: only one of them is ever live, and finishIfRunning
        // is a no-op when the Activity host was never launched.
        companionPresentation?.dismiss()
        CompanionActivity.finishIfRunning()

        finishAffinity() // kill all activity
        Process.killProcess(Process.myPid())
//        exitProcess(0)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        runCatching {
            initAlpha3()
        }.onFailure {
            Log.e(TAG, "initAlpha3: ", it)
        }

        // Pin the render size BEFORE super.onCreate(), which is where SDLActivity builds the
        // SDLSurface — and SDLSurface's CONSTRUCTOR is what reads these statics and calls
        // getHolder().setFixedSize(). Set them any later and the surface has already been sized.
        //
        // Read from settings.cfg here rather than trusting ConfigFileObserver's statics. That
        // observer is held in a local `val` inside a coroutine in MainActivity, so after the block
        // ends nothing references it and Android may collect it, at which point MODIFY events stop
        // arriving without a word — the classic FileObserver footgun. Its constructor still runs,
        // so the statics held the value as of LAUNCHER START, which is why a Resolution tier
        // changed afterwards only took effect once the launcher had been closed and reopened
        // (reported Sep 10 2026). A strong reference is now kept there too, but this path must not
        // depend on a GC decision.
        //
        // Leaves the existing values alone if the file cannot be read, so a missing or malformed
        // settings.cfg degrades to "whatever the observer managed" rather than to a 0x0 surface.
        readGameResolutionFromConfig()?.let { (w, h) ->
            resolutionX = w
            resolutionY = h
            Log.d(TAG, "Render resolution from settings.cfg: ${w}x$h")
        }

        super.onCreate(savedInstanceState)

        launchedActivity = true
        val controllerConnected = isControllerConnected(this)

        setContentView(R.layout.engine_activity)

        if (!configureControls) {
            sdlView = getContentView()
        } else if (configureControls) {
            sdlView = View(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
        }

        hideSystemBars(this)
        enableScreenStayOn(this)

        // One-shot repair for the removed Alpha3 overlay: anyone left with the legacy on-screen
        // touch controls stuck on gets them turned back off, once. See
        // GameFilesPreferences.resetLegacyTouchOverlayOnce for why it is one-shot and why the state
        // was unrecoverable. Fire-and-forget: a DataStore write, and the visibility flows read it
        // on their own.
        //
        // Here rather than in startCompanionCollectors (where it used to live) because the SINGLE
        // SCREEN profile skips that function entirely, and it is the profile that needs this most:
        // it is the one that puts the legacy overlay back on screen, so a device stuck with
        // ui_hidden_state = true would show the touch buttons and hide the gear cluster carrying
        // the keyboard — the exact unrecoverable state this one-shot exists to undo.
        lifecycleScope.launch {
            runCatching { GameFilesPreferences.resetLegacyTouchOverlayOnce(applicationContext) }
                .onFailure { Log.w(TAG, "legacy touch-overlay reset failed", it) }
        }

        // Wire the virtual keyboard's key-event lambda. **The VirtualKeyboard crashes without
        // this**, and the crash is not obvious from its call site: `sendKeyEvent` is a global
        // `lateinit var` in QuickConsole.kt whose ONLY assignment used to be a side effect of
        // composing `OverlayUI` (Overlay.kt). When the SINGLE SCREEN profile stopped composing that
        // cluster (Sep 10 2026, replaced by SingleScreenKeyboardButton), nothing assigned it and
        // every non-letter key died with
        // `UninitializedPropertyAccessException: lateinit property sendKeyEvent has not been
        // initialized` — backtick/console is just the one that got reported; space, backspace,
        // enter, tab, the arrows, ESC and F1-F12 all route through it too. Plain letters survived
        // because they go `onNativeKeyDown` + `nativeCommitText` straight to SDL instead.
        //
        // Assigned HERE, in onCreate, rather than from a composable: this is the activity that owns
        // `handleKeyEvent`, and hanging a global's lifetime off whether some unrelated composable
        // happens to be in the tree is exactly what broke. Unconditional — on the two-screen
        // profiles `UIKeyboard.showVKB` is never set (the DS keyboard uses its own CMPTEXT path),
        // so this simply never fires there.
        sendKeyEvent = { keyCode -> handleKeyEvent(keyCode) }

        // Legacy Alpha3 touch controls: Single Screen Device only, shown while no gamepad is
        // connected (live), or as the launcher's override says. See TouchControls.
        TouchControls.start(this, lifecycleScope)

        // OpenMW-DS Second screen
        startCompanionScreen()

        // Add SDL view programmatically
        val sdlContainer = findViewById<FrameLayout>(R.id.sdl_container)
        (sdlView.parent as? ViewGroup)?.removeView(sdlView)
        sdlContainer.addView(sdlView) // Add SDL view to the sdl_container

        if (UIStateManager.tempCodeGroup == "OpenMW") {
            getPathToJni(filesDir.parent!!, Constants.USER_FILE_STORAGE)
        }

        if (UIStateManager.isLogcatEnabled) {
            enableLogcat()
        }

        // Setup Compose overlay for buttons
        val composeViewUI = findViewById<ComposeView>(R.id.compose_overlayUI)
        (composeViewUI.parent as? ViewGroup)?.removeView(composeViewUI)
        sdlContainer.addView(composeViewUI)

        // Adding a Global Layout Listener to get container dimensions
        sdlContainer.viewTreeObserver.addOnGlobalLayoutListener(object : ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                val containerWidth = sdlContainer.width.toFloat()
                val containerHeight = sdlContainer.height.toFloat()

                containerGlobalHeight.floatValue = sdlContainer.height.toFloat()
                containerGlobalWidth.floatValue = sdlContainer.width.toFloat()

                // Load button states into UIStateManager with container dimensions
                UIStateManager.loadButtonState(containerWidth, containerHeight)

                if (!UIStateManager.useNavmesh) {
                    // Adds Overlay menu for buttons and edit mode
                    composeViewUI.setContent {
                        val isUIHidden by GameFilesPreferences.loadUIState(this@EngineActivity).collectAsState(initial = false)
                        val autoMouseMode by loadAutoMouseMode(this@EngineActivity).collectAsState(initial = "Hybrid")
                        // SINGLE SCREEN DEVICE only: whether to draw the keyboard button, and its
                        // keyboard preference. The profile cannot change while the game is running
                        // (it is a launcher setting, applied on the next Play), so it is read once
                        // from the same cache startCompanionScreen used.
                        val singleScreen = remember { DisplayRoles.singleScreen(this@EngineActivity) }
                        val virtualKeyboard by GameFilesPreferences
                            .useVirtualKeyboard(this@EngineActivity)
                            .collectAsState(initial = true)
                        val topKeyboardButton by UiPreferences.topKeyboardButtonFlow().collectAsState()
                        val topQuickSlotsButton by UiPreferences.topQuickSlotsButtonFlow().collectAsState()
                        val isVibrationOn by GameFilesPreferences.loadVibrationState(this@EngineActivity).collectAsState(initial = true)

                        BackHandler {
                            // disable back exit
                            Log.d(TAG, "onGlobalLayout: Back pressed")
                        }

                        if (UIStateManager.tempCodeGroup == "OpenMW") {
                            AutoMouseModeComposable()
                            if (isVibrationOn) HapticWatcher()
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(Unit) {
                                        // Consumes all touch events, effectively disabling them
                                        awaitPointerEventScope {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    }
                            )
                        }
                        val snapX = remember { mutableStateOf<Float?>(null) }
                        val snapY = remember { mutableStateOf<Float?>(null) }

                        AnimatedVisibility(
                            visible = configureControls,
                            enter = fadeIn() + expandIn(),
                            exit = fadeOut() + shrinkOut()
                        ) {
                            BackgroundAnimation()
                        }

                        AnimatedVisibility(
                            visible = editMode && gridVisible.value,
                            enter = fadeIn() + expandIn(),
                            exit = fadeOut() + shrinkOut()
                        ) {
                            GridOverlay(
                                gridSize = UIStateManager.gridSize.intValue,
                                snapX = snapX.value,
                                snapY = snapY.value,
                                alpha = gridAlpha.floatValue
                            )
                        }

                        AnimatedVisibility(
                            visible = isCursorVisible == 1 && UIStateManager.tempCodeGroup == "OpenMW" && !isUIHidden,
                            enter = fadeIn() + expandIn(),
                            exit = fadeOut() + shrinkOut()
                        ) {
                            if (autoMouseMode != "None" || controllerConnected) {
                                MouseIcon(
                                    containerWidth = containerWidth,
                                    containerHeight = containerHeight
                                )
                            }
                        }

                        // SINGLE SCREEN DEVICE: a lone keyboard button, NOT the Alpha3 cluster.
                        //
                        // This profile briefly enabled the whole Alpha3 gear + arrow overlay
                        // (Sep 2026) purely to get at one of its icons. Replaced Sep 10 2026 by
                        // SingleScreenKeyboardButton, which does exactly what that icon did and
                        // nothing else: the cluster's movement buttons, mouse menu, edit mode,
                        // button manager and world-map WebView are legacy Alpha3 surface no other
                        // part of this app still exposes.
                        //
                        // The keyboard is the only control needed, because the CONSOLE comes
                        // through it: the cluster never had a console button either, only the
                        // virtual keyboard's backtick key (KEYCODE_GRAVE -> the engine's A_Console
                        // binding). See SingleScreenKeyboardButton's KDoc.
                        //
                        // On a two-screen device both live on the companion instead (Developer
                        // Tools -> Show Keyboard / Open Console) and nothing is drawn here: that is
                        // where the Aug 2026 removal bug came from.
                        //
                        // NOTE: this was OverlayUI's LAST call site. `Alpha3OverlayRow` was deleted
                        // from Developer Tools in Aug 2026 (see the note where it was, in
                        // CompanionScreen.kt), so there is no "full legacy overlay" route left
                        // anywhere in the app and this swap does not take one away. `OverlayUI` is
                        // left in Overlay.kt uncalled rather than deleted: that file's other
                        // exports (showKeyboard, DraggableBox, ...) are still used, so removing the
                        // composable is a separate cleanup with its own blast radius.
                        //
                        // **Deliberately NOT gated on `isUIHidden` or on `hudVisible`, unlike the
                        // pre-removal version.** Both gates are wrong here:
                        //   * `isUIHidden` is exactly what made the old overlay unrecoverable — it
                        //     hides the gear while SHOWING the legacy touch buttons whenever a
                        //     controller is attached, so the control that turns them off goes away
                        //     with them. Nothing left in the app can write that key any more (the
                        //     Alpha3 settings page is unreachable) and the one-shot in onCreate
                        //     clears a stored true, but reading it here would put the landmine back
                        //     for the one profile with no second screen to escape to.
                        //   * `hudVisible` is pushed by the native log sink, which this profile
                        //     never installs, so it would be frozen at its initial value.
                        // The PROFILE is the only gate. It had its own launcher on/off switch until
                        // Sep 10 2026; removed because this keyboard is the only text entry and
                        // console route on that profile, so "off" was never a useful answer.
                        if (singleScreen) {
                            SingleScreenKeyboardButton(
                                context = this@EngineActivity,
                                virtualKeyboard = virtualKeyboard
                            )
                            // Issue #15: the quick slot row, its button beside the keyboard button.
                            TopScreenQuickSlots(context = this@EngineActivity, buttonSlot = 1)
                        } else {
                            // TWO-SCREEN, both opt-in (DS Settings -> Controls), the pref the only
                            // gate for the same reasons as above. The keyboard button raises the
                            // companion's keyboard on the bottom screen; the quick slot button is
                            // the Single Screen one unchanged, and takes the corner itself when the
                            // keyboard button is off rather than leaving a gap beside it.
                            if (topKeyboardButton) {
                                TopScreenKeyboardButton(context = this@EngineActivity)
                            }
                            if (topQuickSlotsButton) {
                                TopScreenQuickSlots(
                                    context = this@EngineActivity,
                                    buttonSlot = if (topKeyboardButton) 1 else 0
                                )
                            }
                        }

                        Buttons(context = this@EngineActivity, containerWidth = containerWidth, containerHeight = containerHeight)

                        AnimatedVisibility(
                            visible = enableRightThumb && UIStateManager.tempCodeGroup == "OpenMW",
                            enter = fadeIn() + expandIn(),
                            exit = fadeOut() + shrinkOut()
                        ) {
                            ResizableDraggableRightThumbstick(
                                context = this@EngineActivity,
                                containerWidth = containerWidth,
                                containerHeight = containerHeight
                            )
                        }

                        AnimatedVisibility(
                            visible = UIKeyboard.showVKB,
                            enter = fadeIn() + expandIn(),
                            exit = fadeOut() + shrinkOut()
                        ) {
                            Box(modifier = Modifier.wrapContentSize()) {
                                VirtualKeyboard()
                            }
                        }

                        AnimatedVisibility(
                            visible = isCursorVisible == 0 && enableQuickSlot,
                            enter = fadeIn() + expandIn(),
                            exit = fadeOut() + shrinkOut()
                        ) {
                            HiddenMenu(
                                context = this@EngineActivity,
                                containerWidth = containerWidth,
                                containerHeight = containerHeight
                            )
                        }

                        AnimatedVisibility(
                            visible = isRadialMenuExpanded,
                            enter = fadeIn() + expandIn(),
                            exit = fadeOut() + shrinkOut()
                        ) {
                            Box(modifier = Modifier.wrapContentSize()) {
                                ExpandableCircleButton()
                            }
                        }

                        ScrollWheelIndicator(
                            context = this@EngineActivity,
                            containerWidth = containerWidth,
                            containerHeight = containerHeight
                        )

                        AnimatedVisibility(
                            visible = UIStateManager.tempCodeGroup == "UQM" && uqmJNI,
                            enter = fadeIn() + expandIn(),
                            exit = fadeOut() + shrinkOut()
                        ) {
                            DebugOverlayBox()
                        }
                    }

                    //if (UIStateManager.tempCodeGroup == "OpenMW") {
                    val composeViewLeftThumb = findViewById<ComposeView>(R.id.compose_leftThumb)
                    (composeViewLeftThumb.parent as? ViewGroup)?.removeView(composeViewLeftThumb)

                    initializeOffsetsFromStateFlow()

                    composeViewLeftThumb.setContent {
                        ResizableDraggableThumbstick(
                            context = this@EngineActivity,
                            containerWidth = containerWidth,
                            containerHeight = containerHeight
                        )
                    }

                    sdlContainer.addView(composeViewLeftThumb)
                    updateComposeViewPosition(composeViewLeftThumb)
                    //}
                } else if (UIStateManager.useNavmesh) {
                    composeViewUI.setContent {
                        BackgroundAnimation()
                        NavmeshScreen(onFinished = { stopped -> finishNavmeshRun(stopped) })
                    }
                }
                // Remove the Global Layout Listener to prevent multiple calls
                sdlContainer.viewTreeObserver.removeOnGlobalLayoutListener(this)
            }
        })
    }

    /**
     * Ends a navmesh pre-generation run. **Both paths CLOSE THE APP, and neither returns to the
     * launcher** — see [ProgressWithNavmesh] for why: the navmeshtool hook makes the engine's
     * native `main()` return, and on this SDL build that takes the process down a few seconds later
     * regardless of what we do. Navigating to MainActivity (which is what this used to do) just
     * produced a launcher window that was destroyed under the user and read as a crash.
     *
     * The two paths differ in ONE load-bearing way, and it is about not losing the database:
     *
     *  - [stopped] = false (finished): [finishAffinity] only. The tool reports 100% BEFORE its final
     *    `mTransaction.commit()` (navmesh.cpp: 100% at :233, commits at :242/:248/:341), so killing
     *    the process here would risk discarding the last transaction. Finishing the task instead
     *    lets `SDLActivity.onDestroy()`'s `mSDLThread.join()` block until the native side has
     *    genuinely finished committing, and the process then exits on its own.
     *  - [stopped] = true: the process MUST be killed. `nativeSendQuit()` cannot interrupt
     *    navmeshtool (it does not pump SDL events), so a graceful finish would leave `join()`
     *    blocking until the full run completed — i.e. Stop would not stop anything. Killing is safe
     *    for the cache: SQLite rolls back the open transaction, and since those commit about once a
     *    second, at most a second of tiles is lost. Tiles are content-addressed, so what survives
     *    stays valid and a later run simply resumes from there.
     */
    private fun finishNavmeshRun(stopped: Boolean) {
        if (stopped) {
            Log.d(TAG, "Navmesh run stopped by user; killing process (partial cache is kept)")
            finishAffinity()
            android.os.Process.killProcess(android.os.Process.myPid())
        } else {
            Log.d(TAG, "Navmesh run complete; closing app (join protects the final DB commit)")
            finishAffinity()
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    private fun navigateToMain() {
        val intent = Intent(this, MainActivity::class.java)
        // Pin to the top screen — otherwise the launcher inherits whatever display this
        // activity is on, and a wrong-display game hands the launcher the same mistake.
        startActivity(intent, topScreenLaunchOptions())
        finish()
    }

    private fun initializeOffsetsFromStateFlow() {
        lifecycleScope.launch {
            val buttonStates = UIStateManager.buttonStates.value
            buttonStates[99]?.let { state ->
                offsetXFlow.value = state.offsetX
                offsetYFlow.value = state.offsetY
            }
        }
    }

    private fun updateComposeViewPosition(composeViewLeftThumb: ComposeView) {
        lifecycleScope.launch {
            launch {
                offsetXFlow.collect { offsetX ->
                    val params = composeViewLeftThumb.layoutParams as FrameLayout.LayoutParams
                    params.leftMargin = offsetX.roundToInt()
                    composeViewLeftThumb.layoutParams = params
                }
            }
            launch {
                offsetYFlow.collect { offsetY ->
                    val params = composeViewLeftThumb.layoutParams as FrameLayout.LayoutParams
                    params.topMargin = offsetY.roundToInt()
                    composeViewLeftThumb.layoutParams = params
                }
            }
        }
    }

    private fun setEnvironmentVariables(context: Context) {
        try {
            Os.setenv("OPENMW_GLES_VERSION", "32", true)
            Os.setenv("LIBGL_ES", "3", true)

            Os.setenv("UQM_CONFIG_DIR", "${Constants.USER_FILE_STORAGE}/uqm", true)

            if ((UIStateManager.tempCodeGroup) != "UQM") {
                val enableANGLE = runBlocking {
                    readAngle(context).first()
                }
                val enableSPIRV = runBlocking {
                    readSPIRV(context).first()
                }
                if (enableSPIRV) {
                    Os.setenv("LIBGL_SIMPLE_SHADERCONV", "1", true)
                }
                if (enableANGLE) {
                    Os.setenv("LIBGL_SIMPLE_SHADERCONV", "0", true)
                    Os.setenv("LIBGL_GLES", "libGLESv2_angle.so", true)
                    Os.setenv("LIBGL_EGL", "libEGL_angle.so", true)
                    Os.setenv("SDL_VIDEO_GL_DRIVER", "libGLESv2_angle.so", true)
                    Os.setenv("SDL_VIDEO_EGL_DRIVER", "libEGL_angle.so", true)
                }
            }

            Os.setenv("OSG_TEXT_SHADER_TECHNIQUE", "ALL", true)
            Os.setenv("OSG_VERTEX_BUFFER_HINT", "VBO", true)
            Os.setenv("OSG_GL_TEXTURE_STORAGE", "OFF", true)
            Os.setenv("LIBGL_INSTANCING", "1", true)

            Os.setenv("DETHRACE_ROOT_DIR", "${Constants.USER_FILE_STORAGE}/dethrace/", true)

            Os.setenv("HARNESS_OPENGL", "1", true)

            CoroutineScope(Dispatchers.IO).launch {
                GameFilesPreferences.readAvoid16Bits(context).collect { avoid16bits ->
                    if (avoid16bits) {
                        Os.setenv("LIBGL_AVOID16BITS", "1", true)
                    } else {
                        Os.setenv("LIBGL_AVOID16BITS", "0", true)
                    }
                }
                // Set LIBGL_SHRINK based on preference
                GameFilesPreferences.readTextureShrinkingOption(context)
                    .collect { textureShrinkingOption ->
                        when (textureShrinkingOption) {
                            "low" -> Os.setenv("LIBGL_SHRINK", "2", true)
                            "medium" -> Os.setenv("LIBGL_SHRINK", "7", true)
                            "high" -> Os.setenv("LIBGL_SHRINK", "6", true)
                            else -> Os.setenv("LIBGL_SHRINK", "0", true)
                        }
                    }
            }

            val envLine = getENVLine(context)
            envLine?.let {
                if (it.isNotEmpty()) {
                    // Split the command line string by commas to get individual key-value pairs
                    envLine.split(" ").forEach { pair ->
                        // Split each pair by '=' to separate key and value
                        val keyValue = pair.trim().split("=")
                        if (keyValue.size == 2) {
                            val key = keyValue[0].trim()
                            val value = keyValue[1].trim()
                            if (key.isNotEmpty() && value.isNotEmpty()) {
                                Os.setenv(key, value, true)
                            }
                        }
                    }
                }
            }
        } catch (e: ErrnoException) {
            Log.e("Alpha3", "Failed setting environment variables.")
            e.printStackTrace()
        }

        Log.d("EngineActivity", "Environment variables set")
    }

    private fun handleKeyEvent(keyCode: Int) {
        val keyEventDown = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
        val keyEventUp = KeyEvent(KeyEvent.ACTION_UP, keyCode)
        dispatchKeyEvent(keyEventDown)
        dispatchKeyEvent(keyEventUp)
        Log.d(TAG, "Sent key event: $keyCode")
    }

    companion object {
        private const val TAG = "OpenMW-Launcher"

        var resolutionX = 0
        var resolutionY = 0

        /** Called from native (engine thread) for every COMPANION_* log line. */
        @JvmStatic
        fun onCompanionLine(line: String) {
            GameStateRepository.onJniLine(line)
        }

        /**
         * Called from the OSG render thread once per cell entry with raw RGBA pixels
         * from glReadPixels. width/height are in pixels; segX/segY are the map segment
         * grid coordinates; isInterior is 1 for interior cells, 0 for exterior.
         * boundsMinX/boundsMinY are the interior's mBounds min corner in world units
         * (0.0f for exterior segments, where they're unused).
         */
        @JvmStatic
        fun onCompanionMapTexture(
            width: Int, height: Int, segX: Int, segY: Int, isInterior: Int,
            boundsMinX: Float, boundsMinY: Float, angle: Float, centerX: Float, centerY: Float,
            rgba: ByteArray
        ) {
            GameStateRepository.onMapTexture(
                width, height, segX, segY, isInterior, boundsMinX, boundsMinY, angle, centerX, centerY, rgba)
        }

        /**
         * DS map: the static world-map terrain layer. Called once per DS-map mount (the sim is
         * paused while the map is up, so it cannot change underneath). Measured ~2.36 MB on the
         * stock load order, which is why it ships in one piece rather than tiled.
         */
        @JvmStatic
        fun onCompanionGlobalMapBase(
            width: Int, height: Int, minX: Int, minY: Int, cellPixels: Int, channels: Int, data: ByteArray
        ) {
            GameStateRepository.onGlobalMapBase(width, height, minX, minY, cellPixels, channels, data)
        }

        /** DS map: the explored-areas layer, drawn over the base. */
        @JvmStatic
        fun onCompanionGlobalMapOverlay(width: Int, height: Int, rgba: ByteArray) {
            GameStateRepository.onGlobalMapOverlay(width, height, rgba)
        }

        /** DS map: one segment's fog mask. ALPHA_8 — 1024 bytes for a 32x32 segment. */
        @JvmStatic
        fun onCompanionMapFog(
            segX: Int, segY: Int, isInterior: Int, width: Int, height: Int, alpha: ByteArray
        ) {
            GameStateRepository.onMapFog(segX, segY, isInterior, width, height, alpha)
        }

        /**
         * Called from native (engine thread) whenever OpenMW's in-game Hide UI
         * toggle flips mHudEnabled. Mirrors the state onto the Alpha3 second-screen
         * overlay so the touch controls / gear icon / arrow hide and show in sync.
         */
        @JvmStatic
        fun onHudVisibilityChanged(visible: Boolean) {
            GameStateRepository.setHudVisible(visible)
        }

        /** Queues a CMP: command for delivery to Lua on the engine thread. */
        @JvmStatic
        external fun sendCompanionCommand(cmd: String)

        /**
         * Pushes the companion "Game cursor" option (UiPreferences "gameCursor") to
         * native, where companionCursorEnabled() reads it to suppress the top-screen
         * SDL cursor when off. Called on change and once at startup.
         */
        @JvmStatic
        external fun setCompanionCursorEnabled(enabled: Boolean)

        /**
         * Push the companion "Touch input" option to native, where companionTouchClick() reads it:
         * when on AND a menu is open, the SDL event pump turns a finger tap into a direct mouse
         * click at the tap point. Called on change and once at startup.
         */
        @JvmStatic
        external fun setCompanionTouchClick(enabled: Boolean)

        /**
         * Push whether a DS overlay currently owns controller navigation. While true, native
         * ControllerManager (companion-controller-nav.patch) intercepts the controller D-pad/A/X/
         * R1/L2/R2/left-stick in GUI mode and re-emits COMPANION_NAV_* signals for the bottom-screen
         * overlay instead of driving the hidden native window. Pushed on change from the navActive
         * collector in onCreate. B is never intercepted (companion-b-button-choice-fix.patch).
         */
        @JvmStatic
        external fun setCompanionNavActive(active: Boolean)

        /**
         * Push whether a bottom-screen quantity selector is open. While true, native
         * ControllerManager intercepts B as a CANCEL of just the selector (COMPANION_NAV_CANCEL)
         * instead of closing the whole overlay. Pushed on open/close from QuantitySelector.
         */
        @JvmStatic
        external fun setCompanionQtySelectorOpen(open: Boolean)

        /**
         * FIX 1 — input state leak: called when a DS overlay closes (navActive true->false). Flags the
         * engine to inject a neutral value-0 event for both sticks on the next frame, so a stick-release
         * that was swallowed while the overlay was open doesn't leave the player moving/looking after it
         * closes. See companion-controller-nav.patch (ControllerManager::update).
         */
        @JvmStatic
        external fun companionResetAxes()

        /**
         * Per-element native HUD visibility (companion "Vanilla HUD Elements" options).
         * true = native top-screen element shown; false = hidden. Read natively by
         * companionHud*() (companion-hud-elements.patch). Pushed on change + at startup.
         * "Equipped" gates both the weapon and spell boxes.
         */
        /**
         * Pushes OpenMW's own `Shaders/minimum interior brightness` (the engine's interior ambient
         * FLOOR) so the DS options slider can drive it live. The native side parks the value and
         * applies it on the ENGINE thread via the same processChangedSettings path the game's own
         * settings window uses, so the current cell re-lights immediately rather than on next load.
         * There is no Lua API for engine settings, which is why this needs a native bridge at all.
         */
        @JvmStatic external fun setMinimumInteriorBrightness(value: Float)

        /**
         * The engine's recent per-frame timings, or null before any frame has been recorded.
         *
         * Layout: `[validCount, work x N (oldest..newest), delivered x N (oldest..newest)]`, in
         * milliseconds. PULL rather than push — see the ring in androidmain.cpp for why one
         * COMPANION_ line per frame was rejected, and why the two series differ (the frame-rate
         * limiter's own duration is pinned to the cap and cannot show headroom).
         */
        @JvmStatic external fun getCompanionFrameTimes(): FloatArray?

        /**
         * The 10 quick slots as text, one "index|type|name|icon" line each, for the Single Screen
         * quick slot bar. PULLED when the bar opens: that profile has no companion line sink. Built
         * natively by companion-quickkeys-snapshot.patch; empty before a game is loaded.
         */
        @JvmStatic external fun getCompanionQuickKeys(): String?

        @JvmStatic external fun setCompanionHudHms(on: Boolean)
        @JvmStatic external fun setCompanionHudEquipped(on: Boolean)
        @JvmStatic external fun setCompanionHudMinimap(on: Boolean)
        @JvmStatic external fun setCompanionHudEffects(on: Boolean)
        @JvmStatic external fun setCompanionHudSneak(on: Boolean)
        @JvmStatic external fun setCompanionHudCrosshair(on: Boolean)
        @JvmStatic external fun setCompanionHudEnemy(on: Boolean)
        @JvmStatic external fun setCompanionHudControllerTooltips(on: Boolean)
        /** Single Screen: touch controls showing, so drop the console/post-processing "Press Start" hints. See TouchControls. */
        @JvmStatic external fun setCompanionTouchControls(on: Boolean)

        /** Rumble event codes queued since the last call (companion-haptics.patch); see HapticWatcher. */
        @JvmStatic external fun drainCompanionHaptics(): IntArray?

        /** Event code -> vibration, the strengths Alpha3's sound table used for the same actions. */
        private val HAPTIC_EFFECTS = mapOf(
            1 to HapticEffect(amplitude = 50, duration = 30),   // swing ("swoosh")
            2 to HapticEffect(amplitude = 180, duration = 60),  // weapon hit landed
            3 to HapticEffect(amplitude = 200, duration = 60),  // punch landed ("punch")
            4 to HapticEffect(amplitude = 255, duration = 80),  // player hurt ("body hit")
            5 to HapticEffect(amplitude = 180, duration = 120), // fall damage ("bodyfallmed")
        )

        /**
         * Per-element DS-mode suppression (companion "Game UI" options). true = the element is in
         * DS mode, so the native top-screen window is suppressed (the companion draws it on the
         * bottom screen); false = VANILLA, native window shown. Read natively by companionDs*()
         * (companion-hide-*-on-hideui.patch). Pushed on change + at startup with the persisted mode.
         */
        @JvmStatic external fun setCompanionDsConversation(on: Boolean)
        @JvmStatic external fun setCompanionDsLooting(on: Boolean)
        @JvmStatic external fun setCompanionDsBarter(on: Boolean)
        // Phase 2 elements — pending (locked VANILLA) until each gets a companion overlay, so these
        // always push false today and the native suppression stays dormant. Wired now so it "just
        // works" once the element is un-pended.
        @JvmStatic external fun setCompanionDsRepair(on: Boolean)
        @JvmStatic external fun setCompanionDsLevelUp(on: Boolean)
        @JvmStatic external fun setCompanionDsSpellmaking(on: Boolean)
        @JvmStatic external fun setCompanionDsEnchanting(on: Boolean)
        @JvmStatic external fun setCompanionDsAlchemy(on: Boolean)
        @JvmStatic external fun setCompanionDsMap(on: Boolean)
        @JvmStatic external fun setCompanionDsRestWait(on: Boolean)
        @JvmStatic external fun setCompanionDsCrimeAlerts(on: Boolean)
        // Gyro aiming (companion-gyro-aim.patch): mode is GyroMode.nativeCode; sensitivity is a
        // multiplier on the engine's own gyro sensitivity settings.
        @JvmStatic external fun setCompanionGyro(
            mode: Int, sensitivity: Float, invertX: Boolean, invertY: Boolean,
        )
        // Dialogue-service windows (GM_SpellBuying / GM_Training) that push over GM_Dialogue.
        // Pending (locked VANILLA) until each gets a companion overlay, so these push false today.
        @JvmStatic external fun setCompanionDsSpellBuying(on: Boolean)
        @JvmStatic external fun setCompanionDsTraining(on: Boolean)
        // Travel has a companion overlay (non-pending, default DS): DS suppresses the native
        // GM_Travel window (companion-hide-travel-on-dsmode.patch) and the bottom-screen TravelOverlay
        // is the sole surface; Vanilla shows the native window.
        @JvmStatic external fun setCompanionDsTravel(on: Boolean)

        /**
         * Decodes an item icon from the VFS (BSA/loose files) and writes it as PNG.
         * [iconPath] is the VFS-normalized path from rec.icon (e.g. "icons/m/misc_shirt_01.dds").
         * [outputPath] is the absolute filesystem path for the output PNG.
         * Safe to call from any thread; does not require a GL context.
         */
        @JvmStatic
        external fun exportIconToPng(iconPath: String, outputPath: String)
    }

    /**
     * Rumble for the PLAYER's own actions (Dec 9 2026). The engine queues an event code when the
     * player swings, lands a hit or a punch, is hurt or takes fall damage
     * (companion-haptics.patch); this drains the queue once a frame. It replaced Alpha3's sound
     * sniffing (polling the last sound's NAME for "swoosh", "body hit", ...), which buzzed for any
     * actor nearby, dropped sounds that played in the same frame, skipped repeats, and read an
     * unguarded native string across threads. Composed only while vibration is on.
     */
    @Composable
    fun HapticWatcher() {
        LaunchedEffect(Unit) {
            while (true) {
                withFrameNanos {
                    val events: IntArray = runCatching { drainCompanionHaptics() }.getOrNull() ?: IntArray(0)
                    // Several in one frame (a swing that lands) would only cut each other off:
                    // play the strongest.
                    var effect: HapticEffect? = null
                    for (code in events) {
                        val e = HAPTIC_EFFECTS[code] ?: continue
                        if (effect == null || e.amplitude > effect.amplitude) effect = e
                    }
                    if (effect != null) vibrateHelper(this@EngineActivity, effect.amplitude, effect.duration)
                }
            }
        }
    }

    override fun getArguments(): Array<String> {
        val commandLineArgs = runBlocking {
            GameFilesPreferences.getARGLine(this@EngineActivity).first() ?: ""
        }

        // Check if command-line arguments are valid
        if (commandLineArgs.isEmpty() || !commandLineArgs.contains("-")) {
            return super.getArguments()
        }

        return try {
            // Construct resource path
            val resourcesPath = "--resources " + Constants.USER_RESOURCES
            val combinedArgs = "$resourcesPath $commandLineArgs"

            // Parse the combined arguments
            val args = arrayListOf<String>()
            combinedArgs.split(" ".toRegex()).forEach {
                if (it.isNotEmpty()) {
                    args.add(it)
                }
            }
            args.toTypedArray()
        } catch (_: Exception) {
            super.getArguments()
        }
    }

    // OpenMW-DS Second screen function.
    private fun startCompanionScreen() {
        // SINGLE SCREEN DEVICE: there is no second screen, so nothing companion-side is set up at
        // all — no host window, no log sink, and none of startCompanionCollectors.
        //
        // Returning here is what makes the profile mean "full Vanilla", and it does so by NOT
        // ACTING rather than by forcing anything: every native DS flag (g_companionDs*) defaults to
        // FALSE = show the native window, and every native HUD flag (g_companionHud*) defaults to
        // TRUE = show the native element, so an engine that is never told anything renders exactly
        // vanilla. The per-element DS/Vanilla preferences are therefore not consulted, not
        // rewritten, and not lost — they are simply never pushed, and come back untouched the
        // moment a two-screen profile is selected again.
        //
        // This is deliberately EARLIER than the "no display available" check below. That check is
        // the accident case (a dual-screen device whose second panel is missing) and still logs an
        // error; this is the case the player chose, and it must not read as a fault. It also has to
        // come before the DisplayManager query, since the point is to stop looking for a screen we
        // have been told does not exist.
        if (DisplayRoles.singleScreen(this)) {
            Log.i(TAG, "Second-screen: SINGLE SCREEN profile — companion not created, full Vanilla")
            return
        }

        // Which display the companion goes on now follows the device display profile — on the
        // default (AYN Thor) profile this resolves to exactly what it always did, the first
        // presentation-capable display. See DisplayRoles.
        val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        Log.d(
            TAG,
            "Second-screen: profile=${DisplayRoles.profile(this)}, " +
                "${dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).size} " +
                "presentation display(s), activity on display ${display?.displayId}"
        )
        val companionDisplay = DisplayRoles.companionDisplay(this)

        if (companionDisplay == null) {
            Log.e(TAG, "Second-screen: NO display available for the companion")
            return
        }

        // Install in-process log sink so COMPANION_* lines go directly to Kotlin.
        runCatching { installCompanionSink() }
            .onFailure { Log.e(TAG, "installCompanionSink failed", it) }

        // TWO possible hosts for the same CompanionScreen composable.
        //
        // A Presentation is the normal one and cannot be used on the SWAPPED arrangement: Android
        // refuses TYPE_PRESENTATION on any display without FLAG_PRESENTATION, which it never sets
        // on the default display. So when swapped the companion is an Activity on that display
        // instead — see CompanionActivity for the full reasoning. Everything after this point is
        // shared, because the difference is only which window the same UI lives in.
        //
        // companionUsesActivity() IS rolesSwapped() for every preset profile (Thor, Retroid,
        // Single); only the Custom profile decides differently, from the target display's
        // FLAG_PRESENTATION. See DisplayRoles.PROFILE_CUSTOM.
        if (DisplayRoles.isCustom(this)) {
            Log.d(
                TAG,
                "Second-screen: CUSTOM game=${DisplayRoles.gameDisplayId(this)} " +
                    "companion=${companionDisplay.displayId} " +
                    "host=${if (DisplayRoles.companionUsesActivity(this)) "activity" else "presentation"}"
            )
        }
        if (DisplayRoles.companionUsesActivity(this)) {
            startCompanionActivity(companionDisplay.displayId)
        } else {
            startCompanionPresentation(companionDisplay)
        }

        startCompanionCollectors()
    }

    /** Companion host for the swapped arrangement: an Activity pinned to [displayId]. */
    private fun startCompanionActivity(displayId: Int) {
        val intent = Intent(this, CompanionActivity::class.java).apply {
            // NEW_TASK is required for a launch onto another display, and singleInstance in the
            // manifest keeps it in a task of its own so it cannot drag the game's task across.
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val options = ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle()
        runCatching { startActivity(intent, options) }
            .onSuccess {
                companionActivityHost = true
                companionHiddenForShrink = false
                CompanionActivity.setVisible(true)
                CompanionActivity.onBackgrounded = { onCompanionBackgrounded() }
                Log.d(TAG, "Second-screen: companion ACTIVITY launched on display $displayId")
            }
            .onFailure { Log.e(TAG, "Second-screen: companion activity launch failed", it) }
    }

    /** Companion host for the default arrangement, unchanged. */
    private fun startCompanionPresentation(companionDisplay: Display) {
        val presentation = Presentation(this, companionDisplay)
        val composeView = ComposeView(presentation.context).apply {
            setContent { CompanionScreen() }
        }

        // Compose needs these owners wired onto the presentation's window decor.
        // EngineActivity is a ComponentActivity (via SDLActivity), so it can serve as all three.
        presentation.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this@EngineActivity)
            decor.setViewTreeViewModelStoreOwner(this@EngineActivity)
            decor.setViewTreeSavedStateRegistryOwner(this@EngineActivity)
        }

        presentation.window?.apply {
            addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
            addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        }

        presentation.setContentView(composeView)
        runCatching {
            presentation.show()
            companionPresentation = presentation
            Log.d(TAG, "Second-screen: companion UI shown on display ${companionDisplay.displayId}")
            // If we happened to launch while already in multi-window, hide it immediately.
            companionHiddenForShrink = false
            updateCompanionForWindowState("startCompanionScreen")
        }.onFailure {
            Log.e(TAG, "Second-screen: show() failed", it)
        }
    }

    /** Everything that is the same for both companion hosts. */
    private fun startCompanionCollectors() {
        // Add/remove a full-screen WindowManager overlay on the companion window
        // when the in-game pause/options menu opens/closes.
        lifecycleScope.launch {
            // Show the options/display-settings overlay for EITHER the in-game pause menu
            // (pauseMenuVisible, from companion.lua) OR the title-screen main menu
            // (titleMenuVisible, native from mainmenu.cpp — lets the player set up before a new game).
            combine(
                GameStateRepository.pauseMenuVisible,
                GameStateRepository.titleMenuVisible
            ) { pause, title -> pause || title }
                .distinctUntilChanged()
                .collect { visible ->
                    if (visible) showPauseOverlay() else hidePauseOverlay()
                }
        }

        // Hide the options overlay while native text entry is active (e.g. renaming a save file).
        // The options panel is a full-screen opaque FLAG_NOT_FOCUSABLE window; if left up it covers
        // the on-screen keyboard (rendered inside CompanionScreen). GONE (not removed) so the menu's
        // state survives; restored to VISIBLE on COMPANION_TEXT_INPUT_CLOSED (textInputRequest null).
        // The DS-settings keyboard is folded in here rather than given a collector of its own: it
        // is drawn by the SAME overlay and needs the same window out of the way. It is also the one
        // case the player raises from INSIDE this menu, so without it the button would appear to do
        // nothing at all — the keyboard would come up behind the panel that launched it.
        lifecycleScope.launch {
            combine(
                GameStateRepository.textInputRequest.map { it != null },
                GameStateRepository.devKeyboardVisible
            ) { textActive, devKeyboard -> textActive || devKeyboard }
                .distinctUntilChanged()
                .collect { keyboardUp ->
                    pauseOverlayView?.visibility = if (keyboardUp) View.GONE else View.VISIBLE
                }
        }

        // Text entry (character name / class name / save name) is handled by the CUSTOM on-screen
        // keyboard rendered inside CompanionScreen (TextInputOverlay), driven directly by
        // GameStateRepository.textInputRequest — NOT the Android IME (which would steal the
        // input-focused display to the bottom screen). Nothing to wire here.

        // Split-conversation mode: show a read-only conversation-history overlay on the
        // TOP screen while a conversation is active AND the Conversation location is SPLIT
        // or TOP (i.e. anything but BOTTOM). Independent of the Hide UI toggle —
        // conversation is always visible when active.
        UiPreferences.init(applicationContext)
        // Interface sounds. Here rather than in CompanionScreen because the options menu — one of
        // the three things that makes these sounds — lives in its OWN window outside that
        // composition, and is reachable from the title screen. EngineActivity hosts both, so this
        // is the one place that covers every surface. Idempotent; synthesis happens off-thread.
        UiSounds.init(applicationContext)

        // Push the "Game cursor" option to native (companionCursorEnabled) so the
        // engine suppresses the top-screen SDL cursor when off. Fires once with the
        // persisted value, then on every toggle.
        // Custom TOUCH layout (no touch on the game screen, e.g. a TV): the cursor is FORCED on,
        // since the game's own Options window can only be driven by a pointer (its D-pad does
        // nothing, even on a real controller), and touch-to-click is forced off below.
        val touchLayoutFlow = snapshotFlow { TouchControls.companionTouchLayout }
        lifecycleScope.launch {
            combine(UiPreferences.gameCursorFlow(), touchLayoutFlow) { on, touch -> on || touch }
                .distinctUntilChanged().collect { enabled ->
                runCatching { setCompanionCursorEnabled(enabled) }
                    .onFailure { Log.e(TAG, "setCompanionCursorEnabled failed", it) }
            }
        }

        // Push the "Touch input" option to native (companionTouchClick) so the SDL event pump
        // turns finger taps into direct clicks in menus. Runtime toggle — gates the injection
        // path, no restart needed. Fires once with the persisted value, then on every toggle.
        lifecycleScope.launch {
            combine(UiPreferences.touchInputFlow(), touchLayoutFlow) { on, touch -> on && !touch }
                .distinctUntilChanged().collect { enabled ->
                runCatching { setCompanionTouchClick(enabled) }
                    .onFailure { Log.e(TAG, "setCompanionTouchClick failed", it) }
            }
        }

        // Push each "Vanilla HUD Elements" On/Off option to native (companionHud*), so the
        // engine hides/shows the corresponding native top-screen HUD element. Fires once with
        // the persisted value, then on every toggle. "Equipped" gates weapon + spell together.
        val hudPushes: List<Pair<String, (Boolean) -> Unit>> = listOf(
            "hud_vitals" to { on: Boolean -> setCompanionHudHms(on) },
            "hud_equipped" to { on: Boolean -> setCompanionHudEquipped(on) },
            "hud_minimap" to { on: Boolean -> setCompanionHudMinimap(on) },
            "hud_effects" to { on: Boolean -> setCompanionHudEffects(on) },
            "hud_crosshair" to { on: Boolean -> setCompanionHudCrosshair(on) },
            "hud_sneak" to { on: Boolean -> setCompanionHudSneak(on) },
            "hud_enemy" to { on: Boolean -> setCompanionHudEnemy(on) },
        )
        hudPushes.forEach { (key, push) ->
            lifecycleScope.launch {
                UiPreferences.hudOnFlow(key).collect { on ->
                    runCatching { push(on) }.onFailure { Log.e(TAG, "setCompanionHud[$key] failed", it) }
                }
            }
        }

        // Controller tooltips is the one HUD element NOT pushed from its raw preference: it is
        // forced On while the active save has no real journal entries, so a new player navigating
        // the native character-creation menus always has the button hints — including under "All
        // DS", which otherwise turns them off. The stored preference is untouched and takes effect
        // the moment the first journal entry lands. See UiPreferences.controllerTooltipsEffectiveFlow.
        lifecycleScope.launch {
            UiPreferences.controllerTooltipsEffectiveFlow().collect { on ->
                runCatching { setCompanionHudControllerTooltips(on) }
                    .onFailure { Log.e(TAG, "setCompanionHud[hud_controller_tooltips] failed", it) }
            }
        }

        // Push the exterior night ambient lift into Lua. Two triggers, and BOTH are needed:
        //   * the pref flow, so moving the slider applies live;
        //   * settingsRequest, because a game LOAD destroys the Lua script and its stored lift —
        //     see GameStateRepository.settingsRequest. Without the second, loading a save quietly
        //     reverted nights to vanilla until the slider was next touched.
        // Sent as a raw luminance value; companion.lua clamps and re-applies to every weather.
        lifecycleScope.launch {
            combine(
                UiPreferences.nightBrightnessFlow(),
                GameStateRepository.settingsRequest
            ) { v, _ -> v }.collect { v ->
                runCatching { sendCompanionCommand("CMP:night_brightness %.4f".format(v)) }
                    .onFailure { Log.e(TAG, "night_brightness push failed", it) }
            }
        }

        // Per-weather DAY ambient floors. Same two triggers and the same reasoning as the night
        // lift above — the value lives in a Lua local, so a LOAD wipes it and settingsRequest is
        // what re-asserts it. One collector per weather: the set is small and fixed, and combining
        // them would re-push every weather whenever any one changed.
        DAY_FLOOR_WEATHERS.forEach { w ->
            lifecycleScope.launch {
                combine(
                    UiPreferences.dayBrightnessFlow(w.weather),
                    GameStateRepository.settingsRequest
                ) { v, _ -> v }.collect { v ->
                    runCatching {
                        sendCompanionCommand("CMP:day_brightness %s|%.4f".format(w.weather, v))
                    }.onFailure { Log.e(TAG, "day_brightness push failed for ${w.weather}", it) }
                }
            }
        }

        // Push the engine's minimum interior brightness (see setMinimumInteriorBrightness). Fires
        // once with the persisted value, then on every slider move. Unlike the HUD pushes this is
        // an ENGINE setting rather than a companion flag, so the engine also persists its own copy
        // to settings.cfg — pushing at startup is what re-asserts our value over that.
        lifecycleScope.launch {
            UiPreferences.interiorBrightnessFlow().collect { v ->
                runCatching { setMinimumInteriorBrightness(v) }
                    .onFailure { Log.e(TAG, "setMinimumInteriorBrightness failed", it) }
            }
        }

        // Push each "Game UI" element's DS/Vanilla mode to native (companionDs*), so the engine
        // suppresses the corresponding native top-screen window when DS is selected. Fires once
        // with the persisted mode, then on every change. DS -> suppress native; VANILLA -> show it.
        val dsPushes: List<Pair<String, (Boolean) -> Unit>> = listOf(
            "game_ui_conversation" to { on: Boolean -> setCompanionDsConversation(on) },
            "game_ui_looting" to { on: Boolean -> setCompanionDsLooting(on) },
            "game_ui_bartering" to { on: Boolean -> setCompanionDsBarter(on) },
            "game_ui_repair" to { on: Boolean -> setCompanionDsRepair(on) },
            "game_ui_travel" to { on: Boolean -> setCompanionDsTravel(on) },
            "game_ui_levelup" to { on: Boolean -> setCompanionDsLevelUp(on) },
            "game_ui_spellmaking" to { on: Boolean -> setCompanionDsSpellmaking(on) },
            "game_ui_enchanting" to { on: Boolean -> setCompanionDsEnchanting(on) },
            "game_ui_alchemy" to { on: Boolean -> setCompanionDsAlchemy(on) },
            // NOTE this only tells native the ELEMENT's mode. The window is suppressed by
            // (element == DS) AND (overlay mounted) — the mount half is sent separately by the
            // overlay itself, so the combined inventory view and the pinned map stay native.
            "game_ui_map" to { on: Boolean -> setCompanionDsMap(on) },
            "game_ui_restwait" to { on: Boolean -> setCompanionDsRestWait(on) },
            "game_ui_crime" to { on: Boolean -> setCompanionDsCrimeAlerts(on) },
            "game_ui_spellbuying" to { on: Boolean -> setCompanionDsSpellBuying(on) },
            "game_ui_training" to { on: Boolean -> setCompanionDsTraining(on) },
        )
        // Gyro aiming: one push carrying all four values, on launch and on every change. The engine
        // starts with gyro OFF until this arrives, whatever settings.cfg says.
        // NEVER on the single-screen layouts (Single Screen, or Custom with no companion): the only
        // control for it is on the companion screen, which they do not have, so a default-on gyro
        // there would be impossible to turn off. Pushing nothing leaves the engine at Off.
        if (!DisplayRoles.singleScreen(this)) lifecycleScope.launch {
            combine(
                UiPreferences.gyroModeFlow(),
                UiPreferences.gyroSensitivityFlow(),
                UiPreferences.gyroInvertXFlow(),
                UiPreferences.gyroInvertYFlow(),
            ) { mode, sensitivity, invertX, invertY ->
                { setCompanionGyro(mode.nativeCode, sensitivity, invertX, invertY) }
            }.collect { push ->
                runCatching { push() }.onFailure { Log.e(TAG, "setCompanionGyro failed", it) }
            }
        }

        dsPushes.forEach { (key, push) ->
            lifecycleScope.launch {
                UiPreferences.gameUiModeFlow(key).collect { mode ->
                    runCatching { push(mode == GameUiMode.DS) }
                        .onFailure { Log.e(TAG, "setCompanionDs[$key] failed", it) }
                }
            }
        }

        lifecycleScope.launch {
            // Whether the top-screen conversation history overlay WANTS to show: a conversation is
            // active, drawn on the top screen (SPLIT/TOP location), and Conversation is DS.
            val wantConversationTop = combine(
                GameStateRepository.dialogueNpcName,
                GameStateRepository.dialogueHistory,
                GameStateRepository.dialogueTopics,
                GameStateRepository.dialogueServices,
                GameStateRepository.dialogueChoices,
            ) { npc, hist, topics, services, choices ->
                npc.isNotEmpty() || hist.isNotEmpty() || topics.isNotEmpty() ||
                    services.isNotEmpty() || choices.isNotEmpty()
            }.combine(UiPreferences.conversationLocationFlow()) { active, loc ->
                active && loc != ConversationLocation.BOTTOM
            }.combine(UiPreferences.gameUiModeFlow("game_ui_conversation")) { show, mode ->
                // Suppress the top-screen conversation overlay entirely when conversation is Vanilla.
                show && mode == GameUiMode.DS
            }

            // The top-screen conversation overlay is a panel sub-window on Display 0 that layers ABOVE
            // the OpenMW MyGUI surface, so it covers ANY Vanilla native service window (barter/repair/
            // travel/…) pushed over the conversation. Track whether any such native window is open so
            // the overlay steps aside; it reappears when the window closes (its session clears via the
            // matching COMPANION_*_CLOSED) if the conversation is still active. The SAME signal also
            // narrows the controller-nav gate below (see anyServiceVanillaUpFlow / the navActive block).
            val anyServiceVanillaUp = anyServiceVanillaUpFlow()

            // Also step aside for a DS barter drawn on the TOP screen (SPLIT): its two shelf/grid
            // panels sit as separate boxes with a transparent center gap that would otherwise reveal
            // the conversation history behind them. Reappears when the barter session clears
            // (COMPANION_BARTER_CLOSED → back to the conversation).
            val barterTopActive = combine(
                GameStateRepository.barterSession,
                UiPreferences.gameUiModeFlow("game_ui_bartering"),
                UiPreferences.barterLocationFlow(),
            ) { session, mode, loc ->
                session != null && mode == GameUiMode.DS && loc == ScreenLocation.SPLIT
            }

            // And for a DS ENCHANTING session, for the same reason plus a sharper one: enchanting is
            // a dialogue SERVICE, so it is always entered from a conversation and its top-screen
            // panel is bottom-anchored in exactly the space the conversation history box occupies.
            // Unlike barter there is no location option to check — the enchanting top half is drawn
            // whenever the element is DS. Reappears when the session clears
            // (COMPANION_ENCHANTING_CLOSED → back to the conversation).
            val enchantTopActive = combine(
                GameStateRepository.enchantSession,
                UiPreferences.gameUiModeFlow("game_ui_enchanting"),
            ) { session, mode -> session != null && mode == GameUiMode.DS }
            // Spellmaking is the same case as enchanting, for the same reason: a dialogue SERVICE,
            // always entered from a conversation, with a bottom-anchored top panel that lands in
            // exactly the space the conversation history box occupies.
            val spellmakingTopActive = combine(
                GameStateRepository.spellmakingSession,
                UiPreferences.gameUiModeFlow("game_ui_spellmaking"),
            ) { session, mode -> session != null && mode == GameUiMode.DS }

            combine(
                wantConversationTop, anyServiceVanillaUp, barterTopActive, enchantTopActive,
                spellmakingTopActive
            ) { show, serviceUp, barterTop, enchantTop, spellmakingTop ->
                show && !serviceUp && !barterTop && !enchantTop && !spellmakingTop
            }.distinctUntilChanged().collect { show ->
                if (show) showConversationTopOverlay() else hideConversationTopOverlay()
            }
        }

        // Top-screen combat-target health overlay: shown while a combat target exists AND the
        // "Target health" Screen Layout option routes it to the TOP screen. Reuses state.target as
        // the show/hide trigger (it naturally goes null on combat end / pause / conversation).
        lifecycleScope.launch {
            GameStateRepository.state
                .map { it.target != null }
                .distinctUntilChanged()
                .combine(UiPreferences.targetHealthLocationFlow()) { hasTarget, loc ->
                    hasTarget && loc == TargetHealthLocation.TOP
                }
                .distinctUntilChanged()
                .collect { show ->
                    if (show) showCombatTargetTopOverlay() else hideCombatTargetTopOverlay()
                }
        }

        // Top-screen player-status-in-combat overlay: shown while a combat target exists AND the
        // "Player status in combat" option is On. Independent of the target-health overlay above.
        lifecycleScope.launch {
            GameStateRepository.state
                .map { it.target != null }
                .distinctUntilChanged()
                .combine(UiPreferences.playerCombatFlow()) { hasTarget, on ->
                    hasTarget && on
                }
                .distinctUntilChanged()
                .collect { show ->
                    if (show) showPlayerCombatTopOverlay() else hidePlayerCombatTopOverlay()
                }
        }

        // FPS counter / frametime graph. Purely preference-driven — unlike every other top-screen
        // overlay it has no game-state term, because a diagnostic that only appears in combat or a
        // conversation would be useless for the thing it diagnoses.
        lifecycleScope.launch {
            // No distinctUntilChanged: a StateFlow already conflates, and applying it is a
            // deprecation error in this Kotlin/coroutines version.
            UiPreferences.fpsOverlayFlow()
                .collect { show ->
                    if (show) showFpsTopOverlay() else hideFpsTopOverlay()
                }
        }

        // Top-screen live preview of a manual journal entry being typed on the bottom screen.
        // Non-interactive (FLAG_NOT_TOUCHABLE), so all touch still reaches the game while the
        // bottom-screen keyboard does the input. No Screen Layout option gates this: the preview is
        // the point of writing on the top screen, not a routable element.
        lifecycleScope.launch {
            GameStateRepository.manualJournalDraft
                .map { it != null }
                .distinctUntilChanged()
                .collect { show ->
                    if (show) showManualJournalTopOverlay() else hideManualJournalTopOverlay()
                }
        }

        // Top-screen level-up flavour + class image: shown while a level-up session is live AND
        // Level up is DS. Non-interactive; the attribute grid and every control stay on the bottom
        // screen. The session flow is nulled by COMPANION_LEVELUP_CLOSED, which the Lua close edge
        // emits for every exit path, so this can't be left stranded after the commit.
        lifecycleScope.launch {
            combine(
                GameStateRepository.levelUpSession,
                UiPreferences.gameUiModeFlow("game_ui_levelup"),
            ) { session, mode -> session != null && mode == GameUiMode.DS }
                .distinctUntilChanged()
                .collect { show -> if (show) showLevelUpTopOverlay() else hideLevelUpTopOverlay() }
        }

        // Top-screen ALCHEMY half: the potion name, the four apparatus slots and the created-effects
        // preview, shown while an alchemy session is live AND Alchemy is DS. Unlike the other
        // top-screen overlays this one is the D-PAD half of the screen — it consumes NavEvents for
        // its own focus loop — but the window itself is still non-touchable and non-focusable, so it
        // never takes input away from the game. The session flow is nulled by COMPANION_ALCHEMY_CLOSED,
        // which the native window emits from every close path (exit / Cancel / onClose), so it cannot
        // be left stranded.
        lifecycleScope.launch {
            combine(
                GameStateRepository.alchemySession,
                UiPreferences.gameUiModeFlow("game_ui_alchemy"),
            ) { session, mode -> session != null && mode == GameUiMode.DS }
                .distinctUntilChanged()
                .collect { show -> if (show) showAlchemyTopOverlay() else hideAlchemyTopOverlay() }
        }

        // Top-screen ENCHANTING half: the name field, the Enchantment/Cast Cost/Charge stat column
        // and the live effects readout, shown while an enchanting session is live AND Enchanting is
        // DS. INTERACTIVE like alchemy's — the name field raises the bottom screen's keyboard and an
        // effect row opens the editor down there. The session flow is nulled by
        // COMPANION_ENCHANTING_CLOSED, which the native window emits from EVERY close path (exit /
        // Cancel / onClose / onReferenceUnavailable / both removeGuiMode paths inside Buy), so it
        // cannot be left stranded.
        lifecycleScope.launch {
            combine(
                GameStateRepository.enchantSession,
                UiPreferences.gameUiModeFlow("game_ui_enchanting"),
            ) { session, mode -> session != null && mode == GameUiMode.DS }
                .distinctUntilChanged()
                .collect { show -> if (show) showEnchantingTopOverlay() else hideEnchantingTopOverlay() }
        }

        // TOP-screen DS spellmaking half. Same shape as the enchanting one above: the session flow
        // is cleared from every close path (Cancel / onClose / exit / onReferenceUnavailable / the
        // successful Buy), so it cannot be left stranded.
        lifecycleScope.launch {
            combine(
                GameStateRepository.spellmakingSession,
                UiPreferences.gameUiModeFlow("game_ui_spellmaking"),
            ) { session, mode -> session != null && mode == GameUiMode.DS }
                .distinctUntilChanged()
                .collect { show -> if (show) showSpellmakingTopOverlay() else hideSpellmakingTopOverlay() }
        }

        // TOP-screen DS map. Shown while the in-game map view is open AND the Map element is DS.
        // The map is the display half; the bottom screen carries the toggle, zoom and note UI.
        // INTERACTIVE, and it has to be — this is the surface pinch-to-zoom and drag-to-pan act on,
        // which is the whole reason the DS map exists rather than a restyled native window: OpenMW
        // discards every touch and gesture event before MyGUI sees them, so the native map could
        // never have had real multi-touch.
        lifecycleScope.launch {
            combine(
                GameStateRepository.mapModeOpen,
                UiPreferences.gameUiModeFlow("game_ui_map"),
            ) { open, mode -> open && mode == GameUiMode.DS }
                .distinctUntilChanged()
                .collect { show -> if (show) showMapDsTopOverlay() else hideMapDsTopOverlay() }
        }

        // Top-screen INTERACTIVE looting grids: shown while a container session is active AND
        // Looting is routed to SPLIT AND the Looting element is DS (companion draws it). The
        // bottom screen shows only the terminal controls (LootingControlsOnly).
        lifecycleScope.launch {
            combine(
                GameStateRepository.containerSession,
                UiPreferences.lootingLocationFlow(),
                UiPreferences.gameUiModeFlow("game_ui_looting"),
            ) { session, loc, mode ->
                session != null && loc == ScreenLocation.SPLIT && mode == GameUiMode.DS
            }.distinctUntilChanged().collect { show ->
                if (show) showLootingTopOverlay() else hideLootingTopOverlay()
            }
        }

        // Top-screen INTERACTIVE persuasion popup: shown while the persuasion popup is open AND the
        // Persuasion location is TOP AND the Persuasion element is DS. The BOTTOM location is hosted
        // in CompanionScreen instead. Reset paths on the repo flow (Cancel / conversation-close / NPC
        // change) tear the window down; the shared flow drives both host locations symmetrically.
        lifecycleScope.launch {
            combine(
                GameStateRepository.persuasionVisible,
                UiPreferences.persuasionLocationFlow(),
                UiPreferences.gameUiModeFlow("game_ui_persuasion"),
            ) { visible, loc, mode ->
                visible && loc == PersuasionLocation.TOP && mode == GameUiMode.DS
            }.distinctUntilChanged().collect { show ->
                if (show) showPersuasionTopOverlay() else hidePersuasionTopOverlay()
            }
        }

        // Top-screen INTERACTIVE barter grids: shown while a barter session is active AND Bartering
        // is routed to SPLIT AND the Bartering element is DS. The bottom screen shows only the gold
        // bar + Offer/Cancel (BarterControlsOnly).
        lifecycleScope.launch {
            combine(
                GameStateRepository.barterSession,
                UiPreferences.barterLocationFlow(),
                UiPreferences.gameUiModeFlow("game_ui_bartering"),
            ) { session, loc, mode ->
                session != null && loc == ScreenLocation.SPLIT && mode == GameUiMode.DS
            }.distinctUntilChanged().collect { show ->
                if (show) showBarterTopOverlay() else hideBarterTopOverlay()
            }
        }

        // Controller-nav interception gate: push setCompanionNavActive(true) while ANY DS overlay is
        // visible so native re-emits the controller as COMPANION_NAV_* (companion-controller-nav.
        // patch) for the bottom-screen UI instead of driving the hidden native window. Each overlay
        // contributes "its session is visible AND that element is in DS mode"; the dialogue term also
        // covers its persuasion/choices popups (same conversation surface). Gated off during the
        // pause/title menu so our nav never competes with the native pause-menu D-pad. Later phases
        // add their focus handling to the Compose side; this set already routes the signals to them.
        lifecycleScope.launch {
            val dialogueNav = combine(
                GameStateRepository.dialogueNpcName,
                GameStateRepository.dialogueHistory,
                GameStateRepository.dialogueTopics,
                GameStateRepository.dialogueServices,
                GameStateRepository.dialogueChoices,
            ) { npc, hist, topics, services, choices ->
                npc.isNotEmpty() || hist.isNotEmpty() || topics.isNotEmpty() ||
                    services.isNotEmpty() || choices.isNotEmpty()
            }.combine(UiPreferences.gameUiModeFlow("game_ui_conversation")) { active, mode ->
                active && mode == GameUiMode.DS
            }
            // "session present AND element is DS" for the single-session overlays.
            fun sessionNav(session: Flow<Any?>, key: String): Flow<Boolean> =
                session.combine(UiPreferences.gameUiModeFlow(key)) { s, mode ->
                    s != null && mode == GameUiMode.DS
                }
            val lootingNav = sessionNav(GameStateRepository.containerSession, "game_ui_looting")
            val barterNav = sessionNav(GameStateRepository.barterSession, "game_ui_bartering")
            val travelNav = sessionNav(GameStateRepository.travelSession, "game_ui_travel")
            val repairNav = sessionNav(GameStateRepository.repairSession, "game_ui_repair")
            val restWaitNav = sessionNav(GameStateRepository.sleepSession, "game_ui_restwait")
            val trainingNav = sessionNav(GameStateRepository.trainingSession, "game_ui_training")
            val spellBuyingNav = sessionNav(GameStateRepository.spellBuyingSession, "game_ui_spellbuying")
            // Alchemy needs the gate too: its TOP-screen half owns a D-pad focus loop, so the
            // controller must be re-emitted as COMPANION_NAV_* rather than driving the hidden
            // native AlchemyWindow.
            val alchemyNav = sessionNav(GameStateRepository.alchemySession, "game_ui_alchemy")
            // Enchanting needs the gate for the same reason as the rest: the native window is
            // hidden in DS mode, so leaving the controller on it would drive a window nobody can
            // see (and B would pop the mode out from under the DS screen).
            val enchantNav = sessionNav(GameStateRepository.enchantSession, "game_ui_enchanting")
            // Spellmaking shares the effect editor with enchanting, so it needs the same gate for
            // the same reason: the native window is hidden in DS mode.
            val spellmakingNav = sessionNav(GameStateRepository.spellmakingSession, "game_ui_spellmaking")
            // The DS map replaces a window that is normally controller-navigable, so the same gate
            // applies: while it is up the controller must be re-emitted as COMPANION_NAV_* rather
            // than driving the hidden native map.
            val mapNav = GameStateRepository.mapModeOpen
                .combine(UiPreferences.gameUiModeFlow("game_ui_map")) { open, mode ->
                    open && mode == GameUiMode.DS
                }

            combine(
                listOf(
                    dialogueNav, lootingNav, barterNav, travelNav, repairNav, restWaitNav,
                    trainingNav, spellBuyingNav, alchemyNav, enchantNav, spellmakingNav, mapNav
                )
            ) { arr ->
                arr.any { it }
            }.combine(GameStateRepository.pauseMenuVisible) { anyOverlay, paused ->
                anyOverlay && !paused
            }.combine(GameStateRepository.titleMenuVisible) { active, title ->
                active && !title
            // A Vanilla native service window layered over a DS conversation is the only surface on
            // screen and needs NATIVE controller input, but the DS-conversation term above keeps
            // navActive true — which makes the controller-nav patch swallow EVERY input (R3 item-info,
            // A/X/Y, D-pad, L1/R1, sticks) as COMPANION_NAV_*, so the native window gets nothing. Force
            // navActive false whenever such a window is up; it returns to true when the window closes
            // and the DS conversation is still active. (Vanilla-service terms only fire in Vanilla mode,
            // so DS overlays — incl. DS barter/repair — are unaffected: their own nav term stays true.)
            }.combine(anyServiceVanillaUpFlow()) { active, serviceUp ->
                active && !serviceUp
            }.distinctUntilChanged().collect { active ->
                runCatching { setCompanionNavActive(active) }
                // FIX 1 — input state leak: on overlay close (true->false) the stick-release event was
                // swallowed while the overlay was up, leaving the engine's movement/look axes stuck at
                // their held value. Ask native to inject a neutral stick reset so the player stops.
                if (!active) runCatching { companionResetAxes() }
            }
        }
    }

    /**
     * True while ANY Vanilla native service window is currently open — barter / repair / travel
     * (session flows) plus spell-buying / training / spellmaking / enchanting (bare open flags),
     * each gated on its element being Vanilla. Sessions/flags are emitted regardless of DS/Vanilla;
     * the mode gate is what distinguishes "native window on the top screen" from "companion overlay
     * on the bottom". Such a window is layered ABOVE the OpenMW MyGUI surface over a (possibly still
     * active) DS conversation, and is the only thing on screen needing input — so it drives BOTH the
     * top-screen conversation overlay step-aside AND the controller-nav gate (a Vanilla service window
     * over a DS conversation must get NATIVE controller input, not COMPANION_NAV_*, so navActive must
     * go false). Rebuilt per collector (cold flows); both collectors observe identical state.
     */
    private fun anyServiceVanillaUpFlow(): Flow<Boolean> {
        fun serviceOpenVanilla(open: kotlinx.coroutines.flow.StateFlow<Boolean>, key: String) =
            open.combine(UiPreferences.gameUiModeFlow(key)) { isOpen, mode ->
                isOpen && mode == GameUiMode.VANILLA
            }
        val nativeServiceVanillaUp = combine(
            GameStateRepository.barterSession,
            GameStateRepository.repairSession,
            GameStateRepository.travelSession,
            UiPreferences.gameUiModeFlow("game_ui_bartering"),
            UiPreferences.gameUiModeFlow("game_ui_repair"),
        ) { barter, repair, travel, barterMode, repairMode ->
            Triple(
                barter != null && barterMode == GameUiMode.VANILLA,
                repair != null && repairMode == GameUiMode.VANILLA,
                travel != null,
            )
        }.combine(UiPreferences.gameUiModeFlow("game_ui_travel")) { (barterUp, repairUp, travelPresent), travelMode ->
            barterUp || repairUp || (travelPresent && travelMode == GameUiMode.VANILLA)
        }
        val extraServiceVanillaUp = combine(
            serviceOpenVanilla(GameStateRepository.spellBuyingWindowOpen, "game_ui_spellbuying"),
            serviceOpenVanilla(GameStateRepository.trainingWindowOpen, "game_ui_training"),
            serviceOpenVanilla(GameStateRepository.spellmakingWindowOpen, "game_ui_spellmaking"),
            serviceOpenVanilla(GameStateRepository.enchantingWindowOpen, "game_ui_enchanting"),
            // Native persuasion modal, when persuasion is Vanilla — step the conversation overlay aside
            // (it would otherwise cover the top-screen modal) and free the controller for it.
            serviceOpenVanilla(GameStateRepository.persuasionWindowOpen, "game_ui_persuasion"),
        ) { spellBuy, train, spellMake, enchant, persuade -> spellBuy || train || spellMake || enchant || persuade }
        return nativeServiceVanillaUp.combine(extraServiceVanillaUp) { base, extra -> base || extra }
    }

    private fun showConversationTopOverlay() {
        if (conversationTopView != null) return
        // The top-screen overlay lives in THIS activity's own window (Display 0), unlike the
        // pause overlay which lives in the bottom-screen Presentation. Same TYPE_APPLICATION_
        // PANEL technique. FLAG_NOT_FOCUSABLE + FLAG_NOT_TOUCH_MODAL keep it from stealing focus
        // from the game; FLAG_NOT_TOUCHABLE is deliberately omitted so the history panel can
        // receive touch for scrolling (game-area touches above the panel still reach OpenMW).
        // The window token is null until the decor is attached — defer via post.
        val decor = window.decorView
        decor.post {
            if (conversationTopView != null) return@post
            val token = decor.windowToken ?: return@post
            val overlay = ComposeView(this).apply {
                setViewTreeLifecycleOwner(this@EngineActivity)
                setViewTreeViewModelStoreOwner(this@EngineActivity)
                setViewTreeSavedStateRegistryOwner(this@EngineActivity)
                setContent { ProvideTopPanelOpacity { ConversationHistoryOverlay() } }
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply { this.token = token }
            runCatching { windowManager.addView(overlay, lp) }
                .onSuccess { conversationTopView = overlay }
                .onFailure { Log.e(TAG, "CONVERSATION TOP: addView failed", it) }
        }
    }

    private fun hideConversationTopOverlay() {
        val overlay = conversationTopView ?: return
        runCatching { windowManager.removeView(overlay) }
        conversationTopView = null
    }

    /**
     * Adds a NON-INTERACTIVE Compose overlay to THIS activity's own window (Display 0 / top screen)
     * as a TYPE_APPLICATION_PANEL sub-window layered above the OpenMW GL surface. Same technique as
     * [showConversationTopOverlay] but with FLAG_NOT_TOUCHABLE so all touch passes through to the
     * game (the combat overlays are read-only). The window token is null until the decor attaches —
     * defer via post. [alreadyShown] short-circuits if the overlay is already up; on success the new
     * view is handed back via [onAdded] so the caller can store it.
     */
    private fun showTopScreenOverlay(
        alreadyShown: () -> Boolean,
        onAdded: (View) -> Unit,
        content: @Composable () -> Unit,
    ) {
        if (alreadyShown()) return
        val decor = window.decorView
        decor.post {
            if (alreadyShown()) return@post
            val token = decor.windowToken ?: return@post
            val overlay = ComposeView(this).apply {
                setViewTreeLifecycleOwner(this@EngineActivity)
                setViewTreeViewModelStoreOwner(this@EngineActivity)
                setViewTreeSavedStateRegistryOwner(this@EngineActivity)
                setContent { content() }
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply { this.token = token }
            runCatching { windowManager.addView(overlay, lp) }
                .onSuccess { onAdded(overlay) }
                .onFailure { Log.e(TAG, "TOP OVERLAY: addView failed", it) }
        }
    }

    private fun showCombatTargetTopOverlay() = showTopScreenOverlay(
        alreadyShown = { combatTargetTopView != null },
        onAdded = { combatTargetTopView = it },
    ) { ProvideTopPanelOpacity { CombatTargetTopOverlay() } }

    private fun hideCombatTargetTopOverlay() {
        val overlay = combatTargetTopView ?: return
        runCatching { windowManager.removeView(overlay) }
        combatTargetTopView = null
    }

    private fun showFpsTopOverlay() = showTopScreenOverlay(
        alreadyShown = { fpsTopView != null },
        onAdded = { fpsTopView = it },
    ) { ProvideTopPanelOpacity { FpsTopOverlay() } }

    private fun hideFpsTopOverlay() {
        val overlay = fpsTopView ?: return
        runCatching { windowManager.removeView(overlay) }
        fpsTopView = null
    }

    private fun showPlayerCombatTopOverlay() = showTopScreenOverlay(
        alreadyShown = { playerCombatTopView != null },
        onAdded = { playerCombatTopView = it },
    ) { ProvideTopPanelOpacity { PlayerCombatTopOverlay() } }

    private fun hidePlayerCombatTopOverlay() {
        val overlay = playerCombatTopView ?: return
        runCatching { windowManager.removeView(overlay) }
        playerCombatTopView = null
    }

    private fun showLevelUpTopOverlay() = showTopScreenOverlay(
        alreadyShown = { levelUpTopView != null },
        onAdded = { levelUpTopView = it },
    ) { ProvideTopPanelOpacity { LevelUpTopOverlay() } }

    private fun hideLevelUpTopOverlay() {
        val overlay = levelUpTopView ?: return
        runCatching { windowManager.removeView(overlay) }
        levelUpTopView = null
    }

    // INTERACTIVE (touchable), unlike the other top-screen overlays: the alchemy left column is a
    // real control surface, so the name field and apparatus slots answer to a TAP as well as to A on
    // the D-pad. Still FLAG_NOT_FOCUSABLE, so the controller keeps arriving as COMPANION_NAV_*
    // through the usual gate rather than being taken by this window. It is MATCH_PARENT and so
    // swallows top-screen touch while it is up, which is harmless here — GM_Alchemy pauses the game.
    private fun showAlchemyTopOverlay() = showInteractiveTopScreenOverlay(
        alreadyShown = { alchemyTopView != null },
        onAdded = { alchemyTopView = it },
    ) { ProvideTopPanelOpacity { AlchemyTopOverlay() } }

    private fun hideAlchemyTopOverlay() {
        val overlay = alchemyTopView ?: return
        runCatching { windowManager.removeView(overlay) }
        alchemyTopView = null
    }

    // INTERACTIVE for the same reason as the alchemy one: the name field and the effect rows are a
    // real control surface, so they answer to a TAP. Still FLAG_NOT_FOCUSABLE, so the controller
    // keeps arriving as COMPANION_NAV_* rather than being taken by this window.
    private fun showEnchantingTopOverlay() = showInteractiveTopScreenOverlay(
        alreadyShown = { enchantingTopView != null },
        onAdded = { enchantingTopView = it },
    ) { ProvideTopPanelOpacity { EnchantingTopOverlay() } }

    private fun hideEnchantingTopOverlay() {
        val overlay = enchantingTopView ?: return
        runCatching { windowManager.removeView(overlay) }
        enchantingTopView = null
    }

    // INTERACTIVE for the same reason as the enchanting one: the name field and the effect rows are
    // a real control surface, so they answer to a TAP.
    private fun showSpellmakingTopOverlay() = showInteractiveTopScreenOverlay(
        alreadyShown = { spellmakingTopView != null },
        onAdded = { spellmakingTopView = it },
    ) { ProvideTopPanelOpacity { SpellmakingTopOverlay() } }

    private fun hideSpellmakingTopOverlay() {
        val overlay = spellmakingTopView ?: return
        runCatching { windowManager.removeView(overlay) }
        spellmakingTopView = null
    }

    private fun showMapDsTopOverlay() = showInteractiveTopScreenOverlay(
        alreadyShown = { mapDsTopView != null },
        onAdded = { mapDsTopView = it },
    ) { ProvideTopPanelOpacity { MapDsTopOverlay() } }

    private fun hideMapDsTopOverlay() {
        val overlay = mapDsTopView ?: return
        runCatching { windowManager.removeView(overlay) }
        mapDsTopView = null
    }

    private fun showManualJournalTopOverlay() = showTopScreenOverlay(
        alreadyShown = { manualJournalTopView != null },
        onAdded = { manualJournalTopView = it },
    ) { ProvideTopPanelOpacity { ManualJournalDraftTopOverlay() } }

    private fun hideManualJournalTopOverlay() {
        val overlay = manualJournalTopView ?: return
        runCatching { windowManager.removeView(overlay) }
        manualJournalTopView = null
    }

    /**
     * Adds an INTERACTIVE Compose overlay to THIS activity's own window (Display 0 / top screen)
     * as a TYPE_APPLICATION_PANEL sub-window layered above the OpenMW GL surface. Same as
     * [showTopScreenOverlay] but FLAG_NOT_TOUCHABLE is OMITTED so touch reaches the Compose UI
     * (icon taps, long-press, horizontal scroll) — matching [showConversationTopOverlay]. Used by
     * the SPLIT looting/bartering grids. Token is null until the decor attaches — defer via post.
     */
    private fun showInteractiveTopScreenOverlay(
        alreadyShown: () -> Boolean,
        onAdded: (View) -> Unit,
        content: @Composable () -> Unit,
    ) {
        if (alreadyShown()) return
        val decor = window.decorView
        decor.post {
            if (alreadyShown()) return@post
            val token = decor.windowToken ?: return@post
            val overlay = ComposeView(this).apply {
                setViewTreeLifecycleOwner(this@EngineActivity)
                setViewTreeViewModelStoreOwner(this@EngineActivity)
                setViewTreeSavedStateRegistryOwner(this@EngineActivity)
                setContent { content() }
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply { this.token = token }
            runCatching { windowManager.addView(overlay, lp) }
                .onSuccess { onAdded(overlay) }
                .onFailure { Log.e(TAG, "INTERACTIVE TOP OVERLAY: addView failed", it) }
        }
    }

    private fun showLootingTopOverlay() = showInteractiveTopScreenOverlay(
        alreadyShown = { lootingTopView != null },
        onAdded = { lootingTopView = it },
    ) { ProvideTopPanelOpacity { LootingTopOverlay() } }

    private fun hideLootingTopOverlay() {
        val overlay = lootingTopView ?: return
        runCatching { windowManager.removeView(overlay) }
        lootingTopView = null
    }

    private fun showPersuasionTopOverlay() = showInteractiveTopScreenOverlay(
        alreadyShown = { persuasionTopView != null },
        onAdded = { persuasionTopView = it },
    ) { ProvideTopPanelOpacity { PersuasionTopOverlay() } }

    private fun hidePersuasionTopOverlay() {
        val overlay = persuasionTopView ?: return
        runCatching { windowManager.removeView(overlay) }
        persuasionTopView = null
    }

    private fun showBarterTopOverlay() = showInteractiveTopScreenOverlay(
        alreadyShown = { barterTopView != null },
        onAdded = { barterTopView = it },
    ) { ProvideTopPanelOpacity { BarterTopOverlay() } }

    private fun hideBarterTopOverlay() {
        val overlay = barterTopView ?: return
        runCatching { windowManager.removeView(overlay) }
        barterTopView = null
    }

    /**
     * The window the companion is currently living in, whichever host is in use — the Presentation
     * on the default arrangement, the CompanionActivity on the swapped one.
     *
     * The pause/options overlay is the ONE part of the companion that is a separate window rather
     * than part of CompanionScreen's composition, so it is the only thing that has to know which
     * host it is attaching to. Everything else in the companion rides inside that composition and
     * is identical either way.
     */
    private fun companionHostWindow(): android.view.Window? =
        companionPresentation?.window ?: CompanionActivity.instance?.window

    private fun showPauseOverlay() {
        if (pauseOverlayView != null) return
        val hostWindow = companionHostWindow() ?: return
        val wm = hostWindow.windowManager ?: return
        val decor = hostWindow.decorView ?: return
        val hostContext = hostWindow.context
        decor.post {
            if (pauseOverlayView != null) return@post
            val token = decor.windowToken ?: return@post
            val touchLayout = CompanionActivity.instance != null && TouchControls.companionTouchLayout
            val overlay = ComposeView(hostContext).apply {
                setViewTreeLifecycleOwner(this@EngineActivity)
                setViewTreeViewModelStoreOwner(this@EngineActivity)
                setViewTreeSavedStateRegistryOwner(this@EngineActivity)
                setContent {
                    // This window is on the Presentation (bottom screen) but OUTSIDE
                    // CompanionScreen's composition, so the companion's own adaptive-dim layer
                    // cannot reach it — without this the options menu stayed at full brightness
                    // while the screen around it dimmed. Deliberately NOT wrapped in
                    // ProvideTopPanelOpacity: that is the TOP-screen environment, and this panel is
                    // on the bottom one. (It used to be excluded from the game font as well; since
                    // Aug 21 2026 OptionsMenuOverlay provides that for itself, so the only thing
                    // being avoided here is the top-screen opacity local.)
                    // Custom touch layout: the same scaling as the companion it sits over.
                    ScaledCompanion(touchLayout) { AdaptiveDimmedWindow { OptionsMenuOverlay() } }
                }
            }
            // Custom touch layout: cover only the companion's box, never the side controls (a
            // full-window panel would swallow every touch on them, Menu included).
            val frame = if (touchLayout && decor.width > 0 && decor.height > 0) {
                CompanionFrame.rect(decor.width, decor.height)
            } else null
            val lp = WindowManager.LayoutParams(
                frame?.width() ?: WindowManager.LayoutParams.MATCH_PARENT,
                frame?.height() ?: WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            ).apply {
                this.token = token
                if (frame != null) {
                    gravity = Gravity.TOP or Gravity.START
                    x = frame.left
                    y = frame.top
                }
            }
            runCatching { wm.addView(overlay, lp) }
                .onSuccess {
                    pauseOverlayView = overlay
                    // If a text field is already focused when the menu (re)opens, start hidden so we
                    // don't cover the keyboard; the textInputRequest collector restores it on close.
                    if (GameStateRepository.textInputRequest.value != null)
                        overlay.visibility = View.GONE
                }
                .onFailure { Log.e(TAG, "PAUSE POC: addView failed", it) }
        }
    }

    private fun hidePauseOverlay() {
        val overlay = pauseOverlayView ?: return
        runCatching { companionHostWindow()?.windowManager?.removeView(overlay) }
        pauseOverlayView = null
    }

}

@SuppressLint("CoroutineCreationDuringComposition")
@Composable
fun AutoMouseModeComposable() {
    var isMouseShown by remember { mutableIntStateOf(SDLActivity.isMouseShown()) }
    // Launch a Choreographer callback to update isMouseShown in real-time
    DisposableEffect(Unit) {
        val choreographer = Choreographer.getInstance()
        val frameCallback = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                isMouseShown = SDLActivity.isMouseShown()
                isCursorVisible = isMouseShown
                choreographer.postFrameCallback(this)
            }
        }
        choreographer.postFrameCallback(frameCallback)

        onDispose {
            choreographer.removeFrameCallback(frameCallback)
        }
    }
}

@Composable
fun Buttons(context: Context, containerWidth: Float, containerHeight: Float) {
    val buttonStates by UIStateManager.buttonStates.collectAsState()

    buttonStates.values
        .filter { it.id !in listOf(99, 98, 101, 201) }
        .forEach { button ->
            ResizableDraggableButton(
                context = context,
                id = button.id,
                keyCode = button.keyCode,
                containerWidth = containerWidth,
                containerHeight = containerHeight,
                onDelete = {
                    UIStateManager.removeButtonState(button.id, containerWidth, containerHeight)
                }
            )
        }
}

fun showSystemBars(activity: Activity) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        activity.window.insetsController?.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
    } else {
        @Suppress("DEPRECATION")
        activity.window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
    }
}


fun hideSystemBars(activity: Activity) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        activity.window.insetsController?.let {
            it.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    } else {
        @Suppress("DEPRECATION")
        activity.window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }
}

fun enableScreenStayOn(activity: Activity) {
    activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
}

fun disableScreenStayOn(activity: Activity) {
    activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
}
