package uz.obo.platform.ordering.application;

import java.util.UUID;
import uz.obo.platform.ordering.domain.DeliveryMethod;
import uz.obo.platform.ordering.domain.OrderReceipt;
import uz.obo.platform.ordering.domain.OrderStatus;

/**
 * An order as its buyer sees it right after placing it. This exact shape is also what is remembered
 * for a repeated request, so a retry gets the same answer.
 *
 * @param totalUzs whole so'm as a decimal string
 * @param createdAt UTC with milliseconds
 * @param publicToken lets a guest look the order up again; {@code null} for a customer, who finds
 *     it in their account
 */
public record OrderView(
    UUID id,
    String number,
    String currency,
    String totalUzs,
    DeliveryMethod deliveryMethod,
    OrderStatus status,
    String createdAt,
    String publicToken) {

  static OrderView of(OrderReceipt receipt, String publicToken) {
    return new OrderView(
        receipt.id(),
        receipt.number(),
        "UZS",
        Long.toString(receipt.totalUzs()),
        receipt.deliveryMethod(),
        receipt.status(),
        Quoting.TIMESTAMP.format(receipt.createdAt()),
        publicToken);
  }

  OrderView withPublicToken(String token) {
    return new OrderView(id, number, currency, totalUzs, deliveryMethod, status, createdAt, token);
  }
}
