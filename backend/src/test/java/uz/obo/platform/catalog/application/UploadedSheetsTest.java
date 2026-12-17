package uz.obo.platform.catalog.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import uz.obo.platform.catalog.application.UploadedSheets.Sheet;
import uz.obo.platform.catalog.domain.importing.ImportFiles;
import uz.obo.platform.catalog.domain.importing.SheetLine;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

class UploadedSheetsTest {

  private static final String CATEGORY = "3f0e8a52-5a4f-4d0c-9f43-0c1f6d2b7a11";
  private static final List<SheetLine> ONE_PRODUCT =
      List.of(
          new SheetLine(
              1,
              List.of(
                  "sku",
                  "category_id",
                  "pack_type",
                  "pieces_per_box",
                  "retail_box_price_uzs",
                  "wholesale_box_price_uzs")),
          new SheetLine(4, List.of("WF-1", CATEGORY, "B", "60", "16000", "15000")));
  private static final byte[] FILE = "the file".getBytes(StandardCharsets.UTF_8);
  private static final String UPLOAD = Base64.getEncoder().encodeToString(FILE);

  /** What the reader of files was given, and what it answers. */
  private final List<String> read = new ArrayList<>();

  private ImportFiles files =
      (filename, file) -> {
        read.add(filename + ":" + new String(file, StandardCharsets.UTF_8));
        return ONE_PRODUCT;
      };

  private UploadedSheets uploads() {
    return new UploadedSheets((filename, file) -> files.lines(filename, file));
  }

  @Test
  void readsTheDecodedFileUnderItsNameAndRemembersWhichFileItWas() {
    Sheet sheet = uploads().read("Mahsulotlar 2026.XLSX", UPLOAD);

    assertThat(read).containsExactly("Mahsulotlar 2026.XLSX:the file");
    assertThat(sheet.rows()).hasSize(1);
    assertThat(sheet.rows().getFirst().number()).isEqualTo(4);
    assertThat(sheet.rows().getFirst().product()).isPresent();
    // sha256sum of the file's bytes
    assertThat(sheet.sourceHash())
        .isEqualTo("994659de87f727ddcde75df44314f31d7f367b3bff347e852f390530f29720c7");
  }

  @Test
  void refusesAnUploadThatIsNotAFileBeforeAnythingReadsIt() {
    assertFailsWith(ErrorCode.INVALID_UPLOAD, () -> uploads().read("a.csv", "AQI"));
    assertFailsWith(ErrorCode.INVALID_UPLOAD, () -> uploads().read("dir/a.csv", UPLOAD));
    assertFailsWith(ErrorCode.INVALID_UPLOAD, () -> uploads().read("a.csv", ""));
    assertThat(read).isEmpty();
  }

  @Test
  void takesAFileOfFiveMebibytesAndNotAByteMore() {
    String largest = Base64.getEncoder().encodeToString(new byte[5 * 1024 * 1024]);
    String larger = Base64.getEncoder().encodeToString(new byte[5 * 1024 * 1024 + 1]);
    files = (filename, file) -> ONE_PRODUCT;

    assertThat(uploads().read("a.csv", largest).rows()).hasSize(1);
    assertFailsWith(ErrorCode.INVALID_UPLOAD, () -> uploads().read("a.csv", larger));
  }

  @Test
  void passesOnWhyAFileCannotBeImported() {
    files =
        (filename, file) -> {
          throw new ApplicationException(ErrorCode.INVALID_IMPORT_FILE, "CSV structure is invalid");
        };
    assertThatThrownBy(() -> uploads().read("a.csv", UPLOAD))
        .hasMessage("CSV structure is invalid");

    // and the sheet's own rules are applied to what was read
    files = (filename, file) -> ONE_PRODUCT.subList(0, 1);
    assertThatThrownBy(() -> uploads().read("a.csv", UPLOAD))
        .hasMessage("Import requires 1 to 2000 product rows");
  }

  @Test
  void readsTwoFilesAtOnceAndTellsTheThirdToComeBack() throws Exception {
    CountDownLatch bothAtWork = new CountDownLatch(2);
    CountDownLatch finish = new CountDownLatch(1);
    files =
        (filename, file) -> {
          bothAtWork.countDown();
          try {
            finish.await(5, TimeUnit.SECONDS);
          } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
          }
          return ONE_PRODUCT;
        };
    UploadedSheets uploads = uploads();
    ExecutorService readers = Executors.newFixedThreadPool(2);
    try {
      Future<Sheet> first = readers.submit(() -> uploads.read("a.csv", UPLOAD));
      Future<Sheet> second = readers.submit(() -> uploads.read("b.csv", UPLOAD));
      assertThat(bothAtWork.await(5, TimeUnit.SECONDS)).isTrue();

      // refused before its name or content is even looked at
      assertFailsWith(ErrorCode.IMPORT_BUSY, () -> uploads.read("dir/c.csv", "not base64"));

      finish.countDown();
      assertThat(first.get(5, TimeUnit.SECONDS).rows()).hasSize(1);
      assertThat(second.get(5, TimeUnit.SECONDS).rows()).hasSize(1);
      // and once they are done there is room again, also after files that were refused
      files =
          (filename, file) -> {
            throw new ApplicationException(ErrorCode.INVALID_IMPORT_FILE);
          };
      assertFailsWith(ErrorCode.INVALID_IMPORT_FILE, () -> uploads.read("c.csv", UPLOAD));
      assertFailsWith(ErrorCode.INVALID_UPLOAD, () -> uploads.read("c.csv", "AQI"));
      assertFailsWith(ErrorCode.INVALID_IMPORT_FILE, () -> uploads.read("c.csv", UPLOAD));
      files = (filename, file) -> ONE_PRODUCT;
      assertThat(uploads.read("c.csv", UPLOAD).rows()).hasSize(1);
      assertThat(uploads.read("d.csv", UPLOAD).rows()).hasSize(1);
    } finally {
      finish.countDown();
      readers.shutdownNow();
    }
  }
}
