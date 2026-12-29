# SSL 자동 갱신 — acme.sh + DNS 별칭(CNAME 위임)

운영(`stand500.com`·`www`·`file`)과 개발(`dev.stand500.com`) 인증서를 사람 손 없이 갱신하는 절차.
기존 문서 `SSL-NGINX.md`(운영 반영), `../dev/SSL-NGINX-DEV.md`(개발 수동 발급)를 대체하지 않고 **갱신 부분만** 바꾼다.

## 왜 바꾸나

| 현재 | 문제 |
|------|------|
| 서버가 사설 IP(172.22.0.40/44) | Let's Encrypt 가 서버에 접속할 수 없어 HTTP-01 불가 → DNS-01 만 가능 |
| DNS 가 카페24 | 카페24 DNS 는 API 가 없어 certbot/acme.sh 가 TXT 를 자동으로 못 넣는다 → `--manual` |
| `--manual` 발급 | `certbot renew` 가 안 된다. 90일마다 사람이 TXT 를 넣어야 한다 |
| Let's Encrypt 만료 메일 | 2025년에 중단됐다. **아무도 안 알려 준다** |

결과: 개발 인증서가 2026-12-14 에 만료됐다. 운영은 2026-11-19 수동 갱신, **2027-02-17 만료**.

인증서 유효기간은 앞으로 더 짧아진다(유료 인증서도 2026-03 부터 최대 200일). 수동 갱신은 점점 자주 해야 하므로 자동화가 답이다.

## 구조

카페24 네임서버와 기존 레코드는 **그대로 둔다.** `_acme-challenge` 이름만 API 가 되는 DNS(Cloudflare)로 넘긴다.

```
Let's Encrypt ──TXT 조회──▶ _acme-challenge.www.stand500.com   (카페24)
                                 │ CNAME
                                 ▼
                           _acme-challenge.<보조도메인>          (Cloudflare, API 로 acme.sh 가 TXT 기록)
```

- `<보조도메인>`: 인증 전용으로 새로 사서 Cloudflare 무료 플랜에 올린 도메인 (예: `stand500-acme.com`).
  Cloudflare 무료 플랜은 `acme.stand500.com` 같은 하위 도메인만 따로 올릴 수 없어서 별도 도메인이 필요하다.
- acme.sh 의 `--challenge-alias` 가 이 CNAME 을 따라가 보조도메인에 TXT 를 쓴다.
  (certbot 의 Cloudflare 플러그인은 CNAME 을 따라가지 않아서 acme.sh 를 쓴다)
- 갱신되면 acme.sh 가 파일을 복사하고 `nginx -s reload` 를 실행한다. reload 는 기존 연결을 끊지 않는다.

## 미결 — 관리자 결정

| # | 항목 | 비고 |
|---|------|------|
| 1 | 보조도메인 구매·소유 계정 | 연 1~2만원대. 회사 계정으로 |
| 2 | Cloudflare 계정 소유자 | 개인 계정 금지. 토큰 재발급 가능한 사람 2명 이상 |
| 3 | 개발용 보조도메인을 따로 둘지 | 아래 「보안」 참고. 권장은 별도 |
| 4 | 알림 채널 | Slack Incoming Webhook URL 1개 (7장) |

### 보안 — 토큰 하나로 무엇이 가능한가

Cloudflare 토큰은 보조도메인 존만 수정할 수 있지만, `_acme-challenge.*.stand500.com` 이 그 존을 가리키므로
**토큰을 가진 사람은 stand500.com 인증서를 발급받을 수 있다.**
개발서버에 운영과 같은 토큰을 두면, 개발서버가 뚫렸을 때 운영 도메인을 위장할 수 있다
(`SSL-NGINX-DEV.md` 가 운영 개인키를 개발에 두지 말라고 한 것과 같은 이유).
→ 개발은 **별도 보조도메인 + 별도 토큰**을 권장한다. 비용 때문에 공유한다면 위험을 감수한다는 결정을 남긴다.

---

## 1. Cloudflare 준비 (관리자, 1회)

1. 보조도메인을 Cloudflare 에 Add site (Free) → 도메인 등록업체에서 네임서버를 Cloudflare 가 준 값으로 바꾼다.
2. My Profile → API Tokens → Create Token → **Edit zone DNS** 템플릿
   - Permissions: `Zone` / `DNS` / `Edit`
   - Zone Resources: `Include` / `Specific zone` / **보조도메인만**
3. 발급된 **토큰**과 보조도메인 Overview 화면의 **Zone ID** 를 관리자 비밀 보관함에 저장한다.
   토큰은 채팅·문서·git 에 붙이지 않는다. 서버에 직접 입력한다(3장).

확인 (PC 에서):

```powershell
nslookup -type=NS <보조도메인> 1.1.1.1
```

`*.ns.cloudflare.com` 이 나오면 된다.

---

## 2. 카페24 DNS — TXT 삭제 후 CNAME 추가

### 2-1. 남아 있는 TXT 부터 지운다

지난 수동 발급 때 넣은 TXT 가 그대로 남아 있다 (2026-12-14 카페24 네임서버 실측).

| 호스트 | 현재 |
|--------|------|
| `_acme-challenge` | TXT |
| `_acme-challenge.www` | TXT |
| `_acme-challenge.file` | TXT |
| `_acme-challenge.dev` | TXT |

**같은 이름에 CNAME 과 다른 레코드를 함께 둘 수 없다.** 먼저 TXT 4개를 지운다.
TXT 는 발급 검증 때만 쓰이므로 지워도 지금 서비스 중인 인증서에는 영향이 없다.

### 2-2. CNAME 추가 — 「별칭(CNAME) 관리」 화면

| 호스트 | 값 |
|--------|-----|
| `_acme-challenge` | `_acme-challenge.<보조도메인>` |
| `_acme-challenge.www` | `_acme-challenge.<보조도메인>` |
| `_acme-challenge.file` | `_acme-challenge.<보조도메인>` |
| `_acme-challenge.dev` | `_acme-challenge.<개발 보조도메인>` (공유하기로 했으면 운영과 같은 값) |

> ⚠️ `*.stand500.com → stand500.com` 와일드카드 CNAME 은 **건드리지 않는다.** (`../dev/SSL-NGINX-DEV.md` 1장)
>
> 카페24 가 CNAME 호스트에 `_` 를 거부하면 이 방식은 쓸 수 없다. 그때는 stand500.com 네임서버 자체를
> Cloudflare 로 옮기는 안을 검토한다(메일·기타 레코드 전부 이전 필요 — 별도 작업).

### 2-3. 확인 (PC 에서)

```powershell
nslookup -type=CNAME _acme-challenge.www.stand500.com 1.1.1.1
```

`canonical name = _acme-challenge.<보조도메인>` 이 나와야 한다. 세 이름 모두 확인한다.
ERP 접속도 그대로인지 본다:

```powershell
nslookup www.stand500.com 1.1.1.1
```

`172.22.0.44` 가 나오면 된다.

---

## 3. 운영 서버에 acme.sh 설치 (bob51@172.22.0.44)

PC 에서 접속:

```powershell
ssh -p 56342 bob51@172.22.0.44
```

이후는 **서버에서**, root 로 진행한다. acme.sh 와 갱신 cron 이 root 에 붙는다.

```bash
sudo -i
```

### 3-1. nginx 가 인증서를 어디서 읽는지 먼저 확인

```bash
docker inspect nginx-ssl --format '{{range .Mounts}}{{.Source}} -> {{.Destination}}{{"\n"}}{{end}}'
```

`/mnt/tc/nginx/certbot/conf -> /etc/letsencrypt` 줄이 있어야 한다. 다르면 아래 경로를 그 값으로 바꿔 읽는다.

> 새 인증서를 이 **이미 마운트된 폴더 안**(`.../conf/acme/`)에 넣는다.
> 그래서 compose 를 고치거나 컨테이너를 다시 만들 필요가 없다. 기존 certbot 인증서(`live/`)도 그대로 남아 되돌리기용이 된다.

### 3-2. 설치

```bash
git clone --depth 1 https://github.com/acmesh-official/acme.sh.git /tmp/acme.sh
```

```bash
cd /tmp/acme.sh && ./acme.sh --install && cd ~ && rm -rf /tmp/acme.sh
```

```bash
source ~/.bashrc
acme.sh --set-default-ca --server letsencrypt
```

> acme.sh 기본 CA 는 ZeroSSL 이다. 위 명령으로 Let's Encrypt 로 맞춘다.

설치 시 root crontab 에 하루 1회 갱신 점검이 등록된다:

```bash
crontab -l | grep acme.sh
```

### 3-3. Cloudflare 토큰 입력 — 화면에 안 남게

```bash
read -rsp 'CF_Token: ' CF_Token; echo; export CF_Token
read -rp  'CF_Zone_ID: ' CF_Zone_ID; export CF_Zone_ID
ALIAS=<보조도메인>
```

첫 발급이 성공하면 acme.sh 가 이 값을 `/root/.acme.sh/account.conf` 에 저장해 갱신 때 다시 쓴다.

---

## 4. 발급 — 스테이징으로 먼저

Let's Encrypt 는 실패 횟수 제한(도메인당 시간당 5회)이 있다. 연습은 스테이징에서 한다.

```bash
acme.sh --issue --dns dns_cf \
  -d stand500.com -d www.stand500.com -d file.stand500.com \
  --challenge-alias "$ALIAS" \
  --server letsencrypt_test
```

`Cert success.` 가 나오면 스테이징 인증서를 지우고 정식으로 발급한다:

```bash
acme.sh --remove -d stand500.com --ecc
rm -rf /root/.acme.sh/stand500.com_ecc
```

```bash
acme.sh --issue --dns dns_cf \
  -d stand500.com -d www.stand500.com -d file.stand500.com \
  --challenge-alias "$ALIAS"
```

> 키는 ECDSA(ec-256)가 기본이다. 지금 운영 인증서(발급자 `YE1`)도 ECDSA 라 바뀌는 것 없다.

---

## 5. nginx 로 넘기기 + reload 훅

### 5-1. 복사 위치와 reload 명령 등록

```bash
mkdir -p /mnt/tc/nginx/certbot/conf/acme/stand500.com
```

```bash
acme.sh --install-cert -d stand500.com --ecc \
  --key-file       /mnt/tc/nginx/certbot/conf/acme/stand500.com/privkey.pem \
  --fullchain-file /mnt/tc/nginx/certbot/conf/acme/stand500.com/fullchain.pem \
  --reloadcmd "docker exec nginx-ssl nginx -t && docker exec nginx-ssl nginx -s reload"
```

이 설정은 저장되어 **갱신 때마다** 파일 복사 → `nginx -t` → reload 가 자동으로 돈다.
`nginx -t` 가 실패하면 reload 하지 않아 기존 설정으로 계속 서비스한다.

### 5-2. stand500.conf 경로 교체

server 블록 3개(`www`, `stand500.com`, `file`)의 `ssl_certificate` 2줄씩, 모두 6줄이 바뀐다.

```bash
cp /mnt/tc/nginx/conf.d/stand500.conf /mnt/tc/nginx/conf.d/stand500.conf.bak-$(date +%F)
```

```bash
sed -i 's#/etc/letsencrypt/live/stand500.com/#/etc/letsencrypt/acme/stand500.com/#g' /mnt/tc/nginx/conf.d/stand500.conf
grep -n 'ssl_certificate' /mnt/tc/nginx/conf.d/stand500.conf
```

6줄 모두 `/etc/letsencrypt/acme/stand500.com/` 이어야 한다.

> 백업 파일명이 `.conf` 로 끝나지 않으므로 nginx 가 읽지 않는다. `.bak.conf` 같은 이름은 쓰지 말 것.

```bash
docker exec nginx-ssl nginx -t && docker exec nginx-ssl nginx -s reload
```

저장소 사본 `docs/docker/pro/nginx/conf.d/stand500.conf` 도 같은 경로로 고친다.

---

## 6. 확인

**서버에서** — 목록과 다음 갱신일:

```bash
acme.sh --list
```

`Renew` 열에 다음 갱신 예정일이 보인다(만료 약 30일 전).

**PC 에서** — 실제 서비스 중인 인증서:

```powershell
foreach($n in 'www.stand500.com','file.stand500.com'){ $c=New-Object Net.Sockets.TcpClient('172.22.0.44',443); $s=New-Object Net.Security.SslStream($c.GetStream(),$false,({$true})); $s.AuthenticateAsClient($n); $x=New-Object Security.Cryptography.X509Certificates.X509Certificate2($s.RemoteCertificate); "$n 시작=$($x.NotBefore) 만료=$($x.NotAfter)"; $c.Close() }
```

시작일이 오늘이면 새 인증서다. 브라우저로 `https://www.stand500.com/`, `https://file.stand500.com/` 도 열어 본다.

### 6-1. 자동 갱신 리허설 (1회)

훅까지 실제로 도는지 강제 갱신으로 확인한다. 같은 인증서 재발급은 주당 5회 제한이 있으니 **한 번만** 한다.

```bash
acme.sh --renew -d stand500.com --ecc --force
```

끝에 `Run reload cmd` 와 `Reload success` 가 보이면 된다. 6장 PowerShell 로 시작일이 다시 바뀌었는지 본다.

---

## 7. 만료 감시 — 갱신이 조용히 실패할 때 대비

acme.sh 가 실패하면 아무도 모른다(토큰 만료, Cloudflare 결제 문제, 카페24 레코드 삭제 등).
acme.sh 와 **별개로** 매일 실제 서비스 인증서를 읽어 21일 이하로 남으면 알린다.
스크립트: `docs/docker/pro/ssl-expiry-check.sh` (운영·개발 3개 도메인 점검)

PC 에서 업로드:

```powershell
scp -P 56342 D:\work\STD\workspace\sberp\docs\docker\pro\ssl-expiry-check.sh bob51@172.22.0.44:/tmp/
```

서버에서 (root):

```bash
install -m 755 /tmp/ssl-expiry-check.sh /usr/local/bin/ssl-expiry-check.sh && sed -i 's/\r$//' /usr/local/bin/ssl-expiry-check.sh
```

Slack 알림을 쓸 경우 Webhook URL 을 한 줄로 저장 (없으면 로그만 남는다):

```bash
read -rsp 'Slack Webhook URL: ' U; echo "$U" > /root/.ssl-alert-webhook; chmod 600 /root/.ssl-alert-webhook; unset U
```

cron 등록과 시험 실행:

```bash
(crontab -l 2>/dev/null; echo '0 9 * * * /usr/local/bin/ssl-expiry-check.sh') | crontab -
/usr/local/bin/ssl-expiry-check.sh; tail -n 5 /var/log/ssl-expiry-check.log
```

`OK www.stand500.com NN일 남음` 줄이 보이면 된다.
(개발 인증서가 만료된 상태라면 `WARN dev.stand500.com` 이 찍히고 Slack 으로 가는 것까지 확인된다)

---

## 8. 개발서버 적용 (tom@172.22.0.40, `/docker-project`)

3~6장과 같고 아래만 다르다.

| 항목 | 개발 값 |
|------|---------|
| 접속 | `ssh tom@172.22.0.40` (기본 포트) |
| 토큰·ALIAS | 개발 보조도메인 것 (미결 #3) |
| 발급 | `acme.sh --issue --dns dns_cf -d dev.stand500.com --challenge-alias "$ALIAS"` |
| 마운트 확인 | `docker compose -f /docker-project/docker-compose.yml ps nginx` 로 컨테이너 이름 확인 후 3-1 과 같은 `docker inspect` |
| 복사 위치 | `/docker-project/nginx/certbot/conf/acme/dev.stand500.com/` |
| reloadcmd | `"cd /docker-project && docker compose exec -T nginx nginx -t && docker compose exec -T nginx nginx -s reload"` |
| conf 교체 | `sed -i 's#/etc/letsencrypt/live/dev.stand500.com/#/etc/letsencrypt/acme/dev.stand500.com/#g' /docker-project/nginx/conf.d/stand500.conf` |
| 확인 | PC 에서 6장 PowerShell 의 IP 를 `172.22.0.40`, 도메인을 `dev.stand500.com` 으로 |

> 개발 compose 에 `/etc/letsencrypt` 마운트가 없으면 `SSL-NGINX-DEV.md` 3-1 대로 먼저 넣는다.
> 만료 감시(7장)는 운영 서버 한 곳에서 개발까지 점검하므로 개발에는 설치하지 않는다.

---

## 9. 되돌리기

기존 certbot 인증서(`live/stand500.com/`)는 지우지 않았다. 만료(2027-02-17) 전이라면 즉시 되돌릴 수 있다.

```bash
sed -i 's#/etc/letsencrypt/acme/stand500.com/#/etc/letsencrypt/live/stand500.com/#g' /mnt/tc/nginx/conf.d/stand500.conf
docker exec nginx-ssl nginx -t && docker exec nginx-ssl nginx -s reload
```

자동 갱신을 완전히 멈추려면:

```bash
acme.sh --remove -d stand500.com --ecc
```

이후 갱신은 수동(`SSL-NGINX-DEV.md` 2장 방식)으로 돌아가며, 카페24 CNAME 을 지우고 TXT 를 다시 넣어야 한다.

---

## 10. 문제 해결

| 증상 | 확인 |
|------|------|
| `Invalid domain` / `Error add txt for domain` | 토큰 권한(Zone·DNS·Edit), 토큰의 Zone 이 보조도메인인지, `CF_Zone_ID` 가 맞는지 |
| `Verify error ... No TXT record found` | 2-3 의 CNAME 확인. 카페24 TXT 가 남아 있으면 CNAME 이 무시된다 |
| 시간당 실패 제한에 걸림 | 1시간 대기. 시험은 `--server letsencrypt_test` 로 |
| `nginx: [emerg] cannot load certificate "/etc/letsencrypt/acme/..."` | 3-1 마운트 경로와 5-1 복사 위치가 다르다. `docker exec nginx-ssl ls /etc/letsencrypt/acme/stand500.com/` |
| `file.stand500.com` 만 인증서 경고 | 발급 때 `-d file.stand500.com` 을 빠뜨렸다. `acme.sh --list` 의 SAN 확인 |
| 갱신은 됐는데 브라우저가 옛 인증서 | reload 훅 실패. `/root/.acme.sh/acme.sh.log` 에서 `reload` 검색. 수동: `docker exec nginx-ssl nginx -s reload` |
| `docker exec` 권한 오류 | acme.sh 를 root 가 아닌 계정으로 설치했다. root 로 재설치 |
| 감시 스크립트가 `인증서를 읽지 못했습니다` | 해당 서버 nginx 가 내려갔거나 운영→개발 443 방화벽. `openssl s_client -connect 172.22.0.40:443` 로 직접 확인 |

---

## 관련 문서

- `SSL-NGINX.md` — 운영 nginx·SSL 최초 반영
- `../dev/SSL-NGINX-DEV.md` — 개발 수동 발급(DNS-01 `--manual`), 카페24 와일드카드 CNAME 주의
- `ssl-expiry-check.sh` — 7장 만료 감시 스크립트
