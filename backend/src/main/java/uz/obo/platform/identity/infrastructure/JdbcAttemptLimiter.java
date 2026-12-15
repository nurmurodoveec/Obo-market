package uz.obo.platform.identity.infrastructure;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.identity.domain.AttemptLimiter;

/**
 * Fixed-window counters in {@code auth_rate_limit_buckets}, shared by every application instance.
 * Each count is one atomic upsert, so concurrent attempts cannot slip past a limit.
 */
@Component
class JdbcAttemptLimiter implements AttemptLimiter {

  private static final String COUNT_ATTEMPT =
      """
      INSERT INTO auth_rate_limit_buckets (key, window_start, attempts, expires_at)
      VALUES (:key, :now, 1, :expiresAt)
      ON CONFLICT (key) DO UPDATE SET
        window_start = CASE WHEN auth_rate_limit_buckets.window_start <= :cutoff
          THEN :now ELSE auth_rate_limit_buckets.window_start END,
        attempts = CASE WHEN auth_rate_limit_buckets.window_start <= :cutoff
          THEN 1 ELSE LEAST(auth_rate_limit_buckets.attempts::bigint + 1, 2147483647)::integer END,
        expires_at = CASE WHEN auth_rate_limit_buckets.window_start <= :cutoff
          THEN :expiresAt ELSE auth_rate_limit_buckets.expires_at END
      RETURNING attempts, expires_at
      """;

  // SKIP LOCKED keeps concurrent sign-ins from waiting on each other's clean-up.
  private static final String DELETE_SOME_EXPIRED =
      """
      DELETE FROM auth_rate_limit_buckets AS bucket USING (
        SELECT key FROM auth_rate_limit_buckets WHERE expires_at <= :now
        ORDER BY expires_at, key LIMIT 100 FOR UPDATE SKIP LOCKED
      ) AS expired WHERE bucket.key = expired.key
      """;

  private record Count(int attempts, Instant expiresAt) {}

  private final JdbcClient jdbc;

  JdbcAttemptLimiter(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional
  public Decision record(List<Bucket> buckets, Duration window, Instant now) {
    boolean allowed = true;
    long retryAfterSeconds = 0;
    // Always the same order, so two requests sharing buckets cannot deadlock.
    for (Bucket bucket : buckets.stream().sorted(Comparator.comparing(Bucket::key)).toList()) {
      Count count =
          jdbc.sql(COUNT_ATTEMPT)
              .param("key", bucket.key())
              .param("now", Timestamp.from(now))
              .param("expiresAt", Timestamp.from(now.plus(window)))
              .param("cutoff", Timestamp.from(now.minus(window)))
              .query((row, index) ->
                  new Count(row.getInt("attempts"), row.getTimestamp("expires_at").toInstant()))
              .single();
      if (count.attempts() > bucket.limit()) {
        allowed = false;
        long millisLeft = Duration.between(now, count.expiresAt()).toMillis();
        retryAfterSeconds = Math.max(retryAfterSeconds, Math.max(1, (millisLeft + 999) / 1000));
      }
    }
    jdbc.sql(DELETE_SOME_EXPIRED).param("now", Timestamp.from(now)).update();
    return new Decision(allowed, retryAfterSeconds);
  }
}
