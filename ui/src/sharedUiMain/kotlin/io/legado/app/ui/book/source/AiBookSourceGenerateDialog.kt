package io.legado.app.ui.book.source

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.data.entities.BookSource
import io.legado.app.help.ai.AiApiConfig
import io.legado.app.help.ai.AiBackgroundTask
import io.legado.app.help.ai.AiBackgroundTaskKind
import io.legado.app.help.ai.AiBackgroundTaskOrigin
import io.legado.app.help.ai.AiBackgroundTaskStatus
import io.legado.app.help.ai.AiBookSourceGenerateRequest
import io.legado.app.help.ai.AiBookSourceGenerateResult
import io.legado.app.help.ai.AiBookSourceGenerator
import io.legado.app.help.ai.AiBookSourcePatcher
import io.legado.app.help.ai.AiConfigStore
import io.legado.app.help.ai.AiErrorDiagnostics
import io.legado.app.help.ai.AiGenerateStage
import io.legado.app.help.ai.AiGenerateStageState
import io.legado.app.help.ai.AiStageStatus
import io.legado.app.help.ai.AiTaskManager
import io.legado.app.help.toast.Toasters
import io.legado.app.ui.compose.component.AppDialogScaffold
import io.legado.app.ui.compose.component.AppDialogSizes
import io.legado.app.ui.compose.component.AppOutlinedButton
import io.legado.app.ui.compose.component.AppTextButton
import io.legado.app.ui.compose.component.AppTextField
import io.legado.app.ui.compose.theme.AppTheme
import io.legado.app.ui.compose.theme.AppTheme.DesignTokens
import io.legado.app.ui.compose.theme.LocalEInk
import io.legado.app.ui.config.AiApiConfigDialog
import io.legado.app.ui.root.PlatformCapabilityProviders
import io.legado.app.utils.systemCurrentTimeMillis
import kotlinx.coroutines.delay
import legado.ui.generated.resources.Res
import legado.ui.generated.resources.ai_api_config_configured_summary
import legado.ui.generated.resources.ai_api_config_unconfigured
import legado.ui.generated.resources.ai_api_preset_custom
import legado.ui.generated.resources.ai_bg_run_in_background
import legado.ui.generated.resources.ai_source_fix_config_btn
import legado.ui.generated.resources.ai_token_usage_label
import legado.ui.generated.resources.ai_source_fix_not_configured_title
import legado.ui.generated.resources.ai_source_fix_open_config
import legado.ui.generated.resources.ai_source_fix_retry
import legado.ui.generated.resources.ai_source_gen_apply_edit
import legado.ui.generated.resources.ai_source_gen_cancel
import legado.ui.generated.resources.ai_source_gen_clipboard_empty
import legado.ui.generated.resources.ai_source_gen_copy_json
import legado.ui.generated.resources.ai_source_gen_edit_tip
import legado.ui.generated.resources.ai_source_gen_failed
import legado.ui.generated.resources.ai_source_gen_hint_label
import legado.ui.generated.resources.ai_source_gen_hint_placeholder
import legado.ui.generated.resources.ai_source_gen_intro_tip
import legado.ui.generated.resources.ai_source_gen_json_collapse
import legado.ui.generated.resources.ai_source_gen_json_copied
import legado.ui.generated.resources.ai_source_gen_json_expand
import legado.ui.generated.resources.ai_source_gen_json_preview_title
import legado.ui.generated.resources.ai_source_gen_keyword_label
import legado.ui.generated.resources.ai_source_gen_keyword_placeholder
import legado.ui.generated.resources.ai_source_gen_not_configured_desc
import legado.ui.generated.resources.ai_source_gen_paste
import legado.ui.generated.resources.ai_source_gen_regenerate
import legado.ui.generated.resources.ai_source_gen_result_passed_count
import legado.ui.generated.resources.ai_source_gen_running_header
import legado.ui.generated.resources.ai_source_gen_sample_author
import legado.ui.generated.resources.ai_source_gen_sample_book
import legado.ui.generated.resources.ai_source_gen_sample_chapters
import legado.ui.generated.resources.ai_source_gen_sample_content
import legado.ui.generated.resources.ai_source_gen_sample_title
import legado.ui.generated.resources.ai_source_gen_save
import legado.ui.generated.resources.ai_source_gen_save_and_edit
import legado.ui.generated.resources.ai_source_gen_stage_book_info
import legado.ui.generated.resources.ai_source_gen_stage_content
import legado.ui.generated.resources.ai_source_gen_stage_home
import legado.ui.generated.resources.ai_source_gen_stage_search
import legado.ui.generated.resources.ai_source_gen_stage_toc
import legado.ui.generated.resources.ai_source_gen_stages_title
import legado.ui.generated.resources.ai_source_gen_start
import legado.ui.generated.resources.ai_source_gen_status_failed
import legado.ui.generated.resources.ai_source_gen_status_passed
import legado.ui.generated.resources.ai_source_gen_status_pending
import legado.ui.generated.resources.ai_source_gen_status_running
import legado.ui.generated.resources.ai_source_gen_status_skipped
import legado.ui.generated.resources.ai_source_gen_status_warning
import legado.ui.generated.resources.ai_source_gen_title
import legado.ui.generated.resources.ai_source_gen_total_latency
import legado.ui.generated.resources.ai_source_gen_url_invalid
import legado.ui.generated.resources.ai_source_gen_url_label
import legado.ui.generated.resources.ai_source_gen_url_placeholder
import legado.ui.generated.resources.ai_source_gen_warnings_title
import legado.ui.generated.resources.cancel
import legado.ui.generated.resources.clear
import legado.ui.generated.resources.ic_ai_sparkle
import legado.ui.generated.resources.ic_baseline_close
import legado.ui.generated.resources.ic_check
import legado.ui.generated.resources.ic_copy
import legado.ui.generated.resources.ic_expand_less
import legado.ui.generated.resources.ic_expand_more
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private sealed interface AiGeneratePhase {
    data object Input : AiGeneratePhase
    data class Running(
        val task: AiBackgroundTask,
        val targetUrl: String,
        val stages: List<AiGenerateStageState>,
    ) : AiGeneratePhase

    data class Error(
        val message: String,
        val diagnostics: AiErrorDiagnostics?,
        val stages: List<AiGenerateStageState> = emptyList(),
    ) : AiGeneratePhase

    data class Result(val result: AiBookSourceGenerateResult) : AiGeneratePhase
}

/**
 * 可复用「AI 按网址自动生成书源」对话框（供书源管理页与书源编辑页共用，Yohaku + E-Ink 兼容，接入 [AiTaskManager] 支持 App 内后台气泡）。
 *
 * 交互流程（5 阶段实时自校验 + 后台气泡 + 结果审阅后确认落库或回填编辑）：
 * 1. 未配置 AI API Key 时内联提示，并可直接打开 [AiApiConfigDialog] 填写，不丢失已输入的网址与说明。
 * 2. 输入阶段提供网站 URL（支持快捷粘贴与即时校验）、可选测试搜索词及可选补充说明。
 * 3. 运行阶段交由全局 [AiTaskManager] 执行 5 阶段流水线，实时渲染每个阶段状态、耗时与流式进度，支持「后台运行」收起为悬浮气泡或「中止生成」。
 * 4. 失败时通过 [AiErrorDiagnosticsCard] 精准展示失败阶段、错因分类、耗时、已完成阶段与排查建议。
 * 5. 结果阶段展示书源摘要、实测书籍/章节/正文样本预览、五阶段校验明细、警告横幅与可折叠的书源 JSON 源码。
 */
@Composable
fun AiBookSourceGenerateDialog(
    initialUrl: String = "",
    attachedTaskId: Long? = null,
    origin: AiBackgroundTaskOrigin = AiBackgroundTaskOrigin.MANAGE,
    hostedInOverlay: Boolean = false,
    saving: Boolean = false,
    onSaveAndClose: ((BookSource) -> Unit)? = null,
    onSaveAndEdit: ((BookSource) -> Unit)? = null,
    onApplyToEditor: ((BookSource) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val globalTask by AiTaskManager.activeTask.collectAsState()

    var config by remember { mutableStateOf(AiConfigStore.load()) }
    var showApiConfig by remember { mutableStateOf(false) }
    var boundTaskId by remember(attachedTaskId) { mutableStateOf(attachedTaskId) }
    var editingInput by remember(attachedTaskId) { mutableStateOf(false) }

    val seedReq = remember(attachedTaskId) {
        AiTaskManager.activeTask.value
            ?.takeIf { it.id == attachedTaskId && it.kind == AiBackgroundTaskKind.GENERATE }
            ?.generateRequest
    }
    var siteUrl by remember(attachedTaskId) {
        mutableStateOf((seedReq?.siteUrl ?: initialUrl).trim())
    }
    var urlError by remember { mutableStateOf<String?>(null) }
    var testKeyword by remember(attachedTaskId) {
        mutableStateOf(seedReq?.testKeyword.orEmpty())
    }
    var userHint by remember(attachedTaskId) {
        mutableStateOf(seedReq?.userHint.orEmpty())
    }

    val isEditorOnlyMode = onApplyToEditor != null && onSaveAndClose == null
    val customPresetLabel = stringResource(Res.string.ai_api_preset_custom)
    val subtitle = if (!config.isConfigured) {
        stringResource(Res.string.ai_api_config_unconfigured)
    } else {
        val preset = AiConfigStore.matchPreset(config.baseUrl)
        val providerLabel = if (preset.isCustom) customPresetLabel else preset.name
        stringResource(Res.string.ai_api_config_configured_summary, providerLabel, config.model)
    }

    val fallbackError = stringResource(Res.string.ai_source_gen_failed)
    val invalidUrlFallback = stringResource(Res.string.ai_source_gen_url_invalid)
    val clipboardEmptyToast = stringResource(Res.string.ai_source_gen_clipboard_empty)

    val boundTask = globalTask?.takeIf { it.id == boundTaskId && it.kind == AiBackgroundTaskKind.GENERATE }

    val boundGenResult = boundTask?.generateResult
    val phase: AiGeneratePhase = when {
        editingInput || boundTask == null -> AiGeneratePhase.Input
        boundTask.status == AiBackgroundTaskStatus.RUNNING -> AiGeneratePhase.Running(
            task = boundTask,
            targetUrl = boundTask.generateRequest?.siteUrl ?: boundTask.sourceUrl,
            stages = boundTask.generateStages.ifEmpty { initialStagesSnapshot() },
        )
        boundTask.status == AiBackgroundTaskStatus.FAILED -> AiGeneratePhase.Error(
            message = boundTask.errorMessage?.takeIf { it.isNotBlank() } ?: fallbackError,
            diagnostics = boundTask.errorDiagnostics,
            stages = sanitizeStagesForError(boundTask.generateStages),
        )
        boundGenResult != null -> AiGeneratePhase.Result(boundGenResult)
        else -> AiGeneratePhase.Input
    }

    val isRunning = phase is AiGeneratePhase.Running
    val isBusy = isRunning || saving

    val dismissSafely: () -> Unit = {
        if (!saving) {
            if (isRunning && boundTask != null) {
                AiTaskManager.minimize()
            } else if (boundTaskId != null) {
                AiTaskManager.dismissTask(boundTaskId)
            }
            onDismiss()
        }
    }

    val minimizeToBubble: () -> Unit = {
        if (!saving) {
            AiTaskManager.minimize()
            onDismiss()
        }
    }

    val startGenerate: () -> Unit = start@{
        if (saving) return@start
        val currentConfig = AiConfigStore.load()
        config = currentConfig
        if (!currentConfig.isConfigured) {
            showApiConfig = true
            return@start
        }
        val normalizedUrl = runCatching { AiBookSourceGenerator.normalizeSiteUrl(siteUrl) }
            .getOrElse { err ->
                urlError = err.message?.takeIf { it.isNotBlank() } ?: invalidUrlFallback
                editingInput = true
                return@start
            }
        urlError = null

        val request = AiBookSourceGenerateRequest(
            siteUrl = normalizedUrl,
            testKeyword = testKeyword.trim(),
            userHint = userHint.trim(),
        )
        val newId = AiTaskManager.startGenerateTask(
            request = request,
            origin = if (isEditorOnlyMode) AiBackgroundTaskOrigin.EDIT else origin,
            config = currentConfig,
            overlayExpanded = hostedInOverlay,
        )
        boundTaskId = newId
        editingInput = false
    }

    AppDialogScaffold(
        onDismissRequest = dismissSafely,
        title = stringResource(Res.string.ai_source_gen_title),
        subtitle = subtitle,
        properties = AppDialogSizes.properties(
            dismissOnBackPress = !saving,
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
                AiGeneratePhase.Input -> {
                    AppTextButton(
                        text = stringResource(Res.string.cancel),
                        color = colors.secondaryText,
                        onClick = dismissSafely,
                    )
                    AppTextButton(
                        text = stringResource(Res.string.ai_source_gen_start),
                        enabled = config.isConfigured,
                        onClick = startGenerate,
                    )
                }

                is AiGeneratePhase.Running -> {
                    AppTextButton(
                        text = stringResource(Res.string.ai_source_gen_cancel),
                        color = colors.secondaryText,
                        onClick = {
                            AiTaskManager.dismissTask(boundTaskId)
                            boundTaskId = null
                            if (hostedInOverlay) onDismiss()
                        },
                    )
                    Spacer(Modifier.weight(1f))
                    AppTextButton(
                        text = stringResource(Res.string.ai_bg_run_in_background),
                        onClick = minimizeToBubble,
                    )
                }

                is AiGeneratePhase.Error -> {
                    AppTextButton(
                        text = stringResource(Res.string.ai_source_gen_regenerate),
                        color = colors.secondaryText,
                        onClick = { editingInput = true },
                    )
                    Spacer(Modifier.weight(1f))
                    AppTextButton(
                        text = stringResource(Res.string.cancel),
                        color = colors.secondaryText,
                        onClick = dismissSafely,
                    )
                    AppTextButton(
                        text = stringResource(Res.string.ai_source_fix_retry),
                        onClick = startGenerate,
                    )
                }

                is AiGeneratePhase.Result -> {
                    val generated = current.result.source
                    when {
                        onSaveAndClose != null && onSaveAndEdit != null -> {
                            // 书源管理页：底栏保持三项紧凑布局，重新生成置于结果明细分节右侧（窄屏不拥挤）
                            AppTextButton(
                                text = stringResource(Res.string.cancel),
                                color = colors.secondaryText,
                                enabled = !saving,
                                onClick = dismissSafely,
                            )
                            AppTextButton(
                                text = stringResource(Res.string.ai_source_gen_save_and_edit),
                                color = colors.primaryText,
                                enabled = !saving,
                                onClick = { onSaveAndEdit(generated) },
                            )
                            AppTextButton(
                                text = stringResource(Res.string.ai_source_gen_save),
                                enabled = !saving,
                                onClick = { onSaveAndClose(generated) },
                            )
                        }

                        onApplyToEditor != null -> {
                            AppTextButton(
                                text = stringResource(Res.string.ai_source_gen_regenerate),
                                color = colors.secondaryText,
                                enabled = !saving,
                                onClick = { editingInput = true },
                            )
                            Spacer(Modifier.weight(1f))
                            AppTextButton(
                                text = stringResource(Res.string.cancel),
                                color = colors.secondaryText,
                                enabled = !saving,
                                onClick = dismissSafely,
                            )
                            AppTextButton(
                                text = stringResource(Res.string.ai_source_gen_apply_edit),
                                enabled = !saving,
                                onClick = { onApplyToEditor(generated) },
                            )
                        }

                        onSaveAndClose != null -> {
                            AppTextButton(
                                text = stringResource(Res.string.ai_source_gen_regenerate),
                                color = colors.secondaryText,
                                enabled = !saving,
                                onClick = { editingInput = true },
                            )
                            Spacer(Modifier.weight(1f))
                            AppTextButton(
                                text = stringResource(Res.string.cancel),
                                color = colors.secondaryText,
                                enabled = !saving,
                                onClick = dismissSafely,
                            )
                            AppTextButton(
                                text = stringResource(Res.string.ai_source_gen_save),
                                enabled = !saving,
                                onClick = { onSaveAndClose(generated) },
                            )
                        }

                        else -> {
                            AppTextButton(
                                text = stringResource(Res.string.cancel),
                                color = colors.secondaryText,
                                onClick = dismissSafely,
                            )
                        }
                    }
                }
            }
        },
    ) {
        when (val current = phase) {
            AiGeneratePhase.Input -> {
                GenerateInputPhaseContent(
                    config = config,
                    isEditorOnlyMode = isEditorOnlyMode,
                    siteUrl = siteUrl,
                    urlError = urlError,
                    testKeyword = testKeyword,
                    userHint = userHint,
                    onSiteUrlChange = {
                        siteUrl = it
                        if (urlError != null) urlError = null
                    },
                    onPasteUrl = {
                        val clip = PlatformCapabilityProviders.get().getClipboardText()?.trim().orEmpty()
                        if (clip.isNotEmpty()) {
                            siteUrl = clip
                            urlError = null
                        } else {
                            Toasters.get().toast(clipboardEmptyToast)
                        }
                    },
                    onTestKeywordChange = { testKeyword = it },
                    onUserHintChange = { userHint = it },
                    onOpenConfig = { showApiConfig = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                )
            }

            is AiGeneratePhase.Running -> {
                GenerateRunningPhaseContent(
                    task = current.task,
                    targetUrl = current.targetUrl,
                    model = config.model,
                    stages = current.stages,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                )
            }

            is AiGeneratePhase.Error -> {
                GenerateErrorPhaseContent(
                    errorMessage = current.message,
                    diagnostics = current.diagnostics,
                    stages = current.stages,
                    onOpenConfig = { showApiConfig = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                )
            }

            is AiGeneratePhase.Result -> {
                GenerateResultPhaseContent(
                    result = current.result,
                    showInlineRegenerate = onSaveAndClose != null && onSaveAndEdit != null,
                    regenerateEnabled = !saving,
                    onRegenerate = { editingInput = true },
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

@Composable
private fun GenerateInputPhaseContent(
    config: AiApiConfig,
    isEditorOnlyMode: Boolean,
    siteUrl: String,
    urlError: String?,
    testKeyword: String,
    userHint: String,
    onSiteUrlChange: (String) -> Unit,
    onPasteUrl: () -> Unit,
    onTestKeywordChange: (String) -> Unit,
    onUserHintChange: (String) -> Unit,
    onOpenConfig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val shape = DesignTokens.shapeDefault

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DesignTokens.spacingLg, vertical = DesignTokens.spacingMd),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingMd),
    ) {
        if (!config.isConfigured) {
            GenerateUnconfiguredBanner(onOpenConfig = onOpenConfig)
        }

        // 流程说明卡片
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.surfaceCard)
                .border(DesignTokens.strokeThin, colors.border, shape)
                .padding(DesignTokens.spacingMd),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_ai_sparkle),
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(16.dp),
                )
                Text(
                    text = stringResource(Res.string.ai_source_gen_intro_tip),
                    color = colors.primaryText,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.weight(1f),
                )
            }
            if (isEditorOnlyMode) {
                Text(
                    text = stringResource(Res.string.ai_source_gen_edit_tip),
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
        }

        // 网站 URL 输入（支持快捷粘贴 / 一键清空）
        AppTextField(
            value = siteUrl,
            onValueChange = onSiteUrlChange,
            label = stringResource(Res.string.ai_source_gen_url_label),
            placeholder = stringResource(Res.string.ai_source_gen_url_placeholder),
            isError = urlError != null,
            errorMessage = urlError,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next,
            ),
            trailingIcon = {
                if (siteUrl.isNotEmpty()) {
                    IconButton(onClick = { onSiteUrlChange("") }) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_baseline_close),
                            contentDescription = stringResource(Res.string.clear),
                            tint = colors.secondaryText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                } else {
                    AppTextButton(
                        text = stringResource(Res.string.ai_source_gen_paste),
                        onClick = onPasteUrl,
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        // 可选测试搜索词
        AppTextField(
            value = testKeyword,
            onValueChange = onTestKeywordChange,
            label = stringResource(Res.string.ai_source_gen_keyword_label),
            placeholder = stringResource(Res.string.ai_source_gen_keyword_placeholder),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )

        // 可选补充说明
        AppTextField(
            value = userHint,
            onValueChange = onUserHintChange,
            label = stringResource(Res.string.ai_source_gen_hint_label),
            placeholder = stringResource(Res.string.ai_source_gen_hint_placeholder),
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun GenerateUnconfiguredBanner(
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
            text = stringResource(Res.string.ai_source_gen_not_configured_desc),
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

@Composable
private fun GenerateRunningPhaseContent(
    task: AiBackgroundTask,
    targetUrl: String,
    model: String,
    stages: List<AiGenerateStageState>,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val shape = DesignTokens.shapeDefault
    var nowMs by remember(task.id) { mutableLongStateOf(systemCurrentTimeMillis()) }
    LaunchedEffect(task.id) {
        while (true) {
            nowMs = systemCurrentTimeMillis()
            delay(1_000L)
        }
    }
    val elapsedSec = ((nowMs - task.startedAtMs).coerceAtLeast(0L) / 1_000L)

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DesignTokens.spacingLg, vertical = DesignTokens.spacingMd),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingMd),
    ) {
        // 运行中摘要头
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (eInk) Color.Transparent else colors.accentSurface)
                .border(
                    DesignTokens.strokeThin,
                    if (eInk) colors.accent else colors.accentBorder,
                    shape,
                )
                .padding(DesignTokens.spacingMd),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
            ) {
                CircularProgressIndicator(
                    color = colors.accent,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = task.stageLabel.takeIf { it.isNotBlank() }
                        ?: stringResource(Res.string.ai_source_gen_running_header),
                    color = colors.headingText,
                    fontSize = 14.sp,
                    fontWeight = DesignTokens.headingWeight,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                text = targetUrl,
                color = colors.secondaryText,
                fontSize = 12.sp,
                fontFamily = DesignTokens.monoFamily,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val metaLine = buildString {
                if (model.isNotBlank()) {
                    append(model)
                    append(" · ")
                }
                append(elapsedSec)
                append("s")
            }
            Text(
                text = metaLine,
                color = colors.summaryText,
                fontSize = 11.5.sp,
                fontFamily = DesignTokens.monoFamily,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // 5 阶段实时垂直进度清单
        StageChecklist(
            stages = stages,
            selectableSamples = false,
        )
    }
}

@Composable
private fun GenerateErrorPhaseContent(
    errorMessage: String,
    diagnostics: AiErrorDiagnostics?,
    stages: List<AiGenerateStageState>,
    onOpenConfig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DesignTokens.spacingLg, vertical = DesignTokens.spacingMd),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingMd),
    ) {
        AiErrorDiagnosticsCard(
            title = stringResource(Res.string.ai_source_gen_failed),
            errorMessage = errorMessage,
            diagnostics = diagnostics,
        )

        AppOutlinedButton(
            text = stringResource(Res.string.ai_source_fix_open_config),
            onClick = onOpenConfig,
        )

        if (stages.any { it.status != AiStageStatus.PENDING }) {
            StageChecklist(
                stages = stages,
                selectableSamples = false,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenerateResultPhaseContent(
    result: AiBookSourceGenerateResult,
    showInlineRegenerate: Boolean,
    regenerateEnabled: Boolean,
    onRegenerate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val shape = DesignTokens.shapeDefault

    var jsonExpanded by remember(result) { mutableStateOf(false) }
    val prettyJson = remember(result.source) {
        AiBookSourcePatcher.serializeSourceForPrompt(result.source)
    }
    val jsonCopiedToast = stringResource(Res.string.ai_source_gen_json_copied)

    val passAccent = when {
        result.passedStageCount == result.totalStageCount && result.totalStageCount > 0 -> colors.success
        result.passedStageCount > 0 -> colors.warning
        else -> colors.error
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = DesignTokens.spacingLg, vertical = DesignTokens.spacingMd),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingMd),
    ) {
        // 1. 生成结果摘要头（书源名、网址、通过阶段数、总耗时）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (eInk) Color.Transparent else colors.accentSurface)
                .border(
                    DesignTokens.strokeThin,
                    if (eInk) colors.accent else colors.accentBorder,
                    shape,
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
                    text = result.source.bookSourceName.ifBlank { result.source.bookSourceUrl },
                    color = colors.headingText,
                    fontSize = 15.sp,
                    fontWeight = DesignTokens.headingWeight,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            if (result.source.bookSourceUrl.isNotBlank()) {
                SelectionContainer {
                    Text(
                        text = result.source.bookSourceUrl,
                        color = colors.secondaryText,
                        fontSize = 12.sp,
                        fontFamily = DesignTokens.monoFamily,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
            ) {
                SemanticBadge(
                    text = stringResource(
                        Res.string.ai_source_gen_result_passed_count,
                        result.passedStageCount,
                        result.totalStageCount,
                    ),
                    accent = passAccent,
                )
                val latencyText = formatLatency(result.totalLatencyMs)
                if (latencyText.isNotEmpty()) {
                    SemanticBadge(
                        text = stringResource(Res.string.ai_source_gen_total_latency, latencyText),
                        accent = colors.info,
                    )
                }
                val compactTokens = result.tokenUsage?.takeIf { it.hasData }?.formatCompact().orEmpty()
                if (compactTokens.isNotBlank()) {
                    SemanticBadge(
                        text = compactTokens,
                        accent = colors.accent,
                    )
                }
            }
            val detailedTokens = result.tokenUsage?.takeIf { it.hasData }?.formatDetailed().orEmpty()
            if (detailedTokens.isNotBlank()) {
                Text(
                    text = stringResource(Res.string.ai_token_usage_label, detailedTokens),
                    color = colors.secondaryText,
                    fontSize = 11.5.sp,
                    fontFamily = DesignTokens.monoFamily,
                )
            }
        }

        // 2. 警告横幅（如有）
        if (result.warnings.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(if (eInk) Color.Transparent else colors.warning.copy(alpha = 0.08f))
                    .border(
                        DesignTokens.strokeThin,
                        if (eInk) colors.warning else colors.warning.copy(alpha = 0.30f),
                        shape,
                    )
                    .padding(DesignTokens.spacingMd),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
            ) {
                Text(
                    text = stringResource(Res.string.ai_source_gen_warnings_title),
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

        // 3. 实测提取样本预览（书名、作者、目录章节数、正文片段）
        val hasSampleData = result.sampleBookName.isNotBlank() ||
            result.sampleBookAuthor.isNotBlank() ||
            result.sampleChapterCount > 0 ||
            result.sampleContentPreview.isNotBlank()
        if (hasSampleData) {
            SamplePreviewCard(result = result)
        }

        // 4. 五阶段校验明细（管理页在此行右侧附带「重新生成」按钮）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(Res.string.ai_source_gen_stages_title),
                color = colors.secondaryText,
                fontSize = 13.sp,
                fontWeight = DesignTokens.headingWeight,
                modifier = Modifier.weight(1f),
            )
            if (showInlineRegenerate) {
                AppTextButton(
                    text = stringResource(Res.string.ai_source_gen_regenerate),
                    color = colors.secondaryText,
                    enabled = regenerateEnabled,
                    onClick = onRegenerate,
                )
            }
        }
        StageChecklist(
            stages = result.stages,
            selectableSamples = true,
        )

        // 5. 可展开/折叠的原始 BookSource JSON 预览
        ExpandableJsonPreviewCard(
            prettyJson = prettyJson,
            expanded = jsonExpanded,
            onToggleExpanded = { jsonExpanded = !jsonExpanded },
            onCopyJson = {
                PlatformCapabilityProviders.get().copyToClipboard(prettyJson)
                Toasters.get().toast(jsonCopiedToast)
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SamplePreviewCard(result: AiBookSourceGenerateResult) {
    val colors = AppTheme.colors
    val shape = DesignTokens.shapeDefault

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
            text = stringResource(Res.string.ai_source_gen_sample_title),
            color = colors.secondaryText,
            fontSize = 12.5.sp,
            fontWeight = DesignTokens.headingWeight,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
        ) {
            if (result.sampleBookName.isNotBlank()) {
                SemanticBadge(
                    text = stringResource(Res.string.ai_source_gen_sample_book, result.sampleBookName),
                    accent = colors.accent,
                )
            }
            if (result.sampleBookAuthor.isNotBlank()) {
                SemanticBadge(
                    text = stringResource(Res.string.ai_source_gen_sample_author, result.sampleBookAuthor),
                    accent = colors.info,
                )
            }
            if (result.sampleChapterCount > 0) {
                SemanticBadge(
                    text = stringResource(Res.string.ai_source_gen_sample_chapters, result.sampleChapterCount),
                    accent = colors.success,
                )
            }
        }
        if (result.sampleContentPreview.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(DesignTokens.shapeTag)
                    .background(colors.surface)
                    .border(DesignTokens.strokeThin, colors.border, DesignTokens.shapeTag)
                    .padding(DesignTokens.spacingDefault),
                verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
            ) {
                Text(
                    text = stringResource(Res.string.ai_source_gen_sample_content),
                    color = colors.summaryText,
                    fontSize = 11.5.sp,
                    fontWeight = DesignTokens.headingWeight,
                )
                SelectionContainer {
                    Text(
                        text = result.sampleContentPreview,
                        color = colors.primaryText,
                        fontSize = 12.5.sp,
                        lineHeight = 19.sp,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun StageChecklist(
    stages: List<AiGenerateStageState>,
    selectableSamples: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
    ) {
        stages.forEachIndexed { index, stageState ->
            StageStepCard(
                stepNumber = index + 1,
                state = stageState,
                selectableSample = selectableSamples,
            )
        }
    }
}

@Composable
private fun StageStepCard(
    stepNumber: Int,
    state: AiGenerateStageState,
    selectableSample: Boolean,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val shape = DesignTokens.shapeDefault
    val statusColor = stageStatusColor(state.status)
    val isRunning = state.status == AiStageStatus.RUNNING
    val borderColor = when {
        isRunning && eInk -> colors.accent
        isRunning -> colors.accentBorder
        else -> colors.border
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (isRunning && !eInk) colors.accentSurface else colors.surfaceCard)
            .border(DesignTokens.strokeThin, borderColor, shape)
            .padding(horizontal = DesignTokens.spacingMd, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
        verticalAlignment = Alignment.Top,
    ) {
        StageLeadingIndicator(
            stepNumber = stepNumber,
            status = state.status,
            statusColor = statusColor,
            modifier = Modifier.padding(top = 1.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
            ) {
                Text(
                    text = stageTitle(state.stage),
                    color = if (state.status == AiStageStatus.PENDING || state.status == AiStageStatus.SKIPPED) {
                        colors.secondaryText
                    } else {
                        colors.headingText
                    },
                    fontSize = 13.5.sp,
                    fontWeight = DesignTokens.headingWeight,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val latencyText = formatLatency(state.latencyMs)
                if (latencyText.isNotEmpty()) {
                    Text(
                        text = latencyText,
                        color = colors.summaryText,
                        fontSize = 11.5.sp,
                        fontFamily = DesignTokens.monoFamily,
                        maxLines = 1,
                    )
                }
                SemanticBadge(
                    text = stageStatusLabel(state.status),
                    accent = statusColor,
                )
            }
            if (state.detail.isNotBlank()) {
                Text(
                    text = state.detail,
                    color = when (state.status) {
                        AiStageStatus.FAILED -> colors.error
                        AiStageStatus.WARNING -> colors.warning
                        else -> colors.secondaryText
                    },
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                )
            }
            if (state.samplePreview.isNotBlank()) {
                val sampleBox = Modifier
                    .fillMaxWidth()
                    .clip(DesignTokens.shapeTag)
                    .background(colors.surface)
                    .border(DesignTokens.strokeThin, colors.border, DesignTokens.shapeTag)
                    .padding(horizontal = DesignTokens.spacingDefault, vertical = 6.dp)
                Box(modifier = sampleBox) {
                    if (selectableSample) {
                        SelectionContainer {
                            Text(
                                text = state.samplePreview,
                                color = colors.primaryText,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                fontFamily = DesignTokens.monoFamily,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Text(
                            text = state.samplePreview,
                            color = colors.primaryText,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            fontFamily = DesignTokens.monoFamily,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StageLeadingIndicator(
    stepNumber: Int,
    status: AiStageStatus,
    statusColor: Color,
    modifier: Modifier = Modifier,
) {
    val eInk = LocalEInk.current
    val bgColor = when {
        status == AiStageStatus.PENDING || status == AiStageStatus.SKIPPED -> Color.Transparent
        eInk -> Color.Transparent
        else -> statusColor.copy(alpha = 0.12f)
    }
    val borderColor = if (eInk) statusColor else statusColor.copy(alpha = 0.45f)

    Box(
        modifier = modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(bgColor)
            .border(DesignTokens.strokeThin, borderColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        when (status) {
            AiStageStatus.RUNNING -> {
                CircularProgressIndicator(
                    color = statusColor,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(13.dp),
                )
            }

            AiStageStatus.PASSED -> {
                Icon(
                    painter = painterResource(Res.drawable.ic_check),
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(14.dp),
                )
            }

            AiStageStatus.WARNING -> {
                Text(
                    text = "!",
                    color = statusColor,
                    fontSize = 12.sp,
                    fontWeight = DesignTokens.headingWeight,
                )
            }

            AiStageStatus.FAILED -> {
                Icon(
                    painter = painterResource(Res.drawable.ic_baseline_close),
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(14.dp),
                )
            }

            AiStageStatus.SKIPPED -> {
                Text(
                    text = "–",
                    color = statusColor,
                    fontSize = 12.sp,
                    fontWeight = DesignTokens.headingWeight,
                )
            }

            AiStageStatus.PENDING -> {
                Text(
                    text = stepNumber.toString(),
                    color = statusColor,
                    fontSize = 11.5.sp,
                    fontFamily = DesignTokens.monoFamily,
                )
            }
        }
    }
}

@Composable
private fun ExpandableJsonPreviewCard(
    prettyJson: String,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onCopyJson: () -> Unit,
) {
    val colors = AppTheme.colors
    val shape = DesignTokens.shapeDefault

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceCard)
            .border(DesignTokens.strokeThin, colors.border, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onToggleExpanded)
                .padding(horizontal = DesignTokens.spacingMd, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
        ) {
            Text(
                text = stringResource(Res.string.ai_source_gen_json_preview_title),
                color = colors.headingText,
                fontSize = 13.sp,
                fontWeight = DesignTokens.headingWeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onCopyJson,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_copy),
                    contentDescription = stringResource(Res.string.ai_source_gen_copy_json),
                    tint = colors.secondaryText,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = stringResource(
                    if (expanded) {
                        Res.string.ai_source_gen_json_collapse
                    } else {
                        Res.string.ai_source_gen_json_expand
                    },
                ),
                color = colors.accent,
                fontSize = 12.5.sp,
                fontWeight = DesignTokens.headingWeight,
            )
            Icon(
                painter = painterResource(
                    if (expanded) {
                        Res.drawable.ic_expand_less
                    } else {
                        Res.drawable.ic_expand_more
                    },
                ),
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(18.dp),
            )
        }
        if (expanded) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = DesignTokens.spacingMd,
                        end = DesignTokens.spacingMd,
                        bottom = DesignTokens.spacingMd,
                    )
                    .clip(DesignTokens.shapeTag)
                    .background(colors.surface)
                    .border(DesignTokens.strokeThin, colors.border, DesignTokens.shapeTag)
                    .padding(DesignTokens.spacingDefault),
            ) {
                SelectionContainer {
                    Text(
                        text = prettyJson,
                        color = colors.primaryText,
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        fontFamily = DesignTokens.monoFamily,
                    )
                }
            }
        }
    }
}

@Composable
private fun SemanticBadge(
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
        fontSize = 11.5.sp,
        fontWeight = DesignTokens.headingWeight,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(DesignTokens.strokeThin, border, shape)
            .padding(horizontal = DesignTokens.spacingDefault, vertical = 2.dp),
    )
}

@Composable
private fun stageTitle(stage: AiGenerateStage): String = when (stage) {
    AiGenerateStage.HOME_ANALYSIS -> stringResource(Res.string.ai_source_gen_stage_home)
    AiGenerateStage.SEARCH_RULE -> stringResource(Res.string.ai_source_gen_stage_search)
    AiGenerateStage.BOOK_INFO_RULE -> stringResource(Res.string.ai_source_gen_stage_book_info)
    AiGenerateStage.TOC_RULE -> stringResource(Res.string.ai_source_gen_stage_toc)
    AiGenerateStage.CONTENT_RULE -> stringResource(Res.string.ai_source_gen_stage_content)
}

@Composable
private fun stageStatusLabel(status: AiStageStatus): String = when (status) {
    AiStageStatus.PENDING -> stringResource(Res.string.ai_source_gen_status_pending)
    AiStageStatus.RUNNING -> stringResource(Res.string.ai_source_gen_status_running)
    AiStageStatus.PASSED -> stringResource(Res.string.ai_source_gen_status_passed)
    AiStageStatus.WARNING -> stringResource(Res.string.ai_source_gen_status_warning)
    AiStageStatus.FAILED -> stringResource(Res.string.ai_source_gen_status_failed)
    AiStageStatus.SKIPPED -> stringResource(Res.string.ai_source_gen_status_skipped)
}

@Composable
private fun stageStatusColor(status: AiStageStatus): Color {
    val colors = AppTheme.colors
    return when (status) {
        AiStageStatus.PENDING -> colors.summaryText
        AiStageStatus.RUNNING -> colors.accent
        AiStageStatus.PASSED -> colors.success
        AiStageStatus.WARNING -> colors.warning
        AiStageStatus.FAILED -> colors.error
        AiStageStatus.SKIPPED -> colors.summaryText
    }
}

private fun initialStagesSnapshot(): List<AiGenerateStageState> =
    AiGenerateStage.entries.mapIndexed { index, stage ->
        AiGenerateStageState(
            stage = stage,
            status = if (index == 0) AiStageStatus.RUNNING else AiStageStatus.PENDING,
        )
    }

private fun sanitizeStagesForError(stages: List<AiGenerateStageState>): List<AiGenerateStageState> =
    stages.map { state ->
        if (state.status == AiStageStatus.RUNNING) {
            state.copy(status = AiStageStatus.FAILED)
        } else {
            state
        }
    }

private fun formatLatency(latencyMs: Long): String {
    if (latencyMs <= 0L) return ""
    if (latencyMs < 1_000L) return "$latencyMs ms"
    val tenths = (latencyMs + 50L) / 100L
    return "${tenths / 10}.${tenths % 10} s"
}
