package com.dsa.test06

import java.time.LocalDate
import java.util.UUID

/**
 * 영수증(OCR) / 붙여넣은 주문내역 텍스트에서 면세품 상세 정보를 뽑는다.
 *
 * 상품 카드 단위로 구조화된
 * "===ITEM===\nNAMEHINT: <이미지 alt/링크 title>\nORDERMETA: <주문 공통 정보>\n<카드 텍스트>" 블록들과
 * "===FULL===\n<전체 텍스트>" 형식이면 구조화 블록으로, 없으면 일반 텍스트로 읽는다. 구조화 블록이 있으면 카드별로
 * 상품명·브랜드·옵션·정가/할인가·주문번호·교환권번호·수령장소·온라인/오프라인을 뽑고,
 * 없으면 일반 텍스트에서 가격 줄을 기준으로 위아래 줄을 살펴 상품명을 복원한다.
 */
object ImportParser {
    private val stores = listOf("롯데면세점", "신라면세점", "신세계면세점", "현대면세점")
    private val storeKeys = listOf("롯데", "신라", "신세계", "현대")

    private val usdRe = Regex("(?:US\\$|USD|\\$)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)", RegexOption.IGNORE_CASE)
    private val krwRe = Regex("([0-9][0-9,]{2,})\\s*원")
    private val krwWonRe = Regex("(?:₩|KRW)\\s*([0-9][0-9,]{2,})", RegexOption.IGNORE_CASE)
    private val dateRe = Regex("(20\\d{2})[-./년]\\s*(\\d{1,2})[-./월]\\s*(\\d{1,2})")
    // v1.36: "MU268"·"MU 268"·"7C101" 같은 편명도 잡는다(공백은 flightOf 에서 뗀다)
    private val flightRe = Regex("\\b([A-Z][A-Z0-9]\\s?\\d{3,4})\\b")
    // v1.31: 롯데 모바일 출입국정보 라벨은 "출국정보"(값 예: "16:05 / MU268 / 인천공항 T1")
    // v1.36: 출국시각·비행시간·탑승시각 라벨도 받는다
    private val timeRe = Regex("(?:출발|탑승|출국\\s*시간|출국\\s*정보|출국\\s*일시|출국\\s*시각|비행\\s*시간|항공\\s*편\\s*시간)[^0-9]{0,8}([01]?\\d|2[0-3]):([0-5]\\d)")

    /** 편명에서 공백을 떼고 돌려준다. 없으면 "". */
    private fun flightOf(text: String): String =
        flightRe.find(text)?.groupValues?.get(1)?.replace(" ", "") ?: ""

    /**
     * v1.36: 영수증 OCR·텍스트 붙여넣기 정규화.
     *  - 전각 문자·전각 공백을 반각으로 바꾼다(：＄￦０-９Ａ-Ｚ 등)
     *  - 전각 ￥·￦ 는 ₩ 로 맞춰 원화 가격 인식에 걸리게 한다
     *  - \r\n·\r·탭을 정리한다
     */
    fun normalizeReceiptText(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val c = when (ch) {
                '\u00A0', '\u3000' -> ' '
                '\uFF04' -> '$'
                '\uFFE5', '\uFFE6' -> '₩'
                '：' -> ':'
                '，' -> ','
                '．' -> '.'
                '／' -> '/'
                '－' -> '-'
                '（' -> '('
                '）' -> ')'
                '＊' -> '*'
                '～' -> '~'
                '＋' -> '+'
                '＃' -> '#'
                '％' -> '%'
                else -> when (ch) {
                    in '\uFF10'..'\uFF19' -> '0' + (ch - '\uFF10')
                    in '\uFF21'..'\uFF3A' -> 'A' + (ch - '\uFF21')
                    in '\uFF41'..'\uFF5A' -> 'a' + (ch - '\uFF41')
                    else -> ch
                }
            }
            sb.append(c)
        }
        return sb.toString().replace("\r\n", "\n").replace('\r', '\n').replace('\t', ' ')
    }

    // 받은/끝난 상태를 먼저 본다 (주문완료와 같이 적힌 카드에서 완료를 놓치지 않게)
    // "인도장 도착"·"운송중"·"상품준비중"은 아직 받지 않은 진행 상태다.
    private val receivedWords = listOf(
        "수령완료", "인도완료", "교환완료", "출국완료", "결제취소", "환불완료", "취소완료",
        "주문취소", "구매취소", "반품완료", "배송완료",
        // 신세계 주문상태: 취소접수·취소처리중·결제실패는 더 이상 챙길 주문이 아니다
        "취소접수", "취소처리중", "결제실패"
    )
    private val activeWords = listOf(
        "주문완료", "결제완료", "상품준비중", "상품준비", "인도준비", "배송중", "운송중",
        "인도장도착", "교환권발급완료", "교환권발급", "수령대기", "수령예정", "인도대기", "인도예정",
        // 신라면세점 주문상태: 인도장에서 받을 수 있는 상태지만 아직 수령 전이다
        "인도가능",
        "주문접수", "결제대기", "출국대기",
        // 신세계 주문상태: 상품이동중·상품미인도·미인도반입은 아직 받지 않은 주의/진행 상태
        // ("미인도"가 "상품미인도"를 품으므로 더 긴 단어를 먼저 둔다)
        // 롯데 모바일 주문상태 '상품이동'은 '상품이동중'과 별개 단어라 뒤에 둔다
        "상품이동중", "상품이동", "상품미인도", "미인도반입", "미인도", "미수령"
    )
    private val statusWords = receivedWords + activeWords

    /**
     * 상태 판정. 주문내역 화면 위쪽 상태 필터(전체·주문완료·수령완료…)나
     * 안내 문구에 적힌 "수령완료"를 이 주문의 상태로 오인하면 주문완료 건이
     * 수령완료로 숨겨진다. 그래서 한 줄에 상태 단어가 여럿 있거나 필터·조회
     * 문맥인 줄은 버리고, 상태 라벨 줄과 짧은 상태 줄만 본다.
     */
    fun detectStatus(text: String): String {
        val lines = text.split('\n', '|').map { it.trim() }.filter { it.isNotBlank() }
        fun compact(s: String) = s.replace(" ", "")
        fun wordsIn(line: String): List<String> {
            val c = compact(line)
            // "상품준비중"과 "상품준비"처럼 겹치는 단어는 더 긴 하나만 센다
            // (두 개로 세면 카드 배지가 필터 줄로 오인되어 통째로 버려진다)
            val found = mutableListOf<String>()
            for (w in statusWords) if (c.contains(w) && found.none { it.contains(w) }) found.add(w)
            return found
        }
        fun isFilterLine(line: String): Boolean {
            val c = compact(line)
            if (wordsIn(line).size >= 2) return true
            return listOf("전체", "조회", "필터", "상태별", "주문상태별", "기간", "개월")
                .any { c.contains(it) } && wordsIn(line).isNotEmpty()
        }
        val usable = lines.filterNot { isFilterLine(it) }
        // 1) "주문상태 수령완료" 같은 짧은 라벨 줄이 가장 확실하다.
        //    안내 문장("주문 상태가 '상품 준비 중'으로 표시…")은 길어서 제외한다.
        for (line in usable) {
            val c = compact(line)
            if (c.contains("상태") && c.length <= 30) {
                val w = wordsIn(line).firstOrNull()
                if (w != null) return w
            }
        }
        // 2) 상태 단어만 있는 짧은 줄 (카드 배지)
        val badge = usable.filter { line ->
            val c = compact(line)
            if (c.length > 12) return@filter false
            // 상태 단어 외의 수식어가 4글자를 넘으면 배지가 아니라 안내 문장이다
            wordsIn(line).any { c.length - it.length <= 4 }
        }.flatMap { wordsIn(it) }
        if (badge.isNotEmpty()) {
            // 배지에 주문완료와 수령완료가 따로 있으면 실제 완료를 우선한다
            return receivedWords.firstOrNull { it in badge }
                ?: activeWords.firstOrNull { it in badge } ?: badge.first()
        }
        // 3) 긴 줄 속 상태는 주문완료 같은 진행 상태를 먼저 본다.
        //    안내 문장 속 "수령완료 시…" 같은 표현에 끌려가지 않게 하기 위함이다.
        val inLong = usable.flatMap { wordsIn(it) }
        return activeWords.firstOrNull { it in inLong }
            ?: receivedWords.firstOrNull { it in inLong } ?: ""
    }

    private val buttonWords = listOf(
        "상세보기", "주문상세", "교환권", "취소신청", "조회", "장바구니", "바로구매",
        "리뷰", "배송조회", "더보기", "펼치기", "닫기", "이전", "다음", "목록",
        "주문내역", "주문/인도내역", "주문·취소내역", "구매내역", "인도내역"
    )
    private val labelWords = listOf(
        "주문번호", "주문일", "주문일자", "구매일", "결제일", "수령일", "수령예정일",
        "출국일", "인도일", "인도장", "수령장소", "수령처", "항공편", "편명",
        "결제금액", "총금액", "합계", "소계", "총액", "할인금액", "적립금", "쿠폰",
        "수량", "옵션", "브랜드", "상태", "온라인", "오프라인", "인터넷면세점",
        "정가", "정상가", "할인가", "판매가", "금액", "가격",
        "교환권번호", "교환권 번호", "인도번호", "픽업번호", "출국정보", "주문상태"
    )

    private val junkKw = listOf(
        "ssgdf서비스", "ssgdf 서비스", "마이픽", "mypick", "카테고리",
        "멤버십", "등급혜택", "출석체크", "이벤트", "기획전", "고객센터", "이용약관"
    )

    // ---- 버튼/UI 문구 블랙리스트 ----
    // 예전 버전이 신세계 오프라인 카드의 버튼 글자를 상품명으로 저장한 문제(2026-12-25 실기기 확인).
    // 이런 문구는 상품명 후보로도, 저장된 제목으로도 절대 쓰지 않는다.
    private val uiExactNames = listOf(
        "전자영수증", "전자영수증보기", "전자영수증/교환권보기", "교환권", "교환권보기",
        "교환권조회", "출국정보", "출국정보변경", "선택", "상세보기", "주문상세", "주문상세보기",
        "더보기", "목록", "닫기", "영수증", "영수증보기", "구매내역", "주문내역",
        "주문/인도내역", "주문·인도내역", "인도내역", "주문취소", "취소신청", "장바구니",
        "바로구매", "리뷰", "배송조회", "펼치기", "이전", "다음"
    )
    private val uiContainsNames = listOf(
        "전자영수증", "교환권보기", "출국정보변경", "상세보기", "영수증보기"
    )

    private fun compactUi(s: String): String = s.replace(Regex("[\\s/·|\\-_]+"), "")

    /** 버튼/UI 문구를 상품명으로 오인한 값인지. */
    fun isUiTextName(raw: String): Boolean {
        val c = compactUi(raw).lowercase()
        if (c.isEmpty()) return false
        if (uiExactNames.any { compactUi(it).lowercase() == c }) return true
        return uiContainsNames.any { c.contains(compactUi(it).lowercase()) }
    }

    /** v1.32: 상태 값이 실제 주문 상태어(수령완료·인도완료·취소완료·주문완료 등)인지. */
    fun isClearStatus(status: String): Boolean {
        val c = status.replace(" ", "")
        if (c.isBlank()) return false
        return statusWords.any { c.contains(it) }
    }

    /**
     * v1.32: 상세(가격·교환권·상품명)를 못 읽고 주문번호+상태만 읽힌 요약 카드의 표시 이름.
     * 예) "롯데면세점 주문 #2609650000000001 (인도완료)"
     */
    fun placeholderName(store: String, orderNo: String, status: String = ""): String {
        val s = store.ifBlank { "면세점" }
        val base = if (orderNo.isNotBlank()) "$s 주문 #$orderNo" else "$s 주문"
        val st = status.trim()
        return if (st.isNotBlank()) "$base ($st)" else base
    }

    /** v1.32: placeholderName 으로 만든 요약 항목 이름인지. */
    fun isPlaceholderName(name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty()) return false
        return n.contains(" 주문 #") || Regex("^\\S+ 주문 \\(.+").containsMatchIn(n)
    }

    /**
     * 유효 주문 판정: 상품명·가격·교환권 중 최소 2개 이상 있어야 한다.
     * (신세계 오프라인 목록에 섞여 있는 빈/안내 li.frmSel 한 건이 '13건'으로 세어지던 문제 방지)
     * v1.32: 주문번호 + 명확한 상태어(인도완료·취소완료·주문완료…)를 실제로 읽은 요약 카드는
     *        가격·교환권이 아직 없어도 최소 1건으로 보존한다. (쓰레기 카드는 isJunkItem 단계에서 계속 차단)
     */
    fun isValidOrder(p: Purchase): Boolean {
        var score = 0
        if (p.name.isNotBlank() && !isUiTextName(p.name)) score++
        if (p.priceUsd > 0.0 || p.priceKrw > 0.0) score++
        if (p.voucherNo.isNotBlank()) score++
        if (score >= 2) return true
        if (p.orderNo.isNotBlank() && isClearStatus(p.status) &&
            p.name.isNotBlank() && !isUiTextName(p.name)) return true
        return false
    }

    /**
     * 저장된 purchases.json을 불러올 때 1회 자동 교정.
     *  - UI 문구로 저장된 제목("전자영수증 / 교환권 보기" 등)은 비워 상품명 없음으로 두고 직접 고치게 한다
     *  - 구매일과 같은 값으로 잘못 들어간, 지난 미수령 출국일은 비워 '출국 지남' 오표시를 막는다
     *  - 같은 주문(교환권/주문번호)이 중복이면 이름이 있는 쪽을 남긴다
     * 반환값: 하나라도 고쳤으면 true.
     */
    fun sanitizeStored(list: MutableList<Purchase>, today: LocalDate = LocalDate.now()): Boolean {
        var changed = false
        val todayIso = today.toString()
        for (p in list) {
            if (p.name.isNotBlank() && isUiTextName(p.name)) { p.name = ""; changed = true }
            if (p.isPendingPickup() && p.pickupDate.isNotBlank() && p.pickupDate == p.purchaseDate &&
                PurchaseStats.isValidDate(p.pickupDate) && p.pickupDate < todayIso) {
                p.pickupDate = ""; changed = true
            }
        }
        // 같은 주문 중복 정리: 이름 있는 쪽을 남기고, 빈 정보는 서로 채운다
        val keep = mutableListOf<Purchase>()
        for (p in list) {
            val keyId = orderIdentity(p)
            if (keyId == null) { keep.add(p); continue }
            val idx = keep.indexOfFirst { orderIdentity(it) == keyId }
            if (idx < 0) { keep.add(p); continue }
            val e = keep[idx]
            // v1.35: 수기 입력으로 직접 넣은 항목(manualStatus)은 같은 교환권/주문번호라도 합치지 않는다.
            // (한 주문에 여러 상품을 수기 등록할 수 있어야 하므로)
            if (e.manualStatus || p.manualStatus) { keep.add(p); continue }
            when {
                e.name.isBlank() && p.name.isNotBlank() -> {
                    if (e.manualStatus) p.manualStatus = true
                    keep[idx] = p; changed = true
                }
                e.name.isNotBlank() && p.name.isBlank() -> {
                    if (p.manualStatus) e.manualStatus = true
                    changed = true
                }
                // v1.32: 같은 주문의 '주문 #번호' 요약 항목보다 진짜 상세 항목을 남긴다
                isPlaceholderName(e.name) && p.name.isNotBlank() && !isPlaceholderName(p.name) -> {
                    if (e.manualStatus) p.manualStatus = true
                    keep[idx] = p; changed = true
                }
                else -> {
                    var filled = false
                    fun fill(old: String, new: String): String =
                        if (old.isBlank() && new.isNotBlank()) { filled = true; new } else old
                    e.brand = fill(e.brand, p.brand)
                    e.option = fill(e.option, p.option)
                    e.channel = fill(e.channel, p.channel)
                    e.orderNo = fill(e.orderNo, p.orderNo)
                    e.voucherNo = fill(e.voucherNo, p.voucherNo)
                    e.location = fill(e.location, p.location)
                    e.imageUrl = fill(e.imageUrl, p.imageUrl)
                    e.productUrl = fill(e.productUrl, p.productUrl)
                    e.manualStatus = e.manualStatus || p.manualStatus
                    e.flightNo = fill(e.flightNo, p.flightNo)
                    e.departureTime = fill(e.departureTime, p.departureTime)
                    e.terminal = fill(e.terminal, p.terminal)
                    e.pickupDate = fill(e.pickupDate, p.pickupDate)
                    e.purchaseDate = fill(e.purchaseDate, p.purchaseDate)
                    if (e.priceUsd <= 0 && p.priceUsd > 0) { e.priceUsd = p.priceUsd; filled = true }
                    if (e.priceKrw <= 0 && p.priceKrw > 0) { e.priceKrw = p.priceKrw; filled = true }
                    if (filled) changed = true
                    changed = true // 중복 한 건을 합쳤으니 목록이 바뀐 것
                }
            }
        }
        if (keep.size != list.size) {
            list.clear(); list.addAll(keep); changed = true
        }
        return changed
    }

    private fun orderIdentity(p: Purchase): String? = when {
        p.voucherNo.isNotBlank() -> "V|" + p.person + "|" + p.store + "|" + p.voucherNo
        p.orderNo.isNotBlank() -> "O|" + p.person + "|" + p.store + "|" + p.orderNo
        else -> null
    }

    fun isJunkItem(p: Purchase): Boolean = junkRule(p).isNotBlank()

    /**
     * isJunkItem 으로 걸린 규칙 이름 (v1.31 진단용 — 상품명은 남기지 않고 규칙 이름만).
     * 안 걸리면 "".
     */
    fun junkRule(p: Purchase): String {
        val n = (p.brand + " " + p.name).lowercase().replace(Regex("\\s+"), " ").trim()
        val compact = n.replace(" ", "")
        if (n.isBlank() || compact == "ssgdf" || compact.startsWith("ssgdf")) return "ssgdf"
        // 마이픽 안내 자체는 제외하되, 안내 문구와 실제 주문이 같은
        // 컨테이너에 있어 상품명에 약한 안내 단어가 섞인 경우는 살린다
        if (compact.contains("마이픽") || compact.contains("mypick")) return "mypick"
        val weakKw = junkKw.filter { it !in listOf("ssgdf서비스", "ssgdf 서비스", "마이픽", "mypick") }
        weakKw.firstOrNull { compact == it.replace(" ", "") }?.let { return "kw:" + it }
        if (p.priceUsd in 0.01..1.0 && p.priceKrw <= 0 &&
            (n.contains("서비스") || n.contains("픽") || n.contains("쿠폰") ||
                weakKw.any { compact.contains(it.replace(" ", "")) })) return "servicePrice"
        if (p.name.length <= 2 && p.brand.isBlank()) return "shortName"
        return ""
    }

    /**
     * 이미 저장된 가짜 항목 정리용(좁게 본다).
     * 신세계 주문내역 팝업/안내 카드("SSGDF서비스 - 마이픽 $1")가
     * 예전 버전에서 저장된 경우만 지우고, 사용자가 직접 넣은
     * 일반 상품은 건드리지 않는다.
     */
    fun isStoredJunk(p: Purchase): Boolean {
        val n = (p.brand + " " + p.name).lowercase().replace(Regex("\\s+"), "")
        if (n.contains("ssgdf") || n.contains("마이픽") || n.contains("mypick")) return true
        return p.priceUsd in 0.01..1.0 && p.priceKrw <= 0 &&
            (n.contains("서비스") || n.contains("카테고리"))
    }

    fun detectStore(text: String, hint: String = ""): String {
        if (hint.isNotBlank()) return hint
        for (i in stores.indices) if (text.contains(storeKeys[i])) return stores[i]
        return ""
    }

    /** 온라인/오프라인 구분. 인도장(공항)은 수령 장소일 뿐 오프라인 구매가 아니다. */
    fun detectChannel(text: String, hint: String = ""): String {
        val offline = listOf("오프라인", "매장구매", "매장 구매", "시내점", "공항점", "현장구매", "현장 구매", "오프라인주문")
        val online = listOf("온라인", "인터넷면세점", "온라인주문", "모바일주문", "웹주문", "온라인몰")
        if (hint == "출국장" || hint == "입국장" || hint == "오프라인 입국장") return hint
        val hasOff = offline.any { text.contains(it) }
        val hasOn = online.any { text.contains(it) }
        // 탭 라벨이 함께 적힌 글에서는 어느 쪽인지 단정하지 않고 힌트를 따른다
        if (hasOff && hasOn) return hint
        if (hasOff) return "오프라인"
        if (hasOn) return "온라인"
        return hint
    }

    fun parse(
        text: String, storeHint: String = "", channelHint: String = "",
        forceChannel: Boolean = false, today: LocalDate = LocalDate.now()
    ): List<Purchase> {
        val raw = normalizeReceiptText(text)
        val full = raw.substringAfter("===FULL===", raw)
        val store = detectStore(full, storeHint)
        // 웹 주문내역에서 가져온 건은 기본 온라인으로 본다 (호출 쪽 hint)
        // 탭 기준으로 읽은 경우 전체 텍스트의 탭 라벨(온라인/오프라인 동시 표기)에
        // 끌려가지 않게 탭 구분을 강제한다
        val globalChannel = if (forceChannel) channelHint else detectChannel(full, channelHint)
        // v1.37: 항공권·e티켓·예약 문자에 적힌 출국일·편명·출발시간·터미널도 함께 뽑는다
        val flightInfo = FlightTextParser.extract(full, today)
        val ctx = Context(
            store = store,
            channel = globalChannel,
            // 전체 화면의 첫 주문번호를 모든 상품에 물려주면 주문이 섞이므로 물려주지 않는다
            orderNo = "",
            pickupDate = labeledDate(full, PICKUP_DATE_LABELS)
                ?: flightInfo.date.takeIf { flightInfo.dateStrong && it.isNotBlank() } ?: "",
            purchaseDate = labeledDate(full, listOf("주문일", "주문일자", "구매일", "결제일")) ?: "",
            flight = flightOf(full).ifBlank { flightInfo.flight },
            location = "",
            departureTime = findDepartureTime(full),
            terminal = flightInfo.terminalMemo(),
            forceChannel = forceChannel,
            today = today
        )

        if (raw.contains("===ITEM===")) {
            val blocks = raw.substringBefore("===FULL===")
                .split("===ITEM===").map { it.trim() }.filter { it.isNotBlank() }
            val items = dedupe(blocks.mapNotNull { parseBlock(it, ctx) }).filterNot { isJunkItem(it) }
            val named = items.count { it.name.isNotBlank() && !it.name.endsWith("구매") }
            if (items.isNotEmpty() && named >= (items.size + 1) / 2) return items.take(50)
            val plain = parsePlain(full, ctx).filterNot { isJunkItem(it) }
            if (plain.count { it.name.isNotBlank() } > named) return plain
            if (items.isNotEmpty()) return items.take(50)
            return plain
        }
        return parsePlain(full, ctx).filterNot { isJunkItem(it) }
    }

    private val PICKUP_DATE_LABELS = listOf(
        "출국일", "출국일자", "출국예정일", "출국일시", "출국정보", "탑승일", "탑승일시",
        "수령일", "수령예정일", "인도일", "인도예정일"
    )
    private val PURCHASE_DATE_LABELS = listOf("주문일", "주문일자", "구매일", "결제일")

    private data class Context(
        val store: String, val channel: String, val orderNo: String,
        val pickupDate: String, val purchaseDate: String,
        val flight: String, val location: String,
        val departureTime: String = "",
        val forceChannel: Boolean = false,
        val terminal: String = "",
        val today: LocalDate = LocalDate.now()
    )

    /** 카드 한 장(또는 주문 한 건) 블록에서 상세 정보를 뽑는다. */
    private fun parseBlock(block: String, ctx: Context): Purchase? {
        val lines = block.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return null
        val hintName = lines.firstOrNull { it.startsWith("NAMEHINT:") }
            ?.removePrefix("NAMEHINT:")?.trim() ?: ""
        val hintImg = lines.firstOrNull { it.startsWith("IMG:") }
            ?.removePrefix("IMG:")?.trim() ?: ""
        val hintLink = lines.firstOrNull { it.startsWith("LINK:") }
            ?.removePrefix("LINK:")?.trim() ?: ""
        val orderMeta = lines.firstOrNull { it.startsWith("ORDERMETA:") }?.removePrefix("ORDERMETA:")?.trim() ?: ""
        val bodyLines = lines.filter {
            !it.startsWith("NAMEHINT:") && !it.startsWith("IMG:") &&
                !it.startsWith("ORDERMETA:") && !it.startsWith("LINK:")
        }
        val body = bodyLines.joinToString("\n")
        // 주문번호·출국일·인도장 같은 주문 공통 정보는 카드 바깥(부모 영역)에서 온
        // ORDERMETA에 있는 경우가 많아, 이 값들도 함께 본다.
        val metaBody = if (orderMeta.isBlank()) body else body + "\n" + orderMeta
        // v1.37: 카드 안의 항공권/e티켓 정보(출국일·편명·출발시간·터미널) 보강
        val flightInfo = FlightTextParser.extract(metaBody, ctx.today)

        val (saleUsd, listUsd) = usdPrices(body)
        val krw = krwPrice(body)
        // v1.31: '결제금액 $x' 요약 줄이 있어도 상품명(NAMEHINT·본문)이 있으면 버리지 않는다.
        //   (롯데 모바일 주문 아코디언 dt 요약에는 결제금액 줄이 있고 상품명은 접힌 dd 안에 있다)
        //   상품명이 없으면 아래 name.isBlank() 에서 이미 버려진다.

        var brand = Regex("(?:브랜드|BRAND)[:\\s]*([^\\n|/]{1,30})", RegexOption.IGNORE_CASE)
            .find(body)?.groupValues?.get(1)?.trim() ?: ""
        var name = cleanName(hintName)
        if (name.isBlank() || isBadName(name)) name = bestNameLine(bodyLines) ?: ""
        // [브랜드] 상품명 형태면 브랜드를 분리한다
        val bracket = Regex("^\\[([^\\]]{1,30})\\]\\s*(.+)$").find(name)
        if (bracket != null) {
            if (brand.isBlank()) brand = bracket.groupValues[1].trim()
            name = bracket.groupValues[2].trim()
        }
        // v1.32: 상세(가격·교환권) 없이 주문번호+상태만 읽힌 롯데 요약 카드는 버리지 않고 요약 이름으로 보존한다
        val blockVoucher = findVoucherNo(metaBody)
        val blockNoDetail = saleUsd <= 0 && krw <= 0 && blockVoucher.isBlank()
        val weakSummaryName = hintName.isBlank() && name.length <= 3
        if (name.isBlank() || (blockNoDetail && weakSummaryName)) {
            val sumOrderNo = findOrderNo(metaBody).ifBlank { ctx.orderNo }
            val sumStatus = detectStatus(metaBody)
            if (blockNoDetail && sumOrderNo.isNotBlank() && isClearStatus(sumStatus)) {
                name = placeholderName(detectStore(body, ctx.store), sumOrderNo, sumStatus)
                brand = ""
            } else if (name.isBlank()) return null
        }
        // 가격 표기가 없는 오프라인 카드도 주문 메타가 있으면 수집한다
        if (saleUsd <= 0 && krw <= 0) {
            val hasMeta = findOrderNo(metaBody).isNotBlank() ||
                findVoucherNo(metaBody).isNotBlank() ||
                firstDate(metaBody).isNotBlank() ||
                flightRe.containsMatchIn(metaBody) ||
                findLocation(metaBody).isNotBlank() ||
                statusWords.any { metaBody.replace(" ", "").contains(it) }
            if (!hasMeta) return null
        }

        val purchaseDate = labeledDate(metaBody, PURCHASE_DATE_LABELS) ?: ctx.purchaseDate
        val pickupDate = labeledDate(metaBody, PICKUP_DATE_LABELS)
            ?: flightInfo.date.takeIf { flightInfo.dateStrong && it.isNotBlank() && it != purchaseDate }
            ?: firstDate(metaBody).takeIf { it.isNotBlank() && it != purchaseDate }
            ?: ctx.pickupDate

        return Purchase(
            id = UUID.randomUUID().toString(),
            name = name,
            brand = brand,
            option = findOption(bodyLines, name),
            store = detectStore(body, ctx.store),
            channel = blockChannel(body, ctx),
            orderNo = findOrderNo(metaBody).ifBlank { ctx.orderNo },
            quantity = findQty(body),
            priceUsd = saleUsd,
            listPriceUsd = listUsd,
            priceKrw = krw,
            pickupDate = pickupDate,
            purchaseDate = purchaseDate,
            flightNo = flightOf(metaBody).ifBlank { flightInfo.flight }.ifBlank { ctx.flight },
            location = findLocation(metaBody).ifBlank { ctx.location },
            status = detectStatus(metaBody),
            departureTime = findDepartureTime(metaBody).ifBlank { ctx.departureTime },
            imageUrl = cleanImageUrl(hintImg, ctx.store),
            voucherNo = blockVoucher,
            productUrl = cleanImageUrl(hintLink, ctx.store),
            terminal = flightInfo.terminalMemo().ifBlank { ctx.terminal }
        )
    }

    /** 일반 텍스트: 가격 줄을 기준으로 위아래 줄에서 상품명·상세를 복원한다. */
    private fun parsePlain(text: String, ctx: Context): List<Purchase> {
        val lines = text.lines().map { it.trim() }
        val items = mutableListOf<Purchase>()

        // USD 가격 줄이 기준, 없으면 원화 가격 줄(원·₩)이 기준
        var anchors = lines.indices.filter { usdRe.containsMatchIn(lines[it]) && !isTotalLine(lines[it]) }
        val useUsd = anchors.isNotEmpty()
        if (!useUsd) anchors = lines.indices.filter {
            (krwRe.containsMatchIn(lines[it]) || krwWonRe.containsMatchIn(lines[it])) && !isTotalLine(lines[it])
        }
        // v1.36: 영수증처럼 "상품명 / 가격 / 상품명 / 가격"이 붙어 있는 글에서
        //   앞 상품 이름·가격이 뒤 상품에 섞이지 않도록 상품명 줄과 이미 쓴 이름을 기억한다.
        val strippedLines = lines.map {
            cleanName(it.replace(usdRe, " ").replace(krwRe, " ").replace(krwWonRe, " "))
        }
        val nameBearing = lines.indices.filter { nameScore(strippedLines[it]) > 0 }.toSet()
        val usedNameLines = mutableSetOf<Int>()

        for (idx in anchors) {
            val line = lines[idx]
            val windowStart = maxOf(0, idx - 10)
            val window = lines.subList(windowStart, minOf(lines.size, idx + 8))
            val windowText = window.joinToString("\n")
            // 가격은 가까운 줄에서만 (옆 상품 가격이 섞이지 않게)
            val prevAnchor = anchors.lastOrNull { it < idx }
            val nextAnchor = anchors.firstOrNull { it > idx }
            var priceStart = maxOf(0, idx - 3)
            var priceEnd = minOf(lines.size, idx + 4)
            if (prevAnchor != null && prevAnchor > priceStart && nameBearing.any { it in (prevAnchor + 1) until idx }) {
                priceStart = prevAnchor + 1
            }
            if (nextAnchor != null && nextAnchor < priceEnd && nameBearing.any { it in (idx + 1) until nextAnchor }) {
                priceEnd = nextAnchor
            }
            val priceText = lines.subList(priceStart, priceEnd).joinToString("\n")
            val (saleUsd, listUsd) = if (useUsd) usdPrices(priceText) else 0.0 to 0.0
            // 정가 줄(더 큰 금액만 있는 줄)은 할인가 줄에서 한 건으로 만든다
            if (useUsd) {
                val linePrices = usdRe.findAll(line).mapNotNull {
                    it.groupValues[1].replace(",", "").toDoubleOrNull()
                }.toList()
                if (linePrices.isNotEmpty() && linePrices.min() > saleUsd && saleUsd > 0) continue
                if (saleUsd <= 0) continue
            }
            val krw = krwPrice(priceText)
            if (!useUsd && krw <= 0) continue

            var brand = Regex("(?:브랜드|BRAND)[:\\s]*([^\\n|/]{1,30})", RegexOption.IGNORE_CASE)
                .find(windowText)?.groupValues?.get(1)?.trim() ?: ""
            val pick = bestNamePick(
                window, idx - windowStart,
                usedNameLines.map { it - windowStart }.toSet()
            ) ?: continue
            usedNameLines.add(windowStart + pick.index)
            var name = pick.name
            val bracket = Regex("^\\[([^\\]]{1,30})\\]\\s*(.+)$").find(name)
            if (bracket != null) {
                if (brand.isBlank()) brand = bracket.groupValues[1].trim()
                name = bracket.groupValues[2].trim()
            }
            val purchaseDate = labeledDate(windowText, PURCHASE_DATE_LABELS) ?: ctx.purchaseDate
            val flightInfo = FlightTextParser.extract(windowText, ctx.today)
            items.add(Purchase(
                id = UUID.randomUUID().toString(),
                name = name,
                brand = brand,
                option = findOption(window, name),
                store = ctx.store,
                channel = if (ctx.forceChannel) ctx.channel else detectChannel(windowText, ctx.channel),
                orderNo = findOrderNo(windowText).ifBlank { ctx.orderNo },
                quantity = findQty(windowText),
                priceUsd = saleUsd,
                listPriceUsd = listUsd,
                priceKrw = krw,
                pickupDate = labeledDate(windowText, PICKUP_DATE_LABELS)
                    ?: flightInfo.date.takeIf { flightInfo.dateStrong && it.isNotBlank() && it != purchaseDate }
                    ?: firstDate(windowText).takeIf { it.isNotBlank() && it != purchaseDate }
                    ?: ctx.pickupDate,
                purchaseDate = purchaseDate,
                flightNo = flightOf(windowText).ifBlank { flightInfo.flight }.ifBlank { ctx.flight },
                location = findLocation(windowText).ifBlank { ctx.location },
                status = detectStatus(windowText),
                departureTime = findDepartureTime(windowText).ifBlank { ctx.departureTime },
                voucherNo = findVoucherNo(windowText),
                terminal = flightInfo.terminalMemo().ifBlank { ctx.terminal }
            ))
            if (items.size >= 50) break
        }

        val result = dedupe(items).filterNot { isJunkItem(it) }
        if (result.isNotEmpty()) return result
        val noPrice = parsePlainNoPrice(text, ctx)
        if (noPrice.isNotEmpty()) return noPrice
        // 마지막 폴백: 총액 한 건이라도 (이름은 못 찾은 상태로 표시)
        val total = usdRe.findAll(text).mapNotNull {
            it.groupValues[1].replace(",", "").toDoubleOrNull()
        }.maxOrNull()
        // $1짜리 서비스 안내(마이픽 등)만 있는 화면은 주문이 아니다
        if (total != null && total > 1.0) {
            return listOf(Purchase(
                id = UUID.randomUUID().toString(),
                name = if (ctx.store.isNotBlank()) ctx.store + " 구매 (상품명 미확인)" else "면세점 구매 (상품명 미확인)",
                store = ctx.store, channel = ctx.channel, orderNo = findOrderNo(text),
                priceUsd = total, pickupDate = ctx.pickupDate,
                purchaseDate = ctx.purchaseDate, flightNo = ctx.flight, location = ctx.location,
                voucherNo = findVoucherNo(text), departureTime = ctx.departureTime, terminal = ctx.terminal
            ))
        }
        return emptyList()
    }

    /** 가격 줄이 없는 일반 텍스트: 주문번호 줄 주변에서 상품명을 복원한다. */
    private fun parsePlainNoPrice(text: String, ctx: Context): List<Purchase> {
        val lines = text.lines().map { it.trim() }
        val items = mutableListOf<Purchase>()
        for (idx in lines.indices) {
            if (!lines[idx].contains("주문번호")) continue
            val orderNo = findOrderNo(lines[idx])
            if (orderNo.isBlank()) continue
            val from = maxOf(0, idx - 8)
            val window = lines.subList(from, minOf(lines.size, idx + 6))
            val windowText = window.joinToString("\n")
            val windowStatus = detectStatus(windowText)
            val windowVoucher = findVoucherNo(windowText)
            val windowPrice = usdRe.containsMatchIn(windowText) || krwRe.containsMatchIn(windowText) ||
                krwWonRe.containsMatchIn(windowText)
            var name = bestNameLine(window, idx - from) ?: ""
            // v1.32: 가격·교환권 없이 상품명이 없거나 3글자 이하 조각만 읽혔으면 주문번호+상태만 읽힌 요약 카드로 보고 이름을 채운다
            if (!windowPrice && windowVoucher.isBlank() &&
                (name.isBlank() || name.length <= 3) && isClearStatus(windowStatus)) {
                name = placeholderName(ctx.store, orderNo, windowStatus)
            }
            if (name.isBlank()) continue
            var brand = ""
            val bracket = Regex("^\\[([^\\]]{1,30})\\]\\s*(.+)$").find(name)
            if (bracket != null) {
                brand = bracket.groupValues[1].trim()
                name = bracket.groupValues[2].trim()
            }
            val purchaseDate = labeledDate(windowText, PURCHASE_DATE_LABELS) ?: ctx.purchaseDate
            val flightInfo = FlightTextParser.extract(windowText, ctx.today)
            items.add(Purchase(
                id = UUID.randomUUID().toString(),
                name = name, brand = brand,
                option = findOption(window, name),
                store = ctx.store,
                channel = if (ctx.forceChannel) ctx.channel else detectChannel(windowText, ctx.channel),
                orderNo = orderNo,
                quantity = findQty(windowText),
                pickupDate = labeledDate(windowText, PICKUP_DATE_LABELS)
                    ?: flightInfo.date.takeIf { flightInfo.dateStrong && it.isNotBlank() && it != purchaseDate }
                    ?: firstDate(windowText).takeIf { it.isNotBlank() && it != purchaseDate }
                    ?: ctx.pickupDate,
                purchaseDate = purchaseDate,
                flightNo = flightOf(windowText).ifBlank { flightInfo.flight }.ifBlank { ctx.flight },
                location = findLocation(windowText).ifBlank { ctx.location },
                status = windowStatus,
                departureTime = findDepartureTime(windowText).ifBlank { ctx.departureTime },
                voucherNo = windowVoucher,
                terminal = flightInfo.terminalMemo().ifBlank { ctx.terminal }
            ))
            if (items.size >= 50) break
        }
        return dedupe(items).filterNot { isJunkItem(it) }
    }

    /**
     * 탭 강제 구분: 기본은 탭 기준이되, 카드 자체에 반대 구분이 명시된
     * 경우(예: 온라인 탭 요약 카드의 "오프라인 마이픽")는 그 표기를 따른다.
     */
    private fun blockChannel(body: String, ctx: Context): String {
        if (!ctx.forceChannel) return detectChannel(body, ctx.channel)
        if (ctx.channel == "출국장" || ctx.channel == "입국장" || ctx.channel == "오프라인 입국장") return ctx.channel
        if (ctx.channel == "온라인" && body.contains("오프라인")) return "오프라인"
        if (ctx.channel == "오프라인" && body.contains("온라인") &&
            !body.contains("오프라인")) return "온라인"
        return ctx.channel
    }

    private fun dedupe(items: List<Purchase>): List<Purchase> {
        val seen = mutableSetOf<String>()
        return items.filter {
            val key = it.name.lowercase() + "|" + it.option.lowercase() + "|" +
                it.priceUsd + "|" + it.priceKrw + "|" + it.orderNo + "|" + it.voucherNo
            seen.add(key)
        }
    }

    // ---------- 필드 추출 ----------

    /** (할인가, 정가). 라벨이 있으면 라벨 우선, 없으면 작은 쪽이 할인가. */
    private fun usdPrices(text: String): Pair<Double, Double> {
        // 적립·포인트·환율·배송비·쿠폰할인 줄의 금액은 상품 가격이 아니다
        val skip = Regex("적립|포인트|환율|1달러|배송비|수수료|쿠폰\\s*할인|쿠폰금액")
        val scoped = text.lines().filterNot { skip.containsMatchIn(it) }.joinToString("\n")
        fun labeled(words: List<String>): Double? {
            for (w in words) {
                val m = Regex(w + "[^0-9$]{0,8}(?:US\\$|USD|\\$)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)",
                    RegexOption.IGNORE_CASE).find(scoped)
                if (m != null) return m.groupValues[1].replace(",", "").toDoubleOrNull()
            }
            return null
        }
        val all = usdRe.findAll(scoped).mapNotNull {
            it.groupValues[1].replace(",", "").toDoubleOrNull()
        }.filter { it > 0 }.toList()
        if (all.isEmpty()) return 0.0 to 0.0
        val sale = labeled(listOf("할인가", "판매가", "결제금액", "결제가", "최종가"))
        val list = labeled(listOf("정가", "정상가", "소비자가"))
        val saleVal = sale ?: all.min()
        var listVal = list ?: (all.max().takeIf { it > saleVal } ?: 0.0)
        if (listVal <= saleVal) listVal = 0.0
        return saleVal to listVal
    }

    private fun krwPrice(text: String): Double {
        // 환율·적립·포인트 줄의 원화는 상품 가격이 아니다
        val candidates = text.lines()
            .filter { !it.contains("환율") && !it.contains("적립") && !it.contains("포인트") && !it.contains("1달러") }
            .flatMap { line ->
                (krwRe.findAll(line).mapNotNull {
                    it.groupValues[1].replace(",", "").toDoubleOrNull()
                } + krwWonRe.findAll(line).mapNotNull {
                    it.groupValues[1].replace(",", "").toDoubleOrNull()
                }).toList()
            }.filter { it >= 100 }
        return candidates.maxOrNull() ?: 0.0
    }

    private fun findOrderNo(text: String): String =
        Regex("(?:주문\\s*번호|주문\\s*No\\.?|ORDER\\s*NO\\.?)[:\\s]*([A-Za-z0-9-]{6,})", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.get(1)
            ?: Regex("\\b([A-Z]{1,3}\\d{8,})\\b").find(text)?.groupValues?.get(1) ?: ""

    /** 교환권/인도번호. 신세계 오프라인·출국장 주문과 영수증에 붙는 번호를 뽑는다. */
    private fun findVoucherNo(text: String): String {
        Regex("(?:e?-?\\s*교환권\\s*번호|교환권\\s*No\\.?|인도\\s*번호|인도\\s*No\\.?|픽업\\s*번호|수령\\s*번호)[:\\s]*([A-Za-z0-9-]{4,})", RegexOption.IGNORE_CASE)
            .find(text)?.let { return it.groupValues[1].trim('-') }
        Regex("(?:교환권|인도번호)[^0-9A-Za-z]{0,10}([A-Z0-9][A-Z0-9-]{5,})", RegexOption.IGNORE_CASE)
            .find(text)?.let { return it.groupValues[1].trim('-') }
        return ""
    }

    private fun firstDate(text: String): String =
        dateRe.find(text)?.let { fmtDate(it) } ?: ""

    private fun labeledDate(text: String, labels: List<String>): String? {
        for (label in labels) {
            val idx = text.indexOf(label)
            if (idx >= 0) {
                val m = dateRe.find(text.substring(idx, minOf(text.length, idx + 40)))
                if (m != null) return fmtDate(m)
            }
        }
        return null
    }

    private fun fmtDate(m: MatchResult): String = "%04d-%02d-%02d".format(
        m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()
    )

    private fun findDepartureTime(text: String): String {
        // v1.37: 오전/오후·"10:15 출발"·"출발 10:15" 등 강화된 추출기 먼저
        FlightTextParser.timeOf(text).takeIf { it.isNotBlank() }?.let { return it }
        timeRe.find(text)?.let {
            return it.groupValues[1].padStart(2, '0') + ":" + it.groupValues[2]
        }
        // "출국일시 2027-02-15 16:05" 처럼 라벨 바로 뒤에 날짜가 먼저 오는 경우
        Regex("(?:출국\\s*일시|출국\\s*일자|탑승\\s*일시|탑승\\s*일자|출국\\s*예정일)[^\\n]{0,40}?\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b")
            .find(text)?.let { return it.groupValues[1].padStart(2, '0') + ":" + it.groupValues[2] }
        // 편명이 있는 줄의 시간(예: "2027-02-15 16:05 KE703")
        for (line in text.lines()) {
            if (flightRe.containsMatchIn(line)) {
                Regex("\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b").find(line)?.let {
                    return it.groupValues[1].padStart(2, '0') + ":" + it.groupValues[2]
                }
            }
        }
        return ""
    }

    private fun cleanImageUrl(raw: String, store: String = ""): String {
        // 상대경로(//host/..., /path, path)도 주문 페이지 기준 절대 https URL로 바꿔 둔다
        return ThumbSearch.resolveUrl(raw, ThumbSearch.storeBase(store))
    }

    private fun findLocation(text: String): String {
        val m = Regex("(?:인도장소|수령장소|수령처|수령지|인도장)[:\\s]*([^\\n|]{2,40})")
            .find(text) ?: return ""
        return m.groupValues[1].trim().trim('-', ':')
            .removePrefix("위치").removePrefix(":").trim()
    }

    private fun findQty(text: String): Int =
        Regex("수량\\s*[:x×]?\\s*(\\d+)").find(text)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("[x×]\\s*(\\d+)\\b").find(text)?.groupValues?.get(1)?.toIntOrNull()
            ?: 1

    private fun findOption(lines: List<String>, name: String): String {
        for (line in lines) {
            val t = line.trim()
            if (t == name || t.length < 2 || t.length > 60) continue
            val labeled = Regex("(?:옵션|색상|호수|용량|선택)[:\\s]+(.+)").find(t)
            if (labeled != null) return labeled.groupValues[1].trim()
            // 용량·호수만 있는 줄 (예: 100ml, 21호, 50g x 2)
            if (Regex("^\\d+(\\.\\d+)?\\s*(ml|g|kg|l|호|개입|매|정)(\\s*[x×]\\s*\\d+)?$",
                    RegexOption.IGNORE_CASE).matches(t)) return t
        }
        // 상품명 안의 용량 표기도 옵션으로 보여준다
        return Regex("(\\d+(\\.\\d+)?\\s*(?:ml|g|kg|호))", RegexOption.IGNORE_CASE)
            .find(name)?.groupValues?.get(1)?.replace(" ", "") ?: ""
    }

    // ---------- 상품명 후보 ----------

    // v1.36: 영수증 OCR 줄 앞의 "상품명:"·"품명"·"상품" 같은 라벨과 글머리 기호를 뗀다
    private val nameLabelPrefix = Regex("^(?:상품\\s*명|품\\s*명|상품\\s*이름|제품\\s*명|품\\s*목\\s*명?|상품(?=\\s|:))\\s*:?\\s*")
    private val bulletPrefix = Regex("^[*·•▪▶>]\\s*")

    private fun cleanName(s: String): String {
        val t = s.replace(Regex("\\s+"), " ").trim(' ', '-', ':', '|').replace(bulletPrefix, "")
        return t.replace(nameLabelPrefix, "").trim(' ', '-', ':', '|')
    }

    private fun isTotalLine(line: String): Boolean =
        listOf("합계", "총액", "총금액", "결제금액", "TOTAL", "소계", "총 결제")
            .any { line.contains(it, true) } && !line.contains("상품")

    private fun isTotalOnly(lines: List<String>): Boolean =
        lines.any { isTotalLine(it) } && bestNameLine(lines) == null

    private fun isBadName(name: String): Boolean {
        val t = cleanName(name)
        if (t.length < 2 || t.length > 90) return true
        if (isUiTextName(t)) return true
        // v1.36: 영수증 머리글·안내 문구는 상품명이 아니다
        if (t.contains("영수증") || t.contains("면세한도") || t.contains("고객센터")) return true
        if (t.contains("안내") && (t.contains("인도장") || t.contains("수령") || t.contains("면세품"))) return true
        if (stores.any { t.startsWith(it) } && (t.contains("인도장") || t.contains("주문내역") || t.contains("면세품"))) return true
        // "최종 결제금액", "합계 $120" 같은 금액 요약 줄은 상품명이 아니다 (v1.31)
        if (isTotalLine(t)) return true
        // v1.32: "주문내역 총 1건" 같은 목록 머리글 줄은 상품명이 아니다
        if (t.startsWith("주문내역") || t.startsWith("주문 내역") || Regex("총\\s*\\d+\\s*건").containsMatchIn(t)) return true
        if (junkKw.any { t.lowercase().contains(it) }) return true
        if (usdRe.containsMatchIn(t) || krwRe.containsMatchIn(t) || krwWonRe.containsMatchIn(t)) return true
        if (dateRe.containsMatchIn(t)) return true
        if (flightRe.matches(t)) return true
        if (stores.any { t == it } || storeKeys.any { t == it }) return true
        if (statusWords.any { t == it } || buttonWords.any { t == it }) return true
        if (labelWords.any { t == it || t.startsWith(it + ":") || t.startsWith(it + " ") }) return true
        if (t.all { it.isDigit() || it in ".,-:/() " }) return true
        if (Regex("^수량\\s*\\d+$").matches(t)) return true
        if (t in listOf("온라인", "오프라인", "온라인주문", "오프라인주문", "온라인몰",
                "출국장", "입국장", "오프라인 지점", "오프라인지점")) return true
        // 글자가 거의 없으면 상품명이 아니다
        if (t.count { it.isLetter() } < 2) return true
        return false
    }

    private fun nameScore(line: String): Int {
        val t = cleanName(line)
        if (isBadName(t)) return -1
        var score = 0
        if (t.length in 4..60) score += 3 else if (t.length in 2..90) score += 1
        if (t.any { it in '가'..'힣' }) score += 3
        if (t.count { it.isLetter() } >= 4) score += 2
        if (t.startsWith("[")) score += 2
        if (Regex("\\d+\\s*(ml|g|kg|호|세트)", RegexOption.IGNORE_CASE).containsMatchIn(t)) score += 1
        if (t.contains(" ")) score += 1
        // 가격·날짜·편명이 섞인 줄은 감점 (상품명만 있는 줄 우선)
        if (t.any { it.isDigit() } && t.count { it.isDigit() } > t.length / 3) score -= 2
        return score
    }

    private fun bestNameLine(lines: List<String>, anchorIdx: Int = -1): String? {
        var best: String? = null
        var bestScore = 0
        for ((i, line) in lines.withIndex()) {
            // 한 줄에 상품명+가격이 같이 있으면 가격 부분을 떼고 본다
            val stripped = cleanName(line.replace(usdRe, " ").replace(krwRe, " ").replace(krwWonRe, " "))
            var s = nameScore(stripped)
            if (s > 0 && anchorIdx >= 0) {
                // 가격 줄에서 멀수록, 특히 아래쪽(다음 상품)일수록 감점
                val dist = i - anchorIdx
                s -= if (dist > 0) dist * 2 else -dist / 3
            }
            if (s > bestScore) { bestScore = s; best = stripped }
        }
        return best
    }

    /** v1.36: 상품명 후보와 그 줄 위치. 이미 다른 상품 가격에 쓴 이름 줄은 exclude 로 건너뛴다. */
    private data class NamePick(val index: Int, val name: String, val score: Int)

    private fun bestNamePick(lines: List<String>, anchorIdx: Int, exclude: Set<Int>): NamePick? {
        var best: NamePick? = null
        for ((i, line) in lines.withIndex()) {
            if (i in exclude) continue
            val stripped = cleanName(line.replace(usdRe, " ").replace(krwRe, " ").replace(krwWonRe, " "))
            var s = nameScore(stripped)
            if (s > 0 && anchorIdx >= 0) {
                val dist = i - anchorIdx
                s -= if (dist > 0) dist * 2 else -dist / 3
            }
            if (s > 0 && (best == null || s > best.score)) best = NamePick(i, stripped, s)
        }
        return best
    }
}
