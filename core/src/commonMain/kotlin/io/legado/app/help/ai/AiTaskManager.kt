package io.legado.app.help.ai

import io.legado.app.data.entities.BookSource
import io.legado.app.help.coroutine.IoDispatcher
import io.legado.app.utils.systemCurrentTimeMillis
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AiBackgroundTaskKind {
    FIX,
    GENERATE,
}

enum class AiBackgroundTaskOrigin {
    DEBUG,
    EDIT,
    MANAGE,
}

enum class AiBackgroundTaskStatus {
    RUNNING,
    COMPLETED,
    FAILED,
}

/**
 * 全局 App 内后台 AI 任务状态（纯 KMP commonMain，Android / Desktop / iOS / OHOS 行为一致）。
 *
 * 脱离单个对话框与路由生命周期：收起为悬浮气泡或切换页面后继续运行，完成或失败后可随时点开审阅。
 */
data class AiBackgroundTask(
    val id: Long,
    val kind: AiBackgroundTaskKind,
    val origin: AiBackgroundTaskOrigin,
    val title: String,
    val sourceUrl: String,
    val status: AiBackgroundTaskStatus,
    val minimized: Boolean = false,
    val overlayExpanded: Boolean = false,
    val startedAtMs: Long = 0L,
    val finishedAtMs: Long? = null,
    val stageLabel: String = "",
    val streamedChars: Int = 0,
    val promptChars: Int = 0,
    val completedSteps: List<String> = emptyList(),
    val tokenUsage: AiTokenUsage? = null,
    // Fix 任务上下文与结果
    val fixRequest: AiBookSourceFixRequest? = null,
    val autoApplyOnPass: Boolean = false,
    val autoApplied: Boolean = false,
    val repairRound: Int = 0,
    val verifying: Boolean = false,
    val fixResult: AiBookSourceFixResult? = null,
    // Generate 任务上下文与结果
    val generateRequest: AiBookSourceGenerateRequest? = null,
    val generateStages: List<AiGenerateStageState> = emptyList(),
    val generateResult: AiBookSourceGenerateResult? = null,
    // 错误信息与结构化排障详情
    val errorMessage: String? = null,
    val errorDiagnostics: AiErrorDiagnostics? = null,
) {
    val isRunning: Boolean get() = status == AiBackgroundTaskStatus.RUNNING
    val isCompleted: Boolean get() = status == AiBackgroundTaskStatus.COMPLETED
    val isFailed: Boolean get() = status == AiBackgroundTaskStatus.FAILED
}

/** 后台任务审阅通过并应用后广播的事件，供仍然存活的调试页/编辑页即时同步状态。 */
data class AiAppliedSourceEvent(
    val taskId: Long,
    val origin: AiBackgroundTaskOrigin,
    val originalSourceUrl: String,
    val appliedSource: BookSource,
    val persistedToDb: Boolean,
    val redebug: Boolean = false,
    val debugTarget: AiSourceDebugTarget? = null,
)

/**
 * 全平台统一的 App 内 AI 后台任务管理器。
 *
 * 设计要点：
 * - 使用应用级 `SupervisorJob() + IoDispatcher` 作用域，关闭弹窗或切换页面不取消任务；
 * - 单调递增 `taskId` 与 `stateLock` 保证并发启动/取消/更新零竞态；
 * - 通过 [appliedEvents] 与当前存活的编辑页/调试页解耦联动。
 */
object AiTaskManager {
    private val lock = SynchronizedObject()
    private val scope = CoroutineScope(SupervisorJob() + IoDispatcher)
    private var nextTaskId = 0L
    private var activeJob: Job? = null

    private val _activeTask = MutableStateFlow<AiBackgroundTask?>(null)
    val activeTask: StateFlow<AiBackgroundTask?> = _activeTask.asStateFlow()

    private val _appliedEvents = MutableSharedFlow<AiAppliedSourceEvent>(
        replay = 0,
        extraBufferCapacity = 8,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val appliedEvents: SharedFlow<AiAppliedSourceEvent> = _appliedEvents.asSharedFlow()

    fun startFixTask(
        request: AiBookSourceFixRequest,
        origin: AiBackgroundTaskOrigin,
        config: AiApiConfig = AiConfigStore.load(),
        autoApplyOnPass: Boolean = false,
        overlayExpanded: Boolean = false,
        verifyCandidate: (suspend (BookSource) -> AiSourceVerification)? = null,
        onAutoApply: (suspend (BookSource) -> Result<BookSource>)? = null,
        service: AiBookSourceService = AiBookSourceService.default,
    ): Long {
        val now = systemCurrentTimeMillis()
        val displayTitle = request.bookSource.bookSourceName.trim()
            .ifBlank { request.bookSource.bookSourceUrl.substringAfter("://").substringBefore('/').ifBlank { "书源" } }
        val initialStage = if (request.mode == AiBookSourceFixMode.EDIT_ASSIST && !request.deepInspectAndVerify) {
            "AI 定向修改中..."
        } else {
            "AI 深度排障分析中..."
        }
        val taskId = synchronized(lock) {
            activeJob?.cancel()
            val id = ++nextTaskId
            _activeTask.value = AiBackgroundTask(
                id = id,
                kind = AiBackgroundTaskKind.FIX,
                origin = origin,
                title = displayTitle,
                sourceUrl = request.bookSource.bookSourceUrl,
                status = AiBackgroundTaskStatus.RUNNING,
                minimized = false,
                overlayExpanded = overlayExpanded,
                startedAtMs = now,
                stageLabel = initialStage,
                fixRequest = request,
                autoApplyOnPass = autoApplyOnPass,
            )
            activeJob = scope.launch {
                executeFixTask(
                    taskId = id,
                    request = request,
                    origin = origin,
                    config = config.normalized(),
                    autoApplyOnPass = autoApplyOnPass,
                    verifyCandidate = verifyCandidate,
                    onAutoApply = onAutoApply,
                    service = service,
                )
            }
            id
        }
        return taskId
    }

    fun startGenerateTask(
        request: AiBookSourceGenerateRequest,
        origin: AiBackgroundTaskOrigin,
        config: AiApiConfig = AiConfigStore.load(),
        overlayExpanded: Boolean = false,
        service: AiBookSourceService = AiBookSourceService.default,
    ): Long {
        val now = systemCurrentTimeMillis()
        val displayTitle = AiBookSourceGenerator.extractHostDisplayName(request.siteUrl)
            .ifBlank { request.siteUrl }
        val initialStages = AiGenerateStage.entries.mapIndexed { idx, st ->
            AiGenerateStageState(
                stage = st,
                status = if (idx == 0) AiStageStatus.RUNNING else AiStageStatus.PENDING,
                detail = if (idx == 0) "正在抓取首页..." else "",
            )
        }
        val taskId = synchronized(lock) {
            activeJob?.cancel()
            val id = ++nextTaskId
            _activeTask.value = AiBackgroundTask(
                id = id,
                kind = AiBackgroundTaskKind.GENERATE,
                origin = origin,
                title = displayTitle,
                sourceUrl = request.siteUrl,
                status = AiBackgroundTaskStatus.RUNNING,
                minimized = false,
                overlayExpanded = overlayExpanded,
                startedAtMs = now,
                stageLabel = "阶段 1/5 · 首页分析",
                generateRequest = request,
                generateStages = initialStages,
            )
            activeJob = scope.launch {
                executeGenerateTask(
                    taskId = id,
                    request = request,
                    config = config.normalized(),
                    service = service,
                )
            }
            id
        }
        return taskId
    }

    fun minimize() {
        updateIfPresent { task -> task.copy(minimized = true, overlayExpanded = false) }
    }

    fun expandInOverlay() {
        updateIfPresent { task -> task.copy(minimized = false, overlayExpanded = true) }
    }

    fun expand() {
        updateIfPresent { task -> task.copy(minimized = false) }
    }

    fun cancelRunning() {
        synchronized(lock) {
            activeJob?.cancel()
            activeJob = null
            if (_activeTask.value?.isRunning == true) {
                _activeTask.value = null
            }
        }
    }

    fun dismissTask(taskId: Long? = null) {
        synchronized(lock) {
            val current = _activeTask.value ?: return
            if (taskId != null && current.id != taskId) return
            if (current.isRunning) {
                activeJob?.cancel()
                activeJob = null
            }
            _activeTask.value = null
        }
    }

    fun notifyApplied(event: AiAppliedSourceEvent) {
        _appliedEvents.tryEmit(event)
    }

    private suspend fun executeFixTask(
        taskId: Long,
        request: AiBookSourceFixRequest,
        origin: AiBackgroundTaskOrigin,
        config: AiApiConfig,
        autoApplyOnPass: Boolean,
        verifyCandidate: (suspend (BookSource) -> AiSourceVerification)?,
        onAutoApply: (suspend (BookSource) -> Result<BookSource>)?,
        service: AiBookSourceService,
    ) {
        val progressCb: (AiAssistantProgress) -> Unit = { prog ->
            updateTask(taskId) { cur ->
                if (!cur.isRunning) cur
                else cur.copy(
                    stageLabel = prog.stageLabel,
                    streamedChars = prog.streamedChars,
                    promptChars = if (prog.promptChars > 0) prog.promptChars else cur.promptChars,
                    completedSteps = prog.completedSteps,
                    tokenUsage = prog.tokenUsage ?: cur.tokenUsage,
                )
            }
        }
        try {
            val result = if (request.deepInspectAndVerify && verifyCandidate != null) {
                service.repairAndVerify(
                    request = request,
                    config = config,
                    verify = verifyCandidate,
                    onProgress = { round, isVerifying ->
                        updateTask(taskId) { cur ->
                            if (!cur.isRunning) cur
                            else cur.copy(
                                repairRound = round,
                                verifying = isVerifying,
                                stageLabel = if (isVerifying) "第 $round/3 轮 · 本地验证中" else "第 $round/3 轮 · AI 修复中",
                            )
                        }
                    },
                    onAssistantProgress = progressCb,
                )
            } else {
                service.fixBookSource(
                    request = request,
                    config = config,
                    onAssistantProgress = progressCb,
                )
            }

            result.onSuccess { fixResult ->
                var autoAppliedOk = false
                if (autoApplyOnPass &&
                    fixResult.hasChanges &&
                    (verifyCandidate == null || fixResult.verification == AiVerificationStatus.PASSED) &&
                    fixResult.patchedSource.bookSourceUrl == request.bookSource.bookSourceUrl &&
                    onAutoApply != null
                ) {
                    val savedRes = runCatching { onAutoApply(fixResult.patchedSource) }.getOrNull()
                    val saved = savedRes?.getOrNull()
                    if (saved != null) {
                        autoAppliedOk = true
                        _appliedEvents.tryEmit(
                            AiAppliedSourceEvent(
                                taskId = taskId,
                                origin = origin,
                                originalSourceUrl = request.bookSource.bookSourceUrl,
                                appliedSource = saved,
                                persistedToDb = origin != AiBackgroundTaskOrigin.EDIT,
                                redebug = origin == AiBackgroundTaskOrigin.DEBUG,
                                debugTarget = request.debugTarget,
                            )
                        )
                    }
                }
                updateTask(taskId) { cur ->
                    val usage = fixResult.tokenUsage ?: cur.tokenUsage
                    val usageSuffix = usage?.formatCompact()?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                    cur.copy(
                        status = AiBackgroundTaskStatus.COMPLETED,
                        finishedAtMs = systemCurrentTimeMillis(),
                        verifying = false,
                        autoApplied = autoAppliedOk,
                        tokenUsage = usage,
                        stageLabel = if (autoAppliedOk) {
                            "验证通过并已自动应用$usageSuffix"
                        } else if (fixResult.hasChanges) {
                            "完成 · 共 ${fixResult.diffs.size} 处改动$usageSuffix"
                        } else {
                            "完成 · 无改动建议$usageSuffix"
                        },
                        fixResult = fixResult,
                        errorMessage = null,
                        errorDiagnostics = null,
                    )
                }
            }.onFailure { err ->
                val diag = extractDiagnostics(err, config, fallbackStage = "AI 书源修复")
                updateTask(taskId) { cur ->
                    val usage = diag.tokenUsage ?: cur.tokenUsage
                    cur.copy(
                        status = AiBackgroundTaskStatus.FAILED,
                        finishedAtMs = systemCurrentTimeMillis(),
                        verifying = false,
                        tokenUsage = usage,
                        stageLabel = diag.stage.ifBlank { "AI 修复失败" },
                        errorMessage = diag.summary,
                        errorDiagnostics = diag.withCompletedSteps(cur.completedSteps).withTokenUsage(usage),
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val diag = extractDiagnostics(t, config, fallbackStage = "AI 书源修复")
            updateTask(taskId) { cur ->
                cur.copy(
                    status = AiBackgroundTaskStatus.FAILED,
                    finishedAtMs = systemCurrentTimeMillis(),
                    verifying = false,
                    stageLabel = diag.stage.ifBlank { "AI 修复失败" },
                    errorMessage = diag.summary,
                    errorDiagnostics = diag.withCompletedSteps(cur.completedSteps),
                )
            }
        } finally {
            synchronized(lock) {
                if (_activeTask.value?.id == taskId) {
                    activeJob = null
                }
            }
        }
    }

    private suspend fun executeGenerateTask(
        taskId: Long,
        request: AiBookSourceGenerateRequest,
        config: AiApiConfig,
        service: AiBookSourceService,
    ) {
        try {
            val result = service.generateBookSource(
                request = request,
                config = config,
                onProgress = { stages ->
                    val activeStage = stages.firstOrNull { it.status == AiStageStatus.RUNNING }
                        ?: stages.lastOrNull { it.status != AiStageStatus.PENDING }
                    val passedCount = stages.count { it.status == AiStageStatus.PASSED }
                    val label = activeStage?.detail?.takeIf { it.isNotBlank() }
                        ?: "生成中 ($passedCount/${stages.size})"
                    val completed = stages.filter {
                        it.status == AiStageStatus.PASSED || it.status == AiStageStatus.WARNING
                    }.map { st ->
                        val tag = if (st.status == AiStageStatus.PASSED) "通过" else "警告"
                        "${stageShortName(st.stage)}：$tag" + st.detail.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                    }
                    updateTask(taskId) { cur ->
                        if (!cur.isRunning) cur
                        else cur.copy(
                            generateStages = stages,
                            stageLabel = label,
                            completedSteps = completed,
                        )
                    }
                },
            )
            result.onSuccess { genResult ->
                updateTask(taskId) { cur ->
                    val usage = genResult.tokenUsage ?: cur.tokenUsage
                    val usageSuffix = usage?.formatCompact()?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
                    cur.copy(
                        status = AiBackgroundTaskStatus.COMPLETED,
                        finishedAtMs = systemCurrentTimeMillis(),
                        title = genResult.source.bookSourceName.ifBlank { cur.title },
                        sourceUrl = genResult.source.bookSourceUrl.ifBlank { cur.sourceUrl },
                        tokenUsage = usage,
                        generateStages = genResult.stages,
                        generateResult = genResult,
                        stageLabel = "生成完成 · ${genResult.passedStageCount}/${genResult.totalStageCount} 通过$usageSuffix",
                        errorMessage = null,
                        errorDiagnostics = null,
                    )
                }
            }.onFailure { err ->
                val diag = extractDiagnostics(err, config, fallbackStage = "AI 生成书源")
                updateTask(taskId) { cur ->
                    val sanitizedStages = cur.generateStages.map { st ->
                        if (st.status == AiStageStatus.RUNNING) st.copy(status = AiStageStatus.FAILED) else st
                    }
                    cur.copy(
                        status = AiBackgroundTaskStatus.FAILED,
                        finishedAtMs = systemCurrentTimeMillis(),
                        generateStages = sanitizedStages,
                        stageLabel = diag.stage.ifBlank { "AI 生成失败" },
                        errorMessage = diag.summary,
                        errorDiagnostics = diag.withCompletedSteps(cur.completedSteps),
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            val diag = extractDiagnostics(t, config, fallbackStage = "AI 生成书源")
            updateTask(taskId) { cur ->
                val sanitizedStages = cur.generateStages.map { st ->
                    if (st.status == AiStageStatus.RUNNING) st.copy(status = AiStageStatus.FAILED) else st
                }
                cur.copy(
                    status = AiBackgroundTaskStatus.FAILED,
                    finishedAtMs = systemCurrentTimeMillis(),
                    generateStages = sanitizedStages,
                    stageLabel = diag.stage.ifBlank { "AI 生成失败" },
                    errorMessage = diag.summary,
                    errorDiagnostics = diag.withCompletedSteps(cur.completedSteps),
                )
            }
        } finally {
            synchronized(lock) {
                if (_activeTask.value?.id == taskId) {
                    activeJob = null
                }
            }
        }
    }

    private fun extractDiagnostics(
        err: Throwable,
        config: AiApiConfig,
        fallbackStage: String,
    ): AiErrorDiagnostics {
        if (err is AiServiceException && err.diagnostics != null) {
            return err.diagnostics.withStageIfBlank(fallbackStage)
        }
        val safeMsg = OpenAiCompatClient.sanitizeErrorMessage(
            err.message?.takeIf { it.isNotBlank() } ?: "$fallbackStage 失败",
            config.apiKey,
        )
        return AiErrorDiagnostics(
            category = AiErrorCategory.UNKNOWN,
            stage = fallbackStage,
            summary = safeMsg,
            detail = OpenAiCompatClient.sanitizeErrorMessage("${err::class.simpleName ?: "Error"}: ${err.message.orEmpty()}", config.apiKey),
            model = config.model,
            endpoint = OpenAiCompatClient.sanitizeEndpointForDisplay(config.baseUrl, config.apiKey),
        )
    }

    private fun stageShortName(stage: AiGenerateStage): String = when (stage) {
        AiGenerateStage.HOME_ANALYSIS -> "1.首页分析"
        AiGenerateStage.SEARCH_RULE -> "2.搜索规则"
        AiGenerateStage.BOOK_INFO_RULE -> "3.详情规则"
        AiGenerateStage.TOC_RULE -> "4.目录规则"
        AiGenerateStage.CONTENT_RULE -> "5.正文规则"
    }

    private inline fun updateTask(taskId: Long, transform: (AiBackgroundTask) -> AiBackgroundTask) {
        synchronized(lock) {
            val cur = _activeTask.value ?: return
            if (cur.id != taskId) return
            _activeTask.value = transform(cur)
        }
    }

    private inline fun updateIfPresent(transform: (AiBackgroundTask) -> AiBackgroundTask) {
        synchronized(lock) {
            val cur = _activeTask.value ?: return
            _activeTask.value = transform(cur)
        }
    }
}
