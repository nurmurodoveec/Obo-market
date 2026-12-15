package uz.obo.platform.identity.api;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import uz.obo.platform.identity.application.AuthSettings;

/**
 * The two cookies of this module. Both are readable by the server only, sent on same-site requests
 * only, and in production bound to this exact host over HTTPS (the {@code __Host-} prefix).
 *
 * <ul>
 *   <li>The session cookie carries the session token.
 *   <li>The registration cookie lives ten minutes and proves that a registration was started from a
 *       page of the shop itself. It identifies nobody.
 * </ul>
 */
@Component
class AuthCookies {

  static final Duration REGISTRATION_LIFETIME = Duration.ofMinutes(10);

  private final String sessionName;
  private final String registrationName;
  private final boolean secure;

  AuthCookies(AuthSettings settings) {
    this.secure = settings.secureCookies();
    this.sessionName = secure ? "__Host-obo_session" : "obo_session";
    this.registrationName = secure ? "__Host-obo_registration" : "obo_registration";
  }

  /** The session token, or {@code null} unless the request carries the cookie exactly once. */
  String sessionToken(HttpServletRequest request) {
    return read(request, sessionName);
  }

  String registrationToken(HttpServletRequest request) {
    return read(request, registrationName);
  }

  String session(String token, Instant now, Instant expiresAt) {
    return cookie(sessionName, token, Duration.between(now, expiresAt));
  }

  String registration(String token) {
    return cookie(registrationName, token, REGISTRATION_LIFETIME);
  }

  String clearedSession() {
    return cookie(sessionName, "", Duration.ZERO);
  }

  String clearedRegistration() {
    return cookie(registrationName, "", Duration.ZERO);
  }

  private static String read(HttpServletRequest request, String name) {
    Cookie[] cookies = request.getCookies();
    if (cookies == null) {
      return null;
    }
    List<Cookie> matching =
        Arrays.stream(cookies).filter(cookie -> cookie.getName().equals(name)).toList();
    return matching.size() == 1 ? matching.get(0).getValue() : null;
  }

  private String cookie(String name, String value, Duration maxAge) {
    return ResponseCookie.from(name, value)
        .path("/")
        .httpOnly(true)
        .secure(secure)
        .sameSite("Lax")
        .maxAge(maxAge)
        .build()
        .toString();
  }
}
