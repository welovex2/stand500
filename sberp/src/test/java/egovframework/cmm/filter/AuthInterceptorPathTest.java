package egovframework.cmm.filter;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/** 공개 이미지(로그인 없이 허용) 경로 판정 */
public class AuthInterceptorPathTest {

  @Test
  public void 성적서_이미지_경로는_공개() {
    assertTrue(AuthInterceptor.isPublicImagePath("/file/getImage.do"));
    assertTrue(AuthInterceptor.isPublicImagePath("/file/reportImage.do"));
    assertTrue(AuthInterceptor.isPublicImagePath("/report/common/style.css"));
  }

  @Test
  public void 다른_API_끝에_이름만_붙인_경로는_공개가_아님() {
    // 예전 판정: endsWith("getImage.do") — /sys/stb/list.do;getImage.do 로 로그인 우회가 됐다
    assertFalse(AuthInterceptor.isPublicImagePath("/sys/stb/list.dogetImage.do"));
    assertFalse(AuthInterceptor.isPublicImagePath("/sys/stb/list.do"));
    assertFalse(AuthInterceptor.isPublicImagePath("/getImage.do"));
    assertFalse(AuthInterceptor.isPublicImagePath(null));
  }
}
