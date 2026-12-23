package com.hpu.timetable.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import top.yukonga.miuix.kmp.basic.NavigationBar
import top.yukonga.miuix.kmp.basic.NavigationBarDisplayMode
import top.yukonga.miuix.kmp.basic.NavigationBarItem

private data class Dest(val icon: ImageVector, val label: String)

private val DESTS = listOf(
    Dest(Icons.Filled.Home, "首页"),
    Dest(Icons.Filled.DateRange, "课表"),
    Dest(Icons.Filled.Person, "我的"),
)

/** Miuix 底部导航栏（HyperOS 风格，首页 / 课表 / 我的） */
@Composable
fun HpuNavBar(
    selected: Int,
    onSelect: (Int) -> Unit,
) {
    NavigationBar(mode = NavigationBarDisplayMode.IconWithSelectedLabel) {
        DESTS.forEachIndexed { index, dest ->
            NavigationBarItem(
                selected = index == selected,
                onClick = { onSelect(index) },
                icon = dest.icon,
                label = dest.label,
            )
        }
    }
}
