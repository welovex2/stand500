-- =====================================================================
-- TB_API_LOG 열 추가 (2026-12-18, MariaDB 10.1, schema erp)
-- ERP ApiLogInterceptor 가 요청이 끝난 뒤 응답 코드·차단 이유·처리 시간·쿼리스트링·User-Agent 를 함께 남긴다.
-- 보안 감시 화면(his-svc /his/sec/)이 이 열을 읽는다.
--
-- 순서: 이 DDL → ERP war 배포. (새 war 의 INSERT 가 이 열을 쓰므로 먼저 반영. 옛 war 는 새 열을 안 써서 그대로 동작)
-- 10.1 은 열 즉시 추가(INSTANT)가 없어 테이블을 다시 만든다. LOCK=NONE 이라 그동안 기록(INSERT)은 계속 된다.
-- 실행 전 시간·공간 확인: 테이블 크기만큼 임시 공간이 더 필요하다 (아래 0번).
-- =====================================================================

-- 0. 크기 확인 (data_mb 만큼 디스크 여유가 있어야 한다)
SELECT table_rows, ROUND(data_length / 1048576) AS data_mb
  FROM information_schema.tables
 WHERE table_schema = 'erp' AND table_name = 'TB_API_LOG';

-- 1. 열 추가
ALTER TABLE erp.TB_API_LOG
  ADD COLUMN STATUS     SMALLINT     NULL COMMENT 'HTTP 응답 코드 (로그인·권한 차단도 200, SEC_FLAG 로 구분)',
  ADD COLUMN SEC_FLAG   VARCHAR(20)  NULL COMMENT 'NO_LOGIN·BLOCK_READ·BLOCK_WRITE·WARN_READ·WARN_WRITE·SESSION_ERROR',
  ADD COLUMN ELAPSED_MS INT          NULL COMMENT '처리 시간(ms)',
  ADD COLUMN QUERY_STR  VARCHAR(500) NULL COMMENT '쿼리스트링 (비밀번호·토큰류 값은 ***)',
  ADD COLUMN USER_AGENT VARCHAR(255) NULL COMMENT '브라우저·도구 식별 문자열',
  ALGORITHM = INPLACE, LOCK = NONE;

-- 2. 확인
SHOW COLUMNS FROM erp.TB_API_LOG;

-- 되돌리기 (ERP 를 옛 war 로 되돌린 뒤에만)
-- ALTER TABLE erp.TB_API_LOG DROP COLUMN STATUS, DROP COLUMN SEC_FLAG, DROP COLUMN ELAPSED_MS,
--   DROP COLUMN QUERY_STR, DROP COLUMN USER_AGENT, ALGORITHM = INPLACE, LOCK = NONE;
