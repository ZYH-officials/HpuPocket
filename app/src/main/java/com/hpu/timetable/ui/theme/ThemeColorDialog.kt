package com.hpu.timetable.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.materialkolor.ktx.themeColorOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 预设主题色种子，取色后用 M3 算法定生成整套配色 */
val SEED_PRESETS: List<Pair<Int, String>> = listOf(
    0xFF6750A4.toInt() to "紫",
    0xFF1B6EF3.toInt() to "蓝",
    0xFF00897B.toInt() to "青绿",
    0xFF2E7D32.toInt() to "绿",
    0xFFF9A825.toInt() to "黄",
    0xFFEF6C00.toInt() to "橙",
    0xFFD81B60.toInt() to "玫红",
    0xFF546E7A.toInt() to "蓝灰",
)

private const val QUANTIZE_SIZE = 128

/** 色彩浓度档位，对应 M3 取色算法的 PaletteStyle */
private val STYLES = listOf(
    "tonalSpot" to "柔和",
    "vibrant" to "鲜明",
    "expressive" to "活泼",
)

/** 主题色选择：跟随系统 / 预设色板 / 自由取色 / 从图片取色 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeColorDialog(
    seed: Int?,
    style: String,
    onPick: (Int?) -> Unit,
    onStyleChange: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pickingCustom by remember { mutableStateOf(false) }
    var extracting by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        extracting = false
        if (uri != null) {
            scope.launch {
                val argb = withContext(Dispatchers.IO) { seedFromImage(ctx, uri) }
                if (argb != null) onPick(argb) else toast(ctx, "这张图里没找到合适的颜色")
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("主题色") },
        text = {
            Column {
                Text(
                    "选一个颜色，整套界面按 Material 3 配色算法重新生成。",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SystemSwatch(selected = seed == null) { onPick(null) }
                    SEED_PRESETS.forEach { (argb, name) ->
                        Swatch(argb = argb, name = name, selected = seed == argb) { onPick(argb) }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    "色彩浓度",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    STYLES.forEach { (key, label) ->
                        FilterChip(
                            selected = style == key,
                            onClick = { onStyleChange(key) },
                            label = { Text(label, fontSize = 13.sp) },
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { pickingCustom = true }) {
                        Text("自由取色", fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            extracting = true
                            imagePicker.launch("image/*")
                        },
                        enabled = !extracting,
                    ) {
                        Text(if (extracting) "取色中…" else "从图片取色", fontSize = 13.sp)
                    }
                }
                seed?.let {
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(20.dp).clip(CircleShape).background(Color(it)),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(hexOf(it), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )

    if (pickingCustom) {
        ColorPickerDialog(
            initial = seed ?: SEED_PRESETS.first().first,
            onDismiss = { pickingCustom = false },
            onConfirm = {
                pickingCustom = false
                onPick(it)
            },
        )
    }
}

@Composable
private fun SystemSwatch(selected: Boolean, onClick: () -> Unit) {
    val desc = "跟随系统"
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary,
                        MaterialTheme.colorScheme.tertiary,
                    )
                )
            )
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.outlineVariant,
                shape = CircleShape,
            )
            .selectable(selected = selected, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun Swatch(argb: Int, name: String, selected: Boolean, onClick: () -> Unit) {
    val color = Color(argb)
    val desc = name
    Box(
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(color)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.outlineVariant,
                shape = CircleShape,
            )
            .selectable(selected = selected, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = if (color.luminance() < 0.5f) Color.White else Color.Black,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

internal fun hexOf(argb: Int): String =
    "#" + (argb and 0xFFFFFF).toString(16).uppercase().padStart(6, '0')

/** 从图片里取一个适合做主题色的种子（Celebi 量化 + Score 评分，和莫奈同源） */
private fun seedFromImage(ctx: Context, uri: Uri): Int? = runCatching {
    val src = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        ?: return null
    val longest = maxOf(src.width, src.height)
    val scale = if (longest > 0) (QUANTIZE_SIZE.toFloat() / longest).coerceAtMost(1f) else 1f
    val bmp = if (scale < 1f) {
        Bitmap.createScaledBitmap(
            src,
            (src.width * scale).toInt().coerceAtLeast(1),
            (src.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    } else src
    val seed = bmp.asImageBitmap().themeColorOrNull()?.toArgb()
    if (bmp !== src) bmp.recycle()
    src.recycle()
    seed
}.getOrNull()

private fun toast(ctx: Context, msg: String) {
    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
}
