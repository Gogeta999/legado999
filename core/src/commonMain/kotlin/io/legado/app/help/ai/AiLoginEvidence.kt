package io.legado.app.help.ai

import io.legado.app.constant.AppConst
import io.legado.app.data.entities.BookSource
import io.legado.app.help.http.KmpHttpClientBuilder
import io.legado.app.help.http.newCallResponse
import io.legado.app.help.http.text
import io.legado.app.utils.isAbsUrl
import kotlinx.coroutines.CancellationException
import org.jsoup.Jsoup
import kotlin.time.Duration.Companion.seconds

private val loginTerms = Regex("登录|登入|登錄|登陆|登陸|log[-_ ]?in|sign[-_ ]?in", RegexOption.IGNORE_CASE)
private val credentialQuery = Regex("[?&](?:token|access_token|session|sessionid|code|password|api_key)=", RegexOption.IGNORE_CASE)

internal fun isLoginRepairRequest(instruction: String): Boolean =
    loginTerms.containsMatchIn(instruction)

/** 公共页面 GET，不读取书源已保存的登录头、Cookie、密码或执行书源脚本。 */
internal suspend fun fetchPublicSourcePage(pageUrl: String): AiFetchedPage {
    val response = KmpHttpClientBuilder()
        .readTimeout(10.seconds)
        .callTimeout(10.seconds)
        .build()
        .newCallResponse {
            url(pageUrl)
            header("User-Agent", AppConst.DEFAULT_USER_AGENT)
            get()
        }
    return try {
        AiFetchedPage(response.request.url.toString(), response.body.text(), response.code)
    } finally {
        response.close()
    }
}

internal fun resolvePublicSourceUrl(baseUrl: String, value: String): String? {
    if (!baseUrl.isAbsUrl()) return null
    val raw = value.trim().substringBefore('#')
    if (raw.isBlank() || raw.any { it.isWhitespace() || it in "{}<>\"'()," } ||
        credentialQuery.containsMatchIn(raw) ||
        raw.startsWith("@js:", true) || !raw.isAbsUrl() && ':' in raw.substringBefore('/')) return null
    val url = AiBookSourceGenerator.resolveAbsoluteUrl(baseUrl, raw)
    val urlOrigin = AiBookSourceGenerator.extractOriginUrl(url)
    return url.takeIf {
        it.isAbsUrl() && '@' !in urlOrigin &&
            urlOrigin.equals(AiBookSourceGenerator.extractOriginUrl(baseUrl), true)
    }
}

/** 仅查询已配置的登录网址、站点首页及首页实际链接，提供表单结构而不发送输入值。 */
internal suspend fun collectLoginEvidence(
    source: BookSource,
    fetchPage: suspend (String) -> AiFetchedPage,
): String {
    if (!source.bookSourceUrl.isAbsUrl()) return ""
    val origin = AiBookSourceGenerator.extractOriginUrl(source.bookSourceUrl)
    if ('@' in origin) return ""
    val homeUrl = "$origin/"
    val evidence = mutableListOf<String>()
    val visited = mutableSetOf<String>()

    suspend fun inspect(url: String): String? {
        if (!visited.add(url)) return null
        val page = try {
            fetchPage(url)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            evidence.add("$url 请求失败")
            return null
        }
        val document = try {
            Jsoup.parse(page.body, page.finalUrl)
        } catch (_: Exception) {
            evidence.add("$url (HTTP ${page.statusCode})，未能解析页面结构")
            return null
        }
        val links = document.select("a[href]").asSequence()
            .filter { loginTerms.containsMatchIn(it.attr("href")) || loginTerms.containsMatchIn(it.text()) }
            .mapNotNull { resolvePublicSourceUrl(page.finalUrl, it.attr("href")) }
            .distinct().take(6).toList()
        val forms = document.select("form").filter { form ->
            form.select("input[type=password]").isNotEmpty() ||
                loginTerms.containsMatchIn(form.attr("action")) || loginTerms.containsMatchIn(form.attr("id"))
        }.take(4)
        evidence.add(buildString {
            appendLine("请求 $url → ${page.finalUrl} (HTTP ${page.statusCode})")
            appendLine("标题 ${document.title().take(160)}")
            if (links.isNotEmpty()) appendLine("页面真实登录链接 ${links.joinToString().take(1200)}")
            for (form in forms) {
                appendLine("表单 method=${form.attr("method").ifBlank { "GET" }} action=${form.absUrl("action").ifBlank { page.finalUrl }}")
                val fields = form.select("input[name], button[name], select[name], textarea[name]").take(24)
                appendLine(fields.joinToString(", ") { "${it.attr("name")}:${it.attr("type").ifBlank { it.tagName() }}" }.take(1200))
            }
            if (forms.isEmpty()) appendLine("未发现可直接提交的登录表单")
        }.take(4000))
        // 首页有原生密码表单时无需再猜入口；否则只打开真实存在的同源登录链接。
        return links.firstOrNull { it !in visited }?.takeIf { forms.isEmpty() }
    }

    source.loginUrl?.let { resolvePublicSourceUrl(homeUrl, it) }
        ?.takeUnless { AiBookSourceGenerator.sameUrl(it, homeUrl) }
        ?.let { inspect(it) }
    inspect(homeUrl)?.let { inspect(it) }
    return evidence.joinToString("\n").take(12_000)
}
