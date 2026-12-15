package uz.obo.platform.catalog.domain;

import java.util.List;
import java.util.Optional;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * What a buyer sees for one product: the packages on sale with their prices, and the price of a
 * single piece for comparison.
 */
public record Offer(List<UnitPrice> prices, Uzs informationalPiecePrice) {

  public Offer {
    prices = List.copyOf(prices);
  }

  /**
   * @param allowedUnits the packages the shop sells this product in
   * @param prices the price list of the buyer's tier
   */
  public static Offer of(Packaging packaging, List<SaleUnit> allowedUnits, PriceList prices) {
    List<UnitPrice> unitPrices =
        packaging.saleUnits().stream()
            .filter(allowedUnits::contains)
            .map(unit -> new UnitPrice(unit, PricingRules.unitPrice(packaging, prices, unit)))
            .toList();
    return new Offer(unitPrices, PricingRules.informationalPiecePrice(packaging, prices));
  }

  public Optional<Uzs> priceOf(SaleUnit unit) {
    return prices.stream().filter(price -> price.unit() == unit).map(UnitPrice::price).findFirst();
  }
}
