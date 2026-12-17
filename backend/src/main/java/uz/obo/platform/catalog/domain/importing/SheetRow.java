package uz.obo.platform.catalog.domain.importing;

import java.util.List;
import java.util.Optional;

/**
 * One product row of an import file, checked as far as the file alone allows.
 *
 * @param number the line of the file it came from
 * @param sku the SKU as written, even when it is not a valid one
 * @param problems what is wrong with the row; empty when {@code product} is there
 * @param product the row as a product; empty when anything is wrong with it
 */
public record SheetRow(
    int number, String sku, List<RowProblem> problems, Optional<ImportRow> product) {

  public SheetRow {
    problems = List.copyOf(problems);
  }
}
