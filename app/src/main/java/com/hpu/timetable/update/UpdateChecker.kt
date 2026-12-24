package com.hpu.timetable.update

import android.content.Context
import com.hpu.timetable.BuildConfig
import com.hpu.timetable.data.HttpClients
import com.hpu.timetable.data.catching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    /** 去掉 v 前缀的版本号，如 2.2.0-dev.1 */
    val version: String,
    val title: String,
    val notes: String,
    /** 优先是 Release 里 .apk 资产的下载地址，没有资产时回退发行页 */
    val url: String,
    val prerelease: Boolean,
    /** GitHub 资产声明的字节数；未知为 0 */
    val size: Long = 0L,
    /** GitHub 资产声明的 SHA-256（小写 hex）；旧资产可能没有 */
    val sha256: String? = null,
)

/**
 * 检查更新：只请求 GitHub 公开 Releases 接口，不携带任何本地数据。
 * 正式包只看正式发行版；开发包（DEV_OPTIONS）连预发行版一起看。
 */
object UpdateChecker {
    private const val API =
        "https://api.github.com/repos/ZYH-officials/HpuPocket/releases?per_page=30"

    /** 检查更新是用户手动点的，不能让一个挂住的连接无限等 */
    private val client: OkHttpClient by lazy {
        HttpClients.base.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    fun currentVersion(): String = BuildConfig.VERSION_NAME

    /** 有更新才返回非 null；网络失败返回 failure */
    suspend fun check(@Suppress("UNUSED_PARAMETER") ctx: Context): Result<UpdateInfo?> =
        withContext(Dispatchers.IO) {
            catching {
                val request = Request.Builder()
                    .url(API)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "HpuPocket/" + currentVersion())
                    .build()
                val body = client.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        val apiMessage = runCatching {
                            JSONObject(resp.peekBody(4096).string()).optString("message")
                        }.getOrNull().orEmpty()
                        val limited = resp.code == 403 || resp.code == 429
                        error(
                            when {
                                limited && (resp.header("X-RateLimit-Remaining") == "0" ||
                                    apiMessage.contains("rate limit", ignoreCase = true)) ->
                                    "GitHub API 请求次数已用完，请稍后再试"
                                limited -> "GitHub 拒绝了请求（" + resp.code + "），请稍后再试"
                                else -> "GitHub 返回 " + resp.code
                            }
                        )
                    }
                    resp.body?.string() ?: ""
                }
                val arr = JSONArray(body)
                var best: UpdateInfo? = null
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    if (o.optBoolean("draft")) continue
                    val pre = o.optBoolean("prerelease")
                    if (pre && !BuildConfig.DEV_OPTIONS) continue
                    val tag = o.optString("tag_name").removePrefix("v")
                    if (tag.isBlank()) continue
                    if (best == null || compareVersions(tag, best.version) > 0) {
                        // 优先找与 tag 同名的 APK（同一 Release 里可能有多个资产），否则取第一个 .apk；
                        // 没有资产时回退发行页。size / digest 取自 GitHub 的资产元数据，用来校验下载结果。
                        var url = o.optString("html_url")
                        var size = 0L
                        var sha256: String? = null
                        pickApkAsset(o.optJSONArray("assets"), tag)?.let { asset ->
                            val dl = asset.optString("browser_download_url")
                            if (dl.isNotBlank()) {
                                url = dl
                                size = asset.optLong("size", 0L).coerceAtLeast(0L)
                                sha256 = normalizeSha256Digest(asset.optString("digest"))
                            }
                        }
                        best = UpdateInfo(
                            version = tag,
                            title = o.optString("name").ifBlank { tag },
                            notes = o.optString("body"),
                            url = url,
                            prerelease = pre,
                            size = size,
                            sha256 = sha256,
                        )
                    }
                }
                val newest = best
                if (newest != null && compareVersions(newest.version, currentVersion()) > 0) {
                    newest
                } else {
                    null
                }
            }
        }

    /** 同版本 tag 同名的 APK 优先，其次名字里带 tag 的，最后第一个可下载的 .apk */
    private fun pickApkAsset(assets: JSONArray?, tag: String): JSONObject? {
        if (assets == null) return null
        var best: JSONObject? = null
        var bestScore = -1
        for (j in 0 until assets.length()) {
            val a = assets.getJSONObject(j)
            val name = a.optString("name")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            if (a.optString("browser_download_url").isBlank()) continue
            val score = when {
                name.equals("HpuPocket-$tag.apk", ignoreCase = true) -> 3
                name.contains(tag, ignoreCase = true) -> 2
                else -> 1
            }
            if (score > bestScore) {
                best = a
                bestScore = score
            }
        }
        return best
    }

    /** 语义化版本比较：数字段逐位比，无预发行后缀 > 有后缀，后缀按 . 分段比较 */
    fun compareVersions(a: String, b: String): Int {
        fun parse(v: String): Pair<List<Int>, List<String>> {
            val raw = v.trim().removePrefix("v").removePrefix("V")
            val core = raw.substringBefore('-')
            val pre = raw.substringAfter('-', "")
            val nums = core.split('.').map { part ->
                part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
            }
            return nums to if (pre.isBlank()) emptyList() else pre.split('.')
        }

        val (na, pa) = parse(a)
        val (nb, pb) = parse(b)
        for (i in 0 until maxOf(na.size, nb.size)) {
            val x = na.getOrElse(i) { 0 }
            val y = nb.getOrElse(i) { 0 }
            if (x != y) return x.compareTo(y)
        }
        // 2.2.0 > 2.2.0-dev.1
        if (pa.isEmpty() && pb.isEmpty()) return 0
        if (pa.isEmpty()) return 1
        if (pb.isEmpty()) return -1
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrNull(i) ?: return -1
            val y = pb.getOrNull(i) ?: return 1
            val xn = x.toIntOrNull()
            val yn = y.toIntOrNull()
            val cmp = when {
                xn != null && yn != null -> xn.compareTo(yn)
                xn != null -> -1 // 数字标识 < 字母标识
                yn != null -> 1
                else -> x.compareTo(y)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }
}

/**
 * 解析 GitHub 资产摘要。目前只会返回 SHA-256：
 * "sha256:<64 位 hex>"（2025-06 起 GitHub 自动生成），也兼容纯 64 位 hex。
 * 其它算法或格式一律当作“没有摘要”，调用方仍需做 APK 签名校验。
 */
internal fun normalizeSha256Digest(raw: String?): String? {
    val value = raw?.trim()?.lowercase().orEmpty()
    if (value.isEmpty()) return null
    val hex = if (value.startsWith("sha256:")) value.removePrefix("sha256:") else value
    return hex.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
}
