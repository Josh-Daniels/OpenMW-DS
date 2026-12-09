package org.openmw.ui.controls

import android.content.res.Configuration
import android.graphics.Rect
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import org.openmw.utils.GameFilesPreferences
import org.openmw.ui.view.currentDeviceRealSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.libsdl.app.SDLActivity
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The CUSTOM profile's TOUCH layout for the companion screen (Dec 2026), for a player with no
 * controller: e.g. the game on a TV and the companion on a phone (GitHub report). The companion is
 * shrunk to the middle of its screen, keeping the AYN Thor bottom screen's shape, and the space
 * either side holds a movement stick, a look stick and the main action buttons.
 *
 * Chosen by [TouchControls.companionTouchLayout] (the launcher's "Touch controls" setting, shown
 * under Custom too). Hosted by `CompanionActivity`, which puts the companion in its OWN ComposeView
 * at [CompanionFrame.rect] so the companion's `boundsInRoot` anchors (item info popups) stay
 * relative to the companion rather than to the whole screen.
 *
 * Inputs go straight into SDL through the same static entry points the Single Screen controls use
 * (`onNativeKeyDown/Up` and relative `onNativeMouse`), so they reach the game from this other
 * display regardless of window focus. Keys are OpenMW's keyboard defaults: Esc menu, Space activate,
 * E jump, Ctrl sneak, F weapon, R magic, left mouse attack, W/A/S/D movement.
 */
object CompanionFrame {
    /** The Thor bottom panel the companion was laid out for. */
    private const val DESIGN_W_PX = 1240f
    private const val DESIGN_H_PX = 1080f
    private const val DESIGN_DENSITY = 369f / 160f

    /** The companion's design size in dp (about 538 x 468). */
    const val DESIGN_W_DP = DESIGN_W_PX / DESIGN_DENSITY
    const val DESIGN_H_DP = DESIGN_H_PX / DESIGN_DENSITY

    /** Each side panel keeps at least this share of the screen width for the controls. */
    private const val MIN_SIDE_FRACTION = 0.15f

    /**
     * Where the companion sits on a [width] x [height] window: as tall as the window, the Thor's
     * aspect, centred. Narrowed (and centred vertically) only when that would leave the side panels
     * too thin for a thumbstick.
     */
    fun rect(width: Int, height: Int): Rect {
        var boxW = (height * DESIGN_W_PX / DESIGN_H_PX).roundToInt()
        var boxH = height
        val maxW = (width * (1f - 2 * MIN_SIDE_FRACTION)).roundToInt()
        if (boxW > maxW) {
            boxW = maxW
            boxH = (boxW * DESIGN_H_PX / DESIGN_W_PX).roundToInt()
        }
        val left = (width - boxW) / 2
        val top = (height - boxH) / 2
        return Rect(left, top, left + boxW, top + boxH)
    }
}

/**
 * Lay [content] out exactly as on the Thor's bottom screen when [scaled]: the density is chosen so
 * the box is [CompanionFrame.DESIGN_W_DP] x [CompanionFrame.DESIGN_H_DP], and LocalConfiguration's
 * screen size is overridden to match (the item info popup clamps to it). When not [scaled] it
 * provides the current values, so the composition's shape is the same either way and switching
 * layouts mid-game does not throw away the companion's state.
 */
@Composable
fun ScaledCompanion(scaled: Boolean, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val current = LocalDensity.current
        val config = LocalConfiguration.current
        val boxH = constraints.maxHeight.toFloat()
        val boxW = constraints.maxWidth.toFloat()
        val density = if (scaled && boxH > 0f) {
            Density(boxH / CompanionFrame.DESIGN_H_DP, current.fontScale)
        } else current
        val configuration = if (scaled && boxH > 0f) {
            remember(config, boxW, boxH) {
                Configuration(config).apply {
                    screenWidthDp = (boxW / density.density).roundToInt()
                    screenHeightDp = (boxH / density.density).roundToInt()
                    densityDpi = (density.density * 160f).roundToInt()
                }
            }
        } else config
        CompositionLocalProvider(
            LocalDensity provides density,
            LocalConfiguration provides configuration,
        ) { content() }
    }
}

private val ControlFill = Color(0x66000000)
private val ControlFillPressed = Color(0x99B08D57)
private val ControlBorder = Color(0xCCB08D57)
private val ControlText = Color(0xFFE8DCC4)

/**
 * The two side panels, drawn across the whole window; the companion's own view sits on top of the
 * gap between them. Sizes follow the panel width, so the same layout works from a 16:9 screen
 * (narrow panels) to a 20:9 phone (wide ones).
 */
@Composable
fun CompanionSideControls() {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        if (w <= 0 || h <= 0) return@BoxWithConstraints
        val r = CompanionFrame.rect(w, h)
        val density = LocalDensity.current
        val leftDp = with(density) { r.left.toDp() }
        val rightDp = with(density) { (w - r.right).toDp() }
        Row(Modifier.fillMaxSize()) {
            SidePanel(width = leftDp, left = true)
            Spacer(Modifier.weight(1f))
            SidePanel(width = rightDp, left = false)
        }
    }
}

/**
 * One side panel, arranged after the Single Screen default layout (`app/ui/button_configs.json`)
 * and then adjusted on device (Dec 9 2026): left = Menu in the top corner, the D-pad, the move
 * stick; right = Activate above the larger Attack, beside an Inventory / Magic / Weapon column in
 * the top corner, the look stick, Jump and Sneak along the bottom. The stick's touch zone is the
 * WHOLE panel behind the buttons, as there, so a thumb can land anywhere that is not a button.
 */
@Composable
private fun SidePanel(width: Dp, left: Boolean) {
    val button = (width.value * 0.26f).coerceIn(44f, 64f).dp
    val attack = (button.value * 1.6f).dp // 1.33x, then 20% larger on device feedback Dec 9 2026
    val gap = 8.dp
    // 50% larger than the first cut (device feedback Dec 9 2026), but never wider than the panel:
    // a ring running off the screen edge or into the buttons reads as clipped.
    val stickRadius = min((width.value * 0.45f).coerceIn(60f, 108f), width.value / 2f - 6f).dp
    val dpadCell = min((width.value * 0.27f).coerceIn(40f, 60f), (width.value - gap.value * 2) / 3f).dp
    // Idle rings (device feedback Dec 9 2026): the Move ring centred over the D-pad's up arrow, the
    // Look ring shifted the same distance the other way so the two stay mirrored.
    val idleShift = gap + dpadCell * 1.5f - width / 2
    Box(Modifier.width(width).fillMaxHeight()) {
        if (left) {
            MoveStick(stickRadius, idleShift, Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.TopStart).padding(start = gap, top = gap)) {
                KeyButton("Menu", KeyEvent.KEYCODE_ESCAPE, button, icon = 1)
            }
            // Menu navigation (device feedback Dec 9 2026): the analog move stick drives OpenMW's
            // gamepad CURSOR in menus, not item-to-item navigation, so a D-pad is the way through.
            // Bottom-left corner (device feedback Dec 9 2026).
            Box(Modifier.align(Alignment.BottomStart).padding(start = gap, bottom = gap * 2)) {
                // Enlarged on device feedback Dec 9 2026; three cells still fit the panel width.
                DPad(dpadCell)
            }
        } else {
            LookStick(stickRadius, -idleShift, Modifier.fillMaxSize())
            // Outer column: Inventory / Magic / Weapon down the screen edge.
            Column(
                Modifier.align(Alignment.TopEnd).padding(top = gap, end = gap),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                MouseButton("Inventory", 2, button, icon = 3)
                KeyButton("Magic", KeyEvent.KEYCODE_R, button, icon = 8)
                KeyButton("Weapon", KeyEvent.KEYCODE_F, button, icon = 7)
            }
            // Inner column (device feedback Dec 9 2026): Use level with Inventory; Attack's TOP level
            // with Weapon's top and its RIGHT edge level with Use's right edge, so it grows inward.
            val innerEnd = gap * 2 + button
            Box(Modifier.align(Alignment.TopEnd).padding(top = gap, end = innerEnd)) {
                KeyButton("Use", KeyEvent.KEYCODE_SPACE, button, icon = 6)
            }
            Box(Modifier.align(Alignment.TopEnd).padding(top = gap + (button + gap) * 2, end = innerEnd)) {
                // While the game's cursor is up (a native menu, where this is a left CLICK rather
                // than an attack) it shows a pointer instead (device feedback Dec 9 2026).
                // isCursorVisible is polled from SDL every frame by AutoMouseModeComposable.
                val menuClick = UIStateManager.isCursorVisible != 0
                MouseButton(if (menuClick) "Click" else "Attack", 1, attack, icon = 2, pointerIcon = menuClick)
            }
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(start = gap, end = gap, bottom = gap * 2),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                KeyButton("Jump", KeyEvent.KEYCODE_E, button, icon = 4)
                KeyButton("Sneak", KeyEvent.KEYCODE_CTRL_LEFT, button, icon = 9)
            }
        }
    }
}

/**
 * A D-pad: four cells sending the virtual SDL controller's D-pad buttons, held while touched. Each
 * cell tracks its own pointer, so sliding off and lifting elsewhere still releases it.
 */
@Composable
private fun DPad(cell: Dp) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        DPadCell(cell, KeyEvent.KEYCODE_DPAD_UP, 0f)
        Row {
            DPadCell(cell, KeyEvent.KEYCODE_DPAD_LEFT, 270f)
            Box(Modifier.size(cell).background(ControlFill))
            DPadCell(cell, KeyEvent.KEYCODE_DPAD_RIGHT, 90f)
        }
        DPadCell(cell, KeyEvent.KEYCODE_DPAD_DOWN, 180f)
    }
}

@Composable
private fun DPadCell(cell: Dp, keycode: Int, rotation: Float) {
    var pressed by remember { mutableStateOf(false) }
    Canvas(
        Modifier.size(cell)
            .background(if (pressed) ControlFillPressed else ControlFill, RoundedCornerShape(6.dp))
            .border(2.dp, ControlBorder, RoundedCornerShape(6.dp))
            .pointerInput(keycode) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    pressed = true
                    virtualPadButton(keycode, true)
                    try {
                        while (true) {
                            val e = awaitPointerEvent()
                            val c = e.changes.firstOrNull { it.id == down.id } ?: break
                            c.consume()
                            if (!c.pressed) break
                        }
                    } finally {
                        pressed = false
                        virtualPadButton(keycode, false)
                    }
                }
            },
    ) {
        // An arrowhead pointing up, rotated to the cell's direction.
        val w = size.width
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.5f, w * 0.28f)
            lineTo(w * 0.75f, w * 0.68f)
            lineTo(w * 0.25f, w * 0.68f)
            close()
        }
        rotate(rotation) { drawPath(path, ControlText) }
    }
}

/** The Single Screen controls' own icon N (`<OpenMW-DS>/OpenMW/ui/N.png`), or null when absent. */
@Composable
private fun rememberControlIcon(n: Int): androidx.compose.ui.graphics.ImageBitmap? = remember(n) {
    runCatching {
        val f = java.io.File("${org.openmw.Constants.USER_FILE_STORAGE}/OpenMW/ui/$n.png")
        if (f.exists()) android.graphics.BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
    }.getOrNull()
}

/** A round button that holds its key down for as long as it is touched. */
@Composable
private fun PressButton(
    label: String,
    size: Dp,
    icon: Int?,
    onDown: () -> Unit,
    onUp: () -> Unit,
    pointerIcon: Boolean = false,
) {
    val image = if (icon != null && !pointerIcon) rememberControlIcon(icon) else null
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(size)
            .background(if (pressed) ControlFillPressed else ControlFill, CircleShape)
            .border(2.dp, ControlBorder, CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    pressed = true
                    onDown()
                    try {
                        // Hold until every pointer on this button has lifted (or the gesture is
                        // cancelled), then release: a held key must never be left down.
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        pressed = false
                        onUp()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (pointerIcon) {
            PointerGlyph(size * 0.5f)
        } else if (image != null) {
            androidx.compose.foundation.Image(
                bitmap = image,
                contentDescription = label,
                modifier = Modifier.size(size * 0.62f),
            )
        } else Text(
            label,
            color = ControlText,
            fontSize = (size.value * 0.2f).coerceIn(10f, 15f).sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun KeyButton(label: String, keyCode: Int, size: Dp, icon: Int? = null) = PressButton(
    label, size, icon,
    onDown = { SDLActivity.onNativeKeyDown(keyCode) },
    onUp = { SDLActivity.onNativeKeyUp(keyCode) },
)

/**
 * A mouse button, the same call as the Single Screen buttons, in Android's numbering as their
 * button editor uses it: [button] 1 = left (attack in game, click in menus), 2 = right (OpenMW's
 * inventory / menu toggle), 4 = middle.
 */
@Composable
private fun MouseButton(
    label: String,
    button: Int,
    size: Dp,
    icon: Int? = null,
    pointerIcon: Boolean = false,
) = PressButton(
    label, size, icon,
    onDown = { SDLActivity.onNativeMouse(button, MotionEvent.ACTION_DOWN, 0f, 0f, true) },
    onUp = { SDLActivity.onNativeMouse(0, MotionEvent.ACTION_UP, 0f, 0f, true) },
    pointerIcon = pointerIcon,
)

/** A white mouse-pointer arrow, for the Attack button while it is a menu click. */
@Composable
private fun PointerGlyph(size: Dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.22f, h * 0.05f)
            lineTo(w * 0.22f, h * 0.80f)
            lineTo(w * 0.40f, h * 0.63f)
            lineTo(w * 0.53f, h * 0.95f)
            lineTo(w * 0.66f, h * 0.89f)
            lineTo(w * 0.53f, h * 0.58f)
            lineTo(w * 0.78f, h * 0.58f)
            close()
        }
        drawPath(path, ControlText)
    }
}

/**
 * A FLOATING thumbstick: the whole [modifier] area is the touch zone and the stick's centre is
 * wherever the thumb first lands (kept from device feedback Dec 9 2026; the Single Screen LEFT
 * stick is fixed in place, its right stick floats within its own circle). Tracks the FIRST pointer
 * only, so a second finger elsewhere cannot move it. A faint ring marks the zone while idle.
 *
 * Reports raw pixels so each stick can apply the Single Screen maths exactly: [onMove] gets the
 * pointer's offset from where it landed and its position, [onEnd] fires once on lift or cancel.
 */
@Composable
private fun FloatingStick(
    radius: Dp,
    label: String,
    idleShift: Dp,
    modifier: Modifier,
    onMove: (fromOrigin: Offset, position: Offset, radiusPx: Float) -> Unit,
    onEnd: () -> Unit,
) {
    var origin by remember { mutableStateOf<Offset?>(null) }
    var knob by remember { mutableStateOf(Offset.Zero) }
    val radiusPx = with(LocalDensity.current) { radius.toPx() }
    val idleShiftPx = with(LocalDensity.current) { idleShift.toPx() }
    Box(
        modifier = modifier.pointerInput(radiusPx) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val o = down.position
                origin = o
                knob = Offset.Zero
                onMove(Offset.Zero, o, radiusPx)
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        val d = change.position - o
                        // Knob drawn inside the ring; the stick logic gets the raw offset.
                        knob = Offset(d.x.coerceIn(-radiusPx, radiusPx), d.y.coerceIn(-radiusPx, radiusPx))
                        onMove(d, change.position, radiusPx)
                    }
                } finally {
                    origin = null
                    knob = Offset.Zero
                    onEnd()
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val o = origin
            if (o == null) {
                drawCircle(ControlBorder.copy(alpha = 0.25f), radiusPx, center = idleCentre(size, idleShiftPx),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
            } else {
                drawCircle(ControlFill, radiusPx, center = o)
                drawCircle(ControlBorder, radiusPx, center = o,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(4f))
                drawCircle(ControlFillPressed, radiusPx * 0.42f, center = o + knob)
                drawCircle(ControlBorder, radiusPx * 0.42f, center = o + knob,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
            }
        }
        if (origin == null) {
            // Same point as the idle ring: IDLE_CENTRE_Y of the way down the zone.
            Box(Modifier.fillMaxSize(), contentAlignment = BiasAlignment(0f, IDLE_CENTRE_Y * 2f - 1f)) {
                Text(label, color = ControlText.copy(alpha = 0.45f), fontSize = 12.sp,
                    modifier = Modifier.offset(x = idleShift))
            }
        }
    }
}

/**
 * Movement, matching the Single Screen left stick (`DynamicLeftThumbstick`) and its settings:
 * - "Virtual left thumbstick" ON (its default): an ANALOG stick on the shared virtual SDL controller
 *   (`updateStickTest(0, x, y)`), each axis the offset over the radius clamped to [-1, 1], zeroed
 *   on release.
 * - OFF: W/A/S/D with a dead zone of 20% of the radius per axis, and with "auto run" on, Shift
 *   held past 90% deflection; every key released on lift.
 */
@Composable
private fun MoveStick(radius: Dp, idleShift: Dp, modifier: Modifier) {
    val context = LocalContext.current
    val virtual by remember(context) { GameFilesPreferences.getVirtualLeftThumbstick(context) }
        .collectAsState(initial = true)
    val autoRun by remember(context) { GameFilesPreferences.getAutoRun(context) }.collectAsState(initial = true)
    val held = remember { BooleanArray(5) } // W, A, S, D, Shift
    val keys = intArrayOf(
        KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_D,
        KeyEvent.KEYCODE_SHIFT_LEFT,
    )
    fun set(i: Int, on: Boolean) {
        if (held[i] == on) return
        held[i] = on
        if (on) SDLActivity.onNativeKeyDown(keys[i]) else SDLActivity.onNativeKeyUp(keys[i])
    }
    FloatingStick(
        radius, "Move", idleShift, modifier,
        onMove = { d, _, r ->
            val x = d.x.coerceIn(-r, r)
            val y = d.y.coerceIn(-r, r)
            if (virtual) {
                updateStickTest(0, x / r, y / r)
            } else {
                val dead = 0.2f * r
                val xr = x / r
                val yr = y / r
                set(4, autoRun && sqrt(xr * xr + yr * yr) > 0.9f)
                set(0, y < -dead)
                set(2, y > dead)
                set(1, x < -dead)
                set(3, x > dead)
            }
        },
        onEnd = {
            updateStickTest(0, 0f, 0f)
            for (i in held.indices) set(i, false)
        },
    )
}

/**
 * Look, matching the Single Screen right stick (`DynamicRightThumbstick`) and its settings:
 * - "Virtual right thumbstick" OFF (its default): a TOUCHPAD. Each move sends the finger's motion
 *   since the previous event as relative mouse motion, scaled by sensitivity / screen width: the
 *   "right stick sensitivity" setting (default 2500) in game, the mouse sensitivity (default 5000)
 *   while a menu cursor is up. Holding still sends nothing.
 * - ON: an ANALOG stick on the virtual SDL controller (`updateStickTest(1, x, y)`), zeroed on lift.
 */
@Composable
private fun LookStick(radius: Dp, idleShift: Dp, modifier: Modifier) {
    val context = LocalContext.current
    val virtual by remember(context) { GameFilesPreferences.getVirtualRightThumbstick(context) }
        .collectAsState(initial = false)
    val sensRT by remember(context) { GameFilesPreferences.getSensitivityRT(context) }
        .collectAsState(initial = 2500f)
    val sensMouse by remember(context) { GameFilesPreferences.getSensitivityMouse(context) }
        .collectAsState(initial = 5000f)
    // Same width the Single Screen stick divides by: the real width of the screen being touched.
    val screenWidth = remember(context) {
        (context.getSystemService(android.content.Context.WINDOW_SERVICE) as android.view.WindowManager)
            .currentDeviceRealSize().first.toFloat().coerceAtLeast(1f)
    }
    var last by remember { mutableStateOf<Offset?>(null) }
    FloatingStick(
        radius, "Look", idleShift, modifier,
        onMove = { d, pos, r ->
            if (virtual) {
                updateStickTest(1, (d.x / r).coerceIn(-1f, 1f), (d.y / r).coerceIn(-1f, 1f))
            } else {
                val prev = last
                last = pos
                if (prev != null) {
                    val sens = if (UIStateManager.isCursorVisible != 0) (sensMouse ?: 5000f) else (sensRT ?: 2500f)
                    val dx = (pos.x - prev.x) * sens / screenWidth
                    val dy = (pos.y - prev.y) * sens / screenWidth
                    if (dx != 0f || dy != 0f) SDLActivity.onNativeMouse(0, MotionEvent.ACTION_MOVE, dx, dy, true)
                }
            }
        },
        onEnd = {
            last = null
            if (virtual) updateStickTest(1, 0f, 0f)
        },
    )
}

/** Where the idle ring sits, as a fraction of the zone's height: below the button cluster. */
private const val IDLE_CENTRE_Y = 0.55f // raised from 0.62 to clear the D-pad (Dec 9 2026)

private fun idleCentre(size: androidx.compose.ui.geometry.Size, shiftX: Float) =
    Offset(size.width / 2f + shiftX, size.height * IDLE_CENTRE_Y)
