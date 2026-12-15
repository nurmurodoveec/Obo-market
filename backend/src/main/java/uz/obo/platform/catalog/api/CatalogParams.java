package uz.obo.platform.catalog.api;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import uz.obo.platform.catalog.domain.ProductFilter;
import uz.obo.platform.catalog.domain.SaleUnit;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.web.QueryParams;

/**
 * Reads catalog request parameters. Anything that is not exactly in the documented form is rejected
 * as {@code INVALID_REQUEST}; nothing is guessed or silently corrected.
 */
final class CatalogParams {

  static final int DEFAULT_PAGE_SIZE = 24;
  static final int MAX_PAGE_SIZE = 100;
  static final int MAX_SEARCH_LENGTH = 200;

  /** Deep pages are refused: reading them costs the database more than any buyer gains. */
  static final long MAX_OFFSET = 1_000_000;

  private static final Pattern PAGE = Pattern.compile("[1-9][0-9]{0,6}");
  private static final Pattern PAGE_SIZE = Pattern.compile("[1-9][0-9]{0,2}");
  private static final Pattern QUANTITY = Pattern.compile("[1-9][0-9]{0,9}");
  private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\u0000-\\u001f\\u007f]");
  private static final Pattern UUID_FORM =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}"
              + "|00000000-0000-0000-0000-000000000000"
              + "|ffffffff-ffff-ffff-ffff-ffffffffffff");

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
    int page = query.get("page").map(value -> number(value, PAGE)).orElse(1);
    int limit = query.get("limit").map(value -> number(value, PAGE_SIZE)).orElse(DEFAULT_PAGE_SIZE);
    Optional<String> text = query.get("query").map(CatalogParams::searchText);
    Optional<UUID> categoryId = query.get("category").map(CatalogParams::uuid);
    boolean activeIsValid = query.get("active").map("true"::equals).orElse(true);

    PageQuery pageQuery = new PageQuery(page, limit);
    if (limit > MAX_PAGE_SIZE || pageQuery.offset() > MAX_OFFSET || !activeIsValid) {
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
    if (!UUID_FORM.matcher(value).matches()) {
      throw invalid();
    }
    return UUID.fromString(value);
  }

  private static int number(String value, Pattern form) {
    if (!form.matcher(value).matches()) {
      throw invalid();
    }
    return Integer.parseInt(value);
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
