package io.legado.app.help.ai

import io.legado.app.help.http.KmpHttpClient
import io.legado.app.help.http.OkHttpClientProviders
import io.legado.app.help.http.newCallResponse
import io.legado.app.help.http.postJson
import io.legado.app.help.http.text
import io.legado.app.utils.KS_JSON
import io.legado.app.utils.parseToJsonElementLenient
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

/**
 * 底层 HTTP 传输抽象，便于单元测试注入桩实现而不依赖真实网络或平台初始化。
 */
fun interface AiHttpTransport {
    suspend fun postJson(
        url: String,
        headers: Map<String, String>,
        body: String,
        timeoutMs: Long,
    ): AiHttpResponse

    suspend fun getJson(
        url: String,
        headers: Map<String, String>,
        timeoutMs: Long,
    ): AiHttpResponse {
        throw UnsupportedOperationException("getJson is not implemented by this AiHttpTransport")
    }
}

data class AiHttpResponse(
    val code: Int,
    val body: String,
) {
    val isSuccessful: Boolean get() = code in 200..299
}

@Serializable
data class AiChatMessage(
    val role: String,
    val content: String,
)

data class AiChatCompletionResult(
    val content: String,
    val model: String,
    val finishReason: String? = null,
    val latencyMs: Long = 0L,
)

data class AiConnectionTestResult(
    val success: Boolean,
    val latencyMs: Long,
    val model: String = "",
    val replyPreview: String = "",
    val errorMessage: String? = null,
)

data class AiModelListResult(
    val success: Boolean,
    val models: List<String> = emptyList(),
    val latencyMs: Long = 0L,
    val errorMessage: String? = null,
)

/**
 * AI 服务调用异常；[message] 已做凭据脱敏与可读格式化，可直接展示给用户。
 */
class AiServiceException(
    message: String,
    val httpCode: Int? = null,
    cause: Throwable? = null,
) : Exception(message, cause)

/**
 * 默认跨平台 HTTP 传输：委托 [OkHttpClientProviders] 并按请求放宽 read/call 超时。
 */
object KmpAiHttpTransport : AiHttpTransport {
    private fun buildClient(timeoutMs: Long): KmpHttpClient {
        val effectiveTimeout = timeoutMs.coerceAtLeast(5_000L)
        return OkHttpClientProviders.get().okHttpClient
            .newBuilder()
            .readTimeout(effectiveTimeout.milliseconds)
            .callTimeout(effectiveTimeout.milliseconds)
            .build()
    }

    override suspend fun postJson(
        url: String,
        headers: Map<String, String>,
        body: String,
        timeoutMs: Long,
    ): AiHttpResponse {
        val client = buildClient(timeoutMs)
        val response = client.newCallResponse(retry = 0) {
            url(url)
            headers.forEach { (name, value) ->
                // Content-Type 统一由 postJson(body) 的 RequestBody 携带，避免 OkHttp/Ktor 重复头
                if (!name.equals("Content-Type", ignoreCase = true)) {
                    header(name, value)
                }
            }
            postJson(body)
        }
        return try {
            val responseText = response.body.text("UTF-8")
            AiHttpResponse(code = response.code, body = responseText)
        } finally {
            response.close()
        }
    }

    override suspend fun getJson(
        url: String,
        headers: Map<String, String>,
        timeoutMs: Long,
    ): AiHttpResponse {
        val client = buildClient(timeoutMs)
        val response = client.newCallResponse(retry = 0) {
            url(url)
            var hasAccept = false
            headers.forEach { (name, value) ->
                if (name.equals("Accept", ignoreCase = true)) {
                    hasAccept = true
                }
                header(name, value)
            }
            if (!hasAccept) {
                header("Accept", "application/json")
            }
            get()
        }
        return try {
            val responseText = response.body.text("UTF-8")
            AiHttpResponse(code = response.code, body = responseText)
        } finally {
            response.close()
        }
    }
}

/**
 * OpenAI 兼容 `/chat/completions` 客户端。
 *
 * 兼容 Google Gemini OpenAI 兼容接口 (`https://generativelanguage.googleapis.com/v1beta/openai`)、
 * OpenAI、DeepSeek、OpenRouter、Ollama 及各类自建转发端点。
 * 严禁在任何日志或异常信息中输出明文 API Key。
 */
class OpenAiCompatClient(
    private val transport: AiHttpTransport = KmpAiHttpTransport,
) {

    /**
     * 发送一次 `/chat/completions` 请求并返回助手回复文本。
     *
     * @throws CancellationException 协程取消原样上抛
     * @throws AiServiceException 配置无效、网络异常、HTTP 非 2xx 或响应结构不可解析时抛出（已脱敏）
     */
    suspend fun chatCompletions(
        config: AiApiConfig,
        messages: List<AiChatMessage>,
        temperature: Double? = null,
        maxTokens: Int? = null,
        timeoutMs: Long = DEFAULT_COMPLETION_TIMEOUT_MS,
    ): AiChatCompletionResult {
        val clean = config.normalized()
        validateConfig(clean)
        val endpoint = try {
            normalizeChatCompletionsUrl(clean.baseUrl)
        } catch (e: IllegalArgumentException) {
            throw AiServiceException(e.message ?: "Base URL 格式无效")
        }

        val requestPayload = buildRequestPayload(
            model = clean.model,
            messages = messages,
            temperature = temperature,
            maxTokens = maxTokens,
        )
        val headers = mapOf(
            "Authorization" to "Bearer ${clean.apiKey}",
            "Content-Type" to "application/json",
            "Accept" to "application/json",
        )

        val mark = TimeSource.Monotonic.markNow()
        val httpResponse = try {
            transport.postJson(
                url = endpoint,
                headers = headers,
                body = requestPayload,
                timeoutMs = timeoutMs,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw AiServiceException(
                message = formatTransportFailure(e, clean.apiKey),
                cause = e,
            )
        }
        val latencyMs = mark.elapsedNow().inWholeMilliseconds

        if (!httpResponse.isSuccessful) {
            val detail = extractApiErrorMessage(httpResponse.body)
            val rawMessage = formatHttpError(httpResponse.code, detail)
            throw AiServiceException(
                message = sanitizeErrorMessage(rawMessage, clean.apiKey),
                httpCode = httpResponse.code,
            )
        }

        return parseCompletionResponse(
            responseBody = httpResponse.body,
            requestedModel = clean.model,
            apiKey = clean.apiKey,
            latencyMs = latencyMs,
        )
    }

    /**
     * 测试当前配置是否可用，返回耗时、模型回复摘要或脱敏错误消息。
     */
    suspend fun testConnection(
        config: AiApiConfig,
        timeoutMs: Long = DEFAULT_TEST_TIMEOUT_MS,
    ): AiConnectionTestResult {
        val trimmedKey = config.apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return AiConnectionTestResult(
                success = false,
                latencyMs = 0L,
                errorMessage = "请先填写 API Key",
            )
        }
        val trimmedBaseUrl = config.baseUrl.trim()
        if (trimmedBaseUrl.isEmpty()) {
            return AiConnectionTestResult(
                success = false,
                latencyMs = 0L,
                errorMessage = "请先填写 Base URL",
            )
        }
        val trimmedModel = config.model.trim()
        if (trimmedModel.isEmpty()) {
            return AiConnectionTestResult(
                success = false,
                latencyMs = 0L,
                errorMessage = "请先填写模型名称",
            )
        }
        val testConfig = AiApiConfig(
            baseUrl = trimmedBaseUrl,
            apiKey = trimmedKey,
            model = trimmedModel,
        )
        val mark = TimeSource.Monotonic.markNow()
        return try {
            // 不设过小 max_tokens，避免 Gemini 2.5 等思考模型把额度耗尽在内部推理阶段
            val result = chatCompletions(
                config = testConfig,
                messages = listOf(
                    AiChatMessage(role = "user", content = "Reply with OK."),
                ),
                temperature = null,
                maxTokens = null,
                timeoutMs = timeoutMs,
            )
            val preview = result.content
                .replace(WHITESPACE_REGEX, " ")
                .trim()
                .take(80)
                .ifEmpty { "OK" }
            AiConnectionTestResult(
                success = true,
                latencyMs = result.latencyMs,
                model = result.model.ifBlank { trimmedModel },
                replyPreview = preview,
                errorMessage = null,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val elapsed = mark.elapsedNow().inWholeMilliseconds
            val msg = sanitizeErrorMessage(
                e.message?.takeIf { it.isNotBlank() } ?: "连接失败",
                trimmedKey,
            )
            AiConnectionTestResult(
                success = false,
                latencyMs = elapsed,
                model = trimmedModel,
                errorMessage = msg,
            )
        }
    }

    /**
     * 从 OpenAI 兼容 `/models` 接口拉取可用模型列表。
     *
     * 不要求 [AiApiConfig.model] 非空；兼容标准 `{"data":[{"id":"..."}]}`
     * 与 `{"models":[{"name":"..."}]}` 结构，并自动剥离 Gemini 常见的 `"models/"` 前缀。
     * 协程取消 [CancellationException] 原样上抛，其余错误均脱敏返回。
     */
    suspend fun fetchModels(
        config: AiApiConfig,
        timeoutMs: Long = DEFAULT_TEST_TIMEOUT_MS,
    ): AiModelListResult {
        val trimmedKey = config.apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return AiModelListResult(
                success = false,
                errorMessage = "请先填写 API Key",
            )
        }
        val trimmedBaseUrl = config.baseUrl.trim()
        if (trimmedBaseUrl.isEmpty()) {
            return AiModelListResult(
                success = false,
                errorMessage = "请先填写 Base URL",
            )
        }
        val endpoint = try {
            normalizeModelsUrl(trimmedBaseUrl)
        } catch (e: IllegalArgumentException) {
            return AiModelListResult(
                success = false,
                errorMessage = sanitizeErrorMessage(e.message ?: "Base URL 格式无效", trimmedKey),
            )
        }

        val headers = mapOf(
            "Authorization" to "Bearer $trimmedKey",
            "Accept" to "application/json",
        )

        val mark = TimeSource.Monotonic.markNow()
        val httpResponse = try {
            transport.getJson(
                url = endpoint,
                headers = headers,
                timeoutMs = timeoutMs,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val elapsed = mark.elapsedNow().inWholeMilliseconds
            return AiModelListResult(
                success = false,
                latencyMs = elapsed,
                errorMessage = formatTransportFailure(e, trimmedKey),
            )
        }
        val latencyMs = mark.elapsedNow().inWholeMilliseconds

        if (!httpResponse.isSuccessful) {
            val detail = extractApiErrorMessage(httpResponse.body)
            val rawMessage = formatHttpError(httpResponse.code, detail)
            return AiModelListResult(
                success = false,
                latencyMs = latencyMs,
                errorMessage = sanitizeErrorMessage(rawMessage, trimmedKey),
            )
        }

        return parseModelsResponse(
            responseBody = httpResponse.body,
            apiKey = trimmedKey,
            latencyMs = latencyMs,
        )
    }

    private fun validateConfig(config: AiApiConfig) {
        if (config.apiKey.isBlank()) {
            throw AiServiceException("尚未配置 AI API Key，请先在设置中填写")
        }
        if (config.baseUrl.isBlank()) {
            throw AiServiceException("尚未配置 AI Base URL")
        }
        if (config.model.isBlank()) {
            throw AiServiceException("尚未配置 AI 模型名称")
        }
    }

    private fun buildRequestPayload(
        model: String,
        messages: List<AiChatMessage>,
        temperature: Double?,
        maxTokens: Int?,
    ): String {
        val jsonObject = buildJsonObject {
            put("model", model)
            put("messages", buildJsonArray {
                messages.forEach { msg ->
                    add(buildJsonObject {
                        put("role", msg.role)
                        put("content", msg.content)
                    })
                }
            })
            if (temperature != null && supportsTemperature(model)) {
                put("temperature", temperature)
            }
            if (maxTokens != null && maxTokens > 0) {
                put("max_tokens", maxTokens)
            }
        }
        return KS_JSON.encodeToString(JsonObject.serializer(), jsonObject)
    }

    private fun parseCompletionResponse(
        responseBody: String,
        requestedModel: String,
        apiKey: String,
        latencyMs: Long,
    ): AiChatCompletionResult {
        if (responseBody.isBlank()) {
            throw AiServiceException("AI 接口返回了空响应")
        }
        val root = try {
            parseToJsonElementLenient(responseBody) as? JsonObject
        } catch (e: Throwable) {
            throw AiServiceException(
                sanitizeErrorMessage("AI 响应不是有效 JSON: ${e.message ?: "解析失败"}", apiKey),
                cause = e,
            )
        } ?: throw AiServiceException("AI 响应格式无效（期望 JSON 对象）")

        // 某些代理服务 HTTP 200 但 body 里带 error 字段
        if (root["error"] != null && root["choices"] == null) {
            val detail = extractErrorFromElement(root["error"]) ?: "服务返回错误"
            throw AiServiceException(sanitizeErrorMessage(detail, apiKey))
        }

        val choices = root["choices"] as? JsonArray
            ?: throw AiServiceException("AI 响应缺少 choices 字段")
        if (choices.isEmpty()) {
            throw AiServiceException("AI 未返回任何候选结果 (choices 为空)")
        }

        val firstChoice = choices[0] as? JsonObject
            ?: throw AiServiceException("AI 响应 choices[0] 格式无效")
        val finishReason = (firstChoice["finish_reason"] as? JsonPrimitive)?.contentOrNull
        val messageObj = firstChoice["message"] as? JsonObject
            ?: firstChoice["delta"] as? JsonObject
        val content = extractContentText(messageObj?.get("content"))
            ?: (firstChoice["text"] as? JsonPrimitive)?.contentOrNull
            ?: ""
        val actualModel = (root["model"] as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.isNotBlank() }
            ?: requestedModel

        return AiChatCompletionResult(
            content = content,
            model = actualModel,
            finishReason = finishReason,
            latencyMs = latencyMs,
        )
    }

    private fun parseModelsResponse(
        responseBody: String,
        apiKey: String,
        latencyMs: Long,
    ): AiModelListResult {
        if (responseBody.isBlank()) {
            return AiModelListResult(
                success = false,
                latencyMs = latencyMs,
                errorMessage = "AI 接口返回了空响应",
            )
        }
        val parsed = try {
            parseToJsonElementLenient(responseBody)
        } catch (e: Throwable) {
            return AiModelListResult(
                success = false,
                latencyMs = latencyMs,
                errorMessage = sanitizeErrorMessage(
                    "AI 响应不是有效 JSON: ${e.message ?: "解析失败"}",
                    apiKey,
                ),
            )
        }

        val rawList: JsonArray = when (parsed) {
            is JsonObject -> {
                if (parsed["error"] != null && parsed["data"] == null && parsed["models"] == null) {
                    val detail = extractErrorFromElement(parsed["error"]) ?: "服务返回错误"
                    return AiModelListResult(
                        success = false,
                        latencyMs = latencyMs,
                        errorMessage = sanitizeErrorMessage(detail, apiKey),
                    )
                }
                (parsed["data"] as? JsonArray)
                    ?: (parsed["models"] as? JsonArray)
                    ?: return AiModelListResult(
                        success = false,
                        latencyMs = latencyMs,
                        errorMessage = "AI 响应缺少模型列表字段 (data/models)",
                    )
            }
            is JsonArray -> {
                val firstObj = parsed.firstOrNull() as? JsonObject
                if (firstObj != null && firstObj["error"] != null && firstObj["id"] == null && firstObj["name"] == null) {
                    val detail = extractErrorFromElement(parsed) ?: "服务返回错误"
                    return AiModelListResult(
                        success = false,
                        latencyMs = latencyMs,
                        errorMessage = sanitizeErrorMessage(detail, apiKey),
                    )
                }
                parsed
            }
            else -> {
                return AiModelListResult(
                    success = false,
                    latencyMs = latencyMs,
                    errorMessage = "AI 响应格式无效（期望 JSON 对象）",
                )
            }
        }

        val seen = LinkedHashSet<String>()
        for (item in rawList) {
            val rawId = when (item) {
                is JsonObject -> {
                    (item["id"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: (item["name"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                }
                is JsonPrimitive -> item.takeIf { it.isString }?.contentOrNull
                else -> null
            } ?: continue
            val normalized = normalizeModelId(rawId)
            if (normalized.isNotEmpty()) {
                seen.add(normalized)
            }
        }

        if (seen.isEmpty()) {
            return AiModelListResult(
                success = false,
                latencyMs = latencyMs,
                errorMessage = "服务端未返回任何可用模型",
            )
        }

        return AiModelListResult(
            success = true,
            models = seen.toList(),
            latencyMs = latencyMs,
            errorMessage = null,
        )
    }

    companion object {
        const val DEFAULT_COMPLETION_TIMEOUT_MS: Long = 90_000L
        const val DEFAULT_TEST_TIMEOUT_MS: Long = 25_000L

        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val BEARER_TOKEN_REGEX = Regex("""Bearer\s+[A-Za-z0-9._\-+/=]+""", RegexOption.IGNORE_CASE)
        private val GOOGLE_API_KEY_REGEX = Regex("""AIza[0-9A-Za-z_\-]{16,}""")
        private val SK_API_KEY_REGEX = Regex("""sk-[A-Za-z0-9_\-]{12,}""")
        private val QUERY_KEY_REGEX = Regex(
            """([?&](?:api[_-]?key|key|token)=)[^&\s"'<>]+""",
            RegexOption.IGNORE_CASE,
        )
        private val HTML_TAG_REGEX = Regex("""<[^>]+>""")

        private data class ParsedBaseUrl(
            val origin: String,
            val cleanPath: String,
            val queryPart: String,
        )

        private fun parseBaseUrl(rawBaseUrl: String): ParsedBaseUrl {
            val trimmed = rawBaseUrl.trim()
            require(trimmed.isNotEmpty()) { "Base URL 不能为空" }

            val schemeEnd = trimmed.indexOf("://")
            require(schemeEnd > 0) { "Base URL 必须以 http:// 或 https:// 开头" }
            val scheme = trimmed.substring(0, schemeEnd).lowercase()
            require(scheme == "http" || scheme == "https") {
                "Base URL 仅支持 http:// 或 https:// 协议"
            }

            // 剥离 fragment，保留 query（如 Azure api-version）
            val withoutFragment = trimmed.substringBefore('#')
            val queryIdx = withoutFragment.indexOf('?')
            val basePart = if (queryIdx >= 0) withoutFragment.substring(0, queryIdx) else withoutFragment
            val queryPart = if (queryIdx >= 0) withoutFragment.substring(queryIdx) else ""

            val afterScheme = basePart.substring(schemeEnd + 3)
            require(afterScheme.isNotBlank() && !afterScheme.startsWith("/")) {
                "Base URL 缺少主机名"
            }

            val firstSlash = afterScheme.indexOf('/')
            val authority = if (firstSlash < 0) afterScheme else afterScheme.substring(0, firstSlash)
            val origin = "$scheme://$authority"
            val rawPath = if (firstSlash < 0) "" else afterScheme.substring(firstSlash)
            val cleanPath = rawPath.trimEnd('/')
            return ParsedBaseUrl(origin = origin, cleanPath = cleanPath, queryPart = queryPart)
        }

        private fun normalizeModelId(raw: String): String {
            val trimmed = raw.trim()
            val stripped = if (trimmed.startsWith("models/", ignoreCase = true)) {
                trimmed.substring("models/".length)
            } else {
                trimmed
            }
            return stripped.trim()
        }

        /**
         * 规范化 OpenAI 兼容 Base URL 为完整 `/chat/completions` 地址。
         *
         * 规则：
         * - 校验 `http://` 或 `https://` 协议；
         * - 路径已以 `/chat/completions` 结尾（含保留查询串如 Azure `api-version`）则直接保留（去掉末尾多余 `/`）；
         * - 仅域名/端口无路径（如 `https://api.openai.com`）则补 `/v1/chat/completions`；
         * - 已有路径前缀（如 `/v1`、`/v1beta/openai`、`/api/v1`）则去尾斜杠后补 `/chat/completions`。
         */
        fun normalizeChatCompletionsUrl(rawBaseUrl: String): String {
            val (origin, cleanPath, queryPart) = parseBaseUrl(rawBaseUrl)
            return when {
                cleanPath.endsWith("/chat/completions") -> "$origin$cleanPath$queryPart"
                cleanPath.isEmpty() -> "$origin/v1/chat/completions$queryPart"
                else -> "$origin$cleanPath/chat/completions$queryPart"
            }
        }

        /**
         * 规范化 OpenAI 兼容 Base URL 为完整 `/models` 地址。
         *
         * 规则：
         * - 校验 `http://` 或 `https://` 协议；
         * - 路径已以 `/models` 结尾则直接保留（去掉末尾多余 `/`）；
         * - 路径以 `/chat/completions` 结尾则剥离 `/chat/completions` 后补 `/models`；
         * - 仅域名/端口无路径（如 `https://api.openai.com`）则补 `/v1/models`；
         * - 已有路径前缀（如 `/v1`、`/v1beta/openai`、`/api/v1`）则去尾斜杠后补 `/models`。
         */
        fun normalizeModelsUrl(rawBaseUrl: String): String {
            val (origin, cleanPath, queryPart) = parseBaseUrl(rawBaseUrl)
            return when {
                cleanPath.endsWith("/models") -> "$origin$cleanPath$queryPart"
                cleanPath.endsWith("/chat/completions") -> {
                    val prefix = cleanPath.removeSuffix("/chat/completions").trimEnd('/')
                    "$origin$prefix/models$queryPart"
                }
                cleanPath.isEmpty() -> "$origin/v1/models$queryPart"
                else -> "$origin$cleanPath/models$queryPart"
            }
        }

        /**
         * 清洗错误文本中的 API Key、Bearer Token 与过长 HTML 噪声，确保绝不泄漏用户凭据。
         */
        fun sanitizeErrorMessage(rawMessage: String, apiKey: String = ""): String {
            var text = rawMessage
            val cleanKey = apiKey.trim()
            if (cleanKey.length >= 4) {
                text = text.replace(cleanKey, "***")
            }
            text = BEARER_TOKEN_REGEX.replace(text, "Bearer ***")
            text = GOOGLE_API_KEY_REGEX.replace(text, "AIza***")
            text = SK_API_KEY_REGEX.replace(text, "sk-***")
            text = QUERY_KEY_REGEX.replace(text, "$1***")

            // 避免把 Cloudflare / Nginx 整页 HTML 错误响应直接塞进弹窗
            val trimmed = text.trim()
            if (trimmed.startsWith("<!DOCTYPE", ignoreCase = true) ||
                trimmed.startsWith("<html", ignoreCase = true)
            ) {
                val plain = HTML_TAG_REGEX.replace(trimmed, " ")
                    .replace(WHITESPACE_REGEX, " ")
                    .trim()
                text = plain.ifEmpty { "服务端返回了 HTML 错误页" }
            }

            text = text.replace(WHITESPACE_REGEX, " ").trim()
            return if (text.length > 320) text.take(317) + "..." else text
        }

        internal fun supportsTemperature(model: String): Boolean {
            val lower = model.trim().lowercase()
            return !(lower == "deepseek-reasoner" ||
                lower.startsWith("o1") ||
                lower.startsWith("o3") ||
                lower.startsWith("o4") ||
                lower.startsWith("gpt-5"))
        }

        internal fun extractApiErrorMessage(responseBody: String): String? {
            if (responseBody.isBlank()) return null
            val parsed = runCatching { parseToJsonElementLenient(responseBody) }.getOrNull()
            if (parsed != null) {
                extractErrorFromElement(parsed)?.let { return it }
            }
            return responseBody.trim().take(240).takeIf { it.isNotEmpty() }
        }

        private fun extractErrorFromElement(element: JsonElement?): String? {
            return when (element) {
                null -> null
                is JsonPrimitive -> element.contentOrNull?.takeIf { it.isNotBlank() }
                is JsonArray -> element.firstNotNullOfOrNull { extractErrorFromElement(it) }
                is JsonObject -> {
                    element["error"]?.let { err ->
                        extractErrorFromElement(err)?.let { return it }
                    }
                    val message = (element["message"] as? JsonPrimitive)?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                    val code = (element["code"] as? JsonPrimitive)?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                    val type = (element["type"] as? JsonPrimitive)?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                    when {
                        message != null && code != null && !message.contains(code) -> "[$code] $message"
                        message != null -> message
                        type != null && code != null -> "$type ($code)"
                        type != null -> type
                        else -> element["detail"]?.let { extractErrorFromElement(it) }
                    }
                }
            }
        }

        private fun extractContentText(contentElement: JsonElement?): String? {
            return when (contentElement) {
                null -> null
                is JsonPrimitive -> contentElement.contentOrNull
                is JsonArray -> {
                    val parts = contentElement.mapNotNull { item ->
                        when (item) {
                            is JsonPrimitive -> item.contentOrNull
                            is JsonObject -> (item["text"] as? JsonPrimitive)?.contentOrNull
                            else -> null
                        }
                    }
                    parts.joinToString("\n").takeIf { it.isNotEmpty() }
                }
                is JsonObject -> (contentElement["text"] as? JsonPrimitive)?.contentOrNull
            }
        }

        private fun formatHttpError(code: Int, detail: String?): String {
            val base = when (code) {
                400 -> "请求参数错误 (HTTP 400)"
                401 -> "API Key 无效或未授权 (HTTP 401)"
                403 -> "无权限访问该接口或模型 (HTTP 403)"
                404 -> "接口路径或模型不存在 (HTTP 404)"
                429 -> "请求过于频繁或配额不足 (HTTP 429)"
                in 500..599 -> "AI 服务端异常 (HTTP $code)"
                else -> "请求失败 (HTTP $code)"
            }
            return if (detail.isNullOrBlank()) base else "$base: $detail"
        }

        private fun formatTransportFailure(e: Throwable, apiKey: String): String {
            val raw = e.message?.takeIf { it.isNotBlank() } ?: e::class.simpleName ?: "网络请求失败"
            val lower = raw.lowercase()
            val prefix = when {
                "timeout" in lower || "timed out" in lower -> "请求超时"
                "unable to resolve host" in lower || "unknownhost" in lower -> "无法解析服务器域名"
                "connect" in lower && "refused" in lower -> "无法连接到服务器"
                "ssl" in lower || "tls" in lower || "certificate" in lower -> "TLS/证书校验失败"
                else -> "网络请求失败"
            }
            return sanitizeErrorMessage("$prefix: $raw", apiKey)
        }
    }
}
