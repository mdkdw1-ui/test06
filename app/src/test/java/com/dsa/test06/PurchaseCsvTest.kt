package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** v1.42: CSV 표 내보내기 문구 테스트. */
class PurchaseCsvTest {

    private fun p(
        name: String,
        person: String = "박현주",
        store: String = "신라면세점",
        date: String = "2027-01-02",
        usd: Double = 50.0,
        krw: Double = 0.0,
        qty: Int = 1,
        memo: String = ""
    ) = Purchase(
        id = name, name = name, person = person, store = store, pickupDate = date,
        priceUsd = usd, priceKrw = krw, quantity = qty, memo = memo,
        flightNo = "MU268", channel = "온라인", status = "주문완료"
    )

    @Test
    fun escapeQuotesCommasAndNewlines() {
        assertEquals("립밤", PurchaseCsv.escape("립밤"))
        assertEquals("", PurchaseCsv.escape(null))
        assertEquals("\"설화수, 자음생크림\"", PurchaseCsv.escape("설화수, 자음생크림"))
        assertEquals("\"10\"\" 파우치\"", PurchaseCsv.escape("10\" 파우치"))
        assertEquals("\"첫 줄\n둘째 줄\"", PurchaseCsv.escape("첫 줄\n둘째 줄"))
        assertEquals("\"a,b\"\"c\"\"\"", PurchaseCsv.escape("a,b\"c\""))
    }

    @Test
    fun moneyFormatsWholeAndDecimal() {
        assertEquals("", PurchaseCsv.money(0.0))
        assertEquals("", PurchaseCsv.money(-3.0))
        assertEquals("12", PurchaseCsv.money(12.0))
        assertEquals("12.50", PurchaseCsv.money(12.5))
        assertEquals("120.99", PurchaseCsv.money(120.99))
        assertEquals("120000", PurchaseCsv.money(120000.0))
    }

    @Test
    fun headerAndRowHaveSameColumnCount() {
        val row = PurchaseCsv.row(p("립밤"))
        assertEquals(PurchaseCsv.HEADER.size, row.size)
        assertEquals("박현주", row[0])
        assertEquals("신라면세점", row[1])
        assertEquals("온라인", row[2])
        assertEquals("주문완료", row[3])
        assertEquals("립밤", row[4])
        assertEquals("1", row[7])
        assertEquals("50", row[8])
        assertEquals("", row[9]) // 원화 0 → 빈 칸
        assertEquals("2027-01-02", row[10])
        assertEquals("MU268", row[11])
    }

    @Test
    fun buildStartsWithBomAndCrlfLines() {
        val csv = PurchaseCsv.build(listOf(p("립밤")))
        assertTrue("UTF-8 BOM으로 시작해야 한다", csv.startsWith("\uFEFF"))
        val lines = csv.removePrefix("\uFEFF").split("\r\n")
        // 머리글 + 1건 + 마지막 빈 줄
        assertEquals(PurchaseCsv.HEADER.size, lines[0].split(',').size)
        assertTrue(lines[0].startsWith("사람,면세점,수령구분,상태,상품명"))
        assertTrue(lines[1].contains("립밤"))
        assertEquals(3, lines.size)
        assertEquals("", lines[2])
        assertFalse(csv.substring(1).contains("\n\n"))
    }

    @Test
    fun buildSortsByDepartureThenPersonThenStoreAndKeepsUndatedLast() {
        val csv = PurchaseCsv.build(
            listOf(
                p("날짜없음", date = ""),
                p("늦은출국", date = "2027-02-15"),
                p("이른출국-김", date = "2027-01-02", person = "김동원"),
                p("이른출국-박", date = "2027-01-02", person = "박현주")
            )
        )
        val body = csv.removePrefix("\uFEFF").split("\r\n").drop(1).filter { it.isNotEmpty() }
        assertEquals(4, body.size)
        assertTrue(body[0].contains("이른출국-김"))
        assertTrue(body[1].contains("이른출국-박"))
        assertTrue(body[2].contains("늦은출국"))
        assertTrue(body[3].contains("날짜없음"))
        // sortedForExport는 원본 목록을 바꾸지 않는다
        val original = listOf(p("b", date = "2027-02-01"), p("a", date = "2027-01-01"))
        assertEquals("b", original[0].name)
        assertEquals("a", PurchaseCsv.sortedForExport(original)[0].name)
    }

    @Test
    fun commasInMemoAreQuotedSoColumnsStayAligned() {
        val csv = PurchaseCsv.build(listOf(p("립밤", memo = "선물, 여동생\"용\"")))
        val dataLine = csv.removePrefix("\uFEFF").split("\r\n")[1]
        assertTrue(dataLine.contains("\"선물, 여동생\"\"용\"\"\""))
        // 따옴표 밖 쉼표만 세면 머리글과 같은 칸 수
        var inQuotes = false
        var cols = 1
        for (ch in dataLine) {
            if (ch == '"') inQuotes = !inQuotes
            else if (ch == ',' && !inQuotes) cols++
        }
        assertEquals(PurchaseCsv.HEADER.size, cols)
    }

    @Test
    fun fileNameUsesDate() {
        assertEquals("HJ면세품_2026-12-31.csv", PurchaseCsv.fileName(LocalDate.of(2026, 12, 31)))
    }

    @Test
    fun menuAndActivityWireCsvExport() {
        fun repoFile(rel: String): File {
            val candidates = listOf(rel, "../$rel", "app/$rel", "../app/$rel")
            for (c in candidates) {
                val f = File(c)
                if (f.exists()) return f
            }
            throw AssertionError("파일을 찾지 못했습니다: $rel (cwd=" + File(".").absolutePath + ")")
        }
        val menu = File("src/main/res/menu/main_menu.xml").takeIf { it.isFile }
            ?: File("app/src/main/res/menu/main_menu.xml")
        val menuText = menu.readText()
        assertTrue(menuText.contains("android:id=\"@+id/action_export_csv\""))
        assertTrue(menuText.contains("표로 내보내기 (CSV)"))
        val main = (File("src/main/java/com/dsa/test06/MainActivity.kt").takeIf { it.isFile }
            ?: File("app/src/main/java/com/dsa/test06/MainActivity.kt")).readText()
        assertTrue(main.contains("ActivityResultContracts.CreateDocument(\"text/csv\")"))
        assertTrue(main.contains("PurchaseCsv.build(purchases)"))
        assertTrue(main.contains("R.id.action_export_csv"))
        assertTrue(main.contains("PurchaseCsv.fileName(LocalDate.now())"))
        // 기존 JSON 백업 내보내기는 그대로 남아 있어야 한다
        assertTrue(main.contains("R.id.action_export -> { exportLauncher.launch("))
        assertTrue(repoFile("app/build.gradle.kts").readText().contains("versionName = \"1.42\""))
    }
}
