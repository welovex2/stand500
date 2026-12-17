package egovframework.raw.service.impl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import egovframework.cmm.service.ResponseMessage;
import egovframework.raw.service.RawMapper;

/**
 * 로데이터 잠금 검사 — testSeq·rawSeq 를 섞어 보내 잠긴 로데이터를 고치는 우회를 막는지.
 * <ul>
 * <li>시험 10 (수정 가능) → 로데이터 100</li>
 * <li>시험 11 (시험 10 의 재발행, 수정 가능) → 원본 로데이터 100</li>
 * <li>시험 20 (프로젝트완료, 잠김) → 로데이터 200</li>
 * <li>시험 30 (프로젝트완료, 잠김) → 로데이터 300, 시험 31 (시험 30 의 재발행, 수정 가능) → 원본 로데이터 300</li>
 * </ul>
 */
public class RawSupportTest {

  private RawSupport support;

  /** selectLockedSharedTestSeqs 호출 기록 (rawSeq, testSeq) */
  private final List<String> sharedLookups = new ArrayList<String>();

  private boolean failSharedLookup;

  @Before
  public void setUp() {
    final Map<Integer, Integer> rawByTest = new HashMap<Integer, Integer>();
    rawByTest.put(10, 100);
    rawByTest.put(11, 100);
    rawByTest.put(20, 200);
    rawByTest.put(30, 300);
    rawByTest.put(31, 300);

    final Map<Integer, Integer> testByRaw = new HashMap<Integer, Integer>();
    testByRaw.put(100, 10);
    testByRaw.put(200, 20);
    testByRaw.put(300, 30);

    final Map<Integer, Integer> editYnByTest = new HashMap<Integer, Integer>();
    editYnByTest.put(10, 1);
    editYnByTest.put(11, 1);
    editYnByTest.put(20, 0);
    editYnByTest.put(30, 0);
    editYnByTest.put(31, 1);

    RawMapper mapper = (RawMapper) Proxy.newProxyInstance(RawMapper.class.getClassLoader(),
        new Class<?>[] {RawMapper.class}, (proxy, method, args) -> {
          int key = (Integer) args[0];
          switch (method.getName()) {
            case "selectRawSeqByTestSeq":
              return rawByTest.containsKey(key) ? rawByTest.get(key) : 0;
            case "selectTestSeqByRawSeq":
              return testByRaw.containsKey(key) ? testByRaw.get(key) : 0;
            case "selectEditYn":
              return editYnByTest.containsKey(key) ? editYnByTest.get(key) : 1;
            case "selectLockedSharedTestSeqs":
              sharedLookups.add(key + "," + args[1]);
              if (failSharedLookup) {
                throw new IllegalStateException("DB 오류");
              }
              return key == 300 && (Integer) args[1] != 30 ? Arrays.asList(30)
                  : Collections.<Integer>emptyList();
            default:
              throw new UnsupportedOperationException(method.getName());
          }
        });

    support = new RawSupport();
    support.rawMapper = mapper;
  }

  @Test
  public void 같은_로데이터면_일치() {
    assertTrue(support.isSameRaw(10, 100));
    assertTrue(support.isSameRaw(20, 200));
  }

  @Test
  public void 재발행_시험은_원본_로데이터와_일치() {
    assertTrue(support.isSameRaw(11, 100));
  }

  @Test
  public void 한쪽이_없으면_비교하지_않음() {
    assertTrue(support.isSameRaw(0, 200));
    assertTrue(support.isSameRaw(10, 0));
  }

  @Test
  public void 수정가능_시험과_잠긴_로데이터를_섞으면_수정불가() {
    assertFalse(support.isSameRaw(10, 200));
    assertFalse(support.isRawEditable(10, 200));
    assertThrows(10, 200, ResponseMessage.CHECK_RAW_MISMATCH);
  }

  @Test
  public void testSeq_없이_잠긴_로데이터만_보내도_수정불가() {
    assertFalse(support.isRawEditable(0, 200));
    assertThrows(0, 200, ResponseMessage.CHECK_RAW_EDIT);
  }

  @Test
  public void 음수_seq_는_거부() {
    // testSeq=-1 이면 비교와 잠금 검사(seq > 0)를 모두 건너뛰어 잠긴 로데이터를 고칠 수 있었다
    assertFalse(support.isSameRaw(-1, 200));
    assertFalse(support.isRawEditable(-1, 200));
    assertFalse(support.isRawEditable(10, -1));
  }

  @Test
  public void 잠긴_시험은_수정불가() {
    assertFalse(support.isRawEditable(20, 200));
    assertThrows(20, 200, ResponseMessage.CHECK_RAW_EDIT);
  }

  @Test
  public void 정상_수정은_통과() {
    assertTrue(support.isRawEditable(10, 100));
    assertTrue(support.isRawEditable(11, 100));
    assertTrue(support.isRawEditable(10, 0)); // 로데이터 신규 등록
    support.assertRawEditable(10, 100);
  }

  @Test
  public void 잠긴_원본의_로데이터를_재발행으로_저장하면_막지_않고_감사조회() {
    // 잠금은 시험별로 둔다(2026-12-17 결정). 저장은 통과하고 잠긴 공유 시험을 조회해 로그만 남긴다
    assertTrue(support.isRawEditable(31, 300));
    support.assertRawEditable(31, 300);
    assertEquals(Arrays.asList("300,31"), sharedLookups);
  }

  @Test
  public void testSeq_없이_저장하면_원본_시험_기준으로_감사조회() {
    support.logSharedLockedEdit(0, 100);
    assertEquals(Arrays.asList("100,10"), sharedLookups);
  }

  @Test
  public void 감사조회가_실패해도_저장은_계속() {
    failSharedLookup = true;
    support.assertRawEditable(31, 300);
    assertEquals(1, sharedLookups.size());
  }

  @Test
  public void 신규_로데이터는_감사조회_안함() {
    support.logSharedLockedEdit(10, 0);
    assertTrue(sharedLookups.isEmpty());
  }

  private void assertThrows(int testSeq, int rawSeq, String expectedMessage) {
    try {
      support.assertRawEditable(testSeq, rawSeq);
      fail("저장이 막혀야 한다: testSeq=" + testSeq + ", rawSeq=" + rawSeq);
    } catch (IllegalArgumentException e) {
      assertEquals(expectedMessage, e.getMessage());
    }
  }
}
