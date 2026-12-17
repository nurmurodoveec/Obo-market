package uz.obo.platform.common.upload;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import uz.obo.platform.common.error.ErrorCode;

class UploadedFileTest {

  private static final byte[] FILE = {1, 2, 3, 4, 5};
  private static final String CONTENT = Base64.getEncoder().encodeToString(FILE);

  @Test
  void isTheBytesTheBase64Spells() {
    assertThat(UploadedFile.decode("Mahsulotlar ro‘yxati (2026).xlsx", CONTENT, 5)).isEqualTo(FILE);
    assertThat(UploadedFile.decode("a", "AQ==", 1)).containsExactly(1);
    assertThat(UploadedFile.decode("a", "+/8=", 2)).containsExactly(0xfb, 0xff);
  }

  @Test
  void mayBeAsLargeAsTheCallerAllowsAndNoLarger() {
    assertThat(UploadedFile.decode("a.csv", CONTENT, 5)).hasSize(5);
    assertThat(UploadedFile.decode("a.csv", CONTENT, 6)).hasSize(5);
    assertFailsWith(ErrorCode.INVALID_UPLOAD, () -> UploadedFile.decode("a.csv", CONTENT, 4));
    // three bytes and four share one length of text; only the bytes tell them apart
    assertFailsWith(
        ErrorCode.INVALID_UPLOAD,
        () -> UploadedFile.decode("a.csv", Base64.getEncoder().encodeToString(new byte[4]), 3));
    assertThat(UploadedFile.decode("a.csv", "AAAA", 3)).hasSize(3);
    assertFailsWith(ErrorCode.INVALID_UPLOAD, () -> UploadedFile.decode("a.csv", "AAAAAAAA", 3));
  }

  @Test
  void needsAPlainNameOfUpToAHundredAndSixtyCharacters() {
    assertThat(UploadedFile.decode("x".repeat(160), CONTENT, 5)).isEqualTo(FILE);
    for (String name :
        List.of(
            "",
            "x".repeat(161),
            "dir/a.csv",
            "..\\a.csv",
            "c:a.csv",
            "a\u0000.csv",
            "a\n.csv",
            "a\u001f.csv",
            "a\u007f.csv")) {
      assertFailsWith(ErrorCode.INVALID_UPLOAD, () -> UploadedFile.decode(name, CONTENT, 5));
    }
  }

  @Test
  void needsBase64InItsOneCanonicalSpelling() {
    for (String content :
        List.of(
            "",
            "AQI",
            "AQID BA==",
            "AQIDBAU",
            "AQIDBAU=\n",
            "AQID-_U=",
            "AQIDBAU*",
            "=QIDBAU=",
            "AQIDBA===",
            // decodes to the same bytes, but spells the last one loosely
            "AQIDBAV=",
            "AR==")) {
      assertFailsWith(ErrorCode.INVALID_UPLOAD, () -> UploadedFile.decode("a.csv", content, 5));
    }
  }
}
