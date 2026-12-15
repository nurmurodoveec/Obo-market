package uz.obo.platform.ordering.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * An order as it is stored, for showing it back to its buyer. Nothing here is validated again: the
 * record shows what was agreed at the time, whatever today's rules are.
 *
 * @param currentRevision an order that staff corrected has more than one; {@code lines} are those
 *     of the current one
 * @param inventoryWorkflow {@code LEGACY} or {@code V5}
 */
public record OrderRecord(
    OrderReceipt receipt,
    OrderOrigin origin,
    int currentRevision,
    String inventoryWorkflow,
    Delivery delivery,
    List<Line> lines) {

  public OrderRecord {
    lines = List.copyOf(lines);
  }

  /** An order in a list: enough to recognise it. */
  public record Summary(OrderReceipt receipt, OrderOrigin origin) {}

  /** How and to whom the order goes, as given at checkout. */
  public record Delivery(
      String contactName,
      String contactPhone,
      String carNumber,
      String deliveryAddress,
      String deliveryDetails,
      String note,
      Instant requestedAt) {}

  /**
   * One line, with the product as it was when the order was placed.
   *
   * @param fulfilledQuantity how much of it staff have handed over so far
   * @param fulfillmentSource {@code STORE}, {@code WAREHOUSE} or {@code BOTH}; {@code null} until
   *     staff decide
   * @param variant the stock variant that was ordered; {@code null} for an ordinary product
   */
  public record Line(
      UUID productId,
      String sku,
      String nameRu,
      String nameUz,
      String nameEn,
      String nameUzc,
      PackType packType,
      int piecesPerBox,
      Integer blocksPerBox,
      Integer piecesPerBlock,
      SaleUnit unit,
      int quantity,
      long unitPriceUzs,
      long lineTotalUzs,
      int fulfilledQuantity,
      String fulfillmentSource,
      Variant variant) {}

  public record Variant(
      UUID id, String kind, String nameRu, String nameUz, String nameUzc, String nameEn) {}
}
