package org.openmw.companion

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Where the conversation UI is drawn.
 * - [BOTTOM]: original two-column layout entirely on the bottom screen.
 * - [SPLIT]: history on the top screen, topics/controls on the bottom.
 * - [TOP]: full conversation on the top screen (current default).
 *
 * NOTE: distinct from [GameUiMode]. This only chooses which screen the (DS) conversation is
 * drawn on; whether the companion draws conversation at all is the "game_ui_conversation"
 * [GameUiMode]. Both are chosen on the one Game Menus "Conversation" row; defaults to [TOP], and
 * the "All DS" quick-set forces it back to [TOP].
 */
enum class ConversationLocation { BOTTOM, SPLIT, TOP }

/**
 * A top-screen panel the player has moved or resized, as FRACTIONS of the window it sits in (left,
 * top, width, height), so a saved layout survives a resolution change. Null in the prefs means
 * "never moved": the panel then lays out exactly as it did before it was movable.
 */
data class PanelRect(val x: Float, val y: Float, val w: Float, val h: Float)

/**
 * Where a service UI (looting, bartering) is drawn.
 * - [BOTTOM]: original layout entirely on the bottom screen (default).
 * - [SPLIT]: an icon grid on the top screen, controls only on the bottom.
 * - [TOP]: the whole thing on the top screen (not yet implemented — the Top pill is
 *   greyed/pending in the menu; treated as [BOTTOM] until implemented).
 *
 * NOTE: distinct from [GameUiMode]. This only chooses which screen the (DS) service is
 * drawn on; whether the companion draws it at all is the element's [GameUiMode].
 */
enum class ScreenLocation { BOTTOM, SPLIT, TOP }

/**
 * How the two-panel item screens (looting/pickpocket, barter) render their item lists. CLASSIC =
 * the tab-filtered icon grid; SHELF = category "shelves" (labelled horizontal rows) with a
 * collapsible Equipped section. One switch drives ALL those contexts. Default CLASSIC.
 */
enum class InventoryLayout { CLASSIC, SHELF }

// Spells tab density (Standard / Compact) — REMOVED: the compact spell list is now the only
// version, so this enum + its pref plumbing (below) are commented out. Kept for reference.
// enum class SpellsListStyle { STANDARD, COMPACT }
//   STANDARD = original 40dp-icon rows; COMPACT = smaller icon + shorter rows (now always used).

/**
 * Layout of the single-panel Inventory TAB. DELIBERATELY separate from [InventoryLayout]
 * (Classic/Shelf, which governs the two-panel looting/bartering screens) — different part of the UI.
 * - [LIST]: original full-width row list (default; nothing changes for existing users).
 * - [CARDS]: wide/short condensed cards in a fixed-row grid, filled top-to-bottom then left-to-right,
 *   with horizontal scroll for more items.
 */
enum class InventoryTabStyle { LIST, CARDS }

/**
 * Where the combat target's health bar is drawn.
 * - [BOTTOM]: original behaviour — the bottom-screen HUD combat-target overlay.
 * - [TOP]: an additional top-centre overlay window on the top screen, shown while a combat
 *   target exists. The bottom-screen version is not drawn in this mode.
 */
enum class TargetHealthLocation { BOTTOM, TOP }

/**
 * Where the persuasion popup is drawn. Decoupled from the conversation location so persuasion can
 * live on a different screen than the conversation controls (same pattern as Repair / Travel).
 * - [BOTTOM]: a centred in-window popup on the bottom screen (hosted at the CompanionScreen root).
 * - [TOP]: an interactive top-screen panel window, shown while the persuasion popup is open.
 */
enum class PersuasionLocation { BOTTOM, TOP }

/**
 * Per-element rendering mode for a "Game UI" element (a menu/overlay the companion can take
 * over from native OpenMW).
 * - [DS]: the companion draws it on the bottom screen; the native top-screen version is suppressed.
 * - [VANILLA]: native OpenMW handles it on the top screen as normal. **Shown to the player as
 *   "Native"** — the constant keeps the name VANILLA because `name` is what gets persisted into
 *   SharedPreferences, so renaming it would orphan every stored setting.
 */
enum class GameUiMode { DS, VANILLA }

/**
 * One "Game UI" element in the options menu's GAME MENUS section, in display order.
 * [pending] elements have no companion (DS) replacement yet: they are locked to [VANILLA]
 * and their DS pill renders greyed with "not yet available".
 */
data class GameUiElement(
    val key: String,
    val label: String,
    val pending: Boolean = false,
) {
    /** First-launch default mode. The app ships in an "all Vanilla" state (native OpenMW handles
     *  every menu on the top screen) — the player opts into DS per element, or all at once via the
     *  All-DS quick-set. Pending elements are locked to VANILLA regardless. (This mirrors a fresh
     *  install immediately having "All Native" pressed.) */
    val defaultMode: GameUiMode get() = GameUiMode.VANILLA
}

/** Catalogue of every Game UI element, in display order — the single source of truth the
 *  GAME MENUS section renders from and [UiPreferences] persists. Non-pending entries get a
 *  merged [Native][Bottom][…] row; pending ones get a single muted "not yet available" line. */
val GAME_UI_ELEMENTS: List<GameUiElement> = listOf(
    GameUiElement("game_ui_conversation", "Conversation"),
    GameUiElement("game_ui_looting", "Looting"),
    GameUiElement("game_ui_bartering", "Bartering"),
    GameUiElement("game_ui_persuasion", "Persuasion"),
    // Repair + Rest/Wait have companion (DS) overlays (RepairOverlay / RestWaitOverlay +
    // companion-repair-export / companion-restwait-export patches), so they are non-pending
    // (default DS): the native GM_MerchantRepair / GM_Rest windows are suppressed and the bottom
    // screen is the sole surface.
    //
    // NOTE as of Aug 21 2026 NO element in this list is pending any more — spellmaking was the last
    // one. The `pending` flag and its "not yet available" row are kept because this is exactly how
    // every DS screen was staged: the native gate lands first and sits dormant (companionDs*()
    // always false) while the element stays locked to VANILLA, then the flag comes off when the
    // overlay ships. See companion-hide-gamewindows-on-dsmode.patch.
    GameUiElement("game_ui_repair", "Repair"),
    // Travel has a companion (DS) overlay (TravelOverlay + companion-travel-export /
    // companion-hide-travel-on-dsmode patches), so it is non-pending (default DS): the native
    // GM_Travel window is suppressed and the bottom screen is the sole surface.
    GameUiElement("game_ui_travel", "Travel"),
    // Level up is non-pending as of Aug 19 2026: LevelUpOverlay exists on the bottom screen and
    // DS suppresses the native GM_Levelup window via the already-wired companionDsLevelUp() gate.
    // The native LevelupDialog still owns selection state and the commit (CMP:levelup_* bridges) —
    // the DS side is presentation only.
    GameUiElement("game_ui_levelup", "Level up"),
    // Dialogue-service windows (GM_SpellBuying / GM_Training) — now non-pending (default DS): the
    // bottom-screen SpellBuyingOverlay / TrainingOverlayHost exist, and DS suppresses the native
    // window via companion-hide-gamewindows-on-dsmode.patch (setCompanionDsSpellBuying/Training →
    // companionDs*() atomics, driven by dsPushes in EngineActivity). Vanilla un-suppresses and shows
    // the real native window (the _spellBuyingWindowOpen/_trainingWindowOpen booleans still fire for
    // the conversation step-aside).
    GameUiElement("game_ui_spellbuying", "Spell buying"),
    GameUiElement("game_ui_training", "Training"),
    // Spellmaking is non-pending as of Aug 21 2026: SpellmakingOverlay (bottom) +
    // SpellmakingTopOverlay (top) exist, and DS suppresses the native GM_SpellCreation window via
    // the already-wired companionDsSpellmaking() gate. The native SpellCreationDialog still owns the
    // whole mechanic — the ORDER-DEPENDENT magicka cost (the Target x1.5 scales the running total),
    // calcSpellBaseSuccessChance, the barter-adjusted price and the four Buy validations
    // (CMP:spellmaking_* bridges). Its effect editor is literally enchanting's: both windows derive
    // from EffectEditorBase, which owns the bridges, so the same WindowModal gates cover both.
    GameUiElement("game_ui_spellmaking", "Spellmaking"),
    // Enchanting is non-pending as of Aug 20 2026: EnchantingOverlay (bottom) + EnchantingTopOverlay
    // (top) exist, and DS suppresses the native GM_Enchanting window via the already-wired
    // companionDsEnchanting() gate. The native EnchantingDialog still owns the whole mechanic — the
    // cast-style state machine, the accumulating per-effect cost, the capacity check, the
    // price/charge/chance formulas, the seven Buy validations and the self-enchant roll
    // (CMP:enchant_* bridges). The DS side is presentation only. NOTE the four WindowModals
    // (effect editor, item/soul picker, skill and attribute selectors) needed their OWN gates —
    // windowmanagerimp's mode-window suppression does not reach them. See
    // companion-enchanting-export.patch.
    GameUiElement("game_ui_enchanting", "Enchanting"),
    // Alchemy is non-pending as of Aug 19 2026: AlchemyOverlay (bottom) + AlchemyTopOverlay (top)
    // exist, and DS suppresses the native GM_Alchemy window via the already-wired companionDsAlchemy()
    // gate. The native AlchemyWindow still owns the whole mechanic — the combination rule and its
    // slot order, the session-sticky apparatus prefill, countPotionsToBrew(), the validation order
    // and the per-potion success roll (CMP:alchemy_* bridges). The DS side is presentation only.
    GameUiElement("game_ui_alchemy", "Alchemy"),
    // Map. Defaults to Vanilla like every element here (defaultMode is VANILLA for all of them —
    // the app ships in an all-Vanilla state and the player opts in). That default matters more than
    // usual for this one: the companion minimap tap already opened the native map long before the
    // DS map existed, so leaving it alone until asked is the behaviour-preserving choice. While
    // Vanilla the Kotlin side never sends the mount command, so the native suppression flag never
    // goes true and the tap opens the plain native map exactly as it always did.
    //
    // SCOPE: this element governs ONLY the maximized map opened from the companion minimap. The
    // combined inventory view (map beside Inventory/Spells/Stats) and the pinned HUD map are always
    // native regardless of this setting — see companion-map-export.patch.
    GameUiElement("game_ui_map", "Map"),
    GameUiElement("game_ui_restwait", "Rest / Wait"),
    // Crime "reported" alert: DS = a top-of-stack toast on the companion screen; Vanilla = the native
    // transient message (which renders bottom-center of the top screen, hidden behind DS panels).
    // Non-pending: the native side (windowmanagerimp) already gates on companionDsCrimeAlerts().
    GameUiElement("game_ui_crime", "Crime alerts"),
)

/**
 * One native top-screen HUD element that the "Top Screen" section can show/hide. [pending]
 * elements have no native gate implemented yet: their On/Off pills render greyed and locked to On.
 */
data class UiElement(val key: String, val label: String, val pending: Boolean = false)

/**
 * Catalogue of the native top-screen HUD elements, in display order. The companion always draws
 * these on the bottom screen; the On/Off toggle controls whether the NATIVE top-screen version is
 * also visible (On) or hidden (Off). Keys must stay stable — [org.openmw.EngineActivity] pushes
 * each to native by key and the persisted prefs are keyed on them.
 */
val HUD_ELEMENTS: List<UiElement> = listOf(
    UiElement("hud_vitals", "Health / Magicka / Fatigue"),
    UiElement("hud_equipped", "Equipped weapon and spell"),
    UiElement("hud_minimap", "Minimap"),
    UiElement("hud_effects", "Active effects"),
    UiElement("hud_sneak", "Sneak indicator"),
    // "Native target health bar", not "Target health": the Top Screen section also carries the DS
    // bar's own location row, and the two used to share a label while meaning different things.
    UiElement("hud_enemy", "Native target health bar"),
    UiElement("hud_crosshair", "Crosshair"),
    // The controller button-hint bar (bottom of the top screen). Gated natively in
    // WindowManager::updateControllerButtonsOverlay via companionHudControllerTooltips()
    // (companion-hud-elements.patch); pushed by EngineActivity like the other HUD toggles.
    UiElement("hud_controller_tooltips", "Controller tooltips"),
)

/**
 * Global (not per-character) UI settings: the per-element Game UI mode (DS/Vanilla), which native
 * HUD elements are visible, and the input/overlay toggles. Backed by SharedPreferences and exposed
 * as StateFlows so the options UI reacts live and rendering code can observe changes.
 *
 * A plain object so it survives Activity boundaries, matching [GameStateRepository].
 */
/**
 * Bounds and defaults for the two adaptive-dimming brightness sliders. Public because both the
 * options rows (slider `valueRange`) and the overlay's mapping read them, and they MUST agree — the
 * lower bound of the MIN range and `DIM_ABSOLUTE_MAX_ALPHA` are one mechanism, and the slider's
 * dark end is only reachable while they stay in step (see [ADAPTIVE_DIM_MIN_RANGE]).
 *
 * The two ranges deliberately do not overlap (min tops out at 0.50, max starts at 0.60), so no
 * combination of slider positions can invert the ramp and there is no crossing case to handle.
 */
/** Darkest the companion may get in the darkest scene.
 *
 *  **The floor was 0.15 as a hard readability guarantee; it is 0f as of Aug 20 2026.** That was a
 *  deliberate, play-tested decision: 15% was still too bright in the darkest scenes on this panel.
 *  0f means the bottom of the slider can take the companion to fully black in the darkest scene —
 *  that is the point, not an oversight. `DIM_ABSOLUTE_MAX_ALPHA` was raised to 1f to match, because
 *  the two are one mechanism: the cap clamps the mapped opacity, so leaving it at 0.85 would have
 *  made everything below 15% here completely inert. Keep the invariant
 *  `ADAPTIVE_DIM_MIN_RANGE.start == 1 - DIM_ABSOLUTE_MAX_ALPHA` if either is ever changed again. */
val ADAPTIVE_DIM_MIN_RANGE = 0f..0.50f
/** Brightest the companion stays in the brightest scene. 1f = untouched. */
val ADAPTIVE_DIM_MAX_RANGE = 0.60f..1.00f
/** 0.50 as of Aug 22 2026 (0.25 -> 0.30 -> 0.40 -> 0.50, every step play-tested on the real panel).
 *  0.25 was the value that reproduced the pre-slider ramp end exactly (a hardcoded 0.75 overlay
 *  opacity). Note this is BRIGHTNESS, so a HIGHER number is a LIGHTER darkest-scene: 0.50 maps to a
 *  0.50 overlay opacity at the ramp's dark end, where 0.30 mapped to 0.70.
 *
 *  **This is the TOP of [ADAPTIVE_DIM_MIN_RANGE], so the slider now only travels DOWNWARDS from its
 *  default** — a player can make the darkest scenes darker but not lighter. That is intended (every
 *  retune has moved the same way), and it is the reason the range's floor was opened to 0f: the
 *  useful travel is all below the default, and there is a full 50 points of it. If a later retune
 *  ever wants headroom ABOVE this, the range has to move too — do not just raise the constant, it
 *  would be silently clamped back by [UiPreferences.setAdaptiveDimMinBrightness] and by the
 *  `coerceIn` on load. */
const val ADAPTIVE_DIM_MIN_DEFAULT = 0.50f
/** Bright scenes are left completely clear — the pre-slider behaviour, and the top of
 *  [ADAPTIVE_DIM_MAX_RANGE]. Briefly 0.60 earlier on Aug 20 2026, which applied a 40% baseline dim
 *  even at midday; that turned out to be what made bright days look dark on the bottom screen, so
 *  it was put back. At 1.00 the `alpha > 0.001f` draw-skip fires again outdoors, so the common
 *  daylight case costs nothing. */
const val ADAPTIVE_DIM_MAX_DEFAULT = 1.00f

/**
 * Brightest the companion stays OUTDOORS AT NIGHT — the bright end of the same ramp, selected by
 * the night weight instead of [ADAPTIVE_DIM_MAX_RANGE].
 *
 * WHY NIGHT NEEDS ITS OWN CEILING AT ALL. The ramp reads one number, the scene's ambient
 * luminance, and the Game Brightness night lift deliberately RAISES that number at night. At the
 * lift of 0.15 the day and night bands genuinely cross over for part of the weather table:
 * lifted Overcast night reports 0.384 against Overcast day's 0.377, so night measures as brighter
 * than day of the same weather and the ramp leaves it essentially undimmed (alpha 0.03). That 0.15
 * SHIPPED for part of Aug 20 2026, which is how this was found; [NIGHT_BRIGHTNESS_DEFAULT] is now
 * 0, so at stock settings there is no overlap and this ceiling is what keeps night correct for
 * anyone who raises that slider. Lowering
 * `DIM_LUMINANCE_BRIGHT` cannot fix that — Thunderstorm day sits at 0.353, BELOW both — so the
 * only separation available is an independent "is it night" signal, which is what
 * `GameStateRepository.nightWeight` supplies.
 *
 * Deliberately NOT solved by cancelling the lift out of the signal instead. That interaction —
 * raise a game-brightness floor, the companion dims itself less, for free and with no extra
 * plumbing — is the reason a post-processing shader was rejected for Game Brightness in the first
 * place. A separate ceiling keeps it: a bigger lift still reduces night dimming, just from a
 * darker baseline.
 *
 * Same range as the day ceiling so the two sliders read as a pair and neither can invert the ramp.
 * The default is the value that play-tested best on this panel (day 100% / night 60%).
 */
val ADAPTIVE_DIM_NIGHT_MAX_RANGE = 0.60f..1.00f
/** 0.75 — measured, not round: 100% is right for daylight and 75% for outdoor night, which is the
 *  whole reason this setting exists rather than one shared ceiling. 0.60 -> 0.70 (Aug 20 2026) ->
 *  0.75 (Aug 22 2026); only the 0.60 was ever a pre-implementation estimate, the rest come from the
 *  real ramp on the real panel. Still well inside [ADAPTIVE_DIM_NIGHT_MAX_RANGE], and still below
 *  [ADAPTIVE_DIM_MAX_DEFAULT], so night remains the darker of the two ceilings and the
 *  `min(dayMax, nightMax)` blend in `rememberDimMaxBrightness` is not doing any work at the
 *  defaults. */
const val ADAPTIVE_DIM_NIGHT_MAX_DEFAULT = 0.75f

/**
 * Whether screen dimming is on at all, as a named constant rather than a bare `true`.
 *
 * Hoisted Aug 21 2026 because the Screen Dimming row gained its OWN scoped reset button
 * ([UiPreferences.resetScreenDimming]) alongside the whole-file [UiPreferences.resetToDefaults].
 * A scoped reset has to restate the defaults it restores — there is no "clear these four keys and
 * re-run the loader" shortcut — so the only way to keep it from drifting from startup is for both
 * to read the same constants. The three slider defaults were already constants; this was the one
 * loose literal.
 */
const val ADAPTIVE_DIMMING_DEFAULT = true

/**
 * TOP-screen adaptive dimming. ONE set of sliders drives BOTH screens — the player sets the
 * dimming range once, in the ranges above — and the top screen re-projects those same positions
 * through the constants here before they become an alpha. There is no second stored setting and no
 * second set of sliders; these are mapping targets, not preferences.
 *
 * The day/night ceiling blend happens UPSTREAM of this projection: the top screen projects the
 * already-blended value from `rememberDimMaxBrightness`, which is only correct because
 * [ADAPTIVE_DIM_NIGHT_MAX_RANGE] matches [ADAPTIVE_DIM_MAX_RANGE] exactly. If a retune ever makes
 * those two differ, the blend has to move to the other side of the projection.
 *
 * TUNED ON DEVICE (Aug 2026), and the result was not what the original estimate assumed. The two
 * screens were first given DIFFERENT brightness bands on the theory that a top-screen panel, being
 * already thinned by the manual opacity slider and sitting over a dark scene, needs a gentler tint.
 * Comparing a DS panel on each screen at once (Conversation top vs Persuasion bottom) showed the
 * opposite: the top screen looked visibly UNDER-dimmed, and the screens only matched once its band
 * was widened to equal the bottom's. So both projections below are now IDENTITY, and the entire
 * difference between the screens has collapsed into [TOP_DIM_ABSOLUTE_MAX_ALPHA].
 *
 * The projection is kept (rather than folded away) because it is the seam any future retune needs,
 * and because the ceiling alone cannot express "reach the cap sooner" — which is what the shared
 * slider still does on the top screen.
 */
/**
 * The readability guarantee for the top screen, and the ONLY thing that now distinguishes it from
 * the bottom screen's mapping.
 *
 * WHERE 0.42 COMES FROM — it is the alpha the developer accepted as the edge of readability, not a
 * round number. Tuning was done outside at 2am, whose ambient the engine reports at luminance
 * ~0.127-0.137 (from the Weather_*_Ambient_Night_Color fallbacks, Rec.709), i.e. ramp position
 * t ~= 0.82-0.85 — NOT the end of the ramp. The measured alpha there was 0.411 (clear night)
 * to 0.427 (foggy). 0.42 sits inside that band.
 *
 * WHY A CAP WAS NEEDED AT ALL. A pitch-black INTERIOR reports luminance 0.08 — the engine's
 * `Shaders/minimum interior brightness` floor, which is exactly what [DIM_LUMINANCE_DARK] is
 * pinned to — so it reaches t = 1.0, further down the ramp than ANY night exterior can. Without
 * this cap a cave would have rendered at alpha 0.50: ~22% more opaque than the point already
 * described as borderline, in a scene tuning never visited.
 *
 * WHY IT IS A CLAMP AND NOT A NARROWER RANGE. Rescaling the band to end at 0.42 would have made
 * the 2am scene itself lighter than the look that was approved. Clamping leaves the approved curve
 * untouched everywhere below the cap and only refuses to go past it. Verified across every scene x
 * slider combination: the top screen's alpha never exceeds 0.42.
 *
 * NOTE the bottom screen's `MIN_RANGE.start = 1 - ceiling` invariant deliberately does NOT hold up
 * here, and must not be "fixed". There it exists so the slider's dark end is exactly reachable. On
 * the top screen the ceiling is MEANT to be the binding constraint: the floor below sets how
 * quickly the cap is reached, and the cap sets how dark it may ever get.
 */
const val TOP_DIM_ABSOLUTE_MAX_ALPHA = 0.42f
/** Identity with [ADAPTIVE_DIM_MIN_RANGE] — see above; the screens matched only at parity. The
 *  slider still does real work up top: at darker positions the [TOP_DIM_ABSOLUTE_MAX_ALPHA] cap is
 *  reached in progressively less dark scenes.
 *
 *  **Tracked the bottom range's floor down to 0f on Aug 20 2026 to KEEP that identity.** Leaving it
 *  at 0.15 would have turned `projectBrightness` into a real (untuned) transform and quietly
 *  changed the top screen's mid-slider response — the opposite of what a bottom-screen-only change
 *  should do. The top screen's actual behaviour is unaffected at the extremes either way, because
 *  [TOP_DIM_ABSOLUTE_MAX_ALPHA] is what binds there, and that is unchanged. */
val TOP_ADAPTIVE_DIM_MIN_RANGE = 0f..0.50f
/** Identity with [ADAPTIVE_DIM_MAX_RANGE]. The bright end was never observable during tuning (at
 *  the default "Brightest" position the projection returns this range's upper bound whatever its
 *  start is), so it is set to parity with the bottom screen — the one relationship the tuning DID
 *  establish — rather than to a value that was changed but never actually seen. */
val TOP_ADAPTIVE_DIM_MAX_RANGE = 0.60f..1.00f

/**
 * Level of the companion's own interface sounds, as a fraction of the device's media volume.
 *
 * Full range: unlike the adaptive-dimming sliders there is no floor to defend here — silencing the
 * sounds entirely is a legitimate thing to want, and the master toggle is simply the faster way to
 * get there.
 *
 * **Defaults to the middle of the slider.** These cues ride the same stream as the game's audio and
 * are meant to confirm a tap landed, not compete with the soundtrack.
 *
 * **This is a fraction of `UiSounds.UI_SOUND_MAX_GAIN`, not of full scale** — the slider's 100% is
 * that ceiling. The default was 0.2 against a ceiling of 1.0 until Aug 10 2026, when the ceiling
 * dropped to 0.4 (the top of the old range was unusable, so most of the travel was wasted) and the
 * default rose to 0.5 to keep the actual level identical: 0.5 x 0.4 = the previous 0.2 x 1.0. Change
 * the two together or the shipped loudness moves.
 *
 * Read by BOTH the flow initialiser and the load fallback, so this one constant is the whole default.
 */
val UI_SOUND_VOLUME_RANGE = 0f..1f
const val UI_SOUND_VOLUME_DEFAULT = 0.5f

/**
 * Range for the exterior NIGHT ambient lift ("Night brightness"), expressed in the same Rec.709
 * relative-luminance units the engine's own interior floor uses, so the two sliders in the Display
 * section speak one language and their numbers are directly comparable.
 *
 * Measured across the ten vanilla weathers, night ambient luminance spans 0.126 (Blight) to 0.213
 * (Snow). 0 is exact vanilla, so the bottom of the slider is a true off.
 *
 * **CEILING NOW 1.00 (0.20 -> 0.40 -> 1.00, all Aug 22 2026).** There is no engine cap on this at
 * all — it is our own additive lift, and `applyNightAmbientFloor` clamps each channel to 1.0 on
 * write, so any value is safe to allow. Rather than keep re-widening in steps, the slider is simply
 * open to its full possible range: it exists for MANUAL EXPLORATION, and every tier of
 * [GameBrightnessPreset] stops at the reasoned recommendation (0.30) regardless of how far this
 * goes. Everything below is the measurement pass over the REAL `Weather_*_Ambient_*_Color` values
 * from the device's own openmw.cfg, and is what the recommendation rests on — the numbers did not
 * change when the ceiling did:
 *  - **0.415 is the hard wall.** The lift is additive in luminance, so a weather crosses when the
 *    lift exceeds `dayLum - nightLum`. Clear (0.415) and Cloudy (0.415) are the last two to go, so
 *    past that point EVERY weather's night ambient out-brightens its own day. Indefensible.
 *  - **Crossover alone is not the limit, and is already happening.** 6 of 10 weathers cross at the
 *    OLD 0.20 ceiling and it looks fine in play. Blight (0.006) and Ashstorm (0.050) cross at
 *    essentially any lift because their DAY ambient is unusually dark (0.233 / 0.212, below several
 *    weathers' night) — Bethesda's table, not something the lift breaks.
 *  - **The real cost is ground-vs-sky.** `Sky_Night_Color` / `Fog_Night_Color` are NOT lifted
 *    (Clear = 0.039 for both), so the landscape brightens while the sky and the distance stay
 *    black: Clear ground/sky goes 3.5x (vanilla) -> 8.7x (0.20) -> 11.3x (0.30) -> 13.9x (0.40),
 *    against 1.37x in daylight. It also means the lift CANNOT brighten the distance at all, since
 *    distant terrain blends toward the unlifted night fog — visibility gains saturate in the near
 *    field while the mismatch keeps growing. That, not crossover, is why 0.30 is the recommendation.
 *  - **Hue preservation STOPS being true above ~0.56, which is new territory the old ceilings never
 *    reached.** The lift scales the colour by `(lum + lift) / lum` and then clamps each channel to
 *    1.0, so once the largest channel saturates the remaining ones keep climbing and the colour
 *    washes toward white. First to clip is Cloudy at **0.563**; all ten have clipped by **0.741**;
 *    by 1.00 every weather's night ambient is essentially pure white at luminance ~1.0, i.e. the
 *    night sky's own colour is gone entirely. Expected at these values, not a defect — but it is
 *    why the top third of this slider is exploration rather than a supported look.
 * The Screen Dimming night ceiling gives NO mitigation here and never did: `nightWeightForHour`
 * takes only the hour, so it is independent of this value in both directions.
 */
val NIGHT_BRIGHTNESS_RANGE = 0f..1.00f

/** **0 = EXACT VANILLA, and that is the point of the value rather than a fallback.** `applyNight
 *  AmbientFloor` recomputes from each weather's own `Weather_*_Ambient_Night_Color` fallback every
 *  time, so a lift of 0 writes the vanilla colours back bit-identically — the feature ships fully
 *  off and nights look exactly as Morrowind intends until the player opts in.
 *
 *  It shipped at 0.05 and then 0.15 (+86% on a clear night) earlier on Aug 20 2026 before being
 *  set here. Both of those were play-tested and liked; the decision to ship 0 anyway is a
 *  vanilla-fidelity one, matching the same stance the Game UI elements take (everything defaults
 *  to Vanilla and the player opts in). Do not read this as "0.15 was wrong".
 *
 *  Knock-on worth knowing: at 0 the `COMPANION_NIGHT_AMBIENT_OK` read-back probe never fires,
 *  because it only runs when a write actually CHANGES a colour. That diagnostic therefore appears
 *  the first time a player raises the slider, not at startup. Nothing consumes it either way.
 *
 *  It does NOT disable the night dimming ceiling — [ADAPTIVE_DIM_NIGHT_MAX_RANGE] keys off
 *  `COMPANION_NIGHT_WEIGHT` (time of day), not off luminance, so night still dims correctly. With
 *  no lift the ramp ALSO measures night correctly again, so the two agree rather than compete. */
const val NIGHT_BRIGHTNESS_DEFAULT = 0f

/**
 * Range for OpenMW's own `Shaders/minimum interior brightness`. This is a pass-through to the
 * engine setting, NOT a companion invention, so the value stored here is the literal engine value.
 *
 * **CEILING NOW 1.00 (0.35 -> 0.55 -> 1.00, all Aug 22 2026), which is EXACTLY the engine's own
 * legal maximum** — `makeClampSanitizerFloat(0, 1)` in `components/settings/categories/shaders.hpp`.
 * So this slider now spans the full range the setting can hold and can no longer produce a value
 * the engine would sanitize. Every bound here was always ours rather than the engine's; the slider
 * is for MANUAL EXPLORATION and [GameBrightnessPreset.BLINDING] stops at the reasoned 0.50. What
 * the measurement pass found, unchanged by the wider ceiling:
 *  - **This is a CLAMP-TO-FLOOR, not a lift** (`renderingmanager.cpp` `configureAmbient`): only
 *    cells below the floor are touched, and they are scaled to land on EXACTLY it. So raising it
 *    does not brighten interiors relative to each other, it FLATTENS them onto one value. It is
 *    precisely the floor design that was rejected for night because it erases variety.
 *  - **The flattening cost is already fully paid at the OLD ceiling.** Parsing the real `AMBI`
 *    records from Morrowind + Tribunal + Bloodmoon (594 interiors), the brightest authored interior
 *    in the base game is **0.2988**; at a floor of 0.30, **99.7%** of all interiors collapse to the
 *    same value (33.5% at vanilla 0.08, 73.1% at 0.20, 82.0% at 0.25). Going above 0.30 therefore
 *    costs no ADDITIONAL variety — which is why this ceiling could be raised so freely.
 *  - **0.5522 is the natural hard stop**: Clear's DAY ambient. Past it an interior is literally
 *    brighter than standing outside at noon. Hence 0.55.
 *  - Two smaller costs that do grow: channel clipping when a saturated dark mood is scaled past 1.0
 *    (0 cells at 0.35, 2 at 0.40, 4 at 0.50, 5 at 0.60 — it hue-shifts those toward white), and
 *    light-source redundancy, since `clamp lighting = true` clamps the lighting term to (1,1,1) so
 *    a floor of f permanently spends f of the range before any torch or spell contributes.
 * DEPENDENCY: the floor only applies while `classic falloff` is false (engine default, and we do
 * not ship it) — `needsAdjusting = isInterior && !mClassicFalloff`. If that ever changes, this
 * slider silently stops doing anything.
 */
val INTERIOR_BRIGHTNESS_RANGE = 0f..1.00f

/**
 * One weather that gets its own DAY ambient floor slider.
 *
 * **[weather] must be the weather's engine NAME**, because that is the string both sides key on:
 * `Weather::Weather` stores `mName`, the fallback parameter is `Weather_<name>_Ambient_Day_Color`,
 * and `companion.lua` matches `tostring(weather.name)` against it. Get it wrong and the slider is
 * silently inert — nothing throws, the weather simply never matches.
 */
data class DayFloorWeather(
    val weather: String,
    val label: String,
    val key: String,
    /** That weather's VANILLA day ambient luminance, shown in the slider's blurb. Not used in any
     *  arithmetic — the floor is compared against the live record — but a floor below this value is
     *  a no-op, so showing it is what makes the slider possible to aim. */
    val vanilla: Float,
    /**
     * Whether this weather is one of the two SEVERE ones — the only weathers whose DAY ambient is
     * darker than another weather's NIGHT ambient (Ashstorm 0.212, Blight 0.233, against a night
     * range of 0.127..0.238).
     *
     * **It selects WHICH of a tier's two day floors applies**, not whether the tier writes this
     * weather at all — every weather is written as of Aug 22 2026. The two groups exist because one
     * shared floor cannot serve both: a value high enough to rescue an ashstorm would be far past
     * vanilla for a clear day, and a value safe for a clear day would barely move an ashstorm. See
     * [GameBrightnessPreset.dayFloorSevere] / [GameBrightnessPreset.dayFloorOther].
     */
    val severe: Boolean = false,
)

/**
 * Which weathers get a day floor slider, and why only these two.
 *
 * Chosen from the real `Weather_*_Ambient_Day_Color` values on the device (Rec.709, the same
 * formula the engine and `COMPANION_AMBIENT` use). The full table, brightest first:
 * Cloudy 0.566, Clear 0.552, Rain 0.428, Foggy 0.416, Overcast / Snow / Blizzard 0.377,
 * Thunderstorm 0.353, **Blight 0.233, Ashstorm 0.212**.
 *
 * **The break is not arbitrary — Ashstorm and Blight are the only two weathers whose DAY ambient is
 * darker than another weather's NIGHT ambient** (night spans 0.127..0.238; Ashstorm is darker than
 * five of them, Blight than two). They are also separated from the next weather up by 0.12, by far
 * the largest gap in the lower half of the table. That is the difference between "a dim day" and
 * "a day darker than night", and it is the whole justification for touching daytime at all.
 *
 * **Thunderstorm and Overcast/Snow/Blizzard were CONSIDERED AND DELIBERATELY LEFT OUT.** They sit
 * 0.024..0.047 below `DIM_LUMINANCE_BRIGHT` (0.40), are darker than NO weather's night, and produce
 * only a 3.7%..7.4% companion dim at midday. They are the bottom of the normal daytime band rather
 * than outside it, and giving them sliders would invite flattening the weather variety that makes
 * a storm read as a storm. Adding one later is a single entry here plus its key — nothing in
 * `companion.lua` knows which weathers are in this list.
 */
val DAY_FLOOR_WEATHERS = listOf(
    // DARKEST FIRST, not alphabetical: the ordering is the recommendation. Anything worth lifting is
    // at the top, and the list reads as a ranking of which weathers are actually a problem.
    DayFloorWeather("Ashstorm", "Ashstorm", "day_brightness_ashstorm", 0.212f, severe = true),
    DayFloorWeather("Blight", "Blight", "day_brightness_blight", 0.233f, severe = true),
    DayFloorWeather("Thunderstorm", "Thunderstorm", "day_brightness_thunderstorm", 0.353f),
    DayFloorWeather("Overcast", "Overcast", "day_brightness_overcast", 0.377f),
    DayFloorWeather("Snow", "Snow", "day_brightness_snow", 0.377f),
    DayFloorWeather("Blizzard", "Blizzard", "day_brightness_blizzard", 0.377f),
    DayFloorWeather("Foggy", "Foggy", "day_brightness_foggy", 0.416f),
    DayFloorWeather("Rain", "Rain", "day_brightness_rain", 0.428f),
    DayFloorWeather("Clear", "Clear", "day_brightness_clear", 0.552f),
    DayFloorWeather("Cloudy", "Cloudy", "day_brightness_cloudy", 0.566f),
)

/**
 * Range for a per-weather DAY ambient floor. Open to 0..1 like the other two brightness sliders.
 *
 * **This value is a TARGET LUMINANCE, not a lift** — the opposite semantics to
 * [NIGHT_BRIGHTNESS_RANGE], and the difference is deliberate. Night ambient spans only 0.127..0.238
 * across the ten weathers, so a floor there would clamp nearly all of them to one value and erase
 * night weather variety; day spans 0.212..0.566 and the entire goal is to raise TWO outliers while
 * leaving the other eight untouched, which is exactly what a floor does and a lift does not. A floor
 * also cannot overshoot: a weather already at or above it is skipped entirely.
 *
 * Useful reference points when picking a value: Thunderstorm 0.353 and Overcast 0.377 are the next
 * weathers up; 0.40 is `DIM_LUMINANCE_BRIGHT`, above which the companion stops dimming itself at
 * all; and 0.552 / 0.566 are Clear and Cloudy, so a floor past those makes an ashstorm brighter
 * than a clear noon.
 */
val DAY_BRIGHTNESS_RANGE = 0f..1.00f

/** **0 = OFF, exact vanilla, and this default is load-bearing rather than cautious.** Every other
 *  brightness control in the app was deliberately built not to touch daytime; this is the first one
 *  that can, so it ships doing nothing and the player opts in per weather. `applyDayAmbientFloor`
 *  recomputes from each weather's immutable `fallback=` colour every time, so 0 writes vanilla back
 *  bit-identically.
 *
 *  **The Game Brightness PRESETS DO set these, as of Aug 22 2026** (Normal 0, Bright 0.30,
 *  Blinding 0.65) — reversing the deliberate choice made when this shipped hours earlier. The
 *  objection then was that a tier must not quietly brighten daytime; it does not, and the row's
 *  footer stays literally true, because these floors reach ONLY Ashstorm and Blight and a NORMAL
 *  bright day (Clear, Cloudy, Rain, Foggy) is untouched at every tier. The footer was worded
 *  "a normal bright day" for exactly this reason — do not drop that word. */
const val DAY_BRIGHTNESS_DEFAULT = 0f

/** OpenMW's shipped default for `Shaders/minimum interior brightness` (files/settings-default.cfg).
 *  Keep in step with the engine if it ever changes upstream.
 *
 *  TWO consumers, and they mean different things — do not collapse either into a literal:
 *   - [INTERIOR_BRIGHTNESS_DEFAULT] below IS this value, deliberately, so we ship exact vanilla.
 *   - `DIM_LUMINANCE_DARK` (`CompanionScreen.kt`) is pinned to it as the darkest interior the
 *     engine can ever report. **That pin is to the ENGINE's floor, not to our default**, and stays
 *     correct even if we ever ship a higher one: a player can always slide this to 0, at which
 *     point the engine's own clamp is what an interior actually reports. */
const val MINIMUM_INTERIOR_BRIGHTNESS_DEFAULT = 0.08f

/** What OpenMW-DS ships for the interior floor: **exact vanilla, expressed as the engine's own
 *  constant rather than a repeated literal** so the two cannot drift if upstream ever moves it.
 *
 *  It was 0.35, then 0.15, earlier on Aug 20 2026 — both play-tested and liked, because vanilla
 *  interiors ARE near-black on this handheld's panel. Shipping vanilla anyway is a fidelity call,
 *  the same stance the Game UI elements take (ship Vanilla, let the player opt in), and it is why
 *  this reads as an alias rather than as a coincidence that two constants share a number.
 *
 *  Raising it makes the companion dim itself LESS indoors for free, since both feed the same
 *  `RenderingManager::setAmbientColour` signal (see "Game brightness floors"). Note this is still a
 *  live pass-through, not a no-op: the engine persists its own copy to `settings.cfg`, so we keep
 *  pushing it at startup to re-assert vanilla over whatever is stored there. */
const val INTERIOR_BRIGHTNESS_DEFAULT = MINIMUM_INTERIOR_BRIGHTNESS_DEFAULT

/**
 * The three quick-select tiers behind the options menu's Game Brightness switch — a shortcut that
 * sets the exterior-night lift and the interior floor together.
 *
 * **It is a shortcut, NOT a fourth setting.** Nothing stores "which tier is selected"; the active
 * tier is DERIVED from the two live slider values by [of]. That is deliberate and matches the Game
 * UI presets row, which derives All DS / Custom / All Native from the live element modes rather
 * than remembering a button press — so hand-editing a slider afterwards simply stops matching a
 * tier, and no stored flag can ever disagree with what the sliders actually say.
 *
 * **[NORMAL] is aliased to the two `*_DEFAULT` constants rather than repeating their numbers**, so
 * "Normal means exactly what a fresh install ships and what Reset brightness restores" stays true
 * by construction. Both currently resolve to exact vanilla (0% lift, the engine's own 0.08 floor).
 *
 * **SCOPE CHANGED Aug 22 2026: a tier now writes THREE values across TWO features.** Two are the
 * game-world floors `GameBrightnessRow` draws; the third is Screen Dimming's "Brightest (at night)"
 * ([ADAPTIVE_DIM_NIGHT_MAX_RANGE]), which lives in Developer Tools and dims the COMPANION'S OWN UI
 * without touching rendering at all. These really are separate features and the KDoc here used to
 * say so emphatically — the crossing is deliberate.
 *
 * WHY IT IS RIGHT ANYWAY: the tiers answer one question, "can I see this screen in sunlight", and at
 * night that question has two independent answers to give. Raising the night lift brightens the GAME
 * on the top screen; raising the night dim ceiling stops the COMPANION dimming itself on the bottom
 * one. A tier that fixed only the first would leave the bottom screen dark at exactly the moment it
 * was asked to fix. The two are also causally linked: the night lift raises reported ambient, which
 * the dimming ramp reads, so moving one without the other makes the ramp's night behaviour depend on
 * a setting the player did not think they were touching.
 *
 * A tier writes FIVE values as of Aug 22 2026: night lift, interior floor, the Screen Dimming night
 * ceiling, and the DAY floor of each [DAY_FLOOR_WEATHERS] weather (currently two, sharing one value).
 *
 * CONSEQUENCES worth knowing:
 *  - `resetGameBrightness` restores exactly [NORMAL]'s game-side values (night, interior and both
 *    day floors), and `resetToDefaults` in Developer Tools clears the whole prefs file and reloads
 *    every default — which is [NORMAL] on all five axes, night ceiling included. So both buttons
 *    land on Normal and light its pill.
 *  - `resetScreenDimming` is the exception: it restores only its own row, so it moves the night
 *    ceiling back to 0.75 while the game-side values stay put. From a [BRIGHT] or [BLINDING] state
 *    that leaves a mix and no pill lights — the derived-state design behaving correctly, not a bug.
 *
 * **Neither [BRIGHT] nor [BLINDING] does anything in daylight, and that is structural.** Both
 * floors are floors on AMBIENT: the interior one is the engine's `minimum interior brightness`
 * (`configureAmbient` is never called for an exterior cell), and the night one rewrites each
 * weather's `ambientColor.night`, which `TimeOfDayInterpolator::getValue` cannot blend into the flat
 * day window. So a bright day outdoors is untouched at every tier by design — see the Aug 22 2026
 * investigation in `CLAUDE_HISTORY.md` for why that is the one case none of this reaches.
 *
 * **NO TIER REACHES THE SLIDERS' CEILINGS, and that is the design as of Aug 22 2026.** Both sliders
 * are now open to their full 0..1 range so they can be pushed well past the point where things look
 * right, on purpose, to find it by eye. The tiers stop at the REASONED recommendation instead — a
 * preset is what you hand someone who does not want to think about it, so it must not be the value
 * the investigation called indefensible, and it must not drift when a range moves. **Keep every
 * tier a LITERAL**; the gap between the tiers and the ceilings is now very large and entirely
 * deliberate.
 */
enum class GameBrightnessPreset(
    val label: String,
    val night: Float,
    val interior: Float,
    /** "Brightest (at night)" from Screen Dimming — see the class KDoc for why a GAME brightness
     *  tier reaches across into a COMPANION setting. */
    val dimNightMax: Float,
    /**
     * DAY ambient floor for the two SEVERE weathers ([DayFloorWeather.severe]: Ashstorm 0.212,
     * Blight 0.233) — the ones whose day is darker than another weather's night.
     */
    val dayFloorSevere: Float,
    /**
     * DAY ambient floor for the other EIGHT weathers, including ordinary Clear and Cloudy days.
     *
     * **TWO groups rather than one shared value, because one number cannot serve both.** A floor
     * high enough to rescue an ashstorm (0.212) is far past vanilla for a clear day (0.552), and a
     * floor safe for a clear day barely moves an ashstorm. Splitting them lets each tier state a
     * severe-weather target and a normal-weather target independently.
     *
     * Being a FLOOR keeps this honest at the low end: any value at or below a weather's own vanilla
     * ambient is a no-op for it, so [BRIGHT]'s 0.40 lifts only Thunderstorm/Overcast/Snow/Blizzard
     * and leaves Foggy, Rain, Clear and Cloudy exactly vanilla.
     */
    val dayFloorOther: Float,
) {
    /** Exact vanilla game brightness, and the stock night dim ceiling: what a fresh install ships.
     *  All three are ALIASES of the `*_DEFAULT` constants rather than repeated numbers. */
    NORMAL("Normal", NIGHT_BRIGHTNESS_DEFAULT, INTERIOR_BRIGHTNESS_DEFAULT,
        ADAPTIVE_DIM_NIGHT_MAX_DEFAULT, DAY_BRIGHTNESS_DEFAULT, DAY_BRIGHTNESS_DEFAULT),

    /** The middle tier. Retuned from play on Aug 22 2026 (was 0.20 / 0.25 with no dim change),
     *  then interior 0.30 -> 0.40 on Aug 24 2026.
     *  Interior is well past the 0.2988 point at which authored interior contrast is entirely
     *  gone, so unlike the earliest value this tier no longer preserves any of it — the brightness
     *  was judged worth more than the variety. 0.40 costs nothing further on that axis (above
     *  0.2988 there is no variety left to lose) and stays below the 0.5522 point at which an
     *  interior out-brightens a clear noon; the one growing cost is channel clipping, which
     *  affects 2 of the 594 authored interiors here against 0 at 0.30. */
    BRIGHT("Bright", 0.40f, 0.40f, 0.90f, 0.30f, 0.40f),

    /**
     * The RECOMMENDED maximum from the Aug 22 2026 measurement pass — **deliberately NOT the
     * sliders' ceilings**, which are the outer bounds for manual exploration only.
     *
     * **These are LITERALS on purpose. Do not re-link them to `RANGE.endInclusive`** — that is what
     * they used to be, back when [BRIGHT] sat at the night ceiling and "as far as the sliders go"
     * was the only distinct value a third tier could take. With the ranges widened, tracking the
     * ends would silently push this tier to 0.40 / 0.55, i.e. past the reasoning, and every future
     * range change would move it again without anyone deciding to.
     *
     * **RETUNED FROM PLAY on Aug 22 2026 (0.30 / 0.50 -> 0.85 / 0.65), and it now sits well past
     * every threshold the measurement pass identified.** That is a deliberate, informed choice, not
     * drift — the tier is named "Blinding" and exists for reading the screen in direct sunlight, so
     * the thresholds are documented rather than enforced. Specifically, at night 0.85 it is past the
     * 0.415 wall (every weather's night ambient now out-brightens its own day) and past the ~0.56
     * hue-preservation limit (night ambient washes toward white; see [NIGHT_BRIGHTNESS_RANGE]), and
     * at interior 0.65 it is past both 0.2988 (all interiors flattened to one value) and 0.5522
     * (an interior is brighter than a clear noon exterior). None of those is a defect at this tier;
     * they are the reason the MIDDLE tier exists.
     *
     * Screen Dimming's night ceiling goes to 1.0 here — the companion stops dimming itself at night
     * altogether, which is the same intent applied to the other screen.
     */
    BLINDING("Blinding", 0.85f, 0.65f, 1.00f, 0.65f, 0.80f);

    /** The day floor this tier applies to [w] — the whole of the two-group split, in one place so
     *  the writer and the matcher cannot disagree about which group a weather is in. */
    fun floorFor(w: DayFloorWeather): Float = if (w.severe) dayFloorSevere else dayFloorOther

    companion object {
        /** Float slop for matching stored values. A slider writes whatever position the finger
         *  landed on, and the values round-trip through `putFloat`, so exact `==` would leave a
         *  tier looking inactive after its own button set it. */
        private const val EPSILON = 0.001f

        /** Which tier the live slider values correspond to, or null for a hand-tuned mix. Null is a
         *  normal state, not an error: no pill lights up, exactly as the presets row shows nothing
         *  for a layout that is neither All DS nor All Native. */
        fun of(
            night: Float,
            interior: Float,
            dimNightMax: Float,
            /** Current floor of every [DAY_FLOOR_WEATHERS] entry, **in that list's order** — all
             *  ten, since a tier now writes all ten. Each is compared against the tier value for
             *  its own group, so hand-tuning ANY weather un-lights the pill. */
            dayFloors: List<Float>,
        ): GameBrightnessPreset? =
            entries.firstOrNull { p ->
                kotlin.math.abs(p.night - night) < EPSILON &&
                    kotlin.math.abs(p.interior - interior) < EPSILON &&
                    kotlin.math.abs(p.dimNightMax - dimNightMax) < EPSILON &&
                    DAY_FLOOR_WEATHERS.zip(dayFloors).all { (w, v) ->
                        kotlin.math.abs(p.floorFor(w) - v) < EPSILON
                    }
            }
    }
}

/** Most HUD favourite quick-slots a category can show. Also the number PERSISTED per category —
 *  lowering the visible count hides slots rather than deleting them, so this is the storage width
 *  regardless of what is on screen. See [FavouritesRepository]. */
const val FAV_SLOTS_MAX = 4

/** Shipped favourite slot count per category. 2 reproduces the fixed 2 + 2 the HUD had before the
 *  count became configurable, so a fresh install looks exactly as it always did. */
const val FAV_SLOTS_DEFAULT = 2

/** Companion text size, a multiplier on fontScale (TEXT only; dp is never scaled). 1.0 is the size
 *  every layout was designed at. The ceiling is where the fixed-height rows (top stat bar, tab
 *  labels, split dialogue rows) start to clip: at 1.30 the "Inventory" tab label wraps to two lines,
 *  at 1.25 it does not (device-checked Oct 29 2026); the floor is the smallest that stays legible on this
 *  3.9" panel. */
val TEXT_SIZE_RANGE = 0.85f..1.25f

/**
 * Gyro aiming: when the device's gyroscope turns the camera. [nativeCode] is what
 * `EngineActivity.setCompanionGyro` sends, read by `companion-gyro-aim.patch`'s `GyroManager` gate,
 * so the numbers must not be reordered. RANGED = a bow, crossbow or thrown weapon, or a spell, is
 * readied. DRAWN = any weapon (fists included) or a spell is readied.
 */
enum class GyroMode(val nativeCode: Int) { OFF(0), ALWAYS(1), RANGED(2), DRAWN(3) }

/** Gyro sensitivity, as a multiplier on the engine's own `gyro * sensitivity` settings (1.0 each). */
val GYRO_SENSITIVITY_RANGE = 0.25f..3.0f
// 150%: the developer's pick after testing on the Thor (Dec 9 2026); the engine's own 1.0 felt slow.
const val GYRO_SENSITIVITY_DEFAULT = 1.5f
const val TEXT_SIZE_DEFAULT = 1.0f

/** HUD minimap pinch zoom, a multiplier on the minimap's fixed crop (`MINIMAP_CROP_FRACTION`) (1.0 = unchanged).
 *
 *  FLOOR 0.25 shows one whole cell across the panel's short side. Further out would run past the
 *  map data: the engine only streams the cells around the player, so a wider view goes black at
 *  the edges as soon as the player stands near a cell border. CEILING 1.5: the cell textures are
 *  already magnified ~7x at 1.0, so closer only gets blurrier, not more detailed. */
val MINIMAP_ZOOM_RANGE = 0.25f..1.5f
const val MINIMAP_ZOOM_DEFAULT = 1.0f

object UiPreferences {
    private const val PREFS = "companion_ui_settings"
    private const val GAME_UI_PREFIX = "" // keys already carry the "game_ui_" prefix
    private const val GAME_CURSOR = "game_cursor"
    private const val TOUCH_INPUT = "touch_input"
    // Snapshot of the last hand-made ("Custom") Game UI layout, so [Custom] can restore it after
    // switching to All DS / All Native. Stored as "key=MODE,key=MODE,…" of non-pending elements.
    private const val GAME_UI_CUSTOM = "game_ui_custom"
    private const val CONVERSATION_LOCATION = "conversation_location"
    private const val INVENTORY_LAYOUT = "inventory_layout"
    // private const val SPELLS_LIST_STYLE = "spells_list_style"  // removed (compact-only)
    private const val INVENTORY_TAB_STYLE = "inventory_tab_style"
    private const val HIDE_EQUIPPED_BAR = "hide_equipped_bar"
    private const val SHOW_EQUIPPED_IN_LIST = "show_equipped_in_list"
    private const val ADAPTIVE_DIMMING = "adaptive_dimming"
    // The two ends of the adaptive-dimming ramp, expressed as SCREEN BRIGHTNESS (1f = untouched,
    // 0f = black) rather than overlay opacity, because that is what the options rows show the
    // player. MIN = how dark the screen is allowed to get in the darkest scene; MAX = how bright it
    // stays in the brightest scene. Stored as floats; see the ADAPTIVE_DIM_*_RANGE bounds below,
    // which are what keeps the darkest setting short of unreadable.
    private const val ADAPTIVE_DIM_MIN_BRIGHTNESS = "adaptive_dim_min_brightness"
    private const val ADAPTIVE_DIM_MAX_BRIGHTNESS = "adaptive_dim_max_brightness"
    private const val ADAPTIVE_DIM_NIGHT_MAX_BRIGHTNESS = "adaptive_dim_night_max_brightness"
    private const val JOURNAL_PAGE_TURN = "journal_page_turn"
    private const val EFFECT_TIMERS = "effect_timers"
    // Master switch + level for the companion's own interface sounds (keyboard, options pills and
    // sliders, Developer Tools buttons). See UiSounds.
    private const val UI_SOUNDS = "ui_sounds"
    private const val UI_SOUND_VOLUME = "ui_sound_volume"
    private const val NIGHT_BRIGHTNESS = "exterior_night_brightness"
    private const val INTERIOR_BRIGHTNESS = "minimum_interior_brightness"
    private const val FAV_GEAR_SLOTS = "fav_gear_slots"
    private const val FAV_MAGIC_SLOTS = "fav_magic_slots"
    private const val FAV_MIXED = "fav_mixed"
    private const val VANILLA_FONT = "vanilla_font"
    private const val TEXT_SIZE = "text_size"
    private const val MINIMAP_ZOOM = "minimap_zoom"
    private const val TOP_KEYBOARD_BUTTON = "top_keyboard_button"
    private const val TOP_QUICK_SLOTS_BUTTON = "top_quick_slots_button"
    // Moved/resized top-screen conversation panels: one rect per layout, as four floats under this
    // prefix + the layout name + _x/_y/_w/_h. See PanelRect.
    private const val CONVERSATION_RECT = "conversation_rect_"
    private const val DEVELOPER_MODE = "developer_mode"
    private const val LOOTING_LOCATION = "layout_looting"
    private const val BARTER_LOCATION = "layout_bartering"
    // Training / spell-buying popup location (Bottom only for now; Top pending — same as Repair,
    // which is Bottom/Top). There is NO Split for these two (only the centred bottom card is built),
    // so the menu offers just [Bottom][Top]. Default BOTTOM. A stale SPLIT persisted by the earlier
    // build is rejected on load (see init) so it can't leave the pills showing nothing selected.
    private const val TRAINING_LOCATION = "layout_training"
    private const val SPELLBUYING_LOCATION = "layout_spellbuying"
    // Repair / travel popup location — same [Bottom][Top] shape as training/spell-buying (Bottom
    // built, Top pending, no Split). Default BOTTOM. These overlays previously followed the
    // Conversation location; they now read their own pref (a stale SPLIT is rejected on load).
    private const val REPAIR_LOCATION = "layout_repair"
    private const val TRAVEL_LOCATION = "layout_travel"
    // Rest/Wait + crime-alert location — same [Bottom][Top] shape again (Bottom built, Top pending).
    // NOTE both overlays (RestWaitOverlay, CrimeToast) are currently hardcoded to the bottom screen
    // and do NOT read these flows, so today these prefs are presentational only: they move both rows
    // out of the greyed "PENDING" fallback into the same Bottom-selected/Top-pending form the other
    // services use. Wire the overlays to these flows when a Top variant is actually built.
    private const val RESTWAIT_LOCATION = "layout_restwait"
    private const val CRIME_LOCATION = "layout_crime"
    // Background-fill opacity (0f..1f) of DS overlay panels drawn on the TOP screen, so the game
    // can be seen through them. Default 1f = fully opaque, i.e. no visual change until the player
    // moves the slider. BOTTOM-screen companion panels are deliberately NOT affected (nothing is
    // behind them; Adaptive Dimming is the separate bottom-screen concept — do not conflate).
    private const val TOP_PANEL_OPACITY = "top_panel_opacity"
    private const val TARGET_HEALTH_LOCATION = "layout_target_health"
    // Persuasion popup location (Bottom / Top — both implemented, unlike the pending service rows).
    private const val PERSUASION_LOCATION = "layout_persuasion"
    private const val PLAYER_COMBAT = "layout_player_combat"
    // On-screen FPS counter + frametime graph (top right of the game screen). Developer Tools
    // only, default OFF: it is a diagnostic, and an always-on overlay costs a compositing layer.
    private const val FPS_OVERLAY = "dev_fps_overlay"
    private const val GYRO_MODE = "gyro_mode"
    private const val GYRO_SENSITIVITY = "gyro_sensitivity"
    private const val GYRO_INVERT_X = "gyro_invert_x"
    private const val GYRO_INVERT_Y = "gyro_invert_y"
    private const val HUD_ON_PREFIX = "hud_on_"
    // ALPHA3_OVERLAY ("alpha3_overlay") — REMOVED (Aug 2026) with the overlay it gated. The stored
    // key is deliberately NOT migrated or cleaned up: nothing reads it, and leaving it costs one
    // dead boolean in the prefs file. See EngineActivity's removal comment and
    // GameFilesPreferences.resetLegacyTouchOverlayOnce, which repairs the state it could leave.

    // The controller button-hint bar is a native (Native HUD) element, but it only makes sense
    // alongside native menus, so it follows the DS/Native quick-set: All DS hides it, All Native
    // shows it. See [setAllGameUi].
    private const val CONTROLLER_TOOLTIPS_KEY = "hud_controller_tooltips"

    private var prefs: SharedPreferences? = null

    // Restorers for the flows that [init] only assigns WHEN A STORED VALUE EXISTS — the
    // `getString(...)?.let { }` ones, whose MutableStateFlow initialiser IS their only default site.
    // Clearing the prefs does not reset those (the `?.let` simply never fires), so [resetToDefaults]
    // replays these instead. Each entry is captured by [rememberDefault] at construction, i.e. before
    // any load, so it restores exactly the declared default and there is no second copy of any
    // default value to drift out of step.
    //
    // MUST be declared before the flows that register into it — Kotlin initialises object properties
    // top to bottom, and a flow calling rememberDefault() above this line would hit a null list.
    // Boolean/Float/Int flows need NO entry: their `getX(key, DEFAULT)` reads already return the
    // default once the prefs file is empty.
    private val partialLoadRestorers = mutableListOf<() -> Unit>()

    /** Register this flow's constructed value as its reset target. See [partialLoadRestorers]. */
    private fun <T> MutableStateFlow<T>.rememberDefault(): MutableStateFlow<T> {
        val declared = value
        partialLoadRestorers += { this.value = declared }
        return this
    }

    // Per-element Game UI mode (DS = companion draws it; VANILLA = native handles it). Pending
    // elements are locked to their VANILLA default and never persisted/changed.
    private val gameUiModeFlows: Map<String, MutableStateFlow<GameUiMode>> =
        GAME_UI_ELEMENTS.associate { it.key to MutableStateFlow(it.defaultMode) }

    // True while a saved "Custom" Game UI snapshot exists (drives whether the [Custom] quick-set pill
    // is tappable). Set when a hand-made mixed layout is snapshotted; loaded in init.
    private val customSnapshotFlow = MutableStateFlow(false)

    // Guards the per-element snapshot save so a bulk setAllGameUi() doesn't snapshot its own transient
    // mid-loop mixed states. Main-thread only.
    private var bulkGameUi = false

    // Where the conversation UI is drawn (BOTTOM / SPLIT / TOP). **Default SPLIT as of Aug 20 2026**
    // (was TOP since Jul 2026, and SPLIT before that), matching what [setAllGameUi]'s All DS preset
    // writes — so pressing that preset no longer moves this for a player who never touched it. This
    // MutableStateFlow init IS the fresh-install fallback: the load below passes null to getString
    // and only overrides when a value is actually stored, so there is no second default site.
    private val conversationLocationFlow = MutableStateFlow(ConversationLocation.SPLIT).rememberDefault()

    // Item-list layout for the two-panel screens (looting/pickpocket, barter): Classic grid vs
    // Shelf. One switch, all those contexts. Default CLASSIC (the proven layout).
    private val inventoryLayoutFlow = MutableStateFlow(InventoryLayout.CLASSIC).rememberDefault()

    // Spells tab density flow — removed (compact-only). Kept commented for reference.
    // private val spellsListStyleFlow = MutableStateFlow(SpellsListStyle.STANDARD)

    // Layout of the single-panel Inventory tab (List / Cards). Default CARDS. Unrelated to
    // inventoryLayoutFlow (Classic/Shelf) above.
    private val inventoryTabStyleFlow = MutableStateFlow(InventoryTabStyle.CARDS).rememberDefault()

    // Whether the pinned "Equipped (N)" drop-down bar at the bottom of the Inventory tab is hidden
    // (freeing space for an extra row of items). Default true (hidden) — worn items show inline
    // (showEquippedInList default true) and via the Equipped tab.
    private val hideEquippedBarFlow = MutableStateFlow(true)

    // Whether the companion screen dims itself to match how dark the game scene is. The bottom
    // screen renders UI at a fixed brightness, so at equal manual brightness it looks much
    // brighter than the top screen once the player is somewhere dark. Driven by the native
    // ambient-luminance signal (GameStateRepository.ambientLuminance); purely a translucent black
    // overlay — it never touches the device's real screen brightness. Default true (on).
    private val adaptiveDimmingFlow = MutableStateFlow(ADAPTIVE_DIMMING_DEFAULT)

    // How dark the companion is allowed to get in the DARKEST scene, as screen brightness
    // (1f = undimmed). Default 0.25f reproduces exactly the behaviour before these sliders existed,
    // where the ramp ended at a hardcoded 0.75 overlay opacity.
    //
    // THE LOWER BOUND IS THE LEGIBILITY GUARANTEE, not a taste default: this overlay sits above
    // every other companion layer (popups, toasts), so nothing can punch back through it, and a
    // player who drags this to the bottom in a pitch-dark cave must still be able to read the
    // screen. 0.15f is one modest step darker than the tested-and-approved 0.25f. It is enforced in
    // three places on purpose — the slider's range, the clamp in this setter, and the clamp in
    // [AdaptiveDimOverlay]'s mapping — so neither a corrupt stored value nor a future call site can
    // get past it. Do not lower it to "let people go darker"; turning the feature off is the
    // supported way to want something else.
    private val adaptiveDimMinBrightnessFlow = MutableStateFlow(ADAPTIVE_DIM_MIN_DEFAULT)

    // How bright the companion stays in the BRIGHTEST scene, as screen brightness. Default 1f =
    // fully clear outdoors, i.e. the pre-slider behaviour. Lowering it applies a baseline dim that
    // is present even in daylight, for players who find the bottom screen too bright everywhere.
    private val adaptiveDimMaxBrightnessFlow = MutableStateFlow(ADAPTIVE_DIM_MAX_DEFAULT)

    // How bright the companion stays OUTDOORS AT NIGHT — the same bright end of the ramp, chosen by
    // the night weight rather than by luminance. See [ADAPTIVE_DIM_NIGHT_MAX_RANGE] for why night
    // cannot share the ceiling above. Only ever LOWERS the effective ceiling: the mapping takes
    // min(day, night), so dragging the day slider down still darkens night too.
    private val adaptiveDimNightMaxBrightnessFlow =
        MutableStateFlow(ADAPTIVE_DIM_NIGHT_MAX_DEFAULT)

    // Whether the journal's chronological view turns pages as a spine-hinged 3D leaf instead of the
    // pager's plain horizontal slide. Purely visual — the two-column spread, the swipe gesture and
    // the page grouping are identical either way. **Default TRUE since Aug 9 2026**: it shipped OFF
    // while the effect was unfinished (the leaf was visibly clipped by the panel), and was turned on
    // by default once the overlay rewrite landed and it was approved on device. Change at BOTH this
    // init and the getBoolean load fallback.
    private val journalPageTurnFlow = MutableStateFlow(true)

    // Whether a remaining-duration countdown is shown beside each TIMED active effect (HUD effects
    // dropdown, Stats page list, effect detail popup). Permanent effects — abilities, diseases,
    // constant-effect worn enchantments — never show one regardless, because the exporter omits
    // the value for them entirely; this switch only governs the timed ones.
    //
    // Default TRUE, DELIBERATELY unlike OpenMW's own `show effect duration` setting (default
    // false). That default is a vanilla-fidelity choice for a HUD that has no room for it; the
    // companion screen exists precisely to show more than the game does out of the box, so this
    // ships visible and the switch is there for players who want the plainer list. Change at BOTH
    // this init and the getBoolean load fallback.
    private val effectTimersFlow = MutableStateFlow(true)
    // Interface sounds. Default ON — the feature exists because Developer Tools buttons gave no
    // sign a tap had registered, so shipping it off by default would leave that unfixed for anyone
    // who never finds the row.
    private val uiSoundsFlow = MutableStateFlow(true)
    private val uiSoundVolumeFlow = MutableStateFlow(UI_SOUND_VOLUME_DEFAULT)
    private val nightBrightnessFlow = MutableStateFlow(NIGHT_BRIGHTNESS_DEFAULT)
    private val interiorBrightnessFlow = MutableStateFlow(INTERIOR_BRIGHTNESS_DEFAULT)
    /** One flow per [DAY_FLOOR_WEATHERS] entry, keyed by WEATHER NAME (not the pref key) because
     *  that is what both the UI and the Lua command need. Built from the same single list the UI
     *  renders from, so a new weather cannot be half-wired. */
    private val dayBrightnessFlows: Map<String, MutableStateFlow<Float>> =
        DAY_FLOOR_WEATHERS.associate { it.weather to MutableStateFlow(DAY_BRIGHTNESS_DEFAULT) }
    private val favGearSlotsFlow = MutableStateFlow(FAV_SLOTS_DEFAULT)
    private val favMagicSlotsFlow = MutableStateFlow(FAV_SLOTS_DEFAULT)
    private val favMixedFlow = MutableStateFlow(false)

    // Whether the companion + DS overlays render in the game's own typeface instead of the Android
    // system serif/monospace. The face is MysticCards.ttf — OpenMW's SIL-OFL replacement for
    // Morrowind's Magic Cards, already bundled in the APK under
    // assets/libopenmw/resources/vfs/fonts/. NOT Morrowind's own font: that ships as a fixed 16 px
    // BITMAP atlas (.fnt + .tex), which cannot be an Android font resource at all, and which the
    // bottom screen would have to enlarge (a 14 sp line is 32 px at this 369 dpi panel) — so the
    // TTF lookalike is both the only practical option and the sharper one. Default TRUE: matching
    // the game's own typeface is the intended look, so it is on out of the box and the switch
    // exists to turn it OFF.
    private val vanillaFontFlow = MutableStateFlow(true)

    // The player's text size for everything the companion draws, as a multiplier on fontScale. It
    // scales TEXT only: layouts were built for this one 1240x1080 panel, so scaling dp as well
    // would stop screens fitting well before the text got usefully larger. The range is the price
    // of text-only: past 1.25 the fixed-height rows (stat bar, tab labels, split rows) clip.
    private val textSizeFlow = MutableStateFlow(TEXT_SIZE_DEFAULT)

    // The HUD minimap's pinch zoom, as a multiplier on its fixed crop (1.0 = the original view).
    private val minimapZoomFlow = MutableStateFlow(MINIMAP_ZOOM_DEFAULT)

    // Whether the TWO-screen profiles also draw the top-screen keyboard button the Single Screen
    // profile always has. Default off: the companion already has Show Keyboard, and this puts a
    // permanent control over the game view, so it is opt-in.
    private val topKeyboardButtonFlow = MutableStateFlow(false)

    // The same opt-in for the quick slot button, which the Single Screen profile always draws.
    private val topQuickSlotsButtonFlow = MutableStateFlow(false)

    // Where the player has put the top-screen conversation panel, per layout. Only SPLIT and TOP
    // have a top-screen panel; BOTTOM is never stored.
    private val conversationRectFlows: Map<ConversationLocation, MutableStateFlow<PanelRect?>> =
        listOf(ConversationLocation.SPLIT, ConversationLocation.TOP).associateWith { MutableStateFlow(null) }

    // Whether the Developer Tools action panel (add gold, max stats, god mode, …) is shown. These
    // are cheats and can change a save in ways normal play cannot, so this gates them behind a
    // deliberate opt-in rather than putting the buttons one tap from the pause menu. Default FALSE
    // — a fresh install never shows the panel. Persisted like any other pref, so it survives a
    // restart once turned on (turning it back off just hides the panel; nothing is undone).
    private val developerModeFlow = MutableStateFlow(false)

    // Whether equipped (worn) items are ALSO shown inline in the Inventory "All" list. Independent of
    // the bar: worn items are always reachable via the "Equipped" filter tab and/or the bar.
    // **Default FALSE as of Aug 20 2026** (was true — worn items listed inline, floated to the front
    // of their section): the equipment row is already on screen, so the inline duplicates are noise.
    // Brought into line with what [setAllGameUi]'s All DS preset writes, so pressing that preset no
    // longer changes this for a player who never touched it. Change at BOTH this init and the
    // getBoolean load fallback.
    private val showEquippedInListFlow = MutableStateFlow(false)

    // Where the looting / bartering service UIs are drawn (BOTTOM / SPLIT / TOP). Default SPLIT
    // (icon grid on top, controls on the bottom). TOP is pending — the menu greys that pill.
    private val lootingLocationFlow = MutableStateFlow(ScreenLocation.SPLIT).rememberDefault()
    private val barterLocationFlow = MutableStateFlow(ScreenLocation.SPLIT).rememberDefault()
    private val trainingLocationFlow = MutableStateFlow(ScreenLocation.BOTTOM).rememberDefault()
    private val spellBuyingLocationFlow = MutableStateFlow(ScreenLocation.BOTTOM).rememberDefault()
    private val repairLocationFlow = MutableStateFlow(ScreenLocation.BOTTOM).rememberDefault()
    private val travelLocationFlow = MutableStateFlow(ScreenLocation.BOTTOM).rememberDefault()
    private val restwaitLocationFlow = MutableStateFlow(ScreenLocation.BOTTOM).rememberDefault()
    private val crimeLocationFlow = MutableStateFlow(ScreenLocation.BOTTOM).rememberDefault()
    private val topPanelOpacityFlow = MutableStateFlow(1f)

    // Where the combat target's health bar is drawn (BOTTOM / TOP). Default TOP.
    private val targetHealthLocationFlow = MutableStateFlow(TargetHealthLocation.TOP).rememberDefault()
    private val persuasionLocationFlow = MutableStateFlow(PersuasionLocation.BOTTOM).rememberDefault()

    // Whether the player's vitals (health/magicka/fatigue) ALSO show on the top screen during
    // combat. Default true (also shown on the top screen).
    private val playerCombatFlow = MutableStateFlow(true)
    private val fpsOverlayFlow = MutableStateFlow(false)

    // Gyro aiming (Controls page). Default RANGED (Dec 9 2026): it only ever acts with a ranged
    // weapon or an aimed spell readied, which is when the small sticks are hardest to aim with.
    // Never applied on the Single Screen profile, which has no menu to turn it off from (see the
    // push in EngineActivity). The engine side is companion-gyro-aim.patch.
    private val gyroModeFlow = MutableStateFlow(GyroMode.RANGED)
    private val gyroSensitivityFlow = MutableStateFlow(GYRO_SENSITIVITY_DEFAULT)
    private val gyroInvertXFlow = MutableStateFlow(false)
    private val gyroInvertYFlow = MutableStateFlow(false)

    // HUD elements are always drawn on the bottom screen by the companion; this Boolean toggles
    // whether the NATIVE top-screen version is visible (true = On/visible, false = Off/hidden).
    // Keyed by HUD element key. Default Off for every element EXCEPT the crosshair (On) — the
    // companion draws the rest on the bottom screen. Actual native hiding is implemented separately.
    private val hudFlows: Map<String, MutableStateFlow<Boolean>> =
        HUD_ELEMENTS.associate { it.key to MutableStateFlow(hudDefaultOn(it.key)) }

    // Input section: whether a visible top-screen game cursor exists and can be steered with the
    // thumbstick. Default true (on). The actual cursor suppression lives in a native patch; this
    // only stores the preference. INDEPENDENT of touchInputFlow below — see setGameCursor.
    private val gameCursorFlow = MutableStateFlow(true)

    // Input section: direct touch-to-click on the top screen while a menu (GUI mode) is open —
    // tap a spot = a mouse click there. Default true (on). This only stores the preference; the
    // touch handler reads it to decide whether to inject the direct click. What it uniquely buys is
    // tapping while the cursor is HIDDEN: with the game cursor on, taps already reach the engine
    // through the ordinary visible-cursor path. INDEPENDENT of gameCursorFlow — see setTouchInput.
    private val touchInputFlow = MutableStateFlow(true)

    /** Default On/Off for a Native HUD element on first launch. The crosshair and the controller
     *  button-hint bar default On (the app ships in the all-Vanilla state, which shows the hint bar
     *  alongside the native menus); the companion draws every other HUD element on the bottom
     *  screen, so their native versions default Off. */
    private fun hudDefaultOn(key: String): Boolean = key == "hud_crosshair" || key == CONTROLLER_TOOLTIPS_KEY

    /** Load persisted values into the flows. Idempotent — safe to call on every compose. */
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        loadInto(p, context)
    }

    /**
     * Restore every companion setting to its shipped default — the "Default settings" button in
     * Developer Tools. Wipes the whole prefs file, so anything not modelled here (a key from an
     * older build, say) goes too.
     *
     * Deliberately re-runs [loadInto] against the now-EMPTY prefs rather than assigning defaults by
     * hand: every `getX(key, DEFAULT)` read in there already yields the default from an empty file,
     * so the reset cannot fall out of step with startup for any of them. The `?.let`-loaded flows
     * are the exception — they are simply not assigned when the key is missing — which is what
     * [partialLoadRestorers] covers, replayed first so [loadInto] can still override any of them.
     *
     * Not covered on purpose: FavouritesRepository, QuestPrefsRepository and CustomJournalRepository
     * live in their own stores and hold player-CREATED content (favourites, quest pins, hand-written
     * journal entries), which is not a "setting" and must not be destroyed by a settings reset.
     */
    fun resetToDefaults(context: Context) {
        val p = prefs ?: context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        // commit(), not apply(): this is a rare, explicit, user-initiated action and the file should
        // be genuinely empty on disk before anything reloads from it.
        p.edit().clear().commit()
        partialLoadRestorers.forEach { it() }
        loadInto(p, context)
    }

    /**
     * Restore ONLY the four Screen Dimming settings (the switch plus its three range sliders) — the
     * scoped reset button on that row.
     *
     * Deliberately narrow: it clears exactly its own keys and reassigns exactly its own flows, so
     * pressing it can never disturb Game Brightness, a layout, or anything else. That is the whole
     * point of a scoped reset — [resetToDefaults] already exists for the everything case, and a
     * player who has spent time on their layout must be able to undo a dimming experiment without
     * gambling the rest.
     *
     * Unlike [resetToDefaults] this DOES name its defaults, because there is no "clear these keys
     * and re-run the loader" shortcut for a subset. The drift that would otherwise create is closed
     * by reading the same `*_DEFAULT` constants [loadInto] reads — including
     * [ADAPTIVE_DIMMING_DEFAULT], which was hoisted out of a bare `true` for exactly this reason.
     */
    fun resetScreenDimming(context: Context) {
        adaptiveDimmingFlow.value = ADAPTIVE_DIMMING_DEFAULT
        adaptiveDimMinBrightnessFlow.value = ADAPTIVE_DIM_MIN_DEFAULT
        adaptiveDimMaxBrightnessFlow.value = ADAPTIVE_DIM_MAX_DEFAULT
        adaptiveDimNightMaxBrightnessFlow.value = ADAPTIVE_DIM_NIGHT_MAX_DEFAULT
        editor(context)
            .remove(ADAPTIVE_DIMMING)
            .remove(ADAPTIVE_DIM_MIN_BRIGHTNESS)
            .remove(ADAPTIVE_DIM_MAX_BRIGHTNESS)
            .remove(ADAPTIVE_DIM_NIGHT_MAX_BRIGHTNESS)
            .apply()
    }

    /**
     * Restore ONLY the two Game Brightness sliders — the scoped reset button on that row. Same
     * reasoning as [resetScreenDimming]; see its KDoc.
     *
     * The interior slider goes through [setInteriorBrightness] rather than being assigned directly,
     * because that value is a PASS-THROUGH to an OpenMW engine setting: the engine keeps its own
     * copy in settings.cfg and rewrites it, so restoring our default has to actually re-push, not
     * just change what we would push next launch. The night lift needs no equivalent — it is
     * re-pushed to Lua from the flow by EngineActivity's collector.
     */
    fun resetGameBrightness(context: Context) {
        nightBrightnessFlow.value = NIGHT_BRIGHTNESS_DEFAULT
        editor(context).remove(NIGHT_BRIGHTNESS).apply()
        setInteriorBrightness(context, INTERIOR_BRIGHTNESS_DEFAULT)
        // ALL TEN day floors, not just the preset ones: this button resets what the ROW SHOWS, and
        // the row draws a slider per weather. (That is the one place the two lists deliberately
        // differ from each other — the tiers write two, the reset clears ten.)
        DAY_FLOOR_WEATHERS.forEach { w ->
            dayBrightnessFlows.getValue(w.weather).value = DAY_BRIGHTNESS_DEFAULT
            editor(context).remove(w.key).apply()
        }
    }

    private fun loadInto(p: SharedPreferences, context: Context) {
        GAME_UI_ELEMENTS.forEach { el ->
            if (el.pending) {
                // Pending elements ignore any stored value — the mode is locked to VANILLA.
                gameUiModeFlows.getValue(el.key).value = GameUiMode.VANILLA
            } else {
                // Assigned unconditionally, falling back to el.defaultMode — which is the SAME
                // single default site gameUiModeFlows is constructed from, so no drift. It has to
                // be total rather than `?.let`: resetToDefaults() re-runs this against empty prefs
                // and would otherwise leave a DS element sitting on its old value.
                gameUiModeFlows.getValue(el.key).value =
                    p.getString(GAME_UI_PREFIX + el.key, null)
                        ?.let { runCatching { GameUiMode.valueOf(it) }.getOrNull() }
                        ?: el.defaultMode
            }
        }
        customSnapshotFlow.value = !p.getString(GAME_UI_CUSTOM, null).isNullOrEmpty()
        // If the loaded layout is already a Custom mix, make sure a snapshot exists (covers configs
        // made before this feature), so [Custom] is immediately tappable rather than dim-highlighted.
        if (gameUiIsMixed()) saveCustomSnapshot(context)
        // Game cursor and touch input load verbatim — either or both on are all valid states. The
        // one invalid state is BOTH OFF (no top-screen pointer input at all), which the setters
        // prevent; reconcile it here too, since a config persisted while both-off was briefly
        // reachable must not come back as a lockout. Touch input is the one turned back on (it is
        // the shipped default, and unlike the cursor it doesn't change what A does in native menus).
        gameCursorFlow.value = p.getBoolean(GAME_CURSOR, true)
        touchInputFlow.value = p.getBoolean(TOUCH_INPUT, true)
        if (!gameCursorFlow.value && !touchInputFlow.value) {
            touchInputFlow.value = true
            p.edit().putBoolean(TOUCH_INPUT, true).apply()
        }
        // BOTTOM was removed from the Conversation row on Aug 21 2026 (the offered options are
        // Native / DS(=SPLIT) / Top), so a stored BOTTOM is rejected here and falls back to the
        // SPLIT default — the same treatment a stale SPLIT gets on the Bottom/Top-only services
        // below. Without this a player who had picked Bottom would be stuck on a layout with no
        // pill lit and no way to change it. ConversationLocation.BOTTOM and everything that reads
        // it are deliberately KEPT (see CompanionScreen's conversation host) — only the option is
        // gone, not the code path.
        p.getString(CONVERSATION_LOCATION, null)
            ?.let { runCatching { ConversationLocation.valueOf(it) }.getOrNull() }
            ?.takeIf { it != ConversationLocation.BOTTOM }
            ?.let { conversationLocationFlow.value = it }
        // Item list style (Classic / Shelf) — REMOVED as an option Aug 21 2026. Classic is now the
        // only behaviour, so no stored value is loaded and the flow keeps its CLASSIC constructor
        // value forever. The SHELF enum constant and every `shelfMode` branch that reads it are
        // left in place (they are large, and deleting them is a separate change), simply never
        // reached. Deliberately NOT a rejecting `takeIf` like the rows above: there is no second
        // legal value here, so reading the key at all would only be a way to get one back.
        // p.getString(INVENTORY_LAYOUT, null)
        //     ?.let { runCatching { InventoryLayout.valueOf(it) }.getOrNull() }
        //     ?.let { inventoryLayoutFlow.value = it }
        // Spells tab density load — removed (compact-only):
        // p.getString(SPELLS_LIST_STYLE, null)
        //     ?.let { runCatching { SpellsListStyle.valueOf(it) }.getOrNull() }
        //     ?.let { spellsListStyleFlow.value = it }
        p.getString(INVENTORY_TAB_STYLE, null)
            ?.let { runCatching { InventoryTabStyle.valueOf(it) }.getOrNull() }
            ?.let { inventoryTabStyleFlow.value = it }
        hideEquippedBarFlow.value = p.getBoolean(HIDE_EQUIPPED_BAR, true)
        showEquippedInListFlow.value = p.getBoolean(SHOW_EQUIPPED_IN_LIST, false)
        adaptiveDimmingFlow.value = p.getBoolean(ADAPTIVE_DIMMING, ADAPTIVE_DIMMING_DEFAULT)
        // Clamped on read as well as on write (same reasoning as topPanelOpacity below): a stored
        // value from a corrupt prefs file, or from a build whose ranges differed, must never be able
        // to produce a darker overlay than the legibility floor allows.
        adaptiveDimMinBrightnessFlow.value =
            p.getFloat(ADAPTIVE_DIM_MIN_BRIGHTNESS, ADAPTIVE_DIM_MIN_DEFAULT)
                .coerceIn(ADAPTIVE_DIM_MIN_RANGE)
        adaptiveDimMaxBrightnessFlow.value =
            p.getFloat(ADAPTIVE_DIM_MAX_BRIGHTNESS, ADAPTIVE_DIM_MAX_DEFAULT)
                .coerceIn(ADAPTIVE_DIM_MAX_RANGE)
        adaptiveDimNightMaxBrightnessFlow.value =
            p.getFloat(ADAPTIVE_DIM_NIGHT_MAX_BRIGHTNESS, ADAPTIVE_DIM_NIGHT_MAX_DEFAULT)
                .coerceIn(ADAPTIVE_DIM_NIGHT_MAX_RANGE)
        journalPageTurnFlow.value = p.getBoolean(JOURNAL_PAGE_TURN, true)
        // Effect timers — REMOVED as an option Aug 21 2026; timed effects always show their
        // countdown. Not loaded, so the flow keeps its `true` constructor value. (Permanent effects
        // still never show one: the exporter omits the value for them entirely, which is a property
        // of the data, not of this setting.)
        // effectTimersFlow.value = p.getBoolean(EFFECT_TIMERS, true)
        uiSoundsFlow.value = p.getBoolean(UI_SOUNDS, true)
        uiSoundVolumeFlow.value = p.getFloat(UI_SOUND_VOLUME, UI_SOUND_VOLUME_DEFAULT)
            .coerceIn(UI_SOUND_VOLUME_RANGE)
        nightBrightnessFlow.value =
            p.getFloat(NIGHT_BRIGHTNESS, NIGHT_BRIGHTNESS_DEFAULT).coerceIn(NIGHT_BRIGHTNESS_RANGE)
        interiorBrightnessFlow.value =
            p.getFloat(INTERIOR_BRIGHTNESS, INTERIOR_BRIGHTNESS_DEFAULT)
                .coerceIn(INTERIOR_BRIGHTNESS_RANGE)
        DAY_FLOOR_WEATHERS.forEach { w ->
            dayBrightnessFlows.getValue(w.weather).value =
                p.getFloat(w.key, DAY_BRIGHTNESS_DEFAULT).coerceIn(DAY_BRIGHTNESS_RANGE)
        }
        favGearSlotsFlow.value =
            p.getInt(FAV_GEAR_SLOTS, FAV_SLOTS_DEFAULT).coerceIn(0, FAV_SLOTS_MAX)
        favMagicSlotsFlow.value =
            p.getInt(FAV_MAGIC_SLOTS, FAV_SLOTS_DEFAULT).coerceIn(0, FAV_SLOTS_MAX)
        favMixedFlow.value = p.getBoolean(FAV_MIXED, false)
        vanillaFontFlow.value = p.getBoolean(VANILLA_FONT, true)
        textSizeFlow.value = p.getFloat(TEXT_SIZE, TEXT_SIZE_DEFAULT).coerceIn(TEXT_SIZE_RANGE)
        minimapZoomFlow.value = p.getFloat(MINIMAP_ZOOM, MINIMAP_ZOOM_DEFAULT).coerceIn(MINIMAP_ZOOM_RANGE)
        topKeyboardButtonFlow.value = p.getBoolean(TOP_KEYBOARD_BUTTON, false)
        topQuickSlotsButtonFlow.value = p.getBoolean(TOP_QUICK_SLOTS_BUTTON, false)
        conversationRectFlows.forEach { (loc, flow) -> flow.value = readPanelRect(p, CONVERSATION_RECT + loc.name) }
        developerModeFlow.value = p.getBoolean(DEVELOPER_MODE, false)
        // Looting / bartering offer exactly [Native][DS] as of Aug 21 2026, where DS *is* the
        // split layout — so SPLIT is now the only value either can legitimately hold. Anything else
        // (a stored BOTTOM from before the change, or a TOP that was never buildable) is rejected
        // and falls back to the SPLIT default, so the row can never render with nothing lit.
        p.getString(LOOTING_LOCATION, null)
            ?.let { runCatching { ScreenLocation.valueOf(it) }.getOrNull() }
            ?.takeIf { it == ScreenLocation.SPLIT }
            ?.let { lootingLocationFlow.value = it }
        p.getString(BARTER_LOCATION, null)
            ?.let { runCatching { ScreenLocation.valueOf(it) }.getOrNull() }
            ?.takeIf { it == ScreenLocation.SPLIT }
            ?.let { barterLocationFlow.value = it }
        // Only BOTTOM / TOP are valid for these two (no Split). Reject a stale SPLIT from the earlier
        // build so it falls back to the BOTTOM default.
        p.getString(TRAINING_LOCATION, null)
            ?.let { runCatching { ScreenLocation.valueOf(it) }.getOrNull() }
            ?.takeIf { it != ScreenLocation.SPLIT }
            ?.let { trainingLocationFlow.value = it }
        p.getString(SPELLBUYING_LOCATION, null)
            ?.let { runCatching { ScreenLocation.valueOf(it) }.getOrNull() }
            ?.takeIf { it != ScreenLocation.SPLIT }
            ?.let { spellBuyingLocationFlow.value = it }
        p.getString(REPAIR_LOCATION, null)
            ?.let { runCatching { ScreenLocation.valueOf(it) }.getOrNull() }
            ?.takeIf { it != ScreenLocation.SPLIT }
            ?.let { repairLocationFlow.value = it }
        p.getString(TRAVEL_LOCATION, null)
            ?.let { runCatching { ScreenLocation.valueOf(it) }.getOrNull() }
            ?.takeIf { it != ScreenLocation.SPLIT }
            ?.let { travelLocationFlow.value = it }
        p.getString(RESTWAIT_LOCATION, null)
            ?.let { runCatching { ScreenLocation.valueOf(it) }.getOrNull() }
            ?.takeIf { it != ScreenLocation.SPLIT }
            ?.let { restwaitLocationFlow.value = it }
        p.getString(CRIME_LOCATION, null)
            ?.let { runCatching { ScreenLocation.valueOf(it) }.getOrNull() }
            ?.takeIf { it != ScreenLocation.SPLIT }
            ?.let { crimeLocationFlow.value = it }
        // Clamped on read as well as on write: a corrupt/out-of-range stored value must not produce
        // an invalid alpha (Compose throws on alpha outside 0..1).
        topPanelOpacityFlow.value = p.getFloat(TOP_PANEL_OPACITY, 1f).coerceIn(0f, 1f)
        p.getString(TARGET_HEALTH_LOCATION, null)
            ?.let { runCatching { TargetHealthLocation.valueOf(it) }.getOrNull() }
            ?.let { targetHealthLocationFlow.value = it }
        // Persuasion's Top option was hidden from the menu on Aug 21 2026 (the row is now
        // [Native][DS], DS = BOTTOM). PersuasionLocation.TOP and its top-screen panel are KEPT —
        // only the pill is gone — but a stored TOP is rejected here so nobody is left on a screen
        // choice the menu can no longer express or undo.
        p.getString(PERSUASION_LOCATION, null)
            ?.let { runCatching { PersuasionLocation.valueOf(it) }.getOrNull() }
            ?.takeIf { it != PersuasionLocation.TOP }
            ?.let { persuasionLocationFlow.value = it }
        playerCombatFlow.value = p.getBoolean(PLAYER_COMBAT, true)
        fpsOverlayFlow.value = p.getBoolean(FPS_OVERLAY, false)
        gyroModeFlow.value = p.getString(GYRO_MODE, null)
            ?.let { runCatching { GyroMode.valueOf(it) }.getOrNull() } ?: GyroMode.RANGED
        gyroSensitivityFlow.value =
            p.getFloat(GYRO_SENSITIVITY, GYRO_SENSITIVITY_DEFAULT).coerceIn(GYRO_SENSITIVITY_RANGE)
        gyroInvertXFlow.value = p.getBoolean(GYRO_INVERT_X, false)
        gyroInvertYFlow.value = p.getBoolean(GYRO_INVERT_Y, false)
        HUD_ELEMENTS.forEach { el ->
            hudFlows.getValue(el.key).value = p.getBoolean(HUD_ON_PREFIX + el.key, hudDefaultOn(el.key))
        }
    }

    /** The DS/Vanilla mode for a Game UI element (e.g. "game_ui_looting"). */
    fun gameUiModeFlow(key: String): StateFlow<GameUiMode> = gameUiModeFlows.getValue(key).asStateFlow()

    /** Set a Game UI element's mode and persist. No-op for pending (locked) elements. */
    fun setGameUiMode(context: Context, key: String, mode: GameUiMode) {
        val el = GAME_UI_ELEMENTS.firstOrNull { it.key == key } ?: return
        if (el.pending) return
        gameUiModeFlows.getValue(key).value = mode
        editor(context).putString(GAME_UI_PREFIX + key, mode.name).apply()
        // An individual row change that leaves the layout MIXED is a "Custom" layout — snapshot it so
        // [Custom] can restore it after the user later switches to All DS / All Native. Skipped
        // during a bulk setAllGameUi() (its mid-loop states are transient, and its final state is
        // uniform anyway, so the snapshot keeps holding the last real mix).
        if (!bulkGameUi && gameUiIsMixed()) saveCustomSnapshot(context)
    }

    /** Bulk-set every non-pending Game UI element to [mode] (the "All DS" / "All Native" quick-set
     *  buttons). Pending elements stay locked to VANILLA. Also flips the controller button-hint bar
     *  ([CONTROLLER_TOOLTIPS_KEY]): DS -> Off, Vanilla -> On (only useful when navigating native
     *  menus). **That write still happens during the early-game window, but does not take effect
     *  until the first journal entry** — the bar is forced on until then regardless of preset; see
     *  [controllerTooltipsEffectiveFlow]. DS additionally forces the Conversation Screen Layout to
     *  SPLIT (the other per-window
     *  layouts — Repair/Travel/Spell buying/Training/Persuasion — are left at their own settings)
     *  and turns "Show equipped in list" OFF.
     *  The Input section (Touch input / Game cursor) is deliberately NOT touched by either preset —
     *  it's the player's own choice and survives a quick-set. The same line applies to everything
     *  that moved to Developer Tools (see the body). The Item List Style that All DS used to force
     *  to SHELF is gone outright as of Aug 21 2026 — Classic is the only behaviour. All other Native
     *  HUD toggles are left untouched too; individual rows can still be overridden afterwards. */
    fun setAllGameUi(context: Context, mode: GameUiMode) {
        // Snapshot the current layout first if it's a Custom mix, so [Custom] can restore it even if
        // it wasn't captured by an earlier individual change. (No-op if the snapshot already matches.)
        if (gameUiIsMixed()) saveCustomSnapshot(context)
        bulkGameUi = true
        GAME_UI_ELEMENTS.filter { !it.pending }.forEach { setGameUiMode(context, it.key, mode) }
        bulkGameUi = false
        setHudOn(context, CONTROLLER_TOOLTIPS_KEY, on = mode == GameUiMode.VANILLA)
        // All DS also splits the DS conversation across both screens (Conversation layout -> SPLIT,
        // changed from TOP on Aug 20 2026) and hides worn items from the inventory list — with the
        // Game Menus all on DS, the equipment row is already on screen and the duplicate inline
        // entries are noise. The Item List Style it used to force no longer exists at all (Classic
        // is now the only behaviour). All Native changes nothing beyond the elements.
        //
        // Nothing here writes the settings that moved to Developer Tools on Aug 21 2026 — DS target
        // health bar, Player status in combat, Game font, Inventory tab style, Journal page turn.
        // Each already DEFAULTS to the value the presets are meant to land on (TOP / on / on /
        // Cards / on), so a fresh install and either preset all agree without a write; forcing them
        // would only take a deliberate choice away, which is the mistake the Item List Style
        // override made and the reason it was removed.
        if (mode == GameUiMode.DS) {
            setConversationLocation(context, ConversationLocation.SPLIT)
            setShowEquippedInList(context, false)
        }
    }

    /** Whether a saved "Custom" Game UI layout exists (backs the [Custom] quick-set pill's enabled
     *  state). */
    fun customSnapshotFlow(): StateFlow<Boolean> = customSnapshotFlow.asStateFlow()

    /** True when the non-pending Game UI elements are a mix of DS and Vanilla (not all one mode). */
    private fun gameUiIsMixed(): Boolean {
        val modes = GAME_UI_ELEMENTS.filter { !it.pending }.map { gameUiModeFlows.getValue(it.key).value }
        return modes.isNotEmpty() && !modes.all { it == GameUiMode.DS } && !modes.all { it == GameUiMode.VANILLA }
    }

    /** Persist the current non-pending element modes as the Custom snapshot. */
    private fun saveCustomSnapshot(context: Context) {
        val snapshot = GAME_UI_ELEMENTS.filter { !it.pending }
            .joinToString(",") { "${it.key}=${gameUiModeFlows.getValue(it.key).value.name}" }
        editor(context).putString(GAME_UI_CUSTOM, snapshot).apply()
        customSnapshotFlow.value = true
    }

    /** Re-apply the saved Custom snapshot (the [Custom] quick-set pill). No-op if none saved. Does
     *  not touch input mode / HUD — only the per-element Game UI layout. */
    fun restoreCustomGameUi(context: Context) {
        val snapshot = (prefs ?: return).getString(GAME_UI_CUSTOM, null)?.takeIf { it.isNotEmpty() } ?: return
        bulkGameUi = true
        snapshot.split(",").forEach { entry ->
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq)
                runCatching { GameUiMode.valueOf(entry.substring(eq + 1)) }.getOrNull()
                    ?.let { setGameUiMode(context, key, it) }
            }
        }
        bulkGameUi = false
    }

    fun hudOnFlow(key: String): StateFlow<Boolean> = hudFlows.getValue(key).asStateFlow()

    /** The controller button-hint bar is FORCED ON while the active save has no real journal
     *  entries — i.e. through character creation and the opening moments, where a new player is
     *  navigating native menus (race/class/birthsign) with a controller and the hint bar is the
     *  only thing naming the buttons. "All DS" turns the bar off as one of its side effects, which
     *  is right for a settled game and wrong for the first five minutes.
     *
     *  This is a DISPLAY OVERRIDE ONLY — nothing here writes a preference. [setAllGameUi] and the
     *  Controller tooltips row still set the stored value normally during the window; it simply
     *  does not take effect until the first journal entry lands, at which point these flows re-emit
     *  and the player's real choice applies.
     *
     *  Reuses the SAME "no real journal entries yet" test the map tap already uses as its
     *  character-created gate (`state.journalEntries.isNotEmpty()`) rather than adding a second
     *  notion of "early game". Note `state.journalEntries` holds only the GAME's entries — the
     *  player's own custom journal notes are merged in at the UI layer and deliberately not
     *  injected into it (see `rememberMergedJournal`), so writing a manual note cannot end the
     *  window early.
     *
     *  SAVE SWITCHING is safe by construction, not by caching: a load destroys the Lua player
     *  script, the fresh one's `onActive` calls `exportJournal()` with its count primed to -1 so
     *  even a zero-entry save emits `COMPANION_JOURNAL_START:0`/`_END:0`, and the repository
     *  REPLACES `journalEntries` wholesale on every `_END`. So switching an established character
     *  for a fresh one clears the list rather than carrying it over, and vice versa. The only gap
     *  is the sub-second window between the load and that first export, during which the previous
     *  save's entries still stand. */
    fun controllerTooltipsForcedFlow(): Flow<Boolean> =
        GameStateRepository.state
            .map { it.journalEntries.isEmpty() }
            .distinctUntilChanged()

    /** Controller tooltips as the ENGINE should see them: the stored preference, OR'd with the
     *  early-game force above. This is what gets pushed to native — never the raw preference.
     *
     *  [distinctUntilChanged] is load-bearing, not tidiness: `GameStateRepository.state` re-emits
     *  on every COMPANION_STATS tick (10 Hz), so without it this would fire a JNI push ten times a
     *  second forever. */
    fun controllerTooltipsEffectiveFlow(): Flow<Boolean> =
        combine(hudOnFlow(CONTROLLER_TOOLTIPS_KEY), controllerTooltipsForcedFlow()) { on, forced ->
            on || forced
        }.distinctUntilChanged()

    /** Set a HUD element's on/off state and persist. */
    fun setHudOn(context: Context, key: String, on: Boolean) {
        val flow = hudFlows[key] ?: return
        flow.value = on
        editor(context).putBoolean(HUD_ON_PREFIX + key, on).apply()
    }

    /** Input: whether touch / thumbsticks control the top-screen game cursor. */
    fun gameCursorFlow(): StateFlow<Boolean> = gameCursorFlow.asStateFlow()

    /** Input: whether a tap on the top screen directly clicks there while a menu is open. */
    fun touchInputFlow(): StateFlow<Boolean> = touchInputFlow.asStateFlow()

    /** Enable/disable direct touch-to-click and persist. Mostly independent of [setGameCursor] —
     *  this one governs whether a tap CLICKS, that one governs whether a steerable cursor is DRAWN,
     *  and either or BOTH may be on. The single constraint is that **at least one must stay on**:
     *  with both off there is no top-screen pointer input at all, which reads as a lockout rather
     *  than a setting. So turning this off while the cursor is also off turns the cursor ON. */
    fun setTouchInput(context: Context, enabled: Boolean) {
        touchInputFlow.value = enabled
        editor(context).putBoolean(TOUCH_INPUT, enabled).apply()
        if (!enabled && !gameCursorFlow.value) setGameCursor(context, true)
    }

    /** Item-list layout (CLASSIC grid / SHELF) for looting + barter — one shared switch. */
    fun inventoryLayoutFlow(): StateFlow<InventoryLayout> = inventoryLayoutFlow.asStateFlow()

    // Item list style setter — REMOVED with the option (Aug 21 2026). [inventoryLayoutFlow] is now
    // a constant CLASSIC; nothing may write it. Kept commented so the pref key's history is visible
    // if the Shelf layout is ever revived.
    // fun setInventoryLayout(context: Context, layout: InventoryLayout) {
    //     inventoryLayoutFlow.value = layout
    //     editor(context).putString(INVENTORY_LAYOUT, layout.name).apply()
    // }

    // Spells tab density accessor + setter — removed (compact-only). Kept commented for reference.
    // fun spellsListStyleFlow(): StateFlow<SpellsListStyle> = spellsListStyleFlow.asStateFlow()
    // fun setSpellsListStyle(context: Context, style: SpellsListStyle) {
    //     spellsListStyleFlow.value = style
    //     editor(context).putString(SPELLS_LIST_STYLE, style.name).apply()
    // }

    /** Layout of the single-panel Inventory tab (List / Cards). */
    fun inventoryTabStyleFlow(): StateFlow<InventoryTabStyle> = inventoryTabStyleFlow.asStateFlow()

    /** Set the Inventory tab layout and persist. */
    fun setInventoryTabStyle(context: Context, style: InventoryTabStyle) {
        inventoryTabStyleFlow.value = style
        editor(context).putString(INVENTORY_TAB_STYLE, style.name).apply()
    }

    /** Whether the pinned "Equipped (N)" bar at the bottom of the Inventory tab is hidden. */
    fun hideEquippedBarFlow(): StateFlow<Boolean> = hideEquippedBarFlow.asStateFlow()

    /** Set whether the Equipped bar is hidden and persist. */
    fun setHideEquippedBar(context: Context, hide: Boolean) {
        hideEquippedBarFlow.value = hide
        editor(context).putBoolean(HIDE_EQUIPPED_BAR, hide).apply()
    }

    /** Whether the companion screen dims to match the game scene's ambient light. */
    fun adaptiveDimmingFlow(): StateFlow<Boolean> = adaptiveDimmingFlow.asStateFlow()

    /** Set whether adaptive dimming is enabled and persist. */
    fun setAdaptiveDimming(context: Context, enabled: Boolean) {
        adaptiveDimmingFlow.value = enabled
        editor(context).putBoolean(ADAPTIVE_DIMMING, enabled).apply()
    }

    /** Master switch for the companion's own interface sounds. See [UiSounds]. */
    fun uiSoundsFlow(): StateFlow<Boolean> = uiSoundsFlow.asStateFlow()

    /** Set whether interface sounds play and persist. */
    fun setUiSounds(context: Context, enabled: Boolean) {
        uiSoundsFlow.value = enabled
        editor(context).putBoolean(UI_SOUNDS, enabled).apply()
    }

    /** Interface-sound level, 0f..1f, applied per play as the SoundPool stream volume. */
    fun uiSoundVolumeFlow(): StateFlow<Float> = uiSoundVolumeFlow.asStateFlow()

    /** Set the interface-sound level and persist. */
    fun setUiSoundVolume(context: Context, value: Float) {
        val v = value.coerceIn(UI_SOUND_VOLUME_RANGE)
        uiSoundVolumeFlow.value = v
        editor(context).putFloat(UI_SOUND_VOLUME, v).apply()
    }

    /** Screen brightness (1f = undimmed) the companion reaches in the DARKEST scene. */
    fun adaptiveDimMinBrightnessFlow(): StateFlow<Float> = adaptiveDimMinBrightnessFlow.asStateFlow()

    /** Set the darkest-scene brightness and persist. Clamped to [ADAPTIVE_DIM_MIN_RANGE] — that
     *  range's lower bound was a readability cap until Aug 20 2026 and is now 0f; the clamp itself
     *  stays, so a stored value can never sit outside what the slider can express. */
    fun setAdaptiveDimMinBrightness(context: Context, value: Float) {
        val v = value.coerceIn(ADAPTIVE_DIM_MIN_RANGE)
        adaptiveDimMinBrightnessFlow.value = v
        editor(context).putFloat(ADAPTIVE_DIM_MIN_BRIGHTNESS, v).apply()
    }

    /** Screen brightness (1f = undimmed) the companion keeps in the BRIGHTEST scene. */
    fun adaptiveDimMaxBrightnessFlow(): StateFlow<Float> = adaptiveDimMaxBrightnessFlow.asStateFlow()

    /** Set the brightest-scene brightness and persist. Clamped to [ADAPTIVE_DIM_MAX_RANGE]. */
    fun setAdaptiveDimMaxBrightness(context: Context, value: Float) {
        val v = value.coerceIn(ADAPTIVE_DIM_MAX_RANGE)
        adaptiveDimMaxBrightnessFlow.value = v
        editor(context).putFloat(ADAPTIVE_DIM_MAX_BRIGHTNESS, v).apply()
    }

    /** Screen brightness (1f = undimmed) the companion keeps OUTDOORS AT NIGHT. Blended in by
     *  `GameStateRepository.nightWeight`, and only ever as `min(day, night)` — see
     *  [ADAPTIVE_DIM_NIGHT_MAX_RANGE]. */
    fun adaptiveDimNightMaxBrightnessFlow(): StateFlow<Float> =
        adaptiveDimNightMaxBrightnessFlow.asStateFlow()

    /** Set the night bright-end brightness and persist. Clamped to
     *  [ADAPTIVE_DIM_NIGHT_MAX_RANGE]. */
    fun setAdaptiveDimNightMaxBrightness(context: Context, value: Float) {
        val v = value.coerceIn(ADAPTIVE_DIM_NIGHT_MAX_RANGE)
        adaptiveDimNightMaxBrightnessFlow.value = v
        editor(context).putFloat(ADAPTIVE_DIM_NIGHT_MAX_BRIGHTNESS, v).apply()
    }

    /**
     * Exterior NIGHT ambient lift, in relative-luminance units (0 = exact vanilla).
     *
     * Applied by `companion.lua`'s `applyNightAmbientFloor` via `CMP:night_brightness`, which
     * rewrites each weather record's night ambient colour. Floor-only correctness is structural,
     * not tuned: a weather's day ambient is a SEPARATE value that `TimeOfDayInterpolator::getValue`
     * returns unblended across the whole day window, so nothing set here can reach midday.
     */
    fun nightBrightnessFlow(): StateFlow<Float> = nightBrightnessFlow.asStateFlow()

    /** Set the exterior night ambient lift and persist. Clamped to [NIGHT_BRIGHTNESS_RANGE]. */
    fun setNightBrightness(context: Context, value: Float) {
        val v = value.coerceIn(NIGHT_BRIGHTNESS_RANGE)
        nightBrightnessFlow.value = v
        editor(context).putFloat(NIGHT_BRIGHTNESS, v).apply()
    }

    /**
     * OpenMW's `Shaders/minimum interior brightness` — the engine's own interior ambient FLOOR.
     *
     * A pass-through, not a reimplementation: the value is pushed to the engine by
     * `EngineActivity.setMinimumInteriorBrightness`, which parks it for the engine thread to apply
     * through the same `processChangedSettings` path the game's own settings window uses. Stored
     * here only so the DS options menu can show and restore it — the engine persists its own copy
     * to settings.cfg independently.
     */
    fun interiorBrightnessFlow(): StateFlow<Float> = interiorBrightnessFlow.asStateFlow()

    /** Set the engine's minimum interior brightness and persist. Clamped to
     *  [INTERIOR_BRIGHTNESS_RANGE]. */
    fun setInteriorBrightness(context: Context, value: Float) {
        val v = value.coerceIn(INTERIOR_BRIGHTNESS_RANGE)
        interiorBrightnessFlow.value = v
        editor(context).putFloat(INTERIOR_BRIGHTNESS, v).apply()
    }

    /**
     * The DAY ambient floor for one weather, keyed by its engine name (see [DayFloorWeather]).
     * Throws for an unknown weather rather than returning a dead flow — that can only be a typo in
     * [DAY_FLOOR_WEATHERS] or a caller inventing a name, and failing silently would present a
     * slider that does nothing.
     */
    fun dayBrightnessFlow(weather: String): StateFlow<Float> =
        dayBrightnessFlows.getValue(weather).asStateFlow()

    /** Set one weather's DAY ambient floor and persist. Clamped to [DAY_BRIGHTNESS_RANGE]. */
    fun setDayBrightness(context: Context, weather: String, value: Float) {
        val v = value.coerceIn(DAY_BRIGHTNESS_RANGE)
        dayBrightnessFlows.getValue(weather).value = v
        val key = DAY_FLOOR_WEATHERS.first { it.weather == weather }.key
        editor(context).putFloat(key, v).apply()
    }

    /**
     * Set BOTH Game Brightness floors at once from a [GameBrightnessPreset].
     *
     * A convenience over the two sliders, not a third setting: it writes through the same
     * [setNightBrightness] / [setInteriorBrightness] setters, so the clamping, the persistence and
     * — critically — the interior value's push to the engine all happen exactly as they do when the
     * sliders are dragged by hand. There is deliberately NO stored "which preset is selected" flag;
     * see [GameBrightnessPreset.of].
     */
    fun setGameBrightnessPreset(context: Context, preset: GameBrightnessPreset) {
        setNightBrightness(context, preset.night)
        setInteriorBrightness(context, preset.interior)
        // Reaches into a Screen Dimming setting on purpose — see GameBrightnessPreset's KDoc. Still
        // the real setter, so its own clamp to ADAPTIVE_DIM_NIGHT_MAX_RANGE applies as usual.
        setAdaptiveDimNightMaxBrightness(context, preset.dimNightMax)
        // ALL TEN weathers, each taking its own group's floor (see floorFor). As of Aug 22 2026 a
        // tier does touch ordinary daylight — Blinding lifts a clear day from 0.552 to 0.80 — so the
        // row's footer no longer claims otherwise.
        DAY_FLOOR_WEATHERS.forEach { setDayBrightness(context, it.weather, preset.floorFor(it)) }
    }

    /**
     * How many HUD favourite GEAR slots to show (0..[FAV_SLOTS_MAX]).
     *
     * This is a VISIBILITY count, not a storage width: [FAV_SLOTS_MAX] slots are always persisted,
     * so lowering it hides favourites rather than destroying them and raising it brings them back.
     * 0 hides the whole FAV. GEAR group.
     */
    fun favGearSlotsFlow(): StateFlow<Int> = favGearSlotsFlow.asStateFlow()

    /** Set the visible HUD favourite gear slot count and persist. Clamped to 0..[FAV_SLOTS_MAX]. */
    fun setFavGearSlots(context: Context, value: Int) {
        val v = value.coerceIn(0, FAV_SLOTS_MAX)
        favGearSlotsFlow.value = v
        editor(context).putInt(FAV_GEAR_SLOTS, v).apply()
    }

    /** How many HUD favourite SPELL slots to show (0..[FAV_SLOTS_MAX]). See [favGearSlotsFlow]. */
    fun favMagicSlotsFlow(): StateFlow<Int> = favMagicSlotsFlow.asStateFlow()

    /** Set the visible HUD favourite spell slot count and persist. Clamped to 0..[FAV_SLOTS_MAX]. */
    fun setFavMagicSlots(context: Context, value: Int) {
        val v = value.coerceIn(0, FAV_SLOTS_MAX)
        favMagicSlotsFlow.value = v
        editor(context).putInt(FAV_MAGIC_SLOTS, v).apply()
    }

    // ---- Side-oriented aliases ------------------------------------------------------------
    //
    // The two count preferences are named by CONTENT ("gear", "magic") because that is what the
    // groups held when they were written, but they have always really been per-SIDE counts: the
    // magic count sizes the bottom-LEFT group and the gear count the bottom-RIGHT one. Mixed mode
    // decouples content from side, so the HUD and the options row address them positionally
    // through these aliases. The storage keys are deliberately NOT renamed — that would orphan
    // every existing player's setting for no benefit.

    /** Visible slot count for the bottom-LEFT group. Same value as [favMagicSlotsFlow]. */
    fun favLeftSlotsFlow(): StateFlow<Int> = favMagicSlotsFlow.asStateFlow()

    /** Visible slot count for the bottom-RIGHT group. Same value as [favGearSlotsFlow]. */
    fun favRightSlotsFlow(): StateFlow<Int> = favGearSlotsFlow.asStateFlow()

    fun setFavSlots(context: Context, side: FavSide, value: Int) =
        if (side == FavSide.LEFT) setFavMagicSlots(context, value) else setFavGearSlots(context, value)

    fun favSlotsFlow(side: FavSide): StateFlow<Int> =
        if (side == FavSide.LEFT) favLeftSlotsFlow() else favRightSlotsFlow()

    /**
     * Whether the HUD favourite groups accept BOTH spells and items (opt-in; default off).
     *
     * Off (the shipped default) each side is single-purpose exactly as it always was: spells
     * bottom-left, gear bottom-right, and the long-press menu puts a favourite in its own group
     * without asking. On, either side takes either kind and the menu asks which side to use, so a
     * player who wants 2 spells and 6 items can have that inside the same 4 + 4 slots.
     *
     * Turning it off again hides nothing and deletes nothing: the assignments keep their stored
     * side and kind, so a spell sitting in the right-hand group stays there and keeps working. It
     * is only the ASSIGNMENT flow that reverts to the old no-questions behaviour.
     */
    fun favMixedFlow(): StateFlow<Boolean> = favMixedFlow.asStateFlow()

    /** Enable or disable mixed favourite slots and persist. */
    fun setFavMixed(context: Context, enabled: Boolean) {
        favMixedFlow.value = enabled
        editor(context).putBoolean(FAV_MIXED, enabled).apply()
    }

    /** Whether the journal's chronological view uses the spine-hinged page-turn animation. */
    fun journalPageTurnFlow(): StateFlow<Boolean> = journalPageTurnFlow.asStateFlow()

    /** Set whether the journal page-turn animation is enabled and persist. */
    fun setJournalPageTurn(context: Context, enabled: Boolean) {
        journalPageTurnFlow.value = enabled
        editor(context).putBoolean(JOURNAL_PAGE_TURN, enabled).apply()
    }

    /** Whether timed active effects show a remaining-duration countdown. Permanent effects never
     *  do, independently of this. */
    fun effectTimersFlow(): StateFlow<Boolean> = effectTimersFlow.asStateFlow()

    // Effect timers setter — REMOVED with the option (Aug 21 2026); timers are always on.
    // fun setEffectTimers(context: Context, enabled: Boolean) {
    //     effectTimersFlow.value = enabled
    //     editor(context).putBoolean(EFFECT_TIMERS, enabled).apply()
    // }

    /** Whether the companion + DS overlays use the game's typeface (MysticCards) instead of the
     *  Android system serif/monospace. Deliberately NOT read by the options menu, which stays on
     *  the system fonts so this switch can always be found and turned back off. */
    fun vanillaFontFlow(): StateFlow<Boolean> = vanillaFontFlow.asStateFlow()

    /** Set whether the game typeface is used and persist. */
    fun setVanillaFont(context: Context, enabled: Boolean) {
        vanillaFontFlow.value = enabled
        editor(context).putBoolean(VANILLA_FONT, enabled).apply()
    }

    /** Text size multiplier for everything the companion draws (fontScale only, never dp). */
    fun textSizeFlow(): StateFlow<Float> = textSizeFlow.asStateFlow()

    /** Set the companion text size and persist. Clamped to [TEXT_SIZE_RANGE]. */
    fun setTextSize(context: Context, scale: Float) {
        val v = scale.coerceIn(TEXT_SIZE_RANGE)
        textSizeFlow.value = v
        editor(context).putFloat(TEXT_SIZE, v).apply()
    }

    /** The HUD minimap's zoom multiplier (1.0 = the original fixed view). */
    fun minimapZoomFlow(): StateFlow<Float> = minimapZoomFlow.asStateFlow()

    /** Set the HUD minimap zoom and persist. Clamped to [MINIMAP_ZOOM_RANGE]. Called once when a
     *  pinch ends, not per frame: the live value during the gesture is held by the minimap itself. */
    fun setMinimapZoom(context: Context, zoom: Float) {
        val v = zoom.coerceIn(MINIMAP_ZOOM_RANGE)
        minimapZoomFlow.value = v
        editor(context).putFloat(MINIMAP_ZOOM, v).apply()
    }

    /** Whether a two-screen profile also draws the top-screen keyboard button. */
    fun topKeyboardButtonFlow(): StateFlow<Boolean> = topKeyboardButtonFlow.asStateFlow()

    /** Set whether the top-screen keyboard button is drawn on a two-screen profile, and persist. */
    fun setTopKeyboardButton(context: Context, enabled: Boolean) {
        topKeyboardButtonFlow.value = enabled
        editor(context).putBoolean(TOP_KEYBOARD_BUTTON, enabled).apply()
    }

    /** Whether a two-screen profile also draws the top-screen quick slot button. */
    fun topQuickSlotsButtonFlow(): StateFlow<Boolean> = topQuickSlotsButtonFlow.asStateFlow()

    /** Set whether the top-screen quick slot button is drawn on a two-screen profile, and persist. */
    fun setTopQuickSlotsButton(context: Context, enabled: Boolean) {
        topQuickSlotsButtonFlow.value = enabled
        editor(context).putBoolean(TOP_QUICK_SLOTS_BUTTON, enabled).apply()
    }

    /** The player's position and size for the top-screen conversation panel in [location] (SPLIT or
     *  TOP), or null if it has never been moved. */
    fun conversationRectFlow(location: ConversationLocation): StateFlow<PanelRect?> =
        (conversationRectFlows[location] ?: MutableStateFlow(null)).asStateFlow()

    /** Save where the top-screen conversation panel for [location] has been moved/resized to. */
    fun setConversationRect(context: Context, location: ConversationLocation, rect: PanelRect) {
        val flow = conversationRectFlows[location] ?: return
        flow.value = rect
        writePanelRect(editor(context), CONVERSATION_RECT + location.name, rect).apply()
    }

    /** Put both top-screen conversation panels back to their default layout. */
    fun resetConversationRects(context: Context) {
        val e = editor(context)
        conversationRectFlows.forEach { (loc, flow) ->
            flow.value = null
            listOf("_x", "_y", "_w", "_h").forEach { e.remove(CONVERSATION_RECT + loc.name + it) }
        }
        e.apply()
    }

    // A rect is stored only as a whole; a missing or partial one (e.g. from an interrupted write)
    // reads as "never moved" rather than as a half-default panel.
    private fun readPanelRect(p: SharedPreferences, key: String): PanelRect? {
        val parts = listOf("_x", "_y", "_w", "_h").map { key + it }
        if (!parts.all { p.contains(it) }) return null
        val (x, y, w, h) = parts.map { p.getFloat(it, 0f) }
        return PanelRect(x, y, w, h)
    }

    private fun writePanelRect(e: SharedPreferences.Editor, key: String, r: PanelRect) =
        e.putFloat(key + "_x", r.x).putFloat(key + "_y", r.y)
            .putFloat(key + "_w", r.w).putFloat(key + "_h", r.h)

    /** Whether the Developer Tools action panel (cheats / test helpers) is shown. */
    fun developerModeFlow(): StateFlow<Boolean> = developerModeFlow.asStateFlow()

    /** Set whether Developer Tools actions are shown and persist. */
    fun setDeveloperMode(context: Context, enabled: Boolean) {
        developerModeFlow.value = enabled
        editor(context).putBoolean(DEVELOPER_MODE, enabled).apply()
    }

    /** Whether worn items are also shown inline in the Inventory "All" list. */
    fun showEquippedInListFlow(): StateFlow<Boolean> = showEquippedInListFlow.asStateFlow()

    /** Set whether worn items show inline in the Inventory list and persist. */
    fun setShowEquippedInList(context: Context, show: Boolean) {
        showEquippedInListFlow.value = show
        editor(context).putBoolean(SHOW_EQUIPPED_IN_LIST, show).apply()
    }

    /** Where the conversation UI is drawn (BOTTOM / SPLIT / TOP). */
    fun conversationLocationFlow(): StateFlow<ConversationLocation> = conversationLocationFlow.asStateFlow()

    /** Set the conversation location and persist. */
    fun setConversationLocation(context: Context, loc: ConversationLocation) {
        conversationLocationFlow.value = loc
        editor(context).putString(CONVERSATION_LOCATION, loc.name).apply()
    }

    /** Where the looting UI is drawn (BOTTOM / SPLIT / TOP). */
    fun lootingLocationFlow(): StateFlow<ScreenLocation> = lootingLocationFlow.asStateFlow()

    /** Set the looting location and persist. */
    fun setLootingLocation(context: Context, loc: ScreenLocation) {
        lootingLocationFlow.value = loc
        editor(context).putString(LOOTING_LOCATION, loc.name).apply()
    }

    /** Where the bartering UI is drawn (BOTTOM / SPLIT / TOP). */
    fun barterLocationFlow(): StateFlow<ScreenLocation> = barterLocationFlow.asStateFlow()

    /** Set the bartering location and persist. */
    fun setBarterLocation(context: Context, loc: ScreenLocation) {
        barterLocationFlow.value = loc
        editor(context).putString(BARTER_LOCATION, loc.name).apply()
    }

    /** Where the training popup is drawn (BOTTOM / SPLIT; TOP pending). */
    fun trainingLocationFlow(): StateFlow<ScreenLocation> = trainingLocationFlow.asStateFlow()

    /** Set the training popup location and persist. */
    fun setTrainingLocation(context: Context, loc: ScreenLocation) {
        trainingLocationFlow.value = loc
        editor(context).putString(TRAINING_LOCATION, loc.name).apply()
    }

    /** Where the spell-buying popup is drawn (BOTTOM / SPLIT; TOP pending). */
    fun spellBuyingLocationFlow(): StateFlow<ScreenLocation> = spellBuyingLocationFlow.asStateFlow()

    /** Set the spell-buying popup location and persist. */
    fun setSpellBuyingLocation(context: Context, loc: ScreenLocation) {
        spellBuyingLocationFlow.value = loc
        editor(context).putString(SPELLBUYING_LOCATION, loc.name).apply()
    }

    /** Where the repair popup is drawn (BOTTOM; TOP pending). */
    fun repairLocationFlow(): StateFlow<ScreenLocation> = repairLocationFlow.asStateFlow()

    /** Set the repair popup location and persist. */
    fun setRepairLocation(context: Context, loc: ScreenLocation) {
        repairLocationFlow.value = loc
        editor(context).putString(REPAIR_LOCATION, loc.name).apply()
    }

    /** Where the travel popup is drawn (BOTTOM; TOP pending). */
    fun travelLocationFlow(): StateFlow<ScreenLocation> = travelLocationFlow.asStateFlow()

    /** Set the travel popup location and persist. */
    fun setTravelLocation(context: Context, loc: ScreenLocation) {
        travelLocationFlow.value = loc
        editor(context).putString(TRAVEL_LOCATION, loc.name).apply()
    }

    /** Where the rest/wait popup is drawn (BOTTOM; TOP pending — the overlay is bottom-only today). */
    fun restwaitLocationFlow(): StateFlow<ScreenLocation> = restwaitLocationFlow.asStateFlow()

    /** Set the rest/wait popup location and persist. */
    fun setRestwaitLocation(context: Context, loc: ScreenLocation) {
        restwaitLocationFlow.value = loc
        editor(context).putString(RESTWAIT_LOCATION, loc.name).apply()
    }

    /** Where the crime alert toast is drawn (BOTTOM; TOP pending — the toast is bottom-only today). */
    fun crimeLocationFlow(): StateFlow<ScreenLocation> = crimeLocationFlow.asStateFlow()

    /** Set the crime-alert location and persist. */
    fun setCrimeLocation(context: Context, loc: ScreenLocation) {
        crimeLocationFlow.value = loc
        editor(context).putString(CRIME_LOCATION, loc.name).apply()
    }

    /** Background-fill opacity (0f..1f) of DS overlay panels on the TOP screen. 1f = opaque. */
    fun topPanelOpacityFlow(): StateFlow<Float> = topPanelOpacityFlow.asStateFlow()

    /** Set the top-screen panel opacity and persist. Clamped to 0..1. */
    fun setTopPanelOpacity(context: Context, value: Float) {
        val v = value.coerceIn(0f, 1f)
        topPanelOpacityFlow.value = v
        editor(context).putFloat(TOP_PANEL_OPACITY, v).apply()
    }

    /** Where the combat target's health bar is drawn (BOTTOM / TOP). */
    fun targetHealthLocationFlow(): StateFlow<TargetHealthLocation> = targetHealthLocationFlow.asStateFlow()

    /** Set the target-health location and persist. */
    fun setTargetHealthLocation(context: Context, loc: TargetHealthLocation) {
        targetHealthLocationFlow.value = loc
        editor(context).putString(TARGET_HEALTH_LOCATION, loc.name).apply()
    }

    /** Where the persuasion popup is drawn (BOTTOM / TOP — both implemented). */
    fun persuasionLocationFlow(): StateFlow<PersuasionLocation> = persuasionLocationFlow.asStateFlow()

    /** Set the persuasion popup location and persist. */
    fun setPersuasionLocation(context: Context, loc: PersuasionLocation) {
        persuasionLocationFlow.value = loc
        editor(context).putString(PERSUASION_LOCATION, loc.name).apply()
    }

    /** Whether player vitals also show on the top screen during combat. */
    fun playerCombatFlow(): StateFlow<Boolean> = playerCombatFlow.asStateFlow()

    /** Enable/disable the top-screen player-combat vitals overlay and persist. */
    fun setPlayerCombat(context: Context, enabled: Boolean) {
        playerCombatFlow.value = enabled
        editor(context).putBoolean(PLAYER_COMBAT, enabled).apply()
    }

    /** Whether the FPS counter / frametime graph shows on the game screen. */
    fun fpsOverlayFlow(): StateFlow<Boolean> = fpsOverlayFlow.asStateFlow()

    /** Enable/disable the on-screen FPS overlay and persist. */
    fun setFpsOverlay(context: Context, enabled: Boolean) {
        fpsOverlayFlow.value = enabled
        editor(context).putBoolean(FPS_OVERLAY, enabled).apply()
    }

    /** When the gyroscope turns the camera. */
    fun gyroModeFlow(): StateFlow<GyroMode> = gyroModeFlow.asStateFlow()

    fun setGyroMode(context: Context, mode: GyroMode) {
        gyroModeFlow.value = mode
        editor(context).putString(GYRO_MODE, mode.name).apply()
    }

    /** Gyro sensitivity multiplier (1.0 = the engine's own speed). */
    fun gyroSensitivityFlow(): StateFlow<Float> = gyroSensitivityFlow.asStateFlow()

    /** Set the gyro sensitivity and persist. Clamped to [GYRO_SENSITIVITY_RANGE]. */
    fun setGyroSensitivity(context: Context, value: Float) {
        val v = value.coerceIn(GYRO_SENSITIVITY_RANGE)
        gyroSensitivityFlow.value = v
        editor(context).putFloat(GYRO_SENSITIVITY, v).apply()
    }

    /** Whether gyro left/right is reversed. */
    fun gyroInvertXFlow(): StateFlow<Boolean> = gyroInvertXFlow.asStateFlow()

    fun setGyroInvertX(context: Context, inverted: Boolean) {
        gyroInvertXFlow.value = inverted
        editor(context).putBoolean(GYRO_INVERT_X, inverted).apply()
    }

    /** Whether gyro up/down is reversed. */
    fun gyroInvertYFlow(): StateFlow<Boolean> = gyroInvertYFlow.asStateFlow()

    fun setGyroInvertY(context: Context, inverted: Boolean) {
        gyroInvertYFlow.value = inverted
        editor(context).putBoolean(GYRO_INVERT_Y, inverted).apply()
    }

    /** Enable/disable the top-screen game cursor and persist. Mostly independent of [setTouchInput]
     *  (see there) — either or both may be on, but at least one must stay on, so turning this off
     *  while touch input is also off turns touch input ON.
     *  The two do share the engine's single cursor position (`MouseManager::mGuiCursorX/Y`),
     *  which composes fine with no coordination: a tap SETS it absolutely, the thumbstick ADDS to it
     *  relatively, last input wins — ordinary mouse-plus-trackpad behaviour.
     *
     *  NOTE turning this on also changes what **A** does in NATIVE menus: with a cursor
     *  present the engine treats A as a mouse click at the cursor instead of "activate the
     *  highlighted item" (the `mGamepadGuiCursorEnabled` branches in `controllermanager.cpp`). D-pad
     *  highlight navigation is unaffected. That is pre-existing engine behaviour tied to the cursor,
     *  not to touch input — surfaced in this option's description and on the DS Controls page. */
    fun setGameCursor(context: Context, enabled: Boolean) {
        gameCursorFlow.value = enabled
        editor(context).putBoolean(GAME_CURSOR, enabled).apply()
        if (!enabled && !touchInputFlow.value) setTouchInput(context, true)
    }

    private fun editor(context: Context): SharedPreferences.Editor {
        val p = prefs ?: context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }
        return p.edit()
    }
}
