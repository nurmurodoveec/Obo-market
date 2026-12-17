package uz.obo.platform.catalog.domain.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.catalog.domain.PricingRules;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

class ProductDraftTest {

  private static final Packaging TYPE_A = new Packaging(PackType.A, 720, 12, 60);
  private static final Packaging TYPE_B = new Packaging(PackType.B, 60, null, null);

  @Test
  void aTypeAProductPricesItsBoxAndItsBlockAndNothingElse() {
    assertThatCode(() -> draft(TYPE_A, prices(190_000, 16_000L, null), null))
        .doesNotThrowAnyException();
    assertInvalid(TYPE_A, prices(190_000, null, null), null);
    assertInvalid(TYPE_A, prices(190_000, 16_000L, 300L), null);
    assertInvalid(TYPE_A, new PriceList(Map.of(SaleUnit.BLOCK, Uzs.of(16_000))), null);
  }

  @Test
  void aTypeBProductPricesItsBoxAndMayPriceItsPiece() {
    assertThatCode(() -> draft(TYPE_B, prices(16_000, null, null), null))
        .doesNotThrowAnyException();
    assertThatCode(() -> draft(TYPE_B, prices(16_000, null, 300L), null))
        .doesNotThrowAnyException();
    assertInvalid(TYPE_B, prices(16_000, 1_600L, null), null);
    assertInvalid(TYPE_B, new PriceList(Map.of(SaleUnit.PIECE, Uzs.of(300))), null);
  }

  @Test
  void bothPriceListsAreHeldToTheSameRules() {
    PriceList valid = prices(190_000, 16_000L, null);
    PriceList invalid = prices(190_000, null, null);

    assertThatThrownBy(() -> draft(TYPE_A, valid, invalid, null))
        .isInstanceOf(ApplicationException.class);
    assertThatThrownBy(() -> draft(TYPE_A, invalid, valid, null))
        .isInstanceOf(ApplicationException.class);
  }

  @Test
  void aPieceMustBeWorthAtLeastOneSomAfterRoundingHalfUp() {
    // 60 pieces: 30 so'm is half a so'm a piece and rounds up to one; 29 rounds down to nothing
    assertThatCode(() -> draft(TYPE_A, prices(1, 30L, null), null)).doesNotThrowAnyException();
    assertInvalid(TYPE_A, prices(190_000, 29L, null), null);
    assertThatCode(() -> draft(TYPE_B, prices(30, null, null), null)).doesNotThrowAnyException();
    assertInvalid(TYPE_B, prices(29, null, null), null);
    // the box of a type-B product is held to it even when the piece has a price of its own
    assertInvalid(TYPE_B, prices(29, null, 1L), null);
    // an odd number of pieces: 59 needs 30, since 29.5 would not do
    Packaging odd = new Packaging(PackType.B, 59, null, null);
    assertThatCode(() -> draft(odd, prices(30, null, null), null)).doesNotThrowAnyException();
    assertInvalid(odd, prices(29, null, null), null);
  }

  @Test
  void theLargestAmountIsAPriceLikeAnyOther() {
    assertThatCode(() -> draft(TYPE_B, prices(Long.MAX_VALUE, null, null), null))
        .doesNotThrowAnyException();
    assertThatCode(() -> draft(TYPE_A, prices(Long.MAX_VALUE, Long.MAX_VALUE, null), null))
        .doesNotThrowAnyException();
  }

  @Test
  void everyDraftItAcceptsCanBePricedForABuyer() {
    for (int pieces = 1; pieces <= 240; pieces++) {
      Packaging typeB = new Packaging(PackType.B, pieces, null, null);
      Packaging typeA = new Packaging(PackType.A, pieces * 3, 3, pieces);
      long smallest = (pieces + 1L) / 2;
      PriceList box = prices(smallest, null, null);
      PriceList boxAndBlock = prices(1, smallest, null);

      draft(typeB, box, null);
      draft(typeA, boxAndBlock, null);

      assertThat(PricingRules.informationalPiecePrice(typeB, box).amount()).isEqualTo(1);
      assertThat(PricingRules.informationalPiecePrice(typeA, boxAndBlock).amount()).isEqualTo(1);
      if (smallest > 1) {
        assertInvalid(typeB, prices(smallest - 1, null, null), null);
        assertInvalid(typeA, prices(1, smallest - 1, null), null);
      }
    }
  }

  @Test
  void theChosenPackagesBelongToThePackTypeAndAreNotRepeated() {
    PriceList a = prices(190_000, 16_000L, null);
    PriceList b = prices(16_000, null, null);

    assertThat(draft(TYPE_A, a, List.of(SaleUnit.BLOCK)).allowedUnits())
        .contains(List.of(SaleUnit.BLOCK));
    assertThat(draft(TYPE_B, b, List.of(SaleUnit.PIECE, SaleUnit.BOX)).allowedUnits())
        .contains(List.of(SaleUnit.PIECE, SaleUnit.BOX));
    assertThat(draft(TYPE_B, b, null).allowedUnits()).isEmpty();
    assertInvalid(TYPE_A, a, List.of());
    assertInvalid(TYPE_A, a, List.of(SaleUnit.PIECE));
    assertInvalid(TYPE_B, b, List.of(SaleUnit.BLOCK));
    assertInvalid(TYPE_B, b, List.of(SaleUnit.BOX, SaleUnit.BOX));
    assertInvalid(TYPE_A, a, List.of(SaleUnit.BOX, SaleUnit.BLOCK, SaleUnit.PIECE));
  }

  @Test
  void theNamesToStoreKeepWhatAChangeLeavesOut() {
    CatalogNames stored = new CatalogNames("Вафли", "Vafli", "Вафлилар", "Wafers");
    ProductDraft leftOut = named(Optional.empty(), Optional.empty());
    ProductDraft cleared = named(Optional.of(Optional.empty()), Optional.of(Optional.of("New")));

    assertThat(leftOut.namesOver(stored))
        .isEqualTo(new CatalogNames("Товар", "Mahsulot", "Вафлилар", "Wafers"));
    assertThat(leftOut.namesOver(null))
        .isEqualTo(new CatalogNames("Товар", "Mahsulot", null, null));
    assertThat(cleared.namesOver(stored))
        .isEqualTo(new CatalogNames("Товар", "Mahsulot", null, "New"));
  }

  @Test
  void aCategoryDraftKeepsAndClearsNamesTheSameWay() {
    CatalogNames stored = new CatalogNames("Печенье", "Pechenye", "Печенье", "Biscuits");
    CategoryDraft draft =
        new CategoryDraft(
            "Новое", "Yangi", Optional.empty(), Optional.of(Optional.empty()), 1, true);

    assertThat(draft.namesOver(stored))
        .isEqualTo(new CatalogNames("Новое", "Yangi", "Печенье", null));
    assertThat(draft.namesOver(null)).isEqualTo(new CatalogNames("Новое", "Yangi", null, null));
  }

  private static void assertInvalid(Packaging packaging, PriceList prices, List<SaleUnit> units) {
    assertThatThrownBy(() -> draft(packaging, prices, units))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> assertThat(refused.code()).isEqualTo(ErrorCode.INVALID_REQUEST));
  }

  private static ProductDraft draft(Packaging packaging, PriceList prices, List<SaleUnit> units) {
    return draft(packaging, prices, prices, units);
  }

  private static ProductDraft draft(
      Packaging packaging, PriceList retail, PriceList wholesale, List<SaleUnit> units) {
    return new ProductDraft(
        "SKU-1",
        null,
        UUID.randomUUID(),
        "Товар",
        "Mahsulot",
        Optional.empty(),
        Optional.empty(),
        null,
        null,
        packaging,
        true,
        retail,
        wholesale,
        Optional.ofNullable(units));
  }

  private static ProductDraft named(
      Optional<Optional<String>> nameUzc, Optional<Optional<String>> nameEn) {
    PriceList prices = prices(16_000, null, null);
    return new ProductDraft(
        "SKU-1",
        null,
        UUID.randomUUID(),
        "Товар",
        "Mahsulot",
        nameUzc,
        nameEn,
        null,
        null,
        TYPE_B,
        true,
        prices,
        prices,
        Optional.empty());
  }

  private static PriceList prices(long box, Long block, Long piece) {
    Map<SaleUnit, Uzs> prices = new EnumMap<>(SaleUnit.class);
    prices.put(SaleUnit.BOX, Uzs.of(box));
    if (block != null) {
      prices.put(SaleUnit.BLOCK, Uzs.of(block));
    }
    if (piece != null) {
      prices.put(SaleUnit.PIECE, Uzs.of(piece));
    }
    return new PriceList(prices);
  }
}
