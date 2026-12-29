-- 시험장소 '3F 전자파 차폐실' 추가 (CE·CK)
--   METHOD_CE_TB, METHOD_CK_TB 에 ROOM4_YN 칸을 하나 더 둔다. (1=체크, 0=미체크)
--   칸 번호 ↔ 시험실 이름은 화면·성적서 양식이 정한다. ROOM4_YN = 3F 전자파 차폐실.
--   기존 행은 기본값 0 으로 채워지므로 데이터 이관은 따로 없다.
--   반영 순서: 이 SQL → 백엔드(VO·매퍼) → 화면 → 성적서 양식

-- 0. 실행 전 확인: ROOM3_YN 형(COLUMN_TYPE·IS_NULLABLE·COLUMN_DEFAULT)을 보고, 아래 ADD 의 형을 같게 맞춘다.
--    ROOM4_YN 행이 이미 있으면 1번은 건너뛴다.
SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME IN ('METHOD_CE_TB', 'METHOD_CK_TB')
   AND COLUMN_NAME IN ('ROOM3_YN', 'ROOM4_YN', 'ROOM_ETC_YN')
 ORDER BY TABLE_NAME, COLUMN_NAME;

-- 1. 칸 추가 (MariaDB 10.0.2+ IF NOT EXISTS — 다시 실행해도 안전)
--    형은 ROOM3_YN(tinyint(1)) 과 같게 둔다. NULL 대신 0 을 기본값으로 둔다.
ALTER TABLE METHOD_CE_TB
  ADD COLUMN IF NOT EXISTS ROOM4_YN TINYINT(1) NOT NULL DEFAULT 0 COMMENT '시험장소4: 3F 전자파 차폐실 (1=체크)' AFTER ROOM3_YN;

ALTER TABLE METHOD_CK_TB
  ADD COLUMN IF NOT EXISTS ROOM4_YN TINYINT(1) NOT NULL DEFAULT 0 COMMENT '시험장소4: 3F 전자파 차폐실 (1=체크)' AFTER ROOM3_YN;

-- 1-1. 이전 판(INT)으로 이미 만든 DB 만: 형을 tinyint(1) 로 맞춘다 (값은 0/1 이라 그대로 유지)
-- ALTER TABLE METHOD_CE_TB MODIFY COLUMN ROOM4_YN TINYINT(1) NOT NULL DEFAULT 0 COMMENT '시험장소4: 3F 전자파 차폐실 (1=체크)';
-- ALTER TABLE METHOD_CK_TB MODIFY COLUMN ROOM4_YN TINYINT(1) NOT NULL DEFAULT 0 COMMENT '시험장소4: 3F 전자파 차폐실 (1=체크)';

-- 2. 확인: 두 테이블 모두 ROOM4_YN 1행씩, 기존 행은 전부 0
SELECT 'METHOD_CE_TB' AS TB, COUNT(*) AS ROWS_ALL, SUM(ROOM4_YN) AS ROOM4_CHECKED FROM METHOD_CE_TB
UNION ALL
SELECT 'METHOD_CK_TB',       COUNT(*),             SUM(ROOM4_YN)                  FROM METHOD_CK_TB;

-- 3. 참고: 지금까지 기타 칸에 차폐실을 직접 적은 행 (옮길지 여부는 기획 결정 후)
SELECT 'CE' AS TB, RAW_SEQ, ROOM_ETC_YN, ROOM_ETC FROM METHOD_CE_TB WHERE ROOM_ETC LIKE '%차폐%'
UNION ALL
SELECT 'CK',       RAW_SEQ, ROOM_ETC_YN, ROOM_ETC FROM METHOD_CK_TB WHERE ROOM_ETC LIKE '%차폐%';
