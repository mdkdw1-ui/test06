package com.dsa.test06

import android.annotation.SuppressLint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import org.json.JSONTokener

/**
 * 면세점 로그인 화면.
 * 로그인이 완료된 것을 감지하면 자동으로 주문내역(면세품 목록) 화면으로
 * 이동해 목록을 읽어오고, 선택 확인 후 현재 사람 기준으로 추가한다.
 * 사람별 세션 분리·암호화 저장은 PersonSessions가 그대로 담당한다.
 */
class StoreLoginActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var guide: TextView
    private var storeName = ""
    private var storeUrl = ""
    private var personId = ""
    private var personName = ""

    private val handler = Handler(Looper.getMainLooper())
    private var checking = false
    private var extracting = false
    private var dialogShowing = false
    private var autoNavCount = 0
    private var lastAutoNavUrl = ""
    private val autoExtractedUrls = mutableSetOf<String>()
    private var autoExtractRetries = 0
    // 온라인/오프라인 탭을 모두 눌러 각각 읽는 수집 상태
    private var collecting = false
    private var collectAuto = true
    private val tabQueue = ArrayDeque<String>()
    private val collectedItems = mutableListOf<Purchase>()
    private var currentTab = ""
    private var tabsFound = false
    private val tabCounts = mutableMapOf<String, Int>()
    private val diag = mutableListOf<String>()
    private var tabRetry = 0
    private var pendingManualExtract = false
    // 신세계 4개 URL 직접 순회 상태
    private val pageQueue = ArrayDeque<OrderTabs.PageSpec>()
    private var pageSpec: OrderTabs.PageSpec? = null
    private var pageGen = 0
    private var awaitingPage = false
    private var lotteLoopRecovered = false
    // v1.28: 직접 URL 순회 중 주문내역을 벗어나는 이동(롯데 csContents 등) 차단·복귀 상태
    private var currentSpecUrl = ""
    private var escapedRecoveredGen = -1
    private var skipExpandGen = -1
    // v1.29: '총 0건' 명시 페이지 집계(실제 0건 vs 인식 실패 구분) · 이탈 차단 중복 축약
    private var pagesVisited = 0
    private var pagesZero = 0
    private val blockCounts = LinkedHashMap<String, Int>()

    private fun tabCountText(): String =
        if (!tabsFound) "" else tabCounts.entries.joinToString(" · ") { it.key + " " + it.value + "건" }

    private fun urlShort(u: String): String = u.substringAfter("://").take(64)

    // v1.29: 이탈 차단은 같은 대상 URL을 1회만 자세히 찍고(프레임·현재 URL 포함) 나머지는 카운트로 축약
    private fun noteBlocked(mainFrame: Boolean, currentUrl: String, target: String) {
        val key = target.substringBefore('#').substringBefore('?').trimEnd('/')
        val n = (blockCounts[key] ?: 0) + 1
        blockCounts[key] = n
        if (n == 1) {
            diag.add((pageSpec?.id ?: "") + " 이탈 차단(mainFrame=" + mainFrame +
                " · 현재 " + urlShort(currentUrl) + " → " + urlShort(target) + ")")
        }
    }

    private fun flushBlocks() {
        val extra = blockCounts.values.sum() - blockCounts.size
        if (extra > 0) {
            diag.add("이탈 차단 반복 +" + extra + "회(" +
                blockCounts.entries.filter { it.value > 1 }
                    .joinToString(", ") { urlShort(it.key) + "×" + it.value } + ")")
        }
    }

    /** 지금 읽어야 하는 주문내역(spec) 화면 URL인지 (쿼리·해시 변경은 같은 화면으로 본다) */
    private fun isExpectedOrderUrl(u: String): Boolean {
        if (u.isBlank() || AutoSync.isLoginUrl(u) || OrderTabs.isGuideUrl(u)) return false
        if (!OrderTabs.isOrderPageUrl(storeName, u)) return false
        val exp = currentSpecUrl.substringBefore('#').substringBefore('?').trimEnd('/')
        val base = u.substringBefore('#').substringBefore('?').trimEnd('/')
        return exp.isBlank() || base.equals(exp, ignoreCase = true) || base.startsWith(exp, ignoreCase = true)
    }

    /** 안내페이지(csContents 등)로 이탈했으면 주문내역 URL로 1회 복귀하고 기간확장 없이 다시 읽는다 */
    private fun recoverToSpec(gen: Int) {
        if (isFinishing || gen != pageGen || currentSpecUrl.isBlank() || escapedRecoveredGen == gen) return
        escapedRecoveredGen = gen
        skipExpandGen = gen
        awaitingPage = true
        try { webView.stopLoading() } catch (e: Exception) { }
        handler.postDelayed({
            if (!isFinishing && gen == pageGen) {
                webView.loadUrl(currentSpecUrl)
                handler.postDelayed({
                    if (awaitingPage && gen == pageGen && !isFinishing) {
                        awaitingPage = false
                        onPageReady(gen)
                    }
                }, 6500)
            }
        }, 150)
    }

    // 주문내역으로 가는 링크 후보 (앞쪽일수록 우선)
    private val orderLinkTexts = listOf(
        "주문/인도내역", "주문·인도내역", "주문인도내역", "인도내역",
        "주문내역", "주문·취소내역", "주문/취소내역", "주문취소내역",
        "구매내역", "쇼핑내역", "주문조회", "주문/배송조회", "교환권 조회", "교환권"
    )
    private val myLinkTexts = listOf("마이롯데", "마이신라", "마이현대", "마이페이지", "마이쇼핑", "MY")

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        storeName = intent.getStringExtra("store") ?: ""
        storeUrl = intent.getStringExtra("url") ?: OrderTabs.LOTTE_HOME_URL
        personName = intent.getStringExtra("person") ?: Profiles.selected(this)
        personId = intent.getStringExtra("personId")
            ?: Profiles.profileForName(this, personName).id

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        // Android 15 edge-to-edge: 상태바·내비게이션바에 내용이 가리지 않게 inset을 패딩으로 적용
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        guide = TextView(this).apply {
            text = personName + " 님 계정으로 " + storeName +
                " 로그인하세요. 로그인이 끝나면 주문내역(면세품 목록)을 자동으로 확인해 가져옵니다."
            setPadding(32, 24, 32, 16)
        }
        val btn = Button(this).apply {
            text = "이 화면에서 주문내역 가져오기 (수동)"
            setOnClickListener { extract(auto = false) }
        }
        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onReceivedError(view: WebView?, request: android.webkit.WebResourceRequest?, error: android.webkit.WebResourceError?) {
                super.onReceivedError(view, request, error)
                // 롯데 PC↔모바일 리다이렉트 핑퐁(ERR_TOO_MANY_REDIRECTS)이면 모바일 직접 주소로 한 번 우회한다
                if (request?.isForMainFrame == true && storeName == "롯데면세점" &&
                    error?.errorCode == WebViewClient.ERROR_REDIRECT_LOOP && !lotteLoopRecovered) {
                    lotteLoopRecovered = true
                    val failed = request.url?.toString() ?: ""
                    val safe = OrderTabs.safeLotteUrl(failed)
                    val target = if (safe != null && OrderTabs.isLotteOrderUrl(safe)) safe else OrderTabs.LOTTE_LOGIN_URL
                    if (failed != target) {
                        setGuide("리다이렉트가 반복되어 롯데면세점 모바일 주소로 다시 연결합니다...")
                        view?.loadUrl(target)
                    }
                }
            }
            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                if (isFinishing || !extracting || request == null) return false
                val target = request.url?.toString() ?: return false
                if (!OrderTabs.shouldBlockOrderNav(storeName, currentSpecUrl, target)) return false
                val mainFrame = request.isForMainFrame
                val cur = view?.url ?: webView.url ?: ""
                noteBlocked(mainFrame, cur, target)
                // v1.29: 서브프레임/iframe 이동은 조용히 차단만 한다 (메인 WebView 를 다시 불러오지 않음)
                if (!mainFrame) return true
                try { view?.stopLoading() } catch (e: Exception) { }
                // v1.29: 지금 보고 있는 화면이 이미 읽어야 할 주문내역이면 강제 재로드하지 않는다.
                //        (복귀용 재로드가 잘 읽히던 onlineOrder 를 빈 화면(글자0)으로 날려버렸다)
                if (isExpectedOrderUrl(cur)) return true
                val gen = pageGen
                if (escapedRecoveredGen != gen) recoverToSpec(gen)
                return true
            }
            override fun onPageFinished(view: WebView?, url: String?) {
                CookieManager.getInstance().flush()
                PersonSessions.capture(this@StoreLoginActivity, personId, storeName, url)
                if (awaitingPage && !isFinishing) {
                    awaitingPage = false
                    val gen = pageGen
                    handler.postDelayed({ if (gen == pageGen && !isFinishing) onPageReady(gen) }, 500)
                }
                // SPA는 늦게 그려지므로 두 번 확인한다
                scheduleCheck(900)
                scheduleCheck(2800)
                if (pendingManualExtract) {
                    pendingManualExtract = false
                    handler.postDelayed({ extract(auto = false) }, 2500)
                }
            }
        }
        root.addView(guide)
        root.addView(btn)
        root.addView(webView, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        // 다른 사람 세션이 섞이지 않게 비우고 이 사람 세션만 복원한 뒤 연다
        PersonSessions.restore(this, personId, storeName) {
            webView.loadUrl(startUrlFor(storeName, storeUrl))
        }
    }

    /** 롯데는 PC 주소·/kr 게이트웨이(리다이렉트 루프)를 피해 모바일 직접 주소(로그인/주문내역)로만 시작한다. */
    private fun startUrlFor(store: String, url: String): String {
        if (store != "롯데면세점") return url
        val safe = OrderTabs.safeLotteUrl(url)
        return if (safe != null && OrderTabs.isLotteOrderUrl(safe)) safe else OrderTabs.LOTTE_LOGIN_URL
    }

    override fun onPause() {
        super.onPause()
        if (::webView.isInitialized) {
            PersonSessions.capture(this, personId, storeName, webView.url)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun setGuide(msg: String) {
        if (::guide.isInitialized) guide.text = msg
    }

    private fun scheduleCheck(delayMs: Long) {
        handler.postDelayed({ checkPage() }, delayMs)
    }

    /** 현재 화면이 로그인 완료/주문내역인지 JS로 읽어 판단한다. */
    private fun checkPage() {
        if (isFinishing || checking || extracting || dialogShowing) return
        if (!::webView.isInitialized) return
        checking = true
        val js = "(function(){try{" +
            "var t=document.body?document.body.innerText:'';" +
            "var links=[];var els=document.querySelectorAll('a,button');" +
            "for(var i=0;i<els.length&&links.length<400;i++){var e=els[i];" +
            "var txt=(e.innerText||e.textContent||'').replace(/\\s+/g,' ').trim();" +
            "if(txt)links.push({t:txt.slice(0,40),h:e.href||''});}" +
            "var pw=!!document.querySelector('input[type=password]');" +
            "return JSON.stringify({url:location.href,text:t.slice(0,15000),links:links,pw:pw});" +
            "}catch(e){return JSON.stringify({url:location.href,text:'',links:[],pw:false});}})()"
        webView.evaluateJavascript(js) { raw ->
            checking = false
            if (isFinishing || extracting || dialogShowing) return@evaluateJavascript
            val json = try {
                val s = JSONTokener(raw ?: "\"\"").nextValue() as? String ?: ""
                JSONObject(s)
            } catch (e: Exception) { return@evaluateJavascript }
            handleProbe(json)
        }
    }

    private fun handleProbe(json: JSONObject) {
        val url = json.optString("url")
        val text = json.optString("text")
        val hasPassword = json.optBoolean("pw")
        val lowerUrl = url.lowercase()
        val links = mutableListOf<Pair<String, String>>()
        val arr = json.optJSONArray("links")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                links.add(o.optString("t") to o.optString("h"))
            }
        }

        val loginPage = hasPassword || AutoSync.isLoginUrl(url)
        if (loginPage) {
            // 로그인 화면에서는 자동 이동하지 않는다. 로그인 후 다시 감지한다.
            autoNavCount = 0
            lastAutoNavUrl = ""
            setGuide(personName + " 님 계정으로 " + storeName +
                " 로그인하세요. 로그인이 끝나면 주문내역(면세품 목록)을 자동으로 확인해 가져옵니다.")
            return
        }

        val orderWords = listOf("주문내역", "주문/인도내역", "인도내역", "주문·취소", "구매내역", "쇼핑내역", "주문번호", "교환권")
        val hasOrderWord = orderWords.any { text.contains(it) }
        // v1.28: 안내 페이지(csContents 등)는 주문내역으로 오인하지 않는다
        if (OrderTabs.isGuideUrl(url) || OrderTabs.isGuidePageHead(text)) return
        val urlLooksOrder = when (storeName) {
            "롯데면세점" -> OrderTabs.isLotteOrderUrl(url)
            "신세계면세점" -> OrderTabs.isShinsegaeOrderUrl(url)
            "신라면세점" -> OrderTabs.isShillaOrderUrl(url)
            else -> listOf("order", "history", "purchase", "mypage", "my-page", "mylotte", "myshilla", "myhd")
                .any { lowerUrl.contains(it) }
        }
        val hasPrice = Regex("(?:US\\$|USD|\\$)\\s*[0-9]").containsMatchIn(text)

        // 이미 주문내역 목록 화면이면 자동으로 읽어온다 (같은 주소는 한 번만)
        // 온라인 탭이 비어 가격이 없어도 온라인/오프라인 탭이 있으면 수집한다
        // (오프라인 탭에 실제 구매가 많은 화면)
        val hasTabs = text.contains("온라인") && text.contains("오프라인")
        // v1.33: 신라면세점은 확인된 주문내역 주소(/myshilla/order)에 닿으면 주문이 0건이거나
        //        가격 표기가 없어도 바로 읽는다 (빈 화면도 '총 0건'인지 화면으로 판단).
        val shillaOrderPage = storeName == "신라면세점" && OrderTabs.isShillaOrderUrl(url)
        if (shillaOrderPage ||
            (hasOrderWord && (urlLooksOrder || text.contains("주문번호")) &&
                (hasPrice || hasTabs || text.contains("면세품")))) {
            if (url !in autoExtractedUrls) {
                autoExtractedUrls.add(url)
                autoExtractRetries = 0
                setGuide("주문내역 화면을 찾았습니다. 면세품 목록을 자동으로 읽어오는 중...")
                handler.postDelayed({ extract(auto = true) }, 1200)
            }
            return
        }

        val loggedIn = text.contains("로그아웃") ||
            links.any { it.second.lowercase().contains("logout") } ||
            (hasOrderWord && myLinkTexts.any { text.contains(it) }) ||
            (urlLooksOrder && hasOrderWord)
        if (!loggedIn) return

        // 로그인 완료: 주문내역 링크로 자동 이동 (없으면 마이페이지 링크)
        if (storeName == "신세계면세점" && !OrderTabs.isShinsegaeOrderUrl(url) && lastAutoNavUrl != "https://www.ssgdfs.com/kr/mypage/initMyOrderList") {
            autoNavCount++; lastAutoNavUrl = "https://www.ssgdfs.com/kr/mypage/initMyOrderList"; webView.loadUrl(lastAutoNavUrl); return
        }
        // 롯데는 로그인 뒤 모바일 인터넷면세점 주문내역 주소로 바로 이동한다 (PC 주소·/kr 게이트웨이는 리다이렉트 루프)
        if (storeName == "롯데면세점" && !OrderTabs.isLotteOrderUrl(url) && autoNavCount < 2) {
            autoNavCount++; lastAutoNavUrl = OrderTabs.lottePages[0].url
            setGuide("로그인 완료. 주문내역 화면으로 자동 이동합니다...")
            webView.loadUrl(lastAutoNavUrl)
            return
        }
        if (autoNavCount >= 4) {
            setGuide("로그인은 됐지만 주문내역 화면을 자동으로 찾지 못했습니다. " +
                "마이페이지 > 주문내역으로 이동한 뒤 아래 버튼을 눌러 주세요.")
            return
        }
        val target = findLink(links, orderLinkTexts) ?: findLink(links, myLinkTexts)
        if (target == null) {
            setGuide("로그인 완료. 주문내역 링크를 찾는 중입니다. 잠시만 기다려 주세요...")
            return
        }
        val (linkText, href) = target
        if (href.isNotBlank() && !href.startsWith("javascript") && href != url && href != lastAutoNavUrl) {
            autoNavCount++
            lastAutoNavUrl = href
            setGuide("로그인 완료. '" + linkText + "' 화면으로 자동 이동합니다...")
            webView.loadUrl(href)
        } else if (href != lastAutoNavUrl || autoNavCount == 0) {
            // href가 없거나 같은 주소면 요소 클릭으로 이동 시도
            autoNavCount++
            lastAutoNavUrl = href
            setGuide("로그인 완료. '" + linkText + "' 화면으로 자동 이동합니다...")
            clickByText(linkText)
        }
    }

    private fun findLink(
        links: List<Pair<String, String>>,
        texts: List<String>
    ): Pair<String, String>? {
        for (want in texts) {
            // 정확히 같은 문구 우선, 그다음 포함
            links.firstOrNull { it.first == want }?.let { return it }
            links.firstOrNull {
                it.first.contains(want) && it.first.length <= want.length + 6
            }?.let { return it }
        }
        return null
    }

    private fun clickByText(linkText: String) {
        val escaped = linkText.replace("\\", "\\\\").replace("'", "\\'")
        val js = "(function(){var els=document.querySelectorAll('a,button');" +
            "for(var i=0;i<els.length;i++){var t=(els[i].innerText||els[i].textContent||'')" +
            ".replace(/\\s+/g,' ').trim();" +
            "if(t==='" + escaped + "'){els[i].click();return true;}}" +
            "for(var j=0;j<els.length;j++){var t2=(els[j].innerText||els[j].textContent||'')" +
            ".replace(/\\s+/g,' ').trim();" +
            "if(t2.indexOf('" + escaped + "')>=0&&t2.length<='" + escaped + "'.length+6)" +
            "{els[j].click();return true;}}return false;})()"
        webView.evaluateJavascript(js) { scheduleCheck(1500) }
    }

    /**
     * 온라인/오프라인 탭을 모두 눌러 각각 읽어 합친다.
     * 온라인 탭만 먼저 보이는 화면(신세계 등)에서 오프라인 구매를 놓치지 않게 한다.
     * 탭이 없는 화면은 기존처럼 현재 화면만 읽는다.
     */
    private fun extract(auto: Boolean) {
        if (extracting || collecting || dialogShowing) return
        // 신세계는 주문내역 주소로 직접 가서 읽는다 (다른 화면에서 눌러도 됨)
        val curUrl = webView.url ?: ""
        if (storeName == "신세계면세점" && !OrderTabs.isShinsegaeOrderUrl(curUrl) &&
            !curUrl.contains("login", true)) {
            pendingManualExtract = !auto
            setGuide("신세계 주문내역 화면으로 이동해 읽어오겠습니다...")
            webView.loadUrl("https://www.ssgdfs.com/kr/mypage/initMyOrderList")
            if (auto) handler.postDelayed({ extract(auto = true) }, 4500)
            return
        }
        extracting = true
        collecting = true
        collectAuto = auto
        collectedItems.clear()
        tabQueue.clear()
        tabsFound = false
        tabCounts.clear()
        diag.clear()
        pageQueue.clear()
        pageSpec = null
        currentSpecUrl = ""
        escapedRecoveredGen = -1
        skipExpandGen = -1
        pagesVisited = 0
        pagesZero = 0
        blockCounts.clear()
        PersonSessions.capture(this, personId, storeName, webView.url)
        if (!auto) Toast.makeText(this, "온라인·오프라인 주문내역 읽는 중...", Toast.LENGTH_SHORT).show()
        val directPages = OrderTabs.pagesFor(storeName)
        if (directPages.isNotEmpty()) {
            // 탭 클릭에 기대지 않고 확인한 주문내역 URL을 순서대로 직접 읽는다
            // (신세계 4개 URL, 롯데 온라인·오프라인 지점 2개 URL)
            pageQueue.addAll(directPages)
            tabsFound = true
            diag.add("$storeName " + directPages.size + "개 URL 직접 순회")
            nextPage()
            return
        }
        // 기간을 전체로 넓힌 뒤 화면에 실제로 있는 탭만 골라 읽는다
        webView.evaluateJavascript(OrderTabs.expandPeriodJs()) { praw ->
            val pobj = try {
                val s = JSONTokener(praw ?: "\"\"").nextValue() as? String ?: ""
                JSONObject(s)
            } catch (e: Exception) { JSONObject() }
            val clicked = pobj.optString("clicked")
            val el = pobj.optString("clickedEl")
            if (clicked.isNotBlank()) diag.add("기간확장(" + clicked + (if (el.isNotBlank()) " ← " + el else "") + ")")
        }
        handler.postDelayed({
            if (isFinishing) return@postDelayed
            webView.evaluateJavascript(OrderTabs.probeTabsJs()) { raw ->
                if (isFinishing) return@evaluateJavascript
                val obj = try {
                    val s = JSONTokener(raw ?: "\"\"").nextValue() as? String ?: ""
                    JSONObject(s)
                } catch (e: Exception) { JSONObject() }
                val found = mutableSetOf<String>()
                obj.optJSONArray("tabs")?.let { arr ->
                    for (i in 0 until arr.length()) found.add(arr.optString(i))
                }
                tabQueue.addAll(OrderTabs.channels.filter { it in found })
                tabsFound = tabQueue.isNotEmpty()
                diag.add("탭탐지 " + if (found.isEmpty()) "없음" else found.joinToString(","))
                nextTab()
            }
        }, 3500)
    }

    /** 신세계 4개 URL 중 다음 주소를 불러온다 */
    private fun nextPage() {
        if (isFinishing) { collecting = false; extracting = false; return }
        if (pageQueue.isEmpty()) {
            currentTab = ""
            finishCollect()
            return
        }
        val spec = pageQueue.removeFirst()
        pageSpec = spec
        currentTab = spec.id
        tabRetry = 0
        currentSpecUrl = spec.url
        val gen = ++pageGen
        val cur = webView.url ?: ""
        if (isExpectedOrderUrl(cur)) {
            // 이미 읽어야 할 주문내역 주소의 화면이면 다시 불러오지 않고 바로 읽는다
            handler.postDelayed({ if (gen == pageGen && !isFinishing) onPageReady(gen) }, 700)
        } else {
            awaitingPage = true
            webView.loadUrl(spec.url)
            // onPageFinished가 오지 않는 경우를 대비한 안전장치
            handler.postDelayed({
                if (awaitingPage && gen == pageGen && !isFinishing) {
                    awaitingPage = false
                    onPageReady(gen)
                }
            }, 6500)
        }
    }

    private fun onPageReady(gen: Int) {
        if (isFinishing || gen != pageGen) return
        val cur = webView.url ?: ""
        val id = pageSpec?.id ?: ""
        if (AutoSync.isLoginUrl(cur)) {
            collecting = false; extracting = false; awaitingPage = false
            autoExtractedUrls.clear()
            setGuide("로그인이 만료되었습니다. 다시 로그인하면 주문내역을 자동으로 읽어옵니다.")
            return
        }
        if (currentSpecUrl.isNotBlank() && !isExpectedOrderUrl(cur)) {
            // 안내 페이지(csContents 등)로 넘어간 상태 → 파싱하지 않고 주문내역으로 복귀
            diag.add(id + " 주문내역 아님(" + urlShort(cur) + ") → 차단·복귀")
            if (escapedRecoveredGen != gen) {
                recoverToSpec(gen)
            } else {
                if (currentTab.isNotBlank()) tabCounts[currentTab] = 0
                handler.postDelayed({ if (!isFinishing && gen == pageGen) nextPage() }, 300)
            }
            return
        }
        handler.postDelayed({
            if (isFinishing || gen != pageGen) return@postDelayed
            setGuide(id + " 주문내역 확인 중...")
            val beforeUrl = webView.url ?: ""
            if (skipExpandGen == gen) {
                diag.add(id + " 기간확장 생략(복귀 직후) · URL " + urlShort(beforeUrl))
            } else {
                webView.evaluateJavascript(OrderTabs.expandPeriodJs()) { praw ->
                    val pobj = try {
                        val s = JSONTokener(praw ?: "\"\"").nextValue() as? String ?: ""
                        JSONObject(s)
                    } catch (e: Exception) { JSONObject() }
                    val clicked = pobj.optString("clicked")
                    val el = pobj.optString("clickedEl")
                    val elNote = if (el.isNotBlank()) " ← " + el else ""
                    diag.add(id + " 기간확장(" + clicked.ifBlank { "없음" } + elNote + ")")
                    diag.add(id + " 기간확장 전 URL " + urlShort(beforeUrl))
                }
            }
            // 6개월 라디오 클릭/해시 변경 뒤 AJAX 목록이 그려질 때까지 기다렸다가 읽는다
            handler.postDelayed({
                if (isFinishing || gen != pageGen) return@postDelayed
                val afterUrl = webView.url ?: ""
                if (skipExpandGen != gen) diag.add(id + " 기간확장 후 URL " + urlShort(afterUrl))
                if (currentSpecUrl.isNotBlank() && !isExpectedOrderUrl(afterUrl) && !AutoSync.isLoginUrl(afterUrl)) {
                    diag.add(id + " 주문내역 이탈(" + urlShort(afterUrl) + ") → 안내페이지 파싱 금지·재로드")
                    if (escapedRecoveredGen != gen) {
                        recoverToSpec(gen)
                    } else {
                        if (currentTab.isNotBlank()) tabCounts[currentTab] = 0
                        nextPage()
                    }
                    return@postDelayed
                }
                AjaxWaiter.wait(webView, handler, maxMs = 3200, initialDelayMs = 700) {
                    if (!isFinishing && gen == pageGen) {
                        val nowUrl = webView.url ?: ""
                        if (currentSpecUrl.isNotBlank() && !isExpectedOrderUrl(nowUrl) && !AutoSync.isLoginUrl(nowUrl)) {
                            diag.add(id + " 읽기 직전 이탈(" + urlShort(nowUrl) + ") → 재로드")
                            if (escapedRecoveredGen != gen) {
                                recoverToSpec(gen)
                            } else {
                                if (currentTab.isNotBlank()) tabCounts[currentTab] = 0
                                nextPage()
                            }
                        } else {
                            val readNow: () -> Unit = { scrollStep(collectAuto, 0) }
                            // v1.32: 롯데는 읽기 전에 접힌 아코디언을 안전하게 펼쳐 지연 상세(dd)를 먼저 채운다
                            if (storeName == "롯데면세점") {
                                AccordionExpander.expand(webView, handler,
                                    cancelled = { isFinishing || gen != pageGen }
                                ) { note ->
                                    if (!isFinishing && gen == pageGen) {
                                        diag.add(id + " " + note)
                                        readNow()
                                    }
                                }
                            } else readNow()
                        }
                    }
                }
            }, 1400)
        }, 600)
    }

    private fun nextTab() {
        if (isFinishing) { collecting = false; extracting = false; return }
        if (tabQueue.isEmpty()) {
            if (!tabsFound && collectedItems.isEmpty()) {
                // 탭이 없는 화면: 현재 화면을 기존 방식으로 한 번 읽는다
                currentTab = ""
                scrollStep(collectAuto, 0)
            } else {
                finishCollect()
            }
            return
        }
        currentTab = tabQueue.removeFirst()
        tabRetry = 0
        clickCurrentTab()
    }

    private var clickStage = 0
    private fun clickCurrentTab() {
        if (isFinishing) { collecting = false; extracting = false; return }
        setGuide(currentTab + " 주문내역을 확인하는 중...")
        webView.evaluateJavascript(OrderTabs.clickTabJs(currentTab)) { raw ->
            if (isFinishing) { collecting = false; extracting = false; return@evaluateJavascript }
            val obj = try {
                val str = JSONTokener(raw ?: "\"\"").nextValue() as? String ?: ""
                JSONObject(str)
            } catch (e: Exception) { JSONObject() }
            val found = obj.optBoolean("found")
            val href = obj.optString("href")
            if (clickStage == 0) diag.add(currentTab + "탭 " + if (found) "찾음(" + obj.optString("text") + ")" else "못찾음")
            if (found) {
                tabsFound = true
                val cur = webView.url ?: ""
                val direct = href.startsWith("http") && href != cur &&
                    (href.contains("order", true) || href.contains("mypage", true))
                if (direct && clickStage == 0) diag.add(currentTab + " 링크 직접 이동")
                if (direct) webView.loadUrl(href)
                handler.postDelayed({
                    if (isFinishing) return@postDelayed
                    if (clickStage == 0) {
                        clickStage = 1
                        webView.evaluateJavascript(OrderTabs.expandPeriodJs()) { praw ->
                            val pobj = try {
                                val s = JSONTokener(praw ?: "\"\"").nextValue() as? String ?: ""
                                JSONObject(s)
                            } catch (e: Exception) { JSONObject() }
                            val clicked = pobj.optString("clicked")
                            val el = pobj.optString("clickedEl")
                            if (clicked.isNotBlank()) diag.add(currentTab + " 기간확장(" + clicked + (if (el.isNotBlank()) " ← " + el else "") + ")")
                        }
                        handler.postDelayed({ if (!isFinishing) clickCurrentTab() }, 2800)
                    } else {
                        clickStage = 0
                        AjaxWaiter.wait(webView, handler, maxMs = 2600, initialDelayMs = 500) {
                            if (!isFinishing) scrollStep(collectAuto, 0)
                        }
                    }
                }, if (direct) 3500 else 2200)
            } else if (clickStage == 1) {
                clickStage = 0
                handler.postDelayed({
                    if (!isFinishing) AjaxWaiter.wait(webView, handler, maxMs = 2200, initialDelayMs = 400) {
                        if (!isFinishing) scrollStep(collectAuto, 0)
                    }
                }, 800)
            } else if (tabRetry < 1) {
                tabRetry++
                handler.postDelayed({ clickCurrentTab() }, 1800)
            } else {
                tabCounts[currentTab] = 0
                handler.postDelayed({ nextTab() }, 300)
            }
        }
    }

    private fun finishCollect() {
        flushBlocks()
        collecting = false
        extracting = false
        awaitingPage = false
        pageSpec = null
        val diagText = (if (tabCountText().isNotBlank()) tabCountText() + "\n" else "") +
            diag.joinToString("\n")
        AutoSync.saveDiag(this, "[" + storeName + "] " + diagText)
        if (collectedItems.isEmpty()) {
            // v1.29: 방문한 모든 주문내역이 '총 0건'을 명시하면 인식 실패가 아니라 실제 0건(정상)
            if (OrderTabs.finalResult(0, pagesVisited, pagesZero) == "zero") {
                setGuide("실제 주문이 0건입니다(정상). " + tabCountText() +
                    " · 주문이 생기면 다시 자동으로 확인합니다.")
                return
            }
            if (collectAuto && autoExtractRetries < 2) {
                autoExtractRetries++
                handler.postDelayed({ extract(auto = true) }, 2000)
            } else if (collectAuto) {
                setGuide("주문내역 화면에서 면세품을 자동으로 읽지 못했습니다. " +
                    tabCountText() + " 진단: " + diag.joinToString(" / ") +
                    " 목록이 보이는 화면에서 아래 버튼을 눌러 주세요.")
            } else {
                AlertDialog.Builder(this).setTitle("가져오기")
                    .setMessage("온라인·오프라인 주문내역에서 구매 내역을 찾지 못했습니다. " +
                        tabCountText() + "\n진단: " + diag.joinToString(" / ") +
                        "\n로그인 후 주문내역 목록 화면에서 다시 눌러 주세요.")
                    .setNeutralButton("진단 로그 복사") { _, _ -> copyDiag(diagText) }
                    .setPositiveButton("확인", null).show()
            }
            return
        }
        showSelect(collectedItems.toList())
    }

    private fun copyDiag(text: String) {
        try {
            val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("면세점 진단 로그", text))
            Toast.makeText(this, "진단 로그를 복사했습니다", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) { }
    }

    private fun scrollStep(auto: Boolean, step: Int) {
        if (isFinishing) { extracting = false; collecting = false; return }
        val fractions = listOf(0.35, 0.7, 1.0, 0.0)
        if (step >= fractions.size) {
            handler.postDelayed({ readPage(auto) }, 500)
            return
        }
        val f = fractions[step]
        // v1.29: '더보기' 클릭도 다른 페이지(고객센터 csContents 등)로 가는 링크·폼·onclick 은 누르지 않는다
        webView.evaluateJavascript(OrderTabs.scrollStepJs(f)) {
            handler.postDelayed({ scrollStep(auto, step + 1) }, 450)
        }
    }

    /**
     * 상품 카드 단위로 구조화해서 읽는다.
     * innerText만으로는 상품명이 빠지는 화면이 많아, 가격 요소에서 위로 올라가
     * 상품 이미지 alt·링크 title(대개 상품명)과 카드 전체 텍스트를 함께 모은다.
     */
    private fun readPage(auto: Boolean) {
        val js = "(function(){try{" +
            "function clean(t){return (t||'').replace(/[ \\t]+/g,' ').trim();}" +
            "var priceRe=/(US\\$|USD|\\$)\\s*[0-9]|[0-9,]{3,}\\s*원/;" +
            "var cards=[];var seen={};" +
            "var all=document.querySelectorAll('div,li,article,tr,section');" +
            "for(var i=0;i<all.length&&cards.length<200;i++){" +
            "var e=all[i];var t=e.innerText||'';" +
            "if(t.length<10||t.length>1500)continue;" +
            "if(!priceRe.test(t))continue;" +
            "var img=e.querySelector('img');" +
            "var alt=img?clean(img.alt||img.title||''):'';" +
            "var isrc=img?(img.currentSrc||img.getAttribute('src')||img.getAttribute('data-src')||img.getAttribute('data-original')||''):'';" +
            "var a=e.querySelector('a[title]');" +
            "var title=a?clean(a.title):'';" +
            "var lines=t.split('\\n').filter(function(x){return clean(x);}).length;" +
            "if(!alt&&!title&&lines<3)continue;" +
            "var key=t.slice(0,200);if(seen[key])continue;seen[key]=1;" +
            "cards.push({name:alt||title,img:isrc,text:t.slice(0,1500)});" +
            "}" +
            // 다른 카드를 품은 큰 덩어리는 빼고 가장 작은 상품 카드만 남긴다
            "cards=cards.filter(function(c,i){for(var j=0;j<cards.length;j++){" +
            "if(i!==j&&cards[j].text.length<c.text.length&&" +
            "c.text.indexOf(cards[j].text.slice(0,120))>=0)return false;}return true;}).slice(0,60);" +
            "var full=document.body?document.body.innerText:'';" +
            "return JSON.stringify({text:full.slice(0,60000),cards:cards});" +
            "}catch(e){return JSON.stringify({text:document.body?document.body.innerText:'',cards:[]});}})()"
        webView.evaluateJavascript(OrderTabs.readPageJs()) { raw ->
            if (isFinishing) { collecting = false; extracting = false; return@evaluateJavascript }
            val json = try {
                val str = JSONTokener(raw ?: "\"\"").nextValue() as? String ?: ""
                JSONObject(str)
            } catch (e: Exception) { JSONObject() }
            // v1.28: 안내 페이지(csContents 등)는 주문 카드로 읽지 않는다
            val pageUrlRaw = json.optString("url")
            if (json.optBoolean("blocked") || OrderTabs.isGuideUrl(pageUrlRaw)) {
                diag.add((if (currentTab.isBlank()) "단일화면" else currentTab) +
                    " 안내페이지 차단 → 주문 카드로 읽지 않음(" + pageUrlRaw.substringAfter("://").take(60) + ")")
                if (currentTab.isNotBlank()) tabCounts[currentTab] = 0
                if (pageSpec != null) {
                    val gen = pageGen
                    if (escapedRecoveredGen != gen) recoverToSpec(gen) else if (!isFinishing) nextPage()
                } else if (currentTab.isBlank()) {
                    tabQueue.clear(); finishCollect()
                } else {
                    nextTab()
                }
                return@evaluateJavascript
            }
            val fullText = json.optString("text")
            val sb = StringBuilder()
            val cards = json.optJSONArray("cards")
            if (cards != null) {
                for (i in 0 until cards.length()) {
                    val c = cards.optJSONObject(i) ?: continue
                    val cardText = c.optString("text")
                    // v1.30: 카드 하나에 주문번호가 여러 개면 주문번호 경계로 나눠 각각 파싱한다
                    // (분할 조각에는 래퍼의 NAMEHINT/ORDERMETA/IMG를 물려주지 않는다 — 다른 주문 정보가 섞임)
                    val parts = OrderTabs.splitMultiOrderText(cardText)
                    if (parts.size > 1) {
                        for (part in parts) {
                            sb.append("===ITEM===\n").append(part).append("\n")
                        }
                    } else {
                        sb.append("===ITEM===\n")
                        val nm = c.optString("name")
                        val im = c.optString("img")
                        if (nm.isNotBlank()) sb.append("NAMEHINT: ").append(nm).append("\n")
                        c.optString("meta").takeIf { it.isNotBlank() }?.let { sb.append("ORDERMETA: ").append(it).append("\n") }
                        if (im.isNotBlank()) sb.append("IMG: ").append(im).append("\n")
                        sb.append(cardText).append("\n")
                    }
                }
            }
            sb.append("===FULL===\n").append(fullText)
            // 탭을 눌러 읽은 경우 구분은 탭 기준, 탭이 없으면 기존 판정
            val chHint = if (currentTab.isNotBlank()) OrderTabs.channelOf(currentTab) else ""
            val items = if (currentTab.isNotBlank()) {
                ImportParser.parse(sb.toString(), storeName,
                    channelHint = chHint, forceChannel = true)
            } else {
                ImportParser.parse(sb.toString(), storeName, channelHint = "온라인")
            }
            if (chHint == "출국장" || chHint == "입국장" || chHint == "오프라인 입국장") {
                items.forEach {
                    if (it.location.isBlank()) it.location = if (chHint == "오프라인 입국장") "입국장" else chHint
                }
            }
            if (currentTab.isNotBlank()) tabCounts[currentTab] = OrderTabs.validCount(items)
            val zeroHint = OrderTabs.isExplicitZeroOrders(fullText)
            // v1.30→v1.31: 총 N건보다 적게 파싱되거나 유효 주문에서 탈락하면 사유·DOM·아코디언 힌트를 남긴다 (내용은 안 남김)
            val totalCount = json.optInt("totalCount", -1)
            val diagTail = OrderTabs.pageDiagTail(
                totalCount, json.optInt("orderNoCnt", 0), json.optString("domHint"),
                json.optString("kidsDiag"), json.optString("accDiag"), items
            )
            diag.add((if (currentTab.isBlank()) "단일화면" else currentTab) +
                " 카드" + json.optInt("cardCount") + "·파싱" + items.size +
                "건·글자" + json.optInt("textLen") + "·" +
                json.optString("url").substringAfter("://").take(60) +
                (if (zeroHint && items.isEmpty()) "·총0건명시" else "") + diagTail +
                "·\"" + json.optString("sample").take(60) + "\"")
            OrderTabs.mergeCollected(collectedItems, items)
            pagesVisited++
            if (items.isEmpty() && zeroHint) pagesZero++
            // 화면이 '총 0건'을 명시하면 실제 0건이므로 재시도하지 않는다
            if (items.isEmpty() && currentTab.isNotBlank() && tabRetry < 1 && !zeroHint) {
                tabRetry++
                diag.add(currentTab + " 0건이라 재시도")
                val gen = pageGen
                handler.postDelayed({
                    if (!isFinishing) { if (pageSpec != null) onPageReady(gen) else clickCurrentTab() }
                }, 1200)
                return@evaluateJavascript
            }
            if (items.isEmpty() && zeroHint) diag.add(currentTab + " 실제 0건(정상)")
            if (currentTab.isBlank()) {
                // 탭 없는 화면 단일 수집이 끝났다
                tabQueue.clear()
                finishCollect()
            } else if (pageSpec != null) {
                nextPage()
            } else {
                // 빈 탭이어도 다음 탭을 마저 읽는다
                nextTab()
            }
        }
    }

    private fun showSelect(rawItems: List<Purchase>) {
        val items = rawItems.filterNot { ImportParser.isJunkItem(it) }
        if (items.isEmpty()) { setGuide("실제 면세품 없음(배너·서비스 제외). 주문내역 화면에서 다시 눌러주세요."); return }
        val existing = PurchaseStore.load(this)
        fun isDup(it: Purchase): Boolean = existing.any { e ->
            e.person == personName && e.store == it.store &&
                ((e.orderNo.isNotBlank() && e.orderNo == it.orderNo && e.name == it.name) ||
                    (e.voucherNo.isNotBlank() && e.voucherNo == it.voucherNo && e.name == it.name) ||
                    (e.name == it.name && e.priceUsd == it.priceUsd && it.name.isNotBlank() &&
                        (e.orderNo.isBlank() || it.orderNo.isBlank() || e.orderNo == it.orderNo) &&
                        (e.voucherNo.isBlank() || it.voucherNo.isBlank() || e.voucherNo == it.voucherNo)))
        }
        val labels = items.map {
            (if (it.isReceived()) "[수령·완료 제외] " else "") + (if (isDup(it)) "[이미 있음] " else "") + it.detailLabel() +
                (if (it.orderNo.isNotBlank()) " · " + it.orderNo else "") +
                (if (it.pickupDate.isNotBlank()) " · 수령 " + it.pickupDate else "")
        }.toTypedArray()
        val checked = BooleanArray(items.size) { i -> !isDup(items[i]) && !items[i].isReceived() }
        dialogShowing = true
        AlertDialog.Builder(this)
            .setTitle(personName + " 님 " + storeName + " 면세품 " + items.size + "건" +
                if (tabCountText().isNotBlank()) " (" + tabCountText() + ")" else "")
            .setMultiChoiceItems(labels, checked) { _, i, v -> checked[i] = v }
            .setPositiveButton("선택 추가") { _, _ ->
                dialogShowing = false
                val add = items.filterIndexed { i, _ -> checked[i] }
                add.forEach { it.person = personName }
                AutoSync.saveOrderUrl(this, personId, storeName, webView.url)
                existing.addAll(add)
                ImportParser.sanitizeStored(existing)
                PurchaseStore.save(this, existing)
                Toast.makeText(this, add.size.toString() + "건 추가했습니다", Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton("취소") { _, _ ->
                // 취소하면 같은 화면에서 자동으로 다시 열지 않는다 (수동 버튼은 가능)
                dialogShowing = false
                setGuide("자동 가져오기를 취소했습니다. 다시 가져오려면 아래 버튼을 눌러 주세요.")
            }
            .setOnCancelListener {
                dialogShowing = false
                setGuide("자동 가져오기를 취소했습니다. 다시 가져오려면 아래 버튼을 눌러 주세요.")
            }
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}
