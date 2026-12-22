package io.legado.app.help.ai

import io.legado.app.data.entities.BookSource
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiSourceAssistantTest {
    private val config = AiApiConfig(baseUrl = "https://ai.example.test/v1", apiKey = "test-key", model = "test-model")

    private fun reply(content: String): AiHttpResponse = AiHttpResponse(200, buildJsonObject {
        put("choices", buildJsonArray {
            add(buildJsonObject { put("message", buildJsonObject { put("content", content) }) })
        })
    }.toString())

    @Test
    fun `模型可按需获取规则文档及真实网页与页面引用的外链脚本再给出修改`() = runBlocking {
        val payloads = mutableListOf<String>()
        val visited = mutableListOf<String>()
        val client = OpenAiCompatClient { _, _, body, _ ->
            payloads.add(body)
            if (payloads.size == 1) {
                reply(
                    """{"inspect":["/categories","https://cdn.static.test/v1/js/loadMore.js","https://cdn.static.test/v1/js/pager.js","https://other.test/private"],"readDocs":["xpathHelp"]}"""
                )
            } else {
                reply("""{"summary":"已适配分类","patch":{"exploreUrl":"最新::/categories"}}""")
            }
        }
        val assistant = AiSourceAssistant(
            client,
            fetchPage = { url ->
                visited.add(url)
                if (url.endsWith(".js")) {
                    AiFetchedPage(url, "/* comment */ function next() { return '/api/more?p=2'; }")
                } else {
                    AiFetchedPage(url, "<main class='actual-categories'>分类</main>")
                }
            },
            readDoc = { "实际文档 $it" },
        )
        val seedHtml = """<html><head><script src="https://cdn.static.test/v1/js/loadMore.js"></script></head><body></body></html>"""
        val result = assistant.complete(
            config = config,
            siteUrl = "https://source.test",
            messages = listOf(AiChatMessage("system", "rules"), AiChatMessage("user", "添加发现分类")),
            temperature = 0.2,
            mode = AiAssistantMode.DEEP_REPAIR,
            seedHtmlSources = listOf(seedHtml),
        )

        assertEquals(
            listOf(
                "https://source.test/categories",
                "https://cdn.static.test/v1/js/loadMore.js",
                "https://cdn.static.test/v1/js/pager.js",
            ),
            visited,
        )
        assertEquals(2, payloads.size)
        // DEEP_REPAIR 不预塞两本大文档，降低首字延迟
        assertFalse(payloads.first().contains("实际文档 jsHelp"))
        assertTrue(payloads.first().contains("loadMore.js"))
        assertTrue(payloads.last().contains("actual-categories"))
        assertTrue(payloads.last().contains("/api/more?p=2"))
        assertTrue(payloads.last().contains("实际文档 xpathHelp"))
        assertTrue(result.content.contains("exploreUrl"))
    }

    @Test
    fun `FULL_GENERATE 预加载核心文档而 FAST_EDIT 单轮直出不联网探测`() = runBlocking {
        val genPayloads = mutableListOf<String>()
        val genClient = OpenAiCompatClient { _, _, body, _ ->
            genPayloads.add(body)
            reply("""{"summary":"ok","patch":{}}""")
        }
        val genAssistant = AiSourceAssistant(genClient, readDoc = { "参考文档 $it" })
        genAssistant.complete(
            config = config,
            siteUrl = "https://source.test",
            messages = listOf(AiChatMessage("system", "sys"), AiChatMessage("user", "generate")),
            temperature = 0.2,
            mode = AiAssistantMode.FULL_GENERATE,
        )
        assertTrue(genPayloads.first().contains("参考文档 ruleHelp"))
        assertTrue(genPayloads.first().contains("参考文档 jsHelp"))

        var fetched = false
        val fastPayloads = mutableListOf<String>()
        val fastClient = OpenAiCompatClient { _, _, body, _ ->
            fastPayloads.add(body)
            reply("""{"summary":"只改了分页","patch":{"ruleExplore":{"hasMoreRule":"@js:true"}}}""")
        }
        val fastAssistant = AiSourceAssistant(
            fastClient,
            fetchPage = {
                fetched = true
                AiFetchedPage(it, "<html/>")
            },
            readDoc = { "参考文档 $it" },
        )
        val fastSteps = mutableListOf<AiAssistantProgress>()
        val fastResult = fastAssistant.complete(
            config = config,
            siteUrl = "https://source.test",
            messages = listOf(AiChatMessage("system", "sys"), AiChatMessage("user", "把 hasMoreRule 改成 true")),
            temperature = 0.2,
            mode = AiAssistantMode.FAST_EDIT,
            initialSteps = listOf("已读取书源草稿（测试源）"),
            onProgress = { fastSteps.add(it) },
        )
        assertFalse(fetched)
        assertEquals(1, fastPayloads.size)
        assertFalse(fastPayloads.first().contains("参考文档 ruleHelp"))
        assertTrue(fastResult.content.contains("hasMoreRule"))
        assertTrue(fastSteps.isNotEmpty())
        assertTrue(fastSteps.first().completedSteps.size >= 3)
        assertTrue(fastResult.tokenUsage?.hasData == true)
    }

    @Test
    fun `修复复测失败后继续修正并保留原始差异`() = runBlocking {
        val payloads = mutableListOf<String>()
        val client = OpenAiCompatClient { _, _, body, _ ->
            payloads.add(body)
            if (payloads.size == 1) reply("""{"summary":"修复搜索","patch":{"searchUrl":"/search"}}""")
            else reply("""{"summary":"修复目录","patch":{"ruleToc":{"chapterList":".chapter"}}}""")
        }
        val service = AiBookSourceService(client = client, configLoader = { config })
        val original = BookSource(bookSourceName = "示例", bookSourceUrl = "https://source.test")
        val tested = mutableListOf<BookSource>()
        val result = service.repairAndVerify(
            request = AiBookSourceFixRequest(original, AiBookSourceFixMode.DEBUG_FIX),
            verify = { candidate ->
                tested.add(candidate)
                if (tested.size == 1) AiSourceVerification(AiVerificationStatus.FAILED, listOf("目录为空"), mapOf(AiCapturedSourceKeys.TOC to "<a class='chapter'>1</a>"))
                else AiSourceVerification(AiVerificationStatus.PASSED)
            },
        ).getOrThrow()

        assertEquals(2, tested.size)
        assertTrue(payloads.last().contains("目录为空"))
        assertTrue(payloads.last().contains("chapter"))
        assertEquals(AiVerificationStatus.PASSED, result.verification)
        assertEquals(setOf("searchUrl", "ruleToc.chapterList"), result.diffs.map { it.fieldPath }.toSet())
        assertFalse(original.searchUrl == "/search")
        assertEquals("/search", result.patchedSource.searchUrl)
    }

    @Test
    fun `首轮 AI 修复前先实测分页并提交第二页证据`() = runBlocking {
        val payloads = mutableListOf<String>()
        val service = AiBookSourceService(client = OpenAiCompatClient { _, _, body, _ ->
            payloads.add(body)
            reply("""{"summary":"修复分页","patch":{"exploreUrl":"书架::/new"}}""")
        }, configLoader = { config })
        val original = BookSource(bookSourceName = "示例", bookSourceUrl = "https://source.test", exploreUrl = "书架::/old")
        val result = service.repairAndVerify(
            request = AiBookSourceFixRequest(original, AiBookSourceFixMode.DEBUG_FIX,
                debugTarget = AiSourceDebugTarget("书架::/old")),
            verify = { source ->
                if (source.exploreUrl == original.exploreUrl) {
                    assertTrue(payloads.isEmpty())
                    AiSourceVerification(AiVerificationStatus.FAILED, listOf("分页第 2 页全部重复"),
                        mapOf(AiCapturedSourceKeys.listPage(2) to "unique-pagination-evidence"))
                } else AiSourceVerification(AiVerificationStatus.PASSED)
            },
        ).getOrThrow()
        assertTrue(payloads.first().contains("unique-pagination-evidence"))
        assertTrue(payloads.first().contains("分页第 2 页全部重复"))
        assertEquals(AiVerificationStatus.PASSED, result.verification)
    }

    @Test
    fun `连续三轮失败时停止并保留未验证的候选书源`() = runBlocking {
        var calls = 0
        val client = OpenAiCompatClient { _, _, _, _ ->
            calls++
            reply("""{"summary":"修复","patch":{"searchUrl":"/search/$calls"}}""")
        }
        val service = AiBookSourceService(client = client, configLoader = { config })
        val original = BookSource(bookSourceName = "示例", bookSourceUrl = "https://source.test")
        val result = service.repairAndVerify(
            request = AiBookSourceFixRequest(original, AiBookSourceFixMode.DEBUG_FIX),
            verify = { AiSourceVerification(AiVerificationStatus.FAILED, listOf("本轮搜索失败")) },
        ).getOrThrow()

        assertEquals(3, calls)
        assertEquals(AiVerificationStatus.FAILED, result.verification)
        assertEquals("/search/3", result.patchedSource.searchUrl)
        assertTrue(original.searchUrl.isNullOrBlank())
        assertTrue(result.warnings.any { it.contains("3 轮") })
    }
}
