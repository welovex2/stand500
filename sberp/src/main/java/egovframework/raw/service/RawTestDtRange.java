package egovframework.raw.service;

import java.time.LocalDate;

import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

/** 로데이터 시험 기간 (startDt : 시작일, endDt : 종료일). 값이 없으면 null */
@Getter
@Setter
@ToString
public class RawTestDtRange {
  private LocalDate startDt;
  private LocalDate endDt;
}
