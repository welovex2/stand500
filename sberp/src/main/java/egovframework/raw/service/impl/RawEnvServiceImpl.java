package egovframework.raw.service.impl;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import egovframework.cmm.service.EgovFileMngService;
import egovframework.cmm.service.ResponseMessage;
import egovframework.raw.dto.EnvMetKey;
import egovframework.raw.dto.RawEnvDTO;
import egovframework.raw.service.RawEnv;
import egovframework.raw.service.RawEnvMapper;
import egovframework.raw.service.RawEnvNeedEndException;
import egovframework.raw.service.RawEnvService;
import egovframework.raw.service.RawEnvZone;
import lombok.extern.slf4j.Slf4j;

/**
 * 로데이터 측정일·환경조건 (RAW_ENV_TB). 설계: docs/design/raw-env-msrmn-multi.md
 *
 * <ul>
 * <li>[시작]·[종료]·[저장]은 방법별 insert.do 에서 방법 데이터와 같은 트랜잭션으로 처리 (applyFromMethod)</li>
 * <li>시작·종료 시각은 DB NOW() (클라이언트 시각을 받지 않는다). MEM_ID 는 [시작] 누른 로그인 사용자</li>
 * <li>진행 중 행: 누구나 온습도·이름·서명 입력 ([저장]·[종료]), [중단]</li>
 * <li>종료된 행: 기술책임자(MEMBER_TB.REV_YN=1)만 수정(update.do)·삭제</li>
 * <li>[종료] 누락: 기술책임자가 update.do 로 시작·종료 일시를 넣어 닫는다 (기록 유지)</li>
 * <li>챔버(구역): [시작] 때 필수. 같은 구역에 진행 중인 측정·로데이터 외 사용이 있으면 거부
 * (docs/design/chamber-erp.md)</li>
 * <li>삭제·중단은 소프트 삭제 + 시험 작성내역(TEST_MEMO_TB) 기록</li>
 * </ul>
 */
@Service("RawEnvService")
@Slf4j
public class RawEnvServiceImpl implements RawEnvService {

  private static final int MAX_REASON = 200;
  private static final int MAX_VALUE = 50;

  /** RE 챔버 매핑 대역 : RA = RE (Below), RB = RE (Above) */
  private static final String ZONE_RA = "RA";
  private static final String ZONE_RB = "RB";
  /** RE 가 3대역(RE1·RE2 = Below, RE3 = Above)인 9814 규격. rawEnvMapper.selectDtRange 의 RE_SP 와 같은 목록 */
  private static final List<Integer> RE_9814_STNDR = Arrays.asList(7, 686, 774, 775);

  private static final DateTimeFormatter OUT_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
  private static final DateTimeFormatter MEMO_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
  private static final DateTimeFormatter IN_DT_SEC = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
  private static final DateTimeFormatter IN_DT_MIN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

  @Autowired
  RawEnvMapper rawEnvMapper;

  @Autowired
  RawSupport rawSupport;

  @Autowired
  EgovFileMngService fileMngService;

  // ------------------------------------------------------------------ 조회

  @Override
  public List<RawEnvDTO.Table> tables(int rawSeq, int testSeq, String loginId, String... metKeys) {
    boolean rev = isRev(loginId);
    boolean editable = rawSupport.isRawEditable(testSeq, rawSeq);
    List<RawEnv> rows = rawSeq == 0 ? Collections.<RawEnv>emptyList()
        : rawEnvMapper.selectList(rawSeq, null);

    List<RawEnvDTO.Table> out = new ArrayList<RawEnvDTO.Table>();
    for (String metKey : metKeys) {
      EnvMetKey key = requireKey(metKey);
      RawEnvDTO.Table table = newTable(key);
      boolean anyOpen = false;
      for (RawEnv env : rows) {
        if (EnvMetKey.of(env.getMetKey()) != key) {
          continue;
        }
        table.getRows().add(toRow(env, rev, editable, loginId));
        if (env.getTestEDt() == null) {
          anyOpen = true;
        }
      }
      table.setCanAdd(editable && table.getRows().size() < key.getMaxRows() && !anyOpen);
      out.add(table);
    }
    return out;
  }

  @Override
  public List<RawEnvDTO.Zone> zones(String metKey) {
    List<RawEnvDTO.Zone> out = new ArrayList<RawEnvDTO.Zone>();

    // RE 는 대역(RA·RB)으로 조회한다. RE1~RE3 는 규격마다 Below·Above 가 달라 구역을 정할 수 없다
    String zoneKey = metKey == null ? null : metKey.trim().toUpperCase();
    EnvMetKey key = null;
    if (!ZONE_RA.equals(zoneKey) && !ZONE_RB.equals(zoneKey)) {
      key = requireKey(metKey);
      if (isRe(key)) {
        throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_ZONE_BAND);
      }
      zoneKey = key.name();
    }

    // TEL : 숨김 TEL 챔버 하나만 (항상 그 챔버로 시작). 동시 사용 허용 구역이라 사용 중 표시 없음
    if (key != null && usesFixedZone(key)) {
      RawEnvZone z = requireFixedZone(key);
      RawEnvDTO.Zone zone = new RawEnvDTO.Zone();
      zone.setZoneSeq(z.getZoneSeq());
      zone.setChamberSeq(z.getChamberSeq());
      zone.setChamberName(z.getChamberName());
      zone.setZoneName(z.getZoneName());
      zone.setMultiYn(z.getMultiYn());
      out.add(zone);
      return out;
    }

    int lastZoneSeq = 0;
    for (RawEnvZone z : rawEnvMapper.selectZones(zoneKey)) {
      // 한 구역에 사용 중인 건이 여러 개면(잘못된 데이터) 가장 먼저 시작한 건만
      if (z.getZoneSeq() == lastZoneSeq) {
        continue;
      }
      lastZoneSeq = z.getZoneSeq();

      RawEnvDTO.Zone zone = new RawEnvDTO.Zone();
      zone.setZoneSeq(z.getZoneSeq());
      zone.setChamberSeq(z.getChamberSeq());
      zone.setChamberName(z.getChamberName());
      zone.setZoneName(z.getZoneName());
      zone.setMultiYn(z.getMultiYn());
      zone.setInUse(z.getMultiYn() == 0 && z.getUseSrc() != null);
      if (zone.isInUse()) {
        zone.setUseSrc(z.getUseSrc());
        zone.setUseTestId(z.getUseTestId());
        zone.setUseMetKey(z.getUseMetKey());
        zone.setUsePurpose(z.getUsePurpose());
        zone.setUseMemName(z.getUseMemName());
        zone.setUseStartDt(z.getUseStartDt() == null ? null : z.getUseStartDt().format(OUT_DT));
      }
      out.add(zone);
    }
    return out;
  }

  // ------------------------------------------------------------------ 방법 저장과 함께 ([시작]·[종료]·[저장])

  @Override
  @Transactional
  public void applyFromMethod(int rawSeq, int testSeq, String loginId, String action,
      String metKey, List<RawEnvDTO.RowReq> rows, boolean isNew, String... allowedKeys) {
    String act = StringUtils.hasText(action) ? action.trim().toUpperCase() : null;
    if (act != null && !RawEnvDTO.ACTION_START.equals(act) && !RawEnvDTO.ACTION_END.equals(act)
        && !RawEnvDTO.ACTION_RECORD.equals(act)) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_ACTION);
    }

    boolean hasRows = rows != null && !rows.isEmpty();
    if (act == null && !hasRows) {
      return; // 측정 행 관련 없는 일반 저장
    }
    if (rawSeq == 0) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_DATA);
    }

    List<String> allowed = Arrays.asList(allowedKeys);
    EnvMetKey target = null;
    if (act != null) {
      // 표가 하나뿐인 화면은 envMetKey 생략 가능. RE(표 3개)만 필수
      target = !StringUtils.hasText(metKey) && allowedKeys.length == 1
          ? requireKey(allowedKeys[0]) : requireKey(metKey);
      if (!allowed.contains(target.name())) {
        throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_MET_KEY);
      }
    }

    lockRaw(rawSeq);

    // 1) 진행 중 행 값 저장 (종료·삭제된 행, 다른 로데이터·다른 방법 행은 건드리지 않음)
    //    진행 중 행은 시작한 시험원·기술책임자만 고친다. 다른 사람 행은 무시 (방법 저장은 그대로 진행)
    Boolean rev = null;
    RawEnvDTO.RowReq newRowValues = null;
    if (hasRows) {
      for (RawEnvDTO.RowReq r : rows) {
        if (r == null) {
          continue;
        }
        if (r.getEnvSeq() == 0) {
          // 새 행 값은 [시작]·[기록]일 때 envMetKey 표의 새 행에 저장
          if (RawEnvDTO.ACTION_START.equals(act) || RawEnvDTO.ACTION_RECORD.equals(act)) {
            newRowValues = r;
          } else if (act == null && StringUtils.hasText(r.getMsrmnDt())) {
            // 기존 화면(시작·종료 없음) [저장] : 측정일이 있으면 기존 방식 행을 새로 만든다
            createLegacy(rawSeq, testSeq, r, allowed, allowedKeys, loginId, isNew);
          }
          continue;
        }
        RawEnv env = rawEnvMapper.selectOne(r.getEnvSeq());
        if (env == null || env.getRawSeq() != rawSeq || !allowed.contains(env.getMetKey())) {
          throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
        }
        // 이관 행(기존 로데이터)은 [수정] 없이 방법 저장으로 값·측정일을 고친다
        if (env.getDelYn() == 0 && env.getMigYn() != 0) {
          saveMigrated(env, r, testSeq, loginId, isNew);
          continue;
        }
        if (env.getDelYn() != 0 || !env.isInProgress()) {
          log.info("진행 중이 아닌 측정 행 값은 무시 - envSeq={}", env.getEnvSeq());
          continue;
        }
        if (rev == null) {
          rev = isRev(loginId);
        }
        if (!canHandle(env, loginId, rev)) {
          log.info("다른 시험원이 시작한 측정 행 값은 무시 - envSeq={}, memId={}, loginId={}", env.getEnvSeq(),
              env.getMemId(), loginId);
          continue;
        }
        saveValues(env, r.getTemp(), r.getTempPlus(), r.getHmdt(), r.getHmdtPlus(), r.getBrmt(),
            r.getBrmtPlus(), r.getMemName(), r.getAtchFileId(), loginId);
        // 진행 중 행의 챔버는 [저장] 때 바꿀 수 있다 (빈 값이면 그대로). TEL 은 고정 챔버라 무시
        if (r.getZoneSeq() != null && !r.getZoneSeq().equals(env.getZoneSeq())
            && !usesFixedZone(EnvMetKey.of(env.getMetKey()))) {
          changeZone(env, r.getZoneSeq(), loginId);
        }
      }
    }

    // 2) [시작] / [종료]
    if (RawEnvDTO.ACTION_START.equals(act)) {
      RawEnv started = startRow(rawSeq, testSeq, target,
          newRowValues == null ? null : newRowValues.getZoneSeq(),
          newRowValues == null ? null : newRowValues.getTestSDt(), loginId);
      if (newRowValues != null) {
        saveValues(started, newRowValues.getTemp(), newRowValues.getTempPlus(),
            newRowValues.getHmdt(), newRowValues.getHmdtPlus(), newRowValues.getBrmt(),
            newRowValues.getBrmtPlus(), newRowValues.getMemName(), newRowValues.getAtchFileId(),
            loginId);
      }
    } else if (RawEnvDTO.ACTION_END.equals(act)) {
      endRow(rawSeq, testSeq, target, rows, loginId);
    } else if (RawEnvDTO.ACTION_RECORD.equals(act)) {
      recordRow(rawSeq, testSeq, target, newRowValues, loginId);
    }
  }

  // ------------------------------------------------------------------ 중단·수정·삭제 (행 단위 API)

  @Override
  @Transactional
  public boolean stop(int envSeq, RawEnvDTO.ReasonReq req, String loginId) {
    String reason = requireReason(req.getReason());

    RawEnv env = requireAlive(envSeq);
    if (!env.isInProgress()) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
    }
    if (!canHandle(env, loginId, isRev(loginId))) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_OWNER);
    }
    rawSupport.assertRawEditable(req.getTestSeq(), env.getRawSeq());
    lockRaw(env.getRawSeq());

    if (rawEnvMapper.softDelete(envSeq, reason, loginId) == 0) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
    }

    int testSeq = rawSupport.resolveTestSeq(req.getTestSeq(), env.getRawSeq());
    writeMemo(testSeq, "측정 중단", env, reason, loginId);
    return true;
  }

  @Override
  @Transactional
  public RawEnvDTO.Row update(int envSeq, RawEnvDTO.UpdateReq req, String loginId) {
    if (!isRev(loginId)) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_AUTH);
    }

    RawEnv env = requireAlive(envSeq);
    rawSupport.assertRawEditable(req.getTestSeq(), env.getRawSeq());
    lockRaw(env.getRawSeq());
    // 잠금 사이에 [종료]·[중단]됐을 수 있으니 다시 읽는다
    env = requireAlive(envSeq);
    // 수정은 [종료]된 행만 (기획: 수정 가능 시점 = [시험종료] 이후). 진행 중 행은 시험원이 [종료]·[중단]
    if (!env.isEnded()) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
    }

    saveValues(env, req.getTemp(), req.getTempPlus(), req.getHmdt(), req.getHmdtPlus(),
        req.getBrmt(), req.getBrmtPlus(), req.getMemName(), req.getAtchFileId(), loginId);

    // 챔버: 빈 값이면 그대로. 바꾸면 그 시험방법에서 고를 수 있는 구역인지 확인 (시간 겹침은 아래에서)
    // TEL 은 고정 챔버라 보낸 값을 무시한다
    boolean zoneChanged = req.getZoneSeq() != null && !req.getZoneSeq().equals(env.getZoneSeq())
        && !usesFixedZone(EnvMetKey.of(env.getMetKey()));
    if (zoneChanged) {
      requireZone(requireKey(env.getMetKey()), env.getRawSeq(), req.getZoneSeq());
      if (rawEnvMapper.updateZone(envSeq, req.getZoneSeq(), loginId) == 0) {
        throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
      }
    }

    // 일시: 둘 다 비우면 그대로, 하나만 주면 오류. 화면은 분 단위로 보낸다 → 같은 분이면 저장된 값(초) 유지
    boolean hasS = StringUtils.hasText(req.getTestSDt());
    boolean hasE = StringUtils.hasText(req.getTestEDt());
    boolean datesChanged = false;
    if (hasS || hasE) {
      LocalDateTime s = sameMinuteOrNew(parseDateTime(req.getTestSDt()), env.getTestSDt());
      LocalDateTime e = sameMinuteOrNew(parseDateTime(req.getTestEDt()), env.getTestEDt());
      if (s == null || e == null || e.isBefore(s)) {
        throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_DATE);
      }
      if (e.isAfter(LocalDateTime.now())) {
        throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_FUTURE);
      }
      if (!s.equals(env.getTestSDt()) || !e.equals(env.getTestEDt())) {
        datesChanged = true;
        if (rawEnvMapper.updateDates(envSeq, s, e, loginId) == 0) {
          throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
        }
        RawEnv saved = rawEnvMapper.selectOne(envSeq);
        afterDateChange(saved, rawSupport.resolveTestSeq(req.getTestSeq(), saved.getRawSeq()), true);
      }
    }

    // 일시나 서명(시험원)·챔버가 바뀌었을 수 있으니 최종 값으로 겹침 확인
    RawEnv result = rawEnvMapper.selectOne(envSeq);
    checkOverlap(result);
    if (zoneChanged || datesChanged) {
      checkZoneConflict(result);
    }
    return toRow(result, true, true, loginId);
  }

  @Override
  @Transactional
  public boolean delete(int envSeq, RawEnvDTO.ReasonReq req, String loginId) {
    if (!isRev(loginId)) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_AUTH);
    }
    String reason = requireReason(req.getReason());

    RawEnv env = requireAlive(envSeq);
    rawSupport.assertRawEditable(req.getTestSeq(), env.getRawSeq());
    lockRaw(env.getRawSeq());
    // 잠금 사이에 [종료]·[중단]됐을 수 있으니 다시 읽는다
    env = requireAlive(envSeq);
    // 진행 중 행은 [중단]으로 정리한다 (삭제는 종료된 행만. 2026-11-27)
    if (env.isInProgress()) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
    }

    if (rawEnvMapper.softDelete(envSeq, reason, loginId) == 0) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
    }

    int testSeq = rawSupport.resolveTestSeq(req.getTestSeq(), env.getRawSeq());
    writeMemo(testSeq, "측정일 삭제", env, reason, loginId);

    // 종료된 행이 빠졌으니 시험기간 다시 계산
    rawSupport.recalcAndUpdateTestDtRange(env.getRawSeq(), testSeq);
    return true;
  }

  // ------------------------------------------------------------------ 내부

  /**
   * [시작] : 살아있는 행 최대 개수(기본 10, TEL 1) 미만 + 진행 중 행 없음 → 새 행.
   * 시작 일시 = 입력값(시험배정일 이후 ~ 현재 시각, 2026-12-03), 빈 값이면 NOW().
   * 시작일 기준으로 성적서 발급일·측정설비 교정일 체크. 챔버(구역) 필수 + 사용 중이면 거부.
   * 같은 시험원 시간 겹침도 [시작, 끝 없음) 으로 확인한다 (과거 시작이면 그사이 다른 기록과 겹칠 수 있음).
   */
  private RawEnv startRow(int rawSeq, int testSeq, EnvMetKey key, Integer zoneSeq,
      String testSDt, String loginId) {
    LocalDateTime startAt = null;
    if (StringUtils.hasText(testSDt)) {
      startAt = parseStartAt(testSDt, rawSeq, testSeq);
    }
    RawEnv saved = insertNewRow(rawSeq, key, zoneSeq, startAt, loginId);

    // 같은 챔버(연계·단독 사용으로 함께 점유되는 챔버 포함)의 측정·현황판 사용, 같은 시험원의 측정·현황판 사용과
    // [시작 일시, 끝 없음) 으로 겹치는지 본다 (구역 잠금은 requireZone 에서)
    RawEnvZone zoneHit = findZoneConflict(saved);
    RawEnvZone memHit = findOverlap(saved);

    // 과거 시작인데 시작 시점은 비어 있고 그 뒤에 다른 사용이 있으면 : 끝난 측정으로 기록하라고 안내 (needEnd)
    if (startAt != null) {
      requireEndIfLaterUse(saved.getTestSDt(), zoneHit, memHit);
    }

    if (zoneHit != null) {
      log.info("챔버 사용 겹침 - envSeq={}, zoneSeq={}, 상대 {} {}", saved.getEnvSeq(), saved.getZoneSeq(),
          zoneHit.getUseSrc(), zoneHit.getUseSeq());
      throw new IllegalArgumentException(
          String.format(ResponseMessage.CHECK_ENV_ZONE_BUSY, describeUse(zoneHit)));
    }

    // 1인 1시험: 같은 시험원의 진행 중 측정·현황판 사용이 있으면 안 된다
    // 예외: RS 끼리(RS #2·#3·#4·RE (10m)/RS (#3실))는 동시에 진행할 수 있다. RS ↔ 다른 시험은 막는다
    RawEnvZone mine = rawEnvMapper.selectMemBusy(loginId, saved.getEnvSeq(), key == EnvMetKey.RS);
    if (mine != null) {
      log.info("1인 1시험 - envSeq={}, memId={}, 상대 {} {}", saved.getEnvSeq(), loginId, mine.getUseSrc(),
          mine.getUseSeq());
      throw new IllegalArgumentException(String.format(ResponseMessage.CHECK_ENV_MEM_BUSY, describeUse(mine)));
    }

    // 같은 시험원의 시간 겹침 : [시작 일시, 끝 없음). 서버 시각 시작이면 위 1인 1시험과 결과가 같고,
    // 과거 시작이면 그사이 끝난 측정·현황판 사용을 여기서 거부한다 ([종료]에서 막혀 못 닫는 일 방지)
    if (memHit != null) {
      log.info("시험원 시간 겹침 - envSeq={}, memId={}, 상대 {} {}", saved.getEnvSeq(), loginId,
          memHit.getUseSrc(), memHit.getUseSeq());
      throw new IllegalArgumentException(String.format(ResponseMessage.CHECK_ENV_OVERLAP, describeUse(memHit)));
    }

    checkStartDate(saved, key, rawSeq, testSeq);
    return saved;
  }

  /**
   * [기록] : 끝난 측정을 시작·종료 일시와 함께 종료된 행으로 만든다 (2026-12-04).
   * 시작·종료 둘 다 필수. 시작은 [시작]과 같은 기준(시험배정일 이후 ~ 현재), 종료는 [종료]와 같은 기준(시작 ~ 현재).
   * 같은 표에 진행 중 행이 있으면 거부 ([시작]과 같음). 온도·습도(·기압)·시험자명·서명 필수 ([종료]와 같음).
   * 겹침은 닫힌 구간 [시작, 종료) 으로 챔버·시험원 모두 본다. 진행 중이 아니므로 1인 1시험(진행 중 확인)은 보지 않는다.
   */
  private void recordRow(int rawSeq, int testSeq, EnvMetKey key, RawEnvDTO.RowReq values,
      String loginId) {
    if (values == null || !StringUtils.hasText(values.getTestSDt())
        || !StringUtils.hasText(values.getTestEDt())) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_RECORD_DT);
    }
    LocalDateTime startAt = parseStartAt(values.getTestSDt(), rawSeq, testSeq);
    RawEnv env = insertNewRow(rawSeq, key, values.getZoneSeq(), startAt, loginId);

    saveValues(env, values.getTemp(), values.getTempPlus(), values.getHmdt(), values.getHmdtPlus(),
        values.getBrmt(), values.getBrmtPlus(), values.getMemName(), values.getAtchFileId(), loginId);
    requireEndValues(env, key);

    LocalDateTime endAt = resolveEndAt(values.getTestEDt(), env.getTestSDt());
    if (rawEnvMapper.updateEnd(env.getEnvSeq(), loginId, endAt) == 0) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
    }

    RawEnv saved = rawEnvMapper.selectOne(env.getEnvSeq());
    checkZoneConflict(saved);
    checkOverlap(saved);
    checkStartDate(saved, key, rawSeq, testSeq);
    afterDateChange(saved, rawSupport.resolveTestSeq(testSeq, rawSeq), true);
  }

  /** 입력한 시작 일시 : 형식, 미래 불가, 시험배정일 이후 */
  private LocalDateTime parseStartAt(String testSDt, int rawSeq, int testSeq) {
    LocalDateTime startAt = parseDateTime(testSDt);
    if (startAt == null) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_DATE);
    }
    if (startAt.isAfter(LocalDateTime.now())) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_FUTURE);
    }
    LocalDate assignDt = rawEnvMapper.selectTestInsDt(rawSupport.resolveTestSeq(testSeq, rawSeq));
    if (assignDt != null && startAt.toLocalDate().isBefore(assignDt)) {
      throw new IllegalArgumentException(String.format(ResponseMessage.CHECK_ENV_ASSIGN_DT, assignDt));
    }
    return startAt;
  }

  /**
   * [시작]·[기록]의 새 행 : 행 수 한도, 진행 중 행 없음, 챔버(구역) 확인·잠금 뒤 시작 일시로 INSERT.
   * startAt null 이면 NOW(). MEM_ID = 로그인 아이디
   */
  private RawEnv insertNewRow(int rawSeq, EnvMetKey key, Integer zoneSeq, LocalDateTime startAt,
      String loginId) {
    List<RawEnv> alive = rawEnvMapper.selectList(rawSeq, key.name());
    if (alive.size() >= key.getMaxRows()) {
      throw new IllegalArgumentException(String.format(ResponseMessage.CHECK_ENV_MAX, key.getMaxRows()));
    }
    for (RawEnv env : alive) {
      if (!env.isEnded()) {
        throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_NOT_ENDED);
      }
    }

    if (usesFixedZone(key)) {
      // TEL : 보낸 값과 상관없이 숨김 TEL 챔버로 시작한다 (동시 사용 허용 구역 → 사용 중 확인 없음, 1인 1시험은 확인)
      zoneSeq = requireFixedZone(key).getZoneSeq();
      lockZones(zoneSeq);
    } else {
      if (zoneSeq == null) {
        throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_ZONE_REQUIRED);
      }
      requireZone(key, rawSeq, zoneSeq);
    }

    RawEnv env = new RawEnv();
    env.setRawSeq(rawSeq);
    env.setMetKey(key.name());
    env.setZoneSeq(zoneSeq);
    env.setRowNo(rawEnvMapper.selectNextRowNo(rawSeq, key.name()));
    env.setTestSDt(startAt);
    env.setMemId(loginId);
    env.setInsMemId(loginId);
    rawEnvMapper.insertStart(env);
    return rawEnvMapper.selectOne(env.getEnvSeq());
  }

  /**
   * 시작일 기준 : 성적서 발급일 이후면 안 되고, 시작 시점에 측정설비 교정일이 지나 있으면 안 된다
   * (같은 요청에서 저장한 장비 포함. 예외 시 방법 저장까지 롤백)
   */
  private void checkStartDate(RawEnv saved, EnvMetKey key, int rawSeq, int testSeq) {
    LocalDate startDt = saved.getTestSDt().toLocalDate();
    rawSupport.validateMsrmnDt(rawSupport.resolveTestSeq(testSeq, rawSeq), startDt);
    for (String macType : key.getMacTypes()) {
      rawSupport.checkMacReformDate(rawSeq, macType, startDt);
    }
  }

  /**
   * 과거 [시작]의 [시작, 끝 없음) 겹침 중, 겹친 사용이 모두 시작 일시 뒤에 시작했다면(시작 시점은 비어 있음)
   * "그 전에 끝나는 기록으로만 저장할 수 있다"고 needEnd 로 거부한다.
   * maxEndDt = 가장 먼저 시작한 겹침의 시작 (분 단위 버림 → 그 값으로 끝내면 겹치지 않음).
   * 겹침이 없거나, 시작 시점에 이미 사용 중인 겹침이 있으면 넘어간다 (뒤의 일반 거부가 처리).
   */
  private void requireEndIfLaterUse(LocalDateTime startAt, RawEnvZone... hits) {
    RawEnvZone first = null;
    for (RawEnvZone hit : hits) {
      if (hit == null) {
        continue;
      }
      if (hit.getUseStartDt() == null || !hit.getUseStartDt().isAfter(startAt)) {
        return;
      }
      if (first == null || hit.getUseStartDt().isBefore(first.getUseStartDt())) {
        first = hit;
      }
    }
    if (first == null) {
      return;
    }
    String maxEndDt = first.getUseStartDt().truncatedTo(ChronoUnit.MINUTES).format(MEMO_DT);
    log.info("과거 시작 - 종료 일시 필요 startAt={}, maxEndDt={}, 상대 {} {}", startAt, maxEndDt,
        first.getUseSrc(), first.getUseSeq());
    throw new RawEnvNeedEndException(String.format(ResponseMessage.CHECK_ENV_NEED_END,
        startAt.format(MEMO_DT), maxEndDt, describeUse(first)), maxEndDt);
  }

  /**
   * [종료] : 그 표의 진행 중 행에 종료 일시. envRows 의 그 행 testEDt(시작 ~ 현재 시각)가 있으면 그 값, 없으면 NOW().
   * 온도·습도(·기압)·시험자명·서명 필수
   */
  private void endRow(int rawSeq, int testSeq, EnvMetKey key, List<RawEnvDTO.RowReq> rows,
      String loginId) {
    RawEnv open = null;
    for (RawEnv env : rawEnvMapper.selectList(rawSeq, key.name())) {
      if (env.isInProgress()) {
        open = env;
        break;
      }
    }
    if (open == null) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
    }
    if (!canHandle(open, loginId, isRev(loginId))) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_OWNER);
    }

    requireEndValues(open, key);

    String testEDt = null;
    if (rows != null) {
      for (RawEnvDTO.RowReq r : rows) {
        if (r != null && r.getEnvSeq() == open.getEnvSeq()) {
          testEDt = r.getTestEDt();
          break;
        }
      }
    }
    LocalDateTime endAt = StringUtils.hasText(testEDt) ? resolveEndAt(testEDt, open.getTestSDt()) : null;

    if (rawEnvMapper.updateEnd(open.getEnvSeq(), loginId, endAt) == 0) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
    }

    RawEnv saved = rawEnvMapper.selectOne(open.getEnvSeq());
    checkOverlap(saved);
    afterDateChange(saved, rawSupport.resolveTestSeq(testSeq, rawSeq), true);
  }

  /** [종료]·[기록] 필수값 : 온도·습도(·기압)·시험자명·서명. 서명은 성적서용 (시간 겹침 확인은 [시작]을 누른 로그인 아이디로 한다) */
  private void requireEndValues(RawEnv env, EnvMetKey key) {
    if (!StringUtils.hasText(env.getTemp()) || !StringUtils.hasText(env.getHmdt())
        || !StringUtils.hasText(env.getMemName()) || !StringUtils.hasText(env.getSignUrl())
        || (key.hasBrmt() && !StringUtils.hasText(env.getBrmt()))) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_REQUIRED);
    }
  }

  /**
   * 입력한 종료 일시 : 형식, 미래 불가, 시작 이후.
   * 화면은 분 단위 : 시작과 같은 분이면 시작 일시(초 포함)로 둔다 (소요시간 0분)
   */
  private LocalDateTime resolveEndAt(String testEDt, LocalDateTime startAt) {
    LocalDateTime endAt = parseDateTime(testEDt);
    if (endAt == null) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_DATE);
    }
    if (endAt.isAfter(LocalDateTime.now())) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_FUTURE);
    }
    if (endAt.isBefore(startAt)) {
      if (!endAt.equals(startAt.truncatedTo(ChronoUnit.MINUTES))) {
        throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_DATE);
      }
      endAt = startAt;
    }
    return endAt;
  }

  /**
   * 온습도·기압·이름·서명 저장. 기압은 THP 방법만. 저장한 값으로 env 도 갱신.
   * 서명은 첨부파일 ID(SIGN_URL)만 받는다. SIGN(서명자 이름)은 이관 데이터용이라 건드리지 않는다.
   */
  private void saveValues(RawEnv env, String temp, String tempPlus, String hmdt, String hmdtPlus,
      String brmt, String brmtPlus, String memName, String atchFileId, String loginId) {
    EnvMetKey key = requireKey(env.getMetKey());

    env.setTemp(value(temp));
    env.setTempPlus(value(tempPlus));
    env.setHmdt(value(hmdt));
    env.setHmdtPlus(value(hmdtPlus));
    env.setBrmt(key.hasBrmt() ? value(brmt) : null);
    env.setBrmtPlus(key.hasBrmt() ? value(brmtPlus) : null);
    env.setMemName(value(memName));
    env.setSignUrl(StringUtils.hasText(atchFileId) ? atchFileId.trim() : null);
    env.setUdtMemId(loginId);

    if (rawEnvMapper.updateValues(env) == 0) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
    }
  }

  /**
   * 기존 화면(시작·종료 없음) 새 행. 측정일이 비어 이관되지 않은 기존 로데이터에 측정일을 처음 넣을 때.
   * 그 표에 살아있는 행이 없을 때만 만든다 (이미 있으면 envSeq 로 보내야 함). 시작=종료=측정일, MIG_YN=2.
   * 검증은 이관 행 저장과 같다: 미래 불가, 성적서 발급일·측정설비 교정일, 시험기간 재계산. 시간 겹침·챔버 없음.
   * 시험방법 수정(!isNew)이면 측정설비 교정일은 보지 않는다.
   */
  private void createLegacy(int rawSeq, int testSeq, RawEnvDTO.RowReq r, List<String> allowed,
      String[] allowedKeys, String loginId, boolean isNew) {
    EnvMetKey key = !StringUtils.hasText(r.getMetKey()) && allowedKeys.length == 1
        ? requireKey(allowedKeys[0]) : requireKey(r.getMetKey());
    if (!allowed.contains(key.name())) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_MET_KEY);
    }
    if (!rawEnvMapper.selectList(rawSeq, key.name()).isEmpty()) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
    }
    LocalDateTime dt = parseDateTime(r.getMsrmnDt());
    if (dt == null) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_DATE);
    }
    if (dt.isAfter(LocalDateTime.now())) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_FUTURE);
    }

    RawEnv env = new RawEnv();
    env.setRawSeq(rawSeq);
    env.setMetKey(key.name());
    env.setRowNo(rawEnvMapper.selectNextRowNo(rawSeq, key.name()));
    env.setTestSDt(dt);
    env.setTestEDt(dt);
    env.setInsMemId(loginId);
    rawEnvMapper.insertLegacy(env);

    RawEnv saved = rawEnvMapper.selectOne(env.getEnvSeq());
    saveValues(saved, r.getTemp(), r.getTempPlus(), r.getHmdt(), r.getHmdtPlus(), r.getBrmt(),
        r.getBrmtPlus(), r.getMemName(), r.getAtchFileId(), loginId);
    afterDateChange(saved, rawSupport.resolveTestSeq(testSeq, rawSeq), isNew);
  }

  /**
   * 기존 방식 행(MIG_YN 1 = 이관, 2 = 기존 화면 입력) 저장. 방법별 insert.do 의 envRows 로 들어온다.
   * 온습도·기압·이름·서명은 덮어쓰고, msrmnDt 가 있으면 시작=종료=측정일로 바꾼다 (같은 분이면 그대로).
   * 측정일은 미래 불가 + 성적서 발급일·측정설비 교정일 검증 + 시험기간 재계산. 시간 겹침·챔버는 보지 않는다.
   * 시험방법 수정(!isNew)이면 측정설비 교정일은 보지 않는다.
   */
  private void saveMigrated(RawEnv env, RawEnvDTO.RowReq r, int testSeq, String loginId,
      boolean isNew) {
    saveValues(env, r.getTemp(), r.getTempPlus(), r.getHmdt(), r.getHmdtPlus(), r.getBrmt(),
        r.getBrmtPlus(), r.getMemName(), r.getAtchFileId(), loginId);

    if (!StringUtils.hasText(r.getMsrmnDt())) {
      return;
    }
    LocalDateTime dt = sameMinuteOrNew(parseDateTime(r.getMsrmnDt()), env.getTestSDt());
    if (dt == null) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_DATE);
    }
    // 측정일이 그대로면 검증하지 않는다 (이관 데이터에 미래 측정일이 있어도 다른 값은 저장되게)
    if (dt.equals(env.getTestSDt()) && dt.equals(env.getTestEDt())) {
      return;
    }
    if (dt.isAfter(LocalDateTime.now())) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_FUTURE);
    }
    if (rawEnvMapper.updateDates(env.getEnvSeq(), dt, dt, loginId) == 0) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
    }
    afterDateChange(rawEnvMapper.selectOne(env.getEnvSeq()),
        rawSupport.resolveTestSeq(testSeq, env.getRawSeq()), isNew);
  }

  /**
   * 종료일시가 정해지거나 바뀐 뒤: 측정일(종료일 기준) ≤ 성적서 발급일, 측정설비 교정일, 시험기간 재계산.
   * checkMacDate false(시험방법 수정 저장)면 교정일은 건너뛴다.
   */
  private void afterDateChange(RawEnv env, int testSeq, boolean checkMacDate) {
    if (env.getTestEDt() == null) {
      return;
    }
    LocalDate msrmnDt = env.getTestEDt().toLocalDate();

    rawSupport.validateMsrmnDt(testSeq, env.getTestSDt().toLocalDate());
    rawSupport.validateMsrmnDt(testSeq, msrmnDt);

    EnvMetKey key = EnvMetKey.of(env.getMetKey());
    if (checkMacDate && key != null) {
      for (String macType : key.getMacTypes()) {
        rawSupport.checkMacReformDate(env.getRawSeq(), macType, msrmnDt);
      }
    }

    rawSupport.recalcAndUpdateTestDtRange(env.getRawSeq(), testSeq);
  }

  /**
   * 같은 시험원의 다른 측정·현황판 사용과 시간이 겹치면 거부 (예외 → 방법 저장까지 롤백).
   * 시험원 = 이 행의 MEM_ID ([시작]을 누른 로그인 아이디). [시작] 때 1인 1시험 확인(selectMemBusy)과 같은 기준.
   * 진행 중 행([시작] 직후)은 끝 없음으로 본다. 시작이 비어 있거나 이관 행·챔버 없는 행이면 넘어간다.
   * RS 끼리는 겹쳐도 된다 (1인 1시험 RS 예외).
   */
  private void checkOverlap(RawEnv env) {
    RawEnvZone hit = findOverlap(env);
    if (hit == null) {
      return;
    }
    log.info("시험원 시간 겹침 - envSeq={}, memId={}, 상대 {} {}", env.getEnvSeq(), env.getMemId(),
        hit.getUseSrc(), hit.getUseSeq());
    throw new IllegalArgumentException(String.format(ResponseMessage.CHECK_ENV_OVERLAP, describeUse(hit)));
  }

  /** checkOverlap 의 겹침 1건 (가장 먼저 시작한 것), 없으면 null */
  private RawEnvZone findOverlap(RawEnv env) {
    if (env == null || env.getMigYn() != 0 || !StringUtils.hasText(env.getMemId())
        || env.getZoneSeq() == null || env.getTestSDt() == null) {
      return null;
    }
    return rawEnvMapper.selectOverlap(env.getEnvSeq(), env.getMemId().trim(), env.getTestSDt(),
        env.getTestEDt(), EnvMetKey.of(env.getMetKey()) == EnvMetKey.RS);
  }

  private void writeMemo(int testSeq, String title, RawEnv env, String reason, String loginId) {
    EnvMetKey key = EnvMetKey.of(env.getMetKey());
    String label = key == null ? env.getMetKey() : key.getLabel();
    String started = env.getTestSDt() == null ? "-" : env.getTestSDt().format(MEMO_DT);

    writeMemo(testSeq, String.format("[%s] %s %d행 (시작 %s) / 사유: %s", title, label,
        env.getRowNo(), started, reason), env, loginId);
  }

  private void writeMemo(int testSeq, String memo, RawEnv env, String loginId) {
    if (testSeq <= 0) {
      log.warn("작성내역 기록 대상 시험 없음 - envSeq={}, rawSeq={}", env.getEnvSeq(), env.getRawSeq());
      return;
    }
    rawEnvMapper.insertTestMemo(testSeq, memo, loginId);
  }

  // ------------------------------------------------------------------ 챔버(구역)

  /**
   * 구역 행을 잠그고(RAW_TB 잠금 뒤), 그 시험방법에서 고를 수 있는 구역인지 확인한다.
   * 구역·챔버가 사용 중(USE_YN=1)이고 CHAMBER_ZONE_MET_TB 에 시험방법이 매핑돼 있어야 한다.
   * RE 는 로데이터 규격으로 대역(RA·RB)을 정해 그 대역 매핑을 본다 (zoneMetKey).
   */
  private RawEnvZone requireZone(EnvMetKey key, int rawSeq, int zoneSeq) {
    if (lockZones(zoneSeq).isEmpty()) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_ZONE);
    }
    RawEnvZone zone = rawEnvMapper.selectZoneForMet(zoneSeq, zoneMetKey(key, rawSeq));
    if (zone == null) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_ZONE);
    }
    return zone;
  }

  private static boolean isRe(EnvMetKey key) {
    return key == EnvMetKey.RE1 || key == EnvMetKey.RE2 || key == EnvMetKey.RE3;
  }

  /**
   * 챔버 매핑(CHAMBER_ZONE_MET_TB.MET_KEY)에서 찾을 값. RE 가 아니면 시험방법 키 그대로.
   * RE 는 대역 : RA = RE (Below), RB = RE (Above)
   * <ul>
   * <li>9814 (규격 7·686·774·775) : RE1·RE2 → RA, RE3 → RB</li>
   * <li>그 외 (9832·9835·3124·3126 등) : RE1 → RA, RE2 → RB (RE3 는 없지만 오면 RB)</li>
   * </ul>
   */
  private String zoneMetKey(EnvMetKey key, int rawSeq) {
    if (!isRe(key)) {
      return key.name();
    }
    Integer stndr = rawEnvMapper.selectStndrSeq(rawSeq);
    if (stndr != null && RE_9814_STNDR.contains(stndr)) {
      return key == EnvMetKey.RE3 ? ZONE_RB : ZONE_RA;
    }
    return key == EnvMetKey.RE1 ? ZONE_RA : ZONE_RB;
  }

  /** 챔버를 고르지 않고 숨김 챔버의 고정 구역을 쓰는 시험방법 (TEL) */
  private boolean usesFixedZone(EnvMetKey key) {
    return key == EnvMetKey.TEL;
  }

  /** 고정 구역 (숨김 챔버에 그 시험방법이 매핑된 구역). 등록돼 있지 않으면 거부 */
  private RawEnvZone requireFixedZone(EnvMetKey key) {
    RawEnvZone zone = rawEnvMapper.selectHiddenZone(key.name());
    if (zone == null) {
      log.warn("{} 전용 숨김 챔버가 없습니다 (CHAMBER_TB.sql 4번)", key.name());
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_ZONE);
    }
    return zone;
  }

  /**
   * 구역과 함께 점유되는 구역(연계·단독 사용) 행만 번호 순으로 잠근다 (chamber-svc 와 같은 방식·순서).
   * 잠근 구역 번호 목록, 구역이 없으면 빈 목록. 동시 사용 허용 구역은 자신만 잠근다.
   */
  private List<Integer> lockZones(int zoneSeq) {
    List<Integer> occ = new ArrayList<Integer>(rawEnvMapper.selectOccZones(zoneSeq));
    if (!occ.contains(zoneSeq)) {
      occ.add(zoneSeq);
      Collections.sort(occ);
    }
    return rawEnvMapper.lockZones(occ);
  }

  /** 진행 중 행의 챔버 변경 ([저장]) : 고를 수 있는 구역 + 시간 겹침 없음 */
  private void changeZone(RawEnv env, int zoneSeq, String loginId) {
    requireZone(requireKey(env.getMetKey()), env.getRawSeq(), zoneSeq);
    if (rawEnvMapper.updateZone(env.getEnvSeq(), zoneSeq, loginId) == 0) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
    }
    env.setZoneSeq(zoneSeq);
    checkZoneConflict(env);
  }

  /**
   * 같은 구역에서 이 행과 시간이 겹치는 측정 행·로데이터 외 사용이 있으면 거부 (예외 → 방법 저장까지 롤백).
   * 진행 중 행은 끝이 없는 것으로 본다. 구역이 없거나 동시 사용 허용(MULTI_YN=1) 구역, 이관 행은 넘어간다.
   */
  private void checkZoneConflict(RawEnv env) {
    RawEnvZone hit = findZoneConflict(env);
    if (hit == null) {
      return;
    }
    log.info("챔버 사용 겹침 - envSeq={}, zoneSeq={}, 상대 {} {}", env.getEnvSeq(), env.getZoneSeq(),
        hit.getUseSrc(), hit.getUseSeq());
    throw new IllegalArgumentException(
        String.format(ResponseMessage.CHECK_ENV_ZONE_BUSY, describeUse(hit)));
  }

  /** checkZoneConflict 의 겹침 1건 (가장 먼저 시작한 것), 없으면 null. 함께 점유되는 구역까지 잠근 뒤 조회한다 */
  private RawEnvZone findZoneConflict(RawEnv env) {
    if (env == null || env.getZoneSeq() == null || env.getMigYn() != 0
        || env.getTestSDt() == null) {
      return null;
    }
    RawEnvZone zone = rawEnvMapper.selectZone(env.getZoneSeq());
    if (zone == null || zone.getMultiYn() == 1) {
      return null;
    }
    // 이미 잠갔으면 그대로 통과한다 (같은 트랜잭션)
    lockZones(env.getZoneSeq());
    return rawEnvMapper.selectZoneConflict(env.getEnvSeq(), env.getZoneSeq(), env.getTestSDt(),
        env.getTestEDt());
  }

  /**
   * 예) RE (Above) SB26-G3712-EM3320 ESD 김시험 2026-11-05 14:33 ~ 진행 중 / CE 점검 홍길동 2026-11-12 09:00 ~ 진행 중
   * (앞의 챔버 이름은 알 때만)
   */
  private String describeUse(RawEnvZone use) {
    StringBuilder sb = new StringBuilder();
    if (StringUtils.hasText(use.getChamberName())) {
      sb.append(use.getChamberName()).append(' ');
    }
    if ("ETC".equals(use.getUseSrc())) {
      sb.append(purposeLabel(use.getUsePurpose()));
      if (StringUtils.hasText(use.getUseTestId())) {
        sb.append(' ').append(use.getUseTestId());
      }
    } else {
      EnvMetKey key = EnvMetKey.of(use.getUseMetKey());
      sb.append(use.getUseTestId() == null ? "-" : use.getUseTestId()).append(' ')
          .append(key == null ? use.getUseMetKey() : key.getLabel());
    }
    if (StringUtils.hasText(use.getUseMemName())) {
      sb.append(' ').append(use.getUseMemName());
    }
    sb.append(' ').append(use.getUseStartDt() == null ? "-" : use.getUseStartDt().format(MEMO_DT))
        .append(" ~ ")
        .append(use.getUseEndDt() == null ? "진행 중" : use.getUseEndDt().format(MEMO_DT));
    return sb.toString();
  }

  /** 로데이터 외 사용 용도 (chamber-svc 구분값) */
  private String purposeLabel(String purpose) {
    if (purpose == null) {
      return "로데이터 외 사용";
    }
    switch (purpose) {
      case "TEST":
        return "현황판 시험";
      case "PRE":
        return "사전 점검";
      case "DEBUG":
        return "디버깅";
      case "CHECK":
        return "장비 점검";
      case "NORD":
        return "로데이터 연동 없음";
      default:
        return "기타 사용";
    }
  }

  private RawEnvDTO.Table newTable(EnvMetKey key) {
    RawEnvDTO.Table table = new RawEnvDTO.Table();
    table.setMetKey(key.name());
    return table;
  }

  private RawEnvDTO.Row toRow(RawEnv env, boolean rev, boolean editable, String loginId) {
    RawEnvDTO.Row row = new RawEnvDTO.Row();
    row.setEnvSeq(env.getEnvSeq());
    row.setRawSeq(env.getRawSeq());
    row.setMetKey(env.getMetKey());
    row.setRowNo(env.getRowNo());
    row.setTestSDt(env.getTestSDt() == null ? null : env.getTestSDt().format(OUT_DT));
    row.setTestEDt(env.getTestEDt() == null ? null : env.getTestEDt().format(OUT_DT));
    if (env.getMigYn() == 0 && env.getTestSDt() != null && env.getTestEDt() != null) {
      row.setElapsedMin(Duration.between(env.getTestSDt(), env.getTestEDt()).toMinutes());
    }
    row.setZoneSeq(env.getZoneSeq());
    row.setChamberName(env.getChamberName());
    row.setZoneName(env.getZoneName());
    row.setTemp(env.getTemp());
    row.setTempPlus(env.getTempPlus());
    row.setHmdt(env.getHmdt());
    row.setHmdtPlus(env.getHmdtPlus());
    row.setBrmt(env.getBrmt());
    row.setBrmtPlus(env.getBrmtPlus());
    row.setMemId(env.getMemId());
    row.setMemName(env.getMemName());
    row.setAtchFileId(env.getSignUrl());
    row.setSignUrl(resolveImageUrlSafe(env.getSignUrl()));
    row.setMigYn(env.getMigYn());

    boolean inProgress = env.isInProgress();
    boolean ended = env.isEnded();
    // 이관 행(기존 로데이터)은 [수정] 없이 입력칸 + 방법 [저장]으로 고친다 (측정일 포함)
    boolean migrated = env.getMigYn() != 0;
    // 진행 중 행의 값 입력·[종료]·[중단]은 시작한 시험원과 기술책임자만 (2026-11-26)
    boolean mine = canHandle(env, loginId, rev);
    row.setCanEdit(editable && ((inProgress && mine) || migrated));
    row.setCanEnd(editable && inProgress && !migrated && mine);
    row.setCanStop(editable && inProgress && !migrated && mine);
    // 기술책임자 [수정]은 종료된 행만
    row.setCanRevEdit(editable && rev && !migrated && ended);
    // 기술책임자 [삭제]는 진행 중이 아닌 행만 (진행 중 행은 [중단])
    row.setCanDelete(editable && rev && !inProgress);
    return row;
  }

  private EnvMetKey requireKey(String metKey) {
    EnvMetKey key = EnvMetKey.of(metKey);
    if (key == null) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_MET_KEY);
    }
    return key;
  }

  private RawEnv requireAlive(int envSeq) {
    RawEnv env = rawEnvMapper.selectOne(envSeq);
    if (env == null || env.getDelYn() != 0) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_STATE);
    }
    return env;
  }

  private void lockRaw(int rawSeq) {
    if (rawEnvMapper.lockRaw(rawSeq) == null) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_DATA);
    }
  }

  /** 진행 중 행을 다룰 수 있는지: 시작한 시험원(MEM_ID) 본인 또는 기술책임자. MEM_ID 없는 행은 누구나 */
  private boolean canHandle(RawEnv env, String loginId, boolean rev) {
    return rev || !StringUtils.hasText(env.getMemId()) || env.getMemId().equals(loginId);
  }

  private boolean isRev(String loginId) {
    if (!StringUtils.hasText(loginId)) {
      return false;
    }
    Integer revYn = rawEnvMapper.selectRevYn(loginId);
    return revYn != null && revYn == 1;
  }

  private String requireReason(String reason) {
    if (!StringUtils.hasText(reason) || reason.trim().length() > MAX_REASON) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_ENV_REASON);
    }
    return reason.trim();
  }

  /** 입력값 정리: 공백만이면 null, 길이 초과면 거부 */
  private String value(String v) {
    if (!StringUtils.hasText(v)) {
      return null;
    }
    String t = v.trim();
    if (t.length() > MAX_VALUE) {
      throw new IllegalArgumentException(ResponseMessage.CHECK_DATA);
    }
    return t;
  }

  /** 입력이 분 단위로 저장값과 같으면 저장값(초 포함)을, 아니면 입력값을 쓴다 */
  private LocalDateTime sameMinuteOrNew(LocalDateTime input, LocalDateTime saved) {
    if (input != null && saved != null && input.getSecond() == 0 && input.getNano() == 0
        && input.equals(saved.truncatedTo(ChronoUnit.MINUTES))) {
      return saved;
    }
    return input;
  }

  private LocalDateTime parseDateTime(String value) {
    if (!StringUtils.hasText(value)) {
      return null;
    }
    String v = value.trim().replace('T', ' ');
    try {
      return LocalDateTime.parse(v, v.length() > 16 ? IN_DT_SEC : IN_DT_MIN);
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  private String resolveImageUrlSafe(String atchFileId) {
    if (atchFileId == null || atchFileId.trim().isEmpty()) {
      return "";
    }
    try {
      return fileMngService.resolveImageUrl(atchFileId);
    } catch (Exception e) {
      log.warn("resolveImageUrl failed. atchFileId={}", atchFileId, e);
      return "";
    }
  }
}
