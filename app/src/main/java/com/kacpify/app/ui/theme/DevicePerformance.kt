package com.kacpify.app.ui.theme

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.runtime.staticCompositionLocalOf
import com.kacpify.app.data.local.PerformanceMode

enum class PerformanceTier {
    /** Budget / older hardware (e.g., 2020 Xiaomi Redmi 9, 3-4GB RAM, API < 33): zero offscreen backdrop recording, RGB_565 art, static blurred backdrop, no shadow maps. */
    LITE,
    /** Mid-range API 33+ hardware: crisp glass chrome with conservative blur & fast animations. */
    BALANCED,
    /** High-RAM API 33+ flagship hardware: full optical AGSL Liquid Glass refraction & fluid motion. */
    ULTRA
}

val LocalPerformanceTier = staticCompositionLocalOf { PerformanceTier.BALANCED }

object DevicePerformanceClassifier {
    private const val GB = 1024L * 1024L * 1024L

    /**
     * Pure-Kotlin deterministic hardware tier classifier (unit-tested).
     */
    fun classify(
        mode: PerformanceMode,
        isLowRamDevice: Boolean,
        totalRamBytes: Long,
        apiLevel: Int,
        cpuCores: Int
    ): PerformanceTier {
        when (mode) {
            PerformanceMode.ULTRA_FAST -> return PerformanceTier.LITE
            PerformanceMode.HIGH_QUALITY -> return if (apiLevel >= Build.VERSION_CODES.TIRAMISU) {
                PerformanceTier.ULTRA
            } else {
                PerformanceTier.BALANCED
            }
            PerformanceMode.AUTO -> Unit
        }

        // Budget / legacy Android (Android 8-12 has no AGSL RuntimeShader; <=4.5GB RAM phones like 2020 Redmi 9)
        if (isLowRamDevice || totalRamBytes in 1L..(4_500_000_000L) || apiLevel < 33 || cpuCores <= 4) {
            return PerformanceTier.LITE
        }

        // Flagship / modern mid-high (>= 6.5GB RAM and API 33+)
        if (totalRamBytes >= (6_500_000_000L) && cpuCores >= 8) {
            return PerformanceTier.ULTRA
        }

        return PerformanceTier.BALANCED
    }

    fun detectForContext(context: Context, mode: PerformanceMode): PerformanceTier {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = am?.isLowRamDevice ?: false
        val memInfo = ActivityManager.MemoryInfo()
        val totalRam = if (am != null) {
            runCatching {
                am.getMemoryInfo(memInfo)
                memInfo.totalMem
            }.getOrDefault(0L)
        } else 0L
        val cores = Runtime.getRuntime().availableProcessors()
        return classify(
            mode = mode,
            isLowRamDevice = isLowRam,
            totalRamBytes = totalRam,
            apiLevel = Build.VERSION.SDK_INT,
            cpuCores = cores
        )
    }

    fun isLowMemoryDevice(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        if (am.isLowRamDevice) return true
        val memInfo = ActivityManager.MemoryInfo()
        return runCatching {
            am.getMemoryInfo(memInfo)
            memInfo.totalMem in 1L..(4_500_000_000L)
        }.getOrDefault(false)
    }
}
