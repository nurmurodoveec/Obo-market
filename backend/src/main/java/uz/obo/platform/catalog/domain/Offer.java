package uz.obo.platform.catalog.domain;

import java.util.Comparator;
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

  /**
   * This offer with its packages in the order the shop listed them for the product, which is how
   * the running system lists a signed-in buyer's prices.
   */
  public Offer inOrderOf(List<SaleUnit> listed) {
    return new Offer(
        prices.stream()
            .sorted(Comparator.comparingInt(price -> listed.indexOf(price.unit())))
            .toList(),
        informationalPiecePrice);
  }

  public Optional<Uzs> priceOf(SaleUnit unit) {
    return prices.stream().filter(price -> price.unit() == unit).map(UnitPrice::price).findFirst();
  }
}
