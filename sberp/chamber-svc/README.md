# chamber-svc

챔버 현황판. 현황·이력 조회와 로데이터 외 사용(점검·디버깅·입회·예비시험) 기록을 맡는다.
화면(html·js)을 이 서비스가 직접 내려 주므로 프론트엔드 프로젝트가 따로 없다.

- 설계: `docs/design/chamber-erp.md` (테이블), `docs/design/chamber-svc-rs-exception.md` (1인 1시험 규칙)
- 구조는 his-svc 와 같다 (FastAPI + pymysql, 정적 화면, nginx 뒤에서만 접근)

## 원칙

| 항목 | 내용 |
|---|---|
| DB | ERP 와 같은 `erp` 스키마. 쓰는 곳은 `CHAMBER_ETC_USE_TB`, 챔버 관리 테이블 3개, `MEMBER_TB` 의 로그인 실패 컬럼뿐이다. 전용 계정 `chamber_svc` 의 권한으로 막는다 |
| 측정 행 | 보여 주기만 한다. 기록·종료는 ERP 가 한다 |
| 사용 중 확인 | [사용] 때 구역 행(`erp.CHAMBER_ZONE_TB`)을 잠근 뒤 확인한다. ERP 의 측정 [시작]도 같은 행을 잠근다 |
| 로그인 | ERP 계정(`MEMBER_TB`). 세션은 서명된 쿠키 (1시간, 모니터 계정 7일·조회 전용). 실패 횟수와 잠금은 ERP 와 같은 컬럼을 쓴다 — 현황판과 ERP 에서 틀린 횟수가 합쳐지고 10회면 ERP 계정도 잠긴다 |
| 챔버 관리 | 챔버·구역·시험방법 매핑을 이 서비스의 관리 화면에서 등록·수정한다 (기술책임자만). 테이블 DDL 은 ERP 가 맡는다 |
| 갱신 | 화면이 30초마다 다시 조회한다 |

## 폴더

```
app/
  main.py      라우팅, 응답 모양
  config.py    환경변수 (비밀번호·서명 키가 비면 기동 실패), 용도 구분값
  auth.py      로그인, 세션 쿠키
  db.py        조회·기록 쿼리
  static/      index.html(현황) history.html(이력) admin.html(챔버 관리) login.html app.js app.css
deploy/        compose 블록, nginx location
sql/           chamber_svc_user.sql, dev_seed.sql(개발용 시험 데이터), ops_schema.sql(온습도, 이번에 안 씀)
```

## 환경변수

| 이름 | 기본값 | 설명 |
|---|---|---|
| `DB_HOST`, `DB_PORT`, `DB_USER`, `DB_NAME` | `127.0.0.1`, `3306`, `chamber_svc`, `erp` | DB 접속 |
| `DB_PASSWORD` | (필수) | 비어 있으면 기동 실패 |
| `SESSION_SECRET` | (필수) | 쿠키 서명 키. 32자 이상. `openssl rand -hex 32` |
| `MONITOR_MEM_ID` | 없음 | 모니터 전용 계정 아이디 |
| `MONITOR_KEY` | 없음 | 모니터 전용 주소 키. `…/chamber/monitor?key=<값>` 으로 열면 로그인 없이 조회 전용 모니터 화면만 연다 일반 로그인과 다른 쿠키라 그 PC 에서 누가 로그인·로그아웃해도 그대로. 값을 바꾸면 기존 모니터가 끊긴다. 비우면 기능 꺼짐 |
| `STALE_HOURS` | `10` | 이 시간을 넘긴 사용 건을 강조. 기획 값(10시간)이 코드 기본값이라 compose 에는 넣지 않는다 |
| `EMC_DEPT_SEQ` | `5` | 로그인할 수 있는 부서 (`MEMBER_TB.DEPT_SEQ`). 이 부서 = 일반 사용자, + `AUTH_CODE` P04 = 기술책임자. P01 은 부서와 관계없이 관리자 (관리 탭 · 사용 이력 기록 수정 포함), P02 는 부서와 관계없이 조회 전용 (현황·이력 보기만) |
| `RD_AUTO_STNDR` | `10,571,7,686,774,775,560,14` | 시험번호 목록에서 뺄 시험규격 (자동화 로데이터. 프론트 test.js 의 로데이터 화면 분기와 같은 목록) |
| `COOKIE_PATH` | `/chamber/` | 로컬에서 직접 띄울 때는 `/` |
| `COOKIE_SECURE` | `true` | 로컬(http)에서는 `false` |

## DB 준비 (순서대로)

1. 챔버 테이블 4개(`CHAMBER_TB`, `CHAMBER_ZONE_TB`, `CHAMBER_ZONE_MET_TB`, `CHAMBER_ETC_USE_TB`)와 `RAW_ENV_TB.ZONE_SEQ`
   - 정본은 ERP 의 `src/main/resources/db/CHAMBER_TB.sql` 이다 (`chamber-erp.md` §3)
   - ERP 의 측정 [시작]이 `CHAMBER_ETC_USE_TB` 를 읽으므로 ERP 가 도는 **모든 DB**에 있어야 한다
   - 로컬·개발 DB 에서 먼저 화면을 보려면 `sql/dev_seed.sql` 을 실행한다. 같은 정의로 테이블을 만들고 시험용 챔버·구역(번호 9001~)과 사용 기록을 넣는다. **운영 DB 에서는 실행하지 않는다.**
2. `sql/chamber_svc_user.sql` — `<비밀번호>` 를 바꿔서 실행한다

`sql/ops_schema.sql`(온습도 기록)은 이번에 쓰지 않는다. 실행하지 않아도 된다.

## 로컬 실행

`chamber-svc/.env` (커밋하지 않는다):

```
DB_HOST=<DB 주소>
DB_PASSWORD=<비밀번호>
SESSION_SECRET=<32자 이상>
COOKIE_PATH=/
COOKIE_SECURE=false
```

```bash
cd chamber-svc
pip install -r requirements.txt
uvicorn app.main:app --reload --port 8010
```

http://localhost:8010/ 로 연다.

## 서버 배포

1. 이 폴더를 서버의 `/mnt/tc/project/chamber-svc` (개발서버는 `/docker-project/chamber-svc`) 에 둔다
2. `deploy/docker-compose.chamber-svc.yml` 블록을 서버 compose 의 `services:` 아래에 붙인다 (`context` 경로 확인)
3. compose `.env` 에 `CHAMBER_DB_PASSWORD`, `CHAMBER_SESSION_SECRET`, `CHAMBER_MONITOR_MEM_ID`, `CHAMBER_MONITOR_KEY` 를 넣는다
4. `docker compose up -d --build chamber-svc`
5. `docker compose exec chamber-svc python -c "import urllib.request;print(urllib.request.urlopen('http://localhost:8000/health').read().decode())"` — `"ok":true` 확인
6. `deploy/nginx-chamber.conf` 를 nginx 설정에 붙이고 `docker compose exec nginx nginx -t` 후 `docker compose exec nginx nginx -s reload`

## API

| 메서드·URL | 설명 | 권한 |
|---|---|---|
| `POST /api/login`, `POST /api/logout` | 로그인·로그아웃 | - |
| `GET /api/me` | 로그인 사용자, 용도 구분값 | 로그인 |
| `GET /api/status` | 챔버 > 구역 > 사용 건 (`src`: `RAW` 측정 행 / `ETC` 로데이터 외 사용) | 로그인 |
| `GET /api/history?from=&to=&chamberSeq=&src=&deleted=` | 종료된 기록 (종료일 기준), 사용 시간 합계. `deleted=true` 면 현황판에서 삭제한 건도 사유와 함께 (합계에서는 뺀다) | 로그인 |
| `GET /api/chambers` | 이력 화면의 챔버 선택 목록 | 로그인 |
| `GET /api/zones` | [사용] 때 고를 구역 목록 | 모니터 계정 · 조회 전용(P02) 제외 |
| `POST /api/etc-use/start` | 로데이터 외 [사용]. 사용 중이면 409 | 모니터 계정 · 조회 전용(P02) 제외 |
| `POST /api/etc-use/{seq}/end` | [종료] | 기록한 사람 또는 기술책임자 |
| `POST /api/etc-use/{seq}/delete` | 삭제 (사유 필수, `DEL_YN=1`) | 기록한 사람 또는 기술책임자 |
| `GET /api/admin/chambers` | 챔버·구역·매핑 전체 (숨긴 것 포함), 구역별 사용 중 건수 | 기술책임자 |
| `POST /api/admin/chamber`, `/api/admin/chamber/{seq}` | 챔버 추가·수정 (이름, 순서, 사용 여부) | 기술책임자 |
| `POST /api/admin/zone`, `/api/admin/zone/{seq}` | 구역 추가·수정 + 시험방법 매핑. 사용 중인 구역을 숨기면 409 `confirm` → `force:true` 로 다시 보냄 | 기술책임자 |
| `GET /health` | DB 연결 확인 | - |
