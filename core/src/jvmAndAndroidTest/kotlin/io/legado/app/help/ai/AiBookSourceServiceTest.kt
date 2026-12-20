package io.legado.app.help.ai

import io.legado.app.constant.BookSourceType
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.rule.SearchRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiBookSourceServiceTest {

    private val testConfig = AiApiConfig(
        baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        apiKey = "AIzaSyServiceSecretKey999999999",
        model = "gemini-2.5-flash",
    )

    @Test
    fun `DEBUG_FIX 端到端链路携带瘦身上下文并返回可读 Diff`() = runBlocking {
        var sentPayload = ""
        val client = OpenAiCompatClient { _, _, body, _ ->
            sentPayload = body
            AiHttpResponse(
                code = 200,
                body = """
                {
                  "model": "gemini-2.5-flash",
                  "choices": [
                    {
                      "message": {
                        "role": "assistant",
                        "content": "```json\n{\"summary\":\"搜索页 DOM 结构已更新为 .search-item\",\"patch\":{\"ruleSearch\":{\"bookList\":\"class.search-item\"}}}\n```"
                      }
                    }
                  ]
                }
                """.trimIndent(),
            )
        }
        val service = AiBookSourceService(client = client, configLoader = { testConfig })

        val source = BookSource(
            bookSourceUrl = "https://novel.example.com",
            bookSourceName = "示例小说网",
            searchUrl = "/s?kw={{key}}",
        ).apply {
            searchRule = SearchRule(bookList = "class.old-item", name = "h3@text")
        }

        val request = AiBookSourceFixRequest(
            bookSource = source,
            mode = AiBookSourceFixMode.DEBUG_FIX,
            userInstruction = "搜索返回空列表",
            debugLogs = listOf("开始搜索: 斗破", "列表为空: class.old-item"),
            capturedSources = mapOf(
                AiCapturedSourceKeys.SEARCH to "<html><script>evil()</script><div class=\"search-item\"><h3>斗破</h3></div></html>",
            ),
        )

        val result = service.fixBookSource(request).getOrThrow()

        assertTrue(sentPayload.contains("搜索返回空列表"))
        assertTrue(sentPayload.contains("列表为空: class.old-item"))
        assertTrue(sentPayload.contains("search-item"))
        assertFalse(sentPayload.contains("evil()"))

        assertTrue(result.hasChanges)
        assertEquals("搜索页 DOM 结构已更新为 .search-item", result.summary)
        assertEquals("class.search-item", result.patchedSource.searchRule.bookList)
        assertEquals("h3@text", result.patchedSource.searchRule.name)
        assertEquals("class.old-item", source.searchRule.bookList)
        assertEquals(1, result.diffs.size)
        assertEquals("ruleSearch.bookList", result.diffs[0].fieldPath)
    }

    @Test
    fun `AI 返回空 patch 时 hasChanges 为 false`() = runBlocking {
        val client = OpenAiCompatClient { _, _, _, _ ->
            AiHttpResponse(
                code = 200,
                body = """{"choices":[{"message":{"content":"{\"summary\":\"规则正常，无需改动\",\"patch\":{}}"}}]}""",
            )
        }
        val service = AiBookSourceService(client = client, configLoader = { testConfig })
        val request = AiBookSourceFixRequest(
            bookSource = BookSource(bookSourceUrl = "https://ok.test", bookSourceName = "正常源"),
            mode = AiBookSourceFixMode.EDIT_ASSIST,
        )

        val result = service.fixBookSource(request).getOrThrow()
        assertFalse(result.hasChanges)
        assertTrue(result.diffs.isEmpty())
        assertEquals("规则正常，无需改动", result.summary)
    }

    @Test
    fun `视频修复包含类型和登录能力并补充漏掉的书源类型`() = runBlocking {
        var payload = ""
        val client = OpenAiCompatClient { _, _, body, _ ->
            payload = body
            AiHttpResponse(
                code = 200,
                body = """{"choices":[{"message":{"content":"{\"summary\":\"视频源登录修复\",\"patch\":{\"loginUrl\":\"/login\",\"loginCheckJs\":\"result;\",\"enabledCookieJar\":true,\"ruleContent\":{\"content\":\"@css:video@src\"}}}"}}]}""",
            )
        }
        val service = AiBookSourceService(client = client, configLoader = { testConfig })
        val request = AiBookSourceFixRequest(
            bookSource = BookSource(bookSourceUrl = "https://video.example.com", bookSourceName = "测试源"),
            mode = AiBookSourceFixMode.DEBUG_FIX,
            capturedSources = mapOf(AiCapturedSourceKeys.SEARCH to "<div class='search-videos'><a href='/watch/1'>影片</a></div>"),
        )
        val result = service.fixBookSource(request).getOrThrow()
        assertTrue(payload.contains("实际类型可能为 视频 (4)"))
        assertTrue(payload.contains("source.getLoginInfoMap()"))
        assertTrue(payload.contains("java.startBrowserAwait"))
        assertTrue(payload.contains("Android 普通书源请求已有 Cloudflare 验证会话处理"))
        assertEquals(BookSourceType.video, result.patchedSource.bookSourceType)
        assertEquals("/login", result.patchedSource.loginUrl)
        assertEquals("result;", result.patchedSource.loginCheckJs)
        assertTrue(result.diffs.any { it.fieldPath == "bookSourceType" })
    }

    @Test
    fun `登录修复确认真实入口并生成原生表单`() = runBlocking {
        val origin = "https://example.test"
        val visited = mutableListOf<String>()
        var payload = ""
        val client = OpenAiCompatClient { _, _, body, _ ->
            payload = body
            AiHttpResponse(
                code = 200,
                body = """{"choices":[{"message":{"content":"{\"summary\":\"修复原生登录\",\"patch\":{\"loginUrl\":\"function login() {}\",\"loginUi\":[{\"name\":\"账号\",\"type\":\"text\"},{\"name\":\"密码\",\"type\":\"password\"}],\"enabledCookieJar\":true}}"}}]}""",
            )
        }
        val service = AiBookSourceService(
            client = client,
            configLoader = { testConfig },
            loginPageFetcher = { url ->
                visited.add(url)
                when (url) {
                    "$origin/login" -> AiFetchedPage(url, "<title>Not found</title>", 404)
                    "$origin/" -> AiFetchedPage(url, "<a href='/account/sign-in'>Sign in</a>")
                    "$origin/account/sign-in" -> AiFetchedPage(
                        url,
                        """<form action="/session/create" method="POST">
                            <input name="email" type="text">
                            <input name="passwd" type="password">
                            <input name="csrf" type="hidden" value="private-csrf-value">
                        </form>""",
                    )
                    else -> error("Unexpected request $url")
                }
            },
        )
        val result = service.fixBookSource(
            AiBookSourceFixRequest(
                bookSource = BookSource(bookSourceUrl = origin, bookSourceName = "测试源", loginUrl = "$origin/login"),
                mode = AiBookSourceFixMode.EDIT_ASSIST,
                userInstruction = "修复登录 404，生成自定义登录表单",
                deepInspectAndVerify = true,
            )
        ).getOrThrow()

        assertEquals(listOf("$origin/login", "$origin/", "$origin/account/sign-in"), visited)
        assertTrue(payload.contains("HTTP 404"))
        assertTrue(payload.contains("$origin/session/create"))
        assertTrue(payload.contains("passwd:password"))
        assertTrue(payload.contains("style.cols"))
        assertFalse(payload.contains("private-csrf-value"))
        assertTrue(result.patchedSource.loginUi.orEmpty().contains("password"))
        assertEquals("function login() {}", result.patchedSource.loginUrl)
    }

    @Test
    fun `EDIT_ASSIST 默认快速模式不自动联网探测也不越权改书源类型`() = runBlocking {
        var fetched = false
        var payload = ""
        val client = OpenAiCompatClient { _, _, body, _ ->
            payload = body
            AiHttpResponse(
                code = 200,
                body = """{"choices":[{"message":{"content":"{\"summary\":\"按要求更新搜索 URL\",\"patch\":{\"searchUrl\":\"/search?q={{key}}\"}}"}}]}""",
            )
        }
        val service = AiBookSourceService(
            client = client,
            configLoader = { testConfig },
            loginPageFetcher = {
                fetched = true
                AiFetchedPage(it, "<html/>")
            },
        )
        val source = BookSource(
            bookSourceUrl = "https://video.example.com",
            bookSourceName = "测试源",
            bookSourceType = BookSourceType.default,
        )
        val result = service.fixBookSource(
            AiBookSourceFixRequest(
                bookSource = source,
                mode = AiBookSourceFixMode.EDIT_ASSIST,
                userInstruction = "只把 searchUrl 改成 /search?q={{key}}，顺便看看登录",
            )
        ).getOrThrow()

        assertFalse(fetched)
        assertTrue(payload.contains("严格按照用户指示做最小、精准修改"))
        assertEquals("/search?q={{key}}", result.patchedSource.searchUrl)
        assertEquals(BookSourceType.default, result.patchedSource.bookSourceType)
        assertEquals(1, result.diffs.size)
    }

    @Test
    fun `服务失败时返回脱敏的 Result failure 且不泄漏密钥`() = runBlocking {
        val client = OpenAiCompatClient { _, _, _, _ ->
            throw RuntimeException("Unauthorized for key ${testConfig.apiKey}")
        }
        val service = AiBookSourceService(client = client, configLoader = { testConfig })
        val request = AiBookSourceFixRequest(
            bookSource = BookSource(bookSourceUrl = "https://err.test", bookSourceName = "错误源"),
            mode = AiBookSourceFixMode.DEBUG_FIX,
        )

        val outcome = service.fixBookSource(request)
        assertTrue(outcome.isFailure)
        val msg = outcome.exceptionOrNull()?.message.orEmpty()
        assertFalse(msg.contains(testConfig.apiKey))
    }

    @Test
    fun `CancellationException 原样上抛不被吞成 Result failure`() = runBlocking {
        val client = OpenAiCompatClient { _, _, _, _ ->
            throw CancellationException("user cancelled")
        }
        val service = AiBookSourceService(client = client, configLoader = { testConfig })
        val request = AiBookSourceFixRequest(
            bookSource = BookSource(bookSourceUrl = "https://cancel.test", bookSourceName = "取消源"),
            mode = AiBookSourceFixMode.DEBUG_FIX,
        )

        var cancelled = false
        try {
            service.fixBookSource(request)
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }
}
