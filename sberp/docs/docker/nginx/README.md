# nginx 설정 (개발·운영 공통 정본)

서버의 `conf.d` 는 이 폴더에서 올린다. 서버에서 직접 고치면 두 서버가 다시 어긋나므로, 여기를 고쳐 두 서버에 같이 올린다.

| 저장소 | 서버 `conf.d/` | 내용 |
|---|---|---|
| `common/00-common.conf` | `00-common.conf` | 기록 형식(`timed`, `paging_block`), WebSocket map, 페이지 넘김 제한 zone. http 수준 |
| `common/snippets/log.conf` | `snippets/log.conf` | 접근 기록 2줄(전체 `timed` + 429 전용). **모든 server 블록**에서 include |
| `common/snippets/erp-app.conf` | `snippets/erp-app.conf` | ERP 본 서비스 443 블록 내용(타임아웃, `/chamber/` `/his/` `/his/sec/` `/api/` `/`) |
| `dev/stand500.conf` | `stand500.conf` (개발) | 도메인·인증서·80 넘김, 현황판 센서 주소 `/chamber/api/dht` (개발 전용) |
| `pro/stand500.conf` | `stand500.conf` (운영) | 도메인·인증서·80 넘김, `stand500.com`→`www` 넘김, `file.stand500.com`(Nextcloud) |

`his.htpasswd`, `his-sec.htpasswd` 는 서버에만 있다 (저장소에 넣지 않는다).

- `snippets/` 는 nginx.conf 의 `include /etc/nginx/conf.d/*.conf` 에 걸리지 않아 따로 읽히지 않는다.
- server 블록에 `access_log` 가 하나라도 있으면 nginx.conf 의 `access_log` 는 그 블록에 물려지지 않는다. 그래서 기록은 `snippets/log.conf` 로만 넣고, 새 server 블록을 만들면 거기에도 include 한다.
- 429 기록 폴더가 nginx 에 붙어 있어야 `nginx -t` 가 통과한다: `<호스트>/nginx/limit-log:/var/log/nginx/limit` (운영 `/mnt/tc`, 개발 `/docker-project`).

## 올리는 방법

`conf.d` 는 nginx 에 읽기 전용으로 붙어 있지만 호스트 폴더라 파일만 바꾸고 `reload` 하면 된다. 컨테이너를 다시 만들지 않는다.

1. 로컬(PowerShell)에서 올린다. `<서버>` 는 개발 `172.22.0.40`, 운영 `172.22.0.44`, `<dev|pro>` 는 그 서버 것.
   ```powershell
   ssh -p 56342 bob51@<서버> "rm -rf /tmp/nginx-new && mkdir -p /tmp/nginx-new/snippets"
   scp -P 56342 D:/work/STD/workspace/sberp/docs/docker/nginx/common/00-common.conf D:/work/STD/workspace/sberp/docs/docker/nginx/<dev|pro>/stand500.conf bob51@<서버>:/tmp/nginx-new/
   scp -P 56342 D:/work/STD/workspace/sberp/docs/docker/nginx/common/snippets/log.conf D:/work/STD/workspace/sberp/docs/docker/nginx/common/snippets/erp-app.conf bob51@<서버>:/tmp/nginx-new/snippets/
   ```
2. 서버에서 백업 → 바꾸기 → 검사 → 반영. `N` 은 운영 `/mnt/tc/nginx`, 개발 `/docker-project/nginx`.
   ```bash
   N=/mnt/tc/nginx; C=$N/conf.d
   sudo cp -a $C $N/conf.d.bak_$(date +%m%d_%H%M)
   sudo mkdir -p $C/snippets
   sudo cp /tmp/nginx-new/00-common.conf /tmp/nginx-new/stand500.conf $C/
   sudo cp /tmp/nginx-new/snippets/*.conf $C/snippets/
   sudo rm -f $C/00-paging-limit.conf        # 00-common.conf 로 합쳐졌다. 남겨 두면 zone 중복으로 nginx -t 실패
   sudo chmod -R a+rX $C
   docker exec nginx-ssl nginx -t && docker exec nginx-ssl nginx -s reload
   ```
3. `nginx -t` 가 실패하면 reload 되지 않으므로 서비스는 그대로다. 백업으로 되돌린다.
   ```bash
   B=$(ls -d $N/conf.d.bak_* | tail -1); sudo rm -rf $C/snippets $C/00-common.conf; sudo cp -a $B/. $C/; docker exec nginx-ssl nginx -t
   ```
4. 확인
   ```bash
   docker exec nginx-ssl nginx -T 2>/dev/null | grep -c 'snippets/'      # include 가 펼쳐졌는지 (0 이 아니면 됨)
   curl -sk -o /dev/null -w '%{http_code}\n' https://localhost/ -H 'Host: www.stand500.com'
   docker logs --tail 3 nginx-ssl 2>/dev/null   # access.log 는 컨테이너 출력으로 나간다. 줄 끝에 rt= urt= us= 가 붙는지
   ```
