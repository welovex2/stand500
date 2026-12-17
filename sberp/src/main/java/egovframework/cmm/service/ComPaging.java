package egovframework.cmm.service;

import io.swagger.annotations.ApiModelProperty;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class ComPaging {

	/** 요청으로 받을 수 있는 한 페이지 최대 건수 (화면 건수 선택의 최대값과 같다, 2026-12-18) */
	public static final int MAX_PAGE_UNIT = 1000;

	/** 기본 한 페이지 건수 */
	public static final int DEFAULT_PAGE_UNIT = 20;

	@ApiModelProperty(value="현재페이지 ", example = "1", required = true)
    private int pageIndex = 1;

	@ApiModelProperty(value="한 페이지당 게시되는 게시물 건 수 (최대 " + MAX_PAGE_UNIT + ")", example = "20")
    private int pageUnit = DEFAULT_PAGE_UNIT;

	/**
	 * 요청 바인딩에도 쓰이므로 상한을 둔다. 상한이 없을 때는 pageUnit=100000 한 번으로 시험 21,734건(29MB)이
	 * 나왔다. 1 미만은 기본값, 상한 초과는 {@link #MAX_PAGE_UNIT} 으로 자른다.
	 * 서버 안에서 엑셀처럼 더 크게 조회해야 하면 {@link #exportPageUnit} 을 쓴다.
	 */
	public void setPageUnit(int pageUnit) {
		if (pageUnit < 1) {
			this.pageUnit = DEFAULT_PAGE_UNIT;
		} else {
			this.pageUnit = Math.min(pageUnit, MAX_PAGE_UNIT);
		}
	}

	/**
	 * 서버 내부 전용 (엑셀 내려받기 등) — 상한 없이 지정한다.
	 * JavaBean setter 이름(setXxx)이 아니어야 요청 파라미터로 바인딩되지 않는다. 이름을 바꾸지 말 것.
	 */
	public void exportPageUnit(int pageUnit) {
		this.pageUnit = pageUnit < 1 ? DEFAULT_PAGE_UNIT : pageUnit;
	}

	@ApiModelProperty(value="페이지사이즈 ", example = "10", hidden = true)
    private int pageSize = 10;

	@ApiModelProperty(value="페이징 SQL의 조건절에 사용되는 시작 rownum", example = "1", hidden = true)
    private int firstIndex = 1;

	@ApiModelProperty(value="페이징 SQL의 조건절에 사용되는 마지막 rownum", example = "1", hidden = true)
    private int lastIndex = 1;
    
//	@ApiModelProperty(value="한 페이지당 게시되는 게시물 건 수 ", example = "10", hidden = true)
//    private int recordCountPerPage = 10;
    
	@ApiModelProperty(value="총 게시물 갯수 ", example = "24", hidden = true)
    private int totalCount = 10;
    
}
