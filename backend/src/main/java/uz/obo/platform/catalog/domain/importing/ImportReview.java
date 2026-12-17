package uz.obo.platform.catalog.domain.importing;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import uz.obo.platform.catalog.domain.importing.ReviewedRow.Action;
import uz.obo.platform.catalog.domain.importing.RowProblem.Code;
import uz.obo.platform.catalog.domain.management.ManagedProduct;

/**
 * An import file compared with the catalog: which rows would create a product, which would change
 * one, and which cannot be imported and why. A file is applied whole or not at all, so it can be
 * applied only when no row is refused.
 */
public record ImportReview(List<ReviewedRow> rows) {

  public ImportReview {
    rows = List.copyOf(rows);
  }

  /**
   * @param sheet the rows as read from the file
   * @param categories the categories, of those the rows name, that exist
   * @param stored the products that have one of the rows' SKUs, by SKU
   */
  public static ImportReview of(
      List<SheetRow> sheet, Set<UUID> categories, Map<String, ManagedProduct> stored) {
    return new ImportReview(sheet.stream().map(row -> review(row, categories, stored)).toList());
  }

  private static ReviewedRow review(
      SheetRow row, Set<UUID> categories, Map<String, ManagedProduct> stored) {
    List<RowProblem> problems = new ArrayList<>(row.problems());
    if (row.product().filter(p -> !categories.contains(p.categoryId())).isPresent()) {
      problems.add(new RowProblem("categoryId", Code.CATEGORY_NOT_FOUND));
    }
    if (row.product().isEmpty() || !problems.isEmpty()) {
      return ReviewedRow.refused(row, problems);
    }
    Optional<ManagedProduct> target = Optional.ofNullable(stored.get(row.sku()));
    ImportRow product = row.product().get().over(target);
    if (product.names().lacksRequiredUzbek(target.map(ManagedProduct::names).orElse(null))) {
      return ReviewedRow.refused(row, List.of(new RowProblem("nameUz", Code.UZ_NAME_REQUIRED)));
    }
    return new ReviewedRow(
        row.number(),
        row.sku(),
        target.isPresent() ? Action.UPDATE : Action.CREATE,
        List.of(),
        Optional.of(product));
  }

  public int created() {
    return count(Action.CREATE);
  }

  public int updated() {
    return count(Action.UPDATE);
  }

  public int refused() {
    return count(Action.ERROR);
  }

  /** Whether every row can be imported. */
  public boolean isClean() {
    return refused() == 0;
  }

  /** The rows to save, in the file's order; all of them when the review {@link #isClean}. */
  public List<ImportRow> accepted() {
    return rows.stream().flatMap(row -> row.product().stream()).toList();
  }

  private int count(Action action) {
    return (int) rows.stream().filter(row -> row.action() == action).count();
  }
}
