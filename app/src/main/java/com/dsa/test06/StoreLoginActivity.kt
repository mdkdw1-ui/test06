package com.dsa.test06

import android.annotation.SuppressLint
import android.os.Bundle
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
import org.json.JSONTokener

class StoreLoginActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private var storeName = ""
    private var storeUrl = ""
    private var personId = ""
    private var personName = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        storeName = intent.getStringExtra("store") ?: ""
        storeUrl = intent.getStringExtra("url") ?: "https://kor.lottedfs.com"
        personName = intent.getStringExtra("person") ?: Profiles.selected(this)
        personId = intent.getStringExtra("personId")
            ?: Profiles.profileForName(this, personName).id

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val guide = TextView(this).apply {
            text = personName + " 님 계정으로 " + storeName + " 로그인 후 마이페이지 > 주문내역 화면으로 이동한 뒤 아래 버튼을 누르세요. 로그인 세션은 " + personName + " 님 전용으로 분리해 이 앱 안에만 저장됩니다."
            setPadding(32, 24, 32, 16)
        }
        val btn = Button(this).apply {
            text = "이 화면에서 주문내역 가져오기"
            setOnClickListener { extract() }
        }
        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                CookieManager.getInstance().flush()
                PersonSessions.capture(this@StoreLoginActivity, personId, storeName, url)
            }
        }
        root.addView(guide)
        root.addView(btn)
        root.addView(webView, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        // 다른 사람 세션이 섞이지 않게 비우고 이 사람 세션만 복원한 뒤 연다
        PersonSessions.restore(this, personId, storeName) {
            webView.loadUrl(storeUrl)
        }
    }

    override fun onPause() {
        super.onPause()
        if (::webView.isInitialized) {
            PersonSessions.capture(this, personId, storeName, webView.url)
        }
    }

    private fun extract() {
        PersonSessions.capture(this, personId, storeName, webView.url)
        Toast.makeText(this, "주문내역 읽는 중...", Toast.LENGTH_SHORT).show()
        webView.evaluateJavascript("document.body ? document.body.innerText : ''") { raw ->
            val text = try {
                JSONTokener(raw ?: "\"\"").nextValue() as? String ?: ""
            } catch (e: Exception) { "" }
            val items = ImportParser.parse(text, storeName)
            if (items.isEmpty()) {
                AlertDialog.Builder(this).setTitle("가져오기")
                    .setMessage("이 화면에서 구매 내역을 찾지 못했습니다. 로그인 후 주문내역 목록 화면에서 다시 눌러 주세요.")
                    .setPositiveButton("확인", null).show()
                return@evaluateJavascript
            }
            showSelect(items)
        }
    }

    private fun showSelect(items: List<Purchase>) {
        val existing = PurchaseStore.load(this)
        val labels = items.map {
            val dup = existing.any { e -> e.orderNo.isNotBlank() && e.orderNo == it.orderNo && e.name == it.name }
            (if (dup) "[이미 있음] " else "") + it.name + "  $" + it.priceUsd
        }.toTypedArray()
        val checked = BooleanArray(items.size) { i ->
            existing.none { e -> e.orderNo.isNotBlank() && e.orderNo == items[i].orderNo && e.name == items[i].name }
        }
        AlertDialog.Builder(this).setTitle("추가할 구매 건 선택")
            .setMultiChoiceItems(labels, checked) { _, i, v -> checked[i] = v }
            .setPositiveButton("선택 추가") { _, _ ->
                val add = items.filterIndexed { i, _ -> checked[i] }
                add.forEach { it.person = personName }
                existing.addAll(add)
                PurchaseStore.save(this, existing)
                Toast.makeText(this, add.size.toString() + "건 추가했습니다", Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton("취소", null).show()
    }

    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}
