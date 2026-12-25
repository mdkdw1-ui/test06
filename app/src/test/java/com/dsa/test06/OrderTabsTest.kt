package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderTabsTest {

    @Test
    fun shinsegaeFourOrderUrlsAreEnumeratedWithDistinctChannels() {
        assertEquals(4, OrderTabs.shinsegaePages.size)
        assertEquals(
            listOf(
                "https://www.ssgdfs.com/kr/mypage/initMyOrderList",
                "https://www.ssgdfs.com/kr/mypage/initMyOrderEntryList",
                "https://www.ssgdfs.com/kr/mypage/initMyOffOrderList",
                "https://www.ssgdfs.com/kr/mypage/initMyOffOrderEntryList"
            ),
            OrderTabs.shinsegaeUrls
        )
        assertEquals(listOf("온라인", "입국장", "오프라인", "오프라인 입국장"),
            OrderTabs.shinsegaePages.map { it.channel })
        // 페이지 id로도 구분이 정확히 매핑되고, 오프라인 지점 출국장/입국장이 구분된다
        assertEquals("온라인", OrderTabs.channelOf("온라인몰 출국장"))
        assertEquals("입국장", OrderTabs.channelOf("온라인몰 입국장"))
        assertEquals("오프라인", OrderTabs.channelOf("오프라인 지점 출국장"))
        assertEquals("오프라인 입국장", OrderTabs.channelOf("오프라인 지점 입국장"))
        // 4개 URL 모두 신세계 주문내역 주소로 인식한다 (해시·쿼리가 붙어도)
        OrderTabs.shinsegaeUrls.forEach {
            assertTrue(it, OrderTabs.isShinsegaeOrderUrl(it))
            assertTrue(it, OrderTabs.isShinsegaeOrderUrl(it + "#hashPage1/search_term=6"))
        }
        assertEquals(false, OrderTabs.isShinsegaeOrderUrl("https://www.ssgdfs.com/kr/login"))
        assertEquals(false, OrderTabs.isShinsegaeOrderUrl(""))
    }

    @Test
    fun lotteOnlineAndOfflineOrderUrlsAreVerifiedAndTraversed() {
        // 모바일 WebView UA에서는 m.kor.lps.lottedfs.com 의 …/mypage/order/* 경로만 열린다
        // (PC 경로 kor.lps.lottedfs.com/kr/mypage/onlineOrder → 모바일에서 400 오류 페이지).
        assertEquals(
            listOf(
                "https://m.kor.lps.lottedfs.com/kr/mypage/order/onlineOrder",
                "https://m.kor.lps.lottedfs.com/kr/mypage/order/offlineOrder"
            ),
            OrderTabs.lotteUrls
        )
        assertEquals(listOf("온라인", "오프라인"), OrderTabs.lottePages.map { it.channel })
        assertEquals("온라인", OrderTabs.channelOf("인터넷면세점 주문"))
        assertEquals("오프라인", OrderTabs.channelOf("롯데면세점(지점) 주문"))
    }

    // ---- v1.27: 롯데 PC↔모바일 리다이렉트 핑퐁(ERR_TOO_MANY_REDIRECTS) 회피 · 모바일 직접 주소 ----

    @Test
    fun lotteStartsWithDirectMobileUrlsThatDoNotRedirectLoop() {
        // PC 시작 주소 kor.lottedfs.com 은 모바일 WebView(gzip-only Accept-Encoding, 쿠키 0)에서
        // kor.lottedfs.com/kr ↔ m.kor.lottedfs.com/kr 무한 302 핑퐁을 탼다 (2026-12-25 재현).
        assertEquals("https://m.kor.lottedfs.com/kr/shopmain/home", OrderTabs.LOTTE_HOME_URL)
        assertTrue(OrderTabs.LOTTE_LOGIN_URL.startsWith("https://m.kor.lps.lottedfs.com/kr/member/login?returnurl="))
        // returnurl 이 URL 인코딩된 모바일 온라인 주문내역 주소여야 로그인 후 바로 주문내역으로 온다
        val enc = OrderTabs.LOTTE_LOGIN_URL.substringAfter("returnurl=")
        assertEquals(OrderTabs.lottePages[0].url, java.net.URLDecoder.decode(enc, "UTF-8"))
        // 로그인 URL 은 로그인 화면으로 인식되고, 주문내역 URL 은 로그인 화면이 아니다
        assertTrue(OrderTabs.isLoginUrl(OrderTabs.LOTTE_LOGIN_URL))
        assertEquals(false, OrderTabs.isLoginUrl(OrderTabs.lottePages[0].url))
        assertEquals(false, OrderTabs.isLoginUrl(OrderTabs.lottePages[1].url))
        // 롯데 주문내역 URL 은 모두 모바일 lps 호스트의 모바일 경로를 쓴다
        OrderTabs.lotteUrls.forEach {
            assertTrue(it, it.startsWith("https://m.kor.lps.lottedfs.com/kr/mypage/order/"))
            assertTrue(it, OrderTabs.isLotteOrderUrl(it))
            assertTrue(it, OrderTabs.isLotteOrderUrl(it + "?foo=1#bar"))
        }
        assertEquals(false, OrderTabs.isLotteOrderUrl("https://m.kor.lottedfs.com/kr/shopmain/home"))
        assertEquals(false, OrderTabs.isLotteOrderUrl(""))
    }

    @Test
    fun safeLotteUrlRewritesLegacyAndGatewayUrlsToMobileDirectUrls() {
        // 예전 PC 주소·/kr 게이트웨이·루트는 모바일 직접 주소로 바꾼다
        assertEquals(OrderTabs.LOTTE_HOME_URL, OrderTabs.safeLotteUrl("https://kor.lottedfs.com"))
        assertEquals(OrderTabs.LOTTE_HOME_URL, OrderTabs.safeLotteUrl("https://kor.lottedfs.com/kr"))
        assertEquals(OrderTabs.LOTTE_HOME_URL, OrderTabs.safeLotteUrl("https://m.kor.lottedfs.com/kr"))
        assertEquals(OrderTabs.LOTTE_HOME_URL, OrderTabs.safeLotteUrl("https://m.kor.lottedfs.com/kr/shopmain"))
        // 예전 PC 주문내역 주소 → 모바일 주문내역 주소
        assertEquals(OrderTabs.lottePages[0].url, OrderTabs.safeLotteUrl("https://kor.lps.lottedfs.com/kr/mypage/onlineOrder"))
        assertEquals(OrderTabs.lottePages[1].url, OrderTabs.safeLotteUrl("https://kor.lps.lottedfs.com/kr/mypage/offlineOrder"))
        // 이미 모바일 주문내역 주소면 그대로
        assertEquals(OrderTabs.lottePages[0].url, OrderTabs.safeLotteUrl("https://m.kor.lps.lottedfs.com/kr/mypage/order/onlineOrder?x=1"))
        assertEquals(OrderTabs.lottePages[1].url, OrderTabs.safeLotteUrl("https://m.kor.lps.lottedfs.com/kr/mypage/order/offlineOrder"))
        // 로그인 주소·로그인 쿼리가 붙은 주소 → 모바일 로그인 URL
        assertEquals(OrderTabs.LOTTE_LOGIN_URL, OrderTabs.safeLotteUrl("https://m.kor.lps.lottedfs.com/kr/member/login"))
        assertEquals(OrderTabs.LOTTE_LOGIN_URL, OrderTabs.safeLotteUrl(OrderTabs.LOTTE_LOGIN_URL))
        // 롯데가 아닌 주소·빈 값은 null
        assertEquals(null, OrderTabs.safeLotteUrl("https://www.ssgdfs.com/kr/mypage/initMyOrderList"))
        assertEquals(null, OrderTabs.safeLotteUrl(""))
        assertEquals(null, OrderTabs.safeLotteUrl(null))
    }

    @Test
    fun pagesForSelectsDirectTraversalStoresAndVerifiedOrderUrls() {
        assertEquals(OrderTabs.shinsegaePages, OrderTabs.pagesFor("신세계면세점"))
        assertEquals(OrderTabs.lottePages, OrderTabs.pagesFor("롯데면세점"))
        // 신라·현대는 로그인 뒤 탭 탐지 방식으로 읽고, 확인된 주문내역 URL을 기본 주소로 쓴다
        assertTrue(OrderTabs.pagesFor("신라면세점").isEmpty())
        assertTrue(OrderTabs.pagesFor("현대면세점").isEmpty())
        assertEquals("https://m.shilladfs.com/estore/kr/ko/myshilla/order", OrderTabs.SHILLA_ORDER_URL)
        assertEquals("https://m.hddfs.com/shop/mm/myOrder/listOrder.do", OrderTabs.HYUNDAI_ORDER_URL)
    }

    @Test
    fun defaultOrderUrlsAndLoginUrlDetectionCoverVerifiedStores() {
        assertEquals("https://www.ssgdfs.com/kr/mypage/initMyOrderList", OrderTabs.defaultOrderUrls["신세계면세점"])
        assertEquals("https://m.kor.lps.lottedfs.com/kr/mypage/order/onlineOrder", OrderTabs.defaultOrderUrls["롯데면세점"])
        assertEquals(OrderTabs.SHILLA_ORDER_URL, OrderTabs.defaultOrderUrls["신라면세점"])
        assertEquals(OrderTabs.HYUNDAI_ORDER_URL, OrderTabs.defaultOrderUrls["현대면세점"])
        // 로그인 화면 URL 감지: 신라·현대 리다이렉트 주소 포함
        assertTrue(OrderTabs.isLoginUrl("https://m.shilladfs.com/estore/kr/ko/login?nextUrl=%2F"))
        assertTrue(OrderTabs.isLoginUrl("https://www.hddfs.com/shop/mm/mbshAuca/addLgin.do?redirectUrl=x"))
        assertTrue(OrderTabs.isLoginUrl("https://www.hddfs.com/shop/mm/mbshAuca/addLginBase.do"))
        assertEquals(false, OrderTabs.isLoginUrl("https://m.kor.lps.lottedfs.com/kr/mypage/order/onlineOrder"))
        assertEquals(false, OrderTabs.isLoginUrl("https://www.ssgdfs.com/kr/mypage/initMyOrderList"))
    }

    @Test
    fun expandPeriodJsOpensTermButtonAndPicksSixMonths() {
        val js = OrderTabs.expandPeriodJs()
        listOf("#srchTermBtn", "button.btTerm", "termPicked", "input[type=radio]", "기간:6개월",
            "6", "개월", "label[for=", "aria-label").forEach {
            assertTrue("expandPeriodJs 에 '$it' 없음", js.contains(it))
        }
        // 기존(전체기간/조회/날짜입력) 기능도 그대로 남아 있어야 한다
        listOf("전체기간", "최대", "기간", "시작일", "종료일", "조회하기").forEach {
            assertTrue("expandPeriodJs 에 '$it' 없음", js.contains(it))
        }
    }

    @Test
    fun readPageJsKnowsShinsegaeOfflineCardDom() {
        val js = OrderTabs.readPageJs()
        listOf("li.frmSel", ".stateList", "strong.tit", ".dateInfo", "strong.name",
            "data-bill_no", "b[aria-label]", "출국일", "출국시간", "편명",
            ".prodFlag .flag.branch", "span.state", ".stateList .state", "em.dollar", "em.won", "em.date",
            "교환권번호", "수령장소", "구매일", "주문상태", "신세계면세점").forEach {
            assertTrue("readPageJs 에 '$it' 없음", js.contains(it))
        }
    }

    @Test
    fun mergeCollectedKeepsThreeSameNamePriceItemsWithDifferentVouchers() {
        val collected = mutableListOf<Purchase>()
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2681.0, channel = "오프라인",
                voucherNo = "0526122216700002", status = "주문완료"),
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2681.0, channel = "오프라인",
                voucherNo = "0526122016700005", status = "주문완료"),
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2681.0, channel = "오프라인",
                voucherNo = "0526121816700003", status = "주문완료")
        ))
        assertEquals(3, collected.size)
        assertEquals(setOf("0526122216700002", "0526122016700005", "0526121816700003"),
            collected.map { it.voucherNo }.toSet())
        // 같은 카드가 다시 읽힐 때만(=교환권번호 동일) 한 건으로 합쳐진다
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2681.0, channel = "오프라인",
                voucherNo = "0526122216700002", status = "주문완료")
        ))
        assertEquals(3, collected.size)
    }

    @Test
    fun mergeCollectedKeepsOfflineArrivalChannelSeparate() {
        val collected = mutableListOf<Purchase>()
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2681.0,
                channel = "오프라인", voucherNo = "V0001"),
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2681.0,
                channel = "오프라인 입국장", voucherNo = "V0002")
        ))
        assertEquals(2, collected.size)
        assertEquals(listOf("오프라인", "오프라인 입국장"), collected.map { it.channel })
    }

    @Test
    fun shinshegaeTabsMapToChannels() {
        assertEquals("온라인", OrderTabs.channelOf("온라인몰"))
        assertEquals("출국장", OrderTabs.channelOf("출국장"))
        assertEquals("입국장", OrderTabs.channelOf("입국장"))
        assertEquals("오프라인", OrderTabs.channelOf("오프라인 지점"))
        assertEquals("오프라인", OrderTabs.channelOf("오프라인"))
        assertEquals(listOf("온라인몰", "출국장", "입국장", "오프라인 지점", "온라인", "오프라인"), OrderTabs.channels)
    }

    @Test
    fun probeJsRecognizesShinshegaeTabNames() {
        val js = OrderTabs.probeTabsJs()
        listOf("온라인몰", "출국장", "입국장", "오프라인지점", "오프라인 지점", "aria-selected", "select").forEach {
            assertTrue("probeTabsJs 에 '$it' 없음", js.contains(it))
        }
    }

    @Test
    fun expandPeriodJsHandlesSelectChipAndDateInputs() {
        val js = OrderTabs.expandPeriodJs()
        listOf("전체기간", "개월", "년", "최대", "기간", "시작일", "종료일", "조회하기", "input").forEach {
            assertTrue("expandPeriodJs 에 '$it' 없음", js.contains(it))
        }
    }

    @Test
    fun readPageJsCollectsCardsMetaStatusAndHiddenText() {
        val js = OrderTabs.readPageJs()
        listOf("인도장", "교환권",
            "수령\\s*완료", "인도장\\s*도착", "운송\\s*중", "수령\\s*대기",
            "textContent", "busy", "cardCount", "sample"
        ).forEach {
            assertTrue("readPageJs 에 '$it' 없음", js.contains(it))
        }
    }

    @Test
    fun pageStateJsProvidesSignatureAndBusyFlag() {
        val js = OrderTabs.pageStateJs()
        listOf("sig", "busy", "aria-busy", "loading").forEach {
            assertTrue("pageStateJs 에 '$it' 없음", js.contains(it))
        }
    }

    @Test
    fun mergeCollectedDeduplicatesSameItemAcrossTabsAndKeepsRicherChannel() {
        val collected = mutableListOf<Purchase>()
        val online = Purchase(name = "윤조에센스", brand = "설화수", priceUsd = 120.0, channel = "온라인",
            orderNo = "2026122400001111", status = "주문완료")
        val offline = Purchase(name = "윤조에센스", brand = "설화수", priceUsd = 120.0, channel = "오프라인",
            orderNo = "2026122400001111", voucherNo = "8801234567", pickupDate = "2026-12-28",
            location = "명동점", status = "수령대기")
        OrderTabs.mergeCollected(collected, listOf(online))
        OrderTabs.mergeCollected(collected, listOf(offline))
        assertEquals(1, collected.size)
        val merged = collected[0]
        assertEquals("오프라인", merged.channel)
        assertEquals("2026122400001111", merged.orderNo)
        assertEquals("8801234567", merged.voucherNo)
        assertEquals("2026-12-28", merged.pickupDate)
        assertEquals("명동점", merged.location)
        assertEquals("수령대기", merged.status)
    }

    @Test
    fun mergeCollectedKeepsOnlineOrderAndOfflineVoucherOfSameProductSeparate() {
        val collected = mutableListOf<Purchase>()
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "윤조에센스", priceUsd = 120.0, channel = "온라인", orderNo = "2026122400001111")
        ))
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "윤조에센스", priceUsd = 120.0, channel = "오프라인", voucherNo = "8801234567")
        ))
        assertEquals(2, collected.size)
    }

    @Test
    fun mergeCollectedKeepsDifferentOrdersAndDifferentVouchersSeparate() {
        val collected = mutableListOf<Purchase>()
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "카드홀더", priceUsd = 90.0, channel = "온라인", orderNo = "A0000001"),
            Purchase(name = "카드홀더", priceUsd = 90.0, channel = "온라인", orderNo = "B0000002"),
            Purchase(name = "카드홀더", priceUsd = 90.0, channel = "오프라인", voucherNo = "V1"),
            Purchase(name = "카드홀더", priceUsd = 90.0, channel = "오프라인", voucherNo = "V2")
        ))
        assertEquals(4, collected.size)
    }

    @Test
    fun mergeCollectedSkipsJunkItems() {
        val collected = mutableListOf<Purchase>()
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "마이픽", priceUsd = 1.0, channel = "온라인"),
            Purchase(name = "SSGDF서비스", priceUsd = 1.0, channel = "온라인"),
            Purchase(name = "립밤 3.5g", priceUsd = 22.0, channel = "온라인")
        ))
        assertEquals(1, collected.size)
        assertEquals("립밤 3.5g", collected[0].name)
    }

    @Test
    fun mergeCollectedPrefersActiveStatusOverMisparsedReceived() {
        val collected = mutableListOf<Purchase>()
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "자음생세럼", priceUsd = 80.0, channel = "온라인", orderNo = "O1", status = "수령완료")
        ))
        // 필터 문구를 잘못 읽힌 수령완료보다 다른 탭의 진행 상태(주문완료)를 우선한다
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "자음생세럼", priceUsd = 80.0, channel = "온라인", orderNo = "O1", status = "주문완료")
        ))
        assertEquals("주문완료", collected[0].status)
        // 더 구체적인 진행 상태(인도장도착)가 오면 갱신하고, 뒤늦은 주문완료로 되돌리지 않는다
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "자음생세럼", priceUsd = 80.0, channel = "온라인", orderNo = "O1", status = "인도장도착")
        ))
        assertEquals("인도장도착", collected[0].status)
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "자음생세럼", priceUsd = 80.0, channel = "온라인", orderNo = "O1", status = "주문완료")
        ))
        assertEquals("인도장도착", collected[0].status)
    }

    // ---- v1.24: 교환권번호 없는 인도완료/취소 카드가 대기 주문을 덮지 않음 · 지연이미지/상품링크 추출 ----

    @Test
    fun mergeCollectedDoesNotMergeIdlessReceivedCardIntoPendingVoucherItem() {
        val collected = mutableListOf<Purchase>()
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2681.0, channel = "오프라인",
                voucherNo = "0526122216700002", purchaseDate = "2026-12-22", pickupDate = "2027-02-15", status = "주문완료"),
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2681.0, channel = "오프라인",
                voucherNo = "0526122016700005", purchaseDate = "2026-12-20", pickupDate = "2027-02-15", status = "주문완료"),
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2681.0, channel = "오프라인",
                voucherNo = "0526121816700003", purchaseDate = "2026-12-18", pickupDate = "2027-02-15", status = "주문완료")
        ))
        // 교환권번호가 없는 인도완료·취소완료 카드 (같은 상품명·$2·2,681원)
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2681.0, channel = "오프라인",
                purchaseDate = "2026-10-05", pickupDate = "2026-10-20", status = "인도완료"),
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, priceKrw = 2681.0, channel = "오프라인",
                purchaseDate = "2026-09-01", pickupDate = "2026-09-15", status = "취소완료")
        ))
        // 기존 대기 3건은 상태·교환권번호가 그대로 유지되고, 식별자 없는 카드와 합쳐지지 않는다
        val pending = collected.filter {
            it.voucherNo in setOf("0526122216700002", "0526122016700005", "0526121816700003")
        }
        assertEquals(3, pending.size)
        pending.forEach { assertEquals("주문완료", it.status); assertTrue(it.isPendingPickup()) }
        assertEquals(5, collected.size)
    }

    @Test
    fun readPageJsResolvesLazyBackgroundImagesAndProductLinks() {
        val js = OrderTabs.readPageJs()
        listOf("data-lazy", "data-img", "data-url", "cssUrl", "[style]", "new URL(", "prodLink", "link:")
            .forEach { assertTrue("readPageJs 에 '$it' 없음", js.contains(it)) }
        // 상태는 '주문상태' 라벨 줄에서 먼저 읽고, 없으면 .stateList .state 로 폴백한다
        assertTrue(js.contains("stateVal(li,'주문상태')"))
        assertTrue(js.contains(".stateList .state"))
    }

    // ---- v1.28: 롯데 csContents(인도장/상품수령안내) 오클릭 방지 · 안내페이지 오인식 차단 ----

    @Test
    fun lotteCsContentsGuidePageIsNeverTreatedAsOrderPageOrSavedUrl() {
        val cs = "https://m.kor.lps.lottedfs.com/kr/customer/csContents?prmr=01&scnd=05"
        // 안내 페이지 주소는 가이드로 인식한다
        assertTrue(OrderTabs.isGuideUrl(cs))
        assertTrue(OrderTabs.isGuideUrl("https://m.kor.lps.lottedfs.com/kr/customer/csContents?prmr=01&scnd=04"))
        assertTrue(OrderTabs.isGuideUrl("https://www.ssgdfs.com/kr/customer/faq"))
        assertEquals(false, OrderTabs.isGuideUrl(OrderTabs.lottePages[0].url))
        assertEquals(false, OrderTabs.isGuideUrl(OrderTabs.lottePages[1].url))
        assertEquals(false, OrderTabs.isGuideUrl(OrderTabs.shinsegaeUrls[0]))
        // csContents·로그인·홈은 주문내역 화면이 아니다
        assertEquals(false, OrderTabs.isOrderPageUrl("롯데면세점", cs))
        assertEquals(false, OrderTabs.isOrderPageUrl("롯데면세점", OrderTabs.LOTTE_LOGIN_URL))
        assertEquals(false, OrderTabs.isOrderPageUrl("롯데면세점", OrderTabs.LOTTE_HOME_URL))
        assertEquals(false, OrderTabs.isOrderPageUrl("신세계면세점", cs))
        assertTrue(OrderTabs.isOrderPageUrl("롯데면세점", OrderTabs.lottePages[0].url))
        assertTrue(OrderTabs.isOrderPageUrl("롯데면세점", OrderTabs.lottePages[1].url + "?intPeriodSet=6"))
        assertTrue(OrderTabs.isOrderPageUrl("신세계면세점", OrderTabs.shinsegaeUrls[2] + "#hashPage1/srch_term=6"))
        assertTrue(OrderTabs.isOrderPageUrl("신라면세점", OrderTabs.SHILLA_ORDER_URL))
        assertTrue(OrderTabs.isOrderPageUrl("현대면세점", OrderTabs.HYUNDAI_ORDER_URL))
        // 실기기 안내 페이지 머리글("인도장/상품수령안내 이전 검색 장바구니 …")은 안내 페이지로 본다
        val head = "인도장/상품수령안내 이전 검색 장바구니 4 인도장안내 상품수령안내 인천국제공항 T1 서편 인도장 T1 탑승동"
        assertTrue(OrderTabs.isGuidePageHead(head))
        assertEquals(false, OrderTabs.isGuidePageHead("주문내역 전체 주문완료 인도완료 취소 주문번호 2026122400001111 윤조에센스 \$120"))
    }

    @Test
    fun orderWalkNavigationBlocksGuideAndSameSiteEscapeButAllowsOrderAndLogin() {
        val online = OrderTabs.lottePages[0].url
        val cs = "https://m.kor.lps.lottedfs.com/kr/customer/csContents?prmr=01&scnd=05"
        // csContents(인도장 안내)로 나가는 클릭은 차단
        assertTrue(OrderTabs.shouldBlockOrderNav("롯데면세점", online, cs))
        // 다른 롯데 페이지(같은 사이트)로 나가는 이동도 차단
        assertTrue(OrderTabs.shouldBlockOrderNav("롯데면세점", online, "https://m.kor.lottedfs.com/kr/shopmain/home"))
        // 같은 주문내역 경로(기간 쿼리·해시 포함)는 통과
        assertEquals(false, OrderTabs.shouldBlockOrderNav("롯데면세점", online, online + "?intPeriodSet=6"))
        assertEquals(false, OrderTabs.shouldBlockOrderNav("롯데면세점", online, online + "#top"))
        // 로그인 화면(만료 감지)은 통과
        assertEquals(false, OrderTabs.shouldBlockOrderNav("롯데면세점", online,
            "https://m.kor.lps.lottedfs.com/kr/member/login?beforeLoginCheckYn=Y"))
        // 신세계: 현재 주문내역 주소는 통과, 다른 주소·안내 페이지는 차단
        val sg = OrderTabs.shinsegaePages[0].url
        assertEquals(false, OrderTabs.shouldBlockOrderNav("신세계면세점", sg, sg + "#hashPage1/srch_term=6"))
        assertTrue(OrderTabs.shouldBlockOrderNav("신세계면세점", sg, OrderTabs.shinsegaePages[2].url))
        assertTrue(OrderTabs.shouldBlockOrderNav("신세계면세점", sg, "https://www.ssgdfs.com/kr/customer/faq"))
        // 기대 주소가 비어 있으면(직접 순회 아님) 막지 않는다
        assertEquals(false, OrderTabs.shouldBlockOrderNav("롯데면세점", "", cs))
    }

    @Test
    fun expandPeriodJsHasGuardsAgainstCsContentsMisclickAndMixedPeriodLabel() {
        val js = OrderTabs.expandPeriodJs()
        // 다른 페이지로 가는 링크(csContents·고객센터·로그아웃)·다른 경로 폼은 누르지 않는다
        listOf("BADURL", "csContents", "/customer/", "badLink", "badForm", "safeClick",
            "notChrome", "filterBox", "location.pathname", "javascript:").forEach {
            assertTrue("expandPeriodJs 에 '$it' 없음", js.contains(it))
        }
        // 기간 문구가 섞인 덩어리('6개월 / 전체')는 periodRank 가 -1 로 거른다
        assertTrue(js.contains("t.length>8"))
        assertTrue(js.contains("/[,+·&|\\/]/"))
        assertTrue(js.contains("return -1"))
        // 누른 요소 설명(clickedEl)을 돌려줘 다음 진단에서 무엇을 눌렀는지 알 수 있다
        assertTrue(js.contains("clickedEl"))
        assertTrue(js.contains("clicked:done.join(','),clickedEl:clickedEl"))
        // 조회 버튼도 필터 영역 안의 것만 (헤더·푸터 제외)
        assertTrue(js.contains("notChrome(b)"))
    }

    @Test
    fun readPageJsBlocksGuidePagesBeforeParsingCards() {
        val js = OrderTabs.readPageJs()
        listOf("blocked:true", "csContents", "customer", "인도장/상품수령안내", "상품수령안내 이전",
            "head0", "href0").forEach {
            assertTrue("readPageJs 에 '$it' 없음", js.contains(it))
        }
        // 가드가 기존 카드 파싱보다 먼저 와야 한다
        assertTrue(js.indexOf("blocked:true") < js.indexOf("li.frmSel"))
    }

    // ---- v1.29: '총 0건' 명시(실제 0건) vs 인식 실패 구분 · 서브프레임 차단 · 스크롤 안전 클릭 ----

    @Test
    fun explicitZeroOrdersTextIsRecognizedAndSeparatedFromFailure() {
        // 실기기 롯데 지점 주문내역 본문(글자 60,218자) 앞부분
        val real = "주문내역 이전 검색 장바구니 4 인터넷면세점 롯데면세점(지점) 6개월 / 전체 총 0건 오프라인 회원 구매실적"
        assertTrue(OrderTabs.isExplicitZeroOrders(real))
        assertTrue(OrderTabs.isExplicitZeroOrders("주문내역\n총\n0\n건"))
        assertTrue(OrderTabs.isExplicitZeroOrders("조회된 주문내역이 없습니다."))
        assertTrue(OrderTabs.isExplicitZeroOrders("주문 내역이 없어요"))
        // 실제 주문이 있거나 빈 화면이면 '실제 0건'이 아니다
        assertEquals(false, OrderTabs.isExplicitZeroOrders(""))
        assertEquals(false, OrderTabs.isExplicitZeroOrders("전체 총 3건 주문번호 2026122400001111 윤조에센스 \$120"))
        assertEquals(false, OrderTabs.isExplicitZeroOrders("주문 0건 또는 인식 실패"))
    }

    @Test
    fun scrollStepJsRefusesOffPageLinksForMoreButton() {
        val js = OrderTabs.scrollStepJs(0.35)
        listOf("BADURL", "cscontents", "customer", "member", "chromeMore", "badMore", "visMore",
            "action", "onclick", "location", "더보기", "0.35", "window.scrollTo").forEach {
            assertTrue("scrollStepJs 에 '$it' 없음", js.contains(it))
        }
        // 다른 경로로 가는 a[href] 링크는 누르지 않고 건너뛴다
        assertTrue(js.contains("h.indexOf('javascript:')!==0)return true"))
    }

    // ---- v1.30: 롯데 총 4건 래퍼 카드 → 주문번호 단위 4건 분리 · 요약 상태 모순 수정 · 신세계 12건 유지 ----

    private val lotteOnlineHtmlSample = """
<div class="order_list">
  <div class="order_tab">주문내역 이전 검색 장바구니 4 인터넷면세점 롯데면세점(지점) 6개월 / 전체 총 4건</div>
  <div class="order_box">
    <span class="order_num">주문번호 2609650000000001</span>
    <span class="order_date">주문일 2026.12.20</span>
    <strong class="prd_name">설화수 윤조에센스 120ml</strong>
    <span class="price">${'$'} 120.00</span><span class="krw">160,000원</span>
    <span class="state">결제완료</span>
  </div>
  <div class="order_box">
    <span class="order_num">주문번호 2609650000000002</span>
    <span class="order_date">주문일 2026.12.19</span>
    <strong class="prd_name">조말론 우드 세이지 앤 씨 솔트 코롱 100ml</strong>
    <span class="price">${'$'} 95.50</span><span class="krw">128,000원</span>
    <span class="state">결제완료</span>
  </div>
  <div class="order_box">
    <span class="order_num">주문번호 2609650000000003</span>
    <span class="order_date">주문일 2026.12.18</span>
    <strong class="prd_name">에스티로더 갈색병 세럼 50ml</strong>
    <span class="price">${'$'} 88.00</span><span class="krw">118,000원</span>
    <span class="state">결제완료</span>
  </div>
  <div class="order_box">
    <span class="order_num">주문번호 2609650000000004</span>
    <span class="order_date">주문일 2026.12.17</span>
    <strong class="prd_name">락토핏 생유산균 골드 100포</strong>
    <span class="price">${'$'} 21.40</span><span class="krw">28,900원</span>
    <span class="state">결제완료</span>
  </div>
</div>
""".trimIndent()

    private fun htmlToVisibleText(html: String): String =
        html.replace(Regex("<[^>]+>"), "\n").lines().map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n")

    @Test
    fun readPageJsSplitsMultiOrderWrapperAndLeavesDomDiagnostics() {
        val js = OrderTabs.readPageJs()
        // 한 래퍼(카드1) 안에 주문번호가 여러 개면 주문번호 1개씩인 자식 요소로 내려가 쪼개고,
        // 요소로 안 되면 주문번호 경계로 텍스트를 나눈다.
        listOf("orderNoCntOf", "oneEachOrderChild", "splitOrderText", "metaFromText", "cardFromEl",
            "orderNoCnt", "totalCount", "domHint", "children[", "uSeen").forEach {
            assertTrue("readPageJs 에 '$it' 없음", js.contains(it))
        }
        // 신세계 비주문 카드/팝업 복제 카드 정리 가드
        listOf("knownStatusRe", "layerpop").forEach {
            assertTrue("readPageJs 에 '$it' 없음", js.contains(it))
        }
    }

    @Test
    fun lotteWrapperWithFourOrderNumbersIsSplitAndParsedAsFourOrders() {
        val visible = htmlToVisibleText(lotteOnlineHtmlSample)
        val parts = OrderTabs.splitMultiOrderText(visible)
        assertEquals(4, parts.size)
        parts.forEach { part ->
            assertEquals(1, Regex("주문\\s*번호").findAll(part).count())
        }
        // 앱 readPage 와 같은 방식으로 ===ITEM=== 블록을 만들어 파싱한다
        val payload = parts.joinToString("") { "===ITEM===\n$it\n" } + "===FULL===\n" + visible
        val items = ImportParser.parse(payload, "롯데면세점", channelHint = "온라인", forceChannel = true)
        assertEquals(4, items.size)
        assertEquals(4, OrderTabs.validCount(items))
        assertEquals(
            setOf("2609650000000001", "2609650000000002", "2609650000000003", "2609650000000004"),
            items.map { it.orderNo }.toSet()
        )
        assertEquals(setOf("설화수 윤조에센스 120ml", "조말론 우드 세이지 앤 씨 솔트 코롱 100ml",
            "에스티로더 갈색병 세럼 50ml", "락토핏 생유산균 골드 100포"), items.map { it.name }.toSet())
        items.forEach { p ->
            assertEquals("롯데면세점", p.store)
            assertEquals("온라인", p.channel)
            assertEquals("결제완료", p.status)
        }
        assertEquals(120.0, items.first { it.orderNo == "2609650000000001" }.priceUsd, 0.001)
    }

    @Test
    fun splitMultiOrderTextLeavesSingleOrderTextUntouched() {
        val single = "주문번호 2609650000000001\n주문일 2026.12.20\n윤조에센스 120ml\n${'$'} 120.00\n결제완료"
        assertEquals(listOf(single), OrderTabs.splitMultiOrderText(single))
        assertEquals(emptyList<String>(), OrderTabs.splitMultiOrderText(""))
    }

    @Test
    fun lotteOnlineOneOfflineZeroIsSuccessNotZeroOrFailure() {
        // onlineOrder 1건(유효) + offlineOrder 0건(총 0건 명시) → 결과는 성공이어야 한다
        val collected = mutableListOf<Purchase>()
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "설화수 윤조에센스 120ml", priceUsd = 120.0, channel = "온라인",
                orderNo = "2609650000000001", status = "결제완료")
        ))
        assertEquals(1, collected.size)
        val res = OrderTabs.finalResult(collected.size, pagesVisited = 2, pagesZero = 1)
        assertEquals("ok", res)
        val label = OrderTabs.resultLabel(res, added = 1, updated = 0)
        assertEquals("성공 (새 1 · 갱신 0)", label)
        assertFalse(label.contains("주문 0건 또는 인식 실패"))
        // 두 페이지 모두 실제 0건이면 zero, 하나라도 0건 명시가 아니면 empty
        assertEquals("zero", OrderTabs.finalResult(0, 2, 2))
        assertEquals("empty", OrderTabs.finalResult(0, 2, 1))
        assertEquals("empty", OrderTabs.finalResult(0, 0, 0))
    }

    @Test
    fun validCountMatchesWhatMergeCollectedAcceptsSoSummaryCannotShowOneGetsZero() {
        // 이름만 있고 가격·교환권이 없는 항목은 mergeCollected 가 버리므로 건수에도 세지 않는다
        val invalid = Purchase(name = "이름만있는항목", channel = "온라인", orderNo = "2609650000000009")
        val valid = Purchase(name = "설화수 윤조에센스 120ml", priceUsd = 120.0, channel = "온라인",
            orderNo = "2609650000000001")
        assertEquals(1, OrderTabs.validCount(listOf(invalid, valid)))
        val collected = mutableListOf<Purchase>()
        OrderTabs.mergeCollected(collected, listOf(invalid, valid))
        assertEquals(OrderTabs.validCount(listOf(invalid, valid)), collected.size)
        assertTrue(OrderTabs.validCount(listOf(invalid)) == 0 && collected.isNotEmpty())
    }

    // ---- v1.31: 롯데 모바일 주문 아코디언(dt 요약 + 숨은 dd 상세) 읽기 · 탈락 사유 진단 ----

    private val lotteAccordionCardText = listOf(
        "주문번호 2609650000000000 2026.12.20 결제금액 \$120.00 주문완료",
        "교환권번호", "26096500001234567", "주문완료",
        "설화수", "윤조에센스 90ml", "옵션", "1개",
        "판매가", "\$120.00", "정상가", "\$140.00",
        "출국일", "2027.02.15", "출국정보", "16:05 / MU268 / 인천공항 T1",
        "주문상세", "취소신청"
    ).joinToString("\n")

    private fun lotteAccordionBlock(orderNo: String, voucher: String, name: String, price: String): String = """
===ITEM===
NAMEHINT: [설화수] $name
ORDERMETA: 주문번호 $orderNo 2026.12.20 결제금액 $price 주문완료 | 교환권번호 | 주문완료 | 출국일 | 2027.02.15 | 출국정보 | 16:05 / MU268 / 인천공항 T1
주문번호 $orderNo 2026.12.20 결제금액 $price 주문완료
교환권번호
$voucher
주문완료
설화수
$name
옵션
1개
판매가
$price
정상가
${'$'}140.00
출국일
2027.02.15
출국정보
16:05 / MU268 / 인천공항 T1
주문상세
취소신청
""".trimIndent()

    @Test
    fun readPageJsReadsLotteHiddenAccordionDetailAndLeavesAccordionDiagnostics() {
        val js = OrderTabs.readPageJs()
        // 숨은 dd(textContent)를 텍스트 노드 줄로 펼쳐 읽고, 아코디언 dl을 카드로 만든다
        listOf("flatText", ".new_order_history .accordion_list > dl", "orderProductList .name",
            ".unit_info .brand", "accDiag", "kidsDiag", "dl.accordion×", "nodeType===3").forEach {
            assertTrue("readPageJs 에 '$it' 없음", js.contains(it))
        }
        // 주문번호 경계는 '주문번호 + 실제 번호(영숫자 6자 이상)'만 센다
        assertTrue(js.contains("주문\\s*번호\\s*:?\\s*[A-Za-z0-9-]{6,}"))
        // 아코디언 카드 분기는 신세계(li.frmSel) 다음, 일반 카드 스캔보다 먼저 와야 한다
        assertTrue(js.indexOf("flatText") < js.indexOf("var all=document.querySelectorAll('li,article,tr,div,section')"))
    }

    @Test
    fun lotteAccordionCardsWithHiddenDetailAreAllValidOrders() {
        // 실기기에서는 dt 요약(결제금액 줄)만 읽혀 파싱된 3건이 전부 유효 주문에서 탈락했다.
        // dd 상세(상품명·가격·교환권번호)를 합친 카드 4장은 모두 유효 주문이어야 한다.
        val blocks = listOf(
            lotteAccordionBlock("2609650000000000", "26096500001234567", "윤조에센스 90ml", "\$120.00"),
            lotteAccordionBlock("2609650000000001", "26096500011234567", "우드 세이지 앤 씨 솔트 코롱 100ml", "\$95.50"),
            lotteAccordionBlock("2609650000000002", "26096500021234567", "갈색병 세럼 50ml", "\$88.00"),
            lotteAccordionBlock("2609650000000003", "26096500031234567", "생유산균 골드 100포", "\$21.40")
        )
        val payload = blocks.joinToString("\n") + "\n===FULL===\n총 4건\n" + lotteAccordionCardText
        val items = ImportParser.parse(payload, "롯데면세점", channelHint = "온라인", forceChannel = true)
        assertEquals(4, items.size)
        assertEquals(4, OrderTabs.validCount(items))
        assertEquals(
            setOf("2609650000000000", "2609650000000001", "2609650000000002", "2609650000000003"),
            items.map { it.orderNo }.toSet()
        )
        assertEquals(
            setOf("26096500001234567", "26096500011234567", "26096500021234567", "26096500031234567"),
            items.map { it.voucherNo }.toSet()
        )
        val first = items.first { it.orderNo == "2609650000000000" }
        assertEquals("윤조에센스 90ml", first.name)
        assertEquals("설화수", first.brand)
        assertEquals(120.0, first.priceUsd, 0.001)
        assertEquals(140.0, first.listPriceUsd, 0.001)
        assertEquals("2027-02-15", first.pickupDate)
        assertEquals("MU268", first.flightNo)
        assertEquals("16:05", first.departureTime)
        assertEquals("주문완료", first.status)
        assertEquals("롯데면세점", first.store)
        assertEquals("온라인", first.channel)
        items.forEach { assertTrue(it.orderNo.isNotBlank() && it.priceUsd > 0.0) }
    }

    @Test
    fun splitMultiOrderTextIgnoresGuidanceSentenceWithOrderNumberWord() {
        // 안내문 "주문번호 단위로 …"는 주문 경계가 아니다
        val single = "주문번호 2609650000000000 2026.12.20 결제금액 \$120.00\n주문번호 단위로 출입국정보가 변경됩니다."
        val parts = OrderTabs.splitMultiOrderText(single)
        assertEquals(1, parts.size)
        assertEquals(single, parts[0])
        // 진짜 주문번호 2개는 그대로 쪼갠다
        val two = "주문번호 2609650000000000 2026.12.20\n주문번호 2609650000000001 2026.12.19"
        assertEquals(2, OrderTabs.splitMultiOrderText(two).size)
    }

    @Test
    fun dropDiagNamesStructuralReasonsWithoutLeakingProductName() {
        // v1.32: 주문번호+명확한 상태가 있으면 유효 주문으로 보존되므로,
        //        탈락 사유 검증은 상태가 없는 이름만 항목과 상태만 있는 UI 제목 항목으로 한다.
        val nameOnly = Purchase(name = "아주비싼특정상품명입니다", channel = "온라인", orderNo = "2609650000000001")
        val statusNoName = Purchase(name = "전자영수증 / 교환권 보기", channel = "온라인",
            orderNo = "2609650000000003", status = "주문완료")
        val junk = Purchase(name = "마이픽", priceUsd = 1.0, channel = "온라인")
        val good = Purchase(name = "윤조에센스 90ml", priceUsd = 120.0, channel = "온라인", orderNo = "2609650000000002")
        val items = listOf(nameOnly, statusNoName, junk, good)
        assertEquals(1, OrderTabs.validCount(items))
        val diag = OrderTabs.dropDiag(items)
        assertTrue(diag.contains("탈락3건"))
        assertTrue(diag.contains("noPrice"))
        assertTrue(diag.contains("noVoucher"))
        assertTrue(diag.contains("junk=mypick"))
        assertTrue(diag.contains("nameLen="))
        assertTrue(diag.contains("orderNo=있음"))
        assertTrue(diag.contains("status=\"주문완료\""))
        // 상품명 원문은 진단에 남기지 않는다
        assertFalse(diag.contains("아주비싼특정상품명입니다"))
        assertFalse(diag.contains("윤조에센스"))
        // 모두 유효하면 빈 문자열
        assertEquals("", OrderTabs.dropDiag(listOf(good)))
    }

    @Test
    fun pageDiagTailReportsUnderCountKidsAccordionAndDropReasons() {
        val url = OrderTabs.lottePages[0].url
        assertTrue(url.isNotBlank())
        val invalid = Purchase(name = "이름만", channel = "온라인", orderNo = "2609650000000001")
        val under = OrderTabs.pageDiagTail(
            totalCount = 4, orderNoCnt = 3, domHint = "html>body>div children[article.newType.footerHide×1]",
            kidsDiag = "article.newType.footerHide(len980/no3)", accDiag = "dl×4[len178/no1]",
            items = listOf(invalid)
        )
        assertTrue(under, under.contains("총4건중1건"))
        assertTrue(under, under.contains("주문번호3개"))
        assertTrue(under, under.contains("DOM html>body>div"))
        assertTrue(under, under.contains("자식 article.newType.footerHide(len980/no3)"))
        assertTrue(under, under.contains("아코디언 dl×4"))
        assertTrue(under, under.contains("탈락1건"))
        // 건수가 맞고 모두 유효하면 아무것도 붙이지 않는다
        val okItems = (1..4).map {
            Purchase(name = "윤조에센스 90ml", priceUsd = 120.0, orderNo = "260965000000000$it")
        }
        assertEquals("", OrderTabs.pageDiagTail(4, 4, "dl.accordion×4", "", "dl×4[len178/no1]", okItems))
        // 총건수가 없어도 탈락은 보고한다
        val dropOnly = OrderTabs.pageDiagTail(-1, 0, "", "", "", listOf(invalid))
        assertTrue(dropOnly, dropOnly.contains("탈락1건"))
    }


    // ---- v1.32: 롯데 dl×3[] 아코디언 펼침·진단 보강·요약 카드 최소 보존 ----

    @Test
    fun expandAccordionJsOnlyClicksOrderAccordionButtonsAndGuardsOffPageNavigation() {
        val js = OrderTabs.expandAccordionJs()
        listOf(".new_order_history .accordion_list > dl > dt > button", ".new_order_history .accordionBox > dt > button",
            "badNav", "BADURL", "cscontents", "customer", "orderdetail", "location", "window\\.open",
            "a[href]", "javascript:", "clicked<8", "before", "tried").forEach {
            assertTrue("expandAccordionJs 에 '$it' 없음", js.contains(it))
        }
        listOf("textContent").forEach { assertTrue(OrderTabs.accordionLenJs().contains(it)) }
    }

    @Test
    fun readPageJsReadsLotteAccordionCandidatesWithContextAndDiagnostics() {
        val js = OrderTabs.readPageJs()
        listOf(".new_order_history .accordion_list > dl, .new_order_history .accordionBox, .new_order_history .orderProdInfo > dl",
            "ctxS", "ctxNo", "dataAttrCnt", "onclickOf", "btn:", "oc:", "data:", "dt:", "dd:", "skip",
            "lroots").forEach {
            assertTrue("readPageJs 에 '$it' 없음", js.contains(it))
        }
        // 아코디언 카드 분기는 신세계(li.frmSel) 다음, 섹션 보조 경로·일반 카드 스캔보다 먼저 와야 한다
        assertTrue(js.indexOf("sCards.length>0") < js.indexOf("aCards.length>0"))
        assertTrue(js.indexOf("aCards.length>0") < js.indexOf("lcCards.length>0"))
        assertTrue(js.indexOf("lcCards.length>0") < js.indexOf("var all=document.querySelectorAll('li,article,tr,div,section')"))
    }

    @Test
    fun summaryOnlyLotteCardWithOrderNoAndStatusIsKeptNotDropped() {
        // 주문번호+명확한 상태가 있으면 가격·교환권이 없어도 최소 1건으로 보존한다
        assertTrue(ImportParser.isValidOrder(
            Purchase(name = "롯데면세점 주문 #2609650000000001 (인도완료)", channel = "온라인",
                orderNo = "2609650000000001", status = "인도완료")
        ))
        // 주문번호가 없으면 기존과 같이 상품명만으로는 유효 주문이 아니다
        assertFalse(ImportParser.isValidOrder(Purchase(name = "설화수", channel = "온라인", status = "인도완료")))
        // 쓰레기 카드는 여전히 차단
        assertTrue(ImportParser.isJunkItem(Purchase(name = "마이픽", priceUsd = 1.0,
            orderNo = "2609650000000001", status = "주문완료")))
        assertEquals(1, OrderTabs.validCount(listOf(Purchase(
            name = "롯데면세점 주문 #2609650000000001 (인도완료)", channel = "온라인",
            orderNo = "2609650000000001", status = "인도완료"))))
        assertTrue(ImportParser.isPlaceholderName("롯데면세점 주문 #2609650000000001 (인도완료)"))
        assertFalse(ImportParser.isPlaceholderName("설화수 윤조에센스 90ml"))
    }

    @Test
    fun placeholderSummaryIsReplacedByRealDetailOfSameOrderNoOnMerge() {
        val collected = mutableListOf<Purchase>()
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "롯데면세점 주문 #2609650000000001 (인도완료)", channel = "온라인",
                orderNo = "2609650000000001", status = "인도완료")
        ))
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "윤조에센스 90ml", brand = "설화수", priceUsd = 120.0, channel = "온라인",
                orderNo = "2609650000000001", voucherNo = "26096500001234567", status = "인도완료")
        ))
        assertEquals(1, collected.size)
        assertEquals("윤조에센스 90ml", collected[0].name)
        assertEquals(120.0, collected[0].priceUsd, 0.001)
        // 반대 순서(상세 먼저, 뒤늦은 요약)도 상세를 유지한다
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "롯데면세점 주문 #2609650000000001 (인도완료)", channel = "온라인",
                orderNo = "2609650000000001", status = "인도완료")
        ))
        assertEquals(1, collected.size)
        assertEquals("윤조에센스 90ml", collected[0].name)
        assertEquals("26096500001234567", collected[0].voucherNo)
    }

    @Test
    fun pageDiagTailReportsOverCountComparedToScreenTotal() {
        // 신세계 오프라인 지점 출국장처럼 화면 총건수(12건)보다 파싱 건수(13건)가 많을 때 진단을 남긴다
        val items = (1..13).map {
            Purchase(name = "알로에99%촉촉수딩젤2", priceUsd = 2.0, voucherNo = "V$it")
        }
        val d = OrderTabs.pageDiagTail(12, 0, "li.frmSel×16", "", "", items)
        assertTrue(d, d.contains("총12건보다1건많음(파싱13건"))
        assertTrue(d, d.contains("DOM li.frmSel×16"))
    }

    // ---- v1.33: 신라면세점 주문내역 인식 · /estore 경로 쿠키 · 신라 카드 파싱 ----

    @Test
    fun shillaOrderUrlIsRecognizedAndOtherMyShillaPagesAreNot() {
        // 2026-12-25 공개 JS 확인: Fnb.config.moveMyShillaOrderUrl = contextPath + "/myshilla/order"
        assertTrue(OrderTabs.isShillaOrderUrl(OrderTabs.SHILLA_ORDER_URL))
        assertTrue(OrderTabs.isShillaOrderUrl(OrderTabs.SHILLA_ORDER_URL + "?page=2"))
        assertTrue(OrderTabs.isShillaOrderUrl(OrderTabs.SHILLA_ORDER_URL + "#top"))
        assertTrue(OrderTabs.isShillaOrderUrl("https://m.shilladfs.com/estore/kr/ko/myshilla/orderDetail?orderId=1"))
        // 마이신라의 다른 화면은 주문내역이 아니다 (예전에는 'myshilla' 포함만으로 통과했음)
        assertEquals(false, OrderTabs.isShillaOrderUrl("https://m.shilladfs.com/estore/kr/ko/myshilla/main"))
        assertEquals(false, OrderTabs.isShillaOrderUrl("https://m.shilladfs.com/estore/kr/ko/myshilla/contents/wishlist"))
        // 로그인 주소(nextUrl 에 주문 경로가 붙어도)와 빈 값·다른 면세점은 아니다
        assertEquals(false, OrderTabs.isShillaOrderUrl("https://m.shilladfs.com/estore/kr/ko/login?nextUrl=%2Festore%2Fkr%2Fko%2Fmyshilla%2Forder"))
        assertEquals(false, OrderTabs.isShillaOrderUrl("https://m.shilladfs.com/estore/kr/ko/login?nextUrl=/estore/kr/ko/myshilla/order"))
        assertEquals(false, OrderTabs.isShillaOrderUrl(""))
        assertEquals(false, OrderTabs.isShillaOrderUrl("https://www.ssgdfs.com/kr/mypage/initMyOrderList"))
        // isOrderPageUrl("신라면세점") 은 주문내역 주소만 통과시킨다
        assertTrue(OrderTabs.isOrderPageUrl("신라면세점", OrderTabs.SHILLA_ORDER_URL))
        assertEquals(false, OrderTabs.isOrderPageUrl("신라면세점", "https://m.shilladfs.com/estore/kr/ko/myshilla/main"))
        assertEquals(false, OrderTabs.isOrderPageUrl("신라면세점", "https://m.shilladfs.com/estore/kr/ko/login?nextUrl=%2Festore%2Fkr%2Fko%2Fmyshilla%2Forder"))
    }

    @Test
    fun shillaCookieLookupUsesOrderPathSoPathScopedSessionCookieIsCaptured() {
        // Set-Cookie 실측: JSESSIONID-B2CACC Path=/estore, shillaHistoryKey Path=/estore/kr/ko
        // CookieManager.getCookie 는 경로 / 에 맞는 쿠키만 돌려주므로 주문내역 경로로 읽는다
        assertEquals("https://m.shilladfs.com/estore/kr/ko/myshilla/order",
            PersonSessions.cookieLookupUrl("m.shilladfs.com", "신라면세점"))
        assertEquals("https://shilladfs.com/estore/kr/ko/myshilla/order",
            PersonSessions.cookieLookupUrl("shilladfs.com", "신라면세점"))
        // 다른 면세점은 기존대로 도메인 루트에서 읽는다
        assertEquals("https://m.kor.lps.lottedfs.com/",
            PersonSessions.cookieLookupUrl("m.kor.lps.lottedfs.com", "롯데면세점"))
        assertEquals("https://www.ssgdfs.com/",
            PersonSessions.cookieLookupUrl("www.ssgdfs.com", "신세계면세점"))
    }

    @Test
    fun expandPeriodJsReadsDateInputTitleAndRecentPrefixInSelect() {
        val js = OrderTabs.expandPeriodJs()
        // 신라 모바일 날짜 입력은 title="시작일 선택"/"종료일 선택", id 가 Sdate/Edate 형태다
        assertTrue(js.contains("getAttribute('title')"))
        assertTrue(js.contains("sdate"))
        assertTrue(js.contains("edate"))
        // select 옵션 문구 '최근 6개월' 도 6개월로 인식한다
        assertTrue(js.contains("otRaw.replace(/^최근\\s*/,'').replace(/\\s*이내$/,'')"))
    }

    @Test
    fun readPageJsKnowsShillaOrderHistoryDom() {
        val js = OrderTabs.readPageJs()
        listOf(".order_history_wrap .order_item", ".item_wrap", ".item_number .number",
            ".item_info .item_title .title", ".item_price .dollar", ".item_price .won",
            ".prd_label_branch", ".item_event", ".online_content", ".offline_content",
            "shCards", "신라 order_item×").forEach {
            assertTrue("readPageJs 에 '$it' 없음", js.contains(it))
        }
        // 신라 전용 분기는 일반 카드 스캔보다 먼저 와야 한다
        assertTrue(js.indexOf("shCards.length>0") < js.indexOf("var all=document.querySelectorAll('li,article,tr,div,section')"))
    }

    @Test
    fun shillaOrderCardsFromOnlineAndOfflineSectionsParseAsValidOrders() {
        // readPageJs 신라 분기가 만드는 카드와 같은 모양의 텍스트
        val online = """
===ITEM===
NAMEHINT: [설화수] 윤조에센스 90ml
ORDERMETA: 주문번호 2026122500001234 | 주문일 2026.12.25 | 온라인
주문번호 2026122500001234
주문번호
설화수 윤조에센스 90ml
${'$'}120.00
160,000원
주문일 2026.12.25
인도가능
온라인
""".trimIndent()
        val offline = """
===ITEM===
NAMEHINT: [조말론] 우드 세이지 앤 씨 솔트 코롱 100ml
ORDERMETA: 주문번호 2026122500005678 | 주문일 2026.12.24 | 수령장소 서울점 | 오프라인
주문번호 2026122500005678
주문번호
조말론 우드 세이지 앤 씨 솔트 코롱 100ml
${'$'}95.50
128,000원
주문일 2026.12.24
서울점
오프라인
""".trimIndent()
        val full = """
신라면세점 주문내역
총 2건
주문일 2026.12.25
출국일 2027.02.15
""".trimIndent()
        val payload = online + "\n" + offline + "\n===FULL===\n" + full
        // 온라인 탭으로 읽는 상황(forceChannel)에서도 오프라인 카드는 본문의 '오프라인' 표기로 구분된다
        val items = ImportParser.parse(payload, "신라면세점", channelHint = "온라인", forceChannel = true)
        assertEquals(2, items.size)
        assertEquals(2, OrderTabs.validCount(items))
        val on = items.first { it.orderNo == "2026122500001234" }
        assertEquals("신라면세점", on.store)
        assertEquals("온라인", on.channel)
        assertEquals("설화수", on.brand)
        assertEquals("윤조에센스 90ml", on.name)
        assertEquals(120.0, on.priceUsd, 0.001)
        assertEquals(160000.0, on.priceKrw, 0.001)
        assertEquals("인도가능", on.status)
        assertTrue(on.isPendingPickup())
        assertEquals("2026-12-25", on.purchaseDate)
        assertEquals("2027-02-15", on.pickupDate)
        val off = items.first { it.orderNo == "2026122500005678" }
        assertEquals("오프라인", off.channel)
        assertEquals("서울점", off.location)
    }

    @Test
    fun explicitZeroOrdersCoversShillaNoticeVariants() {
        assertTrue(OrderTabs.isExplicitZeroOrders("주문/취소 내역이 없습니다"))
        assertTrue(OrderTabs.isExplicitZeroOrders("조회된 주문내역이 존재하지 않습니다"))
        assertTrue(OrderTabs.isExplicitZeroOrders("주문내역\n총\n0\n건"))
        assertEquals(false, OrderTabs.isExplicitZeroOrders("전체 총 3건 주문번호 2026122500001234 윤조에센스 \$120"))
        assertEquals(false, OrderTabs.isExplicitZeroOrders("주문 0건 또는 인식 실패"))
    }

    @Test
    fun shillaIndoGaneungStatusIsPendingAndRankedWithProgress() {
        assertTrue(ImportParser.isClearStatus("인도가능"))
        val p = Purchase(name = "윤조에센스 90ml", priceUsd = 120.0, channel = "온라인", status = "인도가능")
        assertEquals("pending", PurchaseStats.bucketOf(p))
        assertTrue(p.isPendingPickup())
        // 같은 주문이 다른 탭에서 '주문완료'로 보여도 더 구체적인 '인도가능'을 유지한다
        val collected = mutableListOf<Purchase>()
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "윤조에센스 90ml", priceUsd = 120.0, channel = "온라인", orderNo = "O1", status = "주문완료")
        ))
        OrderTabs.mergeCollected(collected, listOf(
            Purchase(name = "윤조에센스 90ml", priceUsd = 120.0, channel = "온라인", orderNo = "O1", status = "인도가능")
        ))
        assertEquals("인도가능", collected[0].status)
    }

    // ---- v1.34: 현대면세점 쿠키·로그인 벽·마이현대 주문 카드 파싱 ----

    @Test
    fun personSessionCaptureSkipsLoginWallAndGuidePages() {
        // 현대 주문내역 주소는 비로그인 시 http addLginBase.do(;jsessionid 포함)로 302 된다 (2026-12-25 실측).
        // 그 화면의 익명 쿠키로 저장된 세션을 덮어쓰지 않아야 한다.
        assertFalse(PersonSessions.isCapturableUrl(
            "https://m.hddfs.com/shop/mm/mbshAuca/addLginBase.do;jsessionid=CVutquHJZ?redirectUrl=http%3A%2F%2Fm.hddfs.com%3A80%2Fshop%2Fmm%2FmyOrder%2FlistOrder.do"))
        assertFalse(PersonSessions.isCapturableUrl("https://m.hddfs.com/shop/mm/mbshAuca/addLginBase.do"))
        assertFalse(PersonSessions.isCapturableUrl(
            "https://www.hddfs.com/shop/mm/mbshAuca/addLgin.do?redirectUrl=https%3A%2F%2Fm.hddfs.com%2Fshop%2Fmm%2FmyOrder%2FlistOrder.do"))
        assertFalse(PersonSessions.isCapturableUrl(
            "https://m.shilladfs.com/estore/kr/ko/login?nextUrl=%2Festore%2Fkr%2Fko%2Fmyshilla%2Forder"))
        assertFalse(PersonSessions.isCapturableUrl("https://m.kor.lps.lottedfs.com/kr/customer/csContents?prmr=01&scnd=05"))
        // 주문내역·일반 화면은 그대로 저장한다
        assertTrue(PersonSessions.isCapturableUrl("https://m.hddfs.com/shop/mm/myOrder/listOrder.do"))
        assertTrue(PersonSessions.isCapturableUrl("https://www.ssgdfs.com/kr/mypage/initMyOrderList"))
        assertTrue(PersonSessions.isCapturableUrl("https://m.shilladfs.com/estore/kr/ko/myshilla/order"))
        assertTrue(PersonSessions.isCapturableUrl(""))
        assertTrue(PersonSessions.isCapturableUrl(null))
    }

    @Test
    fun hyundaiCookieLookupStaysAtDomainRoot() {
        // 2026-12-25 실측 Set-Cookie: m.hddfs.com JSESSIONID path=/ (secure, HttpOnly), www.hddfs.com DFPKO_JSESSIONID path=/
        // → 신라(/estore)처럼 하위 경로 세션 쿠키가 없어 도메인 루트에서 읽는다.
        assertEquals("https://m.hddfs.com/", PersonSessions.cookieLookupUrl("m.hddfs.com", "현대면세점"))
        assertEquals("https://www.hddfs.com/", PersonSessions.cookieLookupUrl("www.hddfs.com", "현대면세점"))
        assertEquals("https://hddfs.com/", PersonSessions.cookieLookupUrl("hddfs.com", "현대면세점"))
    }

    @Test
    fun expiredLoginNoteIncludesWhereItWasDetected() {
        val n = OrderTabs.expiredLoginNote("https://m.hddfs.com/shop/mm/mbshAuca/addLginBase.do;jsessionid=ABC")
        assertEquals("로그인 화면 감지 (m.hddfs.com/shop/mm/mbshAuca/addLginBase.do;jsessionid=ABC)", n)
        assertEquals("로그인 화면 감지", OrderTabs.expiredLoginNote(""))
    }

    @Test
    fun readPageJsKnowsHyundaiMyOdDom() {
        val js = OrderTabs.readPageJs()
        listOf(".my-situation-swiper .my-panel", ".order_list > li", ".order_num",
            ".my-od-product-name", ".my-od-badge", ".order_prodname", ".order_goods_info",
            ".order_goods_tit", ".order_tit", ".order_detail", ".order-product__status",
            "hdCards", "현대 my-od×").forEach {
            assertTrue("readPageJs 에 '$it' 없음", js.contains(it))
        }
        // 현대 전용 수집은 일반 카드 스캔보다 먼저 와야 한다
        assertTrue(js.indexOf("hdCards.length>0") < js.indexOf("var all=document.querySelectorAll('li,article,tr,div,section')"))
    }

    @Test
    fun hyundaiMyOdPanelCardParsesAsValidOrder() {
        // readPageJs 현대 분기(.my-situation-swiper .my-panel)가 flatText 로 넘기는 카드 모양
        val card = """
===ITEM===
NAMEHINT: 아벤느 클리낭스 클렌징 젤 100ml
ORDERMETA: 주문번호 OR2026122105705 | 2026.12.21 | 주문상태 인도준비중
주문번호 OR2026122105705
2026.12.21
인도준비중
아벤느 클리낭스 클렌징 젤 100ml
100ml
${'$'}20.00
26,000원
출국일 2027.03.15
16:05 인천공항 T1 MU268
""".trimIndent()
        val full = """
현대면세점 주문
총 1건
""".trimIndent()
        val items = ImportParser.parse(card + "\n===FULL===\n" + full, "현대면세점", channelHint = "온라인")
        assertEquals(1, items.size)
        assertEquals(1, OrderTabs.validCount(items))
        val p = items[0]
        assertEquals("현대면세점", p.store)
        assertEquals("OR2026122105705", p.orderNo)
        assertEquals("인도준비", p.status)
        assertTrue(p.isPendingPickup())
        assertEquals(20.0, p.priceUsd, 0.001)
        assertEquals(26000.0, p.priceKrw, 0.001)
        assertEquals("2027-03-15", p.pickupDate)
        assertEquals("MU268", p.flightNo)
        assertTrue("상품명: " + p.name, p.name.contains("아벤느"))
    }

    @Test
    fun hyundaiOrderListRowsWithOrderGoodsInfoParseToo() {
        // .order_list > li .order_goods_info 구조(마이현대 주문내역 목록)에서 뽑히는 카드 모양
        val card = """
===ITEM===
NAMEHINT: [WELEDA] 소금치약 75ml
ORDERMETA: 주문번호 OR2026113005066 | 2026.11.30 | 주문상태 결제완료
주문번호 OR2026113005066
2026.11.30
[WELEDA] 소금치약 75ml
${'$'}1.00
1,391원
출국일 2026.12.31
결제완료
""".trimIndent()
        val items = ImportParser.parse(card + "\n===FULL===\n현대면세점\n총 1건", "현대면세점", channelHint = "온라인")
        assertEquals(1, items.size)
        val p = items[0]
        assertEquals("WELEDA", p.brand)
        assertEquals("소금치약 75ml", p.name)
        assertEquals("OR2026113005066", p.orderNo)
        assertEquals("결제완료", p.status)
        assertEquals(1.0, p.priceUsd, 0.001)
        assertEquals(1391.0, p.priceKrw, 0.001)
        assertEquals("2026-12-31", p.pickupDate)
    }
}
