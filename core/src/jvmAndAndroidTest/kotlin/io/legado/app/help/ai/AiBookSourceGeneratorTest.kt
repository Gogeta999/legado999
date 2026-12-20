package io.legado.app.help.ai

import io.legado.app.constant.BookSourceType
import io.legado.app.data.entities.Book
import io.legado.app.data.entities.BookChapter
import io.legado.app.data.entities.BookSource
import io.legado.app.data.entities.SearchBook
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiBookSourceGeneratorTest {

    private val testSecretKey = "AIzaSyGeneratorSecretKey9876543210"
    private val testConfig = AiApiConfig(
        baseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        apiKey = testSecretKey,
        model = "gemini-3.8-flash",
    )

    private fun aiJsonResponse(contentJson: String): AiHttpResponse {
        val escaped = contentJson
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        return AiHttpResponse(
            code = 200,
            body = """{"model":"gemini-3.8-flash","choices":[{"message":{"role":"assistant","content":"$escaped"}}]}""",
        )
    }

    @Test
    fun `默认文本类型可根据视频列表结构修正且保留小说类型`() {
        assertEquals(BookSourceType.video, AiBookSourceGenerator.resolveSourceType(
            BookSourceType.default,
            "<div class='home-rows-videos-div'><a class='search-videos' href='/watch/1'>影片</a></div>",
            "https://example.com", "",
        ))
        assertEquals(BookSourceType.default, AiBookSourceGenerator.resolveSourceType(
            BookSourceType.default, "<meta property='og:novel:book_name'><video src='/trailer.mp4'>",
            "https://example.com", "",
        ))
        assertEquals(BookSourceType.video, AiBookSourceGenerator.parseSourceType("video"))
    }

    @Test
    fun `识别视频类型后全阶段使用视频语义且接受实际播放地址`() = runBlocking {
        val replies = ArrayDeque(listOf(
            """{"bookSourceName":"影视","bookSourceUrl":"https://video.example.com","bookSourceType":0,"searchUrl":"","fallbackBookUrl":"/vod/7","loginUrl":"/login","loginCheckJs":"result;"}""",
            """{"summary":"ok","patch":{"ruleBookInfo":{"name":"h1@text"}}}""",
            """{"summary":"ok","patch":{"ruleToc":{"chapterList":".episode-list a","chapterName":"text","chapterUrl":"href"}}}""",
            """{"summary":"ok","patch":{"ruleContent":{"content":"@css:video@src"}}}""",
        ))
        val prompts = mutableListOf<String>()
        val client = OpenAiCompatClient { _, _, body, _ ->
            prompts.add(body)
            aiJsonResponse(replies.removeFirst())
        }
        val fetcher = object : AiSitePageFetcher {
            override suspend fun fetchPage(url: String, source: BookSource, key: String?, page: Int?) =
                AiFetchedPage(finalUrl = url, body = "<div class='search-videos'><a href='/vod/7'>影片</a></div><video src='https://cdn.example.com/ep.m3u8'></video>")
        }
        val verifier = object : AiBookSourceRuleVerifier {
            override suspend fun verifySearch(source: BookSource, keyword: String) = emptyList<SearchBook>()
            override suspend fun verifyBookInfo(source: BookSource, book: Book): Book {
                assertEquals(BookSourceType.video, source.bookSourceType)
                assertEquals("/login", source.loginUrl)
                assertEquals("result;", source.loginCheckJs)
                return book.copy(name = "影片", tocUrl = book.bookUrl)
            }
            override suspend fun verifyToc(source: BookSource, book: Book) = listOf(
                BookChapter(title = "第1集", url = "/watch/7/1", bookUrl = book.bookUrl),
            )
            override suspend fun verifyContent(source: BookSource, book: Book, chapter: BookChapter) =
                "https://cdn.example.com/ep.m3u8"
        }
        val result = AiBookSourceGenerator(client, fetcher, verifier, configLoader = { testConfig })
            .generate(AiBookSourceGenerateRequest("https://video.example.com")).getOrThrow()
        assertEquals(BookSourceType.video, result.source.bookSourceType)
        assertTrue(result.hasVerifiedContent)
        assertTrue(prompts.drop(1).all { it.contains("当前书源类型 视频 (4)") })
    }

    @Test
    fun `5阶段完整成功链路验证进度回调与详情页HTML复用`() = runBlocking {
        val fetchedUrls = mutableListOf<String>()
        val progressHistory = mutableListOf<List<AiGenerateStageState>>()

        val aiReplies = ArrayDeque(
            listOf(
                // Stage 1: HOME_ANALYSIS
                """
                {
                  "bookSourceName": "星辰小说网",
                  "bookSourceUrl": "https://novel.example.com",
                  "bookSourceType": 0,
                  "header": "{\"User-Agent\":\"LegadoTest\"}",
                  "enabledCookieJar": true,
                  "loginUrl": "/login",
                  "loginUi": [{"name":"username","type":"text"}],
                  "loginCheckJs": "result;",
                  "searchUrl": "/search?q={{key}}&page={{page}}",
                  "exploreUrl": "玄幻::/xuanhuan/{{page}}.html",
                  "exploreStyle": 2,
                  "ruleExplore": {"bookList":".featured", "name":"h3@text"},
                  "suggestedKeyword": "凡人",
                  "fallbackBookUrl": "/book/1001/",
                  "summary": "经典笔趣阁结构小说站，支持 GET 搜索"
                }
                """.trimIndent(),
                // Stage 2: SEARCH_RULE
                """
                {
                  "summary": "搜索结果在 .search-list .item 中",
                  "patch": {
                    "ruleSearch": {
                      "bookList": "class.search-list@class.item",
                      "name": "tag.h3@text",
                      "author": "class.author@text",
                      "bookUrl": "tag.a.0@href"
                    }
                  }
                }
                """.trimIndent(),
                // Stage 3: BOOK_INFO_RULE
                """
                {
                  "summary": "详情页提供 og:novel 元数据，目录同页",
                  "patch": {
                    "ruleBookInfo": {
                      "name": "meta[property=og:novel:book_name]@content",
                      "author": "meta[property=og:novel:author]@content",
                      "intro": "id.intro@text"
                    }
                  }
                }
                """.trimIndent(),
                // Stage 4: TOC_RULE
                """
                {
                  "summary": "目录位于 #chapter-list dd a",
                  "patch": {
                    "ruleToc": {
                      "chapterList": "id.chapter-list@tag.dd",
                      "chapterName": "tag.a@text",
                      "chapterUrl": "tag.a@href"
                    }
                  }
                }
                """.trimIndent(),
                // Stage 5: CONTENT_RULE
                """
                {
                  "summary": "正文位于 #chapter-content，去除站点广告",
                  "patch": {
                    "ruleContent": {
                      "content": "id.chapter-content@html",
                      "replaceRegex": "##请记住本书首发域名.*##"
                    }
                  }
                }
                """.trimIndent(),
            )
        )

        val client = OpenAiCompatClient { _, _, _, _ ->
            aiJsonResponse(aiReplies.removeFirst())
        }

        val fetcher = object : AiSitePageFetcher {
            override suspend fun fetchPage(
                url: String,
                source: BookSource,
                key: String?,
                page: Int?,
            ): AiFetchedPage {
                fetchedUrls.add(url)
                return when {
                    url == "https://novel.example.com" -> AiFetchedPage(
                        finalUrl = "https://novel.example.com/",
                        body = """
                            <html><head><title>星辰小说网</title></head><body>
                            <form action="/search" method="get"><input name="q" /></form>
                            <a href="/book/1001/">凡人修仙传</a>
                            </body></html>
                        """.trimIndent(),
                    )
                    url.startsWith("/search") -> AiFetchedPage(
                        finalUrl = "https://novel.example.com/search?q=$key&page=$page",
                        body = """<div class="search-list"><div class="item"><h3><a href="/book/1001/">凡人修仙传</a></h3><span class="author">忘语</span></div></div>""",
                    )
                    url == "https://novel.example.com/book/1001/" -> AiFetchedPage(
                        finalUrl = "https://novel.example.com/book/1001/",
                        body = """
                            <html><head>
                              <meta property="og:novel:book_name" content="凡人修仙传" />
                              <meta property="og:novel:author" content="忘语" />
                            </head><body>
                              <div id="intro">一个普通山村穷小子，偶然之下跨入江湖小门派。</div>
                              <div id="chapter-list">
                                <dd><a href="/book/1001/1.html">第一章 山边小村</a></dd>
                                <dd><a href="/book/1001/2.html">第二章 青牛镇</a></dd>
                              </div>
                            </body></html>
                        """.trimIndent(),
                    )
                    url == "https://novel.example.com/book/1001/1.html" -> AiFetchedPage(
                        finalUrl = "https://novel.example.com/book/1001/1.html",
                        body = """<div id="chapter-content">二愣子睁大着双眼，直直望着茅草和烂泥糊成的黑屋顶，浑然不觉窗外晨曦已透进屋里。请记住本书首发域名</div>""",
                    )
                    else -> error("Unexpected fetch URL: $url")
                }
            }
        }

        val verifier = object : AiBookSourceRuleVerifier {
            override suspend fun verifySearch(source: BookSource, keyword: String): List<SearchBook> {
                assertEquals("凡人", keyword)
                assertEquals("class.search-list@class.item", source.searchRule.bookList)
                return listOf(
                    SearchBook(
                        bookUrl = "/book/1001/",
                        name = "凡人修仙传",
                        author = "忘语",
                    )
                )
            }

            override suspend fun verifyBookInfo(source: BookSource, book: Book): Book {
                assertEquals("https://novel.example.com/book/1001/", book.bookUrl)
                // 校验时探针对象书名应为空，确保不是搜索结果冒充详情规则生效
                assertEquals("", book.name)
                return book.copy(
                    name = "凡人修仙传",
                    author = "忘语",
                    intro = "一个普通山村穷小子，偶然之下跨入江湖小门派。",
                    tocUrl = book.bookUrl, // 目录与详情同页
                )
            }

            override suspend fun verifyToc(source: BookSource, book: Book): List<BookChapter> {
                assertEquals("https://novel.example.com/book/1001/", book.tocUrl)
                return listOf(
                    BookChapter(title = "第一卷 七玄门风云", url = "第一卷 七玄门风云0", isVolume = true, bookUrl = book.bookUrl, index = 0),
                    BookChapter(title = "第一章 山边小村", url = "/book/1001/1.html", isVolume = false, bookUrl = book.bookUrl, index = 1),
                    BookChapter(title = "第二章 青牛镇", url = "/book/1001/2.html", isVolume = false, bookUrl = book.bookUrl, index = 2),
                )
            }

            override suspend fun verifyContent(source: BookSource, book: Book, chapter: BookChapter): String {
                assertEquals("第一章 山边小村", chapter.title)
                assertEquals("id.chapter-content@html", source.contentRule.content)
                return "二愣子睁大着双眼，直直望着茅草和烂泥糊成的黑屋顶，浑然不觉窗外晨曦已透进屋里。"
            }
        }

        val generator = AiBookSourceGenerator(
            client = client,
            pageFetcher = fetcher,
            ruleVerifier = verifier,
            configLoader = { testConfig },
        )
        val service = AiBookSourceService(
            client = client,
            configLoader = { testConfig },
            generator = generator,
        )

        // 省略协议自动补全 https://
        val result = service.generateBookSource(
            request = AiBookSourceGenerateRequest(siteUrl = "novel.example.com"),
            onProgress = { snapshot -> progressHistory.add(snapshot) },
        ).getOrThrow()

        assertEquals(5, result.passedStageCount)
        assertEquals("/login", result.source.loginUrl)
        assertEquals("result;", result.source.loginCheckJs)
        assertTrue(result.source.loginUi.orEmpty().contains("username"))
        assertEquals(5, result.totalStageCount)
        assertTrue(result.hasVerifiedContent)
        assertFalse(result.hasWarnings)
        assertTrue(result.warnings.isEmpty())
        assertTrue(result.stages.all { it.status == AiStageStatus.PASSED })

        // 验证 Stage 4 复用了 Stage 3 详情页 HTML（未重复抓取 /book/1001/）
        assertEquals(1, fetchedUrls.count { it == "https://novel.example.com/book/1001/" })
        assertEquals(4, fetchedUrls.size) // 首页 + 搜索页 + 详情页(复用为目录页) + 正文页

        // 验证生成的 BookSource 字段与预览样本
        assertEquals("星辰小说网", result.source.bookSourceName)
        assertEquals("https://novel.example.com", result.source.bookSourceUrl)
        assertEquals("/search?q={{key}}&page={{page}}", result.source.searchUrl)
        assertEquals("玄幻::/xuanhuan/{{page}}.html", result.source.exploreUrl)
        assertEquals(2, result.source.exploreStyle)
        assertEquals(".featured", result.source.exploreRule.bookList)
        assertEquals("凡人", result.source.searchRule.checkKeyWord)
        assertEquals("id.chapter-content@html", result.source.contentRule.content)
        assertEquals("##请记住本书首发域名.*##", result.source.contentRule.replaceRegex)

        assertEquals("凡人修仙传", result.sampleBookName)
        assertEquals("忘语", result.sampleBookAuthor)
        assertEquals(3, result.sampleChapterCount)
        assertTrue(result.sampleContentPreview.contains("二愣子"))

        // 验证进度推送包含运行中与最终态，每次均返回完整 5 阶段
        assertTrue(progressHistory.size >= 10)
        assertTrue(progressHistory.all { it.size == 5 })
        assertTrue(progressHistory.any { snap -> snap[0].status == AiStageStatus.RUNNING })
        assertEquals(result.stages, progressHistory.last())
    }

    @Test
    fun `阶段校验失败时自动携带报错信息重试并自愈`() = runBlocking {
        val sentPayloads = mutableListOf<String>()
        val progressDetails = mutableListOf<String>()

        val aiReplies = ArrayDeque(
            listOf(
                // Stage 1
                """{"bookSourceName":"重试书屋","bookSourceUrl":"https://retry.example.com","searchUrl":"/s?k={{key}}","suggestedKeyword":"剑来","fallbackBookUrl":"/b/9/","summary":"ok"}""",
                // Stage 2 attempt 0 (错误选择器)
                """{"summary":"初次尝试","patch":{"ruleSearch":{"bookList":"class.wrong-box","name":"a@text","bookUrl":"a@href"}}}""",
                // Stage 2 attempt 1 (根据报错修正)
                """{"summary":"修正为 .book-row","patch":{"ruleSearch":{"bookList":"class.book-row","name":"a@text","bookUrl":"a@href"}}}""",
                // Stage 3
                """{"summary":"ok","patch":{"ruleBookInfo":{"name":"h1@text","author":"class.author@text","tocUrl":"a.toc-btn@href"}}}""",
                // Stage 4 (独立目录页)
                """{"summary":"ok","patch":{"ruleToc":{"chapterList":"ul.chapters li","chapterName":"a@text","chapterUrl":"a@href"}}}""",
                // Stage 5 attempt 0 (提取字数太短触发重试)
                """{"summary":"初次尝试","patch":{"ruleContent":{"content":"class.nav-bar@text"}}}""",
                // Stage 5 attempt 1 (修正正文容器)
                """{"summary":"修正为 #article-body","patch":{"ruleContent":{"content":"id.article-body@html"}}}""",
            )
        )

        val client = OpenAiCompatClient { _, _, body, _ ->
            sentPayloads.add(body)
            aiJsonResponse(aiReplies.removeFirst())
        }

        val fetchedUrls = mutableListOf<String>()
        val fetcher = object : AiSitePageFetcher {
            override suspend fun fetchPage(
                url: String,
                source: BookSource,
                key: String?,
                page: Int?,
            ): AiFetchedPage {
                fetchedUrls.add(url)
                return AiFetchedPage(
                    finalUrl = if (url.startsWith("http")) url else "https://retry.example.com$url",
                    body = "<html><body><div class=\"book-row\"><a href=\"/b/9/\">剑来</a></div><div id=\"article-body\">正文内容</div></body></html>",
                )
            }
        }

        var searchVerifyCalls = 0
        var contentVerifyCalls = 0
        val verifier = object : AiBookSourceRuleVerifier {
            override suspend fun verifySearch(source: BookSource, keyword: String): List<SearchBook> {
                searchVerifyCalls++
                if (source.searchRule.bookList == "class.wrong-box") {
                    throw IllegalStateException("selector class.wrong-box matched 0 elements")
                }
                return listOf(SearchBook(bookUrl = "https://retry.example.com/b/9/", name = "剑来", author = "烽火戏诸侯"))
            }

            override suspend fun verifyBookInfo(source: BookSource, book: Book): Book {
                return book.copy(
                    name = "剑来",
                    author = "烽火戏诸侯",
                    tocUrl = "https://retry.example.com/b/9/toc/", // 独立目录页
                )
            }

            override suspend fun verifyToc(source: BookSource, book: Book): List<BookChapter> {
                return listOf(BookChapter(title = "第一章 惊蛰", url = "/b/9/1.html", bookUrl = book.bookUrl))
            }

            override suspend fun verifyContent(source: BookSource, book: Book, chapter: BookChapter): String {
                contentVerifyCalls++
                return if (source.contentRule.content == "class.nav-bar@text") {
                    "上一章 下一章" // 过短，应触发自校验重试
                } else {
                    "二月二，龙抬头。小镇青石板路上行人渐多，少年背着竹篓穿行在巷尾。"
                }
            }
        }

        val generator = AiBookSourceGenerator(client, fetcher, verifier, configLoader = { testConfig })
        val result = generator.generate(
            request = AiBookSourceGenerateRequest(siteUrl = "https://retry.example.com", maxRetriesPerStage = 1),
            onProgress = { snap ->
                snap.firstOrNull { it.status == AiStageStatus.RUNNING }?.detail?.let { progressDetails.add(it) }
            },
        ).getOrThrow()

        assertEquals(5, result.passedStageCount)
        assertTrue(result.hasVerifiedContent)
        assertEquals(2, searchVerifyCalls)
        assertEquals(2, contentVerifyCalls)
        assertEquals("class.book-row", result.source.searchRule.bookList)
        assertEquals("id.article-body@html", result.source.contentRule.content)

        // 重试提示词携带了精确报错原因
        assertTrue(sentPayloads[2].contains("selector class.wrong-box matched 0 elements"))
        assertTrue(sentPayloads[6].contains("正文提取字数过短"))
        assertTrue(progressDetails.any { "搜索校验失败" in it && "重试" in it })
        assertTrue(progressDetails.any { "正文校验失败" in it && "重试" in it })

        // 独立目录页被单独抓取
        assertTrue(fetchedUrls.contains("https://retry.example.com/b/9/toc/"))
    }

    @Test
    fun `搜索失败但首页提供 fallbackBookUrl 时阶段2标为 WARNING 且3到5阶段继续通过`() = runBlocking {
        val aiReplies = ArrayDeque(
            listOf(
                // Stage 1 返回相对路径 fallbackBookUrl
                """{"bookSourceName":"古风书阁","bookSourceUrl":"https://fallback.example.com","searchUrl":"/search?q={{key}}","suggestedKeyword":"雪中","fallbackBookUrl":"/book/fallback-88/","summary":"有搜索框但可能需要验证码"}""",
                // Stage 2 attempt 0 & attempt 1 均失败
                """{"summary":"try1","patch":{"ruleSearch":{"bookList":"class.s1","name":"a@text","bookUrl":"a@href"}}}""",
                """{"summary":"try2","patch":{"ruleSearch":{"bookList":"class.s2","name":"a@text","bookUrl":"a@href"}}}""",
                // Stage 3
                """{"summary":"ok","patch":{"ruleBookInfo":{"name":"h1@text","author":"span.author@text"}}}""",
                // Stage 4
                """{"summary":"ok","patch":{"ruleToc":{"chapterList":"dl dd","chapterName":"a@text","chapterUrl":"a@href"}}}""",
                // Stage 5
                """{"summary":"ok","patch":{"ruleContent":{"content":"id.content@html"}}}""",
            )
        )

        val client = OpenAiCompatClient { _, _, _, _ -> aiJsonResponse(aiReplies.removeFirst()) }
        val fetcher = object : AiSitePageFetcher {
            override suspend fun fetchPage(
                url: String,
                source: BookSource,
                key: String?,
                page: Int?,
            ): AiFetchedPage {
                val resolved = if (url.startsWith("http")) url else "https://fallback.example.com$url"
                return AiFetchedPage(finalUrl = resolved, body = "<html><body><h1>雪中悍刀行</h1></body></html>")
            }
        }
        val verifier = object : AiBookSourceRuleVerifier {
            override suspend fun verifySearch(source: BookSource, keyword: String): List<SearchBook> = emptyList()

            override suspend fun verifyBookInfo(source: BookSource, book: Book): Book {
                assertEquals("https://fallback.example.com/book/fallback-88/", book.bookUrl)
                return book.copy(name = "雪中悍刀行", author = "烽火戏诸侯", tocUrl = book.bookUrl)
            }

            override suspend fun verifyToc(source: BookSource, book: Book): List<BookChapter> = listOf(
                BookChapter(title = "第一章 小二上酒", url = "/book/fallback-88/1.html", bookUrl = book.bookUrl),
            )

            override suspend fun verifyContent(source: BookSource, book: Book, chapter: BookChapter): String =
                "大雪漫天，北凉王府门前红梅初绽，世子徐凤年策马缓缓归来，衣襟落满霜雪。"
        }

        val generator = AiBookSourceGenerator(client, fetcher, verifier, configLoader = { testConfig })
        val result = generator.generate(
            AiBookSourceGenerateRequest(siteUrl = "https://fallback.example.com", maxRetriesPerStage = 1),
        ).getOrThrow()

        val byStage = result.stages.associateBy { it.stage }
        assertEquals(AiStageStatus.PASSED, byStage[AiGenerateStage.HOME_ANALYSIS]?.status)
        assertEquals(AiStageStatus.WARNING, byStage[AiGenerateStage.SEARCH_RULE]?.status)
        assertEquals(AiStageStatus.PASSED, byStage[AiGenerateStage.BOOK_INFO_RULE]?.status)
        assertEquals(AiStageStatus.PASSED, byStage[AiGenerateStage.TOC_RULE]?.status)
        assertEquals(AiStageStatus.PASSED, byStage[AiGenerateStage.CONTENT_RULE]?.status)

        assertEquals(4, result.passedStageCount)
        assertTrue(result.hasVerifiedContent)
        assertTrue(result.hasWarnings)
        assertTrue(result.warnings.any { "回退" in it || "降级" in it })
        assertEquals("雪中悍刀行", result.sampleBookName)
    }

    @Test
    fun `无搜索结果且无 fallbackBookUrl 时跳过3到5阶段并返回部分结果`() = runBlocking {
        val aiReplies = ArrayDeque(
            listOf(
                """{"bookSourceName":"无搜索站","bookSourceUrl":"https://nosearch.example.com","searchUrl":"","fallbackBookUrl":"","summary":"仅静态首页"}""",
            )
        )
        val client = OpenAiCompatClient { _, _, _, _ -> aiJsonResponse(aiReplies.removeFirst()) }
        val fetcher = object : AiSitePageFetcher {
            override suspend fun fetchPage(url: String, source: BookSource, key: String?, page: Int?) =
                AiFetchedPage(finalUrl = url, body = "<html><title>无搜索站</title></html>")
        }
        val verifier = object : AiBookSourceRuleVerifier {
            override suspend fun verifySearch(source: BookSource, keyword: String) = error("should not run")
            override suspend fun verifyBookInfo(source: BookSource, book: Book) = error("should not run")
            override suspend fun verifyToc(source: BookSource, book: Book) = error("should not run")
            override suspend fun verifyContent(source: BookSource, book: Book, chapter: BookChapter) = error("should not run")
        }

        val generator = AiBookSourceGenerator(client, fetcher, verifier, configLoader = { testConfig })
        val result = generator.generate(AiBookSourceGenerateRequest("https://nosearch.example.com")).getOrThrow()

        val byStage = result.stages.associateBy { it.stage }
        assertEquals(AiStageStatus.PASSED, byStage[AiGenerateStage.HOME_ANALYSIS]?.status)
        assertEquals(AiStageStatus.FAILED, byStage[AiGenerateStage.SEARCH_RULE]?.status)
        assertEquals(AiStageStatus.SKIPPED, byStage[AiGenerateStage.BOOK_INFO_RULE]?.status)
        assertEquals(AiStageStatus.SKIPPED, byStage[AiGenerateStage.TOC_RULE]?.status)
        assertEquals(AiStageStatus.SKIPPED, byStage[AiGenerateStage.CONTENT_RULE]?.status)
        assertEquals(1, result.passedStageCount)
        assertFalse(result.hasVerifiedContent)
        assertTrue(result.warnings.isNotEmpty())
    }

    @Test
    fun `CancellationException 在抓取、AI 调用与规则校验阶段均原样上抛`() = runBlocking {
        val dummyVerifier = object : AiBookSourceRuleVerifier {
            override suspend fun verifySearch(source: BookSource, keyword: String): List<SearchBook> =
                throw CancellationException("verify cancelled")
            override suspend fun verifyBookInfo(source: BookSource, book: Book): Book = book
            override suspend fun verifyToc(source: BookSource, book: Book): List<BookChapter> = emptyList()
            override suspend fun verifyContent(source: BookSource, book: Book, chapter: BookChapter): String = ""
        }

        // 1. 抓取阶段取消
        val fetchCancelGen = AiBookSourceGenerator(
            client = OpenAiCompatClient { _, _, _, _ -> error("unreachable") },
            pageFetcher = object : AiSitePageFetcher {
                override suspend fun fetchPage(url: String, source: BookSource, key: String?, page: Int?): AiFetchedPage {
                    throw CancellationException("fetch cancelled")
                }
            },
            ruleVerifier = dummyVerifier,
            configLoader = { testConfig },
        )
        var caughtFetchCancel = false
        try {
            fetchCancelGen.generate(AiBookSourceGenerateRequest("https://cancel.example.com"))
        } catch (_: CancellationException) {
            caughtFetchCancel = true
        }
        assertTrue(caughtFetchCancel)

        // 2. AI 调用阶段取消
        val aiCancelGen = AiBookSourceGenerator(
            client = OpenAiCompatClient { _, _, _, _ -> throw CancellationException("ai cancelled") },
            pageFetcher = object : AiSitePageFetcher {
                override suspend fun fetchPage(url: String, source: BookSource, key: String?, page: Int?) =
                    AiFetchedPage(finalUrl = url, body = "<html><body>ok</body></html>")
            },
            ruleVerifier = dummyVerifier,
            configLoader = { testConfig },
        )
        var caughtAiCancel = false
        try {
            aiCancelGen.generate(AiBookSourceGenerateRequest("https://cancel.example.com"))
        } catch (_: CancellationException) {
            caughtAiCancel = true
        }
        assertTrue(caughtAiCancel)

        // 3. 规则校验阶段取消
        val replies = ArrayDeque(
            listOf(
                """{"bookSourceName":"取消测试","bookSourceUrl":"https://cancel.example.com","searchUrl":"/s?k={{key}}","suggestedKeyword":"测试"}""",
                """{"summary":"ok","patch":{"ruleSearch":{"bookList":"div.item","name":"a@text","bookUrl":"a@href"}}}""",
            )
        )
        val verifyCancelGen = AiBookSourceGenerator(
            client = OpenAiCompatClient { _, _, _, _ -> aiJsonResponse(replies.removeFirst()) },
            pageFetcher = object : AiSitePageFetcher {
                override suspend fun fetchPage(url: String, source: BookSource, key: String?, page: Int?) =
                    AiFetchedPage(finalUrl = url, body = "<html><body><div class=\"item\"><a href=\"/1\">a</a></div></body></html>")
            },
            ruleVerifier = dummyVerifier,
            configLoader = { testConfig },
        )
        var caughtVerifyCancel = false
        try {
            verifyCancelGen.generate(AiBookSourceGenerateRequest("https://cancel.example.com"))
        } catch (_: CancellationException) {
            caughtVerifyCancel = true
        }
        assertTrue(caughtVerifyCancel)
    }

    @Test
    fun `非法 URL 与未配置 API Key 均提前拦截且所有错误消息严格脱敏`() = runBlocking {
        var fetchCalled = false
        var aiCalled = false
        val safeFetcher = object : AiSitePageFetcher {
            override suspend fun fetchPage(url: String, source: BookSource, key: String?, page: Int?): AiFetchedPage {
                fetchCalled = true
                return AiFetchedPage(finalUrl = url, body = "<html></html>")
            }
        }
        val safeClient = OpenAiCompatClient { _, _, _, _ ->
            aiCalled = true
            AiHttpResponse(200, "{}")
        }
        val noopVerifier = object : AiBookSourceRuleVerifier {
            override suspend fun verifySearch(source: BookSource, keyword: String) = emptyList<SearchBook>()
            override suspend fun verifyBookInfo(source: BookSource, book: Book) = book
            override suspend fun verifyToc(source: BookSource, book: Book) = emptyList<BookChapter>()
            override suspend fun verifyContent(source: BookSource, book: Book, chapter: BookChapter) = ""
        }

        val generator = AiBookSourceGenerator(safeClient, safeFetcher, noopVerifier)

        // 未配置 API Key
        val noKeyRes = generator.generate(
            request = AiBookSourceGenerateRequest("https://novel.example.com"),
            config = AiApiConfig(apiKey = "   "),
        )
        assertTrue(noKeyRes.isFailure)
        assertTrue(noKeyRes.exceptionOrNull()!!.message!!.contains("API Key"))
        assertFalse(fetchCalled)
        assertFalse(aiCalled)

        // 各类非法网站 URL
        val invalidUrls = listOf(
            "",
            "   ",
            "ftp://novel.example.com",
            "javascript:alert(1)",
            "file:///etc/passwd",
            "not-a-domain",
            "https://bad host.example.com",
        )
        for (bad in invalidUrls) {
            val res = generator.generate(
                request = AiBookSourceGenerateRequest(bad),
                config = testConfig,
            )
            assertTrue("Expected failure for invalid URL: '$bad'", res.isFailure)
        }
        assertFalse(fetchCalled)
        assertFalse(aiCalled)

        // 合法 URL 规范化
        assertEquals("https://novel.example.com", AiBookSourceGenerator.normalizeSiteUrl("novel.example.com"))
        assertEquals("http://localhost:8080/home", AiBookSourceGenerator.normalizeSiteUrl("http://localhost:8080/home#top"))

        // 首页抓取异常包含敏感密钥 -> Result.failure 必须脱敏
        val leakFetchGen = AiBookSourceGenerator(
            client = safeClient,
            pageFetcher = object : AiSitePageFetcher {
                override suspend fun fetchPage(url: String, source: BookSource, key: String?, page: Int?): AiFetchedPage {
                    throw RuntimeException("Proxy rejected key $testSecretKey Bearer tok_abc999 sk-leakedsecret123456")
                }
            },
            ruleVerifier = noopVerifier,
        )
        val leakRes = leakFetchGen.generate(
            request = AiBookSourceGenerateRequest("https://leak.example.com"),
            config = testConfig,
        )
        assertTrue(leakRes.isFailure)
        val errMsg = leakRes.exceptionOrNull()!!.message!!
        assertFalse("Must redact exact API key: $errMsg", errMsg.contains(testSecretKey))
        assertFalse("Must redact Bearer token: $errMsg", errMsg.contains("tok_abc999"))
        assertFalse("Must redact sk- key: $errMsg", errMsg.contains("sk-leakedsecret123456"))

        // 阶段 2 校验异常包含敏感密钥 -> stage.detail 与 warnings 必须脱敏
        val replies = ArrayDeque(
            listOf(
                """{"bookSourceName":"脱敏测试","bookSourceUrl":"https://redact.example.com","searchUrl":"/s?k={{key}}","suggestedKeyword":"测试","fallbackBookUrl":""}""",
                """{"summary":"ok","patch":{"ruleSearch":{"bookList":"div.i","name":"a@text","bookUrl":"a@href"}}}""",
            )
        )
        val leakStage2Gen = AiBookSourceGenerator(
            client = OpenAiCompatClient { _, _, _, _ -> aiJsonResponse(replies.removeFirst()) },
            pageFetcher = object : AiSitePageFetcher {
                override suspend fun fetchPage(url: String, source: BookSource, key: String?, page: Int?) =
                    AiFetchedPage(finalUrl = url, body = "<html><body><div class=\"i\"></div></body></html>")
            },
            ruleVerifier = object : AiBookSourceRuleVerifier {
                override suspend fun verifySearch(source: BookSource, keyword: String): List<SearchBook> {
                    throw RuntimeException("Verify failed with secret $testSecretKey")
                }
                override suspend fun verifyBookInfo(source: BookSource, book: Book) = book
                override suspend fun verifyToc(source: BookSource, book: Book) = emptyList<BookChapter>()
                override suspend fun verifyContent(source: BookSource, book: Book, chapter: BookChapter) = ""
            },
        )
        val stage2LeakResult = leakStage2Gen.generate(
            request = AiBookSourceGenerateRequest("https://redact.example.com", maxRetriesPerStage = 0),
            config = testConfig,
        ).getOrThrow()
        val searchStage = stage2LeakResult.stages.first { it.stage == AiGenerateStage.SEARCH_RULE }
        assertEquals(AiStageStatus.FAILED, searchStage.status)
        assertFalse(searchStage.detail.contains(testSecretKey))
        assertTrue(stage2LeakResult.warnings.none { it.contains(testSecretKey) })
    }

    @Test
    fun `漫画图源在正文提取到 img 标签时通过阶段5校验且首页瘦身保留中段表单`() = runBlocking {
        // 校验 AiHtmlSlimmer.slimHomepageHtml 在超长首页下保活中段 <form>
        val fillerA = "<div class='card'><a href='/a'>推荐书籍填充文案</a></div>".repeat(120)
        val fillerB = "<div class='card'><a href='/b'>榜单书籍填充文案</a></div>".repeat(120)
        val hugeHome = """
            <html><head><title>超长漫画站</title></head><body>
            $fillerA
            <form id="middle-search" action="/comic/search" method="get"><input name="wd" /></form>
            $fillerB
            </body></html>
        """.trimIndent()
        val slimHome = AiHtmlSlimmer.slimHomepageHtml(hugeHome, maxChars = 1_500)
        assertTrue(slimHome.contains("id=\"middle-search\""))
        assertTrue(slimHome.contains("action=\"/comic/search\""))
        assertTrue(slimHome.contains("超长漫画站"))

        // 校验图片/漫画书源 (bookSourceType = 2) 阶段 5 识别 <img> 标签通过
        val aiReplies = ArrayDeque(
            listOf(
                """{"bookSourceName":"次元漫画","bookSourceUrl":"https://manga.example.com","bookSourceType":2,"searchUrl":"","fallbackBookUrl":"/comic/7/","summary":"漫画站"}""",
                """{"summary":"ok","patch":{"ruleBookInfo":{"name":"h1@text","author":"span.author@text"}}}""",
                """{"summary":"ok","patch":{"ruleToc":{"chapterList":"ul.ep li","chapterName":"a@text","chapterUrl":"a@href"}}}""",
                """{"summary":"ok","patch":{"ruleContent":{"content":"div.pages img@html","imageStyle":"FULL"}}}""",
            )
        )
        val client = OpenAiCompatClient { _, _, _, _ -> aiJsonResponse(aiReplies.removeFirst()) }
        val fetcher = object : AiSitePageFetcher {
            override suspend fun fetchPage(url: String, source: BookSource, key: String?, page: Int?) =
                AiFetchedPage(finalUrl = url, body = "<html><body><h1>海贼</h1></body></html>")
        }
        val verifier = object : AiBookSourceRuleVerifier {
            override suspend fun verifySearch(source: BookSource, keyword: String) = emptyList<SearchBook>()
            override suspend fun verifyBookInfo(source: BookSource, book: Book) =
                book.copy(name = "海贼", author = "尾田", tocUrl = book.bookUrl)
            override suspend fun verifyToc(source: BookSource, book: Book) = listOf(
                BookChapter(title = "第1话", url = "/comic/7/ep1.html", bookUrl = book.bookUrl),
            )
            override suspend fun verifyContent(source: BookSource, book: Book, chapter: BookChapter) =
                """<img src="https://img.manga.example.com/1.jpg"><img src="https://img.manga.example.com/2.jpg">"""
        }

        val generator = AiBookSourceGenerator(client, fetcher, verifier, configLoader = { testConfig })
        val result = generator.generate(AiBookSourceGenerateRequest("https://manga.example.com")).getOrThrow()

        assertEquals(BookSourceType.image, result.source.bookSourceType)
        assertTrue(result.hasVerifiedContent)
        val contentStage = result.stages.first { it.stage == AiGenerateStage.CONTENT_RULE }
        assertEquals(AiStageStatus.PASSED, contentStage.status)
        assertTrue(contentStage.detail.contains("2 张图片"))
    }

    @Test
    fun `目录仅含卷名占位项时阶段4拒绝通过并跳过正文阶段`() = runBlocking {
        val aiReplies = ArrayDeque(
            listOf(
                """{"bookSourceName":"卷名测试站","bookSourceUrl":"https://vol.example.com","searchUrl":"","fallbackBookUrl":"/book/1/","summary":"ok"}""",
                """{"summary":"ok","patch":{"ruleBookInfo":{"name":"h1@text","author":"span@text"}}}""",
                """{"summary":"try1","patch":{"ruleToc":{"chapterList":"h2.vol","chapterName":"@text","chapterUrl":"@text"}}}""",
                """{"summary":"try2","patch":{"ruleToc":{"chapterList":"h2.vol","chapterName":"@text","chapterUrl":"@text"}}}""",
            )
        )
        val client = OpenAiCompatClient { _, _, _, _ -> aiJsonResponse(aiReplies.removeFirst()) }
        val fetcher = object : AiSitePageFetcher {
            override suspend fun fetchPage(url: String, source: BookSource, key: String?, page: Int?) =
                AiFetchedPage(finalUrl = url, body = "<html><body><h1>卷名测试</h1><h2>第一卷</h2></body></html>")
        }
        var contentCalled = false
        val verifier = object : AiBookSourceRuleVerifier {
            override suspend fun verifySearch(source: BookSource, keyword: String) = emptyList<SearchBook>()
            override suspend fun verifyBookInfo(source: BookSource, book: Book) =
                book.copy(name = "卷名测试", author = "作者", tocUrl = book.bookUrl)
            override suspend fun verifyToc(source: BookSource, book: Book) = listOf(
                BookChapter(title = "第一卷 序幕", url = "第一卷 序幕0", isVolume = true, bookUrl = book.bookUrl, index = 0),
                BookChapter(title = "第二卷 尾声", url = "第二卷 尾声1", isVolume = true, bookUrl = book.bookUrl, index = 1),
            )
            override suspend fun verifyContent(source: BookSource, book: Book, chapter: BookChapter): String {
                contentCalled = true
                return "should not be invoked"
            }
        }

        val generator = AiBookSourceGenerator(client, fetcher, verifier, configLoader = { testConfig })
        val result = generator.generate(
            AiBookSourceGenerateRequest("https://vol.example.com", maxRetriesPerStage = 1),
        ).getOrThrow()

        val byStage = result.stages.associateBy { it.stage }
        assertEquals(AiStageStatus.FAILED, byStage[AiGenerateStage.TOC_RULE]?.status)
        assertTrue(byStage[AiGenerateStage.TOC_RULE]!!.detail.contains("卷名"))
        assertEquals(AiStageStatus.SKIPPED, byStage[AiGenerateStage.CONTENT_RULE]?.status)
        assertFalse(contentCalled)
        assertFalse(result.hasVerifiedContent)
    }

    @Test
    fun `阶段4传递绝对解析后的下一章URL且阶段3尾斜杠重定向与阶段5重试隔离均正确`() = runBlocking {
        val aiReplies = ArrayDeque(
            listOf(
                // Stage 1: 无尾斜杠的 fallbackBookUrl
                """{"bookSourceName":"边界测试站","bookSourceUrl":"https://edge.example.com","searchUrl":"","fallbackBookUrl":"/book/123","summary":"ok"}""",
                // Stage 3
                """{"summary":"ok","patch":{"ruleBookInfo":{"name":"h1@text","tocUrl":"a.toc@href"}}}""",
                // Stage 4
                """{"summary":"ok","patch":{"ruleToc":{"chapterList":"ul li","chapterName":"a@text","chapterUrl":"a@href"}}}""",
                // Stage 5 attempt 0 (失败重试)
                """{"summary":"try1","patch":{"ruleContent":{"content":"class.bad@text"}}}""",
                // Stage 5 attempt 1 (成功)
                """{"summary":"try2","patch":{"ruleContent":{"content":"id.real@html"}}}""",
            )
        )
        val client = OpenAiCompatClient { _, _, _, _ -> aiJsonResponse(aiReplies.removeFirst()) }
        val fetcher = object : AiSitePageFetcher {
            override suspend fun fetchPage(url: String, source: BookSource, key: String?, page: Int?): AiFetchedPage {
                // /book/123 重定向到带尾斜杠 /book/123/
                val finalUrl = if (url == "https://edge.example.com/book/123") {
                    "https://edge.example.com/book/123/"
                } else {
                    url
                }
                return AiFetchedPage(finalUrl = finalUrl, body = "<html><body><h1>边界测试</h1></body></html>")
            }
        }

        var observedProbeInfoHtml: String? = "UNSET"
        val observedNextChapterUrls = mutableListOf<String?>()
        val observedChapterTitles = mutableListOf<String>()
        val observedBookVariables = mutableListOf<String?>()
        var contentAttempt = 0

        val verifier = object : AiBookSourceRuleVerifier {
            override suspend fun verifySearch(source: BookSource, keyword: String) = emptyList<SearchBook>()

            override suspend fun verifyBookInfo(source: BookSource, book: Book): Book {
                observedProbeInfoHtml = book.infoHtml
                return book.copy(
                    name = "边界测试",
                    author = "测试作者",
                    tocUrl = "https://edge.example.com/book/123/toc/",
                )
            }

            override suspend fun verifyToc(source: BookSource, book: Book): List<BookChapter> = listOf(
                BookChapter(title = "第一卷", url = "第一卷0", isVolume = true, bookUrl = book.bookUrl, index = 0),
                BookChapter(title = "", url = "intro.html", isVolume = false, bookUrl = book.bookUrl, index = 1),
                BookChapter(title = "第一章 开端", url = "ch1.html", isVolume = false, bookUrl = book.bookUrl, index = 2),
                BookChapter(title = "第二章 进阶", url = "ch2.html", isVolume = false, bookUrl = book.bookUrl, index = 3),
            )

            override suspend fun verifyContent(source: BookSource, book: Book, chapter: BookChapter): String =
                error("4-arg verifyContent should be invoked")

            override suspend fun verifyContent(
                source: BookSource,
                book: Book,
                chapter: BookChapter,
                nextChapterUrl: String?,
            ): String {
                contentAttempt++
                observedNextChapterUrls.add(nextChapterUrl)
                observedChapterTitles.add(chapter.title)
                observedBookVariables.add(book.variable)
                assertEquals(source.bookSourceUrl, book.origin)
                assertEquals(source.bookSourceName, book.originName)
                if (contentAttempt == 1) {
                    // 模拟 BookContent.analyzeContent 原地修改 chapter.title 与 book.variable
                    chapter.title = "MUTATED_TITLE"
                    book.variable = """{"polluted":"yes"}"""
                    return "短"
                }
                return "暮色四合，山谷间微风拂过松林，远处青石小道上缓缓走来一名身背长剑的年轻旅人。"
            }
        }

        val generator = AiBookSourceGenerator(client, fetcher, verifier, configLoader = { testConfig })
        val result = generator.generate(
            AiBookSourceGenerateRequest("https://edge.example.com", maxRetriesPerStage = 1),
        ).getOrThrow()

        // 1. 尾斜杠重定向时不把 detailPage.body 塞进 probeBook.infoHtml，保留真实重定向解析基址
        assertEquals(null, observedProbeInfoHtml)
        // 2. Stage 4 跳过无标题项选中「第一章 开端」，并将相对路径 ch2.html 基于 tocUrl 解析为绝对 URL
        assertEquals(
            listOf(
                "https://edge.example.com/book/123/toc/ch2.html",
                "https://edge.example.com/book/123/toc/ch2.html",
            ),
            observedNextChapterUrls,
        )
        // 3. Stage 5 重试时 chapter/book 均为干净副本，不受上一次原地修改污染
        assertEquals(listOf("第一章 开端", "第一章 开端"), observedChapterTitles)
        assertEquals(listOf(null, null), observedBookVariables)
        assertTrue(result.hasVerifiedContent)
    }
}
