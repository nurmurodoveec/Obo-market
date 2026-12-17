package uz.obo.platform.catalog.domain.importing;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.catalog.domain.importing.RowProblem.Code;
import uz.obo.platform.catalog.domain.management.CatalogNames;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.text.StandardUuid;
import uz.obo.platform.common.text.Whitespace;

/**
 * The table an import file holds: a line of column names, then one product per line.
 *
 * <p>The file as a whole is refused when its columns are not the template's or it holds no products
 * or too many. Anything wrong with a single row is reported for that row, every problem of it at
 * once, and the other rows are still read: whoever made the file corrects it in one go.
 */
public final class ImportSheet {

  /** The most products one file may hold. */
  public static final int MAX_ROWS = 2000;

  /** The columns of the template, in its order. */
  private static final List<String> TEMPLATE =
      List.of(
          "sku",
          "name_uz",
          "name_ru",
          "name_uzc",
          "name_en",
          "category_id",
          "pack_type",
          "pieces_per_box",
          "blocks_per_box",
          "pieces_per_block",
          "retail_box_price_uzs",
          "retail_block_price_uzs",
          "wholesale_box_price_uzs",
          "wholesale_block_price_uzs",
          "barcode");

  /** Columns a file may add to the template's. */
  private static final List<String> EXTRA =
      List.of("allowed_units", "retail_piece_price_uzs", "wholesale_piece_price_uzs");

  private static final Set<String> REQUIRED =
      Set.of(
          "sku",
          "category_id",
          "pack_type",
          "pieces_per_box",
          "retail_box_price_uzs",
          "wholesale_box_price_uzs");

  /** The most columns a file may have: every column there is. */
  public static final int MAX_COLUMNS = TEMPLATE.size() + EXTRA.size();

  /** What a column is called in a product, where that differs from the column's own name. */
  private static final Map<String, String> FIELD =
      Map.ofEntries(
          Map.entry("name_ru", "nameRu"),
          Map.entry("name_uz", "nameUz"),
          Map.entry("name_en", "nameEn"),
          Map.entry("name_uzc", "nameUzc"),
          Map.entry("allowed_units", "allowedUnits"),
          Map.entry("category_id", "categoryId"),
          Map.entry("pack_type", "packType"),
          Map.entry("pieces_per_box", "piecesPerBox"),
          Map.entry("blocks_per_box", "blocksPerBox"),
          Map.entry("pieces_per_block", "piecesPerBlock"),
          Map.entry("retail_box_price_uzs", "prices.retail.BOX"),
          Map.entry("retail_block_price_uzs", "prices.retail.BLOCK"),
          Map.entry("retail_piece_price_uzs", "prices.retail.PIECE"),
          Map.entry("wholesale_box_price_uzs", "prices.wholesale.BOX"),
          Map.entry("wholesale_block_price_uzs", "prices.wholesale.BLOCK"),
          Map.entry("wholesale_piece_price_uzs", "prices.wholesale.PIECE"));

  private static final Pattern FORMULA_LIKE = Pattern.compile("^[=+@]");
  private static final Pattern QUANTITY = Pattern.compile("[1-9][0-9]{0,9}");
  private static final Pattern MONEY = Pattern.compile("[1-9][0-9]{0,18}");
  private static final Pattern UNIT_SEPARATOR = Pattern.compile("[|;]");

  private ImportSheet() {}

  /**
   * The file to start from: the template's columns and no rows, as CSV that a spreadsheet program
   * opens as UTF-8. No id and no price is filled in for anyone to mistake for a real one.
   */
  public static String template() {
    return "\uFEFF" + String.join(",", TEMPLATE) + "\r\n";
  }

  /**
   * @param lines the file's lines, the column names first
   * @throws ApplicationException {@code INVALID_IMPORT_FILE} when the file holds no product rows or
   *     more than {@link #MAX_ROWS}, or its columns are not the template's
   */
  public static List<SheetRow> read(List<SheetLine> lines) {
    if (lines.size() < 2 || lines.size() > MAX_ROWS + 1) {
      throw refused("Import requires 1 to " + MAX_ROWS + " product rows");
    }
    List<String> columns =
        lines.getFirst().cells().stream()
            .map(name -> Whitespace.trim(name).toLowerCase(Locale.ROOT))
            .toList();
    boolean columnsValid =
        new HashSet<>(columns).size() == columns.size()
            && columns.stream().allMatch(name -> TEMPLATE.contains(name) || EXTRA.contains(name))
            && columns.containsAll(REQUIRED);
    if (!columnsValid) {
      throw refused("Import headers do not match the template");
    }
    Set<String> skus = new HashSet<>();
    return lines.stream().skip(1).map(line -> new Row(line, columns).read(skus)).toList();
  }

  private static ApplicationException refused(String why) {
    return new ApplicationException(ErrorCode.INVALID_IMPORT_FILE, why);
  }

  /** One line being turned into a product, collecting what is wrong with it on the way. */
  private static final class Row {

    private final SheetLine line;
    private final Map<String, String> cells = new HashMap<>();
    private final Set<RowProblem> problems = new LinkedHashSet<>();

    Row(SheetLine line, List<String> columns) {
      this.line = line;
      if (line.cells().size() != columns.size()) {
        problems.add(new RowProblem("row", Code.COLUMN_COUNT));
      }
      for (int at = 0; at < columns.size(); at++) {
        String column = columns.get(at);
        String text = at < line.cells().size() ? Whitespace.trim(line.cells().get(at)) : "";
        cells.put(column, text);
        // A spreadsheet program would run it as a formula when the file is opened again.
        if (FORMULA_LIKE.matcher(text).find()) {
          problems.add(new RowProblem(FIELD.getOrDefault(column, column), Code.FORMULA));
        }
      }
    }

    SheetRow read(Set<String> skusSoFar) {
      String sku = cell("sku");
      require(ImportRow.isCode(sku), "sku", Code.INVALID_VALUE);
      CatalogNames names = names();
      Optional<UUID> category = StandardUuid.parse(cell("category_id"));
      require(category.isPresent(), "category_id", Code.INVALID_VALUE);
      Optional<PackType> type = packType();
      boolean quantitiesRead = quantitiesAreWritten();
      Optional<Packaging> packaging = type.filter(known -> quantitiesRead).flatMap(this::packaging);

      Map<String, PriceList> prices = new HashMap<>();
      for (String tier : List.of("retail", "wholesale")) {
        prices.put(tier, priceList(tier, type, packaging));
      }
      Optional<List<SaleUnit>> units = allowedUnits(type);
      String barcode = cell("barcode");
      require(barcode.isEmpty() || ImportRow.isCode(barcode), "barcode", Code.INVALID_VALUE);
      if (!sku.isEmpty() && !skusSoFar.add(sku)) {
        problems.add(new RowProblem("sku", Code.DUPLICATE_SKU));
      }

      Optional<ImportRow> product = Optional.empty();
      if (problems.isEmpty()) {
        try {
          product =
              Optional.of(
                  new ImportRow(
                      sku,
                      Optional.of(barcode).filter(code -> !code.isEmpty()),
                      category.orElseThrow(),
                      names,
                      units,
                      packaging.orElseThrow(),
                      prices.get("retail"),
                      prices.get("wholesale"),
                      Optional.empty()));
        } catch (ApplicationException broken) {
          // Every rule is checked above with the field it is about; this is only a safety net.
          problems.add(new RowProblem("row", Code.INVALID_VALUE));
        }
      }
      return new SheetRow(line.number(), sku, List.copyOf(problems), product);
    }

    /** The names as written; a name the row leaves empty is no name. */
    private CatalogNames names() {
      for (String column : List.of("name_ru", "name_uz", "name_uzc", "name_en")) {
        require(ImportRow.isName(cell(column)), column, Code.INVALID_VALUE);
      }
      return new CatalogNames(
          cell("name_ru"),
          cell("name_uz"),
          cell("name_uzc").isEmpty() ? null : cell("name_uzc"),
          cell("name_en").isEmpty() ? null : cell("name_en"));
    }

    private Optional<PackType> packType() {
      Optional<PackType> type =
          switch (cell("pack_type")) {
            case "A" -> Optional.of(PackType.A);
            case "B" -> Optional.of(PackType.B);
            default -> Optional.empty();
          };
      require(type.isPresent(), "pack_type", Code.PACKAGING);
      return type;
    }

    /**
     * Whether each of the three quantities is a count or, where it may be, left empty; a problem is
     * noted for each that is not, whatever else is wrong with the row.
     */
    private boolean quantitiesAreWritten() {
      List<String> columns = List.of("pieces_per_box", "blocks_per_box", "pieces_per_block");
      for (String column : columns) {
        boolean missing = column.equals("pieces_per_box") && cell(column).isEmpty();
        require(!missing && isQuantityOrEmpty(cell(column)), column, Code.PACKAGING);
      }
      return columns.stream().noneMatch(this::hasProblem);
    }

    /**
     * The packaging the three quantities describe for this pack type; empty, with the problem
     * noted, when together they describe no box of that type.
     */
    private Optional<Packaging> packaging(PackType type) {
      Integer blocksPerBox = quantity("blocks_per_box");
      Integer piecesPerBlock = quantity("pieces_per_block");
      if (type == PackType.B && (blocksPerBox != null || piecesPerBlock != null)) {
        require(false, "blocks_per_box", Code.PACKAGING);
        return Optional.empty();
      }
      try {
        return Optional.of(
            new Packaging(
                type, Integer.parseInt(cell("pieces_per_box")), blocksPerBox, piecesPerBlock));
      } catch (ApplicationException notOneBox) {
        require(false, "pieces_per_box", Code.PACKAGING);
        return Optional.empty();
      }
    }

    private String cell(String column) {
      return cells.getOrDefault(column, "");
    }

    private void require(boolean valid, String column, Code otherwise) {
      if (!valid) {
        problems.add(new RowProblem(FIELD.getOrDefault(column, column), otherwise));
      }
    }

    private boolean hasProblem(String column) {
      String field = FIELD.getOrDefault(column, column);
      return problems.stream().anyMatch(problem -> problem.field().equals(field));
    }

    /** Whether {@code text} is a count of pieces or blocks that fits the database, or nothing. */
    private static boolean isQuantityOrEmpty(String text) {
      return text.isEmpty()
          || QUANTITY.matcher(text).matches() && Long.parseLong(text) <= Integer.MAX_VALUE;
    }

    /** A count that {@link #isQuantityOrEmpty} accepted; {@code null} when the cell is empty. */
    private Integer quantity(String column) {
      return cell(column).isEmpty() ? null : Integer.valueOf(cell(column));
    }

    /**
     * One price list, with a problem for every price that is not an amount, that the pack type has
     * no use for, that it needs and lacks, or that would leave a single piece worth nothing.
     */
    private PriceList priceList(
        String tier, Optional<PackType> type, Optional<Packaging> packaging) {
      Map<SaleUnit, Uzs> amounts = new EnumMap<>(SaleUnit.class);
      for (SaleUnit unit : SaleUnit.values()) {
        String column = tier + "_" + unit.name().toLowerCase(Locale.ROOT) + "_price_uzs";
        String text = cell(column);
        Optional<Uzs> amount = money(text);
        amount.ifPresent(price -> amounts.put(unit, price));
        boolean expected =
            unit == SaleUnit.BOX || unit == SaleUnit.BLOCK && type.equals(Optional.of(PackType.A));
        boolean unwanted =
            type.isPresent()
                && unit == (type.get() == PackType.A ? SaleUnit.PIECE : SaleUnit.BLOCK);
        boolean valid = text.isEmpty() ? !expected : amount.isPresent() && !unwanted;
        require(valid, column, Code.INVALID_VALUE);
      }
      packaging.ifPresent(pack -> {
        SaleUnit holdsThePieces = pack.type() == PackType.A ? SaleUnit.BLOCK : SaleUnit.BOX;
        int pieces = pack.type() == PackType.A ? pack.piecesPerBlock() : pack.piecesPerBox();
        Uzs price = amounts.get(holdsThePieces);
        if (price != null && price.amount() < (pieces + 1L) / 2) {
          String column =
              tier + "_" + holdsThePieces.name().toLowerCase(Locale.ROOT) + "_price_uzs";
          require(false, column, Code.INVALID_VALUE);
        }
      });
      return new PriceList(amounts);
    }

    private static Optional<Uzs> money(String text) {
      if (!MONEY.matcher(text).matches()) {
        return Optional.empty();
      }
      try {
        return Optional.of(Uzs.of(Long.parseLong(text)));
      } catch (NumberFormatException beyondTheLargestAmount) {
        return Optional.empty();
      }
    }

    /** The packages on sale, when the file has that column and the row fills it in. */
    private Optional<List<SaleUnit>> allowedUnits(Optional<PackType> type) {
      String text = cell("allowed_units");
      if (text.isEmpty()) {
        return Optional.empty();
      }
      List<SaleUnit> units = new ArrayList<>();
      boolean valid = true;
      for (String name : UNIT_SEPARATOR.split(text, -1)) {
        try {
          units.add(SaleUnit.valueOf(Whitespace.trim(name)));
        } catch (IllegalArgumentException unknown) {
          valid = false;
        }
      }
      valid &= new HashSet<>(units).size() == units.size();
      valid &=
          type.map(pack ->
                  (pack == PackType.A
                          ? List.of(SaleUnit.BOX, SaleUnit.BLOCK)
                          : List.of(SaleUnit.BOX, SaleUnit.PIECE))
                      .containsAll(units))
              .orElse(true);
      require(valid, "allowed_units", Code.INVALID_VALUE);
      return valid ? Optional.of(units) : Optional.empty();
    }
  }
}
