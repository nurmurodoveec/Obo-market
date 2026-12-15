package uz.obo.platform.ordering.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import java.util.UUID;
import uz.obo.platform.catalog.application.PricedLine;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.ordering.domain.DeliveryMethod;
import uz.obo.platform.ordering.domain.Fulfillment;

/**
 * A priced cart. This exact shape is what the API returns and what is stored with a quote, so an
 * order is created from precisely what the buyer was shown.
 *
 * @param totalUzs the sum of the available lines; {@code "0"} when there are none
 * @param canSubmit whether the quote can become an order: every line available and the fulfillment
 *     details given
 * @param quoteToken the one-time token for submitting; {@code null} unless {@code canSubmit}
 * @param expiresAt when the token stops working; {@code null} unless {@code canSubmit}
 */
public record CheckoutQuote(
    List<Item> items,
    String currency,
    String totalUzs,
    boolean canSubmit,
    String quoteToken,
    String expiresAt,
    FulfillmentView fulfillment) {

  /** Product details and prices are {@code null} unless the status says they are known. */
  public record Item(
      UUID productId,
      SaleUnit unit,
      int quantity,
      @JsonInclude(JsonInclude.Include.NON_NULL) UUID variantId,
      PricedLine.Status status,
      String sku,
      String nameRu,
      String nameUz,
      PackType packType,
      Integer piecesPerBox,
      Integer blocksPerBox,
      Integer piecesPerBlock,
      String unitPriceUzs,
      String lineTotalUzs) {}

  public record FulfillmentView(
      DeliveryMethod deliveryMethod,
      String contactName,
      String contactPhone,
      String carNumber,
      String deliveryAddress,
      String deliveryDetails,
      String note,
      @JsonInclude(JsonInclude.Include.NON_NULL) String requestedAt) {

    static FulfillmentView from(Fulfillment fulfillment) {
      return new FulfillmentView(
          fulfillment.deliveryMethod(),
          fulfillment.contactName(),
          fulfillment.contactPhone(),
          fulfillment.carNumber(),
          fulfillment.deliveryAddress(),
          fulfillment.deliveryDetails(),
          fulfillment.note(),
          fulfillment.requestedAt() == null ? null : fulfillment.requestedAt().toString());
    }

    /** The validated fulfillment these details describe. */
    Fulfillment toFulfillment() {
      return Fulfillment.fromInput(
          deliveryMethod,
          contactName,
          contactPhone,
          carNumber,
          deliveryAddress,
          deliveryDetails,
          note,
          requestedAt == null ? null : java.time.Instant.parse(requestedAt));
    }
  }

  CheckoutQuote submittableWith(String token, String expiry) {
    return new CheckoutQuote(items, currency, totalUzs, canSubmit, token, expiry, fulfillment);
  }
}
