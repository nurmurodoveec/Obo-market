package uz.obo.platform.ordering.domain;

import java.time.Instant;

/**
 * What lets a guest check out without an account: a token in an HttpOnly cookie, stored as its
 * SHA-256, and a CSRF token the page sends back with every change.
 */
public record CheckoutContext(
    String tokenHash, String csrfToken, Instant createdAt, Instant expiresAt) {

  public boolean isLiveAt(Instant now) {
    return !createdAt.isAfter(now) && expiresAt.isAfter(now);
  }
}
