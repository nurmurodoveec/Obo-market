package uz.obo.platform.identity.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Counts attempts in fixed windows to slow down password guessing. An attempt counts whether or not
 * it succeeds.
 */
public interface AttemptLimiter {

  /**
   * @param key SHA-256 of what is being limited, so the stored key reveals no address or name
   * @param limit attempts allowed within one window
   */
  record Bucket(String key, int limit) {}

  /**
   * @param retryAfterSeconds when not allowed, how long until the fullest window ends
   */
  record Decision(boolean allowed, long retryAfterSeconds) {}

  /** Counts one attempt against every bucket; allowed only when none is over its limit. */
  Decision record(List<Bucket> buckets, Duration window, Instant now);
}
