-- MEMBER_TB.EMAIL 을 "@ 앞부분(이메일 아이디)" 만 담도록 맞춘다. (#26-8)
-- 도메인 @standardbank.co.kr 은 고정이라 저장하지 않는다. 화면·견적서에서 붙인다.
-- 지금까지는 아이디 = 이메일이었으므로, 비어 있는 EMAIL 은 ID 로 채운다.
-- 여러 번 돌려도 결과가 같다.

-- 1) 반영 전 점검
SELECT COUNT(*)                                  AS total,
       SUM(EMAIL IS NULL OR TRIM(EMAIL) = '')    AS empty_cnt,
       SUM(EMAIL LIKE '%@%')                     AS full_addr_cnt,
       SUM(EMAIL = ID)                           AS same_as_id_cnt,
       SUM(EMAIL IS NOT NULL AND TRIM(EMAIL) <> '' AND EMAIL <> ID AND EMAIL NOT LIKE '%@%') AS other_cnt
FROM MEMBER_TB;

-- other_cnt 가 있으면 내용부터 본다 (아이디와 다른 이메일 아이디가 이미 들어 있는 사람)
SELECT MEMBER_SEQ, ID, MEM_NAME, EMAIL
FROM MEMBER_TB
WHERE EMAIL IS NOT NULL AND TRIM(EMAIL) <> '' AND EMAIL <> ID
ORDER BY MEMBER_SEQ;

-- 2) 반영
-- 전체 주소로 들어간 것은 @ 앞만 남긴다
UPDATE MEMBER_TB
   SET EMAIL = TRIM(SUBSTRING_INDEX(EMAIL, '@', 1))
 WHERE EMAIL LIKE '%@%';

-- 비어 있으면 아이디로 채운다
UPDATE MEMBER_TB
   SET EMAIL = ID
 WHERE EMAIL IS NULL OR TRIM(EMAIL) = '';

-- 3) 반영 후 확인 (full_addr_cnt, empty_cnt 가 0 이어야 한다)
SELECT COUNT(*)                               AS total,
       SUM(EMAIL IS NULL OR TRIM(EMAIL) = '') AS empty_cnt,
       SUM(EMAIL LIKE '%@%')                  AS full_addr_cnt,
       SUM(EMAIL = ID)                        AS same_as_id_cnt
FROM MEMBER_TB;
