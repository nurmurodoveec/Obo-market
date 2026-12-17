package uz.obo.platform.catalog.domain.importing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.catalog.domain.importing.RowProblem.Code;
import uz.obo.platform.catalog.domain.management.CatalogNames;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

class ImportSheetTest {

  private static final String CATEGORY = "3f0e8a52-5a4f-4d0c-9f43-0c1f6d2b7a11";
  private static final String NO_ROWS = "Import requires 1 to 2000 product rows";
  private static final String WRONG_COLUMNS = "Import headers do not match the template";

  /** A valid type-A row: 12 blocks of 60 pieces. */
  private static Map<String, String> typeA() {
    Map<String, String> row = new LinkedHashMap<>();
    row.put("sku", "CH-001");
    row.put("name_uz", "Shokolad");
    row.put("name_ru", "Шоколад");
    row.put("name_uzc", "Шоколад уз");
    row.put("name_en", "Chocolate");
    row.put("category_id", CATEGORY);
    row.put("pack_type", "A");
    row.put("pieces_per_box", "720");
    row.put("blocks_per_box", "12");
    row.put("pieces_per_block", "60");
    row.put("retail_box_price_uzs", "190000");
    row.put("retail_block_price_uzs", "16000");
    row.put("wholesale_box_price_uzs", "180000");
    row.put("wholesale_block_price_uzs", "15000");
    row.put("barcode", "4780001112223");
    return row;
  }

  /** A valid type-B row with only the columns it must have: 60 pieces in a box. */
  private static Map<String, String> typeB() {
    Map<String, String> row = new LinkedHashMap<>();
    row.put("sku", "WF-001");
    row.put("category_id", CATEGORY);
    row.put("pack_type", "B");
    row.put("pieces_per_box", "60");
    row.put("retail_box_price_uzs", "16000");
    row.put("wholesale_box_price_uzs", "15000");
    return row;
  }

  private static Map<String, String> with(Map<String, String> row, String column, String text) {
    Map<String, String> changed = new LinkedHashMap<>(row);
    changed.put(column, text);
    return changed;
  }

  /** A sheet whose columns are those of its first row. */
  @SafeVarargs
  private static List<SheetLine> sheet(Map<String, String>... rows) {
    List<String> columns = List.copyOf(rows[0].keySet());
    List<SheetLine> lines = new ArrayList<>();
    lines.add(new SheetLine(1, columns));
    for (Map<String, String> row : rows) {
      lines.add(
          new SheetLine(
              lines.size() + 1,
              columns.stream().map(column -> row.getOrDefault(column, "")).toList()));
    }
    return lines;
  }

  private static SheetRow only(Map<String, String> row) {
    List<SheetRow> rows = ImportSheet.read(sheet(row));
    assertThat(rows).hasSize(1);
    return rows.getFirst();
  }

  private static RowProblem problem(String field, Code code) {
    return new RowProblem(field, code);
  }

  private static void assertProblems(Map<String, String> row, RowProblem... expected) {
    SheetRow read = only(row);
    assertThat(read.problems()).as(row.toString()).containsExactlyInAnyOrder(expected);
    assertThat(read.product()).as(row.toString()).isEmpty();
  }

  private static void assertAccepted(Map<String, String> row) {
    SheetRow read = only(row);
    assertThat(read.problems()).as(row.toString()).isEmpty();
    assertThat(read.product()).as(row.toString()).isPresent();
  }

  private static void assertRefused(List<SheetLine> lines, String why) {
    assertThatThrownBy(() -> ImportSheet.read(lines))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(ErrorCode.INVALID_IMPORT_FILE);
              assertThat(refused.getMessage()).isEqualTo(why);
            });
  }

  private static PriceList prices(long box, SaleUnit smaller, long amount) {
    return new PriceList(Map.of(SaleUnit.BOX, Uzs.of(box), smaller, Uzs.of(amount)));
  }

  @Nested
  class TheFileAsAWhole {

    @Test
    void theTemplateIsItsColumnsAndNothingElse() {
      assertThat(ImportSheet.template())
          .isEqualTo(
              "\uFEFFsku,name_uz,name_ru,name_uzc,name_en,category_id,pack_type,pieces_per_box,"
                  + "blocks_per_box,pieces_per_block,retail_box_price_uzs,retail_block_price_uzs,"
                  + "wholesale_box_price_uzs,wholesale_block_price_uzs,barcode\r\n");
    }

    @Test
    void aFilledInTemplateIsAccepted() {
      String columns = ImportSheet.template().substring(1).strip();
      List<String> names = Arrays.asList(columns.split(","));
      Map<String, String> row = typeA();
      assertThat(names).containsExactlyElementsOf(row.keySet());

      assertAccepted(row);
    }

    @Test
    void needsAtLeastOneProductRow() {
      assertRefused(List.of(), NO_ROWS);
      assertRefused(sheet(typeB()).subList(0, 1), NO_ROWS);
    }

    @Test
    void takesTwoThousandRowsAndNotOneMore() {
      List<SheetLine> lines = new ArrayList<>(sheet(typeB()).subList(0, 1));
      List<String> columns = lines.getFirst().cells();
      IntStream.rangeClosed(1, 2001)
          .forEach(n -> {
            Map<String, String> row = with(typeB(), "sku", "WF-" + n);
            lines.add(new SheetLine(n + 1, columns.stream().map(row::get).toList()));
          });

      assertRefused(lines, NO_ROWS);
      List<SheetRow> rows = ImportSheet.read(lines.subList(0, 2001));
      assertThat(rows).hasSize(2000).allMatch(row -> row.product().isPresent());
    }

    @Test
    void theRowLimitIsLookedAtBeforeTheColumns() {
      List<SheetLine> lines = List.of(new SheetLine(1, List.of("anything")));

      assertRefused(lines, NO_ROWS);
    }

    @Test
    void refusesColumnsThatAreNotTheTemplates() {
      for (String required :
          List.of(
              "sku",
              "category_id",
              "pack_type",
              "pieces_per_box",
              "retail_box_price_uzs",
              "wholesale_box_price_uzs")) {
        Map<String, String> without = new LinkedHashMap<>(typeB());
        without.remove(required);
        assertRefused(sheet(without), WRONG_COLUMNS);
      }
      assertRefused(sheet(with(typeB(), "description", "x")), WRONG_COLUMNS);
      assertRefused(sheet(with(typeB(), "", "x")), WRONG_COLUMNS);

      List<SheetLine> twice = new ArrayList<>(sheet(with(typeB(), "barcode", "1")));
      List<String> columns = new ArrayList<>(twice.getFirst().cells());
      columns.set(columns.size() - 1, "SKU");
      twice.set(0, new SheetLine(1, columns));
      assertRefused(twice, WRONG_COLUMNS);
    }

    @Test
    void readsColumnNamesWhateverTheirCaseOrderAndSurroundingSpace() {
      Map<String, String> row = new LinkedHashMap<>();
      row.put(" Barcode ", "4780001112223");
      row.put("WHOLESALE_BOX_PRICE_UZS", "15000");
      row.put("\uFEFFretail_box_price_uzs", "16000");
      row.put("Pieces_Per_Box\u00a0", "60");
      row.put("pack_type", "B");
      row.put("category_id", CATEGORY);
      row.put("\tsku", "WF-001");

      SheetRow read = only(row);

      assertThat(read.problems()).isEmpty();
      assertThat(read.product().orElseThrow().barcode()).contains("4780001112223");
      assertThat(read.sku()).isEqualTo("WF-001");
    }

    @Test
    void takesEveryColumnThereIs() {
      Map<String, String> row = new LinkedHashMap<>(typeB());
      for (String column : typeA().keySet()) {
        row.putIfAbsent(column, "");
      }
      row.put("allowed_units", "BOX");
      row.put("retail_piece_price_uzs", "300");
      row.put("wholesale_piece_price_uzs", "280");
      assertThat(row).hasSize(ImportSheet.MAX_COLUMNS).hasSize(18);

      SheetRow read = only(row);

      assertThat(read.problems()).isEmpty();
      assertThat(read.product().orElseThrow().retail())
          .isEqualTo(prices(16_000, SaleUnit.PIECE, 300));
      assertThat(read.product().orElseThrow().wholesale())
          .isEqualTo(prices(15_000, SaleUnit.PIECE, 280));
    }
  }

  @Nested
  class ARow {

    @Test
    void becomesATypeAProduct() {
      SheetRow read = only(typeA());

      assertThat(read.number()).isEqualTo(2);
      assertThat(read.sku()).isEqualTo("CH-001");
      assertThat(read.problems()).isEmpty();
      assertThat(read.product())
          .contains(
              new ImportRow(
                  "CH-001",
                  Optional.of("4780001112223"),
                  UUID.fromString(CATEGORY),
                  new CatalogNames("Шоколад", "Shokolad", "Шоколад уз", "Chocolate"),
                  Optional.empty(),
                  new Packaging(PackType.A, 720, 12, 60),
                  prices(190_000, SaleUnit.BLOCK, 16_000),
                  prices(180_000, SaleUnit.BLOCK, 15_000),
                  Optional.empty()));
    }

    @Test
    void becomesATypeBProductAndLeavesOpenWhatItDoesNotSay() {
      SheetRow read = only(typeB());

      assertThat(read.product())
          .contains(
              new ImportRow(
                  "WF-001",
                  Optional.empty(),
                  UUID.fromString(CATEGORY),
                  new CatalogNames("", "", null, null),
                  Optional.empty(),
                  new Packaging(PackType.B, 60, null, null),
                  new PriceList(Map.of(SaleUnit.BOX, Uzs.of(16_000))),
                  new PriceList(Map.of(SaleUnit.BOX, Uzs.of(15_000))),
                  Optional.empty()));
    }

    @Test
    void anEmptyCellOfAnOptionalColumnSaysNothing() {
      Map<String, String> row = new LinkedHashMap<>(typeB());
      for (String column :
          List.of(
              "name_uz",
              "name_ru",
              "name_uzc",
              "name_en",
              "blocks_per_box",
              "pieces_per_block",
              "retail_block_price_uzs",
              "wholesale_block_price_uzs",
              "retail_piece_price_uzs",
              "wholesale_piece_price_uzs",
              "allowed_units",
              "barcode")) {
        row.put(column, "  ");
      }

      assertThat(only(row).product()).isEqualTo(only(typeB()).product());
    }

    @Test
    void isReadWithoutTheSpaceAroundItsCells() {
      Map<String, String> spaced = new LinkedHashMap<>();
      typeA().forEach((column, text) -> spaced.put(column, " \t" + text + "\u00a0 "));

      assertThat(only(spaced).product()).isEqualTo(only(typeA()).product());
      assertThat(only(spaced).sku()).isEqualTo("CH-001");
    }

    @Test
    void keepsTheNumberOfItsLine() {
      List<SheetLine> lines = sheet(typeA(), with(typeA(), "sku", "CH-002"));
      List<SheetLine> renumbered =
          List.of(
              lines.get(0),
              new SheetLine(7, lines.get(1).cells()),
              new SheetLine(19, lines.get(2).cells()));

      assertThat(ImportSheet.read(renumbered)).extracting(SheetRow::number).containsExactly(7, 19);
    }

    @Test
    void needsASkuOfOneLineAndUpToEightyCharacters() {
      assertAccepted(with(typeA(), "sku", "x".repeat(80)));
      assertAccepted(with(typeA(), "sku", "Артикул № 7 / қ"));
      for (String sku : List.of("", "x".repeat(81), "CH\u0001001", "CH\n001", "CH\u007f")) {
        assertProblems(with(typeA(), "sku", sku), problem("sku", Code.INVALID_VALUE));
      }
      assertThat(only(with(typeA(), "sku", "x".repeat(81))).sku()).hasSize(81);
    }

    @Test
    void takesNamesOfUpToTwoHundredAndFortyCharactersOnOneLine() {
      Map<String, String> fields =
          Map.of(
              "name_ru", "nameRu", "name_uz", "nameUz", "name_uzc", "nameUzc", "name_en", "nameEn");
      fields.forEach((column, field) -> {
        assertAccepted(with(typeA(), column, "я".repeat(240)));
        assertProblems(with(typeA(), column, "я".repeat(241)), problem(field, Code.INVALID_VALUE));
        assertProblems(with(typeA(), column, "a\tb"), problem(field, Code.INVALID_VALUE));
      });
    }

    @Test
    void needsACategoryIdInItsStandardForm() {
      assertAccepted(with(typeA(), "category_id", CATEGORY.toUpperCase()));
      for (String id :
          List.of(
              "",
              "sweets",
              CATEGORY.replace("-", ""),
              CATEGORY + "0",
              "{" + CATEGORY + "}",
              "3f0e8a52-5a4f-0d0c-9f43-0c1f6d2b7a11")) {
        assertProblems(with(typeA(), "category_id", id), problem("categoryId", Code.INVALID_VALUE));
      }
    }

    @Test
    void needsAPackTypeOfAOrB() {
      for (String type : List.of("", "C", "a", "AB", "A B")) {
        SheetRow read = only(with(typeB(), "pack_type", type));
        assertThat(read.problems()).as(type).containsExactly(problem("packType", Code.PACKAGING));
        assertThat(read.product()).isEmpty();
      }
    }

    @Test
    void saysWhatIsWrongWithTheQuantitiesEvenWhenThePackTypeIsNotKnown() {
      Map<String, String> row = with(with(typeB(), "pack_type", "C"), "pieces_per_box", "sixty");

      assertProblems(
          with(row, "blocks_per_box", "0"),
          problem("packType", Code.PACKAGING),
          problem("piecesPerBox", Code.PACKAGING),
          problem("blocksPerBox", Code.PACKAGING));
      assertProblems(
          with(with(typeB(), "pack_type", ""), "pieces_per_box", ""),
          problem("packType", Code.PACKAGING),
          problem("piecesPerBox", Code.PACKAGING));
    }

    @Test
    void needsWholeQuantitiesThatFitTheDatabase() {
      Map<String, String> large =
          with(
              with(typeB(), "retail_box_price_uzs", "1073741824"),
              "wholesale_box_price_uzs",
              "1073741824");
      assertAccepted(with(large, "pieces_per_box", "2147483647"));
      for (String pieces : List.of("", "0", "-60", "60.0", "6e1", "60 dona", "060", "2147483648")) {
        assertProblems(
            with(typeB(), "pieces_per_box", pieces), problem("piecesPerBox", Code.PACKAGING));
      }
      for (String count : List.of("0", "1.5", "twelve", "2147483648", "99999999999")) {
        assertProblems(
            with(typeA(), "blocks_per_box", count), problem("blocksPerBox", Code.PACKAGING));
        assertProblems(
            with(typeA(), "pieces_per_block", count), problem("piecesPerBlock", Code.PACKAGING));
      }
    }

    @Test
    void aTypeAProductDescribesOneBoxInBlocksAndPieces() {
      assertProblems(with(typeA(), "blocks_per_box", ""), problem("piecesPerBox", Code.PACKAGING));
      assertProblems(
          with(typeA(), "pieces_per_block", ""), problem("piecesPerBox", Code.PACKAGING));
      assertProblems(
          with(typeA(), "pieces_per_box", "721"), problem("piecesPerBox", Code.PACKAGING));
      // 60 000 blocks of 60 000 pieces is more pieces than a box can be said to hold
      Map<String, String> huge =
          with(with(typeA(), "blocks_per_box", "60000"), "pieces_per_block", "60000");
      assertProblems(
          with(huge, "pieces_per_box", "2147483647"), problem("piecesPerBox", Code.PACKAGING));
    }

    @Test
    void aTypeBProductHasNoBlocks() {
      assertProblems(
          with(typeB(), "blocks_per_box", "12"), problem("blocksPerBox", Code.PACKAGING));
      assertProblems(
          with(typeB(), "pieces_per_block", "5"), problem("blocksPerBox", Code.PACKAGING));
    }

    @Test
    void needsBoxPricesInWholeSom() {
      assertAccepted(with(typeB(), "retail_box_price_uzs", "9223372036854775807"));
      for (String tier : List.of("retail", "wholesale")) {
        for (String price :
            List.of(
                "",
                "0",
                "-16000",
                "16000.50",
                "16 000",
                "1.6e4",
                "016000",
                "9223372036854775808",
                "99999999999999999999")) {
          assertProblems(
              with(typeB(), tier + "_box_price_uzs", price),
              problem("prices." + tier + ".BOX", Code.INVALID_VALUE));
        }
      }
    }

    @Test
    void aTypeAProductPricesItsBlockAndNeverItsPiece() {
      for (String tier : List.of("retail", "wholesale")) {
        String block = tier + "_block_price_uzs";
        assertProblems(
            with(typeA(), block, ""), problem("prices." + tier + ".BLOCK", Code.INVALID_VALUE));
        assertProblems(
            with(typeA(), block, "16k"), problem("prices." + tier + ".BLOCK", Code.INVALID_VALUE));
        assertProblems(
            with(typeA(), tier + "_piece_price_uzs", "300"),
            problem("prices." + tier + ".PIECE", Code.INVALID_VALUE));
      }
    }

    @Test
    void aTypeBProductMayPriceItsPieceAndNeverABlock() {
      for (String tier : List.of("retail", "wholesale")) {
        assertAccepted(with(typeB(), tier + "_piece_price_uzs", "300"));
        assertProblems(
            with(typeB(), tier + "_piece_price_uzs", "0"),
            problem("prices." + tier + ".PIECE", Code.INVALID_VALUE));
        assertProblems(
            with(typeB(), tier + "_block_price_uzs", "1600"),
            problem("prices." + tier + ".BLOCK", Code.INVALID_VALUE));
      }
    }

    @Test
    void aPieceMustBeWorthAtLeastOneSomAfterRoundingHalfUp() {
      for (String tier : List.of("retail", "wholesale")) {
        // 60 pieces: 30 so'm is half a so'm a piece and rounds up to one; 29 rounds down to nothing
        assertAccepted(with(typeA(), tier + "_block_price_uzs", "30"));
        assertProblems(
            with(typeA(), tier + "_block_price_uzs", "29"),
            problem("prices." + tier + ".BLOCK", Code.INVALID_VALUE));
        assertAccepted(with(typeB(), tier + "_box_price_uzs", "30"));
        assertProblems(
            with(typeB(), tier + "_box_price_uzs", "29"),
            problem("prices." + tier + ".BOX", Code.INVALID_VALUE));
        // 61 pieces: 30 so'm is less than half a so'm a piece
        Map<String, String> odd = with(typeB(), "pieces_per_box", "61");
        assertAccepted(with(odd, tier + "_box_price_uzs", "31"));
        assertProblems(
            with(odd, tier + "_box_price_uzs", "30"),
            problem("prices." + tier + ".BOX", Code.INVALID_VALUE));
      }
      // the box of a type-A product may cost anything: its pieces are priced through the block
      assertAccepted(with(typeA(), "retail_box_price_uzs", "1"));
    }

    @Test
    void mayChooseThePackagesOnSaleAmongThoseOfItsPackType() {
      assertThat(
              only(with(typeA(), "allowed_units", "BOX|BLOCK"))
                  .product()
                  .orElseThrow()
                  .allowedUnits())
          .contains(List.of(SaleUnit.BOX, SaleUnit.BLOCK));
      assertThat(
              only(with(typeB(), "allowed_units", " PIECE ; BOX "))
                  .product()
                  .orElseThrow()
                  .allowedUnits())
          .contains(List.of(SaleUnit.PIECE, SaleUnit.BOX));
      assertThat(
              only(with(typeB(), "allowed_units", "PIECE")).product().orElseThrow().allowedUnits())
          .contains(List.of(SaleUnit.PIECE));
      for (String units :
          List.of(
              "BOX|BOX",
              "BOX|PIECE|BOX",
              "BOX|BLOCK",
              "BOX|BLOCK|PIECE",
              "CRATE",
              "box",
              "BOX|",
              "|",
              "BOX,PIECE")) {
        assertProblems(
            with(typeB(), "allowed_units", units), problem("allowedUnits", Code.INVALID_VALUE));
      }
      assertProblems(
          with(typeA(), "allowed_units", "BOX|PIECE"), problem("allowedUnits", Code.INVALID_VALUE));
      // what is wrong with the choice is said even when the pack type is not known
      assertThat(only(with(with(typeB(), "pack_type", "C"), "allowed_units", "BOX|BOX")).problems())
          .containsExactlyInAnyOrder(
              problem("packType", Code.PACKAGING), problem("allowedUnits", Code.INVALID_VALUE));
      assertThat(
              only(with(with(typeB(), "pack_type", "C"), "allowed_units", "BOX|BLOCK")).problems())
          .containsExactly(problem("packType", Code.PACKAGING));
    }

    @Test
    void mayHaveABarcodeOfOneLineAndUpToEightyCharacters() {
      assertAccepted(with(typeB(), "barcode", "4".repeat(80)));
      assertProblems(
          with(typeB(), "barcode", "4".repeat(81)), problem("barcode", Code.INVALID_VALUE));
      assertProblems(with(typeB(), "barcode", "478\u0000"), problem("barcode", Code.INVALID_VALUE));
    }

    @Test
    void refusesWhatASpreadsheetProgramWouldRunAsAFormula() {
      assertProblems(
          with(typeA(), "name_ru", "=HYPERLINK(\"http://x\")"), problem("nameRu", Code.FORMULA));
      assertProblems(with(typeA(), "name_uz", "@SUM(A1)"), problem("nameUz", Code.FORMULA));
      assertProblems(with(typeA(), "barcode", "+998901234567"), problem("barcode", Code.FORMULA));
      assertProblems(with(typeA(), "sku", " =CH-001"), problem("sku", Code.FORMULA));
      assertProblems(
          with(typeA(), "pieces_per_box", "=12*60"),
          problem("piecesPerBox", Code.FORMULA),
          problem("piecesPerBox", Code.PACKAGING));
      assertProblems(
          with(typeA(), "retail_box_price_uzs", "+190000"),
          problem("prices.retail.BOX", Code.FORMULA),
          problem("prices.retail.BOX", Code.INVALID_VALUE));
      // a name may hold such a sign anywhere but at its start
      assertAccepted(with(typeA(), "name_ru", "Шоколад = радость + @дом"));
      assertAccepted(with(typeA(), "name_ru", "-10% Шоколад"));
    }

    @Test
    void saysWhenItHasMoreOrFewerCellsThanThereAreColumns() {
      List<SheetLine> lines = sheet(typeB());
      List<String> cells = lines.get(1).cells();
      List<String> longer = new ArrayList<>(cells);
      longer.add("extra");

      for (List<String> wrong : List.of(longer, cells.subList(0, cells.size() - 1))) {
        SheetRow read =
            ImportSheet.read(List.of(lines.getFirst(), new SheetLine(2, wrong))).getFirst();
        assertThat(read.problems()).contains(problem("row", Code.COLUMN_COUNT));
        assertThat(read.product()).isEmpty();
      }
      SheetRow shorter =
          ImportSheet.read(List.of(lines.getFirst(), new SheetLine(2, cells.subList(0, 5))))
              .getFirst();
      assertThat(shorter.problems())
          .containsExactlyInAnyOrder(
              problem("row", Code.COLUMN_COUNT),
              problem("prices.wholesale.BOX", Code.INVALID_VALUE));
    }

    @Test
    void saysEverythingThatIsWrongWithItAtOnceAndEachThingOnce() {
      Map<String, String> row = new LinkedHashMap<>(typeA());
      row.put("sku", "");
      row.put("category_id", "sweets");
      row.put("pieces_per_block", "many");
      row.put("retail_block_price_uzs", "");
      row.put("wholesale_box_price_uzs", "0");
      row.put("barcode", "x".repeat(81));

      assertProblems(
          row,
          problem("sku", Code.INVALID_VALUE),
          problem("categoryId", Code.INVALID_VALUE),
          problem("piecesPerBlock", Code.PACKAGING),
          problem("prices.retail.BLOCK", Code.INVALID_VALUE),
          problem("prices.wholesale.BOX", Code.INVALID_VALUE),
          problem("barcode", Code.INVALID_VALUE));
    }

    @Test
    void theSecondRowWithTheSameSkuIsRefused() {
      List<SheetRow> rows =
          ImportSheet.read(
              sheet(
                  typeA(),
                  with(typeA(), "sku", "ch-001"),
                  with(typeA(), "sku", " CH-001 "),
                  with(typeA(), "sku", ""),
                  with(typeA(), "sku", "")));

      assertThat(rows.get(0).problems()).isEmpty();
      assertThat(rows.get(1).problems()).isEmpty();
      assertThat(rows.get(2).problems()).containsExactly(problem("sku", Code.DUPLICATE_SKU));
      assertThat(rows.get(2).product()).isEmpty();
      assertThat(rows.get(3).problems()).containsExactly(problem("sku", Code.INVALID_VALUE));
      assertThat(rows.get(4).problems()).containsExactly(problem("sku", Code.INVALID_VALUE));
    }

    @Test
    void aProblemSaysWhatItIsInWordsThatAreSafeToShow() {
      assertThat(problem("row", Code.COLUMN_COUNT).message())
          .isEqualTo("The row has an invalid number of columns");
      assertThat(problem("sku", Code.FORMULA).message())
          .isEqualTo("Formula-like values are not accepted");
      assertThat(problem("piecesPerBox", Code.PACKAGING).message())
          .isEqualTo("The package quantities are invalid");
      assertThat(problem("sku", Code.INVALID_VALUE).message())
          .isEqualTo("The field value is invalid");
      assertThat(problem("sku", Code.DUPLICATE_SKU).message())
          .isEqualTo("The SKU is repeated in this file");
      assertThat(problem("categoryId", Code.CATEGORY_NOT_FOUND).message())
          .isEqualTo("The category does not exist");
      assertThat(problem("nameUz", Code.UZ_NAME_REQUIRED).message())
          .isEqualTo("An Uzbek Latin name is required for a new product or a name change");
    }
  }
}
