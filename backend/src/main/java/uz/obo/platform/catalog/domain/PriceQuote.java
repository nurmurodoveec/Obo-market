package uz.obo.platform.catalog.domain;

import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;

/** The cost of a quantity of one package of one product. */
public record PriceQuote(SaleUnit unit, int quantity, Uzs unitPrice, Uzs lineTotal) {

  /**
   * @param quantity number of packages; must fit the database's {@code integer} order quantity
   */
  public static PriceQuote of(Offer offer, SaleUnit unit, long quantity) {
    Uzs unitPrice =
        offer.priceOf(unit).orElseThrow(() -> new ApplicationException(ErrorCode.UNSUPPORTED_UNIT));
    if (quantity < 1 || quantity > Integer.MAX_VALUE) {
      throw new ApplicationException(ErrorCode.INVALID_QUANTITY);
    }
    return new PriceQuote(unit, (int) quantity, unitPrice, unitPrice.times((int) quantity));
  }
}
