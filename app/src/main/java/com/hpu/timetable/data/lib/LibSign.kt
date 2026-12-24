package com.hpu.timetable.data.lib

import java.util.Base64
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 图书馆 libseat 的请求签名，照 SPA 的 app.js 还原：
 * - hmacKey 是 AES-128-CBC 密文（key=server_date_time，iv=client_date_time）
 * - 签名消息 seat::<uuid>::<毫秒时间戳>::<METHOD>，HMAC-SHA256 后小写 hex
 * - 每次请求带 X-request-id / X-request-date / X-hmac-request-key 和 loginType
 */
object LibSign {
    private const val AES_KEY = "server_date_time"
    private const val AES_IV = "client_date_time"
    const val DEFAULT_HMAC_KEY = "cDf+jadFUWncEn536MXItw=="

    fun headers(
        method: String,
        hmacKey: String = DEFAULT_HMAC_KEY,
        requestId: String = UUID.randomUUID().toString(),
        dateMs: Long = System.currentTimeMillis(),
    ): Map<String, String> {
        val key = decryptHmacKey(hmacKey)
        val message = "seat::$requestId::$dateMs::" + method.uppercase(Locale.ROOT)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        val signature = mac.doFinal(message.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return mapOf(
            "X-request-id" to requestId,
            "X-request-date" to dateMs.toString(),
            "X-hmac-request-key" to signature,
            "loginType" to "MOBILE",
        )
    }

    private fun decryptHmacKey(cipherTextBase64: String): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        val key = SecretKeySpec(AES_KEY.toByteArray(Charsets.UTF_8), "AES")
        val iv = IvParameterSpec(AES_IV.toByteArray(Charsets.UTF_8))
        cipher.init(Cipher.DECRYPT_MODE, key, iv)
        return cipher.doFinal(Base64.getDecoder().decode(cipherTextBase64))
    }
}
