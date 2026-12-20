package com.studycompanion.app

import android.app.Application
import android.content.ComponentCallbacks2
import com.studycompanion.app.core.MemoryThermalMonitor
import com.studycompanion.app.engine.LlmEngineManager
import com.studycompanion.app.engine.SpeechOutputEngine

/**
 * Lightweight Application class keeping cold start <350ms (~65MB RAM).
 * The 1.05GB .gguf model is strictly lazy-loaded only when requested.
 */
class StudyCompanionApp : Application() {

    val memoryThermalMonitor: MemoryThermalMonitor by lazy {
        MemoryThermalMonitor(this)
    }

    val llmEngineManager: LlmEngineManager by lazy {
        LlmEngineManager(
            context = this,
            monitor = memoryThermalMonitor
        )
    }

    val speechOutputEngine: SpeechOutputEngine by lazy {
        SpeechOutputEngine(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            llmEngineManager.onBackgroundTrimMemory(
                isTtsSpeaking = speechOutputEngine.state.value.isSpeaking
            )
        }
    }
}
