package uz.obo.platform.testing;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * The real clock, which a test can move forward to see what happens once time has passed, or stop
 * to see what happens at one instant. Import {@link Configuration} into a test to make the
 * application use it.
 */
public final class MovableClock extends Clock {

  private volatile Duration ahead = Duration.ZERO;
  private volatile Instant held;

  /** From now on the application sees a time {@code duration} later than it really is. */
  public void advance(Duration duration) {
    ahead = ahead.plus(duration);
  }

  /**
   * Stops time at {@code moment}: from now on the application sees exactly that time, plus whatever
   * the test {@link #advance}s it by. For what must be shown to happen at one precise instant.
   */
  public void holdAt(Instant moment) {
    ahead = Duration.ZERO;
    held = moment;
  }

  public void reset() {
    ahead = Duration.ZERO;
    held = null;
  }

  @Override
  public Instant instant() {
    Instant from = held;
    return (from == null ? Instant.now() : from).plus(ahead);
  }

  @Override
  public ZoneId getZone() {
    return ZoneOffset.UTC;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    return this;
  }

  @TestConfiguration
  public static class Configuration {

    @Bean
    @Primary
    MovableClock movableClock() {
      return new MovableClock();
    }
  }
}
