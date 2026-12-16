package egovframework.cmm.filter;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import egovframework.sys.dto.PowerDTO;

/**
 * 메뉴 권한(POWER_TB) 판정. {@link AuthInterceptor} 가 모든 요청에 대해 부른다.
 * <ul>
 * <li>URL 에 메뉴 코드(MENU_CODE)가 들어 있으면 그 메뉴의 권한을 본다 (기존 {@code isAuthenticated()} 와 같은 대응 방식).</li>
 * <li>GET 은 읽기 권한, 그 밖의 메서드(POST·PUT·DELETE 등)는 쓰기 권한이 있어야 한다.</li>
 * <li>여러 메뉴 코드가 걸리면 모두 허용해야 통과한다. 같은 코드가 여러 행이면 그중 하나만 허용해도 된다.</li>
 * <li>어느 메뉴에도 걸리지 않는 URL 은 통과시키고 {@link Decision#UNMAPPED} 로 알린다.</li>
 * </ul>
 * 예전 판정({@code EgovUserDetailsHelper.isAuthenticated()})은 컨트롤러가 직접 불러야 해서 빠진 곳이 많았고,
 * URL 에 insert·update·stop 이 있을 때만 쓰기로 봐서 delete·make·sign·upload 등은 읽기 권한만으로 통과했다.
 */
public final class MenuPermission {

  public enum Decision {
    /** 허용 */
    ALLOW,
    /** 걸리는 메뉴가 없음 (허용) */
    UNMAPPED,
    /** 읽기 권한 없음 */
    DENY_READ,
    /** 쓰기 권한 없음 */
    DENY_WRITE
  }

  /** POST 지만 조회만 하는 API. 읽기 권한으로 허용한다. */
  private static final List<String> POST_READ_URLS = Collections.unmodifiableList(Arrays.asList(
      "/bbs/cop/bbs/selectBoardPassword.do",
      "/rsb/selectMaxRevision.do"));

  /**
   * 권한 표(POWER_TB)에 메뉴가 없는 API 를 기존 메뉴의 권한으로 판단한다. 키는 URL 에 포함된 경로, 값은 MENU_CODE.
   * <ul>
   * <li>로데이터(/raw/)·프로젝트 상태변경(/job/): 시험리스트(전체) 권한 (2026-12-16 결정)</li>
   * </ul>
   */
  private static final String[][] MENU_ALIASES = {
      {"/raw/", "tst"},
      {"/job/", "tst"}};

  private MenuPermission() {}

  /**
   * @param power 로그인 사용자의 메뉴 권한 (LoginVO.getPower()). null 이면 걸리는 메뉴 없음.
   * @param uri 요청 경로. 디코딩·정규화된 servletPath 를 넘긴다 (예: /sbk/list.do)
   * @param method HTTP 메서드
   */
  public static Decision check(List<PowerDTO> power, String uri, String method) {
    if (uri == null) {
      return Decision.UNMAPPED;
    }
    if (power == null) {
      // 권한코드가 없는 계정: 메뉴 권한이 하나도 없는 것으로 본다 (연결 메뉴가 있는 API 는 막힌다)
      power = Collections.emptyList();
    }
    boolean write = isWrite(uri, method);

    // 같은 MENU_CODE 가 여러 행이면(예: tmd 전체 성과표·월별 성과표) 한 행이라도 허용하면 허용한다
    Map<String, boolean[]> byCode = new LinkedHashMap<>();
    for (PowerDTO p : power) {
      String code = p.getMenuCode();
      // 빈 메뉴 코드는 모든 URL 에 걸려 버리므로 건너뛴다 (indexOf("") == 0)
      if (code == null || code.trim().isEmpty() || uri.indexOf(code) < 0) {
        continue;
      }
      boolean[] rw = byCode.get(code);
      if (rw == null) {
        rw = new boolean[2];
        byCode.put(code, rw);
      }
      rw[0] |= p.isRYn();
      rw[1] |= p.isWYn();
    }

    boolean mapped = !byCode.isEmpty();
    for (Map.Entry<String, boolean[]> e : byCode.entrySet()) {
      // 신청서 상세는 권한 없이 볼 수 있게 함 (기존 규칙 유지)
      if (!write && "sbk".equals(e.getKey()) && uri.toLowerCase().indexOf("detail") > -1) {
        continue;
      }
      if (write && !e.getValue()[1]) {
        return Decision.DENY_WRITE;
      }
      if (!write && !e.getValue()[0]) {
        return Decision.DENY_READ;
      }
    }

    // 메뉴가 없는 API 는 연결해 둔 메뉴의 권한으로 본다
    for (String[] alias : MENU_ALIASES) {
      if (uri.indexOf(alias[0]) < 0) {
        continue;
      }
      PowerDTO p = findMenu(power, alias[1]);
      mapped = true;
      if (p == null || (write && !p.isWYn())) {
        return write ? Decision.DENY_WRITE : Decision.DENY_READ;
      }
      if (!write && !p.isRYn()) {
        return Decision.DENY_READ;
      }
    }
    return mapped ? Decision.ALLOW : Decision.UNMAPPED;
  }

  /** MENU_CODE 가 정확히 같은 메뉴. 같은 코드가 여러 행이면 권한을 합친다 (없으면 null) */
  private static PowerDTO findMenu(List<PowerDTO> power, String code) {
    PowerDTO found = null;
    for (PowerDTO p : power) {
      if (!code.equals(p.getMenuCode())) {
        continue;
      }
      if (found == null) {
        found = p;
      } else if ((p.isRYn() && !found.isRYn()) || (p.isWYn() && !found.isWYn())) {
        PowerDTO merged = new PowerDTO();
        merged.setMenuCode(code);
        merged.setRYn(found.isRYn() || p.isRYn());
        merged.setWYn(found.isWYn() || p.isWYn());
        found = merged;
      }
    }
    return found;
  }

  /** 쓰기 요청인지 (GET·HEAD·OPTIONS 와 조회용 POST 는 읽기) */
  public static boolean isWrite(String uri, String method) {
    return !"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)
        && !"OPTIONS".equalsIgnoreCase(method) && !isPostRead(uri);
  }

  private static boolean isPostRead(String uri) {
    for (String u : POST_READ_URLS) {
      if (uri.endsWith(u)) {
        return true;
      }
    }
    return false;
  }
}
