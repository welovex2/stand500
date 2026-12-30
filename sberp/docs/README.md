# 문서 목록

| 폴더 | 넣는 것 | 지우는 때 |
|---|---|---|
| `design/` | 지금 동작하는 기능의 설계 | 기능이 없어질 때 |
| `frontend/` | 프론트 담당자에게 넘기는 연동 문서 | 프론트 반영을 확인했을 때 |
| `docker/` | 서버 설정과 운영 절차 | 구성이 바뀔 때 |
| `qa/` | 테스트케이스 (`TC_*.md`) | 기능이 없어질 때 |

- 새로 만들기 전에 같은 주제의 문서를 고친다. 만들거나 지우면 이 목록도 고친다.
- 문서에는 지금 상태만 쓴다. 바뀐 과정은 커밋 메시지에 남긴다. 지운 문서는 git 이력에서 본다.
- 비밀번호·키, 보안점검 결과, 날짜가 붙는 배포 기록은 저장소에 넣지 않는다.

## 설계

| 문서 | 내용 | 상태 |
|---|---|---|
| [chamber-erp](design/chamber-erp.md) | 챔버 테이블 설계 | 테이블만 사용, ERP 연동은 중단 |
| [chamber-svc-rs-exception](design/chamber-svc-rs-exception.md) | 현황판 1인 1시험·RS 동시 진행 규칙 | 사용 중 |
| [raw-env-msrmn-multi](design/raw-env-msrmn-multi.md) | `RAW_ENV_TB` 설계 | 기능 중단, 현황판이 테이블을 읽어 남김 |
| [web-push-notification](design/web-push-notification.md) | 모바일 웹푸시 | 사용 중 |

## 프론트 전달

| 문서 | 내용 | 상태 |
|---|---|---|
| [member-email-frontend](frontend/member-email-frontend.md) | 사용자 이메일 입력 | 프론트 반영 확인 필요 |
| [method-re-room-frontend](frontend/method-re-room-frontend.md) | RE 시험장소 개편 | 9814 REC 화면 수정 대기 |
| [method-room4-frontend](frontend/method-room4-frontend.md) | CE·CK 3F 전자파 차폐실 | 프론트 반영 확인 필요 |
| [report-dt-insert-api](frontend/report-dt-insert-api.md) | 성적서 발급정보 저장 API | 프론트 반영 확인 필요 |
| [sign-request-sample-block](frontend/sign-request-sample-block.md) | 시료 없는 서명요청 차단 | 프론트 반영 확인 필요 |

## 서버

| 문서 | 내용 | 상태 |
|---|---|---|
| [nginx](docker/nginx/README.md) | 개발·운영 nginx 설정 정본 | 사용 중 |
| [SSL-AUTO-RENEW](docker/pro/SSL-AUTO-RENEW.md) | 인증서 자동 갱신 | 사용 중 |
| [SSL-NGINX](docker/pro/SSL-NGINX.md) | 운영 인증서 최초 반영 | 참고 |
| [SSL-NGINX-DEV](docker/dev/SSL-NGINX-DEV.md) | 개발 인증서 수동 발급 | 참고 |
| [RAW-HIS-TRIGGER](docker/pro/RAW-HIS-TRIGGER.md) | 로데이터 변경 이력 트리거 | 사용 중 |
| [NEXTCLOUD-CONFIG-FIX](docker/pro/NEXTCLOUD-CONFIG-FIX.md) | 운영 파일서버 설정·업로드 한도 | 참고 |
| [ONLYOFFICE](docker/dev/ONLYOFFICE.md) | 개발 문서서버 장애 복구 | 참고 |
| [DEPLOY-26-8](docker/pro/DEPLOY-26-8.md) | #26-8 운영 반영 절차 | 반영 끝, 구성 참고용 |

## 서비스 (코드 옆)

- [his-svc](../his-svc/README.md): 로데이터 이력·보안 감시
- [chamber-svc](../chamber-svc/README.md): 챔버 현황판, [선오픈 절차](../chamber-svc/deploy/PRE-OPEN.md)
