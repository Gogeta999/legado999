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
