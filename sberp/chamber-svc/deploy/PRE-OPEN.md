# 현황판 선오픈 (ERP #26-8 배포 전) — 2026-12-02

ERP 운영 반영이 늦어져 현황판(chamber-svc)을 먼저 연다.
기존 ERP 화면에서 입력하는 측정일은 시험원 현황에 ◆(예전 측정일)로 바로 보인다.

기본 절차는 `docs/docker/pro/DEPLOY-26-8.md` 의 **2. D-1 — chamber-svc 운영 반영** 과 같다. 이 문서는 거기에 더하는 것만 적는다.

## 선오픈 동안 동작

| 항목 | 동작 |
|---|---|
| 현황판 사용 시작·종료 | 정상. 1인 1시험 · 구역 사용 중 확인은 현황판 기록끼리만 한다 |
| ERP 측정 행(새 로데이터 [시작]·[종료]) 막대 | 없음 (`RAW_ENV_TB` 가 비어 있음) |
| 시험원 현황 ◆ | 시험방법 테이블(`METHOD_*_TB`)의 측정일을 읽는다. 기존 화면에서 저장하는 대로 나온다 |
| ERP 가 현황판 사용 중을 확인 | 없음 (ERP 배포와 함께 들어온다) |

◆ 를 어디서 읽나: `RAW_ENV_TB` 의 MIG_YN 1·2 행 + 시험방법 테이블 측정일 중 `RAW_ENV_TB` 에 같은 로데이터 · 같은 방법 행이 **없는 것만**
(이관 SQL 과 같은 날짜 식 · 같은 `NOT EXISTS`). 이관 뒤에는 저절로 `RAW_ENV_TB` 쪽만 남아 두 번 나오지 않는다. 설정을 바꿀 필요 없음.

## 1. 권한 추가 (운영 DB)

`chamber-svc/sql/chamber_svc_user.sql` 의 `METHOD_*` GRANT 12줄 — 측정일 · 서명 · 저장한 사람 컬럼만 SELECT.
파일 전체를 다시 실행해도 된다 (계정이 있으면 CREATE USER 는 건너뛰고 GRANT 만 적용). GRANT 권한이 있는 계정으로 실행한다.

권한이 없으면 현황판은 그대로 뜨고, ◆ 에 시험방법 테이블 측정일만 빠진다 (로그에 경고).

**`MEMBER_TB.WORK_STATE` 권한은 반드시 먼저** (2026-12-04): 재직 여부를 퇴사일 대신 재직상태(1 재직)로 본다.
이 컬럼 권한 없이 새 이미지를 띄우면 로그인 · 시험원 목록 쿼리가 실패한다. 같은 파일을 실행하면 함께 들어간다.
```sql
SHOW GRANTS FOR 'chamber_svc'@'%';   -- MEMBER_TB 줄에 WORK_STATE 가 있어야 한다
```

## 2. 올리기 · 띄우기 · nginx

`DEPLOY-26-8.md` 2장 그대로 (업로드 → `docker compose up -d --build chamber-svc` → health → nginx location 2개 → reload).

## 3. 확인

| # | 확인 | 기대 |
|---|---|---|
| 1 | `/chamber/health` | `"ok":true` |
| 2 | 기존 ERP 화면에서 측정일 저장 → 시험원 현황 "기간" | 그 날짜·시각에 ◆ |
| 3 | `docker logs chamber-svc` 에 "시험방법 테이블 측정일을 읽지 못했습니다" | 없음 (있으면 1번 권한) |

## 4. ERP 배포(D-day) 때 할 것

1. `CHAMBER_TB.sql` · `RAW_ENV_TB.sql` 은 이미 반영돼 있으면 건너뛴다. 이관 SQL(`RAW_ENV_TB_migration.sql`)은 그대로 실행
2. 이관 뒤 시험원 현황 "기간"에서 같은 ◆ 가 두 번 나오지 않는지 본다 (팝업 구분이 "이관 (예전 로데이터 측정일)")
3. ERP 화면 분기·[시작] 확인은 `DEPLOY-26-8.md` 그대로

## 끄기

시험방법 테이블 측정일을 빼려면 `.env` 에 `LEGACY_METHOD=false` → `docker compose up -d chamber-svc`.
