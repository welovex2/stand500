package egovframework.cnf;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.annotation.Resource;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpSession;
import javax.validation.ConstraintViolation;
import javax.validation.Validation;
import javax.validation.Validator;
import javax.validation.ValidatorFactory;
import org.springframework.util.ObjectUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import egovframework.cmm.service.BasicResponse;
import egovframework.cmm.service.ComParam;
import egovframework.cmm.service.Dept;
import egovframework.cmm.service.EgovFileMngService;
import egovframework.cmm.service.FileVO;
import egovframework.cmm.service.LoginVO;
import egovframework.cmm.service.PagingVO;
import egovframework.cmm.service.Pos;
import egovframework.cmm.service.ResponseMessage;
import egovframework.cmm.util.EgovFileMngUtil;
import egovframework.cmm.util.EgovFileScrty;
import egovframework.cmm.util.EgovStringUtil;
import egovframework.cmm.util.EgovUserDetailsHelper;
import egovframework.cmm.util.MinIoFileMngUtil;
import egovframework.cnf.service.MemService;
import egovframework.cnf.service.Member;
import egovframework.rte.fdl.property.EgovPropertyService;
import io.swagger.annotations.Api;
import io.swagger.annotations.ApiOperation;
import io.swagger.annotations.ApiParam;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Api(tags = {"사용자"})
@RestController
@RequestMapping("/cnf/mem")
public class MemController {

  @Resource(name = "MemService")
  private MemService memService;

  @Resource(name = "MinIoFileMngUtil")
  private MinIoFileMngUtil fileUtil;
  
  @Resource(name = "EgovFileMngService")
  private EgovFileMngService fileMngService;
  
  @Resource(name = "propertiesService")
  protected EgovPropertyService propertyService;

  @ApiOperation(value = "사용자 리스트", notes = "검색코드\n15    입사일 \n51    부서명 \n52    재직상태 \n45   권한 \n8  기술책임자 \n53  아이디 \n42    이름 \n44 연락처")
  @GetMapping(value = "/user/list.do")
  public BasicResponse list(@ModelAttribute ComParam param) throws Exception {

    LoginVO user = (LoginVO) EgovUserDetailsHelper.getAuthenticatedUser();
    boolean result = true;
    String msg = "";
    List<Member> list = new ArrayList<Member>();

    Boolean isAuthenticated = EgovUserDetailsHelper.isAuthenticated();
    if (!isAuthenticated) {
      result = false;
      msg = ResponseMessage.UNAUTHORIZED;
      
      BasicResponse res =
          BasicResponse.builder().result(result).message(msg).build();

      return res;
    }
    
    // 페이징
    param.setPageUnit(param.getPageUnit());
    param.setPageSize(propertyService.getInt("pageSize"));

    PagingVO pagingVO = new PagingVO();

    pagingVO.setCurrentPageNo(param.getPageIndex());
    pagingVO.setDisplayRow(param.getPageUnit());
    pagingVO.setDisplayPage(param.getPageSize());

    param.setFirstIndex(pagingVO.getFirstRecordIndex());
    int cnt = memService.selectListCnt(param);

    pagingVO.setTotalCount(cnt);
    pagingVO.setTotalPage(
        (int) Math.ceil(pagingVO.getTotalCount() / (double) pagingVO.getDisplayRow()));
    list = memService.selectList(param);

    if (list == null) {
      result = false;
      msg = ResponseMessage.NO_DATA;
    }

    BasicResponse res =
        BasicResponse.builder().result(result).message(msg).data(list).paging(pagingVO).build();

    return res;
  }

  @ApiOperation(value = "사용자 등록", notes = "수정시, memberSeq 필수")
  @PostMapping(value = "/user/insert.do")
  public BasicResponse insert(
      @RequestPart(value = "file", required = false) final MultipartFile multiRequest,
      @RequestPart(value = "req") Member req) throws Exception {

    LoginVO user = (LoginVO) EgovUserDetailsHelper.getAuthenticatedUser();
    String msg = "";

    // 로그인정보
    req.setInsMemId(user.getId());
    req.setUdtMemId(user.getId());

    // 기본 패스워드 설정
    req.setPassword(EgovFileScrty.encryptPassword(req.getId().concat("300"), req.getId()));

    // 이메일은 @ 앞부분(아이디)만 저장한다. 도메인(@standardbank.co.kr)은 고정.
    req.setEmail(toEmailLocalPart(req.getEmail(), req.getId()));

    ValidatorFactory validatorFactory = Validation.buildDefaultValidatorFactory();
    Validator validator = validatorFactory.getValidator();

    Set<ConstraintViolation<Member>> violations = validator.validate(req);

    for (ConstraintViolation<Member> violation : violations) {
      msg = violation.getMessage();

      BasicResponse res = BasicResponse.builder().result(false).message(msg).build();

      return res;
    }

    boolean result = false;

    FileVO FileResult = null;

    final MultipartFile files = multiRequest;
    String atchFileId = "";
    if (!ObjectUtils.isEmpty(files)) {
      FileResult = fileUtil.parseFile(files, "", 0, "", "member/".concat(req.getId()));
      atchFileId = fileMngService.insertFileInf(FileResult);
      req.setAtchFileId(atchFileId);
    }
    
    try {
      
      // ID 중복체크
      if (StringUtils.isEmpty(req.getMemberSeq()) && memService.checkId(req)) {
        msg = ResponseMessage.DUPLICATE_ID;
      } else {
        result = memService.insert(req);
      }
      
    } catch (Exception e) {
      
      msg = ResponseMessage.RETRY;
      System.out.println(e.toString());
      log.warn(user.getId() + " :: " + e.toString());
      log.warn(req.toString());
      log.warn("");
      
    }
 
    BasicResponse res = BasicResponse.builder().result(result).message(msg).build();

    return res;
  }

  @ApiOperation(value = "사용자 상세보기")
  @GetMapping(value = "/user/{memSeq}/detail.do")
  public BasicResponse detail(@ApiParam(value = "사용자 고유번호", required = true,
      example = "0004") @PathVariable(name = "memSeq") int memSeq) throws Exception {
    boolean result = true;
    String msg = "";
    Member detail = new Member();

    Boolean isAuthenticated = EgovUserDetailsHelper.isAuthenticated();
    if (!isAuthenticated) {
      result = false;
      msg = ResponseMessage.UNAUTHORIZED;
      
      BasicResponse res =
          BasicResponse.builder().result(result).message(msg).build();

      return res;
    }
    
    detail = memService.detail(memSeq);

    if (detail == null) {
      result = false;
      msg = ResponseMessage.NO_DATA;
    }

    BasicResponse res = BasicResponse.builder().result(result).message(msg).data(detail).build();

    return res;
  }

  @ApiOperation(value = "비밀번호 변경", notes = "password : 현재비밀번호, newPassword : 신규비밀번호")
  @PostMapping(value = "/updatePassword.do")
  public BasicResponse updatePassword(@RequestBody LoginVO loginVO, HttpServletRequest request)
      throws Exception {

    boolean result = true;

    // 이 API 는 로그인 없이 열려 있다(초기 비밀번호 변경용). 그래서 바꿀 아이디는 요청값이 아니라 세션으로 정한다.
    // 1) 로그인 상태: 로그인한 본인 2) 초기 비밀번호로 로그인 시도(CHANGEPW) 직후: 그 아이디
    // 예전에는 요청의 id 를 그대로 써서, 로그인 없이 아무 계정의 비밀번호나 바꿀 수 있었다.
    HttpSession session = request.getSession(false);
    LoginVO loginUser = session == null ? null : (LoginVO) session.getAttribute("LoginVO");
    String pendingId = session == null ? null : getPendingPwChangeId(session);

    String targetId;
    boolean initialChange;
    if (loginUser != null && !StringUtils.isEmpty(loginUser.getId())) {
      targetId = loginUser.getId();
      initialChange = false;
    } else if (pendingId != null) {
      targetId = pendingId;
      initialChange = true;
    } else {
      return BasicResponse.builder().result(false).message(ResponseMessage.NO_LOGIN).build();
    }

    if (!StringUtils.isEmpty(loginVO.getId()) && !targetId.equals(loginVO.getId())) {
      log.warn("비밀번호 변경 거부 - 세션 아이디와 요청 아이디 불일치 (session={}, request={})", targetId,
          loginVO.getId());
      return BasicResponse.builder().result(false).message(ResponseMessage.UNAUTHORIZED).build();
    }
    loginVO.setId(targetId);

    // 현재 비밀번호 확인을 건너뛰는 것은 초기 비밀번호 변경일 때만. 로그인 사용자는 현재 비밀번호를 반드시 확인한다.
    if (!initialChange && StringUtils.isEmpty(loginVO.getPassword())) {
      return BasicResponse.builder().result(false).message("현재 비밀번호를 입력해 주세요.").build();
    }

    // 비밀번호 정규식 확인
    String msg = EgovStringUtil.checkPassword(loginVO.getNewPassword(), loginVO.getId());
    if ("".contentEquals(msg)) {

      result = memService.updatePassword(loginVO);

      if (result) {
        session.removeAttribute("LoginVO");
        session.removeAttribute(EgovUserDetailsHelper.SESSION_PW_CHANGE_ID);
        session.removeAttribute(EgovUserDetailsHelper.SESSION_PW_CHANGE_AT);
      } else
        msg = ResponseMessage.NOT_FOUND_PASS;

    } else {
      result = false;
    }

    BasicResponse res = BasicResponse.builder().result(result).message(msg).build();

    return res;
  }

  /** 초기 비밀번호 변경 대기 아이디. 없거나 10분이 지났으면 null (지난 값은 지운다). */
  private String getPendingPwChangeId(HttpSession session) {
    Object id = session.getAttribute(EgovUserDetailsHelper.SESSION_PW_CHANGE_ID);
    Object at = session.getAttribute(EgovUserDetailsHelper.SESSION_PW_CHANGE_AT);
    if (!(id instanceof String) || !(at instanceof Long)) {
      return null;
    }
    if (System.currentTimeMillis() - (Long) at > EgovUserDetailsHelper.PW_CHANGE_TTL_MS) {
      session.removeAttribute(EgovUserDetailsHelper.SESSION_PW_CHANGE_ID);
      session.removeAttribute(EgovUserDetailsHelper.SESSION_PW_CHANGE_AT);
      return null;
    }
    return (String) id;
  }

  @ApiOperation(value = "부서 리스트", notes = "")
  @GetMapping(value = "/dept/list.do")
  public BasicResponse cateList(@ModelAttribute ComParam param) throws Exception {

    LoginVO user = (LoginVO) EgovUserDetailsHelper.getAuthenticatedUser();
    boolean result = true;
    String msg = "";
    List<Dept> list = new ArrayList<Dept>();

    Boolean isAuthenticated = EgovUserDetailsHelper.isAuthenticated();
    if (!isAuthenticated) {
      result = false;
      msg = ResponseMessage.UNAUTHORIZED;
      
      BasicResponse res =
          BasicResponse.builder().result(result).message(msg).build();

      return res;
    }
    
    list = memService.selectDeptList(param);

    if (list == null) {
      result = false;
      msg = ResponseMessage.NO_DATA;
    }

    BasicResponse res = BasicResponse.builder().result(result).message(msg).data(list).build();

    return res;
  }

  @ApiOperation(value = "부서 등록", notes = "수정,삭제시 deftSeq 필수\n삭제시 state='D' 추가")
  @PostMapping(value = "/dept/insert.do")
  public BasicResponse cateInsert(
      @ApiParam(value = "", required = true, example = "") @RequestBody Dept req) throws Exception {

    LoginVO user = (LoginVO) EgovUserDetailsHelper.getAuthenticatedUser();
    String msg = "";


    // 로그인정보
    req.setInsMemId(user.getId());
    req.setUdtMemId(user.getId());


    System.out.println("=-===========");
    System.out.println(req.toString());
    System.out.println("=-===========");

    ValidatorFactory validatorFactory = Validation.buildDefaultValidatorFactory();
    Validator validator = validatorFactory.getValidator();

    Set<ConstraintViolation<Dept>> violations = validator.validate(req);

    for (ConstraintViolation<Dept> violation : violations) {
      msg = violation.getMessage();

      BasicResponse res = BasicResponse.builder().result(false).message(msg).build();

      return res;
    }


    boolean result = false;

    result = memService.insertDept(req);
    BasicResponse res = BasicResponse.builder().result(result).build();

    return res;
  }

  @ApiOperation(value = "직위 리스트", notes = "")
  @GetMapping(value = "/pos/list.do")
  public BasicResponse posList(@ModelAttribute ComParam param) throws Exception {

    LoginVO user = (LoginVO) EgovUserDetailsHelper.getAuthenticatedUser();
    boolean result = true;
    String msg = "";
    List<Pos> list = new ArrayList<Pos>();

    Boolean isAuthenticated = EgovUserDetailsHelper.isAuthenticated();
    if (!isAuthenticated) {
      result = false;
      msg = ResponseMessage.UNAUTHORIZED;
      
      BasicResponse res =
          BasicResponse.builder().result(result).message(msg).build();

      return res;
    }
    
    list = memService.selectPosList(param);

    if (list == null) {
      result = false;
      msg = ResponseMessage.NO_DATA;
    }

    BasicResponse res = BasicResponse.builder().result(result).message(msg).data(list).build();

    return res;
  }

  @ApiOperation(value = "직위 등록", notes = "수정,삭제시 posSeq 필수\n삭제시 state='D' 추가")
  @PostMapping(value = "/pos/insert.do")
  public BasicResponse posInsert(
      @ApiParam(value = "", required = true, example = "") @RequestBody Pos req) throws Exception {

    LoginVO user = (LoginVO) EgovUserDetailsHelper.getAuthenticatedUser();
    String msg = "";

    // 로그인정보
    req.setInsMemId(user.getId());
    req.setUdtMemId(user.getId());

    System.out.println("=-===========");
    System.out.println(req.toString());
    System.out.println("=-===========");

    ValidatorFactory validatorFactory = Validation.buildDefaultValidatorFactory();
    Validator validator = validatorFactory.getValidator();

    Set<ConstraintViolation<Pos>> violations = validator.validate(req);

    for (ConstraintViolation<Pos> violation : violations) {
      msg = violation.getMessage();

      BasicResponse res = BasicResponse.builder().result(false).message(msg).build();

      return res;
    }


    boolean result = false;

    result = memService.insertPos(req);
    BasicResponse res = BasicResponse.builder().result(result).build();

    return res;
  }


  /**
   * 이메일 입력값을 @ 앞부분만 남긴다. 전체 주소가 와도 @ 뒤는 버리고, 비어 있으면 로그인 아이디를 쓴다(기존에는 아이디 = 이메일).
   */
  private static String toEmailLocalPart(String email, String id) {
    String local = email == null ? "" : email.trim();
    int at = local.indexOf('@');
    if (at >= 0) {
      local = local.substring(0, at).trim();
    }
    if (local.isEmpty()) {
      local = id == null ? null : id.trim();
    }
    return local;
  }
}
