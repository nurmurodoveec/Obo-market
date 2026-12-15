package uz.obo.platform.testing;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** What every API test asks of a response. */
public final class ApiResults {

  private ApiResults() {}

  public static String body(MvcTestResult result) {
    try {
      return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    } catch (UnsupportedEncodingException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  /** Asserts the standard error shape: status, code, fixed message, a request id, never cached. */
  public static void assertError(MvcTestResult result, int status, String code, String message) {
    assertThat(result).hasStatus(status).hasHeader("Cache-Control", "no-store");
    assertThat(result).bodyJson().extractingPath("$.error.code").isEqualTo(code);
    assertThat(result).bodyJson().extractingPath("$.error.message").isEqualTo(message);
    assertThat(result).bodyJson().extractingPath("$.error.requestId").asString().hasSize(36);
  }
}
