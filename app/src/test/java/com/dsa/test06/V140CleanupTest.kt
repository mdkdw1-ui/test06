package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v1.40: 저장소 정리 회귀 가드.
 *
 * - v1.35에서 중단한 면세점 로그인·자동 동기화의 데드코드·데드 테스트·미사용 리소스를 걷어냈다.
 * - 예전 자동 동기화가 예약해 둔 WorkManager 작업 취소는 MainActivity가 직접 처리한다.
 * - 아이콘 버튼 접근성 설명 · 터치 영역 · 알림 상태바 아이콘 · README · 버전을 확인한다.
 */
class V140CleanupTest {

    private fun repoFile(rel: String): File {
        val candidates = listOf(rel, "../$rel", "app/$rel", "../app/$rel")
        for (c in candidates) {
            val f = File(c)
            if (f.exists()) return f
        }
        throw AssertionError("테스트에서 파일을 찾지 못했습니다: $rel (cwd=" + File(".").absolutePath + ")")
    }

    private fun repoExists(rel: String): Boolean =
        listOf(rel, "../$rel", "app/$rel", "../app/$rel").any { File(it).exists() }

    // ───────────── 1) 옛 로그인·자동 동기화 데드코드 제거 ─────────────

    @Test
    fun legacyLoginAndAutoSyncSourcesAreRemoved() {
        val removedSources = listOf(
            "StoreLoginActivity.kt", "AutoSync.kt", "OrderTabs.kt", "PersonSessions.kt",
            "AccordionExpander.kt", "AjaxWaiter.kt", "PurchaseMerger.kt"
        )
        removedSources.forEach { name ->
            assertFalse("옛 로그인·동기화 소스가 남아 있음: $name",
                repoExists("app/src/main/java/com/dsa/test06/$name"))
        }
        val removedTests = listOf("OrderTabsTest.kt", "PurchaseMergerTest.kt")
        removedTests.forEach { name ->
            assertFalse("데드코드 전용 테스트가 남아 있음: $name",
                repoExists("app/src/test/java/com/dsa/test06/$name"))
        }
        // 12-25 초기 스캐폴딩 스크립트(소스를 다시 덮어쓰는 파일)도 저장소에서 제거
        assertFalse(repoExists("ud01.sh"))
        assertFalse(repoExists("ud02.sh"))
    }

    @Test
    fun noMainSourceReferencesLegacyLoginOrSyncClasses() {
        val dir = repoFile("app/src/main/java/com/dsa/test06")
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".kt") }?.toList().orEmpty()
        assertTrue("메인 소스 디렉터리를 읽지 못했습니다", files.size >= 20)
        val forbidden = listOf(
            "StoreLoginActivity", "PersonSessions", "OrderTabs", "AccordionExpander", "AjaxWaiter",
            "PurchaseMerger", "AutoSync.syncOnLaunch", "AutoSync.syncAll", "AutoSync.scheduleDaily",
            "object AutoSync", "daily_dutyfree_sync"
        )
        files.forEach { f ->
            val text = f.readText()
            if (f.name == "MainActivity.kt") {
                // MainActivity는 옛 예약 작업 이름만 정리용으로 쓴다
                val withoutLegacyCancel = text.replace("cancelUniqueWork(\"daily_dutyfree_sync\")", "")
                forbidden.forEach { word ->
                    assertFalse("MainActivity에 옛 기능 참조가 남음: $word", withoutLegacyCancel.contains(word))
                }
            } else {
                forbidden.forEach { word ->
                    assertFalse("${f.name}에 옛 기능 참조가 남음: $word", text.contains(word))
                }
            }
        }
    }

    @Test
    fun mainActivityCancelsLegacyAutoSyncWorkDirectly() {
        val main = repoFile("app/src/main/java/com/dsa/test06/MainActivity.kt").readText()
        assertTrue(main.contains("import androidx.work.WorkManager"))
        assertTrue(main.contains("cancelLegacyAutoSync()"))
        assertTrue(main.contains("WorkManager.getInstance(applicationContext).cancelUniqueWork(\"daily_dutyfree_sync\")"))
        // 자동 동기화 스케줄을 다시 거는 코드는 없다
        assertFalse(main.contains("enqueueUniquePeriodicWork"))
    }

    @Test
    fun manifestDeclaresOnlyMainActivity() {
        val manifest = repoFile("app/src/main/AndroidManifest.xml").readText()
        assertEquals(1, Regex("<activity\\b").findAll(manifest).count())
        assertTrue(manifest.contains("android:name=\".MainActivity\""))
        assertFalse(manifest.contains("StoreLoginActivity"))
        assertTrue(manifest.contains("android:label=\"@string/app_name\""))
    }

    // ───────────── 2) 미사용 리소스 정리 + 리소스 참조 무결성 ─────────────

    @Test
    fun unusedDrawablesAndColorsAreRemoved() {
        val removedDrawables = listOf(
            "bg_dep_selector", "bg_dep_card_selected", "bg_grid_cell", "bg_header",
            "bg_pill_ok", "bg_pill_over", "bg_pill_past", "bg_pill_warn"
        )
        removedDrawables.forEach { name ->
            assertFalse("미사용 드로어블이 남아 있음: $name", repoExists("app/src/main/res/drawable/$name.xml"))
        }
        val colors = repoFile("app/src/main/res/values/colors.xml").readText()
        listOf("navy_bg2", "pink_deep", "pink_surface", "ok_green").forEach { name ->
            assertFalse("미사용 색이 남아 있음: $name", colors.contains("name=\"$name\""))
        }
        // 테마 핵심 색·사용 중인 리소스는 그대로 남아 있다
        assertTrue(colors.contains("#F472B6"))
        assertTrue(repoExists("app/src/main/res/drawable/bg_pill_store.xml"))
        assertTrue(repoExists("app/src/main/res/drawable/bg_dep_card.xml"))
        assertTrue(repoExists("app/src/main/res/drawable/bg_check_selector.xml"))
    }

    @Test
    fun everyDrawableReferenceInResourcesResolves() {
        val resDir = repoFile("app/src/main/res")
        val available = mutableSetOf<String>()
        resDir.walkTopDown().forEach { f ->
            if (f.isFile && f.parentFile?.name?.startsWith("drawable") == true) {
                available.add(f.nameWithoutExtension)
            }
        }
        val missing = mutableListOf<String>()
        resDir.walkTopDown().filter { it.isFile && it.extension == "xml" }.forEach { f ->
            val text = f.readText()
            Regex("@drawable/([A-Za-z0-9_]+)").findAll(text).forEach { m ->
                val name = m.groupValues[1]
                if (name !in available) missing.add("${f.name} -> @drawable/$name")
            }
        }
        assertTrue("끊어진 드로어블 참조: $missing", missing.isEmpty())
    }

    // ───────────── 3) 접근성 · 디자인 정리 ─────────────

    @Test
    fun iconOnlyButtonsHaveKoreanContentDescriptions() {
        val dialog = repoFile("app/src/main/res/layout/dialog_quick_entry.xml").readText()
        listOf(
            "android:id=\"@+id/quickDatePick\"",
            "android:id=\"@+id/quickTimePick\"",
            "android:id=\"@+id/quickPurchaseDatePick\"",
            "android:id=\"@+id/quickQtyMinus\"",
            "android:id=\"@+id/quickQtyPlus\""
        ).forEach { id ->
            assertTrue("버튼 누락: $id", dialog.contains(id))
            val start = dialog.indexOf(id)
            val nextButton = dialog.indexOf("<com.google.android.material.button.MaterialButton", start + 1)
            val block = dialog.substring(start, if (nextButton < 0) dialog.length else nextButton)
            assertTrue("아이콘 버튼에 contentDescription 누락: $id", block.contains("android:contentDescription="))
        }
        assertTrue(dialog.contains("contentDescription=\"출국일 선택\""))
        assertTrue(dialog.contains("contentDescription=\"시간 선택\""))
        assertTrue(dialog.contains("contentDescription=\"구매일 선택\""))
        assertTrue(dialog.contains("contentDescription=\"수량 줄이기\""))
        assertTrue(dialog.contains("contentDescription=\"수량 늘리기\""))
    }

    @Test
    fun smallTapTargetsAreLiftedToAccessibleSizes() {
        val dialog = repoFile("app/src/main/res/layout/dialog_quick_entry.xml").readText()
        val thumbPos = dialog.indexOf("@+id/quickThumbButton")
        val thumbBlock = dialog.substring(thumbPos, dialog.indexOf("/>", thumbPos))
        assertTrue("썸네일 다시 찾기 버튼 높이", thumbBlock.contains("android:layout_height=\"48dp\""))
        assertTrue("썸네일 다시 찾기 버튼 최소 높이", thumbBlock.contains("android:minHeight=\"48dp\""))
        val togglePos = dialog.indexOf("@+id/quickMoreToggle")
        val toggleBlock = dialog.substring(togglePos, dialog.indexOf("/>", togglePos))
        assertTrue("추가 항목 토글 최소 높이", toggleBlock.contains("android:minHeight=\"48dp\""))

        val main = repoFile("app/src/main/res/layout/activity_main.xml").readText()
        listOf("@+id/channelButton", "@+id/sortButton", "@+id/historyLink").forEach { id ->
            val pos = main.indexOf(id)
            val block = main.substring(pos, main.indexOf("/>", pos))
            assertTrue("터치 영역 최소 높이 누락: $id", block.contains("android:minHeight=\"48dp\""))
        }
    }

    @Test
    fun dialogsUseDensityIndependentPadding() {
        val main = repoFile("app/src/main/java/com/dsa/test06/MainActivity.kt").readText()
        assertFalse("px 고정 패딩이 남아 있음", main.contains("setPadding(48, 24, 48, 8)"))
        val count = Regex("setPadding\\(dp\\(20\\), dp\\(16\\), dp\\(20\\), dp\\(8\\)\\)").findAll(main).count()
        assertEquals("인원 설정·개인 서버 다이얼로그 패딩", 2, count)
    }

    @Test
    fun notificationUsesDedicatedStatusBarIcon() {
        val reminder = repoFile("app/src/main/java/com/dsa/test06/PickupReminder.kt").readText()
        assertTrue(reminder.contains("setSmallIcon(R.drawable.ic_stat_pickup)"))
        assertFalse(reminder.contains("ic_dialog_info"))
        val icon = repoFile("app/src/main/res/drawable/ic_stat_pickup.xml").readText()
        assertTrue(icon.contains("<vector"))
        assertTrue(icon.contains("#FFFFFFFF"))
    }

    // ───────────── 4) README · 버전 · 프라이버시 유지 ─────────────

    @Test
    fun readmeAndVersionMatchCleanupRelease() {
        val readme = repoFile("README.md").readText()
        assertTrue(readme.contains("HJ 면세품 수령"))
        assertFalse("README 오타(면세픔)가 남아 있음", readme.contains("면세픔"))
        assertTrue(readme.contains("수기") && readme.contains("영수증"))

        val build = repoFile("app/build.gradle.kts").readText()
        assertTrue(build.contains("versionCode = 140"))
        assertTrue(build.contains("versionName = \"1.40\""))
    }

    @Test
    fun legacySessionPrefsStayExcludedFromBackup() {
        // 옛 로그인 저장소(person_sessions.xml)는 코드에서 사라졌지만, 기기에 남아 있던 값이 백업으로 나가지 않게 계속 제외한다.
        val backup = repoFile("app/src/main/res/xml/backup_rules.xml").readText()
        assertTrue(backup.contains("path=\"person_sessions.xml\""))
        assertTrue(backup.contains("path=\"flight_memory.xml\""))
        val extraction = repoFile("app/src/main/res/xml/data_extraction_rules.xml").readText()
        assertEquals(2, Regex("path=\"person_sessions.xml\"").findAll(extraction).count())
        assertEquals(2, Regex("path=\"flight_memory.xml\"").findAll(extraction).count())
    }
}
