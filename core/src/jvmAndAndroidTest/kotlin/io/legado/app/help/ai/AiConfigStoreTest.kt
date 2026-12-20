package io.legado.app.help.ai

import io.legado.app.constant.PreferKey
import io.legado.app.help.config.AppConfigConstants
import io.legado.app.help.config.PreferenceProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiConfigStoreTest {

    private class InMemoryPreferenceProvider : PreferenceProvider {
        private val map = linkedMapOf<String, Any>()

        override fun getString(key: String, default: String): String =
            map[key] as? String ?: default

        override fun getStringOrNull(key: String): String? = map[key] as? String
        override fun getInt(key: String, default: Int): Int = map[key] as? Int ?: default
        override fun getBoolean(key: String, default: Boolean): Boolean = map[key] as? Boolean ?: default
        override fun getLong(key: String, default: Long): Long = map[key] as? Long ?: default
        override fun getFloat(key: String, default: Float): Float = map[key] as? Float ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun putInt(key: String, value: Int) { map[key] = value }
        override fun putBoolean(key: String, value: Boolean) { map[key] = value }
        override fun putLong(key: String, value: Long) { map[key] = value }
        override fun putFloat(key: String, value: Float) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
        override fun contains(key: String): Boolean = key in map
        override fun getAll(): Map<String, *> = map.toMap()
        override fun addPreferenceChangeListener(listener: (key: String) -> Unit): () -> Unit = {}
    }

    @Test
    fun `未配置时返回默认 Gemini 兼容配置且未就绪`() {
        val prefs = InMemoryPreferenceProvider()
        val config = AiConfigStore.load(prefs)

        assertEquals("https://generativelanguage.googleapis.com/v1beta/openai", config.baseUrl)
        assertEquals("gemini-3.8-flash", config.model)
        assertEquals("gemini-3.8-flash", AppConfigConstants.AI_API_MODEL_DEFAULT)
        assertEquals("", config.apiKey)
        assertFalse(config.isConfigured)
        assertFalse(AiConfigStore.isConfigured(prefs))
    }

    @Test
    fun `保存与读取往返会裁剪空白并支持清空 API Key`() {
        val prefs = InMemoryPreferenceProvider()
        AiConfigStore.save(
            AiApiConfig(
                baseUrl = "  https://api.openai.com/v1  ",
                apiKey = "  sk-test-secret-123456  ",
                model = "  gpt-4o-mini  ",
            ),
            prefs,
        )

        val loaded = AiConfigStore.load(prefs)
        assertEquals("https://api.openai.com/v1", loaded.baseUrl)
        assertEquals("sk-test-secret-123456", loaded.apiKey)
        assertEquals("gpt-4o-mini", loaded.model)
        assertTrue(loaded.isConfigured)
        assertTrue(AiConfigStore.isConfigured(prefs))

        // 清空 key 时移除存储键
        AiConfigStore.save(loaded.copy(apiKey = "   "), prefs)
        assertNull(prefs.getStringOrNull(PreferKey.aiApiKey))
        assertFalse(AiConfigStore.isConfigured(prefs))
    }

    @Test
    fun `toString 绝不泄漏明文 API Key`() {
        val secret = "AIzaSySecretKeyNeverLeak1234567890"
        val config = AiApiConfig(apiKey = secret)
        val text = config.toString()

        assertFalse(text.contains(secret))
        assertTrue(text.contains("<redacted>"))
    }

    @Test
    fun `根据 Base URL 正确匹配内置预设与自定义预设`() {
        assertEquals(
            AiApiConfig.PRESET_GEMINI,
            AiConfigStore.matchPreset("https://generativelanguage.googleapis.com/v1beta/openai"),
        )
        assertEquals(
            AiApiConfig.PRESET_GEMINI,
            AiConfigStore.matchPreset("https://generativelanguage.googleapis.com/v1beta/openai/"),
        )
        assertEquals(
            AiApiConfig.PRESET_GEMINI,
            AiConfigStore.matchPreset("https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"),
        )
        assertEquals(
            AiApiConfig.PRESET_GEMINI,
            AiConfigStore.matchPreset("https://generativelanguage.googleapis.com/v1beta/openai/models"),
        )
        assertEquals(
            AiApiConfig.PRESET_OPENAI,
            AiConfigStore.matchPreset("https://api.openai.com/v1/"),
        )
        assertEquals(
            AiApiConfig.PRESET_DEEPSEEK,
            AiConfigStore.matchPreset("https://api.deepseek.com/v1"),
        )
        assertEquals(
            AiApiConfig.PRESET_CUSTOM,
            AiConfigStore.matchPreset("https://openrouter.ai/api/v1"),
        )
    }

    @Test
    fun `内置预设使用 2026 最新默认与推荐模型且温度兼容判断准确`() {
        assertEquals("gemini-3.8-flash", AiApiConfig.DEFAULT_MODEL)
        assertEquals("gemini-3.8-flash", AiApiConfig.PRESET_GEMINI.defaultModel)
        assertEquals(
            listOf(
                "gemini-3.8-flash",
                "gemini-helium",
                "gemini-3.8-pro",
                "gemini-3.1-pro-preview",
                "gemini-3.1-flash-lite",
            ),
            AiApiConfig.PRESET_GEMINI.suggestedModels,
        )

        assertEquals("gpt-6.2-sol", AiApiConfig.PRESET_OPENAI.defaultModel)
        assertEquals(
            listOf("gpt-6.2-sol", "gpt-6.3-astra", "gpt-6.1-terra", "gpt-6-luna"),
            AiApiConfig.PRESET_OPENAI.suggestedModels,
        )

        assertEquals("deepseek-flash", AiApiConfig.PRESET_DEEPSEEK.defaultModel)
        assertEquals(
            listOf("deepseek-flash", "deepseek-v4-pro", "deepseek-chat", "deepseek-reasoner"),
            AiApiConfig.PRESET_DEEPSEEK.suggestedModels,
        )

        // 2026 标准模型均正常透传 temperature，仅已知拒收 temperature 的推理模型省略
        assertTrue(OpenAiCompatClient.supportsTemperature("gemini-3.8-flash"))
        assertTrue(OpenAiCompatClient.supportsTemperature("gemini-helium"))
        assertTrue(OpenAiCompatClient.supportsTemperature("gemini-3.8-pro"))
        assertTrue(OpenAiCompatClient.supportsTemperature("gpt-6.2-sol"))
        assertTrue(OpenAiCompatClient.supportsTemperature("gpt-6.3-astra"))
        assertTrue(OpenAiCompatClient.supportsTemperature("deepseek-flash"))
        assertTrue(OpenAiCompatClient.supportsTemperature("deepseek-v4-pro"))

        assertFalse(OpenAiCompatClient.supportsTemperature("deepseek-reasoner"))
        assertFalse(OpenAiCompatClient.supportsTemperature("o1"))
        assertFalse(OpenAiCompatClient.supportsTemperature("o3-mini"))
        assertFalse(OpenAiCompatClient.supportsTemperature("o4-mini"))
        assertFalse(OpenAiCompatClient.supportsTemperature("gpt-5"))
        assertFalse(OpenAiCompatClient.supportsTemperature("gpt-5-mini"))
    }
}
