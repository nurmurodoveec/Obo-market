package uz.obo.platform.catalog.domain.importing;

import java.util.List;
import java.util.Optional;

/**
 * One row of an import file as the administrator sees it before deciding to apply the file.
 *
 * @param number the line of the file it came from
 * @param problems why the row cannot be imported; empty unless {@code action} is {@code ERROR}
 * @param product what would be saved; empty when {@code action} is {@code ERROR}
 */
public record ReviewedRow(
    int number, String sku, Action action, List<RowProblem> problems, Optional<ImportRow> product) {

  /** What applying the file would do with the row. */
  public enum Action {
    CREATE,
    UPDATE,
    ERROR
  }

  public ReviewedRow {
    problems = List.copyOf(problems);
  }

  static ReviewedRow refused(SheetRow row, List<RowProblem> problems) {
    return new ReviewedRow(row.number(), row.sku(), Action.ERROR, problems, Optional.empty());
  }
}
