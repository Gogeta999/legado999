package io.legado.app.ui.book.source.debug

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.legado.app.data.entities.rule.ExploreKind
import io.legado.app.model.webBook.ExploreOptionUiState
import io.legado.app.ui.book.search.SearchTagItem
import io.legado.app.ui.compose.component.AppFilletTextButton
import io.legado.app.ui.compose.component.AppSearchField
import io.legado.app.ui.compose.component.AppTitleBar
import io.legado.app.ui.compose.component.ExploreOptionsRow
import io.legado.app.ui.compose.component.OverflowMenu
import io.legado.app.ui.compose.linkifyText
import io.legado.app.ui.compose.theme.AppTheme
import io.legado.app.ui.compose.theme.AppTheme.DesignTokens
import io.legado.app.ui.compose.theme.LocalEInk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import legado.ui.generated.resources.Res
import legado.ui.generated.resources.ai_source_fix_button
import legado.ui.generated.resources.book_src
import legado.ui.generated.resources.content_src
import legado.ui.generated.resources.debug_book_info_hint
import legado.ui.generated.resources.debug_content_hint
import legado.ui.generated.resources.debug_explore_hint
import legado.ui.generated.resources.debug_search_hint
import legado.ui.generated.resources.debug_source
import legado.ui.generated.resources.debug_toc_hint
import legado.ui.generated.resources.help
import legado.ui.generated.resources.ic_ai_sparkle
import legado.ui.generated.resources.refresh_explore
import legado.ui.generated.resources.review_src
import legado.ui.generated.resources.search_book_key
import legado.ui.generated.resources.search_src
import legado.ui.generated.resources.search_tags
import legado.ui.generated.resources.system
import legado.ui.generated.resources.toc_src
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

// ===== state / actions =====

/**
 * 书源调试页展示状态 (immutable)。
 *
 * 宿主端 (app 端 [BookSourceDebugActivity] / 桌面端) 持有 `mutableStateOf`/`mutableStateListOf`,
 * 数据更新时 copy 出新实例以触发 Compose 重组; [logs] 透传 SnapshotStateList 引用以保留 item 级响应。
 *
 * 字段语义对照原 `BookSourceDebugActivity` 同名字段:
 * - [logs] / [query] / [helpVisible] / [loading] / [textMy] / [textFx]:
 *   与 Activity 同名字段一一对应, 含义见各字段 KDoc。
 */
data class BookSourceDebugUiState(
    /** 调试日志行 (Activity 的 `mutableStateListOf<String>` 引用透传, 保留 item 级响应) */
    val logs: List<String>,
    /** 搜索框当前文本 */
    val query: String,
    /** 帮助面板是否可见 (搜索框聚焦时显示, 提交搜索后隐藏) */
    val helpVisible: Boolean,
    /** 是否正在调试 (顶部 CircularProgressIndicator) */
    val loading: Boolean,
    /** 调试搜索示例文本 (取自 bookSource.searchRule.checkKeyWord, 默认 "我的") */
    val textMy: String,
    /** 调试发现示例文本 ("title::url" 形式, ERROR: 前缀表示出错) */
    val textFx: String,
    /** 异步解析出的发现分类，随 StateFlow 更新主动触发界面重组。 */
    val exploreKinds: List<ExploreKind> = emptyList(),
    /** 本次调试地址里的只读参数行快照 (无声明为空)。 */
    val exploreOptions: List<ExploreOptionUiState> = emptyList(),
    /** 当前调试关键字对应的 searchTags 建议。 */
    val tagSuggestions: List<SearchTagItem> = emptyList(),
    /** 已选调试标签 (显示名 + 值)。 */
    val selectedTags: List<SearchTagItem> = emptyList(),
    /** 当前书源是否支持 AI 规则修复（虚拟插件源等不可编辑规则的源为 false）。 */
    val canAiFix: Boolean = false,
)

/**
 * 书源调试页事件回调集合。
 *
 * app 端 [BookSourceDebugActivity] 实现本接口, 平台相关依赖 (viewModel / showDialogFragment /
 * showHelp / selector / toastOnUi / clearExploreKindsCache 等) 在回调内桥接, shared 端不直接持有 Android 依赖。
 *
 * 设计: 返回式回调, 无 Android Context 依赖。所有需要 Android 专属 API 的动作
 * (如 [onShowHelp] 调 showHelp、[onShowSearchSrc] 调 showDialogFragment(TextDialog)) 由 app 端实现内部桥接。
 *
 * - [onBack]: 返回 (finish)
 * - [onQueryChange]: 搜索框文本变更
 * - [onSubmitQuery]: IME 搜索键提交 (内部清焦 + setQuery(query, true))
 * - [onSearchFocusChanged]: 搜索框聚焦状态变更 (联动 helpVisible)
 * - [onChipMyClick] / [onChipSystemClick] / [onChipFxClick]: 帮助面板搜索示例 chip 点击
 * - [onChipFxLongClick]: 发现示例 chip 长按 (弹 selector 选择发现分类)
 * - [onChipDetailClick] / [onChipTocClick] / [onChipContentClick]: 详情/目录/正文示例 chip 点击
 * - [onShowSearchSrc] / [onShowBookSrc] / [onShowTocSrc] / [onShowContentSrc] / [onShowReviewSrc]:
 *   菜单查看各阶段源码 (调 showDialogFragment(TextDialog))
 * - [onRefreshExplore]: 菜单刷新发现 (clearExploreKindsCache + 重新加载)
 * - [onShowHelp]: 菜单查看帮助 (调 showHelp("debugHelp"))
 */
interface BookSourceDebugUiActions {
    fun onBack()
    fun onQueryChange(text: String)
    fun onSubmitQuery()
    fun onSearchFocusChanged(focused: Boolean)
    fun onChipMyClick()
    fun onChipSystemClick()
    fun onChipFxClick()
    fun onChipFxLongClick()
    fun onChipDetailClick()
    fun onChipTocClick()
    fun onChipContentClick()
    fun onShowSearchSrc()
    fun onShowBookSrc()
    fun onShowTocSrc()
    fun onShowContentSrc()
    fun onShowReviewSrc()
    fun onRefreshExplore()
    fun onShowHelp()
    fun onSelectOption(name: String, value: String)
    fun onSelectOptions(name: String, values: Set<String>)
    fun onResetOption(name: String)

    /** 点选/移除 searchTags 建议标签; 默认空实现兼容旧宿主。 */
    fun onTagClick(tag: SearchTagItem) {}
    fun onRemoveTag(tag: SearchTagItem) {}

    /** 打开 AI 书源修复对话框; 默认空实现兼容旧宿主。 */
    fun onOpenAiFix() {}
}

// ===== BookSourceDebugScreen =====

/**
 * 书源调试 Screen (KMP 版, 替代 app 端 `BookSourceDebugActivity.Content` 下沉)。
 *
 * 二段式 API:
 * - [BookSourceDebugUiState]: 不可变展示状态, 由宿主端 (Activity/桌面) 持有 mutableStateOf 并 copy
 * - [BookSourceDebugUiActions]: 交互回调集合, 宿主端实现接口
 * - [BookSourceDebugScreen]: 纯 Composable 渲染入口, 仅依赖 state + actions
 *
 * @param clearFocusSignal 清焦信号流 (对照 app 端 searchView.clearFocus()), 每次提交搜索投递一次
 */
@Composable
fun BookSourceDebugScreen(
    state: BookSourceDebugUiState,
    actions: BookSourceDebugUiActions,
    optionsOwnerKey: Any,
    clearFocusSignal: Flow<Unit> = emptyFlow(),
) {
    val colors = AppTheme.colors
    // 日志文本颜色对齐原版: 原版 BookSourceDebugAdapter 的 TextView 未显式设色,
    // 继承主题 android:textColorPrimary (AppCompat DayNight: light #DE000000 / dark #FFFFFFFF);
    // AppTheme.colors.primaryText 是 arco_text_1 (#212121 / #F8F8F8), 与原版 textColorPrimary 不同,
    // 故此处按原版色值取色 (isDark 与 BaseActivity 按背景亮度选 Light/Dark 主题语义一致)
    val logTextColor = if (colors.isDark) Color(0xFFFFFFFF) else Color(0xDE000000)
    val focusManager = LocalFocusManager.current
    val searchFocus = remember { FocusRequester() }
    var searchFocused by remember { mutableStateOf(false) }
    // 对齐原版 (onActionViewExpanded): 进入即聚焦搜索框, 帮助面板随聚焦显示 (手机端弹键盘);
    // 从编辑界面 push 进入时旧界面焦点可能尚未释放, 首次 requestFocus 会被拒绝且无重试:
    // 观察焦点状态, 未获得则逐帧重试, 确认获得即停 (组合退出时 LaunchedEffect 自动取消)
    LaunchedEffect(Unit) {
        while (!searchFocused) {
            searchFocus.requestFocus()
            withFrameNanos { }
        }
    }
    LaunchedEffect(clearFocusSignal) {
        clearFocusSignal.collect { focusManager.clearFocus() }
    }
    Column(Modifier.fillMaxSize()) {
        AppTitleBar(
            title = stringResource(Res.string.debug_source),
            onBack = { actions.onBack() },
            titleContent = {
                AppSearchField(
                    value = state.query,
                    onValueChange = { actions.onQueryChange(it) },
                    tags = state.selectedTags.map { it.display },
                    onRemoveTag = { index ->
                        state.selectedTags.getOrNull(index)?.let(actions::onRemoveTag)
                    },
                    hint = stringResource(Res.string.search_book_key),
                    textFieldModifier = Modifier
                        .focusRequester(searchFocus)
                        .onFocusChanged {
                            searchFocused = it.isFocused
                            actions.onSearchFocusChanged(it.isFocused)
                        },
                    onSearch = {
                        focusManager.clearFocus()
                        actions.onSubmitQuery()
                    },
                )
            },
            actions = { DebugActions(state, actions, focusManager) },
        )
        if (state.exploreOptions.isNotEmpty()) {
            ExploreOptionsRow(
                options = state.exploreOptions,
                ownerKey = optionsOwnerKey,
                onSelect = { name, value -> actions.onSelectOption(name, value) },
                onMultiSelect = { name, values -> actions.onSelectOptions(name, values) },
                onReset = { name -> actions.onResetOption(name) },
            )
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            val showFloatingAiPill = state.canAiFix &&
                !state.helpVisible &&
                !state.loading &&
                state.logs.isNotEmpty()
            val navBarPadding = WindowInsets.navigationBars.asPaddingValues()
            val layoutDirection = LocalLayoutDirection.current
            val logContentPadding = PaddingValues(
                start = navBarPadding.calculateStartPadding(layoutDirection),
                top = navBarPadding.calculateTopPadding(),
                end = navBarPadding.calculateEndPadding(layoutDirection),
                bottom = navBarPadding.calculateBottomPadding() +
                    if (showFloatingAiPill) 72.dp else 0.dp,
            )
            // 调试日志流：SelectionContainer 包住整个列表, 选区可跨可见日志行延伸
            // (滚出屏幕未组合的行不参与复制/全选, SelectionContainer 官方语义)
            // - Text 内 LinkAnnotation.Url 短按打开链接, 与长按选择手势不冲突
            // 日志列表双态复用同一 LazyListState: 帮助面板展开时不包 SelectionContainer,
            // 被面板遮住的行不再参与拖选/全选
            val logListState = rememberLazyListState()
            @Composable fun LogList() {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = logListState,
                    contentPadding = logContentPadding,
                ) {
                    items(state.logs) { item ->
                        val annotated = remember(item) { linkifyText(item, colors.accent) }
                        Text(
                            text = annotated,
                            color = logTextColor,
                            fontSize = 14.sp,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            if (state.helpVisible) {
                LogList()
            } else {
                SelectionContainer {
                    LogList()
                }
            }
            if (state.loading) {
                CircularProgressIndicator(
                    color = colors.accent,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(DesignTokens.spacingDefault)
                        .size(36.dp),
                )
            }
            if (showFloatingAiPill) {
                AiFixFloatingPill(
                    onClick = {
                        focusManager.clearFocus()
                        actions.onOpenAiFix()
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(DesignTokens.spacingLg),
                )
            }
            if (state.helpVisible) {
                HelpPanel(state, actions)
            }
        }
    }
}

// ===== 菜单 (对齐原 DebugActions) =====

@Composable
private fun DebugActions(
    state: BookSourceDebugUiState,
    actions: BookSourceDebugUiActions,
    focusManager: FocusManager,
) {
    val colors = AppTheme.colors
    if (state.canAiFix) {
        IconButton(
            onClick = {
                focusManager.clearFocus()
                actions.onOpenAiFix()
            },
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_ai_sparkle),
                contentDescription = stringResource(Res.string.ai_source_fix_button),
                tint = colors.accent,
            )
        }
    }
    OverflowMenu { dismiss ->
        if (state.canAiFix) {
            MenuItem(stringResource(Res.string.ai_source_fix_button)) {
                dismiss()
                focusManager.clearFocus()
                actions.onOpenAiFix()
            }
        }
        MenuItem(stringResource(Res.string.search_src)) {
            dismiss(); actions.onShowSearchSrc()
        }
        MenuItem(stringResource(Res.string.book_src)) {
            dismiss(); actions.onShowBookSrc()
        }
        MenuItem(stringResource(Res.string.toc_src)) {
            dismiss(); actions.onShowTocSrc()
        }
        MenuItem(stringResource(Res.string.content_src)) {
            dismiss(); actions.onShowContentSrc()
        }
        MenuItem(stringResource(Res.string.review_src)) {
            dismiss(); actions.onShowReviewSrc()
        }
        MenuItem(stringResource(Res.string.refresh_explore)) {
            dismiss(); actions.onRefreshExplore()
        }
        MenuItem(stringResource(Res.string.help)) {
            dismiss(); actions.onShowHelp()
        }
    }
}

@Composable
private fun AiFixFloatingPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    Surface(
        modifier = modifier,
        shape = DesignTokens.buttonShape,
        color = if (eInk) Color.White else colors.fillet,
        border = BorderStroke(
            DesignTokens.strokeThin,
            if (eInk) colors.accent else colors.accentBorder,
        ),
        elevation = if (eInk) 0.dp else 2.dp,
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(horizontal = DesignTokens.spacingMd, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_ai_sparkle),
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(Res.string.ai_source_fix_button),
                color = colors.accent,
                fontSize = 13.5.sp,
                fontWeight = DesignTokens.headingWeight,
            )
        }
    }
}

@Composable
private fun MenuItem(text: String, onClick: () -> Unit) {
    DropdownMenuItem(onClick = onClick) {
        Text(text, color = AppTheme.colors.primaryText)
    }
}

// ===== 帮助面板 (对齐原 HelpPanel) =====

@Composable
private fun HelpPanel(state: BookSourceDebugUiState, actions: BookSourceDebugUiActions) {
    val colors = AppTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(DesignTokens.spacingLg),
    ) {
        if (state.tagSuggestions.isNotEmpty()) {
            HelpLabel(stringResource(Res.string.search_tags))
            LazyRow(Modifier.fillMaxWidth()) {
                items(state.tagSuggestions) { tag ->
                    FilletChip(tag.display) { actions.onTagClick(tag) }
                }
            }
        }
        HelpLabel(stringResource(Res.string.debug_search_hint))
        Row {
            FilletChip(state.textMy) { actions.onChipMyClick() }
            FilletChip(stringResource(Res.string.system)) { actions.onChipSystemClick() }
        }
        HelpLabel(stringResource(Res.string.debug_explore_hint))
        FilletChip(
            state.textFx,
            onLongClick = { actions.onChipFxLongClick() },
        ) {
            if (!state.textFx.startsWith("ERROR:")) {
                actions.onChipFxClick()
            }
        }
        HelpLabel(stringResource(Res.string.debug_book_info_hint))
        FilletChip("https://m.qidian.com/book/1015609210") {
            if (state.query.isNotBlank()) {
                actions.onChipDetailClick()
            }
        }
        HelpLabel(stringResource(Res.string.debug_toc_hint))
        FilletChip("++https://www.zhaishuyuan.com/read/30394") {
            actions.onChipTocClick()
        }
        HelpLabel(stringResource(Res.string.debug_content_hint))
        FilletChip("--https://www.zhaishuyuan.com/chapter/30394/20940996") {
            actions.onChipContentClick()
        }
    }
}

@Composable
private fun HelpLabel(text: String) {
    Text(text, color = AppTheme.colors.secondaryText, fontSize = 14.sp)
}

/**
 * 帮助面板示例 chip: 样式全走共享 [AppFilletTextButton] (与书籍详情分类标签一致)。
 * 桌面端不抢输入法焦点, 否则搜索框失焦 -> helpVisible=false -> 面板按下即消失, 长按无从触发。
 */
@Composable
private fun FilletChip(text: String, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    AppFilletTextButton(
        text = text,
        focusable = false,
        onLongClick = onLongClick,
        onClick = onClick,
    )
}
