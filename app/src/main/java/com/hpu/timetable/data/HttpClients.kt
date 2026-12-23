package com.hpu.timetable.data

import java.net.Inet4Address
import java.net.InetAddress
import okhttp3.Dns

object HttpClients {
    /**
     * 手机在部分网络（如 5G 蜂窝）下会解析到不可达的校园网 IPv6 地址；
     * OkHttp 会按顺序逐个尝试路由，不像 curl 那样并发测速，于是先卡在 IPv6 上直到超时。
     * 这里只要有 IPv4 就只返回 IPv4，没有才回退到原列表。
     */
    private val preferIpv4Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            val v4 = all.filterIsInstance<Inet4Address>()
            return if (v4.isNotEmpty()) v4 else all
        }
    }

    val base: okhttp3.OkHttpClient by lazy {
        okhttp3.OkHttpClient.Builder().dns(preferIpv4Dns).build()
    }
}

/** 协程取消不应被转换成业务错误，更不应触发自动重登。 */
inline fun <T> catching(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: kotlinx.coroutines.CancellationException) {
    throw cancelled
} catch (error: Exception) {
    Result.failure(error)
}
