package io.legado.app.model.webBook

import io.legado.app.data.entities.BookSource
import io.legado.app.exception.ConcurrentException
import io.legado.app.exception.NoStackTraceException
import io.legado.app.help.http.StrResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import org.jsoup.HttpStatusException

/**
 * 搜索阶段检测到书源需要登录/认证失效时抛出的专用异常。
 *
 * 与普通搜索失败严格区分: 命中本异常的书源绝不会被自动禁用, 而是交由 UI 提示用户登录。
 */
class SearchSourceLoginRequiredException(message: String) : NoStackTraceException(message)

/**
 * 单源搜索错误分类结果。
 */
enum class SearchErrorKind {
    /** 并发限流或协程取消等非故障异常: 不计入失败, 不提示登录。 */
    IGNORED,

    /** 需要登录 / 认证失效: 不计入失败, 不自动禁用, 累计达到阈值后提示登录。 */
    LOGIN_REQUIRED,

    /** 纯网络连接/DNS/超时异常: 参与断网保护判定。 */
    PURE_NETWORK,

    /** 明确的源侧或服务端失败 (HTTP 403/410/5xx、JS 报错、规则报错等)。 */
    SOURCE_FAILURE,
}

private val STRONG_LOGIN_KEYWORDS = listOf(
    "未登录",
    "未登陆",
    "请先登录",
    "请先登陆",
    "需要登录",
    "需要登陆",
    "请登录",
    "请登陆",
    "请重新登录",
    "请重新登陆",
    "登录已过期",
    "登陆已过期",
    "登录失效",
    "登陆失效",
    "登录后",
    "登陆后",
    "login required",
    "please login",
    "please log in",
    "please sign in",
    "not logged in",
    "unauthorized",
    "unauthenticated",
    "need login",
    "must login",
    "token expired",
    "invalid token",
    "missing token",
    "token失效",
    "token过期",
    "cookie失效",
    "cookie过期",
)

private val HTTP_401_MARKERS = listOf(
    "http 401",
    "status=401",
    "code=401",
    "code:401",
    "code: 401",
    "401 unauthorized",
)

private val SOURCE_LOGIN_HINT_KEYWORDS = listOf(
    "登录",
    "登陆",
    "login",
    "sign in",
    "signin",
    "未认证",
)

private val LOGIN_URL_SEGMENTS = listOf(
    "/login",
    "/signin",
    "/sign-in",
    "/passport/login",
    "/user/login",
    "/account/login",
    "/auth/login",
    "/member/login",
)

private val CLOUDFLARE_BODY_MARKERS = listOf(
    "cf-browser-verification",
    "just a moment",
    "attention required",
    "cf_chl_",
    "cloudflare",
)

private val PURE_NETWORK_EXCEPTION_NAMES = setOf(
    "UnknownHostException",
    "ConnectException",
    "NoRouteToHostException",
    "SocketTimeoutException",
    "SocketException",
    "ConnectTimeoutException",
    "HttpRequestTimeoutException",
    "UnresolvedAddressException",
    "ClosedChannelException",
    "InterruptedIOException",
    "EOFException",
    "ProtocolException",
    "IOException",
    "UnknownServiceException",
    "NetworkException",
)

private val PURE_NETWORK_MESSAGE_MARKERS = listOf(
    "failed to connect",
    "unable to resolve host",
    "no address associated with hostname",
    "network is unreachable",
    "connection refused",
    "connection reset",
    "software caused connection abort",
    "timed out",
    "timeout",
    "connect timed out",
    "read timed out",
    "the internet connection appears to be offline",
    "a server with the specified hostname could not be found",
)

/**
 * 仅在列表解析为空时检查原始 HTTP 响应, 识别被 OkHttp 静默吞掉的 401/跳转登录/5xx 等情况。
 *
 * 正常搜索无结果 (HTTP 200 / 204 / 304 / 404 且未跳转登录页) 返回 null, 不视作失败。
 */
fun inspectEmptySearchResponse(
    source: BookSource,
    requestUrl: String?,
    response: StrResponse,
): Throwable? {
    val code = response.code()
    if (code == 401) {
        return SearchSourceLoginRequiredException("需要登录 (HTTP 401)")
    }
    if (source.hasLogin() && isRedirectToLoginPage(source, requestUrl, response)) {
        return SearchSourceLoginRequiredException("需要登录 (已跳转登录页)")
    }
    if (source.hasLogin() && !isCloudflareResponse(response) && isShortLoginRequiredBody(response.body)) {
        return SearchSourceLoginRequiredException("需要登录")
    }
    if (code == 403) {
        return NoStackTraceException("HTTP 403")
    }
    if (code == 410 || code in 500..599) {
        return NoStackTraceException("HTTP $code")
    }
    return null
}

/**
 * 对单源搜索抛出的异常进行分类 (commonMain 跨平台实现, 不依赖 java.net.*)。
 */
fun classifySearchError(source: BookSource?, error: Throwable): SearchErrorKind {
    var hasHttpStatusException = false
    var hasNetworkException = false
    val messages = StringBuilder()

    val visited = HashSet<Throwable>()
    var current: Throwable? = error
    var depth = 0
    while (current != null && depth < 8 && visited.add(current)) {
        if (current is CancellationException && current !is TimeoutCancellationException) {
            return SearchErrorKind.IGNORED
        }
        if (current is ConcurrentException) {
            return SearchErrorKind.IGNORED
        }
        if (current is SearchSourceLoginRequiredException) {
            return SearchErrorKind.LOGIN_REQUIRED
        }
        if (current is HttpStatusException) {
            hasHttpStatusException = true
            if (current.statusCode == 401) {
                return SearchErrorKind.LOGIN_REQUIRED
            }
        }
        if (current is TimeoutCancellationException) {
            hasNetworkException = true
        } else if (current !is HttpStatusException) {
            val name = current::class.simpleName
            if (name != null && name in PURE_NETWORK_EXCEPTION_NAMES) {
                hasNetworkException = true
            }
        }
        current.message?.takeIf { it.isNotBlank() }?.let { msg ->
            if (messages.isNotEmpty()) messages.append('\n')
            messages.append(msg)
        }
        current = current.cause
        depth++
    }

    val lowerMessage = messages.toString().lowercase()
    if (lowerMessage.isNotEmpty()) {
        if (STRONG_LOGIN_KEYWORDS.any { lowerMessage.contains(it) } ||
            HTTP_401_MARKERS.any { lowerMessage.contains(it) }
        ) {
            return SearchErrorKind.LOGIN_REQUIRED
        }
        val sourceSupportsLogin = source?.hasLogin() == true || !source?.loginCheckJs.isNullOrBlank()
        if (sourceSupportsLogin && SOURCE_LOGIN_HINT_KEYWORDS.any { lowerMessage.contains(it) }) {
            return SearchErrorKind.LOGIN_REQUIRED
        }
    }

    if (!hasHttpStatusException) {
        if (hasNetworkException) {
            return SearchErrorKind.PURE_NETWORK
        }
        if (lowerMessage.isNotEmpty() && PURE_NETWORK_MESSAGE_MARKERS.any { lowerMessage.contains(it) }) {
            return SearchErrorKind.PURE_NETWORK
        }
    }

    return SearchErrorKind.SOURCE_FAILURE
}

private fun isCloudflareResponse(response: StrResponse): Boolean {
    if (response.raw.headers("cf-mitigated").isNotEmpty()) return true
    val preview = response.body?.take(2048)?.lowercase() ?: return false
    return CLOUDFLARE_BODY_MARKERS.any { preview.contains(it) }
}

private fun isShortLoginRequiredBody(body: String?): Boolean {
    val trimmed = body?.trim() ?: return false
    if (trimmed.isEmpty() || trimmed.length > 512) return false
    val lower = trimmed.lowercase()
    // 跳过完整 HTML 网页，避免误把页头导航栏里的「登录」当成未登录报错
    if (lower.startsWith("<!doctype") || lower.startsWith("<html")) return false
    return STRONG_LOGIN_KEYWORDS.any { lower.contains(it) }
}

private fun isRedirectToLoginPage(
    source: BookSource,
    requestUrl: String?,
    response: StrResponse,
): Boolean {
    val finalUrl = response.url.trim()
    if (finalUrl.isEmpty()) return false
    val finalHostPath = normalizeUrlHostAndPath(finalUrl) ?: return false
    val requestHostPath = requestUrl?.let(::normalizeUrlHostAndPath)
    val hasRedirected = response.raw.priorResponse != null ||
        (requestHostPath != null && finalHostPath != requestHostPath)
    if (!hasRedirected) return false

    val loginUrl = source.loginUrl?.trim()
    if (!loginUrl.isNullOrEmpty() &&
        (loginUrl.startsWith("http://", ignoreCase = true) ||
            loginUrl.startsWith("https://", ignoreCase = true))
    ) {
        val loginHostPath = normalizeUrlHostAndPath(loginUrl)
        if (loginHostPath != null && finalHostPath == loginHostPath && requestHostPath != loginHostPath) {
            return true
        }
    }

    val finalPath = extractUrlPath(finalHostPath)
    val requestPath = requestHostPath?.let(::extractUrlPath)
    return hasLoginPathSegment(finalPath) && (requestPath == null || !hasLoginPathSegment(requestPath))
}

private fun normalizeUrlHostAndPath(rawUrl: String): String? {
    val withoutScheme = rawUrl.substringAfter("://", missingDelimiterValue = "")
    if (withoutScheme.isEmpty()) return null
    val withoutQuery = withoutScheme.substringBefore('#').substringBefore('?')
    return withoutQuery.trimEnd('/').lowercase()
}

private fun extractUrlPath(hostAndPath: String): String {
    val slashIndex = hostAndPath.indexOf('/')
    return if (slashIndex >= 0) hostAndPath.substring(slashIndex) else ""
}

private fun hasLoginPathSegment(path: String): Boolean {
    if (path.isEmpty()) return false
    return LOGIN_URL_SEGMENTS.any { seg ->
        path == seg || path.startsWith("$seg/") || path.contains("$seg.") || path.endsWith(seg)
    }
}
