package io.legado.app.ui.compose.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Colors
import androidx.compose.material.LocalTextStyle
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Shapes
import androidx.compose.material.darkColors
import androidx.compose.material.lightColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.ui.compose.component.LocalDialogAnchorSize
import io.legado.app.ui.compose.platform.LocalAppConfigProvider
import io.legado.app.ui.compose.platform.LocalEventBusProvider
import io.legado.app.ui.compose.platform.ProvidePlatformImeEditCommands
import io.legado.app.ui.compose.platform.LocalThemeStoreProvider
import io.legado.app.ui.compose.platform.ThemeStoreProvider
import io.legado.app.ui.compose.platform.platformTextStyleNoFontPadding

/**
 * E-Ink 模式标记，供组件去动画/黑白化。
 *
 * default=false：commonMain 无法访问 [io.legado.app.help.config.AppConfig]，
 * 实际值在 [AppTheme] 内通过 [LocalAppConfigProvider] provides；未包在 AppTheme
 * 内的子树用 false 兜底（与 Android 端非 E-Ink 模式行为一致）。
 */
val LocalEInk = compositionLocalOf { false }

val LocalAppColors = staticCompositionLocalOf<AppColors> {
    error("AppColors not provided, wrap content in AppTheme")
}

object AppTheme {
    val colors: AppColors
        @Composable
        @ReadOnlyComposable
        get() = LocalAppColors.current

    /**
     * 主题静态设计变量集中地: 与主题色无关的全局常量。各端 (app/desktop/ios/ohos)
     * 直接复用, 严禁在文件内重复 private val 定义同名常量。
     *
     * 对齐 Yohaku（余白）设计系统契约：圆角严格封顶 16dp、4dp 基准步进、1dp Ring 发丝边、
     * CJK 字重上限 FontWeight.Medium (500)、克制缓动 cubic-bezier(0.22, 1, 0.36, 1)。
     * 动态主题色走 [AppTheme.colors], 此处仅放静态常量与兜底值。
     */
    object DesignTokens {
        // Yohaku 圆角阶梯（严格 16dp 封顶：4 / 6 / 8 / 12 / 16dp）
        val radiusSm: Dp = 4.dp
        val radiusTag: Dp = 6.dp
        val radiusDefault: Dp = 8.dp
        val radiusMd: Dp = 12.dp
        val radiusLg: Dp = 16.dp

        // 预建形状档位, 调用方直接复用, 不再各处 new RoundedCornerShape
        val shapeSm: RoundedCornerShape = RoundedCornerShape(radiusSm)
        val shapeTag: RoundedCornerShape = RoundedCornerShape(radiusTag)
        val shapeDefault: RoundedCornerShape = RoundedCornerShape(radiusDefault)
        val shapeMd: RoundedCornerShape = RoundedCornerShape(radiusMd)
        val shapeLg: RoundedCornerShape = RoundedCornerShape(radiusLg)

        // 语义别名: Yohaku 按钮与弹窗统一 12dp (rounded-xl); 卡片/下拉菜单 8dp; 标签 6dp; 底部弹层顶角 16dp 封顶
        val buttonShape: RoundedCornerShape = shapeMd
        val dialogShape: RoundedCornerShape = shapeMd

        // Yohaku 动效缓动与时长：利落安静、无弹性抖动
        val yohakuEasing: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
        const val yohakuDurationShort: Int = 150
        const val yohakuDurationDefault: Int = 200

        // Yohaku 排版三族与 CJK 字重上限（禁 700 合成粗体，500 即上限）
        val headingWeight: FontWeight = FontWeight.Medium
        val serifFamily: FontFamily = FontFamily.Serif
        val sansFamily: FontFamily = FontFamily.SansSerif
        val monoFamily: FontFamily = FontFamily.Monospace

        /**
         * 文字按钮最小宽 (对齐 M2 ButtonDefaults.MinWidth, 窄文案不被压到比规范更窄)。
         * 高度不设下限: 视觉高度由内容决定 (14sp 一行 + 上下各 8dp = 32dp),
         * 对话框顶/底栏等需要更高触摸目标的行由行自身高度提供。
         */
        val buttonMinWidth: Dp = 64.dp

        // 对话框尺寸占锚点 (桌面=主窗口, 移动端=屏幕) 的比例; 消费方见 AppDialogSizes。
        // 高度 0.8 为全局统一值, 新弹窗一律取这里而非自行乘系数
        const val dialogWidthFraction: Float = 0.9f
        const val dialogHeightFraction: Float = 0.8f

        /**
         * 居中对话框与半屏弹层面板的宽度上限: 可用宽超过它时收成居中面板 (桌面宽窗),
         * 窄于它时铺满 (移动端/窄窗)。消费方见 AppDialogSizes 的宽度计算与半屏弹层
         * (AppBottomSheetDialog), 后者按上拉展开比例插值 —— 收起态取上限, 拉到底为整窗宽。
         */
        val dialogMaxWidth: Dp = 800.dp

        // Arco 描边: thin/medium 对齐 arco_stroke_width_*, hairline 为极细描边
        val strokeHairline: Dp = 0.5.dp
        val strokeThin: Dp = 1.dp
        val strokeMedium: Dp = 2.dp

        // Arco 视图高度六档 (对齐 dimens.xml arco_view_height_mini/small/default/large/xl/max)
        val viewHeightMini: Dp = 24.dp
        val viewHeightSmall: Dp = 28.dp
        val viewHeightDefault: Dp = 32.dp
        val viewHeightLarge: Dp = 40.dp
        val viewHeightXl: Dp = 48.dp
        val viewHeightMax: Dp = 56.dp

        // Arco 间距五档 (对齐 dimens.xml arco_spacing_xs/default/md/lg/max);
        // 对话框左右/底部留白、按钮边距等一律引用此处, 禁止写死字面量
        val spacingXs: Dp = 4.dp
        val spacingDefault: Dp = 8.dp
        val spacingMd: Dp = 12.dp
        val spacingLg: Dp = 16.dp
        val spacingMax: Dp = 20.dp
        // 项目扩展档: Arco 官方间距体系止于 max(20dp), 此档收纳 24dp 留白
        // (dialog_*.xml 用 layout_margin/padding 24dp 的形态)
        val spacingXl: Dp = 24.dp

        // 响应式布局断点 (对齐 Android 官方 Window size class / Material 3 断点:
        // Compact <600dp / Medium 600-839dp / Expanded ≥840dp / Large ≥1200dp)。
        // 全项目"宽屏/大屏"判断统一引用此处, 禁止各处另写字面量。
        val wideScreenMinWidth: Dp = 600.dp // 宽屏/平板分界 (官方 Compact/Medium 分界):
        // 主界面 NavRail 方位切换、音频页右侧面板/封面歌词并排、视频播放页手机 vs 平板布局

        val expandedScreenMinWidth: Dp = 840.dp // 大屏分界 (官方 Medium/Expanded 分界), 备用

        val responsiveColumnsReferenceWidth: Dp = 400.dp // 自动分列折算起点 (用户列数 N 定义在
        // 此宽度下; 容器更宽按比例加列, 低于此宽度严格按用户列数) —— 换算基准, 非宽屏分界

        val sidePanelMaxWidth: Dp = 400.dp // 宽屏右侧面板宽度上限 (音频页评论/目录面板:
        // 宽度 = 容器宽 × 0.35, 封顶避免大窗口面板过宽)

        val audioCoverAreaMaxWidth: Dp = 600.dp // 音频页并排封面区宽度上限 (宽度 = 容器宽 × 0.35,
        // 封顶 600dp, 用户拍板: 封面区比右侧面板更宽, 容纳 300dp 大封面)

        // Yohaku 默认主色兜底: 藤紫 Fuji (#8E75A8)，保留原字段名兼容全仓调用点
        val arcoBlue6: Color = Color(0xFF8E75A8)

        // Yohaku 日本传统错误色: 蘇芳 Suoh (#A64953)，保留原字段名兼容全仓调用点
        val arcoDanger: Color = Color(0xFFA64953)

        /**
         * 默认文本对齐 14sp + 轻微 0.01em 呼吸字距。压制 MaterialTheme body 默认
         * (16sp/行高/0.5 字距)——避免把只设 fontSize 的 Text 撑高。
         * includeFontPadding=false 同原 XML 各处显式声明。
         *
         * platformStyle 走 [platformTextStyleNoFontPadding] expect/actual。
         */
        val defaultTextStyle: TextStyle = TextStyle(
            fontSize = 14.sp,
            letterSpacing = 0.14.sp,
            platformStyle = platformTextStyleNoFontPadding(),
        )

        /**
         * Yohaku 几何形状体系：小圆角 6dp、常规 8dp、按钮/弹窗 12dp（封顶 16dp）。
         * 调用方应使用 [AppTheme.DesignTokens.shapes] 而非自行 new Shapes。
         */
        val shapes: Shapes = Shapes(
            small = shapeTag,
            medium = shapeDefault,
            large = shapeMd,
        )
    }
}

/**
 * 从 [ThemeStoreProvider] 读当前主题色。primaryText/secondaryText/isDark 复刻
 * MaterialValueHelper「背景色亮度反推」语义(旧 isDarkTheme 命名反转，实为背景是浅色)。
 *
 * 用 [Color.luminance] 替代 Android 专属 [io.legado.app.utils.ColorUtils.isColorLight]
 * (后者依赖 androidx.core.graphics.ColorUtils)，commonMain 直接消费 Compose Color。
 */
private fun readAppColors(themeStore: ThemeStoreProvider, isEInk: Boolean): AppColors {
    // eInk 对齐原版 applyTheme 的 saveTheme(WHITE, BLACK, WHITE, WHITE): 取色层统一强制
    // 白底黑 accent, 顶栏/底栏等 chrome 组件不再各自散布 eInk 白底特判; 读取层映射,
    // 不学原版写库 (避免覆盖用户自定义主题色)
    if (isEInk) {
        return AppColors(
            accent = Color.Black,
            background = Color.White,
            bottomBackground = Color.White,
            primaryText = Color(0xFF141312),
            secondaryText = Color(0xFF403F3A),
            menuText = Color(0xFF141312),
            summaryText = Color(0xFF5C5A55),
            controlNormal = Color(0x8A000000),
            textDisabled = Color(0x61000000),
            statusBar = Color.White,
            navigationBar = Color.White,
            fillet = Color.White,
            isDark = false,
            headingText = Color.Black,
            surface = Color.White,
            surfaceCard = Color.White,
            surfaceSubtle = Color(0xFFE3E1DB),
            border = Color(0x66000000),
            accentSurface = Color.Transparent,
            accentBorder = Color.Black,
            info = Color.Black,
            success = Color.Black,
            warning = Color.Black,
            error = Color.Black,
        )
    }
    val bg = themeStore.backgroundColor
    val bgIsLight = bg.luminance() >= 0.5f
    val bottomBg = themeStore.bottomBackground
    val accent = themeStore.accentColor
    return AppColors(
        accent = accent,
        background = bg,
        bottomBackground = bottomBg,
        // Yohaku Tier 3 (n-9) 正文默认色：60% 暖度中性灰，零冷调
        primaryText = if (bgIsLight) Color(0xFF24231F) else Color(0xFFF0EFEB),
        // Yohaku Tier 2 (n-7) 次要文字 / 导语 / 元数据
        secondaryText = if (bgIsLight) Color(0xFF5C5A55) else Color(0xFFD0CEC6),
        // 主要菜单正文沿用 n-9
        menuText = if (bgIsLight) Color(0xFF24231F) else Color(0xFFF0EFEB),
        // Yohaku Tier 2 (n-6) 图标 / 极小标签 / 摘要
        summaryText = if (bgIsLight) Color(0xFF787670) else Color(0xFFA8A69F),
        // Yohaku Tier 2 (n-5) 边框 / 占位符（绝不作正文）
        controlNormal = if (bgIsLight) Color(0xFFA8A69F) else Color(0xFF787670),
        // 禁用态沿用暖墨半透
        textDisabled = if (bgIsLight) Color(0x6124231F) else Color(0x52F0EFEB),
        statusBar = themeStore.statusBarColor,
        navigationBar = themeStore.navigationBarColor,
        fillet = bottomBg,
        isDark = !bgIsLight,
        // Yohaku Tier 3 (n-10) 标题与最高强调
        headingText = if (bgIsLight) Color(0xFF141312) else Color(0xFFF9F8F5),
        // Yohaku Tier 1 (n-1 / n-2 / n-3) 暖纸表面阶梯
        surface = if (bgIsLight) Color(0xFFF9F8F5) else Color(0xFF141312),
        surfaceCard = if (bgIsLight) Color(0xFFF0EFEB) else Color(0xFF24231F),
        surfaceSubtle = if (bgIsLight) Color(0xFFE3E1DB) else Color(0xFF403F3A),
        // Yohaku Ring 细边（浅 10% 炭墨 / 深 10% 纯白）
        border = if (bgIsLight) Color(0x1A18181B) else Color(0x1AFFFFFF),
        // Yohaku 半透主色底与描边
        accentSurface = accent.copy(alpha = if (bgIsLight) 0.08f else 0.14f),
        accentBorder = accent.copy(alpha = if (bgIsLight) 0.30f else 0.38f),
        // 日本传统语义色：縹 / 若竹 / 朽葉 / 蘇芳
        info = if (bgIsLight) Color(0xFF3D6896) else Color(0xFF7090B3),
        success = if (bgIsLight) Color(0xFF5E9F7E) else Color(0xFF8CBEA3),
        warning = if (bgIsLight) Color(0xFFA87A3D) else Color(0xFFC8A06B),
        error = if (bgIsLight) Color(0xFFA64953) else Color(0xFFC8767F),
    )
}

/** AppColors → M2 Colors，供 material 内置组件取色 */
private fun AppColors.toColors(): Colors {
    val base = if (isDark) darkColors() else lightColors()
    return base.copy(
        primary = accent,
        onPrimary = if (accent.luminance() >= 0.5f) Color(0xDE000000) else Color(0xFFFFFFFF),
        secondary = accent,
        background = background,
        onBackground = primaryText,
        surface = background,
        onSurface = primaryText,
    )
}

/**
 * Compose 主题入口：提供 AppTheme.colors / LocalEInk，并映射 MaterialTheme。
 *
 * 依赖通过 CompositionLocal 注入（[LocalThemeStoreProvider] / [LocalAppConfigProvider]
 * / [LocalEventBusProvider]），各平台在 Compose 入口用 CompositionLocalProvider
 * 注入 actual 实例。观察 [EventBusProvider.recreateEvent] 即时刷新颜色 State——变色即
 * 重组，不依赖 Activity recreate。
 *
 * @see io.legado.app.ui.compose.platform
 */
@Composable
fun AppTheme(
    /**
     * 宿主窗口可用区 (px), 作为对话框尺寸锚点; 平台根在自己的窗口处读 [LocalWindowInfo] 传入。
     * 对话框层读到的是对话框自己的窗口 (与内容尺寸互为反馈), 故只能在宿主根读。
     * 内嵌 AppTheme (对话框内再包主题) 不传, 继承宿主锚点。
     */
    anchor: IntSize? = null,
    content: @Composable () -> Unit,
) {
    val themeStore = LocalThemeStoreProvider.current
    val appConfig = LocalAppConfigProvider.current
    val eventBus = LocalEventBusProvider.current

    var recreateTick by remember(themeStore, eventBus) { mutableIntStateOf(0) }
    // Native providers 从持久层读取普通值，事件到达时触发重组；Desktop 的 State getter 可直接触发。
    LaunchedEffect(themeStore, eventBus) {
        eventBus.recreateEvent.collect {
            recreateTick++
        }
    }
    recreateTick
    val colors = readAppColors(themeStore, appConfig.isEInkMode)
    // 不传锚点时继承外层 (宿主) 的锚点, 不覆盖成 null
    val dialogAnchor = anchor ?: LocalDialogAnchorSize.current
    CompositionLocalProvider(
        LocalAppColors provides colors,
        LocalEInk provides appConfig.isEInkMode,
        LocalDialogAnchorSize provides dialogAnchor,
    ) {
        // 输入法的编辑命令通道: Android 上输入法的复制/剪切/粘贴键走输入连接, 框架只合成按键
        // 事件并恒报失败, 故由本应用接管 (见 ProvidePlatformImeEditCommands)
        ProvidePlatformImeEditCommands {
            // 文本选择菜单: 自绘澎湃样式弹层, 顶掉 Android 的平台 ActionMode (见 AppTextToolbar)
            ProvideAppTextToolbar {
                MaterialTheme(
                    colors = colors.toColors(),
                    shapes = AppTheme.DesignTokens.shapes,
                ) {
                    // 直接 provides 整体替换(ProvideTextStyle 是 merge, 压不掉默认 body 样式的行高/字距)
                    CompositionLocalProvider(LocalTextStyle provides AppTheme.DesignTokens.defaultTextStyle) {
                        content()
                    }
                }
            }
        }
    }
}
