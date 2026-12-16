package egovframework.cmm.filter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import javax.servlet.FilterChain;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.junit.Test;

/** CORS 허용 목록 — 목록에 있는 Origin 에만 헤더를 붙이는지 */
public class SimpleCORSFilterTest {

  @Test
  public void 목록_파싱() {
    assertEquals(2, SimpleCORSFilter.parseOrigins(" https://localhost:5173/ , https://dev.stand500.com ").size());
    assertTrue(SimpleCORSFilter.parseOrigins("https://localhost:5173/").contains("https://localhost:5173"));
    assertTrue(SimpleCORSFilter.parseOrigins("*").isEmpty());
    assertTrue(SimpleCORSFilter.parseOrigins("").isEmpty());
    assertTrue(SimpleCORSFilter.parseOrigins(null).isEmpty());
  }

  @Test
  public void 목록이_비면_아무_Origin_도_허용하지_않음() throws Exception {
    SimpleCORSFilter filter = filter("");
    assertNull(run(filter, "https://evil.example").get("Access-Control-Allow-Origin"));
    assertNull(run(filter, "https://www.stand500.com").get("Access-Control-Allow-Origin"));
  }

  @Test
  public void 목록의_Origin_만_허용() throws Exception {
    SimpleCORSFilter filter = filter("https://localhost:5173");
    Map<String, String> ok = run(filter, "https://localhost:5173");
    assertEquals("https://localhost:5173", ok.get("Access-Control-Allow-Origin"));
    assertEquals("true", ok.get("Access-Control-Allow-Credentials"));

    assertNull(run(filter, "https://evil.example").get("Access-Control-Allow-Origin"));
    assertNull(run(filter, "http://localhost:5173").get("Access-Control-Allow-Origin")); // 프로토콜 다름
    assertNull(run(filter, "https://localhost:5174").get("Access-Control-Allow-Origin")); // 포트 다름
    assertNull(run(filter, null).get("Access-Control-Allow-Origin"));
  }

  @Test
  public void 하위_도메인은_따로_허용하지_않음() {
    SimpleCORSFilter filter = filter("https://www.stand500.com");
    assertTrue(filter.isAllowed("https://www.stand500.com"));
    assertFalse(filter.isAllowed("https://file.stand500.com"));
    assertFalse(filter.isAllowed("https://www.stand500.com.evil.example"));
  }

  @Test
  public void 막혀도_다음_필터는_실행() throws Exception {
    final boolean[] called = {false};
    FilterChain chain = (rq, rs) -> called[0] = true;
    filter("").doFilter(request("https://evil.example"), response(new HashMap<String, String>()), chain);
    assertTrue(called[0]);
  }

  private static SimpleCORSFilter filter(String origins) {
    SimpleCORSFilter f = new SimpleCORSFilter();
    f.setAllowedOrigins(SimpleCORSFilter.parseOrigins(origins));
    return f;
  }

  private static Map<String, String> run(SimpleCORSFilter filter, String origin) throws Exception {
    Map<String, String> headers = new HashMap<String, String>();
    filter.doFilter(request(origin), response(headers), (rq, rs) -> {
    });
    return headers;
  }

  private static HttpServletRequest request(final String origin) {
    return (HttpServletRequest) Proxy.newProxyInstance(SimpleCORSFilterTest.class.getClassLoader(),
        new Class<?>[] {HttpServletRequest.class}, (p, m, a) -> {
          switch (m.getName()) {
            case "getHeader":
              if ("Origin".equals(a[0])) return origin;
              if ("Host".equals(a[0])) return "www.stand500.com";
              return null;
            case "getMethod":
              return "GET";
            case "getRequestURI":
              return "/api/sbk/list.do";
            default:
              return null;
          }
        });
  }

  private static HttpServletResponse response(final Map<String, String> headers) {
    return (HttpServletResponse) Proxy.newProxyInstance(SimpleCORSFilterTest.class.getClassLoader(),
        new Class<?>[] {HttpServletResponse.class}, (p, m, a) -> {
          if ("setHeader".equals(m.getName()) || "addHeader".equals(m.getName())) {
            headers.put((String) a[0], (String) a[1]);
          }
          return null;
        });
  }
}
