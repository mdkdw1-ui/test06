package com.dsa.test06

import android.app.DatePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import org.json.JSONArray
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
    // 상태 필터: pending(미수령·기본) / received(구매·수령) / canceled(취소 등) / all(전체)
    private var statusFilter = "pending"
    private var storeFilter = ""      // ""=전체, 현대/신세계/롯데/신라아이파크/신라
    private var channelFilter = ""    // ""=전체, 온라인/오프라인/출국장/입국장
    private var departureFilter = ""  // 출국일+편명 그룹 키
    private val syncUiHandler = Handler(Looper.getMainLooper())
    private val syncUiRunnable = object : Runnable {
        override fun run() {
            updateSyncUi()
            if (AutoSync.isRunning()) syncUiHandler.postDelayed(this, 800)
        }
    }

    // 5대 면세점 바로가기: (저장에 쓰는 면세점 이름, 버튼 표시, 로그인 주소)
    private val storeShortcuts = listOf(
        Triple("현대면세점", "현대면세점", "https://www.hddfs.com"),
        Triple("신세계면세점", "신세계면세점", "https://www.ssgdfs.com"),
        Triple("롯데면세점", "롯데면세점", "https://kor.lottedfs.com"),
        Triple("신라아이파크면세점", "신라아이파크", "https://www.shillaipark.com/estore/kr/ko"),
        Triple("신라면세점", "신라면세점", "https://www.shilladfs.com")
    )

    // 고객센터 전화: (표시 이름, 번호, 운영시간)
    private val phoneLinks = listOf(
        Triple("현대면세점", "1811-6688", "09:30~18:30"),
        Triple("신세계면세점", "1661-8778", "09:00~18:00"),
        Triple("롯데면세점", "1688-3000", "09:00~18:00"),
        Triple("신라아이파크", "1688-8800", "09:00~19:30"),
        Triple("신라면세점", "1688-1110", "09:00~18:00")
    )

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
                ImportParser.sanitizeStored(loaded)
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
        if (::adapter.isInitialized) {
            profiles = Profiles.load(this)
            purchases = PurchaseStore.load(this)
            buildPersonChips()
            refresh()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    /** Android 15 edge-to-edge에서 상태바·내비게이션바에 내용이 가리지 않게 inset을 패딩으로 적용 */
    private fun applyWindowInsets() {
        val root = findViewById<View>(R.id.rootLayout)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            insets
        }
        ViewCompat.requestApplyInsets(root)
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
        val labels = storeShortcuts.map { (storeName, label, _) ->
            label + if (PersonSessions.hasSession(this, profile.id, storeName)) "  (로그인 저장됨)" else ""
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle(person + " 님 면세점 로그인해서 가져오기")
            .setItems(labels) { _, i ->
                val (storeName, _, url) = storeShortcuts[i]
                launchStoreLogin(storeName, url, person, profile.id)
            }.setNegativeButton("취소", null).show()
    }

    private fun openStoreLogin(store: String, url: String) {
        if (selectedPerson == "전체") {
            AlertDialog.Builder(this).setTitle("누구 계정으로 로그인할까요?")
                .setItems(profiles.toTypedArray()) { _, i ->
                    selectedPerson = profiles[i]; Profiles.setSelected(this, selectedPerson)
                    buildPersonChips(); refresh()
                    launchStoreLogin(store, url, selectedPerson)
                }.setNegativeButton("취소", null).show()
        } else launchStoreLogin(store, url, selectedPerson)
    }

    private fun launchStoreLogin(store: String, url: String, person: String, personId: String? = null) {
        val pid = personId ?: Profiles.profileForName(this, person).id
        startActivity(Intent(this, StoreLoginActivity::class.java)
            .putExtra("store", store).putExtra("url", url)
            .putExtra("person", person).putExtra("personId", pid))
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
        applyWindowInsets()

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
                    statusFilter = if (statusFilter == "pending") "received" else "pending"
                    refresh(); true
                }
                R.id.action_diag -> { showDiagnostics(); true }
                R.id.action_oracle -> { showOracleSettings(); true }
                R.id.action_remind_test -> { PickupReminder.checkAndNotify(this, force = true); toast("D-3 알림을 확인했습니다"); true }
                R.id.action_update -> { checkUpdate(); true }
                else -> false
            }
        }

        // 하단 카드: 실시간 동기화 + 영수증 스캔
        findViewById<MaterialButton>(R.id.loginButton).setOnClickListener { runManualSync() }
        findViewById<MaterialButton>(R.id.scanButton).setOnClickListener { showScanChoice() }
        findViewById<TextView>(R.id.syncStatus).setOnClickListener { showDiagnostics() }
        findViewById<SwipeRefreshLayout>(R.id.swipeRefresh).setOnRefreshListener { runManualSync() }

        // 히어로 3칸 상태 타일 탭 → 해당 상태 필터
        findViewById<View>(R.id.tilePending).setOnClickListener { setStatusFilter("pending") }
        findViewById<View>(R.id.tileReceived).setOnClickListener { setStatusFilter("received") }
        findViewById<View>(R.id.tileCanceled).setOnClickListener { setStatusFilter("canceled") }

        findViewById<TextView>(R.id.channelButton).setOnClickListener { showChannelMenu() }
        findViewById<TextView>(R.id.sortButton).setOnClickListener { showSortMenu() }

        buildBottomCard()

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
            onLongClick = { confirmDelete(it) },
            onToggleCheck = { toggleCheck(it) }
        )
        val recycler = findViewById<RecyclerView>(R.id.recycler)
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        findViewById<MaterialButton>(R.id.fab).setOnClickListener {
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

    private fun setStatusFilter(v: String) {
        statusFilter = v
        refresh()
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
                    departureFilter = ""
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

    private fun statusMatch(p: Purchase): Boolean = when (statusFilter) {
        "pending" -> PurchaseStats.bucketOf(p) == PurchaseStats.BUCKET_PENDING
        "received" -> PurchaseStats.bucketOf(p) == PurchaseStats.BUCKET_RECEIVED
        "canceled" -> PurchaseStats.bucketOf(p) == PurchaseStats.BUCKET_CANCELED
        else -> true
    }

    private fun filteredSorted(): List<Purchase> {
        val list = purchases.filter { p ->
            statusMatch(p) && channelMatches(channelFilter, p.channel) &&
                (selectedPerson == "전체" || p.person == selectedPerson) &&
                (storeFilter.isBlank() || PurchaseStats.storeKeyOf(p.store) == storeFilter) &&
                (departureFilter.isBlank() || PurchaseStats.departureKey(p) == departureFilter) &&
                (query.isEmpty() ||
                    listOf(p.name, p.brand, p.option, p.store, p.channel, p.status, p.orderNo,
                        p.flightNo, p.voucherNo, p.location, p.memo)
                        .any { it.lowercase().contains(query) } ||
                    PurchaseStats.storeLabel(PurchaseStats.storeKeyOf(p.store)).lowercase().contains(query))
        }
        val today = LocalDate.now().toString()
        return when (sortMode) {
            1 -> list.sortedByDescending { it.purchaseDate }
            2 -> list.sortedByDescending { it.priceUsd }
            else -> list.sortedWith(compareBy(
                { p ->
                    when {
                        p.pickupDate.isBlank() -> 3
                        p.pickupDate == today -> 0
                        p.pickupDate > today -> 1
                        else -> 2
                    }
                },
                { it.pickupDate }, { it.flightNo }
            ))
        }
    }

    private fun refresh() {
        val rate = RateRepo.rate
        val mineAll = if (selectedPerson == "전체") purchases else purchases.filter { it.person == selectedPerson }
        val pending = mineAll.filter { PurchaseStats.bucketOf(it) == PurchaseStats.BUCKET_PENDING }
        val received = mineAll.filter { PurchaseStats.bucketOf(it) == PurchaseStats.BUCKET_RECEIVED }
        val canceled = mineAll.filter { PurchaseStats.bucketOf(it) == PurchaseStats.BUCKET_CANCELED }
        if (departureFilter.isNotBlank() && pending.none { PurchaseStats.departureKey(it) == departureFilter }) {
            departureFilter = ""
        }

        // ---- ① 히어로 요약 카드 ----
        val pendingUsd = PurchaseStats.sumUsd(pending)
        val pendingKrw = PurchaseStats.sumKrw(pending, rate)
        findViewById<TextView>(R.id.personLabel).text =
            (if (selectedPerson == "전체") "전체" else selectedPerson) + " 미수령 예정 합계"

        val ddayBadge = findViewById<TextView>(R.id.ddayBadge)
        val near = PurchaseStats.nearestDeparture(pending)
        if (near == null) {
            ddayBadge.visibility = View.GONE
        } else {
            ddayBadge.visibility = View.VISIBLE
            ddayBadge.text = if (near.second == 0L) "출국 D-DAY" else "출국 D-" + near.second
        }

        findViewById<TextView>(R.id.totalUsd).text = PurchaseStats.formatUsd(pendingUsd)
        findViewById<TextView>(R.id.totalKrw).text =
            PurchaseStats.formatKrw(pendingKrw) + " · " + pending.size + "건"

        val pct = PurchaseStats.limitPercent(pendingUsd)
        val limitProgress = findViewById<LinearProgressIndicator>(R.id.limitProgress)
        limitProgress.max = 100
        limitProgress.setProgressCompat(pct.coerceIn(0, 100), false)
        val remain = PurchaseStats.remainingUsd(pendingUsd)
        val over = pendingUsd > PurchaseStats.LIMIT_USD
        val warn = pendingUsd >= PurchaseStats.LIMIT_USD * PurchaseStats.WARN_RATIO
        limitProgress.setIndicatorColor(Color.parseColor(
            when { over -> "#F87171"; warn -> "#FBBF24"; else -> "#E8C57A" }
        ))
        findViewById<TextView>(R.id.limitCaption).text =
            PurchaseStats.formatUsd(pendingUsd) + " / $800 (" + pct + "%)"
        findViewById<TextView>(R.id.limitHint).apply {
            if (remain >= 0) {
                text = PurchaseStats.formatUsd(remain) + " 여유"
                setTextColor(Color.parseColor(if (warn) "#FBBF24" else "#4ADE80"))
            } else {
                text = "한도 " + PurchaseStats.formatUsd(-remain) + " 초과"
                setTextColor(Color.parseColor("#F87171"))
            }
        }

        findViewById<TextView>(R.id.tilePendingCount).text = pending.size.toString()
        findViewById<TextView>(R.id.tileReceivedCount).text = received.size.toString()
        findViewById<TextView>(R.id.tileCanceledCount).text = canceled.size.toString()
        findViewById<View>(R.id.tilePending).isSelected = statusFilter == "pending"
        findViewById<View>(R.id.tileReceived).isSelected = statusFilter == "received"
        findViewById<View>(R.id.tileCanceled).isSelected = statusFilter == "canceled"

        val allUsd = mineAll.sumOf { it.priceUsd }
        val perPerson = profiles.joinToString(" · ") { n ->
            n + " " + PurchaseStats.formatUsd(purchases.filter { it.person == n }.sumOf { it.priceUsd })
        }
        val onlineCount = mineAll.count { it.channel == "온라인" }
        val offlineCount = mineAll.count { it.channel == "오프라인" }
        val offArrCount = mineAll.count { it.channel == "오프라인 입국장" }
        val depCount = mineAll.count { it.channel == "출국장" }
        val arrCount = mineAll.count { it.channel == "입국장" }
        findViewById<TextView>(R.id.allTotal).text = buildString {
            append("전체 ").append(PurchaseStats.formatUsd(allUsd))
            if (perPerson.isNotBlank()) append(" (").append(perPerson).append(")")
            append(" · 온라인 ").append(onlineCount).append(" · 오프라인 ").append(offlineCount)
            if (offArrCount > 0) append(" · 오프라인 입국장 ").append(offArrCount)
            if (depCount > 0) append(" · 출국장 ").append(depCount)
            if (arrCount > 0) append(" · 입국장 ").append(arrCount)
        }
        findViewById<TextView>(R.id.rateText).text =
            "1 USD = " + NumberFormat.getNumberInstance(Locale.KOREA).format(rate.toLong()) + " KRW"

        // ---- ② 출국일별 면세한도 카드 ----
        populateDepartureCards(pending, rate)

        // ---- ③ 필터 칩 (건수 포함) ----
        val storeBase = mineAll.filter { statusMatch(it) }
        val statusBase = mineAll.filter { storeFilter.isBlank() || PurchaseStats.storeKeyOf(it.store) == storeFilter }
        buildFilterChips(storeBase, statusBase)

        // ---- ④ 목록 ----
        val sorted = filteredSorted()
        adapter.submit(buildRows(sorted))
        findViewById<TextView>(R.id.listCountText).text = sorted.size.toString() + "건"
        val empty = findViewById<TextView>(R.id.emptyText)
        empty.visibility = if (sorted.isEmpty()) View.VISIBLE else View.GONE
        empty.text = when {
            purchases.isEmpty() -> "아직 등록된 면세품이 없습니다\n🔐 면세점 로그인 또는 + 로 추가해 보세요"
            else -> "조건에 맞는 면세품이 없습니다\n검색어나 필터를 바꿔 보세요"
        }
        updateChannelSortButtons()
        try {
            findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar).menu
                .findItem(R.id.action_received)?.title =
                if (statusFilter == "pending") "수령완료 보기" else "미수령 보기"
        } catch (e: Exception) { }
        updateSyncUi()
    }

    private fun buildFilterChips(storeBase: List<Purchase>, statusBase: List<Purchase>) {
        val sg = findViewById<ChipGroup>(R.id.storeGroup)
        sg.removeAllViews()
        fun addChip(group: ChipGroup, text: String, checked: Boolean, onClick: () -> Unit) {
            val chip = Chip(this, null, R.style.Chip_Text)
            chip.text = text
            chip.isCheckable = true
            chip.isChecked = checked
            chip.setOnClickListener { onClick() }
            group.addView(chip)
        }
        addChip(sg, "전체 " + storeBase.size, storeFilter.isBlank()) { storeFilter = ""; refresh() }
        for (key in PurchaseStats.storeFilters) {
            val n = storeBase.count { PurchaseStats.storeKeyOf(it.store) == key }
            addChip(sg, key + " " + n, storeFilter == key) {
                storeFilter = if (storeFilter == key) "" else key
                refresh()
            }
        }

        val stg = findViewById<ChipGroup>(R.id.statusGroup)
        stg.removeAllViews()
        val nPending = statusBase.count { PurchaseStats.bucketOf(it) == PurchaseStats.BUCKET_PENDING }
        val nReceived = statusBase.count { PurchaseStats.bucketOf(it) == PurchaseStats.BUCKET_RECEIVED }
        val nCanceled = statusBase.count { PurchaseStats.bucketOf(it) == PurchaseStats.BUCKET_CANCELED }
        addChip(stg, "전체 " + statusBase.size, statusFilter == "all") { setStatusFilter("all") }
        addChip(stg, "미수령 " + nPending, statusFilter == "pending") { setStatusFilter("pending") }
        addChip(stg, "수령완료 " + nReceived, statusFilter == "received") { setStatusFilter("received") }
        addChip(stg, "취소 등 " + nCanceled, statusFilter == "canceled") { setStatusFilter("canceled") }
    }

    private fun populateDepartureCards(pending: List<Purchase>, rate: Double) {
        val box = findViewById<LinearLayout>(R.id.dateCards)
        val title = findViewById<TextView>(R.id.departureTitle)
        box.removeAllViews()
        val groups = PurchaseStats.departureGroups(pending)
        if (groups.isEmpty()) {
            title.visibility = View.GONE
            box.visibility = View.GONE
            return
        }
        title.visibility = View.VISIBLE
        box.visibility = View.VISIBLE
        val today = LocalDate.now()
        for (g in groups) {
            val card = LayoutInflater.from(this).inflate(R.layout.item_departure_card, box, false)
            val inner = card.findViewById<View>(R.id.depInner)
            val days = PurchaseStats.daysUntil(g.date, today)
            val key = PurchaseStats.limitKey(g.totalUsd, days)
            val label = PurchaseStats.limitLabel(g.totalUsd, days)
            val badgeColor = when (key) {
                "past" -> "#A9B8D0"; "over" -> "#F87171"; "warn" -> "#FBBF24"; else -> "#6EE7B7"
            }
            val badgeBg = when (key) {
                "past" -> R.drawable.bg_pill_past; "over" -> R.drawable.bg_pill_over
                "warn" -> R.drawable.bg_pill_warn; else -> R.drawable.bg_pill_ok
            }
            val barColor = when (key) {
                "past" -> "#7C8DA8"; "over" -> "#F87171"; "warn" -> "#FBBF24"; else -> "#E8C57A"
            }
            card.findViewById<TextView>(R.id.depTitle).text = buildString {
                append(if (g.date.isBlank()) "출국일 미정" else PurchaseStats.shortDate(g.date))
                if (g.flight.isNotBlank()) append(" · ").append(g.flight)
            }
            card.findViewById<TextView>(R.id.depBadge).apply {
                text = label
                setBackgroundResource(badgeBg)
                setTextColor(Color.parseColor(badgeColor))
            }
            card.findViewById<TextView>(R.id.depAmount).text = PurchaseStats.formatUsd(g.totalUsd)
            val prog = card.findViewById<LinearProgressIndicator>(R.id.depProgress)
            val pct = PurchaseStats.limitPercent(g.totalUsd)
            prog.max = 100
            prog.progress = pct.coerceIn(0, 100)
            prog.setIndicatorColor(Color.parseColor(barColor))
            card.findViewById<TextView>(R.id.depKrw).text =
                PurchaseStats.formatKrw(PurchaseStats.sumKrw(g.items, rate)) + " · " + g.count + "건"
            val remain = PurchaseStats.remainingUsd(g.totalUsd)
            card.findViewById<TextView>(R.id.depLimit).text =
                pct.toString() + "% · " + if (remain >= 0) PurchaseStats.formatUsd(remain) + " 여유"
                else "한도 " + PurchaseStats.formatUsd(-remain) + " 초과"
            inner.isSelected = departureFilter == g.key
            inner.setOnClickListener {
                departureFilter = if (departureFilter == g.key) "" else {
                    statusFilter = "pending"; g.key
                }
                refresh()
            }
            box.addView(card)
        }
    }

    private fun buildRows(sorted: List<Purchase>): List<Row> {
        val rows = mutableListOf<Row>()
        if (sorted.isEmpty()) return rows
        when (sortMode) {
            0 -> {
                val today = LocalDate.now()
                val groups = sorted.groupBy { PurchaseStats.departureKey(it) }.entries
                    .sortedWith(compareBy(
                        { it.key.substringBefore("|").isBlank() },
                        { it.key.substringBefore("|") },
                        { it.key.substringAfter("|") }
                    ))
                for ((_, items) in groups) {
                    val p0 = items[0]
                    val date = p0.pickupDate.trim()
                    val d = PurchaseStats.daysUntil(date, today)
                    val dText = when {
                        d == null -> ""
                        d == 0L -> " · D-DAY"
                        d > 0 -> " · D-" + d
                        else -> " · 출국 지남"
                    }
                    val head = buildString {
                        append(if (date.isBlank()) "출국일 미정" else date)
                        if (p0.flightNo.isNotBlank()) append(" · ").append(p0.flightNo)
                        append(dText)
                        val stores = items.map { it.store }.filter { it.isNotBlank() }.distinct()
                        if (stores.size == 1) append(" · ").append(stores[0])
                        val buckets = items.map { PurchaseStats.bucketOf(it) }.distinct()
                        if (buckets.size == 1) append(" · ").append(PurchaseStats.bucketLabel(buckets[0]))
                        append(" · ").append(items.size).append("건")
                    }
                    rows.add(Row.Header(head))
                    items.forEach { rows.add(Row.Item(it)) }
                }
            }
            1 -> {
                sorted.groupBy { it.purchaseDate.ifBlank { "구매일 미정" } }.entries
                    .sortedByDescending { it.key }
                    .forEach { (date, items) ->
                        rows.add(Row.Header("구매 " + date + " · " + items.size + "건"))
                        items.forEach { rows.add(Row.Item(it)) }
                    }
            }
            else -> sorted.forEach { rows.add(Row.Item(it)) }
        }
        return rows
    }

    private fun updateChannelSortButtons() {
        findViewById<TextView>(R.id.channelButton).text =
            "구분 · " + channelFilter.ifBlank { "전체" } + " ▾"
        findViewById<TextView>(R.id.sortButton).text =
            "정렬 · " + when (sortMode) { 1 -> "구매일순"; 2 -> "금액순"; else -> "수령일순" } + " ▾"
    }

    private fun showChannelMenu() {
        val popup = PopupMenu(this, findViewById(R.id.channelButton))
        val opts = listOf("" to "전체", "온라인" to "온라인", "오프라인" to "오프라인",
            "출국장" to "출국장", "입국장" to "입국장")
        opts.forEachIndexed { i, (_, label) -> popup.menu.add(0, i, i, label) }
        popup.setOnMenuItemClickListener { item ->
            channelFilter = opts[item.itemId].first
            departureFilter = ""
            updateChannelSortButtons()
            refresh()
            true
        }
        popup.show()
    }

    private fun showSortMenu() {
        val popup = PopupMenu(this, findViewById(R.id.sortButton))
        val opts = listOf("수령일순", "구매일순", "금액순")
        opts.forEachIndexed { i, label -> popup.menu.add(0, i, i, label) }
        popup.setOnMenuItemClickListener { item ->
            sortMode = item.itemId
            updateChannelSortButtons()
            refresh()
            true
        }
        popup.show()
    }

    private fun buildBottomCard() {
        val storeBox = findViewById<LinearLayout>(R.id.storeLinks)
        val cells = storeShortcuts.map { (storeName, label, url) -> storeCell(storeName, label, url) }
        addGridRows(storeBox, cells)
        val phoneBox = findViewById<LinearLayout>(R.id.phoneLinks)
        val phones = phoneLinks.map { (name, number, hours) -> phoneCell(name, number, hours) }
        addGridRows(phoneBox, phones)
    }

    private fun addGridRows(container: LinearLayout, cells: List<View>) {
        container.removeAllViews()
        val gap = dp(8)
        var i = 0
        while (i < cells.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = gap }
            }
            for (c in 0 until 2) {
                if (c > 0) row.addView(View(this), LinearLayout.LayoutParams(gap, 1))
                val idx = i + c
                if (idx < cells.size) {
                    val v = cells[idx]
                    v.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    row.addView(v)
                } else {
                    row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                }
            }
            container.addView(row)
            i += 2
        }
    }

    private fun storeCell(storeName: String, label: String, url: String): View =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#F6DC9E"))
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setBackgroundResource(R.drawable.bg_grid_cell)
            isClickable = true
            isFocusable = true
            minHeight = dp(52)
            setPadding(dp(6), dp(12), dp(6), dp(12))
            setOnClickListener { openStoreLogin(storeName, url) }
        }

    private fun phoneCell(label: String, number: String, hours: String): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_grid_cell)
            isClickable = true
            isFocusable = true
            minimumHeight = dp(64)
            setPadding(dp(6), dp(9), dp(6), dp(9))
            setOnClickListener { dial(number) }
        }
        box.addView(TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#A9B8D0"))
            textSize = 10.5f
        })
        box.addView(TextView(this).apply {
            text = number
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#F6DC9E"))
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
        })
        box.addView(TextView(this).apply {
            text = hours
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#7C8DA8"))
            textSize = 9.5f
        })
        return box
    }

    private fun dial(number: String) {
        try {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number.replace("-", ""))))
        } catch (e: Exception) { toast("전화 앱을 열 수 없습니다") }
    }

    /** 원형 체크 탭: 미수령 ↔ 수령완료 토글. 사용자가 직접 바꾼 상태라 서버 동기화로 덮지 않는다. */
    private fun toggleCheck(p: Purchase) {
        val wasPending = p.isPendingPickup()
        p.status = if (wasPending) "수령완료" else "주문완료"
        p.manualStatus = true
        saveAndRefresh()
        toast(if (wasPending) "수령완료로 표시했습니다" else "미수령으로 되돌렸습니다")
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

        view.findViewById<TextView>(R.id.quickOrdered).setOnClickListener { editStatus.setText("주문완료") }
        view.findViewById<TextView>(R.id.quickReceived).setOnClickListener { editStatus.setText("수령완료") }
        view.findViewById<TextView>(R.id.quickCanceled).setOnClickListener { editStatus.setText("취소완료") }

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
            .setTitle(if (existing == null) "면세품 기록 추가" else "면세품 수정")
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
                val oldStatus = existing?.status ?: ""
                p.status = editStatus.text.toString().trim()
                p.departureTime = editDepartureTime.text.toString().trim()
                p.imageUrl = editImageUrl.text.toString().trim()
                p.voucherNo = editVoucher.text.toString().trim()
                if (existing == null) {
                    p.person = currentPerson()
                    // 직접 적은 상태(주문완료가 아닌 값)는 수동 변경으로 표시해 동기화에 덮이지 않게 한다
                    p.manualStatus = p.status.isNotBlank() && p.status != "주문완료"
                    purchases.add(p)
                } else if (p.status != oldStatus) {
                    p.manualStatus = p.status.isNotBlank()
                }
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
        val names = phoneLinks.map { it.first + "  " + it.second + " (" + it.third + ")" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("면세점 고객센터")
            .setItems(names) { _, i -> dial(phoneLinks[i].second) }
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
