package uz.obo.platform.identity.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/**
 * The session times as {@code application.yml} reads them from the environment. Both systems judge the
 * same session rows, so this backend must be able to be given the running system's values.
 */
class AuthSettingsFromTheEnvironmentTest {

  private final ApplicationContextRunner application =
      new ApplicationContextRunner()
          .withInitializer(new ConfigDataApplicationContextInitializer())
          .withUserConfiguration(Settings.class)
          .withPropertyValues("OBO_APP_ORIGIN=https://shop.test");

  @Test
  void areTheRunningSystemsDefaultsWhenNothingIsSet() {
    application.run(context -> {
      AuthSettings settings = context.getBean(AuthSettings.class);
      assertThat(settings.sessionLifetime()).isEqualTo(Duration.ofHours(8));
      assertThat(settings.idleTimeout()).isEqualTo(Duration.ofMinutes(30));
    });
  }

  @Test
  void areWhatTheEnvironmentSaysInWholeSeconds() {
    application
        .withPropertyValues("OBO_SESSION_TTL_SECONDS=3600", "OBO_SESSION_IDLE_SECONDS=600")
        .run(context -> {
          AuthSettings settings = context.getBean(AuthSettings.class);
          assertThat(settings.sessionLifetime()).isEqualTo(Duration.ofHours(1));
          assertThat(settings.idleTimeout()).isEqualTo(Duration.ofMinutes(10));
          assertThat(settings.usedMarkInterval()).isEqualTo(Duration.ofSeconds(20));
        });
  }

  @Test
  void stopTheApplicationFromStartingWhenTheRunningSystemWouldRefuseThem() {
    for (String[] refused :
        new String[][] {
          {"299", "60"}, // a lifetime under five minutes
          {"86401", "1800"}, // over a day
          {"28800", "59"}, // idle under a minute
          {"28800", "3601"}, // idle over an hour
          {"600", "601"}, // idle longer than the lifetime
          {"8h", "1800"}, // not whole seconds
        }) {
      application
          .withPropertyValues(
              "OBO_SESSION_TTL_SECONDS=" + refused[0], "OBO_SESSION_IDLE_SECONDS=" + refused[1])
          .run(context -> assertThat(context).as(String.join("/", refused)).hasFailed());
    }
  }

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(AuthSettings.class)
  static class Settings {}
}
