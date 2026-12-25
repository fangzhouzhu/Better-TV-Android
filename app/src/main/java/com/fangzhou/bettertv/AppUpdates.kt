package com.fangzhou.bettertv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.Future

class UpdateFileProvider : FileProvider()

internal class AppUpdates(private val host: Activity, private val store: ChannelStore) {
    private val worker = Executors.newSingleThreadExecutor()
    private var task: Future<*>? = null
    private var generation = 0
    private var dialog: AlertDialog? = null
    private var pendingPermission: GitHubRelease? = null
    private val manager = host.packageManager
    val version = manager.getPackageInfo(host.packageName, 0).versionName.orEmpty()

    private fun message(text: String) = Toast.makeText(host, text, Toast.LENGTH_LONG).show()

    fun resume() {
        val release = pendingPermission
        if (release != null) {
            pendingPermission = null
            if (canInstall()) download(release) else message("未获安装权限，可在设置中重新检查更新")
            return
        }
        val last = store.prefs.getLong("lastUpdateCheck", 0)
        if (System.currentTimeMillis() - last !in 0 until 6 * 60 * 60 * 1000L) check(manual = false)
    }

    fun stop() {
        generation++
        task?.cancel(true)
        task = null
        dialog?.dismiss()
        dialog = null
    }

    fun destroy() {
        stop()
        worker.shutdownNow()
    }

    fun check(manual: Boolean = true) {
        if (dialog?.isShowing == true) return
        stop()
        if (manual) message("正在检查更新…")
        val token = generation
        task = worker.submit {
            val result = runCatching { GitHubRelease.latest(store, version) }
            host.runOnUiThread {
                if (token != generation || host.isFinishing || host.isDestroyed) return@runOnUiThread
                result.onFailure {
                    if (manual) message((it as? UpdateError)?.message ?: "无法检查更新，请检查 GitHub 网络连接")
                }.onSuccess { release ->
                    if (release != null && !host.hasWindowFocus()) return@onSuccess
                    store.prefs.edit().putLong("lastUpdateCheck", System.currentTimeMillis()).apply()
                    if (release != null) offer(release)
                    else if (manual) message("当前版本 $version，暂无可用更新")
                }
            }
        }
    }

    private fun offer(release: GitHubRelease) {
        val size = "%.1f MiB".format(release.size / 1048576.0)
        val details = buildString {
            append("当前版本 $version    ·    下载 $size")
            if (!canInstall()) append("\n更新前请在系统设置中允许 Better TV 安装未知应用。")
            if (release.notes.isNotEmpty()) append("\n\n${release.notes}")
        }
        dialog = AlertDialog.Builder(host).setTitle("发现新版本 ${release.version}")
            .setMessage(details)
            .setNegativeButton("稍后再说", null)
            .setPositiveButton("立即更新") { _,_ ->
                if (canInstall()) download(release) else requestPermission(release)
            }.show()
    }

    private fun canInstall() = Build.VERSION.SDK_INT < 26 || manager.canRequestPackageInstalls()

    private fun requestPermission(release: GitHubRelease) {
        if (Build.VERSION.SDK_INT < 26) return
        try {
            host.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${host.packageName}")))
            pendingPermission = release
        } catch (_: RuntimeException) {
            message("请在系统设置中允许 Better TV 安装未知应用，再重试")
        }
    }

    private fun download(release: GitHubRelease) {
        val progress = AlertDialog.Builder(host).setTitle("下载 Better TV ${release.version}")
            .setMessage("正在连接 GitHub…")
            .setNegativeButton("取消") { d,_ -> d.cancel() }
            .setOnCancelListener { task?.cancel(true) }.show()
        dialog = progress
        task = worker.submit {
            val file = File(host.cacheDir, "updates/BetterTV.apk")
            val result = runCatching {
                file.parentFile?.mkdirs()
                store.fetch(release.url) { input,_ ->
                    release.save(input, file) { percent ->
                        host.runOnUiThread {
                            if (progress.isShowing) progress.setMessage(
                                if (percent == 100) "正在校验安装包…" else "下载进度  $percent%")
                        }
                    }
                }
                verify(file, release.version)
            }.onFailure { file.delete() }
            host.runOnUiThread {
                if (!progress.isShowing || host.isFinishing || host.isDestroyed) return@runOnUiThread
                progress.dismiss()
                result.onSuccess { install(file) }.onFailure {
                    message((it as? UpdateError)?.message ?: "更新下载失败，请检查网络和存储空间")
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun verify(file: File, expected: String) {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        fun PackageInfo.signers() = if (Build.VERSION.SDK_INT >= 28)
            signingInfo?.apkContentsSigners.orEmpty().toSet() else signatures.orEmpty().toSet()
        fun PackageInfo.code() = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
        val installed = manager.getPackageInfo(host.packageName, flags)
        val apk = manager.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw UpdateError("无法读取安装包，请检查 APK 是否完整且已签名")
        if (apk.packageName != installed.packageName || apk.versionName != expected || apk.code() <= installed.code())
            throw UpdateError("安装包的包名或版本不匹配，已停止更新")
        val signers = apk.signers()
        if (signers.isEmpty() || signers != installed.signers())
            throw UpdateError("安装包签名与当前应用不一致，无法覆盖安装")
    }

    private fun install(file: File) {
        try {
            val uri = FileProvider.getUriForFile(host, "${host.packageName}.updates", file)
            host.startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: RuntimeException) {
            message("无法打开系统安装器，请确认设备允许安装 APK")
        }
    }
}
