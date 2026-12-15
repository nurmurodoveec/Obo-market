package uz.obo.platform.catalog.domain;

import java.util.Map;
import java.util.Optional;
import uz.obo.platform.common.money.Uzs;

/** The prices set by hand for one product in one price tier, per package. */
public record PriceList(Map<SaleUnit, Uzs> prices) {

  public PriceList {
    prices = Map.copyOf(prices);
  }

  public Optional<Uzs> of(SaleUnit unit) {
    return Optional.ofNullable(prices.get(unit));
  }

  public boolean has(SaleUnit unit) {
    return prices.containsKey(unit);
  }
}
