package io.legado.app.help.ai

import io.legado.app.constant.PreferKey
import io.legado.app.help.config.AppConfigConstants
import io.legado.app.help.config.PreferenceProvider
import io.legado.app.help.config.PreferenceProviders

/**
 * OpenAI 兼容服务商预设项。
 *
 * [id] 为稳定标识；[baseUrl] 与 [defaultModel] 为空时表示自定义预设（不覆盖用户手动输入）。
 */
data class AiApiPreset(
    val id: String,
    val name: String,
    val baseUrl: String,
    val defaultModel: String,
    val suggestedModels: List<String> = listOf(defaultModel).filter { it.isNotBlank() },
) {
    val isCustom: Boolean get() = id == AiApiConfig.PRESET_CUSTOM_ID
}

/**
 * AI 接口配置 (OpenAI 兼容 `/chat/completions`)。
 *
 * [toString] 恒脱敏 [apiKey]，防止日志/异常/调试输出泄漏凭据。
 */
data class AiApiConfig(
    val baseUrl: String = DEFAULT_BASE_URL,
    val apiKey: String = "",
    val model: String = DEFAULT_MODEL,
) {
    val isConfigured: Boolean
        get() = apiKey.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank()

    fun normalized(): AiApiConfig = copy(
        baseUrl = baseUrl.trim().ifBlank { DEFAULT_BASE_URL },
        apiKey = apiKey.trim(),
        model = model.trim().ifBlank { DEFAULT_MODEL },
    )

    override fun toString(): String {
        val maskedKey = if (apiKey.isBlank()) "<empty>" else "<redacted>"
        return "AiApiConfig(baseUrl='$baseUrl', model='$model', apiKey=$maskedKey)"
    }

    companion object {
        const val DEFAULT_BASE_URL: String = AppConfigConstants.AI_API_BASE_URL_DEFAULT
        const val DEFAULT_MODEL: String = AppConfigConstants.AI_API_MODEL_DEFAULT

        const val PRESET_GEMINI_ID = "gemini"
        const val PRESET_OPENAI_ID = "openai"
        const val PRESET_DEEPSEEK_ID = "deepseek"
        const val PRESET_CUSTOM_ID = "custom"

        val PRESET_GEMINI = AiApiPreset(
            id = PRESET_GEMINI_ID,
            name = "Gemini",
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
            defaultModel = "gemini-3.8-flash",
            suggestedModels = listOf(
                "gemini-3.8-flash",
                "gemini-helium",
                "gemini-3.8-pro",
                "gemini-3.1-pro-preview",
                "gemini-3.1-flash-lite",
            ),
        )

        val PRESET_OPENAI = AiApiPreset(
            id = PRESET_OPENAI_ID,
            name = "OpenAI",
            baseUrl = "https://api.openai.com/v1",
            defaultModel = "gpt-6.2-sol",
            suggestedModels = listOf(
                "gpt-6.2-sol",
                "gpt-6.3-astra",
                "gpt-6.1-terra",
                "gpt-6-luna",
            ),
        )

        val PRESET_DEEPSEEK = AiApiPreset(
            id = PRESET_DEEPSEEK_ID,
            name = "DeepSeek",
            baseUrl = "https://api.deepseek.com/v1",
            defaultModel = "deepseek-flash",
            suggestedModels = listOf(
                "deepseek-flash",
                "deepseek-v4-pro",
                "deepseek-chat",
                "deepseek-reasoner",
            ),
        )

        val PRESET_CUSTOM = AiApiPreset(
            id = PRESET_CUSTOM_ID,
            name = "Custom",
            baseUrl = "",
            defaultModel = "",
            suggestedModels = emptyList(),
        )

        val PRESETS: List<AiApiPreset> = listOf(
            PRESET_GEMINI,
            PRESET_OPENAI,
            PRESET_DEEPSEEK,
            PRESET_CUSTOM,
        )
    }
}

/**
 * AI 接口配置持久化入口（基于 [PreferenceProviders]，四端共享）。
 *
 * 读取与写入均委托 [PreferenceProvider]（Android 与 AppConfig 同源 defaultSharedPreferences，
 * Desktop/iOS/OHOS 走各端 PreferenceProvider 实现）。
 */
object AiConfigStore {

    fun load(prefs: PreferenceProvider = PreferenceProviders.get()): AiApiConfig {
        val baseUrl = prefs.getStringOrNull(PreferKey.aiApiBaseUrl)?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: AiApiConfig.DEFAULT_BASE_URL
        val apiKey = prefs.getStringOrNull(PreferKey.aiApiKey)?.trim().orEmpty()
        val model = prefs.getStringOrNull(PreferKey.aiApiModel)?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: AiApiConfig.DEFAULT_MODEL
        return AiApiConfig(
            baseUrl = baseUrl,
            apiKey = apiKey,
            model = model,
        )
    }

    fun save(
        config: AiApiConfig,
        prefs: PreferenceProvider = PreferenceProviders.get(),
    ) {
        val cleanBaseUrl = config.baseUrl.trim().ifBlank { AiApiConfig.DEFAULT_BASE_URL }
        val cleanApiKey = config.apiKey.trim()
        val cleanModel = config.model.trim().ifBlank { AiApiConfig.DEFAULT_MODEL }
        prefs.putString(PreferKey.aiApiBaseUrl, cleanBaseUrl)
        if (cleanApiKey.isEmpty()) {
            prefs.remove(PreferKey.aiApiKey)
        } else {
            prefs.putString(PreferKey.aiApiKey, cleanApiKey)
        }
        prefs.putString(PreferKey.aiApiModel, cleanModel)
    }

    fun isConfigured(prefs: PreferenceProvider = PreferenceProviders.get()): Boolean =
        load(prefs).isConfigured

    /**
     * 根据当前 [baseUrl] 匹配内置预设（末尾斜杠、`/chat/completions` 或 `/models` 不影响匹配），
     * 未命中时返回 [AiApiConfig.PRESET_CUSTOM]。
     */
    fun matchPreset(baseUrl: String): AiApiPreset {
        val normalized = baseUrl.trim()
            .substringBefore('?')
            .substringBefore('#')
            .trimEnd('/')
            .removeSuffix("/chat/completions")
            .removeSuffix("/models")
            .trimEnd('/')
        return AiApiConfig.PRESETS.firstOrNull { preset ->
            preset.baseUrl.isNotEmpty() &&
                normalized.equals(preset.baseUrl.trimEnd('/'), ignoreCase = true)
        } ?: AiApiConfig.PRESET_CUSTOM
    }
}
