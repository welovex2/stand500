package egovframework.cmm.util;

import java.util.ArrayList;
import java.util.List;
import javax.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import egovframework.cmm.service.LoginVO;
import egovframework.rte.fdl.string.EgovObjectUtil;
import egovframework.sys.dto.PowerDTO;
import lombok.extern.slf4j.Slf4j;

/**
 * EgovUserDetails Helper 클래스
 * 
 * @author sjyoon
 * @since 2009.06.01
 * @version 1.0
 * @see
 *
 *      <pre>
 * << 개정이력(Modification Information) >>
 *   
 *   수정일      수정자           수정내용
 *  -------    -------------    ----------------------
 *   2009.03.10  sjyoon    최초 생성
 *   2011.08.31  JJY            경량환경 템플릿 커스터마이징버전 생성
 *
 *      </pre>
 */
@Slf4j
public class EgovUserDetailsHelper {

  /**
   * 초기 비밀번호로 로그인한 계정의 아이디. 로그인은 막고(CHANGEPW) 비밀번호 변경만 허용할 때 쓴다.
   * 비밀번호 변경 API 는 로그인 없이 열려 있으므로, 변경 대상 아이디를 요청값이 아니라 이 세션값으로 정한다.
   */
  public static final String SESSION_PW_CHANGE_ID = "PW_CHANGE_ID";

  /** {@link #SESSION_PW_CHANGE_ID} 를 저장한 시각(ms). */
  public static final String SESSION_PW_CHANGE_AT = "PW_CHANGE_AT";

  /** 초기 비밀번호 확인 후 변경까지 허용하는 시간 (10분). */
  public static final long PW_CHANGE_TTL_MS = 10L * 60 * 1000;

  /**
   * 인증된 사용자객체를 VO형식으로 가져온다.
   * 
   * @return Object - 사용자 ValueObject
   */
  public static Object getAuthenticatedUser() {
    return (LoginVO) RequestContextHolder.getRequestAttributes().getAttribute("LoginVO",
        RequestAttributes.SCOPE_SESSION);

  }

  /**
   * 로그인 아이디. 요청 밖(스케줄러·배치·비동기)이거나 비로그인이면 null.
   * getAuthenticatedUser() 는 요청 밖에서 NPE 가 나므로 매퍼 bind 등에서는 이것을 쓴다.
   */
  public static String getLoginId() {
    RequestAttributes ra = RequestContextHolder.getRequestAttributes();
    if (ra == null) {
      return null;
    }
    LoginVO user = (LoginVO) ra.getAttribute("LoginVO", RequestAttributes.SCOPE_SESSION);
    return user == null ? null : user.getId();
  }

  /**
   * 인증된 사용자의 권한 정보를 가져온다. 예) [ROLE_ADMIN, ROLE_USER, ROLE_A, ROLE_B, ROLE_RESTRICTED,
   * IS_AUTHENTICATED_FULLY, IS_AUTHENTICATED_REMEMBERED, IS_AUTHENTICATED_ANONYMOUSLY]
   * 
   * @return List - 사용자 권한정보 목록
   */
  public static List<String> getAuthorities() {
    List<String> listAuth = new ArrayList<String>();

    if (EgovObjectUtil.isNull((LoginVO) RequestContextHolder.getRequestAttributes()
        .getAttribute("LoginVO", RequestAttributes.SCOPE_SESSION))) {
      // log.debug("## authentication object is null!!");
      return null;
    }

    return listAuth;
  }

  /**
   * 인증된 사용자 여부를 체크한다.
   * 
   * @return Boolean - 인증된 사용자 여부(TRUE / FALSE)
   */
  public static Boolean isAuthenticated() {
    
    LoginVO loginVO = (LoginVO) RequestContextHolder.getRequestAttributes().getAttribute("LoginVO", RequestAttributes.SCOPE_SESSION);
    
    HttpServletRequest req = ((ServletRequestAttributes) RequestContextHolder.getRequestAttributes()).getRequest();
    String thisUrl = req.getRequestURI();
    
    log.info("///////////////////////////////////////////");
    log.info(req.getRequestURI());

    if (EgovObjectUtil.isNull(loginVO)) {
      return Boolean.FALSE;
    }
    
    List<PowerDTO> power = loginVO.getPower();
    
    for (PowerDTO p : power) {
      
      // 현재 나의 페이지의 권한 확인
      if (thisUrl.indexOf(p.getMenuCode()) > -1) {
        
        log.info("누구="+loginVO.getEmpName());
        log.info("체크URL="+p.getMenuCode());
        log.info("읽기권한="+p.isRYn());
        log.info("쓰기권한="+p.isWYn());
        log.info("///////////////////////////////////////////");

        // 신청서 디테일은 권한 없이 볼수 있게 함.
        if ("sbk".equals(p.getMenuCode())
              && thisUrl.toLowerCase().indexOf("detail") > -1) {
          return Boolean.TRUE;
        }
        else if (!p.isRYn() && (thisUrl.toLowerCase().indexOf("list") > -1 
                            || thisUrl.toLowerCase().indexOf("detail") > -1
                            || thisUrl.toLowerCase().indexOf("excel") > -1)) {
          log.warn("R 권한없음");
          return Boolean.FALSE;
        }
        else if (!p.isWYn() && (thisUrl.toLowerCase().indexOf("insert") > -1
                            || thisUrl.toLowerCase().indexOf("update") > -1
                            || thisUrl.toLowerCase().indexOf("stop") > -1)) {
          // 등록 · 수정 · 사용중지는 모두 쓰기다.
          // 예전에는 insert 만 검사해서 update.do 와 stop.do 가 읽기 권한만으로 통과했다.
          log.warn("W 권한없음");
          return Boolean.FALSE;
        }
      }
    }
    
    return Boolean.TRUE;
  }
}
