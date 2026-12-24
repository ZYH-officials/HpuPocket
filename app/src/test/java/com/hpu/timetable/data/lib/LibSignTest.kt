package com.hpu.timetable.data.lib

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 锁住图书馆 libseat 的签名算法。期望值由 Node 的 crypto 独立算出，
 * 改坏 AES 密钥/IV、消息拼接或大小写都会在这里红。
 */
class LibSignTest {

    private val id = "11111111-2222-4333-8444-555555555555"
    private val date = 1796646576294L

    @Test
    fun 签名头与SPA算法一致() {
        val headers = LibSign.headers("get", requestId = id, dateMs = date)

        assertEquals(id, headers["X-request-id"])
        assertEquals("1796646576294", headers["X-request-date"])
        assertEquals("MOBILE", headers["loginType"])
        assertEquals(
            "fe1b15529387d344438998a42a513eab67b1413a8c2c54084e2ab7bb2f672ab6",
            headers["X-hmac-request-key"],
        )
    }

    @Test
    fun 方法参与签名且为大写() {
        val post = LibSign.headers("POST", requestId = id, dateMs = date)
        assertEquals(
            "c8d2c78eb096f6ee15c41dc274a6641ae9a0bb2997a422a01532837defa17bcb",
            post["X-hmac-request-key"],
        )
        val lower = LibSign.headers("post", requestId = id, dateMs = date)
        assertEquals(post["X-hmac-request-key"], lower["X-hmac-request-key"])
        assertNotEquals(
            LibSign.headers("GET", requestId = id, dateMs = date)["X-hmac-request-key"],
            post["X-hmac-request-key"],
        )
    }
}
