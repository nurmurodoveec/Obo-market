package uz.obo.platform.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class AuthSettingsTest {

  private static final Duration EIGHT_HOURS = Duration.ofHours(8);
  private static final Duration HALF_AN_HOUR = Duration.ofMinutes(30);

  @ParameterizedTest
  @ValueSource(strings = {"https://obo.markets", "http://localhost:5173", "https://shop.test:8443"})
  void acceptsABrowserOrigin(String origin) {
    assertThat(settings(origin, EIGHT_HOURS, HALF_AN_HOUR).appOrigin()).isEqualTo(origin);
  }

  /** An unset OBO_APP_ORIGIN arrives as the literal placeholder; the application must not start. */
  @ParameterizedTest
  @NullSource
  @ValueSource(
      strings = {
        "",
        "${OBO_APP_ORIGIN}",
        "obo.markets",
        "https://obo.markets/",
        "https://a b",
        "*"
      })
  void refusesAnythingThatIsNotOneOrigin(String origin) {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> settings(origin, EIGHT_HOURS, HALF_AN_HOUR))
        .withMessageContaining("OBO_APP_ORIGIN");
  }

  @Test
  void refusesSessionTimesOutsideSafeBounds() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> settings("https://obo.markets", Duration.ofHours(25), HALF_AN_HOUR));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> settings("https://obo.markets", EIGHT_HOURS, Duration.ofHours(2)));
    assertThatIllegalArgumentException()
        .isThrownBy(
            () -> settings("https://obo.markets", Duration.ofMinutes(10), Duration.ofMinutes(20)));
  }

  @Test
  void leavesASessionsLastUseAloneForAThirtiethOfTheIdleTimeout() {
    assertThat(settings("https://obo.markets", EIGHT_HOURS, HALF_AN_HOUR).usedMarkInterval())
        .isEqualTo(Duration.ofMinutes(1));
    assertThat(
            settings("https://obo.markets", EIGHT_HOURS, Duration.ofMinutes(1)).usedMarkInterval())
        .isEqualTo(Duration.ofSeconds(2));
    assertThat(settings("https://obo.markets", EIGHT_HOURS, Duration.ofHours(1)).usedMarkInterval())
        .isEqualTo(Duration.ofMinutes(2));
  }

  private static AuthSettings settings(String origin, Duration lifetime, Duration idle) {
    return new AuthSettings(origin, true, lifetime, idle, 4);
  }
}
