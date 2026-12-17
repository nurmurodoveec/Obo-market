package uz.obo.platform.catalog.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import uz.obo.platform.catalog.application.CatalogImportService.Reviewed;
import uz.obo.platform.catalog.domain.importing.ImportResult;
import uz.obo.platform.catalog.domain.importing.ImportReview;
import uz.obo.platform.catalog.domain.importing.ImportRow;
import uz.obo.platform.catalog.domain.importing.ReviewedRow;
import uz.obo.platform.catalog.domain.importing.RowProblem;

/** What the import endpoints answer. Contract: {@code api/openapi/catalog.yaml}. */
final class CatalogImportResponses {

  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private CatalogImportResponses() {}

  /**
   * A reviewed file.
   *
   * @param previewToken what to apply it with; {@code null} when any row was refused
   * @param expiresAt until when it can be applied; {@code null} exactly when the token is
   */
  record Preview(String previewToken, String expiresAt, Summary summary, List<Row> rows) {

    static Preview of(Reviewed reviewed) {
      ImportReview review = reviewed.review();
      return new Preview(
          reviewed.token().orElse(null),
          reviewed.expiresAt().map(TIMESTAMP::format).orElse(null),
          new Summary(review.rows().size(), review.created(), review.updated(), review.refused()),
          review.rows().stream().map(Row::of).toList());
    }
  }

  record Summary(int total, int created, int updated, int errors) {}

  /**
   * @param row the line of the file
   * @param product what would be saved; left out when the row is refused
   */
  record Row(
      int row,
      String sku,
      ReviewedRow.Action action,
      List<Problem> errors,
      @JsonInclude(JsonInclude.Include.NON_NULL) Map<String, Object> product) {

    static Row of(ReviewedRow reviewed) {
      return new Row(
          reviewed.number(),
          reviewed.sku(),
          reviewed.action(),
          reviewed.problems().stream().map(Problem::of).toList(),
          reviewed.product().map(CatalogImportResponses::product).orElse(null));
    }
  }

  record Problem(String field, RowProblem.Code code, String message) {

    static Problem of(RowProblem problem) {
      return new Problem(problem.field(), problem.code(), problem.message());
    }
  }

  record Applied(int created, int updated, int total) {

    static Applied of(ImportResult result) {
      return new Applied(result.created(), result.updated(), result.total());
    }
  }

  /**
   * A row as a product. What the row leaves for the stored product to decide (its barcode, the
   * packages on sale) is left out; what it has an answer for is there even when the answer is
   * nothing.
   */
  private static Map<String, Object> product(ImportRow row) {
    Map<String, Object> product = new LinkedHashMap<>();
    product.put("sku", row.sku());
    row.barcode().ifPresent(barcode -> product.put("barcode", barcode));
    product.put("categoryId", row.categoryId());
    product.put("nameRu", row.names().ru());
    product.put("nameUz", row.names().uz());
    product.put("nameUzc", row.names().uzc());
    product.put("nameEn", row.names().en());
    row.allowedUnits().ifPresent(units -> product.put("allowedUnits", units));
    product.put("packType", row.packaging().type());
    product.put("piecesPerBox", row.packaging().piecesPerBox());
    product.put("blocksPerBox", row.packaging().blocksPerBox());
    product.put("piecesPerBlock", row.packaging().piecesPerBlock());
    product.put(
        "prices",
        new CatalogAdminResponses.Prices(
            CatalogAdminResponses.TierPrices.of(row.retail()),
            CatalogAdminResponses.TierPrices.of(row.wholesale())));
    product.put("expectedVersion", row.expectedVersion().orElse(null));
    return product;
  }
}
