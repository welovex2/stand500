package egovframework.cmm.filter;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.ModelAndViewDefiningException;
import org.springframework.web.servlet.handler.HandlerInterceptorAdapter;

import egovframework.cmm.service.LoginVO;
import egovframework.cmm.service.ResponseMessage;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class AuthInterceptor extends HandlerInterceptorAdapter {

    /**
     * 메뉴 권한 판정 모드 환경변수.
     * <ul>
     * <li>비었거나 {@code log}: 막지 않고 "권한 거부(감시)" 로그만 남긴다 (기본값)</li>
     * <li>{@code enforce-write}: 쓰기 거부만 막고, 읽기 거부는 로그만 남긴다. 다른 화면이 불러 쓰는 공통 조회가
     * 막히는 사고를 피하면서 삭제·등록 구멍은 막는다</li>
     * <li>{@code enforce}: 읽기·쓰기 거부 모두 막는다</li>
     * </ul>
     */
    public static final String ENV_AUTHZ_MODE = "GLOBALS_AUTHZ_MODE";

    private static final String MODE = readEnv(ENV_AUTHZ_MODE).toLowerCase();

    private static final boolean ENFORCE_READ = "enforce".equals(MODE);

    private static final boolean ENFORCE_WRITE = ENFORCE_READ || "enforce-write".equals(MODE);

    static {
        log.info("메뉴 권한 판정 모드: {}", ENFORCE_READ ? "enforce (읽기·쓰기 차단)"
                : ENFORCE_WRITE ? "enforce-write (쓰기만 차단, 읽기는 감시)" : "log (감시만)");
    }

    private static String readEnv(String name) {
        String v = System.getenv(name);
        if (v == null || v.trim().isEmpty()) {
            v = System.getProperty(name);
        }
        return v == null ? "" : v.trim();
    }

    /**
     * 모든 요청의 메뉴 권한을 여기서 본다 ({@link MenuPermission}). 컨트롤러가 isAuthenticated() 를 부르지 않아도 적용된다.
     */
    private boolean checkMenuPermission(HttpServletRequest request, HttpServletResponse response,
            LoginVO loginVO) throws java.io.IOException {
        // getRequestURI() 는 디코딩 전 원문이라 %73bk(=sbk)·;x 같은 표기로 메뉴 코드 대조를 피할 수 있다.
        // 컨트롤러 매핑과 같은 기준인 servletPath(디코딩·정규화, ;파라미터 제거)로 판정한다.
        String path = lookupPath(request);
        MenuPermission.Decision d = MenuPermission.check(loginVO.getPower(), path, request.getMethod());
        if (d == MenuPermission.Decision.UNMAPPED && MenuPermission.isWrite(path, request.getMethod())) {
            // 권한 표에 연결된 메뉴가 없는 쓰기 API (차단 대상이 아니라 별칭 추가 검토용)
            log.info("권한 미연결 쓰기 {} {} - user={}, auth={}", request.getMethod(), path, loginVO.getId(),
                    loginVO.getAuthCode());
        }
        if (d != MenuPermission.Decision.DENY_READ && d != MenuPermission.Decision.DENY_WRITE) {
            return true;
        }
        boolean block = d == MenuPermission.Decision.DENY_WRITE ? ENFORCE_WRITE : ENFORCE_READ;
        log.warn("권한 거부({}) {} {} {} - user={}, auth={}", block ? "차단" : "감시", d, request.getMethod(),
                path, loginVO.getId(), loginVO.getAuthCode());
        boolean write = d == MenuPermission.Decision.DENY_WRITE;
        request.setAttribute(ApiLogInterceptor.ATTR_SEC_FLAG, block
                ? (write ? ApiLogInterceptor.SEC_BLOCK_WRITE : ApiLogInterceptor.SEC_BLOCK_READ)
                : (write ? ApiLogInterceptor.SEC_WARN_WRITE : ApiLogInterceptor.SEC_WARN_READ));
        if (!block) {
            return true;
        }
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"result\":false,\"data\":null,\"message\":\""
                .concat(ResponseMessage.UNAUTHORIZED).concat("\"}"));
        return false;
    }

    /**
     * 성적서·첨부 이미지 — pdf-svc·{@code <img>} 가 세션 쿠키 없이 요청한다.
     */
    public static boolean isPublicImageRequest(HttpServletRequest request) {
        if (Boolean.TRUE.equals(request.getAttribute(PublicImageAccessFilter.ATTR_PUBLIC_IMAGE))) {
            return true;
        }
        return isPublicImagePath(lookupPath(request));
    }

    /**
     * 공개 이미지 경로인지. dispatcher-servlet.xml 의 exclude-mapping 과 같은 범위만 허용한다.
     * <p>
     * 반드시 servletPath(;파라미터가 제거된 경로)를 넘겨야 한다. 예전에는 원문 URI 도 보고 endsWith("getImage.do") 로
     * 판정해서 {@code /sys/stb/list.do;getImage.do} 처럼 끝에 붙이면 로그인 없이 아무 API 나 호출할 수 있었다.
     */
    public static boolean isPublicImagePath(String path) {
        if (path == null || path.isEmpty()) {
            return false;
        }
        return path.endsWith("/file/getImage.do") || path.endsWith("/file/reportImage.do")
            || path.contains("/report/common/");
    }

    /** 컨텍스트 경로를 뺀, 컨트롤러 매핑 기준 경로 (예: /sbk/list.do) */
    static String lookupPath(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        String pathInfo = request.getPathInfo();
        String path = (servletPath == null ? "" : servletPath) + (pathInfo == null ? "" : pathInfo);
        return path;
    }

    /**
     * 세션에 계정정보(LoginVO)가 있는지 여부로 인증 여부를 체크한다. 계정정보(LoginVO)가 없다면, 로그인 페이지로 이동한다.
     */
    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (isPublicImageRequest(request)) {
            return true;
        }

        LoginVO loginVO = null;
       
        try {
            // getSession(false) : 로그인 안 된 요청이 빈 세션을 만들지 않게 한다.
            // 인자 없이 호출하면 세션이 새로 생기면서 Set-Cookie 가 나가고,
            // 이름과 경로가 같아 브라우저의 로그인 쿠키를 덮어쓴다.
            HttpSession session = request.getSession(false);
            loginVO = (session == null) ? null : (LoginVO) session.getAttribute("LoginVO");

//            ServletInputStream inputStream = request.getInputStream();
//            String messageBody = StreamUtils.copyToString(inputStream, StandardCharsets.UTF_8);
//            System.out.println(messageBody);
//            UserData data = objectMapper.readValue(messageBody, UserData.class);
//            log.info("username={}, age={}", data.getUsername(), data.getAge());
//            return true;
            if (loginVO != null && loginVO.getId() != null) {
                // 대량·고빈도 조회 경고 로그 (차단 안 함). POST 본문을 먼저 읽지 않도록 GET 의 pageUnit 만 본다
                BulkReadMonitor.record(loginVO.getId(), request.getMethod(), lookupPath(request),
                        "GET".equals(request.getMethod()) ? request.getParameter("pageUnit") : null);
                return checkMenuPermission(request, response, loginVO);
            } else {
            	log.warn("{} {} - {}", request.getMethod(), request.getRequestURI(),
            			ResponseMessage.NO_LOGIN);
            	request.setAttribute(ApiLogInterceptor.ATTR_SEC_FLAG, ApiLogInterceptor.SEC_NO_LOGIN);
            	response.setContentType("application/json");
            	response.setCharacterEncoding("UTF-8");
            	response.getWriter().write("{\"result\":false,\"data\":null,\"message\":\"".concat(ResponseMessage.NO_LOGIN).concat("\"}"));
            	return false;
            }
        } catch (Exception e) {
            request.setAttribute(ApiLogInterceptor.ATTR_SEC_FLAG, ApiLogInterceptor.SEC_SESSION_ERROR);
            ModelAndView modelAndView = new ModelAndView("forward:/loginView.do");
            modelAndView.addObject("message", "세션이 만료되어 로그아웃 되었습니다. 다시 로그인 해주세요.");
            throw new ModelAndViewDefiningException(modelAndView);
        }
    }

    /**
     * 세션에 메뉴권한(LoginVO.userGubun)을 가지고 메뉴를 조회하여 권한 여부를 체크한다.
     */
    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler, ModelAndView modelAndView) throws Exception {
        LoginVO loginVO = null;
        String requestURI = request.getRequestURI();
       
        try {
         if(!"/loginView.do".equals(requestURI)) {
	          HttpSession session = request.getSession(false);
	          loginVO = (session == null) ? null : (LoginVO) session.getAttribute("loginVO");
	          
//	          if (loginVO != null && loginVO.getUserId() != null) {
//	           SearchVO searchVO = new SearchVO();
//	           searchVO.setSchMenuUrl(requestURI);
//	           searchVO.setSchUserGubun(loginVO.getUserGubun());
//	           List<?> resultList = sysadmService.getSelectRollMenuCheckList(searchVO);
	           
//	           if(resultList == null || resultList.size() == 0) {
//	                     ModelAndView mav = new ModelAndView("forward:/monitorView.do"); 
//	                     mav.addObject("message", "권한이 없습니다.");
//	                     throw new ModelAndViewDefiningException(mav);
//	           }
	           
//	          } else {
//	           ModelAndView mav = new ModelAndView("forward:/loginView.do");
//	           mav.addObject("message", "세션이 만료되어 로그아웃 되었습니다. 다시 로그인 해주세요.");
//	           throw new ModelAndViewDefiningException(mav);
//	          }
         }
        } catch (Exception e) {
            ModelAndView mav = new ModelAndView("forward:/monitorView.do"); 
            mav.addObject("message", "권한이 없습니다.");
            throw new ModelAndViewDefiningException(mav);
        }    }
}
