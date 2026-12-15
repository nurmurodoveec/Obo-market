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
 * The cookie that carries the session token: readable by the server only, sent on same-site
 * requests only, and in production bound to this exact host over HTTPS (the {@code __Host-}
 * prefix).
 */
@Component
class SessionCookie {

  private final String name;
  private final boolean secure;

  SessionCookie(AuthSettings settings) {
    this.secure = settings.secureCookies();
    this.name = secure ? "__Host-obo_session" : "obo_session";
  }

  /** The token, or {@code null} unless the request carries the cookie exactly once. */
  String read(HttpServletRequest request) {
    Cookie[] cookies = request.getCookies();
    if (cookies == null) {
      return null;
    }
    List<Cookie> matching =
        Arrays.stream(cookies).filter(cookie -> cookie.getName().equals(name)).toList();
    return matching.size() == 1 ? matching.get(0).getValue() : null;
  }

  String issue(String token, Instant now, Instant expiresAt) {
    return cookie(token, Duration.between(now, expiresAt));
  }

  String clear() {
    return cookie("", Duration.ZERO);
  }

  private String cookie(String value, Duration maxAge) {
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
