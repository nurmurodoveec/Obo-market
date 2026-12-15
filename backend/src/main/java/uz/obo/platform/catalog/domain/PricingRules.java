package uz.obo.platform.catalog.domain;

import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * How a price list turns into the price of a package.
 *
 * <ul>
 *   <li>Box and block prices are always set by hand.
 *   <li>A piece of a type-B product costs its own price when one is set; otherwise the box price
 *       divided by the pieces in a box, rounded half up.
 *   <li>Type-A products are not sold by the piece. Their piece price is shown for information only:
 *       the block price divided by the pieces in a block, rounded half up.
 * </ul>
 */
public final class PricingRules {

  private PricingRules() {}

  /** The price of one {@code unit}. */
  public static Uzs unitPrice(Packaging packaging, PriceList prices, SaleUnit unit) {
    if (!packaging.saleUnits().contains(unit)) {
      throw new ApplicationException(ErrorCode.UNSUPPORTED_UNIT);
    }
    requirePricesOnlyForSaleUnits(packaging, prices);
    if (unit == SaleUnit.PIECE && !prices.has(SaleUnit.PIECE)) {
      return required(prices, SaleUnit.BOX).dividedHalfUp(packaging.piecesPerBox());
    }
    return required(prices, unit);
  }

  /** The price of a single piece, shown next to the package prices. */
  public static Uzs informationalPiecePrice(Packaging packaging, PriceList prices) {
    return switch (packaging.type()) {
      case A -> {
        requirePricesOnlyForSaleUnits(packaging, prices);
        yield required(prices, SaleUnit.BLOCK).dividedHalfUp(packaging.piecesPerBlock());
      }
      case B -> unitPrice(packaging, prices, SaleUnit.PIECE);
    };
  }

  private static Uzs required(PriceList prices, SaleUnit unit) {
    return prices.of(unit).orElseThrow(() -> new ApplicationException(ErrorCode.MISSING_PRICE));
  }

  private static void requirePricesOnlyForSaleUnits(Packaging packaging, PriceList prices) {
    if (!packaging.saleUnits().containsAll(prices.prices().keySet())) {
      throw new ApplicationException(ErrorCode.UNSUPPORTED_UNIT);
    }
  }
}
