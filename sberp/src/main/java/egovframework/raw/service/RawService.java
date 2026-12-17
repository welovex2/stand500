package egovframework.raw.service;

import java.util.List;
import egovframework.cmm.service.ComParam;
import egovframework.cmm.service.HisDTO;
import egovframework.cmm.service.SbkInfoVO;
import egovframework.raw.dto.CeDTO;
import egovframework.raw.dto.ClkDTO;
import egovframework.raw.dto.CsDTO;
import egovframework.raw.dto.DpDTO;
import egovframework.raw.dto.EftDTO;
import egovframework.raw.dto.EsdDTO;
import egovframework.raw.dto.FileRawDTO;
import egovframework.raw.dto.ImgDTO;
import egovframework.raw.dto.InfoDTO;
import egovframework.raw.dto.MfDTO;
import egovframework.raw.dto.RawSearchDTO;
import egovframework.raw.dto.ReDTO;
import egovframework.raw.dto.ReportDTO;
import egovframework.raw.dto.RsDTO;
import egovframework.raw.dto.SurgeDTO;
import egovframework.raw.dto.TelDTO;
import egovframework.raw.dto.VdipDTO;
import egovframework.tst.service.Test;

public interface RawService {

  boolean insert(RawData req);

  boolean update(RawData req);

  CeDTO ceDetail(int rawSeq);

  boolean insertCe(CeDTO req);

  ReDTO reDetail(int rawSeq);

  boolean insertRe(ReDTO req);

  boolean insertEsd(EsdDTO req);

  EsdDTO esdDetail(int rawSeq) throws Exception;

  int getTestSeq(String testId);

  RawData detail(RawSearchDTO req) throws Exception;

  RawData basicDetail(RawSearchDTO req) throws Exception;

  /** 로데이터 수정여부 (1=수정가능, 0=불가) */
  int selectEditYn(int testSeq);

  /** 로데이터 기준 수정 가능 여부 (1 가능, 0 잠김). 연결된 시험의 selectEditYn, 시험이 없으면 1 */
  int selectEditYnByRawSeq(int rawSeq);

  /** 요청의 testSeq·rawSeq 가 같은 로데이터인지 (재발행 포함). 둘 중 하나가 0 이면 true */
  boolean isSameRaw(int testSeq, int rawSeq);

  /** 로데이터 수정 가능 여부. testSeq 우선, 없으면 rawSeq 의 시험. testSeq·rawSeq 가 어긋나면 false */
  boolean isRawEditable(int testSeq, int rawSeq);

  /** 저장 검사 통과 후, 잠긴 다른 시험(원본·재발행)과 같이 쓰는 로데이터면 감사 로그만 남긴다 */
  void logSharedLockedEdit(int testSeq, int rawSeq);

  /** TEST_SEQ → 원본 RAW_SEQ (재발행 포함) */
  int selectRawSeqByTestSeq(int testSeq);

  RsDTO rsDetail(int rawSeq);

  boolean insertRs(RsDTO req);

  EftDTO eftDetail(int rawSeq);

  boolean insertEft(EftDTO req);

  List<RawTchn> tchnList(int rawSeq);

  List<RawSpec> specList(int rawSeq);

  List<RawAsstn> asstnList(int rawSeq);

  List<RawSys> sysList(int rawSeq);

  List<RawCable> cableList(int rawSeq);

  List<RawMet> methodList(int rawSeq);

  List<RawMac> macList(String machineType, int rawSeq);

  List<RawMac> emptyMacList(String machineType, int rawSeq);

  List<MethodEsdSub> esdSubList(int esdSeq);

  // List<MethodCtiSub> ctiSubList(int ctiSeq);

  SurgeDTO surgeDetail(int rawSeq);

  boolean insertSurge(SurgeDTO req);

  CsDTO csDetail(int rawSeq);

  boolean insertCs(CsDTO req);

  MfDTO mfDetail(int rawSeq);

  boolean insertMf(MfDTO req);

  InfoDTO info(int testSeq);

  VdipDTO vdipDetail(int rawSeq);

  boolean insertVdip(VdipDTO req);

  // CtiDTO ctiDetail(int rawSeq);
  //
  // boolean insertCti(CtiDTO req);

  ClkDTO clkDetail(int rawSeq);

  boolean insertClk(ClkDTO req);

  DpDTO dpDetail(int rawSeq);

  boolean insertDp(DpDTO req);

  TelDTO telDetail(int rawSeq);

  boolean insertTel(TelDTO req);

  ImgDTO imgDetail(ImgDTO req) throws Exception;

  List<ImgDTO> imgList(int rawSeq);

  boolean insertImg(ImgDTO req);

  List<HisDTO> hisList(String rawSeq);

  ReportDTO report(int rawSeq) throws Exception;

  boolean insertFile(FileRaw req);

  int fileRawListCnt(int testSeq, ComParam param);

  List<FileRawDTO> fileRawList(int testSeq, ComParam param);

  List<Test> reportDetail(int testSeq);

  RawData labelDetail(RawSearchDTO req);

  SbkInfoVO findByNcFolderPath(int testSeq);
}
