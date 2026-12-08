-- =====================================================================
-- chamber-svc 전용 계정 (MariaDB 10.1, schema erp)
-- 쓰는 곳: 현황판 사용(CHAMBER_ETC_USE_TB), 챔버 관리 테이블 3개, MEMBER_TB 의 로그인 실패 컬럼 2개. 나머지는 읽기만.
-- 다시 실행해도 된다 (권한 추가만 할 때도 이 파일 전체를 실행)
-- 먼저 있어야 하는 테이블 (ERP 의 CHAMBER_TB.sql. 개발 DB 는 dev_seed.sql 이 임시로 만든다):
--   CHAMBER_TB, CHAMBER_ZONE_TB, CHAMBER_ZONE_MET_TB, CHAMBER_ETC_USE_TB, RAW_ENV_TB.ZONE_SEQ
-- '<비밀번호>' 를 바꿔서 실행하고, 같은 값을 compose .env 의 CHAMBER_DB_PASSWORD 에 넣는다.
-- 계정이 이미 있으면 CREATE USER 는 건너뛰고(비밀번호 그대로) GRANT 만 다시 적용된다.
-- =====================================================================

-- 동시 접속 5개로 제한 — ERP 가 쓸 DB 접속을 차지하지 않게 한다
CREATE USER IF NOT EXISTS 'chamber_svc'@'%' IDENTIFIED BY '<비밀번호>';
GRANT USAGE ON *.* TO 'chamber_svc'@'%' WITH MAX_USER_CONNECTIONS 5;

-- 읽기 (현황·이력)
GRANT SELECT ON erp.RAW_ENV_TB   TO 'chamber_svc'@'%';
GRANT SELECT ON erp.RAW_TB       TO 'chamber_svc'@'%';
GRANT SELECT ON erp.TEST_TB      TO 'chamber_svc'@'%';
GRANT SELECT ON erp.TEST_ITEM_TB TO 'chamber_svc'@'%';
GRANT SELECT ON erp.JOB_TB       TO 'chamber_svc'@'%';
GRANT SELECT ON erp.TEST_MNGR_TB TO 'chamber_svc'@'%';   -- 시험 담당자 (사용 시작 때 시험번호 목록·시험원 선택)
-- 신청서 등록일 (사용 이력 → ERP 로데이터 링크의 sbkInsDt, 2026-11-24). 연결 키와 등록일 컬럼만
GRANT SELECT (SBK_YM, TYPE, SBK_SEQ, REVISION, INS_DT) ON erp.SBK_TB TO 'chamber_svc'@'%';

-- 로데이터 외 사용 (DELETE 없음 — 삭제는 DEL_YN)
GRANT SELECT, INSERT, UPDATE ON erp.CHAMBER_ETC_USE_TB TO 'chamber_svc'@'%';
GRANT SELECT, INSERT ON erp.CHAMBER_ETC_USE_HIS_TB TO 'chamber_svc'@'%';   -- 기록 수정 이력 (2026-11-20)

-- 챔버 관리 화면. 챔버·구역은 지우지 않고 USE_YN 으로 숨긴다. 매핑만 행을 넣고 지운다.
-- CHAMBER_ZONE_TB 의 UPDATE 권한으로 구역 행 잠금(SELECT ... FOR UPDATE)도 된다.
GRANT SELECT, INSERT, UPDATE ON erp.CHAMBER_TB          TO 'chamber_svc'@'%';
GRANT SELECT, INSERT, UPDATE ON erp.CHAMBER_ZONE_TB     TO 'chamber_svc'@'%';
GRANT SELECT, INSERT, DELETE ON erp.CHAMBER_ZONE_MET_TB TO 'chamber_svc'@'%';

-- 로그인: 확인에 쓰는 컬럼만 읽고, 실패 횟수·잠금 컬럼만 고친다 (ERP 와 같은 컬럼을 함께 쓴다)
-- WORK_STATE: 재직상태 (1 재직만 시험원 목록, 3 퇴사는 로그인 불가). 2026-12-04 추가
-- DEPT_SEQ·AUTH_CODE: 권한 판단 (EMC 부서 = 일반 사용자, + P04 = 기술책임자, P01 = 관리자, P02 = 조회 전용)
GRANT SELECT (ID, PASSWORD, MEM_NAME, LOCK_YN, REV_YN, QUIT_DT, WORK_STATE, FAIL_PASS_CNT, DEPT_SEQ, AUTH_CODE) ON erp.MEMBER_TB TO 'chamber_svc'@'%';
GRANT UPDATE (FAIL_PASS_CNT, LOCK_YN) ON erp.MEMBER_TB TO 'chamber_svc'@'%';

-- 예전 측정일 (시험원 현황의 ◆, 2026-12-02). ERP 배포 전 기존 화면에서 입력한 측정일을 시험방법 테이블에서 읽는다.
-- 측정일 · 서명 · 저장한 사람 컬럼만. ERP 이관(RAW_ENV_TB_migration.sql) 뒤에는 RAW_ENV_TB 에 없는 건만 읽으므로 그대로 두어도 된다
GRANT SELECT (RAW_SEQ, MSRMN_YEAR, MSRMN_MON, MSRMN_DAY, MSRMN_HOUR, MSRMN_MIN, SIGN, INS_MEM_ID) ON erp.METHOD_CE_TB TO 'chamber_svc'@'%';
GRANT SELECT (RAW_SEQ, MSRMN_YEAR, MSRMN_MON, MSRMN_DAY, MSRMN_HOUR, MSRMN_MIN, SIGN, INS_MEM_ID) ON erp.METHOD_ESD_TB TO 'chamber_svc'@'%';
GRANT SELECT (RAW_SEQ, MSRMN_YEAR, MSRMN_MON, MSRMN_DAY, MSRMN_HOUR, MSRMN_MIN, SIGN, INS_MEM_ID) ON erp.METHOD_RS_TB TO 'chamber_svc'@'%';
GRANT SELECT (RAW_SEQ, MSRMN_YEAR, MSRMN_MON, MSRMN_DAY, MSRMN_HOUR, MSRMN_MIN, SIGN, INS_MEM_ID) ON erp.METHOD_EFT_TB TO 'chamber_svc'@'%';
GRANT SELECT (RAW_SEQ, MSRMN_YEAR, MSRMN_MON, MSRMN_DAY, MSRMN_HOUR, MSRMN_MIN, SIGN, INS_MEM_ID) ON erp.METHOD_SURGE_TB TO 'chamber_svc'@'%';
GRANT SELECT (RAW_SEQ, MSRMN_YEAR, MSRMN_MON, MSRMN_DAY, MSRMN_HOUR, MSRMN_MIN, SIGN, INS_MEM_ID) ON erp.METHOD_CS_TB TO 'chamber_svc'@'%';
GRANT SELECT (RAW_SEQ, MSRMN_YEAR, MSRMN_MON, MSRMN_DAY, MSRMN_HOUR, MSRMN_MIN, SIGN, INS_MEM_ID) ON erp.METHOD_MF_TB TO 'chamber_svc'@'%';
GRANT SELECT (RAW_SEQ, MSRMN_YEAR, MSRMN_MON, MSRMN_DAY, MSRMN_HOUR, MSRMN_MIN, SIGN, INS_MEM_ID) ON erp.METHOD_VDIP_TB TO 'chamber_svc'@'%';
GRANT SELECT (RAW_SEQ, MSRMN_YEAR, MSRMN_MON, MSRMN_DAY, MSRMN_HOUR, MSRMN_MIN, SIGN, INS_MEM_ID) ON erp.METHOD_CK_TB TO 'chamber_svc'@'%';
GRANT SELECT (RAW_SEQ, MSRMN_YEAR, MSRMN_MON, MSRMN_DAY, MSRMN_HOUR, MSRMN_MIN, SIGN, INS_MEM_ID) ON erp.METHOD_DP_TB TO 'chamber_svc'@'%';
GRANT SELECT (RAW_SEQ, MSRMN_YEAR, MSRMN_MON, MSRMN_DAY, MSRMN_HOUR, MSRMN_MIN, SIGN, INS_MEM_ID) ON erp.METHOD_TEL_TB TO 'chamber_svc'@'%';
GRANT SELECT (RAW_SEQ, HZ1_MSRMN_YEAR, HZ1_MSRMN_MON, HZ1_MSRMN_DAY, HZ1_MSRMN_HOUR, HZ1_MSRMN_MIN, HZ1_SIGN, HZ2_MSRMN_YEAR, HZ2_MSRMN_MON, HZ2_MSRMN_DAY, HZ2_MSRMN_HOUR, HZ2_MSRMN_MIN, HZ2_SIGN, HZ3_MSRMN_YEAR, HZ3_MSRMN_MON, HZ3_MSRMN_DAY, HZ3_MSRMN_HOUR, HZ3_MSRMN_MIN, HZ3_SIGN, INS_MEM_ID) ON erp.METHOD_RE_TB TO 'chamber_svc'@'%';

FLUSH PRIVILEGES;

-- 확인
SHOW GRANTS FOR 'chamber_svc'@'%';

-- 회수가 필요할 때
-- DROP USER 'chamber_svc'@'%';
