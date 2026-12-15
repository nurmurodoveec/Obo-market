package uz.obo.platform.catalog.api;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import uz.obo.platform.catalog.domain.ProductFilter;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.web.PageParams;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.common.web.Uuids;

/**
 * Reads catalog request parameters. Anything that is not exactly in the documented form is rejected
 * as {@code INVALID_REQUEST}; nothing is guessed or silently corrected.
 */
final class CatalogParams {

  static final int MAX_SEARCH_LENGTH = 200;

  private static final Pattern QUANTITY = Pattern.compile("[1-9][0-9]{0,9}");
  private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\u0000-\\u001f\\u007f]");
  // The whitespace the existing API trims: Java's strip() plus no-break spaces and the BOM.
  private static final Pattern OUTER_WHITESPACE =
      Pattern.compile(
          "^[\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff]+"
              + "|[\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff]+$");

  private CatalogParams() {}

  record ProductSearch(ProductFilter filter, PageQuery page) {}

  record QuoteRequest(SaleUnit unit, long quantity) {}

  /** {@code page}, {@code limit}, {@code query}, {@code category} and {@code active=true}. */
  static ProductSearch productSearch(QueryParams query) {
    PageQuery pageQuery = PageParams.of(query);
    Optional<String> text = query.get("query").map(CatalogParams::searchText);
    Optional<UUID> categoryId = query.get("category").map(CatalogParams::uuid);
    boolean activeIsValid = query.get("active").map("true"::equals).orElse(true);

    if (!activeIsValid) {
      throw invalid();
    }
    return new ProductSearch(
        new ProductFilter(text.filter(value -> !value.isEmpty()), categoryId), pageQuery);
  }

  /** {@code unit} and {@code quantity}, both required. */
  static QuoteRequest quoteRequest(QueryParams query) {
    SaleUnit unit;
    try {
      unit = SaleUnit.valueOf(query.require("unit"));
    } catch (IllegalArgumentException unknownUnit) {
      throw invalid();
    }
    String quantity = query.require("quantity");
    if (!QUANTITY.matcher(quantity).matches()) {
      throw invalid();
    }
    return new QuoteRequest(unit, Long.parseLong(quantity));
  }

  static UUID uuid(String value) {
    return Uuids.parse(value);
  }

  private static String searchText(String value) {
    String text = OUTER_WHITESPACE.matcher(value).replaceAll("");
    if (text.codePointCount(0, text.length()) > MAX_SEARCH_LENGTH
        || CONTROL_CHARACTER.matcher(text).find()) {
      throw invalid();
    }
    return text;
  }

  private static ApplicationException invalid() {
    return new ApplicationException(ErrorCode.INVALID_REQUEST);
  }
}
