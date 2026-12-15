package uz.obo.platform.common.page;

/**
 * Which page of a list to read.
 *
 * @param page 1-based page number
 * @param limit page size
 */
public record PageQuery(int page, int limit) {

  public PageQuery {
    if (page < 1 || limit < 1) {
      throw new IllegalArgumentException("page and limit start at 1");
    }
  }

  /** Number of rows before this page. */
  public long offset() {
    return (long) (page - 1) * limit;
  }
}
