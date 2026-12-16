package egovframework.cmm.filter;

import static egovframework.cmm.filter.MenuPermission.Decision.ALLOW;
import static egovframework.cmm.filter.MenuPermission.Decision.DENY_READ;
import static egovframework.cmm.filter.MenuPermission.Decision.DENY_WRITE;
import static egovframework.cmm.filter.MenuPermission.Decision.UNMAPPED;
import static org.junit.Assert.assertEquals;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import egovframework.sys.dto.PowerDTO;

/** 메뉴 권한 판정 — GET 은 읽기, 그 밖은 쓰기 권한 */
public class MenuPermissionTest {

  /** wrp: 읽기만, sbk: 읽기·쓰기, sys/mac: 없음 */
  private final List<PowerDTO> power = Arrays.asList(p("wrp", true, false), p("sbk", true, true),
      p("sys/mac", false, false));

  @Test
  public void 읽기만_있으면_조회는_되고_삭제는_막힘() {
    assertEquals(ALLOW, MenuPermission.check(power, "/api/wrp/list.do", "GET"));
    // 예전에는 URL 에 delete 가 있으면 쓰기로 보지 않아 통과했다
    assertEquals(DENY_WRITE, MenuPermission.check(power, "/api/wrp/delete.do", "POST"));
    assertEquals(DENY_WRITE, MenuPermission.check(power, "/api/wrp/insert.do", "POST"));
  }

  @Test
  public void 쓰기_권한이_있으면_통과() {
    assertEquals(ALLOW, MenuPermission.check(power, "/api/sbk/signRev.do", "POST"));
    assertEquals(ALLOW, MenuPermission.check(power, "/api/sbk/list.do", "GET"));
  }

  @Test
  public void 권한_없는_메뉴는_조회도_막힘() {
    assertEquals(DENY_READ, MenuPermission.check(power, "/api/sys/mac/total/list.do", "GET"));
    assertEquals(DENY_WRITE, MenuPermission.check(power, "/api/sys/mac/update.do", "POST"));
  }

  @Test
  public void 같은_메뉴코드가_여러_행이면_하나라도_허용하면_통과() {
    // 운영 권한표의 tmd 는 전체 성과표(00)·월별 성과표(10) 두 행이다
    List<PowerDTO> dup = Arrays.asList(p("tmd", false, false), p("tmd", true, false));
    assertEquals(ALLOW, MenuPermission.check(dup, "/tmd/memList.do", "GET"));
    assertEquals(DENY_WRITE, MenuPermission.check(dup, "/tmd/update.do", "POST"));
    List<PowerDTO> dupTst = Arrays.asList(p("tst", false, false), p("tst", true, true));
    assertEquals(ALLOW, MenuPermission.check(dupTst, "/raw/insert.do", "POST"));
  }

  @Test
  public void 쓰기_판정() {
    assertEquals(false, MenuPermission.isWrite("/sbk/list.do", "GET"));
    assertEquals(false, MenuPermission.isWrite("/rsb/selectMaxRevision.do", "POST"));
    assertEquals(true, MenuPermission.isWrite("/sbk/delete.do", "POST"));
    assertEquals(true, MenuPermission.isWrite("/sbk/delete.do", "DELETE"));
  }

  @Test
  public void 신청서_상세는_권한_없이_조회() {
    List<PowerDTO> noSbk = Arrays.asList(p("sbk", false, false));
    assertEquals(ALLOW, MenuPermission.check(noSbk, "/api/sbk/SB26-0001/detail.do", "GET"));
    assertEquals(DENY_READ, MenuPermission.check(noSbk, "/api/sbk/list.do", "GET"));
  }

  @Test
  public void POST_조회_API_는_읽기_권한으로_통과() {
    List<PowerDTO> readOnly = Arrays.asList(p("rsb", true, false));
    assertEquals(ALLOW, MenuPermission.check(readOnly, "/api/rsb/selectMaxRevision.do", "POST"));
    assertEquals(DENY_WRITE, MenuPermission.check(readOnly, "/api/rsb/makeSbk.do", "POST"));
  }

  @Test
  public void 메뉴에_걸리지_않는_URL_은_통과() {
    assertEquals(UNMAPPED, MenuPermission.check(power, "/api/push/subscribe.do", "POST"));
    assertEquals(UNMAPPED, MenuPermission.check(null, "/api/wrp/delete.do", "POST"));
    assertEquals(UNMAPPED, MenuPermission.check(new ArrayList<PowerDTO>(), "/api/wrp/delete.do", "POST"));
  }

  @Test
  public void 로데이터_상태변경은_시험리스트_권한으로_판단() {
    List<PowerDTO> tester = Arrays.asList(p("tst", true, true), p("tst/sale/", false, false));
    List<PowerDTO> readOnly = Arrays.asList(p("tst", true, false));
    List<PowerDTO> none = Arrays.asList(p("tst", false, false));

    assertEquals(ALLOW, MenuPermission.check(tester, "/api/raw/esd/insert.do", "POST"));
    assertEquals(ALLOW, MenuPermission.check(tester, "/api/raw/env/3/stop.do", "POST"));
    assertEquals(ALLOW, MenuPermission.check(tester, "/api/job/all/testStateInsert.do", "POST"));
    assertEquals(ALLOW, MenuPermission.check(tester, "/api/raw/15/ce/detail.do", "GET"));

    assertEquals(DENY_WRITE, MenuPermission.check(readOnly, "/api/raw/insert.do", "POST"));
    assertEquals(ALLOW, MenuPermission.check(readOnly, "/api/raw/15/ce/detail.do", "GET"));

    assertEquals(DENY_WRITE, MenuPermission.check(none, "/api/job/all/testStateInsert.do", "POST"));
    assertEquals(DENY_READ, MenuPermission.check(none, "/api/raw/15/ce/detail.do", "GET"));
  }

  @Test
  public void 권한코드_없는_계정은_로데이터_쓰기_불가() {
    assertEquals(DENY_WRITE, MenuPermission.check(null, "/api/raw/insert.do", "POST"));
    assertEquals(DENY_WRITE, MenuPermission.check(new ArrayList<PowerDTO>(), "/api/job/testStateInsert.do", "POST"));
  }

  @Test
  public void 빈_메뉴_코드는_모든_URL_에_걸리지_않음() {
    List<PowerDTO> withBlank = Arrays.asList(p("", false, false), p(null, false, false));
    assertEquals(UNMAPPED, MenuPermission.check(withBlank, "/api/wrp/list.do", "GET"));
  }

  @Test
  public void 여러_메뉴가_걸리면_모두_허용해야_통과() {
    // 실제 예: /sls/chq/insert.do 는 매출(sls)·취합견적(chq) 두 메뉴에 걸린다
    List<PowerDTO> two = Arrays.asList(p("sls", true, true), p("chq", true, false));
    assertEquals(ALLOW, MenuPermission.check(two, "/api/sls/chq/list.do", "GET"));
    assertEquals(DENY_WRITE, MenuPermission.check(two, "/api/sls/chq/insert.do", "POST"));
  }

  private static PowerDTO p(String code, boolean r, boolean w) {
    PowerDTO d = new PowerDTO();
    d.setMenuCode(code);
    d.setRYn(r);
    d.setWYn(w);
    return d;
  }
}
