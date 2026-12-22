package io.legado.app.ui.book.source

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.data.AppDbProviders
import io.legado.app.data.entities.BookSource
import io.legado.app.help.ai.AiAppliedSourceEvent
import io.legado.app.help.ai.AiBackgroundTask
import io.legado.app.help.ai.AiBackgroundTaskKind
import io.legado.app.help.ai.AiBackgroundTaskOrigin
import io.legado.app.help.ai.AiBackgroundTaskStatus
import io.legado.app.help.ai.AiBookSourceFixMode
import io.legado.app.help.ai.AiErrorCategory
import io.legado.app.help.ai.AiErrorDiagnostics
import io.legado.app.help.ai.AiTaskManager
import io.legado.app.help.ai.verifyAiSource
import io.legado.app.help.config.SourceConfig
import io.legado.app.help.coroutine.IoDispatcher
import io.legado.app.help.source.SourceHelp
import io.legado.app.help.source.clearExploreKindsCache
import io.legado.app.help.toast.Toasters
import io.legado.app.model.SharedJsScope
import io.legado.app.ui.compose.theme.AppTheme
import io.legado.app.ui.compose.theme.AppTheme.DesignTokens
import io.legado.app.ui.compose.theme.LocalEInk
import io.legado.app.ui.root.AppNavigator
import io.legado.app.ui.root.AppRoute
import io.legado.app.ui.root.RouteResults
import io.legado.app.utils.systemCurrentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import legado.ui.generated.resources.Res
import legado.ui.generated.resources.ai_bg_bubble_completed
import legado.ui.generated.resources.ai_bg_bubble_failed
import legado.ui.generated.resources.ai_bg_bubble_running_fix
import legado.ui.generated.resources.ai_bg_bubble_running_gen
import legado.ui.generated.resources.ai_bg_toast_done_fix
import legado.ui.generated.resources.ai_bg_toast_done_gen
import legado.ui.generated.resources.ai_bg_toast_failed
import legado.ui.generated.resources.ai_diag_category_config
import legado.ui.generated.resources.ai_diag_category_connect
import legado.ui.generated.resources.ai_diag_category_dns
import legado.ui.generated.resources.ai_diag_category_http
import legado.ui.generated.resources.ai_diag_category_model_timeout
import legado.ui.generated.resources.ai_diag_category_parse
import legado.ui.generated.resources.ai_diag_category_site_timeout
import legado.ui.generated.resources.ai_diag_category_tls
import legado.ui.generated.resources.ai_diag_category_unknown
import legado.ui.generated.resources.ai_diag_completed_steps
import legado.ui.generated.resources.ai_diag_detail_collapse
import legado.ui.generated.resources.ai_diag_detail_expand
import legado.ui.generated.resources.ai_diag_stage
import legado.ui.generated.resources.ai_diag_suggestion
import legado.ui.generated.resources.ai_source_fix_applied_debug
import legado.ui.generated.resources.ai_source_fix_apply_failed
import legado.ui.generated.resources.ai_source_gen_save_failed
import legado.ui.generated.resources.ai_source_gen_saved_toast
import legado.ui.generated.resources.ic_ai_sparkle
import legado.ui.generated.resources.ic_baseline_close
import legado.ui.generated.resources.non_null_name_url
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/**
 * 全平台共享的 App 内 AI 后台悬浮气泡与展开宿主页（挂在 [io.legado.app.ui.root.LegadoApp] 根部）。
 *
 * - 纯 App 内实现，Android / Desktop / iOS / OHOS 行为完全一致，不依赖系统悬浮窗或通知权限。
 * - 收起为气泡后可自由拖动并自动贴靠左右边缘；点击即可从 App 任意页面恢复审阅或查看报错。
 */
@Composable
fun AiBackgroundTaskOverlay(
    navigator: AppNavigator,
) {
    val task by AiTaskManager.activeTask.collectAsState()
    val currentTask = task ?: return
    val scope = rememberCoroutineScope()
    var persisting by remember(currentTask.id) { mutableStateOf(false) }

    val strNonNullNameUrl = stringResource(Res.string.non_null_name_url)
    val strAppliedToast = stringResource(Res.string.ai_source_fix_applied_debug)
    val strApplyFailedTemplate = stringResource(Res.string.ai_source_fix_apply_failed)
    val strGenSavedTemplate = stringResource(Res.string.ai_source_gen_saved_toast)
    val strGenSaveFailedTemplate = stringResource(Res.string.ai_source_gen_save_failed)
    val strToastDoneFix = stringResource(Res.string.ai_bg_toast_done_fix)
    val strToastDoneGen = stringResource(Res.string.ai_bg_toast_done_gen)
    val strToastFailed = stringResource(Res.string.ai_bg_toast_failed)

    // 后台气泡模式下任务完成或报错时给出 App 内 Toast 提醒，方便看书时第一时间知晓
    var notifiedTaskId by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(currentTask.id, currentTask.status, currentTask.minimized) {
        if (!currentTask.minimized || currentTask.isRunning || notifiedTaskId == currentTask.id) return@LaunchedEffect
        notifiedTaskId = currentTask.id
        val msg = when (currentTask.status) {
            AiBackgroundTaskStatus.COMPLETED -> {
                val summary = currentTask.stageLabel.ifBlank { currentTask.title }
                if (currentTask.kind == AiBackgroundTaskKind.GENERATE) {
                    strToastDoneGen.replace("%1\$s", summary)
                } else {
                    strToastDoneFix.replace("%1\$s", summary)
                }
            }
            AiBackgroundTaskStatus.FAILED -> {
                val errBrief = (currentTask.errorMessage ?: currentTask.title).take(40)
                strToastFailed.replace("%1\$s", errBrief)
            }
            AiBackgroundTaskStatus.RUNNING -> null
        }
        if (!msg.isNullOrBlank()) {
            Toasters.get().toast(msg)
        }
    }

    fun persistFromOverlay(
        taskSnapshot: AiBackgroundTask,
        source: BookSource,
        openEdit: Boolean,
        redebug: Boolean,
    ) {
        if (persisting) return
        persisting = true
        scope.launch {
            try {
                val saved = withContext(IoDispatcher) {
                    persistAiBookSource(
                        originalUrl = taskSnapshot.sourceUrl.takeIf { taskSnapshot.kind == AiBackgroundTaskKind.FIX },
                        updated = source,
                        nonNullNameUrlMessage = strNonNullNameUrl,
                    )
                }
                AiTaskManager.notifyApplied(
                    AiAppliedSourceEvent(
                        taskId = taskSnapshot.id,
                        origin = taskSnapshot.origin,
                        originalSourceUrl = taskSnapshot.sourceUrl,
                        appliedSource = saved,
                        persistedToDb = true,
                        redebug = redebug,
                        debugTarget = taskSnapshot.fixRequest?.debugTarget,
                    )
                )
                AiTaskManager.dismissTask(taskSnapshot.id)
                if (taskSnapshot.kind == AiBackgroundTaskKind.GENERATE) {
                    Toasters.get().toast(
                        strGenSavedTemplate.replace("%1\$s", saved.bookSourceName.ifBlank { saved.bookSourceUrl }),
                    )
                } else {
                    Toasters.get().toast(strAppliedToast)
                }
                if (openEdit) {
                    val topRoute = navigator.backStack.value.lastOrNull()?.route
                    if (topRoute !is AppRoute.BookSourceEdit || topRoute.sourceUrl != saved.bookSourceUrl) {
                        navigator.push(
                            AppRoute.BookSourceEdit(saved.bookSourceUrl),
                            RouteResults.BOOK_SOURCE_EDIT,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                val tpl = if (taskSnapshot.kind == AiBackgroundTaskKind.GENERATE) {
                    strGenSaveFailedTemplate
                } else {
                    strApplyFailedTemplate
                }
                Toasters.get().toast(tpl.replace("%1\$s", err.message.orEmpty()))
            } finally {
                persisting = false
            }
        }
    }

    if (currentTask.minimized) {
        AiFloatingTaskBubble(
            task = currentTask,
            onExpand = { AiTaskManager.expandInOverlay() },
            onDismiss = { AiTaskManager.dismissTask(currentTask.id) },
        )
    } else if (currentTask.overlayExpanded) {
        when (currentTask.kind) {
            AiBackgroundTaskKind.FIX -> {
                val req = currentTask.fixRequest
                if (req != null) {
                    AiBookSourceFixDialog(
                        bookSource = req.bookSource,
                        mode = req.mode,
                        debugLogs = req.debugLogs,
                        capturedSources = req.capturedSources,
                        debugTarget = req.debugTarget,
                        attachedTaskId = currentTask.id,
                        origin = currentTask.origin,
                        hostedInOverlay = true,
                        verifyCandidate = if (req.mode == AiBookSourceFixMode.DEBUG_FIX) {
                            { candidate ->
                                req.debugTarget?.let { verifyAiSource(candidate, it) }
                                    ?: verifyAiSource(candidate, candidate.searchRule.checkKeyWord.orEmpty())
                            }
                        } else {
                            null
                        },
                        applying = persisting,
                        onApply = { patched ->
                            persistFromOverlay(currentTask, patched, openEdit = false, redebug = false)
                        },
                        onApplyAndRedebug = if (currentTask.origin == AiBackgroundTaskOrigin.DEBUG) {
                            { patched ->
                                persistFromOverlay(currentTask, patched, openEdit = false, redebug = true)
                            }
                        } else {
                            null
                        },
                        onDismiss = {
                            if (currentTask.isRunning) {
                                AiTaskManager.minimize()
                            } else {
                                AiTaskManager.dismissTask(currentTask.id)
                            }
                        },
                    )
                }
            }

            AiBackgroundTaskKind.GENERATE -> {
                val req = currentTask.generateRequest
                if (req != null) {
                    AiBookSourceGenerateDialog(
                        initialUrl = req.siteUrl,
                        attachedTaskId = currentTask.id,
                        origin = currentTask.origin,
                        hostedInOverlay = true,
                        saving = persisting,
                        onSaveAndClose = { generated ->
                            persistFromOverlay(currentTask, generated, openEdit = false, redebug = false)
                        },
                        onSaveAndEdit = { generated ->
                            persistFromOverlay(currentTask, generated, openEdit = true, redebug = false)
                        },
                        onDismiss = {
                            if (currentTask.isRunning) {
                                AiTaskManager.minimize()
                            } else {
                                AiTaskManager.dismissTask(currentTask.id)
                            }
                        },
                    )
                }
            }
        }
    }
}

private suspend fun persistAiBookSource(
    originalUrl: String?,
    updated: BookSource,
    nonNullNameUrlMessage: String,
): BookSource {
    if (updated.bookSourceUrl.isBlank() || updated.bookSourceName.isBlank()) {
        throw IllegalArgumentException(nonNullNameUrlMessage)
    }
    val appDb = AppDbProviders.get()
    val oldUrl = originalUrl?.takeIf { it.isNotBlank() }
    val existingTarget = appDb.bookSourceDao.getBookSource(updated.bookSourceUrl)
    val existingOld = oldUrl?.takeIf { it != updated.bookSourceUrl }?.let { appDb.bookSourceDao.getBookSource(it) }
    val toSave = updated.copy(
        customOrder = existingTarget?.customOrder ?: existingOld?.customOrder ?: updated.customOrder,
        lastUpdateTime = systemCurrentTimeMillis(),
    )
    if (existingOld != null) {
        SourceHelp.deleteBookSource(existingOld.bookSourceUrl)
    } else if (existingTarget != null) {
        if (existingTarget.exploreUrl != toSave.exploreUrl) {
            existingTarget.clearExploreKindsCache()
        }
        if (existingTarget.jsLib != toSave.jsLib) {
            SharedJsScope.remove(existingTarget.jsLib)
        }
        SourceConfig.removeSource(existingTarget.bookSourceUrl)
    }
    appDb.bookSourceDao.insert(toSave)
    SourceHelp.evict(toSave.bookSourceUrl)
    return toSave
}

@Composable
private fun AiFloatingTaskBubble(
    task: AiBackgroundTask,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val density = LocalDensity.current

    var nowMs by remember(task.id) { mutableLongStateOf(systemCurrentTimeMillis()) }
    LaunchedEffect(task.id, task.status) {
        if (task.isRunning) {
            while (true) {
                nowMs = systemCurrentTimeMillis()
                delay(1_000L)
            }
        } else {
            nowMs = task.finishedAtMs ?: systemCurrentTimeMillis()
        }
    }
    val elapsedSec = (((task.finishedAtMs ?: nowMs) - task.startedAtMs).coerceAtLeast(0L) / 1_000L)

    val accentColor = when (task.status) {
        AiBackgroundTaskStatus.RUNNING -> colors.accent
        AiBackgroundTaskStatus.COMPLETED -> colors.success
        AiBackgroundTaskStatus.FAILED -> colors.error
    }
    val bgColor = if (eInk) colors.surface else colors.surfaceCard
    val borderColor = if (eInk) accentColor else accentColor.copy(alpha = 0.55f)
    val pillShape = RoundedCornerShape(999.dp)

    val statusText = when (task.status) {
        AiBackgroundTaskStatus.RUNNING -> {
            val base = if (task.kind == AiBackgroundTaskKind.GENERATE) {
                val done = task.generateStages.count {
                    it.status.name == "PASSED" || it.status.name == "WARNING"
                }
                stringResource(Res.string.ai_bg_bubble_running_gen, done, task.generateStages.size.coerceAtLeast(5))
            } else {
                task.stageLabel
                    .substringAfter(" · ", missingDelimiterValue = task.stageLabel)
                    .trim()
                    .ifBlank { stringResource(Res.string.ai_bg_bubble_running_fix) }
            }
            buildString {
                append(base)
                append(" · ")
                append(elapsedSec)
                append("s")
                if (task.streamedChars > 0) {
                    append(" · ")
                    append(task.streamedChars)
                    append("字")
                }
            }
        }

        AiBackgroundTaskStatus.COMPLETED -> {
            task.stageLabel.takeIf { it.isNotBlank() } ?: stringResource(Res.string.ai_bg_bubble_completed)
        }

        AiBackgroundTaskStatus.FAILED -> {
            stringResource(Res.string.ai_bg_bubble_failed)
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) {
        val marginPx = with(density) { 12.dp.toPx() }
        val bottomDefaultMarginPx = with(density) { 88.dp.toPx() }
        val containerW = constraints.maxWidth.toFloat()
        val containerH = constraints.maxHeight.toFloat()

        var bubbleSize by remember { mutableStateOf(IntSize.Zero) }
        var initialized by remember { mutableStateOf(false) }
        var offsetX by remember { mutableFloatStateOf(0f) }
        var offsetY by remember { mutableFloatStateOf(0f) }

        val maxX = (containerW - bubbleSize.width - marginPx).coerceAtLeast(marginPx)
        val maxY = (containerH - bubbleSize.height - marginPx).coerceAtLeast(marginPx)

        LaunchedEffect(containerW, containerH, bubbleSize) {
            if (bubbleSize.width > 0 && bubbleSize.height > 0) {
                if (!initialized) {
                    offsetX = maxX
                    offsetY = (containerH - bubbleSize.height - bottomDefaultMarginPx).coerceIn(marginPx, maxY)
                    initialized = true
                } else {
                    offsetX = offsetX.coerceIn(marginPx, maxX)
                    offsetY = offsetY.coerceIn(marginPx, maxY)
                }
            }
        }

        val modifier = Modifier
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
            .onSizeChanged { bubbleSize = it }
            .pointerInput(containerW, containerH, bubbleSize) {
                detectDragGestures(
                    onDragEnd = {
                        // 松手后自动贴靠较近的左右边缘，不挡阅读区中央
                        val centerX = offsetX + bubbleSize.width / 2f
                        offsetX = if (centerX < containerW / 2f) marginPx else maxX
                        offsetY = offsetY.coerceIn(marginPx, maxY)
                    },
                ) { change, dragAmount ->
                    change.consume()
                    offsetX = (offsetX + dragAmount.x).coerceIn(marginPx, maxX)
                    offsetY = (offsetY + dragAmount.y).coerceIn(marginPx, maxY)
                }
            }
            .then(
                if (eInk) Modifier else Modifier.shadow(6.dp, pillShape, clip = false)
            )
            .clip(pillShape)
            .background(bgColor)
            .border(DesignTokens.strokeThin, borderColor, pillShape)
            .clickable(role = Role.Button, onClick = onExpand)
            .widthIn(min = 148.dp, max = 250.dp)
            .padding(horizontal = 12.dp, vertical = 9.dp)

        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (task.isRunning) {
                CircularProgressIndicator(
                    color = accentColor,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(if (eInk) Color.Transparent else accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_ai_sparkle),
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = task.title,
                    color = colors.headingText,
                    fontSize = 12.5.sp,
                    fontWeight = DesignTokens.headingWeight,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = statusText,
                    color = if (task.isRunning) colors.secondaryText else accentColor,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (!task.isRunning) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_baseline_close),
                        contentDescription = null,
                        tint = colors.summaryText,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
    }
}

/**
 * 共享结构化错误诊断卡片（替代笼统的「请求超时: timeout」，清晰展示阶段、错因分类、耗时、Prompt 大小、已完成步骤与建议）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiErrorDiagnosticsCard(
    title: String,
    errorMessage: String,
    diagnostics: AiErrorDiagnostics?,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val shape = DesignTokens.shapeDefault
    val bgColor = if (eInk) Color.Transparent else colors.error.copy(alpha = 0.08f)
    val borderColor = if (eInk) colors.error else colors.error.copy(alpha = 0.35f)
    var detailExpanded by remember(errorMessage, diagnostics) { mutableStateOf(false) }

    val categoryLabel = diagnostics?.category?.let { category ->
        stringResource(
            when (category) {
                AiErrorCategory.CONFIG_INVALID -> Res.string.ai_diag_category_config
                AiErrorCategory.DNS_FAILED -> Res.string.ai_diag_category_dns
                AiErrorCategory.CONNECT_FAILED -> Res.string.ai_diag_category_connect
                AiErrorCategory.TLS_FAILED -> Res.string.ai_diag_category_tls
                AiErrorCategory.MODEL_TIMEOUT -> Res.string.ai_diag_category_model_timeout
                AiErrorCategory.SITE_FETCH_TIMEOUT -> Res.string.ai_diag_category_site_timeout
                AiErrorCategory.HTTP_ERROR -> Res.string.ai_diag_category_http
                AiErrorCategory.PARSE_ERROR -> Res.string.ai_diag_category_parse
                AiErrorCategory.UNKNOWN -> Res.string.ai_diag_category_unknown
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .border(DesignTokens.strokeThin, borderColor, shape)
            .padding(DesignTokens.spacingMd),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                color = colors.error,
                fontSize = 14.sp,
                fontWeight = DesignTokens.headingWeight,
            )
            if (!categoryLabel.isNullOrBlank()) {
                Text(
                    text = categoryLabel,
                    color = colors.error,
                    fontSize = 11.5.sp,
                    fontWeight = DesignTokens.headingWeight,
                    modifier = Modifier
                        .clip(DesignTokens.shapeTag)
                        .background(if (eInk) Color.Transparent else colors.error.copy(alpha = 0.14f))
                        .border(DesignTokens.strokeThin, borderColor, DesignTokens.shapeTag)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }

        if (diagnostics != null && diagnostics.stage.isNotBlank()) {
            Text(
                text = stringResource(Res.string.ai_diag_stage, diagnostics.stage),
                color = colors.headingText,
                fontSize = 12.5.sp,
                fontWeight = DesignTokens.headingWeight,
            )
        }

        SelectionContainer {
            Text(
                text = diagnostics?.summary?.takeIf { it.isNotBlank() } ?: errorMessage,
                color = colors.primaryText,
                fontSize = 13.sp,
                lineHeight = 19.sp,
            )
        }

        if (diagnostics != null) {
            val metaItems = buildList {
                if (diagnostics.model.isNotBlank()) add("模型: ${diagnostics.model}")
                if (diagnostics.elapsedMs > 0L) add("耗时: ${formatElapsedBrief(diagnostics.elapsedMs)}")
                if (diagnostics.promptChars > 0) add("输入: ${formatCompactChars(diagnostics.promptChars)}")
                if (diagnostics.streamedChars > 0) add("已收: ${diagnostics.streamedChars}字")
                diagnostics.tokenUsage?.takeIf { it.hasData }?.let { add("Token: ${it.formatCompact()}") }
                diagnostics.httpCode?.let { add("HTTP $it") }
            }
            if (metaItems.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    metaItems.forEach { chip ->
                        Text(
                            text = chip,
                            color = colors.secondaryText,
                            fontSize = 11.5.sp,
                            fontFamily = DesignTokens.monoFamily,
                            modifier = Modifier
                                .clip(DesignTokens.shapeTag)
                                .background(if (eInk) Color.Transparent else colors.surfaceCard)
                                .border(DesignTokens.strokeThin, colors.border, DesignTokens.shapeTag)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            if (diagnostics.suggestion.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(DesignTokens.shapeTag)
                        .background(if (eInk) Color.Transparent else colors.surfaceCard)
                        .border(DesignTokens.strokeThin, colors.border, DesignTokens.shapeTag)
                        .padding(DesignTokens.spacingDefault),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.ai_diag_suggestion),
                        color = colors.accent,
                        fontSize = 12.sp,
                        fontWeight = DesignTokens.headingWeight,
                    )
                    Text(
                        text = diagnostics.suggestion,
                        color = colors.primaryText,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                    )
                }
            }

            if (diagnostics.completedSteps.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = stringResource(Res.string.ai_diag_completed_steps),
                        color = colors.secondaryText,
                        fontSize = 12.sp,
                        fontWeight = DesignTokens.headingWeight,
                    )
                    diagnostics.completedSteps.forEach { step ->
                        Text(
                            text = "• $step",
                            color = colors.secondaryText,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                        )
                    }
                }
            }

            val rawDetail = buildString {
                if (diagnostics.endpoint.isNotBlank()) appendLine("Endpoint: ${diagnostics.endpoint}")
                if (diagnostics.detail.isNotBlank()) append(diagnostics.detail)
            }.trim()
            if (rawDetail.isNotBlank()) {
                Text(
                    text = stringResource(
                        if (detailExpanded) Res.string.ai_diag_detail_collapse else Res.string.ai_diag_detail_expand
                    ),
                    color = colors.accent,
                    fontSize = 12.sp,
                    fontWeight = DesignTokens.headingWeight,
                    modifier = Modifier
                        .clickable { detailExpanded = !detailExpanded }
                        .padding(vertical = 2.dp),
                )
                if (detailExpanded) {
                    SelectionContainer {
                        Text(
                            text = rawDetail,
                            color = colors.summaryText,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            fontFamily = DesignTokens.monoFamily,
                        )
                    }
                }
            }
        }
    }
}

private fun formatElapsedBrief(ms: Long): String {
    return if (ms < 1_000L) "${ms}ms" else "${(ms + 500L) / 1_000L}s"
}

private fun formatCompactChars(chars: Int): String {
    return if (chars >= 10_000) "${chars / 1_000}k字" else "${chars}字"
}
