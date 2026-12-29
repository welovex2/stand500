package egovframework.raw.service;

import java.time.LocalDate;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import egovframework.cmm.service.ComParam;
import egovframework.cmm.service.HisDTO;
import egovframework.cmm.service.SbkInfoVO;
import egovframework.raw.dto.FileRawDTO;
import egovframework.raw.dto.InfoDTO;
import egovframework.raw.dto.RawSearchDTO;
import egovframework.raw.dto.ReportDTO;
import egovframework.rte.psl.dataaccess.mapper.Mapper;
import egovframework.tst.service.Test;

@Mapper("RawMapper")
public interface RawMapper {

  public String getSbkId(int testSeq);

  public boolean insert(RawData req);

  public void insertSpec(@Param("rawSeq") int rawSeq,
      @Param("rawSpecList") List<RawSpec> rawSpecList);

  public void updateSpec(@Param("rawSeq") int rawSeq,
      @Param("rawSpecList") List<RawSpec> rawSpecList);

  public void deleteSpec(@Param("rawSeq") int rawSeq,
      @Param("rawSpecList") List<RawSpec> rawSpecList);

  public void insertTchn(@Param("rawSeq") int rawSeq,
      @Param("rawTchnList") List<RawTchn> rawTchnList);

  public void updateTchn(@Param("rawSeq") int rawSeq,
      @Param("rawTchnList") List<RawTchn> rawTchnList);

  public void deleteTchn(@Param("rawSeq") int rawSeq,
      @Param("rawTchnList") List<RawTchn> rawTchnList);

  public void insertAsstn(@Param("rawSeq") int rawSeq,
      @Param("rawAsstnList") List<RawAsstn> rawAsstnList);

  public void updateAsstn(@Param("rawSeq") int rawSeq,
      @Param("rawAsstnList") List<RawAsstn> rawAsstnList);

  public void deleteAsstn(@Param("rawSeq") int rawSeq,
      @Param("rawAsstnList") List<RawAsstn> rawAsstnList);

  public void insertSys(@Param("rawSeq") int rawSeq, @Param("rawSysList") List<RawSys> rawSysList);

  public void updateSys(@Param("rawSeq") int rawSeq, @Param("rawSysList") List<RawSys> rawSysList);

  public void deleteSys(@Param("rawSeq") int rawSeq, @Param("rawSysList") List<RawSys> rawSysList);

  public void insertCable(@Param("rawSeq") int rawSeq,
      @Param("rawCableList") List<RawCable> rawCableList);

  public void updateCable(@Param("rawSeq") int rawSeq,
      @Param("rawCableList") List<RawCable> rawCableList);

  public void deleteCable(@Param("rawSeq") int rawSeq,
      @Param("rawCableList") List<RawCable> rawCableList);

  public boolean update(RawData req);

  public int getTestSeq(String testId);

  public RawData detail(RawSearchDTO req);

  /** 로데이터 수정여부 (1=수정가능, 0=불가) */
  public int selectEditYn(int testSeq);

  /** RAW_SEQ → 원본 TEST_SEQ (testSeq 미전달 시 editYn 조회용) */
  int selectTestSeqByRawSeq(@Param("rawSeq") int rawSeq);

  /** 로데이터를 같이 쓰는 시험(원본·재발행) 중 testSeq 를 뺀 잠긴 시험 번호 (감사 로그용) */
  List<Integer> selectLockedSharedTestSeqs(@Param("rawSeq") int rawSeq, @Param("testSeq") int testSeq);

  /** TEST_SEQ → 원본 RAW_SEQ (재발행 포함, 기본정보 detail 조인과 동일). 로데이터 없으면 0, 시험이 없으면 null */
  Integer selectRawSeqByTestSeq(@Param("testSeq") int testSeq);

  /** RAW_TB 시험시작일(startDt)·시험종료일(endDt) */
  RawTestDtRange selectTestDtByRawSeq(@Param("rawSeq") int rawSeq);

  public List<RawTchn> tchnList(int rawSeq);

  public List<RawSpec> specList(int rawSeq);

  public List<RawAsstn> asstnList(int rawSeq);

  public List<RawSys> sysList(int rawSeq);

  public List<RawCable> cableList(int rawSeq);

  public void insertMethod(@Param("rawSeq") int rawSeq,
      @Param("methodList") List<RawMet> methodList);

  public List<RawMet> methodList(int rawSeq);

  public InfoDTO info(int rawSeq);

  public List<HisDTO> hisList(String rawSeq);

  ReportDTO report(int rawSeq);

  public boolean insertFile(FileRaw req);

  int fileRawListCnt(@Param("testSeq") int testSeq, @Param("comParam") ComParam param);

  List<FileRawDTO> fileRawList(@Param("testSeq") int testSeq, @Param("comParam") ComParam param);

  public void updateReport(RawData req);

  public List<Test> reportDetail(int rawSeq);

  public RawData labelDetail(RawSearchDTO req);

  public SbkInfoVO findByNcFolderPath(int testSeq);
  List<LocalDate> selectAllMsrmnDates(@Param("rawSeq") int rawSeq);

  /** 시험(TEST_SEQ)의 성적서 발급일 — 본시험·재발행 각각 */
  LocalDate selectReportDt(@Param("testSeq") int testSeq);

  void updateTestDtRange(@Param("rawSeq") int rawSeq, @Param("startDt") LocalDate startDt,
      @Param("endDt") LocalDate endDt);
}
