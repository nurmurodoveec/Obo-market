package uz.obo.platform.catalog.api;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.catalog.domain.management.CatalogNames;
import uz.obo.platform.catalog.domain.management.CategoryDraft;
import uz.obo.platform.catalog.domain.management.ManagedProductFilter;
import uz.obo.platform.catalog.domain.management.ProductDraft;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.common.text.Whitespace;
import uz.obo.platform.common.web.Fields;
import uz.obo.platform.common.web.PageParams;
import uz.obo.platform.common.web.QueryParams;

/**
 * How the catalog management endpoints read what they are sent. Text is stored without the space
 * around it; anything that is not exactly the documented shape makes the whole request invalid.
 */
final class CatalogAdminRequests {

  private static final int MAX_SKU_LENGTH = 80;
  private static final int MAX_BARCODE_LENGTH = 80;
  private static final int MAX_PRODUCT_NAME_LENGTH = 240;
  private static final int MAX_CATEGORY_NAME_LENGTH = 200;
  private static final int MAX_DESCRIPTION_LENGTH = 4000;
  private static final int MAX_SEARCH_LENGTH = 200;
  private static final int MAX_FILENAME_LENGTH = 160;
  // Five mebibytes in base64.
  private static final int MAX_UPLOAD_BASE64_LENGTH = 6_990_508;

  private static final Pattern MONEY = Pattern.compile("[1-9][0-9]{0,18}");
  private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\u0000-\\u001f\\u007f]");
  // A description may have line breaks and tabs; nothing else that cannot be seen.
  private static final Pattern DESCRIPTION_CONTROL_CHARACTER =
      Pattern.compile("[\\u0000-\\u0008\\u000b\\u000c\\u000e-\\u001f\\u007f]");

  private static final Set<String> PRODUCT_REQUIRED =
      Set.of(
          "sku",
          "barcode",
          "categoryId",
          "descriptionRu",
          "descriptionUz",
          "packType",
          "piecesPerBox",
          "blocksPerBox",
          "piecesPerBlock",
          "active",
          "prices");
  private static final Set<String> PRODUCT_OPTIONAL =
      Set.of("nameRu", "nameUz", "nameUzc", "nameEn", "allowedUnits");
  private static final Set<String> CATEGORY_REQUIRED = Set.of("sortOrder", "active");
  private static final Set<String> CATEGORY_OPTIONAL =
      Set.of("nameRu", "nameUz", "nameUzc", "nameEn");
  private static final String VERSION = "version";

  private CatalogAdminRequests() {}

  record ProductListing(ManagedProductFilter filter, PageQuery page) {}

  record ProductChange(ProductDraft draft, int version) {}

  record CategoryChange(CategoryDraft draft, int version) {}

  /** {@code page}, {@code limit}, {@code query}, {@code category} and {@code active}. */
  static ProductListing productListing(QueryParams query) {
    PageQuery page = PageParams.of(query);
    Optional<String> search = query.get("query").map(CatalogAdminRequests::trim);
    if (search.filter(CatalogAdminRequests::isUnsearchable).isPresent()) {
      throw invalid();
    }
    Optional<Boolean> active =
        query
            .get("active")
            .flatMap(value ->
                switch (value) {
                  case "true" -> Optional.of(true);
                  case "false" -> Optional.of(false);
                  case "all" -> Optional.empty();
                  default -> throw invalid();
                });
    return new ProductListing(
        new ManagedProductFilter(
            search.filter(text -> !text.isEmpty()),
            query.get("category").map(CatalogParams::uuid),
            active),
        page);
  }

  /** A new product. Its Uzbek name is asked for before anything else is looked at. */
  static ProductDraft newProduct(Map<String, Object> body) {
    requireUzbekName(body);
    return product(Fields.of(body, PRODUCT_REQUIRED, PRODUCT_OPTIONAL));
  }

  /** A product's new details with the version they were decided on. */
  static ProductChange productChange(Map<String, Object> body) {
    refuseNullUzbekName(body);
    Fields fields = Fields.of(body, with(PRODUCT_REQUIRED, VERSION), PRODUCT_OPTIONAL);
    return new ProductChange(product(fields), version(fields));
  }

  static CategoryDraft newCategory(Map<String, Object> body) {
    requireUzbekName(body);
    return category(Fields.of(body, CATEGORY_REQUIRED, CATEGORY_OPTIONAL));
  }

  static CategoryChange categoryChange(Map<String, Object> body) {
    refuseNullUzbekName(body);
    Fields fields = Fields.of(body, with(CATEGORY_REQUIRED, VERSION), CATEGORY_OPTIONAL);
    CategoryDraft draft = category(fields);
    return new CategoryChange(draft, version(fields));
  }

  /**
   * An uploaded picture with the version of the product it is for.
   *
   * @param contentBase64 the file in base64; what it must decode to is checked where it is stored
   */
  record ImageUpload(String filename, String contentBase64, int version) {}

  static ImageUpload imageUpload(Map<String, Object> body) {
    Fields fields = Fields.exactly(body, "filename", "contentBase64", VERSION);
    String filename = fields.text("filename");
    String content = fields.text("contentBase64");
    if (filename.isEmpty()
        || filename.length() > MAX_FILENAME_LENGTH
        || content.isEmpty()
        || content.length() > MAX_UPLOAD_BASE64_LENGTH) {
      throw invalid();
    }
    return new ImageUpload(filename, content, version(fields));
  }

  /**
   * An uploaded import file.
   *
   * @param contentBase64 the file in base64; what it must decode to is checked where it is read
   */
  record ImportUpload(String filename, String contentBase64) {}

  static ImportUpload importUpload(Map<String, Object> body) {
    Fields fields = Fields.exactly(body, "filename", "contentBase64");
    String filename = fields.text("filename");
    String content = fields.text("contentBase64");
    if (filename.isEmpty()
        || filename.length() > MAX_FILENAME_LENGTH
        || content.isEmpty()
        || content.length() > MAX_UPLOAD_BASE64_LENGTH) {
      throw invalid();
    }
    return new ImportUpload(filename, content);
  }

  /** The token a review answered with, sent back to apply what was reviewed. */
  static String previewToken(Map<String, Object> body) {
    String token = Fields.exactly(body, "previewToken").text("previewToken");
    if (!Tokens.isWellFormed(token)) {
      throw invalid();
    }
    return token;
  }

  /**
   * A personal price being agreed or changed.
   *
   * @param version the version of the price being changed; empty for a first agreement
   */
  record PriceAgreement(Uzs price, Optional<Integer> version) {}

  /** {@code version} must be there: {@code null} says the customer has no such price yet. */
  static PriceAgreement priceAgreement(Map<String, Object> body) {
    Fields fields = Fields.exactly(body, "priceUzs", VERSION);
    Uzs price = money(fields.text("priceUzs"));
    return new PriceAgreement(
        price, fields.isNull(VERSION) ? Optional.empty() : Optional.of(version(fields)));
  }

  /** A package named in an address. */
  static SaleUnit saleUnit(String name) {
    return oneOf(SaleUnit.class, name);
  }

  /** The body of a deletion: the version of the record the administrator was looking at. */
  static int deletion(Map<String, Object> body) {
    return version(Fields.exactly(body, VERSION));
  }

  private static ProductDraft product(Fields fields) {
    String nameRu = optionalName(fields, "nameRu", MAX_PRODUCT_NAME_LENGTH).orElse("");
    String nameUz = optionalName(fields, "nameUz", MAX_PRODUCT_NAME_LENGTH).orElse("");
    Optional<Optional<String>> nameUzc = nullableName(fields, "nameUzc", MAX_PRODUCT_NAME_LENGTH);
    Optional<Optional<String>> nameEn = nullableName(fields, "nameEn", MAX_PRODUCT_NAME_LENGTH);
    requireSomeName(nameRu, nameUz, nameUzc, nameEn);
    Fields prices = fields.object("prices", Set.of("retail", "wholesale"), Set.of());
    try {
      return new ProductDraft(
          text(fields, "sku", MAX_SKU_LENGTH),
          fields.isNull("barcode") ? null : text(fields, "barcode", MAX_BARCODE_LENGTH),
          CatalogParams.uuid(fields.text("categoryId")),
          nameRu,
          nameUz,
          nameUzc,
          nameEn,
          description(fields, "descriptionRu"),
          description(fields, "descriptionUz"),
          new Packaging(
              oneOf(PackType.class, fields.text("packType")),
              positive(fields, "piecesPerBox"),
              fields.isNull("blocksPerBox") ? null : positive(fields, "blocksPerBox"),
              fields.isNull("piecesPerBlock") ? null : positive(fields, "piecesPerBlock")),
          fields.flag("active"),
          priceList(prices, "retail"),
          priceList(prices, "wholesale"),
          fields.has("allowedUnits") ? Optional.of(saleUnits(fields)) : Optional.empty());
    } catch (ApplicationException refused) {
      // Whatever rule of packaging or pricing it broke, to the caller the body is simply invalid.
      throw invalid();
    }
  }

  private static CategoryDraft category(Fields fields) {
    String nameRu = optionalName(fields, "nameRu", MAX_CATEGORY_NAME_LENGTH).orElse("");
    String nameUz = optionalName(fields, "nameUz", MAX_CATEGORY_NAME_LENGTH).orElse("");
    Optional<Optional<String>> nameUzc = nullableName(fields, "nameUzc", MAX_CATEGORY_NAME_LENGTH);
    Optional<Optional<String>> nameEn = nullableName(fields, "nameEn", MAX_CATEGORY_NAME_LENGTH);
    int sortOrder = fields.integer("sortOrder");
    if (sortOrder < 0) {
      throw invalid();
    }
    boolean active = fields.flag("active");
    if (!given(nameRu, nameUz, nameUzc, nameEn).hasAny()) {
      // Reached only without an Uzbek name, and that is the one the shop asks for first.
      throw new ApplicationException(ErrorCode.UZ_NAME_REQUIRED);
    }
    return new CategoryDraft(nameRu, nameUz, nameUzc, nameEn, sortOrder, active);
  }

  /** Something new needs its Uzbek name: missing, {@code null} or blank is told apart. */
  private static void requireUzbekName(Map<String, Object> body) {
    if (body == null) {
      return; // not an object at all: refused as invalid where its fields are read
    }
    Object name = body.get("nameUz");
    if (name == null || name instanceof String text && trim(text).isEmpty()) {
      throw new ApplicationException(ErrorCode.UZ_NAME_REQUIRED);
    }
  }

  /** A change may leave the Uzbek name out, but may not send {@code null} for it. */
  private static void refuseNullUzbekName(Map<String, Object> body) {
    if (body != null && body.containsKey("nameUz") && body.get("nameUz") == null) {
      throw new ApplicationException(ErrorCode.UZ_NAME_REQUIRED);
    }
  }

  private static void requireSomeName(
      String nameRu,
      String nameUz,
      Optional<Optional<String>> nameUzc,
      Optional<Optional<String>> nameEn) {
    if (!given(nameRu, nameUz, nameUzc, nameEn).hasAny()) {
      throw invalid();
    }
  }

  /** The names the request itself carries, whatever is stored. */
  private static CatalogNames given(
      String nameRu,
      String nameUz,
      Optional<Optional<String>> nameUzc,
      Optional<Optional<String>> nameEn) {
    return new CatalogNames(
        nameRu, nameUz, nameUzc.flatMap(n -> n).orElse(null), nameEn.flatMap(n -> n).orElse(null));
  }

  private static PriceList priceList(Fields prices, String tier) {
    Fields list = prices.object(tier, Set.of("BOX"), Set.of("BLOCK", "PIECE"));
    Map<SaleUnit, Uzs> amounts = new EnumMap<>(SaleUnit.class);
    for (SaleUnit unit : SaleUnit.values()) {
      if (list.has(unit.name())) {
        amounts.put(unit, money(list.text(unit.name())));
      }
    }
    return new PriceList(amounts);
  }

  private static Uzs money(String value) {
    if (!MONEY.matcher(value).matches()) {
      throw invalid();
    }
    try {
      return Uzs.of(Long.parseLong(value));
    } catch (NumberFormatException beyondTheLargestAmount) {
      throw invalid();
    }
  }

  private static List<SaleUnit> saleUnits(Fields fields) {
    List<SaleUnit> units =
        fields.texts("allowedUnits").stream().map(unit -> oneOf(SaleUnit.class, unit)).toList();
    if (units.isEmpty() || units.size() > 2) {
      throw invalid();
    }
    return units;
  }

  /** Text without the space around it: something, within {@code max}, on one line. */
  private static String text(Fields fields, String name, int max) {
    String text = trim(fields.text(name));
    if (text.isEmpty() || text.length() > max || CONTROL_CHARACTER.matcher(text).find()) {
      throw invalid();
    }
    return text;
  }

  /** A name that may be blank; empty when the field is left out. */
  private static Optional<String> optionalName(Fields fields, String name, int max) {
    if (!fields.has(name)) {
      return Optional.empty();
    }
    String text = trim(fields.text(name));
    if (text.length() > max || CONTROL_CHARACTER.matcher(text).find()) {
      throw invalid();
    }
    return Optional.of(text);
  }

  /** Left out: empty. {@code null}: holds empty. Text: holds it. */
  private static Optional<Optional<String>> nullableName(Fields fields, String name, int max) {
    if (fields.isNull(name)) {
      return Optional.of(Optional.empty());
    }
    return optionalName(fields, name, max).map(Optional::of);
  }

  private static String description(Fields fields, String name) {
    if (fields.isNull(name)) {
      return null;
    }
    String text = trim(fields.text(name));
    if (text.length() > MAX_DESCRIPTION_LENGTH
        || DESCRIPTION_CONTROL_CHARACTER.matcher(text).find()) {
      throw invalid();
    }
    return text;
  }

  private static int positive(Fields fields, String name) {
    int number = fields.integer(name);
    if (number < 1) {
      throw invalid();
    }
    return number;
  }

  private static int version(Fields fields) {
    return positive(fields, VERSION);
  }

  private static <E extends Enum<E>> E oneOf(Class<E> type, String name) {
    try {
      return Enum.valueOf(type, name);
    } catch (IllegalArgumentException unknown) {
      throw invalid();
    }
  }

  private static boolean isUnsearchable(String text) {
    return text.length() > MAX_SEARCH_LENGTH || CONTROL_CHARACTER.matcher(text).find();
  }

  private static String trim(String text) {
    return Whitespace.trim(text);
  }

  private static Set<String> with(Set<String> names, String another) {
    return Stream.concat(names.stream(), Stream.of(another))
        .collect(Collectors.toUnmodifiableSet());
  }

  private static ApplicationException invalid() {
    return new ApplicationException(ErrorCode.INVALID_REQUEST);
  }
}
