package egovframework.cmm.filter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/** 요청 기록의 접속 IP 판정·쿼리스트링 가림 */
public class ApiLogInterceptorTest {

  @Test
  public void nginx_뒤에서는_X_Real_IP_를_쓴다() {
    assertEquals("203.0.113.7", ApiLogInterceptor.clientIp("172.19.0.4", "203.0.113.7", null));
  }

  @Test
  public void X_Real_IP_가_없으면_X_Forwarded_For_의_마지막_값() {
    // 앞쪽은 브라우저가 꾸민 값일 수 있다. nginx 의 $proxy_add_x_forwarded_for 는 끝에 실제 주소를 붙인다
    assertEquals("203.0.113.7",
        ApiLogInterceptor.clientIp("172.19.0.4", null, "1.1.1.1, 203.0.113.7"));
    assertEquals("203.0.113.7", ApiLogInterceptor.clientIp("172.19.0.4", "", "203.0.113.7"));
  }

  @Test
  public void 외부에서_바로_붙은_요청의_헤더는_믿지_않는다() {
    assertEquals("198.51.100.9", ApiLogInterceptor.clientIp("198.51.100.9", "10.0.0.1", "10.0.0.1"));
  }

  @Test
  public void 헤더가_없거나_IP_모양이_아니면_원래_주소() {
    assertEquals("172.19.0.4", ApiLogInterceptor.clientIp("172.19.0.4", null, null));
    assertEquals("172.19.0.4", ApiLogInterceptor.clientIp("172.19.0.4", "<script>", "evil host"));
    assertEquals("2001:db8::1", ApiLogInterceptor.clientIp("::1", "2001:db8::1", null));
  }

  @Test
  public void 공통_조회는_기록하지_않는다() {
    assertTrue(ApiLogInterceptor.skipCommon("/cmm/comcode/list.do", null, 200));
    assertTrue(ApiLogInterceptor.skipCommon("/user/login/info.do", null, 200));
    // 업무 API 는 남긴다
    assertFalse(ApiLogInterceptor.skipCommon("/tst/list.do", null, 200));
    assertFalse(ApiLogInterceptor.skipCommon(null, null, 200));
  }

  @Test
  public void 공통_조회라도_막혔거나_오류면_기록한다() {
    assertFalse(ApiLogInterceptor.skipCommon("/cmm/comcode/list.do", ApiLogInterceptor.SEC_NO_LOGIN, 200));
    assertFalse(ApiLogInterceptor.skipCommon("/cmm/comcode/list.do", ApiLogInterceptor.SEC_WARN_READ, 200));
    assertFalse(ApiLogInterceptor.skipCommon("/cmm/comcode/list.do", null, 500));
  }

  @Test
  public void 내부_주소_판정() {
    assertTrue(ApiLogInterceptor.isInternal("127.0.0.1"));
    assertTrue(ApiLogInterceptor.isInternal("10.1.2.3"));
    assertTrue(ApiLogInterceptor.isInternal("172.16.0.1"));
    assertTrue(ApiLogInterceptor.isInternal("172.31.255.1"));
    assertTrue(ApiLogInterceptor.isInternal("192.168.0.10"));
    assertTrue(ApiLogInterceptor.isInternal("0:0:0:0:0:0:0:1"));
    assertFalse(ApiLogInterceptor.isInternal("172.32.0.1"));
    assertFalse(ApiLogInterceptor.isInternal("172.15.0.1"));
    assertFalse(ApiLogInterceptor.isInternal("8.8.8.8"));
    assertFalse(ApiLogInterceptor.isInternal("172.x"));
    assertFalse(ApiLogInterceptor.isInternal(null));
  }

  @Test
  public void 비밀번호류_값만_가린다() {
    assertEquals("id=kim&password=***&pageUnit=1000",
        ApiLogInterceptor.maskQuery("id=kim&password=abc&pageUnit=1000"));
    assertEquals("newPw=***&userPwd=***&token=***&apiKey=***&x=1",
        ApiLogInterceptor.maskQuery("newPw=a&userPwd=b&token=c&apiKey=d&x=1"));
    // 인코딩된 이름도 가린다
    assertEquals("pass%77ord=***", ApiLogInterceptor.maskQuery("pass%77ord=secret"));
    // 값 없는 이름·빈 조각은 그대로
    assertEquals("flag&&a=1", ApiLogInterceptor.maskQuery("flag&&a=1"));
    assertNull(ApiLogInterceptor.maskQuery(null));
    assertNull(ApiLogInterceptor.maskQuery(""));
  }

  @Test
  public void 새_열이_없는_오류만_예전_방식으로_바꾼다() {
    // MyBatis 가 감싼 SQL 예외 — 원인 쪽 메시지에 Unknown column 이 있다
    RuntimeException wrapped = new RuntimeException("### Error updating database",
        new java.sql.SQLSyntaxErrorException("Unknown column 'STATUS' in 'field list'"));
    assertTrue(ApiLogInterceptor.isUnknownColumn(wrapped));
    assertFalse(ApiLogInterceptor.isUnknownColumn(new RuntimeException("Connection refused")));
  }

  @Test
  public void 길이_자르기() {
    assertEquals("abc", ApiLogInterceptor.cut("abcdef", 3));
    assertEquals("ab", ApiLogInterceptor.cut("ab", 3));
    assertNull(ApiLogInterceptor.cut(null, 3));
  }
}
