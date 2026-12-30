# 개발서버 Nginx + SSL — tom@tom /docker-project

**현재 상태: Let's Encrypt 정식 인증서 (`dev.stand500.com`).**
2026-09-15 자체서명에서 전환. 자체서명 절차는 [부록 A](#부록-a-자체서명으로-되돌리기)에 남겨 둔다.

## 왜 자체서명을 버렸나

브라우저는 **인증서가 검증되지 않은 페이지에서 서비스워커 등록을 차단한다.**
경고창에서 「고급 → 계속」을 눌러 화면이 보이더라도 `serviceWorker.register()` 는 실패한다.
웹푸시 알림이 서비스워커를 요구하므로 자체서명으로는 개발서버에서 테스트 자체가 불가능했다.

카메라·위치 등 다른 보안 컨텍스트 기능도 같은 제약을 받는다.

---

## 포트

| 서비스 | 포트 | 역할 |
|--------|------|------|
| **Nginx** | **80 → 443**, **443** | SSL 종료 → Tomcat |
| **Tomcat erp** | 내부 8080 | `/api`, `/html/`, ROOT |
| **Apache** | **8080** | Nginx와 별도 |

## 디렉터리

```
/docker-project/
├── project/erp/
├── nginx/
│   ├── conf.d/stand500.conf
│   ├── ssl/                      ← 자체서명 (부록 A. 지금은 미사용)
│   │   ├── selfsigned.crt
│   │   └── selfsigned.key
│   └── certbot/
│       ├── conf/                 ← Let's Encrypt. 컨테이너의 /etc/letsencrypt
│       │   └── live/dev.stand500.com/{fullchain,privkey}.pem
│       └── www/                  ← HTTP-01 용. 사설 IP라 실제로는 안 쓴다
└── docker-compose.yml
```

---

## 1. DNS — 카페24

`stand500.com` 네임서버는 `ns1/ns3.cafe24dns.co.kr` 이다. 카페24 DNS 관리에서 레코드를 넣는다.

### ⚠️ 와일드카드 CNAME 을 지우지 말 것

카페24 「별칭(CNAME) 관리」에 아래 항목이 있다.

```
*.stand500.com  →  stand500.com
```

`www.stand500.com` 이 **자기 레코드 없이 이 와일드카드로 해결되고 있다.**
지우면 운영 ERP 접속이 끊긴다.

와일드카드는 "따로 정해진 게 없을 때만" 적용되는 기본값이다.
**더 구체적인 레코드가 항상 이긴다.** 그러니 `dev` A 레코드를 추가하기만 하면 되고,
와일드카드는 그대로 두면 된다. 운영의 `file.stand500.com` 도 같은 방식이다.

### 넣을 레코드

CNAME 관리가 아니라 **A 레코드 관리** 화면에서 작업한다.

| 유형 | 호스트 | 값 | 시점 |
|------|--------|-----|------|
| **A** | `dev` | `172.22.0.40` | 미리 |
| **TXT** | `_acme-challenge.dev` | certbot 이 알려주는 값 | 발급 중 |

A 레코드는 인증서 발급과 무관하다. **DNS-01 은 TXT 만 본다.**

> 공인 DNS 에 사내 IP(`172.22.x`)를 넣는 구성이다. 운영도 같은 방식이라 카페24에서 허용된다.
> 사설 IP 라서 Let's Encrypt 가 서버에 접속할 수 없고, 그래서 **HTTP-01 은 쓸 수 없다.**

### 확인

```bash
nslookup dev.stand500.com 1.1.1.1
```

`172.22.0.40` 이 나오고 **`Aliases:` 줄이 없어야** 성공이다.
`Aliases:` 가 보이면 아직 와일드카드를 타고 있는 것이다(= 운영 IP 로 간다).

---

## 2. 인증서 발급 (DNS-01)

### 개발 compose 에는 certbot 서비스가 없다

운영 `docker-compose.yml` 에는 certbot 서비스가 있지만 **개발에는 없다.**
`docker compose run --rm certbot ...` 은 실패한다. compose 를 건드리지 않고 일회성으로 실행한다.

```bash
sudo mkdir -p /docker-project/nginx/certbot/conf
```

```bash
sudo docker run --rm -it \
  -v /docker-project/nginx/certbot/conf:/etc/letsencrypt \
  -v /docker-project/nginx/certbot/www:/var/www/certbot \
  certbot/certbot certonly \
    --manual --preferred-challenges dns \
    -d dev.stand500.com \
    --agree-tos -m 관리자이메일@stand500.com --no-eff-email
```

### TXT 등록 후 — 엔터 전에 반드시 확인

명령이 아래에서 멈춘다.

```
Please deploy a DNS TXT record under the name:
_acme-challenge.dev.stand500.com
with the following value:
gfj9Xq...
Press Enter to Continue
```

이 값을 카페24에 TXT 로 넣고, **전파를 확인한 뒤에** 엔터를 누른다.

```bash
nslookup -type=TXT _acme-challenge.dev.stand500.com 1.1.1.1
```

> **성급하게 엔터를 누르면 실패한다.** Let's Encrypt 는 **시간당 검증 실패 5회** 제한이 있어,
> 몇 번 실패하면 한 시간을 기다려야 한다. 보통 전파에 1~5분 걸린다.

성공하면 아래에 생성된다.

```
/docker-project/nginx/certbot/conf/live/dev.stand500.com/fullchain.pem
/docker-project/nginx/certbot/conf/live/dev.stand500.com/privkey.pem
```

> 운영 인증서에 `dev` 를 추가해 파일을 복사해 오는 방법도 있지만 **권하지 않는다.**
> 운영 도메인의 개인키가 개발서버에 생겨, 개발서버가 뚫리면 `stand500.com`·`www`·`file`
> 전부를 위장할 수 있게 된다. 개발 전용 인증서를 따로 발급받는다.

---

## 3. Nginx 반영

### 3-1. compose 볼륨 추가

`/etc/letsencrypt` 마운트가 없으면 발급받아도 nginx 가 파일을 못 본다.

```yaml
  nginx:
    volumes:
      - /docker-project/nginx/conf.d:/etc/nginx/conf.d:ro
      - /docker-project/nginx/ssl:/etc/nginx/ssl:ro
      - /docker-project/nginx/certbot/conf:/etc/letsencrypt:ro    # ← 추가
      - /docker-project/nginx/certbot/www:/var/www/certbot:ro
      - /docker-project/nginx/logs:/var/log/nginx
```

### 3-2. stand500.conf — 443 블록 2줄

```nginx
    # 변경 전 (자체서명)
    ssl_certificate     /etc/nginx/ssl/selfsigned.crt;
    ssl_certificate_key /etc/nginx/ssl/selfsigned.key;

    # 변경 후 (Let's Encrypt)
    ssl_certificate     /etc/letsencrypt/live/dev.stand500.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/dev.stand500.com/privkey.pem;
```

### 3-3. 적용 — `reload` 가 아니라 `up -d`

볼륨이 바뀌었으므로 컨테이너를 다시 만들어야 한다.
conf 파일만 고쳤을 때는 `nginx -s reload` 로 충분하다.

```bash
cd /docker-project
docker compose up -d nginx
docker compose exec nginx nginx -t
```

---

## 4. 확인

```bash
# -k 없이 성공해야 한다
curl -I https://dev.stand500.com/api/

# 어느 서버의 인증서인지
echo | openssl s_client -connect 172.22.0.40:443 -servername dev.stand500.com 2>/dev/null \
  | openssl x509 -noout -subject -issuer
```

```
subject=CN=dev.stand500.com
issuer=C=US, O=Let's Encrypt, ...
```

### IP 로 접속하면 이제 경고가 뜬다

인증서가 `dev.stand500.com` 전용이라 `https://172.22.0.40` 은 이름이 맞지 않는다.
**앞으로는 도메인으로 접속한다.** 웹푸시·카메라도 도메인으로 들어가야 동작한다.

### 개발서버인지 운영서버인지 구분

두 서버가 같은 ERP 화면을 서비스해서 눈으로는 구분되지 않는다. **인증서로 판단한다.**

| 확인 위치 | 개발 | 운영 |
|-----------|------|------|
| 주소창 자물쇠 → 인증서 → 발급 대상 | `dev.stand500.com` | `stand500.com` |
| F12 → Network → Remote Address | `172.22.0.40` | `172.22.0.44` |

> `/api/*.do` 응답으로는 구분할 수 없다. 컨트롤러가 없어도
> `mvc:default-servlet-handler` 가 핸들러를 잡아 AuthInterceptor 가 돌기 때문에,
> 양쪽 모두 `{"result":false,"message":"로그인정보가 없습니다"}` 를 돌려준다.

---

## 5. 갱신 — 90일마다 수동

`--manual` 은 자동 갱신이 되지 않는다. `certbot renew` 도 동작하지 않는다.
만료 전에 **2번 절차를 그대로 반복**한다. TXT 값은 매번 새로 발급된다.

```bash
# 만료일 확인
sudo openssl x509 -enddate -noout \
  -in /docker-project/nginx/certbot/conf/live/dev.stand500.com/fullchain.pem
```

갱신 후 nginx 재적용:

```bash
docker compose exec nginx nginx -s reload
```

---

## 6. .env (개발)

```properties
PDF_ERP_HOST=erp
PDF_ERP_PORT=8080
GLOBALS_REPORT_PUBLIC_BASE_URL=https://172.22.0.40/api
```

> `GLOBALS_REPORT_PUBLIC_BASE_URL` 은 성적서 HTML 의 CSS·이미지 절대경로에 쓰인다.
> 도메인으로 바꾸려면 pdf-svc 컨테이너가 `dev.stand500.com` 을 해석할 수 있어야 한다.
> 컨테이너 내부 DNS 로 사내 도메인이 풀리지 않으면 IP 를 유지한다.

---

## 7. 프론트 / QR

```javascript
// API
fetch('/api/sam/...', { credentials: 'include' });

// QR (HTTPS origin)
const qrUrl = location.origin + '/html/sample_list.html?pageIndex=3';
// → https://dev.stand500.com/html/...
```

---

## 문제 해결

| 증상 | 확인 |
|------|------|
| `nginx: [emerg] cannot load certificate` | `/etc/letsencrypt` 볼륨 마운트 누락. `docker compose up -d nginx` 로 재생성했는지 |
| 브라우저가 운영서버로 간다 | 크롬 자체 DNS 캐시. `chrome://net-internals/#dns` → Clear host cache, `#sockets` → Flush socket pools. 또는 시크릿 창 |
| `nslookup` 에 `Aliases:` 가 보인다 | `dev` A 레코드가 아직 없다. 와일드카드 CNAME 을 타고 운영으로 간다 |
| certbot 검증 실패 | TXT 전파 전에 엔터를 눌렀다. 시간당 5회 제한이 있어 한 시간 대기 |
| TXT 호스트명에 `_` 입력 거부 | 카페24 패널 제약. DNS-01 을 쓸 수 없으니 별도 방법 필요 |
| 502 Bad Gateway | `erp` 컨테이너 기동, `expose 8080` |
| 인증서 경고 | IP 로 접속했을 것. `dev.stand500.com` 으로 접속 |
| 서비스워커 등록 실패 | 인증서 문제거나 IP 접속. 도메인으로 접속했는지 확인 |

---

## 부록 A. 자체서명으로 되돌리기

Let's Encrypt 발급이 막혔을 때만 쓴다. **이 상태에서는 웹푸시가 동작하지 않는다.**

```bash
mkdir -p /docker-project/nginx/ssl
openssl req -x509 -nodes -days 825 -newkey rsa:2048 \
  -keyout /docker-project/nginx/ssl/selfsigned.key \
  -out /docker-project/nginx/ssl/selfsigned.crt \
  -subj "/CN=172.22.0.40" \
  -addext "subjectAltName=IP:172.22.0.40,DNS:localhost,DNS:dev.stand500.com"
```

```bash
chmod 644 /docker-project/nginx/ssl/selfsigned.crt
chmod 600 /docker-project/nginx/ssl/selfsigned.key
```

`stand500.conf` 의 `ssl_certificate` 2줄을 `/etc/nginx/ssl/selfsigned.*` 로 되돌리고 reload.
브라우저에서 「고급 → 계속」 1회.

---

## 관련 문서

- `docs/docker/pro/SSL-NGINX.md` — 운영 인증서 (`stand500.com`, `www`, `file` 다중 도메인)
- `docs/design/web-push-notification.md` — 웹푸시. 이 문서의 SSL 전환이 전제 조건
