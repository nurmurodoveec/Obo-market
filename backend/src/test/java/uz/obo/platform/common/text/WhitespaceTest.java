package uz.obo.platform.common.text;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class WhitespaceTest {

  @Test
  void takesAwayEveryKindOfSpaceAroundTheText() {
    String around =
        " \t\n\u000b\f\r\u00a0\u1680\u2000\u2005\u200a\u2028\u2029\u202f\u205f\u3000\ufeff";

    assertThat(Whitespace.trim(around + "Vafli" + around)).isEqualTo("Vafli");
    assertThat(Whitespace.trim(around)).isEmpty();
    assertThat(Whitespace.trim("")).isEmpty();
  }

  @Test
  void leavesTheSpaceInsideTheTextAlone() {
    assertThat(Whitespace.trim("  Vafli \u00a0 «Sharq»\t10 dona  "))
        .isEqualTo("Vafli \u00a0 «Sharq»\t10 dona");
  }

  @Test
  void leavesAloneWhatOnlyLooksLikeSpace() {
    // zero-width space and joiners are not what the existing API trims
    assertThat(Whitespace.trim("\u200bVafli\u200d")).isEqualTo("\u200bVafli\u200d");
    assertThat(Whitespace.trim("\u0000Vafli\u001f")).isEqualTo("\u0000Vafli\u001f");
  }
}
