package io.legado.app.help.ai

import io.legado.app.utils.parseToJsonElementLenient
import kotlinx.coroutines.CancellationException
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

    @Test
    fun `规范化各类 OpenAI 兼容 models 接口 URL`() {
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/models",
            OpenAiCompatClient.normalizeModelsUrl(
                "https://generativelanguage.googleapis.com/v1beta/openai"
            ),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/models",
            OpenAiCompatClient.normalizeModelsUrl(
                "https://generativelanguage.googleapis.com/v1beta/openai/"
            ),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/models",
            OpenAiCompatClient.normalizeModelsUrl(
                "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
            ),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/models",
            OpenAiCompatClient.normalizeModelsUrl(
                "https://generativelanguage.googleapis.com/v1beta/openai/models"
            ),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/models",
            OpenAiCompatClient.normalizeModelsUrl(
                "https://generativelanguage.googleapis.com/v1beta/openai/models/"
            ),
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            OpenAiCompatClient.normalizeModelsUrl("https://api.openai.com/v1"),
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            OpenAiCompatClient.normalizeModelsUrl("https://api.openai.com/v1/"),
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            OpenAiCompatClient.normalizeModelsUrl("https://api.openai.com/v1/chat/completions"),
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            OpenAiCompatClient.normalizeModelsUrl("https://api.openai.com/v1/chat/completions/"),
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            OpenAiCompatClient.normalizeModelsUrl("https://api.openai.com/v1/models"),
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            OpenAiCompatClient.normalizeModelsUrl("https://api.openai.com"),
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            OpenAiCompatClient.normalizeModelsUrl("https://api.openai.com/"),
        )
        assertEquals(
            "https://proxy.example.com/models",
            OpenAiCompatClient.normalizeModelsUrl("https://proxy.example.com/chat/completions"),
        )
        assertEquals(
            "https://my.proxy.test/v1/models?api-version=2024-06-01",
            OpenAiCompatClient.normalizeModelsUrl(
                "https://my.proxy.test/v1/chat/completions?api-version=2024-06-01"
            ),
        )
        assertEquals(
            "https://api.deepseek.com/v1/models",
            OpenAiCompatClient.normalizeModelsUrl("HTTPS://api.deepseek.com/v1"),
        )
        assertEquals(
            "http://127.0.0.1:11434/v1/models",
            OpenAiCompatClient.normalizeModelsUrl("http://127.0.0.1:11434"),
        )
    }

    @Test
    fun `非法 Base URL 调用 normalizeModelsUrl 抛出 IllegalArgumentException`() {
        val invalidUrls = listOf("", "   ", "api.openai.com/v1", "ftp://api.openai.com/v1", "https://")
        for (url in invalidUrls) {
            val failed = runCatching { OpenAiCompatClient.normalizeModelsUrl(url) }.isFailure
            assertTrue("Expected failure for: '$url'", failed)
        }
    }

    @Test
    fun `fetchModels 解析 OpenAI 与 Gemini models 前缀并去重且允许 model 为空`() = runBlocking {
        var capturedUrl = ""
        var capturedHeaders: Map<String, String> = emptyMap()

        val client = OpenAiCompatClient(
            object : AiHttpTransport {
                override suspend fun postJson(
                    url: String,
                    headers: Map<String, String>,
                    body: String,
                    timeoutMs: Long,
                ): AiHttpResponse = error("postJson should not be called")

                override suspend fun getJson(
                    url: String,
                    headers: Map<String, String>,
                    timeoutMs: Long,
                ): AiHttpResponse {
                    capturedUrl = url
                    capturedHeaders = headers
                    return AiHttpResponse(
                        code = 200,
                        body = """
                        {
                          "object": "list",
                          "data": [
                            {"id": "models/gemini-helium", "object": "model"},
                            {"id": "  models/gemini-2.5-flash  ", "object": "model"},
                            {"id": "gemini-2.5-flash", "object": "model"},
                            {"id": "models/", "object": "model"},
                            {"id": "   ", "object": "model"},
                            {"id": "models/gemini-2.5-pro", "object": "model"}
                          ]
                        }
                        """.trimIndent(),
                    )
                }
            },
        )

        val result = client.fetchModels(
            AiApiConfig(
                baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai/",
                apiKey = "AIzaSyFetchModelsUnitTest123456",
                model = "   ",
            ),
        )

        assertTrue(result.success)
        assertNull(result.errorMessage)
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/models",
            capturedUrl,
        )
        assertEquals("Bearer AIzaSyFetchModelsUnitTest123456", capturedHeaders["Authorization"])
        assertEquals("application/json", capturedHeaders["Accept"])
        assertEquals(
            listOf("gemini-helium", "gemini-2.5-flash", "gemini-2.5-pro"),
            result.models,
        )
    }

    @Test
    fun `fetchModels 兼容 models 数组与 name 字段回退并通过 Service 委托`() = runBlocking {
        val client = OpenAiCompatClient(
            object : AiHttpTransport {
                override suspend fun postJson(
                    url: String,
                    headers: Map<String, String>,
                    body: String,
                    timeoutMs: Long,
                ): AiHttpResponse = error("postJson should not be called")

                override suspend fun getJson(
                    url: String,
                    headers: Map<String, String>,
                    timeoutMs: Long,
                ): AiHttpResponse = AiHttpResponse(
                    code = 200,
                    body = """
                    {
                      "models": [
                        {"name": "models/gemini-helium"},
                        {"name": "models/gemini-2.5-flash-lite"},
                        {"name": "gemini-helium"}
                      ]
                    }
                    """.trimIndent(),
                )
            },
        )
        val service = AiBookSourceService(
            client = client,
            configLoader = {
                AiApiConfig(
                    baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
                    apiKey = "AIzaSyFallbackTest1234567890",
                    model = "",
                )
            },
        )

        val result = service.fetchModels()
        assertTrue(result.success)
        assertEquals(listOf("gemini-helium", "gemini-2.5-flash-lite"), result.models)
    }

    @Test
    fun `fetchModels 校验空 apiKey 与空或非法 baseUrl 时不发请求`() = runBlocking {
        var called = false
        val client = OpenAiCompatClient(
            object : AiHttpTransport {
                override suspend fun postJson(
                    url: String,
                    headers: Map<String, String>,
                    body: String,
                    timeoutMs: Long,
                ): AiHttpResponse {
                    called = true
                    return AiHttpResponse(200, "{}")
                }

                override suspend fun getJson(
                    url: String,
                    headers: Map<String, String>,
                    timeoutMs: Long,
                ): AiHttpResponse {
                    called = true
                    return AiHttpResponse(200, "{}")
                }
            },
        )

        val noKey = client.fetchModels(AiApiConfig(apiKey = "   ", model = ""))
        assertFalse(noKey.success)
        assertFalse(called)
        assertTrue(noKey.errorMessage!!.contains("API Key"))

        val noUrl = client.fetchModels(AiApiConfig(baseUrl = "   ", apiKey = "sk-test-123456", model = ""))
        assertFalse(noUrl.success)
        assertFalse(called)
        assertTrue(noUrl.errorMessage!!.contains("Base URL"))

        val badUrl = client.fetchModels(AiApiConfig(baseUrl = "not-a-url", apiKey = "sk-test-123456", model = ""))
        assertFalse(badUrl.success)
        assertFalse(called)
        assertTrue(badUrl.errorMessage!!.contains("http"))
    }

    @Test
    fun `fetchModels 对 HTTP 错误与网络异常进行密钥脱敏并原样上抛取消异常`() = runBlocking {
        val secretKey = "AIzaSySuperSecretFetchKey987654321"

        // HTTP 401 + 泄漏 API Key / Bearer Token
        val httpErrClient = OpenAiCompatClient(
            object : AiHttpTransport {
                override suspend fun postJson(
                    url: String,
                    headers: Map<String, String>,
                    body: String,
                    timeoutMs: Long,
                ): AiHttpResponse = error("unexpected")

                override suspend fun getJson(
                    url: String,
                    headers: Map<String, String>,
                    timeoutMs: Long,
                ): AiHttpResponse = AiHttpResponse(
                    code = 401,
                    body = """[{"error":{"message":"Invalid key $secretKey with Bearer tok_secret999"}}]""",
                )
            },
        )
        val httpFail = httpErrClient.fetchModels(AiApiConfig(apiKey = secretKey, model = ""))
        assertFalse(httpFail.success)
        assertTrue(httpFail.models.isEmpty())
        val httpMsg = httpFail.errorMessage!!
        assertTrue(httpMsg.contains("401"))
        assertFalse("Must redact exact API key: $httpMsg", httpMsg.contains(secretKey))
        assertFalse("Must redact Bearer token: $httpMsg", httpMsg.contains("tok_secret999"))

        // 网络异常泄漏密钥
        val netErrClient = OpenAiCompatClient(
            object : AiHttpTransport {
                override suspend fun postJson(
                    url: String,
                    headers: Map<String, String>,
                    body: String,
                    timeoutMs: Long,
                ): AiHttpResponse = error("unexpected")

                override suspend fun getJson(
                    url: String,
                    headers: Map<String, String>,
                    timeoutMs: Long,
                ): AiHttpResponse {
                    throw RuntimeException("Connection timed out for $secretKey and sk-leaked1234567890")
                }
            },
        )
        val netFail = netErrClient.fetchModels(AiApiConfig(apiKey = secretKey, model = ""))
        assertFalse(netFail.success)
        val netMsg = netFail.errorMessage!!
        assertFalse("Must redact exact API key: $netMsg", netMsg.contains(secretKey))
        assertFalse("Must redact sk- key: $netMsg", netMsg.contains("sk-leaked1234567890"))

        // 空模型列表返回失败提示
        val emptyListClient = OpenAiCompatClient(
            object : AiHttpTransport {
                override suspend fun postJson(
                    url: String,
                    headers: Map<String, String>,
                    body: String,
                    timeoutMs: Long,
                ): AiHttpResponse = error("unexpected")

                override suspend fun getJson(
                    url: String,
                    headers: Map<String, String>,
                    timeoutMs: Long,
                ): AiHttpResponse = AiHttpResponse(code = 200, body = """{"data":[]}""")
            },
        )
        val emptyRes = emptyListClient.fetchModels(AiApiConfig(apiKey = secretKey, model = ""))
        assertFalse(emptyRes.success)
        assertTrue(emptyRes.models.isEmpty())
        assertTrue(emptyRes.errorMessage!!.isNotBlank())

        // CancellationException 必须原样上抛
        val cancelClient = OpenAiCompatClient(
            object : AiHttpTransport {
                override suspend fun postJson(
                    url: String,
                    headers: Map<String, String>,
                    body: String,
                    timeoutMs: Long,
                ): AiHttpResponse = error("unexpected")

                override suspend fun getJson(
                    url: String,
                    headers: Map<String, String>,
                    timeoutMs: Long,
                ): AiHttpResponse {
                    throw CancellationException("user cancelled fetch")
                }
            },
        )
        var cancelled = false
        try {
            cancelClient.fetchModels(AiApiConfig(apiKey = secretKey, model = ""))
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    @Test
    fun `chatCompletions 支持 SSE 流式增量拼接与实时进度回调`() = runBlocking {
        val progressEvents = mutableListOf<AiStreamProgress>()
        var capturedBody = ""
        val sseTransport = object : AiHttpTransport {
            override suspend fun postJson(
                url: String,
                headers: Map<String, String>,
                body: String,
                timeoutMs: Long,
            ): AiHttpResponse = error("should use postJsonStream")

            override suspend fun postJsonStream(
                url: String,
                headers: Map<String, String>,
                body: String,
                readTimeoutMs: Long,
                callTimeoutMs: Long,
                onSseLine: suspend (String) -> Unit,
            ): AiHttpStreamResult {
                capturedBody = body
                onSseLine("""data: {"model":"gemini-3.8-flash","choices":[{"delta":{"reasoning_content":"分析中"}}]}""")
                onSseLine("""data: {"model":"gemini-3.8-flash","choices":[{"delta":{"content":"{\"summary\":\"ok\","}}]}""")
                onSseLine("""data: {"model":"gemini-3.8-flash","choices":[{"delta":{"content":"\"patch\":{}}"},"finish_reason":"stop"}]}""")
                onSseLine("data: [DONE]")
                return AiHttpStreamResult(code = 200, isEventStream = true)
            }
        }
        val client = OpenAiCompatClient(sseTransport)
        val res = client.chatCompletions(
            config = AiApiConfig(
                baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
                apiKey = "AIzaSySseTestKey1234567890",
                model = "gemini-3.8-flash",
            ),
            messages = listOf(AiChatMessage("user", "hi")),
            stream = true,
            stageLabel = "阶段 1 · 测试",
            onStreamProgress = { progressEvents.add(it) },
        )

        val reqJson = parseToJsonElementLenient(capturedBody).jsonObject
        assertEquals("true", reqJson["stream"]?.jsonPrimitive?.content)
        assertEquals("""{"summary":"ok","patch":{}}""", res.content)
        assertEquals("gemini-3.8-flash", res.model)
        assertEquals("stop", res.finishReason)
        assertTrue(progressEvents.isNotEmpty())
        assertTrue(progressEvents.last().totalChars > 0)
        assertTrue(progressEvents.last().reasoningChars > 0)
    }

    @Test
    fun `服务端拒绝 stream 参数时自动降级为非流式请求`() = runBlocking {
        val bodies = mutableListOf<String>()
        val fallbackTransport = object : AiHttpTransport {
            override suspend fun postJson(
                url: String,
                headers: Map<String, String>,
                body: String,
                timeoutMs: Long,
            ): AiHttpResponse {
                bodies.add(body)
                return AiHttpResponse(
                    code = 200,
                    body = """{"model":"custom-model","choices":[{"message":{"content":"fallback-ok"},"finish_reason":"stop"}]}""",
                )
            }

            override suspend fun postJsonStream(
                url: String,
                headers: Map<String, String>,
                body: String,
                readTimeoutMs: Long,
                callTimeoutMs: Long,
                onSseLine: suspend (String) -> Unit,
            ): AiHttpStreamResult {
                bodies.add(body)
                return AiHttpStreamResult(
                    code = 400,
                    isEventStream = false,
                    body = """{"error":{"message":"Parameter stream is not supported by this endpoint"}}""",
                )
            }
        }
        val client = OpenAiCompatClient(fallbackTransport)
        val res = client.chatCompletions(
            config = AiApiConfig(baseUrl = "https://proxy.test/v1", apiKey = "sk-test-123456", model = "custom-model"),
            messages = listOf(AiChatMessage("user", "hi")),
            stream = true,
        )

        assertEquals(2, bodies.size)
        assertEquals("fallback-ok", res.content)
        assertEquals("true", parseToJsonElementLenient(bodies[0]).jsonObject["stream"]?.jsonPrimitive?.content)
        assertNull(parseToJsonElementLenient(bodies[1]).jsonObject["stream"])
    }

    @Test
    fun `超时与网络异常返回结构化 AiErrorDiagnostics 且脱敏密钥`() = runBlocking {
        val secretKey = "AIzaSyDiagSecretKey987654321"
        val timeoutClient = OpenAiCompatClient { _, _, _, _ ->
            throw RuntimeException("SocketTimeoutException: timeout while calling $secretKey")
        }
        val thrown = runCatching {
            timeoutClient.chatCompletions(
                config = AiApiConfig(
                    baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai?key=$secretKey",
                    apiKey = secretKey,
                    model = "gemini-4-helium",
                ),
                messages = listOf(AiChatMessage("user", "fix my source")),
                stageLabel = "第 1/3 轮 AI 修复",
            )
        }.exceptionOrNull()

        assertTrue(thrown is AiServiceException)
        val diag = (thrown as AiServiceException).diagnostics!!
        assertEquals(AiErrorCategory.MODEL_TIMEOUT, diag.category)
        assertEquals("第 1/3 轮 AI 修复", diag.stage)
        assertEquals("gemini-4-helium", diag.model)
        assertTrue(diag.promptChars > 0)
        assertTrue(diag.suggestion.isNotBlank())
        assertFalse(diag.summary.contains(secretKey))
        assertFalse(diag.detail.contains(secretKey))
        assertFalse(diag.endpoint.contains(secretKey))
    }

    @Test
    fun `SSE 解析最终 usage 块与思考 token 并支持 stream_options 降级`() = runBlocking {
        val sentBodies = mutableListOf<String>()
        val transport = object : AiHttpTransport {
            override suspend fun postJson(
                url: String,
                headers: Map<String, String>,
                body: String,
                timeoutMs: Long,
            ): AiHttpResponse = error("should stay streaming")

            override suspend fun postJsonStream(
                url: String,
                headers: Map<String, String>,
                body: String,
                readTimeoutMs: Long,
                callTimeoutMs: Long,
                onSseLine: suspend (String) -> Unit,
            ): AiHttpStreamResult {
                sentBodies.add(body)
                if (sentBodies.size == 1) {
                    return AiHttpStreamResult(
                        code = 400,
                        isEventStream = false,
                        body = """{"error":{"message":"Unknown field stream_options"}}""",
                    )
                }
                onSseLine("""data: {"model":"gemini-4-helium","choices":[{"delta":{"extra_content":{"google":{"thought":"先分析分页逻辑"}}}}]}""")
                onSseLine("""data: {"model":"gemini-4-helium","choices":[{"delta":{"content":"{\"summary\":\"ok\",\"patch\":{}}"},"finish_reason":"stop"}]}""")
                onSseLine("""data: {"model":"gemini-4-helium","choices":[],"usage":{"prompt_tokens":1200,"completion_tokens":350,"total_tokens":1550,"completion_tokens_details":{"reasoning_tokens":200}}}""")
                onSseLine("data: [DONE]")
                return AiHttpStreamResult(code = 200, isEventStream = true)
            }
        }
        val client = OpenAiCompatClient(transport)
        val res = client.chatCompletions(
            config = AiApiConfig(baseUrl = "https://proxy.test/v1", apiKey = "sk-test-123456", model = "gemini-4-helium"),
            messages = listOf(AiChatMessage("user", "hi")),
            stream = true,
        )

        assertEquals(2, sentBodies.size)
        assertTrue(sentBodies[0].contains("stream_options"))
        assertFalse(sentBodies[1].contains("stream_options"))
        val usage = res.tokenUsage!!
        assertFalse(usage.estimated)
        assertEquals(1200, usage.promptTokens)
        assertEquals(350, usage.completionTokens)
        assertEquals(1550, usage.totalTokens)
        assertEquals(200, usage.reasoningTokens)
        assertTrue(usage.formatDetailed().contains("1.5k") || usage.formatDetailed().contains("1.6k"))
        assertTrue(usage.formatDetailed().contains("含思考 200"))
    }
}
