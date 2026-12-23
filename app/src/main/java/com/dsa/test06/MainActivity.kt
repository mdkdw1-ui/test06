package com.dsa.test06

import android.app.DatePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.ChipGroup
import com.google.android.material.floatingactionbutton.FloatingActionButton
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

class MainActivity : AppCompatActivity() {

private lateinit var adapter: PurchaseAdapter
private val purchases = mutableListOf<Purchase>()
private var rate = 1350.0
private var query = ""
private var sortMode = "pickup"

private lateinit var totalUsd: TextView
private lateinit var totalKrw: TextView
private lateinit var rateText: TextView
private lateinit var storeCards: LinearLayout
private lateinit var emptyText: TextView
private lateinit var recycler: RecyclerView

private val exportLauncher = registerForActivityResult(
ActivityResultContracts.CreateDocument("application/json")
) { uri ->
if (uri != null) {
try {
val arr = JSONArray()
purchases.forEach { arr.put(it.toJson()) }
contentResolver.openOutputStream(uri)?.use { it.write(arr.toString().toByteArray()) }
Toast.makeText(this, "내보내기 완료", Toast.LENGTH_SHORT).show()
} catch (e: Exception) {
Toast.makeText(this, "내보내기 실패: ${e.message}", Toast.LENGTH_SHORT).show()
}
}
}

private val importLauncher = registerForActivityResult(
ActivityResultContracts.OpenDocument()
) { uri ->
if (uri != null) {
try {
val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
val arr = JSONArray(text)
val loaded = MutableList(arr.length()) { Purchase.fromJson(arr.getJSONObject(it)) }
purchases.clear()
purchases.addAll(loaded)
PurchaseStore.save(this, purchases)
refresh()
Toast.makeText(this, "가져오기 완료 ({loaded.size}건)", Toast.LENGTH_SHORT).show() } catch (e: Exception) { Toast.makeText(this, "가져오기 실패: {e.message}", Toast.LENGTH_SHORT).show()
}
}
}

override fun onCreate(savedInstanceState: Bundle?) {
super.onCreate(savedInstanceState)
setContentView(R.layout.activity_main)

val root = findViewById<View>(R.id.rootLayout)
ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
val bars = insets.getInsets(
WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
)
view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
insets
}

purchases.addAll(PurchaseStore.load(this))
rate = getSharedPreferences("prefs", MODE_PRIVATE).getFloat("rate", 1350f).toDouble()

totalUsd = findViewById(R.id.totalUsd)
totalKrw = findViewById(R.id.totalKrw)
rateText = findViewById(R.id.rateText)
storeCards = findViewById(R.id.storeCards)
emptyText = findViewById(R.id.emptyText)
recycler = findViewById(R.id.recycler)

adapter = PurchaseAdapter { p -> showEditDialog(p) }
recycler.layoutManager = LinearLayoutManager(this)
recycler.adapter = adapter

val search = findViewById<EditText>(R.id.searchInput)
search.addTextChangedListener(object : TextWatcher {
override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
query = s?.toString() ?: ""
refresh()
}
override fun afterTextChanged(s: Editable?) {}
})

val sortGroup = findViewById<ChipGroup>(R.id.sortGroup)
sortGroup.setOnCheckedStateChangeListener { _, checkedIds ->
val id = checkedIds.firstOrNull() ?: R.id.chipPickup
sortMode = when (id) {
R.id.chipPurchase -> "purchase"
R.id.chipAmount -> "amount"
else -> "pickup"
}
refresh()
}

findViewById<FloatingActionButton>(R.id.fab).setOnClickListener { showEditDialog(null) }

val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
toolbar.title = "면세점 수령 관리"
val m = toolbar.menu
m.add(0, 1, 0, "면세점 고객센터")
m.add(0, 2, 1, "JSON 내보내기")
m.add(0, 3, 2, "JSON 가져오기")
m.add(0, 4, 3, "업데이트 확인")
toolbar.setOnMenuItemClickListener { item ->
when (item.itemId) {
1 -> { showPhones(); true }
2 -> { exportLauncher.launch("dutyfree_purchases.json"); true }
3 -> { importLauncher.launch(arrayOf("application/json", "*/*")); true }
4 -> { checkUpdate(); true }
else -> false
}
}

RateRepo.fetch { r ->
rate = r
getSharedPreferences("prefs", MODE_PRIVATE).edit().putFloat("rate", r.toFloat()).apply()
refresh()
}

refresh()
}

private fun refresh() {
val q = query.trim().lowercase()
val filtered = purchases.filter { p ->
q.isEmpty() ||
p.name.lowercase().contains(q) ||
p.store.lowercase().contains(q) ||
p.orderNo.lowercase().contains(q) ||
p.flightNo.lowercase().contains(q)
}
val useGroup = sortMode == "pickup"
val sorted = when (sortMode) {
"purchase" -> filtered.sortedByDescending { it.purchaseDate.ifBlank { "0000-00-00" } }
"amount" -> filtered.sortedByDescending { it.priceUsd }
else -> filtered
}
adapter.submit(sorted, useGroup)
emptyText.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
updateSummary()
}

private fun updateSummary() {
val totalU = purchases.sumOf { it.priceUsd }
val totalK = purchases.sumOf { it.priceKrw }
totalUsd.text = "USD " + NumberFormat.getNumberInstance(Locale.US).format(totalU)
totalKrw.text = "₩ " + NumberFormat.getNumberInstance(Locale.KOREA).format(totalK.toLong())
rateText.text = "1 USD = ${NumberFormat.getNumberInstance(Locale.KOREA).format(rate.toLong())} KRW"

storeCards.removeAllViews()
val byStore = purchases.groupBy { it.store.ifBlank { "기타" } }
byStore.forEach { (store, items) ->
val v = layoutInflater.inflate(R.layout.item_summary_card, storeCards, false)
v.findViewById<TextView>(R.id.cardStore).text = store
val sumU = items.sumOf { it.priceUsd }
v.findViewById<TextView>(R.id.cardAmount).text =
"USD " + NumberFormat.getNumberInstance(Locale.US).format(sumU)
v.findViewById<TextView>(R.id.cardCount).text = "${items.size}건"
storeCards.addView(v)
}
}

private fun showEditDialog(existing: Purchase?) {
val view = layoutInflater.inflate(R.layout.dialog_edit_purchase, null)
val nameEt = view.findViewById<EditText>(R.id.editName)
val storeEt = view.findViewById<EditText>(R.id.editStore)
val orderEt = view.findViewById<EditText>(R.id.editOrder)
val qtyEt = view.findViewById<EditText>(R.id.editQty)
val usdEt = view.findViewById<EditText>(R.id.editUsd)
val krwEt = view.findViewById<EditText>(R.id.editKrw)
val pickupEt = view.findViewById<EditText>(R.id.editPickup)
val flightEt = view.findViewById<EditText>(R.id.editFlight)
val locEt = view.findViewById<EditText>(R.id.editLocation)
val memoEt = view.findViewById<EditText>(R.id.editMemo)
val purchaseEt = view.findViewById<EditText>(R.id.editPurchase)
val pickupBtn = view.findViewById<Button>(R.id.btnPickup)
val purchaseBtn = view.findViewById<Button>(R.id.btnPurchase)

if (existing != null) {
nameEt.setText(existing.name)
storeEt.setText(existing.store)
orderEt.setText(existing.orderNo)
qtyEt.setText(existing.quantity.toString())
usdEt.setText(existing.priceUsd.toString())
krwEt.setText(existing.priceKrw.toLong().toString())
pickupEt.setText(existing.pickupDate)
flightEt.setText(existing.flightNo)
locEt.setText(existing.location)
memoEt.setText(existing.memo)
purchaseEt.setText(existing.purchaseDate)
} else {
qtyEt.setText("1")
purchaseEt.setText(LocalDate.now().toString())
}

usdEt.addTextChangedListener(object : TextWatcher {
override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
val u = s?.toString()?.toDoubleOrNull()
if (u != null) krwEt.setText((u * rate).toInt().toString())
}
override fun afterTextChanged(s: Editable?) {}
})

pickupBtn.setOnClickListener { pickDate(pickupEt) }
purchaseBtn.setOnClickListener { pickDate(purchaseEt) }

val builder = AlertDialog.Builder(this)
.setTitle(if (existing == null) "구매 추가" else "구매 편집")
.setView(view)
.setPositiveButton("저장", null)
.setNegativeButton("취소", null)
if (existing != null) builder.setNeutralButton("삭제", null)

val dialog = builder.create()
dialog.show()

dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
val name = nameEt.text.toString().trim()
if (name.isEmpty()) {
Toast.makeText(this, "상품명을 입력하세요", Toast.LENGTH_SHORT).show()
return@setOnClickListener
}
val p = existing ?: Purchase(id = UUID.randomUUID().toString())
p.name = name
p.store = storeEt.text.toString().trim()
p.orderNo = orderEt.text.toString().trim()
p.quantity = qtyEt.text.toString().toIntOrNull() ?: 1
p.priceUsd = usdEt.text.toString().toDoubleOrNull() ?: 0.0
p.priceKrw = krwEt.text.toString().toDoubleOrNull() ?: (p.priceUsd * rate)
p.pickupDate = pickupEt.text.toString().trim()
p.flightNo = flightEt.text.toString().trim()
p.location = locEt.text.toString().trim()
p.memo = memoEt.text.toString().trim()
p.purchaseDate = purchaseEt.text.toString().trim()
if (existing == null) purchases.add(p)
PurchaseStore.save(this, purchases)
refresh()
dialog.dismiss()
}

if (existing != null) {
dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
AlertDialog.Builder(this)
.setTitle("삭제")
.setMessage("이 구매 항목을 삭제할까요?")
.setPositiveButton("삭제") { _, _ ->
purchases.remove(existing)
PurchaseStore.save(this, purchases)
refresh()
dialog.dismiss()
}
.setNegativeButton("취소", null)
.show()
}
}
}

private fun pickDate(et: EditText) {
val cur = try {
LocalDate.parse(et.text.toString())
} catch (e: Exception) {
LocalDate.now()
}
DatePickerDialog(
this,
{ _, y, m, d ->
et.setText(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d))
},
cur.year, cur.monthValue - 1, cur.dayOfMonth
).show()
}

private fun showPhones() {
val stores = listOf(
"롯데면세점" to "1688-3000",
"신라면세점" to "1688-1110",
"신세계면세점" to "1661-8778",
"현대면세점" to "1811-6688"
)
val names = stores.map { "
𝑖
𝑡
.
𝑓
𝑖
𝑟
𝑠
𝑡
it.first{it.second}" }.toTypedArray()
AlertDialog.Builder(this)
.setTitle("면세점 고객센터")
.setItems(names) { _, i ->
val num = stores[i].second.replace("-", "")
startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$num")))
}
.setNegativeButton("닫기", null)
.show()
}

private fun checkUpdate() {
Toast.makeText(this, "업데이트 확인 중...", Toast.LENGTH_SHORT).show()
Thread {
var remote: String? = null
try {
val url = URL("https://raw.githubusercontent.com/mdkdw1-ui/test06/main/app/build.gradle.kts")
val conn = url.openConnection() as HttpURLConnection
conn.connectTimeout = 8000
conn.readTimeout = 8000
val text = conn.inputStream.bufferedReader().use { it.readText() }
remote = Regex("versionName\s*=\s*"([^"]+)"").find(text)?.groupValues?.get(1)
} catch (e: Exception) {
// 실패 처리
}
val current = try {
packageManager.getPackageInfo(packageName, 0).versionName
} catch (e: Exception) {
"?"
}
runOnUiThread {
when {
remote == null ->
Toast.makeText(this, "업데이트 확인 실패 (네트워크 오류)", Toast.LENGTH_SHORT).show()
remote == current ->
AlertDialog.Builder(this).setTitle("업데이트")
.setMessage("최신 버전입니다. (v
𝑐
𝑢
𝑟
𝑟
𝑒
𝑛
𝑡
)
"
)
.
𝑠
𝑒
𝑡
𝑃
𝑜
𝑠
𝑖
𝑡
𝑖
𝑣
𝑒
𝐵
𝑢
𝑡
𝑡
𝑜
𝑛
(
"
확인
"
,
𝑛
𝑢
𝑙
𝑙
)
.
𝑠
ℎ
𝑜
𝑤
(
)
𝑒
𝑙
𝑠
𝑒
−
>
𝐴
𝑙
𝑒
𝑟
𝑡
𝐷
𝑖
𝑎
𝑙
𝑜
𝑔
.
𝐵
𝑢
𝑖
𝑙
𝑑
𝑒
𝑟
(
𝑡
ℎ
𝑖
𝑠
)
.
𝑠
𝑒
𝑡
𝑇
𝑖
𝑡
𝑙
𝑒
(
"
업데이트
"
)
.
𝑠
𝑒
𝑡
𝑀
𝑒
𝑠
𝑠
𝑎
𝑔
𝑒
(
"
새버전
𝑣
current)").setPositiveButton("확인",null).show()else−>AlertDialog.Builder(this).setTitle("업데이트").setMessage("새버전vremote 이(가) 있습니다.\n현재 v$current")
.setPositiveButton("확인", null).show()
}
}
}.start()
}
}
