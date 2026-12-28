package uz.obo.platform.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;

class OfferTest {

  @Test
  void typeAOffersBoxAndBlockWithAnInformationalPiecePrice() {
    Offer offer =
        Offer.of(
            Packaging.typeA(12, 60),
            List.of(SaleUnit.BOX, SaleUnit.BLOCK),
            Prices.boxAndBlock(190_000, 16_000));

    assertThat(offer.prices())
        .containsExactly(
            new UnitPrice(SaleUnit.BOX, Uzs.of(190_000)),
            new UnitPrice(SaleUnit.BLOCK, Uzs.of(16_000)));
    assertThat(offer.informationalPiecePrice()).isEqualTo(Uzs.of(267));
  }

  @Test
  void typeBOffersBoxAndDerivedPiece() {
    Offer offer =
        Offer.of(Packaging.typeB(60), List.of(SaleUnit.BOX, SaleUnit.PIECE), Prices.box(16_000));

    assertThat(offer.prices())
        .containsExactly(
            new UnitPrice(SaleUnit.BOX, Uzs.of(16_000)),
            new UnitPrice(SaleUnit.PIECE, Uzs.of(267)));
  }

  @Test
  void onlyTheUnitsTheShopAllowsAreOffered() {
    Offer offer =
        Offer.of(Packaging.typeB(60), List.of(SaleUnit.PIECE), Prices.boxAndPiece(16_000, 333));

    assertThat(offer.prices()).containsExactly(new UnitPrice(SaleUnit.PIECE, Uzs.of(333)));
    assertThat(offer.priceOf(SaleUnit.BOX)).isEmpty();
    assertThat(offer.informationalPiecePrice()).isEqualTo(Uzs.of(333));
  }

  @Test
  void pricesAreListedLargestPackageFirstWhateverOrderTheShopUsed() {
    Offer offer =
        Offer.of(Packaging.typeB(60), List.of(SaleUnit.PIECE, SaleUnit.BOX), Prices.box(16_000));

    assertThat(offer.prices())
        .extracting(UnitPrice::unit)
        .containsExactly(SaleUnit.BOX, SaleUnit.PIECE);
  }

  @Test
  void canBeListedInTheOrderTheShopUsedWithTheSamePrices() {
    Offer offer =
        Offer.of(Packaging.typeB(60), List.of(SaleUnit.PIECE, SaleUnit.BOX), Prices.box(16_000));

    Offer listed = offer.inOrderOf(List.of(SaleUnit.PIECE, SaleUnit.BOX));

    assertThat(listed.prices())
        .containsExactly(
            new UnitPrice(SaleUnit.PIECE, Uzs.of(267)),
            new UnitPrice(SaleUnit.BOX, Uzs.of(16_000)));
    assertThat(listed.informationalPiecePrice()).isEqualTo(offer.informationalPiecePrice());
    assertThat(offer.inOrderOf(List.of(SaleUnit.BOX, SaleUnit.PIECE))).isEqualTo(offer);
  }
}
