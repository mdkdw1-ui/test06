package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.36: 영수증 OCR·텍스트 붙여넣기 파싱 정확도 개선 테스트. */
class ReceiptParseTest {

    @Test
    fun normalizeReceiptTextConvertsFullWidthAndLineBreaks() {
        val raw = "롯데면세점\r\n상품명：설화수　윤조에센스\r\n＄８９．００\t￦１２３，０００\r\n"
        val n = ImportParser.normalizeReceiptText(raw)
        assertTrue(n.contains("상품명:설화수 윤조에센스"))
        assertTrue(n.contains("\$89.00"))
        assertTrue(n.contains("₩123,000"))
        assertFalse(n.contains("\r"))
        assertFalse(n.contains("\t"))
        // 빈 문자열·일반 문자열은 그대로
        assertEquals("", ImportParser.normalizeReceiptText(""))
        assertEquals("abc", ImportParser.normalizeReceiptText("abc"))
    }

    @Test
    fun receiptWithProductNameLabelIsParsedWithoutPrefix() {
        val text = """
            롯데면세점 인도장 영수증
            상품명: 설화수 윤조에센스 50ml
            수량 1   ${'$'}89.00
            교환권번호: 1234-5678
            출국일: 2027-02-15 16:05 KE703
        """.trimIndent()
        val items = ImportParser.parse(text, channelHint = "오프라인")
        assertEquals(1, items.size)
        val p = items[0]
        assertEquals("설화수 윤조에센스 50ml", p.name)
        assertEquals(89.0, p.priceUsd, 0.001)
        assertEquals("1234-5678", p.voucherNo)
        assertEquals("2027-02-15", p.pickupDate)
        assertEquals("16:05", p.departureTime)
        assertEquals("KE703", p.flightNo)
        assertEquals("롯데면세점", p.store)
        // 머리글("... 영수증")을 상품명으로 잡지 않는다
        assertFalse(p.name.contains("영수증"))
    }

    @Test
    fun krwOnlyReceiptWithWonSignIsParsed() {
        val text = """
            신세계면세점
            * 상품명：라네즈 립 마스크 3개입
            수량 2   ￦２４，０００
            인도번호 AB123456
            출국일시 2027-03-01 09:30 LJ703
        """.trimIndent()
        val items = ImportParser.parse(text, channelHint = "오프라인")
        assertEquals(1, items.size)
        val p = items[0]
        assertEquals("라네즈 립 마스크 3개입", p.name)
        assertEquals(24000.0, p.priceKrw, 0.001)
        assertEquals("AB123456", p.voucherNo)
        assertEquals("2027-03-01", p.pickupDate)
        assertEquals("09:30", p.departureTime)
        assertEquals("LJ703", p.flightNo)
        assertEquals("신세계면세점", p.store)
    }

    @Test
    fun twoItemReceiptAssignsEachNameToItsOwnPrice() {
        val text = """
            신세계면세점
            상품명: 설화수 자음생세럼 50ml
            수량 1 ${'$'}95.00
            상품명: 라네즈 립 마스크
            수량 2 ${'$'}24.00
            교환권번호: 8801-2233
            출국일: 2027-02-15 16:05 MU268
        """.trimIndent()
        val items = ImportParser.parse(text, channelHint = "오프라인")
        assertEquals(2, items.size)
        val a = items.first { it.name.contains("설화수") }
        val b = items.first { it.name.contains("라네즈") }
        assertEquals(95.0, a.priceUsd, 0.001)
        assertEquals(24.0, b.priceUsd, 0.001)
        assertEquals(0.0, a.listPriceUsd, 0.001)
        assertEquals(0.0, b.listPriceUsd, 0.001)
        assertEquals("8801-2233", a.voucherNo)
        assertEquals("8801-2233", b.voucherNo)
    }

    @Test
    fun spacedFlightAndDateFirstDepartureTimeAreRecognized() {
        val text = """
            현대면세점
            상품명: 구찌 마몽 미니백
            ${'$'}1,250.00
            출국일시 2027-04-02 18:40 OZ 102
        """.trimIndent()
        val items = ImportParser.parse(text, channelHint = "오프라인")
        assertEquals(1, items.size)
        val p = items[0]
        assertEquals("구찌 마몽 미니백", p.name)
        assertEquals(1250.0, p.priceUsd, 0.001)
        assertEquals("2027-04-02", p.pickupDate)
        assertEquals("18:40", p.departureTime)
        assertEquals("OZ102", p.flightNo)
        assertEquals("현대면세점", p.store)
    }

    @Test
    fun eCouponAndPickupNumberVariantsAreExtracted() {
        val a = ImportParser.parse(
            "신세계면세점\n상품명: 향수\n${'$'}50.00\ne-교환권 번호: 9988-7766",
            channelHint = "오프라인"
        )[0]
        assertEquals("9988-7766", a.voucherNo)
        val b = ImportParser.parse(
            "롯데면세점\n상품명: 크림\n${'$'}30.00\n픽업 번호 AB-12345",
            channelHint = "오프라인"
        )[0]
        assertEquals("AB-12345", b.voucherNo)
    }

    @Test
    fun receiptHeaderAndGuideLinesAreNotTakenAsProductNames() {
        val text = """
            신라면세점
            면세품 인도장 안내
            영수증
            고객센터 1688-0000
            상품명: 조말론 코롱 100ml
            ${'$'}140.00
        """.trimIndent()
        val items = ImportParser.parse(text, channelHint = "오프라인")
        assertEquals(1, items.size)
        assertEquals("조말론 코롱 100ml", items[0].name)
        assertTrue(ImportParser.isUiTextName("영수증"))
    }
}
