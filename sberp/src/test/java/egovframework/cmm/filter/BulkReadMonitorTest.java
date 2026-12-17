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
