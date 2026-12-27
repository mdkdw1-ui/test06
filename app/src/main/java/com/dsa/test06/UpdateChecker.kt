// v1.40: 검증된 v1.38 다운로드 흐름을 그대로 유지하기 위해 ProgressDialog(플랫폼 deprecated)를 쓴다.
// 동작 변경 없이 컴파일 경고만 정리한다.
@file:Suppress("DEPRECATION")

package com.dsa.test06

import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * v1.38 인앱 업데이트 (test05의 검증된 UpdateChecker 패턴을 test06에 맞게 이식)
 *
 * 흐름
 * 1. 메뉴 [업데이트] → GitHub Releases API(`/releases/latest`)에서 새 버전과 `.apk` asset의
 *    `browser_download_url`을 확인한다.
 * 2. 새 버전이 있고 APK asset이 있으면 "다운로드 및 설치" 버튼을 띄운다.
 *    누르면 백그라운드로 APK를 내려받는다(리다이렉트 최대 5회 추적 · HTTPS만 · 진행률/용량 표시 · 취소 가능).
 * 3. 다운로드가 끝나면 `canRequestPackageInstalls()`를 확인한다.
 *    - 허용: FileProvider URI + `application/vnd.android.package-archive` 인텐트로 설치 화면을 바로 연다.
 *    - 미허용: `ACTION_MANAGE_UNKNOWN_APP_SOURCES` 설정 안내를 띄우고, 파일 경로를 기억해 두었다가
 *      설정에서 돌아오면([onReturnToApp]) 설치 화면을 이어서 연다.
 * 4. 릴리스 자체가 없거나(404) APK asset이 없으면: 저장소의 build.gradle.kts로 새 버전 여부만 확인하고
 *    "브라우저에서 릴리스 페이지 열기" 폴백을 안내한다.
 *
 * 기존 데이터는 덮어쓰기 설치로 그대로 유지된다. (수기·OCR 전용 기능에는 관여하지 않는다.)
 */
object UpdateChecker {
    private const val PREFS = "update_prefs"
    private const val KEY_PENDING_APK = "pending_apk_path"
    private const val USER_AGENT = "test06-android"
    private const val MAX_REDIRECT_HOPS = 5

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var isDownloading = false

    private data class HttpText(val code: Int, val body: String)

    private sealed class CheckOutcome {
        data class Update(val release: UpdateLogic.ReleaseInfo) : CheckOutcome()
        data class UpToDate(val current: String) : CheckOutcome()
        data class Failed(val reason: String) : CheckOutcome()
    }

    fun currentVersion(context: Context): String = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
    } catch (_: Exception) {
        "0"
    }

    /** 메뉴 [업데이트]에서 호출. */
    fun check(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        Toast.makeText(activity.applicationContext, "업데이트 확인 중…", Toast.LENGTH_SHORT).show()
        val current = currentVersion(activity)
        executor.execute {
            val outcome = try {
                fetchOutcome(current)
            } catch (e: Exception) {
                CheckOutcome.Failed(e.message ?: "네트워크 오류")
            }
            mainHandler.post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                when (outcome) {
                    is CheckOutcome.UpToDate -> showUpToDate(activity, outcome.current)
                    is CheckOutcome.Update -> showUpdateDialog(activity, current, outcome.release)
                    is CheckOutcome.Failed -> showCheckFailed(activity, outcome.reason)
                }
            }
        }
    }

    // ───────────────────────── 버전 확인 (백그라운드 스레드) ─────────────────────────

    private fun fetchOutcome(current: String): CheckOutcome {
        val api = httpGetText(UpdateLogic.RELEASES_API, accept = "application/vnd.github+json")
        val release = if (api.code == 200) UpdateLogic.parseLatestRelease(api.body) else null
        if (api.code == 200 && release == null) {
            return CheckOutcome.Failed("릴리스 정보를 해석하지 못했습니다")
        }
        if (api.code != 200 && api.code != 404) {
            return CheckOutcome.Failed("GitHub API 응답 HTTP ${api.code}")
        }
        // 최신 릴리스가 설치본보다 새 버전이면 그대로 업데이트 안내(APK asset이 없으면 브라우저 폴백)
        if (release != null && UpdateLogic.compareVersions(release.version, current) > 0) {
            return CheckOutcome.Update(release)
        }
        // 릴리스가 없거나(404) 최신 릴리스가 설치본보다 새롭지 않을 때는
        // 저장소 main의 build.gradle.kts에 아직 릴리스되지 않은 새 버전이 있는지 확인한다.
        val raw = try {
            httpGetText(UpdateLogic.BUILD_GRADLE_RAW)
        } catch (_: Exception) {
            HttpText(0, "")
        }
        if (raw.code != 200) {
            if (api.code == 404) {
                return CheckOutcome.Failed("릴리스 없음 · 버전 파일 응답 HTTP ${raw.code}")
            }
            return CheckOutcome.UpToDate(current)
        }
        val remote = UpdateLogic.parseVersionFromBuildGradle(raw.body)
        val fallback = UpdateLogic.unreleasedUpdate(remote, current)
        if (fallback != null) {
            // 새 버전은 있으나 아직 GitHub Release APK가 없음 → 브라우저 릴리스 페이지 폴백 안내
            return CheckOutcome.Update(fallback)
        }
        if (api.code == 404 && remote == null) {
            return CheckOutcome.Failed("버전 파일에서 versionName을 찾지 못했습니다")
        }
        return CheckOutcome.UpToDate(current)
    }

    private fun httpGetText(urlStr: String, accept: String = "*/*"): HttpText {
        val conn = openFollowingRedirects(urlStr, 8000, 8000, accept)
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            return HttpText(code, body)
        } finally {
            try {
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    // ───────────────────────── 다이얼로그 (UI 스레드) ─────────────────────────

    private fun showUpToDate(activity: Activity, current: String) {
        try {
            AlertDialog.Builder(activity).setTitle("업데이트")
                .setMessage("최신 버전입니다. (v$current)")
                .setPositiveButton("확인", null).show()
        } catch (_: Exception) {
            Toast.makeText(activity.applicationContext, "최신 버전입니다 (v$current)", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showUpdateDialog(activity: Activity, current: String, release: UpdateLogic.ReleaseInfo) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (!release.hasApk) {
            showBrowserFallback(activity, current, release)
            return
        }
        val notes = UpdateLogic.notesForDialog(release.notes)
        val message = buildString {
            append("새 버전 v${release.version} 이 있습니다. (현재 v$current)\n")
            if (notes.isNotBlank()) append("\n$notes\n")
            append(
                "\n• [다운로드 및 설치]를 누르면 새 APK를 내려받아 설치 화면을 엽니다.\n" +
                    "• 다운로드 중 진행률(%)과 용량이 표시되고 취소할 수 있습니다.\n" +
                    "• 기존 앱 위에 덮어쓰기 설치되어 입력한 면세품 기록은 그대로 유지됩니다.\n" +
                    "• 처음 한 번은 \"알 수 없는 앱 설치 허용\" 설정이 필요할 수 있습니다."
            )
        }
        try {
            AlertDialog.Builder(activity)
                .setTitle("업데이트 v${release.version}")
                .setMessage(message)
                .setPositiveButton("다운로드 및 설치") { _, _ -> startDownload(activity, release) }
                .setNeutralButton("브라우저에서 받기") { _, _ -> openBrowser(activity, UpdateLogic.browserFallbackUrl(release)) }
                .setNegativeButton("나중에", null)
                .show()
        } catch (_: Exception) {
            Toast.makeText(activity.applicationContext, "업데이트 안내를 표시할 수 없습니다", Toast.LENGTH_SHORT).show()
        }
    }

    /** 릴리스가 없거나(404) APK asset이 없을 때: 브라우저로 릴리스 페이지를 여는 폴백. */
    private fun showBrowserFallback(activity: Activity, current: String, release: UpdateLogic.ReleaseInfo) {
        val url = UpdateLogic.browserFallbackUrl(release)
        val message = "새 버전 v${release.version} 이 있습니다. (현재 v$current)\n\n" +
            "아직 GitHub 릴리스에 내려받을 APK 파일이 없어 앱 안에서 바로 설치할 수 없습니다.\n" +
            "[브라우저 열기]를 누르면 릴리스 페이지가 열립니다.\n" +
            "관리자가 릴리스에 APK를 올린 뒤 메뉴 [업데이트]를 다시 누르면 앱에서 바로 다운로드·설치됩니다.\n\n" +
            url
        try {
            AlertDialog.Builder(activity)
                .setTitle("업데이트 v${release.version}")
                .setMessage(message)
                .setPositiveButton("브라우저 열기") { _, _ -> openBrowser(activity, url) }
                .setNegativeButton("닫기", null)
                .show()
        } catch (_: Exception) {
        }
    }

    private fun showCheckFailed(activity: Activity, reason: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        val message = "최신 버전을 확인하지 못했습니다.\n$reason\n\n" +
            "인터넷 연결을 확인하고 다시 시도해 주세요. 브라우저에서 릴리스 페이지를 열 수도 있습니다."
        try {
            AlertDialog.Builder(activity)
                .setTitle("업데이트 확인 실패")
                .setMessage(message)
                .setPositiveButton("다시 시도") { _, _ -> check(activity) }
                .setNeutralButton("브라우저 열기") { _, _ -> openBrowser(activity, UpdateLogic.RELEASES_PAGE) }
                .setNegativeButton("닫기", null)
                .show()
        } catch (_: Exception) {
            Toast.makeText(activity.applicationContext, "업데이트 확인에 실패했습니다", Toast.LENGTH_LONG).show()
        }
    }

    private fun showInstallPermissionDialog(activity: Activity) {
        try {
            AlertDialog.Builder(activity)
                .setTitle("설치 허용이 필요합니다")
                .setMessage(
                    "내려받은 APK를 설치하려면 이 앱에 \"알 수 없는 앱 설치\" 허용이 필요합니다.\n\n" +
                        "[설정 열기]에서 허용을 켜고 뒤로 돌아오면 설치 화면이 자동으로 열립니다."
                )
                .setPositiveButton("설정 열기") { _, _ -> openUnknownSourcesSettings(activity) }
                .setNegativeButton("취소") { _, _ ->
                    clearPending(activity)
                    Toast.makeText(
                        activity.applicationContext,
                        "나중에 메뉴 [업데이트]에서 다시 시도할 수 있습니다",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                .show()
        } catch (_: Exception) {
        }
    }

    private fun showDownloadFailed(activity: Activity, release: UpdateLogic.ReleaseInfo, error: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        try {
            AlertDialog.Builder(activity)
                .setTitle("업데이트 다운로드 실패")
                .setMessage(
                    "새 버전 ${release.version} APK를 내려받지 못했습니다.\n$error\n\n" +
                        "다시 시도하거나 브라우저에서 릴리스 페이지로 받을 수 있습니다."
                )
                .setPositiveButton("다시 시도") { _, _ -> startDownload(activity, release) }
                .setNeutralButton("브라우저에서 받기") { _, _ -> openBrowser(activity, UpdateLogic.browserFallbackUrl(release)) }
                .setNegativeButton("닫기", null)
                .show()
        } catch (_: Exception) {
            Toast.makeText(activity.applicationContext, "업데이트 다운로드 실패: $error", Toast.LENGTH_LONG).show()
        }
    }

    // ───────────────────────── 다운로드 → 설치 (백그라운드 스레드) ─────────────────────────

    private fun startDownload(activity: Activity, release: UpdateLogic.ReleaseInfo) {
        if (isDownloading) {
            Toast.makeText(activity.applicationContext, "이미 업데이트를 내려받는 중입니다", Toast.LENGTH_SHORT).show()
            return
        }
        if (activity.isFinishing || activity.isDestroyed) return
        if (!UpdateLogic.isHttpsUrl(release.apkUrl)) {
            showBrowserFallback(activity, currentVersion(activity), release)
            return
        }

        isDownloading = true
        val appContext = activity.applicationContext
        val versionLabel = release.version
        val cancelled = AtomicBoolean(false)
        val connRef = AtomicReference<HttpURLConnection?>()

        @Suppress("DEPRECATION")
        val progress = ProgressDialog(activity).apply {
            setMessage("새 버전 $versionLabel 내려받는 중…")
            setProgressStyle(ProgressDialog.STYLE_HORIZONTAL)
            max = 100
            progress = 0
            setCancelable(true)
            setCanceledOnTouchOutside(false)
            setButton(DialogInterface.BUTTON_NEGATIVE, "취소") { d, _ -> d.cancel() }
            setOnCancelListener {
                cancelled.set(true)
                try {
                    connRef.get()?.disconnect()
                } catch (_: Exception) {
                }
            }
            show()
        }

        executor.execute {
            var error: String? = null
            var apkFile: File? = null
            var targetFile: File? = null
            var lastPercent = -2
            var downloaded = 0L
            var totalBytes = -1L
            var sizeReported = 0L
            try {
                val dir = File(appContext.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { old -> if (old.isFile) old.delete() }
                val target = File(dir, UpdateLogic.safeApkFileName(versionLabel))
                targetFile = target

                val conn = openFollowingRedirects(release.apkUrl, 15000, 30000, "application/octet-stream") { connRef.set(it) }
                try {
                    if (conn.responseCode !in 200..299) {
                        throw IllegalStateException("다운로드 실패 (HTTP ${conn.responseCode})")
                    }
                    totalBytes = try {
                        conn.contentLengthLong
                    } catch (_: Exception) {
                        -1L
                    }
                    conn.inputStream.use { input ->
                        target.outputStream().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                if (cancelled.get()) throw CancellationException("취소되었습니다")
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val percent = UpdateLogic.progressPercent(downloaded, totalBytes)
                                if (percent != lastPercent || downloaded - sizeReported > 512 * 1024) {
                                    lastPercent = percent
                                    sizeReported = downloaded
                                    val dNow = downloaded
                                    val tNow = totalBytes
                                    mainHandler.post {
                                        if (progress.isShowing && !activity.isFinishing && !activity.isDestroyed) {
                                            if (percent >= 0) {
                                                progress.progress = percent
                                                progress.setMessage(
                                                    "새 버전 $versionLabel 내려받는 중… $percent% " +
                                                        "(${UpdateLogic.formatMb(dNow)} / ${UpdateLogic.formatMb(tNow)})"
                                                )
                                            } else {
                                                progress.setMessage(
                                                    "새 버전 $versionLabel 내려받는 중… ${UpdateLogic.formatMb(dNow)}"
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    try {
                        conn.disconnect()
                    } catch (_: Exception) {
                    }
                }
                if (cancelled.get()) throw CancellationException("취소되었습니다")
                if (target.length() < UpdateLogic.MIN_APK_BYTES) {
                    throw IllegalStateException("받은 파일이 너무 작습니다 (${target.length()} bytes)")
                }
                if (!looksLikeZip(target)) throw IllegalStateException("받은 파일이 올바른 APK가 아닙니다")
                apkFile = target
            } catch (e: Exception) {
                error = if (cancelled.get()) "취소되었습니다" else (e.message ?: "다운로드 실패")
            }

            mainHandler.post {
                isDownloading = false
                try {
                    if (progress.isShowing) progress.dismiss()
                } catch (_: Exception) {
                }
                if (activity.isFinishing || activity.isDestroyed) return@post
                if (cancelled.get()) {
                    try {
                        targetFile?.delete()
                    } catch (_: Exception) {
                    }
                    apkFile?.delete()
                    Toast.makeText(appContext, "업데이트를 취소했습니다", Toast.LENGTH_SHORT).show()
                    return@post
                }
                val file = apkFile
                if (file == null) {
                    try {
                        targetFile?.delete()
                    } catch (_: Exception) {
                    }
                    showDownloadFailed(activity, release, error ?: "다운로드 실패")
                    return@post
                }
                afterDownload(activity, release, file)
            }
        }
    }

    /** 다운로드 완료 후: 설치 권한을 확인하고, 꺼져 있으면 설정 안내 → 복귀 시 이어서 설치. */
    private fun afterDownload(activity: Activity, release: UpdateLogic.ReleaseInfo, file: File) {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            savePending(activity, file)
            showInstallPermissionDialog(activity)
            return
        }
        launchInstaller(activity, file)
    }

    /**
     * MainActivity.onResume에서 호출.
     * "알 수 없는 앱 설치" 설정에서 돌아왔을 때 대기 중인 APK가 있으면 이어서 설치 화면을 연다.
     */
    fun onReturnToApp(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val path = pendingPath(activity) ?: return
        val file = File(path)
        if (!file.exists()) {
            clearPending(activity)
            return
        }
        if (activity.packageManager.canRequestPackageInstalls()) {
            clearPending(activity)
            launchInstaller(activity, file)
        } else {
            showInstallPermissionDialog(activity)
        }
    }

    private fun launchInstaller(activity: Activity, file: File) {
        try {
            val uri = FileProvider.getUriForFile(activity, activity.packageName + ".fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, UpdateLogic.APK_MIME)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(
                activity.applicationContext,
                "설치 화면을 열 수 없습니다: " + (e.message ?: ""),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // ───────────────────────── HTTP · 파일 도우미 ─────────────────────────

    /** GitHub 자산 다운로드의 301/302/303/307/308 리다이렉트를 추적하되 모든 홉이 HTTPS인지 확인한다. */
    private fun openFollowingRedirects(
        urlStr: String,
        connectTimeout: Int,
        readTimeout: Int,
        accept: String,
        onOpen: (HttpURLConnection) -> Unit = {}
    ): HttpURLConnection {
        var current = urlStr.trim()
        if (!UpdateLogic.isHttpsUrl(current)) throw IllegalStateException("HTTPS 주소만 허용됩니다")
        for (hop in 0..MAX_REDIRECT_HOPS) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                this.connectTimeout = connectTimeout
                this.readTimeout = readTimeout
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", accept)
            }
            onOpen(conn)
            val code = conn.responseCode
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                val location = conn.getHeaderField("Location")
                try {
                    conn.disconnect()
                } catch (_: Exception) {
                }
                current = UpdateLogic.resolveSecureRedirect(current, location)
                continue
            }
            return conn
        }
        throw IllegalStateException("리다이렉트가 너무 많습니다")
    }

    private fun looksLikeZip(file: File): Boolean = try {
        file.inputStream().use { input ->
            val head = ByteArray(2)
            input.read(head) == 2 &&
                head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
        }
    } catch (_: Exception) {
        false
    }

    private fun openBrowser(activity: Activity, url: String) {
        if (!UpdateLogic.isHttpsUrl(url)) {
            Toast.makeText(activity.applicationContext, "열 수 없는 주소입니다", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(activity.applicationContext, "브라우저를 열 수 없습니다", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openUnknownSourcesSettings(activity: Activity) {
        val pkgUri = Uri.parse("package:" + activity.packageName)
        try {
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkgUri))
        } catch (_: Exception) {
            try {
                activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri))
            } catch (_: Exception) {
                Toast.makeText(activity.applicationContext, "설정을 열 수 없습니다", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ───────────────────────── 대기 중인 APK 경로(설정 복귀용) ─────────────────────────

    private fun savePending(context: Context, file: File) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_PENDING_APK, file.absolutePath).apply()
    }

    private fun pendingPath(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PENDING_APK, null)?.takeIf { it.isNotBlank() }

    private fun clearPending(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_PENDING_APK).apply()
    }
}
