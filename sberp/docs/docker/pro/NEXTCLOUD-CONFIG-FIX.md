# 운영 Nextcloud(46) config.php 정상화 + 업로드 한도 2G

작성 2026-10-08. 대상: 운영 파일서버 `kim@fileserver` (172.22.0.46, SSH 포트 56342)

## 배경 (2026-10-07 조사 결과)

- 개발(41) Nextcloud 는 설치 직전 `config.php` 에 `objectstore`(MinIO)를 **수작업**으로 넣어 MinIO primary storage 로 설치됐다(2025-12-04).
- 운영(46)은 2026-04-27 설치 시 이 수작업(MinIO 전용 계정 생성 + objectstore 추가)이 빠져 **로컬 디스크**로 설치됐다. 버킷만 설치 51초 전에 만들어졌고 비어 있다.
- 운영 `config.php` 는 손으로 다시 쓴 형태(2026-08-21 폴더 변경)라 Nextcloud 가 넣는 기본 항목이 빠져 있다.
  - `apps_paths` 없음 → onlyoffice 앱이 `custom_apps` 가 아닌 `/var/www/html/apps` 에 설치됨 → **이미지 업그레이드 시 삭제됨**
  - Redis 캐시/파일잠금 설정 없음 → 잠금을 DB 가 처리 (Redis 는 PHP 세션에만 사용 중)
  - `'mainteinance'` 오타 키
- 운영 업로드 한도가 이미지 기본 512M. nginx(`client_max_body_size 2g`)·ERP(`maxUploadSize` 2GB)·개발서버(2G)와 불일치.
- MinIO 로의 전환은 하지 않는다 — 단일 HW RAID(PERC H755) 위라 안정성 이득이 없고, 247G 이관 위험만 있다.

## 0. config.php 개발(41) vs 운영(46) 비교 (2026-10-07 실측)

| 항목 | 개발 41 | 운영 46 | 이번 작업 |
|---|---|---|---|
| `objectstore` (MinIO) | 있음 | 없음 | **하지 않음** (넣으면 기존 파일 전부 안 보임) |
| `apps_paths` | apps(읽기전용) + custom_apps(쓰기) | 없음 | 추가 |
| `memcache.local` | APCu | 없음 | 추가 |
| `memcache.distributed` / `memcache.locking` | Redis | 없음 | 추가 |
| `redis` | host=redis, port=6379 | 없음 | 추가 |
| `upgrade.disable-web` | true | 없음 | 추가 |
| `overwrite.cli.url` | `http://221.110.54.98:8090` | 없음 | 추가 (`https://file.stand500.com`) |
| `htaccess.RewriteBase` | `/` | 없음 | 하지 않음 (URL 에서 index.php 빼는 용도, ERP 무관) |
| `public_webdav` | true | 없음 | 하지 않음 (아래 참고) |
| `maintenance` | `maintenance` => false | `mainteinance` 오타 | 오타 키 삭제 |
| `dbport` | `''` | 없음 | 하지 않음 (기본값과 같음) |
| `trusted_domains` | 41:8090, nextcloud | localhost, 46, nextcloud, file.stand500.com | 유지 (서버별 값) |
| `trusted_proxies` | 없음 | 172.22.0.44 (nginx) | 유지 |
| `allow_local_remote_servers` | 없음 | true | 유지 (내부 IP 의 ONLYOFFICE·Collabora 통신용) |
| `trashbin_retention_obligation` | 없음 | `0, 30` | 유지 |
| `version` | 31.0.11.2 | 32.0.8.2 | — |

`public_webdav`: ERP 는 공유 토큰으로 `public.php/dav/files/{token}/...` 를 쓴다(`NextcloudDavServiceImpl`). 운영은 이 키 없이 동작 중이므로 넣지 않는다. 실제로 Nextcloud 가 읽는 키인지는 `docker exec nextcloud grep -rl public_webdav /var/www/html/lib /var/www/html/apps` 로 확인(결과 없으면 무의미한 키).

### ONLYOFFICE 앱이 업그레이드 때 사라진 원인

- 공식 이미지는 Nextcloud 버전이 바뀌면 `/var/www/html` 을 새 버전으로 덮어쓰며 `apps/` 를 **기본 앱만 남기고 지운다**. 보존되는 것은 `config`, `data`, `custom_apps`, `themes` 뿐.
- 개발: `apps_paths` 로 추가 앱이 `custom_apps` 에 설치 → 업그레이드해도 유지.
- 운영: `apps_paths` 가 없어 onlyoffice 가 `apps/onlyoffice` 에 설치(2026-10-07 확인) → 31→32 업그레이드(2026-09-12 컨테이너 재생성) 때 삭제 → 앱스토어에서 재설치 → 다시 `apps/` 에 설치된 상태.
- 즉 ONLYOFFICE 서버(Document Server) 설정 차이가 아니라 **운영 config.php 의 `apps_paths` 누락**이 원인. 앱 설정값(DocumentServerUrl 등)은 DB 에 남아 있어 재설치만으로 복구됐던 것.

## 1. 바꾸는 것과 운영 영향

`config.php` 는 요청마다 읽힌다 → **재시작 없이 즉시 반영**. 직접 편집하지 않고 `occ` 로만 바꾼다(문법 오류 시 전체 500 장애 방지).

| 변경 | 효과 | 운영/ERP 영향 | 위험 |
|---|---|---|---|
| `apps_paths` 추가 + onlyoffice 를 `custom_apps` 로 이동 | 업그레이드해도 앱 유지 | 이동하는 수십 초 동안 ONLYOFFICE 편집 불가 | 낮음. 앱 설정은 DB 에 있어 유지됨 |
| `memcache.local` = APCu | PHP 로컬 캐시 → 화면 속도 개선 | 없음 | CLI 에서 APCu 꺼져 있으면 occ·cron 오류 → **사전점검 필수** |
| `memcache.distributed`/`memcache.locking` = Redis | 파일 잠금을 DB → Redis | 전환 순간 업로드 중 요청 1건 실패 가능 | Redis 가 죽으면 NC 오류 (이미 세션 때문에 같은 조건) |
| `overwrite.cli.url` = `https://file.stand500.com` | cron/occ 가 만드는 링크(알림 메일 등) 주소 | 없음 (ERP 는 WebDAV 내부주소 사용) | 낮음 |
| `upgrade.disable-web` = true | 웹 업데이터 차단 (도커는 이미지로만 업그레이드) | 없음 | 없음 |
| `mainteinance` 오타 키 삭제 | 정리 | 없음 | 없음 |
| compose: `PHP_UPLOAD_LIMIT=2G`, `APACHE_BODY_LIMIT=0` | 업로드 한도 2G | **nextcloud 컨테이너 재생성 → 30초~1분 파일서버 중단** | 이미지가 바뀌어 있으면 의도치 않은 업그레이드 → 사전점검 필수 |

작업 중 유지보수 모드(약 1분) 동안 ERP 첨부 업로드/다운로드가 503 으로 실패한다 → **업무시간 외 작업**.

### 절대 건드리지 않는 항목

| 항목 | 바꾸면 |
|---|---|
| `objectstore` | 추가 순간 기존 파일 247G 전부 안 보임 |
| `datadirectory` | 파일 전부 안 보임 |
| `instanceid` | 캐시·미리보기(appdata) 위치가 바뀌어 전부 재생성 |
| `secret`, `passwordsalt` | 로그인 세션·암호화된 설정값(앱 비밀번호 등) 깨짐 → ERP 인증 실패 가능 |
| `dbhost`/`dbname`/`dbuser`/`dbpassword` | DB 연결 끊김 → 전체 장애 |
| `trusted_domains`, `trusted_proxies` | 도메인/nginx 경유 접속 차단 |

### 백그라운드 작업(cron)

- 호스트 `kim` crontab 에서 매일 03:00 실행(`backgroundjobs_mode=cron`). **하루 1회 유지**(휴지통 비우기 용도).
- 휴지통 보관은 `trashbin_retention_obligation '0, 30'` (최대 30일) — 그대로.
- 참고: 버전 정리·알림 메일 등 다른 백그라운드 작업도 하루 1회로 같이 돈다. Redis 잠금은 TTL 로 자동 만료되므로 cron 주기와 무관.

## 2. 작업 절차 (운영 서버에서)

### 2-0. 사전 점검 — 하나라도 다르면 중단

```bash
docker exec nextcloud php -m | grep -i -E "^(apcu|redis)$"
```
→ `apcu`, `redis` 두 줄

```bash
docker exec nextcloud php -i | grep apc.enable_cli
```
→ `apc.enable_cli => On`

```bash
[ "$(docker inspect -f '{{.Image}}' nextcloud)" = "$(docker image inspect -f '{{.Id}}' nextcloud:stable-apache)" ] && echo "이미지 동일 OK" || echo "이미지 다름 - 중단"
```
→ `이미지 동일 OK` (다르면 컨테이너 재생성 시 Nextcloud 가 업그레이드된다)

### 2-1. 백업

```bash
sudo cp -a /srv/docker/nextcloud/config/config.php /srv/docker/nextcloud/config.php.bak-20261008
```
```bash
sudo cp -a /opt/docker-compose.yml /opt/docker-compose.yml.bak-20261008
```

### 2-2. 유지보수 모드 ON

```bash
docker exec -u www-data nextcloud php occ maintenance:mode --on
```

### 2-3. config.php 설정

> 적용 완료 → 건너뜀: `apps_paths` + onlyoffice 이동(2-4) (2026-10-08), `memcache.local`·`redis`·`memcache.distributed`·`memcache.locking` (2026-10-12).
> 남은 것: `overwrite.cli.url`, `upgrade.disable-web`, `mainteinance` 오타 삭제, 2-6 compose(업로드 2G).
> ⚠️ `apps_paths` 를 `occ config:system:set apps_paths 0 path ...` 처럼 한 칸씩 넣으면 안 된다.
> 첫 줄 직후 `url` 이 없는 불완전한 항목이 되어 Nextcloud 가 "apps directory not found!" 로 부팅 불가 → 이후 occ 전부 실패.
> 넣어야 한다면 배열 전체를 한 번에 써야 한다(php 로 config.php 재작성).

```bash
docker exec -u www-data nextcloud sh -c 'set -e
php occ config:system:set redis host --value=redis
php occ config:system:set redis port --value=6379 --type=integer
php occ config:system:set memcache.local --value="\OC\Memcache\APCu"
php occ config:system:set memcache.distributed --value="\OC\Memcache\Redis"
php occ config:system:set memcache.locking --value="\OC\Memcache\Redis"
php occ config:system:set overwrite.cli.url --value=https://file.stand500.com
php occ config:system:set upgrade.disable-web --value=true --type=boolean
php occ config:system:delete mainteinance
echo CONFIG-OK'
```
→ 마지막에 `CONFIG-OK`

### 2-4. onlyoffice 앱을 custom_apps 로 이동

```bash
docker exec nextcloud sh -c 'cp -a /var/www/html/apps/onlyoffice /var/www/html/custom_apps/ && rm -rf /var/www/html/apps/onlyoffice && ls -ld /var/www/html/custom_apps/onlyoffice'
```
→ `www-data www-data ... /var/www/html/custom_apps/onlyoffice`

### 2-5. 유지보수 모드 OFF + 앱 확인

```bash
docker exec -u www-data nextcloud php occ maintenance:mode --off
```
```bash
docker exec -u www-data nextcloud php occ app:list | grep -i onlyoffice
```
→ Enabled 목록에 `onlyoffice: 9.14.2`

### 2-6. compose 반영 (업로드 한도 2G) — 컨테이너 재생성

PC 에서 문서 compose 업로드:
```bash
scp -P 56342 D:/work/STD/workspace/sberp/docs/docker/pro/file/docker-compose.yml kim@172.22.0.46:~/docker-compose.yml.new
```

서버에서 차이 확인 — **아래 3가지 외의 차이(특히 비밀번호 줄)가 나오면 중단**:
```bash
diff -b /opt/docker-compose.yml ~/docker-compose.yml.new
```
예상되는 차이: ① 맨 위 주석 ② nextcloud 에 `APACHE_BODY_LIMIT=0`, `PHP_UPLOAD_LIMIT=2G`(+주석) 추가 ③ onlyoffice 중복 logs 볼륨 1줄 삭제

새 파일 문법 검사 (출력 없으면 정상):
```bash
docker compose -f ~/docker-compose.yml.new config -q
```

재생성 전 `/var/www/html` 익명 볼륨 ID 기록 (재생성 후 같아야 함):
```bash
docker inspect -f '{{range .Mounts}}{{if eq .Destination "/var/www/html"}}{{.Name}}{{end}}{{end}}' nextcloud
```

반영 + nextcloud 만 재생성 (onlyoffice·collabora 는 건드리지 않음):
```bash
sudo cp ~/docker-compose.yml.new /opt/docker-compose.yml && cd /opt && docker compose up -d nextcloud
```

## 3. 검증

```bash
docker exec -u www-data nextcloud php occ status
```
→ `installed: true`, `maintenance: false`, `versionstring: 32.0.8`

```bash
docker exec -u www-data nextcloud php occ config:list system | grep -E -A3 "apps_paths|memcache|\"redis\"|overwrite.cli.url|upgrade.disable-web|mainteinance"
```
→ 새 항목 표시, `mainteinance` 없음

```bash
docker exec nextcloud php -r 'echo ini_get("upload_max_filesize"), " / ", ini_get("post_max_size"), PHP_EOL;'
```
→ `2G / 2G`

```bash
docker exec nc-redis redis-cli info keyspace
```
→ 웹 화면 몇 번 연 뒤 키 수가 이전(16개)보다 증가

```bash
docker exec -u www-data nextcloud php occ setupchecks
```
→ memcache/파일잠금 관련 경고 사라짐

수동 확인:
- [ ] ERP 첨부 업로드·다운로드 (가능하면 600MB 이상 파일 1건)
- [ ] Nextcloud 웹(file.stand500.com) 로그인·폴더 탐색
- [ ] ONLYOFFICE 로 문서 열기·저장
- [ ] 다음날 03:00 cron 후 `/tmp/nc-cron.log` 에 오류 없음

## 4. 되돌리기

config.php 원복 (즉시 반영):
```bash
sudo cp -a /srv/docker/nextcloud/config.php.bak-20261008 /srv/docker/nextcloud/config/config.php
```
※ 원복하면 `apps_paths` 가 사라져 custom_apps 의 onlyoffice 를 못 찾는다 → 앱도 되돌린다:
```bash
docker exec nextcloud sh -c 'cp -a /var/www/html/custom_apps/onlyoffice /var/www/html/apps/ && rm -rf /var/www/html/custom_apps/onlyoffice'
```

compose 원복:
```bash
sudo cp /opt/docker-compose.yml.bak-20261008 /opt/docker-compose.yml && cd /opt && docker compose up -d nextcloud
```

btrfs 시간별 스냅샷도 있다: `/srv/docker/nextcloud/config/.snapshots/<번호>/snapshot/config.php`

## 5. 남은 작업 — 개발(41) 대비 (2026-10-12 기준)

| 구분 | 항목 | 개발 41 | 운영 46 | 할 일 | 운영 중단 |
|---|---|---|---|---|---|
| config | `overwrite.cli.url` | `http://221.110.54.98:8090` | 없음 | `https://file.stand500.com` 추가 | 없음 |
| config | `upgrade.disable-web` | true | 없음 | true 추가 | 없음 |
| config | maintenance 키 | `maintenance` | `mainteinance` 오타 | 오타 키 삭제 | 없음 |
| compose | `PHP_UPLOAD_LIMIT` | 2G | 512M(기본) | 2G | 재생성 30초~1분 |
| compose | `APACHE_BODY_LIMIT` | 0(무제한) | 1G(기본) | 0 | (위와 같이) |
| compose | onlyoffice logs 볼륨 | 정상 | 중복 1줄 | 삭제 | onlyoffice 다음 재생성 때 반영 |
| 결정 필요 | 앱 | groupfolders, fulltextsearch(+elasticsearch), analytics | 없음 | 운영에서 쓸 기능인지 결정 | 앱 설치만, 없음 |
| 결정 필요 | 백그라운드 작업 | cron 없음(AJAX, 마지막 9/30) | 매일 03:00 | 개발도 매일 cron 등록 권장 | 없음 |
| 결정 필요 | Nextcloud 버전 | 31.0.11 | 32.0.8 | 개발을 32 로 올려 맞춤 | 개발만 |
| 결정 필요 | 이미지 태그 | stable / latest | stable / latest | 버전 고정 (양쪽) | 다음 재생성 때 |
| 결정 필요 | MinIO | 사용(primary) | 미사용, 9000/9001 노출 | 운영: depends_on·포트 정리 또는 제거 | 재생성 |
| 결정 필요 | 서버 밖 백업 | 없음 | 없음 | 데이터 + nc-db 덤프 백업 구성 | 없음 |
| 유지 | `objectstore` | MinIO | 로컬 디스크 | **바꾸지 않음** | — |
| 유지 | `trusted_domains`/`trusted_proxies`/`allow_local_remote_servers`/휴지통 30일 | 서버별 값 | 서버별 값 | 그대로 | — |
| 유지 | `htaccess.RewriteBase`, `public_webdav` | 있음 | 없음 | 넣지 않음 (ERP 무관 / 운영은 없이 정상 동작) | — |
| 완료 | `apps_paths` + onlyoffice → custom_apps | 있음 | ✅ 10/08 | — | — |
| 완료 | APCu + Redis(캐시·잠금) | 있음 | ✅ 10/12 | — | — |

## 6. 기타 메모

- `minio` 서비스: 미사용. `depends_on` 에서 빼고 9000/9001 포트 노출 정리 또는 서비스 제거 검토.
- 이미지 태그 고정: `nextcloud:stable-apache`, `onlyoffice/documentserver:latest`, `minio/minio:latest` → 버전 고정.
- `hooks/before-starting/ensure-onlyoffice.sh`: 운영 compose 에 마운트돼 있지 않다. onlyoffice 를 custom_apps 로 옮기면 필요 없음.
- 서버 밖 백업(데이터 + nc-db 덤프) 구성.
