package com.dsa.test06

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThumbSearchTest {

    // 2026-12-25 실측 네이버 모바일 이미지 검색("알로에99%촉촉수딩젤2") HTML(imageSearchTabData)의 구조를 축약한 샘플.
    // 값은 `\/`, `\u0026` 로 이스케이프돼 있다.
    private val naverHtml = """<script type="text/javascript">
    var imageSearchTabData = {
	content: { items: [{"type":"image","imgId":"image_sas:blog_a","link":"https:\/\/m.blog.naver.com\/rubirang\/221282546766","source":"네이버 블로그","title":"알로에수딩젤 추천 토니모리 알로에99% 촉촉 수딩젤 활용하는 법","thumb":"https:\/\/search.pstatic.net\/common\/?src=http%3A%2F%2Fblogfiles.naver.net%2Fa.jpg\u0026type=b280","thumb280":"https:\/\/search.pstatic.net\/common\/?src=http%3A%2F%2Fblogfiles.naver.net%2Fa.jpg\u0026type=ff332_332"},
{"type":"image","imgId":"image_sas:blog_b","link":"https:\/\/m.blog.naver.com\/b\/2","source":"네이버 블로그","title":"홀리카홀리카 알로에 99% 수딩젤, 변요한 촉촉로맨스","thumb":"https:\/\/search.pstatic.net\/common\/?src=http%3A%2F%2Fblogfiles.naver.net%2Fb.jpg\u0026type=b280"},
{"type":"image","imgId":"image_sas:blog_c","source":"네이버 블로그","title":"겨울 코트 추천","thumb":"https:\/\/search.pstatic.net\/common\/?src=http%3A%2F%2Fblogfiles.naver.net%2Fc.jpg\u0026type=b280"}]}
	};
    </script>"""

    @Test
    fun relativeUrlsAreResolvedAgainstStoreBase() {
        assertEquals("https://cdn.ssgdfs.com/a.jpg", ThumbSearch.resolveUrl("//cdn.ssgdfs.com/a.jpg", "https://www.ssgdfs.com"))
        assertEquals("https://www.ssgdfs.com/upload/a.jpg", ThumbSearch.resolveUrl("/upload/a.jpg", "https://www.ssgdfs.com"))
        assertEquals("https://www.ssgdfs.com/kr/upload/a.jpg", ThumbSearch.resolveUrl("upload/a.jpg", "https://www.ssgdfs.com/kr/"))
        assertEquals("https://www.ssgdfs.com/a.jpg", ThumbSearch.resolveUrl("../a.jpg", "https://www.ssgdfs.com/kr/"))
        assertEquals("http://img.example.com/a.jpg", ThumbSearch.resolveUrl(" http://img.example.com/a.jpg "))
        assertEquals("", ThumbSearch.resolveUrl("", "https://www.ssgdfs.com"))
        assertEquals("", ThumbSearch.resolveUrl("data:image/png;base64,AAAA", "https://www.ssgdfs.com"))
        // 기준 주소가 없으면 상대경로는 버린다
        assertEquals("", ThumbSearch.resolveUrl("/upload/a.jpg", ""))
        assertEquals("https://www.ssgdfs.com", ThumbSearch.storeBase("신세계면세점"))
        assertEquals("https://kor.lottedfs.com", ThumbSearch.storeBase("롯데면세점"))
        assertEquals("https://www.shilladfs.com", ThumbSearch.storeBase("신라면세점"))
        assertEquals("https://www.hddfs.com", ThumbSearch.storeBase("현대면세점"))
        assertEquals("", ThumbSearch.storeBase("기타"))
    }

    @Test
    fun cssBackgroundUrlAndOgImageAreExtracted() {
        assertEquals(
            "//cdn.ssgdfs.com/bg.jpg",
            ThumbSearch.cssUrl("background-image:url('//cdn.ssgdfs.com/bg.jpg'); background-size:cover")
        )
        assertEquals(
            "https://cdn.example.com/x.png",
            ThumbSearch.cssUrl("background: #fff url(\"https://cdn.example.com/x.png\") no-repeat")
        )
        assertEquals("", ThumbSearch.cssUrl("color:red"))

        assertEquals(
            "//cdn.example.com/og.jpg",
            ThumbSearch.parseOgImage("""<html><head><meta property="og:image" content="//cdn.example.com/og.jpg"><title>x</title></head></html>""")
        )
        assertEquals(
            "https://cdn.example.com/og2.jpg",
            ThumbSearch.parseOgImage("""<meta content="https://cdn.example.com/og2.jpg" property="og:image">""")
        )
        assertEquals("", ThumbSearch.parseOgImage("<html><head><title>no image</title></head></html>"))
    }

    @Test
    fun queryCandidatesDropTrailingQuantityAndAddBrand() {
        assertEquals(
            listOf("알로에99%촉촉수딩젤2", "알로에99%촉촉수딩젤"),
            ThumbSearch.queryCandidates("알로에99%촉촉수딩젤2")
        )
        val withBrand = ThumbSearch.queryCandidates("알로에99%촉촉수딩젤2", "토니모리")
        assertEquals("알로에99%촉촉수딩젤2", withBrand[0])
        assertEquals("알로에99%촉촉수딩젤", withBrand[1])
        assertTrue(withBrand.contains("토니모리 알로에99%촉촉수딩젤"))
        // 이름에 이미 브랜드가 있으면 중복으로 붙이지 않는다
        assertTrue(ThumbSearch.queryCandidates("토니모리 알로에 수딩젤", "토니모리").none { it.startsWith("토니모리 토니모리") })
        assertEquals(emptyList<String>(), ThumbSearch.queryCandidates("   "))
        // 개인정보(교환권번호·날짜 등)가 섞여 들어오지 않는다 — 이름만 정제한다
        assertEquals(listOf("알로에 수딩젤 2개", "알로에 수딩젤"), ThumbSearch.queryCandidates("  알로에   수딩젤 2개 "))
    }

    @Test
    fun naverSearchHtmlItemsAreParsedWithEscapesDecoded() {
        val items = ThumbSearch.parseNaverItems(naverHtml)
        assertEquals(3, items.size)
        assertEquals("알로에수딩젤 추천 토니모리 알로에99% 촉촉 수딩젤 활용하는 법", items[0].title)
        assertEquals(
            "https://search.pstatic.net/common/?src=http%3A%2F%2Fblogfiles.naver.net%2Fa.jpg&type=ff332_332",
            items[0].thumb
        )
        assertEquals("https://m.blog.naver.com/rubirang/221282546766", items[0].link)
        assertEquals("네이버 블로그", items[0].source)
        // thumb280 이 없으면 thumb 을 쓴다
        assertEquals(
            "https://search.pstatic.net/common/?src=http%3A%2F%2Fblogfiles.naver.net%2Fb.jpg&type=b280",
            items[1].thumb
        )
        assertEquals("https://m.search.naver.com/search.naver?where=m_image&query=%EC%95%8C%EB%A1%9C%EC%97%90", ThumbSearch.naverSearchUrl("알로에"))
    }

    @Test
    fun pickBestChoosesMatchingProductAndRejectsUnrelatedResults() {
        val items = ThumbSearch.parseNaverItems(naverHtml)
        val pick = ThumbSearch.pickBest(items, "알로에99%촉촉수딩젤2")
        assertEquals("알로에수딩젤 추천 토니모리 알로에99% 촉촉 수딩젤 활용하는 법", pick?.title)
        assertTrue(pick!!.thumb.contains("ff332_332"))

        // 상품명 토큰이 결과 제목에 거의 없으면 잘못된 사진을 붙이지 않는다
        assertNull(ThumbSearch.pickBest(items, "자몽향초 디퓨저"))
        assertNull(ThumbSearch.pickBest(emptyList(), "알로에99%촉촉수딩젤2"))
    }

    @Test
    fun tokensAndProductKeyIgnorePunctuationAndSingleDigitQuantity() {
        assertEquals(listOf("알로에", "99", "촉촉수딩젤"), ThumbSearch.tokens("알로에99%촉촉수딩젤2"))
        assertEquals(3, ThumbSearch.matchScore("토니모리 알로에 99% 촉촉 수딩젤", "알로에99%촉촉수딩젤2"))
        assertEquals("알로에99촉촉수딩젤2", ThumbSearch.productKey("알로에99%촉촉수딩젤2"))
        assertEquals(ThumbSearch.productKey("알로에99%촉촉수딩젤2", "토니모리"), ThumbSearch.productKey("알로에 99% 촉촉수딩젤2", "토니모리"))
    }

    @Test
    fun pickBestCanSkipPreviousThumbWhenSearchingAgain() {
        val items = listOf(
            ThumbSearch.ImageItem("알로에99% 촉촉 수딩젤", "https://img/first.jpg", "", ""),
            ThumbSearch.ImageItem("토니모리 알로에 99% 촉촉수딩젤", "https://img/second.jpg", "", "")
        )
        // '썸네일 다시 찾기'는 이전에 보여주던 썸네일을 건너뛰고 다음 후보를 고른다
        assertEquals("https://img/second.jpg", ThumbSearch.pickBest(items, "알로에99%촉촉수딩젤2", "https://img/first.jpg")?.thumb)
        // 제외할 후보밖에 없으면 null → 호출 쪽이 기존 썸네일을 유지한다
        assertNull(ThumbSearch.pickBest(items.take(1), "알로에99%촉촉수딩젤2", "https://img/first.jpg"))
    }
}
