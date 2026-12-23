package com.hpu.timetable.data.lab

import com.hpu.timetable.data.catching
import com.hpu.timetable.data.auth.PersistCookieJar
import com.hpu.timetable.data.auth.SessionExpiredException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 实验平台（sj.hpu.edu.cn）直接取课表，不再依赖 WebView 注入。
 *
 * 2026-11-09 在电脑上用设备 cookie 跑通的链路：
 *   1. GET  http://sj.hpu.edu.cn/hpu/
 *      带着 CAS 的 cookie 会一路 302 到 http://sj.hpu.edu.cn/#/common/cas?id=<JWT>。
 *      前端源码里就是 `zxStorage.setItem("key1", $route.query.id)`，
 *      所以 URL 上这个 id 本身就是 Authorization 令牌，不需要再换票。
 *   2. POST http://sj.hpu.edu.cn/config/sys/cas/login
 *      带上 JWT 换平台自己的会话信息，响应里的 cts 是平台应用层时钟。
 *      课表接口的 timestamp 必须落在这个时钟 ±1 秒内，见 [fetchClockOffset]。
 *   3. POST http://sj.hpu.edu.cn/teach/teach/stuTime/listStuYearterm
 *      teach 出现两次是前端拦截器给首段模块名又补了一次前缀的结果，
 *      少一层（/teach/stuTime/...）直接 404。
 *   4. 必须带齐 6 个头：Authorization / zhxhsign / timestamp / nonce / signature / random。
 *      缺 random 或签名错，一律回「接口未经验证,请联系管理员!」。
 *      MenuId / currentRoutePath / Origin / Referer / Cookie 都不校验。
 *
 * 返回体就是 WebView 里 hook 到的同一份 JSON（result -> "大节_星期" -> 数组），
 * 所以 [LabParser] 的解析、按周展开、合并、补地点全部照旧。
 */
class LabClient(private val cookieJar: PersistCookieJar) {

    private val client: OkHttpClient = com.hpu.timetable.data.HttpClients.base.newBuilder()
        .cookieJar(cookieJar)
        .followRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    /** 拿 JWT。会话过期时这里会落到 CAS 登录页，抛出去让 SessionGate 重登再重试 */
    private fun fetchJwt(): String {
        val resp = client.newCall(
            Request.Builder().url(SSO_ENTRY).header("User-Agent", ua).build()
        ).execute()
        val finalUrl = resp.request.url.toString()
        resp.close()
        // 只记落地页的主机与路径，绝不记令牌本身
        com.hpu.timetable.AppLog.event(
            "lab",
            "取令牌 host=" + resp.request.url.host + " path=" + resp.request.url.encodedPath +
                " hasId=" + finalUrl.contains("id="),
        )
        if (finalUrl.contains("uia.hpu.edu.cn/cas/login")) throw SessionExpiredException()
        val jwt = finalUrl.substringAfter("id=", "").substringBefore("&")
        if (jwt.isBlank()) {
            error("实验平台没给出会话令牌（落地页：" + finalUrl.take(100) + "）")
        }
        return jwt
    }

    /**
     * 平台应用层时钟相对本机的偏移（毫秒）。
     *
     * 后端校验 timestamp 用的是它自己的应用时钟，这个时钟比 HTTP Date 头慢约 190 秒，
     * 而且只认 ±1 秒。浏览器里靠登录响应里的 cts 算 tdf 补偿（tdf = cts - Date.now()），
     * 直接用本机时间会稳定地拿到 500「非法请求，无权访问!」。
     *
     * cts 是服务端生成响应那一刻的时钟，取请求发出与响应到达的中点做基准，
     * 这样偏移里不含单向延迟。
     */
    private fun fetchClockOffset(jwt: String): Long {
        val start = System.currentTimeMillis()
        val text = client.newCall(
            Request.Builder().url(CAS_LOGIN)
                .post(ByteArray(0).toRequestBody(null))
                .header("Authorization", jwt)
                .header("User-Agent", ua)
                .build()
        ).execute().use { it.body?.string().orEmpty() }
        val mid = (start + System.currentTimeMillis()) / 2

        val json = catching { JSONObject(text) }.getOrNull()
            ?: error("实验平台登录接口返回的不是 JSON：" + text.take(100))
        if (json.optInt("code", 0) != 200) throw SessionExpiredException()
        val cts = json.optString("cts").toLongOrNull()
            ?: error("实验平台没给出服务器时间")
        val offset = cts - mid
        com.hpu.timetable.AppLog.event("lab", "应用时钟偏移=" + offset + "ms")
        return offset
    }

    suspend fun fetchTimetable(): Result<String> = withContext(Dispatchers.IO) {
        catching {
            val jwt = fetchJwt()
            val clockOffset = fetchClockOffset(jwt)
            val builder = Request.Builder()
                .url(TIMETABLE_API)
                .post("{}".toRequestBody(JSON))
                .header("User-Agent", ua)
            signHeaders(jwt, clockOffset).forEach { (k, v) -> builder.header(k, v) }

            val body = client.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    // 状态码说明不了原因，响应体要落盘（release 也写），否则下次只能靠猜
                    com.hpu.timetable.AppLog.event(
                        "lab",
                        "listStuYearterm HTTP " + resp.code + " ct=" +
                            (resp.header("Content-Type") ?: "-") + " body=" + text.take(300),
                    )
                    val msg = catching { JSONObject(text).optString("msg") }
                        .getOrNull()?.takeIf { it.isNotBlank() }
                    error("实验平台 HTTP " + resp.code + (if (msg != null) "：" + msg else ""))
                }
                text
            }
            com.hpu.timetable.AppLog.event("lab", "listStuYearterm ok len=" + body.length)
            com.hpu.timetable.AppLog.d(
                "HPU_LAB",
                "listStuYearterm len=" + body.length + " head=" + body.take(120),
            )

            val json = catching { JSONObject(body) }.getOrNull()
                ?: error("实验平台返回的不是 JSON")
            val code = json.optInt("code", 0)
            if (code != 200) {
                error("实验平台返回：" + json.optString("msg").ifBlank { "code=" + code })
            }
            val result = json.optJSONObject("result") ?: error("实验平台没有返回课表数据")
            if (result.length() == 0) error("实验平台课表是空的")
            body
        }
    }

    /**
     * timestamp 要用平台自己的应用时钟（见 [fetchClockOffset]）；random 后端只要求存在，不校验取值。
     */
    private fun signHeaders(jwt: String, clockOffset: Long): Map<String, String> {
        val now = System.currentTimeMillis()
        return labSignHeaders(
            jwt,
            timestamp = (now + clockOffset).toString(),
            nonce = randomToken() + randomToken(),
            random = now.toString(),
        )
    }

    /** 前端是 Math.random().toString(36).substring(2,15)，等价于 13 位小写字母数字 */
    private fun randomToken(): String {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        val sb = StringBuilder(13)
        repeat(13) { sb.append(chars[rnd.nextInt(chars.length)]) }
        return sb.toString()
    }

    private companion object {
        const val SSO_ENTRY = "http://sj.hpu.edu.cn/hpu/"
        const val CAS_LOGIN = "http://sj.hpu.edu.cn/config/sys/cas/login"
        const val TIMETABLE_API = "http://sj.hpu.edu.cn/teach/teach/stuTime/listStuYearterm"

        val JSON = "application/json;charset=UTF-8".toMediaType()
        val rnd = java.util.Random()
    }
}

/** 前端 bundle 里的硬编码密钥；学校升级平台可能会换，换了就退回 WebView 导入 */
private const val ZHXH_KEY = "zhxintd201020301"
private const val SIG_KEY = "zxtd_256-bit-secret-key-2025-8-7"

/**
 * 签名头。算法来自前端 bundle（密钥就硬编码在里面）：
 *   zhxhsign = HMAC-SHA256("Authorization=" + JWT, ZHXH_KEY).hex.upper()
 *   signature = HMAC-SHA512(timestamp + "-" + nonce, SIG_KEY).hex
 *
 * 单独拎出来是为了能被单测锁住（LabSignTest），改坏算法或密钥会立刻红。
 */
internal fun labSignHeaders(
    jwt: String,
    timestamp: String,
    nonce: String,
    random: String,
): Map<String, String> = mapOf(
    "Authorization" to jwt,
    "zhxhsign" to hmacHex("HmacSHA256", ZHXH_KEY, "Authorization=" + jwt).uppercase(),
    "timestamp" to timestamp,
    "nonce" to nonce,
    "random" to random,
    "signature" to hmacHex("HmacSHA512", SIG_KEY, timestamp + "-" + nonce),
)

private fun hmacHex(algo: String, key: String, data: String): String {
    val mac = Mac.getInstance(algo)
    mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), algo))
    return mac.doFinal(data.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
}
