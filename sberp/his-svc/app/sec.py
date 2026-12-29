"""
보안 감시 — ERP 요청 기록(TB_API_LOG)으로 사용자별 요청량을 본다 (2026-12-18).

TB_API_LOG 는 ERP ApiLogInterceptor 가 모든 .do 요청마다 남긴다 (사용자·URI·방식·IP·시각).
REQ_DATE 에 인덱스가 없고 행이 많아서(개발 DB 960만 행, 전체 스캔 3초) 날짜로 바로 거르지 않는다.
LOG_SEQ(자동 증가 PK)가 시각 순서와 같으므로, 기간 시작·끝의 LOG_SEQ 를 PK 이진 탐색으로 찾아
PK 범위로 읽고, REQ_DATE 조건을 한 번 더 건다.

2026-12-18 ERP 기록 보강 (his-svc/sql/tb_api_log_columns.sql):
  STATUS·SEC_FLAG·ELAPSED_MS·QUERY_STR·USER_AGENT 열이 생겼고, ERP 는 요청이 끝난 뒤 기록한다.
  로그인·권한 검사에서 막힌 요청(SEC_FLAG)과 로그인 실패도 남고, REMOTE_IP 는 실제 접속 IP 다.
  REQ_DATE 는 요청 시작 시각, LOG_SEQ 는 끝날 때 매겨지므로 처리 시간만큼 순서가 어긋난다 (SEQ_MARGIN 이 덮는다).
  열이 아직 없는 DB 에서는 새 지표를 빼고 예전처럼 동작한다 (has_new_columns).
"""
import os
import re
from collections import Counter
from datetime import date, datetime, timedelta, timezone
from typing import Dict, List, Optional, Tuple
from urllib.parse import parse_qs

from .config import settings
from .db import connect

# ERP BulkReadMonitor.RATE_PER_MIN 과 같은 기준 (사용자별 1분 요청 수)
RATE_PER_MIN = 120

# 이진 탐색 경계 여유 — 동시에 들어온 요청은 LOG_SEQ 와 시각 순서가 몇 초 어긋날 수 있다
SEQ_MARGIN = timedelta(minutes=10)

GUEST = "GUEST"

# 화면이 열릴 때마다 불리는 공통 조회(참조 데이터). 업무 기록이 아니라서 요청량을 셀 때 기본으로 뺀다.
# 7월 운영 기록에서 정상 사용자의 1분 최대가 이것들 때문에 200~400회까지 올라갔다.
# ERP BulkReadMonitor.COMMON_PATHS 와 같은 목록이어야 한다 (거기는 /api 를 뺀 경로).
COMMON_PATHS = (
    "/api/cmm/comcode/list.do",
    "/api/user/login/info.do",
    "/api/tst/crtfcList.do",
    "/api/tst/stndrList.do",
    "/api/cmm/mng/list.do",
    "/api/cmm/mem/list.do",
    "/api/cmm/test/deptList.do",
    "/api/cmm/test/deptMemList.do",
    "/api/cmm/test/revMemList.do",
    "/api/cnf/mem/dept/list.do",
    "/api/cnf/mem/pos/list.do",
)
_COMMON_SQL = " AND REQUEST_URI NOT IN (" + ",".join("'" + p + "'" for p in COMMON_PATHS) + ")"


# SEC_FLAG 묶음 (ERP ApiLogInterceptor.SEC_*)
BLOCK_FLAGS = ("NO_LOGIN", "BLOCK_READ", "BLOCK_WRITE", "SESSION_ERROR")
WARN_FLAGS = ("WARN_READ", "WARN_WRITE")
LOGIN_FLAGS = ("LOGIN_FAIL", "LOGIN_LOCKED", "LOGIN_NO_USER")


def _in(flags) -> str:
    return "(" + ",".join("'" + f + "'" for f in flags) + ")"


# 사람이 쓰는 브라우저가 아닌 도구로 보이는 User-Agent (빈 값 포함). 대소문자 구분 없음
TOOL_AGENT_RE = ("python|requests|curl|wget|httpclient|okhttp|go-http|java/|node|axios|undici|headless"
                 "|selenium|playwright|puppeteer|phantom|scrapy|bot|crawl|spider|postman|insomnia")
_TOOL_SQL = f"(USER_AGENT IS NULL OR USER_AGENT = '' OR LOWER(USER_AGENT) REGEXP '{TOOL_AGENT_RE}')"
_TOOL_PY = re.compile(TOOL_AGENT_RE, re.I)


def is_tool_agent(ua: Optional[str]) -> bool:
    return not ua or bool(_TOOL_PY.search(ua))


_new_columns = False


def has_new_columns(cur) -> bool:
    """TB_API_LOG 에 2026-12 보강 열이 있는지. 한 번 확인되면 다시 묻지 않는다 (DDL 은 되돌리지 않으므로)"""
    global _new_columns
    if not _new_columns:
        cur.execute("SHOW COLUMNS FROM TB_API_LOG LIKE 'SEC_FLAG'")
        _new_columns = cur.fetchone() is not None
    return _new_columns


def is_common(uri: str) -> bool:
    return (uri or "").split("?", 1)[0] in COMMON_PATHS

# 경로 묶기: 숫자가 들어간 구간(/123/, /CH2510-557/)은 {id} 로
_ID_SEGMENT = re.compile(r"/[^/]*\d[^/]*(?=/)")


def normalize_uri(uri: str) -> str:
    path = (uri or "").split("?", 1)[0]
    if path.startswith("/api/"):
        path = path[4:]
    return _ID_SEGMENT.sub("/{id}", path)


def seq_floor(cur, at: datetime) -> int:
    """REQ_DATE >= at 인 가장 작은 LOG_SEQ (그보다 앞은 모두 at 이전). 없으면 MAX+1"""
    cur.execute("SELECT MIN(LOG_SEQ) AS lo, MAX(LOG_SEQ) AS hi FROM TB_API_LOG")
    b = cur.fetchone()
    if not b or b["lo"] is None:
        return 0
    lo, hi = b["lo"], b["hi"] + 1
    while lo < hi:
        mid = (lo + hi) // 2
        cur.execute(
            "SELECT LOG_SEQ, REQ_DATE FROM TB_API_LOG"
            " WHERE LOG_SEQ >= %s AND REQ_DATE IS NOT NULL ORDER BY LOG_SEQ LIMIT 1",
            (mid,),
        )
        r = cur.fetchone()
        if r is None or r["REQ_DATE"] >= at:
            hi = mid
        else:
            lo = r["LOG_SEQ"] + 1
    return lo


def seq_range(cur, start: datetime, end: datetime) -> Tuple[int, int]:
    """[start, end) 기간을 덮는 LOG_SEQ 범위 [lo, hi) — 여유를 두므로 REQ_DATE 조건을 같이 건다"""
    return seq_floor(cur, start - SEQ_MARGIN), seq_floor(cur, end + SEQ_MARGIN)


def _day_bounds(date_from: date, date_to: date) -> Tuple[datetime, datetime]:
    return datetime.combine(date_from, datetime.min.time()), \
        datetime.combine(date_to + timedelta(days=1), datetime.min.time())


def fetch_users(date_from: date, date_to: date, mem: str, limit: int = 200) -> List[Dict]:
    """사용자별 총 요청 수, 활동 분 수, 1분 최대 요청 수와 그 시각, 기준 초과 분 수, API 종류 수, IP 수"""
    start, end = _day_bounds(date_from, date_to)
    with connect() as conn, conn.cursor() as cur:
        lo, hi = seq_range(cur, start, end)
        # 공통 조회는 늘 빼고 센다. ERP 배포(2026-12) 뒤로는 기록 자체에 없고, 그 전 기록에만 섞여 있다
        cond = "LOG_SEQ >= %s AND LOG_SEQ < %s AND REQ_DATE >= %s AND REQ_DATE < %s" + _COMMON_SQL
        args = [lo, hi, start, end]

        cur.execute(
            f"""
            SELECT t.USER_ID, SUM(t.cnt) AS total, COUNT(*) AS minutes, MAX(t.cnt) AS max_per_min,
                   SUBSTRING(MAX(CONCAT(LPAD(t.cnt, 8, '0'), t.m)), 9) AS peak_min,
                   SUM(t.cnt > %s) AS over_min
              FROM (SELECT IFNULL(USER_ID, '') AS USER_ID, DATE_FORMAT(REQ_DATE, '%%Y-%%m-%%d %%H:%%i') AS m,
                           COUNT(*) AS cnt
                      FROM TB_API_LOG WHERE {cond}
                     GROUP BY USER_ID, m) t
             GROUP BY t.USER_ID""",
            [RATE_PER_MIN] + args,
        )
        rows = {r["USER_ID"]: r for r in cur.fetchall()}

        cur.execute(
            f"""
            SELECT IFNULL(USER_ID, '') AS USER_ID,
                   COUNT(DISTINCT SUBSTRING_INDEX(REQUEST_URI, '?', 1)) AS uris,
                   COUNT(DISTINCT REMOTE_IP) AS ips
              FROM TB_API_LOG WHERE {cond}
             GROUP BY USER_ID""",
            args,
        )
        for r in cur.fetchall():
            if r["USER_ID"] in rows:
                rows[r["USER_ID"]].update(uris=r["uris"], ips=r["ips"])

        new_cols = has_new_columns(cur)
        if new_cols:
            # 보안 지표는 공통 조회도 넣어서 센다 (공통 조회를 로그인 없이 찌른 것도 막힌 요청이다)
            cur.execute(
                f"""
                SELECT IFNULL(USER_ID, '') AS USER_ID,
                       SUM(SEC_FLAG IN {_in(BLOCK_FLAGS)}) AS blocked,
                       SUM(SEC_FLAG IN {_in(WARN_FLAGS)}) AS warned,
                       SUM(SEC_FLAG IN {_in(LOGIN_FLAGS)}) AS login_fail,
                       SUM(STATUS >= 400) AS errors,
                       SUM({_TOOL_SQL}) AS tool,
                       COUNT(*) AS cnt
                  FROM TB_API_LOG
                 WHERE LOG_SEQ >= %s AND LOG_SEQ < %s AND REQ_DATE >= %s AND REQ_DATE < %s
                   AND STATUS IS NOT NULL
                 GROUP BY USER_ID""",
                args,
            )
            for r in cur.fetchall():
                # 공통 조회만 있고 막힌 사용자(로그인 실패만 있는 아이디 등)도 목록에 넣는다
                row = rows.setdefault(r["USER_ID"], {"total": 0, "minutes": 0, "max_per_min": 0,
                                                    "peak_min": "", "over_min": 0})
                row.update(blocked=r["blocked"], warned=r["warned"], login_fail=r["login_fail"],
                           errors=r["errors"], tool=r["tool"], logged=r["cnt"])

        names = _member_names(cur, [u for u in rows if u and u != GUEST])

    out = []
    key = mem.strip().lower()
    for uid, r in rows.items():
        name = "(로그인 전)" if uid == GUEST else names.get(uid, "")
        if key and key not in uid.lower() and key not in name.lower():
            continue
        out.append({
            "userId": uid,
            "name": name,
            "total": int(r["total"]),
            "minutes": int(r["minutes"]),
            "maxPerMin": int(r["max_per_min"]),
            "peakMinute": r["peak_min"],
            "overMinutes": int(r["over_min"] or 0),
            "uris": int(r.get("uris") or 0),
            "ips": int(r.get("ips") or 0),
            # 아래는 보강 열이 있을 때만 (없으면 None — 화면은 '-')
            "blocked": _int_or_none(r.get("blocked"), new_cols),
            "warned": _int_or_none(r.get("warned"), new_cols),
            "loginFail": _int_or_none(r.get("login_fail"), new_cols),
            "errors": _int_or_none(r.get("errors"), new_cols),
            "tool": _int_or_none(r.get("tool"), new_cols),
            "logged": _int_or_none(r.get("logged"), new_cols),
        })
    out.sort(key=lambda x: (-x["maxPerMin"], -(x["blocked"] or 0) - (x["loginFail"] or 0), -x["total"]))
    return out[:limit]


def fetch_user(user_id: str, date_from: date, date_to: date) -> Dict:
    """한 사용자: 일별 요청 수, 요청이 몰린 분, 많이 부른 API(경로 묶음), 접속 IP"""
    start, end = _day_bounds(date_from, date_to)
    with connect() as conn, conn.cursor() as cur:
        lo, hi = seq_range(cur, start, end)
        cond = "LOG_SEQ >= %s AND LOG_SEQ < %s AND REQ_DATE >= %s AND REQ_DATE < %s AND USER_ID = %s" + _COMMON_SQL
        args = [lo, hi, start, end, user_id]

        cur.execute(f"SELECT DATE(REQ_DATE) AS d, COUNT(*) AS cnt FROM TB_API_LOG WHERE {cond}"
                    " GROUP BY d ORDER BY d", args)
        daily = [{"day": r["d"].isoformat(), "count": int(r["cnt"])} for r in cur.fetchall()]

        cur.execute(
            f"""SELECT DATE_FORMAT(REQ_DATE, '%%Y-%%m-%%d %%H:%%i') AS m, COUNT(*) AS cnt,
                       COUNT(DISTINCT SUBSTRING_INDEX(REQUEST_URI, '?', 1)) AS uris,
                       MIN(SUBSTRING_INDEX(REQUEST_URI, '?', 1)) AS sample
                  FROM TB_API_LOG WHERE {cond}
                 GROUP BY m ORDER BY cnt DESC LIMIT 30""",
            args,
        )
        minutes = [{"minute": r["m"], "count": int(r["cnt"]), "uris": int(r["uris"]),
                    "sample": normalize_uri(r["sample"])} for r in cur.fetchall()]

        # 경로 원문으로 먼저 묶고(상세 304개처럼 많을 수 있다) 숫자 구간을 {id} 로 합친다
        cur.execute(
            f"""SELECT SUBSTRING_INDEX(REQUEST_URI, '?', 1) AS uri, METHOD, COUNT(*) AS cnt
                  FROM TB_API_LOG WHERE {cond}
                 GROUP BY uri, METHOD ORDER BY cnt DESC LIMIT 5000""",
            args,
        )
        apis: Dict[Tuple[str, str], Dict] = {}
        for r in cur.fetchall():
            k = (r["METHOD"] or "", normalize_uri(r["uri"]))
            a = apis.setdefault(k, {"method": k[0], "path": k[1], "count": 0, "variants": 0})
            a["count"] += int(r["cnt"])
            a["variants"] += 1

        cur.execute(f"SELECT REMOTE_IP, COUNT(*) AS cnt, MIN(REQ_DATE) AS first, MAX(REQ_DATE) AS last"
                    f" FROM TB_API_LOG WHERE {cond} GROUP BY REMOTE_IP ORDER BY cnt DESC LIMIT 20", args)
        ips = [{"ip": r["REMOTE_IP"] or "", "count": int(r["cnt"]),
                "first": _fmt(r["first"]), "last": _fmt(r["last"])} for r in cur.fetchall()]

        agents, flags = [], []
        if has_new_columns(cur):
            base = "LOG_SEQ >= %s AND LOG_SEQ < %s AND REQ_DATE >= %s AND REQ_DATE < %s AND USER_ID = %s"
            cur.execute(f"SELECT USER_AGENT, COUNT(*) AS cnt, MAX(REQ_DATE) AS last FROM TB_API_LOG"
                        f" WHERE {base} AND STATUS IS NOT NULL GROUP BY USER_AGENT ORDER BY cnt DESC LIMIT 10",
                        args[:5])
            agents = [{"agent": r["USER_AGENT"] or "", "count": int(r["cnt"]), "last": _fmt(r["last"]),
                       "tool": is_tool_agent(r["USER_AGENT"])} for r in cur.fetchall()]
            cur.execute(f"SELECT SEC_FLAG, COUNT(*) AS cnt, COUNT(DISTINCT REMOTE_IP) AS ips,"
                        f" MAX(REQ_DATE) AS last, MIN(SUBSTRING_INDEX(REQUEST_URI, '?', 1)) AS sample"
                        f" FROM TB_API_LOG WHERE {base} AND SEC_FLAG IS NOT NULL"
                        f" GROUP BY SEC_FLAG ORDER BY cnt DESC", args[:5])
            flags = [{"flag": r["SEC_FLAG"], "count": int(r["cnt"]), "ips": int(r["ips"]),
                      "last": _fmt(r["last"]), "sample": normalize_uri(r["sample"])} for r in cur.fetchall()]

        name = "(로그인 전)" if user_id == GUEST else _member_names(cur, [user_id]).get(user_id, "")

    top_apis = sorted(apis.values(), key=lambda a: -a["count"])[:30]
    return {"userId": user_id, "name": name, "daily": daily, "minutes": minutes,
            "apis": top_apis, "ips": ips, "agents": agents, "flags": flags}


def fetch_events(date_from: date, date_to: date, limit: int = 200) -> Dict:
    """막힌 요청·권한 감시·로그인 실패를 (종류, 사용자, IP) 로 묶는다. 보강 열이 없으면 available=False"""
    start, end = _day_bounds(date_from, date_to)
    with connect() as conn, conn.cursor() as cur:
        if not has_new_columns(cur):
            return {"available": False, "rows": []}
        lo, hi = seq_range(cur, start, end)
        cur.execute(
            """SELECT SEC_FLAG, IFNULL(USER_ID, '') AS USER_ID, IFNULL(REMOTE_IP, '') AS REMOTE_IP,
                      COUNT(*) AS cnt, COUNT(DISTINCT SUBSTRING_INDEX(REQUEST_URI, '?', 1)) AS uris,
                      MIN(REQ_DATE) AS first, MAX(REQ_DATE) AS last,
                      MIN(SUBSTRING_INDEX(REQUEST_URI, '?', 1)) AS sample,
                      MAX(USER_AGENT) AS agent
                 FROM TB_API_LOG
                WHERE LOG_SEQ >= %s AND LOG_SEQ < %s AND REQ_DATE >= %s AND REQ_DATE < %s
                  AND SEC_FLAG IS NOT NULL
                GROUP BY SEC_FLAG, USER_ID, REMOTE_IP
                ORDER BY cnt DESC LIMIT %s""",
            (lo, hi, start, end, limit),
        )
        rows = cur.fetchall()
        names = _member_names(cur, list({r["USER_ID"] for r in rows if r["USER_ID"] and r["USER_ID"] != GUEST}))
    return {"available": True, "rows": [{
        "flag": r["SEC_FLAG"], "userId": r["USER_ID"],
        "name": "(로그인 전)" if r["USER_ID"] == GUEST else names.get(r["USER_ID"], ""),
        "ip": r["REMOTE_IP"], "count": int(r["cnt"]), "uris": int(r["uris"]),
        "first": _fmt(r["first"]), "last": _fmt(r["last"]), "sample": normalize_uri(r["sample"]),
        "agent": r["agent"] or "", "tool": is_tool_agent(r["agent"]),
    } for r in rows]}


def fetch_minute(user_id: str, at: datetime, limit: int = 1000) -> Dict:
    """한 사용자의 특정 1분 동안 요청 원문 (최대 limit 건). 공통 조회도 함께 보여 주고 표시만 한다"""
    end = at + timedelta(minutes=1)
    with connect() as conn, conn.cursor() as cur:
        lo, hi = seq_range(cur, at, end)
        extra = ", STATUS, SEC_FLAG, ELAPSED_MS, QUERY_STR, USER_AGENT" if has_new_columns(cur) else ""
        cur.execute(
            f"""SELECT REQ_DATE, METHOD, REQUEST_URI, REMOTE_IP{extra} FROM TB_API_LOG
                WHERE LOG_SEQ >= %s AND LOG_SEQ < %s AND REQ_DATE >= %s AND REQ_DATE < %s AND USER_ID = %s
                ORDER BY LOG_SEQ LIMIT %s""",
            (lo, hi, at, end, user_id, limit + 1),
        )
        rows = cur.fetchall()
    return {
        "userId": user_id,
        "minute": at.strftime("%Y-%m-%d %H:%M"),
        "truncated": len(rows) > limit,
        "rows": [{"time": _fmt(r["REQ_DATE"]), "method": r["METHOD"] or "",
                  "uri": r["REQUEST_URI"] or "", "ip": r["REMOTE_IP"] or "",
                  "common": is_common(r["REQUEST_URI"]),
                  "status": r.get("STATUS"), "flag": r.get("SEC_FLAG") or "", "ms": r.get("ELAPSED_MS"),
                  "query": r.get("QUERY_STR") or "", "agent": r.get("USER_AGENT") or "",
                  "tool": bool(extra) and r.get("STATUS") is not None and is_tool_agent(r.get("USER_AGENT")),
                  } for r in rows[:limit]],
    }


def _member_names(cur, ids: List[str]) -> Dict[str, str]:
    if not ids:
        return {}
    cur.execute("SELECT ID, MEM_NAME FROM MEMBER_TB WHERE ID IN (" + ",".join(["%s"] * len(ids)) + ")",
                ids)
    return {r["ID"]: r["MEM_NAME"] or "" for r in cur.fetchall()}


def _int_or_none(v, enabled: bool) -> Optional[int]:
    return int(v or 0) if enabled else None


def _fmt(v: Optional[datetime]) -> str:
    return v.strftime("%Y-%m-%d %H:%M:%S") if v else ""


# ---------------------------------------------------------------------------
# nginx 페이지 넘김 제한(docs/docker/nginx)에 걸린 요청.
# 막힌 요청은 ERP 까지 가지 않아 TB_API_LOG 에 없다. nginx 가 429 만 따로 남기는 파일을 읽는다.
# 한 줄: 시각(ISO8601, 컨테이너 UTC)\tIP\t방식\t요청 URI\tUser-Agent  — nginx 가 탭·따옴표를 \xHH 로 바꿔 쓴다.
# ---------------------------------------------------------------------------
KST = timezone(timedelta(hours=9))
BLOCKED_GROUP_LIMIT = 50          # 화면에 보이는 묶음 수 (최근 것부터)
BLOCKED_USER_MARGIN = timedelta(minutes=1)
# IP 로 확인할 수 없을 때(ERP 기록 보강 전) 같은 시각·같은 경로 사용자 중 후보로 볼 최소 건수.
# 막히기 전에 20페이지(burst)는 통과하므로, 막힌 사람은 그 시간대 기록이 20건을 넘는다.
BLOCKED_GUESS_MIN = 20


def _parse_blocked_line(line: str) -> Optional[Dict]:
    parts = line.rstrip("\r\n").split("\t")
    if len(parts) < 4:
        return None
    try:
        t = datetime.fromisoformat(parts[0])
    except ValueError:
        return None
    if t.tzinfo is not None:
        t = t.astimezone(KST).replace(tzinfo=None)
    uri = parts[3]
    path, _, query = uri.partition("?")
    qs = parse_qs(query)
    try:
        page = int((qs.get("pageIndex") or ["0"])[0])
    except ValueError:
        page = 0
    return {"time": t, "ip": parts[1], "method": parts[2], "path": path, "page": page,
            "agent": parts[4] if len(parts) > 4 and parts[4] != "-" else ""}


def read_blocked(path: str, start: datetime, end: datetime) -> List[Dict]:
    out = []
    with open(path, encoding="utf-8", errors="replace") as fh:
        for line in fh:
            r = _parse_blocked_line(line)
            if r and start <= r["time"] < end:
                out.append(r)
    return out


def group_blocked(lines: List[Dict]) -> List[Dict]:
    """날짜·IP·경로별로 묶는다. 최근 것부터"""
    groups: Dict[Tuple, Dict] = {}
    for r in lines:
        key = (r["time"].date(), r["ip"], r["path"])
        g = groups.get(key)
        if g is None:
            g = groups[key] = {"day": key[0].isoformat(), "ip": r["ip"], "path": r["path"], "method": r["method"],
                               "count": 0, "first": r["time"], "last": r["time"], "maxPage": 0, "_agents": Counter()}
        g["count"] += 1
        g["first"] = min(g["first"], r["time"])
        g["last"] = max(g["last"], r["time"])
        g["maxPage"] = max(g["maxPage"], r["page"])
        g["_agents"][r["agent"]] += 1
    rows = sorted(groups.values(), key=lambda g: g["last"], reverse=True)
    for g in rows:
        g["agent"] = g.pop("_agents").most_common(1)[0][0]
    return rows


def _blocked_users(cur, g: Dict, exact_ip: bool) -> List[Dict]:
    """막힌 시간대(앞뒤 1분)에 같은 경로를 부른 사용자. ERP 기록 보강 후에는 IP 까지 맞춰 본다"""
    start, end = g["first"] - BLOCKED_USER_MARGIN, g["last"] + BLOCKED_USER_MARGIN
    lo, hi = seq_range(cur, start, end)
    cond = "LOG_SEQ >= %s AND LOG_SEQ < %s AND REQ_DATE >= %s AND REQ_DATE < %s AND REQUEST_URI = %s"
    args = [lo, hi, start, end, g["path"]]
    if exact_ip:
        cond += " AND REMOTE_IP = %s"
        args.append(g["ip"])
    cur.execute(f"SELECT USER_ID, COUNT(*) AS cnt FROM TB_API_LOG WHERE {cond}"
                " GROUP BY USER_ID ORDER BY cnt DESC LIMIT 3", args)
    return [{"userId": r["USER_ID"], "count": int(r["cnt"])} for r in cur.fetchall() if r["USER_ID"]]


def fetch_blocked(date_from: date, date_to: date) -> Dict:
    path = settings.sec_limit_log
    if not path or not os.path.isfile(path):
        return {"available": False, "rows": []}
    start, end = _day_bounds(date_from, date_to)
    lines = read_blocked(path, start, end)
    groups = group_blocked(lines)
    total_groups = len(groups)
    groups = groups[:BLOCKED_GROUP_LIMIT]
    with connect() as conn, conn.cursor() as cur:
        new_cols = has_new_columns(cur)
        for g in groups:
            users = _blocked_users(cur, g, True) if new_cols else []
            g["exact"] = bool(users)
            if not users:
                users = [u for u in _blocked_users(cur, g, False) if u["count"] >= BLOCKED_GUESS_MIN]
            g["users"] = users
        names = _member_names(cur, list({u["userId"] for g in groups for u in g["users"] if u["userId"] != GUEST}))
    for g in groups:
        for u in g["users"]:
            u["name"] = "(로그인 전)" if u["userId"] == GUEST else names.get(u["userId"], "")
        g["first"], g["last"] = _fmt(g["first"]), _fmt(g["last"])
    return {"available": True, "lines": len(lines), "groups": total_groups, "rows": groups}
