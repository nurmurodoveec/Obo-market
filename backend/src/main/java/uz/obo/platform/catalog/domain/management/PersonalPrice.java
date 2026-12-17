package uz.obo.platform.catalog.domain.management;

import java.util.List;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * A price agreed with one customer for one package of a product.
 *
 * @param amount whole so'm
 */
public record PersonalPrice(SaleUnit unit, long amount) {

  /**
   * Checks that a product's personal prices survive a change of its packaging. They belong to a
   * pack type and must still leave a piece worth at least one so'm in the new package size. They
   * are the customers' agreements: the administrator removes or changes them knowingly, a change to
   * the product never does it on the side.
   *
   * @param personal every personal price of the product
   * @param storedType the pack type the product has now
   * @param packaging the packaging it is about to get
   * @throws ApplicationException {@code OVERRIDE_INCOMPATIBLE}
   */
  public static void requireStillFit(
      List<PersonalPrice> personal, PackType storedType, Packaging packaging) {
    PackType type = packaging.type();
    if (storedType != type && !personal.isEmpty()) {
      throw new ApplicationException(ErrorCode.OVERRIDE_INCOMPATIBLE);
    }
    SaleUnit holdsThePieces = type == PackType.A ? SaleUnit.BLOCK : SaleUnit.BOX;
    int pieces = type == PackType.A ? packaging.piecesPerBlock() : packaging.piecesPerBox();
    boolean tooCheap =
        personal.stream()
            .anyMatch(
                price -> price.unit() == holdsThePieces && price.amount() < (pieces + 1L) / 2);
    if (tooCheap) {
      throw new ApplicationException(
          ErrorCode.OVERRIDE_INCOMPATIBLE,
          "Existing customer prices are incompatible with this package size");
    }
  }
}
