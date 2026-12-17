package uz.obo.platform.catalog.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import uz.obo.platform.catalog.domain.importing.SheetLine;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

class CsvLinesTest {

  private static final String MALFORMED = "CSV structure is invalid";

  private static List<SheetLine> read(String text) {
    return CsvLines.read(text.getBytes(StandardCharsets.UTF_8));
  }

  private static SheetLine line(int number, String... cells) {
    return new SheetLine(number, List.of(cells));
  }

  private static void assertRefused(byte[] file, String why) {
    assertThatThrownBy(() -> CsvLines.read(file))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(ErrorCode.INVALID_IMPORT_FILE);
              assertThat(refused.getMessage()).isEqualTo(why);
            });
  }

  private static void assertMalformed(String text) {
    assertRefused(text.getBytes(StandardCharsets.UTF_8), MALFORMED);
  }

  @Test
  void readsCellsSeparatedByCommasLineByLine() {
    assertThat(read("sku,name_uz,barcode\r\nWF-1,Vafli,478\r\nWF-2,Қанд,\r\n"))
        .containsExactly(
            line(1, "sku", "name_uz", "barcode"),
            line(2, "WF-1", "Vafli", "478"),
            line(3, "WF-2", "Қанд", ""));
  }

  @Test
  void takesEveryKindOfLineEndingAndNoneAtTheEnd() {
    List<SheetLine> expected = List.of(line(1, "a", "b"), line(2, "c", "d"), line(3, "e", "f"));

    assertThat(read("a,b\nc,d\ne,f\n")).isEqualTo(expected);
    assertThat(read("a,b\r\nc,d\r\ne,f\r\n")).isEqualTo(expected);
    assertThat(read("a,b\rc,d\re,f\r")).isEqualTo(expected);
    assertThat(read("a,b\nc,d\r\ne,f")).isEqualTo(expected);
  }

  @Test
  void leavesOutTheMarkASpreadsheetProgramPutsAtTheStart() {
    assertThat(read("\uFEFFsku,name\nWF-1,Vafli"))
        .containsExactly(line(1, "sku", "name"), line(2, "WF-1", "Vafli"));
    // only there; anywhere else it is the cell's own
    assertThat(read("sku\n\uFEFFWF-1").get(1)).isEqualTo(line(2, "\uFEFFWF-1"));
  }

  @Test
  void aQuotedCellMayHoldCommasQuotesAndLineBreaks() {
    assertThat(
            read("sku,name\n\"WF-1\",\"Vafli, \"\"Sharq\"\"\"\n\"\",\"two\r\nlines\"\nlast,\"\"\n"))
        .containsExactly(
            line(1, "sku", "name"),
            line(2, "WF-1", "Vafli, \"Sharq\""),
            line(3, "", "two\r\nlines"),
            line(5, "last", ""));
  }

  @Test
  void countsLinesTheWayAnEditorDoesWhateverIsInsideACell() {
    assertThat(read("a\n\"1\n2\r\n3\r4\"\nb\n\"x\"\r\nc"))
        .extracting(SheetLine::number)
        .containsExactly(1, 2, 6, 7, 8);
  }

  @Test
  void keepsTheSpaceAndTheEmptyCellsOfALine() {
    assertThat(read(" a , b ,\n,,c\nd,,"))
        .containsExactly(line(1, " a ", " b ", ""), line(2, "", "", "c"), line(3, "d", "", ""));
  }

  @Test
  void leavesOutLinesThatHoldNothingAndKeepsTheNumbersOfTheOthers() {
    assertThat(read("a,b\n\n,,\n  , \t\nc,d\n\r\n\"\",\"\"\n"))
        .containsExactly(line(1, "a", "b"), line(5, "c", "d"));
    assertThat(read("")).isEmpty();
    assertThat(read("\uFEFF")).isEmpty();
    assertThat(read("\n\n,\n")).isEmpty();
  }

  @Test
  void refusesAQuoteThatIsNotAroundAWholeCell() {
    assertMalformed("a,b\"c\n");
    assertMalformed("a,5\" nails\n");
    assertMalformed("a,\"b\"c\n");
    assertMalformed("a,\"b\" \n");
    assertMalformed("a,\"b\n");
    assertMalformed("\"");
    assertMalformed("a,\"b\"\"");
  }

  @Test
  void refusesTextThatIsNotUtf8() {
    assertRefused(new byte[] {'a', ',', (byte) 0xff, '\n'}, "CSV must use UTF-8 encoding");
    assertRefused(
        "sku,name\nWF-1,Вафли\n".getBytes(Charset.forName("windows-1251")),
        "CSV must use UTF-8 encoding");
  }

  @Test
  void refusesARecordLongerThanAnyRowOfProductsCouldBe() {
    String longest = "a,\"" + "x".repeat(128 * 1024 - 4) + "\"";
    assertThat(longest).hasSize(128 * 1024);

    assertThat(read("h,h\n" + longest + "\n").get(1).cells().get(1)).hasSize(128 * 1024 - 4);
    assertMalformed("h,h\n" + longest.replace("a,", "ab,") + "\n");
    assertMalformed("h\n" + "x".repeat(128 * 1024 + 1));
    assertMalformed("h\n\"" + "x".repeat(200_000));
  }

  @Test
  void stopsReadingOnceThereAreMoreLinesThanAnImportMayHave() {
    String five = "sku\n" + "x\n".repeat(5000);
    // not even a broken line further down is looked at
    String broken = "sku\n" + "x\n".repeat(2001) + "a\"b\n";

    assertThat(read(five)).hasSize(2002);
    assertThat(read(broken)).hasSize(2002);
    assertThat(read("sku\n" + "x\n".repeat(2000))).hasSize(2001);
    assertMalformed("sku\n" + "x\n".repeat(2000) + "a\"b\n");
  }
}
