package uz.obo.platform.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/** The size limit on request bodies, including bodies that do not say how long they are. */
class BodyLimitTest {

  static class Handlers {
    public void ordinary() {}

    @MaxBody(8)
    public void small() {}

    @MaxBody(64 * 1024)
    public void large() {}
  }

  @Test
  void aDeclaredLengthOverTheLimitIsRefusedBeforeAnythingIsRead() throws Exception {
    assertRefused(() -> read("small", new byte[9], true));
    assertRefused(() -> read("ordinary", new byte[16 * 1024 + 1], true));
  }

  @Test
  void aBodyWithoutADeclaredLengthIsCutOffOnceItPassesTheLimit() throws Exception {
    assertRefused(() -> read("small", new byte[9], false));
    assertRefused(() -> read("ordinary", new byte[16 * 1024 + 1], false));
  }

  @Test
  void bodiesUpToTheLimitAreReadWhole() throws Exception {
    assertThat(read("small", new byte[8], false)).isEqualTo(8);
    assertThat(read("small", new byte[8], true)).isEqualTo(8);
    assertThat(read("ordinary", new byte[16 * 1024], false)).isEqualTo(16 * 1024);
    assertThat(read("large", new byte[64 * 1024], false)).isEqualTo(64 * 1024);
    assertThat(read("ordinary", new byte[0], true)).isZero();
  }

  private interface Reading {
    int run() throws Exception;
  }

  private static void assertRefused(Reading reading) {
    assertThatThrownBy(reading::run)
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> assertThat(refused.code()).isEqualTo(ErrorCode.REQUEST_TOO_LARGE));
  }

  /** Sends a body through the filter and the interceptor, then reads it as a handler would. */
  private static int read(String handler, byte[] body, boolean declareLength) throws Exception {
    MockHttpServletRequest request =
        new MockHttpServletRequest("POST", "/api/anything") {
          @Override
          public long getContentLengthLong() {
            return declareLength ? body.length : -1;
          }
        };
    request.setContent(body);
    MockHttpServletResponse response = new MockHttpServletResponse();
    HandlerMethod method = new HandlerMethod(new Handlers(), Handlers.class.getMethod(handler));
    AtomicReference<Integer> read = new AtomicReference<>();
    new BodyLimit.Filter()
        .doFilter(
            request,
            response,
            (wrapped, ignored) -> {
              new BodyLimit.Interceptor().preHandle((HttpServletRequest) wrapped, response, method);
              read.set(drain((HttpServletRequest) wrapped));
            });
    return read.get();
  }

  private static int drain(HttpServletRequest request) throws IOException {
    return request.getInputStream().readAllBytes().length;
  }
}
