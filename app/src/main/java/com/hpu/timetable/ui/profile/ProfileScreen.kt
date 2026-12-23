package com.hpu.timetable.ui.profile

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hpu.timetable.data.Settings
import com.hpu.timetable.data.TimetableRepository
import com.hpu.timetable.ui.MiuixAlertDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.util.concurrent.TimeUnit

private const val PROFILE_MAX_EDGE = 1080
private const val PROFILE_MAX_PIXELS = 2_000_000

/** 「我的」页顶部横幅用的背景图：优先用户自己选的，否则用打包进来的默认图 */
fun profileBackgroundFile(ctx: android.content.Context) = File(ctx.filesDir, "profile_bg.jpg")

private fun readProfileBitmap(ctx: android.content.Context): android.graphics.Bitmap? = runCatching {
    val custom = profileBackgroundFile(ctx)
    if (custom.exists()) {
        android.graphics.BitmapFactory.decodeFile(custom.absolutePath)
    } else {
        ctx.assets.open("profile_bg.jpg").use { android.graphics.BitmapFactory.decodeStream(it) }
    }
}.getOrNull()

suspend fun saveProfileBackground(ctx: android.content.Context, uri: android.net.Uri) =
    withContext(Dispatchers.IO) {
        val source = File.createTempFile("profile-bg-source-", ".img", ctx.cacheDir)
        val output = File.createTempFile("profile-bg-output-", ".jpg", ctx.cacheDir)
        try {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                source.outputStream().use { outputStream -> input.copyTo(outputStream) }
            } ?: error("无法读取图片")

            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(source.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "图片格式不受支持" }

            var sample = 1
            while (
                maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > PROFILE_MAX_EDGE * 2 ||
                (bounds.outWidth.toLong() * bounds.outHeight.toLong()) /
                    (sample.toLong() * sample.toLong()) > PROFILE_MAX_PIXELS * 4L
            ) {
                sample *= 2
            }
            val decoded = android.graphics.BitmapFactory.decodeFile(
                source.absolutePath,
                android.graphics.BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: error("图片解码失败")

            val orientation = runCatching {
                android.media.ExifInterface(source.absolutePath).getAttributeInt(
                    android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL,
                )
            }.getOrDefault(android.media.ExifInterface.ORIENTATION_NORMAL)
            val oriented = applyExifOrientation(decoded, orientation)
            if (oriented !== decoded) decoded.recycle()

            val longest = maxOf(oriented.width, oriented.height)
            val scaled = if (longest > PROFILE_MAX_EDGE) {
                val ratio = PROFILE_MAX_EDGE.toFloat() / longest.toFloat()
                android.graphics.Bitmap.createScaledBitmap(
                    oriented,
                    (oriented.width * ratio).toInt().coerceAtLeast(1),
                    (oriented.height * ratio).toInt().coerceAtLeast(1),
                    true,
                ).also { if (it !== oriented) oriented.recycle() }
            } else oriented

            FileOutputStream(output).use { stream ->
                check(scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, stream)) {
                    "图片保存失败"
                }
            }
            if (!output.renameTo(profileBackgroundFile(ctx))) {
                Files.move(
                    output.toPath(),
                    profileBackgroundFile(ctx).toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
            if (!scaled.isRecycled) scaled.recycle()
        } finally {
            source.delete()
            output.delete()
        }
    }

private fun applyExifOrientation(
    bitmap: android.graphics.Bitmap,
    orientation: Int,
): android.graphics.Bitmap {
    val matrix = android.graphics.Matrix()
    when (orientation) {
        android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        android.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        android.media.ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        android.media.ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        android.media.ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-90f)
            matrix.postScale(-1f, 1f)
        }
        android.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return bitmap
    }
    return android.graphics.Bitmap.createBitmap(
        bitmap,
        0,
        0,
        bitmap.width,
        bitmap.height,
        matrix,
        true,
    )
}

@Composable
fun ProfileScreen(
    name: String,
    account: String,
    courseCount: Int,
    onSemesterChanged: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    refreshing: Boolean = false,
    quote: Quote? = null,
    onRefreshQuote: () -> Unit = {},
) {
    val c = MiuixTheme.colorScheme
    val ctx = LocalContext.current
    var editingStart by remember { mutableStateOf(false) }
    var startInput by remember { mutableStateOf(TimetableRepository.semesterStart.toString()) }
    val backgroundVersion = profileBackgroundFile(ctx).lastModified()
    val bg by produceState<android.graphics.Bitmap?>(
        initialValue = null,
        key1 = ctx,
        key2 = backgroundVersion,
    ) {
        value = withContext(Dispatchers.IO) { readProfileBitmap(ctx) }
    }
    val version = remember {
        runCatching {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }
    val background = bg

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .overScrollVertical()
            .statusBarsPadding(),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp, start = 12.dp, end = 12.dp),
    ) {
        item(key = "banner") {
            // 头像横幅：背景图 + 底部渐变遮罩，名字压在图上看得很清
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.surfaceContainer),
            ) {
                if (background != null) {
                    Image(
                        bitmap = background.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.45f to Color.Transparent,
                                1f to Color(0xD9000000),
                            )
                        ),
                )
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xE6FFFFFF)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            (name.ifBlank { account }).take(1).ifBlank { "?" },
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = c.primary,
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            name.ifBlank { "未登录" },
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (account.isBlank()) "学号未获取" else account,
                            fontSize = 12.sp,
                            color = Color(0xE6FFFFFF),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        item(key = "info") {
            Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                InfoRow("课程", "$courseCount 条")
                InfoRow("当前周次", "第 ${TimetableRepository.currentWeek()} 周")
                InfoRow(
                    "学期起点",
                    TimetableRepository.semesterStart.toString(),
                    onClick = {
                        startInput = TimetableRepository.semesterStart.toString()
                        editingStart = true
                    },
                )
                InfoRow("课表来源", "教务 + 实验平台")
            }
        }

        item(key = "refresh") {
            Button(
                onClick = onRefresh,
                enabled = !refreshing,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                if (refreshing) {
                    Text("更新中…", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                } else {
                    Text("更新课表", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        item(key = "settings") {
            Card(Modifier.fillMaxWidth()) {
                ArrowPreference(
                    title = "设置",
                    summary = "导入、通知、账号、背景图",
                    onClick = onOpenSettings,
                )
            }
        }

        item(key = "quote") {
            Column {
                SmallTitle(
                    text = "一言",
                    insideMargin = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                )
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.defaultColors(
                        color = c.surfaceContainer,
                        contentColor = c.onSurfaceContainer,
                    ),
                ) {
                    QuoteContent(quote, onRefreshQuote)
                }
            }
        }

        item(key = "version") {
            Text(
                "河理课表 " + version,
                fontSize = 11.sp,
                color = c.onBackgroundVariant,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                textAlign = TextAlign.Center,
            )
        }
    }

    if (editingStart) {
        MiuixAlertDialog(
            show = true,
            title = "学期第 1 周周一",
            summary = "格式 2026-08-31",
            confirmText = "保存",
            onConfirm = {
                runCatching {
                    val d = LocalDate.parse(startInput.trim())
                    require(d.dayOfWeek == java.time.DayOfWeek.MONDAY) { "请选择第 1 周的周一日期" }
                    Settings.setSemesterStart(ctx, d)
                    TimetableRepository.init(ctx)
                    editingStart = false
                    onSemesterChanged()
                }.onFailure {
                    android.widget.Toast.makeText(ctx,
                        if (it is java.time.format.DateTimeParseException) "请输入有效日期，例如 2026-08-31" else it.message ?: "日期保存失败",
                        android.widget.Toast.LENGTH_SHORT).show()
                }
            },
            onDismissRequest = { editingStart = false },
        ) {
            TextField(
                value = startInput,
                onValueChange = { startInput = it },
                label = "日期",
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String, onClick: (() -> Unit)? = null) {
    val c = MiuixTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 14.sp, color = c.onSurfaceVariantSummary)
        Spacer(Modifier.weight(1f))
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.onSurface)
        if (onClick != null) {
            Text(" ›", fontSize = 14.sp, color = c.onSurfaceVariantSummary)
        }
    }
}

/** 一条一言：正文 + 出处 + 作者 */
data class Quote(val text: String, val from: String = "", val who: String = "")

private val LOCAL_QUOTES = listOf(
    Quote("人生如逆旅，我亦是行人。", "临江仙·送钱穆父", "苏轼"),
    Quote("凡是过往，皆为序章。", "暴风雨", "莎士比亚"),
    Quote("路漫漫其修远兮，吾将上下而求索。", "离骚", "屈原"),
    Quote("Slow is smooth, smooth is fast.", "", ""),
    Quote("不要因为走得太远，而忘记为什么出发。", "", ""),
)

private val HITOKOTO_CLIENT: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()
}

suspend fun fetchHitokoto(): Quote = withContext(Dispatchers.IO) {
    runCatching {
        val client = HITOKOTO_CLIENT
        val req = Request.Builder()
            .url("https://v1.hitokoto.cn/?max_length=30")
            .header("Accept", "application/json")
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) return@use null
            val o = org.json.JSONObject(body)
            val text = o.optString("hitokoto").trim()
            if (text.isBlank()) return@use null
            Quote(
                text = text,
                from = o.optString("from").trim(),
                who = o.optString("from_who").trim().takeIf { it != "null" }.orEmpty(),
            )
        }
    }.getOrNull() ?: LOCAL_QUOTES.random()
}

/** 一言卡片内容：正文 + 出处 */
@Composable
private fun QuoteContent(quote: Quote?, onRefresh: () -> Unit) {
    val c = MiuixTheme.colorScheme
    Row(verticalAlignment = Alignment.Top) {
        Text(
            "“",
            fontSize = 26.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.Bold,
            color = c.primary.copy(alpha = 0.35f),
        )
        Spacer(Modifier.width(6.dp))
        val quoteColor = c.primary.copy(alpha = 0.35f)
        val title = buildAnnotatedString {
            append(quote?.text ?: "正在加载…")
            withStyle(
                SpanStyle(
                    color = quoteColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                )
            ) { append("”") }
        }
        Text(
            title,
            fontSize = 15.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.Medium,
            color = c.onSurfaceContainer,
            modifier = Modifier.weight(1f).padding(top = 4.dp),
        )
    }
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        val source = buildString {
            val from = quote?.from.orEmpty()
            val who = quote?.who.orEmpty()
            if (from.isNotBlank()) append("《").append(from).append("》")
            if (who.isNotBlank()) {
                if (isNotEmpty()) append(" ")
                append(who)
            }
            if (isEmpty()) append("一言")
        }
        Text(
            "—— " + source,
            fontSize = 11.sp,
            color = c.onSurfaceContainer.copy(alpha = 0.6f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 18.dp),
        )
        Text(
            "↻",
            fontSize = 15.sp,
            color = c.primary.copy(alpha = 0.55f),
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onRefresh)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}
