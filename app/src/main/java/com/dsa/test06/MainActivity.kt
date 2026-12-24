package com.dsa.test06

import android.app.DatePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import org.json.JSONArray
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

class MainActivity : AppCompatActivity() {

    private var purchases: MutableList<Purchase> = mutableListOf()
    private lateinit var adapter: PurchaseAdapter
    private var sortMode = 0 // 0 수령일, 1 구매일, 2 금액
    private var query = ""
    private var profiles: MutableList<String> = mutableListOf()
    private var selectedPerson = ""
    // 상태 필터: pending(수령대기·기본) / soon(D-3 임박) / all(전체) / received(수령완료)
    private var statusFilter = "pending"
    private var channelFilter = "" // ""=전체, 온라인/오프라인/출국장/입국장
    private var bindingChips = false
    private val syncUiHandler = Handler(Looper.getMainLooper())
    private val syncUiRunnable = object : Runnable {
        override fun run() {
            updateSyncUi()
            if (AutoSync.isRunning()) syncUiHandler.postDelayed(this, 800)
        }
    }

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                val arr = JSONArray()
                purchases.forEach { arr.put(it.toJson()) }
                contentResolver.openOutputStream(uri)?.use { it.write(arr.toString().toByteArray()) }
                toast("내보내기 완료")
            } catch (e: Exception) {
                toast("내보내기 실패")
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
                purchases = loaded
                saveAndRefresh()
                toast("가져오기 완료: " + loaded.size + "건")
            } catch (e: Exception) {
                toast("가져오기 실패")
            }
        }
    }

    private val cameraLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bmp -> if (bmp != null) runOcr(bmp) }

    private val galleryLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            try {
                val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                if (bmp != null) runOcr(bmp) else toast("이미지를 열지 못했습니다")
            } catch (e: Exception) { toast("이미지를 열지 못했습니다") }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized) { profiles = Profiles.load(this); purchases = PurchaseStore.load(this); buildPersonChips(); refresh() }
    }

    private fun runOcr(bmp: Bitmap) {
        toast("영수증 읽는 중...")
        val recognizer = TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        recognizer.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { result ->
                val items = ImportParser.parse(result.text, channelHint = "오프라인")
                if (items.isEmpty()) {
                    AlertDialog.Builder(this).setTitle("영수증 스캔")
                        .setMessage("구매 내역을 찾지 못했습니다. 금액($)이 보이게 다시 찍어 주세요.")
                        .setPositiveButton("확인", null).show()
                } else showImportSelect(items)
            }
            .addOnFailureListener { toast("영수증 인식 실패") }
    }

    private fun showImportSelect(items: List<Purchase>) {
        val labels = items.map {
            val dup = purchases.any { e -> e.orderNo.isNotBlank() && e.orderNo == it.orderNo && e.name == it.name }
            (if (dup) "[이미 있음] " else "") + it.detailLabel() +
                if (it.store.isNotBlank()) " · " + it.store else ""
        }.toTypedArray()
        val checked = BooleanArray(items.size) { i ->
            purchases.none { e -> e.orderNo.isNotBlank() && e.orderNo == items[i].orderNo && e.name == items[i].name }
        }
        AlertDialog.Builder(this).setTitle("추가할 구매 건 선택")
            .setMultiChoiceItems(labels, checked) { _, i, v -> checked[i] = v }
            .setPositiveButton("선택 추가") { _, _ ->
                val add = items.filterIndexed { i, _ -> checked[i] }
                add.forEach { it.person = currentPerson() }
                purchases.addAll(add); saveAndRefresh()
                toast(add.size.toString() + "건 추가했습니다")
            }
            .setNegativeButton("취소", null).show()
    }

    private fun showScanChoice() {
        AlertDialog.Builder(this).setTitle("영수증 스캔")
            .setItems(arrayOf("카메라로 찍기", "갤러리에서 선택")) { _, i ->
                if (i == 0) cameraLauncher.launch(null) else galleryLauncher.launch("image/*")
            }.setNegativeButton("취소", null).show()
    }

    private fun updateLoginButton() {
        try {
            findViewById<com.google.android.material.button.MaterialButton>(R.id.loginButton).text =
                if (selectedPerson == "전체") "🔐 면세점 로그인 (사람 선택 후 로그인)"
                else "🔐 " + selectedPerson + " 님 면세점 로그인"
        } catch (e: Exception) { }
    }

    private fun showLoginChoice() {
        // 전체 보기 중이면 누구 계정으로 로그인할지 먼저 고른다 (사람별 세션 분리)
        if (selectedPerson == "전체") {
            AlertDialog.Builder(this).setTitle("누구 계정으로 로그인할까요?")
                .setItems(profiles.toTypedArray()) { _, i ->
                    selectedPerson = profiles[i]; Profiles.setSelected(this, selectedPerson)
                    buildPersonChips(); refresh(); showStoreChoice()
                }.setNegativeButton("취소", null).show()
        } else showStoreChoice()
    }

    private fun showStoreChoice() {
        val person = currentPerson()
        val profile = Profiles.profileForName(this, person)
        val stores = listOf(
            "롯데면세점" to "https://kor.lottedfs.com",
            "신라면세점" to "https://www.shilladfs.com",
            "신세계면세점" to "https://www.ssgdfs.com",
            "현대면세점" to "https://www.hddfs.com"
        )
        val labels = stores.map {
            it.first + if (PersonSessions.hasSession(this, profile.id, it.first)) "  (로그인 저장됨)" else ""
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle(person + " 님 면세점 로그인해서 가져오기")
            .setItems(labels) { _, i ->
                startActivity(Intent(this, StoreLoginActivity::class.java)
                    .putExtra("store", stores[i].first).putExtra("url", stores[i].second)
                    .putExtra("person", person).putExtra("personId", profile.id))
            }.setNegativeButton("취소", null).show()
    }

    /** 인원 수 선택 + 각 사람 이름 입력·변경 + 추가/삭제 */
    private fun showPeopleSettings() {
        val working = Profiles.loadProfiles(this).toMutableList()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(48, 24, 48, 8)
        }
        val countLabel = TextView(this).apply { textSize = 16f }
        val rowsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val inputs = mutableListOf<Pair<Profile, EditText>>()

        fun rebuildRows() {
            rowsBox.removeAllViews(); inputs.clear()
            countLabel.text = "인원 수: " + working.size + "명"
            working.forEachIndexed { idx, profile ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val input = EditText(this).apply {
                    setText(profile.name); hint = "이름"; layoutParams =
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                inputs.add(profile to input)
                val del = Button(this).apply {
                    text = "삭제"; isEnabled = working.size > 1
                    setOnClickListener {
                        // 입력 중인 이름 먼저 반영
                        inputs.forEach { (pr, et) -> pr.name = et.text.toString().trim().ifBlank { pr.name } }
                        working.removeAt(idx); rebuildRows()
                    }
                }
                row.addView(input); row.addView(del); rowsBox.addView(row)
            }
        }
        val countRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val minus = Button(this).apply {
            text = "-"; setOnClickListener {
                if (working.size > 1) {
                    inputs.forEach { (pr, et) -> pr.name = et.text.toString().trim().ifBlank { pr.name } }
                    working.removeAt(working.lastIndex); rebuildRows()
                }
            }
        }
        val plus = Button(this).apply {
            text = "+"; setOnClickListener {
                if (working.size < 8) {
                    inputs.forEach { (pr, et) -> pr.name = et.text.toString().trim().ifBlank { pr.name } }
                    working.add(Profiles.newProfile("사람 " + (working.size + 1))); rebuildRows()
                }
            }
        }
        countRow.addView(countLabel); countRow.addView(minus); countRow.addView(plus)
        container.addView(countRow); container.addView(rowsBox)
        rebuildRows()

        AlertDialog.Builder(this).setTitle("인원·이름 설정").setView(container)
            .setPositiveButton("저장") { _, _ ->
                inputs.forEach { (pr, et) -> pr.name = et.text.toString().trim() }
                val names = working.map { it.name }
                when {
                    names.any { it.isBlank() } -> toast("이름을 모두 입력해 주세요")
                    names.any { it == "전체" } -> toast("'전체'는 이름으로 쓸 수 없습니다")
                    names.distinct().size != names.size -> toast("이름이 겹칩니다. 다르게 입력해 주세요")
                    else -> applyPeopleSettings(working)
                }
            }.setNegativeButton("취소", null).show()
    }

    private fun applyPeopleSettings(working: List<Profile>) {
        val before = Profiles.loadProfiles(this)
        val removed = before.filter { old -> working.none { it.id == old.id } }
        // 이름 변경 반영 (id 기준이라 로그인 세션은 유지)
        val renamed = before.associate { old ->
            old.name to (working.firstOrNull { it.id == old.id }?.name ?: old.name)
        }
        purchases.forEach { p ->
            val newName = renamed[p.person]
            if (newName != null) p.person = newName
            if (working.none { it.name == p.person }) p.person = working.first().name
        }
        removed.forEach { PersonSessions.clearPerson(this, it.id) }
        Profiles.saveProfiles(this, working)
        profiles = working.map { it.name }.toMutableList()
        if (selectedPerson != "전체" && selectedPerson !in profiles) {
            selectedPerson = profiles.first(); Profiles.setSelected(this, selectedPerson)
        }
        saveAndRefresh(); buildPersonChips()
        toast(profiles.size.toString() + "명으로 설정했습니다")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val toolbar = findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar)
        toolbar.inflateMenu(R.menu.main_menu)
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_scan -> { showScanChoice(); true }
                R.id.action_login -> { showLoginChoice(); true }
                R.id.action_people -> { showPeopleSettings(); true }
                R.id.action_phones -> { showPhones(); true }
                R.id.action_export -> { exportLauncher.launch("dutyfree-backup.json"); true }
                R.id.action_import -> { importLauncher.launch(arrayOf("application/json", "text/plain")); true }
                R.id.action_sync -> { runManualSync(); true }
                R.id.action_received -> {
                    statusFilter = if (statusFilter == "pending" || statusFilter == "soon") "all" else "pending"
                    syncStatusChip(); refresh(); true
                }
                R.id.action_diag -> { showDiagnostics(); true }
                R.id.action_oracle -> { showOracleSettings(); true }
                R.id.action_remind_test -> { PickupReminder.checkAndNotify(this, force = true); toast("D-3 알림을 확인했습니다"); true }
                R.id.action_update -> { checkUpdate(); true }
                else -> false
            }
        }

        findViewById<com.google.android.material.button.MaterialButton>(R.id.loginButton)
            .setOnClickListener { showLoginChoice() }
        findViewById<com.google.android.material.button.MaterialButton>(R.id.scanButton)
            .setOnClickListener { showScanChoice() }
        findViewById<TextView>(R.id.syncStatus).setOnClickListener { showDiagnostics() }
        findViewById<TextView>(R.id.refreshButton).setOnClickListener { runManualSync() }
        findViewById<SwipeRefreshLayout>(R.id.swipeRefresh).setOnRefreshListener { runManualSync() }
        findViewById<ChipGroup>(R.id.channelGroup).setOnCheckedStateChangeListener { _, ids ->
            if (bindingChips) return@setOnCheckedStateChangeListener
            channelFilter = when (ids.firstOrNull()) {
                R.id.chipChOnline -> "온라인"
                R.id.chipChOffline -> "오프라인"
                R.id.chipChDep -> "출국장"
                R.id.chipChArr -> "입국장"
                else -> ""
            }
            refresh()
        }
        findViewById<ChipGroup>(R.id.statusGroup).setOnCheckedStateChangeListener { _, ids ->
            if (bindingChips) return@setOnCheckedStateChangeListener
            statusFilter = when (ids.firstOrNull()) {
                R.id.chipStSoon -> "soon"
                R.id.chipStAll -> "all"
                R.id.chipStReceived -> "received"
                else -> "pending"
            }
            syncStatusChip(); refresh()
        }
        profiles = Profiles.load(this)
        selectedPerson = Profiles.selected(this)
        if (selectedPerson != "전체" && selectedPerson !in profiles) selectedPerson = profiles[0]
        purchases = PurchaseStore.load(this)
        var migrated = false
        purchases.forEach { if (it.person.isBlank()) { it.person = profiles[0]; migrated = true } }
        if (migrated) PurchaseStore.save(this, purchases)
        buildPersonChips()

        adapter = PurchaseAdapter(
            onClick = { showEditDialog(it) },
            onLongClick = { confirmDelete(it) }
        )
        val recycler = findViewById<RecyclerView>(R.id.recycler)
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        findViewById<FloatingActionButton>(R.id.fab).setOnClickListener {
            showEditDialog(null)
        }

        findViewById<EditText>(R.id.searchInput).addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim()?.lowercase() ?: ""
                refresh()
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        findViewById<ChipGroup>(R.id.sortGroup).setOnCheckedStateChangeListener { _, ids ->
            sortMode = when (ids.firstOrNull()) {
                R.id.chipPurchase -> 1
                R.id.chipAmount -> 2
                else -> 0
            }
            refresh()
        }

        RateRepo.fetch { refresh() }
        refresh()
        // 하루 1회 자동 동기화 예약 + 앱 실행 시 자동 확인 (수동 탭 불필요)
        AutoSync.scheduleDaily(this)
        PickupReminder.scheduleDaily(this)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        PickupReminder.checkAndNotify(this, force = false)
        AutoSync.syncOnLaunch(this) {
            purchases = PurchaseStore.load(this); PickupReminder.checkAndNotify(this, force = false); refresh()
        }
        syncStatusChip()
        startSyncPoll()
    }

    override fun onDestroy() {
        syncUiHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun startSyncPoll() {
        syncUiHandler.removeCallbacks(syncUiRunnable)
        syncUiHandler.post(syncUiRunnable)
    }

    private fun updateSyncUi() {
        try {
            findViewById<LinearProgressIndicator>(R.id.syncProgress).visibility =
                if (AutoSync.isRunning()) View.VISIBLE else View.GONE
            findViewById<TextView>(R.id.syncStatus).text = AutoSync.statusText(this)
        } catch (e: Exception) { }
    }

    private fun syncStatusChip() {
        bindingChips = true
        val id = when (statusFilter) {
            "soon" -> R.id.chipStSoon
            "all" -> R.id.chipStAll
            "received" -> R.id.chipStReceived
            else -> R.id.chipStPending
        }
        try { findViewById<ChipGroup>(R.id.statusGroup).check(id) } catch (e: Exception) { }
        bindingChips = false
        try {
            val show = !(statusFilter == "pending" || statusFilter == "soon")
            findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar).menu
                .findItem(R.id.action_received)?.title = if (show) "수령완료 숨기기" else "수령완료 보기"
        } catch (e: Exception) { }
    }

    private fun copyText(label: String, text: String) {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
            toast("클립보드에 복사했습니다")
        } catch (e: Exception) { toast("복사 실패") }
    }

    private fun showDiagnostics() {
        val report = AutoSync.lastReport(this).ifBlank { "아직 동기화 기록이 없습니다." }
        val diag = AutoSync.lastDiag(this)
        val full = "[동기화 결과]\n" + report + "\n\n[파싱 진단]\n" + diag
        AlertDialog.Builder(this)
            .setTitle("진단 로그")
            .setMessage(full)
            .setPositiveButton("닫기", null)
            .setNeutralButton("전체 복사") { _, _ -> copyText("면세점 진단 로그", full) }
            .show()
    }

    private fun currentPerson(): String =
        if (selectedPerson == "전체" || selectedPerson.isBlank()) profiles.firstOrNull() ?: "사람 1" else selectedPerson

    private fun buildPersonChips() {
        val group = findViewById<ChipGroup>(R.id.personGroup) ?: return
        group.removeAllViews()
        val names = listOf("전체") + profiles
        for (name in names) {
            val chip = Chip(this).apply {
                text = name; isCheckable = true; isChecked = name == selectedPerson
                setOnClickListener {
                    selectedPerson = name; Profiles.setSelected(this@MainActivity, name)
                    buildPersonChips(); refresh()
                }
                if (name != "전체") setOnLongClickListener { renamePerson(name); true }
            }
            group.addView(chip)
        }
        val add = Chip(this).apply { text = "+ 사람 추가"; setOnClickListener { addPerson() } }
        group.addView(add)
        val settings = Chip(this).apply { text = "인원·이름 설정"; setOnClickListener { showPeopleSettings() } }
        group.addView(settings)
    }

    private fun addPerson() {
        val input = EditText(this).apply { hint = "이름" }
        AlertDialog.Builder(this).setTitle("사람 추가").setView(input)
            .setPositiveButton("추가") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotBlank() && name !in profiles && name != "전체") {
                    profiles.add(name); Profiles.save(this, profiles)
                    selectedPerson = name; Profiles.setSelected(this, name)
                    buildPersonChips(); refresh()
                }
            }.setNegativeButton("취소", null).show()
    }

    private fun renamePerson(old: String) {
        val input = EditText(this).apply { setText(old) }
        AlertDialog.Builder(this).setTitle("이름 변경").setView(input)
            .setPositiveButton("변경") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotBlank() && name != "전체" && (name == old || name !in profiles)) {
                    profiles = profiles.map { if (it == old) name else it }.toMutableList()
                    Profiles.save(this, profiles)
                    purchases.forEach { if (it.person == old) it.person = name }
                    if (selectedPerson == old) { selectedPerson = name; Profiles.setSelected(this, name) }
                    saveAndRefresh(); buildPersonChips()
                }
            }.setNegativeButton("취소", null).show()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun saveAndRefresh() {
        PurchaseStore.save(this, purchases)
        PickupReminder.checkAndNotify(this, force = false)
        refresh()
    }

    /** 구분 필터 일치. 오프라인 입국장은 오프라인과 입국장 어느 쪽으로 걸러도 보인다. */
    private fun channelMatches(filter: String, channel: String): Boolean = when (filter) {
        "" -> true
        "오프라인" -> channel == "오프라인" || channel == "오프라인 입국장"
        "입국장" -> channel == "입국장" || channel == "오프라인 입국장"
        else -> channel == filter
    }

    private fun filteredSorted(): List<Purchase> {
        val list = purchases.filter { p ->
            val statusOk = when (statusFilter) {
                "pending" -> !p.isReceived()
                "soon" -> !p.isReceived() && (p.daysUntilPickup()?.let { it in 0L..3L } == true)
                "received" -> p.isReceived()
                else -> true
            }
            statusOk && channelMatches(channelFilter, p.channel) &&
                (selectedPerson == "전체" || p.person == selectedPerson) && (
                query.isEmpty() || listOf(p.name, p.brand, p.option, p.store, p.channel, p.status,
                    p.orderNo, p.flightNo, p.voucherNo, p.location)
                    .any { it.lowercase().contains(query) })
        }
        val today = LocalDate.now().toString()
        return when (sortMode) {
            1 -> list.sortedByDescending { it.purchaseDate }
            2 -> list.sortedByDescending { it.priceUsd }
            else -> list.sortedWith(compareBy(
                { if (it.pickupDate == today) 0 else if (it.pickupDate >= today) 1 else 2 },
                { it.pickupDate }
            ))
        }
    }

    private fun refresh() {
        updateLoginButton()
        val rate = RateRepo.rate
        val includeReceived = statusFilter == "all" || statusFilter == "received"
        val visible = if (includeReceived) purchases else purchases.filter { !it.isReceived() }
        val hiddenCount = purchases.count { it.isReceived() }
        val mineAll = if (selectedPerson == "전체") purchases else purchases.filter { it.person == selectedPerson }
        val mine = if (includeReceived) mineAll else mineAll.filter { !it.isReceived() }
        // 상단 합계·면세점카드는 구분 필터와 무관하게 사람 기준 전체를 보여준다
        val totalUsd = mine.sumOf { it.priceUsd }
        val totalKrw = mine.sumOf { if (it.priceKrw > 0) it.priceKrw else it.priceUsd * rate }
        findViewById<TextView>(R.id.personLabel).text =
            (if (selectedPerson == "전체") "전체" else selectedPerson) + " 합계 · " + mine.size + "건"
        val allUsd = visible.sumOf { it.priceUsd }
        val perPerson = profiles.joinToString(" · ") { n ->
            n + " $" + NumberFormat.getNumberInstance(Locale.US).format(visible.filter { it.person == n }.sumOf { it.priceUsd })
        }
        val onlineCount = mine.count { it.channel == "온라인" }
        val offlineCount = mine.count { it.channel == "오프라인" }
        val offArrCount = mine.count { it.channel == "오프라인 입국장" }
        val depCount = mine.count { it.channel == "출국장" }
        val arrCount = mine.count { it.channel == "입국장" }
        findViewById<TextView>(R.id.allTotal).text =
            "전체 합계 USD " + NumberFormat.getNumberInstance(Locale.US).format(allUsd) +
            "  (" + perPerson + ") · 온라인 " + onlineCount + "건 · 오프라인 " + offlineCount + "건" +
            (if (offArrCount > 0) " · 오프라인 입국장 " + offArrCount + "건" else "") +
            (if (depCount > 0) " · 출국장 " + depCount + "건" else "") +
            (if (arrCount > 0) " · 입국장 " + arrCount + "건" else "") +
            if (!includeReceived && hiddenCount > 0) " · 수령완료 " + hiddenCount + "건 숨김" else ""
        findViewById<TextView>(R.id.totalUsd).text =
            "USD " + NumberFormat.getNumberInstance(Locale.US).format(totalUsd)
        findViewById<TextView>(R.id.totalKrw).text =
            "₩ " + NumberFormat.getNumberInstance(Locale.KOREA).format(totalKrw.toLong())
        findViewById<TextView>(R.id.rateText).text =
            "1 USD = " + NumberFormat.getNumberInstance(Locale.KOREA).format(rate.toLong()) + " KRW"

        // 다음 출국 D-day 요약
        val upcoming = mine.filter { it.isPendingPickup() && it.pickupDate.isNotBlank() }
            .mapNotNull { p -> p.daysUntilPickup()?.takeIf { it >= 0 }?.let { p to it } }
            .minByOrNull { it.second }
        findViewById<TextView>(R.id.ddaySummary).text = if (upcoming == null) {
            "예정된 출국 없음"
        } else {
            val (p, d) = upcoming
            val dText = if (d == 0L) "오늘 출국 D-DAY" else "다음 출국 D-$d"
            val sameDay = mine.count { !it.isReceived() && it.pickupDate == p.pickupDate }
            dText + " · " + p.pickupDate + (if (p.flightNo.isNotBlank()) " " + p.flightNo else "") +
                " · " + sameDay + "건"
        }
        updateSyncUi()

        val cards = findViewById<LinearLayout>(R.id.storeCards)
        cards.removeAllViews()
        mine.groupBy { it.store.ifBlank { "미정" } }
            .entries.sortedByDescending { e -> e.value.sumOf { it.priceUsd } }
            .forEach { (store, items) ->
                val card = LayoutInflater.from(this).inflate(R.layout.item_summary_card, cards, false)
                card.findViewById<TextView>(R.id.cardStore).text = store
                card.findViewById<TextView>(R.id.cardAmount).text =
                    "USD " + NumberFormat.getNumberInstance(Locale.US).format(items.sumOf { it.priceUsd })
                val breakdown = items.groupBy { it.channel.ifBlank { "구분없음" } }
                    .entries.sortedByDescending { it.value.size }
                    .joinToString(" · ") { it.key + " " + it.value.size }
                card.findViewById<TextView>(R.id.cardBreakdown).text = breakdown
                card.findViewById<TextView>(R.id.cardCount).text = items.size.toString() + "건"
                card.setOnClickListener {
                    val rawCh = items.groupBy { it.channel }.maxByOrNull { it.value.size }?.key ?: ""
                    // 오프라인 입국장은 오프라인 칩(오프라인+오프라인 입국장)으로 묶어 보여준다
                    val ch = if (rawCh == "오프라인 입국장") "오프라인" else rawCh
                    channelFilter = if (channelFilter == ch) "" else ch
                    bindingChips = true
                    val chipId = when (channelFilter) {
                        "온라인" -> R.id.chipChOnline
                        "오프라인" -> R.id.chipChOffline
                        "출국장" -> R.id.chipChDep
                        "입국장" -> R.id.chipChArr
                        else -> R.id.chipChAll
                    }
                    try { findViewById<ChipGroup>(R.id.channelGroup).check(chipId) } catch (e: Exception) { }
                    bindingChips = false
                    refresh()
                }
                cards.addView(card)
            }

        val sorted = filteredSorted()
        val rows = mutableListOf<Row>()
        if (sortMode == 0) {
            sorted.groupBy { it.pickupDate.ifBlank { "수령일 미정" } }
                .forEach { (date, items) ->
                    val d = try {
                        if (date.isBlank()) null else java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(date))
                    } catch (e: Exception) { null }
                    val dText = when {
                        d == null -> ""
                        d == 0L -> "  ·  D-DAY"
                        d > 0L -> "  ·  D-" + d
                        else -> "  ·  출국 지남"
                    }
                    rows.add(Row.Header(date + dText + "  ·  " + items.size + "건"))
                    items.forEach { rows.add(Row.Item(it)) }
                }
        } else {
            sorted.forEach { rows.add(Row.Item(it)) }
        }
        adapter.submit(rows)
        val empty = findViewById<TextView>(R.id.emptyText)
        empty.visibility = if (sorted.isEmpty()) View.VISIBLE else View.GONE
        empty.text = when {
            purchases.isEmpty() -> "아직 등록된 면세품이 없습니다\n🔐 로그인 가져오기 또는 + 로 추가해 보세요"
            else -> "조건에 맞는 면세품이 없습니다\n검색어나 필터를 바꿔 보세요"
        }
    }

    private fun showEditDialog(existing: Purchase?) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_edit_purchase, null)
        val editName = view.findViewById<EditText>(R.id.editName)
        val editStore = view.findViewById<EditText>(R.id.editStore)
        val editOrder = view.findViewById<EditText>(R.id.editOrder)
        val editQty = view.findViewById<EditText>(R.id.editQty)
        val editUsd = view.findViewById<EditText>(R.id.editUsd)
        val editKrw = view.findViewById<EditText>(R.id.editKrw)
        val editPickup = view.findViewById<EditText>(R.id.editPickup)
        val editPurchase = view.findViewById<EditText>(R.id.editPurchase)
        val editFlight = view.findViewById<EditText>(R.id.editFlight)
        val editLocation = view.findViewById<EditText>(R.id.editLocation)
        val editMemo = view.findViewById<EditText>(R.id.editMemo)
        val editBrand = view.findViewById<EditText>(R.id.editBrand)
        val editOption = view.findViewById<EditText>(R.id.editOption)
        val editChannel = view.findViewById<Spinner>(R.id.editChannel)
        val editListUsd = view.findViewById<EditText>(R.id.editListUsd)
        val editStatus = view.findViewById<EditText>(R.id.editStatus)
        val editDepartureTime = view.findViewById<EditText>(R.id.editDepartureTime)
        val editImageUrl = view.findViewById<EditText>(R.id.editImageUrl)
        val editVoucher = view.findViewById<EditText>(R.id.editVoucher)
        val channelOptions = listOf("구분 미정", "온라인", "오프라인", "출국장", "입국장", "오프라인 입국장")
        editChannel.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, channelOptions)

        if (existing != null) {
            editName.setText(existing.name)
            editStore.setText(existing.store)
            editOrder.setText(existing.orderNo)
            editQty.setText(existing.quantity.toString())
            editUsd.setText(if (existing.priceUsd > 0) existing.priceUsd.toString() else "")
            editKrw.setText(if (existing.priceKrw > 0) existing.priceKrw.toLong().toString() else "")
            editPickup.setText(existing.pickupDate)
            editPurchase.setText(existing.purchaseDate)
            editFlight.setText(existing.flightNo)
            editLocation.setText(existing.location)
            editMemo.setText(existing.memo)
            editBrand.setText(existing.brand)
            editOption.setText(existing.option)
            editChannel.setSelection(channelOptions.indexOf(existing.channel).coerceAtLeast(0))
            editListUsd.setText(if (existing.listPriceUsd > 0) existing.listPriceUsd.toString() else "")
            editStatus.setText(existing.status)
            editDepartureTime.setText(existing.departureTime)
            editImageUrl.setText(existing.imageUrl)
            editVoucher.setText(existing.voucherNo)
        } else {
            editQty.setText("1")
            editPurchase.setText(LocalDate.now().toString())
        }

        view.findViewById<Button>(R.id.btnPickup).setOnClickListener { pickDate(editPickup) }
        view.findViewById<Button>(R.id.btnPurchase).setOnClickListener { pickDate(editPurchase) }

        val builder = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "구매 추가" else "구매 수정")
            .setView(view)
            .setPositiveButton("저장") { _, _ ->
                val usd = editUsd.text.toString().toDoubleOrNull() ?: 0.0
                var krw = editKrw.text.toString().toDoubleOrNull() ?: 0.0
                if (krw == 0.0 && usd > 0) krw = usd * RateRepo.rate
                val p = existing ?: Purchase(id = UUID.randomUUID().toString())
                p.name = editName.text.toString().trim()
                p.store = editStore.text.toString().trim()
                p.orderNo = editOrder.text.toString().trim()
                p.quantity = editQty.text.toString().toIntOrNull() ?: 1
                p.priceUsd = usd
                p.priceKrw = krw
                p.pickupDate = editPickup.text.toString().trim()
                p.purchaseDate = editPurchase.text.toString().trim()
                p.flightNo = editFlight.text.toString().trim()
                p.location = editLocation.text.toString().trim()
                p.memo = editMemo.text.toString().trim()
                p.brand = editBrand.text.toString().trim()
                p.option = editOption.text.toString().trim()
                p.channel = channelOptions.getOrElse(editChannel.selectedItemPosition) { "" }
                    .takeIf { it != "구분 미정" } ?: ""
                p.listPriceUsd = editListUsd.text.toString().toDoubleOrNull() ?: 0.0
                p.status = editStatus.text.toString().trim()
                p.departureTime = editDepartureTime.text.toString().trim()
                p.imageUrl = editImageUrl.text.toString().trim()
                p.voucherNo = editVoucher.text.toString().trim()
                if (existing == null) { p.person = currentPerson(); purchases.add(p) }
                saveAndRefresh()
            }
            .setNegativeButton("취소", null)
        if (existing != null) {
            builder.setNeutralButton("삭제") { _, _ ->
                purchases.remove(existing)
                saveAndRefresh()
            }
        }
        builder.show()
    }

    private fun pickDate(target: EditText) {
        val cur = try {
            LocalDate.parse(target.text.toString().trim())
        } catch (e: Exception) {
            LocalDate.now()
        }
        DatePickerDialog(this, { _, y, m, d ->
            target.setText(String.format(Locale.US, "%04d-%02d-%02d", y, m + 1, d))
        }, cur.year, cur.monthValue - 1, cur.dayOfMonth).show()
    }

    private fun confirmDelete(p: Purchase) {
        AlertDialog.Builder(this)
            .setTitle("삭제")
            .setMessage(p.name.ifBlank { "(이름 없음)" } + " 항목을 삭제할까요?")
            .setPositiveButton("삭제") { _, _ ->
                purchases.remove(p)
                saveAndRefresh()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun showPhones() {
        val stores = listOf(
            "롯데면세점" to "1688-3000",
            "신라면세점" to "1688-1110",
            "신세계면세점" to "1661-8778",
            "현대면세점" to "1811-6688"
        )
        val names = stores.map { it.first + "  " + it.second }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("면세점 고객센터")
            .setItems(names) { _, i ->
                val num = stores[i].second.replace("-", "")
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + num)))
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun showOracleSettings() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(48, 24, 48, 8)
        }
        val info = TextView(this).apply {
            text = "비워두면 100% 로컬 저장만 사용합니다. 면세점 아이디/비밀번호는 저장하거나 전송하지 않습니다."
            textSize = 12f
        }
        val urlInput = EditText(this).apply {
            hint = "서버 주소 (https://...)"
            setText(OracleSync.getUrl(this@MainActivity))
        }
        val tokenInput = EditText(this).apply {
            hint = "ACCESS_TOKEN"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(OracleSync.getToken(this@MainActivity))
        }
        box.addView(info); box.addView(urlInput); box.addView(tokenInput)
        AlertDialog.Builder(this).setTitle("개인 Oracle 서버 동기화")
            .setView(box)
            .setPositiveButton("저장 후 업로드") { _, _ ->
                OracleSync.saveConfig(this, urlInput.text.toString(), tokenInput.text.toString())
                toast("Oracle 서버로 업로드 중...")
                OracleSync.push(this, Profiles.loadProfiles(this), purchases) { _, m -> toast(m) }
            }
            .setNeutralButton("서버에서 불러오기") { _, _ ->
                OracleSync.saveConfig(this, urlInput.text.toString(), tokenInput.text.toString())
                toast("Oracle 서버에서 불러오는 중...")
                OracleSync.pull(this) { ok, m, loaded ->
                    if (ok && loaded != null) { purchases = loaded.toMutableList(); saveAndRefresh() }
                    toast(m)
                }
            }
            .setNegativeButton("닫기") { _, _ ->
                OracleSync.saveConfig(this, urlInput.text.toString(), tokenInput.text.toString())
            }
            .show()
    }

    private fun runManualSync() {
        if (AutoSync.isRunning()) {
            toast("이미 동기화 중입니다")
            try { findViewById<SwipeRefreshLayout>(R.id.swipeRefresh).isRefreshing = false } catch (e: Exception) { }
            return
        }
        toast("저장된 로그인으로 면세점 확인 중...")
        updateSyncUi()
        AutoSync.syncAll(this) {
            try { findViewById<SwipeRefreshLayout>(R.id.swipeRefresh).isRefreshing = false } catch (e: Exception) { }
            purchases = PurchaseStore.load(this)
            PickupReminder.checkAndNotify(this, force = false)
            refresh()
            val report = AutoSync.lastReport(this).ifBlank { AutoSync.statusText(this) }
            AlertDialog.Builder(this)
                .setTitle("자동 동기화 결과")
                .setMessage(report)
                .setPositiveButton("확인", null)
                .setNeutralButton("진단 로그 복사") { _, _ ->
                    copyText("면세점 진단 로그", report + "\n\n" + AutoSync.lastDiag(this))
                }
                .show()
        }
        refresh()
    }

    private fun checkUpdate() {
        toast("업데이트 확인 중...")
        Thread {
            var remote: String? = null
            try {
                val url = URL("https://raw.githubusercontent.com/mdkdw1-ui/test06/main/app/build.gradle.kts")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                remote = Regex("versionName\\s*=\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1)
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
                        toast("업데이트 확인 실패 (네트워크 오류)")
                    remote == current ->
                        AlertDialog.Builder(this).setTitle("업데이트")
                            .setMessage("최신 버전입니다. (v" + current + ")")
                            .setPositiveButton("확인", null).show()
                    else ->
                        AlertDialog.Builder(this).setTitle("업데이트")
                            .setMessage("새 버전 v" + remote + " 이 있습니다. (현재 v" + current + ")")
                            .setPositiveButton("확인", null).show()
                }
            }
        }.start()
    }
}
