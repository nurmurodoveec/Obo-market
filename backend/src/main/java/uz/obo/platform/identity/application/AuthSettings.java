package uz.obo.platform.identity.application;

import java.time.Duration;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Sign-in settings ({@code obo.auth.*}).
 *
 * @param appOrigin the one browser origin allowed to change anything, for example {@code
 *     https://obo.markets}
 * @param secureCookies {@code true} everywhere except plain-HTTP local development
 * @param sessionLifetime a session ends this long after sign-in, however active it is
 * @param idleTimeout a session ends when unused for this long
 * @param concurrentPasswordChecks password hashing is deliberately slow and memory-hungry; more
 *     checks than this at once are refused instead of queued
 */
@ConfigurationProperties("obo.auth")
public record AuthSettings(
    String appOrigin,
    @DefaultValue("true") boolean secureCookies,
    @DefaultValue("8h") Duration sessionLifetime,
    @DefaultValue("30m") Duration idleTimeout,
    @DefaultValue("4") int concurrentPasswordChecks) {

  /** Scheme, host and optional port: exactly what a browser sends in the Origin header. */
  private static final Pattern ORIGIN = Pattern.compile("https?://[A-Za-z0-9.-]+(:[0-9]{1,5})?");

  public AuthSettings {
    if (appOrigin == null || !ORIGIN.matcher(appOrigin).matches()) {
      throw new IllegalArgumentException(
          "obo.auth.app-origin (OBO_APP_ORIGIN) must be an origin such as https://obo.markets");
    }
    boolean lifetimeOk =
        sessionLifetime.compareTo(Duration.ofMinutes(5)) >= 0
            && sessionLifetime.compareTo(Duration.ofHours(24)) <= 0;
    boolean idleOk =
        idleTimeout.compareTo(Duration.ofMinutes(1)) >= 0
            && idleTimeout.compareTo(Duration.ofHours(1)) <= 0
            && idleTimeout.compareTo(sessionLifetime) <= 0;
    if (!lifetimeOk || !idleOk || concurrentPasswordChecks < 1 || concurrentPasswordChecks > 4) {
      throw new IllegalArgumentException("obo.auth session settings are out of range");
    }
  }

  /**
   * The name of the session cookie. With secure cookies it carries the {@code __Host-} prefix,
   * which binds the cookie to this exact host over HTTPS.
   */
  public String sessionCookieName() {
    return cookieName("obo_session");
  }

  /** The name a module's own cookie gets under the same rule, for example {@code obo_checkout}. */
  public String cookieName(String baseName) {
    return secureCookies ? "__Host-" + baseName : baseName;
  }

  /**
   * How long a session's "last used" time is left alone once written. Writing it takes the
   * account's lock and changes the session's row, so writing it for every request makes the
   * requests one page sends together wait for each other, and makes their transactions start over
   * when the row changes under them. A thirtieth of the idle timeout (a minute, by default) leaves
   * that timeout true to within as much: a session nobody uses ends between 29 and 30 thirtieths of
   * it after its last request.
   */
  public Duration usedMarkInterval() {
    return idleTimeout.dividedBy(30);
  }
}
