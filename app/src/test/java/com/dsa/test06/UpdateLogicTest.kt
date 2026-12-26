package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.38: 인앱 업데이트(버전 비교 · GitHub Releases JSON 파싱 · 파일명 정제 · 폴백 URL) 단위테스트. */
class UpdateLogicTest {

    // ───────────── 버전 비교 ─────────────

    @Test
    fun compareVersionsComparesNumberByNumber() {
        assertTrue(UpdateLogic.compareVersions("1.38", "1.37") > 0)
        assertTrue(UpdateLogic.compareVersions("1.37", "1.38") < 0)
        assertEquals(0, UpdateLogic.compareVersions("1.38", "1.38"))
        assertEquals(0, UpdateLogic.compareVersions("v1.38", "1.38"))
        assertEquals(0, UpdateLogic.compareVersions("V1.38", "1.38"))
        assertEquals(0, UpdateLogic.compareVersions("1.38.0", "1.38"))
        assertTrue(UpdateLogic.compareVersions("1.38.1", "1.38") > 0)
        assertTrue(UpdateLogic.compareVersions("1.100", "1.99") > 0)
        assertTrue(UpdateLogic.compareVersions("1.38", "1.37.9") > 0)
    }

    @Test
    fun compareVersionsHandlesBadInputWithoutCrashing() {
        assertTrue(UpdateLogic.compareVersions("1.38", "bad") > 0)
        assertTrue(UpdateLogic.compareVersions("", "1.0") < 0)
        assertEquals(0, UpdateLogic.compareVersions("", "bad"))
        assertEquals(0, UpdateLogic.compareVersions(" 1.38 ", "1.38"))
    }

    // ───────────── GitHub Releases JSON 파싱 ─────────────

    private val releaseJson = """
        {
          "tag_name": "v1.38",
          "html_url": "https://github.com/mdkdw1-ui/test06/releases/tag/v1.38",
          "body": "면세점 수령 관리 1.38\n- 인앱 업데이트 다운로드·설치",
          "assets": [
            {"name": "test06-1.38.apk.sha256", "browser_download_url": "https://github.com/mdkdw1-ui/test06/releases/download/v1.38/test06-1.38.apk.sha256"},
            {"name": "test06-1.38.apk", "browser_download_url": "https://github.com/mdkdw1-ui/test06/releases/download/v1.38/test06-1.38.apk"}
          ]
        }
    """.trimIndent()

    @Test
    fun parseLatestReleaseExtractsApkAssetUrl() {
        val info = UpdateLogic.parseLatestRelease(releaseJson)
        assertNotNull(info)
        info!!
        assertEquals("1.38", info.version)
        assertEquals("https://github.com/mdkdw1-ui/test06/releases/download/v1.38/test06-1.38.apk", info.apkUrl)
        assertEquals("test06-1.38.apk", info.apkName)
        assertTrue(info.hasApk)
        assertEquals("https://github.com/mdkdw1-ui/test06/releases/tag/v1.38", info.pageUrl)
        assertTrue(info.notes.contains("인앱 업데이트"))
    }

    @Test
    fun parseLatestReleasePicksFirstApkAssetWithHttpsUrlOnly() {
        val json = """
            {
              "tag_name": "1.39",
              "assets": [
                {"name": "test06-1.39.APK", "browser_download_url": "http://github.com/insecure/test06-1.39.apk"},
                {"name": "notes.txt", "browser_download_url": "https://github.com/mdkdw1-ui/test06/releases/download/v1.39/notes.txt"},
                {"name": "test06-1.39.APK", "browser_download_url": "https://github.com/mdkdw1-ui/test06/releases/download/v1.39/test06-1.39.APK"},
                {"name": "other.apk", "browser_download_url": "https://example.com/other.apk"}
              ]
            }
        """.trimIndent()
        val info = UpdateLogic.parseLatestRelease(json)!!
        assertEquals("1.39", info.version)
        assertEquals("https://github.com/mdkdw1-ui/test06/releases/download/v1.39/test06-1.39.APK", info.apkUrl)
        assertEquals("test06-1.39.APK", info.apkName)
    }

    @Test
    fun parseLatestReleaseWithoutApkAssetLeavesApkUrlEmptyForBrowserFallback() {
        val json = """
            {"tag_name": "v1.40", "html_url": "https://github.com/mdkdw1-ui/test06/releases/tag/v1.40",
             "assets": [{"name": "source.zip", "browser_download_url": "https://github.com/x/source.zip"}]}
        """.trimIndent()
        val info = UpdateLogic.parseLatestRelease(json)!!
        assertEquals("1.40", info.version)
        assertFalse(info.hasApk)
        assertEquals("", info.apkUrl)
        assertEquals("https://github.com/mdkdw1-ui/test06/releases/tag/v1.40", info.pageUrl)

        val noAssets = UpdateLogic.parseLatestRelease("""{"tag_name":"v1.41"}""")!!
        assertEquals("1.41", noAssets.version)
        assertFalse(noAssets.hasApk)
        assertEquals(UpdateLogic.RELEASES_PAGE, noAssets.pageUrl)
    }

    @Test
    fun parseLatestReleaseReturnsNullForNoReleaseOrBrokenJson() {
        assertNull(UpdateLogic.parseLatestRelease("""{"message":"Not Found","documentation_url":"https://docs.github.com"}"""))
        assertNull(UpdateLogic.parseLatestRelease("<html>error</html>"))
        assertNull(UpdateLogic.parseLatestRelease(""))
        assertNull(UpdateLogic.parseLatestRelease("""{"tag_name":"   "}"""))
    }

    @Test
    fun parseLatestReleaseFallsBackWhenHtmlUrlIsNotHttps() {
        val json = """{"tag_name":"v1.42","html_url":"http://github.com/mdkdw1-ui/test06/releases/tag/v1.42"}"""
        val info = UpdateLogic.parseLatestRelease(json, fallbackPage = "https://fallback.example/releases")!!
        assertEquals("https://fallback.example/releases", info.pageUrl)
    }

    // ───────────── build.gradle.kts 폴백 버전 읽기 ─────────────

    @Test
    fun parseVersionFromBuildGradleReadsVersionName() {
        val gradle = """
            defaultConfig {
            applicationId = "com.dsa.test06"
            versionCode = 138
            versionName = "1.38"
            }
        """.trimIndent()
        assertEquals("1.38", UpdateLogic.parseVersionFromBuildGradle(gradle))
        assertNull(UpdateLogic.parseVersionFromBuildGradle("android { }"))
        assertNull(UpdateLogic.parseVersionFromBuildGradle("""versionName = "  """"))
    }

    // ───────────── 저장 파일명 정제 ─────────────

    @Test
    fun safeApkFileNameSanitizesVersionString() {
        assertEquals("test06-1.38.apk", UpdateLogic.safeApkFileName("1.38"))
        assertEquals("test06-1.38.apk", UpdateLogic.safeApkFileName("v1.38"))
        assertEquals("test06-1.38_beta.apk", UpdateLogic.safeApkFileName("1.38 beta"))
        assertEquals("test06-latest.apk", UpdateLogic.safeApkFileName("   "))
        assertEquals("test06-latest.apk", UpdateLogic.safeApkFileName("../.."))
    }

    @Test
    fun safeApkFileNameBlocksPathTraversalAndKeepsItShort() {
        val evil = UpdateLogic.safeApkFileName("../../evil/../x y.apk")
        assertFalse(evil.contains("/"))
        assertFalse(evil.contains(".."))
        assertFalse(evil.contains(" "))
        assertTrue(evil.startsWith("test06-"))
        assertTrue(evil.endsWith(".apk"))

        val long = UpdateLogic.safeApkFileName("9".repeat(200))
        assertTrue(long.length <= "test06-".length + 40 + ".apk".length)
    }

    // ───────────── HTTPS·리다이렉트 가드 ─────────────

    @Test
    fun isHttpsUrlAcceptsOnlyHttpsWithHost() {
        assertTrue(UpdateLogic.isHttpsUrl("https://github.com/mdkdw1-ui/test06/releases/download/v1.38/test06-1.38.apk"))
        assertFalse(UpdateLogic.isHttpsUrl("http://github.com/mdkdw1-ui/test06"))
        assertFalse(UpdateLogic.isHttpsUrl("https://"))
        assertFalse(UpdateLogic.isHttpsUrl("javascript:alert(1)"))
        assertFalse(UpdateLogic.isHttpsUrl(""))
        assertFalse(UpdateLogic.isHttpsUrl("file:///sdcard/evil.apk"))
    }

    @Test
    fun resolveSecureRedirectResolvesRelativeAndRejectsDowngrade() {
        val base = "https://github.com/mdkdw1-ui/test06/releases/download/v1.38/test06-1.38.apk"
        assertEquals(
            "https://objects.githubusercontent.com/github-production-release-asset-2e65be/1?token=abc",
            UpdateLogic.resolveSecureRedirect(base, "https://objects.githubusercontent.com/github-production-release-asset-2e65be/1?token=abc")
        )
        assertEquals(
            "https://github.com/other/path.apk",
            UpdateLogic.resolveSecureRedirect(base, "/other/path.apk")
        )
        try {
            UpdateLogic.resolveSecureRedirect(base, "http://objects.githubusercontent.com/x.apk")
            throw AssertionError("http 다운그레이드는 거부해야 합니다")
        } catch (_: IllegalArgumentException) {
        }
        try {
            UpdateLogic.resolveSecureRedirect(base, "   ")
            throw AssertionError("빈 Location은 거부해야 합니다")
        } catch (_: IllegalArgumentException) {
        }
    }

    // ───────────── 브라우저 폴백 URL ─────────────

    @Test
    fun browserFallbackUrlUsesReleasePageThenRepositoryReleasesList() {
        val withPage = UpdateLogic.ReleaseInfo(version = "1.38", pageUrl = "https://github.com/mdkdw1-ui/test06/releases/tag/v1.38")
        assertEquals("https://github.com/mdkdw1-ui/test06/releases/tag/v1.38", UpdateLogic.browserFallbackUrl(withPage))
        assertEquals(UpdateLogic.RELEASES_PAGE, UpdateLogic.browserFallbackUrl(null))
        val badPage = UpdateLogic.ReleaseInfo(version = "1.38", pageUrl = "javascript:alert(1)")
        assertEquals(UpdateLogic.RELEASES_PAGE, UpdateLogic.browserFallbackUrl(badPage))
        val blankPage = UpdateLogic.ReleaseInfo(version = "1.38", pageUrl = "")
        assertEquals(UpdateLogic.RELEASES_PAGE, UpdateLogic.browserFallbackUrl(blankPage))
        // 릴리스 API 주소와 폴백 페이지가 같은 저장소(test06)를 가리킨다
        assertTrue(UpdateLogic.RELEASES_API.contains("/repos/mdkdw1-ui/test06/releases/latest"))
        assertTrue(UpdateLogic.RELEASES_PAGE.startsWith("https://github.com/mdkdw1-ui/test06/releases"))
        assertTrue(UpdateLogic.BUILD_GRADLE_RAW.contains("mdkdw1-ui/test06/main/app/build.gradle.kts"))
    }

    // ───────────── 릴리스 전 새 버전(브라우저 폴백) ─────────────

    @Test
    fun unreleasedUpdateReturnsBrowserFallbackOnlyWhenBuildVersionIsNewer() {
        val newer = UpdateLogic.unreleasedUpdate("1.39", "1.38")!!
        assertEquals("1.39", newer.version)
        assertFalse(newer.hasApk)
        assertEquals(UpdateLogic.RELEASES_PAGE, UpdateLogic.browserFallbackUrl(newer))
        assertNull(UpdateLogic.unreleasedUpdate("1.38", "1.38"))
        assertNull(UpdateLogic.unreleasedUpdate("1.37", "1.38"))
        assertNull(UpdateLogic.unreleasedUpdate(null, "1.38"))
        assertNull(UpdateLogic.unreleasedUpdate("  ", "1.38"))
        assertEquals("1.39", UpdateLogic.unreleasedUpdate("v1.39", "1.38")!!.version)
    }

    // ───────────── 진행률·용량 표기 ─────────────

    @Test
    fun progressPercentAndSizeFormatting() {
        assertEquals(50, UpdateLogic.progressPercent(500, 1000))
        assertEquals(0, UpdateLogic.progressPercent(0, 1000))
        assertEquals(100, UpdateLogic.progressPercent(2000, 1000))
        assertEquals(-1, UpdateLogic.progressPercent(500, -1))
        assertEquals(-1, UpdateLogic.progressPercent(500, 0))
        assertEquals("1.0 MB", UpdateLogic.formatMb(1024 * 1024))
        assertEquals("0.0 MB", UpdateLogic.formatMb(0))
        assertEquals("19.9 MB", UpdateLogic.formatMb(20_822_628))
    }

    @Test
    fun notesForDialogIsTrimmedAndTruncated() {
        assertEquals("", UpdateLogic.notesForDialog("   "))
        assertEquals("짧은 노트", UpdateLogic.notesForDialog("  짧은 노트  "))
        val long = UpdateLogic.notesForDialog("가".repeat(600))
        assertTrue(long.length <= 501)
        assertTrue(long.endsWith("…"))
    }

    // ───────────── v1.38 연결 가드 (매니페스트·FileProvider·설치 인텐트) ─────────────

    private fun repoFile(rel: String): java.io.File {
        val candidates = listOf(rel, "../$rel", "app/$rel", "../app/$rel")
        for (c in candidates) {
            val f = java.io.File(c)
            if (f.exists()) return f
        }
        throw AssertionError("테스트에서 파일을 찾지 못했습니다: $rel (cwd=" + java.io.File(".").absolutePath + ")")
    }

    @Test
    fun manifestDeclaresInstallPermissionAndFileProvider() {
        val manifest = repoFile("app/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.REQUEST_INSTALL_PACKAGES"))
        assertTrue(manifest.contains("android.permission.INTERNET"))
        assertTrue(manifest.contains("androidx.core.content.FileProvider"))
        assertTrue(manifest.contains("android:authorities=\"\${applicationId}.fileprovider\""))
        assertTrue(manifest.contains("android:grantUriPermissions=\"true\""))
        assertTrue(manifest.contains("android.support.FILE_PROVIDER_PATHS"))
        assertTrue(manifest.contains("@xml/file_paths"))

        val filePaths = repoFile("app/src/main/res/xml/file_paths.xml").readText()
        assertTrue(filePaths.contains("<cache-path"))
        assertTrue(filePaths.contains("path=\"updates/\""))
    }

    @Test
    fun updateFlowIsWiredFromMenuThroughCheckerToInstaller() {
        val menu = repoFile("app/src/main/res/menu/main_menu.xml").readText()
        assertTrue(menu.contains("action_update"))

        val main = repoFile("app/src/main/java/com/dsa/test06/MainActivity.kt").readText()
        assertTrue(main.contains("R.id.action_update -> { checkUpdate(); true }"))
        assertTrue(main.contains("UpdateChecker.check(this)"))
        assertTrue(main.contains("UpdateChecker.onReturnToApp(this)"))
        // 예전 "확인 버튼만 있는 알림" 방식(raw build.gradle.kts 직접 읽기)은 사라졌다
        assertFalse(main.contains("raw.githubusercontent.com/mdkdw1-ui/test06"))
        assertFalse(main.contains("새 버전 v\" + remote"))

        val checker = repoFile("app/src/main/java/com/dsa/test06/UpdateChecker.kt").readText()
        listOf(
            "UpdateLogic.RELEASES_API",
            "UpdateLogic.parseLatestRelease",
            "UpdateLogic.compareVersions",
            "UpdateLogic.safeApkFileName",
            "UpdateLogic.resolveSecureRedirect",
            "UpdateLogic.browserFallbackUrl",
            "다운로드 및 설치",
            "브라우저 열기",
            "canRequestPackageInstalls",
            "Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES",
            "FileProvider.getUriForFile",
            "Intent.FLAG_GRANT_READ_URI_PERMISSION",
            "Intent.FLAG_ACTIVITY_NEW_TASK",
            "UpdateLogic.APK_MIME",
            "ProgressDialog",
            "다시 시도"
        ).forEach { assertTrue("v1.38 업데이트 연결 누락: $it", checker.contains(it)) }
        assertTrue(checker.contains("HTTP"))
        assertTrue(checker.contains("application/vnd.android.package-archive") || checker.contains("UpdateLogic.APK_MIME"))
    }
}
