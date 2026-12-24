package com.hpu.timetable.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 更新功能的纯逻辑回归：摘要解析、镜像候选顺序、断点响应解析、版本比较。
 * 真机下载/安装链路由 release 构建和人工走查覆盖。
 */
class UpdateLogicTest {

    private val asset =
        "https://github.com/ZYH-officials/HpuPocket/releases/download/v3.2.1/HpuPocket-3.2.1.apk"

    @Test
    fun 版本比较遵守预发行规则() {
        assertTrue(UpdateChecker.compareVersions("3.2.1", "3.2.1-dev.2") > 0)
        assertTrue(UpdateChecker.compareVersions("3.2.1-dev.2", "3.2.1-dev.1") > 0)
        assertTrue(UpdateChecker.compareVersions("3.2.1-dev.10", "3.2.1-dev.2") > 0)
        assertTrue(UpdateChecker.compareVersions("3.2.1", "3.2.0") > 0)
        assertEquals(0, UpdateChecker.compareVersions("v3.2.1", "3.2.1"))
        assertTrue(UpdateChecker.compareVersions("3.2.1-rc.1", "3.2.1-dev.1") > 0)
        assertTrue(UpdateChecker.compareVersions("3.2.1-alpha", "3.2.1-1") > 0)
    }

    @Test
    fun 只接受合法的sha256摘要() {
        val hex = "0123456789abcdef".repeat(4)
        assertEquals(hex, normalizeSha256Digest("sha256:$hex"))
        assertEquals(hex, normalizeSha256Digest("sha256:" + hex.uppercase()))
        assertEquals(hex, normalizeSha256Digest(hex))
        assertNull(normalizeSha256Digest(null))
        assertNull(normalizeSha256Digest(""))
        assertNull(normalizeSha256Digest("sha512:$hex"))
        assertNull(normalizeSha256Digest("sha256:" + hex.dropLast(1)))
        assertNull(normalizeSha256Digest("sha256:" + "z".repeat(64)))
        assertTrue(isSha256Hex(hex))
        assertFalse(isSha256Hex(hex.uppercase()))
    }

    @Test
    fun 镜像拼接与候选顺序() {
        assertEquals("https://m.example/$asset", UpdateDownloader.applyMirror("https://m.example/", asset))
        assertEquals("https://m.example/$asset", UpdateDownloader.applyMirror("https://m.example", asset))
        assertEquals(
            "https://m.example/?url=$asset",
            UpdateDownloader.applyMirror("https://m.example/?url={url}", asset),
        )

        val urls = UpdateDownloader.candidateUrlsFor(asset, listOf("https://custom.example/"))
        assertEquals("https://custom.example/$asset", urls.first())
        assertEquals(asset, urls.last())
        assertEquals(1 + UpdateDownloader.builtInMirrors.size + 1, urls.size)
        assertTrue(urls.contains("https://gh-proxy.com/$asset"))
        assertFalse(urls.any { it.startsWith("https://ghproxy.net/") })
        // 非 GitHub 地址不加镜像
        assertEquals(
            listOf("https://other.example/app.apk"),
            UpdateDownloader.candidateUrlsFor("https://other.example/app.apk", listOf("https://m/")),
        )
        // 重复的自定义镜像（例如与内置相同）只保留一条
        val deduped = UpdateDownloader.candidateUrlsFor(asset, listOf("https://gh-proxy.com/", "https://gh-proxy.com"))
        assertEquals(UpdateDownloader.builtInMirrors.size + 1, deduped.size)
        assertEquals(1, deduped.count { it == "https://gh-proxy.com/$asset" })
    }

    @Test
    fun 识别可应用内下载的资产地址() {
        assertTrue(UpdateDownloader.isApkUrl(asset))
        assertTrue(UpdateDownloader.isApkUrl("$asset?download=1"))
        assertFalse(UpdateDownloader.isApkUrl("https://github.com/ZYH-officials/HpuPocket/releases/tag/v3.2.1"))
        assertFalse(UpdateDownloader.isApkUrl("https://github.com/ZYH-officials/HpuPocket/releases/download/v3.2.1/a.zip"))
    }

    @Test
    fun 断点响应解析() {
        assertEquals(20785424L to 51963560L, UpdateDownloader.parseContentRange("bytes 20785424-51963559/51963560"))
        assertEquals(0L to null, UpdateDownloader.parseContentRange("bytes 0-99/*"))
        assertEquals(100L to 200L, UpdateDownloader.parseContentRange(" bytes 100-199/200 "))
        assertNull(UpdateDownloader.parseContentRange("bytes */100"))
        assertNull(UpdateDownloader.parseContentRange("bytes 100-99/200"))
        assertNull(UpdateDownloader.parseContentRange(null))
        assertNull(UpdateDownloader.parseContentRange("bytes 0-99"))
    }

    @Test
    fun 流式与字节哈希结果一致() {
        val expected = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(expected, ApkVerifier.sha256Hex("abc".toByteArray()))
        val tmp = java.io.File.createTempFile("hpupocket-sha-", ".bin")
        try {
            tmp.writeText("abc")
            assertEquals(expected, ApkVerifier.sha256Hex(tmp))
        } finally {
            tmp.delete()
        }
    }
}
