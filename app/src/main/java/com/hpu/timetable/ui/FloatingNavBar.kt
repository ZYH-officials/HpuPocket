package com.hpu.timetable.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay

private data class Dest(val icon: ImageVector, val label: String)

private val DESTS = listOf(
    Dest(Icons.Filled.Home, "首页"),
    Dest(Icons.Filled.DateRange, "课表"),
    Dest(Icons.Filled.Person, "我的"),
)

/** 悬浮胶囊导航：未选中只显示图标，选中项展开图标+文字，右端内嵌新增按钮（设计规范 §8.1） */
@Composable
fun FloatingNavBar(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    fab: (@Composable () -> Unit)? = null,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(30.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DESTS.forEachIndexed { index, dest ->
                NavItem(dest, selected = index == selected) { onSelect(index) }
            }
            if (fab != null) {
                Spacer(Modifier.width(4.dp))
                fab()
            }
        }
    }
}

@Composable
private fun NavItem(dest: Dest, selected: Boolean, onClick: () -> Unit) {
    val tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
    else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .height(52.dp)
            .animateContentSize()
            .clip(RoundedCornerShape(24.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = if (selected) 18.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            dest.icon,
            contentDescription = if (selected) null else dest.label,
            tint = tint,
            modifier = Modifier.size(26.dp),
        )
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Text(
                dest.label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = tint,
                maxLines = 1,
            )
        }
    }
}

/** 胶囊右端的圆形新增按钮：点开旋转 45° 变叉号，上方浮出添加课程/添加待办。
 * 菜单放在 Popup 里，展开时不参与胶囊测量，也不会挤动布局。 */
@Composable
fun AddFabMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onAddCourse: () -> Unit,
    onAddTodo: () -> Unit,
) {
    // 56dp 按钮高度 + 16dp 菜单间距
    val gapPx = with(LocalDensity.current) { 72.dp.roundToPx() }
    val rotation by animateFloatAsState(if (expanded) 45f else 0f, label = "fabRotate")
    // 收起时保留 Popup 一小段时间，让退出动画完整播放
    var popupAlive by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) {
        if (expanded) {
            popupAlive = true
        } else {
            delay(110)
            popupAlive = false
        }
    }
    Box {
        FloatingActionButton(
            onClick = { onExpandedChange(!expanded) },
            shape = CircleShape,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Icon(
                Icons.Filled.Add,
                contentDescription = if (expanded) "收起新增菜单" else "新增",
                modifier = Modifier.graphicsLayer { rotationZ = rotation },
            )
        }
        if (popupAlive) {
            Popup(
                alignment = Alignment.BottomEnd,
                offset = IntOffset(0, -gapPx),
                onDismissRequest = { onExpandedChange(false) },
                properties = PopupProperties(focusable = true),
            ) {
                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn(tween(120)) +
                        scaleIn(tween(160), initialScale = 0.85f, transformOrigin = TransformOrigin(1f, 1f)),
                    exit = fadeOut(tween(100)) +
                        scaleOut(tween(100), targetScale = 0.9f, transformOrigin = TransformOrigin(1f, 1f)),
                ) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FabMenuItem("添加课程", Icons.Filled.Edit, onAddCourse)
                        FabMenuItem("添加待办", Icons.Filled.Add, onAddTodo)
                    }
                }
            }
        }
    }
}

/** 对齐官方 FAB 菜单项规格：56dp 高、primaryContainer、两端全圆角、内边距 24dp */
@Composable
private fun FabMenuItem(label: String, icon: ImageVector, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shadowElevation = 3.dp,
        modifier = Modifier.height(56.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}
