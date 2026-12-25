package com.fangzhou.bettertv

import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest

private const val REPO = "fangzhouzhu/Better-TV-Android"
private const val MAX_APK_BYTES = 128L * 1024 * 1024

internal class UpdateError(message: String) : Exception(message)

internal data class GitHubRelease(
    val version: String, val notes: String, val url: String, val size: Long, val digest: String?
) {
    companion object {
        fun latest(store: ChannelStore, current: String): GitHubRelease? {
            val json = try {
                store.archiveText("https://api.github.com/repos/$REPO/releases/latest")
            } catch (_: FileNotFoundException) {
                return null // GitHub returns 404 until the first published release.
            }
            return parse(JSONObject(json), current)
        }

        private fun parts(version: String): List<Int> {
            if (!version.matches(Regex("""\d{1,9}\.\d{1,9}\.\d{1,9}""")))
                throw UpdateError("发布版本号格式不正确")
            return version.split('.').map { it.toInt() }
        }

        fun parse(json: JSONObject, current: String): GitHubRelease? {
            if (json.getBoolean("draft") || json.getBoolean("prerelease")) return null
            val tag = json.getString("tag_name")
            val version = if (tag.startsWith("v", ignoreCase = true)) tag.drop(1) else tag
            val comparison = parts(version).zip(parts(current)).firstOrNull { (a,b) -> a != b }
            if (comparison == null || comparison.first < comparison.second) return null

            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.singleOrNull {
                val name = it.getString("name")
                it.getString("state") == "uploaded" && name.endsWith(".apk", ignoreCase = true) &&
                    !name.endsWith("-unsigned.apk", ignoreCase = true)
            } ?: throw UpdateError("新版需要提供一个已签名的通用 APK")
            val url = apk.getString("browser_download_url")
            val size = apk.getLong("size")
            if (!url.startsWith("https://github.com/$REPO/releases/download/$tag/") ||
                size !in 1..MAX_APK_BYTES) throw UpdateError("安装包地址或大小异常")
            val notes = if (json.isNull("body")) "" else json.getString("body").trim().take(500)
            return GitHubRelease(version, notes, url, size,
                if (apk.isNull("digest")) null else apk.getString("digest"))
        }
    }

    fun save(input: InputStream, file: File, progress: (Int) -> Unit) {
        val sha = MessageDigest.getInstance("SHA-256")
        var bytes = 0L
        var last = -1
        file.outputStream().buffered().use { output ->
            val buffer = ByteArray(32768)
            while (true) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val count = input.read(buffer)
                if (count < 0) break
                bytes += count
                if (bytes > size) throw UpdateError("安装包大小异常")
                output.write(buffer, 0, count)
                sha.update(buffer, 0, count)
                val percent = (bytes * 100 / size).toInt()
                if (percent != last) progress(percent)
                last = percent
            }
        }
        if (bytes != size) throw UpdateError("安装包下载不完整，请重试")
        if (digest != null && digest != "sha256:" + sha.digest().joinToString("") { "%02x".format(it) })
            throw UpdateError("安装包校验失败，请重新下载")
    }
}
