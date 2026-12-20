package io.legado.app.help.ai

import io.legado.app.constant.BookSourceType
import io.legado.app.data.entities.BookSource

enum class AiDiffChangeType {
    ADDED,
    MODIFIED,
    REMOVED,
}

/**
 * 书源字段级前后对比条目，供 UI 逐项展示修改预览。
 */
data class AiBookSourceFieldDiff(
    val fieldPath: String,
    val fieldLabel: String,
    val beforeValue: String?,
    val afterValue: String?,
    val changeType: AiDiffChangeType = computeChangeType(beforeValue, afterValue),
) {
    companion object {
        fun computeChangeType(beforeValue: String?, afterValue: String?): AiDiffChangeType {
            val beforeEmpty = beforeValue.isNullOrEmpty()
            val afterEmpty = afterValue.isNullOrEmpty()
            return when {
                beforeEmpty && !afterEmpty -> AiDiffChangeType.ADDED
                !beforeEmpty && afterEmpty -> AiDiffChangeType.REMOVED
                else -> AiDiffChangeType.MODIFIED
            }
        }
    }
}

/**
 * 计算两个 [BookSource] 之间的字段级差异列表（按基本 / 搜索 / 发现 / 详情 / 目录 / 正文 / 段评顺序）。
 */
object AiBookSourceDiff {

    fun diff(original: BookSource, patched: BookSource): List<AiBookSourceFieldDiff> {
        val diffs = mutableListOf<AiBookSourceFieldDiff>()

        fun addStringDiff(path: String, label: String, before: String?, after: String?) {
            val b = before?.takeIf { it.isNotEmpty() }
            val a = after?.takeIf { it.isNotEmpty() }
            if (b != a) {
                diffs.add(
                    AiBookSourceFieldDiff(
                        fieldPath = path,
                        fieldLabel = label,
                        beforeValue = b,
                        afterValue = a,
                    )
                )
            }
        }

        fun addBoolDiff(path: String, label: String, before: Boolean?, after: Boolean?) {
            if (before != after) {
                diffs.add(
                    AiBookSourceFieldDiff(
                        fieldPath = path,
                        fieldLabel = label,
                        beforeValue = before?.let { if (it) "开启" else "关闭" },
                        afterValue = after?.let { if (it) "开启" else "关闭" },
                    )
                )
            }
        }

        // 1. 基本信息
        addStringDiff("bookSourceName", "书源名称", original.bookSourceName, patched.bookSourceName)
        addStringDiff("bookSourceUrl", "书源地址", original.bookSourceUrl, patched.bookSourceUrl)
        addStringDiff("bookSourceGroup", "书源分组", original.bookSourceGroup, patched.bookSourceGroup)
        if (original.bookSourceType != patched.bookSourceType) {
            diffs.add(
                AiBookSourceFieldDiff(
                    fieldPath = "bookSourceType",
                    fieldLabel = "书源类型",
                    beforeValue = formatSourceType(original.bookSourceType),
                    afterValue = formatSourceType(patched.bookSourceType),
                )
            )
        }
        addStringDiff("bookUrlPattern", "详情页 URL 正则", original.bookUrlPattern, patched.bookUrlPattern)
        addStringDiff("header", "请求头 (header)", original.header, patched.header)
        addStringDiff("concurrentRate", "并发率", original.concurrentRate, patched.concurrentRate)
        addStringDiff("jsLib", "JS 扩展库 (jsLib)", original.jsLib, patched.jsLib)
        addBoolDiff("enabledCookieJar", "自动保存 Cookie", original.enabledCookieJar, patched.enabledCookieJar)
        addBoolDiff("enabledExplore", "启用发现", original.enabledExplore, patched.enabledExplore)
        addBoolDiff("enabledReview", "启用段评", original.enabledReview, patched.enabledReview)
        addStringDiff("loginUrl", "登录地址", original.loginUrl, patched.loginUrl)
        addStringDiff("loginUi", "登录 UI", original.loginUi, patched.loginUi)
        addStringDiff("loginCheckJs", "登录检测 JS", original.loginCheckJs, patched.loginCheckJs)
        addStringDiff("coverDecodeJs", "封面解密 JS", original.coverDecodeJs, patched.coverDecodeJs)
        addStringDiff("bookSourceIcon", "书源图标", original.bookSourceIcon, patched.bookSourceIcon)
        addStringDiff("bookSourceComment", "书源注释", original.bookSourceComment, patched.bookSourceComment)
        addStringDiff("variableComment", "变量说明", original.variableComment, patched.variableComment)

        // 2. 搜索规则
        addStringDiff("searchUrl", "搜索地址 (searchUrl)", original.searchUrl, patched.searchUrl)
        val os = original.searchRule
        val ps = patched.searchRule
        addStringDiff("ruleSearch.checkKeyWord", "搜索 · 校验关键字", os.checkKeyWord, ps.checkKeyWord)
        addStringDiff("ruleSearch.searchTags", "搜索 · 搜索标签规则", os.searchTags, ps.searchTags)
        addStringDiff("ruleSearch.bookList", "搜索 · 书籍列表", os.bookList, ps.bookList)
        addStringDiff("ruleSearch.name", "搜索 · 书名", os.name, ps.name)
        addStringDiff("ruleSearch.author", "搜索 · 作者", os.author, ps.author)
        addStringDiff("ruleSearch.kind", "搜索 · 分类", os.kind, ps.kind)
        addStringDiff("ruleSearch.wordCount", "搜索 · 字数", os.wordCount, ps.wordCount)
        addStringDiff("ruleSearch.lastChapter", "搜索 · 最新章节", os.lastChapter, ps.lastChapter)
        addStringDiff("ruleSearch.updateTime", "搜索 · 更新时间", os.updateTime, ps.updateTime)
        addStringDiff("ruleSearch.intro", "搜索 · 简介", os.intro, ps.intro)
        addStringDiff("ruleSearch.coverUrl", "搜索 · 封面链接", os.coverUrl, ps.coverUrl)
        addStringDiff("ruleSearch.bookUrl", "搜索 · 详情页链接", os.bookUrl, ps.bookUrl)
        addStringDiff("ruleSearch.hasMoreRule", "搜索 · 是否有下一页", os.hasMoreRule, ps.hasMoreRule)
        addStringDiff("ruleSearch.nextPageUrl", "搜索 · 下一页链接", os.nextPageUrl, ps.nextPageUrl)

        // 3. 发现规则
        addStringDiff("exploreUrl", "发现地址 (exploreUrl)", original.exploreUrl, patched.exploreUrl)
        addStringDiff("exploreScreen", "发现筛选规则", original.exploreScreen, patched.exploreScreen)
        if (original.exploreStyle != patched.exploreStyle) {
            diffs.add(
                AiBookSourceFieldDiff(
                    fieldPath = "exploreStyle",
                    fieldLabel = "发现样式",
                    beforeValue = original.exploreStyle.toString(),
                    afterValue = patched.exploreStyle.toString(),
                )
            )
        }
        val oe = original.exploreRule
        val pe = patched.exploreRule
        addStringDiff("ruleExplore.bookList", "发现 · 书籍列表", oe.bookList, pe.bookList)
        addStringDiff("ruleExplore.name", "发现 · 书名", oe.name, pe.name)
        addStringDiff("ruleExplore.author", "发现 · 作者", oe.author, pe.author)
        addStringDiff("ruleExplore.kind", "发现 · 分类", oe.kind, pe.kind)
        addStringDiff("ruleExplore.wordCount", "发现 · 字数", oe.wordCount, pe.wordCount)
        addStringDiff("ruleExplore.lastChapter", "发现 · 最新章节", oe.lastChapter, pe.lastChapter)
        addStringDiff("ruleExplore.updateTime", "发现 · 更新时间", oe.updateTime, pe.updateTime)
        addStringDiff("ruleExplore.intro", "发现 · 简介", oe.intro, pe.intro)
        addStringDiff("ruleExplore.coverUrl", "发现 · 封面链接", oe.coverUrl, pe.coverUrl)
        addStringDiff("ruleExplore.bookUrl", "发现 · 详情页链接", oe.bookUrl, pe.bookUrl)
        addStringDiff("ruleExplore.hasMoreRule", "发现 · 是否有下一页", oe.hasMoreRule, pe.hasMoreRule)
        addStringDiff("ruleExplore.nextPageUrl", "发现 · 下一页链接", oe.nextPageUrl, pe.nextPageUrl)

        // 4. 详情页规则
        val oi = original.bookInfoRule
        val pi = patched.bookInfoRule
        addStringDiff("ruleBookInfo.init", "详情 · 预处理规则 (init)", oi.init, pi.init)
        addStringDiff("ruleBookInfo.name", "详情 · 书名", oi.name, pi.name)
        addStringDiff("ruleBookInfo.author", "详情 · 作者", oi.author, pi.author)
        addStringDiff("ruleBookInfo.kind", "详情 · 分类", oi.kind, pi.kind)
        addStringDiff("ruleBookInfo.wordCount", "详情 · 字数", oi.wordCount, pi.wordCount)
        addStringDiff("ruleBookInfo.lastChapter", "详情 · 最新章节", oi.lastChapter, pi.lastChapter)
        addStringDiff("ruleBookInfo.updateTime", "详情 · 更新时间", oi.updateTime, pi.updateTime)
        addStringDiff("ruleBookInfo.intro", "详情 · 简介", oi.intro, pi.intro)
        addStringDiff("ruleBookInfo.coverUrl", "详情 · 封面链接", oi.coverUrl, pi.coverUrl)
        addStringDiff("ruleBookInfo.tocUrl", "详情 · 目录页链接", oi.tocUrl, pi.tocUrl)
        addStringDiff("ruleBookInfo.canReName", "详情 · 允许修改书名", oi.canReName, pi.canReName)
        addStringDiff("ruleBookInfo.downloadUrls", "详情 · 下载链接", oi.downloadUrls, pi.downloadUrls)

        // 5. 目录页规则
        val ot = original.tocRule
        val pt = patched.tocRule
        addStringDiff("ruleToc.preUpdateJs", "目录 · 更新前 JS", ot.preUpdateJs, pt.preUpdateJs)
        addStringDiff("ruleToc.chapterList", "目录 · 章节列表", ot.chapterList, pt.chapterList)
        addStringDiff("ruleToc.chapterName", "目录 · 章节名称", ot.chapterName, pt.chapterName)
        addStringDiff("ruleToc.chapterUrl", "目录 · 章节链接", ot.chapterUrl, pt.chapterUrl)
        addStringDiff("ruleToc.isVolume", "目录 · 卷名标识", ot.isVolume, pt.isVolume)
        addStringDiff("ruleToc.updateTime", "目录 · 更新时间/信息", ot.updateTime, pt.updateTime)
        addStringDiff("ruleToc.isVip", "目录 · VIP 标识", ot.isVip, pt.isVip)
        addStringDiff("ruleToc.isPay", "目录 · 购买标识", ot.isPay, pt.isPay)
        addStringDiff("ruleToc.nextTocUrl", "目录 · 下一页链接", ot.nextTocUrl, pt.nextTocUrl)

        // 6. 正文页规则
        val oc = original.contentRule
        val pc = patched.contentRule
        addStringDiff("ruleContent.content", "正文 · 正文内容", oc.content, pc.content)
        addStringDiff("ruleContent.title", "正文 · 标题规则", oc.title, pc.title)
        addStringDiff("ruleContent.nextContentUrl", "正文 · 下一页链接", oc.nextContentUrl, pc.nextContentUrl)
        addStringDiff("ruleContent.webJs", "正文 · 注入 JS (webJs)", oc.webJs, pc.webJs)
        addStringDiff("ruleContent.sourceRegex", "正文 · 资源嗅探正则", oc.sourceRegex, pc.sourceRegex)
        addStringDiff("ruleContent.replaceRegex", "正文 · 净化替换正则", oc.replaceRegex, pc.replaceRegex)
        addStringDiff("ruleContent.imageStyle", "正文 · 图片样式", oc.imageStyle, pc.imageStyle)
        addStringDiff("ruleContent.imageDecode", "正文 · 图片解密 JS", oc.imageDecode, pc.imageDecode)
        addStringDiff("ruleContent.payAction", "正文 · 购买操作", oc.payAction, pc.payAction)
        addStringDiff("ruleContent.subContent", "正文 · 附加内容/歌词", oc.subContent, pc.subContent)
        addStringDiff("ruleContent.musicCover", "正文 · 音乐封面", oc.musicCover, pc.musicCover)
        addStringDiff(
            "ruleContent.shouldOverrideUrlLoading",
            "正文 · 拦截跳转规则",
            oc.shouldOverrideUrlLoading,
            pc.shouldOverrideUrlLoading,
        )

        // 7. 段评规则
        val orv = original.reviewRule
        val prv = patched.reviewRule
        addStringDiff("ruleReview.reviewUrl", "段评 · 评论地址", orv.reviewUrl, prv.reviewUrl)
        addStringDiff("ruleReview.reviewList", "段评 · 评论列表", orv.reviewList, prv.reviewList)
        addStringDiff("ruleReview.reviewCountRule", "段评 · 章节段评数", orv.reviewCountRule, prv.reviewCountRule)
        addStringDiff("ruleReview.totalCountRule", "段评 · 评论总数", orv.totalCountRule, prv.totalCountRule)
        addStringDiff("ruleReview.hasMoreRule", "段评 · 是否有下一页", orv.hasMoreRule, prv.hasMoreRule)
        addStringDiff("ruleReview.reviewIdRule", "段评 · 评论 ID", orv.reviewIdRule, prv.reviewIdRule)
        addStringDiff("ruleReview.avatarRule", "段评 · 头像", orv.avatarRule, prv.avatarRule)
        addStringDiff("ruleReview.nameRule", "段评 · 用户名", orv.nameRule, prv.nameRule)
        addStringDiff("ruleReview.contentRule", "段评 · 评论内容", orv.contentRule, prv.contentRule)
        addStringDiff("ruleReview.postTimeRule", "段评 · 发布时间", orv.postTimeRule, prv.postTimeRule)
        addStringDiff("ruleReview.extraRule", "段评 · 附加信息", orv.extraRule, prv.extraRule)
        addStringDiff("ruleReview.imagesRule", "段评 · 图片列表", orv.imagesRule, prv.imagesRule)
        addStringDiff("ruleReview.voteUpCountRule", "段评 · 点赞数", orv.voteUpCountRule, prv.voteUpCountRule)
        addStringDiff("ruleReview.voteUpSelectedRule", "段评 · 已点赞状态", orv.voteUpSelectedRule, prv.voteUpSelectedRule)
        addStringDiff("ruleReview.voteDownSelectedRule", "段评 · 已点踩状态", orv.voteDownSelectedRule, prv.voteDownSelectedRule)
        addStringDiff("ruleReview.replyCountRule", "段评 · 回复数", orv.replyCountRule, prv.replyCountRule)
        addStringDiff("ruleReview.replyListUrl", "段评 · 回复列表地址", orv.replyListUrl, prv.replyListUrl)
        addStringDiff("ruleReview.voteUpRule", "段评 · 点赞操作", orv.voteUpRule, prv.voteUpRule)
        addStringDiff("ruleReview.voteDownRule", "段评 · 点踩操作", orv.voteDownRule, prv.voteDownRule)
        addStringDiff("ruleReview.replyRule", "段评 · 回复操作", orv.replyRule, prv.replyRule)
        addStringDiff("ruleReview.deleteRule", "段评 · 删除操作", orv.deleteRule, prv.deleteRule)

        return diffs
    }

    private fun formatSourceType(type: Int): String = when (type) {
        BookSourceType.default -> "0 (文本)"
        BookSourceType.audio -> "1 (音频)"
        BookSourceType.image -> "2 (图片)"
        BookSourceType.file -> "3 (文件)"
        BookSourceType.video -> "4 (视频)"
        BookSourceType.rss -> "5 (订阅/RSS)"
        else -> type.toString()
    }
}
