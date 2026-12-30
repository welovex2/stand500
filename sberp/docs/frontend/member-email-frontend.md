# 사용자 관리 이메일 입력 프론트 연동 (#26-8)

지금까지는 아이디를 이메일로 썼다(`아이디@standardbank.co.kr`). 앞으로는 이메일 아이디를 따로 입력받는다.
도메인 `@standardbank.co.kr` 은 고정이다. 서버에는 **@ 앞부분만** 저장한다.

### 화면
1. 사용자 등록·수정 화면에 이메일 입력란 추가: `[ 입력 ] @standardbank.co.kr` (뒤쪽은 글자로만 표시, 입력 불가)
2. 신규 등록 때 기본값은 아이디와 같은 값 (아이디를 입력하면 이메일 칸이 비어 있을 때 따라 채움)
3. 사용할 수 있는 글자: 영문, 숫자, `. _ % + -` (최대 64자)

### 조회
GET /cnf/mem/user/{memberSeq}/detail.do → `data.email`

| 필드 | 설명 |
|---|---|
| email | 이메일 아이디 (@ 앞부분). 예: `hong` |

### 저장
POST /cnf/mem/user/insert.do (multipart, `req` 파트 JSON) → `email` 필드 추가

| 필드 | 설명 |
|---|---|
| email | 이메일 아이디만 보낸다. 예: `hong` |

- 비워서 보내면 서버가 아이디로 채운다
- 실수로 전체 주소(`hong@standardbank.co.kr`)를 보내도 서버가 @ 뒤를 버리고 저장한다
- 허용하지 않는 글자가 있으면 `result: false`, `message: "이메일 아이디는 영문, 숫자, . _ % + - 만 사용할 수 있습니다."`

### 전체 주소가 필요한 곳
아래 API는 서버가 도메인을 붙여서 전체 주소로 내려준다. 프론트에서 따로 붙이지 않는다.

| API | 필드 |
|---|---|
| GET /mem/list.do | email |
| GET /mng/list.do | email |
| 견적 상세 (견적서 담당자 이메일) | email |

이메일 아이디가 비어 있는 사용자는 예전처럼 `아이디@standardbank.co.kr` 로 나간다.
