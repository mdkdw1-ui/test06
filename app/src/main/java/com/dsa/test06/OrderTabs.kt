package com.dsa.test06

object OrderTabs {
    // 신세계 주문내역 탭은 "온라인몰 / 출국장 / 입국장 / 오프라인 지점" 형태이고
    // 다른 면세점은 "온라인 / 오프라인" 형태다. 탭 id와 저장할 구분을 분리한다.
    data class TabSpec(val id: String, val channel: String)
    val tabSpecs = listOf(
        TabSpec("온라인몰", "온라인"),
        TabSpec("출국장", "출국장"),
        TabSpec("입국장", "입국장"),
        TabSpec("오프라인 지점", "오프라인"),
        TabSpec("온라인", "온라인"),
        TabSpec("오프라인", "오프라인")
    )
    val channels = tabSpecs.map { it.id }

    // 신세계면세점 주문내역은 탭 전환이 아니라 4개의 서로 다른 URL이다 (2026-12-25 실측).
    //   온라인몰 > 출국장 / 온라인몰 > 입국장 / 오프라인 지점 > 출국장 / 오프라인 지점 > 입국장
    // 탭 클릭에 기대지 않고 이 4개 URL을 직접 순회해 읽는다.
    data class PageSpec(val url: String, val id: String, val channel: String)
    val shinsegaePages = listOf(
        PageSpec("https://www.ssgdfs.com/kr/mypage/initMyOrderList", "온라인몰 출국장", "온라인"),
        PageSpec("https://www.ssgdfs.com/kr/mypage/initMyOrderEntryList", "온라인몰 입국장", "입국장"),
        PageSpec("https://www.ssgdfs.com/kr/mypage/initMyOffOrderList", "오프라인 지점 출국장", "오프라인"),
        PageSpec("https://www.ssgdfs.com/kr/mypage/initMyOffOrderEntryList", "오프라인 지점 입국장", "오프라인 입국장")
    )
    val shinsegaeUrls: List<String> get() = shinsegaePages.map { it.url }

    // 롯데면세점 주문내역은 모바일 WebView에서 m.kor.lps.lottedfs.com 의 "…/mypage/order/*" 경로만 열린다
    // (2026-12-25 HTTP 확인). PC 경로(kor.lps.lottedfs.com/kr/mypage/onlineOrder)는 모바일 UA에서
    // m.kor.lps.lottedfs.com/kr/mypage/onlineOrder → 400 오류 페이지로 튕긴다.
    //   인터넷면세점(온라인) / 롯데면세점(지점)(오프라인) 2개 URL을 직접 순회해 읽는다.
    val lottePages = listOf(
        PageSpec("https://m.kor.lps.lottedfs.com/kr/mypage/order/onlineOrder", "인터넷면세점 주문", "온라인"),
        PageSpec("https://m.kor.lps.lottedfs.com/kr/mypage/order/offlineOrder", "롯데면세점(지점) 주문", "오프라인")
    )
    val lotteUrls: List<String> get() = lottePages.map { it.url }

    // 롯데면세점 모바일 직접 주소 (리다이렉트 없이 200 — 2026-12-25 HTTP 확인).
    //   홈:   https://m.kor.lottedfs.com/kr/shopmain/home  → 200 (1홉)
    //   로그인: https://m.kor.lps.lottedfs.com/kr/member/login → 200 (1홉)
    //   ⚠ PC 시작 주소 https://kor.lottedfs.com 은 모바일 UA에서 /kr → m.kor.lottedfs.com/kr 로 가는데,
    //     Accept-Encoding 에 gzip만 있고 br이 없는 WebView(롯데 쿠키가 비어 있는 첫 로그인 상태)에서는
    //     m.kor.lottedfs.com/kr 이 다시 kor.lottedfs.com/kr 로 302 를 보내 무한 핑퐁
    //     (net::ERR_TOO_MANY_REDIRECTS)에 걸린다.
    //     그래서 롯데는 이 직접 모바일 주소들만 시작 주소로 쓴다.
    const val LOTTE_HOME_URL = "https://m.kor.lottedfs.com/kr/shopmain/home"
    const val LOTTE_LOGIN_BASE = "https://m.kor.lps.lottedfs.com/kr/member/login"

    /** 로그인 성공 뒤 바로 온라인 주문내역으로 오도록 returnurl 을 붙인 롯데 로그인 시작 주소. */
    val LOTTE_LOGIN_URL: String = LOTTE_LOGIN_BASE + "?returnurl=" +
        java.net.URLEncoder.encode(lottePages[0].url, "UTF-8")

    // 신라면세점 주문내역 (로그인 필요 — 비로그인 시 로그인 화면으로 리다이렉트)
    const val SHILLA_ORDER_URL = "https://m.shilladfs.com/estore/kr/ko/myshilla/order"
    // 현대면세점 주문내역 (로그인 필요 — 비로그인 시 로그인 화면으로 리다이렉트)
    const val HYUNDAI_ORDER_URL = "https://m.hddfs.com/shop/mm/myOrder/listOrder.do"

    // 로그인 저장 뒤 오늘의 주문내역을 바로 읽기 시작할 주소 (2026-12-25 확인)
    val defaultOrderUrls = mapOf(
        "신세계면세점" to "https://www.ssgdfs.com/kr/mypage/initMyOrderList",
        "롯데면세점" to lottePages[0].url,
        "신라면세점" to SHILLA_ORDER_URL,
        "현대면세점" to HYUNDAI_ORDER_URL
    )

    /** 로그인 화면 URL인지 (login/signin/addLgin 계열 포함 — 신라·현대 리다이렉트 주소 포함). */
    fun isLoginUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("login") || lower.contains("signin") || lower.contains("sign-in") ||
            lower.contains("addlgin")
    }

    /**
     * v1.34: 로그인 만료(로그인 화면 감지) 보고 문구. 어느 화면에서 만료로 판정했는지 주소를 함께 남긴다.
     * 예) "로그인 화면 감지 (m.hddfs.com/shop/mm/mbshAuca/addLginBase.do)"
     */
    fun expiredLoginNote(url: String): String {
        val short = url.trim().substringAfter("://").take(64)
        return if (short.isBlank()) "로그인 화면 감지" else "로그인 화면 감지 ($short)"
    }

    /** 탭 클릭 대신 주문내역 URL을 직접 순회해야 하는 면세점의 페이지 목록. 없으면 빈 목록(탭 탐지 방식). */
    fun pagesFor(store: String): List<PageSpec> = when (store) {
        "신세계면세점" -> shinsegaePages
        "롯데면세점" -> lottePages
        else -> emptyList()
    }

    fun isShinsegaeOrderUrl(url: String): Boolean {
        if (url.isBlank()) return false
        return shinsegaePages.any { p -> url.contains(p.url.substringAfter("ssgdfs.com")) }
    }

    fun isLotteOrderUrl(url: String): Boolean {
        if (url.isBlank()) return false
        return lottePages.any { p -> url.contains(p.url.substringAfter("lottedfs.com")) }
    }

    /**
     * 신라면세점 주문내역 화면 주소인지 (v1.33).
     * 2026-12-25 공개 JS 확인: Fnb.config.moveMyShillaOrderUrl = contextPath + "/myshilla/order"
     *  - 주문내역: https://m.shilladfs.com/estore/kr/ko/myshilla/order (쿼리·해시·하위 경로 포함)
     *  - 주문내역이 아닌 마이신라 화면(/myshilla/main, /myshilla/contents/wishlist 등)이나
     *    nextUrl 에 주문 경로가 인코딩된 로그인 주소는 주문내역으로 보지 않는다.
     */
    fun isShillaOrderUrl(url: String): Boolean {
        if (url.isBlank() || isLoginUrl(url) || isGuideUrl(url)) return false
        val l = url.lowercase()
        return l.contains("shilladfs.com") && l.contains("/myshilla/order")
    }

    /**
     * 롯데면세점에 저장돼 있던 옛 주소(PC 주소·/kr 게이트웨이·루트)를 리다이렉트 루프 없는
     * 모바일 직접 주소로 바꾼다. 롯데 주소가 아니면 null.
     */
    fun safeLotteUrl(url: String?): String? {
        val u = (url ?: "").trim().lowercase()
        if (u.isBlank()) return null
        return when {
            u.contains("/mypage/order/onlineorder") || u.contains("/mypage/onlineorder") -> lottePages[0].url
            u.contains("/mypage/order/offlineorder") || u.contains("/mypage/offlineorder") -> lottePages[1].url
            u.contains("login") || u.contains("signin") || u.contains("addlgin") -> LOTTE_LOGIN_URL
            u.contains("lottedfs.com") -> LOTTE_HOME_URL
            else -> null
        }
    }

    // ---- v1.28: 롯데 고객센터/인도장 안내 페이지(csContents) 오인식 차단 ----
    // 2026-12-25 실기기(v1.27): 기간확장 클릭이 '인도장/상품수령안내'
    // (…/kr/customer/csContents?prmr=01&scnd=05)로 넘어가, 그 안내 화면을 주문 카드 1건으로
    // 읽고 '확인 URL'에도 안내 페이지를 남겼다. 안내 페이지는 절대 주문 카드로 읽지 않는다.

    /** 고객센터·인도장 안내(csContents 등) 페이지 주소인지. 로그인 페이지는 여기서 다루지 않는다. */
    fun isGuideUrl(url: String): Boolean {
        if (url.isBlank()) return false
        val l = url.lowercase()
        if (l.startsWith("javascript:") || l == "about:blank") return false
        return l.contains("/customer/") || l.contains("cscontents") || l.contains("/wancm") ||
            l.contains("/footer/") || l.contains("faq")
    }

    /** 그 면세점의 실제 주문내역 화면 주소인지 (안내·고객센터·로그인 페이지 제외). */
    fun isOrderPageUrl(store: String, url: String): Boolean {
        if (url.isBlank() || isLoginUrl(url) || isGuideUrl(url)) return false
        val l = url.lowercase()
        return when (store) {
            "롯데면세점" -> isLotteOrderUrl(url)
            "신세계면세점" -> isShinsegaeOrderUrl(url)
            "신라면세점" -> isShillaOrderUrl(url)
            else -> listOf("order", "history", "purchase", "mypage", "my-page", "mylotte", "myshilla", "myhd")
                .any { l.contains(it) }
        }
    }

    /**
     * 페이지 맨 앞 텍스트가 고객센터/안내 페이지 머리글인지.
     * 롯데 csContents(인도장/상품수령안내): "인도장/상품수령안내 이전 검색 장바구니 …"
     */
    fun isGuidePageHead(text: String): Boolean {
        val head = text.replace(Regex("\\s+"), " ").trim().take(240)
        if (head.isEmpty()) return false
        if (head.contains("인도장/상품수령안내")) return true
        if (head.contains("상품수령안내 이전")) return true
        return false
    }

    /**
     * 주문내역 화면이 "총 0건"처럼 주문이 실제로 없다는 것을 본문에 직접 명시하는지 (v1.29).
     *  - 롯데 지점 주문내역 실기기 본문: "… 6개월 / 전체 총 0건 오프라인 회원 구매실적 …"
     * 이 문구가 보이면 '인식 실패'가 아니라 '실제 0건(정상)'으로 구분한다.
     */
    fun isExplicitZeroOrders(text: String): Boolean {
        if (text.isBlank()) return false
        val t = text.replace(Regex("\\s+"), " ")
        if (Regex("총\\s*0\\s*건").containsMatchIn(t)) return true
        if (Regex("(?:주문|구매)(?:\\s*내역)?\\s*이?\\s*없(?:습니다|어요)").containsMatchIn(t)) return true
        // v1.33: '주문/취소 내역이 없습니다', '조회된 주문내역이 존재하지 않습니다' 같은 변형 (신라면세점)
        if (Regex("(?:주문|구매|조회)[^\\n]{0,14}내역[^\\n]{0,4}(?:없|존재하지\\s*않)").containsMatchIn(t)) return true
        return false
    }

    /**
     * '더보기'를 누르며 단계별로 스크롤한다 (v1.29).
     * 헤더·푸터·내비·배너 안의 링크와 다른 경로/다른 호스트로 가는 링크·폼·onclick 은 누르지 않는다
     * (롯데 모바일 주문내역의 '더보기' 비슷한 요소가 고객센터(csContents)로 나가는 것을 막는다).
     */
    fun scrollStepJs(fraction: Double): String = """(function(){try{
function visMore(e){if(!e)return false;var s=getComputedStyle(e);if(s.display==='none'||s.visibility==='hidden')return false;var r=e.getBoundingClientRect();return r.width>=8&&r.height>=8;}
function chromeMore(e){return !!(e&&e.closest&&e.closest('header,nav,footer,aside,[role=navigation],[class*="gnb"],[class*="footer"],[class*="header"],[class*="quick"],[class*="banner"],[class*="topmenu"],[class*="bottommenu"]'));}
function badMore(e){
  var BADURL=/\/customer\/|cscontents|wancm|\/member\/login|\/member\/logout|logout/i;
  var a=e.closest?e.closest('a[href]'):null;
  if(a){var h=(a.getAttribute('href')||'').trim().toLowerCase();
    if(h&&h!=='#'&&h.indexOf('javascript:')!==0)return true;
    if(h.indexOf('javascript:')===0&&BADURL.test(h))return true;}
  var f=e.closest?e.closest('form'):null;
  if(f){var act=(f.getAttribute('action')||'').trim();
    if(act&&act.toLowerCase().indexOf('javascript:')!==0){var abs=act;try{abs=new URL(act,location.href).href;}catch(_){return true;}
      try{var u=new URL(abs,location.href);var cp=(location.pathname||'').replace(/\/+$/,'')||'/';var tp=(u.pathname||'').replace(/\/+$/,'')||'/';
        if(u.host!==location.host||tp!==cp)return true;}catch(_){return true;}
    } else if(act&&BADURL.test(act))return true;}
  var on='';for(var n=e,k=0;n&&k<3;n=n.parentElement,k++){on+=' '+((n.getAttribute&&n.getAttribute('onclick'))||'');}
  if(BADURL.test(on)||/location\s*\.\s*(href|replace|assign)\s*=/i.test(on)||/window\.open\s*\(/i.test(on))return true;
  return false;
}
var els=document.querySelectorAll('a,button');
for(var i=0;i<els.length;i++){var e=els[i];
  var t=(e.innerText||'').replace(/\s+/g,' ').trim();
  var h=(e.getAttribute&&e.getAttribute('href')||'').trim().toLowerCase();
  if(h&&h!=='#'&&h.indexOf('javascript:')!==0)continue;
  if(t==='더보기'||t==='목록 더보기'){if(visMore(e)&&!chromeMore(e)&&!badMore(e)){try{e.click();}catch(_){}}break;}}
window.scrollTo(0,(document.body?document.body.scrollHeight:0)*""" + fraction + """);
}catch(e){} return true;})()"""

    /**
     * 롯데 모바일 주문내역의 접힌 아코디언을 안전하게 펼친다 (v1.32).
     *  - `.new_order_history` 안의 아코디언 dt 버튼/안전한 dt 앵커만 최대 8개 누른다.
     *  - 다른 페이지로 가는 a[href]·onclick(location=, window.open, /customer/, csContents, orderDetail 등)은 절대 누르지 않는다.
     *  - 이미 dt.on 이고 dd 내용이 있는 것은 건너뛴다.
     * 반환 JSON: {tried, clicked, before(본문 textContent 길이), note}
     */
    fun expandAccordionJs(): String = """(function(){try{
function vis(e){if(!e)return false;var s=getComputedStyle(e);if(s.display==='none'||s.visibility==='hidden')return false;var r=e.getBoundingClientRect();return r.width>=8&&r.height>=8;}
var BADURL=/\/customer\/|cscontents|wancm|\/member\/login|\/member\/logout|logout|orderdetail/i;
function badNav(e){
  if(!e)return true;
  var on='';for(var n=e,k=0;n&&k<4;n=n.parentElement,k++){on+=' '+((n.getAttribute&&n.getAttribute('onclick'))||'');}
  if(BADURL.test(on)||/location\s*\.\s*(href|replace|assign)\s*=/i.test(on)||/window\.open\s*\(/i.test(on))return true;
  var a=e.closest?e.closest('a[href]'):null;
  if(a){var h=(a.getAttribute('href')||'').trim();var l=h.toLowerCase();
    if(h&&h!=='#'&&l.indexOf('javascript:')!==0)return true;
    if(l.indexOf('javascript:')===0&&BADURL.test(l))return true;
    if((a.getAttribute('onclick')||'').trim()!=='')return true;}
  var f=e.closest?e.closest('form'):null;
  if(f){var act=(f.getAttribute('action')||'').trim();if(act&&act.toLowerCase().indexOf('javascript:')!==0)return true;}
  return false;
}
var sel='.new_order_history .accordion_list > dl > dt > button, .new_order_history .accordionBox > dt > button, .new_order_history .accordion_list > dl > dt > a, .new_order_history .accordionBox > dt > a';
var els=document.querySelectorAll(sel),tried=0,clicked=0,note=[];
for(var i=0;i<els.length&&clicked<8;i++){
  var e=els[i];
  if(e.closest&&e.closest('.layerpop,[class*="layerpop"],[role="dialog"],.lotte_layer'))continue;
  if(!vis(e))continue;
  tried++;
  var dt=e.parentElement||e;
  if(badNav(e)){note.push('skip');continue;}
  var dd=null,nx=dt.nextElementSibling;
  for(var m=0;nx&&m<3;nx=nx.nextElementSibling,m++){if((nx.tagName||'').toUpperCase()==='DD'){dd=nx;break;}}
  if(dt.classList&&dt.classList.contains('on')&&dd&&(dd.textContent||'').trim().length>40){continue;}
  try{e.click();clicked++;note.push((e.tagName||'').toLowerCase());}catch(_){}
}
var body=document.body?(document.body.textContent||''):'';
return JSON.stringify({tried:tried,clicked:clicked,before:body.length,note:note.slice(0,8).join(',')});
}catch(e){return JSON.stringify({tried:0,clicked:0,before:0,note:''});}})()"""

    /** 아코디언 펼침 뒤 상세 AJAX 로딩으로 본문 글자 수가 늘었는지 확인용. */
    fun accordionLenJs(): String =
        "(function(){try{var b=document.body;return JSON.stringify({len:b?(b.textContent||'').length:0});}catch(e){return JSON.stringify({len:0});}})()"

    fun hostOf(url: String): String =
        Regex("^https?://([^/?#]+)").find(url.trim())?.groupValues?.get(1)?.lowercase()?.removePrefix("www.") ?: ""

    /** 같은 면세점 사이트(예: lottedfs.com, ssgdfs.com, shilladfs.com, hddfs.com)인지. */
    fun isSameSite(a: String, b: String): Boolean {
        fun siteKey(u: String): String {
            val h = hostOf(u)
            val parts = h.split('.')
            return if (parts.size >= 2) parts.takeLast(2).joinToString(".") else h
        }
        val ka = siteKey(a); val kb = siteKey(b)
        return ka.isNotBlank() && ka == kb
    }

    /**
     * 주문내역 URL을 직접 순회하는 중 메인 프레임 이동을 막아야 하는지.
     *  - 로그인 화면은 통과(만료 감지)
     *  - 지금 읽어야 하는 주문내역과 같은 경로(쿼리·해시 포함)면 통과
     *  - 안내/고객센터 페이지(csContents 등)이거나 같은 사이트의 다른 페이지면 차단
     */
    fun shouldBlockOrderNav(store: String, expectedOrderUrl: String, targetUrl: String): Boolean {
        if (targetUrl.isBlank() || expectedOrderUrl.isBlank()) return false
        val low = targetUrl.trim().lowercase()
        if (low.startsWith("javascript:") || low == "about:blank") return false
        if (isLoginUrl(targetUrl)) return false
        val exp = expectedOrderUrl.substringBefore('#').substringBefore('?').trimEnd('/')
        val base = targetUrl.substringBefore('#').substringBefore('?').trimEnd('/')
        if (exp.isNotBlank() && (base.equals(exp, ignoreCase = true) || base.startsWith(exp, ignoreCase = true))) return false
        if (isGuideUrl(targetUrl)) return true
        if (isSameSite(targetUrl, expectedOrderUrl)) return true
        return false
    }

    fun channelOf(tabId: String): String =
        tabSpecs.firstOrNull { it.id == tabId }?.channel
            ?: shinsegaePages.firstOrNull { it.id == tabId }?.channel
            ?: lottePages.firstOrNull { it.id == tabId }?.channel
            ?: tabId

    private fun tabJsCore(): String = """
function norm(t){return (t||'').replace(/\s+/g,' ').trim();}
function compact(t){return norm(t).replace(/\s+/g,'').replace(/\(\d+\)$/,'').replace(/\d+건$/,'');}
function vis(e){if(!e)return false;var s=getComputedStyle(e);if(s.display==='none'||s.visibility==='hidden')return false;var r=e.getBoundingClientRect();return r.width>=8&&r.height>=8;}
var ALIAS={
 '온라인몰':['온라인몰','온라인몰주문내역','온라인몰구매내역','온라인몰주문','온라인몰면세품','인터넷면세점','인터넷주문'],
 '출국장':['출국장','출국장점','출국장주문내역','출국장구매내역','출국장면세품','공항인도장','출국장인도'],
 '입국장':['입국장','입국장점','입국장주문내역','입국장구매내역','입국장면세품','입국장인도'],
 '오프라인 지점':['오프라인지점','오프라인점','오프라인매장','시내점','오프라인지점주문내역','오프라인지점구매내역','매장주문내역','지점주문내역'],
 '온라인':['온라인','온라인주문내역','온라인구매내역','온라인쇼핑내역','온라인주문','온라인구매','온라인면세품','온라인면세점'],
 '오프라인':['오프라인','오프라인주문내역','오프라인구매내역','오프라인쇼핑내역','오프라인주문','오프라인구매','오프라인면세품','매장구매','현장구매','지점구매']
};
function specOf(t){
  var s=compact(t);
  if(!s||s.length>26||/SSGDF|마이픽|MYPICK/i.test(s))return '';
  for(var id in ALIAS){if(ALIAS[id].indexOf(s)>=0)return id;}
  return '';
}
function attrSpec(e){
  if(!e.getAttribute)return '';
  var a=((e.getAttribute('data-channel')||'')+' '+(e.getAttribute('data-type')||'')+' '+
    (e.getAttribute('data-tab')||'')+' '+(e.getAttribute('data-value')||'')+' '+
    (e.id||'')+' '+((e.className||'').toString())+' '+(e.getAttribute('onclick')||'')+' '+(e.href||''));
  if(/departure|outbound/i.test(a))return '출국장';
  if(/arrival|inbound/i.test(a))return '입국장';
  if(/off[_-]?line.*(branch|store|shop)|(branch|store|shop).*off[_-]?line/i.test(a))return '오프라인 지점';
  if(/on[_-]?line.*(mall|shop)|(mall|shop).*on[_-]?line/i.test(a))return '온라인몰';
  if(/off[_-]?line|offline/i.test(a))return '오프라인';
  if(/on[_-]?line|online/i.test(a))return '온라인';
  return '';
}
function findTabs(){
  var found={},els=document.querySelectorAll('a,button,li,span,div,label,p,strong,em,td,th,[role=tab],input[type=radio]');
  for(var i=0;i<els.length;i++){
    var e=els[i];if(e.closest&&e.closest('footer'))continue;
    var t=norm(e.innerText||e.textContent||e.value||'');
    if(t.length>30)continue;
    var id=specOf(t);
    if(!id&&t.length<=30&&t.length>0)id=attrSpec(e);
    if(!id)continue;
    var sc=0;
    if(vis(e))sc+=10;
    if(t&&compact(t).length<=12)sc+=6;
    var p=e.parentElement;
    for(var d=0;d<5&&p;d++){var pt=norm(p.innerText||p.textContent||'');
      var hits=0;['온라인몰','출국장','입국장','오프라인','온라인'].forEach(function(k){if(pt.indexOf(k)>=0)hits++;});
      if(hits>=2&&pt.length<300){sc+=18;break;}p=p.parentElement;}
    if(e.getAttribute&&(e.getAttribute('role')==='tab'||e.getAttribute('aria-selected')==='true'))sc+=8;
    if(/tab/i.test((e.className||'').toString()))sc+=6;
    if(e.tagName==='A'||e.tagName==='BUTTON'||e.tagName==='LI'||e.tagName==='LABEL')sc+=5;
    if(e.closest&&e.closest('header,nav'))sc-=4;
    // 같은 탭이면 더 작은(구체적인) 요소를 우선한다
    sc-=Math.min(8,(e.querySelectorAll?e.querySelectorAll('*').length:0));
    if(!found[id]||sc>found[id].sc)found[id]={e:e,sc:sc,text:t};
  }
  // select 드롭다운 탭
  var sels=document.querySelectorAll('select');
  for(var j=0;j<sels.length;j++){
    for(var k=0;k<sels[j].options.length;k++){
      var oid=specOf(sels[j].options[k].text||'');
      if(oid&&!found[oid])found[oid]={e:sels[j],sc:7,text:norm(sels[j].options[k].text),opt:sels[j].options[k]};
    }
  }
  return found;
}
"""

    /** 화면에 실제로 있는 탭만 골라 큐에 넣기 위한 탐지. 반환 JSON: {tabs:[id...], texts:{id:text}} */
    fun probeTabsJs(): String = "(function(){try{" + tabJsCore() + """
var f=findTabs(),ids=Object.keys(f),texts={};
ids.forEach(function(id){texts[id]=f[id].text;});
return JSON.stringify({tabs:ids,texts:texts,url:location.href});
}catch(e){return JSON.stringify({tabs:[],texts:{},url:location.href});}})()"""

    /**
     * 탭을 찾아 누른다. 반환 JSON: {found, tabs, text, href, url}
     */
    fun clickTabJs(channel: String): String = "(function(){try{" + tabJsCore() + """
var want='""" + channel + """',f=findTabs(),hit=f[want];
if(!hit)return JSON.stringify({found:false,tabs:Object.keys(f),text:'',href:'',url:location.href});
var best=hit.e;
try{best.scrollIntoView({block:'center'});}catch(_){}
if(hit.opt){
  best.value=hit.opt.value;
  try{best.dispatchEvent(new Event('input',{bubbles:true}));}catch(_){}
  try{best.dispatchEvent(new Event('change',{bubbles:true}));}catch(_){}
  return JSON.stringify({found:true,tabs:Object.keys(f),text:hit.text,href:'',url:location.href});
}
var tg=(best.tagName==='A'||best.tagName==='BUTTON'||best.tagName==='LABEL'||best.tagName==='INPUT')?best:
  (best.closest&&best.closest('a,button,label,[role=tab]'))||best;
var href=(tg.href||best.href||'');
try{tg.dispatchEvent(new MouseEvent('mousedown',{bubbles:true,cancelable:true,view:window}));}catch(_){}
try{tg.dispatchEvent(new MouseEvent('mouseup',{bubbles:true,cancelable:true,view:window}));}catch(_){}
try{tg.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,view:window}));}catch(_){}
try{tg.click();}catch(_){}
if(tg!==best){try{best.click();}catch(_){}}
return JSON.stringify({found:true,tabs:Object.keys(f),text:hit.text,href:href,url:location.href});
}catch(e){return JSON.stringify({found:false,tabs:[],text:'',href:'',url:location.href});}})()"""

    /**
     * 조회 기간을 전체(없으면 화면에서 가장 긴 기간)로 넓힌다.
     * 신세계 기본값 3개월이면 그보다 오래된 오프라인 구매가 안 보인다.
     * select/라디오/칩/날짜 입력칸을 모두 처리하고 조회 버튼까지 누른다.
     * 반환 JSON: {clicked: 설명}
     */
    fun expandPeriodJs(): String = """(function(){try{
function norm(t){return (t||'').replace(/\s+/g,' ').trim();}
function vis(e){if(!e)return false;var s=getComputedStyle(e);if(s.display==='none'||s.visibility==='hidden'||parseFloat(s.opacity||'1')===0)return false;var r=e.getBoundingClientRect();return r.width>=10&&r.height>=10;}
var done=[],clickedEl='';
function fire(e){try{e.dispatchEvent(new Event('input',{bubbles:true}));}catch(_){}
  try{e.dispatchEvent(new Event('change',{bubbles:true}));}catch(_){}
  try{e.dispatchEvent(new Event('blur',{bubbles:true}));}catch(_){}}
// 2026-12-25 v1.27 실기기: 기간확장이 롯데 고객센터 '인도장/상품수령안내'
// (…/kr/customer/csContents?prmr=01&scnd=05) 링크를 눌러 주문내역을 벗어났다.
// 그래서 (1) 헤더·푸터·내비·배너는 건드리지 않고 (2) 기간/조회 필터 영역 안에서만
// (3) '6개월 / 전체' 처럼 기간 문구가 섞인 덩어리는 거르고 (4) 다른 페이지로 가는
// href 링크·다른 경로로 보내는 폼은 절대 누르지 않는다.
var BADURL=/\/customer\/|cscontents|wancm|\/member\/login|\/member\/logout|logout/i;
function notChrome(e){
  if(!e||!e.closest)return true;
  return !e.closest('header,nav,footer,aside,[role=navigation],[class*="gnb"],[class*="footer"],[class*="header"],[class*="quick"],[class*="banner"],[class*="topmenu"],[class*="bottommenu"]');
}
function filterBox(e){
  if(!e||!e.closest)return null;
  var p=e.closest('form,dl,[class*="period"],[class*="term"],[class*="filter"],[class*="search"],[class*="month"],[class*="date"],[id*="period"],[id*="term"],[id*="filter"],[id*="search"],[id*="month"],[id*="date"]');
  if(!p)return null;
  var pt=norm(p.innerText||p.textContent||'');
  if(pt.length>900)return null;
  return p;
}
function periodCtx(e){
  var b=filterBox(e);
  if(b)return norm(b.innerText||b.textContent||'');
  var p=e.parentElement,ctx='';
  for(var d=0;d<4&&p;d++){
    var pt=norm(p.innerText||p.textContent||'');
    if(pt.length>1200)break;
    ctx+=' '+pt;
    if(/기간|개월|년|조회기간|최근/.test(pt))return ctx;
    p=p.parentElement;
  }
  return '';
}
function badForm(e){
  var f=e&&e.closest?e.closest('form'):null;if(!f)return false;
  var act=(f.getAttribute('action')||'').trim();if(!act)return false;
  var low=act.toLowerCase();
  if(low.indexOf('javascript:')===0)return BADURL.test(low);
  var abs=act;try{abs=new URL(act,location.href).href;}catch(_){return true;}
  if(BADURL.test(abs.toLowerCase()))return true;
  try{var u=new URL(abs,location.href);
    var curP=(location.pathname||'').replace(/\/+$/,'')||'/';
    var tgP=(u.pathname||'').replace(/\/+$/,'')||'/';
    if(u.host!==location.host||tgP!==curP)return true;
  }catch(_){return true;}
  return false;
}
function badLink(e){
  if(!e)return false;
  if(badForm(e))return true;
  var a=e.closest?e.closest('a[href]'):null;
  if(a){
    var raw=(a.getAttribute('href')||'').trim();
    var low=raw.toLowerCase();
    if(raw&&raw!=='#'&&low.indexOf('javascript:')!==0&&low.charAt(0)!=='#'){
      var abs=raw;try{abs=new URL(raw,location.href).href;}catch(_){}
      var al=abs.toLowerCase();
      if(BADURL.test(al))return true;
      try{var u=new URL(abs,location.href);
        var curP=(location.pathname||'').replace(/\/+$/,'')||'/';
        var tgP=(u.pathname||'').replace(/\/+$/,'')||'/';
        if(u.host!==location.host||tgP!==curP)return true;
      }catch(_){return true;}
    } else if(low.indexOf('javascript:')===0&&BADURL.test(low))return true;
  }
  var on='';
  for(var n=e,k=0;n&&k<3;n=n.parentElement,k++){on+=' '+((n.getAttribute&&n.getAttribute('onclick'))||'');}
  if(BADURL.test(on)||/location\s*\.\s*(href|replace|assign)\s*=/i.test(on)||/window\.open\s*\(/i.test(on))return true;
  return false;
}
function elemDesc(e){
  if(!e)return '';
  var cls=((e.className||'')+'').split(/\s+/).filter(Boolean).slice(0,2).join('.');
  var a=e.closest?e.closest('a[href]'):null;
  var h=a?(a.getAttribute('href')||''):'';
  return (e.tagName||'').toLowerCase()+(e.id?'#'+e.id:'')+(cls?'.'+cls:'')+(h?' href='+h.slice(0,48):'');
}
function safeClick(e){
  if(!e||badLink(e))return false;
  try{e.click();}catch(_){}
  return true;
}
function periodRank(t){
  t=norm(t).replace(/\s+/g,'');
  if(!t||t.length>8||/[,+·&|\/]/.test(t))return -1;
  if(/^(전체|전체기간|모든기간|전기간|최대)$/.test(t))return 100;
  if(/^최근(전체|전체기간|모든기간)$/.test(t))return 100;
  var m=t.match(/^(\d+)(년|개월|주|일)$/);
  if(m){
    var n=parseInt(m[1],10);
    if(m[2]==='년')return n*12;
    if(m[2]==='개월')return n;
    if(m[2]==='주')return Math.max(1,Math.floor(n/4));
    return 1;
  }
  return -1;
}
// 0) 신세계: button.btTerm#srchTermBtn(기본 3개월)을 열어 6개월 라디오를 고른다.
//    6개월 라디오 클릭 즉시 URL 해시가 srch_term=6 으로 바뀌며 조회된다.
var termPicked=false;
var termBtn=document.querySelector('#srchTermBtn,button.btTerm');
if(termBtn&&vis(termBtn)&&!badLink(termBtn)){
  var termTxt=norm(termBtn.innerText||termBtn.textContent||'');
  if(!/6\s*개월|전체/.test(termTxt)){safeClick(termBtn);}
  var rds=document.querySelectorAll('input[type=radio]');
  for(var q=0;q<rds.length;q++){
    var rEl=rds[q],rLab=null;
    if(rEl.id){try{rLab=document.querySelector('label[for="'+rEl.id+'"]');}catch(_){}}
    if(!rLab&&rEl.closest)rLab=rEl.closest('label');
    var rTxt=norm((rLab?rLab.innerText||rLab.textContent:'')+' '+(rEl.value||'')+' '+(rEl.getAttribute('aria-label')||''));
    if(/6\s*개월/.test(rTxt)&&rTxt.length<=30&&!badLink(rLab||rEl)){
      try{(rLab||rEl).click();}catch(_){}
      if(!rEl.checked){try{rEl.click();}catch(_){}}
      termPicked=true;done.push('기간:6개월');clickedEl=elemDesc(rLab||rEl);break;
    }
  }
  if(!termPicked){
    var labs=document.querySelectorAll('label,button,a,span,li');
    for(var q2=0;q2<labs.length;q2++){
      var lTxt=norm(labs[q2].innerText||labs[q2].textContent||'');
      if(/^6\s*개월$/.test(lTxt)&&vis(labs[q2])&&notChrome(labs[q2])&&periodCtx(labs[q2])&&!badLink(labs[q2])){
        if(safeClick(labs[q2])){termPicked=true;done.push('기간:6개월');clickedEl=elemDesc(labs[q2]);}
        break;
      }
    }
  }
}
// 1) 기간 select: 현재 선택보다 긴 옵션이 있으면 가장 긴 쪽(전체 포함)으로 (기간 필터 영역 안에서만)
var sels=document.querySelectorAll('select');
for(var i=0;i<sels.length;i++){
  if(!vis(sels[i])||!notChrome(sels[i])||!filterBox(sels[i])||badLink(sels[i]))continue;
  var best=null,br=-1,hasPeriod=false,curRank=-1;
  for(var k=0;k<sels[i].options.length;k++){
    var otRaw=norm(sels[i].options[k].text||'');
    var ot=otRaw.replace(/^최근\s*/,'').replace(/\s*이내$/,'');
    var r=periodRank(ot);
    if(/개월|년|전체|최대/.test(ot)&&r>=0)hasPeriod=true;
    if(r>br){br=r;best=sels[i].options[k];}
    if(sels[i].options[k].value===sels[i].value||sels[i].options[k].selected)curRank=Math.max(curRank,r);
  }
  if(hasPeriod&&best&&br>0&&br>curRank&&sels[i].value!==best.value){
    sels[i].value=best.value;fire(sels[i]);done.push('select:'+norm(best.text));
  }
}
// 2) 날짜 입력칸: 시작일을 오래전으로, 종료일을 오늘로 (기간 필터 영역 안에서만)
var today=new Date(),iso=function(d){return d.getFullYear()+'-'+('0'+(d.getMonth()+1)).slice(-2)+'-'+('0'+d.getDate()).slice(-2);};
var inputs=document.querySelectorAll('input');
for(var j=0;j<inputs.length;j++){
  var inp=inputs[j],key=((inp.id||'')+' '+(inp.name||'')+' '+(inp.placeholder||'')+' '+(inp.getAttribute('aria-label')||'')+' '+(inp.getAttribute('title')||'')).toLowerCase();
  var isDate=inp.type==='date'||/date|날짜|기간|시작|종료|from|to|start|end|bgn|begin/.test(key);
  if(!isDate||inp.type==='hidden'||!vis(inp)||!notChrome(inp)||!filterBox(inp)||badLink(inp))continue;
  var isStart=/start|from|bgn|begin|시작|부터|sdate/.test(key);
  var isEnd=/end|to|종료|까지|edate/.test(key)&&!isStart;
  if(!isStart&&!isEnd)continue;
  var val=isStart?'2020-01-01':iso(today);
  if(inp.type!=='date'&&/\d{4}\.\d{2}\.\d{2}/.test(inp.value||''))val=val.replace(/-/g,'.');
  if(inp.value!==val){inp.value=val;fire(inp);done.push((isStart?'시작일':'종료일')+val);}
}
// 3) 기간 칩/라디오: 전체 > 5년 > 2년 > 1년 > 6개월 > 3개월 순, 기간 필터 영역 안에서만
//    ('6개월 / 전체' 같은 섞인 문구, 다른 페이지로 가는 링크는 절대 누르지 않는다)
if(!termPicked){
var cand=[];
var els=document.querySelectorAll('a,button,label,li,span,div,[role=tab],input[type=radio]');
for(var n=0;n<els.length;n++){
  var e=els[n];if(!notChrome(e)||!vis(e)||badLink(e))continue;
  var t=norm(e.innerText||e.textContent||'');
  if(t.length>10)continue;
  var r=periodRank(t.replace(/^최근\s*/,'').replace(/\s*이내$/,''));
  if(r<=0)continue;
  // 상태 '전체' 같은 다른 필터의 '전체'를 누르지 않게 기간 문맥 확인
  var ctx=periodCtx(e);if(!ctx)continue;
  if(!/기간|개월|년|조회|최근/.test(ctx))continue;
  if(r>=100&&!/개월|년|기간/.test(ctx))continue;
  var tag=(e.tagName||'').toUpperCase();
  var clk=(tag==='A'||tag==='BUTTON'||tag==='LABEL'||tag==='INPUT'||e.getAttribute('role')==='tab'||e.getAttribute('onclick'))?1:0;
  var kids=e.querySelectorAll?e.querySelectorAll('*').length:0;
  cand.push({e:e,t:t,r:r,clk:clk,kids:kids});
}
cand.sort(function(a,b){if(b.r!==a.r)return b.r-a.r;if(b.clk!==a.clk)return b.clk-a.clk;return a.kids-b.kids;});
if(cand.length){
  var top=cand[0];
  var cls=(top.e.className&&top.e.className.toString())||'';
  var already=/active|on|selected|current/i.test(cls)||
    (top.e.getAttribute&&(top.e.getAttribute('aria-selected')==='true'||top.e.getAttribute('aria-checked')==='true'));
  var inp=top.e.querySelector&&top.e.querySelector('input[type=radio]');
  if(inp&&inp.checked)already=true;
  if(!already){if(safeClick(top.e)){done.push('기간:'+norm(top.t));clickedEl=elemDesc(top.e);}}
}
}
// 4) 조회/검색 버튼: 기간 필터 영역 안의 버튼만, 다른 페이지로 가는 링크는 누르지 않는다
if(done.length&&!termPicked){setTimeout(function(){
  var bs=document.querySelectorAll('button,input[type=button],input[type=submit],a');
  for(var m=0;m<bs.length&&m<250;m++){var b=bs[m];if(!notChrome(b)||!vis(b)||badLink(b))continue;
    if((b.tagName||'').toUpperCase()==='A'){var bh=(b.getAttribute('href')||'').trim().toLowerCase();if(bh&&bh.indexOf('javascript:')!==0&&bh!=='#')continue;}
    if(!filterBox(b))continue;
    var bt=norm(b.innerText||b.value||'');if(bt==='조회'||bt==='검색'||bt==='조회하기'||bt==='검색하기'||bt==='주문조회'){safeClick(b);break;}}
},700);}
return JSON.stringify({clicked:done.join(','),clickedEl:clickedEl});
}catch(e){return JSON.stringify({clicked:'',clickedEl:''});}})()"""

    /**
     * 현재 화면을 카드 단위로 읽는다.
     * 오프라인 패널이 DOM에 숨은 채 들어 있는 화면이 있어 innerText가
     * 비면 textContent로도 읽는다. 진단용 url/cardCount/sample도 돌려준다.
     */
    fun readPageJs(): String = """(function(){try{
// v1.28: 고객센터·인도장 안내 페이지(csContents)는 주문 카드로 읽지 않는다
var href0=(location.href||'');
var head0=(document.body?(document.body.innerText||document.body.textContent||''):'').replace(/\s+/g,' ').trim().slice(0,180);
if(/\/customer\/|csContents|\/wAncm/i.test(href0)||head0.indexOf('인도장/상품수령안내')>=0||head0.indexOf('상품수령안내 이전')>=0){
  return JSON.stringify({url:href0,title:document.title||'',cardCount:0,textLen:0,busy:false,sample:head0.slice(0,80),cards:[],text:'',blocked:true});
}
function cl(t){return (t||'').replace(/[ \t]+/g,' ').trim();}
function etext(e){var t=e.innerText||'';if(cl(t).length<8)t=e.textContent||'';return t;}
function junk(t){
  var prices=t.match(/(?:US\$|USD|\$)\s*([0-9][0-9,.]*)/g)||[];
  var onlyOne=prices.length>0&&prices.every(function(p){return parseFloat(p.replace(/[^0-9.]/g,''))<=1;});
  var hasReal=prices.some(function(p){return parseFloat(p.replace(/[^0-9.]/g,''))>1;});
  if(/SSGDF\s*서비스|마이픽|MYPICK/i.test(t))return onlyOne||(prices.length===0&&t.length<400);
  if(/출석체크|등급\s*혜택|멤버십\s*혜택|쿠폰\s*다운|이벤트\s*안내|이용약관/i.test(t))return t.length<350&&!hasReal;
  return false;
}
function chr(e){return e&&e.closest&&!!e.closest('header,footer,[class*="gnb"],[class*="footer"],[class*="banner"],[class*="quick"]');}
var pr=/(?:US\$|USD|\$)\s*[0-9]|[0-9][0-9,.]*\s*USD|[0-9,]{3,}\s*원/i;
var mr=/주문번호|주문일|출국일|인도장|수령일|수령장소|교환권|항공편|편명|면세품|인도일|출국정보/;
var stRe=/수령\s*완료|인도\s*완료|교환\s*완료|취소\s*완료|주문\s*취소|구매\s*취소|인도\s*준비|교환권|주문\s*완료|결제\s*완료|상품\s*준비|인도장\s*도착|운송\s*중|배송\s*중|수령\s*대기|수령\s*예정|미인도|미수령/;
var allStatusRe=/수령\s*완료|인도\s*완료|교환\s*완료|취소\s*완료|주문\s*취소|주문\s*완료|결제\s*완료|상품\s*준비/g;
// 신세계 오프라인 지점 주문 카드(li.frmSel)는 실제 DOM 구조에서 정확히 필드를 뽑는다.
//   em.date(구매일) / .prodFlag .flag.branch(지점) / strong.name(상품명) /
//   .stateList strong.tit=교환권번호→.dateInfo / b[aria-label=출국일|출국시간|편명] /
//   span.state(주문상태) / em.dollar(달러) / em.won(원화)
function stxt(e){return e?((e.textContent||'')+'').replace(/\s+/g,' ').trim():'';}
var uiTextRe=/전자\s*영수증|교환권\s*보기|출국\s*정보\s*변경|^선택$|상세\s*보기|영수증\s*보기/;
function abs(u){try{if(!u)return '';u=(''+u).trim();if(!u||/^(data|javascript):/i.test(u))return '';return new URL(u,location.href).href;}catch(_){return '';}}
function okImg(src){return !!src&&!/icon|logo|badge|btn|arrow|blank|spacer|sprite/i.test(src);}
function cssUrl(el){try{var s=(el&&el.getAttribute)?(el.getAttribute('style')||''):'';var m=s.match(/url\(\s*['"]?([^'")]+)['"]?\s*\)/i);return m?abs(m[1]):'';}catch(_){return '';}}
function goodSrc(img){if(!img)return '';var raw=img.currentSrc||img.getAttribute('src')||img.getAttribute('data-src')||img.getAttribute('data-original')||img.getAttribute('data-lazy-src')||img.getAttribute('data-lazy')||img.getAttribute('data-img')||img.getAttribute('data-url')||'';var u=abs(raw);if(u&&okImg(u))return u;var bg=cssUrl(img);return (bg&&okImg(bg))?bg:'';}
function prodLink(scope){try{var as=scope.querySelectorAll('a[href]');for(var q=0;q<as.length&&q<40;q++){var h=abs(as[q].getAttribute('href')||'');if(!h||!/^https?:/i.test(h))continue;if(/product|goods|prd|item|detail|search\/p/i.test(h))return h;}}catch(_){}return '';}
// v1.30: 한 래퍼 카드 안에 '주문번호'가 여러 번 있는 화면(롯데 온라인 주문내역 총 4건 등)을
// 주문번호 1개씩인 카드로 쪼개기 위한 도우미들. 진단에는 태그/클래스 이름만 남긴다.
// v1.31: '주문번호' 라벨 뒤에 실제 주문번호(영숫자 6자 이상)가 붙은 것만 주문 시작으로 센다.
//   (안내문 "주문번호 단위로…" 같은 문장을 주문으로 잘못 세지 않게)
function orderNoCntOf(t){return ((t||'').match(/주문\s*번호\s*:?\s*[A-Za-z0-9-]{6,}/g)||[]).length;}
function tagCls(n){if(!n)return '';var c=((n.className&&typeof n.className==='string')?n.className:'').split(/\s+/).filter(Boolean).slice(0,2).join('.');return (n.tagName||'').toLowerCase()+(c?'.'+c:'');}
function chainDesc(n){var p=[],d=0;while(n&&n.nodeType===1&&d<4){p.unshift(tagCls(n));n=n.parentElement;d++;}return p.join('>');}
function kidsPattern(n){if(!n||!n.children)return '';var c={},o=[];for(var i=0;i<n.children.length&&i<14;i++){var s=tagCls(n.children[i]);c[s]=(c[s]||0)+1;}for(var k in c)o.push(k+'×'+c[k]);return o.join(',');}
function oneEachOrderChild(root){
  if(!root||!root.children||!root.children.length)return null;
  var kids=[],i;
  for(i=0;i<root.children.length;i++)kids.push(root.children[i]);
  var ones=kids.filter(function(k){return orderNoCntOf(etext(k))===1;});
  if(ones.length>=2)return ones;
  for(i=0;i<kids.length;i++){
    if(orderNoCntOf(etext(kids[i]))>=2){var r=oneEachOrderChild(kids[i]);if(r&&r.length>=2)return r;}
  }
  return null;
}
function splitOrderText(t){
  var s=(t||''),re=/주문\s*번호\s*:?\s*[A-Za-z0-9-]{6,}/g,m,idx=[];
  while((m=re.exec(s))&&idx.length<60)idx.push(m.index);
  if(idx.length<2)return [];
  var out=[];
  for(var i=0;i<idx.length;i++){
    var end=(i+1<idx.length)?idx[i+1]:s.length;
    var seg=cl(s.slice(idx[i],end));
    if(seg.length>=8)out.push(seg);
  }
  return out.length>=2?out:[];
}
function metaFromText(rt){
  return rt.split('\n').map(cl).filter(function(x){
    var sw=(x.replace(/\s+/g,'').match(allStatusRe)||[]);
    if(sw.length>=2)return false;
    if(uiTextRe.test(x))return false;
    if(/전체|조회|필터|상태별/.test(x)&&sw.length)return false;
    return mr.test(x)||/20\d{2}[-./년]\s*\d{1,2}[-./월]\s*\d{1,2}/.test(x)||stRe.test(x)||/\b[A-Z]{2}\d{3,4}\b/.test(x);
  }).slice(0,10).join(' | ');
}
function pickNameImg(e){
  var img=null,ims=e.querySelectorAll('img');
  for(var k=0;k<ims.length;k++){var sr=goodSrc(ims[k]);
    if(sr&&(ims[k].naturalWidth||2)!==1){img=ims[k];break;}}
  var alt=img?cl(img.alt||img.title||''):'';
  var isrc=img?goodSrc(img):'';
  if(!isrc){var gbs=e.querySelectorAll('[style]');for(var gk=0;gk<gbs.length&&gk<40;gk++){var gu=cssUrl(gbs[gk]);if(okImg(gu)){isrc=gu;break;}}}
  var ne=e.querySelector('[class*="prd_name"],[class*="prdName"],[class*="goods_name"],[class*="goodsName"],[class*="item_name"],[class*="prd_tit"],[class*="prd_nm"],[class*="goods_tit"],[class*="item_tit"],[class*="product_name"],a[title]');
  var nm=(ne?cl(ne.getAttribute('title')||ne.innerText||ne.textContent||''):'')||alt;
  if(nm&&uiTextRe.test(cl(nm)))nm='';
  if(nm===''&&alt&&!uiTextRe.test(cl(alt)))nm=cl(alt);
  return {img:img,isrc:isrc,nm:nm};
}
function cardFromEl(e){
  var rt=etext(e),pn=pickNameImg(e);
  return {name:pn.nm,img:pn.isrc,link:prodLink(e),meta:metaFromText(rt),text:rt.slice(0,2400),hi:!!pn.img,el:e,raw:rt};
}
var docImgs=[];
var dimgs=document.querySelectorAll('img');
for(var di=0;di<dimgs.length&&di<300;di++){var ds=goodSrc(dimgs[di]);if(okImg(ds))docImgs.push({src:ds,alt:cl(dimgs[di].alt||dimgs[di].title||'')});}
function stateVal(card,label){
  var lis=card.querySelectorAll('.stateList li');
  for(var q=0;q<lis.length;q++){
    var tit=stxt(lis[q].querySelector('strong.tit'));
    if(tit&&tit.replace(/\s+/g,'').indexOf(label)>=0){
      var dv=lis[q].querySelector('.dateInfo,.state');
      return stxt(dv);
    }
  }
  return '';
}
function stateLiText(card,label){
  var lis=card.querySelectorAll('.stateList li');
  for(var q=0;q<lis.length;q++){
    var tit=stxt(lis[q].querySelector('strong.tit'));
    if(tit&&tit.replace(/\s+/g,'').indexOf(label)>=0)return stxt(lis[q]);
  }
  return '';
}
var sCards=[],sSeen={};
// v1.30: 팝업/레이어 안의 복제 카드는 주문이 아니고, 주문상태가 주문 상태로 읽히지 않는 li.frmSel도 건너뛴다
var knownStatusRe=/주문\s*완료|결제\s*완료|상품\s*준비|상품\s*이동|인도장\s*도착|인도\s*준비|인도\s*가능|인도\s*대기|인도\s*예정|인도\s*완료|수령\s*완료|교환\s*완료|상품\s*미인도|미인도\s*반입|미인도|미수령|취소\s*접수|취소\s*처리|취소\s*완료|주문\s*취소|구매\s*취소|결제\s*실패|운송\s*중|배송\s*중|출국\s*완료|수령\s*대기|수령\s*예정/;
var slis=document.querySelectorAll('li.frmSel');
for(var s=0;s<slis.length&&sCards.length<120;s++){
  var li=slis[s];
  if(li.querySelector('li.frmSel'))continue;
  if(!li.querySelector('.stateList'))continue;
  if(li.closest&&li.closest('.layerpop,[class*="layerpop"],[role="dialog"]'))continue;
  var nmEl=li.querySelector('strong.name')||li.querySelector('[class*="prod_name"],[class*="prd_name"],[class*="goods_name"]');
  var name=nmEl?stxt(nmEl):'';
  if(!name){var an=li.querySelector('a[title]');name=an?cl(an.getAttribute('title')||''):'';}
  if(!name||uiTextRe.test(name))continue;
  var bill='';
  var cb=li.querySelector('input[name="checkprod"]');
  if(cb)bill=cb.getAttribute('data-bill_no')||'';
  if(!bill){var b0=li.querySelector('[data-off_bill_no]');if(b0)bill=b0.getAttribute('data-off_bill_no')||'';}
  var voucher=stateVal(li,'교환권번호')||bill||'';
  var branch=stxt(li.querySelector('.prodFlag .flag.branch,.prodFlag .branch,.flag.branch'))||stxt(li.querySelector('.prodFlag'));
  var depDate='',depTime='',flight='';
  var bels=li.querySelectorAll('b[aria-label],[aria-label]');
  for(var bi=0;bi<bels.length;bi++){
    var al=bels[bi].getAttribute('aria-label')||'',bv=stxt(bels[bi]);
    if(!bv)continue;
    if(al.indexOf('출국일')>=0){if(/20\d{2}\s*[.\-\/]\s*\d{1,2}\s*[.\-\/]\s*\d{1,2}/.test(bv))depDate=bv;else if(!depDate)depDate=bv;}
    else if(al.indexOf('출국시간')>=0||al.indexOf('시간')>=0){if(/\d{1,2}:\d{2}/.test(bv))depTime=bv;}
    else if(al.indexOf('편명')>=0||al.indexOf('항공편')>=0){if(/^[A-Z]{2}\d{3,4}$/.test(bv.replace(/\s+/g,'')))flight=bv.replace(/\s+/g,'');}
  }
  if(!depDate||!flight||!depTime){
    var dtxt=stateLiText(li,'출국정보');
    if(dtxt){
      if(!depDate){var dm=dtxt.match(/(20\d{2})[.\-\/]\s*(\d{1,2})[.\-\/]\s*(\d{1,2})/);if(dm)depDate=dm[1]+'.'+('0'+dm[2]).slice(-2)+'.'+('0'+dm[3]).slice(-2);}
      if(!depTime){var tm=dtxt.match(/([01]?\d|2[0-3]):([0-5]\d)/);if(tm)depTime=('0'+tm[1]).slice(-2)+':'+tm[2];}
      if(!flight){var fm=dtxt.match(/\b([A-Z]{2}\d{3,4})\b/);if(fm)flight=fm[1];}
    }
  }
  var status=stateVal(li,'주문상태');
  if(!status){var stateEl=li.querySelector('.stateList .state');status=stateEl?stxt(stateEl):'';}
  if(!status||!knownStatusRe.test(status.replace(/\s+/g,'')))continue;
  var usdEl=li.querySelector('.priceArea em.dollar,em.dollar');
  var krwEl=li.querySelector('.priceArea em.won,em.won');
  var usd=usdEl?stxt(usdEl):'';
  var krw=krwEl?stxt(krwEl):'';
  var dateEl=li.querySelector('em.date');
  var pd=dateEl?stxt(dateEl):'';
  var isrc='';
  var ims=li.querySelectorAll('img');
  for(var k=0;k<ims.length;k++){var sr=goodSrc(ims[k]);if(sr){isrc=sr;break;}}
  if(!isrc){
    var nl=name.replace(/\s+/g,'');
    for(var di2=0;di2<docImgs.length;di2++){var al2=docImgs[di2].alt.replace(/\s+/g,'');if(al2&&(al2.indexOf(nl)>=0||nl.indexOf(al2)>=0)){isrc=docImgs[di2].src;break;}}
  }
  if(!isrc){var bgs=li.querySelectorAll('[style]');for(var bk=0;bk<bgs.length&&bk<80;bk++){var bu=cssUrl(bgs[bk]);if(okImg(bu)){isrc=bu;break;}}}
  if(!isrc){var raw=li.outerHTML||'';var um=raw.match(/(?:https?:)?\/\/[^"'\s)\\]+\.(?:jpg|jpeg|png|webp)/i);if(um&&okImg(um[0]))isrc=abs(um[0].split('\\/').join('/'));}
  var nScore=(name&&!uiTextRe.test(name))?1:0;
  var pScore=(/\d/.test(usd)||/\d/.test(krw))?1:0;
  var vScore=voucher?1:0;
  if(nScore+pScore+vScore<2)continue;
  var dedupKey=voucher||(name+'|'+pd+'|'+usd+'|'+krw);
  if(sSeen[dedupKey])continue;sSeen[dedupKey]=1;
  var mp=[];
  if(pd)mp.push('구매일 '+pd);
  if(branch)mp.push('수령장소 '+branch);
  if(voucher)mp.push('교환권번호 '+voucher);
  if(depDate)mp.push('출국일 '+depDate);
  if(depTime)mp.push('출국시간 '+depTime);
  if(flight)mp.push('편명 '+flight);
  if(status)mp.push('주문상태 '+status);
  mp.push('신세계면세점');
  var ptext=[name,pd,branch,voucher,depDate,depTime,flight,status,usd,krw].filter(function(x){return !!x;}).join('\n');
  sCards.push({name:name,img:isrc,link:prodLink(li),meta:mp.join(' | '),text:ptext.slice(0,1200),hi:!!isrc,
    structured:{voucher:voucher,branch:branch,depDate:depDate,depTime:depTime,flight:flight,status:status,usd:usd,krw:krw,date:pd}});
}
// v1.31→v1.32: 롯데 모바일 주문내역(.newOrderStyle.new_order_history)은 접힌 상세(dd[display:none])를 쓴다.
//   v1.31 은 .accordion_list > dl 만 골라 '주문번호/주문상품 셀렉터'가 없으면 조용히 건너뛰어 dl×3[] 로만 남았다
//   (accInfo 를 continue 뒤에만 push 하는 진단 누락 + order.css 실측 구조와 다른 가정).
//   order.css 실측: .accordion_list.acd_wide dd .answer_area(.infoListA/.infoTable) /
//   dl.accordionBox.type03 dd .orderProdInfo / section .orderProdInfo > dl 등 상세 구조가 여러 가지라 모두 읽는다.
//   dt(innerText 요약) + dd(textContent 전체, 숨김 포함)를 한 카드로 합치고, 주문번호가 dl 바깥(섹션 머리 등)에 있으면
//   '주문번호가 1개뿐인 가장 가까운 조상'의 글자도 함께 붙인다.
//   주문 신호가 없는 안내 아코디언은 카드로 만들지 않고 accDiag 에 dt/dd 길이·버튼·이벤트·data 속성만 남긴다(내용 없음).
function flatText(el){
  if(!el)return '';
  var out=[];
  (function walk(n){
    if(!n)return;
    if(n.nodeType===3){var tx=(n.nodeValue||'').replace(/\s+/g,' ').trim();if(tx)out.push(tx);return;}
    if(n.nodeType!==1)return;
    var cs=n.childNodes||n.children||[];
    for(var ci2=0;ci2<cs.length;ci2++)walk(cs[ci2]);
  })(el);
  return out.join('\n');
}
function dataAttrCnt(e){try{if(!e||!e.attributes)return 0;var n=0;for(var i=0;i<e.attributes.length;i++){var nm=(e.attributes[i].name||'').toLowerCase();if(nm.indexOf('data-')===0)n++;}return n;}catch(_){return 0;}}
function onclickOf(e){try{var v='';for(var n=e,k=0;n&&k<3;n=n.parentElement,k++){v+=((n.getAttribute&&n.getAttribute('onclick'))||'');}return v.length?1:0;}catch(_){return 0;}}
function hasProdSel(el){return !!(el&&el.querySelector&&el.querySelector('.orderProdInfo,.orderProductList,.orderProductList .name,.unit_info .name,.unit_info .brand,.exchangeNumber,.orderStatus,.priceArea,.textArea .name'));}
var accPr=/(?:US\$|USD|\$)\s*[0-9]|[0-9][0-9,.]*\s*USD|[0-9,]{3,}\s*원/;
var accWordRe=/교환\s*권\s*번호|주문\s*상태|출국\s*일|인도\s*완료|취소\s*완료|주문\s*완료|결제\s*완료|상품\s*준비|인도\s*장\s*도착/;
var aCards=[],accD=[],aStrong=0;
var accEls=[],accSeen=[];
var accPick=document.querySelectorAll('.new_order_history .accordion_list > dl, .new_order_history .accordionBox, .new_order_history .orderProdInfo > dl');
for(var a0=0;a0<accPick.length&&a0<60;a0++){if(accSeen.indexOf(accPick[a0])<0){accSeen.push(accPick[a0]);accEls.push(accPick[a0]);}}
for(var ai=0;ai<accEls.length&&ai<40&&aCards.length<60;ai++){
  var adl=accEls[ai];
  if(adl.closest&&adl.closest('.layerpop,[class*="layerpop"],[role="dialog"],.lotte_layer'))continue;
  var adt=null,add=null;
  for(var ak=0;ak<adl.children.length;ak++){
    var kc=adl.children[ak];if(kc.nodeType!==1)continue;
    var kn=(kc.tagName||'').toUpperCase();
    if(kn==='DT'&&!adt)adt=kc;else if(kn==='DD'&&!add)add=kc;
  }
  var accBtn=adt?adt.querySelector('button'):null;
  var accLnk=adt?adt.querySelector('a[href]'):null;
  var dtLen=adt?((adt.textContent||'').length):0;
  var ddLen=add?((add.textContent||'').length):0;
  var dtT=adt?cl(adt.innerText||adt.textContent||''):'';
  var ddT=add?flatText(add):'';
  var adT=cl((dtT?dtT+'\n':'')+ddT);
  var ctxS='',ctxNo=0;
  var cp=adl.parentElement,cd=0;
  while(cp&&cp!==document.body&&cd<6){
    var ctc=(cp.textContent||'');
    if(ctc.length>50000)break;
    var cft=flatText(cp);
    var cno=orderNoCntOf(cft);
    if(cno===1){ctxS=cft.slice(0,1200);ctxNo=1;break;}
    if(cno>1)break;
    cp=cp.parentElement;cd++;
  }
  var sigT=cl((ctxS?ctxS+'\n':'')+adT);
  var adNo=orderNoCntOf(sigT);
  var adHasProd=hasProdSel(add||adl);
  var adSig=adNo>0||adHasProd||(accPr.test(sigT)&&accWordRe.test(sigT));
  var dtDiag='#'+(ai+1)+'{dt:'+dtLen+',dd:'+ddLen+',no:'+adNo+',btn:'+(accBtn?'button':(accLnk?'a':'0'))+
    ',oc:'+onclickOf(accBtn||adt)+',data:'+dataAttrCnt(accBtn||adt)+',ctx:'+ctxNo+(adSig?'':',skip')+'}';
  if(accD.length<8)accD.push(dtDiag);
  if(!adSig||(!adT&&!ctxS))continue;
  var adNm='';
  var adNmEl=(add||adl).querySelector('.orderProductList .name,.unit_info .name,.textArea .name,.orderProductList strong.name,strong.name');
  if(adNmEl)adNm=cl(adNmEl.textContent||adNmEl.innerText||'');
  if(adNm&&uiTextRe.test(cl(adNm)))adNm='';
  var adBr='';
  var adBrEl=(add||adl).querySelector('.orderProductList .brand,.unit_info .brand,.textArea .brand');
  var adBrT=adBrEl?cl(adBrEl.textContent||''):'';
  if(adBrT&&adBrT.length<=30&&!/\d{4,}/.test(adBrT)&&!uiTextRe.test(adBrT))adBr=adBrT;
  if(adNm&&adBr)adNm='['+adBr+'] '+adNm;
  var adImg='';
  var adIms=(add||adl).querySelectorAll('img');
  for(var ii=0;ii<adIms.length;ii++){var adS=goodSrc(adIms[ii]);if(adS){adImg=adS;break;}}
  var cardT=cl((ctxS?ctxS.slice(0,800)+'\n':'')+adT).slice(0,2800);
  aCards.push({name:adNm,img:adImg,link:prodLink(adl),meta:metaFromText(cardT),text:cardT,hi:!!adImg});
  if(adNo>0||adHasProd)aStrong++;
}
// v1.32: 아코디언 후보가 없거나 모두 안내글이면(주문 상세가 숨은 dd 안에만 있는 경우) 섹션 단위(textContent 전체)로 한 번 더 읽는다.
var lcCards=[],lcDiag='';
if(aCards.length===0){
  var lroots=[],lseen=[];
  function lAdd(el){if(el&&lseen.indexOf(el)<0){lseen.push(el);lroots.push(el);}}
  var lsecs=document.querySelectorAll('.new_order_history section');
  for(var s0=0;s0<lsecs.length;s0++){
    var sec=lsecs[s0];
    if(sec.closest&&sec.closest('.layerpop,[class*="layerpop"],[role="dialog"],.lotte_layer'))continue;
    var sft=flatText(sec);
    if(orderNoCntOf(sft)===1&&(hasProdSel(sec)||accPr.test(sft)||accWordRe.test(sft)))lAdd(sec);
  }
  if(!lroots.length){
    var lops=document.querySelectorAll('.new_order_history .orderProdInfo');
    for(var o0=0;o0<lops.length;o0++){if(lops[o0].closest&&lops[o0].closest('.new_order_history section'))continue;lAdd(lops[o0]);}
  }
  for(var li0=0;li0<lroots.length&&lcCards.length<60;li0++){
    var lr=lroots[li0];
    var lft=flatText(lr);
    if(!lft||lft.length<12||junk(lft))continue;
    if(orderNoCntOf(lft)<1)continue;
    var lnm='';
    var lnmEl=lr.querySelector('.orderProductList .name,.unit_info .name,.textArea .name,strong.name');
    if(lnmEl)lnm=cl(lnmEl.textContent||lnmEl.innerText||'');
    if(lnm&&uiTextRe.test(cl(lnm)))lnm='';
    var lbr='';
    var lbrEl=lr.querySelector('.orderProductList .brand,.unit_info .brand,.textArea .brand');
    var lbrT=lbrEl?cl(lbrEl.textContent||''):'';
    if(lbrT&&lbrT.length<=30&&!/\d{4,}/.test(lbrT)&&!uiTextRe.test(lbrT))lbr=lbrT;
    if(lnm&&lbr)lnm='['+lbr+'] '+lnm;
    var limg='';
    var lims=lr.querySelectorAll('img');
    for(var li2=0;li2<lims.length;li2++){var lsrc=goodSrc(lims[li2]);if(lsrc){limg=lsrc;break;}}
    lcCards.push({name:lnm,img:limg,link:prodLink(lr),meta:metaFromText(lft),text:lft.slice(0,2800),hi:!!limg});
  }
  if(lroots.length)lcDiag='sec'+lroots.length+'→'+lcCards.length;
}
// v1.33: 신라면세점 모바일 주문내역(.order_history_wrap) — m.shilladfs.com content.css 실측 구조
//   .order_item > .item_wrap
//     .item_number(.title/.number 주문번호, .order_mem, .prd_label_branch)
//     .item_box(.item_img img, .item_info .item_title(.set/.title/.text) / .item_price(.dollar,.won) /
//                .item_date(.date) / .item_event)
//   .order_history_wrap .online_content / .offline_content 안에 각각 렌더된다.
//   일반 카드 스캔은 가장 안쪽 조각(.item_info)만 남겨 주문번호·이미지를 놓치므로 전용 수집을 먼저 쓴다.
var shCards=[],shSeen={},shDiag='';
var shItems=document.querySelectorAll('.order_history_wrap .order_item');
for(var si0=0;si0<shItems.length&&shCards.length<120;si0++){
  var shEl=shItems[si0];
  if(shEl.closest&&shEl.closest('.layerpop,[class*="layerpop"],[role="dialog"]'))continue;
  var shWrap=shEl.querySelector('.item_wrap')||shEl;
  var shFlat=flatText(shWrap);
  if(shFlat.length<10)continue;
  var shNoEl=shWrap.querySelector('.item_number .number');
  var shNo=shNoEl?cl(shNoEl.textContent||''):'';
  if(!shNo){var shNoM=shFlat.match(/주문\s*번호\s*:?\s*([A-Za-z0-9-]{6,})/);if(shNoM)shNo=shNoM[1];}
  var shNameEl=shWrap.querySelector('.item_info .item_title .title')||shWrap.querySelector('.item_title .title')||shWrap.querySelector('[class*="prd_name"],[class*="goods_name"]');
  var shSetEl=shWrap.querySelector('.item_info .item_title .set');
  var shName=shNameEl?cl(((shSetEl?shSetEl.textContent:'')+' '+(shNameEl.textContent||'')).replace(/\s+/g,' ')):'';
  if(!shName){var shTitleBox=shWrap.querySelector('.item_title');if(shTitleBox)shName=cl(shTitleBox.textContent||'');}
  if(!shName){var shAltImg=shWrap.querySelector('.item_img img[alt],img[alt]');if(shAltImg)shName=cl(shAltImg.alt||'');}
  if(shName&&uiTextRe.test(cl(shName)))shName='';
  var shImg='';
  var shIms=shWrap.querySelectorAll('.item_img img,img');
  for(var si1=0;si1<shIms.length;si1++){var shSrc=goodSrc(shIms[si1]);if(shSrc){shImg=shSrc;break;}}
  var shDollarEl=shWrap.querySelector('.item_price .dollar');
  var shWonEl=shWrap.querySelector('.item_price .won');
  var shUsd=shDollarEl?cl(shDollarEl.textContent||''):'';
  var shWon=shWonEl?cl(shWonEl.textContent||''):'';
  if(!shUsd&&!shWon){var shPm=shFlat.match(/(?:US\$|USD|\$)\s*[0-9][0-9,.]*|[0-9,]{3,}\s*원/);if(shPm){shUsd=shPm[0];}}
  var shDateEl=shWrap.querySelector('.item_date');
  var shDate=shDateEl?cl(flatText(shDateEl).replace(/\s+/g,' ')):'';
  var shBranchEl=shWrap.querySelector('.prd_label_branch');
  var shBranch=shBranchEl?cl(shBranchEl.textContent||''):'';
  var shEventEl=shWrap.querySelector('.item_event');
  var shEvent=shEventEl?cl(shEventEl.textContent||''):'';
  if(shEvent.length>30||!knownStatusRe.test(shEvent.replace(/\s+/g,'')))shEvent='';
  if(!shName&&!shUsd&&!shWon)continue;
  var shOff=!!(shEl.closest&&shEl.closest('.offline_content'));
  var shOn=!!(shEl.closest&&shEl.closest('.online_content'));
  var shCh=shOff?'오프라인':(shOn?'온라인':'');
  var shKey=shNo||(shName+'|'+shUsd+'|'+shWon+'|'+shDate);
  if(shSeen[shKey])continue;shSeen[shKey]=1;
  var shLines=[];
  if(shNo)shLines.push('주문번호 '+shNo);
  var shNumBox=shWrap.querySelector('.item_number');
  if(shNumBox){
    var shNL=flatText(shNumBox).split('\n');
    for(var si2=0;si2<shNL.length&&si2<6;si2++){var shL=cl(shNL[si2]);if(shL&&shL!==shNo&&shL.indexOf(shNo)<0&&shLines.indexOf(shL)<0)shLines.push(shL);}
  }
  if(shName)shLines.push(shName);
  if(shUsd)shLines.push(shUsd);
  if(shWon)shLines.push(shWon);
  if(shDate)shLines.push(shDate);
  if(shBranch)shLines.push(shBranch);
  if(shEvent)shLines.push(shEvent);
  if(shCh)shLines.push(shCh);
  var shMeta=[];
  if(shNo)shMeta.push('주문번호 '+shNo);
  if(shDate)shMeta.push(shDate);
  if(shBranch)shMeta.push('수령장소 '+shBranch);
  if(shCh)shMeta.push(shCh);
  shCards.push({name:shName,img:shImg,link:prodLink(shEl),meta:shMeta.join(' | '),text:shLines.join('\n'),hi:!!shImg});
}
if(shItems.length)shDiag='신라 order_item×'+shItems.length+'→'+shCards.length;
// v1.34: 현대면세점 마이현대 주문현황/주문내역 — m.hddfs.com M_KO common.css 실측 구조
//   주문현황(.my-situation-swiper .my-panel):
//     .my-od-date-info(.my-od-badge, .order_num) / .my-od-flex .my-od-product-info-wrap
//       (.my-od-product img, .my-od-product-info .my-od-product-name, .my-hd-addition-txt)
//       .my-od-total-price(.krw) / .my-od-code-view(.my-od-pickup/.my-od-barcode/.my-od-cancle)
//       .airport-info(.order-product__route, .order-product__schedule)
//   주문내역 목록(.order_list > li .order_goods_info):
//     .order_goods_tit(.order_num) / .order_goods_img img / .order_prodname / .order_tit / .order_detail
//     / .order_goods_result .price / .order_schedule / .order-product__status
//   카드 본문은 flatText(숨김 포함) 전체를 넘겨 ImportParser 가 주문번호·금액·상태·출국일을 뽑게 한다.
var hdCards=[],hdSeen={},hdDiag='';
var hdEls=document.querySelectorAll('.my-situation-swiper .my-panel, .order_list > li');
for(var h0=0;h0<hdEls.length&&hdCards.length<60;h0++){
  var hdEl=hdEls[h0];
  if(hdEl.closest&&hdEl.closest('.layerpop,[class*="layerpop"],[role="dialog"]'))continue;
  if((hdEl.tagName||'').toUpperCase()==='LI'&&!hdEl.querySelector('.order_goods_info'))continue;
  var hdTxt=flatText(hdEl);
  if(hdTxt.length<12)continue;
  var hdNoEl=hdEl.querySelector('.order_num');
  var hdNo=hdNoEl?cl(hdNoEl.textContent||hdNoEl.innerText||''):'';
  hdNo=hdNo.replace(/주문\s*번호\s*:?\s*/,'').replace(/\s+/g,'');
  if(!/^[A-Za-z0-9-]{6,}$/.test(hdNo)){var hnM=hdTxt.match(/주문\s*번호\s*:?\s*([A-Za-z0-9-]{6,})/);hdNo=hnM?hnM[1]:'';}
  if(!hdNo){var hnM2=hdTxt.match(/\b([A-Z]{1,3}\d{8,})\b/);if(hnM2)hdNo=hnM2[1];}
  var hdNameEl=hdEl.querySelector('.my-od-product-name, .order_prodname, .order_tit');
  var hdName=hdNameEl?cl(hdNameEl.getAttribute('title')||hdNameEl.textContent||hdNameEl.innerText||''):'';
  if(!hdName){var hdAltImg=hdEl.querySelector('.my-od-product img[alt], .order_goods_img img[alt], img[alt]');if(hdAltImg)hdName=cl(hdAltImg.alt||'');}
  if(hdName&&uiTextRe.test(cl(hdName)))hdName='';
  var hdBadgeEl=hdEl.querySelector('.my-od-badge, .order-product__status');
  var hdBadge=hdBadgeEl?cl(hdBadgeEl.textContent||hdBadgeEl.innerText||''):'';
  var hdImg='';
  var hdIms=hdEl.querySelectorAll('.my-od-product img, .order_goods_img img, img');
  for(var h1=0;h1<hdIms.length;h1++){var hdSrc=goodSrc(hdIms[h1]);if(hdSrc){hdImg=hdSrc;break;}}
  var hdUsd='';var hdUm=hdTxt.match(/(?:US\$|USD|\$)\s*[0-9][0-9,.]*/);if(hdUm)hdUsd=hdUm[0];
  var hdWon='';var hdWm=hdTxt.match(/[0-9][0-9,]{2,}\s*원/);if(hdWm)hdWon=hdWm[0];
  if(!hdName&&!hdUsd&&!hdWon)continue;
  var hdKey=hdNo||(hdName+'|'+hdUsd+'|'+hdWon);
  if(hdSeen[hdKey])continue;hdSeen[hdKey]=1;
  var hdDate='';var hdDm=hdTxt.match(/20\d{2}[-./]\s*\d{1,2}[-./]\s*\d{1,2}/);if(hdDm)hdDate=hdDm[0].replace(/\s+/g,'');
  var hdBody=hdTxt;
  if(hdNo&&hdBody.indexOf(hdNo)<0)hdBody='주문번호 '+hdNo+'\n'+hdBody;
  var hdMeta=[];
  if(hdNo)hdMeta.push('주문번호 '+hdNo);
  if(hdDate)hdMeta.push(hdDate);
  if(hdBadge)hdMeta.push('주문상태 '+hdBadge);
  hdCards.push({name:hdName,img:hdImg,link:prodLink(hdEl),meta:hdMeta.join(' | '),text:hdBody.slice(0,1800),hi:!!hdImg});
}
if(hdEls.length)hdDiag='현대 my-od×'+hdEls.length+'→'+hdCards.length;
var accDiag=(accEls.length?('dl×'+accEls.length+'['+accD.join(', ')+']'):'')+(lcDiag?(accEls.length?' | ':'')+lcDiag:'')+(shDiag?(accEls.length||lcDiag?' | ':'')+shDiag:'')+(hdDiag?(accEls.length||lcDiag||shDiag?' | ':'')+hdDiag:'');
var cards=[],seen={},domHint='',kidsDiag='';
if(sCards.length>0){cards=sCards;domHint='li.frmSel×'+sCards.length;}
else if(aCards.length>0){cards=aCards;domHint='dl.accordion×'+aCards.length;}
else if(lcCards.length>0){cards=lcCards;domHint='section×'+lcCards.length;}
else if(shCards.length>0){cards=shCards;domHint='신라 order_item×'+shCards.length;}
else if(hdCards.length>0){cards=hdCards;domHint='현대 my-od×'+hdCards.length;}
else{
var all=document.querySelectorAll('li,article,tr,div,section');
for(var i=0;i<all.length&&cards.length<300;i++){
  var e=all[i];if(chr(e))continue;var t=cl(etext(e));
  if(t.length<12||t.length>8000||junk(t))continue;
  var hasPrice=pr.test(t),hasMeta=mr.test(t);
  if(!hasPrice&&!hasMeta)continue;
  var img=null,ims=e.querySelectorAll('img');
  for(var k=0;k<ims.length;k++){var sr=goodSrc(ims[k]);
    if(sr&&(ims[k].naturalWidth||2)!==1){img=ims[k];break;}}
  var alt=img?cl(img.alt||img.title||''):'';
  var isrc=img?goodSrc(img):'';
  if(!isrc){var gbs=e.querySelectorAll('[style]');for(var gk=0;gk<gbs.length&&gk<40;gk++){var gu=cssUrl(gbs[gk]);if(okImg(gu)){isrc=gu;break;}}}
  var ne=e.querySelector('[class*="prd_name"],[class*="prdName"],[class*="goods_name"],[class*="goodsName"],[class*="item_name"],[class*="prd_tit"],[class*="prd_nm"],[class*="goods_tit"],[class*="item_tit"],[class*="product_name"],[class*="my-od-product-name"],[class*="order_prodname"],a[title]');
  var nm=(ne?cl(ne.getAttribute('title')||ne.innerText||ne.textContent||''):'')||alt;
  if(nm&&uiTextRe.test(cl(nm)))nm='';
  if(nm===''&&alt&&!uiTextRe.test(cl(alt)))nm=cl(alt);
  var rt=etext(e),ls=rt.split('\n').map(cl).filter(Boolean);
  if(ls.length<2)ls=t.split(/\s{2,}|(?=주문번호)|(?=출국일)|(?=\$)/).map(cl).filter(Boolean);
  if(!img&&!nm&&ls.length<3)continue;
  if(!hasPrice&&!img&&!nm)continue;
  if(!hasPrice&&ls.length<3&&!hasMeta)continue;
  if((rt.replace(pr,'').match(/[가-힣a-zA-Z]/g)||[]).length<5)continue;
  var key=t.length+'|'+t.slice(0,140)+'|'+t.slice(-60);if(seen[key])continue;seen[key]=1;
  var meta='',p=e.parentElement;
  for(var d=0;d<4&&p;d++){var pt=etext(p);if(pt.length>3200)break;
    if(mr.test(pt)){var ml=pt.split('\n').map(cl).filter(function(x){
      // 상태 필터 줄(전체·주문완료·수령완료…)은 이 주문의 상태가 아니다
      var sw=(x.replace(/\s+/g,'').match(allStatusRe)||[]);
      if(sw.length>=2)return false;
      if(uiTextRe.test(x))return false;
      if(/전체|조회|필터|상태별/.test(x)&&sw.length)return false;
      return mr.test(x)||/20\d{2}[-./년]\s*\d{1,2}[-./월]\s*\d{1,2}/.test(x)||stRe.test(x)||/\b[A-Z]{2}\d{3,4}\b/.test(x);
    }).slice(0,10);if(ml.length){meta=ml.join(' | ');break;}}p=p.parentElement;}
  cards.push({name:nm,img:isrc,link:prodLink(e),meta:meta,text:rt.slice(0,2400),hi:!!img,el:e,raw:rt});
}
cards=cards.filter(function(c,i){for(var j=0;j<cards.length;j++){var o=cards[j];
  if(i!==j&&o.text.length<c.text.length&&c.text.indexOf(o.text.slice(0,100))>=0&&(o.hi||(o.name&&o.name.length>=4)))return false;}return true;});
// v1.30: 카드 1개(래퍼) 안에 주문번호가 2개 이상이면 주문번호 1개씩인 요소로 내려가 쪼개고,
// 요소로 안 되면 주문번호 경계로 텍스트를 나눈다. (롯데 onlineOrder 총 4건 → 카드 4장)
var expanded=[],splitRoot=null;
for(var ci=0;ci<cards.length;ci++){
  var cc=cards[ci],fullTxt=cc.raw||cc.text||'';
  if(cc.el&&orderNoCntOf(fullTxt)>=2){
    var parts=oneEachOrderChild(cc.el);
    if(parts&&parts.length>=2){
      if(!splitRoot)splitRoot=cc.el;
      for(var pi=0;pi<parts.length&&expanded.length<60;pi++)expanded.push(cardFromEl(parts[pi]));
      continue;
    }
    var segs=splitOrderText(fullTxt);
    if(segs.length>=2){
      if(!splitRoot)splitRoot=cc.el;
      for(var si=0;si<segs.length&&expanded.length<60;si++){
        var sg=segs[si];
        expanded.push({name:'',img:'',link:'',meta:metaFromText(sg),text:sg.slice(0,2400),hi:false});
      }
      continue;
    }
  }
  expanded.push(cc);
}
// 쪼갠 카드와 원래 안쪽 카드가 같은 주문이면 한 번만 남긴다 (래퍼를 먼저 쪼갠 카드의 자체 메타를 살림)
var uniq=[],uSeen={};
for(var ei=0;ei<expanded.length;ei++){
  var ek=(expanded[ei].text||'').replace(/\s+/g,' ').trim();
  if(uSeen[ek])continue;uSeen[ek]=1;uniq.push(expanded[ei]);
}
cards=uniq.slice(0,60);
if(splitRoot){
  domHint=chainDesc(splitRoot)+' children['+kidsPattern(splitRoot)+']';
  // v1.31: 화면의 총 N건과 주문번호 개수가 다를 때 자식별 글자수·주문번호 개수·footerHide 여부를 남긴다(내용 없음)
  var kd=[];
  for(var ki=0;ki<splitRoot.children.length&&ki<14;ki++){
    var kk=splitRoot.children[ki];if(kk.nodeType!==1)continue;
    var ktg=(kk.tagName||'').toUpperCase();if(ktg==='SCRIPT'||ktg==='STYLE')continue;
    var kt=cl(etext(kk));
    kd.push(tagCls(kk)+'(len'+kt.length+'/no'+orderNoCntOf(kt)+')');
  }
  kidsDiag=kd.join(',');
}
else if(cards.length>0){
  var multi=null;
  for(var mi=0;mi<cards.length;mi++){if(orderNoCntOf(cards[mi].raw||cards[mi].text||'')>=2){multi=cards[mi];break;}}
  var hintEl=multi?multi.el:(cards[0].el||null);
  if(hintEl)domHint=chainDesc(hintEl)+(multi?(' children['+kidsPattern(hintEl)+']'):'');
}
for(var zi=0;zi<cards.length;zi++){delete cards[zi].el;delete cards[zi].raw;}
}
var me=document.querySelector('main,#container,#content,.container,.content')||document.body;
var full=me?(me.innerText||''):'';
var hidden=document.body?(document.body.textContent||''):'';
var combined=full;
if(hidden.length>full.length+200)combined=full+'\n'+hidden.slice(0,60000);
// v1.30: 화면이 말하는 총 N건(totalCount)과 주문번호 개수(orderNoCnt), 쪼갠 컨테이너의 태그/클래스(domHint)
var rawBody=(document.body?(document.body.innerText||document.body.textContent||''):'');
var bodyOne=rawBody.replace(/\s+/g,' ');
var tm=bodyOne.match(/총\s*(\d+)\s*건/);
if(!tm)tm=bodyOne.match(/(\d+)\s*건\s*(?:주문일순|주문내역|주문보기|주문)/);
var totalCount=tm?parseInt(tm[1],10):-1;
var orderNoCnt=orderNoCntOf(rawBody);
return JSON.stringify({url:location.href,title:document.title||'',cardCount:cards.length,
  textLen:combined.length,totalCount:totalCount,orderNoCnt:orderNoCnt,domHint:domHint,
  kidsDiag:kidsDiag,accDiag:accDiag,
  busy:!!document.querySelector('[aria-busy="true"],[class*="loading"]:not([style*="display: none"]),[class*="spinner"]'),
  sample:combined.replace(/\s+/g,' ').slice(0,220),cards:cards,text:combined.slice(0,60000)});
}catch(e){return JSON.stringify({url:location.href,title:'',cardCount:0,textLen:0,busy:false,sample:'',cards:[],text:''});}})()"""

    /**
     * AJAX/지연 렌더링이 끝났는지 판단용. 본문 글자 수와 앞·뒤 표본으로 서명을 만들고
     * 로딩 표시가 보이는지 알려준다. 반환 JSON: {sig, len, busy, url}
     */
    fun pageStateJs(): String = """(function(){try{
var b=document.body;
var t=b?(b.innerText||b.textContent||''):'';
var busy=!!document.querySelector('[aria-busy="true"],.loading:not([style*="display: none"]),[class*="load_more"]:not([style*="display: none"])');
if(/불러오는\s*중|로딩\s*중/.test(t.slice(0,3000)))busy=true;
return JSON.stringify({sig:t.length+'|'+t.slice(0,80)+'|'+t.slice(-80),len:t.length,busy:busy,url:location.href});
}catch(e){return JSON.stringify({sig:'',len:0,busy:false,url:location.href});}})()"""

    /**
     * 카드 텍스트 하나에 '주문번호'가 2번 이상 들어 있으면 주문번호 경계마다 잘라 주문별 텍스트로 나눈다.
     * (v1.30: 롯데 onlineOrder 처럼 4건이 한 래퍼 카드로 들어와도 주문별로 파싱되게 한다)
     * 주문번호가 1개 이하면 원문 그대로 1개를 돌려준다.
     */
    private val ORDER_NO_START = Regex("주문\\s*번호\\s*:?\\s*[A-Za-z0-9-]{6,}")

    fun splitMultiOrderText(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        // v1.31: '주문번호' 뒤에 실제 주문번호(영숫자 6자 이상)가 오는 것만 주문 경계로 본다
        //   (안내문 "주문번호 단위로…" 에서 잘못 쪼개지지 않게)
        val starts = ORDER_NO_START.findAll(text).map { it.range.first }.toList()
        if (starts.size < 2) return listOf(text)
        val out = mutableListOf<String>()
        for (i in starts.indices) {
            val end = if (i + 1 < starts.size) starts[i + 1] else text.length
            val seg = text.substring(starts[i], end).trim()
            if (seg.length >= 8) out.add(seg)
        }
        return if (out.size >= 2) out else listOf(text)
    }

    /** mergeCollected 와 같은 기준(쓰레기·유효 주문)을 통과해 실제로 담기는 건수. */
    fun validCount(items: List<Purchase>): Int =
        items.count { !ImportParser.isJunkItem(it) && ImportParser.isValidOrder(it) }

    /**
     * 파싱은 됐는데 유효 주문 필터에서 떨어진 항목의 사유 요약 (v1.31).
     * 상품명·금액 같은 내용은 남기지 않고 구조(글자수·유무·상태어·걸린 규칙 이름)만 남긴다.
     * 예: 탈락3건 #1[noName/noPrice/noVoucher nameLen=0 price=없음 voucher=없음 orderNo=있음 status="주문완료"]
     */
    fun dropDiag(items: List<Purchase>): String {
        val dropped = items.filter { ImportParser.isJunkItem(it) || !ImportParser.isValidOrder(it) }
        if (dropped.isEmpty()) return ""
        val parts = dropped.take(8).mapIndexed { idx, p ->
            val why = mutableListOf<String>()
            val junk = ImportParser.junkRule(p)
            if (junk.isNotBlank()) why.add("junk=" + junk)
            if (!ImportParser.isValidOrder(p)) {
                val okName = p.name.isNotBlank() && !ImportParser.isUiTextName(p.name)
                val okPrice = p.priceUsd > 0.0 || p.priceKrw > 0.0
                val okVoucher = p.voucherNo.isNotBlank()
                if (!okName) why.add("noName")
                if (!okPrice) why.add("noPrice")
                if (!okVoucher) why.add("noVoucher")
            }
            val ui = if (ImportParser.isUiTextName(p.name)) "(ui)" else ""
            "#" + (idx + 1) + "[" + why.joinToString("/") +
                " nameLen=" + p.name.length + ui +
                " price=" + (if (p.priceUsd > 0.0 || p.priceKrw > 0.0) "있음" else "없음") +
                " voucher=" + (if (p.voucherNo.isNotBlank()) "있음" else "없음") +
                " orderNo=" + (if (p.orderNo.isNotBlank()) "있음" else "없음") +
                " status=\"" + p.status.take(12).ifBlank { "-" } + "\"]"
        }
        val more = if (dropped.size > parts.size) " 외 " + (dropped.size - parts.size) + "건" else ""
        return "탈락" + dropped.size + "건 " + parts.joinToString(" ") + more
    }

    /**
     * 페이지 진단 꼬리말 (v1.31): 화면 통계와 드롭 사유를 한 줄로 만든다. 내용(상품명)은 넣지 않는다.
     *  - 화면의 총 N건보다 적게 파싱되면 주문번호 개수·DOM 힌트·자식별 (len/no)·아코디언 힌트
     *  - 파싱된 항목이 유효 주문 기준에서 탈락하면 dropDiag
     */
    fun pageDiagTail(
        totalCount: Int, orderNoCnt: Int, domHint: String, kidsDiag: String, accDiag: String,
        items: List<Purchase>
    ): String {
        val parts = mutableListOf<String>()
        val validN = validCount(items)
        val short = totalCount > 0 && items.size < totalCount
        val over = totalCount > 0 && items.size > totalCount
        if (short) {
            parts.add("총" + totalCount + "건중" + items.size + "건·주문번호" + orderNoCnt + "개")
            if (domHint.isNotBlank()) parts.add("DOM " + domHint.take(140))
        } else if (over) {
            // v1.32: 화면 총건수보다 많이 파싱된 경우를 진단에 남긴다 (예: 신세계 오프라인 지점 출국장 화면 12건·파싱13건)
            parts.add("총" + totalCount + "건보다" + (items.size - totalCount) + "건많음(파싱" + items.size + "건·주문번호" + orderNoCnt + "개)")
            if (domHint.isNotBlank()) parts.add("DOM " + domHint.take(140))
        } else if (totalCount > 0 && orderNoCnt > 0 && orderNoCnt != totalCount) {
            parts.add("총" + totalCount + "건·주문번호" + orderNoCnt + "개")
        }
        if (short && kidsDiag.isNotBlank()) parts.add("자식 " + kidsDiag.take(180))
        if (accDiag.isNotBlank() && (short || over || (totalCount > 0 && orderNoCnt != totalCount)))
            parts.add("아코디언 " + accDiag.take(320))
        if (items.isNotEmpty() && validN < items.size) parts.add(dropDiag(items))
        return if (parts.isEmpty()) "" else "·" + parts.joinToString("·")
    }

    /**
     * 수집 결과 분류: 하나라도 담겼으면 ok, 방문한 모든 주문내역이 '총 0건' 명시면 zero, 아니면 empty.
     * (v1.30: 탭/URL별 건수는 유효 건수로 세므로 '1건'이라 적힌 화면이 empty 로 떨어지는 모순을 막는다)
     */
    fun finalResult(collectedCount: Int, pagesVisited: Int, pagesZero: Int): String = when {
        collectedCount > 0 -> "ok"
        pagesVisited > 0 && pagesZero == pagesVisited -> "zero"
        else -> "empty"
    }

    fun resultLabel(result: String, added: Int, updated: Int): String = when (result) {
        "ok" -> "성공 (새 $added · 갱신 $updated)"
        "empty" -> "주문 0건 또는 인식 실패"
        "zero" -> "주문 0건 (실제 0건·정상)"
        "expired" -> "로그인 만료 (재로그인 필요)"
        "timeout" -> "시간초과"
        else -> result
    }

    fun mergeCollected(collected: MutableList<Purchase>, items: List<Purchase>) {
        for (it in items) {
            if (ImportParser.isJunkItem(it)) continue
            if (!ImportParser.isValidOrder(it)) continue
            val idx = collected.indexOfFirst { e ->
                val sameName = e.name.equals(it.name, ignoreCase = true) &&
                    e.priceUsd == it.priceUsd && e.priceKrw == it.priceKrw
                if (!sameName) return@indexOfFirst false
                val eHasOrder = e.orderNo.isNotBlank()
                val itHasOrder = it.orderNo.isNotBlank()
                val eHasVoucher = e.voucherNo.isNotBlank()
                val itHasVoucher = it.voucherNo.isNotBlank()
                // 교환권·주문번호 식별자로만 같은 주문인지 판단한다.
                // 한쪽에만 식별자가 있을 때 이름·금액만으로 합치면, 교환권번호가 없는 인도완료/취소 카드가
                // 같은 상품명·가격의 대기 주문을 덮어써 '미수령'에서 사라지게 된다.
                if (eHasVoucher && itHasVoucher) return@indexOfFirst e.voucherNo == it.voucherNo
                if (eHasOrder && itHasOrder) return@indexOfFirst e.orderNo == it.orderNo
                if (eHasVoucher || itHasVoucher || eHasOrder || itHasOrder) return@indexOfFirst false
                // 양쪽 다 식별자가 없는 옛 기록만 이름+금액(+구매일)이 같으면 같은 건으로 본다
                e.purchaseDate.isBlank() || it.purchaseDate.isBlank() || e.purchaseDate == it.purchaseDate
            }
            // v1.32: 같은 주문번호의 '주문 #번호' 요약 항목과 상세 항목은 같은 주문으로 묶는다
            //   (요약 항목은 상세가 읽히면 상세 항목으로 바뀌고, 상세가 있으면 뒤늦은 요약 항목이 덮지 않는다)
            val phIdx = if (idx < 0 && it.orderNo.isNotBlank()) collected.indexOfFirst { e ->
                e.orderNo == it.orderNo &&
                    (ImportParser.isPlaceholderName(e.name) != ImportParser.isPlaceholderName(it.name))
            } else -1
            val hit = if (idx >= 0) idx else phIdx
            if (hit < 0) collected.add(it)
            else {
                val matchedIdx = hit
                // 같은 주문이 여러 탭/숨은 패널에 나오면 더 구체적인 구분을 대표로 삼고,
                // 비어 있던 정보(주문번호·교환권·출국일·인도장·썸네일)는 서로 채운다
                fun rank(c: String) = when (c) {
                    "오프라인 입국장" -> 5
                    "오프라인" -> 4
                    "출국장", "입국장" -> 3
                    "온라인" -> 2
                    else -> 1
                }
                val old = collected[matchedIdx]
                val base = if (rank(it.channel) > rank(old.channel)) it else old
                val other = if (base === old) it else old
                fun fill(a: String, b: String) = a.ifBlank { b }
                // 버튼 문구로 잘못 읽힌 제목은 진짜 상품명으로 교체한다
                if ((base.name.isBlank() || ImportParser.isUiTextName(base.name)) &&
                    other.name.isNotBlank() && !ImportParser.isUiTextName(other.name)) base.name = other.name
                // v1.32: '주문 #번호' 요약 이름은 진짜 상세 이름이 있으면 교체한다
                if (ImportParser.isPlaceholderName(base.name) && other.name.isNotBlank() &&
                    !ImportParser.isUiTextName(other.name) && !ImportParser.isPlaceholderName(other.name)) base.name = other.name
                base.orderNo = fill(base.orderNo, other.orderNo)
                base.voucherNo = fill(base.voucherNo, other.voucherNo)
                // 구매일과 같게 잘못 들어간 출국일은, 다른 쪽이 구매일과 다른 진짜 출국일이면 그 값으로 바꿔요
                if (base.pickupDate.isBlank()) base.pickupDate = other.pickupDate
                else if (PurchaseStats.isValidDate(other.pickupDate) && other.pickupDate != other.purchaseDate &&
                    (base.pickupDate == base.purchaseDate || base.pickupDate == other.purchaseDate)) base.pickupDate = other.pickupDate
                base.purchaseDate = fill(base.purchaseDate, other.purchaseDate)
                base.flightNo = fill(base.flightNo, other.flightNo)
                base.departureTime = fill(base.departureTime, other.departureTime)
                base.location = fill(base.location, other.location)
                base.brand = fill(base.brand, other.brand)
                base.option = fill(base.option, other.option)
                base.imageUrl = fill(base.imageUrl, other.imageUrl)
                base.productUrl = fill(base.productUrl, other.productUrl)
                if (base.priceUsd <= 0 && other.priceUsd > 0) base.priceUsd = other.priceUsd
                if (base.priceKrw <= 0 && other.priceKrw > 0) base.priceKrw = other.priceKrw
                // 상태: 비어 있으면 채우고, 잘못 읽힌 수령완료보다 진행 상태를 우선하며,
                // 진행 상태끼리는 더 구체적인 쪽(인도장 도착 > 상품 준비 > 주문 완료)을 남긴다
                if (other.status.isNotBlank() && (base.status.isBlank() ||
                        (base.isReceived() && !other.isReceived() && !other.isCanceled()) ||
                        (!base.isReceived() && !base.isCanceled() && statusRank(other.status) > statusRank(base.status)))) {
                    base.status = other.status
                }
                collected[matchedIdx] = base
            }
        }
    }

    private fun statusRank(status: String): Int {
        val c = status.replace(" ", "")
        return when {
            c.isBlank() -> 0
            c.contains("인도장도착") || c.contains("수령대기") || c.contains("인도준비") || c.contains("출국대기") ||
                c.contains("인도가능") ||
                c.contains("상품미인도") || c.contains("미인도반입") -> 3
            c.contains("운송중") || c.contains("배송중") || c.contains("상품준비") || c.contains("상품이동중") -> 2
            else -> 1
        }
    }
}
