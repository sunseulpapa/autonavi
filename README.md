# 오토네비 (AutoNavi)

화물·배달 기사용 안드로이드 앱. 출발지와 배송지(최대 6곳)를 넣으면 효율적인 방문 순서를 계산해서 **티맵(TMAP)에 경유지로 한 번에** 넘겨 길안내를 시작합니다.

## 기능
- 배송지 입력: 주소/상호 검색, **음성 입력**(마이크 버튼)
- 출발지: 현재 위치(기본) 또는 직접 지정
- 끝나는 곳 선택: 마지막 배송지에서 끝 / 출발지로 복귀
- 최적 동선 계산: TMAP `경유지 순서 최적화 10` API (실시간 교통 반영). 키가 없거나 실패하면 직선거리 기준 계산
- 순서 직접 변경(위/아래), 완료 체크, 목록 자동 저장
- 티맵 안내 시작: `TMapTapi.invokeRoute()`로 경유지 5곳 + 목적지 1곳 전달

## 설치
1. GitHub의 **Releases → 최신 빌드**에서 `autonavi.apk`를 휴대폰으로 받아 설치 (출처를 알 수 없는 앱 설치 허용 필요)
2. 앱 첫 실행 시 설정 화면에 TMAP App Key 입력

## TMAP API 키 발급
1. https://openapi.sk.com 가입 → 로그인
2. 마이페이지(대시보드)에서 앱 만들기
3. TMAP 상품 **무료 요금제** 신청 → App Key 복사

무료 사용량(하루): 경유지 최적화 10 = 50회, POI 검색은 넉넉함. 경로 계산 버튼 1번 = 최적화 API 최대 1회.

## 빌드
`main`에 푸시하면 GitHub Actions가 APK를 빌드하고 `latest` 릴리스에 올립니다.
TMAP SDK jar(https://tmap-skopenapi.readme.io/reference/sdk 의 Android SDK zip 안의 `com.skt.Tmap_*.jar`)는 `app/libs/`에 넣어 커밋합니다. SK 다운로드 서버가 해외(GitHub 빌드 서버)에서 접속되지 않기 때문입니다.
SDK가 없으면 티맵에 다음 배송지 1곳씩만 넘깁니다.
