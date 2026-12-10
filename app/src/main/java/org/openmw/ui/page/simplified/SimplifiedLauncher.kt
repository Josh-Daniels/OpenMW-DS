package org.openmw.ui.page.simplified

import org.openmw.utils.GameplayOptions
import org.openmw.ui.controls.TouchControls
import android.database.sqlite.SQLiteDatabase
import android.system.Os
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import org.openmw.ui.theme.GAME_FONT_SIZE_SCALE
import org.openmw.ui.theme.loadGameFont
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openmw.BuildConfig
import org.openmw.Constants
import org.openmw.IdentifyScreenActivity
import org.openmw.R
import org.openmw.fragments.USER_CFG_DEFAULT_LINE
import org.openmw.ui.controls.UIStateManager
import org.openmw.ui.controls.UIStateManager.customCFG
import org.openmw.ui.page.main.MainPageViewModel
import org.openmw.ui.page.mod.ModAssistantViewModel
import org.openmw.ui.page.mod.ModValue
import org.openmw.ui.page.mod.defaultEnabledFor
import org.openmw.ui.page.mod.isTamrielData
import org.openmw.ui.page.mod.readModValues
import org.openmw.ui.page.mod.sortedByDefaultLoadOrder
import org.openmw.ui.page.setting.SettingRow
import org.openmw.ui.view.RESOLUTION_TIER_NATIVE
import org.openmw.ui.view.applyGameScreenResolution
import org.openmw.ui.view.gameScreenRealSize
import org.openmw.ui.theme.MwBone
import org.openmw.ui.theme.MwBoneBright
import org.openmw.ui.theme.MwBoneDim
import org.openmw.ui.theme.MwBronze
import org.openmw.ui.theme.MwBronzeDark
import org.openmw.ui.theme.MwBronzeLight
import org.openmw.ui.theme.MwFloatStone
import org.openmw.ui.theme.MwSlotBg
import org.openmw.ui.theme.MwStoneDark
import org.openmw.ui.theme.MwSlotWorn
import org.openmw.ui.view.AlphaMigrationButtons
import org.openmw.ui.view.BackgroundAnimation
import org.openmw.ui.view.SetupButton
import org.openmw.ui.view.attemptLaunchGame
import org.openmw.ui.view.resetUserSettingsFile
import org.openmw.utils.AlphaMigration
import org.openmw.utils.ApkInstaller
import org.openmw.utils.BugReport
import org.openmw.utils.DisplayRoles
import org.openmw.utils.FileBrowserMode
import org.openmw.utils.InstallResult
import org.openmw.utils.FileBrowserPopup
import org.openmw.utils.GameFilesPreferences
import org.openmw.utils.GameFilesPreferences.readCodeGroup
import org.openmw.utils.IniSettings
import org.openmw.utils.MToast
import org.openmw.utils.ModSetupCheck
import org.openmw.utils.OpenMWConfigUtils
import org.openmw.utils.ReleaseNotes
import org.openmw.utils.UpdateChecker
import org.openmw.utils.UpdateInfo
import org.openmw.utils.UpdateState
import org.openmw.utils.stringRes
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import java.io.File

/** How long the mod panel watches openmw.cfg for a late async write after a refresh trigger.
 *  `processSelectedFolder` writes it fire-and-forget, so "the path was saved" does not mean "the
 *  cfg is on disk yet". ~2s of cheap stat() polling, then it stops; a full re-read only happens
 *  when the file actually changed. */
private const val CFG_SETTLE_ATTEMPTS = 10
private const val CFG_SETTLE_DELAY_MS = 200L

/**
 * Reads openmw.cfg immediately, then WATCHES it for [CFG_SETTLE_ATTEMPTS] × [CFG_SETTLE_DELAY_MS]
 * and re-reads whenever it actually changes, handing every read to [onValues].
 *
 * Shared by the mod load-order panel and the Add-Mods button's count, because both face the same
 * race: the writes behind a refresh trigger (`processSelectedFolder`, `modPathSelection`) are
 * fire-and-forget, so "the selection was made" does not mean "the cfg is on disk yet". Watching the
 * FILE rather than retrying-while-empty also covers switching from one valid folder to another,
 * where the stale read is non-empty and a retry-on-empty would never fire.
 */
private suspend fun collectSettledModValues(onValues: (List<ModValue>) -> Unit) {
    val cfg = File(Constants.USER_OPENMW_CFG)
    fun cfgStamp() = cfg.lastModified() to cfg.length()

    var stamp = cfgStamp()
    onValues(readModValues())

    repeat(CFG_SETTLE_ATTEMPTS) {
        delay(CFG_SETTLE_DELAY_MS)
        val current = cfgStamp()
        if (current != stamp) {
            stamp = current
            onValues(readModValues())
        }
    }
}

/** A cfg path as written may be quoted (`modPathSelection` emits `data="<folder>"`) and may carry a
 *  trailing slash. Everything that compares or opens one of these paths goes through this. */
private fun normPath(path: String) = path.trim().trim('"').trimEnd('/')

/**
 * Whether the stored game-files path is a real selection.
 *
 * `null` means the DataStore has not emitted yet — a state EVERY cold open passes through, since
 * `getGameFilesUriState` is an async flow collected with `initial = null`. `""` is written by
 * `MainPageViewModel` when a selection fails validation, and `"Game Files: "` is a legacy sentinel
 * the older screens still test for. None of the three identifies a game folder, and telling them
 * apart from a real path is the whole job here — see [addedModFolders] for why conflating "not loaded
 * yet" with "no game folder" was actively dangerous.
 *
 * One predicate shared by the screen's `gameFilesMissing` and [addedModFolders], so the button's
 * label and the removable-folder list can never disagree about whether the game folder is known.
 */
private fun gameFilesConfigured(savedPath: String?) =
    !savedPath.isNullOrBlank() && savedPath != "Game Files: "

// NOTE: a `baseDataFilesPath(savedPath)` helper used to live here, deriving the displayed Data Files
// path by appending "/Data Files" to the stored game-files path. It was removed once the Add Mods
// label started reading the path out of the cfg instead — the cfg is what the load order and the
// engine actually use, so a derived path could (and did) advertise a folder with no `data=` line.
// Classification still handles the "player selected the Data Files folder itself" case by matching
// BOTH the root and `<root>/Data Files`; see `manageableFolders` and [addedModFolders].

/**
 * The MOD data folders that have been added, i.e. the `data=` entries in the user openmw.cfg that
 * are not the base game's own `Data Files` and not a folder the app manages for itself.
 *
 * There is no "the selected mods folder" to report the way game files have one saved path:
 * [ModAssistantViewModel.modPathSelection] APPENDS a `data="<folder>"` line (plus a `content=` line
 * per plugin it finds) and nothing anywhere records a single most-recent choice, so the cfg is the
 * only state there is — and it is a list, not a slot.
 *
 * Excluded from the count:
 *  - `<game files>/Data Files`, written by the game-files selection itself. It is the base game, not
 *    a mod, and counting it would show "1 added" before the player has added anything.
 *  - the app's own resources/delta/companion paths, which are written by the launcher and the Delta
 *    merge tool rather than chosen by the player.
 * Duplicates collapse, because adding the same folder twice appends nothing the second time.
 *
 * This is ALSO the list of folders offered as removable in [ManageModFoldersDialog], and the
 * exclusions above are what keeps `Data Files` and the app-managed paths off it — remove one of
 * those and the game has no data at all. One function, so the count on the button and the removable
 * list can never disagree about what counts as a player-added folder.
 *
 * COLD-OPEN CORRECTNESS — why the [gameFilesConfigured] guard is not defensive padding:
 * the base game's folder is identified by string-matching `<savedPath>/Data Files`, and `savedPath`
 * arrives from an async DataStore flow that is `null` for the first frames of EVERY cold open. With
 * no guard, `gameDataFiles` was null in that window, so the base game's own `data=` line failed the
 * exclusion and was reported as a player-added mod folder: on a real device cfg the button showed
 * "Add Mods (1 folder added)" with a Manage line before settling to the correct 0, and while it was
 * up the Manage dialog offered `Morrowind/Data Files` itself for removal. Returning an empty list
 * until the path is known makes the unknown state read as "nothing added" — the same, harmless thing
 * the screen shows when there genuinely is nothing — instead of as a removable base game.
 *
 * The game ROOT is excluded alongside `<root>/Data Files` because a player who browses to the
 * `Data Files` folder and selects THAT as their game files (a natural mistake — the Add Mods button
 * literally says "select Data Files") stores a path for which `<savedPath>/Data Files` never matches
 * anything. That case is permanent, not transient, and produced the same wrongly-removable base game.
 */
private fun addedModFolders(values: List<ModValue>, savedPath: String?): List<ModValue> {
    // Not "no game folder" but "we do not know it yet" — and without knowing it, nothing here can
    // tell the base game apart from a mod. Report nothing rather than something destructive.
    if (!gameFilesConfigured(savedPath)) return emptyList()

    val gameRoot = normPath(savedPath!!)
    val appManaged = listOf(
        normPath("$gameRoot/Data Files"),
        gameRoot,
        normPath(Constants.USER_RESOURCES),
        normPath("${Constants.USER_RESOURCES}/vfs-mw"),
        normPath(Constants.USER_DELTA),
        normPath("${Constants.USER_FILE_STORAGE}/OpenMW/Mods/companion"),
    )

    return values.asSequence()
        .filter { it.category == "data" && normPath(it.value).isNotEmpty() }
        .distinctBy { normPath(it.value) }
        .filter { entry ->
            appManaged.none { it.equals(normPath(entry.value), ignoreCase = true) }
        }
        .toList()
}

/** One row of the Manage-folders list: a registered `data=` entry, and whether it is the base game's
 *  own folder (which needs a stronger warning and also has to clear the stored game-files path). */
private class ManagedFolder(val entry: ModValue, val isGameFiles: Boolean)

/**
 * Every `data=` folder the PLAYER is responsible for — the base game's own Data Files plus any mod
 * folders added on top. This is what the Manage-folders dialog lists.
 *
 * DELIBERATELY WIDER THAN [addedModFolders], which stays "extra folders on top of the base game" for
 * the button's count. Manage needs the base game folder too: without it, a setup whose mods are
 * merged straight into Data Files had nothing to manage at all, and there was no way to unregister a
 * folder and get back to an empty configuration. Removing the game files row is a real, deliberate
 * action here rather than an accident waiting to happen — it is labelled as the game files, it warns
 * accordingly, and it goes through the same cascade as any other removal.
 *
 * Still excluded: the app's own resources / vfs-mw / delta / companion paths. The player never chose
 * those, they are rewritten by the launcher anyway, and removing one breaks the app rather than the
 * setup. (They normally live in the INTERNAL global cfg rather than the user cfg, so this is a
 * belt-and-braces filter for configs that have picked them up.)
 *
 * When the game folder is not known — the cold-open window before the DataStore emits, or a genuinely
 * unconfigured install — nothing can be classified as the base game, so every entry is listed as an
 * ordinary folder. That is safe HERE precisely because the base game is removable by design in this
 * list; it is NOT safe for [addedModFolders], which is why that one keeps its guard.
 */
private fun manageableFolders(values: List<ModValue>, savedPath: String?): List<ManagedFolder> {
    val appManaged = listOf(
        normPath(Constants.USER_RESOURCES),
        normPath("${Constants.USER_RESOURCES}/vfs-mw"),
        normPath(Constants.USER_DELTA),
        normPath("${Constants.USER_FILE_STORAGE}/OpenMW/Mods/companion"),
    )
    val gameRoot = savedPath?.takeIf { gameFilesConfigured(it) }?.let { normPath(it) }
    val gamePaths = listOfNotNull(gameRoot, gameRoot?.let { normPath("$it/Data Files") })

    return values.asSequence()
        .filter { it.category == "data" && normPath(it.value).isNotEmpty() }
        .distinctBy { normPath(it.value) }
        .filter { entry -> appManaged.none { it.equals(normPath(entry.value), ignoreCase = true) } }
        .map { entry ->
            ManagedFolder(
                entry = entry,
                isGameFiles = gamePaths.any { it.equals(normPath(entry.value), ignoreCase = true) },
            )
        }
        // Game files first: it is the root of the setup, and it is the row that carries the warning.
        .sortedByDescending { it.isGameFiles }
        .toList()
}

/** The extensions `ModAssistantViewModel.modPathSelection` turns into `content=` lines when a mod
 *  folder is added (via `findFilesWithExtensions`). Mirrored here so a removal identifies exactly
 *  what the add wrote — including `.bsa`, which that function also files as content. */
private val MOD_PLUGIN_EXTENSIONS =
    setOf("bsa", "esm", "esp", "esl", "omwaddon", "omwgame", "omwscripts")

/**
 * Plugin file names (lowercased) directly inside [dir].
 *
 * NON-recursive on purpose: `findFilesWithExtensions` is a single `listFiles()`, so only top-level
 * plugins ever became `content=` lines. Recursing here would claim entries the add never created.
 * An absent or unreadable folder yields an empty set — callers distinguish that case themselves.
 */
private fun pluginFileNamesIn(dir: String): Set<String> =
    File(dir).takeIf { it.isDirectory }
        ?.listFiles()
        ?.asSequence()
        ?.filter { it.isFile }
        ?.map { it.name }
        ?.filter { it.substringAfterLast('.', "").lowercase() in MOD_PLUGIN_EXTENSIONS }
        ?.map { it.lowercase() }
        ?.toSet()
        ?: emptySet()

/**
 * The extensions the ENGINE can actually load from a `content=` line.
 *
 * Taken from `World::loadContentFiles`' loader table (worldimp.cpp): `.esm`, `.esp`, `.omwgame`,
 * `.omwaddon`, `.project` and `.omwscripts`. Anything else reaches `GameContentLoader::load`, finds
 * no loader, and **throws `"Cannot load file: <path>"`** — a hard startup failure. So this set is a
 * correctness boundary, not a filter for tidiness.
 *
 * Deliberately NARROWER than [MOD_PLUGIN_EXTENSIONS], which mirrors what `modPathSelection` WRITES:
 *  - `.bsa` is excluded. Archives belong on `fallback-archive=`, never `content=` (the engine cannot
 *    load one as content). `modPathSelection` used to write them as content; since Oct 1 2026 it
 *    registers them as archives, and a removal still cleans up an old content line if one exists.
 *  - `.esl` is excluded for the same reason: this engine registers no loader for it.
 *  - `.project` is excluded on judgement rather than necessity — it loads, but it is an OpenMW-CS
 *    working file and enabling one automatically is not what dropping it in a folder means.
 */
private val ENGINE_CONTENT_EXTENSIONS =
    setOf("esm", "esp", "omwgame", "omwaddon", "omwscripts")

/**
 * Plugins sitting in a registered data folder with no `content=` line yet, as new entries ready to
 * append to the load order.
 *
 * This is what makes a mod copied into a data folder BY HAND — file manager, adb, an unzip — appear
 * in the load order on the next launcher open, instead of only after re-selecting that folder through
 * Add Mods. Registering the folder again was the only route before, and it is a confusing thing to
 * have to discover.
 *
 * Rules that keep it from fighting the player:
 *  - a plugin already named by ANY content entry is left alone, INCLUDING a disabled `;content=` one.
 *    Disabling a mod must not cause it to be silently re-added and re-enabled on the next open.
 *  - only ENABLED `data=` folders are scanned. A `;data=` folder is not on the engine's search path,
 *    so a content line pointing into it would not resolve — the same crash this avoids elsewhere.
 *  - new entries are appended AFTER every existing content entry (ids continue from the current max,
 *    and the writer sorts by id), so an established load order is never reordered. New plugins going
 *    last is also the conventional default for a freshly added one.
 *  - names are scanned in sorted order so repeated runs are deterministic.
 *  - a name that is blank, not equal to its own `trim()`, or contains a newline is SKIPPED. Not
 *    hypothetical fussiness: `readModValues` trims each value, so a file called `"Foo .esp"` would
 *    round-trip as `"Foo.esp"`, never match on the next scan, and be appended again on every pass —
 *    an endless write loop.
 */
private fun unregisteredContent(all: List<ModValue>): List<ModValue> {
    // GROUNDCOVER COUNTS AS KNOWN. A grass mod is registered on a `groundcover=` line, by design
    // never `content=`; counting only content entries made every grass plugin look unregistered, so
    // it was appended a SECOND time as enabled content, loading the grass as ordinary objects (a
    // large performance cost, and exactly what the mod's instructions say not to do). Fixed Oct 1 2026.
    val known = all.asSequence()
        .filter { it.category == "content" || it.category == "groundcover" }
        .mapTo(mutableSetOf()) { it.value.trim().lowercase() }

    val folders = all.asSequence()
        .filter { it.category == "data" && it.isChecked }
        .map { normPath(it.value) }
        .filter { it.isNotEmpty() }
        .distinct()
        .toList()

    var nextId = all.maxOfOrNull { it.id } ?: 0

    // Gathered across ALL folders first, then ordered once. Ordering per folder (as this did while
    // it merely sorted alphabetically) would interleave by folder and leave the result dependent on
    // which folder each plugin happened to live in.
    val names = mutableListOf<String>()
    folders.forEach { dir ->
        File(dir).takeIf { it.isDirectory }
            ?.listFiles()
            ?.asSequence()
            ?.filter { it.isFile }
            ?.map { it.name }
            ?.filter { it.substringAfterLast('.', "").lowercase() in ENGINE_CONTENT_EXTENSIONS }
            ?.filter { it.isNotBlank() && it == it.trim() && '\n' !in it }
            ?.sorted()
            ?.forEach { name -> if (known.add(name.lowercase())) names += name }
    }

    // The default load order, not plain alphabetical (see LoadOrder.kt). Newly discovered plugins
    // are still APPENDED after everything already registered — this decides only their order among
    // themselves, so an established order is never rearranged. On a first-time setup that is the
    // whole library bar the base masters, which is exactly when the default matters.
    // isChecked comes from defaultEnabledFor, not a flat `true`: Bethesda's own official plugins
    // ship with every copy of the game and vanilla leaves them OFF, so enabling them here made a
    // first-time setup quietly differ from a stock install. They are still registered, one tick away
    // in the panel below.
    return names.sortedByDefaultLoadOrder().map { name ->
        ModValue(++nextId, "content", name, isChecked = defaultEnabledFor(name))
    }
}

/**
 * What removing one mod data folder entails, resolved BEFORE anything is written so the
 * confirmation can enumerate it.
 *
 * @param plugins the `content=` entries that must go with the folder. NOT cosmetic: a `content=`
 *   line whose file cannot be found in any remaining data folder is a HARD launch failure —
 *   `World::loadContentFiles` throws "the content file does not exist" (worldimp.cpp) rather than
 *   skipping it. Removing the `data=` line alone would brick the next launch.
 * @param remaining every value that survives, i.e. what gets written back.
 */
private class ModFolderRemovalPlan(
    val folder: ModValue,
    val displayPath: String,
    val plugins: List<ModValue>,
    val folderMissing: Boolean,
    val remaining: List<ModValue>,
    /** Removing the base game's folder also has to clear the stored game-files path, or the launcher
     *  keeps claiming a game folder it no longer has a `data=` line for. */
    val isGameFiles: Boolean,
)

/**
 * Work out the full cascade for removing [folder].
 *
 * A content entry is doomed when it loads from the folder being removed AND from nowhere else. The
 * "nowhere else" half matters: the same plugin file can sit in two data folders (a patch folder over
 * a base folder) while the cfg carries only ONE `content=` line for it, and that line still resolves
 * after this folder goes. Only ENABLED data entries can resolve anything — the engine never sees a
 * `;data=` line — so disabled ones do not count as a survivor.
 *
 * Disabled `;content=` entries ARE swept along. They are inert today, but leaving one behind means a
 * later re-tick points at a folder that is gone, which is the same crash deferred.
 *
 * When the folder is no longer on disk (the player deleted it themselves and is now tidying up the
 * config) there is nothing to enumerate, so the rule falls back to "every content entry that
 * resolves in no remaining folder". Those entries already cannot load — the config was broken before
 * this removal — and the confirmation says so explicitly rather than sweeping them silently.
 *
 * Touches the filesystem (`listFiles`), so call it off the main thread.
 */
private fun planModFolderRemoval(
    all: List<ModValue>,
    folder: ManagedFolder,
): ModFolderRemovalPlan {
    val target = normPath(folder.entry.value)
    val folderMissing = !File(target).isDirectory
    val inTarget = pluginFileNamesIn(target)

    val elsewhere = all.asSequence()
        .filter { it.category == "data" && it.isChecked }
        .map { normPath(it.value) }
        .filterNot { it.equals(target, ignoreCase = true) }
        .flatMap { pluginFileNamesIn(it).asSequence() }
        .toSet()

    val doomed = all.filter { entry ->
        if (entry.category != "content") return@filter false
        val name = entry.value.trim().lowercase()
        if (name in elsewhere) return@filter false
        if (folderMissing) true else name in inTarget
    }
    val doomedIds = doomed.mapTo(mutableSetOf()) { it.stableId }

    // Matched by PATH, not stableId, so a cfg that somehow lists the same folder twice loses both
    // entries — otherwise the survivor would keep resolving the plugins we just removed.
    val remaining = all.filter { entry ->
        when {
            entry.category == "data" && normPath(entry.value).equals(target, ignoreCase = true) ->
                false
            entry.stableId in doomedIds -> false
            else -> true
        }
    }

    return ModFolderRemovalPlan(
        folder = folder.entry,
        displayPath = normPath(folder.entry.value).removePrefix("/storage/emulated/0/"),
        plugins = doomed,
        folderMissing = folderMissing,
        remaining = remaining,
        isGameFiles = folder.isGameFiles,
    )
}

/**
 * Write a planned removal to openmw.cfg. Returns whether the config now reflects it.
 *
 * CONTENT IS WRITTEN FIRST, AND THAT ORDER IS LOAD-BEARING. Each call rewrites one section, so a
 * failure between the two leaves a partial state — and only one of the two orders degrades safely:
 *  - content then data: worst case the `content=` lines are gone but the `data=` line remains. A
 *    data folder with nothing loading from it is inert, and the game still starts.
 *  - data then content: worst case the `data=` line is gone and the `content=` lines are orphaned,
 *    which is exactly the "content file does not exist" crash this whole feature exists to prevent.
 * The data write is therefore skipped entirely if the content write failed.
 *
 * Both calls pass the same full [ModFolderRemovalPlan.remaining] list; `writeModValuesToFile`
 * filters it to the target category itself. Passing the whole list is what preserves `Data Files`
 * and the app-managed `data=` entries — that writer REPLACES the section it is given, so anything
 * omitted would be dropped.
 */
private suspend fun applyModFolderRemoval(
    viewModel: ModAssistantViewModel,
    plan: ModFolderRemovalPlan,
): Boolean {
    var ok = false
    viewModel.writeModValuesToFile(
        modValues = plan.remaining,
        filePath = Constants.USER_OPENMW_CFG,
        targetCategory = OpenMWConfigUtils.ConfigKeyType.Content.key,
    ) { ok = it }
    if (!ok) return false

    viewModel.writeModValuesToFile(
        modValues = plan.remaining,
        filePath = Constants.USER_OPENMW_CFG,
        targetCategory = OpenMWConfigUtils.ConfigKeyType.Data.key,
    ) { ok = it }
    if (!ok) return false

    // Add Mods registers a folder's .bsa files as `fallback-archive=` lines, so removing the folder
    // has to take them too: an archive line whose file is gone is a launch failure of its own.
    // After the data write, so "is it still somewhere" is judged against the folders that remain.
    withContext(Dispatchers.IO) { ModSetupCheck.pruneOrphanedArchives() }

    // Removing the last folder leaves `saveOpenMWConfig` writing a ZERO-BYTE file, which is not a
    // state the rest of the app recognises: `updateUserConfig` decides whether a game-files selection
    // may reseed this cfg by testing for the default header, so an empty file read as "custom, do not
    // touch" and re-selecting game files silently wrote nothing — a registered game folder with an
    // empty load order. That guard now also accepts an empty file, and writing the header back here
    // means the file says what it is either way rather than sitting at zero bytes.
    // Gated on the FILE being zero bytes, not on `remaining` being empty. Those are different: a cfg
    // can carry lines this screen never models (`fallback-archive=`, `data-local=`, comments), which
    // `saveOpenMWConfig` preserves in its "Others" bucket — so an empty `remaining` does not mean an
    // empty file, and writing the header on that basis would DESTROY those lines. Length 0 is the one
    // case where there is provably nothing to lose.
    withContext(Dispatchers.IO) {
        runCatching {
            val cfg = File(Constants.USER_OPENMW_CFG)
            if (cfg.length() == 0L) cfg.writeText("$USER_CFG_DEFAULT_LINE\n")
        }
    }
    return true
}

/** Bounded retry for giving the Play button initial focus, so the controller's confirm button
 *  starts the game on the FIRST press. One pass is the normal case — the retry only covers a
 *  cold-start race with the window settling. Deliberately small: if focus is still refused after
 *  this, something structural is wrong and looping longer would only hide it. */
private const val PLAY_FOCUS_ATTEMPTS = 3
private const val PLAY_FOCUS_RETRY_MS = 100L

/**
 * Width of the mod load-order card, as a fraction of the screen.
 *
 * LEFT-ALIGNED rather than centred, so its left edge lines up with the game-files button directly
 * above it. 0.52 is the old centred 0.8 reduced by 35%: the space freed on the right is what the
 * notices and Tips column now occupy. The action row and Play button stay full width.
 */
private const val MOD_PANEL_WIDTH_FRACTION = 0.52f

/** Gap between the load-order card and the Tips column beside it. */
private val HOME_COLUMN_GAP = 12.dp

/** Text size and line height for a tip line. The line height is stated explicitly because the
 *  bullet dot beside it is centred against it — see [TipsBox]. */
private val TIP_FONT_SIZE = 12.sp
private val TIP_LINE_HEIGHT = 17.sp

/** Width of the centred "OpenMW Settings" card. Wider than the transfer card because it holds
 *  full-width option rows rather than buttons; its HEIGHT is unconstrained so it grows with the
 *  section drop-downs. */
private const val SETTINGS_SECTION_WIDTH_FRACTION = 0.9f

/**
 * How the updater row's width (itself [SETTINGS_SECTION_WIDTH_FRACTION] of the screen) is split
 * between the Updates card and the Release Notes card beside it.
 *
 * Weights, not fractions: [Arrangement.spacedBy] takes [UPDATES_ROW_GAP] out of the row FIRST and
 * the weights then divide what is left, so the two cards keep their 40/60 relationship and the gap
 * stays a real gap at any screen width instead of being absorbed by one of them.
 */
private const val UPDATES_CARD_WEIGHT = 0.4f
private const val UPDATE_NOTES_CARD_WEIGHT = 0.6f
private val UPDATES_ROW_GAP = 12.dp

/** Shared height of the Updates and Release Notes cards. Both are pinned to it so the pair reads
 *  as one block; each scrolls its own body, so neither can clip whatever it has to show. */
private val UPDATES_ROW_HEIGHT = 240.dp

/** Attention colour for the update badge and banner — the same warm orange as the setup buttons
 *  (`SetupOrange`), mirrored locally so this file needs no new theme import. It reads as "notice
 *  me" against the bronze/bone palette without being an error red. */
private val UpdateAccent = Color(0xFFEDA95B)

/** The repo's human-facing releases page. A specific release is this plus `/tag/<tag_name>`; the
 *  bare page is the fallback when no tag is known. Deliberately NOT the API URL in UpdateChecker
 *  (that returns JSON) and NOT `/releases/latest` (a redirect that would show whatever is newest
 *  rather than the release we actually told the user about). */
private const val RELEASES_PAGE_URL = "https://github.com/Josh-Daniels/OpenMW-DS/releases"

/**
 * The update being offered, or null when there is nothing to tell the user about.
 *
 * Available/Downloading/Ready all mean "a newer release is known" — the badge, banner and release
 * notes link should stay put across a download rather than blinking out the moment one starts.
 * Idle/Checking/UpToDate/Failed all mean "nothing to offer", which is what makes the badge clear
 * itself automatically once a check comes back up to date.
 */
private fun UpdateState.offeredUpdate(): UpdateInfo? = when (this) {
    is UpdateState.Available -> info
    is UpdateState.Downloading -> info
    is UpdateState.Ready -> info
    else -> null
}

/** Nearest Activity for [this] context, unwrapping ContextWrapper layers; null if there is none. */
private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/**
 * Open the GitHub release page for [tag] in the browser, falling back to the general releases
 * page when the tag is unknown.
 *
 * No `topScreenLaunchOptions()` here, for the same reason ApkInstaller omits it: this is only
 * reachable from the launcher settings screen hosted by MainActivity, which already self-corrects
 * onto display 0 — so inheriting the caller's display puts the browser on the screen the user just
 * tapped, which is the correct behaviour rather than an oversight.
 */
private const val KOFI_URL = "https://ko-fi.com/joshd0"

/** Open [url] in the default browser. Same launch rules as [openReleaseNotes]. */
private fun openExternalLink(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        if (context.findActivity() == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure {
            Log.w("SimplifiedLauncher", "could not open $url", it)
            MToast("Could not open a browser. The link is $url")
        }
}

private fun openReleaseNotes(context: Context, tag: String?) {
    val url = if (tag.isNullOrBlank()) RELEASES_PAGE_URL else "$RELEASES_PAGE_URL/tag/$tag"
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        // Only needed when we're not launching from an Activity; adding it unconditionally would
        // push the browser into its own task even when a normal activity launch is available.
        if (context.findActivity() == null) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure {
            Log.w("SimplifiedLauncher", "could not open release page $url", it)
            MToast(stringRes(R.string.updates_release_notes_failed))
        }
}

/**
 * Run the Alpha3 mod-order import and report the outcome.
 *
 * Both halves are existing code: [AlphaMigration.planModOrderImport] decides what is importable
 * (it reads Alpha3's cfg through the stock `readModValues`), and the write goes through
 * [ModAssistantViewModel.writeModValuesToFile] with `targetCategory = "content"` — the same call
 * the drag-reorder handle makes, which replaces only the content section and leaves `data=`
 * (and groundcover) untouched. This function only sequences them and phrases the result.
 */
private suspend fun importAlpha3ModOrder(viewModel: ModAssistantViewModel) {
    val plan = withContext(Dispatchers.IO) { AlphaMigration.planModOrderImport() }

    plan.refusal?.let { refusal ->
        MToast(
            when (refusal) {
                AlphaMigration.ModOrderPlan.Refusal.NO_SOURCE ->
                    stringRes(R.string.simplified_mod_order_no_source)
                AlphaMigration.ModOrderPlan.Refusal.EMPTY_SOURCE ->
                    stringRes(R.string.simplified_mod_order_empty_source)
                // Refuse wholesale rather than write a list that can't launch.
                AlphaMigration.ModOrderPlan.Refusal.WOULD_LOSE_MORROWIND ->
                    stringRes(R.string.simplified_mod_order_no_morrowind)
            }
        )
        return
    }

    viewModel.writeModValuesToFile(
        modValues = plan.entries,
        filePath = Constants.USER_OPENMW_CFG,
        targetCategory = "content",
        onFinish = { isSuccess ->
            if (!isSuccess) {
                MToast(stringRes(R.string.failed_to_save_openmw_config))
            } else {
                MToast(
                    buildString {
                        append(
                            String.format(
                                stringRes(R.string.simplified_mod_order_imported),
                                plan.entries.size
                            )
                        )
                        if (plan.skipped.isNotEmpty()) {
                            append(
                                String.format(
                                    stringRes(R.string.simplified_mod_order_skipped),
                                    plan.skipped.size
                                )
                            )
                        }
                    }
                )
            }
        }
    )
}

/**
 * The "Manage folders" list: every registered `data=` folder the player owns — the game files folder
 * and any mod folders added on top — each with a Remove action.
 *
 * List, remove, and (since Oct 1 2026) an Add Mod Folder button, which is now THE way to add a
 * second folder: the Data Files button opens this dialog once anything is registered. Same browser
 * and writer (`modPathSelection`) as that button's first-time tap. Nothing here edits the load order; that is the load-order panel's job.
 *
 * The game files row is TAGGED rather than hidden or disabled. Removing it is a legitimate way to
 * unregister everything and get back to an empty configuration, so the design makes it visible and
 * clearly labelled instead of unreachable; the strength of the warning lives in the confirmation.
 *
 * Shown only while no removal is being confirmed, so this and the confirmation never stack as two
 * dialog windows (the same reason `AlphaMigrationFirstLaunch` gates its browser behind `selecting`).
 */
@Composable
private fun ManageModFoldersDialog(
    folders: List<ManagedFolder>,
    onRemoveRequested: (ManagedFolder) -> Unit,
    onAddRequested: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.simplified_manage_folders_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = stringResource(R.string.simplified_manage_folders_intro),
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))

                if (folders.isEmpty()) {
                    Text(
                        text = stringResource(R.string.simplified_manage_folders_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MwBoneDim,
                    )
                    return@Column
                }

                folders.forEachIndexed { index, folder ->
                    if (index > 0) HorizontalDivider(color = MwBronzeDark)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 8.dp, horizontal = 2.dp)
                        ) {
                            Text(
                                // Storage prefix trimmed for legibility, as the Alpha3 list does.
                                text = normPath(folder.entry.value)
                                    .removePrefix("/storage/emulated/0/"),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (folder.isGameFiles) {
                                // So the consequential row is identifiable BEFORE tapping Remove,
                                // not only in the confirmation that follows.
                                Text(
                                    text = stringResource(R.string.simplified_manage_folders_game_tag),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MwBronzeLight,
                                )
                            }
                        }
                        TextButton(onClick = { onRemoveRequested(folder) }) {
                            Text(stringResource(R.string.remove))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        },
        // Add sits beside the list it adds to, so "Manage folders" covers both directions. Same
        // browser and writer as the home button's tap (modPathSelection); the dialog closes first so
        // the two never stack.
        dismissButton = {
            TextButton(onClick = onAddRequested) {
                Text(stringResource(R.string.simplified_manage_folders_add))
            }
        },
    )
}

/**
 * Confirmation for one folder removal, which ENUMERATES the cascade rather than asking a generic
 * "are you sure".
 *
 * Naming the plugins is the point of this dialog: removing a data folder silently takes plugins out
 * of the load order too, and that is not something the player can infer from "remove this folder".
 * It also states that nothing leaves the device — otherwise Remove reads as deleting a download.
 */
@Composable
private fun ConfirmRemoveModFolderDialog(
    plan: ModFolderRemovalPlan,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.simplified_remove_folder_title)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(text = plan.displayPath, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))

                if (plan.isGameFiles) {
                    // First thing after the path, before the plugin list, because it changes what
                    // the whole action means: this is not "drop a mod", it is "unregister the game".
                    Text(
                        text = stringResource(R.string.simplified_remove_game_files_warning),
                        style = MaterialTheme.typography.bodySmall,
                        color = MwBronzeLight,
                    )
                    Spacer(Modifier.height(10.dp))
                }

                if (plan.plugins.isEmpty()) {
                    Text(
                        text = stringResource(R.string.simplified_remove_folder_no_plugins),
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.simplified_remove_folder_plugins),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(4.dp))
                    plan.plugins.forEach { plugin ->
                        Text(
                            text = plugin.value,
                            style = MaterialTheme.typography.bodySmall,
                            color = MwBronzeLight,
                            modifier = Modifier.padding(start = 8.dp, top = 1.dp),
                        )
                    }
                    if (plan.folderMissing) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.simplified_remove_folder_missing),
                            style = MaterialTheme.typography.bodySmall,
                            color = MwBoneDim,
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.simplified_remove_folder_keeps_files),
                    style = MaterialTheme.typography.bodySmall,
                    color = MwBoneDim,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.btn_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) }
        },
    )
}

/**
 * Root of the simplified launcher — the alternative to the Alpha3 launcher (`MainScreen`), chosen
 * by [GameFilesPreferences.loadSimplifiedLauncher] and swapped in by `MainActivity`.
 *
 * PHASE 1 (scaffolding only): this is a placeholder home screen plus a minimal settings screen
 * carrying the launcher toggle, so switching between the two launchers can be exercised before any
 * of the real layout is built. The home screen's actual content (mod list, file buttons, Play bar)
 * is Phase 2; the full settings screen (Settings.cfg headings, search) is Phase 3.
 *
 * Deliberately self-contained: it owns its own two-screen navigation rather than joining the
 * Alpha3 `RootNav`/`MainPageNav` graph, so nothing here can perturb the existing launcher.
 */
@Composable
fun SimplifiedLauncherRoot() {
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    BackHandler(enabled = showSettings) { showSettings = false }

    // Game typeface, defaulting ON so this launcher matches the companion screens out of the box.
    // Remembered before collecting — an inline accessor returns a new Flow each composition and
    // would restart the DataStore subscription every time (see the note on the home screen's flows).
    val gameFontFlow = remember(context) { GameFilesPreferences.loadLauncherGameFont(context) }
    val useGameFont by gameFontFlow.collectAsState(initial = true)
    val gameFont = if (useGameFont) remember(context) { loadGameFont(context) } else null

    // Scoped colour override rather than edits to shared code. The Settings.cfg editor's switches
    // (`IniSettingItem`: checkedThumb = colorScheme.primary, checkedTrack = primaryContainer), its
    // section titles and its focused field borders all inherit the theme primary, which is the blue
    // `primaryDark`. Those live in IniAssistant.kt, shared with the Alpha3 settings page — so
    // instead of recolouring them there (which would recolour Alpha3 too), this re-themes only what
    // is composed inside the simplified launcher. Any Material component drawn here picks up the
    // bronze automatically, including ones added later.
    // The font rides the SAME scoped MaterialTheme as the colours, for the same reason: it reaches
    // every Material component composed inside this launcher — including the shared Settings.cfg
    // editor's labels, switches and section titles — without touching IniAssistant.kt and therefore
    // without changing the Alpha3 launcher, which keeps the system font.
    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(
            primary = MwBronzeLight,          // switch thumb, section titles, focused borders
            onPrimary = MwStoneDark,          // content on a bronze fill
            primaryContainer = MwBronzeDark,  // switch track when checked
            outline = MwBronzeDark,           // unchecked switch border
            surfaceVariant = MwSlotBg,        // unchecked switch track
        ),
        typography = if (gameFont == null) MaterialTheme.typography
                     else MaterialTheme.typography.withFontFamily(gameFont)
    ) {
        // Same size compensation the companion applies: MysticCards' lowercase and digits occupy
        // much less of the em than the system serif (x-height 0.409 vs 0.536), so at an identical
        // sp it reads a couple of points small. fontScale is text-only — `.dp` reads `density`,
        // left untouched — so panels and paddings keep their sizes and only the glyphs grow.
        val density = LocalDensity.current
        val scaled = remember(density, gameFont) {
            if (gameFont == null) density
            else Density(density.density, density.fontScale * GAME_FONT_SIZE_SCALE)
        }
        CompositionLocalProvider(
            LocalLauncherFont provides gameFont,
            LocalDensity provides scaled
        ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // The SAME animated background the Alpha3 launcher draws (RootNavHost renders it behind
            // MainScreen). It honours the user's existing `background_animation` preference —
            // bouncing map (default) / rotating / circular / static — so both launchers look the
            // same and the Graphics settings row keeps working for this one too.
            //
            // NOT wrapped in Alpha3's `AnimatedVisibility(visible = !processing)` gate: that hides
            // the background while the mod DOWNLOADER is working, and this launcher has no
            // downloader UI.
            BackgroundAnimation()

            if (showSettings) {
                SimplifiedSettingsScreen(onBack = { showSettings = false })
            } else {
                SimplifiedLauncherHome(onOpenSettings = { showSettings = true })
            }
        }
        }
    }
}

/**
 * The launcher's typeface for the current composition, or null for the Android system fonts.
 * Provided once at [SimplifiedLauncherRoot]; read by [LauncherSerif] so the handful of explicitly
 * styled headings follow the setting along with everything Material draws.
 */
private val LocalLauncherFont = compositionLocalOf<FontFamily?> { null }

/**
 * The launcher's display face. Mirrors the companion's `MwDisplay` role: the game font when the
 * setting is on, otherwise the platform serif this launcher shipped with.
 *
 * A @Composable getter, so the existing `fontFamily = LauncherSerif` call sites need no other
 * change — the same trick the companion uses for its three font roles.
 */
private val LauncherSerif: FontFamily
    @Composable get() = LocalLauncherFont.current ?: FontFamily.Serif

/**
 * Every Material text style re-pointed at [family]. Compose has no single "set the theme font"
 * switch — `Typography` carries an independent `TextStyle` per role — so each of the fifteen has to
 * be copied. Only the family changes; sizes, weights and letter spacing are left exactly as the
 * Material defaults, which is what keeps this a font swap rather than a restyle.
 */
private fun Typography.withFontFamily(family: FontFamily) = Typography(
    displayLarge = displayLarge.copy(fontFamily = family),
    displayMedium = displayMedium.copy(fontFamily = family),
    displaySmall = displaySmall.copy(fontFamily = family),
    headlineLarge = headlineLarge.copy(fontFamily = family),
    headlineMedium = headlineMedium.copy(fontFamily = family),
    headlineSmall = headlineSmall.copy(fontFamily = family),
    titleLarge = titleLarge.copy(fontFamily = family),
    titleMedium = titleMedium.copy(fontFamily = family),
    titleSmall = titleSmall.copy(fontFamily = family),
    bodyLarge = bodyLarge.copy(fontFamily = family),
    bodyMedium = bodyMedium.copy(fontFamily = family),
    bodySmall = bodySmall.copy(fontFamily = family),
    labelLarge = labelLarge.copy(fontFamily = family),
    labelMedium = labelMedium.copy(fontFamily = family),
    labelSmall = labelSmall.copy(fontFamily = family),
)

/**
 * The simplified launcher's home screen. Landscape (top screen, 16:9): a row of setup actions,
 * the mod load-order list filling the middle, and a full-width Play button pinned at the bottom.
 *
 * Every action here is wired to the EXISTING flow the Alpha3 launcher uses — this composable
 * contributes presentation only:
 *  - Select game files -> [MainPageViewModel.selectMorrowWindFolder] / [MainPageViewModel.onGameFolderSelected]
 *  - Add mods         -> [ModAssistantViewModel.modPathSelection]
 *  - Load-order writes -> [ModAssistantViewModel.writeModValuesToFile]
 *  - Play             -> [startGame]
 *
 * The view models are obtained with plain `hiltViewModel()` rather than the Alpha3 graph's
 * `LocalModAssistantViewModel`, the same way `AlphaMigrationFirstLaunch` reaches them from outside
 * that graph. That yields a separate VM instance from the Alpha3 tabs', which is harmless here:
 * all persistent state lives in openmw.cfg on disk, and the two launchers are never composed at
 * the same time.
 */
@Composable
private fun SimplifiedLauncherHome(onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val mainVm: MainPageViewModel = hiltViewModel()
    val modVm: ModAssistantViewModel = hiltViewModel()

    var showGameFilesBrowser by mainVm.showFileBrowser
    var showModsBrowser by modVm.showFileBrowser
    // Bumped whenever something rewrites openmw.cfg, to re-read the load-order list.
    var refreshKey by remember { mutableStateOf(0) }

    // These three flows MUST be remembered, not rebuilt inline each composition. Each accessor
    // (`getGameFilesUriState` etc.) returns a NEW Flow object every call, and `collectAsState` keys
    // its internal LaunchedEffect on the flow instance — so an inline call cancels and restarts the
    // DataStore subscription on EVERY recomposition of this screen. That churn is what left the Play
    // button greyed after game files were selected: the value only reappeared once some unrelated
    // recomposition (e.g. opening the Add Mods browser) happened to restart the collection and
    // re-read the store. A remembered flow gives one stable, uninterrupted subscription.
    val gameFilesFlow = remember(context) { GameFilesPreferences.getGameFilesUriState(context) }
    val codeGroupFlow = remember(context) { readCodeGroup(context) }
    val bypassFlow = remember(context) { GameFilesPreferences.loadBypassGameCheck(context) }

    val savedPath by gameFilesFlow.collectAsState(initial = null)
    // Same predicate the removable-folder list uses, so "is the game folder known" is decided in one
    // place. (Widened from the old `isNullOrEmpty` to `isNullOrBlank`: a whitespace-only stored path
    // is not a game folder either, and treating it as one left Play enabled on an unusable setup.)
    val gameFilesMissing = !gameFilesConfigured(savedPath)

    // The whole cfg mod list, for the Add-Mods button's count AND the Manage-folders dialog's
    // removable list. Read on the SAME triggers as the load-order panel below and through the same
    // settling helper, because `modPathSelection` writes the cfg on its own IO coroutine —
    // `refreshKey` is bumped from its completion callback, but the game-files path can still land
    // late.
    //
    // Kept as the FULL list rather than just the count, because a removal has to rewrite the
    // `content` and `data` sections in full and therefore needs every entry it is preserving — the
    // load-order panel's content-only view is not enough.
    var allModValues by remember { mutableStateOf(emptyList<ModValue>()) }
    LaunchedEffect(refreshKey, savedPath) {
        collectSettledModValues { values -> allModValues = values }
    }
    // Two DIFFERENT lists, deliberately. The count on the Add Mods button is "extra folders on top
    // of the base game", so it excludes the game files folder. The Manage list INCLUDES it, so a
    // setup with no extra folders still has something to manage and can be taken back to empty.
    val addedModFolderCount = remember(allModValues, savedPath) {
        addedModFolders(allModValues, savedPath).size
    }
    val manageable = remember(allModValues, savedPath) {
        manageableFolders(allModValues, savedPath)
    }
    // The base game's row, if it is actually registered in the cfg. Null means the game folder has no
    // `data=` line — which is a real, reachable state (a full removal, or a selection that failed to
    // seed the cfg) and one the Add Mods label must not paper over.
    val gameFilesRow = manageable.firstOrNull { it.isGameFiles }

    // Pick up plugins copied into a registered folder from OUTSIDE the app, so a mod dropped into
    // Data Files by hand appears in the load order without re-selecting the folder through Add Mods.
    //
    // Keyed on `allModValues` rather than on refreshKey, so it runs after every read — including the
    // one the write below triggers. That terminates rather than looping: the second pass finds the
    // entries it just wrote already registered and writes nothing. If the write FAILS the cfg does
    // not change, so no re-read is triggered and it does not spin either.
    LaunchedEffect(allModValues) {
        if (allModValues.isEmpty()) return@LaunchedEffect
        val discovered = withContext(Dispatchers.IO) { unregisteredContent(allModValues) }
        if (discovered.isEmpty()) return@LaunchedEffect

        var ok = false
        modVm.writeModValuesToFile(
            modValues = allModValues + discovered,
            filePath = Constants.USER_OPENMW_CFG,
            targetCategory = OpenMWConfigUtils.ConfigKeyType.Content.key,
        ) { ok = it }
        if (ok) {
            // Deterministic refresh: the write bumps the cfg mtime, but `collectSettledModValues`
            // only watches for a bounded window, so a late write would otherwise not be picked up
            // until something else changed.
            refreshKey++
            MToast(
                String.format(
                    stringRes(R.string.simplified_plugins_discovered), discovered.size
                )
            )
        } else {
            MToast(stringRes(R.string.failed_to_save_openmw_config))
        }
    }

    // Manage-folders state. `pendingPlan` is resolved off the main thread (it lists the folder), so
    // the request and the resolved plan are separate states.
    var showManageFolders by remember { mutableStateOf(false) }
    var folderPendingPlan by remember { mutableStateOf<ManagedFolder?>(null) }
    var pendingRemoval by remember { mutableStateOf<ModFolderRemovalPlan?>(null) }
    LaunchedEffect(folderPendingPlan) {
        val folder = folderPendingPlan ?: return@LaunchedEffect
        pendingRemoval = withContext(Dispatchers.IO) {
            planModFolderRemoval(allModValues, folder)
        }
        folderPendingPlan = null
    }

    // Play state, read exactly as the Alpha3 Play FAB reads it and handed to the shared
    // attemptLaunchGame() preamble — see that function for why Play must not call startGame() bare.
    val codeGroupOption by codeGroupFlow.collectAsState(initial = "OpenMW")
    val bypassGameCheck by bypassFlow.collectAsState(initial = false)
    var isCopyingResources by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    // Update notification state. `offeredUpdate()` is non-null for Available/Downloading/Ready.
    val updateState by UpdateChecker.state.collectAsState()
    val offeredUpdate = updateState.offeredUpdate()
    // Remembered for the same reason as the three flows above — an inline accessor call returns a
    // new Flow each composition and would restart the DataStore subscription every time.
    val dismissedFlow = remember(context) { GameFilesPreferences.loadDismissedUpdateBanner(context) }
    // `initial = null` is a deliberate "not loaded yet" sentinel distinct from the flow's own ""
    // ("nothing dismissed"). Gating the banner on non-null means a previously-dismissed version
    // never flashes the banner for one frame before the stored value arrives.
    val dismissedVersion by dismissedFlow.collectAsState(initial = null)
    val showUpdateBanner = offeredUpdate != null &&
        dismissedVersion != null &&
        dismissedVersion != offeredUpdate.version

    // Tamriel Rebuilt notice dismissal. Same remember-the-flow rule and same `initial = null`
    // "not loaded yet" sentinel as the update banner above, so a previously-dismissed notice never
    // flashes for a frame before the stored value arrives. Compared against the RUNNING app
    // version, so the notice returns after an update rather than being gone for good.
    val trDismissedFlow = remember(context) {
        GameFilesPreferences.loadDismissedTamrielRebuiltNotice(context)
    }
    val trDismissedVersion by trDismissedFlow.collectAsState(initial = null)
    val trNoticeDismissed = trDismissedVersion == BuildConfig.RELEASE_VERSION

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        // Screen heading, styled to match the companion UI's own "OpenMW-DS" title:
        // CompanionScreen's `MwDisplay` font role + Bold. LauncherSerif follows the Game font
        // setting, resolving to the game typeface or the platform serif
        // and is `private` to CompanionScreen.kt (as is its BronzeLight palette), so this mirrors
        // the value rather than importing it — the companion's typography is deliberately not
        // modified to widen visibility. Colour is MwBronzeLight — the same bronze the companion
        // uses for that title (see the mirrored palette in ui/theme/Color.kt).
        Text(
            text = stringResource(R.string.simplified_launcher_title),
            color = MwBronzeLight,
            fontSize = 28.sp,
            fontFamily = LauncherSerif,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(bottom = 10.dp)
        )

        // 1. Setup actions. Settings is deliberately a small square next to the two wide buttons.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LauncherActionButton(
                modifier = Modifier.weight(1f),
                text = if (gameFilesMissing) {
                    stringResource(R.string.select_games_files)
                } else {
                    "${stringResource(R.string.game_files)}$savedPath"
                },
                flashing = gameFilesMissing,
                onClick = {
                    customCFG = true
                    mainVm.selectMorrowWindFolder(context)
                },
                // No Manage folders link here since Oct 1 2026. The dialog now also ADDS folders, and
                // adding belongs to the mod side, not the game files side (there is only ever one
                // game folder; tapping this button REPLACES it). The dialog still lists the game files
                // row, so unregistering it remains possible from the Data Files button.
            )
            LauncherActionButton(
                modifier = Modifier.weight(1f),
                // The Data Files / mod folders button. Reworked Oct 1 2026 with the developer:
                //
                // LABEL. Once the game's Data Files folder is registered the button ECHOES ITS PATH,
                // as a sign the setup is done (same "<label>: <path>" shape as the game files button).
                // The path comes from the CFG (`gameFilesRow`, the Manage list), never the stored
                // game-files preference, so it cannot advertise a folder with no `data=` line. Before
                // that, it reads "Add Mod Folder (select Data Files)". The odd third case, folders
                // added but no game Data Files line, names the count.
                //
                // TAP. While nothing is registered, a tap opens the folder browser (the add path,
                // `modPathSelection`). Once anything is, a tap opens Manage folders instead, and
                // ADDING another folder lives there ("Add folder"). The developer asked for the
                // add-on-tap to go once a folder is chosen, since a path label does not read as
                // "tap to add"; it opens Manage rather than doing nothing because a dead button on
                // this sparse screen reads as broken (the same reason Play is disabled, not inert).
                // Removal stays two taps and a confirmation away, so this is not a mis-tap risk.
                //
                // The count of extra folders moved to the link underneath, so the path can stay.
                text = when {
                    gameFilesRow != null -> stringResource(R.string.simplified_data_files_label) +
                        normPath(gameFilesRow.entry.value)
                    addedModFolderCount > 0 -> pluralStringResource(
                        R.plurals.simplified_mod_folders_count, addedModFolderCount, addedModFolderCount
                    )
                    else -> stringResource(R.string.select_data_files)
                },
                onClick = {
                    if (manageable.isNotEmpty()) {
                        showManageFolders = true
                    } else {
                        showModsBrowser = true
                        MToast(stringRes(R.string.add_mod))
                    }
                },
                secondaryText = when {
                    manageable.isEmpty() -> null
                    addedModFolderCount > 0 -> pluralStringResource(
                        R.plurals.simplified_manage_folders_count, addedModFolderCount, addedModFolderCount
                    )
                    else -> stringResource(R.string.simplified_manage_folders)
                },
                onSecondaryClick = { showManageFolders = true },
            )
            // Settings, with an update dot overlaid. The dot tracks update availability DIRECTLY
            // and is deliberately not dismissible — it's the quiet always-on signal, so the
            // banner's dismiss state must not silence it. It clears itself once a check comes
            // back up to date, because offeredUpdate() is then null.
            Box {
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .size(44.dp)
                        .background(MwSlotBg, RoundedCornerShape(12.dp))
                        .border(1.dp, MwBronzeDark, RoundedCornerShape(12.dp))
                ) {
                    Icon(
                        imageVector = Icons.Default.Settings,
                        // The dot itself is a decorative Box, so the badge is announced here
                        // instead — otherwise it would be invisible to a screen reader.
                        contentDescription = if (offeredUpdate != null) {
                            stringResource(R.string.setting) + ", " +
                                stringResource(R.string.updates_badge_desc)
                        } else {
                            stringResource(R.string.setting)
                        },
                        tint = MwBronzeLight
                    )
                }
                if (offeredUpdate != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(5.dp)
                            .size(10.dp)
                            // Dark ring so the dot stays legible over the icon's own strokes.
                            .background(MwStoneDark, CircleShape)
                            .padding(1.5.dp)
                            .background(UpdateAccent, CircleShape)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // 1b. Tamriel Rebuilt launch-time notice. Derived from the SAME `allModValues` the load
        //     order renders, so it appears and disappears in step with the checkbox the player just
        //     ticked, with no second read of openmw.cfg to fall out of sync. It is rendered inside
        //     the right-hand column below.
        val tamrielRebuiltOn = remember(allModValues) {
            allModValues.any { it.category == "content" && it.isChecked && isTamrielData(it.value) }
        }

        // 1c. Mod setup errors (see ModSetupCheck). Keyed on the same `allModValues`, so it re-runs
        //     after every settled read, including the one auto-registration triggers. Reads plugin
        //     headers, hence IO.
        var modSetupErrors by remember { mutableStateOf(0) }
        LaunchedEffect(allModValues) {
            if (allModValues.isEmpty()) { modSetupErrors = 0; return@LaunchedEffect }
            modSetupErrors = withContext(Dispatchers.IO) {
                runCatching { ModSetupCheck.run().errorCount }.getOrDefault(0)
            }
        }

        // 2. The main body: load order on the LEFT, notices and Tips on the RIGHT.
        //
        //    weight(1f) on the Row bounds both columns so their content scrolls INSIDE them and the
        //    screen itself never scrolls — a scrolling screen would fight the drag-reorder gesture.
        //
        //    The load-order card takes a fixed fraction of the FULL screen width (so it can be
        //    reasoned about against the action row above it) and the Tips column takes what is
        //    left, inset on the right by the Settings button's slot so it ends level with the
        //    data-files button rather than with the screen edge.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            ModLoadOrderPanel(
                viewModel = modVm,
                refreshKey = refreshKey,
                savedPath = savedPath,
                gameFilesMissing = gameFilesMissing,
                // Left-aligned by being the Row's first child: its left edge is the Column's
                // content edge, which is exactly where the game-files button above it starts.
                modifier = Modifier
                    .fillMaxWidth(MOD_PANEL_WIDTH_FRACTION)
                    .fillMaxHeight()
            )

            Spacer(Modifier.width(HOME_COLUMN_GAP))

            Column(
                // Full remaining width: the right edge lands level with the SETTINGS BUTTON, the
                // last thing in the action row, so the two rows end at the same place.
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                // Both notices sit ABOVE the Tips box and share its width, so the right-hand
                // column reads as one stack. Neither is weighted — each sizes to its content and
                // simply takes a little height from the Tips box below.
                // First: the only one of the three that means "Play will fail".
                if (modSetupErrors > 0) {
                    ModSetupNotice(
                        errorCount = modSetupErrors,
                        onReview = onOpenSettings,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }

                if (showUpdateBanner && offeredUpdate != null) {
                    UpdateBanner(
                        version = offeredUpdate.version,
                        onDismiss = {
                            coroutineScope.launch {
                                GameFilesPreferences.saveDismissedUpdateBanner(
                                    context, offeredUpdate.version
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }

                if (tamrielRebuiltOn && !trNoticeDismissed) {
                    TamrielRebuiltNotice(
                        onDismiss = {
                            coroutineScope.launch {
                                GameFilesPreferences.saveDismissedTamrielRebuiltNotice(
                                    context, BuildConfig.RELEASE_VERSION
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                }

                TipsBox(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // 3. Play. Runs the SHARED preamble the Alpha3 Play FAB runs (game-files guard +
        //    resourcePrepare), not a bare startGame() — see attemptLaunchGame.
        //
        // Disabled while game files are missing. On this sparse screen an enabled Play button that
        // silently does nothing (attemptLaunchGame's null-savedPath no-op) reads as broken; Alpha3
        // keeps that silent no-op because its Data tab and mod list already signal an unconfigured
        // setup. NOT disabled when bypassGameCheck is on — that opt-out deliberately launches
        // without game files, so greying the button there would break it.
        val playEnabled = !isCopyingResources && (!gameFilesMissing || bypassGameCheck)
        val playContentAlpha = if (playEnabled) 1f else 0.5f

        // Play holds focus by default so the controller can start the game without touching the
        // screen.
        //
        // The request MUST wait for the button to actually be placed: FocusRequester.requestFocus()
        // throws "FocusRequester is not initialized" if its node hasn't been laid out yet, and a
        // LaunchedEffect keyed only on state runs before that first layout. Keying off onPlaced is
        // what makes this deterministic — an earlier version guarded the call with runCatching and
        // silently never focused anything.
        //
        // Also gated on playEnabled, because a disabled Button is not focusable at all: on a cold
        // start `savedPath` arrives asynchronously from the DataStore, so Play is briefly disabled
        // and a request made in that window would be dropped.
        val playFocus = remember { FocusRequester() }
        var playFocused by remember { mutableStateOf(false) }
        var playPlaced by remember { mutableStateOf(false) }
        // Requesting on placement alone is NOT enough, even though it reports success: when the
        // Android window subsequently gains focus, Compose hands initial focus to the first
        // focusable in layout order — the top-left "Select game files" button — silently
        // overriding us. So wait for the window to actually be focused and request after that.
        // Re-requesting on each window-focus gain is deliberate: it also re-selects Play when
        // returning from the game or the settings screen.
        //
        // TOUCH MODE is the reason the two earlier attempts at this failed, and it is why the
        // input-mode request below is load-bearing rather than defensive:
        //  - The app is opened by TAPPING its icon, so the window starts in Android touch mode.
        //  - Material3's Button is built on Modifier.clickable, which registers its focus target
        //    as `Focusability.SystemDefined` — defined as `canFocus = inputMode != InputMode.Touch`
        //    (Focusability.kt). In touch mode the button is therefore not focusable AT ALL, and
        //    `requestFocus()` is refused no matter how correctly it is timed.
        //  - The refusal is SILENT: requestFocus() reports it in its RETURN VALUE, so the previous
        //    `runCatching { … }.isSuccess` logged ok=true (only an exception would have made it
        //    false) and the feature looked wired up while nothing was ever focused.
        //  - The observed symptom followed from Android, not from us: with nothing focused, the
        //    first confirm press was swallowed by ViewRootImpl leaving touch mode and assigning
        //    default focus (checkForLeavingTouchModeAndConsume -> restoreDefaultFocus), which
        //    landed on "Select game files"; the second press then activated THAT button. Only once
        //    its dialog had been dismissed — by which point the system was out of touch mode, so
        //    Play was focusable — did the window-focus request below finally take, which is why
        //    Play appeared selected on the third press.
        // Requesting InputMode.Keyboard leaves touch mode (AndroidComposeView maps it to
        // View.requestFocusFromTouch(), which calls ViewRootImpl.ensureTouchMode(false)), so the
        // Button becomes focusable and the FIRST press activates Play. It must come BEFORE the
        // focus request: leaving touch mode itself assigns default focus to the first focusable,
        // and we want the last word.
        val windowInfo = LocalWindowInfo.current
        val inputModeManager = LocalInputModeManager.current
        LaunchedEffect(playPlaced, playEnabled, windowInfo) {
            if (!playPlaced || !playEnabled) return@LaunchedEffect
            snapshotFlow { windowInfo.isWindowFocused }.collect { hasWindowFocus ->
                if (!hasWindowFocus) return@collect
                // Bounded retry, because the request can legitimately lose a race with the
                // window/layout settling on a cold start. It stops as soon as focus is granted, so
                // the normal path is a single pass. runCatching still guards the "FocusRequester is
                // not initialized" throw (the node can go away between placement and this call) —
                // but the GRANTED result is now read from the return value, not inferred from the
                // absence of an exception.
                var attempt = 0
                var granted = false
                while (!granted && attempt < PLAY_FOCUS_ATTEMPTS) {
                    val keyboardMode = inputModeManager.requestInputMode(InputMode.Keyboard)
                    granted = runCatching { playFocus.requestFocus() }.getOrDefault(false)
                    attempt++
                    if (!granted) {
                        Log.d(
                            "SimplifiedLauncher",
                            "Play focus refused (attempt $attempt, keyboardMode=$keyboardMode, " +
                                "inputMode=${inputModeManager.inputMode}); retrying"
                        )
                        delay(PLAY_FOCUS_RETRY_MS)
                    }
                }
                Log.d(
                    "SimplifiedLauncher",
                    "Play focus granted=$granted after $attempt attempt(s), " +
                        "inputMode=${inputModeManager.inputMode}"
                )
            }
        }

        Button(
            onClick = {
                coroutineScope.launch {
                    attemptLaunchGame(
                        context = context,
                        savedPath = savedPath,
                        codeGroupOption = codeGroupOption,
                        bypassGameCheck = bypassGameCheck,
                        onCopyingChanged = { isCopyingResources = it },
                    )
                }
            },
            enabled = playEnabled,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                // onPlaced must come before focusRequester/the focus target so we only request
                // focus once this node genuinely exists in the layout.
                .onPlaced { playPlaced = true }
                .focusRequester(playFocus)
                .onFocusChanged { playFocused = it.isFocused },
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MwSlotWorn,
                // Explicit so the button reads as visibly greyed-out rather than merely inert —
                // the Material default would leave our hardcoded content sitting on a washed-out
                // surface.
                disabledContainerColor = MwSlotBg,
            ),
            // Focus has to be VISIBLE or a pre-selected button is indistinguishable from an idle
            // one — the player would have no way to know A does anything.
            border = BorderStroke(
                if (playFocused && playEnabled) 3.dp else 2.dp,
                when {
                    !playEnabled -> MwBronzeDark
                    playFocused -> MwBoneBright
                    else -> MwBronzeLight
                }
            )
        ) {
            if (isCopyingResources) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    color = MwBronzeLight,
                    strokeWidth = 2.dp
                )
            } else {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = MwBronzeLight.copy(alpha = playContentAlpha)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.start_game),
                    color = MwBoneBright.copy(alpha = playContentAlpha),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }

    // --- File pickers, hosted here so this screen is self-contained (same shape as the Alpha3
    // --- call sites and AlphaMigrationFirstLaunch: reuse the flow, host our own browser). ---
    BackHandler(showGameFilesBrowser) { showGameFilesBrowser = false }
    if (showGameFilesBrowser) {
        FileBrowserPopup(
            onDismiss = { showGameFilesBrowser = false },
            onFolderSelected = { folder ->
                mainVm.onGameFolderSelected(folder, context)
                refreshKey++
            },
            mode = FileBrowserMode.FOLDER
        )
    }

    // --- Manage folders. Hidden while a removal is being confirmed so the two never stack. ---
    if (showManageFolders && pendingRemoval == null) {
        ManageModFoldersDialog(
            folders = manageable,
            onRemoveRequested = { folderPendingPlan = it },
            onAddRequested = {
                showManageFolders = false
                showModsBrowser = true
            },
            onDismiss = { showManageFolders = false },
        )
    }
    pendingRemoval?.let { plan ->
        ConfirmRemoveModFolderDialog(
            plan = plan,
            onConfirm = {
                pendingRemoval = null
                coroutineScope.launch {
                    if (applyModFolderRemoval(modVm, plan)) {
                        // Removing the game files folder must also clear the STORED PATH, or the
                        // launcher keeps reporting a game folder whose `data=` line no longer
                        // exists — Play would stay enabled on a setup with no game to run. Written
                        // AFTER the cfg succeeds, so a failed write cannot leave the pref cleared
                        // and the cfg intact. "" is the same value MainPageViewModel writes when a
                        // selection fails validation, so `gameFilesConfigured` reads it as unset.
                        if (plan.isGameFiles) {
                            GameFilesPreferences.storeGameFilesPath(context, "")
                        }
                        // Re-reads the cfg, which refreshes BOTH the load-order panel (the removed
                        // plugins leave it) and this dialog's own list behind us.
                        refreshKey++
                        MToast(stringRes(R.string.simplified_remove_folder_done))
                    } else {
                        MToast(stringRes(R.string.failed_to_save_openmw_config))
                    }
                }
            },
            // Cancel drops the plan only, so the manage list comes back — nothing has been written
            // at this point.
            onDismiss = { pendingRemoval = null },
        )
    }

    BackHandler(showModsBrowser) { showModsBrowser = false }
    if (showModsBrowser) {
        FileBrowserPopup(
            onDismiss = { showModsBrowser = false },
            onFolderSelected = { folder ->
                modVm.modPathSelection(context, folder) { modPath ->
                    Log.d("Add_Data", "Add_Data: $modPath")
                    refreshKey++
                }
                showModsBrowser = false
            },
            mode = FileBrowserMode.FOLDER
        )
    }
}

/**
 * Home-screen "an update is available" strip, with an inline tappable "Dismiss".
 *
 * Dismiss is plain text rather than a Button widget on purpose: this is a passive notice, and a
 * second real button next to Play/Settings would read as another primary action. Only the word
 * itself is clickable — tapping the rest of the strip does nothing, so a stray tap while reaching
 * for the load-order list below can't silently dismiss the notice.
 */
@Composable
private fun UpdateBanner(
    version: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .background(MwFloatStone, RoundedCornerShape(10.dp))
            .border(1.dp, UpdateAccent, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Same dot as the Settings badge, tying the two signals together visually.
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(UpdateAccent, CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.updates_banner, version),
            color = MwBone,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.updates_banner_dismiss),
            color = MwBronzeLight,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            textDecoration = TextDecoration.Underline,
            // Padding inside the clickable so the tap target is comfortably bigger than the glyphs.
            modifier = Modifier
                .clickable { onDismiss() }
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}

/**
 * Launch-time notice for Tamriel Rebuilt, shown only while `Tamriel_Data.esm` is registered AND
 * enabled.
 *
 * TR adds a very large amount of content to load, and the resulting wait looks like a hang on a
 * handheld: the launcher disappears and nothing visible happens for around half a minute. Saying so
 * up front turns that into an expected pause.
 *
 * DISMISSIBLE, and remembered across restarts — the point of the notice is to set an expectation
 * once, and repeating it at every launch for a player who has already read it is noise. The
 * dismissal is stored the same way [UpdateBanner]'s is (a VERSION STRING, not a boolean), so it
 * comes back after the app updates and a reworded notice is not silently suppressed forever; see
 * [GameFilesPreferences.saveDismissedTamrielRebuiltNotice]. The `TR is enabled` condition still
 * removes it the moment the player turns TR off, independently of any dismissal.
 *
 * Styled as [UpdateBanner]'s quieter sibling: same card, bronze rather than the update accent, so
 * it reads as a note about the current setup rather than as something to act on. Only the Dismiss
 * word is clickable, for the same reason it is there — a stray tap must not silence it.
 */
@Composable
private fun TamrielRebuiltNotice(onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(MwFloatStone, RoundedCornerShape(10.dp))
            .border(1.dp, MwBronze, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(MwBronzeLight, CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.simplified_tr_notice),
            color = MwBone,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.updates_banner_dismiss),
            color = MwBronzeLight,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            textDecoration = TextDecoration.Underline,
            modifier = Modifier
                .clickable { onDismiss() }
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}

/**
 * Home-screen "Tips" box, filling the right-hand column beside the load order.
 *
 * **Tips come from the latest GitHub release's `## Tips` section when it has one**, parsed out of
 * the body the update check already fetched ([UpdateChecker.extractTips]) — no second network call
 * and no second data source; this reads the same [UpdateChecker.latestRelease] flow the Update
 * Notes card does. That lets tips be reworded between builds without shipping an APK.
 *
 * **The `launcher_tips` string-array (`values/strings.xml`) remains the fallback**, but ONLY once
 * the check has actually resolved — it is what an offline player and a release with no Tips section
 * both get. It cannot simply be hidden: this box is `weight(1f)` inside the right-hand column, so
 * removing it would leave a visible hole rather than reflowing. The array is also still the
 * translatable copy.
 *
 * **While the check is still in flight the box shows a LOADING line, not the bundled tips**
 * (Sep 10 2026). It used to show them immediately and then swap, which read as a flash of the wrong
 * content on every cold start: the bundled entries are visibly different text, so the eye catches
 * the replacement. Keyed on [UpdateChecker.state] being `Idle`/`Checking` rather than on
 * "tips are empty", and that distinction is the whole fix — "empty" cannot tell "not asked yet"
 * from "asked, and there are none", so keying on it would leave an OFFLINE player staring at
 * "Loading tips..." forever instead of falling back. Every terminal state (`UpToDate`, `Available`,
 * `Failed`) resolves the box, and `check()` always reaches one, including on a network error.
 *
 * The list scrolls inside the card rather than growing it: the card is height-bounded by the row
 * that hosts it, exactly as the load-order panel beside it is, so the home screen itself never
 * scrolls.
 *
 * Bullets are DRAWN dots rather than a `\u00b7` or `\u2022` glyph, because the game font
 * (MysticCards) has no `cmap` entry for either and would fall back or tofu — the same reason the
 * update banner draws its own dot.
 */
@Composable
private fun TipsBox(modifier: Modifier = Modifier) {
    val bundledTips = stringArrayResource(R.array.launcher_tips)
    val releaseTips = UpdateChecker.latestRelease.collectAsState().value?.tips.orEmpty()
    val updateState = UpdateChecker.state.collectAsState().value
    // "Has the check resolved yet", NOT "are there tips yet". See the KDoc: the two are only the
    // same until you are offline, and then they differ permanently.
    val checkPending = updateState is UpdateState.Idle || updateState is UpdateState.Checking
    // The release's own tips REPLACE the bundled set rather than adding to it, so a release can
    // retire a stale tip as well as add one. Falls back whole, not per-item — and not at all until
    // the check has resolved, so the bundled set never flashes past on the way to the real one.
    val tips: List<String> = when {
        releaseTips.isNotEmpty() -> releaseTips
        checkPending -> emptyList()
        else -> bundledTips.toList()
    }
    Column(
        modifier = modifier
            .background(MwFloatStone, RoundedCornerShape(12.dp))
            .border(2.dp, MwBronze, RoundedCornerShape(12.dp))
            .padding(10.dp),
    ) {
        Text(
            text = stringResource(R.string.simplified_tips_title),
            color = MwBronzeLight,
            fontSize = 16.sp,
            fontFamily = LauncherSerif,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(bottom = 6.dp)
        )
        // The dot is centred inside a box exactly one LINE HIGH, so it sits on the optical centre
        // of the tip's first line rather than at a hand-picked offset from the top. Derived from
        // the same sp value the text is given, so it stays aligned when the game font's own size
        // scale is applied (that scales fontScale, which is what toDp() reads).
        val lineHeight = with(LocalDensity.current) { TIP_LINE_HEIGHT.toDp() }
        if (tips.isEmpty()) {
            Text(
                text = stringResource(
                    if (checkPending) R.string.simplified_tips_loading
                    else R.string.simplified_tips_empty
                ),
                color = MwBoneDim,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            return@Column
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            tips.forEachIndexed { index, tip ->
                if (index > 0) Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier.height(lineHeight),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .background(MwBronzeLight, CircleShape)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tip,
                        color = MwBone,
                        fontSize = TIP_FONT_SIZE,
                        lineHeight = TIP_LINE_HEIGHT,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/**
 * A bronze settings card whose body collapses to just its heading.
 *
 * Reuses the collapsible pattern the settings tree already established in [IniSectionCard] — a
 * clickable heading row with a `KeyboardArrowUp`/`Down` chevron, content composed only while
 * expanded — rather than introducing a second one. What is NOT reused is that composable itself:
 * it is an `ElevatedCard` in the Material palette, hardcoded to a list of ini settings, whereas
 * these cards are the launcher's own `MwFloatStone`/`MwBronze` family with a `LauncherSerif`
 * heading. So the mechanism is shared by convention and the shell is shared by this helper, which
 * both collapsible cards call so the header can only ever be written once.
 *
 * Collapsed by DEFAULT: both callers are occasional, deliberate maintenance actions that were
 * pushing the settings tree itself off the first screen.
 *
 * State is `rememberSaveable`, so a card stays open across a rotation or a process death — but it
 * is deliberately NOT persisted to the DataStore. Which sections are open is transient navigation
 * state, not a setting.
 */
@Composable
private fun ColumnScope.LauncherCollapsibleCard(
    title: String,
    widthFraction: Float,
    // Opens the card when it turns true (e.g. a check found something), without forcing it to stay
    // open: a collapse after that sticks until the value changes again.
    autoExpand: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    LaunchedEffect(autoExpand) { if (autoExpand) expanded = true }
    Column(
        modifier = Modifier
            .fillMaxWidth(widthFraction)
            .align(Alignment.CenterHorizontally)
            .background(MwFloatStone, RoundedCornerShape(12.dp))
            .border(2.dp, MwBronze, RoundedCornerShape(12.dp))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CollapsibleCardHeader(
            title = title,
            expanded = expanded,
            onToggle = { expanded = !expanded },
        )
        if (expanded) {
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

/**
 * The heading row of a collapsible launcher card: title, an optional attention dot, and the
 * expand/collapse chevron.
 *
 * Split out of [LauncherCollapsibleCard] so the Updates and Release Notes pair can use the same
 * header while SHARING one expanded state between them — that card owns its state, which is right
 * for a standalone section and wrong for two cards that open and close together.
 *
 * State is passed in rather than held here, so a caller can hoist it as far as it needs to.
 */
@Composable
private fun CollapsibleCardHeader(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    badgeDescription: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            // The whole heading row is the target, not just the chevron: a 16sp chevron alone
            // is a poor touch target, and tapping a section title to open it is the gesture
            // the ini section cards already teach.
            .clickable { onToggle() }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (badgeDescription != null) {
            // The SAME dot as the home screen's Settings badge and update banner, so "there is an
            // update" looks identical everywhere it is said. It lives on the HEADER rather than in
            // the card body precisely so it survives the card being collapsed — a collapsed card
            // that could not say an update was waiting would be a good way to miss one.
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(UpdateAccent, CircleShape)
                    // Decorative, so the meaning is carried by the text description below.
                    .semantics { contentDescription = badgeDescription }
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = title,
            color = MwBronzeLight,
            fontSize = 16.sp,
            fontFamily = LauncherSerif,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = if (expanded) {
                Icons.Default.KeyboardArrowUp
            } else {
                Icons.Default.KeyboardArrowDown
            },
            // The row's own state is announced by the heading plus this icon; a separate
            // description would be read out twice.
            contentDescription = null,
            tint = MwBronzeLight,
        )
    }
}

/** Setup-action button for the top row. Same palette as [org.openmw.ui.view.SetupButton], but
 *  width-flexible so three items can share a row (SetupButton hardcodes `fillMaxWidth(0.7f)`). */
@Composable
private fun LauncherActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    flashing: Boolean = false,
    secondaryText: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
) {
    val transition = rememberInfiniteTransition(label = "launcherBtn")
    val pulse by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 500), RepeatMode.Reverse),
        label = "pulse",
    )
    Button(
        onClick = onClick,
        modifier = modifier
            // 52dp rather than 44dp so a button carrying a secondary line is the same height as one
            // that does not — two visibly different heights side by side in the action row read as a
            // layout mistake.
            .heightIn(min = 52.dp)
            .then(if (flashing) Modifier.graphicsLayer(scaleX = pulse, scaleY = pulse) else Modifier),
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MwSlotBg),
        border = BorderStroke(1.dp, if (flashing) MwBronzeLight else MwBronzeDark),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = text,
                color = if (flashing) MwBronzeLight else MwBone,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (secondaryText != null) {
                // A clickable INSIDE a Button: the inner clickable consumes the tap, so the
                // enclosing Button's onClick does not also fire. Underlined so it reads as its own
                // target rather than as a subtitle — an inert-looking label that is actually the
                // only way to reach removal would never be found.
                Text(
                    text = secondaryText,
                    color = MwBronzeLight,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clickable(enabled = onSecondaryClick != null) {
                            onSecondaryClick?.invoke()
                        },
                )
            }
        }
    }
}

/**
 * The mod load-order panel: the Content (ESM/ESP) entries from openmw.cfg, drag-reorderable by the
 * handle on each row and individually enable/disable-able by the checkbox on each row.
 *
 * A DISABLED entry is a `;content=…`-commented line, which [readModValues] surfaces as
 * `isChecked = false` and [ModAssistantViewModel.writeModValuesToFile] re-emits with the `;` — so
 * the persistence half of the toggle was already proven by drag-reorder (a disabled row has always
 * survived a reorder correctly). What was missing was any UI: this panel used to ignore
 * `isChecked` entirely, so a disabled plugin rendered IDENTICALLY to an enabled one. The checkbox
 * and the dimmed row below are the two halves of that fix, and the dimming matters on its own —
 * without it the list actively misreports the config.
 *
 * Reuses the Alpha3 load-order LOGIC wholesale — [readModValues] to load, and
 * [ModAssistantViewModel.writeModValuesToFile] with `targetCategory = "content"` to persist, which
 * is the same call the Alpha3 Content tab makes on drop. Both launchers therefore read and write
 * the same openmw.cfg section in the same format.
 *
 * The drag GLUE (the `sh.calvin.reorderable` state + handle) is written here rather than shared,
 * because in `ModValuesList` it is inline inside a ~300-line item lambda that also carries the tab
 * bar, search/nav/terminal panels and several dialogs; extracting it would mean substantially
 * rewriting the Alpha3 Content tab, which this phase is not permitted to touch. Only the ~10 lines
 * of library wiring are re-expressed — no reorder or persistence logic is duplicated.
 *
 * Unlike the Alpha3 list this one is fixed to the Content category (no tab index), which is what
 * removes the coupling to the Alpha3 tab layout.
 */
@Composable
private fun ModLoadOrderPanel(
    viewModel: ModAssistantViewModel,
    refreshKey: Int,
    savedPath: String?,
    gameFilesMissing: Boolean,
    modifier: Modifier = Modifier,
) {
    val contentKey = OpenMWConfigUtils.ConfigKeyType.Content.key
    val coroutineScope = rememberCoroutineScope()
    val view = LocalView.current

    var items by remember { mutableStateOf(emptyList<ModValue>()) }

    // Re-read from openmw.cfg only when something could have changed it — NOT on every
    // recomposition (Alpha3's ModValuesList does that, which would discard an in-progress drag).
    //
    // But neither trigger means the cfg is READY: `processSelectedFolder` writes the content=/data=
    // lines on its own fire-and-forget `scope.launch`, so it can land AFTER this effect runs. On the
    // "Yes" (auto-detected folder) path that is deterministic — `storeGameFilesPath` is awaited, so
    // `savedPath` always emits before the write — which showed an empty list that never recovered.
    // The "No" path only appeared to work because it happens to fire two triggers.
    //
    // So the read goes through collectSettledModValues, which re-reads for a bounded window while
    // the cfg is still settling. Bounded and self-limiting, in the spirit of the icon pipeline's
    // bounded retry.
    LaunchedEffect(refreshKey, savedPath) {
        collectSettledModValues { values ->
            items = values.filter { it.category == contentKey }
        }
    }

    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        items = items.toMutableList().apply { add(to.index, removeAt(from.index)) }
    }

    // The ONE writer for this panel, shared by the drag handler and the enable/disable checkbox —
    // the same call the Alpha3 Content tab makes on drop. It rewrites the whole `content` section
    // from `values`, mapping each entry to `content=` or `;content=` by its `isChecked`, so a
    // reorder and a toggle are the same operation as far as the file is concerned.
    //
    // The list is passed in rather than read from `items` inside, so a caller that has just
    // assigned `items` cannot depend on snapshot-visibility timing for what it persists.
    //
    // Deliberately NOT Alpha3's approach of rewriting the single matching line in openmw.cfg
    // directly: that hand-rolls the `;` prefixing a second time and matches lines by string
    // equality, which drifts from the writer the drag path already uses.
    fun persist(values: List<ModValue>) {
        coroutineScope.launch {
            viewModel.writeModValuesToFile(
                modValues = values,
                filePath = Constants.USER_OPENMW_CFG,
                targetCategory = contentKey,
                onFinish = { isSuccess ->
                    if (!isSuccess) {
                        MToast(stringRes(R.string.failed_to_save_openmw_config))
                    }
                }
            )
        }
    }

    var showResetOrder by remember { mutableStateOf(false) }
    if (showResetOrder) {
        AlertDialog(
            onDismissRequest = { showResetOrder = false },
            title = { Text(stringResource(R.string.simplified_reset_load_order)) },
            text = { Text(stringResource(R.string.simplified_reset_load_order_tip)) },
            confirmButton = {
                TextButton(onClick = {
                    // Renumbered exactly as the drag handle does — writeModValuesToFile sorts by
                    // id, so reordering the list without reassigning ids would write the OLD order
                    // straight back. isChecked rides along on the copy, so a disabled plugin stays
                    // disabled through a reset; this reorders, it does not re-enable anything.
                    // Also puts Bethesda's official plugins back to vanilla's OFF. That is the
                    // one enabled-state change a reset makes: every other plugin keeps whatever the
                    // player set, since disabling a mod is a deliberate act and a reorder button
                    // must not undo it.
                    val reset = items
                        .sortedByDefaultLoadOrder { it.value }
                        .mapIndexed { i, item ->
                            item.copy(
                                id = i + 1,
                                isChecked = item.isChecked && defaultEnabledFor(item.value)
                            )
                        }
                    items = reset
                    persist(reset)
                    showResetOrder = false
                }) { Text(stringResource(R.string.btn_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showResetOrder = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    Column(
        modifier = modifier
            .background(MwFloatStone, RoundedCornerShape(12.dp))
            // A defined edge so the narrower width reads as a deliberate card rather than as
            // content that just failed to fill the screen. Bronze frame = the companion's mwPanel.
            .border(2.dp, MwBronze, RoundedCornerShape(12.dp))
            .padding(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                // Own string, NOT the shared R.string.content — that one is ConfigKeyType.Content.tag
                // and the Alpha3 tab label, so renaming it would rename those too.
                text = stringResource(R.string.simplified_load_order),
                color = MwBronzeLight,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 4.dp).weight(1f)
            )
            // The way back to the default order (LoadOrder.kt) once it has been rearranged — and the
            // only way for an EXISTING player to get it at all, since the default is applied when a
            // plugin is first registered and their library was registered before it existed.
            // Confirmed, because it discards whatever arrangement is there.
            if (items.isNotEmpty()) {
                TextButton(onClick = { showResetOrder = true }) {
                    Text(
                        text = stringResource(R.string.simplified_reset_load_order),
                        color = MwBronzeLight,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        if (items.isEmpty()) {
            // Two DIFFERENT empty states. Showing "Morrowind folder not found" for both is what
            // made the refresh race above look like a path bug: game files were set correctly and
            // the list was merely empty, but the panel claimed the folder was missing.
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (gameFilesMissing) {
                        stringResource(R.string.morrowind_folder_not_found_tip)
                    } else {
                        stringResource(R.string.simplified_no_content_files)
                    },
                    color = MwBoneDim,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
            }
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = lazyListState,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            itemsIndexed(items, key = { _, item -> item.stableId }) { index, modValue ->
                ReorderableItem(reorderableState, key = modValue.stableId) { isDragging ->
                    val background by animateColorAsState(
                        if (isDragging) MwSlotWorn else MwSlotBg,
                        label = "rowBg"
                    )
                    Card(colors = CardDefaults.cardColors(containerColor = background)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Enable/disable. A CHECKBOX rather than a tap on the row: the row is
                            // also the drag surface, and a mis-tap while reaching for the handle
                            // must not silently disable a plugin. Its own 48dp touch target keeps
                            // it well clear of the handle at the far end of the row.
                            Checkbox(
                                checked = modValue.isChecked,
                                onCheckedChange = { checked ->
                                    val updated = items.map {
                                        // Matched on stableId, not id: ids are only sequential
                                        // after a drag renumbers them, and readModValues numbers
                                        // across ALL categories, so they are not unique-per-row
                                        // in any way worth relying on here.
                                        if (it.stableId == modValue.stableId) {
                                            it.copy(isChecked = checked)
                                        } else {
                                            it
                                        }
                                    }
                                    items = updated
                                    persist(updated)
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = MwBronzeLight,
                                    checkmarkColor = MwStoneDark,
                                    uncheckedColor = MwBronzeDark,
                                )
                            )
                            Text(
                                // The ordinal is the row's POSITION (index + 1), and disabled rows
                                // keep theirs — load order still matters for when the plugin comes
                                // back, and numbering only the enabled rows would make every
                                // number below a toggle jump.
                                text = "${index + 1}",
                                color = if (modValue.isChecked) MwBronzeLight else MwBronzeDark,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(end = 6.dp)
                            )
                            Text(
                                text = modValue.value,
                                color = if (modValue.isChecked) MwBone else MwBoneDim,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(vertical = 8.dp)
                            )
                            IconButton(
                                modifier = Modifier.draggableHandle(
                                    onDragStarted = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        }
                                    },
                                    onDragStopped = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        }
                                        // Renumber so the writer's sortedBy(id) matches the order
                                        // just dragged, then persist. `isChecked` rides along on
                                        // the copy, so a disabled row keeps its `;` through a
                                        // reorder.
                                        val reordered =
                                            items.mapIndexed { i, item -> item.copy(id = i + 1) }
                                        items = reordered
                                        persist(reordered)
                                    }
                                ),
                                onClick = {}
                            ) {
                                Icon(
                                    Icons.Rounded.Menu,
                                    contentDescription = "Reorder",
                                    tint = MwBoneDim
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The simplified launcher's settings screen: a pinned back arrow + search field above one
 * scrolling list of the Settings.cfg categories, the launcher toggle, and Reset settings.
 *
 * The Settings.cfg half is entirely [IniSettings] — the same composable the Alpha3 settings page
 * hosts — so parsing, the collapsible section cards, the per-option editors, the search filter and
 * the write-back are shared, not reimplemented. The only thing this screen owns is the search
 * FIELD, handed to `IniSettings` via `externalSearchQuery` so it can be pinned above the scroll
 * area instead of scrolling away with the categories.
 */
@Composable
private fun SimplifiedSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Same remember-then-collect shape; `initial = true` matches the store's own default so the
    // switch never shows the wrong position for a frame.
    val gameFontFlow = remember(context) { GameFilesPreferences.loadLauncherGameFont(context) }
    val launcherGameFont by gameFontFlow.collectAsState(initial = true)
    // Same remember-then-collect shape; the initial value matches the store's own fallback so the
    // dropdown never shows the wrong device for a frame.
    val displayProfileFlow = remember(context) { GameFilesPreferences.loadDisplayProfile(context) }
    val displayProfile by displayProfileFlow.collectAsState(initial = DisplayRoles.PROFILE_DEFAULT)
    val resolutionTierFlow = remember(context) {
        GameFilesPreferences.loadResolutionTier(context)
    }
    val resolutionTier by resolutionTierFlow.collectAsState(initial = RESOLUTION_TIER_NATIVE)
    var showResetDialog by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var confirmModOrder by rememberSaveable { mutableStateOf(false) }
    // Bumped whenever something OUTSIDE the settings list rewrites settings.cfg (Copy settings from
    // Alpha3, Reset settings). IniSettings snapshots that file at first composition and only
    // re-reads after one of its own edits, so an external write is invisible to it; re-keying the
    // composable discards its remembered snapshot and forces a fresh readIniValues().
    var settingsRefreshKey by rememberSaveable { mutableStateOf(0) }
    // Needed only for writeModValuesToFile — the same writer the drag-reorder UI uses.
    val modVm: ModAssistantViewModel = hiltViewModel()

    Column(modifier = Modifier.fillMaxSize()) {
        // 1. Back arrow + search, PINNED above the scroll area.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = MwBronzeLight
                )
            }
            Spacer(Modifier.width(4.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Search settings...", color = MwBoneDim) },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null, tint = MwBoneDim)
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = MwBoneBright,
                    unfocusedTextColor = MwBone,
                    focusedBorderColor = MwBronzeLight,
                    unfocusedBorderColor = MwBronzeDark,
                    cursorColor = MwBronzeLight,
                )
            )
        }

        // Breathing room between the pinned search row and the scrolling content below it.
        Spacer(Modifier.height(12.dp))

        // 2. One scrolling list: the 20 Settings.cfg categories, then the launcher toggle, then
        //    Reset settings. No drag interaction here (unlike the mod panel), so a single
        //    verticalScroll is correct — and IniSettings is a plain Column, not a lazy list.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            // In-app updater, paired with the release notes for whatever GitHub last reported.
            // Sits ABOVE the Settings.cfg cards (and below the transient Alpha3 transfer block) so
            // it's reachable without scrolling past 20 category cards — it's an occasional,
            // deliberate action, not something buried in the settings tree.
            //
            UpdatesSection()
            Spacer(Modifier.height(14.dp))

            // Where the mod list lives, which folders are registered, and a check for the setups
            // the engine will refuse to start. Near the top because the home screen's mod-problem
            // notice sends the player here.
            ModSetupCard()
            Spacer(Modifier.height(14.dp))

            // Navmesh pre-generation. Sits with the other occasional maintenance actions rather
            // than on the home screen: it is a long, deliberate, load-order-scoped operation that
            // takes over the app while it runs, so it wants a confirm step and no chance of a
            // stray tap from the Play screen.
            NavmeshCard()
            Spacer(Modifier.height(14.dp))

            // Bug reports. With the other maintenance cards, and in the LAUNCHER rather than the
            // companion on purpose: the players who most need it are the ones whose game does not
            // start, or whose second screen never appears.
            ReportProblemCard()
            Spacer(Modifier.height(14.dp))

            // Ko-fi. Always visible (not collapsible: it is one sentence and one button), and
            // below the maintenance cards so it is never between a player and what they came for.
            SupportCard()
            Spacer(Modifier.height(14.dp))

            // Settings.cfg editor in its own bordered card, same family as the Transfer card above
            // but wider. Deliberately NO fixed height and no weight(): the Column wraps its content,
            // so the box grows and shrinks as the section drop-downs expand, and the surrounding
            // verticalScroll absorbs the extra height.
            Column(
                modifier = Modifier
                    .fillMaxWidth(SETTINGS_SECTION_WIDTH_FRACTION)
                    .align(Alignment.CenterHorizontally)
                    .background(MwFloatStone, RoundedCornerShape(12.dp))
                    .border(2.dp, MwBronze, RoundedCornerShape(12.dp))
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.openmw_settings),
                    color = MwBronzeLight,
                    fontSize = 16.sp,
                    fontFamily = LauncherSerif,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )

                // The ENTIRE Settings.cfg editor, reused as-is from the Alpha3 settings page:
                // parsing, the collapsible section cards, the option editors and the write-back are
                // all IniSettings'. Only the search field is ours, handed in so it can be pinned
                // above. Re-keyed so an external rewrite of settings.cfg (Copy settings / Reset
                // settings) discards its one-shot snapshot and re-reads the file.
                key(settingsRefreshKey) {
                    IniSettings(externalSearchQuery = searchQuery)
                }
            }

            // Alpha3 transfer, BELOW the Settings.cfg card and matched to its width so the three
            // cards on this screen read as one column. It is a transient first-run affordance —
            // AlphaMigrationButtons returns early (and this whole block disappears) once /Alpha3/
            // is gone — and it is COLLAPSED by default, so sitting last costs a migrating user one
            // scroll while keeping the settings tree at the top for everyone else, permanently.
            //
            // The buttons themselves are the SAME composable the Alpha3 home screen uses: it owns
            // the oldFolderExists() gate, the confirm dialogs, the copySaves()/copySettings() calls
            // and the result toasts. Nothing about the copy behaviour is re-expressed here.
            if (AlphaMigration.oldFolderExists()) {
                Spacer(Modifier.height(14.dp))
                LauncherCollapsibleCard(
                    title = stringResource(R.string.simplified_transfer_from_alpha3),
                    widthFraction = SETTINGS_SECTION_WIDTH_FRACTION,
                ) {
                    AlphaMigrationButtons(onSettingsCopied = { settingsRefreshKey++ })
                    // Third migration action, alongside the two AlphaMigrationButtons renders.
                    // Same SetupButton styling so the group reads as one set.
                    SetupButton(
                        text = stringResource(R.string.simplified_copy_mod_order),
                        onClick = { confirmModOrder = true },
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = MwBronzeDark
            )

            // Game font — above the launcher toggle, since it changes THIS launcher's appearance
            // while the toggle leaves it entirely. Applies to the simplified launcher only; the
            // Alpha3 launcher keeps the system font either way.
            SettingRow(
                title = stringResource(R.string.launcher_game_font),
                subtitle = stringResource(R.string.launcher_game_font_tip)
            ) {
                Switch(
                    checked = launcherGameFont,
                    onCheckedChange = {
                        scope.launch { GameFilesPreferences.saveLauncherGameFont(context, it) }
                    }
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MwBronzeDark
            )

            // Device display profile — which physical screen the GAME renders on, and therefore
            // which one the companion takes. Below the font row and above Reset, so it sits with
            // the other app-level settings rather than beside a destructive action.
            //
            // Two users on Retroid dual-screen hardware report the game and companion landing on
            // opposite panels from the Thor's, which this exists to correct. It is a role SWAP, not
            // a resolution override: each screen's real size is still detected from whichever
            // display ends up holding the game role.
            //
            // The LAUNCHER never moves, whatever is selected here — see DisplayRoles — so a wrong
            // choice can only misplace the game and is always undoable from this same screen.
            SettingRow(
                title = stringResource(R.string.launcher_device),
                subtitle = stringResource(R.string.launcher_device_tip)
            ) {
                DeviceProfileDropdown(
                    selected = displayProfile,
                    onSelected = { id ->
                        // Cached immediately so the choice applies to the very next Play without
                        // waiting on the DataStore write to land.
                        DisplayRoles.onProfileChanged(id)
                        scope.launch {
                            GameFilesPreferences.saveDisplayProfile(context, id)
                            // Re-pin the render resolution to the display the game will now use.
                            // MainActivity's own pass already ran at launch, so without this the
                            // resolution stays one launch behind the setting: switch profile, press
                            // Play, and the game renders on the new panel at the old panel's size.
                            // It only corrected itself after closing and reopening the launcher.
                            context.applyGameScreenResolution()
                        }
                    }
                )
            }

            // Custom profile: the player picks both screens. Shown ONLY while Custom is selected,
            // so nothing about the preset rows changes for anyone else.
            if (displayProfile == DisplayRoles.PROFILE_CUSTOM) {
                CustomScreensPanel()
            }

            // Single Screen Device: the legacy Alpha3 touch controls (GitHub issue, Dec 2026).
            // Custom: the same setting picks the companion's TOUCH layout (the companion shrunk to
            // the middle, sticks and buttons either side) for players with no controller (Dec 2026).
            // Shown ONLY under those two, since TouchControls never draws controls on any other.
            // Automatic = while no gamepad is connected (checked live in game).
            if (displayProfile == DisplayRoles.PROFILE_SINGLE || displayProfile == DisplayRoles.PROFILE_CUSTOM) {
                val touchMode by remember(context) { GameFilesPreferences.loadTouchControlsMode(context) }
                    .collectAsState(initial = TouchControls.MODE_AUTO)
                SettingRow(
                    title = stringResource(R.string.launcher_touch_controls),
                    subtitle = stringResource(
                        if (displayProfile == DisplayRoles.PROFILE_CUSTOM) R.string.launcher_touch_controls_custom_tip
                        else R.string.launcher_touch_controls_tip
                    )
                ) {
                    TouchControlsDropdown(
                        selected = touchMode,
                        onSelected = { mode ->
                            scope.launch { GameFilesPreferences.saveTouchControlsMode(context, mode) }
                        }
                    )
                }
            }

            // Render resolution, directly under Device because the two are one subject and share
            // one resolver: Device picks WHICH display holds the game role, this picks HOW MANY
            // PIXELS are drawn on it. Splitting them across two screens would hide that.
            //
            // Main Settings rather than Dev Tools deliberately: this is a supported, legible
            // performance control of the kind every console game ships, not a "not really
            // supported" one. Defaulting to Native means it costs nothing to anyone who never
            // opens it.
            //
            // The stored value is a target HEIGHT, never a width x height pair — the width is
            // recomputed from the live display's real aspect ratio inside
            // applyGameScreenResolution, so this stays correct across a profile change. See
            // resolveTieredGameResolution and RESOLUTION_TIER_KEY.
            SettingRow(
                title = stringResource(R.string.launcher_resolution),
                subtitle = stringResource(R.string.launcher_resolution_tip)
            ) {
                ResolutionTierDropdown(
                    selected = resolutionTier,
                    onSelected = { height ->
                        scope.launch {
                            GameFilesPreferences.saveResolutionTier(context, height)
                            // Same reason the Device row re-pins: MainActivity's once-per-launch
                            // pass has already happened, so without this the tier would not reach
                            // settings.cfg until the launcher was closed and reopened. The engine
                            // still only READS settings.cfg at startup, so this makes the change
                            // land on the next Play rather than the launch after it.
                            context.applyGameScreenResolution()
                        }
                    }
                )
            }

            // Vibration (re-added Dec 9 2026, ON by default): the Alpha3 sound-driven rumble plus
            // the touch buttons' tap buzz, both behind GameFilesPreferences' one vibration_state.
            // Same key the full Alpha3 settings page writes, so the two launchers agree.
            val vibrationOn by remember(context) { GameFilesPreferences.loadVibrationState(context) }
                .collectAsState(initial = true)
            SettingRow(
                title = stringResource(R.string.launcher_vibration),
                subtitle = stringResource(R.string.launcher_vibration_tip)
            ) {
                Switch(
                    checked = vibrationOn,
                    onCheckedChange = {
                        scope.launch { GameFilesPreferences.saveVibrationState(context, it) }
                    }
                )
            }

            // There used to be a single-screen "On-screen keyboard button" switch here, shown only
            // under Single Screen Device. REMOVED Sep 10 2026 at the developer's call: that keyboard
            // is the ONLY route to text entry and the console on a device with no companion screen,
            // so the button is simply part of the profile now and cannot be turned off. See
            // SingleScreenKeyboardButton.

            // Say so when the selected profile cannot be honoured here, rather than letting it
            // look applied. Only reachable on a device with no second display, since that is the
            // one remaining requirement for the swap. See DisplayRoles.swapSupported.
            //
            // Single Screen Device is excluded: it is the one profile that WANTS no second display,
            // so on the hardware it is meant for this notice would fire on every correct selection
            // and report the right answer as a failure.
            if (displayProfile != DisplayRoles.PROFILE_DEFAULT &&
                displayProfile != DisplayRoles.PROFILE_SINGLE &&
                // Custom is excluded: swapSupported() asks about the PRESENTATION category, which
                // Custom does not depend on, and its own panel lists what it found instead.
                displayProfile != DisplayRoles.PROFILE_CUSTOM &&
                !DisplayRoles.swapSupported(context)
            ) {
                Text(
                    text = stringResource(R.string.launcher_device_unsupported),
                    color = UpdateAccent,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MwBronzeDark
            )

            // Gameplay options (Dec 9 2026): the developer's own Stealth Archer features, LAUNCHER
            // ONLY by design (no in-game row). Written into the companion mod on each Play; see
            // GameplayOptions. The note recommends the three third-party mods they were built
            // alongside, which are deliberately NOT bundled.
            GameplayOptionsSection(context)

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MwBronzeDark
            )

            // The "Use simplified launcher" switch stood here. REMOVED (Aug 25 2026) along with
            // its twin in the Alpha3 launcher's own settings, so the simplified launcher is the
            // only one a player can reach. Nothing was deleted behind it — the Alpha3 launcher and
            // GameFilesPreferences.saveSimplifiedLauncher are both intact — only the way in.
            // GameFilesPreferences.forceSimplifiedLauncherOnce moves anyone already on Alpha3 over.

            SettingRow(title = stringResource(R.string.reset_settings)) {
                OutlinedButton(onClick = { showResetDialog = true }) {
                    Text(stringResource(R.string.reset_settings))
                }
            }
        }
    }

    if (confirmModOrder) {
        AlertDialog(
            onDismissRequest = { confirmModOrder = false },
            title = { Text(stringResource(R.string.simplified_copy_mod_order)) },
            text = { Text(stringResource(R.string.simplified_copy_mod_order_tip)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmModOrder = false
                        scope.launch { importAlpha3ModOrder(modVm) }
                    }
                ) { Text(stringResource(R.string.btn_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmModOrder = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text(stringResource(R.string.confirm_reset)) },
            text = { Text(stringResource(R.string.reset_the_settings_tip)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        // Exactly the action behind the Alpha3 launcher's "Reset Settings" menu
                        // item — shared, not reimplemented.
                        resetUserSettingsFile(context)
                        // Also rewrites settings.cfg, so the list below must re-read it.
                        settingsRefreshKey++
                        showResetDialog = false
                    }
                ) {
                    Text(stringResource(R.string.btn_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }
}

/**
 * "Updates" card — check GitHub for a newer release and download it.
 *
 * Phase 1: there is deliberately NO working install action. Handing the downloaded APK to the
 * package installer needs a `FileProvider`, `REQUEST_INSTALL_PACKAGES` and the per-app
 * unknown-sources grant, none of which exist yet, so the Install button is present but disabled
 * with an explanatory note rather than faked.
 *
 * All state lives in [UpdateChecker], not here, so the result of the automatic on-launch check is
 * already showing when this screen opens instead of being re-fetched.
 */
/** Where the engine keeps the navmesh cache. Matches `Constants.USER_FILE_STORAGE/navmesh.db`,
 *  which is what the engine logs as "Using ... to store navigation mesh cache". */
private fun navmeshDbFile() = File("${Constants.USER_FILE_STORAGE}/navmesh.db")

/**
 * How many navmesh tiles the cache actually holds.
 *
 * **File size is NOT a usable proxy and reporting it alone is actively misleading** — an EMPTY
 * navmesh.db is 24,576 bytes of SQLite schema, which reads as "24 KB, looks populated" while
 * containing nothing. That is exactly how the cache went unnoticed as non-functional: both apps
 * ship `write to navmeshdb = false`, so the engine opens the DB, creates the schema and never
 * writes a tile. Counting rows is the only honest answer to "is this generated yet".
 *
 * Returns null if the file is absent or unreadable; -1 is never returned, so a null reads as
 * "nothing there" and any Int as a real count.
 */
private fun navmeshDbSize(): Long = navmeshDbFile().let { if (it.exists()) it.length() else 0L }

/**
 * Delete the cache. Also removes `navmesh.db-journal` if present: a run killed mid-transaction (the
 * Stop button does exactly that) leaves one behind, and an orphan journal beside a missing database
 * is a state SQLite has to reason about for no reason.
 */
private fun deleteNavmeshDb() {
    runCatching { navmeshDbFile().takeIf { it.exists() }?.delete() }
    runCatching { File("${Constants.USER_FILE_STORAGE}/navmesh.db-journal").takeIf { it.exists() }?.delete() }
}

private fun navmeshTileCount(): Int? {
    val f = navmeshDbFile()
    if (!f.exists()) return null
    return runCatching {
        SQLiteDatabase.openDatabase(f.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM tiles", null).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
        }
    }.getOrNull()
}

/**
 * Pre-generate the navmesh for the whole load order.
 *
 * **Nothing here is new machinery.** `navmeshtool` is already compiled into `libopenmw.so` by
 * `navmeshtool.patch`, which hooks `main.cpp`: if `OPENMW_GENERATE_NAVMESH_CACHE` is set the engine
 * runs the tool instead of the game and exits. `EngineActivity` already branches on
 * `UIStateManager.useNavmesh` to show [ProgressWithNavmesh] instead of the HUD. All of that has
 * been present and working the whole time — it was reachable only from the ALPHA3 launcher's top-bar
 * menu (`TopBottomBar.kt`), which stopped being reachable when that launcher was removed on
 * Aug 25 2026. This card is the same three lines of trigger logic, re-exposed here.
 *
 * Launch goes through [attemptLaunchGame], NOT a bare `startGame()` — the Alpha3 menu item calls
 * `startGame()` directly, which skips `resourcePrepare()`. See that function for why Play must not
 * do this; the tool needs the same `resources/` tree the engine does.
 */
@Composable
private fun ColumnScope.NavmeshCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val savedPathFlow = remember(context) { GameFilesPreferences.getGameFilesUriState(context) }
    val savedPath by savedPathFlow.collectAsState(initial = null)
    val codeGroupFlow = remember(context) { readCodeGroup(context) }
    val codeGroupOption by codeGroupFlow.collectAsState(initial = "OpenMW")
    val bypassFlow = remember(context) { GameFilesPreferences.loadBypassGameCheck(context) }
    val bypassGameCheck by bypassFlow.collectAsState(initial = false)

    // Read once per composition of this card rather than on a timer: it only changes as a result of
    // a run, and a run leaves this screen entirely.
    // MUTABLE, not a plain remember: deleting happens in-place without leaving this screen, so the
    // card has to be able to re-read itself. Everything else here leaves for the engine.
    var tiles by remember { mutableStateOf(navmeshTileCount()) }
    var sizeBytes by remember { mutableStateOf(navmeshDbSize()) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val hasCache = (tiles ?: 0) > 0
    // null = no dialog open. true = REBUILD (delete the DB first), false = UPDATE (keep it).
    var pendingRebuild by rememberSaveable { mutableStateOf<Boolean?>(null) }

    /**
     * Start a run. [rebuild] decides the ONE behavioural difference between the two buttons:
     * whether the existing DB is deleted first.
     *
     * **navmeshtool is incremental by nature** — for every tile it calls
     * `find(worldspace, tilePosition, input)` and REUSES a match rather than regenerating it. Since
     * `input` is the tile's own collision geometry, an update run rebuilds only what actually
     * changed. Deleting first throws that away, which is why it is a separate, clearly-labelled
     * action rather than the default.
     *
     * The reason rebuild exists at all is ORPHANS: tiles from a previous load order are never
     * evicted, so an update-only cache grows forever toward the engine's 2GB
     * `max navmeshdb file size`. The tool's own `--remove-unused-tiles` would solve that, but it
     * defaults off and there is no way to pass arguments (the app's ARG_LINE plumbing stores a
     * string and nothing ever reads it back). So deleting is currently the only way to reclaim it.
     */
    fun startRun(rebuild: Boolean) {
        if (rebuild) runCatching { navmeshDbFile().takeIf { it.exists() }?.delete() }
        // The progress channel is a PROCESS env var set by setenv() natively, so it outlives a run.
        // A second run in the same process would otherwise open by reading the previous run's final
        // "100.0" and report complete instantly. In practice the process dies at the end of every
        // run so this is belt-and-braces, but it costs nothing and the failure would be silent.
        Os.setenv("NAVMESHTOOL_MESSAGE", "0.0", true)
        // The trigger the patched main.cpp checks with getenv().
        Os.setenv("OPENMW_GENERATE_NAVMESH_CACHE", "1", true)
        UIStateManager.useNavmesh = true
        scope.launch {
            attemptLaunchGame(
                context = context,
                savedPath = savedPath,
                codeGroupOption = codeGroupOption,
                bypassGameCheck = bypassGameCheck,
            )
        }
    }

    // Collapsed to its heading by default, like the transfer card above it: every action in here
    // takes over the app for a long time, so it is somewhere you go deliberately rather than
    // something that should occupy a screenful on the way to the settings tree.
    LauncherCollapsibleCard(
        title = "Navmesh Cache",
        widthFraction = SETTINGS_SECTION_WIDTH_FRACTION,
    ) {
        Text(
            text = if (hasCache) {
                "Generated: ${"%,d".format(tiles)} tiles cached " +
                    "(${"%.2f".format(sizeBytes / 1e9)} GB)."
            } else {
                "Not generated. Pathfinding data is rebuilt every session as you explore."
            },
            color = MwBoneDim,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        if (hasCache) {
            // Two actions once a cache exists, because they cost wildly different amounts of time
            // and only one of them reclaims space. Update first: it is the one you want after an
            // ordinary mod change.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LauncherActionButton(
                    text = "Update navmesh",
                    onClick = { pendingRebuild = false },
                    modifier = Modifier.weight(1f),
                )
                LauncherActionButton(
                    text = stringResource(R.string.regenerate_navmesh),
                    onClick = { pendingRebuild = true },
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = "Update only builds what changed, so it is much faster after a small mod " +
                    "change. Rebuild starts from scratch, which takes far longer but reclaims the " +
                    "space used by tiles from your previous load order.",
                color = MwBoneDim,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp)
            )
            // Deliberately quieter than the two run buttons and set apart from them: it is
            // destructive, it is the least likely thing you came here to do, and it must not sit in
            // the same row where a mistap costs 20 minutes of rebuilding.
            Text(
                text = "Delete cache",
                color = MwBronzeLight,
                fontSize = 12.sp,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .clickable { confirmDelete = true }
            )
        } else {
            LauncherActionButton(
                text = stringResource(R.string.generate_navmesh),
                onClick = { pendingRebuild = true },
                modifier = Modifier.fillMaxWidth(0.8f),
            )
            Text(
                text = "Builds pathfinding data for your whole load order in one pass. This can take " +
                    "a long time on a large mod list, and the game cannot be played while it runs.",
                color = MwBoneDim,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }

    val rebuild = pendingRebuild
    if (rebuild != null) {
        AlertDialog(
            onDismissRequest = { pendingRebuild = null },
            title = {
                Text(
                    when {
                        !hasCache -> stringResource(R.string.generate_navmesh)
                        rebuild -> stringResource(R.string.regenerate_navmesh)
                        else -> "Update navmesh"
                    }
                )
            },
            text = {
                Text(
                    when {
                        !hasCache ->
                            "This builds the navmesh for your whole load order in one pass. It can " +
                                "take a long time on a large mod list. The device should be left " +
                                "alone until it finishes."
                        rebuild ->
                            "This deletes the existing cache and rebuilds it from scratch, which " +
                                "takes as long as the first build did. Use it to reclaim space " +
                                "after changing your load order."
                        else ->
                            "This keeps the existing cache and builds only what has changed, so it " +
                                "is usually much faster. Tiles from mods you have removed stay in " +
                                "the file, so it will grow over time."
                    }
                )
            },
            confirmButton = {
                Button(onClick = {
                    pendingRebuild = null
                    startRun(rebuild)
                }) { Text(stringResource(R.string.btn_confirm)) }
            },
            dismissButton = {
                Button(onClick = { pendingRebuild = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete navmesh cache") },
            text = {
                Text(
                    "This frees ${"%.2f".format(sizeBytes / 1e9)} GB. Pathfinding data will be " +
                        "rebuilt as you explore, and regenerating it later takes as long as the " +
                        "first build did. Nothing else is affected, and your saves are untouched."
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirmDelete = false
                    deleteNavmeshDb()
                    // Re-read rather than assuming: if the delete failed (file in use, permissions)
                    // the card should keep saying the cache is there, not claim a success it did
                    // not achieve.
                    tiles = navmeshTileCount()
                    sizeBytes = navmeshDbSize()
                }) { Text(stringResource(R.string.btn_confirm)) }
            },
            dismissButton = {
                Button(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

private val SeverityError = Color(0xFFC75C5C)

/**
 * Mod Setup: where `openmw.cfg` is, which data folders are registered, how mods are installed, and
 * the [ModSetupCheck] results with a one-tap fix where one is safe.
 *
 * The check runs when this card is first composed (not only when it is expanded), so the card can
 * open itself when there is an error. That is the screen the home-screen notice sends people to.
 */
@Composable
private fun ColumnScope.ModSetupCard() {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<ModSetupCheck.Result?>(null) }
    var runKey by remember { mutableStateOf(0) }
    LaunchedEffect(runKey) {
        result = withContext(Dispatchers.IO) { runCatching { ModSetupCheck.run() }.getOrNull() }
    }
    val current = result

    LauncherCollapsibleCard(
        title = when {
            current == null || current.errorCount == 0 -> "Mod Setup"
            current.errorCount == 1 -> "Mod Setup (1 problem)"
            else -> "Mod Setup (${current.errorCount} problems)"
        },
        widthFraction = SETTINGS_SECTION_WIDTH_FRACTION,
        autoExpand = (current?.errorCount ?: 0) > 0,
    ) {
        Text(
            text = "Your mod list is stored in this file:",
            color = MwBoneDim,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
        )
        // Selectable so it can be copied into a file manager or a forum post.
        SelectionContainer {
            Text(
                text = Constants.USER_OPENMW_CFG,
                color = MwBone,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
            )
        }
        // Every sentence here was checked against the code that makes it true (Oct 1 2026); see
        // "Mod Setup card" in CLAUDE_LAUNCHER.md before rewording, and re-check if any of those
        // behaviours change: auto-registration (unregisteredContent), the Add Mods writer
        // (modPathSelection), and what the cfg writers keep.
        ModSetupHowTo(
            "Into Data Files:",
            "Copy the mod's contents into your Data Files folder, so its plugin (.esp, .esm, " +
                ".omwaddon or .omwscripts) sits directly inside it and its Meshes and Textures " +
                "folders merge with the ones already there. This is the simplest way, but a " +
                "merged mod is hard to remove later.",
        )
        ModSetupHowTo(
            "In its own folder:",
            "Put the mod in a folder of its own. On the home screen, tap the Data Files button, " +
                "then Add Mod Folder, and choose the folder that directly contains the plugin or " +
                "the Meshes and Textures folders. If the download has numbered option folders " +
                "(00 Core, 01 Option...), add each one you want, in order: later folders " +
                "override earlier ones. Its archives (.bsa) are registered for you. Remove it " +
                "again with Manage folders.",
        )
        ModSetupHowTo(
            "Editing openmw.cfg:",
            "Some mods ask you to edit the file above. Use full device paths in quotes, for " +
                "example data=\"/storage/emulated/0/Mods/MyMod\" (a memory card starts " +
                "/storage/XXXX-XXXX). Your lines are kept, though the launcher may reorder them " +
                "when it saves. Grass mods go on groundcover= lines, not content=. Reopen the " +
                "launcher afterwards.",
        )
        Text(
            text = "New plugins found in any registered folder are added to the end of the load " +
                "order the next time the launcher opens; drag them to reorder. Archives copied " +
                "in by hand are not registered automatically: the check below offers to do it.",
            color = MwBoneDim,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
        )

        if (current == null) {
            Text("Checking...", color = MwBoneDim, fontSize = 12.sp)
            return@LauncherCollapsibleCard
        }

        Text(
            text = "Data folders, in load order:",
            color = MwBronzeLight,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 2.dp)
        )
        if (current.dataFolders.isEmpty()) {
            Text("(none registered)", color = MwBoneDim, fontSize = 11.sp)
        }
        current.dataFolders.forEach { (path, exists) ->
            Text(
                text = path.removePrefix("/storage/emulated/0/") + if (exists) "" else "  (not found)",
                color = if (exists) MwBone else SeverityError,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
            )
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "Check",
            color = MwBronzeLight,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 4.dp)
        )
        if (current.findings.isEmpty()) {
            Text(
                text = "No problems found.",
                color = MwBone,
                fontSize = 12.sp,
            )
        }
        current.findings.forEach { finding ->
            ModSetupFindingRow(
                finding = finding,
                onFix = { fix ->
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { ModSetupCheck.apply(fix) }
                        MToast(if (ok) "Done: ${fix.label}" else "Could not apply the fix. Check again.")
                        runKey++
                    }
                },
            )
        }
        Text(
            text = "Check again",
            color = MwBronzeLight,
            fontSize = 12.sp,
            textDecoration = TextDecoration.Underline,
            modifier = Modifier
                .padding(top = 10.dp)
                .clickable { result = null; runKey++ }
                .padding(4.dp)
        )
    }
}

/** One labelled paragraph of the Mod Setup how-to. */
@Composable
private fun ModSetupHowTo(label: String, body: String) {
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = MwBronzeLight, fontWeight = FontWeight.Bold)) {
                append(label)
            }
            append(" ")
            append(body)
        },
        color = MwBoneDim,
        fontSize = 11.sp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
    )
}

@Composable
private fun ModSetupFindingRow(
    finding: ModSetupCheck.Finding,
    onFix: (ModSetupCheck.Fix) -> Unit,
) {
    val (dot, label) = when (finding.severity) {
        ModSetupCheck.Severity.ERROR -> SeverityError to "Problem"
        ModSetupCheck.Severity.WARNING -> MwBronzeLight to "Warning"
        ModSetupCheck.Severity.INFO -> MwBoneDim to "Note"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .padding(top = 5.dp)
                .size(8.dp)
                .background(dot, CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            // The severity is spelled out as well as coloured, so the colour is never the only cue.
            Text(
                text = "$label: ${finding.message}",
                color = MwBone,
                fontSize = 12.sp,
            )
            finding.fix?.let { fix ->
                Text(
                    text = fix.label,
                    color = MwBronzeLight,
                    fontSize = 12.sp,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .clickable { onFix(fix) }
                        .padding(vertical = 4.dp)
                )
            }
        }
    }
}

/**
 * Home-screen notice: the mod setup has problems that will stop the game starting. Not dismissible,
 * unlike its neighbours, because it is not information but a launch blocker; it disappears when the
 * problems are fixed. Tapping it opens Settings, where the Mod Setup card has opened itself.
 */
@Composable
private fun ModSetupNotice(errorCount: Int, onReview: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(MwFloatStone, RoundedCornerShape(10.dp))
            .border(1.dp, SeverityError, RoundedCornerShape(10.dp))
            .clickable { onReview() }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(SeverityError, CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (errorCount == 1) {
                "1 problem in your mod setup will stop the game from starting."
            } else {
                "$errorCount problems in your mod setup will stop the game from starting."
            },
            color = MwBone,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "Review",
            color = MwBronzeLight,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            textDecoration = TextDecoration.Underline,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}

/**
 * Ko-fi support link (Oct 1 2026, the developer's own wording). Opens in the default browser via
 * [openExternalLink]. Kept free of "Morrowind" (trademark rule) like all app text.
 */
@Composable
private fun ColumnScope.SupportCard() {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth(SETTINGS_SECTION_WIDTH_FRACTION)
            .align(Alignment.CenterHorizontally)
            .background(MwFloatStone, RoundedCornerShape(12.dp))
            .border(2.dp, MwBronze, RoundedCornerShape(12.dp))
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Support OpenMW-DS",
            color = MwBronzeLight,
            fontSize = 16.sp,
            fontFamily = LauncherSerif,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        Text(
            text = "OpenMW-DS will always be free, but if you've enjoyed it and want to shout me " +
                "a hot chocolate, it's much appreciated.",
            color = MwBone,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        LauncherActionButton(
            text = "Support on Ko-fi",
            onClick = { openExternalLink(context, KOFI_URL) },
            modifier = Modifier.fillMaxWidth(0.5f),
        )
    }
}

/**
 * Report a problem: copy the display details to the clipboard, or write a bug-report zip.
 *
 * All the gathering lives in [BugReport]; this card is only the two buttons and their results.
 * The zip is SAVED rather than shared because the app has no FileProvider, and adding one is a
 * manifest change for a feature that works fine without it: the card names the folder and the
 * player attaches the file from a file manager.
 */
@Composable
private fun ColumnScope.ReportProblemCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var working by remember { mutableStateOf(false) }
    // The file the last tap wrote, so the card can say exactly where it went.
    var lastReport by remember { mutableStateOf<String?>(null) }

    fun launcherDisplayId(): Int? = context.findActivity()?.let { activity ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display?.displayId
        } else {
            @Suppress("DEPRECATION")
            activity.windowManager?.defaultDisplay?.displayId
        }
    }

    LauncherCollapsibleCard(
        title = "Report a Problem",
        widthFraction = SETTINGS_SECTION_WIDTH_FRACTION,
    ) {
        Text(
            text = "Creates a file with your logs, your config files and details about your " +
                "device and its screens, to attach to a GitHub issue. It includes the paths of " +
                "your mod folders, but no saves or game files.",
            color = MwBoneDim,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LauncherActionButton(
                text = if (working) "Creating report..." else "Create bug report",
                onClick = {
                    if (working) return@LauncherActionButton
                    working = true
                    val displayId = launcherDisplayId()
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                BugReport.writeBugReport(
                                    context = context,
                                    launcherDisplayId = displayId,
                                    extraSections = mapOf(
                                        "Mod setup check" to ModSetupCheck.reportText(),
                                    ),
                                )
                            }
                        }
                        working = false
                        result.onSuccess {
                            lastReport = it.absolutePath
                            MToast("Report saved to ${it.absolutePath}", isLong = true)
                        }.onFailure {
                            MToast("Could not create the report: ${it.message}", isLong = true)
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            )
            LauncherActionButton(
                text = "Copy display info",
                onClick = {
                    val text = BugReport.displayReport(context, launcherDisplayId())
                    val clipboard =
                        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(ClipData.newPlainText("OpenMW-DS display info", text))
                        MToast("Display info copied. Paste it into your issue.")
                    } else {
                        MToast("Clipboard unavailable")
                    }
                },
                modifier = Modifier.weight(1f),
            )
            // Same folder as the bug reports. The clipboard alone left no way to KEEP the text,
            // e.g. to attach it from a file manager instead of pasting it.
            LauncherActionButton(
                text = "Save display info",
                onClick = {
                    val displayId = launcherDisplayId()
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { BugReport.saveDisplayReport(context, displayId) }
                        }
                        result.onSuccess {
                            lastReport = it.absolutePath
                            MToast("Display info saved to ${it.absolutePath}", isLong = true)
                        }.onFailure {
                            MToast("Could not save display info: ${it.message}", isLong = true)
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = lastReport?.let { "Saved: $it" }
                ?: "Reports and display info are saved to ${BugReport.reportsDir().absolutePath}. " +
                    "The newest five of each are kept.",
            color = MwBoneDim,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

/**
 * Device display-profile picker: which physical screen plays the GAME role.
 *
 * A dropdown rather than a switch because this names a DEVICE, not an on/off state — a third
 * profile can be added to [DisplayRoles] and appear here without the control changing shape or the
 * stored value needing a migration.
 */
/**
 * Render-resolution tier picker. Values are TARGET HEIGHTS in pixels, [RESOLUTION_TIER_NATIVE] (0)
 * meaning no downscale.
 *
 * Named tiers rather than a percentage on purpose: 1080p and 720p are quantities people already
 * have intuitions about, whereas 75% of a 1080p panel is 1440x810, an arbitrary in-between value
 * with no track record for "looks acceptable". The heights are the setting; the widths are derived
 * per display, so the same "720p" is 1280x720 on the Thor's 16:9 game panel and 826x720 on the
 * 1240x1080 panel the Retroid profile moves the game to.
 *
 * The list is FILTERED to tiers below the game display's own short side, so it adapts when the
 * game moves to a bigger screen (a dock, or a Device-profile change) instead of listing choices
 * that clamp straight back to Native. Native itself carries the measured size, which is how you
 * tell at a glance whether the dock really did come up at 4K.
 *
 * An unrecognised or currently-unlisted stored height shows as "<n>p" rather than silently reading
 * as Native, so a tier picked while docked is visible on the handheld instead of looking like a
 * spontaneous reset. Same reasoning as [DeviceProfileDropdown]'s unknown-id fallback.
 */
@Composable
private fun ResolutionTierDropdown(selected: Int, onSelected: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // Measured per composition, NOT remembered: the game display can change under this screen
    // (a Device-profile switch, or a dock plugged in), and the whole point of the filter below is
    // that it describes the screen actually in use right now.
    val nativeShortSide = runCatching { context.gameScreenRealSize() }
        .map { (w, h) -> minOf(w, h) }
        .getOrDefault(0)

    val allTiers = listOf(
        2160 to R.string.launcher_resolution_2160p,
        1440 to R.string.launcher_resolution_1440p,
        1080 to R.string.launcher_resolution_1080p,
        900 to R.string.launcher_resolution_900p,
        720 to R.string.launcher_resolution_720p,
    )
    // Only tiers that would actually DO something. A tier at or above the native short side is
    // clamped to Native by resolveTieredGameResolution (never upscale), so listing it would offer
    // a choice that silently does nothing — on the Thor's 1080p panel that is 2160p, 1440p and
    // 1080p, all three identical to Native. Docked to a 4K TV the same list grows to offer 1440p
    // and 1080p, which is the point of having them.
    //
    // A failed measurement (0) falls through to showing everything rather than hiding the control's
    // whole purpose; every entry is still clamped safely at apply time, so the worst case is an
    // option that turns out to be a no-op, not a broken resolution.
    val tiers = allTiers.filter { nativeShortSide <= 0 || it.first < nativeShortSide }

    val nativeLabel = if (nativeShortSide > 0) {
        val (w, h) = runCatching { context.gameScreenRealSize() }.getOrDefault(Pair(0, 0))
        stringResource(R.string.launcher_resolution_native_size, maxOf(w, h), minOf(w, h))
    } else {
        stringResource(R.string.launcher_resolution_native)
    }

    val options = buildList {
        add(RESOLUTION_TIER_NATIVE to nativeLabel)
        tiers.forEach { (height, res) -> add(height to stringResource(res)) }
    }
    // A stored tier that is not in the CURRENT list is still shown by name (e.g. "1440p" chosen
    // while docked, read back on the handheld), so it reads as a real stored choice rather than
    // looking like a spontaneous reset. It resolves to Native at apply time, which is correct.
    val label = options.firstOrNull { it.first == selected }?.second
        ?: if (selected == RESOLUTION_TIER_NATIVE) nativeLabel else "${selected}p"

    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Text(label)
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (height, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        expanded = false
                        if (height != selected) onSelected(height)
                    }
                )
            }
        }
    }
}

/**
 * The Custom display profile's two pickers plus "Identify screens". See [DisplayRoles.PROFILE_CUSTOM].
 *
 * Effective values are shown even before anything is chosen (main display for the game, first other
 * display for the companion), so selecting Custom alone changes nothing and the panel says so.
 * Choosing the game screen that the companion is on SWAPS them rather than leaving both on one
 * screen. Every change saves, updates [DisplayRoles]' cache for the very next Play, and re-pins the
 * render resolution, the same three steps the Device row takes.
 */
@Composable
private fun CustomScreensPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var screens by remember { mutableStateOf(DisplayRoles.screens(context)) }
    var game by remember {
        mutableStateOf(DisplayRoles.customGameDisplay(context)?.let { DisplayRoles.descriptorOf(it) })
    }
    var companion by remember {
        mutableStateOf(
            if (DisplayRoles.customChoiceDescriptors(context).second == DisplayRoles.CUSTOM_NONE) {
                DisplayRoles.CUSTOM_NONE
            } else {
                DisplayRoles.customCompanionDisplay(context)?.let { DisplayRoles.descriptorOf(it) }
                    ?: DisplayRoles.CUSTOM_NONE
            }
        )
    }
    var identifying by remember { mutableStateOf(false) }
    var identifyResult by remember { mutableStateOf(IdentifyScreenActivity.lastResultText()) }

    // Descriptors compare by name and size, not id, matching how DisplayRoles resolves them.
    fun sameScreen(a: String?, b: String?): Boolean =
        a != null && b != null && a.substringAfter('|') == b.substringAfter('|')
    fun labelFor(descriptor: String?): String = when {
        descriptor == null -> "(none found)"
        descriptor == DisplayRoles.CUSTOM_NONE -> "None (single screen)"
        else -> screens.firstOrNull { sameScreen(it.descriptor, descriptor) }?.label
            ?: "Not connected: ${descriptor.split('|').getOrNull(1) ?: descriptor}"
    }

    fun save(newGame: String, newCompanion: String) {
        game = newGame
        companion = newCompanion
        DisplayRoles.onCustomDisplaysChanged(newGame, newCompanion)
        scope.launch {
            GameFilesPreferences.saveCustomDisplays(context, newGame, newCompanion)
            context.applyGameScreenResolution()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, bottom = 8.dp)
    ) {
        Text(
            text = "Choose which screen shows the game and which shows the second-screen menus. " +
                "Use Identify screens to see which is which. If the second screen stays blank, " +
                "create a bug report from Report a Problem and attach it to your issue.",
            color = MwBoneDim,
            fontSize = 12.sp,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        if (screens.isEmpty()) {
            Text("No screens were reported by this device.", color = UpdateAccent, fontSize = 12.sp)
        }
        ScreenPickerRow(
            title = "Game screen",
            current = labelFor(game),
            options = screens.map { it.descriptor to it.label },
            onSelected = { picked ->
                val g = game
                // Picking the companion's screen for the game swaps the two.
                val newCompanion = if (sameScreen(picked, companion) && g != null) g else companion
                save(picked, newCompanion)
            },
        )
        ScreenPickerRow(
            title = "Second screen",
            current = labelFor(companion),
            options = screens.filterNot { sameScreen(it.descriptor, game) }.map { it.descriptor to it.label } +
                (DisplayRoles.CUSTOM_NONE to "None (single screen)"),
            onSelected = { picked -> game?.let { save(it, picked) } },
        )
        companion.takeIf { it != DisplayRoles.CUSTOM_NONE }?.let { c ->
            val target = screens.firstOrNull { sameScreen(it.descriptor, c) }
            if (target != null) {
                Text(
                    text = if (target.presentationFlag) {
                        "The second screen will be shown as an overlay window on ${target.name}."
                    } else {
                        "The second screen will run as its own app window on ${target.name}. You " +
                            "may need to tap the game screen once after it starts for the " +
                            "controller to work."
                    },
                    color = MwBoneDim,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                enabled = !identifying,
                onClick = {
                    identifying = true
                    IdentifyScreenActivity.identifyAll(context)
                    scope.launch {
                        delay(IdentifyScreenActivity.SHOW_MS + 500)
                        identifyResult = IdentifyScreenActivity.lastResultText()
                        screens = DisplayRoles.screens(context)
                        identifying = false
                    }
                },
            ) { Text(if (identifying) "Identifying..." else "Identify screens") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { screens = DisplayRoles.screens(context) }) { Text("Refresh") }
        }
        identifyResult?.let {
            Text(
                text = it,
                color = MwBone,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

@Composable
private fun ScreenPickerRow(
    title: String,
    current: String,
    options: List<Pair<String, String>>,
    onSelected: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = MwBone, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Box {
            OutlinedButton(onClick = { expanded = true }) {
                Text(current)
                Icon(imageVector = Icons.Default.KeyboardArrowDown, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (value, text) ->
                    DropdownMenuItem(
                        text = { Text(text) },
                        onClick = {
                            expanded = false
                            onSelected(value)
                        }
                    )
                }
            }
        }
    }
}

/** Single Screen touch-controls mode picker; same shape as [DeviceProfileDropdown]. */
@Composable
private fun TouchControlsDropdown(selected: String, onSelected: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val options = listOf(
        TouchControls.MODE_AUTO to stringResource(R.string.launcher_touch_controls_auto),
        TouchControls.MODE_ON to stringResource(R.string.launcher_touch_controls_on),
        TouchControls.MODE_OFF to stringResource(R.string.launcher_touch_controls_off),
    )
    val label = options.firstOrNull { it.first == selected }?.second ?: options.first().second

    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Text(label)
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        expanded = false
                        if (id != selected) onSelected(id)
                    }
                )
            }
        }
    }
}

@Composable
private fun DeviceProfileDropdown(selected: String, onSelected: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val options = listOf(
        DisplayRoles.PROFILE_THOR to stringResource(R.string.launcher_device_thor),
        DisplayRoles.PROFILE_RETROID to stringResource(R.string.launcher_device_retroid),
        DisplayRoles.PROFILE_SINGLE to stringResource(R.string.launcher_device_single),
        DisplayRoles.PROFILE_CUSTOM to stringResource(R.string.launcher_device_custom),
    )
    // An unrecognised stored id falls back to showing the id itself rather than silently reading
    // as the default, so a profile removed in a later build is visible instead of looking like a
    // spontaneous reset.
    val label = options.firstOrNull { it.first == selected }?.second ?: selected

    Box {
        OutlinedButton(onClick = { expanded = true }) {
            Text(label)
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (id, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        expanded = false
                        if (id != selected) onSelected(id)
                    }
                )
            }
        }
    }
}

/**
 * The Updates and Release Notes cards, side by side and collapsing as ONE unit.
 *
 * They share a single expanded state, hoisted here, because they are two halves of one subject:
 * collapsing the updater while its own notes stayed open (or the reverse) would read as a glitch,
 * and neither is much use without the other. Either heading toggles both.
 *
 * **Opens itself when an update is available.** The whole point of collapsing this section is that
 * there is usually nothing to do here — but the one time that stops being true, it should not be
 * behind a tap. Keyed on the offered VERSION rather than on a boolean, so it fires once when an
 * offer arrives and once more if a different release supersedes it; a deliberate collapse in
 * between therefore sticks, instead of springing open again on the next recomposition.
 *
 * Collapsing is not persisted, and does not need to be: leaving the settings screen destroys this
 * composable, so every visit re-evaluates "collapsed, unless there is an update".
 *
 * The updater is the narrower of the pair: it is a status line and one button, while the notes are
 * prose that wants the room.
 *
 * While expanded both are pinned to the SAME FIXED height so the pair reads as one block. A fixed
 * height rather than IntrinsicSize.Min: intrinsic measurement would have to reach through the
 * notes card's own scroll container, and a card whose height depended on how long this release's
 * notes happened to be would move the whole settings tree up and down between releases. Neither
 * card can clip as a result: each scrolls its own body. Collapsed, the height constraint is
 * dropped entirely and both shrink to their heading — which is the same height in each, so they
 * stay level.
 */
@Composable
private fun ColumnScope.UpdatesSection() {
    val offeredVersion = UpdateChecker.state.collectAsState().value.offeredUpdate()?.version
    var expanded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(offeredVersion) {
        if (offeredVersion != null) expanded = true
    }
    val toggle = { expanded = !expanded }

    Row(
        modifier = Modifier
            .fillMaxWidth(SETTINGS_SECTION_WIDTH_FRACTION)
            .align(Alignment.CenterHorizontally),
        horizontalArrangement = Arrangement.spacedBy(UPDATES_ROW_GAP),
    ) {
        val heightWhenOpen = if (expanded) Modifier.height(UPDATES_ROW_HEIGHT) else Modifier
        UpdatesCard(
            expanded = expanded,
            onToggle = toggle,
            modifier = Modifier
                .weight(UPDATES_CARD_WEIGHT)
                .then(heightWhenOpen)
        )
        UpdateNotesCard(
            expanded = expanded,
            onToggle = toggle,
            modifier = Modifier
                .weight(UPDATE_NOTES_CARD_WEIGHT)
                .then(heightWhenOpen)
        )
    }
}

/**
 * "Release Notes" card — the notes for the newest release GitHub has told us about, beside the
 * updater that told us about it.
 *
 * NO new content plumbing: the notes are the `body` of the very same `/releases/latest` response
 * [UpdateChecker.check] already fetches for the version comparison, and which was previously
 * parsed and thrown away. So this card costs no extra request, needs nothing written by hand per
 * release, and cannot fall out of step with the version the card next to it is offering.
 *
 * It reads [UpdateChecker.latestRelease] rather than [UpdateChecker.state], so it still has
 * content in the UP-TO-DATE case — where the notes are for the build the player is running, which
 * is the common and useful case. See that flow for why the two are kept separate.
 *
 * The body is shown as PLAIN TEXT. GitHub returns Markdown, and our notes are short prose and
 * bullet lines that read fine unrendered; a Markdown renderer would be a new dependency for one
 * card. The "View release notes" link is kept as the way to see it properly formatted, reusing
 * [openReleaseNotes] — the same helper, and the same real tag, the updater card already links with.
 */
@Composable
private fun UpdateNotesCard(
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val notes by UpdateChecker.latestRelease.collectAsState()

    Column(
        modifier = modifier
            .background(MwFloatStone, RoundedCornerShape(12.dp))
            .border(2.dp, MwBronze, RoundedCornerShape(12.dp))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // No badge on this side: the update dot belongs to the card that can act on it, and two
        // dots for one fact would read as two facts.
        CollapsibleCardHeader(
            title = stringResource(R.string.updates_notes_title),
            expanded = expanded,
            onToggle = onToggle,
        )
        if (!expanded) return@Column

        val release: ReleaseNotes? = notes

        // Which release these notes belong to, and how it relates to what is installed — without
        // it, notes for the version you are already running read as if they were describing an
        // update you had not taken.
        if (release != null) {
            Text(
                text = stringResource(
                    if (release.isNewer) {
                        R.string.updates_notes_newer
                    } else {
                        R.string.updates_notes_installed
                    },
                    release.title ?: release.tag
                ),
                color = MwBoneDim,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 6.dp)
            )
        }

        // The body area takes whatever the fixed card height leaves and scrolls inside it, so a
        // long changelog cannot make this card taller than the updater beside it.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            when {
                // Nothing fetched yet this session, or every check so far has failed. Says what to
                // do about it rather than sitting blank — the button that fixes it is right beside
                // this card.
                release == null -> Text(
                    text = stringResource(R.string.updates_notes_empty),
                    color = MwBoneDim,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                release.summary.isBlank() -> Text(
                    text = stringResource(R.string.updates_notes_none),
                    color = MwBoneDim,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                // SUMMARY, not the raw body: a release body here is the changelog followed by the
                // whole README, and only the changelog belongs in a card this size. See
                // UpdateChecker.condenseReleaseNotes.
                else -> Text(
                    text = release.summary,
                    color = MwBone,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                )
            }
        }

        // Pinned below the scroll area rather than inside it, so the way to the full, formatted
        // notes is always visible however far down the summary the reader is.
        Text(
            text = stringResource(R.string.updates_release_notes),
            color = MwBronzeLight,
            fontSize = 12.sp,
            textDecoration = TextDecoration.Underline,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(top = 6.dp)
                .clickable { openReleaseNotes(context, release?.tag) }
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun UpdatesCard(
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by UpdateChecker.state.collectAsState()
    // Held so the Cancel button can abort an in-flight download. UpdateChecker treats the
    // resulting CancellationException as a user action and restores the "Available" offer.
    var downloadJob by remember { mutableStateOf<Job?>(null) }

    // --- Install (Phase 2) -------------------------------------------------------------------
    // Deliberately NO "installing…" state anywhere below. Once the system installer is showing,
    // this app has no reliable completion event (it may be killed and replaced mid-install), and
    // backing out of the prompt notifies us of nothing — so any spinner we set could never be
    // cleared. Leaving the button plainly tappable is both simpler and impossible to get stuck.

    /** Hand the currently-downloaded APK to the installer, reporting anything that blocks it. */
    fun runInstall() {
        val ready = UpdateChecker.state.value as? UpdateState.Ready ?: return
        when (val result = ApkInstaller.install(context, ready.file)) {
            // The installer owns the screen from here; nothing more for us to do.
            is InstallResult.Launched -> Unit
            // cacheDir is OS-evictable, so the file can genuinely vanish between download and
            // tap. Reset to Idle so the card offers a fresh check rather than a dead button.
            is InstallResult.FileMissing -> {
                MToast(stringRes(R.string.updates_install_file_missing))
                UpdateChecker.dismiss()
            }
            is InstallResult.Failed ->
                MToast(context.getString(R.string.updates_install_failed, result.reason))
        }
    }

    // ACTION_MANAGE_UNKNOWN_APP_SOURCES reports no meaningful result code — the user can flip the
    // switch and press back, or just press back — so re-QUERY the permission instead of trusting
    // a RESULT_OK. Uses registerForActivityResult; the codebase's older PermissionAssistant still
    // uses the deprecated startActivityForResult/onActivityResult pair, but it's a standalone
    // helper with no shared plumbing to reuse here.
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (ApkInstaller.canInstall(context)) {
            // Granted while they were away — continue straight into the install they asked for.
            runInstall()
        } else {
            // Declined. One explanatory toast, then nothing: no re-prompt, no loop. The Install
            // button stays exactly where it was and can be tapped again.
            MToast(stringRes(R.string.updates_install_permission_needed))
        }
    }

    fun startInstall() {
        if (ApkInstaller.canInstall(context)) {
            runInstall()
            return
        }
        runCatching { permissionLauncher.launch(ApkInstaller.unknownSourcesSettingsIntent(context)) }
            .onFailure {
                // Some devices/ROMs lack the per-app unknown-sources screen entirely.
                MToast(context.getString(R.string.updates_install_failed, it.message ?: ""))
            }
    }

    Column(
        // Width comes from the caller now that this card shares a row with the notes card, so it
        // is no longer a ColumnScope extension and no longer centres itself.
        modifier = modifier
            .background(MwFloatStone, RoundedCornerShape(12.dp))
            .border(2.dp, MwBronze, RoundedCornerShape(12.dp))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CollapsibleCardHeader(
            title = stringResource(R.string.updates_title),
            expanded = expanded,
            onToggle = onToggle,
            // Derived from this card's own `state` collection rather than passed in, so the dot
            // and the status line below it can never disagree about whether there is an update.
            badgeDescription = stringResource(R.string.updates_badge_desc)
                .takeIf { state.offeredUpdate() != null },
        )
        if (!expanded) return@Column

        Text(
            text = stringResource(R.string.updates_current_version, BuildConfig.RELEASE_VERSION),
            color = MwBoneDim,
            fontSize = 12.sp,
            modifier = Modifier.padding(bottom = 6.dp)
        )

        // Everything below the heading scrolls, for the same reason the notes card's body does:
        // this card is pinned to a fixed height, and the Ready state (status + progress + button +
        // install hint) is considerably taller than the Idle one.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {

            // Status line — one per state, so the card always says what just happened.
            val status: String? = when (val s = state) {
                is UpdateState.Idle -> null
                is UpdateState.Checking -> stringResource(R.string.updates_checking)
                is UpdateState.UpToDate -> stringResource(R.string.updates_up_to_date)
                is UpdateState.Available -> stringResource(R.string.updates_available, s.info.version)
                is UpdateState.Downloading ->
                    if (s.isDeterminate) {
                        stringResource(
                            R.string.updates_downloading,
                            "${UpdateChecker.formatBytes(s.bytesRead)} / " +
                                UpdateChecker.formatBytes(s.totalBytes)
                        )
                    } else {
                        stringResource(R.string.updates_downloading_indeterminate)
                    }
                is UpdateState.Ready -> stringResource(R.string.updates_ready, s.info.version)
                is UpdateState.Failed -> stringResource(R.string.updates_failed, s.message)
            }
            if (status != null) {
                Text(
                    text = status,
                    color = if (state is UpdateState.Failed) Color(0xFFC75C5C) else MwBone,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            // Real progress, not a spinner — this is a ~71MB transfer, so an indeterminate bar would
            // leave the user with no idea whether it is 5 seconds or 5 minutes from done.
            (state as? UpdateState.Downloading)?.let { s ->
                if (s.isDeterminate) {
                    LinearProgressIndicator(
                        progress = { s.fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        color = MwBronzeLight,
                        trackColor = MwSlotBg
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        color = MwBronzeLight,
                        trackColor = MwSlotBg
                    )
                }
            }

            when (val s = state) {
                is UpdateState.Downloading -> {
                    SetupButton(
                        text = stringResource(R.string.updates_cancel),
                        onClick = {
                            downloadJob?.cancel()
                            downloadJob = null
                        }
                    )
                }

                is UpdateState.Available -> {
                    SetupButton(
                        text = if (s.info.sizeBytes > 0) {
                            stringResource(
                                R.string.updates_download,
                                UpdateChecker.formatBytes(s.info.sizeBytes)
                            )
                        } else {
                            stringResource(R.string.updates_download_no_size)
                        },
                        onClick = {
                            downloadJob = scope.launch { UpdateChecker.download(context) }
                        }
                    )
                }

                is UpdateState.Ready -> {
                    SetupButton(
                        text = stringResource(R.string.updates_install, s.info.version),
                        onClick = { startInstall() }
                    )
                    Text(
                        text = stringResource(R.string.updates_install_hint),
                        color = MwBoneDim,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                else -> {
                    SetupButton(
                        text = stringResource(R.string.updates_check),
                        onClick = { scope.launch { UpdateChecker.check() } }
                    )
                }
            }
        }

        // The "View release notes" link that stood here has MOVED to the notes card beside this
        // one, which now shows those notes inline and links to the same tag through the same
        // helper. Two identical links a few centimetres apart said nothing extra.
    }
}

private const val NEXUS_IMPACT_EFFECTS = "https://www.nexusmods.com/morrowind/mods/55508"
private const val NEXUS_BULLSEYE = "https://www.nexusmods.com/morrowind/mods/58511"
private const val NEXUS_ARROW_STICK = "https://www.nexusmods.com/morrowind/mods/58299"

/** The launcher's Gameplay section: three switches plus the recommended-mods note. */
@Composable
private fun GameplayOptionsSection(context: Context) {
    LaunchedEffect(Unit) { GameplayOptions.load(context) }
    Text(
        text = stringResource(R.string.launcher_gameplay_header),
        color = MwBronzeLight,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
    )
    SettingRow(
        title = stringResource(R.string.launcher_gameplay_stick_arrows),
        subtitle = stringResource(R.string.launcher_gameplay_stick_arrows_tip)
    ) {
        Switch(
            checked = GameplayOptions.stickArrows,
            onCheckedChange = { GameplayOptions.set(context, GameplayOptions.STICK_ARROWS, it) }
        )
    }
    SettingRow(
        title = stringResource(R.string.launcher_gameplay_guaranteed_hit),
        subtitle = stringResource(R.string.launcher_gameplay_guaranteed_hit_tip)
    ) {
        Switch(
            checked = GameplayOptions.guaranteedHit,
            onCheckedChange = { GameplayOptions.set(context, GameplayOptions.GUARANTEED_HIT, it) }
        )
    }
    SettingRow(
        title = stringResource(R.string.launcher_gameplay_guaranteed_melee),
        subtitle = stringResource(R.string.launcher_gameplay_guaranteed_melee_tip)
    ) {
        Switch(
            checked = GameplayOptions.guaranteedMeleeHit,
            onCheckedChange = { GameplayOptions.set(context, GameplayOptions.GUARANTEED_MELEE_HIT, it) }
        )
    }
    SettingRow(
        title = stringResource(R.string.launcher_gameplay_sneak_speed),
        subtitle = stringResource(R.string.launcher_gameplay_sneak_speed_tip)
    ) {
        Switch(
            checked = GameplayOptions.sneakSpeed,
            onCheckedChange = { GameplayOptions.set(context, GameplayOptions.SNEAK_SPEED, it) }
        )
    }
    // Bullseye preset buttons (Dec 10 2026), only when Bullseye is enabled in the load order.
    // Applied by gameplay_global.lua on the next game load, once; see GameplayOptions.
    val bullseyeOn = remember { GameplayOptions.bullseyeEnabled() }
    if (bullseyeOn) {
        val pending = GameplayOptions.bullseyePreset.substringBefore(":")
        SettingRow(
            title = stringResource(R.string.launcher_bullseye_preset),
            subtitle = stringResource(
                when (pending) {
                    "recommended" -> R.string.launcher_bullseye_preset_pending_recommended
                    "defaults" -> R.string.launcher_bullseye_preset_pending_defaults
                    else -> R.string.launcher_bullseye_preset_tip
                }
            )
        ) {
            Column(horizontalAlignment = Alignment.End) {
                OutlinedButton(onClick = { GameplayOptions.requestBullseyePreset(context, "recommended") }) {
                    Text(stringResource(R.string.launcher_bullseye_apply))
                }
                OutlinedButton(onClick = { GameplayOptions.requestBullseyePreset(context, "defaults") }) {
                    Text(stringResource(R.string.launcher_bullseye_restore))
                }
            }
        }
    }
    Text(
        text = stringResource(R.string.launcher_gameplay_recommend),
        color = Color.White.copy(alpha = 0.7f),
        fontSize = 12.sp,
        modifier = Modifier.padding(top = 4.dp)
    )
    Row(modifier = Modifier.padding(bottom = 4.dp)) {
        for ((label, url) in listOf(
            "Impact Effects" to NEXUS_IMPACT_EFFECTS,
            "Bullseye" to NEXUS_BULLSEYE,
            "Arrow Stick" to NEXUS_ARROW_STICK,
        )) {
            Text(
                text = label,
                color = MwBronzeLight,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier
                    .clickable { openExternalLink(context, url) }
                    .padding(horizontal = 6.dp, vertical = 6.dp)
            )
        }
    }
}
