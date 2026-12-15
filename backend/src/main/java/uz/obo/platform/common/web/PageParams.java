package uz.obo.platform.common.web;

import java.util.regex.Pattern;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;

/**
 * The {@code page} and {@code limit} parameters every list endpoint takes: page 1 and {@value
 * #DEFAULT_PAGE_SIZE} rows unless said otherwise, at most {@value #MAX_PAGE_SIZE} rows a page.
 */
public final class PageParams {

  public static final int DEFAULT_PAGE_SIZE = 24;
  public static final int MAX_PAGE_SIZE = 100;

  /** Deep pages are refused: reading them costs the database more than any reader gains. */
  public static final long MAX_OFFSET = 1_000_000;

  private static final Pattern PAGE = Pattern.compile("[1-9][0-9]{0,6}");
  private static final Pattern PAGE_SIZE = Pattern.compile("[1-9][0-9]{0,2}");

  private PageParams() {}

  /**
   * @throws ApplicationException {@code INVALID_REQUEST} when either parameter is not a plain
   *     positive number within the limits
   */
  public static PageQuery of(QueryParams query) {
    int page = query.get("page").map(value -> number(value, PAGE)).orElse(1);
    int limit = query.get("limit").map(value -> number(value, PAGE_SIZE)).orElse(DEFAULT_PAGE_SIZE);
    PageQuery pageQuery = new PageQuery(page, limit);
    if (limit > MAX_PAGE_SIZE || pageQuery.offset() > MAX_OFFSET) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    return pageQuery;
  }

  private static int number(String value, Pattern form) {
    if (!form.matcher(value).matches()) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    return Integer.parseInt(value);
  }
}
