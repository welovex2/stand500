package egovframework.cmm.filter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/** 대량·고빈도 조회 경고 — 분당 기준을 넘는 순간 한 번만 알린다 */
public class BulkReadMonitorTest {

  private static final long T0 = 1_800_000_000_000L - (1_800_000_000_000L % 60000L);

  @Test
  public void 분당_기준을_넘는_순간_한번만() {
    String user = "rate-" + System.nanoTime();
    for (int i = 1; i <= BulkReadMonitor.RATE_PER_MIN; i++) {
      assertFalse(BulkReadMonitor.record(user, "GET", "/tst/list.do", null, T0 + i));
    }
    assertTrue(BulkReadMonitor.record(user, "GET", "/tst/list.do", null, T0 + 1000));
    assertFalse(BulkReadMonitor.record(user, "GET", "/tst/list.do", null, T0 + 2000));
  }

  @Test
  public void 다음_분에는_다시_센다() {
    String user = "minute-" + System.nanoTime();
    for (int i = 0; i < BulkReadMonitor.RATE_PER_MIN; i++) {
      BulkReadMonitor.record(user, "GET", "/a.do", null, T0);
    }
    assertFalse(BulkReadMonitor.record(user, "GET", "/a.do", null, T0 + 60000));
  }

  @Test
  public void 사용자별로_따로_센다() {
    String a = "a-" + System.nanoTime();
    String b = "b-" + System.nanoTime();
    for (int i = 0; i < BulkReadMonitor.RATE_PER_MIN; i++) {
      BulkReadMonitor.record(a, "GET", "/a.do", null, T0);
    }
    assertFalse(BulkReadMonitor.record(b, "GET", "/a.do", null, T0));
    assertTrue(BulkReadMonitor.record(a, "GET", "/a.do", null, T0));
  }

  @Test
  public void 공통_조회는_세지_않는다() {
    // 화면이 열릴 때마다 공통 코드·로그인 정보를 수십 번 부른다. 이것만으로는 경고하지 않는다
    String user = "common-" + System.nanoTime();
    for (int i = 0; i < BulkReadMonitor.RATE_PER_MIN * 3; i++) {
      assertFalse(BulkReadMonitor.record(user, "GET", "/cmm/comcode/list.do", null, T0));
      assertFalse(BulkReadMonitor.record(user, "GET", "/user/login/info.do", null, T0));
    }
    // 업무 API 는 따로 센다
    for (int i = 0; i < BulkReadMonitor.RATE_PER_MIN; i++) {
      assertFalse(BulkReadMonitor.record(user, "GET", "/tst/testStateList.do", null, T0));
    }
    assertTrue(BulkReadMonitor.record(user, "GET", "/tst/testStateList.do", null, T0));
  }

  @Test
  public void 공통_조회_목록은_his_svc_와_같다() throws Exception {
    // his-svc 보안 감시 화면도 같은 목록을 빼고 센다. 한쪽만 고치면 화면과 경고 로그 기준이 달라진다
    java.nio.file.Path py = java.nio.file.Paths.get("his-svc", "app", "sec.py");
    org.junit.Assume.assumeTrue("his-svc 소스가 없으면 건너뜀", java.nio.file.Files.exists(py));
    String src = new String(java.nio.file.Files.readAllBytes(py), java.nio.charset.StandardCharsets.UTF_8);
    int s = src.indexOf("COMMON_PATHS = (");
    String block = src.substring(s, src.indexOf(')', s));
    java.util.Set<String> his = new java.util.TreeSet<String>();
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"/api(/[^\"]+)\"").matcher(block);
    while (m.find()) {
      his.add(m.group(1));
    }
    assertEquals(new java.util.TreeSet<String>(BulkReadMonitor.COMMON_PATHS), his);
  }

  @Test
  public void pageUnit_해석() {
    assertEquals(0, BulkReadMonitor.parsePageUnit(null));
    assertEquals(0, BulkReadMonitor.parsePageUnit("abc"));
    assertEquals(0, BulkReadMonitor.parsePageUnit("-5"));
    assertEquals(500, BulkReadMonitor.parsePageUnit(" 500 "));
    assertEquals(Integer.MAX_VALUE, BulkReadMonitor.parsePageUnit("99999999999"));
  }

  @Test
  public void 로그인정보가_없으면_세지_않음() {
    assertFalse(BulkReadMonitor.record(null, "GET", "/a.do", "100000", T0));
  }
}
