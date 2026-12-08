package com.hpu.timetable.data.lab

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 锁住实验平台的签名算法。期望值由 Python 的 hmac 独立算出，
 * 改坏密钥、消息拼接或大小写都会在这里红。
 *
 * 平台自己换密钥时这里不会红（任何单测都测不出），那种情况靠直连失败后的网页导入兜底。
 */
class LabSignTest {

    private val jwt =
        "eyJ0eXAiOiJKV1QiLCJhbGciOiJIUzI1NiJ9.eyJsb2dpbl91c2VyX2tleSI6InRlc3Qtb25seSJ9.c2lnbmF0dXJl"

    @Test
    fun 签名头与平台算法一致() {
        val headers = labSignHeaders(
            jwt = jwt,
            timestamp = "1796646576294",
            nonce = "4uw4bmmysnox5dfmpn49h",
            random = "1796646765528",
        )

        assertEquals(jwt, headers["Authorization"])
        assertEquals("1796646576294", headers["timestamp"])
        assertEquals("4uw4bmmysnox5dfmpn49h", headers["nonce"])
        assertEquals("1796646765528", headers["random"])
        assertEquals(
            "9D7AAF97945B8B42A006E651FB62385A6CDB8CC470A154B00DD9673E1D54CE4E",
            headers["zhxhsign"],
        )
        assertEquals(
            "4972c1cecb7b711b10ef5e51c481d604ae9c75a9ddb13b863de245e3fc60cd49" +
                "2a1fc8119842a7784fa6be74050b216eb4c3d6b11f30e1fcfb077b8c16804f54",
            headers["signature"],
        )
    }

    @Test
    fun 签名随时间戳和随机串变化() {
        val base = labSignHeaders(jwt, "1796646576294", "4uw4bmmysnox5dfmpn49h", "1796646765528")
        val other = labSignHeaders(jwt, "1796646576295", "4uw4bmmysnox5dfmpn49h", "1796646765528")

        assertEquals(base["zhxhsign"], other["zhxhsign"])
        assertEquals(false, base["signature"] == other["signature"])
    }
}
