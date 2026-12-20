package com.studycompanion.app.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Monitors live device free RAM, app heap footprint, thermal state, and Airplane Mode.
 * Drives adaptive CPU thread scaling (4 -> 2 threads at THERMAL_STATUS_MODERATE or above).
 */
class MemoryThermalMonitor(context: Context) {

    data class SystemHealthSnapshot(
        val freeRamMb: Long = 0L,
        val totalRamMb: Long = 0L,
        val appJavaHeapMb: Long = 0L,
        val appNativeHeapMb: Long = 0L,
        val isLowMemory: Boolean = false,
        val thermalStatusCode: Int = 0,
        val thermalStatusLabel: String = "NONE",
        val isThermallyThrottled: Boolean = false,
        val recommendedThreads: Int = PromptContract.DEFAULT_THREADS,
        val isAirplaneModeOn: Boolean = false
    )

    private val appContext = context.applicationContext
    private val activityManager =
        appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val powerManager =
        appContext.getSystemService(Context.POWER_SERVICE) as PowerManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null

    private val _health = MutableStateFlow(captureSnapshot())
    val health: StateFlow<SystemHealthSnapshot> = _health.asStateFlow()

    fun startMonitoring(intervalMs: Long = 2_000L) {
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch {
            while (isActive) {
                _health.value = captureSnapshot()
                delay(intervalMs)
            }
        }
    }

    fun stopMonitoring() {
        pollingJob?.cancel()
        pollingJob = null
    }

    fun refreshNow(): SystemHealthSnapshot {
        val snap = captureSnapshot()
        _health.value = snap
        return snap
    }

    fun recommendedThreadCount(): Int = captureSnapshot().recommendedThreads

    private fun captureSnapshot(): SystemHealthSnapshot {
        val memInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memInfo)

        val runtime = Runtime.getRuntime()
        val javaHeapMb = (runtime.totalMemory() - runtime.freeMemory()) / BYTES_PER_MB
        val nativeHeapMb = Debug.getNativeHeapAllocatedSize() / BYTES_PER_MB

        val (thermalCode, thermalLabel, throttled) = readThermalStatus()
        val threads = if (throttled) {
            PromptContract.THROTTLED_THREADS
        } else {
            PromptContract.DEFAULT_THREADS
        }

        val airplaneMode = try {
            Settings.Global.getInt(
                appContext.contentResolver,
                Settings.Global.AIRPLANE_MODE_ON,
                0
            ) != 0
        } catch (_: Exception) {
            false
        }

        return SystemHealthSnapshot(
            freeRamMb = memInfo.availMem / BYTES_PER_MB,
            totalRamMb = memInfo.totalMem / BYTES_PER_MB,
            appJavaHeapMb = javaHeapMb,
            appNativeHeapMb = nativeHeapMb,
            isLowMemory = memInfo.lowMemory,
            thermalStatusCode = thermalCode,
            thermalStatusLabel = thermalLabel,
            isThermallyThrottled = throttled,
            recommendedThreads = threads,
            isAirplaneModeOn = airplaneMode
        )
    }

    private fun readThermalStatus(): Triple<Int, String, Boolean> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Triple(0, "N/A", false)
        }
        val status = powerManager.currentThermalStatus
        val label = when (status) {
            PowerManager.THERMAL_STATUS_NONE -> "NONE"
            PowerManager.THERMAL_STATUS_LIGHT -> "LIGHT"
            PowerManager.THERMAL_STATUS_MODERATE -> "MODERATE"
            PowerManager.THERMAL_STATUS_SEVERE -> "SEVERE"
            PowerManager.THERMAL_STATUS_CRITICAL -> "CRITICAL"
            PowerManager.THERMAL_STATUS_EMERGENCY -> "EMERGENCY"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "SHUTDOWN"
            else -> "UNKNOWN($status)"
        }
        val throttled = status >= PowerManager.THERMAL_STATUS_MODERATE
        return Triple(status, label, throttled)
    }

    companion object {
        private const val BYTES_PER_MB = 1024L * 1024L
    }
}
