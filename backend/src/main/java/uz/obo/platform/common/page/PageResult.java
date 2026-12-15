package uz.obo.platform.common.page;

import java.util.List;
import java.util.function.Function;

/**
 * One page of a list.
 *
 * @param items rows of the requested page
 * @param total rows in the whole list
 */
public record PageResult<T>(List<T> items, long total) {

  public PageResult {
    items = List.copyOf(items);
  }

  public long totalPages(int limit) {
    return (total + limit - 1) / limit;
  }

  public <R> PageResult<R> map(Function<? super T, ? extends R> mapper) {
    return new PageResult<>(items.stream().<R>map(mapper).toList(), total);
  }
}
