package com.dsa.test06

import org.junit.Assert.assertEquals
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
}
