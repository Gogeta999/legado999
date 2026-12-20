package io.legado.app.ui.config

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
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
import io.legado.app.ui.compose.component.AppTextButton
import io.legado.app.ui.compose.component.AppTextField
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
import legado.ui.generated.resources.ai_api_invalid_base_url
import legado.ui.generated.resources.ai_api_key
import legado.ui.generated.resources.ai_api_key_hide
import legado.ui.generated.resources.ai_api_key_placeholder
import legado.ui.generated.resources.ai_api_key_show
import legado.ui.generated.resources.ai_api_model
import legado.ui.generated.resources.ai_api_preset_custom
import legado.ui.generated.resources.ai_api_preset_label
import legado.ui.generated.resources.ai_api_suggested_models
import legado.ui.generated.resources.ai_api_test_connection
import legado.ui.generated.resources.ai_api_test_failed
import legado.ui.generated.resources.ai_api_test_reply_prefix
import legado.ui.generated.resources.ai_api_test_success
import legado.ui.generated.resources.ai_api_testing
import legado.ui.generated.resources.cancel
import legado.ui.generated.resources.ic_visibility
import legado.ui.generated.resources.ic_visibility_off
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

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

    val maskedTransformation = remember { PasswordVisualTransformation() }
    val customPresetLabel = stringResource(Res.string.ai_api_preset_custom)
    val invalidBaseUrlFallback = stringResource(Res.string.ai_api_invalid_base_url)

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
                                selectedPresetId = preset.id
                                if (!preset.isCustom) {
                                    baseUrl = preset.baseUrl
                                    model = preset.defaultModel
                                    baseUrlError = null
                                    cancelAndClearTest()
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
                        baseUrl = newUrl
                        baseUrlError = null
                        cancelAndClearTest()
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
                onValueChange = {
                    apiKey = it
                    cancelAndClearTest()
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

            // Model + 预设推荐模型快捷点选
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
