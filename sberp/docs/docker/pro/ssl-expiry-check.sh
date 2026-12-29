#!/bin/bash
# SSL 만료 감시 — acme.sh 와 별개로 돈다. 자동 갱신이 조용히 실패해도 여기서 잡는다.
# 설치 위치: 운영 서버 /usr/local/bin/ssl-expiry-check.sh (root crontab 매일 09:00)
# 절차: docs/docker/pro/SSL-AUTO-RENEW.md 7장

WARN_DAYS=21                              # 남은 일수가 이 값 이하면 경고
WEBHOOK_FILE=/root/.ssl-alert-webhook     # 한 줄: Slack Incoming Webhook URL. 없으면 로그만 남긴다
LOG=/var/log/ssl-expiry-check.log

check() { # $1=접속 IP  $2=도메인(SNI)
  local end left msg
  end=$(echo | timeout 10 openssl s_client -connect "$1:443" -servername "$2" 2>/dev/null \
        | openssl x509 -noout -enddate 2>/dev/null | cut -d= -f2)
  if [ -z "$end" ]; then
    msg="[SSL] $2 ($1) 인증서를 읽지 못했습니다. nginx 상태 확인 필요"
  else
    left=$(( ( $(date -d "$end" +%s) - $(date +%s) ) / 86400 ))
    if [ "$left" -gt "$WARN_DAYS" ]; then
      echo "$(date '+%F %T') OK   $2 ${left}일 남음" >> "$LOG"
      return
    fi
    msg="[SSL] $2 만료 ${left}일 전 ($end). 자동 갱신이 안 되고 있음 — acme.sh 로그 확인"
  fi
  echo "$(date '+%F %T') WARN $msg" >> "$LOG"
  if [ -s "$WEBHOOK_FILE" ]; then
    curl -s -m 10 -X POST -H 'Content-type: application/json' \
      --data "{\"text\":\"$msg\"}" "$(head -n1 "$WEBHOOK_FILE")" > /dev/null
  fi
}

check 172.22.0.44 www.stand500.com
check 172.22.0.44 file.stand500.com
check 172.22.0.40 dev.stand500.com
