package uz.obo.platform.catalog.domain.importing;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.catalog.domain.management.CatalogNames;
import uz.obo.platform.catalog.domain.management.ManagedProduct;
import uz.obo.platform.catalog.domain.management.ProductDraft;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * One product as an import file describes it. A file says less than the product form does: it has
 * no descriptions and cannot archive anything, and whatever it leaves empty stays as it is stored.
 *
 * @param barcode empty to keep the stored barcode
 * @param names the names the row gives; a blank one keeps the stored name
 * @param allowedUnits the packages on sale; empty to keep the stored choice
 * @param expectedVersion the version of the product this row was reviewed against; empty when it
 *     was reviewed as a new product
 */
public record ImportRow(
    String sku,
    Optional<String> barcode,
    UUID categoryId,
    CatalogNames names,
    Optional<List<SaleUnit>> allowedUnits,
    Packaging packaging,
    PriceList retail,
    PriceList wholesale,
    Optional<Integer> expectedVersion) {

  private static final int MAX_CODE_LENGTH = 80;
  private static final int MAX_NAME_LENGTH = 240;
  private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\u0000-\\u001f\\u007f]");

  public ImportRow {
    allowedUnits = allowedUnits.map(List::copyOf);
    boolean written =
        isCode(sku)
            && barcode.map(ImportRow::isCode).orElse(true)
            && isName(names.ru())
            && isName(names.uz())
            && (names.uzc() == null || isName(names.uzc()))
            && (names.en() == null || isName(names.en()))
            && expectedVersion.map(version -> version > 0).orElse(true);
    if (!written) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    requireProductRules(sku, categoryId, names, packaging, retail, wholesale, allowedUnits);
  }

  /**
   * The packaging, both price lists and the choice of packages obey a product's own rules. They are
   * {@link ProductDraft}'s to state, so a draft is made of the row for it to check.
   */
  private static void requireProductRules(
      String sku,
      UUID categoryId,
      CatalogNames names,
      Packaging packaging,
      PriceList retail,
      PriceList wholesale,
      Optional<List<SaleUnit>> allowedUnits) {
    new ProductDraft(
        sku,
        null,
        categoryId,
        names.ru(),
        names.uz(),
        Optional.empty(),
        Optional.empty(),
        null,
        null,
        packaging,
        true,
        retail,
        wholesale,
        allowedUnits);
  }

  /**
   * Whether {@code text} can be a SKU or a barcode: something, on one line, of a bounded length.
   */
  static boolean isCode(String text) {
    return !text.isEmpty() && text.length() <= MAX_CODE_LENGTH && isOneLine(text);
  }

  /** Whether {@code text} can be a name; a name may be blank. */
  static boolean isName(String text) {
    return text.length() <= MAX_NAME_LENGTH && isOneLine(text);
  }

  private static boolean isOneLine(String text) {
    return !CONTROL_CHARACTER.matcher(text).find();
  }

  /**
   * This row as the administrator reviews it: every name it leaves blank is the stored one, and it
   * remembers the version of the product it was compared with.
   *
   * @param stored the product with this SKU; empty when the row is a new product
   */
  public ImportRow over(Optional<ManagedProduct> stored) {
    return new ImportRow(
        sku,
        barcode,
        categoryId,
        namesOver(stored),
        allowedUnits,
        packaging,
        retail,
        wholesale,
        stored.map(ManagedProduct::version));
  }

  /**
   * The product as this row leaves it.
   *
   * <p>What a file cannot say is kept from the stored product: its descriptions and whether it is
   * on sale. What the row leaves empty is kept too: the barcode, any name, the packages on sale as
   * long as the pack type stays, and the piece price of a product sold by the piece. An import
   * never clears anything; the product form does that.
   *
   * @param stored the product with this SKU; empty to create one
   */
  public ProductDraft draftOver(Optional<ManagedProduct> stored) {
    CatalogNames merged = namesOver(stored);
    Optional<ManagedProduct> sameType = stored.filter(p -> p.packType() == packaging.type());
    return new ProductDraft(
        sku,
        barcode.or(() -> stored.map(ManagedProduct::barcode)).orElse(null),
        categoryId,
        merged.ru(),
        merged.uz(),
        Optional.of(Optional.ofNullable(merged.uzc())),
        Optional.of(Optional.ofNullable(merged.en())),
        stored.map(ManagedProduct::descriptionRu).orElse(null),
        stored.map(ManagedProduct::descriptionUz).orElse(null),
        packaging,
        stored.map(ManagedProduct::active).orElse(true),
        keepingThePiecePrice(retail, sameType.map(ManagedProduct::retail)),
        keepingThePiecePrice(wholesale, sameType.map(ManagedProduct::wholesale)),
        Optional.of(
            allowedUnits
                .or(() -> sameType.map(ManagedProduct::allowedUnits))
                .orElseGet(packaging::saleUnits)));
  }

  private CatalogNames namesOver(Optional<ManagedProduct> stored) {
    Optional<CatalogNames> kept = stored.map(ManagedProduct::names);
    return new CatalogNames(
        givenOr(names.ru(), kept.map(CatalogNames::ru)).orElse(""),
        givenOr(names.uz(), kept.map(CatalogNames::uz)).orElse(""),
        givenOr(names.uzc(), kept.map(CatalogNames::uzc)).orElse(null),
        givenOr(names.en(), kept.map(CatalogNames::en)).orElse(null));
  }

  private static Optional<String> givenOr(String given, Optional<String> stored) {
    return Optional.ofNullable(given)
        .filter(name -> !name.isEmpty())
        .or(() -> stored.filter(name -> !name.isEmpty()));
  }

  /**
   * Templates older than the piece-price columns have none. A product sold by the piece keeps the
   * piece price it has when the file does not set one.
   */
  private PriceList keepingThePiecePrice(PriceList given, Optional<PriceList> stored) {
    Optional<Uzs> kept = stored.flatMap(prices -> prices.of(SaleUnit.PIECE));
    if (packaging.type() != PackType.B || given.has(SaleUnit.PIECE) || kept.isEmpty()) {
      return given;
    }
    Map<SaleUnit, Uzs> prices = new EnumMap<>(SaleUnit.class);
    prices.putAll(given.prices());
    prices.put(SaleUnit.PIECE, kept.get());
    return new PriceList(prices);
  }
}
