package uz.obo.platform.catalog.domain.importing;

/**
 * Something wrong with one row of an import file.
 *
 * @param field what it is about, named as in a product: {@code sku}, {@code prices.retail.BOX}; or
 *     {@code row} for the row as a whole
 */
public record RowProblem(String field, Code code) {

  public enum Code {
    COLUMN_COUNT("The row has an invalid number of columns"),
    FORMULA("Formula-like values are not accepted"),
    PACKAGING("The package quantities are invalid"),
    INVALID_VALUE("The field value is invalid"),
    DUPLICATE_SKU("The SKU is repeated in this file"),
    CATEGORY_NOT_FOUND("The category does not exist"),
    UZ_NAME_REQUIRED("An Uzbek Latin name is required for a new product or a name change");

    private final String message;

    Code(String message) {
      this.message = message;
    }
  }

  /** Safe to show; never contains anything from the file. */
  public String message() {
    return code.message;
  }
}
