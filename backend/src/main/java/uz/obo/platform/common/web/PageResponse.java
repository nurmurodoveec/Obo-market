package uz.obo.platform.common.web;

import java.util.List;
import java.util.function.Function;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;

/** A response holding one page of a list. */
public record PageResponse<T>(List<T> items, Pagination pagination) {

  public record Pagination(int page, int limit, long total, long totalPages) {}

  public static <S, T> PageResponse<T> of(
      PageResult<S> result, PageQuery page, Function<? super S, ? extends T> mapper) {
    return new PageResponse<>(
        result.items().stream().<T>map(mapper).toList(),
        new Pagination(page.page(), page.limit(), result.total(), result.totalPages(page.limit())));
  }
}
