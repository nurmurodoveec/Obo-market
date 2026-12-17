package uz.obo.platform.catalog.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import uz.obo.platform.catalog.domain.importing.ImportSheet;
import uz.obo.platform.catalog.domain.importing.SheetLine;
import uz.obo.platform.catalog.domain.importing.SheetRow;
import uz.obo.platform.catalog.infrastructure.XlsxArchive.Parts;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.testing.Workbooks;

class XlsxSheetTest {

  private static final String NOT_PLAIN =
      "Spreadsheet cells must contain text or whole numbers, without formulas";
  private static final String UNREADABLE = "The spreadsheet could not be read";
  private static final String TOO_LARGE = "The spreadsheet exceeds import limits";
  private static final String NO_STRINGS = null;

  /** A sheet with this XML for its rows, and these texts for cells to refer to by number. */
  private static List<SheetLine> read(String rows, String... sharedStrings) {
    StringBuilder shared = new StringBuilder("<sst xmlns=\"urn:x\">");
    for (String text : sharedStrings) {
      shared.append("<si><t>").append(text).append("</t></si>");
    }
    return XlsxSheet.read(
        new Parts(Workbooks.partsOf(Workbooks.sheet(rows), shared.append("</sst>").toString())));
  }

  private static List<SheetLine> readStyled(String rows, String styles) {
    Map<String, byte[]> parts = Workbooks.partsOf(Workbooks.sheet(rows), NO_STRINGS);
    Workbooks.put(parts, Workbooks.STYLES, styles);
    return XlsxSheet.read(new Parts(parts));
  }

  private static SheetLine line(int number, String... cells) {
    return new SheetLine(number, List.of(cells));
  }

  private static String number(String at, String value) {
    return "<c r=\"" + at + "\"><v>" + value + "</v></c>";
  }

  private static String row(int number, String cells) {
    return "<row r=\"" + number + "\">" + cells + "</row>";
  }

  private static void assertRefused(String why, Runnable reading) {
    assertThatThrownBy(reading::run)
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(ErrorCode.INVALID_IMPORT_FILE);
              assertThat(refused.getMessage()).isEqualTo(why);
            });
  }

  private static byte[] resource(String name) {
    try (InputStream file = XlsxSheetTest.class.getResourceAsStream("/imports/" + name)) {
      return file.readAllBytes();
    } catch (IOException impossible) {
      throw new UncheckedIOException(impossible);
    }
  }

  @Nested
  class WorkbooksAsProgramsWriteThem {

    private static final String CATEGORY = "3f0e8a52-5a4f-4d0c-9f43-0c1f6d2b7a11";
    private static final List<String> COLUMNS =
        Arrays.asList(ImportSheet.template().substring(1).strip().split(","));

    private void assertTheTwoProducts(List<SheetLine> lines) {
      assertThat(lines)
          .containsExactly(
              new SheetLine(1, COLUMNS),
              line(
                  2,
                  "CH-001",
                  "Shokolad “Alpen”",
                  "Шоколад «Альпен»",
                  "Шоколад",
                  "Chocolate",
                  CATEGORY,
                  "A",
                  "720",
                  "12",
                  "60",
                  "190000",
                  "16000",
                  "180000",
                  "15000",
                  "4780001112223"),
              line(
                  3, "WF-001", "Vafli", "Вафли", "", "", CATEGORY, "B", "60", "", "", "16000", "",
                  "15000", "", ""));
      List<SheetRow> rows = ImportSheet.read(lines);
      assertThat(rows).allMatch(row -> row.problems().isEmpty());
    }

    @Test
    void oneSavedByPythonsOpenpyxlWithABoldHeaderAndAFormattedEmptyRow() {
      assertTheTwoProducts(XlsxSheet.read(XlsxArchive.open(resource("openpyxl.xlsx"))));
    }

    @Test
    void oneSavedByLibreOfficeWhichTurnsABarcodeIntoANumber() {
      assertTheTwoProducts(XlsxSheet.read(XlsxArchive.open(resource("libreoffice.xlsx"))));
    }

    @Test
    void oneMadeByThisProjectsOwnTestHelper() {
      List<List<Object>> rows = new ArrayList<>();
      rows.add(new ArrayList<>(COLUMNS));
      rows.add(Arrays.asList("WF-001", "Vafli & <Sharq>", null, null, null, CATEGORY, "B", 60));

      List<SheetLine> lines = XlsxSheet.read(XlsxArchive.open(Workbooks.xlsx(rows)));

      assertThat(lines.get(1).cells())
          .startsWith("WF-001", "Vafli & <Sharq>", "", "", "", CATEGORY, "B", "60")
          .hasSize(15);
    }
  }

  @Nested
  class Cells {

    @Test
    void textIsReadWhereverItIsKept() {
      String rows =
          row(
              1,
              "<c r=\"A1\" t=\"s\"><v>1</v></c>"
                  + "<c r=\"B1\" t=\"inlineStr\"><is><t>inline</t></is></c>"
                  + "<c r=\"C1\" t=\"str\"><v>plain</v></c>"
                  + "<c r=\"D1\" t=\"s\"><v> 0 </v></c>");

      assertThat(read(rows, "first &amp; &#1178;", "second"))
          .containsExactly(line(1, "second", "inline", "plain", "first & Қ"));
    }

    @Test
    void textInSeveralFontsIsItsPiecesJoinedWithoutPronunciationHints() {
      String rich =
          "<sst xmlns=\"urn:x\"><si><r><rPr><b/></rPr><t>Shoko</t></r><r><t xml:space=\"preserve\">"
              + "lad </t></r><r><t>“Alpen”</t></r><rPh sb=\"0\" eb=\"1\"><t>ショコ</t></rPh>"
              + "<phoneticPr fontId=\"1\"/></si></sst>";
      String rows =
          row(
              1,
              "<c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"inlineStr\"><is><r><t>a</t></r>"
                  + "<rPh><t>x</t></rPh><r><t>b</t></r></is></c>");

      assertThat(XlsxSheet.read(new Parts(Workbooks.partsOf(Workbooks.sheet(rows), rich))))
          .containsExactly(line(1, "Shokolad “Alpen”", "ab"));
    }

    @Test
    void aWholeNumberIsItsDigitsHoweverItIsWritten() {
      String rows =
          row(
              1,
              number("A1", "60")
                  + number("B1", "60.0")
                  + number("C1", "1.9E5")
                  + number("D1", " 16000 ")
                  + number("E1", "9007199254740991")
                  + number("F1", "-9007199254740991")
                  + number("G1", "0")
                  + "<c r=\"H1\" t=\"n\"><v>7</v></c>"
                  + number("I1", "4.780001112223E12"));

      assertThat(read(rows))
          .containsExactly(
              line(
                  1,
                  "60",
                  "60",
                  "190000",
                  "16000",
                  "9007199254740991",
                  "-9007199254740991",
                  "0",
                  "7",
                  "4780001112223"));
    }

    @Test
    void aNumberThatIsNotAWholeOneExactlyIsRefused() {
      for (String value :
          List.of("0.5", "16000.01", "1E-3", "9007199254740992", "-9007199254740992", "1E300")) {
        assertRefused(NOT_PLAIN, () -> read(row(1, number("A1", value))));
      }
      for (String value : List.of("sixty", "NaN", "Infinity", "0x10", "1,5", "1E999999999999")) {
        assertRefused(UNREADABLE, () -> read(row(1, number("A1", value))));
      }
    }

    @Test
    void whatASpreadsheetProgramComputesOrInterpretsIsRefused() {
      for (String cell :
          List.of(
              "<c r=\"A1\"><f>12*60</f><v>720</v></c>",
              "<c r=\"A1\" t=\"str\"><f>CONCAT(\"WF\",\"-1\")</f><v>WF-1</v></c>",
              "<c r=\"A1\"><f/></c>",
              "<c r=\"A1\" t=\"b\"><v>1</v></c>",
              "<c r=\"A1\" t=\"e\"><v>#DIV/0!</v></c>",
              "<c r=\"A1\" t=\"d\"><v>2026-12-17</v></c>",
              "<c r=\"A1\" t=\"x\"><v>1</v></c>")) {
        assertRefused(NOT_PLAIN, () -> read(row(1, cell)));
      }
    }

    @Test
    void aNumberShownAsADateOrATimeIsRefused() {
      String dated = row(1, "<c r=\"A1\" s=\"1\"><v>46373</v></c>");
      for (int builtIn : List.of(14, 15, 16, 17, 18, 19, 20, 21, 22, 27, 36, 45, 46, 47, 50, 58)) {
        assertRefused(NOT_PLAIN, () -> readStyled(dated, Workbooks.styles(Map.of(), 0, builtIn)));
      }
      for (String custom :
          List.of(
              "dd.mm.yyyy",
              "[$-409]d\\-mmm\\-yy;@",
              "yyyy\"-yil\"",
              "h:mm",
              "[h]:mm:ss",
              "mm:ss.0",
              "#,##0;[Red]d")) {
        assertRefused(
            NOT_PLAIN, () -> readStyled(dated, Workbooks.styles(Map.of(164, custom), 0, 164)));
      }
    }

    @Test
    void aNumberShownAsANumberIsReadWhateverItsFormat() {
      String styled =
          row(1, "<c r=\"A1\" s=\"1\"><v>16000</v></c><c r=\"B1\" s=\"0\"><v>60</v></c>");
      for (int builtIn : List.of(0, 1, 3, 4, 9, 10, 11, 13, 23, 26, 37, 44, 48, 49, 59)) {
        assertThat(readStyled(styled, Workbooks.styles(Map.of(), 0, builtIn)))
            .as("format " + builtIn)
            .containsExactly(line(1, "16000", "60"));
      }
      for (String custom :
          List.of(
              "#,##0",
              "#,##0 \"so'm\"",
              "#,##0\\ \\s\\o\\m",
              "[$сўм-843] #,##0",
              "#,##0_);[Red](#,##0)",
              "0.00E+00",
              "General",
              "@")) {
        assertThat(readStyled(styled, Workbooks.styles(Map.of(164, custom, 165, "d"), 0, 164)))
            .as(custom)
            .containsExactly(line(1, "16000", "60"));
      }
    }

    @Test
    void onlyTheStylesOfCellsCountAndOnlyForNumbers() {
      // the first style of the helper's other list is a date, and so is cell style 1
      String styles = Workbooks.styles(Map.of(), 0, 14);
      String rows =
          row(
              1,
              "<c r=\"A1\" s=\"0\"><v>60</v></c>"
                  + "<c r=\"B1\" s=\"1\" t=\"inlineStr\"><is><t>17.12.2026</t></is></c>"
                  + "<c r=\"C1\" s=\"1\"/><c r=\"D1\" s=\"1\"><v></v></c>");

      assertThat(readStyled(rows, styles)).containsExactly(line(1, "60", "17.12.2026"));
      assertRefused(
          UNREADABLE, () -> readStyled(row(1, "<c r=\"A1\" s=\"2\"><v>60</v></c>"), styles));
      // not even when a workbook lists its other styles after the cells' own
      String otherOrder =
          "<styleSheet xmlns=\"urn:x\"><cellXfs><xf numFmtId=\"0\"/><xf numFmtId=\"0\"/></cellXfs>"
              + "<cellStyleXfs><xf numFmtId=\"14\"/></cellStyleXfs></styleSheet>";
      assertThat(readStyled(row(1, "<c r=\"A1\" s=\"1\"><v>60</v></c>"), otherOrder))
          .containsExactly(line(1, "60"));
      assertRefused(
          UNREADABLE, () -> readStyled(row(1, "<c r=\"A1\" s=\"2\"><v>60</v></c>"), otherOrder));
      assertRefused(
          UNREADABLE, () -> readStyled(row(1, "<c r=\"A1\" s=\"x\"><v>60</v></c>"), styles));
    }
  }

  @Nested
  class Rows {

    @Test
    void keepTheirNumbersAndAreAsWideAsTheWidestOfThem() {
      String rows =
          row(3, number("B3", "1") + number("D3", "2"))
              + row(7, number("A7", "3"))
              + row(9, "<c r=\"C9\" t=\"inlineStr\"><is><t>x</t></is></c>");

      assertThat(read(rows))
          .containsExactly(
              line(3, "", "1", "", "2"), line(7, "3", "", "", ""), line(9, "", "", "x", ""));
    }

    @Test
    void thatHoldNothingAreLeftOutHoweverTheyAreFormatted() {
      String rows =
          row(1, number("A1", "1"))
              + row(2, "")
              + row(3, "<c r=\"A3\" s=\"0\"/><c r=\"ZZ3\" s=\"0\"/>")
              + row(4, "<c r=\"A4\" t=\"inlineStr\"><is><t>  </t></is></c>")
              + row(5, "<c r=\"B5\" t=\"s\"><v>0</v></c>")
              + row(1048576, "<c r=\"XFD1048576\"/>");

      assertThat(read(rows, " \t ")).containsExactly(line(1, "1"));
    }

    @Test
    void areFoundWithoutTheNumbersAndReferencesAProgramMayLeaveOut() {
      String rows =
          "<row>"
              + "<c><v>1</v></c><c><v>2</v></c>"
              + "</row>"
              + "<row>"
              + "<c r=\"C2\"><v>3</v></c><c><v>4</v></c>"
              + "</row>"
              + "<row r=\"10\"><c><v>5</v></c></row>"
              + "<row><c><v>6</v></c></row>";

      assertThat(read(rows))
          .containsExactly(
              line(1, "1", "2", "", ""),
              line(2, "", "", "3", "4"),
              line(10, "5", "", "", ""),
              line(11, "6", "", "", ""));
    }

    @Test
    void areReadWhateverPrefixTheWorkbooksXmlUses() {
      String sheet =
          "<x:worksheet xmlns:x=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
              + "<x:sheetData><x:row r=\"1\"><x:c r=\"A1\" t=\"s\"><x:v>0</x:v></x:c>"
              + "<x:c r=\"B1\"><x:v>60</x:v></x:c></x:row></x:sheetData></x:worksheet>";
      String shared = "<x:sst xmlns:x=\"urn:x\"><x:si><x:t>WF-1</x:t></x:si></x:sst>";

      assertThat(XlsxSheet.read(new Parts(Workbooks.partsOf(sheet, shared))))
          .containsExactly(line(1, "WF-1", "60"));
    }

    @Test
    void mayUseEveryColumnAnImportHasAndNoneBeyond() {
      assertThat(read(row(1, number("R1", "1"))).getFirst().cells()).hasSize(18).endsWith("1");
      assertRefused(TOO_LARGE, () -> read(row(1, number("S1", "1"))));
      assertRefused(TOO_LARGE, () -> read(row(1, number("AA1", "1"))));
      // lower case is the same column
      assertThat(read(row(1, number("r1", "1"))).getFirst().cells()).hasSize(18);
    }

    @Test
    void areNotReadPastWhatAnImportMayHave() {
      StringBuilder many = new StringBuilder();
      for (int n = 1; n <= 2002; n++) {
        many.append(row(n, number("A" + n, "1")));
      }
      String broken = row(2003, number("A2003", "sixty"));

      assertThat(read(many + broken)).hasSize(2002);
      assertThat(read(many.toString())).hasSize(2002);
      // one row fewer, and the broken row is still looked at
      String fewer = many.substring(0, many.lastIndexOf("<row"));
      assertThat(read(fewer)).hasSize(2001);
      assertRefused(UNREADABLE, () -> read(fewer + broken));
    }

    @Test
    void anEmptySheetIsNoLines() {
      assertThat(read("")).isEmpty();
      assertThat(XlsxSheet.read(new Parts(Workbooks.partsOf(Workbooks.sheet(""), NO_STRINGS))))
          .isEmpty();
    }
  }

  @Nested
  class ABrokenWorkbook {

    @Test
    void xmlThatIsNotWellFormed() {
      assertRefused(UNREADABLE, () -> read("<row r=\"1\"><c r=\"A1\"><v>1</v></row>"));
      assertRefused(
          UNREADABLE,
          () ->
              XlsxSheet.read(
                  new Parts(Workbooks.partsOf(Workbooks.sheet(""), "<sst><si><t>x</si></sst>"))));
      Map<String, byte[]> parts = Workbooks.partsOf(Workbooks.sheet(""), NO_STRINGS);
      Workbooks.put(parts, Workbooks.STYLES, "<styleSheet><cellXfs><xf numFmtId=\"x\"/>");
      assertRefused(UNREADABLE, () -> XlsxSheet.read(new Parts(parts)));
    }

    @Test
    void aCellThatRefersToATextThatIsNotThere() {
      String cell = row(1, "<c r=\"A1\" t=\"s\"><v>1</v></c>");

      assertThat(read(cell, "zero", "one")).containsExactly(line(1, "one"));
      assertRefused(UNREADABLE, () -> read(cell, "zero"));
      assertRefused(UNREADABLE, () -> read(row(1, "<c r=\"A1\" t=\"s\"><v>-1</v></c>"), "zero"));
      assertRefused(UNREADABLE, () -> read(row(1, "<c r=\"A1\" t=\"s\"><v>x</v></c>"), "zero"));
      assertRefused(UNREADABLE, () -> read(row(1, "<c r=\"A1\" t=\"s\"/>"), "zero"));
      assertRefused(
          UNREADABLE,
          () -> XlsxSheet.read(new Parts(Workbooks.partsOf(Workbooks.sheet(cell), NO_STRINGS))));
    }

    @Test
    void aCellThatSaysItIsSomewhereElse() {
      assertRefused(UNREADABLE, () -> read(row(2, number("A3", "1"))));
      assertRefused(UNREADABLE, () -> read(row(2, number("2A", "1"))));
      assertRefused(UNREADABLE, () -> read(row(2, number("A", "1"))));
      assertRefused(UNREADABLE, () -> read(row(2, number("ABCD2", "1"))));
      assertRefused(UNREADABLE, () -> read("<row r=\"two\">" + number("A2", "1") + "</row>"));
      assertRefused(UNREADABLE, () -> read("<row r=\"99999999999\"></row>"));
    }

    @Test
    void moreTextsThanAFullImportHasCells() {
      String text = "<si><t>x</t></si>";
      String full = "<sst>" + text.repeat(18 * 2001) + "</sst>";
      String over = "<sst>" + text.repeat(18 * 2001 + 1) + "</sst>";
      String rows = row(1, "<c r=\"A1\" t=\"s\"><v>36017</v></c>");

      assertThat(XlsxSheet.read(new Parts(Workbooks.partsOf(Workbooks.sheet(rows), full))))
          .containsExactly(line(1, "x"));
      assertRefused(
          TOO_LARGE,
          () -> XlsxSheet.read(new Parts(Workbooks.partsOf(Workbooks.sheet(rows), over))));
    }
  }
}
