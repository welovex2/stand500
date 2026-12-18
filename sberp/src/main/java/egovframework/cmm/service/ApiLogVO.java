package egovframework.cmm.service;

import java.sql.Timestamp;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class ApiLogVO {
  private String userId;
  private String requestUri;
  private String method;
  /** 실제 접속 IP (nginx 의 X-Real-IP). ApiLogInterceptor.clientIp 참고 */
  private String remoteIp;
  /** 요청 시작 시각 */
  private Timestamp reqDate;
  /** HTTP 응답 코드. 로그인·권한에서 막힌 요청도 200 이라 secFlag 로 구분한다 */
  private Integer status;
  /** 로그인·권한 판정 결과 (ApiLogInterceptor.SEC_*). 아무 일 없으면 null */
  private String secFlag;
  private Integer elapsedMs;
  /** 쿼리스트링 (비밀번호·토큰류 값은 ***) */
  private String queryStr;
  private String userAgent;
}
