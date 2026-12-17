package uz.obo.platform.catalog.domain.importing;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.catalog.domain.importing.Imports.SWEETS;
import static uz.obo.platform.catalog.domain.importing.Imports.WAFERS;
import static uz.obo.platform.catalog.domain.importing.Imports.named;
import static uz.obo.platform.catalog.domain.importing.Imports.reviewedAt;
import static uz.obo.platform.catalog.domain.importing.Imports.row;
import static uz.obo.platform.catalog.domain.importing.Imports.stored;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import uz.obo.platform.catalog.domain.importing.ReviewedRow.Action;
import uz.obo.platform.catalog.domain.importing.RowProblem.Code;
import uz.obo.platform.catalog.domain.management.CatalogNames;
import uz.obo.platform.catalog.domain.management.ManagedProduct;

class ImportReviewTest {

  private static SheetRow read(int number, ImportRow row) {
    return new SheetRow(number, row.sku(), List.of(), Optional.of(row));
  }

  private static ImportRow uzbek(String sku) {
    return named(row(sku), "", "Vafli " + sku, null, null);
  }

  @Test
  void aRowWithAnUnknownSkuCreatesAndOneWithAStoredSkuUpdates() {
    ManagedProduct wafers = stored("WF-2");

    ImportReview review =
        ImportReview.of(
            List.of(read(2, uzbek("WF-1")), read(3, row("WF-2"))),
            Set.of(SWEETS),
            Map.of("WF-2", wafers));

    assertThat(review.rows())
        .containsExactly(
            new ReviewedRow(2, "WF-1", Action.CREATE, List.of(), Optional.of(uzbek("WF-1"))),
            new ReviewedRow(
                3,
                "WF-2",
                Action.UPDATE,
                List.of(),
                Optional.of(
                    reviewedAt(named(row("WF-2"), "Вафли", "Vafli", "Вафли уз", "Wafers"), 7))));
    assertThat(review.created()).isEqualTo(1);
    assertThat(review.updated()).isEqualTo(1);
    assertThat(review.refused()).isZero();
    assertThat(review.isClean()).isTrue();
    assertThat(review.accepted())
        .containsExactly(
            uzbek("WF-1"),
            reviewedAt(named(row("WF-2"), "Вафли", "Vafli", "Вафли уз", "Wafers"), 7));
  }

  @Test
  void aRowTheSheetRefusedStaysRefusedWithItsProblems() {
    List<RowProblem> problems =
        List.of(
            new RowProblem("sku", Code.INVALID_VALUE), new RowProblem("row", Code.COLUMN_COUNT));

    ImportReview review =
        ImportReview.of(
            List.of(new SheetRow(5, "", problems, Optional.empty()), read(6, uzbek("WF-1"))),
            Set.of(SWEETS),
            Map.of());

    assertThat(review.rows().getFirst())
        .isEqualTo(new ReviewedRow(5, "", Action.ERROR, problems, Optional.empty()));
    assertThat(review.rows().get(1).action()).isEqualTo(Action.CREATE);
    assertThat(review.refused()).isEqualTo(1);
    assertThat(review.created()).isEqualTo(1);
    assertThat(review.isClean()).isFalse();
    assertThat(review.accepted()).containsExactly(uzbek("WF-1"));
  }

  @Test
  void aRowNamingACategoryThatDoesNotExistIsRefused() {
    ImportReview review =
        ImportReview.of(
            List.of(read(2, uzbek("WF-1")), read(3, row("WF-2"))),
            Set.of(WAFERS),
            Map.of("WF-2", stored("WF-2")));

    assertThat(review.rows())
        .containsExactly(
            new ReviewedRow(
                2,
                "WF-1",
                Action.ERROR,
                List.of(new RowProblem("categoryId", Code.CATEGORY_NOT_FOUND)),
                Optional.empty()),
            new ReviewedRow(
                3,
                "WF-2",
                Action.ERROR,
                List.of(new RowProblem("categoryId", Code.CATEGORY_NOT_FOUND)),
                Optional.empty()));
    assertThat(review.refused()).isEqualTo(2);
    assertThat(review.accepted()).isEmpty();
  }

  @Test
  void aNewProductNeedsAnUzbekName() {
    ImportReview review =
        ImportReview.of(
            List.of(read(2, named(row("WF-1"), "Вафли", "", "Вафли", "Wafers"))),
            Set.of(SWEETS),
            Map.of());

    assertThat(review.rows())
        .containsExactly(
            new ReviewedRow(
                2,
                "WF-1",
                Action.ERROR,
                List.of(new RowProblem("nameUz", Code.UZ_NAME_REQUIRED)),
                Optional.empty()));
  }

  @Test
  void aStoredProductWithoutAnUzbekNameCanBeImportedOnlyWithItsNamesLeftAlone() {
    ManagedProduct old = stored("WF-1");
    ManagedProduct unnamed =
        new ManagedProduct(
            old.id(),
            old.sku(),
            old.barcode(),
            old.categoryId(),
            new CatalogNames("Вафли", "", null, null),
            old.descriptionRu(),
            old.descriptionUz(),
            old.packType(),
            old.piecesPerBox(),
            old.blocksPerBox(),
            old.piecesPerBlock(),
            old.imageUrl(),
            old.active(),
            old.version(),
            old.createdAt(),
            old.updatedAt(),
            old.allowedUnits(),
            old.retail(),
            old.wholesale());
    Map<String, ManagedProduct> catalog = Map.of("WF-1", unnamed);

    assertThat(
            ImportReview.of(List.of(read(2, row("WF-1"))), Set.of(SWEETS), catalog)
                .rows()
                .getFirst()
                .action())
        .isEqualTo(Action.UPDATE);
    assertThat(
            ImportReview.of(
                    List.of(read(2, named(row("WF-1"), "Вафли", "", null, null))),
                    Set.of(SWEETS),
                    catalog)
                .rows()
                .getFirst()
                .action())
        .isEqualTo(Action.UPDATE);
    assertThat(
            ImportReview.of(
                    List.of(read(2, named(row("WF-1"), "Новые вафли", "", null, null))),
                    Set.of(SWEETS),
                    catalog)
                .rows()
                .getFirst()
                .problems())
        .containsExactly(new RowProblem("nameUz", Code.UZ_NAME_REQUIRED));
    assertThat(
            ImportReview.of(
                    List.of(read(2, named(row("WF-1"), "Новые вафли", "Yangi", null, null))),
                    Set.of(SWEETS),
                    catalog)
                .rows()
                .getFirst()
                .action())
        .isEqualTo(Action.UPDATE);
  }
}
