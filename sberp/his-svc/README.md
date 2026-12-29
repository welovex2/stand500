# his-svc — 로데이터 변경 이력 조회

트리거가 쌓는 이력을 한 화면에서 본다. Tomcat·ERP 와 별개인 읽기 전용 FastAPI 서비스이고, nginx `/his/` 로만 접근한다.

화면 열마다 기준이 하나다.

| 열 | 기준 | 값 |
|---|---|---|
| 종류 | 무엇이 남았나 | `저장` (`RAW_DONE_EDIT_TB`) / `값 변경` (`RAW_HIS_TB` `TB` = `RAW_TB`·`RAW_MET_TB`) |
| 대상 | 어디를 | 저장: 기본정보, CE…TEL, 사진, 첨부 로데이터 (첫 저장/재저장)<br>값 변경: 시험시작일·완료일, 시험방법 체크·규격 |
| 시점 | 언제 | `완료 후` / `완료 전` — 프로젝트완료 처리 시각(`TEST_STATE_DT`) 기준 |

- 시점 계산: 저장 행은 트리거가 완료(18) 시험만 남기므로 항상 완료 후. 값 변경 행은 시험이 완료 상태이고 완료 시각 이후에 바뀌었으면 완료 후, 아니면 완료 전.
- 그래서 완료 전 행은 모두 값 변경이다(완료 전 저장은 기록하지 않는다).
- 화면은 시점=완료 후로 열린다. 저장 기록과 그때 바뀐 값이 함께 나온다. 전체·완료 전은 시점을 바꿔서 본다.
- `RAW_HIS_TB` 의 `TB=''` 행(기존 저장 시점 기록)은 보여주지 않는다. ERP 로데이터 이력 화면용이라 트리거는 계속 남긴다.
- `RAW_HIS_TB` 의 `TB='TEST_TB'` 행(성적서 발급일 변경)은 보여주지 않는다. 발급일은 원래 완료 후에 정하는 값이라서다. 트리거(`TEST_HIS_TG`)는 계속 남긴다.
- 변경 전 값이 없는 값 변경(최초 입력)은 보여주지 않는다. 트리거도 이제 남기지 않지만, 트리거를 바꾸기 전에 쌓인 행이 있을 수 있어 화면에서도 거른다.
- `RAW_DONE_EDIT_TB` 가 아직 없으면(트리거 미반영) 안내만 띄우고 값 변경은 그대로 보인다.
- 트리거: `src/main/resources/db/RAW_TEST_HIS_TG.sql`, 반영 절차: `docs/docker/pro/RAW-HIS-TRIGGER.md`

## 구성

```
his-svc/
  app/main.py          화면(/), API(/api/logs, /api/options), /health, 보안 감시(/sec/...)
  app/db.py            조회 SQL (MariaDB 10.1, 파생 테이블 UNION)
  app/labels.py        코드값 → 표시 이름, 종류·대상·시점 정의
  app/sec.py           보안 감시 — TB_API_LOG 사용자별 요청량 조회
  app/static/index.html  로데이터 변경 이력 화면
  app/static/sec.html    보안 감시 화면
  sql/his_ro_user.sql  읽기 전용 DB 계정
  deploy/docker-compose.his-svc.yml  compose 서비스 블록
  deploy/nginx-his.conf              nginx location 블록
```

API (`/his/` 아래):

| 경로 | 파라미터 |
|---|---|
| `GET api/logs` | `from`, `to`(yyyy-mm-dd, 기본 최근 30일, 최대 1년), `type`(`save`/`change`), `target`(`api/options` 의 값, 예: `save:METHOD_CE_TB`, `change:period`), `timing`(`after`/`before`, 없으면 전체 — 화면은 `after` 로 시작), `mem`(아이디 또는 이름 일부), `testNo`(SB번호 일부), `page` (50건씩) |
| `GET api/options` | 대상 선택 목록 (저장·값 변경) |
| `GET health` | DB 연결 확인 |

## 보안 감시 (`/his/sec/`, 2026-12-18)

ERP 요청 기록(`TB_API_LOG`, ERP `ApiLogInterceptor` 가 모든 `.do` 요청마다 남김)으로 사용자별 요청량을 본다. 확장 프로그램·자동화 도구로 목록·상세를 한꺼번에 가져가는 것, 화면의 반복 호출 버그를 찾는 용도다.

- **1분 최대**가 120회(ERP `BulkReadMonitor.RATE_PER_MIN` 과 같은 기준)를 넘으면 `⚠ 기준 초과`로 표시한다.
- **공통 조회는 기본으로 빼고 센다.** 공통 코드·로그인 정보·부서 목록처럼 화면이 열릴 때마다 불리는 조회다(`sec.COMMON_PATHS`). 7월 운영 기록에서 이것 때문에 정상 사용자 44명이 120회를 넘었고, 빼면 2명(한 API를 반복 호출)만 남았다. 화면·API 에 넣어 보는 옵션은 없다(2026-12-18 제거).
  - 목록은 ERP `BulkReadMonitor.COMMON_PATHS` 와 같아야 한다. ERP 단위 테스트(`BulkReadMonitorTest`)가 두 목록을 비교한다.
  - **새 ERP 배포 이후로는 공통 조회가 `TB_API_LOG` 에 아예 남지 않는다** (`ApiLogInterceptor.skipCommon`, 기록량 약 3/4 감소). 단 로그인·권한 검사에 걸렸거나 오류(400 이상)로 끝난 공통 조회는 남는다. his-svc 는 배포 이전 기록에 섞인 공통 조회를 늘 빼고 센다. 1분 원문에서만 (공통)으로 흐리게 보인다.
- 사용자를 누르면 일별 요청 수, 요청이 몰린 분(상위 30), 많이 부른 API(숫자가 든 경로 구간은 `{id}`로 묶고 서로 다른 대상 수를 셈), 접속 IP. 분을 누르면 그 1분의 요청 원문(최대 1,000건, 공통 조회는 흐리게).
- `TB_API_LOG.REQ_DATE` 에 인덱스가 없고 행이 많아(개발 DB 960만 행, 날짜 조건 전체 스캔 3초) 기간의 시작·끝 `LOG_SEQ` 를 PK 이진 탐색으로 찾아 PK 범위로 읽는다. DDL 없이 7일 0.2초, 요청이 많던 한 달(8월) 4초.
- **ERP 기록 보강 (2026-12-18)**: ERP `ApiLogInterceptor` 가 `AuthInterceptor` 보다 앞에서 돌고 요청이 끝난 뒤 기록한다. `TB_API_LOG` 에 `STATUS`·`SEC_FLAG`·`ELAPSED_MS`·`QUERY_STR`·`USER_AGENT` 열이 생겼다 ([sql/tb_api_log_columns.sql](sql/tb_api_log_columns.sql), **ERP war 보다 먼저 반영**).
  - 로그인·권한 검사에서 **막힌 요청**(`NO_LOGIN`·`BLOCK_*`), 감시 모드에서 통과시킨 **권한 거부**(`WARN_*`), **로그인 실패**(`LOGIN_*`, 사용자 칸은 시도한 아이디)가 남는다. 예전에는 막힌 요청이 아예 기록되지 않았다.
  - `REMOTE_IP` 는 nginx 의 `X-Real-IP`(없으면 `X-Forwarded-For` 마지막 값)로 남긴 **실제 접속 IP** 다. 보강 전 행은 nginx 컨테이너 IP(172.19.0.x).
  - 화면: 맨 위 **보안 이벤트**(종류·사용자·IP 묶음), 사용자 목록의 `막힘`·`로그인 실패`·`권한 감시`·`오류`·`도구 UA` 열, 상세의 `보안 표시`·`브라우저·도구(User-Agent)`, 1분 원문의 응답 코드·처리 시간·쿼리스트링·User-Agent.
  - 열이 아직 없는 DB 에서는 새 지표를 `-` 로 두고 예전처럼 동작한다 (`sec.has_new_columns`).
  - `도구 UA`: User-Agent 가 비었거나 python·curl·headless·selenium·playwright·bot 등을 포함한 요청 수 (`sec.TOOL_AGENT_RE`). 꾸밀 수 있는 값이라 참고용이다.
- **페이지 넘김 제한**: nginx 가 목록 2페이지 이후 요청을 IP당 1분 21번 넘게 받으면 3초에 1번만 통과시키고 나머지는 429 로 돌려보낸다 ([docs/docker/nginx](../docs/docker/nginx/README.md)). 막힌 요청은 ERP 까지 가지 않아 `TB_API_LOG` 에 없으므로, nginx 가 429 만 따로 쓰는 파일(`SEC_LIMIT_LOG`, 기본 `/nginx-limit/paging-429.log`)을 읽어 날짜·IP·경로별로 묶는다.
  - **사용자**: 막힌 시간 앞뒤 1분 동안 `TB_API_LOG` 에서 같은 경로를 부른 사용자를 찾는다. `REMOTE_IP` 가 실제 IP 인 기록(ERP 기록 보강 후)은 IP 까지 맞춰 확정하고, 아니면 같은 시각·같은 경로를 20건 넘게 부른 사용자를 `추정`으로 보인다(막히기 전 20페이지는 통과하므로).
  - 파일이 없으면 표에 '연결되어 있지 않습니다'로 나온다. 파일은 저절로 비워지지 않는다. 커지면 운영 서버에서 `sudo truncate -s 0 /mnt/tc/nginx/limit-log/paging-429.log`.

**접근**: 로데이터 이력과 보는 사람이 달라 nginx 에서 `/his/sec/` 를 따로 인증한다(`his-sec.htpasswd`, 사내 IP 제한 권장).
his-svc 는 nginx 가 그 location 에서만 붙이는 `X-His-Area: sec` 헤더가 있어야 `/sec` 를 연다. `/his/` location 은 이 헤더를 지우므로 `/his/` 비밀번호로는 보안 감시를 열 수 없다(헤더 없으면 404).

API (`/his/sec/` 아래, 기간은 최대 31일, 기본 최근 7일):

| 경로 | 파라미터 |
|---|---|
| `GET api/users` | `from`, `to`, `mem`(아이디 또는 이름 일부) |
| `GET api/user` | `user`(아이디), `from`, `to` |
| `GET api/minute` | `user`, `at`(`yyyy-mm-dd HH:MM`) |
| `GET api/events` | `from`, `to` — 보안 이벤트 (`available=false` 면 열 추가 전) |
| `GET api/blocked` | `from`, `to` — 페이지 넘김 제한에 걸린 요청 (`available=false` 면 기록 파일 없음) |

## 운영 반영

순서: DB 계정 → 서비스 올리기 → 비밀번호 파일 → nginx. **his-svc 가 먼저 떠 있어야** nginx 가 설정을 읽는다.

### 1. 읽기 전용 DB 계정

`sql/his_ro_user.sql` 의 `<비밀번호>` 를 바꿔 실행한다. 이력 조회에 필요한 테이블만 SELECT, `MEMBER_TB` 는 아이디·이름 컬럼만 준다.
`RAW_DONE_EDIT_TB` GRANT 는 트리거 반영 후에만 성공한다(테이블이 없으면 그 줄만 오류). 트리거를 나중에 반영하면 그때 그 줄만 다시 실행한다.

```bash
"/c/Program Files/MariaDB 10.6/bin/mysql.exe" -h 172.22.0.44 -u erp_user -p --default-character-set=utf8 erp < D:/work/STD/workspace/sberp/his-svc/sql/his_ro_user.sql
```

`erp_user` 에 계정 생성 권한(CREATE USER, GRANT OPTION)이 없으면 root 로 실행한다.

### 2. 파일 올리기 (내 PC)

```bash
scp -P <포트> -r D:/work/STD/workspace/sberp/his-svc <계정>@<운영서버>:/mnt/tc/project/
```

### 3. 운영 compose 에 서비스 추가 (운영 서버)

- `deploy/docker-compose.his-svc.yml` 의 `his-svc:` 블록을 운영 `docker-compose.yml` 의 `services:` 아래에 붙인다.
- 같은 폴더 `.env` 에 추가:

```
HIS_DB_HOST=mariadb
HIS_DB_PASSWORD=<1번의 비밀번호>
```

`HIS_DB_HOST` 는 ERP(Tomcat) 가 접속하는 DB 와 같은 곳으로 둔다(같은 compose 의 `mariadb` 면 그대로).

```bash
docker compose up -d --build his-svc
```
```bash
docker exec his-svc python -c "import urllib.request;print(urllib.request.urlopen('http://127.0.0.1:8000/health').read().decode())"
```

`"ok":true` 가 나와야 한다. `false` 면 `dbError` 에 원인(계정·비밀번호·호스트)이 나온다.

### 4. 접속 비밀번호 파일 (운영 서버)

nginx 컨테이너에 마운트된 `conf.d` 폴더(`/mnt/tc/nginx/conf.d`)에 만든다. `.conf` 가 아니라 nginx 가 설정으로 읽지 않는다.

```bash
printf "his:$(openssl passwd -apr1 '<접속 비밀번호>')\n" > /mnt/tc/nginx/conf.d/his.htpasswd
```

사람을 더 추가하려면 같은 형식의 줄을 `>>` 로 덧붙인다. (bcrypt `-B` 는 alpine nginx 가 못 읽으니 `-apr1` 을 쓴다)

보안 감시(`/his/sec/`)는 **다른 파일, 다른 비밀번호**로 만든다. 볼 사람만 넣는다.

```bash
printf "sec:$(openssl passwd -apr1 '<보안 감시 비밀번호>')\n" > /mnt/tc/nginx/conf.d/his-sec.htpasswd
```

### 5. nginx 설정 (운영 서버)

`deploy/nginx-his.conf` 의 두 `location` 을 `/mnt/tc/nginx/conf.d/stand500.conf` 의 `server_name www.stand500.com;` (443) 블록 안 `location / {` 앞에 붙인다.

```bash
docker exec nginx-ssl nginx -t
```
```bash
docker exec nginx-ssl nginx -s reload
```

`nginx -t` 가 실패하면 reload 하지 않는다. `host not found in upstream "his-svc"` 면 3번(컨테이너 기동·같은 네트워크)을 먼저 확인한다.

### 6. 확인

`https://www.stand500.com/his/` → 비밀번호 창 → 이력 화면. 비밀번호 없이 `api/logs` 를 열면 401 이어야 한다.

보안 감시:

```bash
# 비밀번호 없이 → 401
curl -s -o /dev/null -w '%{http_code}\n' https://www.stand500.com/his/sec/api/users
# /his/ 비밀번호로 헤더를 위조해도 /his/sec/ 는 his-sec.htpasswd 로만 열린다 → 401
curl -s -o /dev/null -w '%{http_code}\n' -u 'his:<이력 비밀번호>' https://www.stand500.com/his/sec/api/users
# his-svc 가 직접 받은 /sec 요청(헤더 없음) → 404
docker exec his-svc python -c "import urllib.request as u
try: u.urlopen('http://127.0.0.1:8000/sec/api/users')
except Exception as e: print(e)"
```

브라우저로 `https://www.stand500.com/his/sec/` → 보안 감시 비밀번호 → 사용자별 요청량 목록.

### 되돌리기

1. `stand500.conf` 에서 `/his` location 두 개를 지우고 `nginx -t` → `nginx -s reload`
2. `docker compose stop his-svc && docker compose rm -f his-svc`, compose·`.env` 에서 블록 삭제
3. DB 계정: `DROP USER 'his_ro'@'%';`

## 페이지 넘김 제한 기록 연결 (운영 서버)

nginx 설정 자체(제한·429 기록 줄)는 [docs/docker/nginx](../docs/docker/nginx/README.md) 의 공통 파일로 올린다. 여기서는 막힌 요청 기록 폴더를 nginx·his-svc 에 붙이는 일만 다룬다.
nginx 의 `conf.d` 는 읽기 전용으로 붙어 있어(`rw=false`) 그 안에는 기록을 쓸 수 없다. 기록 전용 폴더 `/mnt/tc/nginx/limit-log` 를 nginx(쓰기)와 his-svc(읽기 전용)에 따로 붙인다. **nginx 컨테이너를 다시 만들어야 해서 몇 초 끊긴다.**

1. `mkdir -p /mnt/tc/nginx/limit-log`, compose 의 nginx 서비스 `volumes:` 에 `- /mnt/tc/nginx/limit-log:/var/log/nginx/limit` 를 넣고 nginx 만 다시 만든다(`docker compose up -d --no-deps <nginx 서비스>`). **`--no-deps` 를 빼면** nginx 의 `depends_on: tomcat_erp` 때문에 erp 도 점검되고, 공용 `.env`(erp 의 env_file)가 바뀐 뒤라면 erp 컨테이너까지 새로 만들어진다(2026-12-21 운영에서 약 20초 끊김).
2. 폴더가 붙은 뒤에 nginx 공통 설정을 올린다 ([docs/docker/nginx](../docs/docker/nginx/README.md)). 순서를 바꾸면 `nginx -t` 가 실패한다.
3. compose 의 `his-svc:` 에 `deploy/docker-compose.his-svc.yml` 의 `volumes:` 를 넣고, 새 코드를 올려 `docker compose up -d --build --no-deps his-svc`.
4. 확인: 제한에 걸리게 요청을 보내 파일에 줄이 생기는지, 화면 '페이지 넘김 제한' 표에 나오는지 본다.

개발 서버는 `/mnt/tc` 대신 `/docker-project` 다 (`/docker-project/nginx/limit-log`).

## 로컬 실행

```bash
DB_HOST=127.0.0.1 DB_PORT=3306 DB_USER=his_ro DB_PASSWORD=<비밀번호> python -m uvicorn app.main:app --port 8099
```

`http://127.0.0.1:8099/` 로 연다(인증 없음).

보안 감시 화면은 nginx 헤더가 없어 404 가 난다. 로컬에서만 `SEC_REQUIRE_AREA=false` 를 더 주고 `http://127.0.0.1:8099/sec/` 로 연다.
페이지 넘김 제한 표를 보려면 `SEC_LIMIT_LOG=<nginx 형식 429 기록 파일>` 을 준다.

## 확인한 범위 (2026-11-04)

- 임시 로컬 MariaDB 10.6 에 트리거 스크립트·`his_ro` 계정을 만들고, 트리거로 쌓인 이력을 API·화면으로 조회했다(종류·대상·시점 필터와 조합, 잘못된 조건·기간 오류).
- `RAW_DONE_EDIT_TB` 권한이 없을 때 안내만 뜨고 나머지가 조회되는 것을 확인했다.
- Docker 이미지 빌드와 nginx 설정(`nginx -t`·Basic 인증)은 로컬에서 실행해 보지 못했다. 운영 반영 3·5번에서 확인한다.

## 확인한 범위 — 보안 감시 (2026-12-18)

- 개발 DB(`TB_API_LOG` 960만 행)로 로컬 실행: 사용자 목록·상세·1분 원문, 잘못된 기간(31일 초과)·시각·사용자 입력 오류, 헤더 없음·다른 값 404, 기존 이력 화면 영향 없음.
- 실데이터: 12-16 `aaa` 1분 4,163회(`/sls/billList.do` 반복), 다음 1분 수표 상세 305건이 같은 1초에 나감. 8월 `rohan` 1분 800회(`/tst/testStateList.do` 반복).
- nginx 설정(`/his/sec/` 인증·헤더)은 로컬에서 실행해 보지 못했다. 운영 반영 6번의 curl 로 확인한다.
- ERP 기록 보강: 개발 DB 에 열 추가(104초) 후 로컬 Tomcat(8080)으로 실요청 — 없는 아이디 로그인(`LOGIN_NO_USER`), 로그인 없이 조회(`NO_LOGIN`, `X-Forwarded-For` 마지막 값이 IP 로), `;getImage.do` 우회 시도 기록, 권한 밖 조회(`WARN_READ`, 사용자 `ga`), 쿼리 `userPw=***`, 404·500 응답 코드, 오류 화면 중복 행 없음. 열 추가 전에는 예전 형식으로 기록되는 것도 확인. his-svc 로 보안 이벤트·새 열·1분 원문 표시 확인. 열 추가 전 DB 에서의 his-svc 화면은 확인하지 못했다(개발 DB 에 이미 반영).
