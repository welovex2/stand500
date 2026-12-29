# 로데이터 측정일·환경조건 프론트 연동 (#26-8)

> **진행 중단 (2026-12-22)**: 현업 반대로 적용하지 않는다. `envList`·`envAction`·`envRows`와 `/raw/env/*.do`는 서버에서 제거했고, 측정일·온습도·서명은 기존 필드(msrmnYear~Min, temp, sign 등)로 저장한다. 이 문서는 기록용이다.

성적서는 제외. 서버 규칙은 raw-env-msrmn-multi.md

### 공통
1. envList : 시험항목별 측정 목록. 화면당 1개, RE만 3개(RE1·RE2·RE3)
2. envList.rows : 측정 1회(시작~종료). 최대 10행. TEL(3078)은 1행 (종료 후 canAdd false, [중단]·[삭제]로 0행이 되면 다시 [시작])
3. 기압은 ESD·RS·EFT·SURGE·CS·MF·VDIP만 저장
4. 기존 측정일·온습도·서명 필드(temp, hmdt, brmt, msrmnYear~Min, sign, signUrl, hz1Temp 등)는 사용 안 함

### 조회
detail.do 의 data.envList 사용. 데이터 없음(NO_DATA)이어도 envList는 내려옴

| envList | 설명 |
|---|---|
| metKey | 표 구분 (RE 화면만 사용) |
| canAdd | true면 [시작] 활성 |
| rows | 행 목록. 0개면 빈 행 1개 + [시작]만 표시 |

| envList.rows | 설명 |
|---|---|
| envSeq | 행 번호. 저장·중단·수정·삭제 때 사용 |
| testSDt / testEDt | 시작·종료 일시. 입력 불가 |
| zoneSeq | 측정장소 (챔버·구역). 이관 행·챔버 도입 전 행은 null |
| chamberName, zoneName | 챔버·구역 이름. 표시용 (구역이 하나뿐인 챔버는 zoneName 빈 값) |
| temp, tempPlus, hmdt, hmdtPlus, brmt, brmtPlus | 온습도·기압 |
| memName | 시험자명 |
| atchFileId | 서명 파일 ID. 저장 때 그대로 보냄 |
| signUrl | 서명 이미지 주소. 표시용 |
| migYn | 0 새 화면 행, 1 이관 행, 2 기존 화면에서 만든 행. 1·2는 시작=종료 = 측정일 |
| canEdit | true면 온습도·이름·서명 입력 가능 (진행 중 행은 시작한 시험원·기술책임자만, 이관 행은 측정일까지) |
| canEnd | [종료] 표시 (시작한 시험원·기술책임자만) |
| canStop | [중단] 표시 (시작한 시험원·기술책임자만) |
| canRevEdit | [수정] 표시 (기술책임자, 종료된 행만) |
| canDelete | [삭제] 표시 (기술책임자, 진행 중 행은 false → [중단] 사용) |

### 측정장소(챔버) 목록
GET /raw/env/zones.do?metKey=ESD (RE는 표마다 대역 RA·RB로 조회, RE1·RE2·RE3로 보내면 거부)

| RE 화면 | RE1 표 | RE2 표 | RE3 표 |
|---|---|---|---|
| 9832·9835·3124·3126 | RA (RE (Below)) | RB (RE (Above)) | - |
| 9814 | RA (RE (Below)) | RA (RE (Below)) | RB (RE (Above)) |

[시작] 때 서버가 로데이터 규격으로 대역을 다시 계산해 확인함 (다른 대역 챔버를 보내면 "선택할 수 없는 챔버")
측정장소는 챔버로 대신함. 화면 표기는 "측정장소", 따로 입력하는 칸 없음

| data[] | 설명 |
|---|---|
| zoneSeq | [시작] 때 보낼 값 |
| chamberName, zoneName | 표시 이름. 예) 3m 챔버 RE |
| multiYn | 1이면 동시 사용 가능한 곳(일반 시험실). 항상 inUse false |
| inUse | true면 다른 곳에서 사용 중 → 선택 불가로 표시 |
| useSrc | 사용 중인 쪽. RAW 측정 / ETC 현황판 사용 |
| useTestId, useMetKey | RAW일 때 접수번호·시험방법 |
| usePurpose | ETC일 때 용도. PRE 예비시험, DEBUG 고객 디버깅, CHECK 점검, WITNESS 입회, ETC 기타 |
| useMemName, useStartDt | 사용자·시작 일시 |

1. 진행 전 빈 행에 측정장소(챔버) 선택 칸. 사용 중인 챔버는 비활성 + 누가 쓰는지 표시
2. 목록은 시험방법별로 등록된 챔버만 내려옴. 목록이 비어 있으면 [시작] 불가 (챔버 관리에서 등록 필요)
3. TEL(3078)은 챔버 선택 칸 없이 처리 가능. zones.do?metKey=TEL 은 숨김 "TEL" 챔버 1개만 내려오고, [시작] 때 zoneSeq를 안 보내거나 다른 값을 보내도 서버가 항상 TEL 챔버로 저장

### [시작]
POST /raw/{방법}/insert.do. 화면 저장 데이터에 아래 값 추가
```json
"envAction": "START",
"envRows": [
  { "envSeq": 0, "zoneSeq": 9008,
    "temp": "23.1", "tempPlus": "0.5", "hmdt": "45.2", "hmdtPlus": "0.5",
    "brmt": "99.8", "brmtPlus": "0.1", "memName": "김시험", "atchFileId": "" }
]
```
1. 새 행은 envSeq 0. zoneSeq 필수 (없으면 "시험할 챔버를 선택하세요."). TEL은 생략 가능
2. 고른 챔버를 그사이 다른 사람이 쓰기 시작했으면 서버에서 거부. message 그대로 표시
   예) 선택한 챔버의 사용 시간이 다른 시험·작업과 겹칩니다. (점검 홍길동 2026-11-12 09:00 ~ 진행 중)
3. RE 화면만 envMetKey 추가 (RE1 / RE2 / RE3). envAction과 같은 위치
4. RE 대역 분리 화면(raw_update_REC_9814 = RE3)도 re/insert.do 사용. envMetKey는 그 화면 대역
5. RE는 다른 대역에 진행 중 행이 있으면 envRows에 같이 넣음
6. 성공하면 data = rawSeq. 신규 화면이면 이 값으로 수정 모드 전환 (안 하면 로데이터 중복 생성)
7. 시작 일시 직접 입력 (2026-12-03) : envSeq 0 행에 `"testSDt": "2026-12-03 09:10"` (분 단위). 빈 값이면 서버 현재 시각
   - 과거 가능 : 시험배정일(날짜) 이후 ~ 현재 시각. 배정일 전이면 "측정 시작 일시는 시험배정일(…) 이후로만…", 미래면 CHECK_ENV_FUTURE
   - 과거로 시작하면 그 일시부터 지금까지 같은 챔버 사용·같은 시험원의 다른 측정/현황판 사용이 있으면 거부 (진행 중인 측정으로 보기 때문). message 그대로 표시
   - 입력칸 기본값은 비우거나 서버 시각 기준으로 (PC 시계가 빠르면 미래로 거부됨)
8. 과거로 시작했는데 **시작 시점은 비어 있고 그 뒤에** 같은 챔버·같은 시험원의 다른 사용이 있으면 (2026-12-04) : 이미 끝난 측정을 [시작]으로 넣으려는 경우로 보고 거부 + `data`에 안내값
   ```json
   { "result": false,
     "message": "2026-12-02 10:15에 시작하면 2026-12-02 10:30 전에 끝나야 합니다. 이미 끝난 측정이면 종료 일시를 함께 입력해 기록하세요. (…)",
     "data": { "needEnd": true, "maxEndDt": "2026-12-02 10:30" } }
   ```
   - 프론트 : `data.needEnd === true` 면 그 행에 종료 일시 입력칸을 열고(최대 `maxEndDt`) [시작]을 숨기고 [기록] 버튼 표시 → 아래 [기록]으로 저장. [취소]를 두어 [시작]으로 되돌릴 수 있게
   - 시작 일시를 바꾸면 `maxEndDt`는 더 이상 맞지 않으므로 종료칸을 닫고 [시작]부터 다시
   - `maxEndDt`는 안내값. [기록] 때 서버가 다시 검사한다 (그사이 다른 사람이 기록했을 수 있음)
   - 시작 시점부터 이미 겹치면 needEnd 없이 일반 거부(`data` = rawSeq). message만 표시
   - 다른 거부는 지금처럼 `data` = rawSeq (숫자). needEnd 판단은 `data`가 객체인지로

### [저장]
같은 insert.do, envAction 빈 값
```json
"envAction": "",
"envRows": [ { "envSeq": 512, "temp": "24.0", "tempPlus": "0.5", "hmdt": "45.2", "hmdtPlus": "0.5",
               "brmt": "", "brmtPlus": "", "memName": "김시험", "atchFileId": "FILE_000000000000862" } ]
```
1. envRows에는 canEdit=true 행만 (진행 중 행, 이관 행). 종료된 행은 무시됨
2. 보낼 행 없으면 envRows: []
3. 진행 중 행의 챔버를 바꾸려면 zoneSeq에 새 값. 그대로면 빼거나 같은 값 (사용 중이면 거부)

### 기존 로데이터 (기존 화면 : 시작·종료 없음)
화면 분기는 프론트에서 **시험배정일**(`TEST_TB.INS_DT`) 기준으로 한다 (2026-11-30 변경, 예전: 접수일 `sbkInsDt`). 배정일이 `ENV_START_DATE` 이상이면 새 화면, 미만이면 기존 화면. 기준일은 **운영 배포일**로 맞춘다 (개발 값 2026-11-17 그대로 두지 않는다). 기존 화면은 [시작]·[종료]·[수정] 버튼 없이 입력칸 + 로데이터 [저장]
- 배정일 값: 시험 목록 응답의 `insDtStr` (형식 `yy-MM-dd`). 로데이터 `detail.do` 응답에는 없으므로 지금 `sbkInsDt`처럼 목록에서 URL로 넘긴다. 비교 전에 `20` + 값으로 연도를 4자리로 맞출 것
- 서버는 화면 구분을 강제하지 않는다. 기존 화면에서 [시작]을 보내거나 새 화면에서 `envSeq: 0` + `msrmnDt`를 보내면 그대로 처리되어 한 표에 두 방식이 섞인다 → 분기 판단은 프론트 책임
- 새 화면에도 `migYn` 1·2 행(날짜 1개)이 올 수 있다 (배정일은 기준일 이후인데 배포 전에 측정한 시험). 이 행은 아래 기존 화면과 같이 `msrmnDt` 입력칸으로 그리고, 그 뒤 [시작]은 `canAdd` 대로 가능
같은 insert.do, envAction 빈 값. 표마다 행 1개 (측정일 칸 1개)

1) 표에 행이 있을 때 (이관 행 migYn=1, 또는 기존 화면에서 만든 행 migYn=2) → envSeq로 보냄
```json
"envAction": "",
"envRows": [ { "envSeq": 82543, "msrmnDt": "2026-08-20 10:30",
               "temp": "23.5", "tempPlus": "1.0", "hmdt": "45", "hmdtPlus": "5",
               "brmt": "", "brmtPlus": "", "memName": "이준우", "atchFileId": "FILE_000000000000862" } ]
```
2) 표에 행이 없을 때 (예전 측정일이 비어 이관 안 된 로데이터) → envSeq 0 + msrmnDt
```json
"envAction": "",
"envRows": [ { "envSeq": 0, "metKey": "RS", "msrmnDt": "2026-11-10 14:00",
               "temp": "23.1", "tempPlus": "0.5", "hmdt": "45.2", "hmdtPlus": "0.5",
               "brmt": "99.8", "brmtPlus": "0.1", "memName": "김시험", "atchFileId": "FILE_000000000000862" } ]
```
1. 측정일 칸 조회 값은 testSDt (testEDt와 같음). 보낼 때는 msrmnDt에 분 단위(yyyy-MM-dd HH:mm)
2. envSeq 0 은 msrmnDt가 있어야 행이 생김 (측정일 비우고 저장하면 아무것도 안 만듦). 저장 후 detail.do 다시 조회해서 envSeq 받기
3. envSeq 0 의 metKey : RE 화면만 필수(RE1·RE2·RE3), 나머지는 생략 가능. 표에 이미 행이 있으면 거부 (새로고침 안내)
4. msrmnDt 빈 값이면 측정일 그대로(1번 경우). 온습도·이름·서명은 보낸 값으로 덮어씀 (빈 값은 지움)
5. 측정일은 현재 일시까지, 성적서 발급일 이전만. 측정설비 교정일도 이 날짜로 체크. 거부되면 message 그대로 표시
   - 단 그 시험방법을 전에 저장한 적이 있으면(수정) 교정일은 체크하지 않음 (2026-12-01, 서버가 판단. 프론트 변경 없음)
6. 시간 겹침·챔버 검사 안 함. 소요시간 빈칸
7. 기술책임자 [삭제]는 그대로 (canDelete)

### 저장 API 정리 (insert.do 의 envAction · envRows)
| 화면 | 버튼 | envAction | envRows |
|---|---|---|---|
| 새 화면 | [시작] | START | envSeq 0 새 행 값 (+ testSDt) (+ 진행 중 다른 행) |
| 새 화면 | [저장] | 빈 값 | 진행 중 행 (envSeq) |
| 새 화면 | [종료] | END | 진행 중 행 (envSeq) (+ testEDt) |
| 새 화면 | [기록] | RECORD | envSeq 0 새 행 값 + testSDt·testEDt |
| 기존 화면 | [저장], 행 있음 | 빈 값 | envSeq + msrmnDt |
| 기존 화면 | [저장], 행 없음 | 빈 값 | envSeq 0 + msrmnDt (+ RE는 metKey) |
새 화면의 종료된 행은 envRows로 보내도 무시. 기존 화면 행(migYn 1·2)은 [시작]·[종료]와 상관없이 저장됨

### [종료]
같은 insert.do
```json
"envAction": "END",
"envRows": [ { "envSeq": 512, "temp": "...", "hmdt": "...", "memName": "...", "atchFileId": "..." } ]
```
1. RE 화면만 envMetKey 추가
2. 필수 : 온도·습도·시험자명·서명 (기압 화면은 기압까지). 없으면 서버에서 거부, 화면에서도 체크 필요
3. 같은 시험원(서명)이 같은 시간에 다른 측정 중이면 서버에서 거부. message 그대로 표시
4. 메시지 예 : 같은 시험원의 다른 측정과 시간이 겹칩니다. (SB26-G3712-EM3320 ESD 2026-11-05 14:33 ~ 진행 중)
5. 종료 후에는 기술책임자 [수정]만 가능
6. 종료 일시 직접 입력 (2026-12-03) : 종료할 행(envSeq)에 `"testEDt": "2026-12-03 11:40"` (분 단위). 빈 값이면 서버 현재 시각
   - 시작 일시 ~ 현재 시각. 시작보다 앞서면 CHECK_ENV_DATE, 미래면 CHECK_ENV_FUTURE. 시작과 같은 분이면 소요시간 0분으로 저장

### [기록] 끝난 측정 (2026-12-04)
[시작] needEnd 거부 뒤, 또는 처음부터 끝난 측정을 넣을 때. 같은 insert.do
```json
"envAction": "RECORD",
"envRows": [
  { "envSeq": 0, "zoneSeq": 9008,
    "testSDt": "2026-12-02 10:15", "testEDt": "2026-12-02 10:30",
    "temp": "23.1", "tempPlus": "0.5", "hmdt": "45.2", "hmdtPlus": "0.5",
    "brmt": "99.8", "brmtPlus": "0.1", "memName": "김시험", "atchFileId": "FILE_000000000000862" }
]
```
1. 새 행이 **종료된 상태로** 만들어진다 (진행 중 단계 없음). RE 화면만 envMetKey 추가
2. testSDt·testEDt 둘 다 필수 (없으면 "끝난 측정을 기록하려면 시작 일시와 종료 일시를 모두 입력하세요.")
3. 시작 : [시작]과 같은 기준 (시험배정일 이후 ~ 현재). 종료 : [종료]와 같은 기준 (시작 ~ 현재, 같은 분이면 0분)
4. 필수값은 [종료]와 같음 : 온도·습도·시험자명·서명 (기압 화면은 기압까지)
5. 같은 표에 진행 중 행이 있으면 거부 ([시작]과 같음, canAdd 기준 그대로)
6. 겹침은 [시작, 종료) 구간으로 같은 챔버·같은 시험원 모두 검사. 다른 시험을 진행 중이어도 이 구간이 안 겹치면 저장됨 (1인 1시험은 진행 중인 측정끼리만)
7. 성공하면 data = rawSeq. 행의 MEM_ID는 [기록]을 누른 로그인 사용자

### [중단] (canStop)
사유 입력(필수, 200자) 후 POST /raw/env/{envSeq}/stop.do
```json
{ "testSeq": 21697, "reason": "장비 이상으로 재시험" }
```

### [수정] 기술책임자 (canRevEdit)
POST /raw/env/{envSeq}/update.do
```json
{ "testSeq": 21697,
  "testSDt": "2026-11-04 09:10", "testEDt": "2026-11-04 11:40", "zoneSeq": 9001,
  "temp": "23.1", "tempPlus": "0.5", "hmdt": "45.2", "hmdtPlus": "0.5",
  "brmt": "99.8", "brmtPlus": "0.1", "memName": "김시험", "atchFileId": "FILE_000000000000862" }
```
1. 일시는 여기서만 수정. 분 단위(yyyy-MM-dd HH:mm)로 보냄, 현재 일시까지만 입력 가능
2. 보낸 값으로 덮어씀. 빈 값은 지움, atchFileId 빈 값은 서명 취소
3. 일시를 바꾸면 시간 겹침 오류 날 수 있음 (같은 시험원, 같은 챔버)
4. 챔버: zoneSeq 보내면 변경, 빼면 그대로. 선택 목록은 zones.do (사용 중 표시와 상관없이 선택 가능, 겹침은 서버가 확인)
5. 종료된 행만 수정할 수 있음. 진행 중 행에는 [수정]을 보이지 않음 (보내면 서버가 거부. 2026-11-26 [종료] 누락 처리 제외)

### [삭제] 기술책임자 (canDelete)
사유 입력(필수, 200자) 후 POST /raw/env/{envSeq}/delete.do
```json
{ "testSeq": 21697, "reason": "중복 입력" }
```

모든 버튼은 성공 후 detail.do 다시 조회

### 버튼 표시 기준 (2026-11-27)
서버가 잠금(프로젝트완료)·예외 사용자(공통코드 RU)·권한·행 상태를 모두 계산해서 내려 준다. 프론트는 아래 값만 본다.
1. 측정일 표 : canAdd·canEdit·canEnd·canStop·canRevEdit·canDelete 만으로 버튼·입력칸 표시. `isLocked()`(rdEditYn)·권한 코드(P04)·`MANAGER_LIST_ONLY` 는 쓰지 않음
2. 로데이터 [저장] (기본정보·방법 화면, 시험장면사진 `/raw/{rawSeq}/pic/{picId}/detail.do` 포함) : 그 화면 detail.do 의 `data.editYn` (1 표시, 0 숨김) 권장. 방법·사진 모두 저장된 값이 없어도(NO_DATA, result=false) `data.editYn` 은 내려온다 (2026-11-27. 사진은 예전에 data 가 null 이었음 → 이제 `{rawSeq, picId, editYn}`).
   - 사진 상세는 `?testSeq=` 를 같이 보낼 것. 재발행처럼 로데이터를 같이 쓰는 시험은 testSeq 가 없으면 원본 시험 기준으로 판단된다
   - 사진 저장 `pic/insert.do` 도 imgDTO.testSeq 를 (수정 때도) 같이 보낼 것. 잠긴 로데이터면 서버가 거부한다 (CHECK_RAW_EDIT) 첨부파일 `file/insert.do`·`file/delete.do` 는 잠금과 관계없이 저장된다. URL `rdEditYn`(기본정보 editYn 을 넘겨받은 값)을 써도 서버가 저장을 막으므로 문제는 없지만, URL 에 값이 없거나(기본값 1) 화면을 연 뒤 잠기면 버튼이 남는다
3. 예외 사용자 목록 `EDIT_EXCEPT_USERS`(300_project.js), `EXCEPT_USERS_FALLBACK`(new_file.js)은 삭제. 서버 editYn 에 이미 반영됨
4. 기술책임자 판단은 서버도 권한 코드 P04 (2026-11-27, 예전 REV_YN). 프론트 `isManagerUser()` 와 기준이 같아졌지만, 버튼은 서버 플래그만 보면 된다
