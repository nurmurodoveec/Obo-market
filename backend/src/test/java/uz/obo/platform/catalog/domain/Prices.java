package uz.obo.platform.catalog.domain;

import java.util.EnumMap;
import java.util.Map;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;

/** Short ways to write price lists in tests. */
final class Prices {

  private Prices() {}

  static PriceList box(long box) {
    return list(Map.of(SaleUnit.BOX, box));
  }

  static PriceList boxAndBlock(long box, long block) {
    return list(Map.of(SaleUnit.BOX, box, SaleUnit.BLOCK, block));
  }

  static PriceList boxAndPiece(long box, long piece) {
    return list(Map.of(SaleUnit.BOX, box, SaleUnit.PIECE, piece));
  }

  static PriceList list(Map<SaleUnit, Long> amounts) {
    Map<SaleUnit, Uzs> prices = new EnumMap<>(SaleUnit.class);
    amounts.forEach((unit, amount) -> prices.put(unit, Uzs.of(amount)));
    return new PriceList(prices);
  }
}
