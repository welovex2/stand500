package egovframework.cmm.filter;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import lombok.extern.slf4j.Slf4j;

/**
 * 대량·고빈도 조회 경고 로그 (2026-12-18). 차단하지 않고 기록만 한다.
 * <ul>
 * <li>한 번에 {@link #LARGE_PAGE_UNIT} 건 넘게 요청 (pageUnit) → '대량 조회'</li>
 * <li>사용자별 1분에 {@link #RATE_PER_MIN} 회 넘게 요청 → '요청량 경고' (그 분에 한 번만)</li>
 * </ul>
 * 브라우저 확장·AI 도구가 페이지를 넘겨 가며 목록을 모두 가져가는 것을 찾기 위한 신호다.
 * 요청 전체 기록은 ApiLogInterceptor 가 TB_API_LOG 에 남긴다.
 */
@Slf4j
final class BulkReadMonitor {

  /** 이 건수를 넘게 한 번에 요청하면 기록 (화면 기본 20, 선택 최대 1000) */
  static final int LARGE_PAGE_UNIT = 200;

  /** 사용자별 분당 요청 수 기준 (공통 조회는 세지 않는다) */
  static final int RATE_PER_MIN = 120;

  /**
   * 화면이 열릴 때마다 불리는 공통 조회(참조 데이터). 요청량을 셀 때 뺀다.
   * 7월 운영 기록에서 정상 사용자 44명이 이것들 때문에 1분 120회를 넘었고, 빼면 2명(한 API 반복 호출)만 남았다.
   * his-svc app/sec.py 의 COMMON_PATHS 와 같은 목록이어야 한다 (거기는 앞에 /api 가 붙는다).
   */
  static final java.util.Set<String> COMMON_PATHS = java.util.Collections.unmodifiableSet(
      new java.util.HashSet<String>(java.util.Arrays.asList(
          "/cmm/comcode/list.do",
          "/user/login/info.do",
          "/tst/crtfcList.do",
          "/tst/stndrList.do",
          "/cmm/mng/list.do",
          "/cmm/mem/list.do",
          "/cmm/test/deptList.do",
          "/cmm/test/deptMemList.do",
          "/cmm/test/revMemList.do",
          "/cnf/mem/dept/list.do",
          "/cnf/mem/pos/list.do")));

  private static final ConcurrentHashMap<String, Window> WINDOWS = new ConcurrentHashMap<String, Window>();

  private BulkReadMonitor() {}

  private static final class Window {
    final long minute;
    final AtomicInteger count = new AtomicInteger();

    Window(long minute) {
      this.minute = minute;
    }
  }

  static void record(String userId, String method, String path, String pageUnitParam) {
    record(userId, method, path, pageUnitParam, System.currentTimeMillis());
  }

  /** @return 이번 요청으로 분당 기준을 처음 넘었으면 true */
  static boolean record(String userId, String method, String path, String pageUnitParam,
      long nowMillis) {
    if (userId == null) {
      return false;
    }
    int pageUnit = parsePageUnit(pageUnitParam);
    if (pageUnit > LARGE_PAGE_UNIT) {
      log.warn("대량 조회 {} {} pageUnit={} - user={}", method, path, pageUnit, userId);
    }

    if (path != null && COMMON_PATHS.contains(path)) {
      return false;
    }

    final long minute = nowMillis / 60000L;
    Window w = WINDOWS.compute(userId,
        (k, old) -> old != null && old.minute == minute ? old : new Window(minute));
    if (w.count.incrementAndGet() == RATE_PER_MIN + 1) {
      log.warn("요청량 경고 - user={}, 1분에 {}회 초과, 최근 {} {}", userId, RATE_PER_MIN, method, path);
      return true;
    }
    return false;
  }

  /** 숫자가 아니면 0, int 범위를 넘는 숫자는 Integer.MAX_VALUE */
  static int parsePageUnit(String value) {
    if (value == null) {
      return 0;
    }
    String v = value.trim();
    if (v.isEmpty() || !v.chars().allMatch(Character::isDigit)) {
      return 0;
    }
    try {
      return Integer.parseInt(v);
    } catch (NumberFormatException e) {
      return Integer.MAX_VALUE;
    }
  }
}
