# ONLYOFFICE (개발 172.22.0.41) — 장애 원인·복구

## Exited (137) 이 의미하는 것

| 코드 | 의미 | 흔한 원인 |
|------|------|-----------|
| **137** | SIGKILL로 강제 종료 | **메모리 부족(OOM killer)**, `docker stop`, 호스트 재부팅 후 미기동 |

ONLYOFFICE Document Server는 **RAM 2GB 이상**을 씁니다. dev 서버에 tomcat·nextcloud·apache 등이 같이 있으면 OOM으로 137 종료가 자주 납니다.

## 왜 "혼자" 죽어 있었나 (3일째 Exited)

1. **OOM(137)** 으로 죽었거나, 누군가 `docker stop onlyoffice` 실행
2. 기존 컨테이너에 **`restart: unless-stopped`** 만 설정된 경우  
   → **`docker stop`으로 내리면 Docker가 다시 올리지 않음** (의도된 동작)
3. compose 없이 `docker run` 으로만 만들었으면 **restart 정책 자체가 없을 수 있음**
4. (부가) NC ↔ DS **JWT 불일치** 시 `empty?doc=...` **400** — 기동 직후 헬스체크 실패. 보통 137의 직접 원인은 아니지만 NC 연동 오류로 같이 점검

## 로그에서 본 JWT 400

```
error downloadFile:url=http://nextcloud/.../onlyoffice/empty?doc=eyJ...
status code 400
```

Document Server → Nextcloud 내부 통신은 되지만 **JWT 검증 실패**.

**조치 (둘 중 하나):**

- **JWT 끄기 (dev 권장)**  
  - compose: `ONLYOFFICE_JWT_ENABLED=false`  
  - NC 관리자 → ONLYOFFICE → JWT/Secret **비활성**
- **JWT 켜기**  
  - compose `ONLYOFFICE_JWT_SECRET` 과 NC ONLYOFFICE Secret **동일 값**

볼륨 `onlyoffice_etc` 에 예전 `local.json` JWT 설정이 남아 있으면 env 와 어긋날 수 있음:

```bash
docker exec onlyoffice cat /etc/onlyoffice/documentserver/local.json | grep -i jwt
docker exec -u www-data nextcloud php occ config:app:get onlyoffice jwt_secret
```

## 자동 재기동 (repo 반영)

개발 파일서버의 `docker-compose.yml` ONLYOFFICE 설정:

- `restart: always` — 크래시·OOM 종료 후 **자동 재기동**
- `mem_limit: 3072m` — 호스트 전체 OOM 완화
- `healthcheck` — 기동 완료 여부 확인
- 이미지 **`:8.2` 고정** — `latest` 급변 방지

> `restart: always`도 **`docker stop` 직후에는** daemon 재시작 전까지는 올리지 않음.  
> 운영 중 "죽으면 살려라"는 **OOM/크래시 복구**용.

## 서버 적용 (server2)

```bash
cd <서버의 compose 폴더>

# 1) 현재 restart 정책 확인
docker inspect onlyoffice --format '{{.HostConfig.RestartPolicy.Name}}'

# 2) OOM 이력 확인
dmesg -T | grep -i 'killed process' | tail -20
free -h

# 3) compose 로 재생성 (restart: always 적용)
docker compose up -d --force-recreate onlyoffice

# 4) 1~3분 후 확인
docker ps | grep onlyoffice
curl -I http://127.0.0.1:8888/web-apps/apps/api/documents/api.js
curl -sf http://127.0.0.1:8888/healthcheck && echo OK

# 5) JWT/NC 연동 로그
tail -30 /var/log/onlyoffice/documentserver/docservice/out.log
```

## Nextcloud ONLYOFFICE 앱 (dev)

| 항목 | 값 |
|------|-----|
| Document Server (브라우저) | `http://172.22.0.41:8888` |
| NC 내부 주소 (DS→NC) | `http://nextcloud` (같은 docker network) |
| JWT | compose `ONLYOFFICE_JWT_*` 와 **일치** |

## ERP 미리보기

- API: `/api/nc/preview-onlyoffice?path=/ERP/.../file.docx&mode=view`
- 브라우저가 로드: `http://172.22.0.41:8888/web-apps/apps/api/documents/api.js`
