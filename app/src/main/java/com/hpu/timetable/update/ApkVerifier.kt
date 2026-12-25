package com.hpu.timetable.update

import android.content.Context
import android.content.pm.PackageManager
import com.hpu.timetable.BuildConfig
import com.hpu.timetable.data.catching
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * 安装前校验下载到的 APK，参考 Obtainium / F-Droid / Novi 的自更新做法：
 * 1. 文件大小、SHA-256 与 GitHub Release 资产声明一致（摘要来自官方 API，镜像被换包也能拦住）；
 * 2. 包名就是本应用、versionName 与发行版一致、versionCode 严格高于当前安装；
 * 3. 签名证书与当前安装的 HpuPocket 完全一致。
 *
 * 摘要不是每个旧资产都有，签名校验则始终必做；系统安装器本身也会再校验一次签名。
 */
object ApkVerifier {
    data class ApkMeta(
        val versionCode: Long,
        val versionName: String,
        val signerSha256: String,
    )

    suspend fun verify(ctx: Context, file: File, expected: UpdateInfo): Result<ApkMeta> =
        withContext(Dispatchers.IO) {
            catching { verifyOrThrow(ctx, file, expected) }
        }

    private fun verifyOrThrow(ctx: Context, file: File, expected: UpdateInfo): ApkMeta {
        if (!file.isFile || file.length() < 100_000L) error("安装包不完整")
        if (expected.size > 0L && file.length() != expected.size) {
            error("安装包大小不符（" + file.length() + "/" + expected.size + "）")
        }
        val wantSha = expected.sha256?.lowercase()
        if (wantSha != null && sha256Hex(file) != wantSha) error("安装包 SHA-256 校验失败")

        val pm = ctx.packageManager
        val archive = pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: error("安装包解析失败")
        if (archive.packageName != ctx.packageName) {
            error("安装包包名不是 " + ctx.packageName)
        }
        val expectedVersion = expected.version.removePrefix("v")
        if (expectedVersion.isNotBlank() && archive.versionName != expectedVersion) {
            error("安装包版本与发行版不一致（" + (archive.versionName ?: "未知") + " ≠ " + expectedVersion + "）")
        }
        if (archive.longVersionCode <= BuildConfig.VERSION_CODE.toLong()) {
            error("安装包版本不高于当前版本（vc" + archive.longVersionCode + "）")
        }

        val archiveSigners = signerHashes(archive)
        val installed = pm.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val installedSigners = signerHashes(installed)
        if (archiveSigners.isEmpty() || installedSigners.isEmpty()) {
            error("读取安装包签名失败")
        }
        if (archiveSigners != installedSigners) {
            error("安装包签名与当前版本不一致，无法覆盖安装")
        }
        return ApkMeta(
            versionCode = archive.longVersionCode,
            versionName = archive.versionName ?: expectedVersion,
            signerSha256 = archiveSigners.joinToString(","),
        )
    }

    /** 当前 APK 内容签名者的 SHA-256 集合；minSdk 31，无需兼容已废弃的 GET_SIGNATURES 分支 */
    private fun signerHashes(info: android.content.pm.PackageInfo): Set<String> =
        info.signingInfo?.apkContentsSigners
            ?.map { sha256Hex(it.toByteArray()) }
            ?.toSet()
            .orEmpty()

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {
            (it.toInt() and 0xff).toString(16).padStart(2, '0')
        }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n == -1) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}
