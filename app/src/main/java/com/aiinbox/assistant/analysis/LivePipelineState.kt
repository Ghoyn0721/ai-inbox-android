package com.aiinbox.assistant.analysis

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class LiveStage { CAPTURING, ANALYZING, DONE }

data class LivePipelineBanner(
    val stage: LiveStage,
    val sourceType: String,
    val title: String,
    val detail: String,
    val updatedAtMillis: Long
)

object LivePipelineState {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val current = MutableStateFlow<LivePipelineBanner?>(null)
    val banner = current.asStateFlow()
    private var timeout: Job? = null

    @Synchronized
    fun show(stage: LiveStage, source: String, detail: String) {
        val title = when (stage) {
            LiveStage.CAPTURING -> "正在接收"
            LiveStage.ANALYZING -> "正在分析"
            LiveStage.DONE -> "处理完成"
        }
        val next = LivePipelineBanner(stage, source, title, detail, System.currentTimeMillis())
        timeout?.cancel()
        current.value = next
        timeout = scope.launch {
            delay(if (stage == LiveStage.DONE) 2_500L else 8_000L)
            current.compareAndSet(next, null)
        }
    }

    fun dismiss() { current.value = null }
}
