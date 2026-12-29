package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** v1.41: 챙길 목록 공유 체크리스트 문구 테스트. */
class PickupShareTest {

    private val today = LocalDate.of(2026, 12, 30)

    private fun p(
        name: String,
        store: String = "신라면세점",
        person: String = "박현주",
        date: String = "2027-01-02",
        flight: String = "MU268",
        usd: Double = 50.0,
        qty: Int = 1,
        status: String = "주문완료",
        voucher: String = "",
        terminal: String = ""
    ) = Purchase(
        id = name, name = name, store = store, person = person, pickupDate = date, flightNo = flight,
        priceUsd = usd, quantity = qty, status = status, voucherNo = voucher, terminal = terminal
    )

    @Test
    fun emptyWhenNoPending() {
        assertEquals("", PickupShare.checklist(emptyList(), "전체", today))
        val onlyReceived = listOf(p("크림", status = "수령완료"))
        assertEquals("", PickupShare.checklist(onlyReceived, "전체", today))
        val onlyCanceled = listOf(p("립밤", status = "취소완료"))
        assertEquals("", PickupShare.checklist(onlyCanceled, "전체", today))
    }

    @Test
    fun checklistIncludesHeaderDdayItemsAndTotal() {
        val list = listOf(
            p("설화수 자음생크림", store = "신라면세점", usd = 120.0, qty = 2),
            p("립밤", store = "신세계면세점", date = "2027-02-15", flight = "MU268", usd = 30.0)
        )
        val text = PickupShare.checklist(list, "전체", today)
        assertTrue(text.startsWith("🧳 HJ 면세품 수령 체크리스트\n"))
        // 가까운 출국(2027-01-02 = D-3)이 먼저
        val first = text.indexOf("01/02 MU268 (D-3)")
        val second = text.indexOf("02/15 MU268 (D-47)")
        assertTrue("가까운 출국이 먼저 나와야 한다", first in 1 until second)
        assertTrue(text.contains("· 1건 · $120.00"))
        assertTrue(text.contains("  ☐ 박현주 · 신라면세점 · 설화수 자음생크림 ×2 · $120.00"))
        assertTrue(text.contains("  ☐ 박현주 · 신세계면세점 · 립밤 · $30.00"))
        assertTrue(text.endsWith("총 2건 · $150.00"))
    }

    @Test
    fun filtersByPersonAndHonorsTitle() {
        val list = listOf(
            p("크림", person = "박현주"),
            p("향수", person = "김동원", store = "롯데면세점")
        )
        val onlyKim = PickupShare.checklist(list, "김동원", today)
        assertTrue(onlyKim.startsWith("🧳 HJ 면세품 수령 체크리스트 · 김동원\n"))
        assertTrue(onlyKim.contains("향수"))
        assertFalse(onlyKim.contains("크림"))
        // 특정 사람 보기에서는 이름을 각 줄에 반복하지 않는다
        assertFalse(onlyKim.contains("☐ 김동원 · "))
        assertEquals("김동원 님 면세품 수령 체크리스트", PickupShare.shareTitle("김동원"))
        assertEquals("HJ 면세품 수령 체크리스트", PickupShare.shareTitle("전체"))
        assertEquals("HJ 면세품 수령 체크리스트", PickupShare.shareTitle(""))
    }

    @Test
    fun undatedGroupGoesLastAndShowsPlaceholder() {
        val list = listOf(
            p("크림", date = "", flight = "", usd = 10.0),
            p("립밤", date = "2027-01-02", flight = "KE123", usd = 20.0)
        )
        val text = PickupShare.checklist(list, "전체", today)
        val dated = text.indexOf("01/02 KE123")
        val undated = text.indexOf("▸ 출국일 미정 · 1건 · $10.00")
        assertTrue(dated in 1 until undated)
    }

    @Test
    fun includesVoucherAndTerminalAndCanHidePrice() {
        val list = listOf(p("크림", voucher = "AB123456", terminal = "T1", usd = 99.0))
        val withExtras = PickupShare.checklist(list, "전체", today)
        assertTrue(withExtras.contains("교환권 AB123456"))
        assertTrue(withExtras.contains("· T1"))
        val noPrice = PickupShare.checklist(list, "전체", today, includePrice = false)
        assertFalse(noPrice.contains("$99"))
        assertTrue(noPrice.endsWith("총 1건"))
    }

    @Test
    fun specialCharsAndBlankNameAreSafe() {
        val list = listOf(p(name = "  ", store = "", usd = 0.0))
        val text = PickupShare.checklist(list, "전체", today)
        assertTrue(text.contains("(상품명 없음)"))
        assertFalse(text.contains("$0.00"))
    }

    @Test
    fun menuAndActivityWireShare() {
        fun repoFile(rel: String): File = listOf(File(rel), File("app/../$rel")).first { it.isFile }
        val menu = File("src/main/res/menu/main_menu.xml").takeIf { it.isFile }
            ?: File("app/src/main/res/menu/main_menu.xml")
        val menuText = menu.readText()
        assertTrue(menuText.contains("android:id=\"@+id/action_share\""))
        assertTrue(menuText.contains("챙길 목록 공유"))
        val main = (File("src/main/java/com/dsa/test06/MainActivity.kt").takeIf { it.isFile }
            ?: File("app/src/main/java/com/dsa/test06/MainActivity.kt")).readText()
        assertTrue(main.contains("R.id.action_share -> { shareChecklist(); true }"))
        assertTrue(main.contains("PickupShare.checklist(purchases, who, LocalDate.now())"))
        assertTrue(main.contains("Intent(Intent.ACTION_SEND)"))
        assertTrue(main.contains("Intent.createChooser(send, \"챙길 목록 공유\")"))
        assertTrue(main.contains("공유할 미수령 면세품이 없습니다"))
        // 면세점 로그인·자동 동기화 코드가 새로 들어가면 안 된다(남은 것은 옛 예약 작업 취소뿐)
        assertFalse(main.contains("StoreLogin"))
        assertFalse(main.contains("AutoSyncManager"))
        assertTrue(main.contains("cancelLegacyAutoSync()"))
    }
}
