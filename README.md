# HJ 면세품 수령 (test06)

면세점에서 산 물건의 **수령 여부**를 사람별·출국일별로 한눈에 확인하는 안드로이드 앱입니다.

## 주요 기능
- **100% 수기·영수증 입력** — 면세점 로그인·자동 동기화 없음
- 초간편 수기 입력: 사람·면세점·수령 구분 칩 선택, 최근 입력 자동완성, 출국일·편명 원탭 자동완성
- 영수증 OCR(ML Kit) 또는 텍스트 붙여넣기로 상품 정보 자동 추출
- 날짜+편명으로 출발 예정 시각·터미널 자동 조회 (인천공항 공식 정기 운항편 JSON, 외부 API 키 0개)
- 사람별 미수령 타일(면세점별 건수·D-day), 출국일·편명 빠른 필터, 다크·로즈 핑크 테마
- D-3 수령 알림, JSON 백업/복원(되돌리기), GitHub Releases 인앱 업데이트

## 빌드
`.github/workflows/android.yml`이 `gradle assembleDebug`로 단위 테스트와 APK를 빌드합니다.
서명 키는 GitHub Secrets(`KEYSTORE_BASE64`·`KEYSTORE_PASSWORD`·`KEY_ALIAS`·`KEY_PASSWORD`)로 주입합니다.
