package com.example.batteryoptimizer

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.io.RandomAccessFile
import java.util.Locale

/**
 * Collects real system metrics within Android platform limits.
 * Returns "N/A" when a metric (such as overall CPU on Android 8+) is restricted.
 */
class ResourceMonitor(private val context: Context) {

    data class SystemSnapshot(
        val foregroundAppName: String,
        val foregroundDurationSec: Long,
        val ramSummary: String,
        val cpuSummary: String,
        val batterySummary: String
    )

    private var lastTotalCpu: Long = 0L
    private var lastIdleCpu: Long = 0L

    fun captureSnapshot(): SystemSnapshot {
        val fg = AccessibilityMonitor.foregroundApp.value
        val durationSec = if (fg.openedAtMs > 0L) {
            ((System.currentTimeMillis() - fg.openedAtMs) / 1000L).coerceAtLeast(0L)
        } else {
            0L
        }

        return SystemSnapshot(
            foregroundAppName = fg.appLabel,
            foregroundDurationSec = durationSec,
            ramSummary = readSystemRam(),
            cpuSummary = readOverallCpuOrNa(),
            batterySummary = readRealBattery()
        )
    }

    private fun readSystemRam(): String {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            val totalMb = memInfo.totalMem / (1024 * 1024)
            val availMb = memInfo.availMem / (1024 * 1024)
            val usedMb = (totalMb - availMb).coerceAtLeast(0L)
            "$usedMb / $totalMb MB"
        } catch (_: Throwable) {
            "N/A"
        }
    }

    private fun readOverallCpuOrNa(): String {
        return try {
            RandomAccessFile("/proc/stat", "r").use { reader ->
                val line = reader.readLine() ?: return "N/A"
                if (!line.startsWith("cpu ")) return "N/A"
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size < 5) return "N/A"

                val user = parts[1].toLong()
                val nice = parts[2].toLong()
                val system = parts[3].toLong()
                val idle = parts[4].toLong()
                val iowait = parts.getOrNull(5)?.toLongOrNull() ?: 0L
                val irq = parts.getOrNull(6)?.toLongOrNull() ?: 0L
                val softIrq = parts.getOrNull(7)?.toLongOrNull() ?: 0L

                val total = user + nice + system + idle + iowait + irq + softIrq
                val idleAll = idle + iowait

                val result = if (lastTotalCpu > 0L && total > lastTotalCpu) {
                    val diffTotal = total - lastTotalCpu
                    val diffIdle = idleAll - lastIdleCpu
                    val usage = ((diffTotal - diffIdle).toFloat() / diffTotal.toFloat() * 100f)
                        .coerceIn(0f, 100f)
                    String.format(Locale.US, "%.1f%%", usage)
                } else {
                    "N/A"
                }
                lastTotalCpu = total
                lastIdleCpu = idleAll
                result
            }
        } catch (_: Throwable) {
            // /proc/stat is restricted by SELinux on Android 8.0+
            "N/A"
        }
    }

    private fun readRealBattery(): String {
        return try {
            val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?: return "N/A"
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)

            val pctText = if (level >= 0 && scale > 0) {
                "${(level * 100) / scale}%"
            } else {
                "N/A"
            }
            val tempText = if (tempTenths > 0) {
                String.format(Locale.US, "%.1f°C", tempTenths / 10f)
            } else {
                "N/A"
            }
            "$pctText | $tempText"
        } catch (_: Throwable) {
            "N/A"
        }
    }
}
