package com.dsa.test06

import org.json.JSONObject
import java.net.URI
import java.net.URL
import java.util.Locale

/**
 * v1.38: 인앱 업데이트의 순수 로직(Android 의존 없음 · JVM 단위테스트 대상).
 *
 * - 버전 비교: "1.38" > "1.37" (점·숫자 단위 비교, "v" 접두사 허용)
 * - GitHub Releases API(`/releases/latest`) JSON에서 `.apk` asset의 `browser_download_url` 추출
 * - 저장 파일명 정제(버전 문자열에 경로 문자·공백이 섞여도 안전한 `test06-<버전>.apk`)
 * - 릴리스/APK asset이 없을 때의 브라우저 폴백 URL 결정
 * - 리다이렉트 Location 해석 + HTTPS 전용 가드
 */
object UpdateLogic {
    const val REPO = "mdkdw1-ui/test06"
    const val RELEASES_API = "https://api.github.com/repos/mdkdw1-ui/test06/releases/latest"
    const val RELEASES_PAGE = "https://github.com/mdkdw1-ui/test06/releases"
    const val BUILD_GRADLE_RAW = "https://raw.githubusercontent.com/mdkdw1-ui/test06/main/app/build.gradle.kts"
    const val APK_MIME = "application/vnd.android.package-archive"
    const val MIN_APK_BYTES = 100_000L
    private const val MAX_NOTES_CHARS = 500

    /**
     * GitHub Release 하나를 요약한 정보.
     * - [apkUrl]이 비어 있으면 "릴리스는 있으나 내려받을 APK asset이 없음"을 뜻한다 → 브라우저 폴백.
     * - [pageUrl]은 브라우저로 열 릴리스 페이지(없으면 저장소 릴리스 목록).
     */
    data class ReleaseInfo(
        val version: String,
        val apkUrl: String = "",
        val apkName: String = "",
        val notes: String = "",
        val pageUrl: String = RELEASES_PAGE
    ) {
        val hasApk: Boolean get() = apkUrl.isNotBlank()
    }

    /** 버전 비교. a가 b보다 크면 양수, 같으면 0, 작으면 음수. */
    fun compareVersions(a: String, b: String): Int {
        val pa = versionParts(a)
        val pb = versionParts(b)
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        return 0
    }

    /** "v1.38" → [1, 38], "1.10.0" → [1, 10, 0], 숫자가 없으면 [0]. */
    private fun versionParts(v: String): List<Int> =
        v.trim().removePrefix("v").removePrefix("V").trim()
            .split(Regex("[^0-9]+"))
            .filter { it.isNotEmpty() }
            .map { it.toIntOrNull() ?: 0 }
            .ifEmpty { listOf(0) }

    /**
     * GitHub Releases API의 `/releases/latest` 응답(JSON)을 해석한다.
     * - JSON이 아니거나 `tag_name`이 비어 있으면 null (릴리스 없음·404 응답 등).
     * - `assets`에서 이름이 `.apk`로 끝나고 `browser_download_url`이 https인 첫 자산을 고른다.
     *   그런 자산이 없으면 [ReleaseInfo.apkUrl]은 빈 문자열이다(브라우저 폴백).
     */
    fun parseLatestRelease(json: String, fallbackPage: String = RELEASES_PAGE): ReleaseInfo? {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        val version = root.optString("tag_name").trim()
            .removePrefix("v").removePrefix("V").trim()
        if (version.isBlank()) return null

        var apkUrl = ""
        var apkName = ""
        val assets = root.optJSONArray("assets")
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name").trim()
                if (!name.endsWith(".apk", ignoreCase = true)) continue
                val url = asset.optString("browser_download_url").trim()
                if (!isHttpsUrl(url)) continue
                apkUrl = url
                apkName = name
                break
            }
        }
        val html = root.optString("html_url").trim()
        val pageUrl = if (isHttpsUrl(html)) html else fallbackPage
        val notes = root.optString("body").trim()
        return ReleaseInfo(version, apkUrl, apkName, notes, pageUrl)
    }

    /** 저장소의 `app/build.gradle.kts` 본문에서 `versionName = "1.38"` 값을 읽는다(릴리스 미발행 시 폴백 판별용). */
    fun parseVersionFromBuildGradle(text: String): String? =
        Regex("versionName\\s*=\\s*\"([^\"]+)\"").find(text)
            ?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotBlank() }

    /**
     * 내려받을 APK 파일명. 버전 문자열의 허용 문자(0-9 A-Z a-z . _ -)만 남기고
     * 경로 이동(`..`, `/`, `\`)·공백은 `_`로 정제해 `test06-<버전>.apk`로 만든다.
     */
    fun safeApkFileName(version: String, prefix: String = "test06"): String {
        val cleaned = version.trim().removePrefix("v").removePrefix("V").trim()
        val safe = cleaned
            .replace(Regex("[^0-9A-Za-z._-]"), "_")
            .replace("..", "_")
            .trim('.', '_', '-')
            .take(40)
            .ifBlank { "latest" }
        return "$prefix-$safe.apk"
    }

    /** https URL인지(스킴·호스트 존재) 확인. 다운로드·리다이렉트·브라우저 열기의 공통 가드. */
    fun isHttpsUrl(url: String): Boolean {
        val u = url.trim()
        if (u.isEmpty()) return false
        return try {
            val uri = URI(u)
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 리다이렉트 `Location`을 현재 주소 기준으로 해석한다(상대 경로 허용).
     * 해석 결과가 https가 아니면 거부한다(HTTPS 다운그레이드 차단).
     */
    fun resolveSecureRedirect(currentUrl: String, location: String?): String {
        val loc = location?.trim().orEmpty()
        require(loc.isNotEmpty()) { "리다이렉트 주소가 없습니다" }
        val resolved = URL(URL(currentUrl), loc).toString()
        if (!isHttpsUrl(resolved)) throw IllegalArgumentException("HTTPS 주소만 허용됩니다")
        return resolved
    }

    /** 릴리스/APK가 없을 때 브라우저로 열 주소. https 릴리스 페이지가 있으면 그것, 없으면 저장소 릴리스 목록. */
    fun browserFallbackUrl(release: ReleaseInfo?): String {
        val page = release?.pageUrl?.trim().orEmpty()
        return if (isHttpsUrl(page)) page else RELEASES_PAGE
    }

    /**
     * GitHub Releases에는 아직 없지만 저장소 main의 `build.gradle.kts`에 더 새로운 `versionName`이 있을 때,
     * 브라우저 폴백으로 안내할 릴리스 정보를 만든다. 새 버전이 아니거나 비어 있으면 null.
     */
    fun unreleasedUpdate(remoteBuildVersion: String?, current: String): ReleaseInfo? {
        val v = remoteBuildVersion?.trim()?.removePrefix("v")?.removePrefix("V")?.trim().orEmpty()
        if (v.isBlank()) return null
        if (compareVersions(v, current) <= 0) return null
        return ReleaseInfo(version = v, apkUrl = "", apkName = "", notes = "", pageUrl = RELEASES_PAGE)
    }

    /** 다이얼로그에 넣을 릴리스 노트(너무 길면 자른다). */
    fun notesForDialog(notes: String, max: Int = MAX_NOTES_CHARS): String {
        val t = notes.trim()
        if (t.length <= max) return t
        return t.take(max).trimEnd() + "…"
    }

    /** 진행률(%) — 전체 크기를 모르면 -1. */
    fun progressPercent(downloaded: Long, total: Long): Int {
        if (total <= 0L || downloaded < 0L) return -1
        return ((downloaded * 100) / total).toInt().coerceIn(0, 100)
    }

    fun formatMb(bytes: Long): String {
        if (bytes <= 0L) return "0.0 MB"
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
