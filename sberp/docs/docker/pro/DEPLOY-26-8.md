# #26-8 운영 반영 절차

> **반영이 끝난 절차다.** his-svc·chamber-svc·nginx 구성을 다시 볼 때만 참고한다.
> 측정일 시작/종료 기능이 중단되어(2026-12-22) **`09_RAW_ENV_TB_migration.sql` 은 실행하면 안 되고**, 측정 [시작]·이관 행 확인과 war 의 `room4` 0건 확인도 지금은 맞지 않는다.

| 항목 | 값 |
|---|---|
| 기준 | `dev/#26-8` |
| DB | `172.22.0.44` / `erp` (MariaDB 10.1) |
| 서버 | 운영 compose(`/mnt/tc/...`), 컨테이너 `erp`(서비스 `tomcat_erp`) · `nginx-ssl` · `mariadb` · `pdf-svc` |
| DB SQL 묶음 | `D:\work\STD\작업기록\운영반영_26-8\` (`00_README.md` 순서대로) |

| 반영 대상 | 언제 | ERP 멈춤 필요 |
|---|---|---|
| DB 1~7 (테이블·챔버 목록·트리거·계정) | 완료 | — |
| chamber-svc 현황판 `/chamber/` | 완료 (ERP 보다 먼저) | 아니오 |
| his-svc 컨테이너 | D-1 (nginx 연결은 D-day) | 아니오 |
| DB 8 (파일서버 메뉴) · 9 (이관) | D-day | **예** |
| ERP `api.war` · 프론트 `ROOT`(별도 담당) | D-day | **예** |
| nginx `/his/` | D-day | 아니오 (ERP 기동 후) |

로컬 명령은 PowerShell, `# 운영 서버에서` 표시가 있는 블록은 SSH 접속 후 bash 에서 실행한다.
`<계정>@<운영서버>`, `<포트>` 는 운영 서버 SSH 정보로 바꾼다.

---

## 1. D-1 — 미리 할 일 (운영 영향 없음)

### 1-1. 파일 준비 · 업로드

| # | 작업 |
|---|---|
| 1 | `api.war` 빌드 (`freemarker`·`slf4j-api`·`egovframework.rte.fdl.logging` 포함 새 빌드). **12-07 15:37 빌드는 되돌린 3F 시험장소 코드(`room4`)가 들어 있어 쓰지 않는다** — 반드시 다시 빌드하고 아래 명령으로 `0` 확인 |
| 2 | `api.war`, his-svc, chamber-svc 를 운영 서버 홈(`~/`)으로 업로드 |
| 3 | 프론트 빌드 산출물 준비 (별도 담당) |
| 4 | 되돌리기용 보관: 현재 `api.war`, `stand500.conf` |

빌드한 war 에 되돌린 코드가 없는지 (`0` 이어야 올린다):

```powershell
Add-Type -AssemblyName System.IO.Compression.FileSystem; $z = [IO.Compression.ZipFile]::OpenRead('D:\work\STD\workspace\sberp\target\api.war'); $n = 0; foreach ($e in $z.Entries | Where-Object { $_.Name -in 'MethodCe.class','MethodClk.class','MethodRe.class','methodMapper.xml' }) { $s = New-Object IO.StreamReader($e.Open()); $n += ([regex]::Matches($s.ReadToEnd(), '(?i)room4')).Count; $s.Close() }; $z.Dispose(); $n
```

```powershell
scp -P <포트> D:/work/STD/workspace/sberp/target/api.war <계정>@<운영서버>:~/
```

```powershell
ssh -p <포트> <계정>@<운영서버> "mkdir -p ~/his-svc ~/chamber-svc"
```

```powershell
scp -P <포트> -r D:/work/STD/workspace/sberp/his-svc/app D:/work/STD/workspace/sberp/his-svc/requirements.txt D:/work/STD/workspace/sberp/his-svc/Dockerfile <계정>@<운영서버>:~/his-svc/
```

```powershell
scp -P <포트> -r D:/work/STD/workspace/sberp/chamber-svc/app D:/work/STD/workspace/sberp/chamber-svc/requirements.txt D:/work/STD/workspace/sberp/chamber-svc/Dockerfile <계정>@<운영서버>:~/chamber-svc/
```

```bash
# 운영 서버에서
sudo mkdir -p /mnt/tc/project/his-svc /mnt/tc/project/chamber-svc
sudo cp -r ~/his-svc/. /mnt/tc/project/his-svc/
sudo cp -r ~/chamber-svc/. /mnt/tc/project/chamber-svc/
sudo find /mnt/tc/project/his-svc /mnt/tc/project/chamber-svc -name __pycache__ -prune -exec rm -rf {} +
# Windows 에서 scp 로 올린 폴더는 소유자만 읽을 수 있게(700) 올라온다. sudo cp 뒤에는 root 전용이 되어
# docker compose --build 가 "open .../app: permission denied" 로 실패하므로 읽기 권한을 열어 둔다.
sudo chmod -R a+rX /mnt/tc/project/his-svc /mnt/tc/project/chamber-svc
ls -la /mnt/tc/project/chamber-svc /mnt/tc/project/chamber-svc/app | head -20
sudo cp /mnt/tc/project/erp/api.war /mnt/tc/project/erp/api.war.bak_26-8
cp /mnt/tc/nginx/conf.d/stand500.conf /mnt/tc/nginx/conf.d/stand500.conf.bak_26-8
```

### 1-2. `.env` (운영 compose 폴더)

`.env` 는 컨테이너를 **새로 만들 때만** 읽는다. 지금 고쳐도 돌고 있는 `erp` 에는 영향이 없다.
단, 이 상태에서 서비스 이름 없이 `docker compose up -d` 를 치면 `erp` 가 다시 만들어지므로 **항상 서비스 이름을 붙여** 실행한다.

키 이름만 확인 (값은 출력하지 않음):

```bash
# 운영 서버에서
cut -d= -f1 .env | grep -v '^#' | sort
```

| 키 | 쓰는 곳 | 없으면 |
|---|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | ERP | **ERP 기동 실패** |
| `GLOBALS_NC_USER`, `GLOBALS_NC_ROOT_FOLDER`, `GLOBALS_NC_WEBDAV_BASE`, `GLOBALS_NC_BASE`, `GLOBALS_NC_APP_PASSWORD`, `GLOBALS_NC_SHARE_TOKEN` | ERP | **ERP 기동 실패** |
| `GLOBALS_PUSH_VAPID_PUBLIC`, `GLOBALS_PUSH_VAPID_PRIVATE` | ERP 웹푸시 (운영 전용 키) | 웹푸시만 꺼짐 |
| `GLOBALS_PDF_*`, `GLOBALS_REPORT_PUBLIC_BASE_URL`, `GLOBALS_SEARCH_*` | ERP | 해당 기능 꺼짐 |
| `HIS_DB_HOST=mariadb`, `HIS_DB_PASSWORD` | his-svc (`07b` 비밀번호) | his-svc DB 연결 실패 |
| `CHAMBER_DB_PASSWORD` | chamber-svc (`07a` 비밀번호) | **chamber-svc 기동 실패** |
| `CHAMBER_SESSION_SECRET` | chamber-svc 쿠키 서명 (`openssl rand -hex 32`) | **chamber-svc 기동 실패** |
| `CHAMBER_MONITOR_MEM_ID` | 모니터 전용 ERP 아이디 | 비워 두면 기능 꺼짐 |
| `CHAMBER_MONITOR_KEY` | 모니터 주소 키 (`openssl rand -hex 24`) | 비워 두면 기능 꺼짐 |

ERP 는 설정을 compose `.env`(환경변수)와 `/usr/local/tomcat/conf/erp.properties` 에서만 읽는다. WAR 안에는 설정값이 없다.

### 1-3. compose 블록 추가

운영 `docker-compose.yml` 의 `services:` 아래에 붙인다. **`ports:` 는 넣지 않는다** (nginx 인증·IP 제한을 우회하게 된다).

- `his-svc/deploy/docker-compose.his-svc.yml` 의 `his-svc:` 블록
- `chamber-svc/deploy/docker-compose.chamber-svc.yml` 의 `chamber-svc:` 블록

### 1-4. his-svc 기동 (nginx 연결은 D-day)

```bash
# 운영 서버에서
docker compose up -d --build his-svc
docker exec his-svc python -c "import urllib.request;print(urllib.request.urlopen('http://127.0.0.1:8000/health').read().decode())"
```

`"ok":true`. nginx 에 연결하지 않으면 밖에서는 열리지 않는다.

```bash
# 운영 서버에서 — /his/ 접속 비밀번호 파일 (alpine nginx 는 -apr1 만 읽는다)
printf "his:$(openssl passwd -apr1 '<접속 비밀번호>')\n" > /mnt/tc/nginx/conf.d/his.htpasswd
```

---

## 2. D-1 — chamber-svc 운영 반영

### 오늘 먼저 올려도 되는 이유

| 확인 | 결과 |
|---|---|
| 쓰는 DB 객체 | `CHAMBER_*` 5개 · `RAW_ENV_TB` · `RAW_TB` · `TEST_TB` · `TEST_ITEM_TB` · `TEST_MNGR_TB` · `JOB_TB` · `SBK_TB` · `MEMBER_TB` — 모두 운영에 있음 (DB 2~7 완료) |
| 계정 권한 | `chamber_svc` 계정·GRANT 완료 (07a) |
| ERP 코드 의존 | 없음. 두 서비스는 DB 로만 만난다. 지금 운영 ERP 는 챔버 테이블을 읽지도 쓰지도 않는다 |
| 쓰는 곳 | `CHAMBER_ETC_USE_TB`·`CHAMBER_ETC_USE_HIS_TB`·챔버 관리 3개 테이블·`MEMBER_TB` 로그인 실패 컬럼뿐 — 지금 ERP 동작에 영향 없음 |
| nginx reload | 기존 연결을 끊지 않는 무중단 반영. `erp` 가 떠 있는 오늘 하는 것이 오히려 안전하다 (`erp` 가 멈춰 있으면 `nginx -t` 가 실패) |

주의할 점

- **측정 행은 D-day 부터 보인다.** 오늘은 `RAW_ENV_TB` 가 비어 있어 현황판에는 현황판에서 직접 기록한 사용만 나온다. → 오늘은 사용자에게 **공지하지 않고** 확인만 한다.
- **로그인 실패 횟수는 ERP 와 같은 칸이다.** 현황판에서 10번 틀리면 ERP 계정도 잠긴다.
- **오늘 시험으로 남긴 [사용] 기록은 [종료]·[삭제]로 정리한다.** 진행 중으로 남아 있으면 내일 새 ERP 가 그 구역의 측정 [시작]을 거부한다.
- 올리는 코드는 작업 폴더의 chamber-svc 다. 올리기 전에 변경분을 커밋해 서버와 저장소를 맞춘다.

### 2-0. 권한 확인 (먼저)

chamber-svc 는 로그인·시험원 목록에서 `MEMBER_TB.WORK_STATE`(재직상태)를 읽는다 (2026-12-04).
이 칸 권한이 없으면 **현황판 로그인이 실패**한다. `07a_chamber_svc_user.sql` 은 2026-12-08 에 원본과 맞췄다 (`WORK_STATE` + `METHOD_*` 12줄).

```sql
-- root 로
SHOW GRANTS FOR 'chamber_svc'@'%';   -- MEMBER_TB 줄에 WORK_STATE, METHOD_*_TB 줄 12개
```

없으면 `07a_chamber_svc_user.sql` 을 root 로 다시 실행한다 (계정이 있으면 GRANT 만 적용).

### 2-1. 기동

```bash
# 운영 서버에서
docker compose up -d --build chamber-svc
docker logs --tail 50 chamber-svc
docker exec chamber-svc python -c "import urllib.request;print(urllib.request.urlopen('http://127.0.0.1:8000/health').read().decode())"
```

`"ok":true`. `false` 면 `07a` 비밀번호와 `.env` 의 `CHAMBER_DB_PASSWORD` 가 같은지 본다.

### 2-2. nginx 연결

`chamber-svc/deploy/nginx-chamber.conf` 의 location 2개(`= /chamber`, `/chamber/`)를 `/mnt/tc/nginx/conf.d/stand500.conf` 의 `server_name www.stand500.com;` (443) 블록 안 `location /api/ {` 앞에 붙인다.
`allow 172.22.0.0/16;` 은 사내망 대역이다.

```bash
# 운영 서버에서
docker exec nginx-ssl nginx -t
docker exec nginx-ssl nginx -s reload
```

`nginx -t` 가 실패하면 reload 하지 않고 `.bak_26-8` 로 되돌린다.

### 2-3. 확인

| # | 확인 | 기대 |
|---|---|---|
| 1 | 사내 PC 에서 `https://www.stand500.com/chamber/` | 로그인 화면 |
| 2 | EMC 부서 계정 로그인 | 현황판, 시험장 목록 |
| 3 | P01(관리자) 계정 → 관리 탭 | 챔버·구역·매핑 표시. P04(기술책임자)는 관리 탭 없음 (시험원 현황·시험원 지정만) |
| 4 | P02 계정 | 현황·이력 보기만 ([사용] 불가) |
| 5 | EMC 외 부서 · P01/P02 아닌 계정 | 로그인 거부 |
| 6 | 시험번호 없이 [사용] → [종료] (본인·P04·P01), 남길 필요 없는 기록은 P01 이 [삭제] | 기록·정리 정상, 진행 중 0건으로 끝냄 |
| 7 | 사내망 밖 (휴대폰 LTE) | 403 |
| 8 | ERP 기존 화면 | 그대로 |

```powershell
curl.exe -s -o NUL -w "%{http_code}" https://www.stand500.com/chamber/
```

사내망 `200`, 밖 `403`.

진행 중 기록이 남지 않았는지 (PC):

```powershell
& "C:\Program Files\MariaDB 10.6\bin\mysql.exe" -h 172.22.0.44 -u erp_user -p --default-character-set=utf8 erp -e "SELECT USE_SEQ, ZONE_SEQ, PURPOSE, MEM_NAME, START_DT FROM CHAMBER_ETC_USE_TB WHERE DEL_YN = 0 AND END_DT IS NULL"
```

결과 없음.

### 2-4. 되돌리기

1. `stand500.conf` 를 `.bak_26-8` 로 복원 → `nginx -t` → `nginx -s reload`
2. `docker compose stop chamber-svc` → `docker compose rm -f chamber-svc`
3. 챔버 테이블·계정은 그대로 둔다 (내일 ERP 가 읽는다)

---

## 3. D-day — ERP 멈춤 구간 진행표

업무 시간 외에 진행한다. ERP 를 멈춘 동안 **사이트 전체가 502** 이므로 미리 공지한다(`/`·`/api/` 모두 `erp:8080`). chamber-svc·his-svc·`mariadb`·`nginx-ssl`·`pdf-svc` 는 멈추지 않는다.

### A. ERP 멈춤

```bash
# 운영 서버에서
docker compose stop tomcat_erp
docker ps -a --filter name=^erp$ --format '{{.Names}} {{.Status}}'
```

`Exited` 확인. 남은 DB 연결 확인 (PC):

```powershell
& "C:\Program Files\MariaDB 10.6\bin\mysql.exe" -h 172.22.0.44 -u erp_user -p erp -e "SELECT USER, HOST, COMMAND, TIME FROM information_schema.PROCESSLIST WHERE USER <> 'system user' ORDER BY USER"
```

ERP 서버 주소에서 온 `erp_user` 연결이 없어야 한다.

### B. DB 백업 · SQL (PC)

```powershell
chcp 65001
```

```powershell
& "C:\Program Files\MariaDB 10.6\bin\mysqldump.exe" -h 172.22.0.44 -u erp_user -p --default-character-set=utf8 --routines --triggers --single-transaction erp --result-file=D:/work/STD/erp_backup_26-8.sql
```

```powershell
& "C:\Program Files\MariaDB 10.6\bin\mysql.exe" -h 172.22.0.44 -u erp_user -p --default-character-set=utf8 erp -e "source D:/work/STD/작업기록/운영반영_26-8/08_POWER_TB_fileserver_menu.sql"
```

09 전에 **RAW_ENV_TB 가 비어 있는지** 따로 본다. 결과가 **0행**이어야 한다. 행이 나오면 09 를 실행하지 말고 누가 넣은 행인지 확인한다. 09 는 그 로데이터·시험방법 행이 이미 있으면 그 항목을 오류 없이 건너뛰어, 기존 측정일이 빠진다.

```powershell
& "C:\Program Files\MariaDB 10.6\bin\mysql.exe" -h 172.22.0.44 -u erp_user -p --default-character-set=utf8 erp -e "SELECT MIG_YN, DEL_YN, COUNT(*) AS CNT, MIN(INS_DT), MAX(INS_DT) FROM RAW_ENV_TB GROUP BY MIG_YN, DEL_YN"
```

```powershell
& "C:\Program Files\MariaDB 10.6\bin\mysql.exe" -h 172.22.0.44 -u erp_user -p --default-character-set=utf8 erp -e "source D:/work/STD/작업기록/운영반영_26-8/09_RAW_ENV_TB_migration.sql"
```

```powershell
& "C:\Program Files\MariaDB 10.6\bin\mysql.exe" -h 172.22.0.44 -u erp_user -p --default-character-set=utf8 erp -e "source D:/work/STD/작업기록/운영반영_26-8/11_RAW_TB_RAW_SEQ_index.sql"
```

- 08: `@menuCode` 가 프론트 메뉴 코드와 같은지 먼저 확인.
- 11 (12-08 추가): 0번 중복 결과가 **0행**이어야 한다 (행이 나오면 중단). 끝의 `SHOW INDEX` 가 1행이면 완료. RAW_TB 에 RAW_SEQ 인덱스가 없어 같은 로데이터 동시 저장 때 교착이 났다 (개발 재현 15회 중 4회 → 인덱스 후 30회 중 0회).
- 09: 0번(날짜로 만들 수 없어 빠지는 행)·2번(건수 대조) 결과 확인. ERP 가 멈춰 있어 그사이 입력이 없으므로 **한 번이면 된다** (다시 실행해도 안전).

### C. 파일 교체

```bash
# 운영 서버에서 — cp 로 덮어쓴다 (mv 는 마운트가 옛 파일을 계속 본다)
sudo cp ~/api.war /mnt/tc/project/erp/api.war
ls -l /mnt/tc/project/erp/api.war
```

프론트(별도 담당)도 이때 `/mnt/tc/project/erp/ROOT` 를 교체한다.

### D. ERP 다시 만들기

`--force-recreate` 로 새 컨테이너를 만든다. 새 `.env` 가 들어가고, 컨테이너 안의 옛 `webapps/api` 폴더가 없어져 새 WAR 로 배포된다.

```bash
# 운영 서버에서
docker compose up -d --no-deps --force-recreate tomcat_erp
docker logs -f --tail 200 erp
```

| 로그 | 뜻 |
|---|---|
| `Server startup in` | 정상 (Ctrl+C 로 로그 보기만 끝낸다) |
| `Could not resolve placeholder 'XXX'` | `.env` 에 `XXX` 없음 → 추가 후 D 다시 |
| `Table ... doesn't exist` | DB SQL 누락 |

### E. nginx 반영 · reload (ERP 기동 후)

nginx 는 `erp` 주소를 reload 때 다시 찾는다. 새 컨테이너는 주소가 바뀔 수 있으므로 **설정을 안 바꿔도 reload 는 반드시 한다.**

`his-svc/deploy/nginx-his.conf` 의 location 2개(`= /his`, `/his/`)를 `stand500.conf` 의 www 443 블록 안 `location /api/ {` 앞에 붙인 뒤:

```bash
# 운영 서버에서
docker exec nginx-ssl nginx -t
docker exec nginx-ssl nginx -s reload
```

```powershell
curl.exe -s -o NUL -w "%{http_code}" https://www.stand500.com/
```

```powershell
curl.exe -s https://www.stand500.com/api/push/config.do
```

`200`, `"configured":true`. 502 가 계속되면 reload 누락이거나 ERP 가 아직 기동 중이다.

### F. 확인 후 재개 공지

| # | 확인 | 기대 |
|---|---|---|
| 1 | ERP 로그인 · 기존 화면 | 정상 |
| 2 | 측정 [시작] → [저장] → [종료] | 측정장소(구역) 필수, 측정 행 생성, 시험기간·교정일 확인 |
| 3 | 같은 구역 두 번째 [시작] | 거부 |
| 4 | 현황판에서 [사용] 중인 구역으로 ERP [시작] | 거부 |
| 5 | ERP [시작] 후 현황판 | 30초 안에 사용 중 표시 |
| 6 | RE 시험 [시작] | RE (Below)·RE (Above) 구역 표시 |
| 7 | TEL 시험 [시작] | 구역 선택 없이 시작 |
| 8 | 이관된 로데이터 상세 | 기존 측정일 표시, 소요시간 빈칸 |
| 9 | 성적서(report.do) | 시험환경·측정일 출력 |
| 10 | 잠금 예외(공통코드 RU) 사용자로 완료 로데이터 저장 | 저장됨 |
| 11 | 계정권한 설정 | 파일서버현황 메뉴 (P01·P02 읽기·쓰기) |
| 12 | `https://www.stand500.com/his/` | 비밀번호 창 → 이력 화면. 비밀번호 없이 `api/logs` 는 401 |

---

## 4. 되돌리기 (D-day)

| 대상 | 방법 |
|---|---|
| ERP | `docker compose stop tomcat_erp` → `sudo cp /mnt/tc/project/erp/api.war.bak_26-8 /mnt/tc/project/erp/api.war` → `docker compose up -d --no-deps --force-recreate tomcat_erp` → `docker exec nginx-ssl nginx -s reload`. 새 테이블은 옛 ERP 에 영향 없어 그대로 둔다 |
| nginx | `stand500.conf.bak_26-8` 복원 → `nginx -t` → `nginx -s reload` |
| his-svc | `/his` location 삭제 → reload, `docker compose stop his-svc` → `docker compose rm -f his-svc` |
| DB 전체 | `erp_backup_26-8.sql` 복원 (최후 수단) |

---

## 5. 정할 것

| # | 내용 | 담당 |
|---|---|---|
| 1 | `08` 의 `@menuCode` 가 프론트 메뉴 코드와 같은지 | 프론트 |
| 2 | 프론트 배포를 D-day 멈춤 구간에 같이 | 프론트 |
| 3 | 현황판 모니터 전용 계정 (`CHAMBER_MONITOR_MEM_ID`) | ERP |
| 4 | `/chamber/` 허용 대역 `172.22.0.0/16` 외 필요 여부 | 인프라 |
| 5 | 모든 시험방법이 구역에 매핑됐는지 (CE·RA·RB·ESD·RS·EFT·SURGE·CS·MF·VDIP·CLK·DP·TEL) | 기획 |
