package io.legado.app.help.ai

import io.legado.app.utils.parseToJsonElementLenient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenAiCompatClientTest {

    @Test
    fun `规范化各类 OpenAI 兼容 Base URL`() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            OpenAiCompatClient.normalizeChatCompletionsUrl(
                "https://generativelanguage.googleapis.com/v1beta/openai"
            ),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            OpenAiCompatClient.normalizeChatCompletionsUrl(
                "https://generativelanguage.googleapis.com/v1beta/openai/"
            ),
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            OpenAiCompatClient.normalizeChatCompletionsUrl("https://api.openai.com/v1"),
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            OpenAiCompatClient.normalizeChatCompletionsUrl("https://api.openai.com/v1/"),
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            OpenAiCompatClient.normalizeChatCompletionsUrl("https://api.openai.com"),
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            OpenAiCompatClient.normalizeChatCompletionsUrl("https://api.openai.com/"),
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            OpenAiCompatClient.normalizeChatCompletionsUrl("https://api.openai.com/v1/chat/completions"),
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            OpenAiCompatClient.normalizeChatCompletionsUrl("https://api.openai.com/v1/chat/completions/"),
        )
        assertEquals(
            "https://my.openai.azure.com/openai/deployments/d1/chat/completions?api-version=2024-06-01",
            OpenAiCompatClient.normalizeChatCompletionsUrl(
                "https://my.openai.azure.com/openai/deployments/d1/chat/completions?api-version=2024-06-01"
            ),
        )
        assertEquals(
            "https://api.deepseek.com/v1/chat/completions",
            OpenAiCompatClient.normalizeChatCompletionsUrl("HTTPS://api.deepseek.com/v1"),
        )
        assertEquals(
            "http://127.0.0.1:11434/v1/chat/completions",
            OpenAiCompatClient.normalizeChatCompletionsUrl("http://127.0.0.1:11434"),
        )
    }

    @Test
    fun `非法 Base URL 抛出 IllegalArgumentException`() {
        val invalidUrls = listOf("", "   ", "api.openai.com/v1", "ftp://api.openai.com/v1", "https://")
        for (url in invalidUrls) {
            val failed = runCatching { OpenAiCompatClient.normalizeChatCompletionsUrl(url) }.isFailure
            assertTrue("Expected failure for: '$url'", failed)
        }
    }

    @Test
    fun `chatCompletions 发送正确头与请求体并解析字符串及多段数组响应`() = runBlocking {
        var capturedUrl = ""
        var capturedHeaders: Map<String, String> = emptyMap()
        var capturedBody = ""

        val client = OpenAiCompatClient { url, headers, body, _ ->
            capturedUrl = url
            capturedHeaders = headers
            capturedBody = body
            AiHttpResponse(
                code = 200,
                body = """
                {
                  "model": "gemini-2.5-flash",
                  "choices": [
                    {
                      "finish_reason": "stop",
                      "message": {
                        "role": "assistant",
                        "content": [{"type": "text", "text": "hello"}, {"type": "text", "text": "world"}]
                      }
                    }
                  ]
                }
                """.trimIndent(),
            )
        }

        val config = AiApiConfig(
            baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/",
            apiKey = "AIzaSyFakeKeyForUnitTest123456",
            model = "gemini-2.5-flash",
        )
        val result = client.chatCompletions(
            config = config,
            messages = listOf(
                AiChatMessage("system", "sys"),
                AiChatMessage("user", "hi"),
            ),
            temperature = 0.2,
        )

        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            capturedUrl,
        )
        assertEquals("Bearer AIzaSyFakeKeyForUnitTest123456", capturedHeaders["Authorization"])
        assertEquals("application/json", capturedHeaders["Content-Type"])

        val reqJson = parseToJsonElementLenient(capturedBody).jsonObject
        assertEquals("gemini-2.5-flash", reqJson["model"]?.jsonPrimitive?.content)
        assertEquals(2, reqJson["messages"]?.jsonArray?.size)
        assertEquals("0.2", reqJson["temperature"]?.jsonPrimitive?.content)

        assertEquals("hello\nworld", result.content)
        assertEquals("gemini-2.5-flash", result.model)
        assertEquals("stop", result.finishReason)
    }

    @Test
    fun `推理模型自动省略 temperature 参数`() = runBlocking {
        var capturedBody = ""
        val client = OpenAiCompatClient { _, _, body, _ ->
            capturedBody = body
            AiHttpResponse(
                code = 200,
                body = """{"choices":[{"message":{"content":"ok"}}]}""",
            )
        }
        client.chatCompletions(
            config = AiApiConfig(
                baseUrl = "https://api.deepseek.com/v1",
                apiKey = "sk-deepseek-test-1234567890",
                model = "deepseek-reasoner",
            ),
            messages = listOf(AiChatMessage("user", "ping")),
            temperature = 0.2,
        )

        val reqJson = parseToJsonElementLenient(capturedBody).jsonObject
        assertNull(reqJson["temperature"])
    }

    @Test
    fun `testConnection 校验空配置时不发请求`() = runBlocking {
        var called = false
        val client = OpenAiCompatClient { _, _, _, _ ->
            called = true
            AiHttpResponse(200, "{}")
        }

        val noKey = client.testConnection(AiApiConfig(apiKey = "   "))
        assertFalse(noKey.success)
        assertFalse(called)
        assertTrue(noKey.errorMessage!!.contains("API Key"))

        val noModel = client.testConnection(AiApiConfig(apiKey = "sk-123456", model = ""))
        assertFalse(noModel.success)
        assertFalse(called)
    }

    @Test
    fun `testConnection 成功与错误脱敏`() = runBlocking {
        val secretKey = "AIzaSySuperSecretGeminiKey987654321"
        val okClient = OpenAiCompatClient { _, _, _, _ ->
            AiHttpResponse(
                code = 200,
                body = """{"model":"gemini-2.5-flash","choices":[{"message":{"content":"OK"}}]}""",
            )
        }
        val ok = okClient.testConnection(AiApiConfig(apiKey = secretKey))
        assertTrue(ok.success)
        assertEquals("gemini-2.5-flash", ok.model)
        assertEquals("OK", ok.replyPreview)
        assertNull(ok.errorMessage)

        // Google 风格数组包装错误 + 含明文密钥泄漏
        val errClient = OpenAiCompatClient { _, _, _, _ ->
            AiHttpResponse(
                code = 401,
                body = """[{"error":{"message":"API key not valid: $secretKey with Bearer tok_abc123"}}]""",
            )
        }
        val fail = errClient.testConnection(AiApiConfig(apiKey = secretKey))
        assertFalse(fail.success)
        val msg = fail.errorMessage!!
        assertTrue(msg.contains("401"))
        assertFalse("Must redact exact API key: $msg", msg.contains(secretKey))
        assertFalse("Must redact Bearer token: $msg", msg.contains("tok_abc123"))
    }

    @Test
    fun `错误清洗可脱敏多种密钥形态并剥离 HTML 错误页`() {
        val raw = "Failed calling https://x.test?key=mysecret12345678 with sk-proj1234567890abcdef and AIzaSyAbCdEfGhIjKlMnOpQr"
        val sanitized = OpenAiCompatClient.sanitizeErrorMessage(raw, "custom-secret-999")
        assertFalse(sanitized.contains("mysecret12345678"))
        assertFalse(sanitized.contains("sk-proj1234567890abcdef"))
        assertFalse(sanitized.contains("AIzaSyAbCdEfGhIjKlMnOpQr"))

        val htmlErr = "<!DOCTYPE html><html><head><title>502 Bad Gateway</title></head><body><h1>502 Bad Gateway</h1></body></html>"
        val cleanHtml = OpenAiCompatClient.sanitizeErrorMessage(htmlErr)
        assertFalse(cleanHtml.contains("<html>"))
        assertTrue(cleanHtml.contains("502 Bad Gateway"))
    }
}
