package egovframework.cmm.filter;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletException;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * SimpleCORSFilter.java 클래스
 *
 * <p>
 * 허용 목록에 있는 Origin 에만 CORS 헤더를 붙인다. 목록은 환경변수(또는 JVM 시스템 속성)
 * {@value #ENV_ALLOWED_ORIGINS} 에 쉼표로 적는다. 비어 있으면 CORS 헤더를 붙이지 않는다(같은 Origin 만 허용).
 * <ul>
 * <li>운영: 비움 — ERP 화면·현황판(/chamber)·이력(/his)·모바일(/mErp)이 모두 www.stand500.com 한 호스트라 필요 없다</li>
 * <li>개발: {@code https://localhost:5173} — 프론트 담당자 PC 의 Vite 개발 서버가 개발 API 를 직접 부른다</li>
 * </ul>
 * 예전에는 요청의 Origin 을 그대로 돌려주고 쿠키까지 허용해서, 로그인한 직원이 연 어떤 사이트든 직원 권한으로 ERP 를
 * 호출하고 응답을 읽을 수 있었다.
 * </p>
 *
 * @author 신용호
 * @since 2019. 10. 18.
 * @version 1.0
 * @see
 *
 * <pre>
 * << 개정이력(Modification Information) >>
 *
 *  수정일                수정자               수정내용
 *  ----------   ----------   ----------------------
 *  2019.10.18   신용호                최초 생성
 *  2026.12.16                       Origin 그대로 반사 → 허용 목록 방식
 * </pre>
 */

public class SimpleCORSFilter implements Filter {

	/** 허용 Origin 목록 환경변수 이름. 예: {@code https://localhost:5173,https://dev.stand500.com} */
	public static final String ENV_ALLOWED_ORIGINS = "GLOBALS_CORS_ALLOWED_ORIGINS";

	private final Logger log = LoggerFactory.getLogger(SimpleCORSFilter.class);

	private Set<String> allowedOrigins = Collections.emptySet();

	public SimpleCORSFilter() {
		log.info("SimpleCORSFilter init");
	}

	@Override
	public void init(FilterConfig filterConfig) {
		String value = System.getenv(ENV_ALLOWED_ORIGINS);
		if (value == null || value.trim().isEmpty()) {
			value = System.getProperty(ENV_ALLOWED_ORIGINS);
		}
		allowedOrigins = parseOrigins(value);
		log.info("CORS 허용 Origin: {}", allowedOrigins.isEmpty() ? "(없음 - 같은 Origin 만)" : allowedOrigins);
	}

	/** 쉼표로 나눈 Origin 목록. 앞뒤 공백·끝의 '/' 는 지우고, '*' 는 무시한다(쿠키 허용과 함께 쓸 수 없다). */
	static Set<String> parseOrigins(String value) {
		Set<String> set = new LinkedHashSet<String>();
		if (value == null) {
			return set;
		}
		for (String item : value.split(",")) {
			String origin = item.trim();
			while (origin.endsWith("/")) {
				origin = origin.substring(0, origin.length() - 1);
			}
			if (origin.isEmpty() || "*".equals(origin)) {
				continue;
			}
			set.add(origin);
		}
		return Collections.unmodifiableSet(set);
	}

	/** 허용 목록과 정확히 같은 Origin 만 허용 (대소문자 무시). 하위 도메인·와일드카드는 허용하지 않는다. */
	boolean isAllowed(String origin) {
		if (origin == null || origin.isEmpty()) {
			return false;
		}
		for (String allowed : allowedOrigins) {
			if (allowed.equalsIgnoreCase(origin)) {
				return true;
			}
		}
		return false;
	}

	void setAllowedOrigins(Set<String> allowedOrigins) {
		this.allowedOrigins = allowedOrigins;
	}

	@Override
	public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
			throws IOException, ServletException {

		HttpServletRequest request = (HttpServletRequest) req;
		HttpServletResponse response = (HttpServletResponse) res;

		// 캐시가 Origin 별로 응답을 나눠 저장하게 한다 (허용 Origin 의 헤더가 다른 Origin 에 재사용되지 않게)
		response.addHeader("Vary", "Origin");

		String origin = request.getHeader("Origin");
		if (isAllowed(origin)) {
			response.setHeader("Access-Control-Allow-Origin", origin);
			response.setHeader("Access-Control-Allow-Credentials", "true");
			response.setHeader("Access-Control-Max-Age", "3600");
			response.setHeader("Access-Control-Allow-Methods", "POST, GET, OPTIONS, DELETE");
			response.setHeader("Access-Control-Allow-Headers",
					"Origin, X-Requested-With, Content-Type, Accept, X-CSRF-TOKEN");
		} else if (origin != null && !origin.isEmpty() && !isSameOrigin(request, origin)) {
			// 막힌 다른 Origin 요청. 브라우저가 응답을 읽지 못하게 할 뿐 요청 자체는 서버에서 처리된다.
			log.debug("CORS 미허용 Origin: {} {} {}", origin, request.getMethod(), request.getRequestURI());
		}

		chain.doFilter(req, res);
	}

	/** 같은 Origin 요청(POST 등에 브라우저가 Origin 을 붙임)은 로그를 남기지 않기 위한 대략적 비교 */
	private static boolean isSameOrigin(HttpServletRequest request, String origin) {
		String host = request.getHeader("Host");
		return host != null && (origin.endsWith("://" + host));
	}

	@Override
	public void destroy() {
	}

}
