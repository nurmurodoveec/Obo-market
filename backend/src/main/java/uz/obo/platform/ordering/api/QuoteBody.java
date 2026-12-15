package uz.obo.platform.ordering.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.web.Uuids;
import uz.obo.platform.ordering.domain.CartItem;
import uz.obo.platform.ordering.domain.DeliveryMethod;
import uz.obo.platform.ordering.domain.Fulfillment;

/**
 * The body of a quote request: 1 to 100 cart lines and, once the buyer has filled them in, the
 * fulfillment details.
 */
record QuoteBody(List<ItemBody> items, FulfillmentBody fulfillment) {

  private static final int MAX_ITEMS = 100;
  private static final Pattern UTC_TIMESTAMP =
      Pattern.compile("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d(\\.\\d+)?Z");

  record ItemBody(String productId, String variantId, SaleUnit unit, Integer quantity) {}

  record FulfillmentBody(
      DeliveryMethod deliveryMethod,
      String contactName,
      String contactPhone,
      String carNumber,
      String deliveryAddress,
      String deliveryDetails,
      String note,
      String requestedAt) {}

  List<CartItem> cart() {
    if (items == null || items.isEmpty() || items.size() > MAX_ITEMS) {
      throw invalid();
    }
    return items.stream()
        .map(item -> {
          if (item == null
              || item.unit() == null
              || item.quantity() == null
              || item.quantity() < 1) {
            throw invalid();
          }
          return new CartItem(
              parseId(item.productId()),
              item.variantId() == null ? null : parseId(item.variantId()),
              item.unit(),
              item.quantity());
        })
        .toList();
  }

  Optional<Fulfillment> fulfillmentDetails() {
    if (fulfillment == null) {
      return Optional.empty();
    }
    if (fulfillment.contactPhone() != null && fulfillment.contactPhone().strip().length() > 64) {
      throw invalid();
    }
    Instant requestedAt = null;
    if (fulfillment.requestedAt() != null) {
      if (!UTC_TIMESTAMP.matcher(fulfillment.requestedAt()).matches()) {
        throw invalid();
      }
      requestedAt = Instant.parse(fulfillment.requestedAt());
    }
    return Optional.of(
        Fulfillment.fromInput(
            fulfillment.deliveryMethod(),
            fulfillment.contactName(),
            fulfillment.contactPhone(),
            fulfillment.carNumber(),
            fulfillment.deliveryAddress(),
            fulfillment.deliveryDetails(),
            fulfillment.note(),
            requestedAt));
  }

  private static java.util.UUID parseId(String value) {
    try {
      return Uuids.parse(value);
    } catch (ApplicationException malformed) {
      throw invalid();
    }
  }

  private static ApplicationException invalid() {
    return new ApplicationException(ErrorCode.INVALID_REQUEST, "The checkout request is invalid");
  }
}
