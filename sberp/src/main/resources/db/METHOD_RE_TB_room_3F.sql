-- RE 시험장소 개편 (3F 반무반사실 추가, 1F 반무반사실 #1 칸 통일)
--
-- 칸 ↔ 시험장소 (규격·대역별)
--   |                       | VLT10M        | VLT3M             | VLT3F10M (신규) | VLT3F3M (신규) | VLT_ETC1           | VLT_ETC2          |
--   | 9832 hz1 (1 GHz 이하) | 1F 10 m       | 1F 3 m            | 3F 10 m         | 3F 3 m         | 직접입력           | X                 |
--   | 9832 hz2 (1 GHz 초과) | 1F 10 m       | 1F 반무반사실 #1  | 3F 10 m         | X              | 직접입력           | X                 |
--   | 9814 hz1 (9k~30M)     | 1F 10 m       | 1F 3 m            | X               | X              | 전자파 차폐실 #1   | 직접입력          |
--   | 9814 hz2 (30M~1G)     | 1F 10 m       | 1F 3 m            | 3F 10 m         | 3F 3 m         | 직접입력           | X                 |
--   | 9814 hz3 (1G~6G)      | 1F 10 m       | 1F 반무반사실 #1  | 3F 10 m         | X              | 직접입력           | X                 |
--   (3124 는 9832 와 같은 구성. 1F 반무반사실 #1 = 9832·3124 hz2 의 HZ2_VLT3M_YN, 9814 hz3 의 HZ3_VLT3M_YN)
--
-- 신규 칸 7개
--   HZ1_VLT3F10M_YN, HZ1_VLT3F3M_YN
--   HZ2_VLT3F10M_YN, HZ2_VLT3F3M_YN
--   HZ3_VLT3M_YN, HZ3_VLT3F10M_YN, HZ3_VLT_ETC1
-- 데이터 이관 1건
--   9814 hz3 : HZ3_VLT_ETC1_YN(지금까지 '반무반사실 #1' 고정 문구) → HZ3_VLT3M_YN, HZ3_VLT_ETC1_YN 은 0
--   (이후 HZ3_VLT_ETC1_YN 은 직접입력 체크로 쓴다)
--
-- 반영 순서: 0 → 1 → 2 → 백엔드 배포 → 3(이관) → 화면·성적서 배포  (3 과 화면은 같은 시점에)


-- =====================================================================
-- 0. 실행 전 확인
-- =====================================================================
-- 0-1. 기존 칸 형. 아래 1번의 형을 여기에 맞춘다 (체크 칸 = HZ1_VLT10M_YN, 글자 칸 = HZ1_VLT_ETC1)
SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
  FROM information_schema.COLUMNS
 WHERE TABLE_SCHEMA = DATABASE()
   AND TABLE_NAME = 'METHOD_RE_TB'
   AND COLUMN_NAME IN ('HZ1_VLT10M_YN', 'HZ1_VLT3M_YN', 'HZ1_VLT_ETC1', 'HZ2_VLT_ETC1',
                       'HZ3_VLT10M_YN', 'HZ3_VLT_ETC1_YN',
                       'HZ1_VLT3F10M_YN', 'HZ1_VLT3F3M_YN', 'HZ2_VLT3F10M_YN', 'HZ2_VLT3F3M_YN',
                       'HZ3_VLT3M_YN', 'HZ3_VLT3F10M_YN', 'HZ3_VLT_ETC1')
 ORDER BY ORDINAL_POSITION;

-- 0-2. 이관 대상 건수 (규격별). 9814(7·686·774·775) 외 규격에 값이 있으면 이관 전에 확인
SELECT ti.TEST_STNDR_SEQ,
       CASE WHEN ti.TEST_STNDR_SEQ IN (7, 686, 774, 775) THEN '9814' ELSE '그 외' END AS STNDR,
       COUNT(*) AS CNT,
       SUM(t.TEST_STATE_CODE = '18') AS DONE_CNT   -- 프로젝트완료(수정 기록 대상) 건수
  FROM METHOD_RE_TB re
  JOIN RAW_TB       r  ON r.RAW_SEQ = re.RAW_SEQ
  JOIN TEST_TB      t  ON t.TEST_SEQ = r.TEST_SEQ
  JOIN TEST_ITEM_TB ti ON ti.TEST_ITEM_SEQ = t.TEST_ITEM_SEQ
 WHERE re.HZ3_VLT_ETC1_YN = 1
 GROUP BY ti.TEST_STNDR_SEQ;


-- =====================================================================
-- 1. 칸 추가 (IF NOT EXISTS — 다시 실행해도 안전)
--    형은 0-1 결과에 맞춘다: 체크 칸 tinyint(1), 글자 칸 varchar(45) (개발 DB 2026-12-07 확인)
--    체크 칸은 기존과 달리 NULL 대신 0 을 기본값으로 둔다
-- =====================================================================
ALTER TABLE METHOD_RE_TB
  ADD COLUMN IF NOT EXISTS HZ1_VLT3F10M_YN TINYINT(1) NOT NULL DEFAULT 0 COMMENT '대역1 시험장소: 3F 10 m 반무반사실'  AFTER HZ1_VLT3M_YN,
  ADD COLUMN IF NOT EXISTS HZ1_VLT3F3M_YN  TINYINT(1) NOT NULL DEFAULT 0 COMMENT '대역1 시험장소: 3F 3 m 반무반사실'   AFTER HZ1_VLT3F10M_YN,
  ADD COLUMN IF NOT EXISTS HZ2_VLT3F10M_YN TINYINT(1) NOT NULL DEFAULT 0 COMMENT '대역2 시험장소: 3F 10 m 반무반사실'  AFTER HZ2_VLT3M_YN,
  ADD COLUMN IF NOT EXISTS HZ2_VLT3F3M_YN  TINYINT(1) NOT NULL DEFAULT 0 COMMENT '대역2 시험장소: 3F 3 m 반무반사실'   AFTER HZ2_VLT3F10M_YN,
  ADD COLUMN IF NOT EXISTS HZ3_VLT3M_YN    TINYINT(1) NOT NULL DEFAULT 0 COMMENT '대역3 시험장소: 1F 반무반사실 #1'    AFTER HZ3_VLT10M_YN,
  ADD COLUMN IF NOT EXISTS HZ3_VLT3F10M_YN TINYINT(1) NOT NULL DEFAULT 0 COMMENT '대역3 시험장소: 3F 10 m 반무반사실'  AFTER HZ3_VLT3M_YN,
  ADD COLUMN IF NOT EXISTS HZ3_VLT_ETC1    VARCHAR(45)         DEFAULT NULL COMMENT '대역3 시험장소: 직접입력'       AFTER HZ3_VLT3F10M_YN;


-- =====================================================================
-- 2. 확인: 신규 7칸, 기존 행은 0 / NULL
-- =====================================================================
SELECT COUNT(*)                AS ROWS_ALL,
       SUM(HZ1_VLT3F10M_YN)    AS HZ1_3F10M,
       SUM(HZ1_VLT3F3M_YN)     AS HZ1_3F3M,
       SUM(HZ2_VLT3F10M_YN)    AS HZ2_3F10M,
       SUM(HZ2_VLT3F3M_YN)     AS HZ2_3F3M,
       SUM(HZ3_VLT3M_YN)       AS HZ3_3M,
       SUM(HZ3_VLT3F10M_YN)    AS HZ3_3F10M,
       COUNT(HZ3_VLT_ETC1)     AS HZ3_ETC1_TEXT
  FROM METHOD_RE_TB;


-- =====================================================================
-- 3. 이관: 9814 hz3 '반무반사실 #1' HZ3_VLT_ETC1_YN → HZ3_VLT3M_YN
--    화면·성적서 배포와 같은 시점에 실행한다.
--    METHOD_RE_DONE_UDT_TG 때문에 프로젝트완료 시험은 RAW_DONE_EDIT_TB 에 'UPDATE' 기록이 남는다
--    (작업자 = 그 행의 마지막 UDT_MEM_ID). 이관은 사용자 수정이 아니므로 3-4 에서 지운다.
-- =====================================================================
-- 3-1. 대상 고정 (3-4 에서 이 목록의 기록만 지운다)
DROP TEMPORARY TABLE IF EXISTS TMP_RE_HZ3_MIG;
CREATE TEMPORARY TABLE TMP_RE_HZ3_MIG (RAW_SEQ INT PRIMARY KEY)
SELECT re.RAW_SEQ
  FROM METHOD_RE_TB re
  JOIN RAW_TB       r  ON r.RAW_SEQ = re.RAW_SEQ
  JOIN TEST_TB      t  ON t.TEST_SEQ = r.TEST_SEQ
  JOIN TEST_ITEM_TB ti ON ti.TEST_ITEM_SEQ = t.TEST_ITEM_SEQ
 WHERE re.HZ3_VLT_ETC1_YN = 1
   AND ti.TEST_STNDR_SEQ IN (7, 686, 774, 775);

SELECT COUNT(*) AS MIG_CNT FROM TMP_RE_HZ3_MIG;   -- 0-2 의 9814 합계와 같아야 한다

SET @mig_start = NOW();

-- 3-2. 옮기기 (UDT_DT·UDT_MEM_ID 는 건드리지 않는다)
UPDATE METHOD_RE_TB re
  JOIN TMP_RE_HZ3_MIG m ON m.RAW_SEQ = re.RAW_SEQ
   SET re.HZ3_VLT3M_YN    = 1,
       re.HZ3_VLT_ETC1_YN = 0;

-- 3-3. 확인: 대상 행은 HZ3_VLT3M_YN = 1, HZ3_VLT_ETC1_YN = 0
SELECT SUM(re.HZ3_VLT3M_YN = 1) AS MOVED, SUM(re.HZ3_VLT_ETC1_YN = 1) AS LEFT_ETC1
  FROM METHOD_RE_TB re
  JOIN TMP_RE_HZ3_MIG m ON m.RAW_SEQ = re.RAW_SEQ;

-- 3-4. 이관 때문에 남은 '프로젝트완료 후 수정' 기록 삭제
DELETE d
  FROM RAW_DONE_EDIT_TB d
  JOIN TMP_RE_HZ3_MIG m ON m.RAW_SEQ = d.RAW_SEQ
 WHERE d.TB = 'METHOD_RE_TB'
   AND d.ACT = 'UPDATE'
   AND d.INS_DT >= @mig_start;

DROP TEMPORARY TABLE IF EXISTS TMP_RE_HZ3_MIG;


-- =====================================================================
-- 되돌리기 (3 실행 직후, 화면 배포 전에만 — 이후 사용자가 직접입력 체크를 쓰면 구분 불가)
-- =====================================================================
-- UPDATE METHOD_RE_TB re
--   JOIN RAW_TB r ON r.RAW_SEQ = re.RAW_SEQ
--   JOIN TEST_TB t ON t.TEST_SEQ = r.TEST_SEQ
--   JOIN TEST_ITEM_TB ti ON ti.TEST_ITEM_SEQ = t.TEST_ITEM_SEQ
--    SET re.HZ3_VLT_ETC1_YN = 1, re.HZ3_VLT3M_YN = 0
--  WHERE re.HZ3_VLT3M_YN = 1 AND ti.TEST_STNDR_SEQ IN (7, 686, 774, 775);
