package com.dsa.test06

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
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
import androidx.work.WorkManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.snackbar.Snackbar
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import org.json.JSONArray
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future

class MainActivity : AppCompatActivity() {

    private var purchases: MutableList<Purchase> = mutableListOf()
    private lateinit var adapter: PurchaseAdapter
    private var sortMode = 0 // 0 수령일, 1 구매일, 2 금액, 3 최근 입력
    private var query = ""
    private var profiles: MutableList<String> = mutableListOf()
    private var selectedPerson = ""
    // 목록 모드: pending(미수령만·기본) / history(수령완료·취소 지난 내역 보기)
    private var statusFilter = "pending"
    private var storeFilter = ""      // ""=전체, 현대/신세계/롯데/신라아이파크/신라
    private var channelFilter = ""    // ""=전체, 온라인/오프라인/출국장/입국장
    private var departureFilter = ""  // 출국일+편명 그룹 키

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                val arr = JSONArray()
                purchases.forEach { arr.put(it.toJson()) }
                contentResolver.openOutputStream(uri)?.use { it.write(arr.toString().toByteArray()) }
                snack("내보내기 완료 — " + purchases.size + "건")
            } catch (e: Exception) {
                toast("내보내기 실패")
            }
        }
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) importBackup(uri)
    }

    /** v1.42: 표(스프레드시트)로 내보내기 — UTF-8 BOM CSV 파일로 저장. */
    private val csvExportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            try {
                val csv = PurchaseCsv.build(purchases)
                contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
                snack("CSV 내보내기 완료 — " + purchases.size + "건")
            } catch (e: Exception) {
                toast("CSV 내보내기 실패")
            }
        }
    }

    /** v1.36: 백업 가져오기 — 합치기(기본) / 덮어쓰기(되돌리기 가능) 선택. */
    private fun importBackup(uri: Uri) {
        val loaded = try {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            val arr = JSONArray(text)
            MutableList(arr.length()) { Purchase.fromJson(arr.getJSONObject(it)) }
        } catch (e: Exception) {
            toast("가져오기 실패 — 백업 파일을 읽지 못했습니다")
            return
        }
        if (loaded.isEmpty()) {
            toast("백업 파일에 면세품이 없습니다")
            return
        }
        ImportParser.sanitizeStored(loaded)
        AlertDialog.Builder(this).setTitle("백업 가져오기")
            .setMessage(loaded.size.toString() + "건을 찾았습니다.\n기존 기록과 합칠까요?")
            .setPositiveButton("합치기") { _, _ -> mergeBackup(loaded) }
            .setNeutralButton("덮어쓰기") { _, _ -> overwriteBackup(loaded) }
            .setNegativeButton("취소", null).show()
    }

    private fun mergeBackup(loaded: List<Purchase>) {
        val res = BackupMerge.merge(purchases, loaded)
        purchases = res.items.toMutableList()
        saveAndRefresh()
        toast("합치기 완료 — 추가 " + res.added + " · 갱신 " + res.updated + " · 중복 건너뜀 " + res.skipped)
    }

    private fun overwriteBackup(loaded: List<Purchase>) {
        val before = purchases.toMutableList()
        purchases = loaded.toMutableList()
        saveAndRefresh()
        snack("백업으로 복원했습니다 (" + loaded.size + "건)") {
            purchases = before
            saveAndRefresh()
        }
    }

    /** 스낵바. undo 가 있으면 '되돌리기' 버튼을 달아 준다. */
    private fun snack(message: String, undo: (() -> Unit)? = null) {
        val bar = Snackbar.make(
            findViewById(R.id.rootLayout), message,
            if (undo == null) Snackbar.LENGTH_SHORT else Snackbar.LENGTH_LONG
        )
        if (undo != null) bar.setAction("되돌리기") { undo() }
        bar.setActionTextColor(getColor(R.color.pink_bright))
        bar.setTextColor(getColor(R.color.text_primary))
        bar.show()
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
        // v1.38: "알 수 없는 앱 설치" 설정에서 돌아오면 대기 중인 업데이트 APK 설치 화면을 이어서 연다
        UpdateChecker.onReturnToApp(this)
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

    // ===================== 영수증으로 넣기 (사진 OCR · 텍스트 붙여넣기) =====================

    private fun runOcr(bmp: Bitmap) {
        toast("영수증 읽는 중...")
        val recognizer = TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
        recognizer.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { result ->
                parseReceiptText(result.text)
            }
            .addOnFailureListener { toast("영수증 인식 실패") }
    }

    private fun parseReceiptText(text: String) {
        val items = ImportParser.parse(text, channelHint = "오프라인")
        if (items.isNotEmpty()) {
            showImportSelect(items)
            return
        }
        // v1.37: 영수증 상품이 없어도 항공권·e티켓·교환권·예약 문자에서 출국 정보를 읽었으면 수기 폼에 채워 제안한다
        val info = FlightTextParser.extract(text, LocalDate.now())
        if (info.date.isNotBlank() || info.flight.isNotBlank() || info.time.isNotBlank() || info.terminalMemo().isNotBlank()) {
            toast("항공권 정보를 읽었습니다 — 출국 정보를 채워 드립니다")
            showQuickEntry(null, prefill = info)
            return
        }
        AlertDialog.Builder(this).setTitle("영수증에서 찾지 못했습니다")
            .setMessage("상품명과 금액이 보이게 다시 찍거나, 글자를 직접 붙여넣어 주세요.")
            .setPositiveButton("확인", null).show()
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
        AlertDialog.Builder(this).setTitle("추가할 면세품 선택")
            .setMultiChoiceItems(labels, checked) { _, i, v -> checked[i] = v }
            .setPositiveButton("선택 추가") { _, _ ->
                val add = items.filterIndexed { i, _ -> checked[i] }
                add.forEach { it.person = currentPerson() }
                purchases.addAll(add)
                saveAndRefresh()
                add.forEach { prefetchThumb(it) }
                add.forEach { rememberFlight(it) }
                toast(add.size.toString() + "건 추가했습니다")
            }
            .setNegativeButton("취소", null).show()
    }

    private fun showReceiptMenu() {
        AlertDialog.Builder(this).setTitle("🧾 영수증으로 넣기")
            .setItems(arrayOf("📷 카메라로 찍기", "🖼 갤러리에서 선택", "📋 텍스트 붙여넣기")) { _, i ->
                when (i) {
                    0 -> cameraLauncher.launch(null)
                    1 -> galleryLauncher.launch("image/*")
                    else -> showReceiptPasteDialog()
                }
            }.setNegativeButton("취소", null).show()
    }

    private fun showReceiptPasteDialog() {
        val edit = EditText(this).apply {
            hint = "영수증·주문내역 글자를 붙여넣으세요"
            minLines = 6
            maxLines = 12
            gravity = android.view.Gravity.TOP
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        // 클립보드에 글자가 있으면 바로 붙여 넣어 둔다
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            if (clip.isNotBlank() && clip.length <= 20000) edit.setText(clip)
        } catch (e: Exception) { }
        AlertDialog.Builder(this).setTitle("📋 텍스트 붙여넣기").setView(edit)
            .setPositiveButton("읽기") { _, _ ->
                val text = edit.text.toString()
                if (text.isBlank()) toast("붙여넣은 내용이 없습니다") else parseReceiptText(text)
            }
            .setNegativeButton("취소", null).show()
    }

    // ===================== 면세품 추가 선택 (딱 2가지) =====================

    private fun showAddChooser() {
        AlertDialog.Builder(this).setTitle("면세품 추가")
            .setItems(arrayOf("✏️ 직접 입력 (수기)", "🧾 영수증으로 넣기")) { _, i ->
                if (i == 0) showQuickEntry(null) else showReceiptMenu()
            }
            .setNegativeButton("취소", null).show()
    }

    // ===================== 인원·이름 설정 =====================

    /** 인원 수 선택 + 각 사람 이름 입력·변경 + 추가/삭제 */
    private fun showPeopleSettings() {
        val working = Profiles.loadProfiles(this).toMutableList()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(16), dp(20), dp(8))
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
        // 이름 변경 반영 (id 기준)
        val renamed = before.associate { old ->
            old.name to (working.firstOrNull { it.id == old.id }?.name ?: old.name)
        }
        purchases.forEach { p ->
            val newName = renamed[p.person]
            if (newName != null) p.person = newName
            if (working.none { it.name == p.person }) p.person = working.first().name
        }
        Profiles.saveProfiles(this, working)
        profiles = working.map { it.name }.toMutableList()
        if (selectedPerson != "전체" && selectedPerson !in profiles) {
            selectedPerson = profiles.first(); Profiles.setSelected(this, selectedPerson)
        }
        saveAndRefresh(); buildPersonChips()
        toast(profiles.size.toString() + "명으로 설정했습니다")
    }

    // ===================== 화면 생성 =====================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        applyWindowInsets()

        val toolbar = findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar)
        toolbar.inflateMenu(R.menu.main_menu)
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_manual -> { showQuickEntry(null); true }
                R.id.action_receipt -> { showReceiptMenu(); true }
                R.id.action_people -> { showPeopleSettings(); true }
                R.id.action_export -> { exportLauncher.launch(BackupMerge.exportFileName(LocalDate.now())); true }
                R.id.action_export_csv -> {
                    if (purchases.isEmpty()) toast("내보낼 면세품이 없습니다")
                    else csvExportLauncher.launch(PurchaseCsv.fileName(LocalDate.now()))
                    true
                }
                R.id.action_import -> { importLauncher.launch(arrayOf("application/json", "text/plain")); true }
                R.id.action_received -> {
                    statusFilter = if (statusFilter == "pending") "history" else "pending"
                    departureFilter = ""
                    refresh(); true
                }
                R.id.action_share -> { shareChecklist(); true }
                R.id.action_oracle -> { showOracleSettings(); true }
                R.id.action_remind_test -> { PickupReminder.checkAndNotify(this, force = true); toast("D-3 알림을 확인했습니다"); true }
                R.id.action_update -> { checkUpdate(); true }
                else -> false
            }
        }

        // 하단 카드: 직접 입력(수기) + 영수증으로 넣기
        findViewById<MaterialButton>(R.id.quickManualButton).setOnClickListener { showQuickEntry(null) }
        findViewById<MaterialButton>(R.id.quickReceiptButton).setOnClickListener { showReceiptMenu() }

        // 목록 아래 작은 링크: 미수령 ↔ 수령완료·취소 지난 내역 보기
        findViewById<TextView>(R.id.historyLink).setOnClickListener {
            statusFilter = if (statusFilter == "pending") "history" else "pending"
            departureFilter = ""
            refresh()
        }

        findViewById<TextView>(R.id.channelButton).setOnClickListener { showChannelMenu() }
        findViewById<TextView>(R.id.sortButton).setOnClickListener { showSortMenu() }

        profiles = Profiles.load(this)
        selectedPerson = Profiles.selected(this)
        if (selectedPerson != "전체" && selectedPerson !in profiles) selectedPerson = profiles[0]
        purchases = PurchaseStore.load(this)
        var migrated = false
        purchases.forEach { if (it.person.isBlank()) { it.person = profiles[0]; migrated = true } }
        if (migrated) PurchaseStore.save(this, purchases)
        buildPersonChips()

        adapter = PurchaseAdapter(
            onClick = { showQuickEntry(it) },
            onLongClick = { showItemMenu(it) },
            onToggleCheck = { toggleCheck(it) }
        )
        val recycler = findViewById<RecyclerView>(R.id.recycler)
        recycler.layoutManager = LinearLayoutManager(this)
        recycler.adapter = adapter

        findViewById<MaterialButton>(R.id.fab).setOnClickListener {
            showAddChooser()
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
        // v1.40: v1.35에서 중단한 면세점 자동 연동의 옛 예약 작업을 취소한다(남은 WorkManager 작업 정리).
        cancelLegacyAutoSync()
        PickupReminder.scheduleDaily(this)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        PickupReminder.checkAndNotify(this, force = false)
    }

    /** v1.40: 예전 자동 연동(WorkManager)이 남긴 예약 작업을 취소한다. v1.35에서 기능은 이미 제거됐고 작업 이름만 정리한다. */
    private fun cancelLegacyAutoSync() {
        try {
            WorkManager.getInstance(applicationContext).cancelUniqueWork("daily_dutyfree_sync")
        } catch (e: Exception) { }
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

    /** v1.41: 지금 보고 있는 사람의 챙길(미수령) 면세품을 체크리스트 문구로 공유한다. */
    private fun shareChecklist() {
        val who = if (selectedPerson.isBlank()) "전체" else selectedPerson
        val text = PickupShare.checklist(purchases, who, LocalDate.now())
        if (text.isBlank()) {
            toast("공유할 미수령 면세품이 없습니다")
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, PickupShare.shareTitle(who))
            putExtra(Intent.EXTRA_TEXT, text)
        }
        try {
            startActivity(Intent.createChooser(send, "챙길 목록 공유"))
        } catch (e: Exception) {
            // 공유 시트를 못 여는 기기에서는 클립보드로라도 복사해 둔다
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("HJ 면세품 수령 체크리스트", text))
            toast("챙길 목록을 클립보드에 복사했습니다")
        }
    }

    private fun saveAndRefresh() {
        PurchaseStore.save(this, purchases)
        PickupReminder.checkAndNotify(this, force = false)
        refresh()
    }

    /** 저장 직후 썸네일이 비어 있으면 네이버 모바일 이미지 검색 폴백을 백그라운드로 바로 돌린다. */
    private fun prefetchThumb(p: Purchase) {
        if (!ThumbSearch.needsAutoSearch(p.name, p.brand, p.imageUrl, p.productUrl)) return
        ThumbLoader.prefetch(this, p.name, p.brand, p.imageUrl, p.productUrl, p.store) {
            if (!isFinishing && !isDestroyed) refresh()
        }
    }

    /** v1.37: 수기·OCR 저장 시 편명 → 출발시간·터미널을 로컬 기억에 남긴다 (외부 전송 없음). */
    private fun rememberFlight(p: Purchase) {
        if (p.flightNo.isBlank()) return
        FlightMemoryPrefs.remember(this, p.flightNo, p.departureTime, p.terminal)
    }

    /** v1.37: 편명 조회 — 외부 API 키 없이 검색 결과를 기본 브라우저로 연다. */
    private fun openFlightUrl(url: String) {
        if (url.isBlank()) {
            toast("편명을 먼저 입력해 주세요")
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            toast("브라우저를 열 수 없습니다")
        }
    }

    // ===================== 초간편 수기 입력 / 수정 =====================

    private fun makeQuickChip(text: String, checked: Boolean, onClick: () -> Unit): Chip =
        Chip(this, null, R.style.Chip_Text).apply {
            this.text = text
            isCheckable = true
            isChecked = checked
            setOnClickListener { onClick() }
        }

    /**
     * v1.35 초간편 입력 폼.
     *  - 사람·면세점·수령 구분: 칩 원탭 (면세점은 기타일 때만 이름 입력)
     *  - 출국일·시간·편명: 기존 DB 조합을 원탭 자동완성 칩으로, 직접 고르기는 날짜/시간 선택 대화상자
     *  - 상품명만 입력하고 저장해도 등록 가능
     *  - 저장 & 하나 더: 사람·면세점·구분·출국 정보 유지, 상품명·교환권·금액만 비우고 수량 1
     *  - 기존 항목 수정도 같은 폼을 재사용한다.
     */
    // SOFT_INPUT_ADJUST_RESIZE 는 API 30+에서 deprecated 표시만 되고, 이 다이얼로그의 키보드 회피 동작은 그대로 필요하다.
    @Suppress("DEPRECATION")
    private fun showQuickEntry(existing: Purchase?, prefill: FlightTextParser.Extracted? = null) {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_quick_entry, null)

        val personGroup = view.findViewById<ChipGroup>(R.id.quickPersonGroup)
        val storeGroup = view.findViewById<ChipGroup>(R.id.quickStoreGroup)
        val customStore = view.findViewById<EditText>(R.id.quickStoreCustom)
        val channelGroup = view.findViewById<ChipGroup>(R.id.quickChannelGroup)
        val channelNote = view.findViewById<TextView>(R.id.quickChannelNote)
        val departureScroll = view.findViewById<HorizontalScrollView>(R.id.quickDepartureScroll)
        val departureGroup = view.findViewById<ChipGroup>(R.id.quickDepartureGroup)
        val editDate = view.findViewById<EditText>(R.id.quickDate)
        val editTime = view.findViewById<EditText>(R.id.quickTime)
        val editFlight = view.findViewById<EditText>(R.id.quickFlight)
        val editName = view.findViewById<EditText>(R.id.quickName)
        val qtyText = view.findViewById<TextView>(R.id.quickQtyText)
        val btnMinus = view.findViewById<MaterialButton>(R.id.quickQtyMinus)
        val btnPlus = view.findViewById<MaterialButton>(R.id.quickQtyPlus)
        val currencyGroup = view.findViewById<ChipGroup>(R.id.quickCurrencyGroup)
        val editAmount = view.findViewById<EditText>(R.id.quickAmount)
        val editVoucher = view.findViewById<EditText>(R.id.quickVoucher)
        val moreToggle = view.findViewById<TextView>(R.id.quickMoreToggle)
        val moreBox = view.findViewById<LinearLayout>(R.id.quickMoreBox)
        val statusGroup = view.findViewById<ChipGroup>(R.id.quickStatusGroup)
        val editStatus = view.findViewById<EditText>(R.id.quickStatus)
        val editPurchaseDate = view.findViewById<EditText>(R.id.quickPurchaseDate)
        val editBrand = view.findViewById<EditText>(R.id.quickBrand)
        val editOption = view.findViewById<EditText>(R.id.quickOption)
        val editLocation = view.findViewById<EditText>(R.id.quickLocation)
        val editOrderNo = view.findViewById<EditText>(R.id.quickOrderNo)
        val editListPrice = view.findViewById<EditText>(R.id.quickListPrice)
        val editMemo = view.findViewById<EditText>(R.id.quickMemo)
        val suggestLabel = view.findViewById<TextView>(R.id.quickSuggestLabel)
        val suggestScroll = view.findViewById<HorizontalScrollView>(R.id.quickSuggestScroll)
        val suggestGroup = view.findViewById<ChipGroup>(R.id.quickSuggestGroup)
        val btnThumb = view.findViewById<MaterialButton>(R.id.quickThumbButton)
        val editTerminal = view.findViewById<EditText>(R.id.quickTerminal)
        val btnFlightLookup = view.findViewById<MaterialButton>(R.id.quickFlightLookup)
        val flightMemoryScroll = view.findViewById<HorizontalScrollView>(R.id.quickFlightMemoryScroll)
        val flightMemoryGroup = view.findViewById<ChipGroup>(R.id.quickFlightMemoryGroup)
        // v1.39: 자동 조회 상태 한 줄 + 노선 후보 칩
        val autoStatus = view.findViewById<TextView>(R.id.quickFlightAutoStatus)
        val autoCandidateScroll = view.findViewById<HorizontalScrollView>(R.id.quickFlightAutoCandidateScroll)
        val autoCandidateGroup = view.findViewById<ChipGroup>(R.id.quickFlightAutoCandidateGroup)

        val last = QuickPrefs.load(this)

        // ---- 사람 ----
        if (existing != null && existing.person.isNotBlank() && existing.person !in profiles) {
            profiles.add(existing.person)
        }
        var person = when {
            existing != null && existing.person.isNotBlank() -> existing.person
            else -> QuickEntry.defaultPerson(last, selectedPerson, profiles)
        }
        fun renderPersonChips() {
            personGroup.removeAllViews()
            for (name in profiles) {
                personGroup.addView(makeQuickChip(name, name == person) {
                    person = name
                    renderPersonChips()
                })
            }
            personGroup.addView(makeQuickChip("+ 직접입력", false) {
                promptNewPerson { added ->
                    if (added !in profiles) {
                        profiles.add(added)
                        Profiles.save(this, profiles)
                        buildPersonChips()
                    }
                    person = added
                    renderPersonChips()
                }
            })
        }
        renderPersonChips()

        // ---- 면세점 (칩 선택, 기타만 이름 입력) ----
        var storeChip = if (existing != null) QuickEntry.storeChipFor(existing.store)
        else QuickEntry.defaultStoreChip(last)
        if (storeChip == QuickEntry.STORE_OTHER && existing != null && existing.store.isNotBlank()) {
            customStore.setText(existing.store)
        }
        fun renderStoreChips() {
            storeGroup.removeAllViews()
            for (s in QuickEntry.storeChips) {
                storeGroup.addView(makeQuickChip(s, s == storeChip) {
                    storeChip = s
                    renderStoreChips()
                })
            }
            customStore.visibility = if (storeChip == QuickEntry.STORE_OTHER) View.VISIBLE else View.GONE
        }
        renderStoreChips()

        // ---- 수령 구분 ----
        var channel = if (existing != null) QuickEntry.channelChipFor(existing.channel)
        else QuickEntry.defaultChannelFor(last)
        var channelTouched = existing == null
        fun renderChannelChips() {
            channelGroup.removeAllViews()
            for (c in QuickEntry.channels) {
                channelGroup.addView(makeQuickChip(c, c == channel) {
                    channel = c
                    channelTouched = true
                    renderChannelChips()
                })
            }
            val keepOriginal = existing != null && !channelTouched &&
                existing.channel.isNotBlank() && QuickEntry.channelChipFor(existing.channel).isBlank()
            channelNote.visibility = if (keepOriginal) View.VISIBLE else View.GONE
            if (keepOriginal) channelNote.text = "현재 구분: " + existing!!.channel + " — 바꾸려면 위에서 선택"
        }
        renderChannelChips()

        // ---- 기존 값 채우기 / v1.37 OCR 항공권 정보 미리 채우기 ----
        if (existing != null) {
            editDate.setText(existing.pickupDate)
            editTime.setText(existing.departureTime)
            editFlight.setText(existing.flightNo)
            editTerminal.setText(existing.terminal)
            editName.setText(existing.name)
            editVoucher.setText(existing.voucherNo)
            editStatus.setText(existing.status)
            editPurchaseDate.setText(existing.purchaseDate)
            editBrand.setText(existing.brand)
            editOption.setText(existing.option)
            editLocation.setText(existing.location)
            editOrderNo.setText(existing.orderNo)
            editListPrice.setText(if (existing.listPriceUsd > 0) Purchase.trimNum(existing.listPriceUsd) else "")
            editMemo.setText(existing.memo)
        } else {
            editStatus.setText("주문완료")
            editPurchaseDate.setText(LocalDate.now().toString())
            if (prefill != null) {
                // v1.37: 항공권·e티켓·예약 문자에서 읽은 출국 정보를 폼에 미리 채운다
                if (prefill.date.isNotBlank()) editDate.setText(prefill.date)
                if (prefill.time.isNotBlank()) editTime.setText(prefill.time)
                if (prefill.flight.isNotBlank()) editFlight.setText(prefill.flight)
                if (prefill.terminalMemo().isNotBlank()) editTerminal.setText(prefill.terminalMemo())
            }
        }

        // ---- v1.39: 자동 조회 값의 출처 추적 ----
        // 칸 소유권: EMPTY(빈 칸) / AUTO(자동으로 채움) / USER(사용자가 직접 입력·수정 → 고정).
        // OCR·기존 저장값처럼 이미 들어 있던 값은 USER로 두어 자동 조회가 덮어쓰지 않는다.
        var timeOwner = FlightAutoLookup.ownerAfterUserEdit(editTime.text.toString())
        var terminalOwner = FlightAutoLookup.ownerAfterUserEdit(editTerminal.text.toString())
        // 프로그램이 setText 하는 동안에는 사용자 입력으로 보지 않는다.
        var programmaticFieldEdit = false

        // ---- v1.36: 상품명 최근 입력·이전 품목 자동완성 제안 ----
        fun renderNameSuggestions() {
            suggestGroup.removeAllViews()
            val q = editName.text.toString()
            val items = if (q.isBlank()) QuickEntry.recentItemNames(purchases, 8)
            else QuickEntry.itemSuggestions(purchases, q, 6)
            if (items.isEmpty()) {
                suggestLabel.visibility = View.GONE
                suggestScroll.visibility = View.GONE
                return
            }
            suggestLabel.text = if (q.isBlank()) "최근 입력한 품목" else "이전 품목에서 찾기"
            suggestLabel.visibility = View.VISIBLE
            suggestScroll.visibility = View.VISIBLE
            for (name in items) {
                suggestGroup.addView(makeQuickChip(name, false) {
                    editName.setText(name)
                    editName.setSelection(name.length)
                    QuickEntry.findPrior(purchases, name)?.let { prior ->
                        if (editBrand.text.isBlank() && prior.brand.isNotBlank()) editBrand.setText(prior.brand)
                        if (editOption.text.isBlank() && prior.option.isNotBlank()) editOption.setText(prior.option)
                    }
                })
            }
        }
        editName.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { renderNameSuggestions() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        renderNameSuggestions()

        // ---- 출국일·시간·편명: 기존 DB 조합 원탭 자동완성 칩 ----
        val departures = QuickEntry.departureSuggestions(purchases, LocalDate.now(), 8)
        departureScroll.visibility = if (departures.isEmpty()) View.GONE else View.VISIBLE
        fun clearDepartureChecks() {
            for (i in 0 until departureGroup.childCount) {
                (departureGroup.getChildAt(i) as? Chip)?.isChecked = false
            }
        }
        for (d in departures) {
            val matches = editDate.text.toString().trim() == d.date &&
                editTime.text.toString().trim() == d.time &&
                editFlight.text.toString().trim().equals(d.flight, ignoreCase = true)
            val chip = Chip(this, null, R.style.Chip_Text).apply {
                text = d.label()
                isCheckable = true
                isChecked = matches
                setOnClickListener {
                    editDate.setText(d.date)
                    editTime.setText(d.time)
                    editFlight.setText(d.flight)
                    clearDepartureChecks()
                    isChecked = true
                }
            }
            departureGroup.addView(chip)
        }
        // 직접 고치면 자동완성 칩 강조만 해제
        fun clearOnEdit() = object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { clearDepartureChecks() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        }
        editDate.addTextChangedListener(clearOnEdit())
        editTime.addTextChangedListener(clearOnEdit())
        editFlight.addTextChangedListener(clearOnEdit())

        // ---- v1.37: 편명 조회 (탭: 네이버 운항정보 · 길게 누르기: 구글 항공편) ----
        fun lookupFlight(google: Boolean) {
            val flight = FlightLookup.normalizeFlight(editFlight.text.toString())
            if (flight.isBlank()) {
                toast("편명을 먼저 입력해 주세요")
                return
            }
            val date = editDate.text.toString()
            openFlightUrl(if (google) FlightLookup.googleUrl(flight, date) else FlightLookup.naverUrl(flight, date))
        }
        btnFlightLookup.setOnClickListener { lookupFlight(false) }
        btnFlightLookup.setOnLongClickListener { lookupFlight(true); true }

        // ---- v1.37: 이전에 입력한 편명→출발시간·터미널 추천 칩 ("이전 기록: 10:15 · T2 적용") ----
        var applyingFlightMemory = false
        var autoFilledFlight = ""
        fun renderFlightMemory(autoFill: Boolean) {
            flightMemoryGroup.removeAllViews()
            val entry = FlightMemory.lookup(FlightMemoryPrefs.load(this), editFlight.text.toString())
            if (entry == null) {
                flightMemoryScroll.visibility = View.GONE
                return
            }
            var curTime = editTime.text.toString().trim()
            var curTerm = editTerminal.text.toString().trim()
            if (autoFill) {
                // 빈 칸일 때만 자동으로 채운다 — 사용자가 직접 입력한 시간·터미널은 몰래 덮어쓰지 않는다
                val (nt, nterm) = FlightMemory.apply(curTime, curTerm, entry, explicit = false)
                if (nt != curTime || nterm != curTerm) {
                    applyingFlightMemory = true
                    programmaticFieldEdit = true
                    if (nt != curTime) {
                        editTime.setText(nt)
                        timeOwner = FlightAutoLookup.FieldOwner.AUTO
                    }
                    if (nterm != curTerm) {
                        editTerminal.setText(nterm)
                        terminalOwner = FlightAutoLookup.FieldOwner.AUTO
                    }
                    programmaticFieldEdit = false
                    applyingFlightMemory = false
                    curTime = editTime.text.toString().trim()
                    curTerm = editTerminal.text.toString().trim()
                    autoFilledFlight = entry.flight
                }
            }
            val sameTime = entry.time.isBlank() || curTime == entry.time
            val sameTerm = entry.terminal.isBlank() || curTerm == entry.terminal
            val label = FlightMemory.suggestionLabel(entry)
            // 방금 빈 칸을 기억 값으로 채웠을 때는 적용 표시칩을 남기고, 이미 같은 값이면 숨긴다
            if (label.isBlank() || (sameTime && sameTerm && autoFilledFlight != entry.flight)) {
                flightMemoryScroll.visibility = View.GONE
                return
            }
            val chip = Chip(this, null, R.style.Chip_Text).apply {
                text = label
                isCheckable = false
                setOnClickListener {
                    // 추천 칩을 직접 누르면 기억 값으로 채운다 (이미 입력한 값도 명시적으로 대체)
                    val (nt, nterm) = FlightMemory.apply(
                        editTime.text.toString().trim(), editTerminal.text.toString().trim(), entry, explicit = true
                    )
                    applyingFlightMemory = true
                    programmaticFieldEdit = true
                    if (nt.isNotBlank()) {
                        editTime.setText(nt)
                        timeOwner = FlightAutoLookup.FieldOwner.USER
                    }
                    if (nterm.isNotBlank()) {
                        editTerminal.setText(nterm)
                        terminalOwner = FlightAutoLookup.FieldOwner.USER
                    }
                    programmaticFieldEdit = false
                    applyingFlightMemory = false
                    FlightMemoryPrefs.remember(this@MainActivity, entry.flight, nt, nterm)
                    toast("이전 기록을 적용했습니다")
                }
            }
            flightMemoryGroup.addView(chip)
            flightMemoryScroll.visibility = View.VISIBLE
        }
        editFlight.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { if (!applyingFlightMemory) renderFlightMemory(true) }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        val refreshFlightMemory = object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { if (!applyingFlightMemory) renderFlightMemory(false) }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        }
        editTime.addTextChangedListener(refreshFlightMemory)
        editTerminal.addTextChangedListener(refreshFlightMemory)
        renderFlightMemory(true)

        // ---- v1.39: 날짜+편명 자동 조회 (800ms 디바운스 · 빈 칸만 자동 입력 · 사용자 수정값 고정) ----
        val autoHandler = Handler(Looper.getMainLooper())
        val autoExecutor = Executors.newSingleThreadExecutor()
        var autoSeq = 0
        var autoFuture: Future<*>? = null
        var currentAuto: FlightAutoResult? = null
        var currentAutoClock = ""
        var autoClickable = false
        var dialogClosed = false

        fun setAutoStatus(text: String?, clickToApply: Boolean) {
            autoClickable = clickToApply
            if (text.isNullOrBlank()) {
                autoStatus.visibility = View.GONE
                autoStatus.text = ""
                autoStatus.isClickable = false
                return
            }
            autoStatus.visibility = View.VISIBLE
            autoStatus.text = text
            autoStatus.isClickable = clickToApply
            autoStatus.setTextColor(getColor(if (clickToApply) R.color.pink_soft else R.color.text_secondary))
        }

        fun clearAutoCandidates() {
            autoCandidateGroup.removeAllViews()
            autoCandidateScroll.visibility = View.GONE
        }

        fun applyAutoResult(result: FlightAutoResult, explicit: Boolean, clock: String) {
            val curT = editTime.text.toString()
            val curTerm = editTerminal.text.toString()
            val owners = FlightAutoLookup.AutoFields(timeOwner, terminalOwner)
            val fill = FlightAutoLookup.apply(curT, curTerm, owners, result, explicit)
            if (fill.time != curT || fill.terminal != curTerm) {
                applyingFlightMemory = true
                programmaticFieldEdit = true
                if (fill.time != curT) editTime.setText(fill.time)
                if (fill.terminal != curTerm) editTerminal.setText(fill.terminal)
                programmaticFieldEdit = false
                applyingFlightMemory = false
            }
            timeOwner = fill.owners.time
            terminalOwner = fill.owners.terminal
            currentAuto = result
            currentAutoClock = clock
            setAutoStatus(FlightAutoLookup.statusFound(result, fill, clock), fill.suggestion)
        }

        fun showAutoCandidates(list: List<FlightAutoResult>, clock: String) {
            clearAutoCandidates()
            for (r in list) {
                val label = r.routeLabel()
                val chip = makeQuickChip(label, false) {
                    applyAutoResult(r, explicit = true, clock = clock)
                    for (i in 0 until autoCandidateGroup.childCount) {
                        val c = autoCandidateGroup.getChildAt(i) as? Chip
                        c?.isChecked = c?.text?.toString() == label
                    }
                }
                autoCandidateGroup.addView(chip)
            }
            autoCandidateScroll.visibility = View.VISIBLE
        }

        var startAutoLookup: () -> Unit = {}
        val autoRunnable = Runnable { startAutoLookup() }
        var lastAutoKey = ""

        fun scheduleAutoLookup() {
            autoHandler.removeCallbacks(autoRunnable)
            autoSeq++
            autoFuture?.cancel(true)
            val date = editDate.text.toString()
            val flight = editFlight.text.toString()
            val key = FlightLookup.normalizeFlight(flight) + "|" + FlightLookup.normalizeDate(date)
            if (key != lastAutoKey) {
                // 다른 날짜·편명으로 바뀌었으면 결과는 더 이상 유효하지 않다
                lastAutoKey = key
                currentAuto = null
                clearAutoCandidates()
                setAutoStatus(null, false)
            }
            if (!FlightAutoLookup.isReady(date, flight)) {
                currentAuto = null
                clearAutoCandidates()
                setAutoStatus(null, false)
                return
            }
            autoHandler.postDelayed(autoRunnable, FlightAutoLookup.DEBOUNCE_MS)
        }

        startAutoLookup = {
            val flight = FlightLookup.normalizeFlight(editFlight.text.toString())
            val date = FlightLookup.normalizeDate(editDate.text.toString())
            if (FlightAutoLookup.isReady(date, flight) && !dialogClosed) {
                autoSeq++
                val seq = autoSeq
                setAutoStatus(FlightAutoLookup.statusLoading(flight), false)
                autoFuture = autoExecutor.submit {
                    val outcome = try {
                        FlightAutoLookupClient.lookup(this@MainActivity, flight, date, LocalDate.now())
                    } catch (e: Exception) {
                        FlightLookupOutcome()
                    }
                    autoHandler.post {
                        if (dialogClosed || seq != autoSeq) return@post
                        val clock = FlightAutoLookup.clockLabel()
                        when {
                            outcome.isEmpty -> {
                                currentAuto = null
                                clearAutoCandidates()
                                setAutoStatus(FlightAutoLookup.statusNotFound(), false)
                            }
                            outcome.ambiguous -> {
                                currentAuto = null
                                showAutoCandidates(outcome.candidates, clock)
                                setAutoStatus(FlightAutoLookup.statusCandidates(outcome, clock), false)
                            }
                            else -> {
                                clearAutoCandidates()
                                applyAutoResult(outcome.candidates[0], explicit = false, clock = clock)
                            }
                        }
                    }
                }
            }
        }

        // 사용자가 시간·터미널을 직접 고치면 그 칸을 USER(고정)로 바꾸고, 조회 결과가 있으면
        // 안내 문구만 다시 계산한다(덮어쓰지 않고 '탭하면 적용' 제안).
        fun refreshAutoStatusForUserEdit() {
            val r = currentAuto ?: return
            val owners = FlightAutoLookup.AutoFields(timeOwner, terminalOwner)
            val fill = FlightAutoLookup.apply(
                editTime.text.toString(), editTerminal.text.toString(), owners, r, explicit = false
            )
            setAutoStatus(FlightAutoLookup.statusFound(r, fill, currentAutoClock), fill.suggestion)
        }
        editTime.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                if (!programmaticFieldEdit) {
                    timeOwner = FlightAutoLookup.ownerAfterUserEdit(s?.toString() ?: "")
                    refreshAutoStatusForUserEdit()
                }
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        editTerminal.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                if (!programmaticFieldEdit) {
                    terminalOwner = FlightAutoLookup.ownerAfterUserEdit(s?.toString() ?: "")
                    refreshAutoStatusForUserEdit()
                }
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        autoStatus.setOnClickListener {
            if (!autoClickable) return@setOnClickListener
            val r = currentAuto
            if (r != null) {
                applyAutoResult(r, explicit = true, clock = currentAutoClock)
                toast("조회 결과를 적용했습니다")
            }
        }
        val autoInputWatcher = object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { scheduleAutoLookup() }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        }
        editDate.addTextChangedListener(autoInputWatcher)
        editFlight.addTextChangedListener(autoInputWatcher)
        scheduleAutoLookup()

        // ---- 수량 스텝퍼 ----
        var qty = existing?.quantity?.coerceAtLeast(1) ?: 1
        fun renderQty() { qtyText.text = qty.toString() }
        renderQty()
        btnMinus.setOnClickListener { qty = QuickEntry.qtyStep(qty, -1); renderQty() }
        btnPlus.setOnClickListener { qty = QuickEntry.qtyStep(qty, 1); renderQty() }

        // ---- 금액 (선택): $ / ₩ 토글 ----
        var currency = if (existing != null && existing.priceUsd <= 0.0 && existing.priceKrw > 0.0)
            QuickEntry.CURRENCY_KRW else QuickEntry.CURRENCY_USD
        if (existing != null) {
            editAmount.setText(
                if (currency == QuickEntry.CURRENCY_KRW) QuickEntry.formatAmountInput(existing.priceKrw, currency)
                else QuickEntry.formatAmountInput(existing.priceUsd, currency)
            )
        }
        fun renderCurrencyChips() {
            currencyGroup.removeAllViews()
            currencyGroup.addView(makeQuickChip("$ USD", currency == QuickEntry.CURRENCY_USD) {
                if (currency != QuickEntry.CURRENCY_USD) {
                    val amt = editAmount.text.toString().replace(",", "").toDoubleOrNull() ?: 0.0
                    currency = QuickEntry.CURRENCY_USD
                    if (amt > 0) editAmount.setText(
                        QuickEntry.formatAmountInput(
                            QuickEntry.convertAmount(amt, QuickEntry.CURRENCY_KRW, QuickEntry.CURRENCY_USD, RateRepo.rate),
                            currency
                        )
                    )
                    renderCurrencyChips()
                }
            })
            currencyGroup.addView(makeQuickChip("₩ KRW", currency == QuickEntry.CURRENCY_KRW) {
                if (currency != QuickEntry.CURRENCY_KRW) {
                    val amt = editAmount.text.toString().replace(",", "").toDoubleOrNull() ?: 0.0
                    currency = QuickEntry.CURRENCY_KRW
                    if (amt > 0) editAmount.setText(
                        QuickEntry.formatAmountInput(
                            QuickEntry.convertAmount(amt, QuickEntry.CURRENCY_USD, QuickEntry.CURRENCY_KRW, RateRepo.rate),
                            currency
                        )
                    )
                    renderCurrencyChips()
                }
            })
        }
        renderCurrencyChips()

        // ---- 추가 항목 접기/펴기 ----
        moreToggle.setOnClickListener {
            val open = moreBox.visibility != View.VISIBLE
            moreBox.visibility = if (open) View.VISIBLE else View.GONE
            moreToggle.text = if (open) "▾ 추가 항목 접기"
            else "▸ 추가 항목 (상태 · 구매일 · 브랜드 · 옵션 · 지점 · 메모 · 주문번호 · 정가)"
        }
        // 상태 빠른 칩
        for (st in listOf("주문완료", "수령완료", "취소완료")) {
            statusGroup.addView(makeQuickChip(st, editStatus.text.toString().trim() == st) {
                editStatus.setText(st)
                for (i in 0 until statusGroup.childCount) {
                    (statusGroup.getChildAt(i) as? Chip)?.isChecked = (statusGroup.getChildAt(i) as? Chip)?.text == st
                }
            })
        }

        // ---- 날짜/시간 선택 ----
        view.findViewById<Button>(R.id.quickDatePick).setOnClickListener { pickDate(editDate) }
        view.findViewById<Button>(R.id.quickTimePick).setOnClickListener { pickTime(editTime) }
        view.findViewById<Button>(R.id.quickPurchaseDatePick).setOnClickListener { pickDate(editPurchaseDate) }

        // ---- v1.36: 썸네일 수동 재검색 (이전에 보던 그림을 건너뛰고 다른 후보를 찾는다) ----
        btnThumb.setOnClickListener {
            val name = editName.text.toString().trim()
            if (name.isBlank()) {
                toast("상품명을 먼저 입력해 주세요")
                editName.requestFocus()
                return@setOnClickListener
            }
            toast("썸네일을 다시 찾는 중...")
            ThumbLoader.prefetch(
                this, name, editBrand.text.toString(), "", "",
                QuickEntry.resolveStore(storeChip, customStore.text.toString()), force = true
            ) { if (!isFinishing && !isDestroyed) refresh() }
        }

        fun collectDraft(): QuickEntry.Draft = QuickEntry.Draft(
            name = editName.text.toString(),
            person = person,
            store = QuickEntry.resolveStore(storeChip, customStore.text.toString()),
            channel = if (!channelTouched && existing != null) existing.channel else channel,
            pickupDate = editDate.text.toString(),
            departureTime = editTime.text.toString(),
            flightNo = editFlight.text.toString(),
            terminal = editTerminal.text.toString(),
            quantity = qty,
            amount = editAmount.text.toString().replace(",", "").trim().toDoubleOrNull() ?: 0.0,
            currency = currency,
            voucherNo = editVoucher.text.toString(),
            status = editStatus.text.toString(),
            purchaseDate = editPurchaseDate.text.toString(),
            brand = editBrand.text.toString(),
            option = editOption.text.toString(),
            location = editLocation.text.toString(),
            memo = editMemo.text.toString(),
            orderNo = editOrderNo.text.toString(),
            listPriceUsd = editListPrice.text.toString().replace(",", "").trim().toDoubleOrNull() ?: 0.0
        )

        fun commit(): Purchase? {
            val p = QuickEntry.buildPurchase(existing, collectDraft(), RateRepo.rate, LocalDate.now()) ?: return null
            if (existing == null) purchases.add(p)
            val prev = QuickPrefs.load(this)
            QuickPrefs.save(
                this,
                QuickEntry.LastUsed(
                    person = person,
                    store = if (storeChip.isNotBlank()) storeChip else prev.store,
                    channel = if (channel in QuickEntry.channels && (channelTouched || existing == null)) channel else prev.channel
                )
            )
            rememberFlight(p)
            saveAndRefresh()
            prefetchThumb(p)
            return p
        }

        val builder = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "면세품 직접 입력" else "면세품 수정")
            .setView(view)
            .setPositiveButton("저장", null)
            .setNegativeButton("취소", null)
        if (existing == null) builder.setNeutralButton("저장 & 하나 더", null)
        val dialog = builder.create()

        dialog.setOnShowListener {
            try {
                dialog.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)
                    ?.setTextColor(getColor(R.color.pink_soft))
            } catch (e: Exception) { }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (collectDraft().name.isBlank()) {
                    toast("상품명을 입력해 주세요")
                    editName.requestFocus()
                    return@setOnClickListener
                }
                commit()?.let {
                    toast("저장했습니다")
                    dialog.dismiss()
                }
            }
            if (existing == null) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                    if (collectDraft().name.isBlank()) {
                        toast("상품명을 입력해 주세요")
                        editName.requestFocus()
                        return@setOnClickListener
                    }
                    commit()?.let {
                        // 사람·면세점·수령 구분·출국 정보는 그대로, 상품명·교환권·금액만 비우고 수량 1
                        editName.setText("")
                        editVoucher.setText("")
                        editAmount.setText("")
                        qty = 1
                        renderQty()
                        editName.requestFocus()
                        toast("저장했습니다 — 다음 품목을 이어서 입력하세요")
                    }
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(getColor(R.color.pink_bright))
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(getColor(R.color.pink_soft))
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(getColor(R.color.text_secondary))
        }
        dialog.window?.setSoftInputMode(
            if (existing == null) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            else WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )
        dialog.setOnDismissListener {
            dialogClosed = true
            autoHandler.removeCallbacks(autoRunnable)
            autoSeq++
            autoFuture?.cancel(true)
            autoExecutor.shutdownNow()
        }
        dialog.show()
        if (existing == null) editName.requestFocus()
    }

    private fun promptNewPerson(onAdded: (String) -> Unit) {
        val input = EditText(this).apply { hint = "이름" }
        AlertDialog.Builder(this).setTitle("사람 직접입력").setView(input)
            .setPositiveButton("추가") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank() || name == "전체") {
                    toast("이름을 입력해 주세요")
                    return@setPositiveButton
                }
                onAdded(name)
            }
            .setNegativeButton("취소", null).show()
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

    private fun pickTime(target: EditText) {
        val cur = try {
            LocalTime.parse(target.text.toString().trim())
        } catch (e: Exception) {
            LocalTime.of(12, 0)
        }
        TimePickerDialog(this, { _, h, m ->
            target.setText(String.format(Locale.US, "%02d:%02d", h, m))
        }, cur.hour, cur.minute, true).show()
    }

    // ===================== 목록·필터·요약 =====================

    /** 구분 필터 일치. 오프라인 입국장은 오프라인과 입국장 어느 쪽으로 걸러도 보인다. */
    private fun channelMatches(filter: String, channel: String): Boolean = when (filter) {
        "" -> true
        "오프라인" -> channel == "오프라인" || channel == "오프라인 입국장"
        "입국장" -> channel == "입국장" || channel == "오프라인 입국장"
        else -> channel == filter
    }

    // 첫 화면은 미수령만. '지난 내역 보기'에서는 수령완료·취소만 보여준다.
    private fun statusMatch(p: Purchase): Boolean =
        PurchaseStats.matchesListMode(p, statusFilter == "history")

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
        return PurchaseStats.sortForMode(list, sortMode)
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

        // ---- ① 히어로: 가장 가까운 출국 D-day + 사람별 챙길 면세품 개수 ----
        val today = LocalDate.now()
        val pendingUsd = PurchaseStats.sumUsd(pending)
        val pendingKrw = PurchaseStats.sumKrw(pending, rate)
        val whoLabel = if (selectedPerson == "전체") "전체" else selectedPerson

        // 사람별 타일: 선택과 상관없이 모든 사람의 미수령 개수와 D-day를 보여준다
        populatePersonTiles(today)

        // 현재 보기(전체 또는 선택한 사람)의 가장 가까운 출국 D-day
        findViewById<TextView>(R.id.heroLabel).text = PurchaseStats.heroTitle(whoLabel, pending.size)
        // v1.36: 면세점별 미수령 배지 — 면세점마다 개별 핑크 배지(0건 면세점은 생략)
        val heroStoreScroll = findViewById<HorizontalScrollView>(R.id.heroStoreScroll)
        val heroStoreBox = findViewById<LinearLayout>(R.id.heroStoreBadges)
        heroStoreBox.removeAllViews()
        val storeCounts = PurchaseStats.pendingStoreCounts(pending)
        if (storeCounts.isEmpty()) {
            heroStoreScroll.visibility = View.GONE
        } else {
            heroStoreScroll.visibility = View.VISIBLE
            for (sc in storeCounts) {
                val badge = TextView(this).apply {
                    text = sc.name + " " + sc.count
                    textSize = 12.5f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setTextColor(Color.parseColor("#FFE1F0"))
                    setBackgroundResource(R.drawable.bg_pill_store)
                    setPadding(dp(11), dp(5), dp(11), dp(5))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = dp(6) }
                }
                heroStoreBox.addView(badge)
            }
        }
        val ddayBadge = findViewById<TextView>(R.id.ddayBadge)
        val ddayDate = findViewById<TextView>(R.id.ddayDateText)
        val near = PurchaseStats.nearestDeparture(pending, today)
        if (near == null) {
            ddayBadge.visibility = View.GONE
            ddayDate.text = when {
                pending.isEmpty() -> "챙길 면세품 없음"
                pending.any { PurchaseStats.daysUntil(it.pickupDate, today) == null } -> "출국일 미정"
                else -> "출국일이 지난 미수령 " + pending.size + "건"
            }
        } else {
            ddayBadge.visibility = View.VISIBLE
            ddayBadge.text = PurchaseStats.ddayLabel(near.second)
            val flight = pending.firstOrNull { it.pickupDate.trim() == near.first }?.flightNo?.trim().orEmpty()
            ddayDate.text = "가장 가까운 출국 " + near.first + if (flight.isNotBlank()) " · " + flight else ""
        }

        // ---- 목록 아래 금액 요약 (금액은 최상단에서 내림) ----
        val whoHonorific = PurchaseStats.honorific(whoLabel)
        findViewById<TextView>(R.id.personLabel).text =
            (if (whoHonorific.isBlank()) "" else whoHonorific + " ") + "미수령 합계"
        findViewById<TextView>(R.id.totalUsd).text = PurchaseStats.formatUsd(pendingUsd)
        findViewById<TextView>(R.id.totalKrw).text =
            PurchaseStats.formatKrw(pendingKrw) + " · " + pending.size + "건"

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

        // ---- ③ 면세점 필터 칩 (건수 포함) + 출국일 빠른 필터 ----
        val storeBase = mineAll.filter { statusMatch(it) }
        buildFilterChips(storeBase)
        buildDepartureFilterChips(pending)

        // ---- ④ 목록 (첫 화면은 미수령만, 지난 내역은 링크로만) ----
        val historyMode = statusFilter == "history"
        val sorted = filteredSorted()
        adapter.submit(buildRows(sorted))
        findViewById<TextView>(R.id.listCountText).text = sorted.size.toString() + "건"
        val empty = findViewById<TextView>(R.id.emptyText)
        empty.visibility = if (sorted.isEmpty()) View.VISIBLE else View.GONE
        empty.text = when {
            historyMode -> "수령완료·취소 내역이 없습니다"
            purchases.isEmpty() -> "아직 등록된 면세품이 없습니다\n\n✏️ 직접 입력(수기) 또는 🧾 영수증으로 넣기\n아래 버튼으로 첫 면세품을 추가해 보세요"
            else -> "조건에 맞는 미수령 면세품이 없습니다\n검색어나 필터를 바꿔 보세요"
        }
        val historyLink = findViewById<TextView>(R.id.historyLink)
        val histCount = received.size + canceled.size
        historyLink.text = if (historyMode) "← 미수령만 보기"
            else "수령완료·취소 내역 " + histCount + "건 보기 ›"
        updateChannelSortButtons()
        try {
            findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar).menu
                .findItem(R.id.action_received)?.title =
                if (statusFilter == "pending") "지난 내역 보기" else "미수령만 보기"
        } catch (e: Exception) { }
    }

    /** v1.36: 출국일·편명 빠른 필터 칩. 누르면 그 출국 건만 보고, 다시 누르면 해제. */
    private fun buildDepartureFilterChips(pending: List<Purchase>) {
        val group = findViewById<ChipGroup>(R.id.departureFilterGroup)
        val scroll = findViewById<HorizontalScrollView>(R.id.departureFilterScroll)
        group.removeAllViews()
        val opts = PurchaseStats.departureFilterOptions(pending, LocalDate.now(), 6)
        if (opts.isEmpty()) {
            scroll.visibility = View.GONE
            return
        }
        scroll.visibility = View.VISIBLE
        for (o in opts) {
            val chip = Chip(this, null, R.style.Chip_Text).apply {
                text = "✈ " + o.label()
                isCheckable = true
                isChecked = departureFilter == o.key
                setOnClickListener {
                    departureFilter = if (departureFilter == o.key) "" else o.key
                    refresh()
                }
            }
            group.addView(chip)
        }
    }

    private fun buildFilterChips(storeBase: List<Purchase>) {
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
    }

    /** 최상단 사람별 타일: 사람마다 미수령 개수(크게)와 가장 가까운 출국 D-day를 보여준다. 탭하면 그 사람으로 필터. */
    private fun populatePersonTiles(today: LocalDate) {
        val box = findViewById<LinearLayout>(R.id.personTiles)
        box.removeAllViews()
        val summaries = PurchaseStats.personPendingSummaries(profiles, purchases, today)
        for (s in summaries) {
            val v = LayoutInflater.from(this).inflate(R.layout.item_person_summary, box, false)
            v.findViewById<TextView>(R.id.tilePersonName).text = s.name
            val count = v.findViewById<TextView>(R.id.tilePersonCount)
            count.text = s.pendingCount.toString() + "건"
            count.setTextColor(Color.parseColor(if (s.pendingCount > 0) "#FFD1E8" else "#7C8DA8"))
            val stores = v.findViewById<TextView>(R.id.tilePersonStores)
            val storeText = s.storeText()
            if (storeText.isBlank()) {
                stores.visibility = View.GONE
            } else {
                stores.visibility = View.VISIBLE
                stores.text = storeText
            }
            val pill = v.findViewById<TextView>(R.id.tilePersonDday)
            pill.text = s.ddayText()
            when (s.ddayTone()) {
                "soon" -> {
                    pill.setBackgroundResource(R.drawable.bg_pill_dday)
                    pill.setTextColor(Color.parseColor("#FCA5A5"))
                }
                "future" -> {
                    pill.setBackgroundResource(R.drawable.bg_hero_dday)
                    pill.setTextColor(Color.parseColor("#1B1407"))
                }
                "undated" -> {
                    pill.setBackgroundResource(R.drawable.bg_pill_soon)
                    pill.setTextColor(Color.parseColor("#FBBF24"))
                }
                else -> {
                    pill.setBackgroundResource(R.drawable.bg_pill_neutral)
                    pill.setTextColor(Color.parseColor(if (s.ddayTone() == "past") "#A9B8D0" else "#7C8DA8"))
                }
            }
            val sub = v.findViewById<TextView>(R.id.tilePersonSub)
            sub.text = when {
                s.pendingCount <= 0 -> "챙길 면세품 없음"
                s.daysUntil != null && s.nearestDate != null ->
                    "출국 " + PurchaseStats.shortDate(s.nearestDate) +
                        (s.nearestFlight?.let { " · " + it } ?: "")
                s.pastCount > 0 && s.undatedCount > 0 -> "지난 출국 " + s.pastCount + " · 미정 " + s.undatedCount
                s.pastCount > 0 -> "출국일이 지난 미수령 " + s.pastCount + "건"
                else -> "출국일 미정 " + s.undatedCount + "건"
            }
            v.isSelected = selectedPerson == s.name
            v.setOnClickListener {
                selectedPerson = if (selectedPerson == s.name) "전체" else s.name
                Profiles.setSelected(this, selectedPerson)
                departureFilter = ""
                buildPersonChips()
                refresh()
            }
            box.addView(v)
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
            "정렬 · " + when (sortMode) {
                1 -> "구매일순"
                2 -> "금액순"
                3 -> "최근 입력순"
                else -> "수령일순"
            } + " ▾"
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
        val opts = listOf("수령일순", "구매일순", "금액순", "최근 입력순")
        opts.forEachIndexed { i, label -> popup.menu.add(0, i, i, label) }
        popup.setOnMenuItemClickListener { item ->
            sortMode = item.itemId
            updateChannelSortButtons()
            refresh()
            true
        }
        popup.show()
    }

    /** 원형 체크 탭: 미수령 ↔ 수령완료 토글. 스낵바 '되돌리기'로 바로 되돌릴 수 있다. */
    private fun toggleCheck(p: Purchase) {
        val snap = Undo.snapshot(p)
        val wasPending = p.isPendingPickup()
        p.status = if (wasPending) "수령완료" else "주문완료"
        p.manualStatus = true
        saveAndRefresh()
        snack(if (wasPending) "수령완료로 표시했습니다" else "미수령으로 되돌렸습니다") {
            Undo.restore(p, snap)
            saveAndRefresh()
        }
    }

    /** 길게 누르기 메뉴: 수정 · 썸네일 다시 찾기 · 삭제 */
    private fun showItemMenu(p: Purchase) {
        val opts = arrayOf("✏️ 수정", "🔄 썸네일 다시 찾기", "🗑 삭제")
        AlertDialog.Builder(this)
            .setTitle(p.name.ifBlank { "(이름 없음)" })
            .setItems(opts) { _, i ->
                when (i) {
                    0 -> showQuickEntry(p)
                    1 -> retryThumb(p)
                    2 -> confirmDelete(p)
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /** v1.36: 목록에서 썸네일 수동 재검색 — 기존 이미지 주소를 비우고 다른 후보를 다시 찾는다. */
    private fun retryThumb(p: Purchase) {
        if (p.name.isBlank()) {
            toast("상품명이 없어 썸네일을 찾을 수 없습니다")
            return
        }
        if (p.imageUrl.isNotBlank()) {
            p.imageUrl = ""
            saveAndRefresh()
        }
        toast("썸네일을 다시 찾는 중...")
        ThumbLoader.prefetch(this, p.name, p.brand, "", "", p.store, force = true) {
            if (!isFinishing && !isDestroyed) refresh()
        }
    }

    private fun confirmDelete(p: Purchase) {
        AlertDialog.Builder(this)
            .setTitle("삭제")
            .setMessage(p.name.ifBlank { "(이름 없음)" } + " 항목을 삭제할까요?")
            .setPositiveButton("삭제") { _, _ -> deleteWithUndo(p) }
            .setNegativeButton("취소", null)
            .show()
    }

    /** v1.36: 삭제 후 스낵바 '되돌리기'로 원래 위치에 되살린다. */
    private fun deleteWithUndo(p: Purchase) {
        val removed = Undo.remove(purchases, p) ?: return
        saveAndRefresh()
        snack("삭제했습니다") {
            Undo.reinsert(purchases, removed)
            saveAndRefresh()
        }
    }

    // ===================== 개인 서버 백업(선택) · 업데이트 =====================

    private fun showOracleSettings() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(16), dp(20), dp(8))
        }
        val info = TextView(this).apply {
            text = "비워두면 기기에만 저장합니다. 입력한 면세품 기록만 본인 서버로 백업·복원합니다."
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
        AlertDialog.Builder(this).setTitle("개인 서버 백업 (선택)")
            .setView(box)
            .setPositiveButton("저장 후 업로드") { _, _ ->
                OracleSync.saveConfig(this, urlInput.text.toString(), tokenInput.text.toString())
                toast("서버로 업로드 중...")
                OracleSync.push(this, Profiles.loadProfiles(this), purchases) { _, m -> toast(m) }
            }
            .setNeutralButton("서버에서 불러오기") { _, _ ->
                OracleSync.saveConfig(this, urlInput.text.toString(), tokenInput.text.toString())
                toast("서버에서 불러오는 중...")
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

    /** v1.38: GitHub Releases 확인 → APK 다운로드(진행률) → 설치 화면 실행 (UpdateChecker에 위임). */
    private fun checkUpdate() {
        UpdateChecker.check(this)
    }
}
