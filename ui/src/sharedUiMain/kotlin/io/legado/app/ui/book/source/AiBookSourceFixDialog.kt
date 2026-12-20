package io.legado.app.ui.book.source

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.data.entities.BookSource
import io.legado.app.help.ai.AiApiConfig
import io.legado.app.help.ai.AiBookSourceFieldDiff
import io.legado.app.help.ai.AiBookSourceFixMode
import io.legado.app.help.ai.AiBookSourceFixRequest
import io.legado.app.help.ai.AiBookSourceFixResult
import io.legado.app.help.ai.AiBookSourceService
import io.legado.app.help.ai.AiCapturedSourceKeys
import io.legado.app.help.ai.AiConfigStore
import io.legado.app.help.ai.AiDiffChangeType
import io.legado.app.help.ai.AiSourceVerification
import io.legado.app.help.ai.AiVerificationStatus
import io.legado.app.help.coroutine.IoDispatcher
import io.legado.app.help.coroutine.mainDispatcher
import io.legado.app.ui.compose.component.AppDialogScaffold
import io.legado.app.ui.compose.component.AppDialogSizes
import io.legado.app.ui.compose.component.AppOutlinedButton
import io.legado.app.ui.compose.component.AppSwitch
import io.legado.app.ui.compose.component.AppTextButton
import io.legado.app.ui.compose.component.AppTextField
import io.legado.app.ui.compose.component.StrokeTextChip
import io.legado.app.ui.compose.theme.AppTheme
import io.legado.app.ui.compose.theme.AppTheme.DesignTokens
import io.legado.app.ui.compose.theme.LocalEInk
import io.legado.app.ui.config.AiApiConfigDialog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import legado.ui.generated.resources.Res
import legado.ui.generated.resources.ai_api_config_configured_summary
import legado.ui.generated.resources.ai_api_config_unconfigured
import legado.ui.generated.resources.ai_api_preset_custom
import legado.ui.generated.resources.ai_source_assist_title
import legado.ui.generated.resources.ai_source_fix_apply
import legado.ui.generated.resources.ai_source_fix_apply_and_redebug
import legado.ui.generated.resources.ai_source_fix_auto_apply
import legado.ui.generated.resources.ai_source_fix_round
import legado.ui.generated.resources.ai_source_fix_verifying
import legado.ui.generated.resources.ai_source_fix_cancel_request
import legado.ui.generated.resources.ai_source_fix_chip_book_info
import legado.ui.generated.resources.ai_source_fix_chip_content_ads
import legado.ui.generated.resources.ai_source_fix_chip_content_empty
import legado.ui.generated.resources.ai_source_fix_chip_explore
import legado.ui.generated.resources.ai_source_fix_chip_login
import legado.ui.generated.resources.ai_source_fix_chip_login_form
import legado.ui.generated.resources.ai_source_fix_chip_search_empty
import legado.ui.generated.resources.ai_source_fix_chip_toc
import legado.ui.generated.resources.ai_source_fix_config_btn
import legado.ui.generated.resources.ai_source_fix_context_captured
import legado.ui.generated.resources.ai_source_fix_context_edit_tip
import legado.ui.generated.resources.ai_source_fix_context_logs
import legado.ui.generated.resources.ai_source_fix_context_no_logs
import legado.ui.generated.resources.ai_source_fix_context_source_unnamed
import legado.ui.generated.resources.ai_source_fix_context_title
import legado.ui.generated.resources.ai_source_fix_diff_added
import legado.ui.generated.resources.ai_source_fix_diff_after
import legado.ui.generated.resources.ai_source_fix_diff_before
import legado.ui.generated.resources.ai_source_fix_diff_empty
import legado.ui.generated.resources.ai_source_fix_diff_modified
import legado.ui.generated.resources.ai_source_fix_diff_removed
import legado.ui.generated.resources.ai_source_fix_diffs_title
import legado.ui.generated.resources.ai_source_fix_failed
import legado.ui.generated.resources.ai_source_fix_instruction_label
import legado.ui.generated.resources.ai_source_fix_instruction_placeholder
import legado.ui.generated.resources.ai_source_fix_latency
import legado.ui.generated.resources.ai_source_fix_no_changes
import legado.ui.generated.resources.ai_source_fix_not_configured_desc
import legado.ui.generated.resources.ai_source_fix_not_configured_title
import legado.ui.generated.resources.ai_source_fix_open_config
import legado.ui.generated.resources.ai_source_fix_quick_chips_label
import legado.ui.generated.resources.ai_source_fix_reask
import legado.ui.generated.resources.ai_source_fix_retry
import legado.ui.generated.resources.ai_source_fix_running
import legado.ui.generated.resources.ai_source_fix_running_edit
import legado.ui.generated.resources.ai_source_fix_src_book
import legado.ui.generated.resources.ai_source_fix_src_content
import legado.ui.generated.resources.ai_source_fix_src_review
import legado.ui.generated.resources.ai_source_fix_src_search
import legado.ui.generated.resources.ai_source_fix_src_toc
import legado.ui.generated.resources.ai_source_fix_start
import legado.ui.generated.resources.ai_source_fix_summary_title
import legado.ui.generated.resources.ai_source_fix_title
import legado.ui.generated.resources.ai_source_fix_warnings_title
import legado.ui.generated.resources.cancel
import legado.ui.generated.resources.ic_ai_sparkle
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private sealed interface AiFixPhase {
    data object Input : AiFixPhase
    data object Loading : AiFixPhase
    data class Error(val message: String) : AiFixPhase
    data class Review(val result: AiBookSourceFixResult) : AiFixPhase
}

/**
 * 可复用书源 AI 修复与改动审阅对话框（供调试页与编辑页共用）。
 *
 * 交互流程（调试模式可自动应用并复测，编辑模式审阅后回填）：
 * 1. 未配置 AI API Key 时内联提示，并可直接打开 [AiApiConfigDialog] 填写，不丢失当前调试/编辑会话。
 * 2. 输入阶段展示本次发送给 AI 的上下文摘要（书源名/URL；调试模式下附带日志行数与已抓包阶段）、
 *    快捷问题标签与可选补充说明，点击「开始 AI 修复」发起单次请求（支持取消）。
 * 3. 调试模式默认在草稿上执行多轮修复与验证，通过后自动保存并重新调试。关闭开关、验证未通过或地址变更时，展示逐字段差异供用户确认。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiBookSourceFixDialog(
    bookSource: BookSource,
    mode: AiBookSourceFixMode,
    debugLogs: List<String> = emptyList(),
    capturedSources: Map<String, String> = emptyMap(),
    applying: Boolean = false,
    onApply: (BookSource) -> Unit,
    onApplyAndRedebug: ((BookSource) -> Unit)? = null,
    verifyCandidate: (suspend (BookSource) -> AiSourceVerification)? = null,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val scope = rememberCoroutineScope()

    var config by remember { mutableStateOf(AiConfigStore.load()) }
    var showApiConfig by remember { mutableStateOf(false) }
    var instruction by remember { mutableStateOf("") }
    var autoApply by remember { mutableStateOf(mode == AiBookSourceFixMode.DEBUG_FIX && onApplyAndRedebug != null) }
    var phase by remember { mutableStateOf<AiFixPhase>(AiFixPhase.Input) }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var requestRunId by remember { mutableLongStateOf(0L) }
    var repairRound by remember { mutableStateOf(0) }
    var verifying by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            requestRunId++
            activeJob?.cancel()
            activeJob = null
        }
    }

    val title = stringResource(
        if (mode == AiBookSourceFixMode.DEBUG_FIX) {
            Res.string.ai_source_fix_title
        } else {
            Res.string.ai_source_assist_title
        }
    )
    val customPresetLabel = stringResource(Res.string.ai_api_preset_custom)
    val subtitle = if (!config.isConfigured) {
        stringResource(Res.string.ai_api_config_unconfigured)
    } else {
        val preset = AiConfigStore.matchPreset(config.baseUrl)
        val providerLabel = if (preset.isCustom) customPresetLabel else preset.name
        stringResource(Res.string.ai_api_config_configured_summary, providerLabel, config.model)
    }

    val fallbackError = stringResource(Res.string.ai_source_fix_failed)

    val dismissSafely: () -> Unit = {
        if (!applying) {
            requestRunId++
            activeJob?.cancel()
            activeJob = null
            onDismiss()
        }
    }

    val startFix: () -> Unit = {
        val currentConfig = AiConfigStore.load()
        config = currentConfig
        if (!currentConfig.isConfigured) {
            showApiConfig = true
        } else {
            val runId = ++requestRunId
            activeJob?.cancel()
            phase = AiFixPhase.Loading
            repairRound = 0
            verifying = false
            val applyAfterRepair = autoApply
            val request = AiBookSourceFixRequest(
                bookSource = bookSource,
                mode = mode,
                userInstruction = instruction.trim(),
                debugLogs = debugLogs,
                capturedSources = capturedSources,
            )
            activeJob = scope.launch {
                try {
                    val result = withContext(IoDispatcher) {
                        if (applyAfterRepair && verifyCandidate != null) {
                            AiBookSourceService.default.repairAndVerify(request, currentConfig, verifyCandidate) { round, isVerifying ->
                                withContext(mainDispatcher) {
                                    if (requestRunId == runId) {
                                        repairRound = round
                                        verifying = isVerifying
                                    }
                                }
                            }
                        } else {
                            AiBookSourceService.default.fixBookSource(request, currentConfig)
                        }
                    }
                    if (requestRunId == runId) {
                        result.onSuccess { fixResult ->
                            phase = AiFixPhase.Review(fixResult)
                            // 草稿调试通过后自动保存；变更书源主键时仍展示 Diff。
                            if (applyAfterRepair && fixResult.hasChanges &&
                                (verifyCandidate == null || fixResult.verification == AiVerificationStatus.PASSED) &&
                                fixResult.patchedSource.bookSourceUrl == bookSource.bookSourceUrl
                            ) {
                                onApplyAndRedebug?.invoke(fixResult.patchedSource)
                            }
                        }.onFailure { err ->
                            val msg = err.message?.takeIf { it.isNotBlank() } ?: fallbackError
                            phase = AiFixPhase.Error(msg)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } finally {
                    if (requestRunId == runId) {
                        activeJob = null
                    }
                }
            }
        }
    }

    val isLoading = phase is AiFixPhase.Loading
    val isBusy = isLoading || applying

    AppDialogScaffold(
        onDismissRequest = dismissSafely,
        title = title,
        subtitle = subtitle,
        properties = AppDialogSizes.properties(
            dismissOnBackPress = !applying,
            dismissOnClickOutside = !isBusy,
        ),
        contentPadding = PaddingValues(0.dp),
        titleActions = {
            AppTextButton(
                text = stringResource(Res.string.ai_source_fix_config_btn),
                enabled = !isBusy,
                onClick = { showApiConfig = true },
            )
        },
        bottomBar = {
            when (val current = phase) {
                AiFixPhase.Input -> {
                    AppTextButton(
                        text = stringResource(Res.string.cancel),
                        color = colors.secondaryText,
                        onClick = dismissSafely,
                    )
                    AppTextButton(
                        text = stringResource(Res.string.ai_source_fix_start),
                        enabled = config.isConfigured,
                        onClick = startFix,
                    )
                }

                AiFixPhase.Loading -> {
                    AppTextButton(
                        text = stringResource(Res.string.ai_source_fix_cancel_request),
                        color = colors.secondaryText,
                        onClick = {
                            requestRunId++
                            activeJob?.cancel()
                            activeJob = null
                            phase = AiFixPhase.Input
                        },
                    )
                }

                is AiFixPhase.Error -> {
                    AppTextButton(
                        text = stringResource(Res.string.ai_source_fix_reask),
                        color = colors.secondaryText,
                        onClick = { phase = AiFixPhase.Input },
                    )
                    Spacer(Modifier.weight(1f))
                    AppTextButton(
                        text = stringResource(Res.string.cancel),
                        color = colors.secondaryText,
                        onClick = dismissSafely,
                    )
                    AppTextButton(
                        text = stringResource(Res.string.ai_source_fix_retry),
                        onClick = startFix,
                    )
                }

                is AiFixPhase.Review -> {
                    val result = current.result
                    if (!result.hasChanges) {
                        AppTextButton(
                            text = stringResource(Res.string.cancel),
                            color = colors.secondaryText,
                            enabled = !applying,
                            onClick = dismissSafely,
                        )
                        AppTextButton(
                            text = stringResource(Res.string.ai_source_fix_reask),
                            enabled = !applying,
                            onClick = { phase = AiFixPhase.Input },
                        )
                    } else if (mode == AiBookSourceFixMode.DEBUG_FIX && onApplyAndRedebug != null) {
                        AppTextButton(
                            text = stringResource(Res.string.cancel),
                            color = colors.secondaryText,
                            enabled = !applying,
                            onClick = dismissSafely,
                        )
                        AppTextButton(
                            text = stringResource(Res.string.ai_source_fix_apply),
                            color = colors.primaryText,
                            enabled = !applying,
                            onClick = { onApply(result.patchedSource) },
                        )
                        AppTextButton(
                            text = stringResource(Res.string.ai_source_fix_apply_and_redebug),
                            enabled = !applying,
                            onClick = { onApplyAndRedebug(result.patchedSource) },
                        )
                    } else {
                        AppTextButton(
                            text = stringResource(Res.string.ai_source_fix_reask),
                            color = colors.secondaryText,
                            enabled = !applying,
                            onClick = { phase = AiFixPhase.Input },
                        )
                        Spacer(Modifier.weight(1f))
                        AppTextButton(
                            text = stringResource(Res.string.cancel),
                            color = colors.secondaryText,
                            enabled = !applying,
                            onClick = dismissSafely,
                        )
                        AppTextButton(
                            text = stringResource(Res.string.ai_source_fix_apply),
                            enabled = !applying,
                            onClick = { onApply(result.patchedSource) },
                        )
                    }
                }
            }
        },
    ) {
        when (val current = phase) {
            AiFixPhase.Input -> {
                InputPhaseContent(
                    bookSource = bookSource,
                    mode = mode,
                    config = config,
                    debugLogs = debugLogs,
                    capturedSources = capturedSources,
                    instruction = instruction,
                    onInstructionChange = { instruction = it },
                    autoApply = autoApply.takeIf { mode == AiBookSourceFixMode.DEBUG_FIX && onApplyAndRedebug != null },
                    onAutoApplyChange = { autoApply = it },
                    onOpenConfig = { showApiConfig = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                )
            }

            AiFixPhase.Loading -> {
                LoadingPhaseContent(
                    mode = mode,
                    model = config.model,
                    repairRound = repairRound,
                    verifying = verifying,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            is AiFixPhase.Error -> {
                ErrorPhaseContent(
                    errorMessage = current.message,
                    onOpenConfig = { showApiConfig = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                )
            }

            is AiFixPhase.Review -> {
                ReviewPhaseContent(
                    result = current.result,
                    showInlineReask = mode == AiBookSourceFixMode.DEBUG_FIX &&
                        onApplyAndRedebug != null &&
                        current.result.hasChanges,
                    reaskEnabled = !applying,
                    onReask = { phase = AiFixPhase.Input },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                )
            }
        }
    }

    if (showApiConfig) {
        AiApiConfigDialog(
            onDismiss = { showApiConfig = false },
            onSaved = { saved -> config = saved },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InputPhaseContent(
    bookSource: BookSource,
    mode: AiBookSourceFixMode,
    config: AiApiConfig,
    debugLogs: List<String>,
    capturedSources: Map<String, String>,
    instruction: String,
    onInstructionChange: (String) -> Unit,
    autoApply: Boolean?,
    onAutoApplyChange: (Boolean) -> Unit,
    onOpenConfig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val quickChips = listOf(
        stringResource(Res.string.ai_source_fix_chip_search_empty),
        stringResource(Res.string.ai_source_fix_chip_book_info),
        stringResource(Res.string.ai_source_fix_chip_toc),
        stringResource(Res.string.ai_source_fix_chip_content_empty),
        stringResource(Res.string.ai_source_fix_chip_content_ads),
        stringResource(Res.string.ai_source_fix_chip_explore),
        stringResource(Res.string.ai_source_fix_chip_login),
        stringResource(Res.string.ai_source_fix_chip_login_form),
    )

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DesignTokens.spacingLg, vertical = DesignTokens.spacingMd),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingMd),
    ) {
        if (!config.isConfigured) {
            UnconfiguredApiBanner(onOpenConfig = onOpenConfig)
        }

        ContextSummaryCard(
            bookSource = bookSource,
            mode = mode,
            debugLogs = debugLogs,
            capturedSources = capturedSources,
        )

        if (autoApply != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.ai_source_fix_auto_apply),
                    color = colors.primaryText,
                    modifier = Modifier.weight(1f),
                    fontSize = 14.sp,
                )
                AppSwitch(checked = autoApply, onCheckedChange = onAutoApplyChange)
            }
        }

        AppTextField(
            value = instruction,
            onValueChange = onInstructionChange,
            label = stringResource(Res.string.ai_source_fix_instruction_label),
            placeholder = stringResource(Res.string.ai_source_fix_instruction_placeholder),
            minLines = 2,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )

        Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault)) {
            Text(
                text = stringResource(Res.string.ai_source_fix_quick_chips_label),
                color = colors.summaryText,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = DesignTokens.spacingXs),
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
            ) {
                quickChips.forEach { chip ->
                    StrokeTextChip(
                        text = chip,
                        onClick = {
                            onInstructionChange(appendInstructionChip(instruction, chip))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun UnconfiguredApiBanner(
    onOpenConfig: () -> Unit,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val shape = DesignTokens.shapeDefault
    val bgColor = if (eInk) Color.Transparent else colors.warning.copy(alpha = 0.10f)
    val borderColor = if (eInk) colors.warning else colors.warning.copy(alpha = 0.35f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .border(DesignTokens.strokeThin, borderColor, shape)
            .padding(DesignTokens.spacingMd),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
    ) {
        Text(
            text = stringResource(Res.string.ai_source_fix_not_configured_title),
            color = colors.warning,
            fontSize = 14.sp,
            fontWeight = DesignTokens.headingWeight,
        )
        Text(
            text = stringResource(Res.string.ai_source_fix_not_configured_desc),
            color = colors.primaryText,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
        AppOutlinedButton(
            text = stringResource(Res.string.ai_source_fix_open_config),
            onClick = onOpenConfig,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContextSummaryCard(
    bookSource: BookSource,
    mode: AiBookSourceFixMode,
    debugLogs: List<String>,
    capturedSources: Map<String, String>,
) {
    val colors = AppTheme.colors
    val shape = DesignTokens.shapeDefault
    val sourceName = bookSource.bookSourceName.ifBlank {
        stringResource(Res.string.ai_source_fix_context_source_unnamed)
    }

    val attachedEntries = remember(capturedSources) {
        buildList {
            AiCapturedSourceKeys.ORDERED_KEYS.forEach { key ->
                val value = capturedSources[key]
                if (!value.isNullOrBlank()) {
                    add(key to value.length)
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceCard)
            .border(DesignTokens.strokeThin, colors.border, shape)
            .padding(DesignTokens.spacingMd),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
    ) {
        Text(
            text = stringResource(Res.string.ai_source_fix_context_title),
            color = colors.secondaryText,
            fontSize = 12.sp,
            fontWeight = DesignTokens.headingWeight,
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = sourceName,
                color = colors.headingText,
                fontSize = 14.sp,
                fontWeight = DesignTokens.headingWeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (bookSource.bookSourceUrl.isNotBlank()) {
                Text(
                    text = bookSource.bookSourceUrl,
                    color = colors.summaryText,
                    fontSize = 12.sp,
                    fontFamily = DesignTokens.monoFamily,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (mode == AiBookSourceFixMode.DEBUG_FIX) {
            if (debugLogs.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
                    verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
                ) {
                    ContextBadge(
                        text = stringResource(Res.string.ai_source_fix_context_logs, debugLogs.size),
                        accent = colors.info,
                    )
                    attachedEntries.forEach { (key, len) ->
                        val label = capturedSourceShortLabel(key)
                        ContextBadge(
                            text = "$label · ${formatCharSize(len)}",
                            accent = colors.accent,
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(Res.string.ai_source_fix_context_no_logs),
                    color = colors.warning,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                )
                if (attachedEntries.isNotEmpty()) {
                    Text(
                        text = stringResource(Res.string.ai_source_fix_context_captured),
                        color = colors.summaryText,
                        fontSize = 12.sp,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
                        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
                    ) {
                        attachedEntries.forEach { (key, len) ->
                            ContextBadge(
                                text = "${capturedSourceShortLabel(key)} · ${formatCharSize(len)}",
                                accent = colors.accent,
                            )
                        }
                    }
                }
            }
        } else {
            Text(
                text = stringResource(Res.string.ai_source_fix_context_edit_tip),
                color = colors.secondaryText,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun ContextBadge(
    text: String,
    accent: Color,
) {
    val eInk = LocalEInk.current
    val shape = DesignTokens.shapeTag
    val bg = if (eInk) Color.Transparent else accent.copy(alpha = 0.10f)
    val border = if (eInk) accent else accent.copy(alpha = 0.30f)
    Text(
        text = text,
        color = accent,
        fontSize = 12.sp,
        fontWeight = DesignTokens.headingWeight,
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(DesignTokens.strokeThin, border, shape)
            .padding(horizontal = DesignTokens.spacingDefault, vertical = 3.dp),
    )
}

@Composable
private fun LoadingPhaseContent(
    mode: AiBookSourceFixMode,
    model: String,
    repairRound: Int,
    verifying: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    Column(
        modifier = modifier
            .heightIn(min = 180.dp)
            .padding(horizontal = DesignTokens.spacingLg, vertical = DesignTokens.spacingXl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingMd, Alignment.CenterVertically),
    ) {
        CircularProgressIndicator(
            color = colors.accent,
            strokeWidth = 2.5.dp,
            modifier = Modifier.size(32.dp),
        )
        Text(
            text = stringResource(
                if (verifying) {
                    Res.string.ai_source_fix_verifying
                } else if (mode == AiBookSourceFixMode.DEBUG_FIX) {
                    Res.string.ai_source_fix_running
                } else {
                    Res.string.ai_source_fix_running_edit
                }
            ),
            color = colors.primaryText,
            fontSize = 14.5.sp,
            fontWeight = DesignTokens.headingWeight,
        )
        if (repairRound > 0) {
            Text(
                text = stringResource(Res.string.ai_source_fix_round, repairRound),
                color = colors.summaryText,
                fontSize = 12.5.sp,
            )
        }
        if (model.isNotBlank()) {
            Text(
                text = model,
                color = colors.summaryText,
                fontSize = 12.5.sp,
                fontFamily = DesignTokens.monoFamily,
            )
        }
    }
}

@Composable
private fun ErrorPhaseContent(
    errorMessage: String,
    onOpenConfig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val shape = DesignTokens.shapeDefault
    val bgColor = if (eInk) Color.Transparent else colors.error.copy(alpha = 0.10f)
    val borderColor = if (eInk) colors.error else colors.error.copy(alpha = 0.35f)

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DesignTokens.spacingLg, vertical = DesignTokens.spacingMd),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingMd),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(bgColor)
                .border(DesignTokens.strokeThin, borderColor, shape)
                .padding(DesignTokens.spacingMd),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
        ) {
            Text(
                text = stringResource(Res.string.ai_source_fix_failed),
                color = colors.error,
                fontSize = 14.sp,
                fontWeight = DesignTokens.headingWeight,
            )
            SelectionContainer {
                Text(
                    text = errorMessage,
                    color = colors.primaryText,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }
        }
        AppOutlinedButton(
            text = stringResource(Res.string.ai_source_fix_open_config),
            onClick = onOpenConfig,
        )
    }
}

@Composable
private fun ReviewPhaseContent(
    result: AiBookSourceFixResult,
    showInlineReask: Boolean,
    reaskEnabled: Boolean,
    onReask: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DesignTokens.spacingLg, vertical = DesignTokens.spacingMd),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingMd),
    ) {
        // AI 诊断说明卡片
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(DesignTokens.shapeDefault)
                .background(if (eInk) Color.Transparent else colors.accentSurface)
                .border(
                    DesignTokens.strokeThin,
                    if (eInk) colors.accent else colors.accentBorder,
                    DesignTokens.shapeDefault,
                )
                .padding(DesignTokens.spacingMd),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_ai_sparkle),
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = stringResource(Res.string.ai_source_fix_summary_title),
                    color = colors.accent,
                    fontSize = 13.5.sp,
                    fontWeight = DesignTokens.headingWeight,
                    modifier = Modifier.weight(1f),
                )
                if (result.latencyMs > 0L) {
                    Text(
                        text = stringResource(Res.string.ai_source_fix_latency, result.latencyMs),
                        color = colors.summaryText,
                        fontSize = 11.5.sp,
                    )
                }
            }
            SelectionContainer {
                Text(
                    text = result.summary,
                    color = colors.primaryText,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                )
            }
        }

        // 合并警告（如有）
        if (result.warnings.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(DesignTokens.shapeDefault)
                    .background(if (eInk) Color.Transparent else colors.warning.copy(alpha = 0.08f))
                    .border(
                        DesignTokens.strokeThin,
                        if (eInk) colors.warning else colors.warning.copy(alpha = 0.30f),
                        DesignTokens.shapeDefault,
                    )
                    .padding(DesignTokens.spacingMd),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
            ) {
                Text(
                    text = stringResource(Res.string.ai_source_fix_warnings_title),
                    color = colors.warning,
                    fontSize = 12.5.sp,
                    fontWeight = DesignTokens.headingWeight,
                )
                result.warnings.forEach { warning ->
                    Text(
                        text = "• $warning",
                        color = colors.secondaryText,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                    )
                }
            }
        }

        // 逐字段前后 Diff 预览
        if (!result.hasChanges) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(DesignTokens.shapeDefault)
                    .background(colors.surfaceCard)
                    .border(DesignTokens.strokeThin, colors.border, DesignTokens.shapeDefault)
                    .padding(DesignTokens.spacingMd),
            ) {
                Text(
                    text = stringResource(Res.string.ai_source_fix_no_changes),
                    color = colors.secondaryText,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(Res.string.ai_source_fix_diffs_title, result.diffs.size),
                    color = colors.secondaryText,
                    fontSize = 13.sp,
                    fontWeight = DesignTokens.headingWeight,
                    modifier = Modifier.weight(1f),
                )
                if (showInlineReask) {
                    AppTextButton(
                        text = stringResource(Res.string.ai_source_fix_reask),
                        color = colors.secondaryText,
                        enabled = reaskEnabled,
                        onClick = onReask,
                    )
                }
            }
            result.diffs.forEach { diff ->
                FieldDiffCard(diff = diff)
            }
        }
    }
}

@Composable
private fun FieldDiffCard(diff: AiBookSourceFieldDiff) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val shape = DesignTokens.shapeDefault

    val badgeColor = when (diff.changeType) {
        AiDiffChangeType.ADDED -> colors.success
        AiDiffChangeType.MODIFIED -> colors.warning
        AiDiffChangeType.REMOVED -> colors.error
    }
    val badgeText = stringResource(
        when (diff.changeType) {
            AiDiffChangeType.ADDED -> Res.string.ai_source_fix_diff_added
            AiDiffChangeType.MODIFIED -> Res.string.ai_source_fix_diff_modified
            AiDiffChangeType.REMOVED -> Res.string.ai_source_fix_diff_removed
        }
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceCard)
            .border(DesignTokens.strokeThin, colors.border, shape)
            .padding(DesignTokens.spacingMd),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = diff.fieldLabel,
                    color = colors.headingText,
                    fontSize = 13.5.sp,
                    fontWeight = DesignTokens.headingWeight,
                )
                Text(
                    text = diff.fieldPath,
                    color = colors.summaryText,
                    fontSize = 11.5.sp,
                    fontFamily = DesignTokens.monoFamily,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ContextBadge(text = badgeText, accent = badgeColor)
        }

        if (diff.changeType == AiDiffChangeType.MODIFIED || diff.changeType == AiDiffChangeType.REMOVED) {
            DiffValueBlock(
                prefix = "-",
                label = stringResource(Res.string.ai_source_fix_diff_before),
                value = diff.beforeValue ?: stringResource(Res.string.ai_source_fix_diff_empty),
                accent = colors.error,
                eInk = eInk,
            )
        }

        if (diff.changeType == AiDiffChangeType.ADDED || diff.changeType == AiDiffChangeType.MODIFIED) {
            DiffValueBlock(
                prefix = "+",
                label = stringResource(Res.string.ai_source_fix_diff_after),
                value = diff.afterValue ?: stringResource(Res.string.ai_source_fix_diff_empty),
                accent = colors.success,
                eInk = eInk,
            )
        } else {
            DiffValueBlock(
                prefix = "+",
                label = stringResource(Res.string.ai_source_fix_diff_after),
                value = stringResource(Res.string.ai_source_fix_diff_empty),
                accent = colors.summaryText,
                eInk = eInk,
            )
        }
    }
}

@Composable
private fun DiffValueBlock(
    prefix: String,
    label: String,
    value: String,
    accent: Color,
    eInk: Boolean,
) {
    val colors = AppTheme.colors
    val shape = DesignTokens.shapeTag
    val bg = if (eInk) Color.Transparent else accent.copy(alpha = 0.08f)
    val border = if (eInk) accent else accent.copy(alpha = 0.25f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(DesignTokens.strokeThin, border, shape)
            .padding(horizontal = DesignTokens.spacingDefault, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "$prefix $label",
            color = accent,
            fontSize = 11.sp,
            fontWeight = DesignTokens.headingWeight,
        )
        SelectionContainer {
            Text(
                text = value,
                color = colors.primaryText,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                fontFamily = DesignTokens.monoFamily,
            )
        }
    }
}

@Composable
private fun capturedSourceShortLabel(key: String): String = when (key) {
    AiCapturedSourceKeys.SEARCH -> stringResource(Res.string.ai_source_fix_src_search)
    AiCapturedSourceKeys.BOOK -> stringResource(Res.string.ai_source_fix_src_book)
    AiCapturedSourceKeys.TOC -> stringResource(Res.string.ai_source_fix_src_toc)
    AiCapturedSourceKeys.CONTENT -> stringResource(Res.string.ai_source_fix_src_content)
    AiCapturedSourceKeys.REVIEW -> stringResource(Res.string.ai_source_fix_src_review)
    else -> key
}

private fun formatCharSize(length: Int): String = when {
    length >= 1024 -> "${(length + 512) / 1024}K"
    else -> "${length}B"
}

private fun appendInstructionChip(current: String, chip: String): String {
    val trimmed = current.trim()
    if (trimmed.isEmpty()) return chip
    if (trimmed.contains(chip)) return current
    return "$trimmed；$chip"
}
