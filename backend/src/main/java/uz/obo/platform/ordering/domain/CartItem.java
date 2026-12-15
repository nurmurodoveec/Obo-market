package uz.obo.platform.ordering.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * A quantity of one package of one product in a cart.
 *
 * @param variantId a stock variant; kept as sent. Variants are not sold yet, so a line that names
 *     one is answered as unavailable.
 */
public record CartItem(UUID productId, UUID variantId, SaleUnit unit, int quantity) {

  private static final Comparator<CartItem> ORDER =
      Comparator.comparing((CartItem item) -> item.productId().toString())
          .thenComparing(item -> item.variantId() == null ? "" : item.variantId().toString())
          .thenComparing(item -> item.unit().name());

  /**
   * The cart in its one canonical form: lines for the same product, variant and package are added
   * up, and lines are put in a fixed order. Two carts with the same content are then equal, however
   * the browser sent them.
   */
  public static List<CartItem> normalize(List<CartItem> items) {
    Map<List<Object>, Long> quantities = new LinkedHashMap<>();
    Map<List<Object>, CartItem> first = new LinkedHashMap<>();
    for (CartItem item : items) {
      List<Object> key = new ArrayList<>();
      key.add(item.productId());
      key.add(item.variantId());
      key.add(item.unit());
      first.putIfAbsent(key, item);
      long total = quantities.merge(key, (long) item.quantity(), Long::sum);
      if (total > Integer.MAX_VALUE) {
        throw new ApplicationException(
            ErrorCode.INVALID_QUANTITY, "The combined quantity exceeds the supported range");
      }
    }
    return first.entrySet().stream()
        .map(entry ->
            new CartItem(
                entry.getValue().productId(),
                entry.getValue().variantId(),
                entry.getValue().unit(),
                quantities.get(entry.getKey()).intValue()))
        .sorted(ORDER)
        .toList();
  }
}
