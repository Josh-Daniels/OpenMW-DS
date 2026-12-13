package org.openmw.ui.view

import androidx.compose.material3.Button
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import org.openmw.ui.theme.MwBone
import org.openmw.ui.theme.MwBoneDim
import org.openmw.ui.theme.MwBronze
import org.openmw.ui.theme.MwBronzeDark
import org.openmw.ui.theme.MwBronzeLight
import org.openmw.ui.theme.MwFloatStone
import org.openmw.ui.theme.MwSlotBg
import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Point
import android.hardware.display.DisplayManager
import org.openmw.utils.DisplayRoles
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.VibrationEffect
import android.os.Vibrator
import android.system.Os
import android.view.Display
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.rememberImagePainter
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.util.Log
import org.openmw.Constants
import org.openmw.R
import org.openmw.ui.controls.UIStateManager
import org.openmw.ui.controls.UIStateManager.cpuUsageFlow
import org.openmw.ui.controls.UIStateManager.customColor
import org.openmw.ui.controls.UIStateManager.logMessagesFlow
import org.openmw.ui.controls.UIStateManager.memoryInfoFlow
import org.openmw.ui.controls.UIStateManager.userUI
import org.openmw.ui.overlay.MemoryInfo
import org.openmw.utils.GameFilesPreferences
import org.openmw.utils.GameFilesPreferences.getBackgroundAnimationFlow
import org.openmw.utils.GameFilesPreferences.readCodeGroup
import org.openmw.utils.stringRes
import java.io.BufferedReader
import java.io.File
import java.util.Locale
import java.io.InputStreamReader
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

data class LogEntry(
    val message: String,
    val textSize: Int,
    val textColor: Color
)

object LogRepository {
    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> get() = _logs

    fun addLog(message: String, textSize: Int = 12, textColor: Color = Color.White) {
        val logEntry = LogEntry(message, textSize, textColor)
        _logs.value += logEntry
    }
}

fun addCustomLog(message: String, textSize: Int = 12, textColor: Color = Color.White) {
    LogRepository.addLog(message, textSize, textColor)
}

@Composable
fun LogsBox(logs: StateFlow<List<LogEntry>>, fontSize: Float, boxWidth: Float, boxHeight: Float) {
    val logList by logs.collectAsState()
    val lazyListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    // Auto scroll to bottom when content changes
    LaunchedEffect(logList.size) {
        if (logList.isNotEmpty()) {
            coroutineScope.launch {
                lazyListState.animateScrollToItem(logList.size - 1)
            }
        }
    }

    Box(
        modifier = Modifier
            .width(boxWidth.dp)
            .height(boxHeight.dp)
            .background(Color.Transparent)
            .padding(8.dp)
    ) {
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Bottom
        ) {
            items(logList) { log ->
                Text(
                    text = log.message,
                    color = log.textColor,
                    fontSize = fontSize.sp,
                    style = TextStyle(fontWeight = FontWeight.Normal)
                )
            }
        }
    }
}

// Function to start logging updates
@DelicateCoroutinesApi
fun startLoggingUpdates() {
    GlobalScope.launch {
        while (UIStateManager.isLoggingEnabled || UIStateManager.showLogCat) {
            val logMessages = getMessages().joinToString("\n")
            logMessagesFlow.value = logMessages
            delay(2000)
        }
        logMessagesFlow.value = ""
    }
}

@DelicateCoroutinesApi
private var resourceUpdateJob: kotlinx.coroutines.Job? = null

@DelicateCoroutinesApi
fun startResourceInfoUpdates(context: Context) {
    if (resourceUpdateJob?.isActive == true) return

    resourceUpdateJob = GlobalScope.launch(Dispatchers.IO) {
        while (UIStateManager.isMemoryInfoEnabled || UIStateManager.isPerformanceHudEnabled) {
            // Existing memory & CPU
            val memoryInfo = getMemoryInfo(context)
            val cpuUsage = getCpuProcessUsage()

            // GPU readings (Qualcomm/Adreno specific – may be null/empty on non-KGSL devices)
            var gpuModel = "Unknown"
            var gpuTemp = "--°C"
            var gpuUtilization = "--%"
            var gpuClock = "--MHz"
            var cpuTemp = "--°C"

            try {
                // CPU Temperature
                val cpuPath = "/sys/class/thermal/${UIStateManager.userSetTemp}/temp"
                var cpuTempRaw = readProcessOutput("cat", cpuPath).trim().toDoubleOrNull() ?: 0.0
                
                cpuTemp = if (cpuTempRaw > 0) {
                    val temp = if (cpuTempRaw > 1000) cpuTempRaw / 1000 else cpuTempRaw
                    "${temp.toInt()}°C"
                } else "--°C"

                // GPU Node paths
                val gpuNode = "/sys/class/kgsl/${UIStateManager.userSetGPU}"

                // GPU Model
                gpuModel = readProcessOutput("cat", "$gpuNode/gpu_model")
                    .trim()
                    .takeIf { it.isNotEmpty() } ?: "Unknown"

                // Temperature
                val gpuTempPath = if (UIStateManager.userSetGPUTemp.startsWith("thermal_zone")) {
                    "/sys/class/thermal/${UIStateManager.userSetGPUTemp}/temp"
                } else {
                    "$gpuNode/temp"
                }
                
                val tempStr = readProcessOutput("cat", gpuTempPath)
                val tempValue = tempStr.trim().toDoubleOrNull()?.div(1000) ?: 0.0
                gpuTemp = if (tempValue > 0) {
                    "${tempValue.toInt()}°C"
                } else {
                    // One last attempt at direct kgsl temp if thermal zone failed
                    val kgslTemp = readProcessOutput("cat", "$gpuNode/temp").trim().toDoubleOrNull()?.div(1000) ?: 0.0
                    if (kgslTemp > 0) "${kgslTemp.toInt()}°C" else "--°C"
                }

                // Utilization
                val busyStr = readProcessOutput("cat", "$gpuNode/gpu_busy_percentage").trim()
                gpuUtilization = if (busyStr.isNotEmpty() && busyStr != "0") {
                    val clean = busyStr.removeSuffix("%").trim()
                    if (clean.isNotEmpty()) "$clean%" else "0%"
                } else {
                    val gpuStats = readProcessOutput("cat", "$gpuNode/gpubusy")
                    val statsParts = gpuStats.trim().split("\\s+".toRegex())
                    if (statsParts.size >= 2) {
                        val busy = statsParts[0].toDoubleOrNull() ?: 0.0
                        val total = statsParts[1].toDoubleOrNull() ?: 1.0
                        val utilization = if (total > 0) (busy / total) * 100 else 0.0
                        "${utilization.toInt()}%"
                    } else "0%"
                }

                // Clock
                val clockStr = readProcessOutput("cat", "$gpuNode/clock_mhz")
                gpuClock = if (clockStr.isNotBlank()) {
                    "${clockStr.trim()} MHz"
                } else "--MHz"

            } catch (_: Exception) {}

            // Update Histories
            UIStateManager.totalMemoryMB = memoryInfo.totalBytes / (1024 * 1024)
            updateHistory(UIStateManager.cpuHistory, cpuUsage)
            updateHistory(UIStateManager.gpuHistory, gpuUtilization.removeSuffix("%").trim().toIntOrNull() ?: 0)
            updateHistory(UIStateManager.memoryHistory, (memoryInfo.totalBytes - memoryInfo.availableBytes) / (1024 * 1024))
            updateHistory(UIStateManager.cpuTempHistory, cpuTemp.removeSuffix("°C").trim().toIntOrNull() ?: 0)
            updateHistory(UIStateManager.gpuTempHistory, gpuTemp.removeSuffix("°C").trim().toIntOrNull() ?: 0)

            // Build the display string
            memoryInfoFlow.value = getDetailedSystemInfo(context, memoryInfo, cpuUsage, gpuModel, gpuUtilization, gpuTemp, gpuClock)
            cpuUsageFlow.value = cpuUsage

            delay(1000)
        }

        // Cleanup
        memoryInfoFlow.value = ""
        cpuUsageFlow.value = 0
    }
}

fun vibrate(context: Context, amplitude: Int = VibrationEffect.DEFAULT_AMPLITUDE, duration: Long = 100L) {
    val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    if (vibrator.hasVibrator()) {
        vibrator.vibrate(VibrationEffect.createOneShot(duration, amplitude))
    }
}

fun vibrateHelper(context: Context, amplitude: Int, duration: Long) {
    vibrate(context, amplitude, duration)
}

fun getDirectorySize(directory: File): Long {
    var totalSize: Long = 0
    if (directory.isDirectory) {
        val files = directory.listFiles()
        if (files != null) {
            for (file in files) {
                totalSize += try {
                    if (file.isDirectory) getDirectorySize(file) else file.length()
                } catch (_: SecurityException) {
                    // If we encounter a security exception, we ignore the size of that particular file/directory
                    0
                }
            }
        }
    }
    return totalSize
}

fun getCpuProcessUsage(): Int {
    try {
        val pid = Process.myPid().toString()
        val cores = Runtime.getRuntime().availableProcessors()
        val process = Runtime.getRuntime().exec("top -n 1 -o PID,%CPU")
        val bufferedReader = BufferedReader(InputStreamReader(process.inputStream))
        var line = bufferedReader.readLine()
        while (line != null) {
            if (line.contains(pid)) {
                val rawCpu = line.split(" ").last().toInt()
                return rawCpu / cores
            }
            line = bufferedReader.readLine()
        }
    } catch (_: Exception) {
        return 0
    }
    return 0
}

fun getAvailableStorageSpace(): String {
    val storageDirectory = Environment.getExternalStorageDirectory()
    val stat = StatFs(storageDirectory.toString())
    val availableBytes = stat.availableBytes
    return humanReadableByteCountBin(availableBytes)
}

fun <T> updateHistory(flow: MutableStateFlow<List<T>>, newValue: T) {
    val current = flow.value.toMutableList()
    current.add(newValue)
    if (current.size > 30) current.removeAt(0)
    flow.value = current
}

fun scanSystemNodes(parentPath: String, valueFile: String): List<Triple<String, String, String>> {
    val results = mutableListOf<Triple<String, String, String>>()
    val root = File(parentPath)
    if (!root.exists() || !root.isDirectory) return results

    root.listFiles()?.sortedBy { it.name }?.forEach { folder ->
        if (folder.isDirectory) {
            val target = File(folder, valueFile)
            if (target.exists() && target.canRead()) {
                try {
                    val value = target.readText().trim()
                    val labelFile = if (parentPath.contains("thermal")) "type" else if (parentPath.contains("kgsl")) "gpu_model" else null
                    val label = labelFile?.let { File(folder, it).takeIf { f -> f.exists() && f.canRead() }?.readText()?.trim() } ?: ""
                    
                    results.add(Triple(folder.name, value, label))
                } catch (_: Exception) {
                    // Permission denied or other error
                }
            }
        }
    }
    return results
}

fun getDetailedSystemInfo(
    context: Context,
    mem: MemoryInfo,
    cpu: Int,
    gpuModel: String,
    gpuUsage: String,
    gpuTemp: String,
    gpuClock: String
): String {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val runtime = Runtime.getRuntime()
    val pid = Process.myPid()
    val pMemInfo = am.getProcessMemoryInfo(intArrayOf(pid))[0]

    return """
        --- SYSTEM RESOURCES ---
        CPU Usage: $cpu%
        GPU: $gpuModel ($gpuClock)
        GPU Load: $gpuUsage | Temp: $gpuTemp
        
        --- DEVICE MEMORY (ActivityManager) ---
        Total: ${mem.totalMemory}
        Available: ${mem.availableMemory}
        Used: ${mem.usedMemory}
        Low Memory State: ${am.isLowRamDevice} (Threshold: ${humanReadableByteCountBin(ActivityManager.MemoryInfo().apply { am.getMemoryInfo(this) }.threshold)})
        
        --- PROCESS MEMORY (PSS) ---
        Total PSS: ${pMemInfo.totalPss / 1024} MB
        Dalvik PSS: ${pMemInfo.dalvikPss / 1024} MB
        Native PSS: ${pMemInfo.nativePss / 1024} MB
        Other PSS: ${pMemInfo.otherPss / 1024} MB
        Private Dirty: ${pMemInfo.totalPrivateDirty / 1024} MB
        
        --- JVM RUNTIME ---
        Max Heap: ${humanReadableByteCountBin(runtime.maxMemory())}
        Total Allocated: ${humanReadableByteCountBin(runtime.totalMemory())}
        Free in Heap: ${humanReadableByteCountBin(runtime.freeMemory())}
        
        --- DEVICE INFO ---
        Device: ${Build.MANUFACTURER} ${Build.MODEL}
        OS: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})
        ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}
    """.trimIndent()
}

fun getMemoryInfo(context: Context): MemoryInfo {
    val memoryInfo = ActivityManager.MemoryInfo()
    val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    activityManager.getMemoryInfo(memoryInfo)
    val totalMemory = humanReadableByteCountBin(memoryInfo.totalMem)
    val availableMemory = humanReadableByteCountBin(memoryInfo.availMem)
    val usedMemory = humanReadableByteCountBin(memoryInfo.totalMem - memoryInfo.availMem)

    return MemoryInfo(totalMemory, availableMemory, usedMemory, memoryInfo.totalMem, memoryInfo.availMem)
}

@SuppressLint("DefaultLocale")
fun humanReadableByteCountBin(bytes: Long): String {
    val unit = 1024
    if (bytes < unit) return "$bytes B"
    val exp = (ln(bytes.toDouble()) / ln(unit.toDouble())).toInt()
    val pre = "KMGTPE"[exp - 1] + "i"
    return String.format("%.1f %sB", bytes / unit.toDouble().pow(exp.toDouble()), pre)
}

fun getBatteryStatus(context: Context): String {
    val batteryStatus = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val isCharging = batteryStatus?.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) != 0
    val batteryPct = (level / scale.toFloat()) * 100
    return "${stringRes(R.string.battery)}: ${batteryPct.toInt()}%${if (isCharging) " (${stringRes(R.string.charging)})" else ""}"
}

fun getFolderSize(folder: File): Long {
    if (!folder.exists() || !folder.isDirectory) return 0L
    var totalSize: Long = 0
    folder.listFiles()?.forEach { file ->
        if (file.isFile) {
            totalSize += file.length()
        } else if (file.isDirectory) {
            totalSize += getFolderSize(file)
        }
    }
    return totalSize
}

fun getMessages(): List<String> {
    return try {
        val log = ProcessBuilder("logcat", "-d", "-T", "100", "--pid=${Process.myPid()}", "*:${UIStateManager.logcatLevel}")
            .redirectErrorStream(true)
            .start()

        log.inputStream.bufferedReader().use { it.readLines() }
    } catch (_: Exception) {
        emptyList()
    }
}

fun enableLogcat() {
    val logcatFile = File(Constants.USER_CONFIG + "/openmw_logcat.txt")
    if (logcatFile.exists()) {
        logcatFile.delete()
    }

    val processBuilder = ProcessBuilder()
    val commandToExecute = arrayOf("/system/bin/sh", "-c", "logcat *:${UIStateManager.logcatLevel} -d -f ${Constants.USER_CONFIG}/openmw_logcat.txt")
    processBuilder.command(*commandToExecute)
    processBuilder.redirectErrorStream(true)
    processBuilder.start()
}

/**
 * Writes the game's render resolution into `settings.cfg`.
 *
 * AUTHORITATIVE: every existing `resolution x`/`resolution y` line is overwritten, not
 * just the shipped `= 0` sentinel. The old sentinel-only behaviour meant the very first
 * launch permanently decided the value — so a first launch that landed on the companion
 * (bottom) display baked that display's size in, and nothing could ever re-detect it.
 * Overwriting unconditionally makes each launch self-correcting, which also repairs
 * devices already stuck on a wrong value. Callers gate this on the user's
 * `AVOID_RESOLUTION_INSERTION` preference; pass the TOP screen's size (see
 * [gameScreenRealSize]), never the calling window's.
 */
fun updateResolutionInConfig(width: Int, height: Int) {
    if (width <= 0 || height <= 0) return

    // Ensure the larger value is assigned to width
    val (adjustedWidth, adjustedHeight) = if (width > height) width to height else height to width

    val file = File(Constants.SETTINGS_FILE)
    if (!file.exists()) return

    val original = file.readLines()
    var sawX = false
    var sawY = false
    val lines = original.map { line ->
        val key = line.trimStart()
        when {
            // Update lines based on the adjusted width and height
            key.startsWith("# Width recommended for your device") -> "# Width recommended for your device = $adjustedWidth"
            key.startsWith("# Height recommended for your device") -> "# Height recommended for your device = $adjustedHeight"
            key.startsWith("resolution y =") -> { sawY = true; "resolution y = $adjustedHeight" }
            key.startsWith("resolution x =") -> { sawX = true; "resolution x = $adjustedWidth" }
            else -> line
        }
    }.toMutableList()

    // The engine rewrites settings.cfg on shutdown and can drop a key entirely; re-add
    // any missing one so the write stays authoritative.
    if (!sawX || !sawY) {
        var videoIndex = lines.indexOfFirst { it.trim().equals("[Video]", ignoreCase = true) }
        if (videoIndex < 0) {
            lines.add("[Video]")
            videoIndex = lines.lastIndex
        }
        if (!sawY) lines.add(videoIndex + 1, "resolution y = $adjustedHeight")
        if (!sawX) lines.add(videoIndex + 1, "resolution x = $adjustedWidth")
    }

    if (lines != original) {
        file.writeText(lines.joinToString("\n"))
    }
}

/**
 * Seed a larger default size for the native console window into the user's `settings.cfg`.
 *
 * The engine's own default (`0.255 / 0.215 / 0.49 / 0.3125`) is a small floating box in the middle
 * of the screen: 470x169 px at the shipped `[GUI] scaling factor = 2.0`, which shows very little
 * command history. On this device the console is reached from the bottom screen (DS Settings ->
 * Developer Tools, or the on-screen keyboard's ` key) and typed into from there, so it can afford to
 * be much wider without getting in the way of anything.
 *
 * INSERT-IF-ABSENT, and that is the whole safety argument — there is no guard key and none is
 * needed. Absent means the player is on the engine default and has never touched the window
 * (`Settings::Manager::saveUser` omits anything still equal to the default layer); present means
 * either they resized it, in which case `WindowManager::onWindowChangeCoord` wrote their fractions
 * and we must not clobber them, or that a previous run already seeded it. Either way the correct
 * action is to leave it alone, so this is idempotent by construction and hands the keys over to the
 * engine's own writeback from the first run onwards.
 *
 * All four keys are treated as one unit: a partial set is left untouched rather than half-filled,
 * since that can only mean the engine wrote what differed from its defaults.
 *
 * This is the ONLY `[Windows]` value seeded at runtime. The rest live in `settings.fallback.cfg`,
 * which `ManageAssets` copies with `copyIfNotExists` and therefore reaches fresh installs only;
 * the console keys are also shipped there, but they were added long after this app's installs
 * existed, so without this the devices already in the field would never see them.
 */
fun seedConsoleWindowSize() {
    val file = File(Constants.SETTINGS_FILE)
    if (!file.exists()) return

    val keys = listOf(
        "console x" to "0.02",
        "console y" to "0.02",
        "console w" to "0.96",
        "console h" to "0.55"
    )

    val lines = file.readLines().toMutableList()
    // "console x" must not match "console maximized x" (a separate rect the engine keeps for the
    // maximized state), so compare against the text before the "=" rather than using startsWith.
    val present = lines.mapNotNull { line ->
        line.substringBefore('=', "").trim().lowercase().takeIf { it.isNotEmpty() }
    }.toSet()
    if (keys.any { it.first in present }) return

    var windowsIndex = lines.indexOfFirst { it.trim().equals("[Windows]", ignoreCase = true) }
    if (windowsIndex < 0) {
        lines.add("[Windows]")
        windowsIndex = lines.lastIndex
    }
    keys.asReversed().forEach { (key, value) ->
        lines.add(windowsIndex + 1, "$key = $value")
    }
    file.writeText(lines.joinToString("\n"))
    Log.d("UITools", "Seeded default console window size into ${Constants.SETTINGS_FILE}")
}

/**
 * Version of the tuned performance defaults this build wants applied.
 *
 * **BUMP THIS whenever the values in [applyTunedPerformanceSettings] change.** It is compared
 * against the copy stored in the DataStore, so a bump re-applies the new values exactly once to
 * every install that has already been through an older version. A plain boolean guard could only
 * ever fire once in the app's lifetime and could never push a later tuning pass — same reasoning as
 * the per-version `UPDATE_BANNER_DISMISSED_KEY` and the identity marker's `migrationSchemaVersion`.
 *
 * v1 (Sep 1 2026): `small feature culling pixel size = 8.0`, `preload num threads = 3`.
 * v2 (Sep 9 2026): `[Navigator] min update interval ms = 1000`, `write to navmeshdb = true`,
 *     `[Water] reflection detail = 1`.
 * v3 (RG DS port): cap rendering at 30 fps, use two preload workers, and disable water reflection
 *     scene draws and detailed rain ripples for the RK3568/Mali-G52 handheld.
 */
const val TUNED_PERF_SETTINGS_VERSION = 3

/**
 * Force this build's measured performance defaults into the user's `settings.cfg`.
 *
 * WHY THIS EXISTS: `settings.fallback.cfg` is deployed by `copyIfNotExists` in
 * `UserManageAssets.onFirstLaunch`, so editing it reaches FRESH INSTALLS ONLY. Both values below
 * were measured on device long after this app had installs in the field, and neither would ever
 * reach them without a runtime write.
 *
 * ONE-SHOT PER VERSION, not authoritative-every-launch, and the difference matters: the simplified
 * launcher hosts the ENTIRE `settings.cfg` editor (`IniSettings`, with a search field), so both of
 * these keys are directly editable by the player. Overwriting on every launch — as
 * [updateResolutionInConfig] deliberately does for the resolution — would silently revert their
 * edit with no way to tell why, which is the same writeback-loop trap that made a wrong resolution
 * unfixable without an uninstall. So the caller gates this on [TUNED_PERF_SETTINGS_VERSION] and the
 * player owns these keys from then on.
 *
 * **The full list of keys this app OWNS (authoritative every launch, player edits reverted) is
 * exactly three:** `[Video] resolution x`, `[Video] resolution y` and `[GUI] scaling factor` — the
 * first two from the Resolution tier and the display profile, the third derived from them by
 * [applyGuiScalingForTier] because the vanilla menus stop fitting otherwise. All three are locked
 * and annotated in `IniSettings` so the editor does not present them as live controls. Everything
 * else in `settings.cfg`, including every value below, belongs to the player. Adding a fourth is a
 * decision, not a detail.
 *
 * The guard lives in the DataStore (EXTERNAL storage, beside `settings.cfg`) rather than in
 * SharedPreferences, so the guard and the thing it guards share a lifetime: SharedPreferences is
 * wiped by a reinstall while `/OpenMW-DS/` survives, which would re-fire this and stomp a
 * deliberate choice.
 *
 * THE VALUES, both measured in Narsis (the worst exterior cell of 3,851) against the developer's
 * TR + HD-texture load order — see `CLAUDE_HISTORY.md`, Aug 31 and Sep 1 2026:
 * - `small feature culling pixel size = 8.0` (engine default 2.0): **+62% fps**, frames slower than
 *   30fps 60.2% -> 0.81%. 8 is the knee of the curve; 16 visibly pops and 32 leaves distant NPCs'
 *   clothing floating without its wearer, because an actor is many drawables and this culls each.
 * - `preload num threads = 3` (engine default 1): time lost to frames over 33ms while walking fell
 *   **46.7 -> 26.5 ms per second**, worst frame 258 -> 225 ms, at a cost of ~3% average fps. No
 *   visual effect at all.
 *
 * - `[Navigator] min update interval ms = 1000` (engine default 250): the throttle on how often ONE
 *   tile may be rebuilt for a dynamic change. `World::updateNavigator` (worldimp.cpp) runs every
 *   frame and dirties the tiles under every animated-collision object that moved plus every door
 *   mid-swing; in Narsis that posted ~110 jobs/s, 75% of which missed the in-memory tile cache. And
 *   a ChangeType::update job NEVER consults the navmesh DB - asyncnavmeshupdater.cpp only takes the
 *   MemoryCacheMiss branch when the type is not `update` - so each miss is a full Recast build. At
 *   250 ms a tile could be rebuilt 4x a second. MEASURED on device with simpleperf, same Narsis
 *   spot, 8 s each: the Recast thread fell from 28.6% of app CPU (19.0 Gcyc) to 11.4% (6.5 Gcyc),
 *   **-66%**, total app CPU -14%, and the OSG draw thread went from losing the 3.19 GHz prime core
 *   to holding it in 3 of 3 samples. Raising it further trades AI freshness: pathfinding notices
 *   moved geometry up to this long after the fact.
 * - `[Navigator] write to navmeshdb = true` (engine default true; this app shipped FALSE, inherited
 *   from Alpha3 at the fork point). Reads were already on, so the DB was read and never filled:
 *   measured 520 hits in 772 lookups (67%) during load, and every one of the 252 misses was
 *   recomputed from scratch again on the next run. Only add/remove jobs read or write the DB, so
 *   this changes LOADING and cell entry, never the steady-state cost above. Watch the 2 GB
 *   `max navmeshdb file size` ceiling: orphans are never evicted, and this load order already sits
 *   at ~1.48 GB. The engine degrades safely, switching its own write flag off at the cap.
 * - `[Water] reflection detail = 1` (engine default 2). The water reflection RTT camera re-renders
 *   the scene into a texture, and its cull mask is CUMULATIVE by tier (`water.cpp` calcNodeMask):
 *   0 sky, 1 +terrain, 2 +statics, 3 +effects/particles/objects, 4 +actors, 5 +groundcover. At the
 *   default 2 every STATIC is drawn twice per frame - in Bal Foyen that is exactly the alpha-blended
 *   set (windows, streetlights, flora) that the Aug 31 work identified as the draw-call problem.
 *   MEASURED standing still, one spot, one facing, Bal Foyen: **35 fps at 2, 49 at 1 (+40%), 53 at
 *   0 (+51%)** - so tier 1 keeps 78% of the win while still reflecting terrain and sky, which is
 *   what a player actually notices on open water. Tier 0 is sky-only and looks wrong.
 *   **The saving does NOT show up as reduced CPU** and looking for that will mislead: the OSG draw
 *   thread is SATURATED (~100% of one core, and only ever one, since a GL context is bound to a
 *   single thread), so it burns the same cycles either way - 23.38 Gcyc at tier 2 vs 23.42 at tier
 *   0 over 8 s. The win is THROUGHPUT: per-frame draw cost fell ~34%. Interiors are unaffected
 *   (`std::clamp(detail, mInterior ? 2 : 0, 5)`). Water had never been profiled in this project;
 *   Narsis showed none of this because it is inland, which is why the two test areas disagreed.
 *
 * RG DS startup profile (v3) is deliberately more conservative than the Thor measurements above:
 * - `[Video] framerate limit = 30` bounds GPU/CPU work and heat on the RK3568 while targeting the
 *   handheld's 60 Hz panels with even frame pacing.
 * - `[Cells] preload num threads = 2` avoids three simultaneous preload workers competing with
 *   rendering and gameplay threads on a four-core Cortex-A55 SoC.
 * - `[Water] reflection detail = 0` removes reflected terrain/static geometry passes; sky remains
 *   reflected. `[Water] rain ripple detail = 0` uses the cheapest ripple mode.
 * These RG DS values are conservative defaults, not a measured performance guarantee; all remain
 * editable in settings.cfg.
 *
 * Deliberately NOT included: `[Cells] prediction time = 3` measured as noise (26.5 -> 25.4 ms/s,
 * inside route variance) and did not fix what it was aimed at, so shipping it would put an
 * unjustified value in front of every user; `[Terrain] lod factor = 0.5` is a real +9.3% but raises
 * walking spikes 28%, and was rejected on smoothness grounds.
 */
fun applyTunedPerformanceSettings() {
    val file = File(Constants.SETTINGS_FILE)
    if (!file.exists()) return

    val original = file.readLines()
    val lines = original.toMutableList()
    setSettingInSection(lines, "[Video]", "framerate limit", "30")
    setSettingInSection(lines, "[Camera]", "small feature culling pixel size", "8.0")
    setSettingInSection(lines, "[Cells]", "preload num threads", "2")
    setSettingInSection(lines, "[Navigator]", "min update interval ms", "1000")
    setSettingInSection(lines, "[Navigator]", "write to navmeshdb", "true")
    setSettingInSection(lines, "[Water]", "reflection detail", "0")
    setSettingInSection(lines, "[Water]", "rain ripple detail", "0")

    if (lines != original) {
        file.writeText(lines.joinToString("\n"))
        Log.d("UITools", "Applied tuned performance defaults v$TUNED_PERF_SETTINGS_VERSION")
    }
}

/**
 * Set `key = value` inside [section] of a settings.cfg line list, replacing the existing entry in
 * that section or inserting one directly under the header (adding the section itself if absent).
 *
 * SECTION-SCOPED ON PURPOSE. A bare key match across the whole file is ambiguous — the engine reuses
 * names across sections — and the comparison is against the text BEFORE the `=` rather than a
 * `startsWith`, so `console x` cannot match `console maximized x` (the trap [seedConsoleWindowSize]
 * documents). Comment lines are skipped, so a commented-out example never gets rewritten.
 *
 * NOTE the engine's parser does NOT strip trailing comments — `parser.cpp` says so itself — so the
 * value written here must never carry an inline `#`, or it becomes part of the value.
 */
private fun setSettingInSection(
    lines: MutableList<String>,
    section: String,
    key: String,
    value: String
) {
    val sectionStart = lines.indexOfFirst { it.trim().equals(section, ignoreCase = true) }
    if (sectionStart < 0) {
        if (lines.isNotEmpty() && lines.last().isNotBlank()) lines.add("")
        lines.add(section)
        lines.add("$key = $value")
        return
    }

    var i = sectionStart + 1
    while (i < lines.size) {
        val trimmed = lines[i].trim()
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) break // reached the next section
        if (!trimmed.startsWith("#") &&
            trimmed.substringBefore('=', "").trim().equals(key, ignoreCase = true)
        ) {
            lines[i] = "$key = $value"
            return
        }
        i++
    }
    lines.add(sectionStart + 1, "$key = $value")
}

/**
 * Real pixel size of the display the GAME will render on, independent of whichever physical
 * display the calling Activity happens to be running on.
 *
 * Deliberately SEPARATE from [currentDeviceRealSize], which reports the caller's own
 * window and is what the touch-coordinate mapping in the Dynamic* controls wants. Resolution
 * detection must be pinned to the game's display — otherwise a first launch placed on the
 * companion display detects that panel's size and `SDLSurface.setFixedSize` then forces the
 * render target to it.
 *
 * The display is resolved through [DisplayRoles], the same resolver that decides where
 * `EngineActivity` is launched, so it follows the device display profile automatically. **Nothing
 * here is hardcoded per device**: whichever display currently holds the game role is measured, and
 * its real size is what gets written to `settings.cfg`. On the default (AYN Thor) profile this
 * resolves to [Display.DEFAULT_DISPLAY], exactly as before.
 */
/**
 * Measure the display the game will use and pin `[Video] resolution x/y` to it, honouring the
 * player's `AVOID_RESOLUTION_INSERTION` opt-out.
 *
 * **Called from TWO places, and both are required.** `MainActivity` runs it once per launch, which
 * is what keeps a device repaired after the engine's own shutdown writeback. The display-profile
 * dropdown runs it again the moment the profile CHANGES — without that the resolution is always one
 * launch behind the setting, because MainActivity's pass already happened: switch profile, press
 * Play, and the game renders on the newly-chosen panel at the OTHER panel's resolution. It only
 * came right after closing and reopening the launcher, which is a poor thing to require and an easy
 * one to mistake for a rendering bug.
 *
 * Safe to call whenever the game is NOT running. `settings.cfg` is read at engine startup and
 * rewritten from the engine's in-memory copy on a clean exit, so a write made mid-session would be
 * silently discarded — both callers are in the launcher, before Play.
 */
suspend fun Context.applyGameScreenResolution() {
    // Measured on the caller's thread (the display query is cheap and is what MainActivity has
    // always done); only the file write moves to IO.
    val (nativeWidth, nativeHeight) = gameScreenRealSize()
    withContext(Dispatchers.IO) {
        val avoidInsertion = GameFilesPreferences.readResolutionInsertion(this@applyGameScreenResolution).first()
        if (avoidInsertion) return@withContext
        // The tier is applied HERE rather than at either call site, so both of them (MainActivity's
        // once-per-launch pass and the Device dropdown's on-change pass) pick it up by construction
        // and cannot drift apart. Read fresh every time: the point of storing a target HEIGHT is
        // that the width is re-derived from whatever display currently holds the game role.
        val tierHeight = GameFilesPreferences.loadResolutionTier(this@applyGameScreenResolution).first()
        val (width, height) = resolveTieredGameResolution(nativeWidth, nativeHeight, tierHeight)
        updateResolutionInConfig(width, height)
        applyGuiScalingForTier(this@applyGameScreenResolution, height, minOf(nativeWidth, nativeHeight))
    }
}

/**
 * Fallback base GUI scaling, used only when `settings.cfg` has no `[GUI] scaling factor` to seed
 * from. Matches the value this app ships.
 */
private const val GUI_SCALING_FALLBACK_BASE = 2.0f

/** The engine's own sanitizer range for `[GUI] scaling factor` (`components/settings/categories/gui.hpp`). */
private const val GUI_SCALING_MIN = 0.5f
private const val GUI_SCALING_MAX = 8.0f

/**
 * Keep the vanilla menus the same size on screen when a Resolution tier downscales the render.
 *
 * **Why this is required, not cosmetic.** MyGUI lays out on a LOGICAL canvas of
 * `resolution / scaling factor`. This app ships `scaling factor = 2.0`, so at 1080p the canvas is
 * 960x540 logical units, which is what every vanilla window is designed against. Drop the render to
 * 720p and leave the scaling alone and the canvas becomes 640x360 — a third smaller — at which point
 * windows do not merely look big, they **do not fit on the screen**. Reported at 720p on Sep 10
 * 2026. OpenMW 0.52 has no render-scale that leaves the GUI at full resolution (`[Video]` has no
 * such key), so `setFixedSize` scales everything or nothing, and the GUI has to be compensated.
 *
 * `scaling = base * appliedHeight / nativeHeight` holds the logical canvas EXACTLY constant:
 * 2.0 * 720/1080 = 1.333, and 1280/1.333 x 720/1.333 = 960x540, the native canvas to the pixel. The
 * menus therefore occupy the same fraction of the screen as they always did; they are simply drawn
 * with fewer pixels, which is the honest cost of the tier.
 *
 * **THE BASE COMES FROM THE DATASTORE, NEVER FROM THE FILE WE JUST WROTE.** Unlike the resolution
 * write this is not a fixed point — feeding the derived value back in would compound every launch
 * (2.0 -> 1.333 -> 0.889 -> ...). The base is seeded ONCE from `settings.cfg` (so an existing
 * customisation survives, and a future change to the shipped default is picked up) and is output
 * only thereafter. See [GameFilesPreferences.GUI_SCALING_BASE_KEY] for why losing that store cannot
 * corrupt the base.
 *
 * At Native, `appliedHeight == nativeHeight`, so this writes the base straight back and today's
 * behaviour is unchanged on every device.
 *
 * Consequence, and it is deliberate: `[GUI] scaling factor` is now OWNED by the Resolution setting.
 * Its row in the `settings.cfg` editor is locked and annotated for the same reason the resolution
 * rows are, because an edit there would be reverted on the next launcher start.
 */
private suspend fun applyGuiScalingForTier(context: Context, appliedHeight: Int, nativeHeight: Int) {
    if (appliedHeight <= 0 || nativeHeight <= 0) return

    val stored = GameFilesPreferences.loadGuiScalingBase(context).first()
    val base = stored ?: (readGuiScalingFromConfig() ?: GUI_SCALING_FALLBACK_BASE).also {
        GameFilesPreferences.saveGuiScalingBase(context, it)
    }

    val scaling = (base * appliedHeight / nativeHeight)
        .coerceIn(GUI_SCALING_MIN, GUI_SCALING_MAX)

    val file = File(Constants.SETTINGS_FILE)
    if (!file.exists()) return
    val original = file.readLines()
    val lines = original.toMutableList()
    // Trailing zeros trimmed to keep the file tidy; the engine parses either form.
    val text = if (scaling == scaling.toInt().toFloat()) "${scaling.toInt()}.0"
    else String.format(Locale.US, "%.4f", scaling).trimEnd('0')
    setSettingInSection(lines, "[GUI]", "scaling factor", text)
    if (lines != original) {
        file.writeText(lines.joinToString("\n"))
        Log.d("UITools", "GUI scaling for tier: base=$base applied=$appliedHeight/$nativeHeight -> $text")
    }
}

/** Current `[GUI] scaling factor` in `settings.cfg`, or null if absent/unparseable. Seeding only
 *  here; also read by the Single Screen quick slot row to line up with the vanilla HUD. */
fun readGuiScalingFromConfig(): Float? {
    val file = File(Constants.SETTINGS_FILE)
    if (!file.exists()) return null
    var value: Float? = null
    runCatching {
        var inGui = false
        file.forEachLine { line ->
            val t = line.trim()
            when {
                t.startsWith("[") && t.endsWith("]") -> inGui = t.equals("[GUI]", ignoreCase = true)
                inGui && !t.startsWith("#") &&
                    t.substringBefore('=', "").trim().equals("scaling factor", ignoreCase = true) ->
                    value = t.substringAfter('=', "").trim().toFloatOrNull()
            }
        }
    }.onFailure { return null }
    return value?.takeIf { it > 0f }
}

/**
 * Read `[Video] resolution x/y` straight out of `settings.cfg`.
 *
 * **Exists because the FileObserver path is not trustworthy for this.** `ConfigFileObserver`
 * (`FileBrowser.kt`) reads these values into `EngineActivity`'s statics, but only its CONSTRUCTOR
 * runs reliably: `MainActivity` holds it in a local `val` inside a coroutine, so once that block
 * ends nothing references it and Android is free to collect it, after which MODIFY events silently
 * stop (the documented FileObserver footgun). The statics therefore held the value as of LAUNCHER
 * START, and a Resolution tier changed after that did not reach `SDLSurface.setFixedSize` until the
 * launcher was closed and reopened. Reported Sep 10 2026 as "I set 720p but it only applied after a
 * restart"; the strong reference in `MainActivity` is now held as well, but correctness here must
 * not depend on a GC decision, so `EngineActivity` reads the file itself.
 *
 * Cheap and synchronous on purpose: it runs once, on the caller's thread, before
 * `SDLActivity.onCreate` builds the surface, and the file is a few KB.
 *
 * @return width to height in landscape order, or null if the file or the keys are unreadable, in
 *   which case the caller should leave whatever it already had.
 */
fun readGameResolutionFromConfig(): Pair<Int, Int>? {
    val file = File(Constants.SETTINGS_FILE)
    if (!file.exists()) return null
    var x = 0
    var y = 0
    runCatching {
        file.forEachLine { line ->
            val trimmed = line.trimStart()
            when {
                trimmed.startsWith("resolution x") ->
                    x = trimmed.substringAfter('=', "").trim().toIntOrNull() ?: x
                trimmed.startsWith("resolution y") ->
                    y = trimmed.substringAfter('=', "").trim().toIntOrNull() ?: y
            }
        }
    }.onFailure { return null }
    if (x <= 0 || y <= 0) return null
    return Pair(maxOf(x, y), minOf(x, y))
}

/** Target height of the Native tier, i.e. "do not downscale". Stored value, not a resolution. */
const val RESOLUTION_TIER_NATIVE = 0

/**
 * Resolve a stored resolution tier against a display's REAL size.
 *
 * The tier is a target HEIGHT; the width is computed from the live display's own aspect ratio, so
 * the same stored tier stays correct across a Device-profile change or different hardware. **Never
 * assume 16:9** — measured on this device, the game display is 1920x1080 (16:9) on the Thor profile
 * but the companion panel the Retroid profile moves the game to is 1240x1080, roughly 1.148:1. A
 * hardcoded 16:9 would letterbox or stretch there.
 *
 * Orientation-normalised before anything else (long side = width), so it does not matter whether
 * the caller's display query reports landscape or portrait order; the tier always names the SHORT
 * side, which is what "720p" means.
 *
 * Rules, both deliberate:
 * - **Round the width to an EVEN number.** Odd render widths are a reliable source of trouble in
 *   video/GL paths (chroma subsampling, some scalers), cost nothing to avoid, and half a pixel of
 *   aspect error is invisible.
 * - **Never upscale.** A tier at or above the native short side falls back to native rather than
 *   asking the engine to render more pixels than the panel has, which would cost performance to
 *   produce a softer image. This is also what makes "720p" safe on a hypothetical 720p-or-smaller
 *   panel instead of a silent 1:1 no-op with a misleading label.
 *
 * @param tierHeight target height in pixels, or [RESOLUTION_TIER_NATIVE] for no downscale.
 * @return the width/height to write to `settings.cfg`, in the same landscape order.
 */
fun resolveTieredGameResolution(
    nativeWidth: Int,
    nativeHeight: Int,
    tierHeight: Int
): Pair<Int, Int> {
    val longSide = maxOf(nativeWidth, nativeHeight)
    val shortSide = minOf(nativeWidth, nativeHeight)

    // Native, an unset/garbage tier, an unmeasurable display, or any tier that would upscale.
    if (tierHeight <= 0 || shortSide <= 0 || longSide <= 0 || tierHeight >= shortSide) {
        return Pair(longSide, shortSide)
    }

    val exactWidth = tierHeight.toDouble() * longSide / shortSide
    val width = (Math.round(exactWidth / 2.0) * 2).toInt().coerceAtLeast(2)
    return Pair(width, tierHeight)
}

fun Context.gameScreenRealSize(): Pair<Int, Int> {
    val display = (getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
        ?.getDisplay(DisplayRoles.gameDisplayId(this))

    if (display != null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val bounds = createDisplayContext(display)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
                    .getSystemService(WindowManager::class.java)
                    .maximumWindowMetrics
                    .bounds
                if (bounds.width() > 0 && bounds.height() > 0) {
                    return Pair(bounds.width(), bounds.height())
                }
            } catch (_: Throwable) {
                // Fall through to the display-metrics path below.
            }
        }

        val size = Point()
        @Suppress("DEPRECATION")
        display.getRealSize(size)
        if (size.x > 0 && size.y > 0) return Pair(size.x, size.y)
    }

    // Last resort only: the caller's own window, which is what the old (buggy) detection used.
    val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    return windowManager.currentDeviceRealSize()
}

fun WindowManager.currentDeviceRealSize(): Pair<Int, Int> {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Pair(
            currentWindowMetrics.bounds.width(),
            currentWindowMetrics.bounds.height()
        )
    } else {
        val size = Point()
        @Suppress("DEPRECATION")
        defaultDisplay.getRealSize(size)
        Pair(size.x, size.y)
    }
}

@Suppress("DEPRECATION")
@Composable
fun CustomProgressIndicator(progress: Float) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(100.dp)
    ) {
        CircularProgressIndicator(
            progress = progress,
            strokeWidth = 8.dp,
            modifier = Modifier.size(100.dp),
            trackColor = ProgressIndicatorDefaults.circularIndeterminateTrackColor,
        )

        // Checkmark Image with Dynamic Alpha
        if (progress >= 0.95f) {
            val adjustedAlpha = (progress - 0.95f) / 0.05f
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Checkmark",
                tint = Color.Green.copy(alpha = adjustedAlpha),
                modifier = Modifier.size(60.dp) // Adjust size as needed
            )
        }
    }
}

fun hasInternetPermission(context: Context): Boolean {
    return ContextCompat.checkSelfPermission(context, Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED
}

/**
 * Live progress for a navmesh pre-generation run.
 *
 * **The tool gives us a PERCENTAGE and nothing else.** `NAVMESHTOOL_MESSAGE` is a process env var
 * set by `setenv()` on the native side (see navmeshtool.patch), carrying `std::to_string(pct)` and
 * updated at most once per second by `Misc::ProgressReporter`. No tile counts, no cell name, no
 * estimate — so time remaining is extrapolated here.
 *
 * **THE PROCESS ALWAYS DIES AT THE END OF A RUN, AND THAT IS NOT A BUG WE CAN FIX HERE.** The hook
 * makes the engine's `main()` RETURN once the tool finishes; on this SDL build a returning native
 * main takes the process down with it, and `libSDL2.so` is one of the pinned prebuilt libraries so
 * the behaviour is not ours to change. Navigating back to the launcher on completion — which is what
 * the original Alpha3 flow did — therefore produces a launcher window that is destroyed a few
 * seconds later, which reads as a crash. Measured: the engine took 6.4s to tear down after the tool
 * finished (closing a 1.5GB SQLite DB), during which `SDLActivity.onDestroy()` blocks the MAIN
 * thread in `mSDLThread.join()`. So instead this screen ends in an explained, deliberate close.
 *
 * [onFinished] must therefore CLOSE THE APP, not navigate. See EngineActivity for the two variants:
 * completion finishes the task and lets the join protect the final DB commit; Stop kills the process
 * outright, because nothing can interrupt navmeshtool mid-run.
 */
@Suppress("DEPRECATION")
@Composable
fun ProgressWithNavmesh(onFinished: (stopped: Boolean) -> Unit) {
    val progressFlow = remember { MutableStateFlow(0f) }
    val fileSizeFlow = remember { MutableStateFlow(0L) }
    val memoryInfoFlow = remember { MutableStateFlow(MemoryInfo("", "", "")) }
    val logLinesFlow = remember { MutableStateFlow<List<String>>(emptyList()) }
    // Null until there is enough progress to extrapolate from - see ETA_MIN_PROGRESS.
    val etaFlow = remember { MutableStateFlow<String?>(null) }

    val context = LocalContext.current
    val availableSpace = getAvailableStorageSpace()
    val scrollState = rememberScrollState()
    val progress by progressFlow.collectAsState()
    val fileSize by fileSizeFlow.collectAsState()
    val memoryInfo by memoryInfoFlow.collectAsState()
    val logLines by logLinesFlow.collectAsState()
    val eta by etaFlow.collectAsState()
    // Defaults ON. It is the only thing on screen that moves in the first few seconds, and a panel
    // reading "0%" with no estimate yet looks broken; it also stops the toggle being mistaken for a
    // start button, which is exactly what happened the first time this screen was used.
    var showLog by remember { mutableStateOf(true) }
    var cpuUsage by remember { mutableIntStateOf(0) }
    val done = progress >= 1f

    Row(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Column(
            modifier = Modifier
                .weight(1f)
                .background(MwFloatStone, RoundedCornerShape(12.dp))
                .border(2.dp, MwBronze, RoundedCornerShape(12.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = if (done) "NAVMESH COMPLETE" else "BUILDING NAVMESH",
                color = MwBronzeLight,
                fontSize = 18.sp,
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(12.dp))

            if (done) {
                Text(
                    text = "Pathfinding data has been cached for your whole load order.",
                    color = MwBone,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "The app will now close. Reopen OpenMW-DS to play.",
                    color = MwBoneDim,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                )
            } else {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
                    color = MwBronzeLight,
                    trackColor = MwSlotBg,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "${(progress * 100).toInt()}%",
                    color = MwBone,
                    fontSize = 22.sp,
                    fontFamily = FontFamily.Serif,
                )
                Text(
                    // Honest about not knowing yet, rather than showing a wild early guess.
                    text = eta ?: "estimating time remaining...",
                    color = MwBoneDim,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    // "$availableSpace bytes" used to render as "367GiB bytes" - the helper already
                    // returns a formatted, unit-bearing string.
                    text = "Cache: ${fileSize / 1024 / 1024} MB written\n" +
                        "Free space: $availableSpace\n" +
                        "Memory: ${memoryInfo.usedMemory} / ${memoryInfo.totalMemory}\n" +
                        "CPU: $cpuUsage%",
                    color = MwBoneDim,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { onFinished(true) },
                    colors = ButtonDefaults.buttonColors(containerColor = MwSlotBg),
                    border = BorderStroke(1.dp, MwBronzeDark),
                    shape = RoundedCornerShape(10.dp),
                ) { Text("Stop and close", color = MwBone) }
                Text(
                    // Says what stopping actually costs, because the answer is "almost nothing" and
                    // that is not obvious: tiles are content-addressed and committed about once a
                    // second, so a partial cache is valid and simply covers less ground.
                    text = "Progress so far is kept. You can resume by generating again.",
                    color = MwBoneDim,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(text = "Show log", color = MwBoneDim, fontSize = 12.sp)
                    Switch(
                        checked = showLog,
                        onCheckedChange = { showLog = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MwBronzeLight,
                            checkedTrackColor = MwBronzeDark,
                            uncheckedThumbColor = MwBoneDim,
                            uncheckedTrackColor = MwSlotBg,
                        )
                    )
                }
            }
        }

        if (showLog && !done) {
            Column(
                modifier = Modifier
                    .weight(1.6f)
                    .padding(start = 12.dp)
                    .background(MwSlotBg, RoundedCornerShape(12.dp))
                    .border(1.dp, MwBronzeDark, RoundedCornerShape(12.dp))
                    .padding(8.dp)
                    .verticalScroll(scrollState)
            ) {
                logLines.forEach { line ->
                    Text(text = line, color = MwBoneDim, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }

    // Completion close. The linger is so the message is actually read before the app goes away.
    LaunchedEffect(done) {
        if (done) {
            delay(NAVMESH_COMPLETE_LINGER_MS)
            onFinished(false)
        }
    }

    LaunchedEffect(Unit) {
        launch(Dispatchers.IO) {
            // Wall clock for the ETA.
            val startedAt = System.currentTimeMillis()
            while (true) {
                // toFloatOrNull, not toFloat: a malformed or absent value must not throw inside the
                // poll loop and take the whole progress screen down.
                val pct = Os.getenv("NAVMESHTOOL_MESSAGE")?.toFloatOrNull()
                if (pct != null) progressFlow.value = (pct / 100.0f).coerceIn(0f, 1f)

                val file = File("${Constants.USER_FILE_STORAGE}/navmesh.db")
                if (file.exists()) fileSizeFlow.value = file.length()
                memoryInfoFlow.value = getMemoryInfo(context)

                val logFile = File("${Constants.USER_CONFIG}/navmeshtool.log")
                if (logFile.exists()) logLinesFlow.value = logFile.readLines().takeLast(NAVMESH_LOG_TAIL)

                val usage = getCpuProcessUsage()
                withContext(Dispatchers.Main) { cpuUsage = usage }

                // TIME REMAINING, held back until there is enough signal to be worth showing: a
                // guess made from the first 1% of a Tamriel-Rebuilt-sized run is worse than none.
                // Derived from CUMULATIVE elapsed/progress rather than a windowed rate, which makes
                // it inherently smooth because it is an average, not a derivative.
                val p = progressFlow.value
                val elapsed = System.currentTimeMillis() - startedAt
                etaFlow.value = when {
                    p >= 1f -> null
                    p < ETA_MIN_PROGRESS || elapsed < ETA_MIN_ELAPSED_MS -> null
                    else -> formatNavmeshEta(((elapsed / p) * (1f - p)).toLong())
                }

                if (p >= 1f) break
                // The native channel updates at ~1Hz, so the old 50ms cadence was 20x oversampling -
                // and this screen runs DURING a CPU-saturating operation, where polling getenv, file
                // size, meminfo and CPU usage that hard works against the thing it is measuring.
                delay(NAVMESH_POLL_INTERVAL_MS)
            }
        }
    }
    LaunchedEffect(logLines.size) { scrollState.animateScrollTo(scrollState.maxValue) }
}

/** How long the "complete" message stays up before the app closes. */
private const val NAVMESH_COMPLETE_LINGER_MS = 3500L

/** Poll cadence. The native progress channel updates at ~1Hz. */
private const val NAVMESH_POLL_INTERVAL_MS = 250L

/** Lines of navmeshtool.log kept on screen. The file grows to tens of thousands of lines. */
private const val NAVMESH_LOG_TAIL = 200

/** Below this fraction an ETA extrapolated from elapsed time is noise, so none is shown. */
private const val ETA_MIN_PROGRESS = 0.02f

/** ...and likewise before this much wall time has passed. */
private const val ETA_MIN_ELAPSED_MS = 8_000L

/**
 * Rough "time remaining". Deliberately COARSE — it is an extrapolation from a percentage, and
 * navmesh tiles are not uniformly expensive, so minute-level precision would be false confidence.
 * The point is to let a player decide whether to leave the device alone for two minutes or two
 * hours before committing to a Tamriel-Rebuilt-sized run.
 */
private fun formatNavmeshEta(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    return when {
        h > 0 -> "about ${h}h ${m}m remaining"
        m > 1 -> "about $m minutes remaining"
        else -> "less than a minute remaining"
    }
}


@Composable
fun BackgroundAnimation() {
    val context = LocalContext.current
    val backgroundAnimation by getBackgroundAnimationFlow(context).collectAsState(initial = "BouncingBackground")
    when (backgroundAnimation) {
        "BouncingBackground" -> BouncingBackground()
        "RotatingImageBackground" -> RotatingImageBackground()
        "CircularBackground" -> CircularBackground()
        else -> NoneBackground()
    }
}

@Suppress("DEPRECATION")
@Composable
fun NoneBackground() {
    val context = LocalContext.current
    val codeGroupOption by readCodeGroup(context).collectAsState(initial = "OpenMW")
    val image: Painter = when (codeGroupOption) {
        "OpenMW" -> rememberImagePainter(data = "file:${userUI}/backgroundbouncebw.jpg")
        "UQM" -> rememberImagePainter(data = "file:${userUI}/starmap.jpg")
        else -> painterResource(id = R.drawable.backgroundbouncebw)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            painter = image,
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .background(color = customColor)
        )
    }
}

@Suppress("DEPRECATION")
@Composable
fun RotatingImageBackground() {
    val context = LocalContext.current
    val codeGroupOption by readCodeGroup(context).collectAsState(initial = "OpenMW")
    val image: Painter = when (codeGroupOption) {
        "OpenMW" -> rememberImagePainter(data = "file:${userUI}/backgroundbouncebw.jpg")
        "UQM" -> rememberImagePainter(data = "file:${userUI}/starmap.jpg")
        else -> painterResource(id = R.drawable.backgroundbouncebw)
    }

    // Create an infinite transition for rotation
    val infiniteTransition = rememberInfiniteTransition()
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = 10000, easing = LinearEasing),
            RepeatMode.Restart
        )
    )

    // Adjust the scale factor here to set the zoom level
    val zoomFactor = 3f // Example zoom factor

    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            painter = image,
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationZ = rotation
                    scaleX = zoomFactor
                    scaleY = zoomFactor
                }
                .background(color = Color.LightGray)
        )
    }
}

@Suppress("DEPRECATION")
@Composable
fun BouncingBackground() {
    val context = LocalContext.current
    val codeGroupOption by readCodeGroup(context).collectAsState(initial = "OpenMW")
    val image: Painter = when (codeGroupOption) {
        "OpenMW" -> rememberImagePainter(data = "file:${userUI}/backgroundbouncebw.jpg")
        "UQM" -> rememberImagePainter(data = "file:${userUI}/starmap.jpg")
        else -> painterResource(id = R.drawable.backgroundbouncebw)
    }

    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp * configuration.densityDpi / 160
    val screenHeight = configuration.screenHeightDp * configuration.densityDpi / 160

    val imageWidth = 2000 // Replace with your image width
    val imageHeight = 2337 // Replace with your image height

    var offset: Offset by remember { mutableStateOf(Offset.Zero) }
    val xDirection by remember { mutableFloatStateOf(1f) }
    val yDirection by remember { mutableFloatStateOf(1f) }

    // Adjust this value to increase the distance
    val stepSize = 1f

    LaunchedEffect(Unit) {
        while (true) {
            offset = Offset(
                x = (offset.x + xDirection * stepSize) % screenWidth,
                y = (offset.y + yDirection * stepSize) % screenHeight
            )

            delay(16L) // Update every frame (approx 60fps)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            painter = image,
            contentDescription = null,
            modifier = Modifier
                .offset { IntOffset(offset.x.toInt(), offset.y.toInt()) }
                .size(imageWidth.dp, imageHeight.dp) // Convert Int to Dp
                .scale(6f) // Scale the image up by a factor of 6
                .background(color = Color.LightGray))
    }
}

@Suppress("DEPRECATION")
@Composable
fun CircularBackground() {
    val context = LocalContext.current
    val codeGroupOption by readCodeGroup(context).collectAsState(initial = "OpenMW")
    val image: Painter = when (codeGroupOption) {
        "OpenMW" -> rememberImagePainter(data = "file:${userUI}/backgroundbouncebw.jpg")
        "UQM" -> rememberImagePainter(data = "file:${userUI}/starmap.jpg")
        else -> painterResource(id = R.drawable.backgroundbouncebw)
    }

    val configuration = LocalConfiguration.current
    val screenWidth = configuration.screenWidthDp * configuration.densityDpi / 160
    val screenHeight = configuration.screenHeightDp * configuration.densityDpi / 160

    val imageWidth = 2000 // Replace with your image width
    val imageHeight = 2337 // Replace with your image height

    var offset: Offset by remember { mutableStateOf(Offset.Zero) }
    var angle by remember { mutableFloatStateOf(0f) }
    val radius = 1000f // Adjust the radius of the circular motion
    val speed = 0.0020f

    LaunchedEffect(Unit) {
        while (true) {
            offset = Offset(
                x = screenWidth / 2f + radius * cos(angle),
                y = screenHeight / 2f + radius * sin(angle)
            )
            angle += speed // Adjust the speed by changing this value

            delay(16L) // Update every frame (approx 60fps)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            painter = image,
            contentDescription = null,
            modifier = Modifier
                .offset { IntOffset(offset.x.toInt(), offset.y.toInt()) }
                .size(imageWidth.dp, imageHeight.dp) // Convert Int to Dp
                .scale(6f) // Scale the image up by a factor of 6
                .background(color = Color.LightGray)
        )
    }
}
