# RE 시험장소 개편 프론트 연동 (3F 반무반사실 추가, 1F 반무반사실 #1 칸 통일)

RE 로데이터 화면·성적서·총괄출력의 시험장소 체크박스를 아래 표대로 바꾼다.
CE·CK '3F 전자파 차폐실'은 method-room4-frontend.md

### 시험장소 구성 (바뀐 뒤)
체크박스 `name="ck_필드"`, 직접입력 글자 `name="re_필드"` (기존 규칙 그대로). 표시 순서는 왼쪽부터.

| 규격·대역 (화면) | 10 m | 3 m 칸 | 3F 10 m | 3F 3 m | 기타1 | 기타2 |
|---|---|---|---|---|---|---|
| 9832·3124 hz1 [1 GHz 이하] | `hz1Vlt10mYn` 1F 10 m 반무반사실 | `hz1Vlt3mYn` 1F 3 m 반무반사실 | **`hz1Vlt3f10mYn`** 3F 10 m 반무반사실 | **`hz1Vlt3f3mYn`** 3F 3 m 반무반사실 | `hz1VltEtc1Yn` + `hz1VltEtc1` 직접입력 | 숨김 (아래 주의) |
| 9832·3124 hz2 [1 GHz 초과] | `hz2Vlt10mYn` 1F 10 m 반무반사실 | `hz2Vlt3mYn` 1F 반무반사실 #1 | **`hz2Vlt3f10mYn`** 3F 10 m 반무반사실 | — | `hz2VltEtc1Yn` + `hz2VltEtc1` 직접입력 | 숨김 (아래 주의) |
| 9814 REA (9 ㎑ ~ 30 ㎒) | `hz1Vlt10mYn` 1F 10 m 반무반사실 | `hz1Vlt3mYn` 1F 3 m 반무반사실 | — | — | `hz1VltEtc1Yn` 전자파 차폐실 #1 (글자 없음) | `hz1VltEtc2Yn` + `hz1VltEtc2` 직접입력 |
| 9814 REB (30 ㎒ ~ 1 000 ㎒) | `hz2Vlt10mYn` 1F 10 m 반무반사실 | `hz2Vlt3mYn` 1F 3 m 반무반사실 | **`hz2Vlt3f10mYn`** 3F 10 m 반무반사실 | **`hz2Vlt3f3mYn`** 3F 3 m 반무반사실 | **`hz2VltEtc1Yn` + `hz2VltEtc1`** 직접입력 (신규 사용) | — |
| 9814 REC (1 ㎓ ~ 6 ㎓) | `hz3Vlt10mYn` 1F 10 m 반무반사실 | **`hz3Vlt3mYn`** 1F 반무반사실 #1 | **`hz3Vlt3f10mYn`** 3F 10 m 반무반사실 | — | `hz3VltEtc1Yn` + **`hz3VltEtc1`** 직접입력 (뜻 바뀜) | — |

굵게 = 새 필드 또는 새로 쓰는 필드. 모든 값은 0/1 (int), 글자는 최대 45자.

### 뜻이 바뀌는 필드: 9814 REC `hz3VltEtc1Yn`
- 지금: '반무반사실 #1' 고정 문구 → 바뀐 뒤: 직접입력 체크 (`hz3VltEtc1` 글자와 함께)
- '반무반사실 #1'은 `hz3Vlt3mYn`으로 옮긴다. 기존 데이터는 DB 이관으로 옮겨진다 (`HZ3_VLT_ETC1_YN` → `HZ3_VLT3M_YN`)
- `raw_rec_9814.js` 신규 작성 기본 체크도 바꾼다:
  `$('[name="ck_hz3VltEtc1Yn"]').prop('checked', true)` → `$('[name="ck_hz3Vlt3mYn"]')`
- 이관과 화면·출력 배포는 **같은 시점**. 화면이 먼저 나가면 옛 행이 직접입력(빈 글자)으로 보이고, 이관이 먼저면 옛 화면에서 '반무반사실 #1' 체크가 빠져 보인다.

### 조회
RE detail(`/raw/{raw}/re/detail.do`) 응답에 새 필드 7개가 내려온다. 기존 행은 0 / null.
`hz1Vlt3f10mYn`, `hz1Vlt3f3mYn`, `hz2Vlt3f10mYn`, `hz2Vlt3f3mYn`, `hz3Vlt3mYn`, `hz3Vlt3f10mYn`, `hz3VltEtc1`

### 저장 (`/raw/re/insert.do`)
1. 화면에 있는 대역의 필드는 **매번 전부** 보낸다. 빠뜨린 체크는 0으로 저장된다.
2. 9814는 지금처럼 화면마다 그 대역 값과 그 대역 결과(`hzNResultCode`)만 보낸다. 서버는 결과가 온 대역만 갱신하므로 다른 대역 값은 지워지지 않는다.
3. **9832·3124 hz1·hz2 기타2(`hzNVltEtc2Yn`, `hzNVltEtc2`)는 입력칸을 지우지 말고 숨긴다.**
   9832 화면은 저장 때 이 필드를 덮어쓰므로, 입력칸이 없으면 옛 행을 다시 저장할 때 값이 지워진다.
   `display:none`으로 남겨 조회값이 그대로 다시 저장되게 한다.

### 출력 (성적서·총괄출력)
- 위 표 문구 그대로, 체크된 칸을 왼쪽부터 나열 (직접입력은 입력 글자)
- 문구 변경: '10 m 반무반사실' → '1F 10 m 반무반사실', '3 m 반무반사실' → '1F 3 m 반무반사실', '반무반사실 #1' → '1F 반무반사실 #1'
- 9814 REC: '반무반사실 #1'을 `hz3VltEtc1Yn`이 아니라 `hz3Vlt3mYn`에서 읽고, `hz3VltEtc1Yn`은 `hz3VltEtc1` 글자로 출력
- 9832·3124 기타2: 입력은 숨기지만 옛 행에 값(`hzNVltEtc2Yn = 1`)이 있으면 지금처럼 출력

### 수정 대상 파일 (erp-frontend/ROOT)
| 구분 | 9832·3124 | 9814 |
|---|---|---|
| 입력 화면 | html/raw_create_RE.html, html/raw_update_RE.html, html/common/raw_create_RE.html, html/common/raw_update_RE.html, html/3124/raw_create_RE.html, html/3124/raw_update_RE.html | html/raw_create_REA·REB·REC_9814.html, html/raw_update_REA·REB·REC_9814.html, html/common/raw_create_REA·REB·REC.html |
| 화면 JS | (공통 저장 로직이라 수정 없음 예상) | js/raw_rec_9814.js (기본 체크), js/raw_reb_9814.js 확인 |
| 성적서 | js/report.js, js/report_draft.js, js/report_3124.js, js/3124/report.js, js/3124/report_draft.js | js/report_9814.js, js/report_9814_pre.js, js/report_9814_draft.js, js/report_9814_v2.js, js/report_9814_v2_draft.js |
| 총괄출력 | js/raw_total_print.js, js/raw_total_print_pre.js, js/3124/raw_total_print.js | js/raw_total_print_9814.js, js/raw_total_print_9814_pre.js |

- html/common/raw_create_REC.html 에는 이미 `ck_hz3Vlt3mYn` '반무반사실 #1'이 있다 (이번 기준과 같음)
- js/raw.js 의 hz 필드는 샘플 데이터다. 쓰는 곳이 있으면 새 필드 추가
- 모바일 PWA(`app/`)에는 RE 시험장소 입력이 없다 (해당 없음)

### 반영 순서
1. DB 칸 추가 (`METHOD_RE_TB_room_3F.sql` 0~2)
2. 백엔드 배포 — 이 시점부터 조회에 새 필드가 내려온다. 옛 화면으로 저장해도 기존 값은 유지된다
3. DB 이관 (`METHOD_RE_TB_room_3F.sql` 3) + 프론트 배포를 같은 시점에
