package io.legado.app.ui.dialog

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.DropdownMenuItem
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.legado.app.ui.compose.component.AlertButton
import io.legado.app.ui.compose.component.AppAlertDialog
import io.legado.app.ui.compose.component.AppDropdownMenu
import io.legado.app.ui.compose.component.AppTextButton
import io.legado.app.ui.compose.component.AppUnderlineTextField
import io.legado.app.ui.compose.theme.AppTheme
import legado.ui.generated.resources.Res
import legado.ui.generated.resources.cancel
import legado.ui.generated.resources.ok
import legado.ui.generated.resources.text_input_templates
import org.jetbrains.compose.resources.stringResource

/**
 * 通用文本输入对话框 (sharedUiMain, 供 Android/Desktop/iOS 复用)。
 *
 * 对照 app 端 alert DSL 的 editTextView + okButton + cancelButton 模式
 * (如 alertLocalPassword / showUserAgentDialog / importBookshelfAlert), 抽出共享 Compose 版本。
 * 输入框多行 (对齐原版 DialogEditTextBinding 的 AutoCompleteTextView, 原版各输入对话框均多行,
 * 可粘贴多行 JSON/URL 列表)。
 *
 * @param title 标题
 * @param message 副标题/说明 (可选, 显示在输入框上方)
 * @param initialValue 输入框初始值
 * @param hint 输入框 label
 * @param placeholder 输入框为空时显示的提示
 * @param templates 标题栏可选模板，选择后仅填入文本
 * @param neutralButton 左置按钮 (可选, 对齐原版 alert DSL neutralButton 槽位, 如导入书单"选择文件";
 *        dismissOnClick 默认 false, 由调用方控制关闭时机)
 * @param onConfirm 确认回调, 携带用户输入文本 (空串也回调, 由调用方决定是否过滤)
 * @param onDismiss 取消/dismiss 回调
 */
@Composable
fun TextInputDialog(
    title: String,
    message: String? = null,
    initialValue: String = "",
    hint: String? = null,
    neutralButton: AlertButton? = null,
    placeholder: String? = null,
    templates: Map<String, String> = emptyMap(),
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initialValue) }
    val titleAction: (@Composable () -> Unit)? = if (templates.isEmpty()) null else {
        { TextTemplateMenu(templates) { text = it } }
    }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = title,
        message = message,
        okButton = AlertButton(text = stringResource(Res.string.ok)) {
            onConfirm(text)
        },
        cancelButton = AlertButton(text = stringResource(Res.string.cancel)),
        neutralButton = neutralButton,
        titleAction = titleAction,
    ) {
        // 外围间距由 AppTextField 组件统一 (左右下各 4dp), 调用点不再叠加
        // 多行 (singleLine 默认 false), 对齐原版 DialogEditTextBinding 的 AutoCompleteTextView
        AppUnderlineTextField(
            value = text,
            onValueChange = { text = it },
            label = hint,
            placeholder = placeholder,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun TextTemplateMenu(templates: Map<String, String>, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        AppTextButton(stringResource(Res.string.text_input_templates)) { expanded = true }
        AppDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            templates.forEach { (label, value) ->
                DropdownMenuItem(onClick = {
                    expanded = false
                    onSelect(value)
                }) {
                    Text(label, color = AppTheme.colors.primaryText)
                }
            }
        }
    }
}
