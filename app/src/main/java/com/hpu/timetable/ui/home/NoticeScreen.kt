package com.hpu.timetable.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hpu.timetable.data.Notice
import com.hpu.timetable.ui.MiuixPageScaffold
import com.hpu.timetable.ui.MiuixAlertDialog
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
fun NoticeScreen(
    notices: List<Notice>,
    readIds: Set<String>,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    onRead: (String) -> Unit,
) {
    var selected by remember { mutableStateOf<Notice?>(null) }
    val c = MiuixTheme.colorScheme

    MiuixPageScaffold(
        title = "公告",
        onBack = onBack,
        actions = {
            IconButton(onClick = onRefresh, enabled = !refreshing) {
                if (refreshing) {
                    CircularProgressIndicator(Modifier.size(20.dp), size = 20.dp)
                } else {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = "刷新公告",
                        tint = c.onSurfaceVariantSummary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        },
    ) { padding, scrollMod ->
        if (notices.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Text("暂无公告", fontSize = 13.sp, color = c.onBackgroundVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().overScrollVertical().then(scrollMod),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(
                    top = padding.calculateTopPadding() + 4.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp,
                    start = 12.dp,
                    end = 12.dp,
                ),
            ) {
                items(notices, key = { it.id }) { notice ->
                    NoticeCard(
                        notice = notice,
                        unread = notice.id !in readIds,
                        onClick = {
                            if (notice.id !in readIds) onRead(notice.id)
                            selected = notice
                        },
                    )
                }
            }
        }
    }

    selected?.let { notice ->
        NoticeDetailDialog(notice = notice, onDismiss = { selected = null })
    }
}

@Composable
private fun NoticeCard(notice: Notice, unread: Boolean, onClick: () -> Unit) {
    val c = MiuixTheme.colorScheme
    Card(Modifier.fillMaxWidth(), onClick = onClick) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (unread) {
                    Box(
                        Modifier.size(7.dp).clip(CircleShape).background(c.error),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    notice.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (notice.date.isNotBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        notice.date,
                        fontSize = 11.sp,
                        color = c.onSurfaceVariantSummary,
                    )
                }
            }
            if (notice.body.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    notice.body.replace("\n", " "),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = c.onSurfaceVariantSummary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun NoticeDetailDialog(notice: Notice, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val hasLink = notice.link.startsWith("http://") || notice.link.startsWith("https://")
    MiuixAlertDialog(
        show = true,
        title = notice.title,
        confirmText = "知道了",
        onConfirm = onDismiss,
        onDismissRequest = onDismiss,
        dismissText = if (hasLink) "打开链接" else null,
        onDismissClick = if (hasLink) {
            {
                runCatching {
                    ctx.startActivity(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(notice.link),
                        )
                    )
                }
                onDismiss()
            }
        } else null,
    ) {
        Column(
            Modifier
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            if (notice.date.isNotBlank()) {
                Text(
                    notice.date,
                    fontSize = 11.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                Spacer(Modifier.height(8.dp))
            }
            Text(
                notice.body.ifBlank { "暂无内容" },
                fontSize = 14.sp,
                lineHeight = 22.sp,
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
    }
}
