package uz.obo.platform.common.text;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StandardUuidTest {

  private static final String ID = "3f0e8a52-5a4f-4d0c-9f43-0c1f6d2b7a11";

  @Test
  void readsTheStandardFormInEitherCase() {
    assertThat(StandardUuid.parse(ID)).contains(UUID.fromString(ID));
    assertThat(StandardUuid.parse(ID.toUpperCase())).contains(UUID.fromString(ID));
    for (char version : "12345678".toCharArray()) {
      String id = ID.substring(0, 14) + version + ID.substring(15);
      assertThat(StandardUuid.parse(id)).as(id).contains(UUID.fromString(id));
    }
    for (char variant : "89abAB".toCharArray()) {
      String id = ID.substring(0, 19) + variant + ID.substring(20);
      assertThat(StandardUuid.parse(id)).as(id).contains(UUID.fromString(id));
    }
    assertThat(StandardUuid.parse("00000000-0000-0000-0000-000000000000")).isPresent();
    assertThat(StandardUuid.parse("ffffffff-ffff-ffff-ffff-ffffffffffff")).isPresent();
  }

  @Test
  void readsNothingElseWhereTheJdkWouldGuess() {
    for (String text :
        List.of(
            "",
            "sweets",
            ID.replace("-", ""),
            ID + "0",
            ID.substring(1),
            " " + ID,
            ID + "\n",
            "{" + ID + "}",
            "urn:uuid:" + ID,
            // the JDK reads these as ids
            "1-2-3-4-5",
            "3f0e8a52-5a4f-4d0c-9f43-c1f6d2b7a11",
            // a version or a variant no id has
            "3f0e8a52-5a4f-0d0c-9f43-0c1f6d2b7a11",
            "3f0e8a52-5a4f-9d0c-9f43-0c1f6d2b7a11",
            "3f0e8a52-5a4f-4d0c-7f43-0c1f6d2b7a11",
            "3f0e8a52-5a4f-4d0c-cf43-0c1f6d2b7a11",
            "FFFFFFFF-FFFF-FFFF-FFFF-FFFFFFFFFFFF",
            "3f0e8a52-5a4f-4d0c-9f43-0c1f6d2b7a1g")) {
      assertThat(StandardUuid.parse(text)).as(text).isEmpty();
    }
    assertThat(StandardUuid.parse(null)).isEmpty();
  }
}
