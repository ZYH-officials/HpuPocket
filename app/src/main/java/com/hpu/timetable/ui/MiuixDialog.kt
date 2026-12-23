package com.hpu.timetable.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Miuix 弹窗统一壳：标题/说明 + 可选内容 + 底部「取消 / 确认」按钮行（照 HuaweiPods 的 OverlayDialog 用法）。
 * dismissText 传 null 时只显示一个占满宽度的确认按钮。
 */
@Composable
fun MiuixAlertDialog(
    show: Boolean,
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    dismissText: String? = "取消",
    onDismissClick: (() -> Unit)? = null,
    danger: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val c = MiuixTheme.colorScheme
    OverlayDialog(
        show = show,
        modifier = modifier,
        title = title,
        summary = summary,
        onDismissRequest = onDismissRequest,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (dismissText != null) {
                TextButton(
                    text = dismissText,
                    onClick = onDismissClick ?: onDismissRequest,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
            }
            TextButton(
                text = confirmText,
                onClick = onConfirm,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                colors = if (danger) {
                    ButtonDefaults.textButtonColorsPrimary(
                        color = c.error,
                        textColor = c.onError,
                    )
                } else {
                    ButtonDefaults.textButtonColorsPrimary()
                },
            )
        }
    }
}
