# 운영 SSL — 반영일 런북 (인증서 발급 완료)

> nginx 설정 정본은 `docs/docker/nginx`, 자동 갱신은 `SSL-AUTO-RENEW.md`. 아래 설정 예시는 최초 반영 때 것이다.

인증서 위치 (이미 발급됨):

```
/mnt/tc/nginx/certbot/conf/live/stand500.com/fullchain.pem
/mnt/tc/nginx/certbot/conf/live/stand500.com/privkey.pem
```

컨테이너 안에서는 `/etc/letsencrypt/live/stand500.com/` 로 마운트됩니다.

## 반영 전날 (다운타임 없음)

### 1) 인증서에 도메인이 들어있는지 확인

```bash
sudo openssl x509 -in /mnt/tc/nginx/certbot/conf/live/stand500.com/fullchain.pem -noout -ext subjectAltName
```

`stand500.com`, `www.stand500.com`, `file.stand500.com` 이 보여야 합니다.
`file` 이 없으면 파일서버 HTTPS가 인증서 경고가 납니다. 그 경우 DNS-01로 도메인 추가 발급 후 반영하세요.

### 2) 카페24 A레코드

| 호스트 | 가리킬 IP |
|--------|-----------|
| `www` | ERP 서버 사내 IP (기존) |
| `@` | ERP 서버 사내 IP |
| `file` | **ERP 서버 사내 IP** (46번 아님 — Nginx가 46으로 프록시) |

### 3) Nginx 설정 복사

```bash
sudo mkdir -p /mnt/tc/nginx/conf.d
# 지금 정본은 docs/docker/nginx/pro/stand500.conf
sudo cp stand500.conf /mnt/tc/nginx/conf.d/stand500.conf
```

### 4) Nextcloud `config.php` (46번 서버)

`trusted_domains`에 `file.stand500.com` 추가. HTTP IP 접속도 유지됩니다.

```php
'trusted_domains' => array(
  '172.22.0.46',
  'file.stand500.com',
),
'trusted_proxies' => array('ERP서버사내IP'),
'overwritehost' => 'file.stand500.com',
'overwriteprotocol' => 'https',
'overwrite.cli.url' => 'https://file.stand500.com',
```

## 반영 당일

### 5) `.env` — 브라우저용 파일 URL만 HTTPS

```properties
GLOBALS_NC_BASE=https://file.stand500.com
GLOBALS_NC_WEBDAV_BASE=http://172.22.0.46/remote.php/dav/files
```

`GLOBALS_REPORT_PUBLIC_BASE_URL` 은 pdf-svc용이라 **https 도메인으로 바꾸지 마세요.** (컨테이너 내부 HTTP 유지)

### 6) `docker-compose.yml` 교체

`/docker-project/docker-compose.yml` 을 확인합니다 (compose 파일은 저장소에 없고 서버에만 있습니다).

핵심 변경:

- `nginx` 서비스 추가 (80, 443)
- `tomcat_erp` 의 `"80:8080"` 삭제 → `expose: ["8080"]`

### 7) 기동

```bash
cd /docker-project
docker compose up -d
docker compose exec nginx nginx -t
```

`erp` 가 `.env` 를 다시 읽도록 한 번 recreate:

```bash
docker compose up -d --force-recreate tomcat_erp nginx
```

### 8) 확인

```bash
curl -I http://www.stand500.com/              # 301 → https
curl -I https://www.stand500.com/api/
curl -I https://file.stand500.com/
```

브라우저:

1. `https://www.stand500.com/` 로그인
2. 성적서 미리보기 → F12 Network에서 이미지가 `https://file.stand500.com/public.php/dav/...` 인지
3. Mixed Content 경고가 없어야 함

## 트래픽

| URL | 대상 |
|-----|------|
| `https://www.stand500.com/` | Tomcat erp (ROOT, `/api`, `/html`) |
| `https://file.stand500.com/` | Nextcloud `172.22.0.46` |
| `http://ERP:8080/` | Apache (Nginx 경유 아님) |

## Tomcat RemoteIpValve

개발서버에서 안 넣었으면 **반영일에도 넣지 않습니다.** 프론트는 `/api/...` 상대경로를 쓰고, 성적서 이미지 URL은 `GLOBALS_NC_BASE` 가 만듭니다. Valve는 `request.getScheme()` 이 `http` 로 남는 절대 URL이 문제일 때만 나중에 추가하면 됩니다.
