package egovframework.cmm.service;

import static org.junit.Assert.assertEquals;
import org.junit.Test;
import org.springframework.beans.MutablePropertyValues;
import org.springframework.validation.DataBinder;

/** 한 번 조회 건수(pageUnit) 상한 — 요청으로 전체 목록을 한 번에 가져가지 못하게 */
public class ComPagingTest {

  private ComParam bind(String name, String value) {
    ComParam p = new ComParam();
    MutablePropertyValues pv = new MutablePropertyValues();
    pv.add(name, value);
    new DataBinder(p).bind(pv);
    return p;
  }

  @Test
  public void 상한을_넘으면_1000으로_자른다() {
    assertEquals(ComPaging.MAX_PAGE_UNIT, bind("pageUnit", "100000").getPageUnit());
    assertEquals(1000, bind("pageUnit", "1001").getPageUnit());
  }

  @Test
  public void 상한_이내는_그대로() {
    assertEquals(1000, bind("pageUnit", "1000").getPageUnit());
    assertEquals(50, bind("pageUnit", "50").getPageUnit());
  }

  @Test
  public void 영이나_음수는_기본값() {
    // 0 은 빈 목록, 음수는 SQL 오류(LIMIT -1)가 나던 값
    assertEquals(ComPaging.DEFAULT_PAGE_UNIT, bind("pageUnit", "0").getPageUnit());
    assertEquals(ComPaging.DEFAULT_PAGE_UNIT, bind("pageUnit", "-5").getPageUnit());
  }

  @Test
  public void 내부_엑셀용은_요청으로_바인딩되지_않는다() {
    // exportPageUnit 은 setter 이름이 아니라 요청 파라미터로 상한을 우회할 수 없다
    assertEquals(ComPaging.DEFAULT_PAGE_UNIT, bind("exportPageUnit", "100000").getPageUnit());
    assertEquals(ComPaging.DEFAULT_PAGE_UNIT, bind("pageUnitForExport", "100000").getPageUnit());
  }

  @Test
  public void 서버_내부에서는_상한_없이_지정() {
    ComParam p = new ComParam();
    p.exportPageUnit(10000);
    assertEquals(10000, p.getPageUnit());
  }
}
