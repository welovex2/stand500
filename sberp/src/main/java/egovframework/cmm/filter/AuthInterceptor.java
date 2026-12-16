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
                return true;
            } else {
            	log.warn("{} {} - {}", request.getMethod(), request.getRequestURI(),
            			ResponseMessage.NO_LOGIN);
            	response.setContentType("application/json");
            	response.setCharacterEncoding("UTF-8");
            	response.getWriter().write("{\"result\":false,\"data\":null,\"message\":\"".concat(ResponseMessage.NO_LOGIN).concat("\"}"));
            	return false;
            }
        } catch (Exception e) {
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
