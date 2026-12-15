package uz.obo.platform.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import java.util.Map;
import org.junit.jupiter.api.Test;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;

/** The examples come from the tests of the system being replaced: both must price alike. */
class PricingRulesTest {

  private static final Packaging TYPE_A = Packaging.typeA(12, 60);
  private static final Packaging TYPE_B = Packaging.typeB(60);

  @Test
  void boxAndBlockCostWhatThePriceListSays() {
    PriceList prices = Prices.boxAndBlock(190_000, 16_000);

    assertThat(PricingRules.unitPrice(TYPE_A, prices, SaleUnit.BOX)).isEqualTo(Uzs.of(190_000));
    assertThat(PricingRules.unitPrice(TYPE_A, prices, SaleUnit.BLOCK)).isEqualTo(Uzs.of(16_000));
  }

  @Test
  void aTypeAPieceIsPricedFromTheBlockForInformationOnly() {
    PriceList prices = Prices.boxAndBlock(190_000, 16_000);

    // 16 000 / 60 = 266.67
    assertThat(PricingRules.informationalPiecePrice(TYPE_A, prices)).isEqualTo(Uzs.of(267));
    assertFailsWith(
        ErrorCode.UNSUPPORTED_UNIT, () -> PricingRules.unitPrice(TYPE_A, prices, SaleUnit.PIECE));
  }

  @Test
  void aTypeBPieceWithoutItsOwnPriceIsDerivedFromTheBox() {
    PriceList prices = Prices.box(16_000);

    assertThat(PricingRules.unitPrice(TYPE_B, prices, SaleUnit.PIECE)).isEqualTo(Uzs.of(267));
    assertThat(PricingRules.informationalPiecePrice(TYPE_B, prices)).isEqualTo(Uzs.of(267));
  }

  @Test
  void aTypeBPieceWithItsOwnPriceIgnoresTheBoxPrice() {
    PriceList prices = Prices.boxAndPiece(16_000, 333);

    assertThat(PricingRules.unitPrice(TYPE_B, prices, SaleUnit.PIECE)).isEqualTo(Uzs.of(333));
    assertThat(PricingRules.informationalPiecePrice(TYPE_B, prices)).isEqualTo(Uzs.of(333));
  }

  @Test
  void typeBIsNotSoldByTheBlock() {
    assertFailsWith(
        ErrorCode.UNSUPPORTED_UNIT,
        () -> PricingRules.unitPrice(TYPE_B, Prices.box(16_000), SaleUnit.BLOCK));
  }

  @Test
  void aPriceForAPackageThePackagingDoesNotHaveIsAnError() {
    PriceList pieceOnTypeA = Prices.list(Map.of(SaleUnit.BOX, 190_000L, SaleUnit.PIECE, 300L));
    PriceList blockOnTypeB = Prices.boxAndBlock(16_000, 1_500);

    assertFailsWith(
        ErrorCode.UNSUPPORTED_UNIT,
        () -> PricingRules.unitPrice(TYPE_A, pieceOnTypeA, SaleUnit.BOX));
    assertFailsWith(
        ErrorCode.UNSUPPORTED_UNIT,
        () -> PricingRules.informationalPiecePrice(TYPE_A, pieceOnTypeA));
    assertFailsWith(
        ErrorCode.UNSUPPORTED_UNIT,
        () -> PricingRules.unitPrice(TYPE_B, blockOnTypeB, SaleUnit.BOX));
  }

  @Test
  void aMissingPriceIsNeverReplacedByAnotherOne() {
    PriceList boxOnly = Prices.box(190_000);

    assertFailsWith(
        ErrorCode.MISSING_PRICE, () -> PricingRules.unitPrice(TYPE_A, boxOnly, SaleUnit.BLOCK));
    assertFailsWith(
        ErrorCode.MISSING_PRICE, () -> PricingRules.informationalPiecePrice(TYPE_A, boxOnly));
    assertFailsWith(
        ErrorCode.MISSING_PRICE,
        () -> PricingRules.unitPrice(TYPE_B, Prices.list(Map.of()), SaleUnit.PIECE));
  }

  @Test
  void aDerivedPiecePriceMayNotRoundToZero() {
    assertFailsWith(
        ErrorCode.INVALID_MONEY,
        () -> PricingRules.unitPrice(TYPE_B, Prices.box(1), SaleUnit.PIECE));
  }
}
