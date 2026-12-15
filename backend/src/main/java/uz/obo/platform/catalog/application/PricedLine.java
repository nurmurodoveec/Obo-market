package uz.obo.platform.catalog.application;

import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.PackType;

/**
 * A cart line with the answer to "can this be bought, and for how much".
 *
 * @param product what the line refers to; {@code null} when it is not on sale
 * @param unitPrice {@code null} unless {@link Status#AVAILABLE}
 * @param lineTotal {@code null} unless {@link Status#AVAILABLE}
 */
public record PricedLine(
    CartLine line, Status status, ProductSummary product, Uzs unitPrice, Uzs lineTotal) {

  public enum Status {
    AVAILABLE,
    /** The product does not exist or is not on sale. */
    UNAVAILABLE,
    /** The product is on sale, but not in this package. */
    UNSUPPORTED_UNIT
  }

  /**
   * What an order keeps about a product, so the order still reads right after the product changes.
   */
  public record ProductSummary(
      String sku,
      String nameRu,
      String nameUz,
      PackType packType,
      int piecesPerBox,
      Integer blocksPerBox,
      Integer piecesPerBlock) {}
}
