package com.dsa.test06

/**
 * 상품 이미지가 없을 때 보여줄 카테고리 그라디언트 배지 분류.
 * Android 의존 없이 단순 문자열 판정만 한다(단위 테스트 대상).
 */
object ThumbCategory {
    const val PERFUME = "PERFUME"
    const val LIQUOR = "LIQUOR"
    const val BEAUTY = "BEAUTY"
    const val FASHION = "FASHION"
    const val ELECTRONICS = "ELECTRONICS"
    const val FOOD = "FOOD"
    const val DEFAULT = "DEFAULT"

    private val perfume = listOf(
        "향수", "퍼퓸", "코롱", "cologne", "perfume", "오 드", "오드", "edp", "edt",
        "디퓨저", "방향제", "인센스", "룸스프레이"
    )
    private val liquor = listOf(
        "위스키", "와인", "샴페인", "보드카", "진 ", "럼 ", "데킬라", "브랜디", "코냑",
        "맥주", "사케", "청주", "담배", "궐련", "시가", "whisky", "whiskey", "wine",
        "champagne", "vodka", "cognac", "brandy", "tequila",
        "발베니", "맥캘란", "글렌", "조니워커", "버번", "뱅조", "꼬냑"
    )
    private val beauty = listOf(
        "세럼", "크림", "쿠션", "립", "토너", "로션", "마스크", "선크림", "에센스", "앰플",
        "클렌징", "샴푸", "컨디셔너", "헤어", "젤", "겔", "촉촉", "알로에", "스킨", "미스트",
        "파우더", "팩트", "블러셔", "아이섀도", "마스카라", "네일", "핸드크림", "바디",
        "serum", "cream", "toner", "lotion", "lipstick", "cushion", "essence", "ampoule",
        "aloe", "cosmetic", "shampoo", "skincare"
    )
    private val fashion = listOf(
        "가방", "백", "지갑", "벨트", "스카프", "선글라스", "안경", "시계", "신발", "운동화",
        "스니커즈", "의류", "자켓", "재킷", "코트", "셔츠", "원피스", "모자", "목걸이", "귀걸이",
        "반지", "팔찌", "가죽", "bag", "wallet", "belt", "scarf", "sunglasses", "watch",
        "shoes", "sneakers", "jacket", "coat"
    )
    private val electronics = listOf(
        "헤드폰", "이어폰", "워치", "전자", "충전기", "케이블", "스피커", "카메라", "드론",
        "공기청정기", "드라이어", "청소기", "키보드", "마우스", "태블릿", "보조배터리",
        "headphones", "earbuds", "speaker", "camera", "charger", "drone", "mouse", "keyboard"
    )
    private val food = listOf(
        "홍삼", "비타민", "영양제", "건강", "초콜릿", "과자", "커피", "녹용", "오메가", "유산균",
        "식품", "견과", "젤리", "차 ", "녹차", "홍차", "ginseng", "vitamin", "chocolate",
        "snack", "coffee", "omega", "probiotics"
    )

    fun classify(name: String, brand: String): String {
        val t = (brand + " " + name).lowercase()
        if (t.isBlank()) return DEFAULT
        if (perfume.any { t.contains(it) }) return PERFUME
        if (liquor.any { t.contains(it) }) return LIQUOR
        if (beauty.any { t.contains(it) }) return BEAUTY
        if (fashion.any { t.contains(it) }) return FASHION
        if (electronics.any { t.contains(it) }) return ELECTRONICS
        if (food.any { t.contains(it) }) return FOOD
        return DEFAULT
    }

    /** 배지 그라디언트 (시작색, 끝색) ARGB. 다크 네이비/골드 테마와 어울리는 톤. */
    fun gradient(category: String): IntArray = when (category) {
        PERFUME -> intArrayOf(0xFF7B4FB5.toInt(), 0xFF261B4A.toInt())
        LIQUOR -> intArrayOf(0xFFA56A28.toInt(), 0xFF3A2410.toInt())
        BEAUTY -> intArrayOf(0xFFB85A8C.toInt(), 0xFF43203F.toInt())
        FASHION -> intArrayOf(0xFF2F78B5.toInt(), 0xFF132A44.toInt())
        ELECTRONICS -> intArrayOf(0xFF3F7E9C.toInt(), 0xFF14263A.toInt())
        FOOD -> intArrayOf(0xFF2F8A63.toInt(), 0xFF103325.toInt())
        else -> intArrayOf(0xFF4A628F.toInt(), 0xFF1A2740.toInt())
    }

    /** 배지에 그릴 아이콘 종류. */
    fun iconKey(category: String): String = when (category) {
        PERFUME, LIQUOR, BEAUTY, FASHION, ELECTRONICS, FOOD -> category
        else -> "BAG"
    }
}
