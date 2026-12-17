package uz.obo.platform.catalog.domain.management;

import java.util.List;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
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
    if (personal.stream().anyMatch(price -> price.leavesNoPiecePrice(packaging))) {
      throw new ApplicationException(
          ErrorCode.OVERRIDE_INCOMPATIBLE,
          "Existing customer prices are incompatible with this package size");
    }
  }

  /**
   * Checks that a package of a product can be given a personal price, and this one. Only the
   * packages a product has a price of its own for can: a type-A product has none by the piece, a
   * type-B product none by the block. And the price must leave a piece worth at least one so'm, as
   * every price list must.
   *
   * @throws ApplicationException {@code UNSUPPORTED_UNIT}; {@code INVALID_MONEY}
   */
  public static void requireAllowed(Packaging packaging, SaleUnit unit, Uzs price) {
    if (!packaging.saleUnits().contains(unit)) {
      throw new ApplicationException(
          ErrorCode.UNSUPPORTED_UNIT, "This product does not support this independent price unit");
    }
    if (new PersonalPrice(unit, price.amount()).leavesNoPiecePrice(packaging)) {
      throw new ApplicationException(
          ErrorCode.INVALID_MONEY, "Derived piece price must remain positive");
    }
  }

  /**
   * Whether a piece worked out from this price would round to nothing. A piece's price is worked
   * out from the package that holds the pieces directly (the block of a type-A product, the box of
   * a type-B one), rounded half up: it is nothing when the price is under half a so'm a piece.
   */
  private boolean leavesNoPiecePrice(Packaging packaging) {
    boolean typeA = packaging.type() == PackType.A;
    SaleUnit holdsThePieces = typeA ? SaleUnit.BLOCK : SaleUnit.BOX;
    int pieces = typeA ? packaging.piecesPerBlock() : packaging.piecesPerBox();
    return unit == holdsThePieces && amount < (pieces + 1L) / 2;
  }
}
