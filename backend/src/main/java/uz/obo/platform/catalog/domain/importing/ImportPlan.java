package uz.obo.platform.catalog.domain.importing;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import uz.obo.platform.catalog.domain.management.ManagedProduct;
import uz.obo.platform.catalog.domain.management.PersonalPrice;
import uz.obo.platform.catalog.domain.management.ProductDraft;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/**
 * What applying a reviewed import will save. The review may be minutes old, so everything it relied
 * on is looked at again: an import that no longer means what the administrator approved is not
 * applied at all.
 */
public final class ImportPlan {

  private ImportPlan() {}

  /**
   * @param rows the rows the administrator reviewed
   * @param stored the products that have one of the rows' SKUs now, by SKU
   * @param categories the categories, of those the rows name, that exist now
   * @param personal customers' personal prices for the stored products, by product
   * @return the changes, by SKU, so that two imports always take the products in the same order
   * @throws ApplicationException {@code IMPORT_CONFLICT} when a product was created, changed or
   *     deleted since the review; {@code CATEGORY_NOT_FOUND}; {@code UZ_NAME_REQUIRED}; {@code
   *     OVERRIDE_INCOMPATIBLE} when customers' personal prices would no longer fit
   */
  public static List<PlannedChange> of(
      List<ImportRow> rows,
      Map<String, ManagedProduct> stored,
      Set<UUID> categories,
      Map<UUID, List<PersonalPrice>> personal) {
    boolean asReviewed =
        rows.stream()
            .allMatch(row ->
                Objects.equals(
                    Optional.ofNullable(stored.get(row.sku())).map(ManagedProduct::version),
                    row.expectedVersion()));
    if (!asReviewed) {
      throw new ApplicationException(ErrorCode.IMPORT_CONFLICT);
    }
    if (!rows.stream().allMatch(row -> categories.contains(row.categoryId()))) {
      throw new ApplicationException(
          ErrorCode.CATEGORY_NOT_FOUND, "An imported category no longer exists");
    }
    return rows.stream()
        .sorted(Comparator.comparing(ImportRow::sku))
        .map(row -> change(row, Optional.ofNullable(stored.get(row.sku())), personal))
        .toList();
  }

  private static PlannedChange change(
      ImportRow row, Optional<ManagedProduct> stored, Map<UUID, List<PersonalPrice>> personal) {
    ProductDraft draft = row.draftOver(stored);
    PlannedChange change =
        new PlannedChange(
            stored.map(ManagedProduct::id).orElseGet(UUID::randomUUID), stored, draft);
    if (change.names().lacksRequiredUzbek(stored.map(ManagedProduct::names).orElse(null))) {
      throw new ApplicationException(
          ErrorCode.UZ_NAME_REQUIRED,
          "An Uzbek Latin name is required when importing new or changed names");
    }
    stored.ifPresent(product ->
        PersonalPrice.requireStillFit(
            personal.getOrDefault(product.id(), List.of()), product.packType(), draft.packaging()));
    return change;
  }
}
