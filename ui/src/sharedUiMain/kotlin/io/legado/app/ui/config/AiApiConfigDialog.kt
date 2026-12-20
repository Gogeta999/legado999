package io.legado.app.ui.config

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.constant.PreferKey
import io.legado.app.help.ai.AiApiConfig
import io.legado.app.help.ai.AiApiPreset
import io.legado.app.help.ai.AiBookSourceService
import io.legado.app.help.ai.AiConfigStore
import io.legado.app.help.ai.AiConnectionTestResult
import io.legado.app.help.ai.OpenAiCompatClient
import io.legado.app.help.coroutine.IoDispatcher
import io.legado.app.ui.compose.component.AppDialogScaffold
import io.legado.app.ui.compose.component.AppDialogSizes
import io.legado.app.ui.compose.component.AppRadioButton
import io.legado.app.ui.compose.component.AppTextButton
import io.legado.app.ui.compose.component.AppTextField
import io.legado.app.ui.compose.component.FastScrollLazyColumn
import io.legado.app.ui.compose.component.RadioChip
import io.legado.app.ui.compose.preference.rememberPrefState
import io.legado.app.ui.compose.theme.AppTheme
import io.legado.app.ui.compose.theme.AppTheme.DesignTokens
import io.legado.app.ui.compose.theme.LocalEInk
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import legado.ui.generated.resources.Res
import legado.ui.generated.resources.action_save
import legado.ui.generated.resources.ai_api_base_url
import legado.ui.generated.resources.ai_api_config
import legado.ui.generated.resources.ai_api_config_configured_summary
import legado.ui.generated.resources.ai_api_config_unconfigured
import legado.ui.generated.resources.ai_api_endpoint_preview
import legado.ui.generated.resources.ai_api_fetch_models
import legado.ui.generated.resources.ai_api_fetch_models_failed
import legado.ui.generated.resources.ai_api_fetching_models
import legado.ui.generated.resources.ai_api_invalid_base_url
import legado.ui.generated.resources.ai_api_key
import legado.ui.generated.resources.ai_api_key_hide
import legado.ui.generated.resources.ai_api_key_placeholder
import legado.ui.generated.resources.ai_api_key_show
import legado.ui.generated.resources.ai_api_model
import legado.ui.generated.resources.ai_api_model_picker_count
import legado.ui.generated.resources.ai_api_model_picker_count_latency
import legado.ui.generated.resources.ai_api_model_picker_empty
import legado.ui.generated.resources.ai_api_model_picker_filtered_count
import legado.ui.generated.resources.ai_api_model_picker_search_hint
import legado.ui.generated.resources.ai_api_model_picker_title
import legado.ui.generated.resources.ai_api_pick_fetched_models
import legado.ui.generated.resources.ai_api_preset_custom
import legado.ui.generated.resources.ai_api_preset_label
import legado.ui.generated.resources.ai_api_suggested_models
import legado.ui.generated.resources.ai_api_test_connection
import legado.ui.generated.resources.ai_api_test_failed
import legado.ui.generated.resources.ai_api_test_reply_prefix
import legado.ui.generated.resources.ai_api_test_success
import legado.ui.generated.resources.ai_api_testing
import legado.ui.generated.resources.cancel
import legado.ui.generated.resources.clear
import legado.ui.generated.resources.ic_arrow_drop_down
import legado.ui.generated.resources.ic_baseline_close
import legado.ui.generated.resources.ic_refresh_black_24dp
import legado.ui.generated.resources.ic_search
import legado.ui.generated.resources.ic_visibility
import legado.ui.generated.resources.ic_visibility_off
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private val MODEL_FILTER_WHITESPACE_REGEX = Regex("\\s+")

/**
 * 跟随偏好变更实时计算「AI 接口配置」设置项副标题（不暴露任何 API Key 片段）。
 */
@Composable
fun rememberAiApiSummary(): String {
    val apiKey by rememberPrefState(PreferKey.aiApiKey) {
        it.getStringOrNull(PreferKey.aiApiKey)?.trim().orEmpty()
    }
    val baseUrl by rememberPrefState(PreferKey.aiApiBaseUrl) {
        it.getStringOrNull(PreferKey.aiApiBaseUrl)?.trim().orEmpty()
    }
    val model by rememberPrefState(PreferKey.aiApiModel) {
        it.getStringOrNull(PreferKey.aiApiModel)?.trim().orEmpty()
    }
    if (apiKey.isEmpty()) {
        return stringResource(Res.string.ai_api_config_unconfigured)
    }
    val effectiveBaseUrl = baseUrl.ifEmpty { AiApiConfig.DEFAULT_BASE_URL }
    val effectiveModel = model.ifEmpty { AiApiConfig.DEFAULT_MODEL }
    val preset = AiConfigStore.matchPreset(effectiveBaseUrl)
    val providerLabel = if (preset.isCustom) {
        stringResource(Res.string.ai_api_preset_custom)
    } else {
        preset.name
    }
    return stringResource(Res.string.ai_api_config_configured_summary, providerLabel, effectiveModel)
}

/**
 * 可复用 AI 接口配置对话框（OpenAI 兼容接口：Base URL / API Key / Model）。
 *
 * 供「我的」设置页（TVBox 源条目下方）以及书源调试/编辑页的 AI 修复弹窗内联调用。
 *
 * 交互要点：
 * - 服务商快捷预设（Gemini / OpenAI / DeepSeek / 自定义）：点选预设仅填充 Base URL 与默认 Model，不清空已有 API Key。
 * - API Key 默认掩码显示，提供眼睛图标切换明文/密文，且严禁写入任何日志。
 * - 支持「拉取模型」远端获取 `/models` 列表并打开可搜索筛选的模型选择弹窗，同时保留常用模型快捷标签与手动输入。
 * - 底部提供「测试连接」按钮（使用当前编辑中的草稿发起测试，支持加载态与成功/失败内联反馈）。
 * - 保存时通过 [AiConfigStore.save] 落盘并触发 [onSaved] 与 [onDismiss]。
 *
 * @param onDismiss 关闭对话框回调
 * @param onSaved 保存成功回调，携带规范化后的 [AiApiConfig]
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiApiConfigDialog(
    onDismiss: () -> Unit,
    onSaved: (AiApiConfig) -> Unit = {},
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val initialConfig = remember { AiConfigStore.load() }

    var baseUrl by remember { mutableStateOf(initialConfig.baseUrl) }
    var apiKey by remember { mutableStateOf(initialConfig.apiKey) }
    var model by remember { mutableStateOf(initialConfig.model) }
    var selectedPresetId by remember {
        mutableStateOf(AiConfigStore.matchPreset(initialConfig.baseUrl).id)
    }
    var apiKeyVisible by remember { mutableStateOf(false) }
    var baseUrlError by remember { mutableStateOf<String?>(null) }

    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<AiConnectionTestResult?>(null) }
    var testJob by remember { mutableStateOf<Job?>(null) }
    var testRunId by remember { mutableIntStateOf(0) }

    var fetchingModels by remember { mutableStateOf(false) }
    var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var fetchLatencyMs by remember { mutableStateOf<Long?>(null) }
    var fetchError by remember { mutableStateOf<String?>(null) }
    var showModelPicker by remember { mutableStateOf(false) }
    var fetchJob by remember { mutableStateOf<Job?>(null) }
    var fetchRunId by remember { mutableIntStateOf(0) }

    val maskedTransformation = remember { PasswordVisualTransformation() }
    val customPresetLabel = stringResource(Res.string.ai_api_preset_custom)
    val invalidBaseUrlFallback = stringResource(Res.string.ai_api_invalid_base_url)
    val fetchFailedFallback = stringResource(Res.string.ai_api_fetch_models_failed)

    val activePreset: AiApiPreset? = remember(selectedPresetId) {
        AiApiConfig.PRESETS.firstOrNull { it.id == selectedPresetId }
    }
    val endpointPreview: String? = remember(baseUrl) {
        val candidate = baseUrl.trim().ifEmpty { AiApiConfig.DEFAULT_BASE_URL }
        runCatching { OpenAiCompatClient.normalizeChatCompletionsUrl(candidate) }.getOrNull()
    }

    fun cancelAndClearTest() {
        testRunId++
        testJob?.cancel()
        testJob = null
        testing = false
        testResult = null
    }

    fun cancelFetchModels(
        clearFetched: Boolean = false,
        clearError: Boolean = true,
    ) {
        fetchRunId++
        fetchJob?.cancel()
        fetchJob = null
        fetchingModels = false
        if (clearError) {
            fetchError = null
        }
        if (clearFetched) {
            fetchedModels = emptyList()
            fetchLatencyMs = null
            showModelPicker = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            testRunId++
            testJob?.cancel()
            testJob = null
            fetchRunId++
            fetchJob?.cancel()
            fetchJob = null
        }
    }

    val startFetchModels: () -> Unit = {
        val draftBaseUrl = baseUrl.trim()
        var urlValid = true
        if (draftBaseUrl.isNotEmpty()) {
            val check = runCatching {
                OpenAiCompatClient.normalizeModelsUrl(draftBaseUrl)
            }
            if (check.isFailure) {
                baseUrlError = check.exceptionOrNull()?.message ?: invalidBaseUrlFallback
                urlValid = false
            }
        }
        if (urlValid) {
            baseUrlError = null
            cancelFetchModels(clearFetched = false, clearError = true)
            val runId = ++fetchRunId
            fetchingModels = true
            val draft = AiApiConfig(
                baseUrl = draftBaseUrl,
                apiKey = apiKey.trim(),
                model = model.trim(),
            )
            fetchJob = scope.launch {
                try {
                    val res = withContext(IoDispatcher) {
                        AiBookSourceService.default.fetchModels(draft)
                    }
                    if (fetchRunId == runId) {
                        if (res.success && res.models.isNotEmpty()) {
                            fetchedModels = res.models
                            fetchLatencyMs = res.latencyMs
                            fetchError = null
                            showModelPicker = true
                        } else {
                            fetchError = res.errorMessage?.takeIf { it.isNotBlank() }
                                ?: fetchFailedFallback
                        }
                    }
                } finally {
                    if (fetchRunId == runId) {
                        fetchingModels = false
                        fetchJob = null
                    }
                }
            }
        }
    }

    LaunchedEffect(testing, testResult) {
        if (testing || testResult != null) {
            if (eInk) {
                scrollState.scrollTo(scrollState.maxValue)
            } else {
                scrollState.animateScrollTo(scrollState.maxValue)
            }
        }
    }

    val dismissSafely: () -> Unit = {
        cancelAndClearTest()
        cancelFetchModels(clearFetched = false, clearError = false)
        showModelPicker = false
        onDismiss()
    }

    AppDialogScaffold(
        onDismissRequest = dismissSafely,
        title = stringResource(Res.string.ai_api_config),
        properties = AppDialogSizes.properties(),
        contentPadding = PaddingValues(0.dp),
        bottomBar = {
            if (testing) {
                Row(
                    modifier = Modifier.padding(
                        horizontal = DesignTokens.spacingDefault,
                        vertical = DesignTokens.spacingDefault,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = colors.accent,
                    )
                    Text(
                        text = stringResource(Res.string.ai_api_testing),
                        color = colors.secondaryText,
                        fontWeight = DesignTokens.headingWeight,
                    )
                }
            } else {
                AppTextButton(text = stringResource(Res.string.ai_api_test_connection)) {
                    val draftBaseUrl = baseUrl.trim()
                    if (draftBaseUrl.isNotEmpty()) {
                        val check = runCatching {
                            OpenAiCompatClient.normalizeChatCompletionsUrl(draftBaseUrl)
                        }
                        if (check.isFailure) {
                            baseUrlError = check.exceptionOrNull()?.message ?: invalidBaseUrlFallback
                            return@AppTextButton
                        }
                    }
                    baseUrlError = null
                    cancelAndClearTest()
                    val runId = ++testRunId
                    testing = true
                    val draft = AiApiConfig(
                        baseUrl = draftBaseUrl,
                        apiKey = apiKey.trim(),
                        model = model.trim(),
                    )
                    testJob = scope.launch {
                        try {
                            val res = withContext(IoDispatcher) {
                                AiBookSourceService.default.testConnection(draft)
                            }
                            if (testRunId == runId) {
                                testResult = res
                            }
                        } finally {
                            if (testRunId == runId) {
                                testing = false
                                testJob = null
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            AppTextButton(
                text = stringResource(Res.string.cancel),
                color = colors.secondaryText,
                onClick = dismissSafely,
            )
            AppTextButton(text = stringResource(Res.string.action_save)) {
                val trimmedBaseUrl = baseUrl.trim()
                if (trimmedBaseUrl.isNotEmpty()) {
                    val check = runCatching {
                        OpenAiCompatClient.normalizeChatCompletionsUrl(trimmedBaseUrl)
                    }
                    if (check.isFailure) {
                        baseUrlError = check.exceptionOrNull()?.message ?: invalidBaseUrlFallback
                        return@AppTextButton
                    }
                }
                baseUrlError = null
                cancelAndClearTest()
                cancelFetchModels(clearFetched = false, clearError = false)
                showModelPicker = false
                val saved = AiApiConfig(
                    baseUrl = trimmedBaseUrl,
                    apiKey = apiKey.trim(),
                    model = model.trim(),
                ).normalized()
                AiConfigStore.save(saved)
                onSaved(saved)
                onDismiss()
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(scrollState)
                .padding(
                    horizontal = DesignTokens.spacingLg,
                    vertical = DesignTokens.spacingMd,
                ),
            verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingMd),
        ) {
            // 服务商预设快捷切换（点选预设填充 Base URL + 推荐模型，保留已有 API Key）
            Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault)) {
                Text(
                    text = stringResource(Res.string.ai_api_preset_label),
                    color = colors.secondaryText,
                    fontSize = 13.sp,
                    fontWeight = DesignTokens.headingWeight,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
                    verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
                ) {
                    AiApiConfig.PRESETS.forEach { preset ->
                        val chipLabel = if (preset.isCustom) customPresetLabel else preset.name
                        RadioChip(
                            text = chipLabel,
                            checked = selectedPresetId == preset.id,
                            onClick = {
                                val switchedPreset = selectedPresetId != preset.id
                                selectedPresetId = preset.id
                                if (!preset.isCustom) {
                                    val urlChanged = baseUrl.trim() != preset.baseUrl
                                    baseUrl = preset.baseUrl
                                    model = preset.defaultModel
                                    baseUrlError = null
                                    cancelAndClearTest()
                                    if (switchedPreset || urlChanged) {
                                        cancelFetchModels(clearFetched = true, clearError = true)
                                    }
                                }
                            },
                        )
                    }
                }
            }

            // Base URL
            Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs)) {
                AppTextField(
                    value = baseUrl,
                    onValueChange = { newUrl ->
                        val trimmedChanged = newUrl.trim() != baseUrl.trim()
                        baseUrl = newUrl
                        baseUrlError = null
                        cancelAndClearTest()
                        cancelFetchModels(clearFetched = trimmedChanged, clearError = true)
                        selectedPresetId = AiConfigStore.matchPreset(newUrl).id
                    },
                    label = stringResource(Res.string.ai_api_base_url),
                    placeholder = AiApiConfig.DEFAULT_BASE_URL,
                    isError = baseUrlError != null,
                    errorMessage = baseUrlError,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (baseUrlError == null && endpointPreview != null) {
                    Text(
                        text = stringResource(Res.string.ai_api_endpoint_preview, endpointPreview),
                        color = colors.summaryText,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = DesignTokens.spacingXs),
                    )
                }
            }

            // API Key（默认掩码 + 显隐切换，不打日志）
            AppTextField(
                value = apiKey,
                onValueChange = { newKey ->
                    val trimmedChanged = newKey.trim() != apiKey.trim()
                    apiKey = newKey
                    cancelAndClearTest()
                    cancelFetchModels(clearFetched = trimmedChanged, clearError = true)
                },
                label = stringResource(Res.string.ai_api_key),
                placeholder = stringResource(Res.string.ai_api_key_placeholder),
                singleLine = true,
                visualTransformation = if (apiKeyVisible) {
                    VisualTransformation.None
                } else {
                    maskedTransformation
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Next,
                ),
                trailingIcon = {
                    IconButton(onClick = { apiKeyVisible = !apiKeyVisible }) {
                        Icon(
                            painter = painterResource(
                                if (apiKeyVisible) {
                                    Res.drawable.ic_visibility
                                } else {
                                    Res.drawable.ic_visibility_off
                                },
                            ),
                            contentDescription = stringResource(
                                if (apiKeyVisible) {
                                    Res.string.ai_api_key_hide
                                } else {
                                    Res.string.ai_api_key_show
                                },
                            ),
                            tint = colors.secondaryText,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )

            // Model + 远端拉取模型 + 预设推荐模型快捷点选
            Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault)) {
                AppTextField(
                    value = model,
                    onValueChange = {
                        model = it
                        cancelAndClearTest()
                    },
                    label = stringResource(Res.string.ai_api_model),
                    placeholder = activePreset?.defaultModel?.takeIf { it.isNotBlank() }
                        ?: AiApiConfig.DEFAULT_MODEL,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
                    verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
                ) {
                    AiFetchModelsButton(
                        fetching = fetchingModels,
                        onClick = startFetchModels,
                    )
                    if (fetchedModels.isNotEmpty()) {
                        AiPickFetchedModelsButton(
                            count = fetchedModels.size,
                            enabled = !fetchingModels,
                            onClick = { showModelPicker = true },
                        )
                    }
                }
                val currentFetchError = fetchError
                if (!fetchingModels && !currentFetchError.isNullOrBlank()) {
                    AiFetchErrorBanner(errorMessage = currentFetchError)
                }
                val suggestedModels = activePreset?.suggestedModels.orEmpty()
                if (suggestedModels.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs)) {
                        Text(
                            text = stringResource(Res.string.ai_api_suggested_models),
                            color = colors.summaryText,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = DesignTokens.spacingXs),
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
                            verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
                        ) {
                            suggestedModels.forEach { suggested ->
                                RadioChip(
                                    text = suggested,
                                    checked = model.trim() == suggested,
                                    onClick = {
                                        model = suggested
                                        cancelAndClearTest()
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 测试连接内联反馈
            if (testing || testResult != null) {
                AiTestStatusBanner(
                    testing = testing,
                    result = testResult,
                )
            }
        }
    }

    if (showModelPicker && fetchedModels.isNotEmpty()) {
        AiModelPickerDialog(
            models = fetchedModels,
            currentModel = model,
            latencyMs = fetchLatencyMs,
            onSelect = { selected ->
                model = selected
                cancelAndClearTest()
                showModelPicker = false
            },
            onDismiss = { showModelPicker = false },
        )
    }
}

@Composable
private fun AiFetchModelsButton(
    fetching: Boolean,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val shape = DesignTokens.shapeTag
    val bgColor = when {
        eInk -> Color.Transparent
        fetching -> colors.surfaceCard
        else -> colors.accentSurface
    }
    val borderColor = when {
        fetching -> colors.border
        eInk -> colors.accent
        else -> colors.accentBorder
    }
    val fgColor = if (fetching) colors.secondaryText else colors.accent

    Row(
        modifier = Modifier
            .clip(shape)
            .background(bgColor)
            .border(DesignTokens.strokeThin, borderColor, shape)
            .clickable(
                enabled = !fetching,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(
                horizontal = DesignTokens.spacingMd,
                vertical = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
    ) {
        if (fetching) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = colors.accent,
            )
        } else {
            Icon(
                painter = painterResource(Res.drawable.ic_refresh_black_24dp),
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(15.dp),
            )
        }
        Text(
            text = stringResource(
                if (fetching) {
                    Res.string.ai_api_fetching_models
                } else {
                    Res.string.ai_api_fetch_models
                },
            ),
            color = fgColor,
            fontSize = 13.5.sp,
            fontWeight = DesignTokens.headingWeight,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AiPickFetchedModelsButton(
    count: Int,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val shape = DesignTokens.shapeTag
    val bgColor = if (eInk) Color.Transparent else colors.surfaceCard
    val borderColor = when {
        !enabled -> colors.border
        eInk -> colors.primaryText
        else -> colors.border
    }
    val fgColor = if (enabled) colors.primaryText else colors.textDisabled

    Row(
        modifier = Modifier
            .clip(shape)
            .background(bgColor)
            .border(DesignTokens.strokeThin, borderColor, shape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(
                start = DesignTokens.spacingMd,
                end = DesignTokens.spacingDefault,
                top = 6.dp,
                bottom = 6.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
    ) {
        Text(
            text = stringResource(Res.string.ai_api_pick_fetched_models, count),
            color = fgColor,
            fontSize = 13.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Icon(
            painter = painterResource(Res.drawable.ic_arrow_drop_down),
            contentDescription = null,
            tint = if (enabled) colors.secondaryText else colors.textDisabled,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Composable
private fun AiFetchErrorBanner(
    errorMessage: String,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val shape = DesignTokens.shapeDefault
    val accentColor = colors.error
    val bgColor = if (eInk) Color.Transparent else accentColor.copy(alpha = 0.10f)
    val borderColor = if (eInk) accentColor else accentColor.copy(alpha = 0.35f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .border(DesignTokens.strokeThin, borderColor, shape)
            .padding(
                horizontal = DesignTokens.spacingMd,
                vertical = DesignTokens.spacingDefault,
            ),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
    ) {
        Text(
            text = stringResource(Res.string.ai_api_fetch_models_failed),
            color = accentColor,
            fontSize = 13.sp,
            fontWeight = DesignTokens.headingWeight,
        )
        Text(
            text = errorMessage,
            color = colors.primaryText,
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun AiModelPickerDialog(
    models: List<String>,
    currentModel: String,
    latencyMs: Long?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val distinctModels = remember(models) { models.distinct() }
    val currentTrimmed = remember(currentModel) { currentModel.trim() }
    var query by remember { mutableStateOf("") }
    val trimmedQuery = query.trim()

    val filteredModels = remember(distinctModels, trimmedQuery) {
        if (trimmedQuery.isEmpty()) {
            distinctModels
        } else {
            val tokens = trimmedQuery
                .split(MODEL_FILTER_WHITESPACE_REGEX)
                .filter { it.isNotEmpty() }
            distinctModels.filter { candidate ->
                tokens.all { token -> candidate.contains(token, ignoreCase = true) }
            }
        }
    }

    val initialSelectedIndex = remember(distinctModels, currentTrimmed) {
        distinctModels.indexOfFirst { it == currentTrimmed }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialSelectedIndex)
    var hasTypedQuery by remember { mutableStateOf(false) }

    LaunchedEffect(trimmedQuery) {
        if (trimmedQuery.isNotEmpty()) {
            hasTypedQuery = true
            if (filteredModels.isNotEmpty()) {
                listState.scrollToItem(0)
            }
        } else if (hasTypedQuery && filteredModels.isNotEmpty()) {
            listState.scrollToItem(initialSelectedIndex)
        }
    }

    val positiveLatencyMs = latencyMs?.takeIf { it > 0L }
    val subtitle = when {
        trimmedQuery.isNotEmpty() -> stringResource(
            Res.string.ai_api_model_picker_filtered_count,
            filteredModels.size,
            distinctModels.size,
        )

        positiveLatencyMs != null -> stringResource(
            Res.string.ai_api_model_picker_count_latency,
            distinctModels.size,
            positiveLatencyMs,
        )

        else -> stringResource(Res.string.ai_api_model_picker_count, distinctModels.size)
    }

    AppDialogScaffold(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.ai_api_model_picker_title),
        subtitle = subtitle,
        properties = AppDialogSizes.properties(),
        contentPadding = PaddingValues(0.dp),
        fullHeight = true,
        bottomBar = {
            Spacer(Modifier.weight(1f))
            AppTextButton(
                text = stringResource(Res.string.cancel),
                color = colors.secondaryText,
                onClick = onDismiss,
            )
        },
    ) {
        AppTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(Res.string.ai_api_model_picker_search_hint),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            leadingIcon = {
                Icon(
                    painter = painterResource(Res.drawable.ic_search),
                    contentDescription = null,
                    tint = colors.summaryText,
                    modifier = Modifier.size(18.dp),
                )
            },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { query = "" }) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_baseline_close),
                            contentDescription = stringResource(Res.string.clear),
                            tint = colors.secondaryText,
                        )
                    }
                }
            } else {
                null
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = DesignTokens.spacingLg,
                    vertical = DesignTokens.spacingDefault,
                ),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(DesignTokens.strokeThin)
                .background(colors.border),
        )
        if (filteredModels.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(DesignTokens.spacingXl),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(Res.string.ai_api_model_picker_empty),
                    color = colors.secondaryText,
                    fontSize = 14.sp,
                )
            }
        } else {
            FastScrollLazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(vertical = DesignTokens.spacingXs),
            ) {
                items(filteredModels, key = { it }) { modelId ->
                    val selected = modelId == currentTrimmed
                    val rowBg = if (selected && !eInk) colors.accentSurface else Color.Transparent
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(rowBg)
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onSelect(modelId) },
                            )
                            .padding(
                                horizontal = DesignTokens.spacingLg,
                                vertical = DesignTokens.spacingMd,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingMd),
                    ) {
                        AppRadioButton(selected = selected, onClick = null)
                        Text(
                            text = modelId,
                            color = if (selected && !eInk) colors.accent else colors.primaryText,
                            fontWeight = if (selected) DesignTokens.headingWeight else null,
                            fontSize = 14.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AiTestStatusBanner(
    testing: Boolean,
    result: AiConnectionTestResult?,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val shape = DesignTokens.shapeDefault

    val accentColor = when {
        testing -> colors.accent
        result?.success == true -> colors.success
        else -> colors.error
    }
    val bgColor = when {
        eInk -> Color.Transparent
        testing -> colors.surfaceCard
        else -> accentColor.copy(alpha = 0.10f)
    }
    val borderColor = when {
        testing -> colors.border
        eInk -> accentColor
        else -> accentColor.copy(alpha = 0.35f)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .border(DesignTokens.strokeThin, borderColor, shape)
            .padding(DesignTokens.spacingMd),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.spacingXs),
    ) {
        if (testing) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DesignTokens.spacingDefault),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = colors.accent,
                )
                Text(
                    text = stringResource(Res.string.ai_api_testing),
                    color = colors.primaryText,
                    fontSize = 13.5.sp,
                    fontWeight = DesignTokens.headingWeight,
                )
            }
        } else if (result != null) {
            if (result.success) {
                Text(
                    text = stringResource(
                        Res.string.ai_api_test_success,
                        result.latencyMs,
                        result.model,
                    ),
                    color = accentColor,
                    fontSize = 13.5.sp,
                    fontWeight = DesignTokens.headingWeight,
                )
                if (result.replyPreview.isNotBlank()) {
                    Text(
                        text = stringResource(Res.string.ai_api_test_reply_prefix, result.replyPreview),
                        color = colors.secondaryText,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = stringResource(Res.string.ai_api_test_failed),
                    color = accentColor,
                    fontSize = 13.5.sp,
                    fontWeight = DesignTokens.headingWeight,
                )
                val errMsg = result.errorMessage
                if (!errMsg.isNullOrBlank()) {
                    Text(
                        text = errMsg,
                        color = colors.primaryText,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                }
            }
        }
    }
}
