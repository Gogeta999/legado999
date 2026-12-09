package io.legado.app.ui.compose.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import io.legado.app.ui.compose.theme.AppTheme
import io.legado.app.ui.compose.theme.AppTheme.DesignTokens
import io.legado.app.ui.compose.theme.LocalEInk
import io.legado.app.utils.ColorUtils

/**
 * Yohaku 描边标签按钮：6dp 圆角 (radiusTag) + 1dp 轻描边，按压用 Compose 默认指示。
 * 阅读页底部弹窗中 isBottomBackground=true 时文字/描边取底栏反推文字色，由调用方传 [textColor]。
 */
@Composable
fun StrokeTextChip(
    text: String,
    modifier: Modifier = Modifier,
    textColor: Color = AppTheme.colors.secondaryText,
    cornerRadius: androidx.compose.ui.unit.Dp = DesignTokens.radiusTag,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val borderColor = if (LocalEInk.current) textColor else textColor.copy(alpha = 0.28f)
    @OptIn(ExperimentalFoundationApi::class)
    Text(
        text = text,
        color = textColor,
        fontSize = 13.5.sp,
        maxLines = 1,
        textAlign = TextAlign.Center,
        modifier = modifier
            .clip(shape)
            .border(DesignTokens.strokeThin, borderColor, shape)
            .combinedClickable(
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .padding(horizontal = DesignTokens.spacingDefault, vertical = DesignTokens.spacingXs),
    )
}

/**
 * Yohaku 分段单选标签：6dp 圆角 (shapeTag) + 1dp 细边；
 * 选中走标志性半透主色底 (accentSurface) + 30% 主色边 (accentBorder) + accent Medium 文字；
 * E-Ink 退回实黑底白字保证对比度。
 */
@Composable
fun RadioChip(
    text: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    textColor: Color = AppTheme.colors.secondaryText,
    onClick: () -> Unit,
) {
    val colors = AppTheme.colors
    val eInk = LocalEInk.current
    val accent = colors.accent
    val shape = DesignTokens.shapeTag
    val bgColor = when {
        !checked -> Color.Transparent
        eInk -> accent
        else -> colors.accentSurface
    }
    val fgColor = when {
        !checked -> textColor
        eInk -> if (ColorUtils.isColorLight(accent.toArgb())) Color.Black else Color.White
        else -> accent
    }
    val borderColor = when {
        checked -> if (eInk) accent else colors.accentBorder
        eInk -> textColor
        else -> colors.border
    }
    Text(
        text = text,
        color = fgColor,
        fontWeight = if (checked) DesignTokens.headingWeight else null,
        fontSize = 13.5.sp,
        maxLines = 1,
        textAlign = TextAlign.Center,
        modifier = modifier
            .clip(shape)
            .background(bgColor)
            .border(DesignTokens.strokeThin, borderColor, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = DesignTokens.spacingDefault, vertical = DesignTokens.spacingXs),
    )
}
