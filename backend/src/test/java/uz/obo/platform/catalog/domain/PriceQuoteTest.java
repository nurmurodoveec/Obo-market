package uz.obo.platform.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;

class PriceQuoteTest {

  private static final Offer TYPE_A =
      Offer.of(
          Packaging.typeA(12, 60),
          List.of(SaleUnit.BOX, SaleUnit.BLOCK),
          Prices.boxAndBlock(190_000, 16_000));
  private static final Offer TYPE_B =
      Offer.of(Packaging.typeB(60), List.of(SaleUnit.BOX, SaleUnit.PIECE), Prices.box(16_000));

  @Test
  void theLineTotalIsUnitPriceTimesQuantity() {
    assertThat(PriceQuote.of(TYPE_A, SaleUnit.BOX, 6))
        .isEqualTo(new PriceQuote(SaleUnit.BOX, 6, Uzs.of(190_000), Uzs.of(1_140_000)));
    assertThat(PriceQuote.of(TYPE_A, SaleUnit.BLOCK, 12).lineTotal()).isEqualTo(Uzs.of(192_000));
  }

  @Test
  void theRoundedPiecePriceIsMultipliedAndTheTotalIsNotRoundedAgain() {
    // 5 x 267, not round(5 x 266.67); a full box bought by the piece costs 16 020, not 16 000.
    assertThat(PriceQuote.of(TYPE_B, SaleUnit.PIECE, 5).lineTotal()).isEqualTo(Uzs.of(1_335));
    assertThat(PriceQuote.of(TYPE_B, SaleUnit.PIECE, 60).lineTotal()).isEqualTo(Uzs.of(16_020));
  }

  @Test
  void aUnitThatIsNotOnOfferCannotBeQuoted() {
    assertFailsWith(ErrorCode.UNSUPPORTED_UNIT, () -> PriceQuote.of(TYPE_A, SaleUnit.PIECE, 1));
    assertFailsWith(ErrorCode.UNSUPPORTED_UNIT, () -> PriceQuote.of(TYPE_B, SaleUnit.BLOCK, 1));
  }

  @ParameterizedTest
  @ValueSource(longs = {0, -2, 2_147_483_648L, Long.MAX_VALUE})
  void theQuantityMustBeAPositiveDatabaseInteger(long quantity) {
    assertFailsWith(
        ErrorCode.INVALID_QUANTITY, () -> PriceQuote.of(TYPE_A, SaleUnit.BOX, quantity));
  }

  @Test
  void theLargestQuantityIsAccepted() {
    Offer oneSom = Offer.of(Packaging.typeB(1), List.of(SaleUnit.BOX), Prices.box(1));

    assertThat(PriceQuote.of(oneSom, SaleUnit.BOX, Integer.MAX_VALUE).lineTotal())
        .isEqualTo(Uzs.of(2_147_483_647L));
  }

  @Test
  void aTotalBeyondWhatTheDatabaseCanStoreIsRefused() {
    Offer priceless =
        Offer.of(Packaging.typeB(1), List.of(SaleUnit.BOX), Prices.box(Long.MAX_VALUE));

    assertThat(PriceQuote.of(priceless, SaleUnit.BOX, 1).lineTotal())
        .isEqualTo(Uzs.of(Long.MAX_VALUE));
    assertFailsWith(ErrorCode.MONEY_OVERFLOW, () -> PriceQuote.of(priceless, SaleUnit.BOX, 2));
  }
}
