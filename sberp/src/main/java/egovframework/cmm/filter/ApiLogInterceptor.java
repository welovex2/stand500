package egovframework.cmm.filter;

import java.sql.Timestamp;
import java.util.regex.Pattern;
import javax.servlet.DispatcherType;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.servlet.handler.HandlerInterceptorAdapter;
import egovframework.cmm.service.ApiLogMapper;
import egovframework.cmm.service.ApiLogVO;
import egovframework.cmm.util.EgovUserDetailsHelper;
import lombok.extern.slf4j.Slf4j;

/**
 * 모든 .do 요청을 TB_API_LOG 에 남긴다 (보안 감시 화면 his-svc /his/sec/ 가 읽는다).
 * <p>
 * 2026-12-18: dispatcher-servlet.xml 에서 AuthInterceptor 보다 <b>앞에</b> 등록하고, 요청이 끝난 뒤
 * (afterCompletion) 기록한다. 그래야 로그인·권한 검사에서 막힌 요청도 남는다 — Spring 은 앞선 인터셉터의
 * preHandle 이 true 였으면 뒤에서 막혀도 afterCompletion 을 부른다.
 * 막힌 요청은 HTTP 200 에 본문 result:false 로 나가므로, AuthInterceptor 가 {@link #ATTR_SEC_FLAG} 로 이유를 표시한다.
 */
@Slf4j
public class ApiLogInterceptor extends HandlerInterceptorAdapter {

  /** AuthInterceptor 가 막거나(감시 모드에서) 걸렀을 때 이유를 적는 요청 속성. 값은 SEC_* 상수 */
  public static final String ATTR_SEC_FLAG = ApiLogInterceptor.class.getName() + ".secFlag";
  public static final String SEC_NO_LOGIN = "NO_LOGIN";
  public static final String SEC_BLOCK_READ = "BLOCK_READ";
  public static final String SEC_BLOCK_WRITE = "BLOCK_WRITE";
  public static final String SEC_WARN_READ = "WARN_READ";
  public static final String SEC_WARN_WRITE = "WARN_WRITE";
  public static final String SEC_SESSION_ERROR = "SESSION_ERROR";
  /** 로그인 실패 — 비밀번호 틀림 / 잠긴 계정 / 없는 아이디. 이때 USER_ID 에는 시도한 아이디를 남긴다 */
  public static final String SEC_LOGIN_FAIL = "LOGIN_FAIL";
  public static final String SEC_LOGIN_LOCKED = "LOGIN_LOCKED";
  public static final String SEC_LOGIN_NO_USER = "LOGIN_NO_USER";

  /** 로그인 실패 때 시도한 아이디 (LoginController 가 넣는다) */
  public static final String ATTR_LOGIN_ID = ApiLogInterceptor.class.getName() + ".loginId";

  private static final String ATTR_START = ApiLogInterceptor.class.getName() + ".start";
  private static final String ATTR_USER = ApiLogInterceptor.class.getName() + ".user";

  static final String GUEST = "GUEST";
  static final int MAX_USER = 50;
  static final int MAX_URI = 255;
  static final int MAX_QUERY = 500;
  static final int MAX_AGENT = 255;

  /** 쿼리스트링에서 값을 가릴 파라미터 이름 (비밀번호·토큰류) */
  private static final Pattern SECRET_NAME = Pattern.compile("(?i).*(pass|pw|token|secret|api_?key).*");
  /** IP 로 받아들일 문자 (IPv4·IPv6) */
  private static final Pattern IP_TEXT = Pattern.compile("[0-9A-Fa-f:.]{2,45}");

  @Autowired
  private ApiLogMapper apiLogMapper;

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
    if (isErrorDispatch(request)) {
      return true;
    }
    request.setAttribute(ATTR_START, System.currentTimeMillis());
    // 로그아웃처럼 요청 중에 세션이 사라지는 경우를 위해 요청 전 사용자도 잡아 둔다
    request.setAttribute(ATTR_USER, currentUserId());
    return true;
  }

  @Override
  public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
    // 오류 화면(/err/error.do)으로 넘어간 요청은 원래 요청 행에 응답 코드가 이미 남는다 — 두 번 세지 않는다
    if (isErrorDispatch(request)) {
      return;
    }
    try {
      long now = System.currentTimeMillis();
      Object startAttr = request.getAttribute(ATTR_START);
      long start = startAttr instanceof Long ? (Long) startAttr : now;

      // 로그인 요청은 끝난 뒤에야 사용자가 생기고, 로그아웃은 시작 때만 있다
      String userId = currentUserId();
      if (GUEST.equals(userId)) {
        Object before = request.getAttribute(ATTR_USER);
        if (before instanceof String) {
          userId = (String) before;
        }
      }
      Object tried = request.getAttribute(ATTR_LOGIN_ID);
      if (GUEST.equals(userId) && tried instanceof String && !((String) tried).trim().isEmpty()) {
        userId = cut(((String) tried).trim(), MAX_USER);
      }

      int status = response.getStatus();
      if (ex != null && status < 400) {
        status = 500;
      }

      String secFlag = (String) request.getAttribute(ATTR_SEC_FLAG);
      if (skipCommon(appPath(request), secFlag, status)) {
        return;
      }

      ApiLogVO logVO = new ApiLogVO();
      logVO.setUserId(userId);
      logVO.setRequestUri(cut(request.getRequestURI(), MAX_URI));
      logVO.setMethod(request.getMethod());
      logVO.setRemoteIp(clientIp(request.getRemoteAddr(), request.getHeader("X-Real-IP"),
          request.getHeader("X-Forwarded-For")));
      logVO.setReqDate(new Timestamp(start));
      logVO.setStatus(status);
      logVO.setSecFlag(secFlag);
      logVO.setElapsedMs((int) Math.min(Integer.MAX_VALUE, Math.max(0, now - start)));
      logVO.setQueryStr(cut(maskQuery(request.getQueryString()), MAX_QUERY));
      logVO.setUserAgent(cut(request.getHeader("User-Agent"), MAX_AGENT));
      insert(logVO);
    } catch (Exception e) {
      // 기록 실패가 실제 서비스에 영향을 주지 않게 한다
      log.warn("API 요청 기록 저장 실패: {}", e.getMessage());
    }
  }

  /**
   * 공통 조회(공통 코드·로그인 정보·부서 목록 등 {@link BulkReadMonitor#COMMON_PATHS})는 기록하지 않는다 (2026-12-18).
   * 화면이 열릴 때마다 불려 기록의 약 3/4 을 차지했고(7월 운영 100만 건 중 74만 건), 보안 감시에서도 빼고 센다.
   * 단 로그인·권한 검사에 걸렸거나(secFlag) 오류로 끝난 요청은 남긴다 — 감시에 빈틈을 만들지 않으려고.
   */
  static boolean skipCommon(String path, String secFlag, int status) {
    return path != null && BulkReadMonitor.COMMON_PATHS.contains(path) && secFlag == null && status < 400;
  }

  /** 컨텍스트 경로(/api)를 뺀 요청 경로. BulkReadMonitor.COMMON_PATHS 와 같은 형태 */
  static String appPath(HttpServletRequest request) {
    String uri = request.getRequestURI();
    String ctx = request.getContextPath();
    if (uri == null) {
      return null;
    }
    return ctx != null && !ctx.isEmpty() && uri.startsWith(ctx) ? uri.substring(ctx.length()) : uri;
  }

  /**
   * 새 열(STATUS 등)로 저장하고, DDL(his-svc/sql/tb_api_log_columns.sql)이 아직 없으면 예전 열만으로 저장한다.
   * 배포 순서가 어긋나도 기록이 끊기지 않게 하려는 것. 한 번 실패하면 서버를 다시 띄울 때까지 예전 방식으로 저장한다.
   */
  private void insert(ApiLogVO logVO) {
    if (extendedColumns) {
      try {
        apiLogMapper.insertApiLog(logVO);
        return;
      } catch (RuntimeException e) {
        if (!isUnknownColumn(e)) {
          throw e;
        }
        extendedColumns = false;
        log.warn("TB_API_LOG 에 새 열이 없어 예전 열만 기록합니다. his-svc/sql/tb_api_log_columns.sql 반영 후 서버를 다시 시작하세요: {}",
            e.getMessage());
      }
    }
    apiLogMapper.insertApiLogLegacy(logVO);
  }

  private static volatile boolean extendedColumns = true;

  static boolean isUnknownColumn(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      String m = t.getMessage();
      if (m != null && m.contains("Unknown column")) {
        return true;
      }
    }
    return false;
  }

  private static boolean isErrorDispatch(HttpServletRequest request) {
    return request.getDispatcherType() == DispatcherType.ERROR;
  }

  /**
   * 세션의 로그인 아이디. EgovUserDetailsHelper.isAuthenticated() 는 이름과 달리 URL 별 메뉴 권한까지 보고
   * 권한 없는 메뉴면 false 를 돌려줘서(로그인했어도 GUEST 로 찍힘) 쓰지 않는다.
   */
  private static String currentUserId() {
    try {
      String id = EgovUserDetailsHelper.getLoginId();
      if (id != null && !id.isEmpty()) {
        return id;
      }
    } catch (Exception ignore) {
      // 세션이 깨진 요청 — 손님으로 기록
    }
    return GUEST;
  }

  /**
   * 실제 접속 IP. ERP 는 nginx 컨테이너 뒤에 있어서 getRemoteAddr() 는 항상 nginx 주소(172.19.0.x)다.
   * 직접 연결한 상대가 내부 주소(nginx 등)일 때만 프록시 헤더를 믿는다 — 외부에서 바로 붙은 요청이 헤더를 꾸며도 무시한다.
   * X-Real-IP 를 먼저 보고, 없으면 X-Forwarded-For 의 마지막 값(nginx 가 붙인 값. 앞쪽은 브라우저가 꾸밀 수 있다)을 쓴다.
   */
  static String clientIp(String remoteAddr, String xRealIp, String xForwardedFor) {
    if (!isInternal(remoteAddr)) {
      return remoteAddr;
    }
    String real = xRealIp == null ? null : xRealIp.trim();
    if (real != null && IP_TEXT.matcher(real).matches()) {
      return real;
    }
    if (xForwardedFor != null) {
      String[] parts = xForwardedFor.split(",");
      String last = parts[parts.length - 1].trim();
      if (IP_TEXT.matcher(last).matches()) {
        return last;
      }
    }
    return remoteAddr;
  }

  /** 루프백·사설 대역(10/8, 172.16/12, 192.168/16) 및 IPv6 루프백·사설(fc00::/7) */
  static boolean isInternal(String ip) {
    if (ip == null) {
      return false;
    }
    if (ip.startsWith("127.") || ip.startsWith("10.") || ip.startsWith("192.168.") || "::1".equals(ip)
        || "0:0:0:0:0:0:0:1".equals(ip)) {
      return true;
    }
    if (ip.startsWith("172.")) {
      String[] p = ip.split("\\.");
      try {
        int second = Integer.parseInt(p[1]);
        return p.length == 4 && second >= 16 && second <= 31;
      } catch (RuntimeException e) {
        return false;
      }
    }
    String lower = ip.toLowerCase();
    return lower.startsWith("fc") || lower.startsWith("fd");
  }

  /** 비밀번호·토큰류 파라미터 값을 *** 로 바꾼다. 이름은 남겨 둔다 (무엇을 보냈는지는 감시에 필요) */
  static String maskQuery(String query) {
    if (query == null || query.isEmpty()) {
      return null;
    }
    StringBuilder out = new StringBuilder(query.length());
    for (String pair : query.split("&", -1)) {
      if (out.length() > 0) {
        out.append('&');
      }
      int eq = pair.indexOf('=');
      String name = eq < 0 ? pair : pair.substring(0, eq);
      if (eq >= 0 && SECRET_NAME.matcher(decodeName(name)).matches()) {
        out.append(name).append("=***");
      } else {
        out.append(pair);
      }
    }
    return out.toString();
  }

  private static String decodeName(String name) {
    try {
      return java.net.URLDecoder.decode(name, "UTF-8");
    } catch (Exception e) {
      return name;
    }
  }

  static String cut(String s, int max) {
    if (s == null) {
      return null;
    }
    return s.length() <= max ? s : s.substring(0, max);
  }
}
