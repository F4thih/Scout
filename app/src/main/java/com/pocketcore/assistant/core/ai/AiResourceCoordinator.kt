package com.pocketcore.assistant.core.ai

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.pocketcore.assistant.core.llm.LocalLlmManager

enum class PerformanceProfile {
    AUTO,
    LITE,
    BALANCED,
    ADVANCED
}

/**
 * Centralized AI Resource Coordinator.
 * Enforces model exclusivity, checks available RAM and thermal state,
 * and adapts processing behavior for low-end devices.
 */
object AiResourceCoordinator {

    private const val PREFS_NAME = "scout_prefs"
    private const val KEY_PROFILE = "ai_performance_profile"

    fun getSelectedProfile(context: Context): PerformanceProfile {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_PROFILE, PerformanceProfile.AUTO.name)
        return try {
            PerformanceProfile.valueOf(raw ?: PerformanceProfile.AUTO.name)
        } catch (_: Exception) {
            PerformanceProfile.AUTO
        }
    }

    fun setSelectedProfile(context: Context, profile: PerformanceProfile) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_PROFILE, profile.name).apply()
    }

    fun getAvailableRamMb(context: Context): Long {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return info.availMem / (1024 * 1024)
    }

    fun isLowMemory(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return info.lowMemory || (info.availMem / (1024 * 1024)) < 550
    }

    fun isThermallyThrottled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            return pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        }
        return false
    }

    fun resolveEffectiveProfile(context: Context): PerformanceProfile {
        val selected = getSelectedProfile(context)
        if (selected != PerformanceProfile.AUTO) return selected
        val availMb = getAvailableRamMb(context)
        return when {
            availMb < 750 -> PerformanceProfile.LITE
            availMb < 1400 -> PerformanceProfile.BALANCED
            else -> PerformanceProfile.ADVANCED
        }
    }

    /**
     * Ensures exclusive model residency on low-memory devices before loading Text LLM.
     */
    fun prepareForTextLlm(context: Context): Boolean {
        if (isThermallyThrottled(context) || isLowMemory(context)) {
            InpaintingModelManager.unloadModel()
            ObjectSegmentationManager.unloadModels()
            System.gc()
        }
        if (resolveEffectiveProfile(context) != PerformanceProfile.ADVANCED) {
            InpaintingModelManager.unloadModel()
            ObjectSegmentationManager.unloadModels()
        }
        return !isLowMemory(context)
    }

    /**
     * Ensures exclusive model residency before loading Image Inpainting AI.
     */
    fun prepareForImageAi(context: Context): Boolean {
        if (resolveEffectiveProfile(context) != PerformanceProfile.ADVANCED) {
            LocalLlmManager.unloadModel()
            System.gc()
        }
        return !isLowMemory(context)
    }

    fun unloadAllModels() {
        LocalLlmManager.unloadModel()
        InpaintingModelManager.unloadModel()
        ObjectSegmentationManager.unloadModels()
    }
}
