package uz.obo.platform.catalog.domain.importing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uz.obo.platform.catalog.domain.importing.Imports.SWEETS;
import static uz.obo.platform.catalog.domain.importing.Imports.TYPE_A;
import static uz.obo.platform.catalog.domain.importing.Imports.TYPE_B;
import static uz.obo.platform.catalog.domain.importing.Imports.WAFERS;
import static uz.obo.platform.catalog.domain.importing.Imports.named;
import static uz.obo.platform.catalog.domain.importing.Imports.prices;
import static uz.obo.platform.catalog.domain.importing.Imports.reviewedAt;
import static uz.obo.platform.catalog.domain.importing.Imports.row;
import static uz.obo.platform.catalog.domain.importing.Imports.stored;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uz.obo.platform.catalog.domain.management.CatalogNames;
import uz.obo.platform.catalog.domain.management.ManagedProduct;
import uz.obo.platform.catalog.domain.management.PersonalPrice;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.pack.SaleUnit;

class ImportPlanTest {

  private static final Set<UUID> CATEGORIES = Set.of(SWEETS, WAFERS);

  private static ImportRow fresh(String sku) {
    return named(row(sku), "", "Vafli " + sku, null, null);
  }

  private static ImportRow reviewed(ManagedProduct product) {
    return row(product.sku()).over(Optional.of(product));
  }

  @Test
  void plansACreationForEveryNewSkuAndAChangeForEveryStoredOne() {
    ManagedProduct wafers = stored("WF-2");

    List<PlannedChange> plan =
        ImportPlan.of(
            List.of(reviewed(wafers), fresh("WF-1")), Map.of("WF-2", wafers), CATEGORIES, Map.of());

    assertThat(plan).hasSize(2);
    PlannedChange creation = plan.get(0);
    assertThat(creation.stored()).isEmpty();
    assertThat(creation.id()).isNotNull().isNotEqualTo(wafers.id());
    assertThat(creation.draft()).isEqualTo(fresh("WF-1").draftOver(Optional.empty()));
    assertThat(creation.names()).isEqualTo(new CatalogNames("", "Vafli WF-1", null, null));
    assertThat(creation.units()).containsExactly(SaleUnit.BOX, SaleUnit.PIECE);
    assertThat(creation.nextVersion()).isEqualTo(1);

    PlannedChange change = plan.get(1);
    assertThat(change.stored()).contains(wafers);
    assertThat(change.id()).isEqualTo(wafers.id());
    assertThat(change.draft()).isEqualTo(reviewed(wafers).draftOver(Optional.of(wafers)));
    assertThat(change.names()).isEqualTo(wafers.names());
    assertThat(change.units()).containsExactly(SaleUnit.PIECE);
    assertThat(change.nextVersion()).isEqualTo(8);
  }

  @Test
  void everyNewProductGetsAnIdOfItsOwn() {
    List<PlannedChange> plan =
        ImportPlan.of(List.of(fresh("WF-1"), fresh("WF-2")), Map.of(), CATEGORIES, Map.of());

    assertThat(plan).extracting(PlannedChange::id).doesNotHaveDuplicates();
  }

  @Test
  void takesTheProductsInTheOrderOfTheirSkusWhateverTheFilesOrder() {
    List<PlannedChange> plan =
        ImportPlan.of(
            List.of(fresh("b-2"), fresh("WF-10"), fresh("WF-1"), fresh("A-9")),
            Map.of(),
            CATEGORIES,
            Map.of());

    assertThat(plan)
        .extracting(change -> change.draft().sku())
        .containsExactly("A-9", "WF-1", "WF-10", "b-2");
  }

  @Test
  void isNotMadeWhenAProductIsNoLongerWhatWasReviewed() {
    ManagedProduct wafers = stored("WF-1");
    ManagedProduct changed = Imports.stored("WF-1");
    Map<String, ManagedProduct> catalog = Map.of("WF-1", wafers);

    // reviewed as new, exists now
    assertFailsWith(
        ErrorCode.IMPORT_CONFLICT,
        () -> ImportPlan.of(List.of(fresh("WF-1")), catalog, CATEGORIES, Map.of()));
    // reviewed as stored, deleted now
    assertFailsWith(
        ErrorCode.IMPORT_CONFLICT,
        () -> ImportPlan.of(List.of(reviewed(changed)), Map.of(), CATEGORIES, Map.of()));
    // reviewed at another version
    for (int version : List.of(6, 8)) {
      assertFailsWith(
          ErrorCode.IMPORT_CONFLICT,
          () ->
              ImportPlan.of(
                  List.of(reviewedAt(reviewed(wafers), version)), catalog, CATEGORIES, Map.of()));
    }
    // one such row is enough, wherever it is
    assertFailsWith(
        ErrorCode.IMPORT_CONFLICT,
        () ->
            ImportPlan.of(
                List.of(fresh("A-1"), reviewedAt(reviewed(wafers), 6), fresh("Z-1")),
                catalog,
                CATEGORIES,
                Map.of()));
  }

  @Test
  void isNotMadeWhenACategoryIsGone() {
    assertThatThrownBy(() ->
            ImportPlan.of(
                List.of(fresh("WF-1"), fresh("WF-2")), Map.of(), Set.of(WAFERS), Map.of()))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(ErrorCode.CATEGORY_NOT_FOUND);
              assertThat(refused.getMessage()).isEqualTo("An imported category no longer exists");
            });
  }

  @Test
  void aChangedProductIsSaidBeforeAMissingCategory() {
    assertFailsWith(
        ErrorCode.IMPORT_CONFLICT,
        () ->
            ImportPlan.of(
                List.of(fresh("WF-1")), Map.of("WF-1", stored("WF-1")), Set.of(), Map.of()));
  }

  @Test
  void isNotMadeWhenANameWouldBeSavedWithoutAnUzbekOne() {
    assertThatThrownBy(() -> ImportPlan.of(List.of(row("WF-1")), Map.of(), CATEGORIES, Map.of()))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(ErrorCode.UZ_NAME_REQUIRED);
              assertThat(refused.getMessage())
                  .isEqualTo("An Uzbek Latin name is required when importing new or changed names");
            });
  }

  @Test
  void isNotMadeWhenACustomersPersonalPriceWouldNoLongerFit() {
    ManagedProduct wafers = stored("WF-1");
    Map<String, ManagedProduct> catalog = Map.of("WF-1", wafers);
    ImportRow toTypeA =
        new ImportRow(
            "WF-1",
            Optional.empty(),
            SWEETS,
            new CatalogNames("", "", null, null),
            Optional.empty(),
            TYPE_A,
            prices(190_000, SaleUnit.BLOCK, 16_000),
            prices(180_000, SaleUnit.BLOCK, 15_000),
            Optional.of(7));
    Map<UUID, List<PersonalPrice>> agreed =
        Map.of(wafers.id(), List.of(new PersonalPrice(SaleUnit.BOX, 14_000)));

    assertFailsWith(
        ErrorCode.OVERRIDE_INCOMPATIBLE,
        () -> ImportPlan.of(List.of(toTypeA), catalog, CATEGORIES, agreed));
    // the same change is fine for a product nobody has a personal price for
    assertThat(ImportPlan.of(List.of(toTypeA), catalog, CATEGORIES, Map.of())).hasSize(1);
    assertThat(
            ImportPlan.of(
                List.of(toTypeA),
                catalog,
                CATEGORIES,
                Map.of(UUID.randomUUID(), agreed.get(wafers.id()))))
        .hasSize(1);
    // and staying type B keeps the agreement
    assertThat(ImportPlan.of(List.of(reviewed(wafers)), catalog, CATEGORIES, agreed)).hasSize(1);
    assertThat(reviewed(wafers).packaging()).isEqualTo(TYPE_B);
  }
}
