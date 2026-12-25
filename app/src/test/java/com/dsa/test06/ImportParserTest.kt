package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportParserTest {

    private fun shinshegaeOnlineBlock(): String = """
===ITEM===
NAMEHINT: [설화수] 자음생세럼 50ml
ORDERMETA: 주문번호 2026122400001234 | 주문일 2026-12-20 | 출국일 2026-12-28 | 항공편 KE703 | 출국시간 10:15 | 인도장 인천공항 제1터미널 27번 게이트 | 신세계면세점
설화수
자음생세럼
50ml
${'$'}85.00
정가 ${'$'}110.00
₩115,000
주문상태 주문완료
===FULL===
신세계면세점 마이페이지 주문/인도내역
전체 주문완료 수령완료
설화수 자음생세럼 50ml ${'$'}85.00
""".trimIndent()

    @Test
    fun parseShinshegaeOnlineCardWithMeta() {
        val items = ImportParser.parse(shinshegaeOnlineBlock(), "신세계면세점", "온라인", forceChannel = true)
        assertEquals(1, items.size)
        val p = items[0]
        assertEquals("신세계면세점", p.store)
        assertEquals("온라인", p.channel)
        assertEquals("설화수", p.brand)
        assertEquals("자음생세럼 50ml", p.name)
        assertEquals("50ml", p.option)
        assertEquals(85.0, p.priceUsd, 0.001)
        assertEquals(110.0, p.listPriceUsd, 0.001)
        assertEquals(115000.0, p.priceKrw, 0.001)
        assertEquals("2026122400001234", p.orderNo)
        assertEquals("2026-12-28", p.pickupDate)
        assertEquals("2026-12-20", p.purchaseDate)
        assertEquals("KE703", p.flightNo)
        assertEquals("10:15", p.departureTime)
        assertTrue(p.location.contains("인천공항"))
        assertEquals("주문완료", p.status)
        assertFalse(p.isReceived())
        assertTrue(p.isPendingPickup())
    }

    @Test
    fun orderMetaSuppliesOrderNumberDateLocationAndStatusWhenCardBodyLacksThem() {
        val block = """
===ITEM===
NAMEHINT: 구찌 마몽 미니백
ORDERMETA: 주문번호 2026122400099 | 교환권번호 8801234567 | 출국일 2026-12-29 | 인도장 명동점 인도데스크 | 신세계면세점
구찌
마몽 미니백
수령대기
===FULL===
신세계면세점
""".trimIndent()
        val items = ImportParser.parse(block, "신세계면세점", "오프라인", forceChannel = true)
        assertEquals(1, items.size)
        val p = items[0]
        assertEquals("오프라인", p.channel)
        assertEquals("2026122400099", p.orderNo)
        assertEquals("8801234567", p.voucherNo)
        assertEquals("2026-12-29", p.pickupDate)
        assertTrue(p.location.contains("명동점"))
        assertEquals("수령대기", p.status)
        assertFalse(p.isReceived())
    }

    @Test
    fun offlinePriceLessCardCollectedOnlyWhenMetaExists() {
        val withMeta = """
===ITEM===
NAMEHINT: 조말론 우드 세이지 앤 씨 솔트 코롱
ORDERMETA: 주문번호 2026122400777 | 주문완료
조말론 우드 세이지 앤 씨 솔트 코롱
주문완료
===FULL===
""".trimIndent()
        val withoutMeta = """
===ITEM===
NAMEHINT: 그냥 안내 문구 카드
이벤트 참여 안내
===FULL===
""".trimIndent()
        assertEquals(1, ImportParser.parse(withMeta, "신세계면세점", "오프라인", true).size)
        assertEquals(0, ImportParser.parse(withoutMeta, "신세계면세점", "오프라인", true).size)
    }

    @Test
    fun statusDetectionDoesNotMistakeFilterOrFaqTextForReceived() {
        // 상단 상태 필터(전체/주문완료/수령완료)와 카드 배지(주문완료)
        assertEquals("주문완료", ImportParser.detectStatus("전체 주문완료 수령완료\n자음생세럼\n주문완료"))
        // 라벨 줄
        assertEquals("수령완료", ImportParser.detectStatus("주문상태 수령완료"))
        // 긴 안내 문장 속 "수령완료"보다 진행 상태 배지 우선
        assertEquals("주문완료", ImportParser.detectStatus("출국 후 수령완료 처리됩니다\n주문완료"))
        // 긴 FAQ 문장 속 상품 준비 중
        assertEquals("상품준비중", ImportParser.detectStatus("주문 상태가 '상품 준비 중'으로 표시되고 있습니다. 정상적으로 수령할 수 있습니다."))
        // 진행 상태들
        assertEquals("인도장도착", ImportParser.detectStatus("인도장 도착"))
        assertEquals("운송중", ImportParser.detectStatus("운송 중"))
        assertEquals("수령대기", ImportParser.detectStatus("수령 대기"))
        assertEquals("교환권발급", ImportParser.detectStatus("교환권발급"))
        assertEquals("미수령", ImportParser.detectStatus("미수령"))
        assertEquals("주문취소", ImportParser.detectStatus("주문취소"))
        assertEquals("취소완료", ImportParser.detectStatus("취소 완료"))
        assertEquals("상품준비중", ImportParser.detectStatus("상품 준비 중"))
        assertEquals("교환권발급완료", ImportParser.detectStatus("교환권 발급 완료"))
    }

    @Test
    fun receivedStatusClassification() {
        assertEquals("수령완료", ImportParser.detectStatus("수령완료"))
        assertEquals("인도완료", ImportParser.detectStatus("인도 완료"))
        assertEquals("출국완료", ImportParser.detectStatus("출국완료"))
        assertEquals("결제취소", ImportParser.detectStatus("결제취소"))
    }

    @Test
    fun channelDetectionAndForcedTabChannel() {
        assertEquals("온라인", ImportParser.detectChannel("온라인몰 주문"))
        assertEquals("오프라인", ImportParser.detectChannel("오프라인 지점 구매"))
        assertEquals("", ImportParser.detectChannel("온라인 / 오프라인 전체"))
        assertEquals("출국장", ImportParser.detectChannel("아무 말", "출국장"))

        val block = """
===ITEM===
NAMEHINT: [구찌] GG 마몽 카드홀더
ORDERMETA: 주문번호 2026122400555 | 주문완료
구찌 GG 마몽 카드홀더
${'$'}210.00
===FULL===
""".trimIndent()
        val online = ImportParser.parse(block, "신세계면세점", "온라인", forceChannel = true)[0]
        val dep = ImportParser.parse(block, "신세계면세점", "출국장", forceChannel = true)[0]
        val arr = ImportParser.parse(block, "신세계면세점", "입국장", forceChannel = true)[0]
        assertEquals("온라인", online.channel)
        assertEquals("출국장", dep.channel)
        assertEquals("입국장", arr.channel)
    }

    @Test
    fun junkServiceAndMyPickItemsAreFilteredOut() {
        val junk = """
===ITEM===
NAMEHINT: SSGDF서비스 마이픽
SSGDF서비스
마이픽
${'$'}1.00
주문완료
===FULL===
SSGDF서비스 마이픽 ${'$'}1.00
""".trimIndent()
        assertTrue(ImportParser.parse(junk, "신세계면세점", "온라인", true).isEmpty())

        val real = Purchase(name = "윤조에센스 90ml", brand = "설화수", priceUsd = 120.0)
        assertFalse(ImportParser.isJunkItem(real))
        assertTrue(ImportParser.isStoredJunk(Purchase(name = "SSGDF서비스 - 마이픽", priceUsd = 1.0)))
        assertFalse(ImportParser.isStoredJunk(real))
        // 화면 읽기 JS에도 배너·마이픽 제외 규칙이 들어 있어야 한다
        val js = OrderTabs.readPageJs()
        assertTrue(js.contains("마이픽"))
        assertTrue(js.contains("출석체크"))
    }

    @Test
    fun laterItemDoesNotInheritFirstOrdersOrderNumber() {
        val text = """
===ITEM===
NAMEHINT: [설화수] 윤조에센스 90ml
ORDERMETA: 주문번호 2026122400001111 | 주문완료
설화수 윤조에센스
${'$'}120.00
===ITEM===
NAMEHINT: [조말론] 잉글리쉬 페어 코롱 30ml
조말론 잉글리쉬 페어 코롱
${'$'}70.00
===FULL===
주문번호 2026122400001111
""".trimIndent()
        val items = ImportParser.parse(text, "신세계면세점", "온라인", forceChannel = true)
        assertEquals(2, items.size)
        assertEquals("2026122400001111", items[0].orderNo)
        assertEquals("", items[1].orderNo)
    }

    @Test
    fun purchaseDateIsNotMistakenForPickupDate() {
        val block = """
===ITEM===
NAMEHINT: [설화수] 탄력크림
ORDERMETA: 주문번호 2026122400002222 | 주문일 2026-12-01 | 주문완료
설화수 탄력크림
${'$'}60.00
===FULL===
주문일 2026-12-01
""".trimIndent()
        val p = ImportParser.parse(block, "신세계면세점", "온라인", true)[0]
        assertEquals("2026-12-01", p.purchaseDate)
        assertEquals("", p.pickupDate)
    }

    @Test
    fun couponAndPointLinesAreNotUsedAsPrice() {
        val block = """
===ITEM===
NAMEHINT: [설화수] 자음생크림
ORDERMETA: 주문번호 2026122400003333 | 주문완료
설화수 자음생크림
${'$'}98.00
쿠폰할인 -${'$'}5.00
적립금 3,000원
===FULL===
""".trimIndent()
        val p = ImportParser.parse(block, "신세계면세점", "온라인", true)[0]
        assertEquals(98.0, p.priceUsd, 0.001)
        assertEquals(0.0, p.priceKrw, 0.001)
    }

    @Test
    fun plainTextOrderListIsParsed() {
        val text = """
신세계면세점
[조말론] 잉글리쉬 페어 앤 프리지아 코롱 100ml
${'$'}120.00
${'$'}150.00
₩160,000
주문번호 2026122400011
출국일 2026-12-30
주문완료
""".trimIndent()
        val items = ImportParser.parse(text, "신세계면세점", "온라인")
        assertEquals(1, items.size)
        val p = items[0]
        assertEquals("조말론", p.brand)
        assertTrue(p.name.contains("잉글리쉬 페어"))
        assertEquals(120.0, p.priceUsd, 0.001)
        assertEquals(150.0, p.listPriceUsd, 0.001)
        assertEquals("2026122400011", p.orderNo)
        assertEquals("2026-12-30", p.pickupDate)
        assertEquals("주문완료", p.status)
    }

    @Test
    fun plainTextWithOnlyOneDollarServiceBannerReturnsEmpty() {
        val text = "SSGDF서비스\n마이픽\n${'$'}1.00"
        assertTrue(ImportParser.parse(text, "신세계면세점", "온라인").isEmpty())
    }

    @Test
    fun voucherNumberVariants() {
        val a = ImportParser.parse(
            "===ITEM===\nNAMEHINT: 구찌 벨트\nORDERMETA: 교환권 번호: 1234-5678 | 주문완료\n구찌 벨트\n${'$'}45.00\n===FULL===\n",
            "신세계면세점", "오프라인", true
        )[0]
        assertEquals("1234-5678", a.voucherNo)
        val b = ImportParser.parse(
            "===ITEM===\nNAMEHINT: 구찌 벨트\nORDERMETA: 인도번호 AB123456 | 주문완료\n구찌 벨트\n${'$'}45.00\n===FULL===\n",
            "신세계면세점", "오프라인", true
        )[0]
        assertEquals("AB123456", b.voucherNo)
    }

    @Test
    fun blockWithoutNameHintStillFindsProductNameFromBody() {
        val block = """
===ITEM===
ORDERMETA: 주문번호 2026122400444 | 출국일 2026-12-27 | 주문완료
[헤라] 블랙 쿠션 파운데이션
${'$'}52.00
${'$'}65.00
===FULL===
""".trimIndent()
        val items = ImportParser.parse(block, "신세계면세점", "온라인", true)
        assertEquals(1, items.size)
        val p = items[0]
        assertEquals("헤라", p.brand)
        assertTrue(p.name.contains("블랙 쿠션"))
        assertEquals(52.0, p.priceUsd, 0.001)
        assertEquals(65.0, p.listPriceUsd, 0.001)
        assertEquals("2026122400444", p.orderNo)
    }

    @Test
    fun priceAndUnitPriceAreSplitIntoSaleAndListPrice() {
        val block = """
===ITEM===
NAMEHINT: [설화수] 윤조에센스 90ml
ORDERMETA: 주문번호 2026122400222 | 주문완료
설화수 윤조에센스 90ml
정가 ${'$'}158
할인가 ${'$'}107.44
80,292원
===FULL===
""".trimIndent()
        val p = ImportParser.parse(block, "신세계면세점", "온라인", true)[0]
        assertEquals(107.44, p.priceUsd, 0.01)
        assertEquals(158.0, p.listPriceUsd, 0.01)
        assertEquals(80292.0, p.priceKrw, 0.01)
    }

    @Test
    fun locationPrefixIsCleaned() {
        val p = ImportParser.parse(
            "===ITEM===\nNAMEHINT: 코치 크로스백\nORDERMETA: 주문번호 2026122400888 | 인도장 위치 인천공항 T2 25번 게이트 | 주문완료\n코치 크로스백\n${'$'}65.00\n===FULL===\n",
            "신세계면세점", "출국장", true
        )[0]
        assertTrue(p.location.startsWith("인천공항"))
    }

    // ---- 신세계면세점 오프라인 지점 주문 카드(li.frmSel) 실측 DOM 회귀 ----
    // 2026-12-25 실측 initMyOffOrderList 카드 구조:
    //   li.frmSel > .info > em.date / .prodFlag .flag.branch / strong.name /
    //   ul.stateList(li>strong.tit=교환권번호→.dateInfo, strong.tit=출국정보→b[aria-label=출국일|출국시간|편명],
    //                li>strong.tit=주문상태→span.state) / .priceArea em.dollar, em.won
    // readPageJs가 이 구조에서 뽑아 보내는 ===ITEM=== 블록과 같은 모양으로 만든다.
    private fun ssgOffBlock(
        date: String, branch: String, name: String, voucher: String,
        depDate: String, depTime: String, flight: String, status: String,
        usd: String, krw: String
    ): String = """
===ITEM===
NAMEHINT: $name
ORDERMETA: 구매일 $date | 수령장소 $branch | 교환권번호 $voucher | 출국일 $depDate | 출국시간 $depTime | 편명 $flight | 주문상태 $status | 신세계면세점
$name
$date
$branch
$voucher
$depDate
$depTime
$flight
$status
$usd
$krw
""".trimIndent()

    private val ssgStatusFilterLine =
        "전체 주문완료 상품준비중 상품이동중 인도장도착 인도완료 상품미인도 미인도반입 " +
            "취소접수 취소처리중 취소완료 주문취소 결제실패"

    // 2026-12-25 03:00 KST 실측 신세계면세점 오프라인 지점(initMyOffOrderList) 주문 카드 HTML.
    // (인도완료·취소완료 카드도 같은 li.frmSel 구조에 상태·값만 다르다)
    private val ssgOffHtmlSample = """
<li class="frmSel frmSmall">
  <div class="con"><div class="info">
    <div class="checkBoxArea">
      <input type="checkbox" data-bill_no="0526122216700002" name="checkprod" id="202702151605MU268052612221670002">
      <label for="202702151605MU268052612221670002">선택</label>
    </div>
    <em class="date">2026.12.22</em>
    <span class="prodFlag"><span class="flag branch branch1">명동점</span></span>
    <strong class="name">알로에99%촉촉수딩젤2</strong>
    <ul class="stateList">
      <li><strong class="tit">교환권번호</strong><span class="dateInfo" role="text">0526122216700002</span></li>
      <li><strong class="tit">출국정보</strong><span class="dateInfo" role="text">
        <b aria-label="출국일">2027.02.15 </b><b aria-label="출국시간">16:05</b><b aria-label="편명">MU268</b>
      </span></li>
      <li><strong class="tit">주문상태</strong><span class="state state_B">주문완료</span></li>
    </ul>
    <div class="priceArea"><div class="priceDetaileArea">
      <em class="dollar" aria-label="USD">${'$'}2</em><em class="won" aria-label="KRW" role="text">2,681<b>원</b></em>
    </div></div>
  </div></div>
</li>
""".trimIndent()

    @Test
    fun readPageJsSelectorsCoverRealOfflineCardHtml() {
        val js = OrderTabs.readPageJs()
        // 실측 HTML의 카드 컨테이너·필드 클래스가 readPageJs 셀렉터에 그대로 들어 있어야 한다
        listOf("li.frmSel", "strong.name", "em.date", ".prodFlag .flag.branch",
            ".stateList", "strong.tit", ".dateInfo", "b[aria-label]", "출국일", "출국시간", "편명",
            "span.state", ".stateList .state", "em.dollar", "em.won", "data-bill_no").forEach {
            assertTrue("실측 HTML 필드 '$it' 가 readPageJs 셀렉터에 없음", js.contains(it))
        }
        listOf("frmSel", "data-bill_no", "em class=\"date\"", "flag branch", "strong class=\"name\"",
            "stateList", "dateInfo", "aria-label=\"출국일\"", "aria-label=\"출국시간\"", "aria-label=\"편명\"",
            "state state_B", "priceArea", "em class=\"dollar\"", "em class=\"won\"").forEach {
            assertTrue("실측 HTML 샘플에 '$it' 없음", ssgOffHtmlSample.contains(it))
        }
    }

    @Test
    fun shinsegaeOfflineFiveCardsFromRealDomAreParsed() {
        // 실측 12건 중 5건: 알로에99%촉촉수딩젤2 주문완료 3건(교환권번호·구매일만 다름)
        // + 인도완료 1건 + 취소완료 1건
        val blocks = listOf(
            ssgOffBlock("2026.12.22", "명동점", "알로에99%촉촉수딩젤2", "0526122216700002",
                "2027.02.15", "16:05", "MU268", "주문완료", "${'$'}2", "2,681원"),
            ssgOffBlock("2026.12.20", "명동점", "알로에99%촉촉수딩젤2", "0526122016700005",
                "2027.02.15", "16:05", "MU268", "주문완료", "${'$'}2", "2,681원"),
            ssgOffBlock("2026.12.18", "명동점", "알로에99%촉촉수딩젤2", "0526121816700003",
                "2027.02.15", "16:05", "MU268", "주문완료", "${'$'}2", "2,681원"),
            ssgOffBlock("2026.10.05", "인천공항1터미널점", "알로에99%촉촉수딩젤2", "0526100516700001",
                "2026.10.20", "09:30", "KE123", "인도완료", "${'$'}2", "2,681원"),
            ssgOffBlock("2026.09.01", "명동점", "알로에99%촉촉수딩젤2", "0526090116700001",
                "2026.09.15", "13:40", "OZ456", "취소완료", "${'$'}2", "2,681원")
        )
        val text = blocks.joinToString("\n") + "\n===FULL===\n" + ssgStatusFilterLine
        val items = ImportParser.parse(text, "신세계면세점", "오프라인", forceChannel = true)

        // 같은 상품명·가격($2/2,681원)이어도 교환권번호가 달라 5건 모두 살아 있어야 한다
        assertEquals(5, items.size)

        val pending = items.filter { it.status == "주문완료" }
        assertEquals(3, pending.size)
        assertEquals(
            setOf("0526122216700002", "0526122016700005", "0526121816700003"),
            pending.map { it.voucherNo }.toSet()
        )
        pending.forEach { p ->
            assertEquals("알로에99%촉촉수딩젤2", p.name)
            assertEquals("신세계면세점", p.store)
            assertEquals("오프라인", p.channel)
            assertEquals("명동점", p.location)
            assertEquals(2.0, p.priceUsd, 0.001)
            assertEquals(2681.0, p.priceKrw, 0.001)
            assertEquals("2027-02-15", p.pickupDate)
            assertEquals("16:05", p.departureTime)
            assertEquals("MU268", p.flightNo)
            assertFalse(p.isReceived())
            assertTrue(p.isPendingPickup())
        }
        // 구매일(em.date) 3건이 각각 보존된다
        assertEquals("2026-12-22", pending.first { it.voucherNo == "0526122216700002" }.purchaseDate)
        assertEquals("2026-12-20", pending.first { it.voucherNo == "0526122016700005" }.purchaseDate)
        assertEquals("2026-12-18", pending.first { it.voucherNo == "0526121816700003" }.purchaseDate)

        val received = items.first { it.status == "인도완료" }
        assertEquals("인천공항1터미널점", received.location)
        assertEquals("KE123", received.flightNo)
        assertEquals("2026-10-20", received.pickupDate)
        assertTrue(received.isReceived())
        assertFalse(received.isPendingPickup())

        val canceled = items.first { it.status == "취소완료" }
        assertTrue(canceled.isReceived())
        assertTrue(canceled.isCanceled())
        assertFalse(canceled.isPendingPickup())
    }

    @Test
    fun shinsegaeOfflineArrivalChannelHintIsPreserved() {
        val block = ssgOffBlock("2026.12.22", "명동점", "알로에99%촉촉수딩젤2", "0526122216700002",
            "2027.02.15", "16:05", "MU268", "주문완료", "${'$'}2", "2,681원")
        val p = ImportParser.parse(block, "신세계면세점", "오프라인 입국장", forceChannel = true)[0]
        assertEquals("오프라인 입국장", p.channel)
        assertEquals("오프라인 입국장", ImportParser.detectChannel("아무 말", "오프라인 입국장"))
    }

    @Test
    fun shinsegaeNewOrderStatusesAreDetected() {
        assertEquals("상품이동중", ImportParser.detectStatus("주문상태 상품이동중"))
        assertEquals("상품미인도", ImportParser.detectStatus("주문상태 상품미인도"))
        assertEquals("미인도반입", ImportParser.detectStatus("주문상태 미인도반입"))
        assertEquals("취소접수", ImportParser.detectStatus("주문상태 취소접수"))
        assertEquals("취소처리중", ImportParser.detectStatus("주문상태 취소처리중"))
        assertEquals("결제실패", ImportParser.detectStatus("주문상태 결제실패"))
        assertEquals("인도장도착", ImportParser.detectStatus("주문상태 인도장도착"))
        assertEquals("인도완료", ImportParser.detectStatus("주문상태 인도완료"))
        // 상단 상태 필터 select 전체 목록이 섞인 문구는 상태로 읽지 않는다
        assertEquals("", ImportParser.detectStatus(ssgStatusFilterLine))
        assertEquals("주문완료", ImportParser.detectStatus(ssgStatusFilterLine + "\n주문상태 주문완료"))
        assertEquals("상품이동중", ImportParser.detectStatus(ssgStatusFilterLine + "\n주문상태 상품이동중"))
    }

    // ---- v1.23: 버튼/UI 문구 블랙리스트 · 유효 주문 · 로드 마이그레이션 ----

    @Test
    fun uiButtonTextsAreRecognizedAsNotProductNames() {
        listOf("전자영수증 / 교환권 보기", "전자영수증", "교환권 보기", "출국정보변경", "선택", "상세보기", "영수증 보기").forEach {
            assertTrue("'$it' 는 UI 문구여야 함", ImportParser.isUiTextName(it))
        }
        listOf("알로에99%촉촉수딩젤2", "윤조에센스 90ml", "조말론 우드 세이지 앤 씨 솔트 코롱", "교환권 세트").forEach {
            assertFalse("'$it' 는 상품명이어야 함", ImportParser.isUiTextName(it))
        }
    }

    @Test
    fun blockWhoseNameHintIsButtonTextFallsBackToRealProductName() {
        val block = """
===ITEM===
NAMEHINT: 전자영수증 / 교환권 보기
ORDERMETA: 구매일 2026.12.22 | 수령장소 명동점 | 교환권번호 0526122216700002 | 출국일 2027.02.15 | 출국시간 16:05 | 편명 MU268 | 주문상태 주문완료 | 신세계면세점
전자영수증 / 교환권 보기
알로에99%촉촉수딩젤2
2026.12.22
명동점
0526122216700002
${'$'}2
2,681원
주문완료
===FULL===
""".trimIndent()
        val items = ImportParser.parse(block, "신세계면세점", "오프라인", forceChannel = true)
        assertEquals(1, items.size)
        val p = items[0]
        assertEquals("알로에99%촉촉수딩젤2", p.name)
        assertEquals("2027-02-15", p.pickupDate)
        assertEquals("2026-12-22", p.purchaseDate)
        assertEquals("MU268", p.flightNo)
        assertEquals("16:05", p.departureTime)
        assertEquals("명동점", p.location)
        assertEquals("0526122216700002", p.voucherNo)
        assertFalse(ImportParser.isUiTextName(p.name))
    }

    @Test
    fun blockWithOnlyButtonTextLeftProducesNoItem() {
        val block = """
===ITEM===
NAMEHINT: 전자영수증 / 교환권 보기
ORDERMETA: 교환권번호 0526122216700002 | 신세계면세점
전자영수증 / 교환권 보기
출국정보변경
상세보기
${'$'}2
===FULL===
""".trimIndent()
        val items = ImportParser.parse(block, "신세계면세점", "오프라인", forceChannel = true)
        assertTrue(items.none { ImportParser.isUiTextName(it.name) })
    }

    @Test
    fun validOrderRequiresAtLeastTwoOfNamePriceVoucher() {
        assertFalse(ImportParser.isValidOrder(Purchase(name = "알로에99%촉촉수딩젤2")))
        assertTrue(ImportParser.isValidOrder(Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0)))
        assertTrue(ImportParser.isValidOrder(Purchase(name = "알로에99%촉촉수딩젤2", voucherNo = "V1")))
        assertTrue(ImportParser.isValidOrder(Purchase(name = "알로에99%촉촉수딩젤2", priceKrw = 2681.0, voucherNo = "V1")))
        // 가격+교환권 2개면 유효 주문(상품명만 없는 카드)
        assertTrue(ImportParser.isValidOrder(Purchase(priceUsd = 2.0, voucherNo = "V1")))
        assertFalse(ImportParser.isValidOrder(Purchase(name = "전자영수증 / 교환권 보기", priceUsd = 2.0)))
    }

    @Test
    fun sanitizeStoredBlanksUiTitleAndWrongSameDayPastDeparture() {
        val today = java.time.LocalDate.of(2026, 12, 25)
        val list = mutableListOf(
            Purchase(name = "전자영수증 / 교환권 보기", voucherNo = "0526122216700002", priceUsd = 2.0,
                priceKrw = 2681.0, purchaseDate = "2026-12-22", pickupDate = "2026-12-22",
                status = "주문완료", store = "신세계면세점", person = "박현주"),
            Purchase(name = "알로에99%촉촉수딩젤2", voucherNo = "OK1", priceUsd = 2.0,
                purchaseDate = "2026-12-20", pickupDate = "2027-02-15", status = "주문완료", person = "박현주")
        )
        assertTrue(ImportParser.sanitizeStored(list, today))
        assertEquals("", list[0].name)
        assertEquals("", list[0].pickupDate)
        assertEquals("2026-12-22", list[0].purchaseDate)
        // 정상 항목은 그대로
        assertEquals("알로에99%촉촉수딩젤2", list[1].name)
        assertEquals("2027-02-15", list[1].pickupDate)
        // 다시 돌려도 바뀌는 게 없다
        assertFalse(ImportParser.sanitizeStored(list, today))
    }

    @Test
    fun sanitizeStoredMergesDuplicateOrderKeepingRealName() {
        val today = java.time.LocalDate.of(2026, 12, 25)
        val list = mutableListOf(
            Purchase(name = "전자영수증 / 교환권 보기", voucherNo = "0526122216700002", priceUsd = 2.0,
                priceKrw = 2681.0, purchaseDate = "2026-12-22", pickupDate = "2026-12-22",
                status = "주문완료", store = "신세계면세점", person = "박현주"),
            Purchase(name = "알로에99%촉촉수딩젤2", voucherNo = "0526122216700002", priceUsd = 2.0,
                priceKrw = 2681.0, purchaseDate = "2026-12-22", pickupDate = "2027-02-15", flightNo = "MU268",
                location = "명동점", status = "주문완료", store = "신세계면세점", person = "박현주")
        )
        assertTrue(ImportParser.sanitizeStored(list, today))
        assertEquals(1, list.size)
        assertEquals("알로에99%촉촉수딩젤2", list[0].name)
        assertEquals("2027-02-15", list[0].pickupDate)
        assertEquals("MU268", list[0].flightNo)
        assertEquals("명동점", list[0].location)
    }

    @Test
    fun readPageJsGuardsAgainstButtonTextNamesAndCountsOnlyValidOrders() {
        val js = OrderTabs.readPageJs()
        listOf("uiTextRe", "nScore", "pScore", "vScore", "stateLiText", "b[aria-label],[aria-label]", "docImgs").forEach {
            assertTrue("readPageJs 에 '$it' 없음", js.contains(it))
        }
    }

    // ---- v1.24: 이미지 상대경로·상품링크 해석 ----

    @Test
    fun relativeImageAndProductLinkAreResolvedAgainstStoreBase() {
        val block = """
===ITEM===
NAMEHINT: 알로에99%촉촉수딩젤2
IMG: /upload/item/alo.jpg
LINK: /kr/product/12345
ORDERMETA: 구매일 2026.12.22 | 수령장소 명동점 | 교환권번호 0526122216700002 | 출국일 2027.02.15 | 출국시간 16:05 | 편명 MU268 | 주문상태 주문완료 | 신세계면세점
알로에99%촉촉수딩젤2
2026.12.22
명동점
0526122216700002
2027.02.15
16:05
MU268
주문완료
${'$'}2
2,681원
===FULL===
""".trimIndent()
        val p = ImportParser.parse(block, "신세계면세점", "오프라인", true)[0]
        assertEquals("https://www.ssgdfs.com/upload/item/alo.jpg", p.imageUrl)
        assertEquals("https://www.ssgdfs.com/kr/product/12345", p.productUrl)
        assertEquals("주문완료", p.status)

        val proto = ImportParser.parse(
            block.replace("/upload/item/alo.jpg", "//cdn.ssgdfs.com/alo.jpg"),
            "신세계면세점", "오프라인", true
        )[0]
        assertEquals("https://cdn.ssgdfs.com/alo.jpg", proto.imageUrl)
    }

    // ---- v1.30: 신세계 오프라인 지점 실측 12건 회귀 (주문완료 3 + 인도완료 8 + 취소완료 1) ----

    @Test
    fun shinsegaeOfflineTwelveRealOrdersStayTwelveValidOrders() {
        val blocks = mutableListOf<String>()
        // 주문완료 3건 (실측 교환권번호·구매일)
        blocks += ssgOffBlock("2026.12.22", "명동점", "알로에99%촉촉수딩젤2", "0526122216700002",
            "2027.02.15", "16:05", "MU268", "주문완료", "${'$'}2", "2,681원")
        blocks += ssgOffBlock("2026.12.20", "명동점", "알로에99%촉촉수딩젤2", "0526122016700005",
            "2027.02.15", "16:05", "MU268", "주문완료", "${'$'}2", "2,681원")
        blocks += ssgOffBlock("2026.12.18", "명동점", "알로에99%촉촉수딩젤2", "0526121816700003",
            "2027.02.15", "16:05", "MU268", "주문완료", "${'$'}2", "2,681원")
        // 인도완료 8건
        for (i in 1..8) {
            val dn = (i + 3).toString().padStart(2, '0')
            blocks += ssgOffBlock("2026.11.$dn", "인천공항1터미널점", "알로에99%촉촉수딩젤2",
                "0526110${dn}1670000$i", "2026.12.$dn", "09:30", "KE123", "인도완료", "${'$'}2", "2,681원")
        }
        // 취소완료 1건
        blocks += ssgOffBlock("2026.09.01", "명동점", "알로에99%촉촉수딩젤2", "0526090116700001",
            "2026.09.15", "13:40", "OZ456", "취소완료", "${'$'}2", "2,681원")

        val text = blocks.joinToString("\n") + "\n===FULL===\n" + ssgStatusFilterLine
        val items = ImportParser.parse(text, "신세계면세점", "오프라인", forceChannel = true)
        assertEquals(12, items.size)
        assertEquals(12, OrderTabs.validCount(items))
        assertEquals(3, items.count { it.status == "주문완료" })
        assertEquals(8, items.count { it.status == "인도완료" })
        assertEquals(1, items.count { it.status == "취소완료" })
        assertEquals(12, items.map { it.voucherNo }.toSet().size)
    }

    // ---- v1.31: 롯데 모바일 주문 아코디언(dt 요약 + 숨은 dd 상세) 회귀 ----

    @Test
    fun lotteAccordionHiddenDetailGivesValidOrderWithNamePriceVoucher() {
        // readPageJs 가 dl(dt+숨은 dd)을 한 카드로 합쳐 만든 ===ITEM=== 블록과 같은 모양
        val block = """
===ITEM===
NAMEHINT: [설화수] 윤조에센스 90ml
ORDERMETA: 주문번호 2609650000000000 2026.12.20 결제금액 ${'$'}120.00 주문완료 | 교환권번호 | 주문완료 | 출국일 | 2027.02.15 | 출국정보 | 16:05 / MU268 / 인천공항 T1
주문번호 2609650000000000 2026.12.20 결제금액 ${'$'}120.00 주문완료
교환권번호
26096500001234567
주문완료
설화수
윤조에센스 90ml
옵션
1개
판매가
${'$'}120.00
정상가
${'$'}140.00
출국일
2027.02.15
출국정보
16:05 / MU268 / 인천공항 T1
주문상세
취소신청
===FULL===
총 4건
""".trimIndent()
        val items = ImportParser.parse(block, "롯데면세점", channelHint = "온라인", forceChannel = true)
        assertEquals(1, items.size)
        val p = items[0]
        assertEquals(1, OrderTabs.validCount(items))
        assertEquals("롯데면세점", p.store)
        assertEquals("온라인", p.channel)
        assertEquals("설화수", p.brand)
        assertEquals("윤조에센스 90ml", p.name)
        assertEquals(120.0, p.priceUsd, 0.001)
        assertEquals(140.0, p.listPriceUsd, 0.001)
        assertEquals("2609650000000000", p.orderNo)
        assertEquals("26096500001234567", p.voucherNo)
        assertEquals("2027-02-15", p.pickupDate)
        assertEquals("MU268", p.flightNo)
        assertEquals("16:05", p.departureTime)
        assertEquals("주문완료", p.status)
        assertTrue(p.isPendingPickup())
        assertFalse(ImportParser.isJunkItem(p))
    }

    @Test
    fun summaryCardWithTotalLineAndNameHintIsNotDroppedAnyMore() {
        // v1.30까지는 '결제금액' 요약 줄이 있고 본문에 상품명 줄이 없으면 isTotalOnly 로 버렸다.
        // v1.31부터는 NAMEHINT(상품명 힌트)가 있으면 유지한다.
        val block = """
===ITEM===
NAMEHINT: [설화수] 윤조에센스 90ml
ORDERMETA: 주문번호 2609650000000000 | 주문완료
주문번호 2609650000000000 2026.12.20 결제금액 ${'$'}120.00 주문완료
===FULL===
""".trimIndent()
        val items = ImportParser.parse(block, "롯데면세점", channelHint = "온라인", forceChannel = true)
        assertEquals(1, items.size)
        assertEquals("윤조에센스 90ml", items[0].name)
        assertEquals("설화수", items[0].brand)
        assertEquals(120.0, items[0].priceUsd, 0.001)
        assertEquals("2609650000000000", items[0].orderNo)
        // 상품명 없이 금액 요약만 있는 카드는 여전히 버린다
        val nameless = """
===ITEM===
ORDERMETA: 주문번호 2609650000000000
주문번호 2609650000000000 2026.12.20 결제금액 ${'$'}120.00 주문완료
===FULL===
""".trimIndent()
        assertTrue(ImportParser.parse(nameless, "롯데면세점", channelHint = "온라인", forceChannel = true).isEmpty())
    }

    @Test
    fun lotteSangpumIdongStatusIsActiveNotReceived() {
        assertEquals("상품이동", ImportParser.detectStatus("주문상태 상품이동"))
        assertEquals("상품이동", ImportParser.detectStatus("상품이동"))
        assertEquals("상품이동중", ImportParser.detectStatus("주문상태 상품이동중"))
        assertEquals("주문완료", ImportParser.detectStatus("주문상태 주문완료"))
        assertEquals("인도장도착", ImportParser.detectStatus("주문상태 인도장도착"))
        assertFalse(ImportParser.detectStatus("주문상태 상품이동").let { it.contains("완료") || it.contains("취소") })
    }

    @Test
    fun junkRuleNamesTheMatchedRule() {
        assertEquals("mypick", ImportParser.junkRule(Purchase(name = "마이픽", priceUsd = 1.0)))
        assertEquals("ssgdf", ImportParser.junkRule(Purchase(name = "SSGDF서비스")))
        assertEquals("servicePrice", ImportParser.junkRule(Purchase(name = "쿠폰 서비스", priceUsd = 1.0)))
        assertEquals("shortName", ImportParser.junkRule(Purchase(name = "A", priceUsd = 5.0)))
        assertEquals("", ImportParser.junkRule(Purchase(name = "윤조에센스 90ml", priceUsd = 120.0)))
        assertTrue(ImportParser.junkRule(Purchase(name = "멤버십")).startsWith("kw:"))
    }


    // ---- v1.32: 주문번호+상태만 읽힌 롯데 요약 카드 최소 보존 ----

    @Test
    fun summaryOnlyLotteCardGetsPlaceholderNameWithOrderNoAndStatus() {
        val payload = """
===ITEM===
주문번호 2609650000000001
2026.12.20
설화수
인도완료
===ITEM===
주문번호 2609650000000002
2026.12.20
취소완료
===FULL===
주문내역 총 2건
""".trimIndent()
        val items = ImportParser.parse(payload, "롯데면세점", channelHint = "온라인", forceChannel = true)
        assertEquals(2, items.size)
        assertEquals(2, OrderTabs.validCount(items))
        assertEquals("롯데면세점 주문 #2609650000000001 (인도완료)", items[0].name)
        assertEquals("2609650000000001", items[0].orderNo)
        assertEquals("인도완료", items[0].status)
        assertEquals("롯데면세점 주문 #2609650000000002 (취소완료)", items[1].name)
        assertEquals("취소완료", items[1].status)
        // 유효 주문으로 보존되므로 탈락 진단이 붙지 않는다
        assertEquals("", OrderTabs.dropDiag(items))
    }

    @Test
    fun plainNoPriceSummaryWithoutProductNameBecomesPlaceholder() {
        val text = "주문내역 총 1건\n주문번호 2609650000000003\n2026.12.20\n설화수\n인도완료"
        val items = ImportParser.parse(text, "롯데면세점", channelHint = "온라인", forceChannel = true)
        assertEquals(1, items.size)
        assertEquals("롯데면세점 주문 #2609650000000003 (인도완료)", items[0].name)
        assertTrue(ImportParser.isValidOrder(items[0]))
    }

    @Test
    fun sanitizeStoredPrefersRealDetailOverPlaceholderOfSameOrderNo() {
        val today = java.time.LocalDate.of(2026, 12, 25)
        val list = mutableListOf(
            Purchase(name = "롯데면세점 주문 #2609650000000001 (인도완료)", orderNo = "2609650000000001",
                store = "롯데면세점", person = "박현주", status = "인도완료"),
            Purchase(name = "윤조에센스 90ml", orderNo = "2609650000000001", priceUsd = 120.0,
                store = "롯데면세점", person = "박현주", status = "인도완료")
        )
        assertTrue(ImportParser.sanitizeStored(list, today))
        assertEquals(1, list.size)
        assertEquals("윤조에센스 90ml", list[0].name)
    }
}
