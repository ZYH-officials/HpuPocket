package com.hpu.timetable.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Messages
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

private const val REPO_URL = "https://github.com/ZYH-officials/HpuPocket"
private const val RELEASES_URL = "https://github.com/ZYH-officials/HpuPocket/releases"
private const val ISSUES_URL = "https://github.com/ZYH-officials/HpuPocket/issues"
private const val LICENSE_URL = "https://github.com/ZYH-officials/HpuPocket/blob/main/LICENSE"
private const val ZZUPOCKET_URL = "https://github.com/3beuml/ZZUPocket"

private const val HERO_SPACER_KEY = "aboutHeroSpacer"
private val HERO_EXTRA_TOP = 40.dp
private val HERO_TOP_BAR_BUDGET = 52.dp
private val HERO_SCROLL_BUDGET = 126.dp
private val SETTINGS_ITEM_MARGIN = PaddingValues(horizontal = 18.dp, vertical = 14.dp)

/** 读桌面启动图标（自适应图标也能画出来），失败则不显示图标 */
private fun loadAppIcon(ctx: android.content.Context): ImageBitmap? = runCatching {
    val drawable = ctx.packageManager.getApplicationIcon(ctx.packageName)
    val size = 192
    val w = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else size
    val h = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else size
    val bitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    drawable.setBounds(0, 0, w, h)
    drawable.draw(android.graphics.Canvas(bitmap))
    bitmap.asImageBitmap()
}.getOrNull()

/**
 * 关于页，版式照 HuaweiPods AboutPage：
 * OS3 流动色彩背景 + 居中固定 Hero（图标/应用名/版本）+ 分组卡片；内容上滚时 Hero 淡出、顶栏标题浮现。
 */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val surface = MiuixTheme.colorScheme.surface
    val darkTheme = isSystemInDarkTheme()
    val density = LocalDensity.current
    val version = remember {
        runCatching {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }
    val icon = remember { loadAppIcon(ctx) }
    var heroHeight by remember { mutableStateOf(280.dp) }
    val listState = rememberLazyListState()
    val topAppBarScrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
    val scrollProgress by remember(listState) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                val spacer = listState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.key == HERO_SPACER_KEY }
                val budget = spacer?.size?.toFloat()
                    ?: with(density) { heroSpacerHeight(heroHeight).toPx() }
                (listState.firstVisibleItemScrollOffset / budget).coerceIn(0f, 1f)
            }
        }
    }
    val collapsed by remember { derivedStateOf { scrollProgress >= 0.98f } }
    BackHandler { onBack() }

    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = "关于",
                scrollBehavior = topAppBarScrollBehavior,
                color = if (collapsed) surface else Color.Transparent,
                titleColor = MiuixTheme.colorScheme.onSurface.copy(
                    alpha = ((scrollProgress - 0.35f) / 0.65f).coerceIn(0f, 1f),
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = rememberSymbolPainter(MiuixIcons.Symbol.Back),
                            contentDescription = "返回",
                        )
                    }
                },
            )
        },
    ) { scaffoldPadding ->
        val contentTopPadding = scaffoldPadding.calculateTopPadding()
        val bottomPadding = scaffoldPadding.calculateBottomPadding()
        Os3BackgroundEffect(
            dynamicBackground = !listState.isScrollInProgress,
            modifier = Modifier.fillMaxSize(),
            isFullSize = true,
            isDarkTheme = darkTheme,
            alpha = { 1f - scrollProgress },
        ) {
            AboutHero(
                icon = icon,
                version = version,
                scrollProgress = scrollProgress,
                contentTopPadding = contentTopPadding,
                onHeightChanged = { measured -> heroHeight = measured },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(),
            )
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .overScrollVertical()
                    .nestedScroll(topAppBarScrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = contentTopPadding,
                    end = 16.dp,
                    bottom = bottomPadding + 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = HERO_SPACER_KEY) {
                    Spacer(Modifier.height(heroSpacerHeight(heroHeight)))
                }
                item(key = "aboutProject") {
                    Column {
                        AboutSectionTitle("项目")
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.defaultColors(),
                        ) {
                            AboutLinkRow(
                                title = "GitHub 仓库",
                                summary = "ZYH-officials/HpuPocket",
                                icon = MiuixIcons.Symbol.Info,
                                trailingIcon = MiuixIcons.Symbol.Link,
                                onClick = { uriHandler.openUri(REPO_URL) },
                            )
                            AboutLinkRow(
                                title = "下载与更新",
                                summary = "在 GitHub Releases 获取新版本",
                                icon = MiuixIcons.Symbol.Refresh,
                                trailingIcon = MiuixIcons.Symbol.Link,
                                onClick = { uriHandler.openUri(RELEASES_URL) },
                            )
                            AboutLinkRow(
                                title = "问题反馈",
                                summary = "在 GitHub Issues 报告问题",
                                icon = MiuixIcons.Symbol.Messages,
                                trailingIcon = MiuixIcons.Symbol.Link,
                                onClick = { uriHandler.openUri(ISSUES_URL) },
                            )
                            AboutLinkRow(
                                title = "开源协议",
                                summary = "MIT License",
                                icon = MiuixIcons.Symbol.Info,
                                trailingIcon = MiuixIcons.Symbol.Link,
                                onClick = { uriHandler.openUri(LICENSE_URL) },
                            )
                        }
                    }
                }
                item(key = "aboutPrivacy") {
                    Column {
                        AboutSectionTitle("数据与隐私")
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.defaultColors(),
                        ) {
                            BulletList(
                                listOf(
                                    "密码经系统 Keystore 加密，只存本机；可在登录页关闭记住密码",
                                    "课表、成绩等缓存只存本机，没有自建服务器，不上传任何数据",
                                    "退出登录清会话与缓存，卸载即全清",
                                    "只读查询，不代替你提交任何操作",
                                ),
                            )
                        }
                    }
                }
                item(key = "aboutSource") {
                    Column {
                        AboutSectionTitle("数据从哪来")
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.defaultColors(),
                        ) {
                            BulletList(
                                listOf(
                                    "教务系统：课表、考试、成绩、空闲教室",
                                    "实验平台：实验课表与上课地点，支持网页导入兜底",
                                    "图书馆座位系统（seatlib.hpu.edu.cn）：空闲座位与预约记录，只读查询",
                                    "作业平台 smartestu.cn（第三方）：待交作业，账号单独填写",
                                    "一言 hitokoto.cn：首页短句，失败时用内置句",
                                ),
                            )
                        }
                    }
                }
                item(key = "aboutThanks") {
                    Column {
                        AboutSectionTitle("致谢")
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.defaultColors(),
                        ) {
                            AboutLinkRow(
                                title = "ZZUPocket",
                                summary = "协议与架构思路参考（MIT）",
                                icon = MiuixIcons.Symbol.Link,
                                trailingIcon = MiuixIcons.Symbol.Link,
                                onClick = { uriHandler.openUri(ZZUPOCKET_URL) },
                            )
                            BulletList(
                                listOf(
                                    "桌面小组件视觉参考拾光课程表",
                                    "关于页版式与背景动效参考 HuaweiPods（Apache-2.0）",
                                    "构建于 Jetpack Compose、Miuix、OkHttp",
                                ),
                            )
                        }
                    }
                }
                item(key = "aboutFooter") {
                    Text(
                        "把学校分散的网页系统，装进一个原生课表 App\nMIT 协议开源 · 数据以教务系统为准",
                        fontSize = 11.sp,
                        lineHeight = 18.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutHero(
    icon: ImageBitmap?,
    version: String,
    scrollProgress: Float,
    contentTopPadding: Dp,
    onHeightChanged: (Dp) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    Column(
        modifier = modifier
            .padding(top = contentTopPadding + HERO_EXTRA_TOP + HERO_TOP_BAR_BUDGET)
            .onSizeChanged { size ->
                with(density) { onHeightChanged(size.height.toDp()) }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        icon?.let {
            Image(
                bitmap = it,
                contentDescription = "应用图标",
                modifier = Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .graphicsLayer {
                        val progress = ((scrollProgress - 0.35f) / 0.15f).coerceIn(0f, 1f)
                        alpha = 1f - progress
                        scaleX = 1f - progress * 0.05f
                        scaleY = 1f - progress * 0.05f
                    },
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "河理课表",
            fontSize = 30.sp,
            lineHeight = 40.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
            modifier = Modifier.graphicsLayer {
                val progress = ((scrollProgress - 0.20f) / 0.15f).coerceIn(0f, 1f)
                alpha = 1f - progress
                scaleX = 1f - progress * 0.05f
                scaleY = 1f - progress * 0.05f
            },
        )
        Spacer(Modifier.height(5.dp))
        if (version.isNotBlank()) {
            Text(
                text = "v$version",
                modifier = Modifier.graphicsLayer {
                    val progress = ((scrollProgress - 0.05f) / 0.15f).coerceIn(0f, 1f)
                    alpha = 1f - progress
                    scaleX = 1f - progress * 0.05f
                    scaleY = 1f - progress * 0.05f
                },
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
private fun AboutSectionTitle(text: String) {
    SmallTitle(
        text = text,
        modifier = Modifier.padding(top = 4.dp),
        insideMargin = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
    )
}

@Composable
private fun AboutLinkRow(
    title: String,
    summary: String? = null,
    icon: VariableSymbol,
    onClick: () -> Unit,
    trailingIcon: VariableSymbol = MiuixIcons.Symbol.ChevronForward,
) {
    BasicComponent(
        title = title,
        summary = summary,
        startAction = {
            Icon(
                painter = rememberSymbolPainter(icon),
                contentDescription = null,
                modifier = Modifier
                    .padding(end = 16.dp)
                    .size(22.dp),
                tint = MiuixTheme.colorScheme.onBackground,
            )
        },
        endActions = {
            Icon(
                painter = rememberSymbolPainter(trailingIcon),
                contentDescription = null,
                modifier = if (trailingIcon == MiuixIcons.Symbol.ChevronForward) {
                    Modifier
                } else {
                    Modifier.padding(end = 8.dp).size(22.dp)
                },
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        },
        insideMargin = SETTINGS_ITEM_MARGIN,
        onClick = onClick,
    )
}

@Composable
private fun BulletList(items: List<String>) {
    val c = MiuixTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
        items.forEach { text ->
            Text(
                "· $text",
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = c.onSurfaceVariantSummary,
                modifier = Modifier.padding(vertical = 3.dp),
            )
        }
    }
}

private fun heroSpacerHeight(heroHeight: Dp): Dp =
    heroHeight + HERO_TOP_BAR_BUDGET + HERO_EXTRA_TOP + HERO_SCROLL_BUDGET
