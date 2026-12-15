package uz.obo.platform.ordering.domain;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * What a buyer is told about an order they placed.
 *
 * @param number the order's reference, {@code OBO-} and 32 hex digits
 * @param totalUzs whole so'm
 */
public record OrderReceipt(
    UUID id,
    String number,
    long totalUzs,
    DeliveryMethod deliveryMethod,
    OrderStatus status,
    Instant createdAt) {

  /** A new order: its reference is derived from its id. */
  public static OrderReceipt placed(
      UUID id, long totalUzs, DeliveryMethod deliveryMethod, Instant createdAt) {
    return new OrderReceipt(id, numberOf(id), totalUzs, deliveryMethod, OrderStatus.NEW, createdAt);
  }

  public static String numberOf(UUID id) {
    return "OBO-" + id.toString().replace("-", "").toUpperCase(Locale.ROOT);
  }
}
