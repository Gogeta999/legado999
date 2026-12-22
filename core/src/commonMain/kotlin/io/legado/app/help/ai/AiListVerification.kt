package io.legado.app.help.ai

import io.legado.app.data.entities.BookListPage
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.SearchBook
import io.legado.app.help.source.SourceDebugLogger
import io.legado.app.help.source.SourceDebugLoggerElement
import io.legado.app.help.source.exploreKinds
import io.legado.app.model.webBook.BookListPager
import io.legado.app.model.webBook.ExploreOptionSelection
import io.legado.app.model.webBook.WebBook
import io.legado.app.utils.isAbsUrl
import io.legado.app.utils.isDataUrl
import io.legado.app.utils.parseToJsonElementLenient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** 调试任务创建时的目标、分类选项和标签；后台继续运行时保持同一个验证目标。 */
data class AiSourceDebugTarget(
    val key: String,
    val selections: Map<String, ExploreOptionSelection>? = null,
    val tags: List<String?>? = null,
) {
    val isList: Boolean
        get() = key.isNotBlank() && !key.isAbsUrl() && !key.isDataUrl() &&
            !key.startsWith("++") && !key.startsWith("--")

    /** 按分类标题重新取得候选书源的 URL，避免复测修复前的 URL 脚本。 */
    suspend fun resolvedKey(source: BookSource): String {
        if (!isList || !key.contains("::")) return key
        val title = key.substringBefore("::")
        val url = source.exploreKinds(useCache = false).firstOrNull { it.title == title && !it.url.isNullOrBlank() }?.url
        return if (url == null) key else "$title::$url"
    }
}

internal data class AiListPageObservation(
    val page: BookListPage?,
    val response: AiFetchedPage? = null,
    val requestDescription: String = "",
    val error: String? = null,
    val rawListCount: Int? = null,
    val diagnostics: List<String> = emptyList(),
)

private const val MAX_LIST_PAGES = 3

/** 使用实际书源、CookieJar、登录检测和 URL 参数解析请求列表；只收集响应，不读取凭据。 */
internal suspend fun verifyAiListSource(
    source: BookSource,
    target: AiSourceDebugTarget,
    verifyEntry: suspend (SearchBook) -> AiSourceVerification,
): AiSourceVerification {
    val isSearch = !target.key.contains("::")
    // 候选补丁可能已经修改了发现 URL。按当前分类标题解析新规则，而非复测旧的 URL 脚本。
    val key = if (isSearch) target.key else target.resolvedKey(source).substringAfter("::")
    val rule = if (isSearch || source.exploreRule.bookList.isNullOrBlank()) source.searchRule else source.exploreRule
    val rawUrl = if (isSearch) source.searchUrl.orEmpty() else key
    // 普通固定列表允许只有一页；有页码模板或下一页规则的源需要实际试翻页。
    val usesPageTemplate = Regex("\\bpage\\b", RegexOption.IGNORE_CASE).containsMatchIn(rawUrl)
    var selections = target.selections
    return verifyAiListPages(usesPageTemplate, !rule.hasMoreRule.isNullOrBlank(), fetch = { page, nextUrl ->
        var response: AiFetchedPage? = null
        var request = ""
        var rawListCount: Int? = null
        val diagnostics = mutableListOf<String>()
        val logger = object : SourceDebugLogger {
            override fun log(key: String, msg: String, print: Boolean, state: Int, showTime: Boolean) {
                if (msg.startsWith("└列表大小:")) rawListCount = msg.substringAfter(':').toIntOrNull()
                if (msg.startsWith("└hasMoreRule执行出错:")) diagnostics.add(msg)
            }
        }
        try {
            val result = withContext(SourceDebugLoggerElement(logger)) {
                WebBook.getBookListAwait(
                    bookSource = source,
                    key = key,
                    page = page,
                    isSearch = isSearch,
                    nextPageUrl = nextUrl,
                    optionSelections = selections,
                    tags = target.tags,
                    allowFreshInvalidatedOptions = page == 1,
                    onUrlResolved = { resolved ->
                        request = describePaginationRequest(resolved.url, resolved.ruleUrl)
                        if (resolved.resolvedExploreOptions.isNotEmpty()) {
                            selections = resolved.resolvedExploreOptions.associate { it.name to it.selectionSnapshot() }
                        }
                    },
                    onRawResponse = { res -> response = AiFetchedPage(res.url, res.body.orEmpty(), res.code()) },
                    onResponse = { res -> response = AiFetchedPage(res.url, res.body.orEmpty(), res.code()) },
                )
            }
            AiListPageObservation(result, response, request, rawListCount = rawListCount, diagnostics = diagnostics)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AiListPageObservation(null, response, request, e.message.orEmpty(), rawListCount, diagnostics)
        }
    }, verifyEntry = verifyEntry)
}

/** 与真实列表页共用 BookListPager 的下一页地址及去重语义；保留独立页响应供 AI 比较。 */
internal suspend fun verifyAiListPages(
    usesPageTemplate: Boolean,
    explicitHasMore: Boolean,
    fetch: suspend (page: Int, nextUrl: String?) -> AiListPageObservation,
    verifyEntry: suspend (SearchBook) -> AiSourceVerification,
): AiSourceVerification {
    val logs = mutableListOf<String>()
    val captured = linkedMapOf<String, String>()
    val pager = BookListPager()
    val seenUrls = linkedSetOf<String>()
    val samplePages = mutableListOf<Pair<List<SearchBook>, String>>()
    fun result(status: AiVerificationStatus, message: String): AiSourceVerification {
        logs.add(message)
        return AiSourceVerification(status, logs.toList(), captured.toMap())
    }
    for (pageIndex in 1..MAX_LIST_PAGES) {
        val previouslyAdvertised = pager.hasNextPage
        val observation = fetch(pageIndex, pager.nextPageUrl)
        val response = observation.response
        val body = response?.body.orEmpty()
        if (body.isNotBlank()) captured[AiCapturedSourceKeys.listPage(pageIndex)] = body
        logs.add("分页第 $pageIndex 页 ${observation.requestDescription} → ${response?.finalUrl.orEmpty()} HTTP ${response?.statusCode ?: "未知"}")
        observation.diagnostics.forEach { logs.add("分页第 $pageIndex 页 $it") }
        if (response?.statusCode in listOf(401, 403, 429) || response?.finalUrl?.contains("/login/", true) == true) {
            return result(AiVerificationStatus.UNAVAILABLE, "分页第 $pageIndex 页需要完成登录或网站验证。")
        }
        val data = observation.page ?: return result(AiVerificationStatus.FAILED, "分页第 $pageIndex 页解析失败：${observation.error.orEmpty()}")
        if (response != null && response.statusCode >= 400) {
            return result(AiVerificationStatus.FAILED, "分页第 $pageIndex 页接口 HTTP ${response.statusCode}。")
        }
        val before = seenUrls.size
        val newBooks = data.books.filter { it.bookUrl.isNotBlank() && seenUrls.add(it.bookUrl) }
        val matched = observation.rawListCount?.let { "规则匹配 $it 项，" }.orEmpty()
        logs.add("分页第 $pageIndex 页${matched}解析 ${data.books.size} 条，新增 ${newBooks.size} 条，重复或空链接 ${data.books.size - newBooks.size} 条，累计 ${seenUrls.size} 条；hasNextPage=${data.hasNextPage}，下一页地址=${data.nextPageUrl?.substringBefore(",{").orEmpty()}")

        if (data.books.isEmpty()) {
            if (pageIndex == 1 || data.hasNextPage || !data.nextPageUrl.isNullOrBlank() || containsNonEmptyJsonRecords(body)) {
                return result(AiVerificationStatus.FAILED, "分页第 $pageIndex 页获取到响应却没有解析到列表，请核对真实响应格式和规则模式。")
            }
            logs.add("分页第 $pageIndex 页没有更多列表数据，结束验证。")
            break
        }
        if (pageIndex > 1 && !previouslyAdvertised && newBooks.isNotEmpty()) {
            return result(AiVerificationStatus.FAILED, "前一页宣告没有更多，但第 $pageIndex 页实测还有 ${newBooks.size} 条新记录；分页结束条件错误。")
        }
        if (pageIndex > 1 && newBooks.isEmpty()) {
            if (previouslyAdvertised) return result(AiVerificationStatus.FAILED, "分页第 $pageIndex 页全部重复、列表未增长；检查实际页码、每页条数、游标及下一页地址。")
            logs.add("分页已结束，额外探测没有新记录。")
            break
        }
        val pageUrl = response?.finalUrl?.substringBefore(",{").orEmpty()
        val invalid = data.books.filter { it.bookUrl.isBlank() || it.bookUrl.startsWith("javascript:", true) ||
            ((observation.rawListCount ?: data.books.size) > 1 && it.bookUrl.substringBefore(",{") == pageUrl) }
        if (invalid.isNotEmpty()) {
            return result(AiVerificationStatus.FAILED, "分页第 $pageIndex 页 ${invalid.size} 条作品跳转回列表本身或没有有效链接，请修正 bookUrl 或过滤不可打开的条目。")
        }
        samplePages.add(newBooks to body)
        pager.advance(data, before, seenUrls.size)
        if (!usesPageTemplate && data.nextPageUrl.isNullOrBlank()) {
            if (explicitHasMore && data.hasNextPage) {
                return result(AiVerificationStatus.FAILED, "分页第 $pageIndex 页宣告还有更多，但没有页码模板或下一页地址。")
            }
            break
        }
        // 即使声明结束，也探测一次模板页码，识别 hasMoreRule 错误提前停止；固定列表不额外发请求。
        if (!pager.hasNextPage && !explicitHasMore) break
    }

    // 首屏和后续页的数据格式可能不同，各取一个实际可访问的作品执行完整详情/目录/正文调试。
    for ((index, sample) in samplePages.withIndex()) {
        var passed = false
        for (book in sample.first.take(3)) {
            val detail = verifyEntry(book)
            detail.capturedSources.forEach { (key, value) -> captured["${key}Sample${index + 1}"] = value }
            logs.add("跳转样本 ${index + 1}：${book.bookUrl.substringBefore(",{")}，${detail.status}")
            if (detail.status == AiVerificationStatus.PASSED) {
                logs.add("跳转样本 ${index + 1} 详情、目录和正文验证通过。")
                passed = true
                break
            }
            logs.addAll(detail.logs)
            // 仅跳过实际列表里存在的、网站明确报告 404 的条目。未知链接或其他失败仍交给 AI 修复。
            val slug = book.bookUrl.substringBefore(",{").substringBefore('?').substringAfter("://", "").substringAfter('/', "").trim('/')
            val listed = slug.isNotBlank() && sample.second.replace("\\/", "/").contains(slug)
            val detailLogs = detail.logs.takeWhile { !it.contains("开始解析目录页") && !it.contains("开始解析正文页") }
            val missing = detailLogs.any { it.contains("HTTP 404") }
            if (listed && missing) {
                logs.add("跳转样本链接来自真实列表，但站点返回 HTTP 404，尝试同页的其他作品。")
                continue
            }
            return result(detail.status, "跳转样本 ${index + 1} 未通过，请核对该作品详情、目录及正文规则。")
        }
        if (!passed) return result(AiVerificationStatus.UNAVAILABLE, "跳转样本 ${index + 1} 的候选作品均不可访问，暂无法确认解析规则。")
    }
    return result(AiVerificationStatus.PASSED, "列表分页与实际作品跳转验证完成，累计 ${seenUrls.size} 条不同作品。")
}

private fun containsNonEmptyJsonRecords(body: String): Boolean {
    val json = runCatching { parseToJsonElementLenient(body) }.getOrNull() ?: return false
    fun containsRecords(value: kotlinx.serialization.json.JsonElement, depth: Int): Boolean = when {
        depth > 5 -> false
        value is JsonArray -> value.any { it is JsonObject } || value.any { containsRecords(it, depth + 1) }
        value is JsonObject -> value.values.any { containsRecords(it, depth + 1) }
        else -> false
    }
    return containsRecords(json, 0)
}

private fun describePaginationRequest(url: String, ruleUrl: String): String {
    val method = Regex("\"method\"\\s*:\\s*\"(GET|POST)\"", RegexOption.IGNORE_CASE).find(ruleUrl)?.groupValues?.get(1).orEmpty().ifBlank { "GET" }
    val params = Regex("(?:^|[?&\\\" ])(page(?:index|num|no|size)?|offset|limit|start|count|p)=(\\d+)", RegexOption.IGNORE_CASE)
        .findAll(url + " " + ruleUrl).map { "${it.groupValues[1]}=${it.groupValues[2]}" }.distinct().toList()
    return "$method $url ${params.joinToString(" ")}".trim()
}
