package uz.obo.platform.ordering.infrastructure;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.ordering.domain.CheckoutLimiter;

/** One-minute counters in {@code checkout_rate_limits}, shared by every application instance. */
@Component
class JdbcCheckoutLimiter implements CheckoutLimiter {

  private static final Duration WINDOW = Duration.ofMinutes(1);

  private static final String DELETE_SOME_EXPIRED =
      """
      DELETE FROM checkout_rate_limits WHERE key IN (
        SELECT key FROM checkout_rate_limits WHERE expires_at <= :now
        ORDER BY expires_at LIMIT 50 FOR UPDATE SKIP LOCKED)
      """;

  private static final String COUNT_REQUEST =
      """
      INSERT INTO checkout_rate_limits (key, window_start, attempts, expires_at)
      VALUES (:key, :now, 1, :expiresAt)
      ON CONFLICT (key) DO UPDATE SET
        attempts = CASE WHEN checkout_rate_limits.expires_at <= :now
          THEN 1 ELSE LEAST(checkout_rate_limits.attempts::bigint + 1, 2147483647)::integer END,
        window_start = CASE WHEN checkout_rate_limits.expires_at <= :now
          THEN :now ELSE checkout_rate_limits.window_start END,
        expires_at = CASE WHEN checkout_rate_limits.expires_at <= :now
          THEN :expiresAt ELSE checkout_rate_limits.expires_at END
      RETURNING attempts
      """;

  private final JdbcClient jdbc;

  JdbcCheckoutLimiter(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  @Transactional
  public boolean allow(Action action, String clientAddress, String buyerKey, Instant now) {
    jdbc.sql(DELETE_SOME_EXPIRED).param("now", Timestamp.from(now)).update();
    boolean allowed = true;
    if (clientAddress != null) {
      allowed &= count(action, 0, clientAddress, now) <= action.perAddress();
    }
    if (buyerKey != null) {
      allowed &= count(action, 1, buyerKey, now) <= action.perBuyer();
    }
    return allowed;
  }

  /** The stored key is a hash, so the table holds no addresses and no tokens. */
  private int count(Action action, int kind, String identity, Instant now) {
    String key =
        Tokens.sha256(
            "obo:checkout:rate:v1:"
                + action.name().toLowerCase(Locale.ROOT)
                + ":"
                + kind
                + ":"
                + identity);
    return jdbc.sql(COUNT_REQUEST)
        .param("key", key)
        .param("now", Timestamp.from(now))
        .param("expiresAt", Timestamp.from(now.plus(WINDOW)))
        .query(Integer.class)
        .single();
  }
}
