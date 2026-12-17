package uz.obo.platform.catalog.domain.importing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static uz.obo.platform.catalog.domain.importing.Imports.SWEETS;
import static uz.obo.platform.catalog.domain.importing.Imports.TYPE_A;
import static uz.obo.platform.catalog.domain.importing.Imports.TYPE_B;
import static uz.obo.platform.catalog.domain.importing.Imports.named;
import static uz.obo.platform.catalog.domain.importing.Imports.prices;
import static uz.obo.platform.catalog.domain.importing.Imports.row;
import static uz.obo.platform.catalog.domain.importing.Imports.stored;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.catalog.domain.management.CatalogNames;
import uz.obo.platform.catalog.domain.management.ManagedProduct;
import uz.obo.platform.catalog.domain.management.ProductDraft;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.pack.SaleUnit;

class ImportRowTest {

  private static ImportRow rowOf(
      String sku,
      Optional<String> barcode,
      CatalogNames names,
      Optional<List<SaleUnit>> units,
      Packaging packaging,
      PriceList retail,
      PriceList wholesale,
      Optional<Integer> version) {
    return new ImportRow(sku, barcode, SWEETS, names, units, packaging, retail, wholesale, version);
  }

  private static ImportRow typeA(String sku) {
    return rowOf(
        sku,
        Optional.empty(),
        new CatalogNames("", "", null, null),
        Optional.empty(),
        TYPE_A,
        prices(190_000, SaleUnit.BLOCK, 16_000),
        prices(180_000, SaleUnit.BLOCK, 15_000),
        Optional.empty());
  }

  private static ImportRow with(ImportRow row, Optional<String> barcode, List<SaleUnit> units) {
    return new ImportRow(
        row.sku(),
        barcode,
        row.categoryId(),
        row.names(),
        Optional.ofNullable(units),
        row.packaging(),
        row.retail(),
        row.wholesale(),
        row.expectedVersion());
  }

  @Nested
  class WhatARowMayBe {

    private void assertInvalid(
        String sku,
        Optional<String> barcode,
        CatalogNames names,
        Optional<List<SaleUnit>> units,
        PriceList retail,
        Optional<Integer> version) {
      assertFailsWith(
          ErrorCode.INVALID_REQUEST,
          () -> rowOf(sku, barcode, names, units, TYPE_B, retail, prices(15_000), version));
    }

    @Test
    void holdsOnlyTextThatASheetCouldHaveGiven() {
      CatalogNames none = new CatalogNames("", "", null, null);
      Optional<List<SaleUnit>> all = Optional.empty();
      PriceList price = prices(16_000);
      String longName = "я".repeat(241);

      assertThatCode(() ->
              rowOf(
                  "x".repeat(80),
                  Optional.of("4".repeat(80)),
                  new CatalogNames(
                      "я".repeat(240), "a".repeat(240), "б".repeat(240), "b".repeat(240)),
                  all,
                  TYPE_B,
                  price,
                  prices(15_000),
                  Optional.of(1)))
          .doesNotThrowAnyException();
      assertInvalid("", Optional.empty(), none, all, price, Optional.empty());
      assertInvalid("x".repeat(81), Optional.empty(), none, all, price, Optional.empty());
      assertInvalid("a\nb", Optional.empty(), none, all, price, Optional.empty());
      assertInvalid("WF", Optional.of(""), none, all, price, Optional.empty());
      assertInvalid("WF", Optional.of("4".repeat(81)), none, all, price, Optional.empty());
      assertInvalid("WF", Optional.of("4\u007f"), none, all, price, Optional.empty());
      for (CatalogNames names :
          List.of(
              new CatalogNames(longName, "", null, null),
              new CatalogNames("", longName, null, null),
              new CatalogNames("", "", longName, null),
              new CatalogNames("", "", null, longName),
              new CatalogNames("a\u0000", "", null, null),
              new CatalogNames("", "a\rb", null, null),
              new CatalogNames("", "", "a\tb", null),
              new CatalogNames("", "", null, "a\u001fb"))) {
        assertInvalid("WF", Optional.empty(), names, all, price, Optional.empty());
      }
      assertInvalid("WF", Optional.empty(), none, all, price, Optional.of(0));
    }

    @Test
    void obeysTheRulesOfAProductsPackagingAndPrices() {
      CatalogNames none = new CatalogNames("", "", null, null);

      assertInvalid("WF", Optional.empty(), none, Optional.empty(), prices(29), Optional.empty());
      assertInvalid(
          "WF",
          Optional.empty(),
          none,
          Optional.empty(),
          prices(16_000, SaleUnit.BLOCK, 1_600),
          Optional.empty());
      assertInvalid(
          "WF",
          Optional.empty(),
          none,
          Optional.of(List.of(SaleUnit.BLOCK)),
          prices(16_000),
          Optional.empty());
      assertFailsWith(
          ErrorCode.INVALID_REQUEST,
          () ->
              rowOf(
                  "WF",
                  Optional.empty(),
                  none,
                  Optional.empty(),
                  TYPE_B,
                  prices(16_000),
                  prices(29),
                  Optional.empty()));
    }
  }

  @Nested
  class ReviewedAgainstTheCatalog {

    @Test
    void aNewProductHasOnlyTheNamesTheRowGives() {
      ImportRow reviewed = named(row("WF-1"), "", "Vafli", null, "").over(Optional.empty());

      assertThat(reviewed.names()).isEqualTo(new CatalogNames("", "Vafli", null, null));
      assertThat(reviewed.expectedVersion()).isEmpty();
      assertThat(reviewed).isEqualTo(named(row("WF-1"), "", "Vafli", null, null));
    }

    @Test
    void everyNameLeftBlankIsTheStoredOne() {
      ManagedProduct wafers = stored("WF-1");

      ImportRow reviewed = row("WF-1").over(Optional.of(wafers));

      assertThat(reviewed.names()).isEqualTo(wafers.names());
      assertThat(reviewed.expectedVersion()).contains(7);
    }

    @Test
    void everyNameGivenReplacesTheStoredOne() {
      ImportRow given = named(row("WF-1"), "Новые", "Yangi", "Янги", "New");

      assertThat(given.over(Optional.of(stored("WF-1"))).names())
          .isEqualTo(new CatalogNames("Новые", "Yangi", "Янги", "New"));
      assertThat(
              named(row("WF-1"), "Новые", "", null, "").over(Optional.of(stored("WF-1"))).names())
          .isEqualTo(new CatalogNames("Новые", "Vafli", "Вафли уз", "Wafers"));
    }

    @Test
    void aStoredNameThatIsBlankIsNoNameAtAll() {
      ManagedProduct old =
          new ManagedProduct(
              stored("WF-1").id(),
              "WF-1",
              null,
              SWEETS,
              new CatalogNames("Вафли", "", "", ""),
              null,
              null,
              TYPE_B.type(),
              60,
              null,
              null,
              null,
              true,
              3,
              stored("WF-1").createdAt(),
              stored("WF-1").updatedAt(),
              List.of(SaleUnit.BOX, SaleUnit.PIECE),
              prices(16_000),
              prices(15_000));

      assertThat(row("WF-1").over(Optional.of(old)).names())
          .isEqualTo(new CatalogNames("Вафли", "", null, null));
    }

    @Test
    void nothingElseOfTheRowChanges() {
      ImportRow given =
          with(
              named(row("WF-1"), "", "Yangi", null, null),
              Optional.of("478"),
              List.of(SaleUnit.BOX));

      ImportRow reviewed = given.over(Optional.of(stored("WF-1")));

      assertThat(reviewed.barcode()).contains("478");
      assertThat(reviewed.allowedUnits()).contains(List.of(SaleUnit.BOX));
      assertThat(reviewed.categoryId()).isEqualTo(SWEETS);
      assertThat(reviewed.packaging()).isEqualTo(TYPE_B);
      assertThat(reviewed.retail()).isEqualTo(prices(16_000));
      assertThat(reviewed.wholesale()).isEqualTo(prices(15_000));
    }
  }

  @Nested
  class TheProductItLeaves {

    @Test
    void aNewProductIsOnSaleInEveryPackageWithNothingTheRowDoesNotSay() {
      ProductDraft draft =
          named(row("WF-1"), "Вафли", "Vafli", null, null).draftOver(Optional.empty());

      assertThat(draft.sku()).isEqualTo("WF-1");
      assertThat(draft.barcode()).isNull();
      assertThat(draft.categoryId()).isEqualTo(SWEETS);
      assertThat(draft.namesOver(null)).isEqualTo(new CatalogNames("Вафли", "Vafli", null, null));
      assertThat(draft.descriptionRu()).isNull();
      assertThat(draft.descriptionUz()).isNull();
      assertThat(draft.packaging()).isEqualTo(TYPE_B);
      assertThat(draft.active()).isTrue();
      assertThat(draft.retail()).isEqualTo(prices(16_000));
      assertThat(draft.wholesale()).isEqualTo(prices(15_000));
      assertThat(draft.allowedUnits()).contains(List.of(SaleUnit.BOX, SaleUnit.PIECE));
      assertThat(typeA("CH-1").draftOver(Optional.empty()).allowedUnits())
          .contains(List.of(SaleUnit.BOX, SaleUnit.BLOCK));
    }

    @Test
    void whatAFileCannotSayStaysAsItIsStored() {
      ManagedProduct wafers = stored("WF-1");

      ProductDraft draft = row("WF-1").draftOver(Optional.of(wafers));

      assertThat(draft.descriptionRu()).isEqualTo("Описание");
      assertThat(draft.descriptionUz()).isEqualTo("Tavsif");
      assertThat(draft.active()).isFalse();
      // and what the row does say replaces what is stored
      assertThat(draft.categoryId()).isEqualTo(SWEETS);
      assertThat(draft.retail().of(SaleUnit.BOX)).contains(prices(16_000).of(SaleUnit.BOX).get());
    }

    @Test
    void whatTheRowLeavesEmptyStaysAsItIsStored() {
      ManagedProduct wafers = stored("WF-1");

      ProductDraft kept = row("WF-1").draftOver(Optional.of(wafers));

      assertThat(kept.barcode()).isEqualTo("4780009998887");
      assertThat(kept.namesOver(wafers.names())).isEqualTo(wafers.names());
      assertThat(kept.allowedUnits()).contains(List.of(SaleUnit.PIECE));

      ProductDraft replaced =
          with(
                  named(row("WF-1"), "Новые", "", null, "New"),
                  Optional.of("478"),
                  List.of(SaleUnit.BOX))
              .draftOver(Optional.of(wafers));

      assertThat(replaced.barcode()).isEqualTo("478");
      assertThat(replaced.namesOver(wafers.names()))
          .isEqualTo(new CatalogNames("Новые", "Vafli", "Вафли уз", "New"));
      assertThat(replaced.allowedUnits()).contains(List.of(SaleUnit.BOX));
    }

    @Test
    void aProductSoldByThePieceKeepsItsPiecePriceWhenTheFileSetsNone() {
      ManagedProduct wafers = stored("WF-1");

      ProductDraft kept = row("WF-1").draftOver(Optional.of(wafers));

      assertThat(kept.retail()).isEqualTo(prices(16_000, SaleUnit.PIECE, 400));
      assertThat(kept.wholesale()).isEqualTo(prices(15_000, SaleUnit.PIECE, 380));

      ImportRow setsRetail =
          rowOf(
              "WF-1",
              Optional.empty(),
              new CatalogNames("", "", null, null),
              Optional.empty(),
              TYPE_B,
              prices(16_000, SaleUnit.PIECE, 300),
              prices(15_000),
              Optional.empty());
      ProductDraft partly = setsRetail.draftOver(Optional.of(wafers));

      assertThat(partly.retail()).isEqualTo(prices(16_000, SaleUnit.PIECE, 300));
      assertThat(partly.wholesale()).isEqualTo(prices(15_000, SaleUnit.PIECE, 380));
    }

    @Test
    void aStoredProductWithoutAPiecePriceGetsNone() {
      ManagedProduct plain =
          stored(
              "WF-1",
              TYPE_B,
              List.of(SaleUnit.BOX, SaleUnit.PIECE),
              prices(20_000),
              prices(19_000));

      ProductDraft draft = row("WF-1").draftOver(Optional.of(plain));

      assertThat(draft.retail()).isEqualTo(prices(16_000));
      assertThat(draft.wholesale()).isEqualTo(prices(15_000));
    }

    @Test
    void aPiecePriceIsNeverCarriedIntoAProductNotSoldByThePiece() {
      // stored wrongly, long ago: a type-A product with a piece price
      ManagedProduct chocolate =
          stored(
              "CH-1",
              TYPE_A,
              List.of(SaleUnit.BOX, SaleUnit.BLOCK),
              new PriceList(
                  java.util.Map.of(
                      SaleUnit.BOX,
                      uz.obo.platform.common.money.Uzs.of(190_000),
                      SaleUnit.BLOCK,
                      uz.obo.platform.common.money.Uzs.of(16_000),
                      SaleUnit.PIECE,
                      uz.obo.platform.common.money.Uzs.of(300))),
              prices(180_000, SaleUnit.BLOCK, 15_000));

      ProductDraft draft = typeA("CH-1").draftOver(Optional.of(chocolate));

      assertThat(draft.retail()).isEqualTo(prices(190_000, SaleUnit.BLOCK, 16_000));
    }

    @Test
    void aChangeOfPackTypeStartsThePackagesAndPricesAfresh() {
      ManagedProduct wafers = stored("WF-1");

      ProductDraft toA = typeA("WF-1").draftOver(Optional.of(wafers));

      assertThat(toA.packaging()).isEqualTo(TYPE_A);
      assertThat(toA.allowedUnits()).contains(List.of(SaleUnit.BOX, SaleUnit.BLOCK));
      assertThat(toA.retail()).isEqualTo(prices(190_000, SaleUnit.BLOCK, 16_000));
      assertThat(toA.wholesale()).isEqualTo(prices(180_000, SaleUnit.BLOCK, 15_000));
      // what does not depend on the pack type is still kept
      assertThat(toA.barcode()).isEqualTo("4780009998887");
      assertThat(toA.active()).isFalse();

      ManagedProduct chocolate =
          stored(
              "CH-1",
              TYPE_A,
              List.of(SaleUnit.BLOCK),
              prices(190_000, SaleUnit.BLOCK, 16_000),
              prices(180_000, SaleUnit.BLOCK, 15_000));
      ProductDraft toB = row("CH-1").draftOver(Optional.of(chocolate));

      assertThat(toB.allowedUnits()).contains(List.of(SaleUnit.BOX, SaleUnit.PIECE));
      assertThat(toB.retail()).isEqualTo(prices(16_000));
    }
  }
}
