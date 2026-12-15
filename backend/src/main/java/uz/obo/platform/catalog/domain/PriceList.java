package uz.obo.platform.catalog.domain;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;

/** The prices set by hand for one product in one price tier, per package. */
public record PriceList(Map<SaleUnit, Uzs> prices) {

  public PriceList {
    prices = Map.copyOf(prices);
  }

  public Optional<Uzs> of(SaleUnit unit) {
    return Optional.ofNullable(prices.get(unit));
  }

  /** This list with every price that {@code personal} sets replaced by it. */
  public PriceList overlaidWith(PriceList personal) {
    Map<SaleUnit, Uzs> merged = new EnumMap<>(SaleUnit.class);
    merged.putAll(prices);
    merged.putAll(personal.prices);
    return new PriceList(merged);
  }

  public boolean has(SaleUnit unit) {
    return prices.containsKey(unit);
  }
}
