package io.legado.app.ui.compose.platform

import androidx.compose.ui.graphics.Color

/**
 * 跨平台色板单一数据源。
 *
 * 原实现: Android 走 app/res/values(+values-night)/colors.xml 的 getIdentifier + colorResource,
 * jvm/ios/ohos 各维护一份硬编码 when 表 (三处重复, 且 ios/ohos 还漏了
 * review_voted/background_card/secondaryText/background 等 key)。现统一收拢到本文件:
 * - jvm/ios/ohos 的 [rememberColor] actual 直接查本表, `isDark` 决定 light/dark 分支;
 * - Android 的 actual 仍优先走系统资源 (保留 values-night 自动切换与动态主题能力),
 *   资源缺失 (getIdentifier 返回 0, 如被 lint 清理删除的颜色) 时回退本表,
 *   避免 colorResource(0) 抛 Resources$NotFoundException。
 *
 * 取值来源: app/res/values/colors.xml + values-night/colors.xml 解引用后的最终值
 * (引用链如 bg_divider_line → background_menu → arco_fill_2 已手工解引用)。
 */
internal fun resolvePaletteColor(key: String, isDark: Boolean): Color = when (key) {
    // Yohaku Tier 3 (n-9): 正文默认色
    "primaryText" -> if (isDark) Color(0xFFF0EFEB) else Color(0xFF24231F)
    // Yohaku Tier 2 (n-6): 图标 / 摘要 / 极小标签
    "tv_text_summary" -> if (isDark) Color(0xFFA8A69F) else Color(0xFF787670)
    // Yohaku 轻填充胶囊底（暖灰微透，替代冷灰 btn_bg）
    "btn_bg" -> if (isDark) Color(0x1AF0EFEB) else Color(0x0F24231F)
    // Yohaku Tier 1 (n-3): 轻填充 / 悬停 / 次级胶囊底
    "arco_fill_3" -> if (isDark) Color(0xFF403F3A) else Color(0xFFE3E1DB)
    // Yohaku Ring 细分隔线
    "bg_divider_line" -> if (isDark) Color(0x1AFFFFFF) else Color(0x1A18181B)
    // 兼容 E-Ink / 常规分隔线
    "divider" -> if (isDark) Color(0x24FFFFFF) else Color(0x1F18181B)
    // Yohaku 藤紫点赞高亮
    "review_voted" -> if (isDark) Color(0xFFB69FD1) else Color(0xFF8E75A8)
    // Yohaku Tier 1 (n-2): 卡片表面
    "background_card" -> if (isDark) Color(0xFF24231F) else Color(0xFFF0EFEB)
    // Yohaku Tier 2 (n-7): 次要文字
    "secondaryText" -> if (isDark) Color(0xFFD0CEC6) else Color(0xFF5C5A55)
    // Yohaku Paper 页面底色
    "background" -> if (isDark) Color(0xFF18181A) else Color(0xFFFAF9F5)
    // 传统语义色映射（保留 key 兼容）
    "md_blue_100" -> Color(0xFFDCE6F0)
    "md_blue_A200" -> Color(0xFF3D6896)
    "md_red_100" -> Color(0xFFF3DFE2)
    "md_red_A200" -> Color(0xFFA64953)
    "md_dark_primary_text" -> Color(0xFFA8A69F)
    "md_light_secondary" -> Color(0xFF787670)
    // 未识别返回 Unspecified, 与 expect KDoc 一致 (调用方应保证 key 命中, 否则不绘制)
    else -> Color.Unspecified
}
