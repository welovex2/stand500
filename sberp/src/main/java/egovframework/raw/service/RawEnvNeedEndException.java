package egovframework.raw.service;

import egovframework.raw.dto.RawEnvDTO;

/**
 * [시작] 거부 중 "종료 일시를 함께 입력하면 기록할 수 있는" 경우. 메시지와 함께 응답 data(NeedEnd)를 싣는다.
 * IllegalArgumentException 이라 기존 처리(롤백·메시지 응답)는 그대로이고, 방법별 insert.do 는 data 만 바꿔 내려준다.
 */
public class RawEnvNeedEndException extends IllegalArgumentException {

  private static final long serialVersionUID = 1L;

  private final RawEnvDTO.NeedEnd data;

  public RawEnvNeedEndException(String message, String maxEndDt) {
    super(message);
    this.data = new RawEnvDTO.NeedEnd(maxEndDt);
  }

  public RawEnvDTO.NeedEnd getData() {
    return data;
  }

  /** 응답 data : 이 예외면 NeedEnd, 아니면 기본값 */
  public static Object dataOr(Exception e, Object defaultData) {
    return e instanceof RawEnvNeedEndException ? ((RawEnvNeedEndException) e).getData() : defaultData;
  }
}
