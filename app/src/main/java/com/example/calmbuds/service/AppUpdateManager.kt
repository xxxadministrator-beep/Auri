package com.example.calmbuds.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

enum class UpdateStatus {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    DOWNLOADING,
    READY_TO_INSTALL,
    ERROR
}

data class AppUpdateUiState(
    val status: UpdateStatus = UpdateStatus.IDLE,
    val currentVersionName: String = "0.0.0",
    val currentVersionCode: Long = 0L,
    val latestVersion: String = "",
    val releaseTitle: String = "",
    val releaseNotes: String = "",
    val apkName: String = "",
    val apkDownloadUrl: String = "",
    val fallbackDownloadUrl: String = "",
    val sourceLabel: String = "",
    val apkSizeBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val progress: Float = 0f,
    val localApkPath: String? = null,
    val message: String = ""
)

/**
 * In-app self-updater checking Gitee Releases first (fast domestic access) with automatic
 * GitHub Releases fallback. Streams APK to cache/updates/, verifies PK zip/apk magic header,
 * and launches Android's overwrite installer via FileProvider so users update straight inside
 * the app without uninstalling (when signed with the same keystore).
 */
class AppUpdateManager(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    private val currentVerName: String
    private val currentVerCode: Long

    init {
        val pkgInfo = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        }.getOrNull()
        currentVerName = pkgInfo?.versionName?.takeIf { it.isNotBlank() } ?: "2.2.6"
        currentVerCode = if (pkgInfo == null) {
            0L
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.versionCode.toLong()
        }
    }

    private val _uiState = MutableStateFlow(
        AppUpdateUiState(
            currentVersionName = currentVerName,
            currentVersionCode = currentVerCode
        )
    )
    val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    fun checkForUpdates(silent: Boolean = false) {
        if (_uiState.value.status == UpdateStatus.CHECKING ||
            _uiState.value.status == UpdateStatus.DOWNLOADING
        ) {
            return
        }
        val now = System.currentTimeMillis()
        if (silent) {
            val lastCheck = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
            if ((now - lastCheck) in 0L until SILENT_CHECK_INTERVAL_MS) {
                return
            }
        }

        _uiState.update {
            if (silent) it else it.copy(status = UpdateStatus.CHECKING, message = "正在检查新版本…")
        }

        scope.launch {
            prefs.edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply()

            val gitee = fetchLatestRelease(
                apiUrl = GITEE_LATEST_API,
                sourceLabel = "Gitee 国内源",
                isGitee = true
            )
            val github = if (gitee == null || gitee.apkUrl.isBlank()) {
                fetchLatestRelease(
                    apiUrl = GITHUB_LATEST_API,
                    sourceLabel = "GitHub",
                    isGitee = false
                )
            } else {
                null
            }

            val best = when {
                gitee != null && gitee.apkUrl.isNotBlank() -> gitee
                github != null && github.apkUrl.isNotBlank() -> github
                gitee != null -> gitee
                else -> github
            }

            if (best == null) {
                Log.w(TAG, "Update check failed on both Gitee and GitHub")
                _uiState.update { cur ->
                    if (silent) cur
                    else cur.copy(
                        status = UpdateStatus.ERROR,
                        message = "暂时无法连接更新源，请检查网络后重试"
                    )
                }
                return@launch
            }

            val fallbackUrl = when {
                best.sourceLabel == "Gitee 国内源" -> {
                    val gh = fetchLatestRelease(GITHUB_LATEST_API, "GitHub", isGitee = false)
                    gh?.apkUrl?.takeIf { it.isNotBlank() && it != best.apkUrl }.orEmpty()
                }
                else -> ""
            }

            val isNewer = isRemoteNewer(best.tag, currentVerName)
            Log.i(
                TAG,
                "Update check complete: current=$currentVerName remote=${best.tag} newer=$isNewer src=${best.sourceLabel}"
            )

            _uiState.update { cur ->
                if (isNewer && best.apkUrl.isNotBlank()) {
                    cur.copy(
                        status = UpdateStatus.AVAILABLE,
                        latestVersion = best.tag.trimStart('v', 'V'),
                        releaseTitle = best.title.ifBlank { "聆光 Auri ${best.tag}" },
                        releaseNotes = best.notes.ifBlank { "包含体验优化与问题修复。" },
                        apkName = best.apkName,
                        apkDownloadUrl = best.apkUrl,
                        fallbackDownloadUrl = fallbackUrl,
                        sourceLabel = best.sourceLabel,
                        apkSizeBytes = best.apkSize,
                        downloadedBytes = 0L,
                        totalBytes = best.apkSize,
                        progress = 0f,
                        localApkPath = null,
                        message = "发现新版本 ${best.tag}"
                    )
                } else if (isNewer) {
                    cur.copy(
                        status = UpdateStatus.ERROR,
                        latestVersion = best.tag.trimStart('v', 'V'),
                        message = "发现新版本 ${best.tag}，但暂未找到 APK 安装包附件"
                    )
                } else {
                    if (silent) cur
                    else cur.copy(
                        status = UpdateStatus.UP_TO_DATE,
                        latestVersion = best.tag.trimStart('v', 'V'),
                        sourceLabel = best.sourceLabel,
                        message = "当前已是最新版本（v$currentVerName）"
                    )
                }
            }
        }
    }

    fun startDownload(context: Context) {
        val state = _uiState.value
        val primaryUrl = state.apkDownloadUrl.takeIf { it.isNotBlank() } ?: return
        val fallbackUrl = state.fallbackDownloadUrl.takeIf { it.isNotBlank() }
        val appCtx = context.applicationContext

        downloadJob?.cancel()
        _uiState.update {
            it.copy(
                status = UpdateStatus.DOWNLOADING,
                downloadedBytes = 0L,
                totalBytes = it.apkSizeBytes,
                progress = 0f,
                message = "正在从 ${it.sourceLabel} 下载…"
            )
        }

        downloadJob = scope.launch {
            val updatesDir = File(appCtx.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { runCatching { it.delete() } }
            val tmpFile = File(updatesDir, "Auri-update.apk.tmp")
            val finalFile = File(updatesDir, "Auri-update.apk")

            var ok = downloadToFile(primaryUrl, tmpFile)
            if (!ok && fallbackUrl != null) {
                Log.w(TAG, "Primary download failed, falling back to GitHub")
                _uiState.update { it.copy(message = "主源失败，正在切换备用源下载…", progress = 0f) }
                runCatching { tmpFile.delete() }
                ok = downloadToFile(fallbackUrl, tmpFile)
            }

            if (!ok || !hasApkMagicHeader(tmpFile)) {
                runCatching { tmpFile.delete() }
                _uiState.update {
                    it.copy(
                        status = UpdateStatus.ERROR,
                        progress = 0f,
                        message = "下载失败或安装包不完整，请重试"
                    )
                }
                return@launch
            }

            if (finalFile.exists()) runCatching { finalFile.delete() }
            val renamed = tmpFile.renameTo(finalFile)
            val target = if (renamed) finalFile else tmpFile

            _uiState.update {
                it.copy(
                    status = UpdateStatus.READY_TO_INSTALL,
                    progress = 1f,
                    downloadedBytes = target.length(),
                    totalBytes = target.length(),
                    localApkPath = target.absolutePath,
                    message = "下载完成，正在拉起系统安装…"
                )
            }

            installDownloadedApk(context)
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        _uiState.update {
            it.copy(
                status = UpdateStatus.AVAILABLE,
                progress = 0f,
                downloadedBytes = 0L,
                message = "已取消下载"
            )
        }
    }

    fun installDownloadedApk(context: Context): Boolean {
        val path = _uiState.value.localApkPath ?: return false
        val apkFile = File(path)
        if (!apkFile.exists()) {
            _uiState.update {
                it.copy(status = UpdateStatus.AVAILABLE, localApkPath = null, message = "安装包已过期，请重新下载")
            }
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            _uiState.update {
                it.copy(
                    status = UpdateStatus.READY_TO_INSTALL,
                    message = "请先开启「允许安装来自此来源的应用」，授权后返回点「立即覆盖安装」"
                )
            }
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(settingsIntent) }
            return false
        }

        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            true
        }.onFailure { err ->
            Log.e(TAG, "Failed launching package installer", err)
            _uiState.update {
                it.copy(
                    status = UpdateStatus.READY_TO_INSTALL,
                    message = "无法拉起系统安装器：${err.localizedMessage ?: "未知错误"}"
                )
            }
        }.getOrDefault(false)
    }

    fun release() {
        downloadJob?.cancel()
        scope.cancel()
    }

    private data class RemoteRelease(
        val tag: String,
        val title: String,
        val notes: String,
        val apkName: String,
        val apkUrl: String,
        val apkSize: Long,
        val sourceLabel: String
    )

    private fun fetchLatestRelease(
        apiUrl: String,
        sourceLabel: String,
        isGitee: Boolean
    ): RemoteRelease? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Auri-Android/$currentVerName")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "$sourceLabel API HTTP $code")
                return null
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name").trim()
            if (tag.isBlank()) return null
            val title = json.optString("name").trim()
            val notes = json.optString("body").trim()

            var apkName = ""
            var apkUrl = ""
            var apkSize = 0L
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name").trim()
                    if (name.lowercase().endsWith(".apk")) {
                        apkName = name
                        apkUrl = a.optString("browser_download_url").trim()
                        if (apkUrl.isBlank() && isGitee) {
                            apkUrl = "https://gitee.com/xxxadministrator/Auri/releases/download/$tag/$name"
                        }
                        apkSize = a.optLong("size", 0L)
                        break
                    }
                }
            }

            RemoteRelease(
                tag = tag,
                title = title,
                notes = notes,
                apkName = apkName,
                apkUrl = apkUrl,
                apkSize = apkSize,
                sourceLabel = sourceLabel
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Failed fetching $sourceLabel release: ${t.message}")
            null
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun downloadToFile(rawUrl: String, targetFile: File): Boolean {
        var currentUrl = rawUrl
        var redirects = 0
        var conn: HttpURLConnection? = null
        try {
            while (redirects < 6) {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 20_000
                    setRequestProperty("User-Agent", "Auri-Android/$currentVerName")
                }
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_MOVED_TEMP ||
                    code == HttpURLConnection.HTTP_MOVED_PERM ||
                    code == HttpURLConnection.HTTP_SEE_OTHER ||
                    code == 307 || code == 308
                ) {
                    val nextLoc = conn.getHeaderField("Location") ?: return false
                    currentUrl = URL(URL(currentUrl), nextLoc).toString()
                    conn.disconnect()
                    conn = null
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    Log.w(TAG, "APK download HTTP $code for $currentUrl")
                    return false
                }

                val totalLen = conn.contentLengthLong.takeIf { it > 0L } ?: _uiState.value.apkSizeBytes
                var downloaded = 0L
                var lastEmitMs = 0L

                conn.inputStream.use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 120L) {
                                lastEmitMs = now
                                val prog = if (totalLen > 0L) (downloaded.toFloat() / totalLen).coerceIn(0f, 1f) else 0f
                                _uiState.update {
                                    it.copy(
                                        downloadedBytes = downloaded,
                                        totalBytes = totalLen,
                                        progress = prog
                                    )
                                }
                            }
                        }
                        output.flush()
                    }
                }
                return targetFile.length() > 100_000L
            }
            return false
        } catch (t: Throwable) {
            Log.w(TAG, "Download error: ${t.message}")
            return false
        } finally {
            runCatching { conn?.disconnect() }
        }
    }

    private fun hasApkMagicHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 4L) return false
        return runCatching {
            FileInputStream(file).use { fis ->
                val b0 = fis.read()
                val b1 = fis.read()
                b0 == 0x50 && b1 == 0x4B // 'P', 'K'
            }
        }.getOrDefault(false)
    }

    private fun isRemoteNewer(remoteTag: String, currentName: String): Boolean {
        val rParts = parseVersionParts(remoteTag)
        val cParts = parseVersionParts(currentName)
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val cleaned = raw.trim().trimStart('v', 'V').substringBefore('-').substringBefore('+')
        return cleaned.split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
    }

    companion object {
        private const val TAG = "AuriUpdater"
        private const val PREFS_NAME = "calmbuds_updater"
        private const val KEY_LAST_CHECK_MS = "last_update_check_ms"
        private const val SILENT_CHECK_INTERVAL_MS = 4L * 3600L * 1000L

        private const val GITEE_LATEST_API =
            "https://gitee.com/api/v5/repos/xxxadministrator/Auri/releases/latest"
        private const val GITHUB_LATEST_API =
            "https://api.github.com/repos/xxxadministrator-beep/Auri/releases/latest"
    }
}
