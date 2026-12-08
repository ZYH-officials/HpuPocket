package com.hpu.timetable.ui.course

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hpu.timetable.data.CustomCourse
import com.hpu.timetable.data.CustomCourseStore

private const val WEEKS = 20
private val DAY_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

/** 手动添加课程：本机补充临时课/调课，合并进课表展示 */
@Composable
fun AddCourseScreen(onBack: () -> Unit, onCoursesChanged: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    val customs = remember(version) { CustomCourseStore.list(ctx) }

    var name by remember { mutableStateOf("") }
    var teacher by remember { mutableStateOf("") }
    var room by remember { mutableStateOf("") }
    var day by remember { mutableIntStateOf(1) }
    var big by remember { mutableIntStateOf(1) }
    var span by remember { mutableIntStateOf(1) }
    var weekStart by remember { mutableStateOf("1") }
    var weekEnd by remember { mutableStateOf(WEEKS.toString()) }
    var parity by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<CustomCourse?>(null) }

    androidx.activity.compose.BackHandler { onBack() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回", fontSize = 14.sp) }
        }
        Text(
            "添加课程",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("课程名") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = teacher,
                    onValueChange = { teacher = it },
                    singleLine = true,
                    label = { Text("老师（可选）") },
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = room,
                    onValueChange = { room = it },
                    singleLine = true,
                    label = { Text("教室（可选）") },
                    modifier = Modifier.weight(1f),
                )
            }

            SectionLabel("星期")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in 1..4) {
                    FilterChip(selected = day == d, onClick = { day = d }, label = { Text(DAY_NAMES[d - 1], fontSize = 12.sp) })
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (d in 5..7) {
                    FilterChip(selected = day == d, onClick = { day = d }, label = { Text(DAY_NAMES[d - 1], fontSize = 12.sp) })
                }
            }

            SectionLabel("第几大节")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (b in 1..5) {
                    FilterChip(
                        selected = big == b,
                        onClick = {
                            big = b
                            span = span.coerceAtMost(6 - b)
                        },
                        label = { Text(b.toString(), fontSize = 12.sp) },
                    )
                }
            }

            SectionLabel("连上几节")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (s in 1..(6 - big)) {
                    FilterChip(
                        selected = span == s,
                        onClick = { span = s },
                        label = { Text(s.toString(), fontSize = 12.sp) },
                    )
                }
            }

            SectionLabel("周次")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = weekStart,
                    onValueChange = { weekStart = it.filter { c -> c.isDigit() }.take(2) },
                    singleLine = true,
                    label = { Text("起始周") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = weekEnd,
                    onValueChange = { weekEnd = it.filter { c -> c.isDigit() }.take(2) },
                    singleLine = true,
                    label = { Text("结束周") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                "范围 1–" + WEEKS + " 周",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )

            SectionLabel("单双周")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("全部", "单周", "双周").forEachIndexed { i, label ->
                    FilterChip(selected = parity == i, onClick = { parity = i }, label = { Text(label, fontSize = 12.sp) })
                }
            }

            error?.let {
                Text(
                    it,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    val ws = weekStart.toIntOrNull()
                    val we = weekEnd.toIntOrNull()
                    error = when {
                        name.isBlank() -> "请填写课程名"
                        ws == null || we == null || ws !in 1..WEEKS || we !in 1..WEEKS -> "周次范围 1–" + WEEKS
                        ws > we -> "起始周不能大于结束周"
                        else -> null
                    }
                    if (error == null) {
                        CustomCourseStore.add(
                            ctx,
                            CustomCourse(
                                id = 0,
                                course = name.trim(),
                                teacher = teacher.trim(),
                                room = room.trim(),
                                day = day,
                                big = big,
                                span = span.coerceAtMost(6 - big),
                                weekStart = ws!!,
                                weekEnd = we!!,
                                parity = parity,
                            ),
                        )
                        onCoursesChanged()
                        onBack()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("保存并加入课表", fontSize = 14.sp) }

            if (customs.isNotEmpty()) {
                Spacer(Modifier.height(26.dp))
                Text("已添加的手动课程", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(10.dp))
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    customs.forEachIndexed { i, c ->
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    c.course,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    DAY_NAMES[(c.day - 1).coerceIn(0, 6)] +
                                        (if (c.span > 1) " 第" + c.big + "-" + (c.big + c.span - 1) + "大节"
                                        else " 第" + c.big + "大节") +
                                        " · " +
                                        (if (c.weekStart == c.weekEnd) "第" + c.weekStart + "周"
                                        else "第" + c.weekStart + "-" + c.weekEnd + "周") +
                                        when (c.parity) {
                                            1 -> "（单）"
                                            2 -> "（双）"
                                            else -> ""
                                        },
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { deleting = c }) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "删除手动课程",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        if (i != customs.lastIndex) {
                            Box(
                                Modifier.fillMaxWidth().padding(start = 16.dp).height(0.5.dp)
                                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(30.dp))
        }
    }

    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除手动课程") },
            text = { Text("「" + c.course + "」将从课表中移除，确定删除？") },
            confirmButton = {
                TextButton(onClick = {
                    CustomCourseStore.remove(ctx, c.id)
                    version++
                    onCoursesChanged()
                    deleting = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        fontSize = 12.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
    )
}
