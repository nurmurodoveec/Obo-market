package uz.obo.platform.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

public final class Failures {

  private Failures() {}

  /** Asserts that {@code action} fails with exactly this error code. */
  public static void assertFailsWith(ErrorCode expected, ThrowingCallable action) {
    assertThatThrownBy(action)
        .isInstanceOfSatisfying(
            ApplicationException.class, failure -> assertThat(failure.code()).isEqualTo(expected));
  }
}
