package io.legado.app.ui.compose.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * 对齐 ThemeStore 与 Yohaku（余白）设计系统的不可变主题色集合。
 * primaryText/isDark 复刻「由背景色亮度反推」语义(ColorUtils.isColorLight)，非系统夜间模式。
 * fillet 为圆角底色(= bottomBackground)，供 filletBackground 语义使用。
 *
 * 三档暖中性灰与日本传统语义色均内建默认值，确保既有构造点与自定义主题无缝兼容。
 * KMP 共享: 从 app/ui/compose/theme 下沉到 shared/commonMain, app + desktop 直接复用。
 */
@Immutable
data class AppColors(
    val accent: Color,
    val background: Color,
    val bottomBackground: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val menuText: Color,
    val summaryText: Color,
    // Tier 2 (n-5): 用于 TextField unfocused 边框/下划线/placeholder（绝不作正文文字）
    val controlNormal: Color,
    // disabled 状态文字/边界
    val textDisabled: Color,
    val statusBar: Color,
    val navigationBar: Color,
    val fillet: Color,
    val isDark: Boolean,
    // ---- Yohaku（余白）扩展语义色与三档暖灰表面 ----
    /** Tier 3 (n-10): 标题与最高强调文字 */
    val headingText: Color = primaryText,
    /** Tier 1 (n-1): 最浅纸张填充 / 代码块底色 */
    val surface: Color = background,
    /** Tier 1 (n-2): 卡片底 / 标签 / 行内代码底 */
    val surfaceCard: Color = bottomBackground,
    /** Tier 1 (n-3): 轻填充 / 悬停 / 徽标底 / 头像外环 */
    val surfaceSubtle: Color = if (isDark) Color(0xFF403F3A) else Color(0xFFE3E1DB),
    /** Ring 细边: 1px 发丝边界（浅色 rgba(24,24,27,0.10) / 深色 rgba(255,255,255,0.10)） */
    val border: Color = if (isDark) Color(0x1AFFFFFF) else Color(0x1A18181B),
    /** Yohaku 标志性半透主色底（accent 8% 浅 / 14% 深），守住 ≤ 5% 主色克制 */
    val accentSurface: Color = accent.copy(alpha = if (isDark) 0.14f else 0.08f),
    /** Yohaku 半透主色细边（accent 30% 浅 / 38% 深） */
    val accentBorder: Color = accent.copy(alpha = if (isDark) 0.38f else 0.30f),
    /** 日本传统语义色 · 縹 (Hanada): 信息 */
    val info: Color = if (isDark) Color(0xFF7090B3) else Color(0xFF3D6896),
    /** 日本传统语义色 · 若竹 (Wakatake): 成功 / 启用状态 */
    val success: Color = if (isDark) Color(0xFF8CBEA3) else Color(0xFF5E9F7E),
    /** 日本传统语义色 · 朽葉 (Kuchiba): 警告 */
    val warning: Color = if (isDark) Color(0xFFC8A06B) else Color(0xFFA87A3D),
    /** 日本传统语义色 · 蘇芳 (Suoh): 错误 / 破坏性操作 */
    val error: Color = if (isDark) Color(0xFFC8767F) else Color(0xFFA64953),
)
