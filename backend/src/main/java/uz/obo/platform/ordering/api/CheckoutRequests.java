package uz.obo.platform.ordering.api;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.web.Cookies;
import uz.obo.platform.identity.application.AuthService;
import uz.obo.platform.identity.application.AuthSettings;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.ordering.application.CheckoutService;
import uz.obo.platform.ordering.application.CheckoutService.Admission;
import uz.obo.platform.ordering.domain.CheckoutLimiter.Action;

/**
 * Reads who a checkout request comes from.
 *
 * <p>A signed-in customer checks out under their session. Anyone else is a guest with a checkout
 * context of their own; an expired or invalid session cookie simply makes the browser a guest, it
 * never grants a customer's prices.
 */
@Component
class CheckoutRequests {

  private final CheckoutService checkout;
  private final AuthService auth;
  private final String sessionCookie;
  private final String guestCookie;

  CheckoutRequests(CheckoutService checkout, AuthService auth, AuthSettings settings) {
    this.checkout = checkout;
    this.auth = auth;
    this.sessionCookie = settings.sessionCookieName();
    this.guestCookie = settings.cookieName("obo_checkout");
  }

  String guestCookieName() {
    return guestCookie;
  }

  /** The guest's checkout context token, or {@code null}. */
  String guestToken(HttpServletRequest request) {
    return cookie(request, guestCookie);
  }

  /** Counts the request and checks its CSRF token against the session or the guest context. */
  Admission admit(Action action, HttpServletRequest request) {
    return checkout.admit(
        action,
        currentCustomer(request),
        guestToken(request),
        request.getHeader("X-CSRF-Token"),
        request.getRemoteAddr());
  }

  /** The signed-in customer, if the request carries a live session. Staff do not order here. */
  Optional<AuthenticatedSession> currentCustomer(HttpServletRequest request) {
    String token = cookie(request, sessionCookie);
    if (token == null) {
      return Optional.empty();
    }
    AuthenticatedSession session;
    try {
      session = auth.authenticate(token, Set.of(), false);
    } catch (ApplicationException failure) {
      if (failure.code() == ErrorCode.UNAUTHENTICATED) {
        return Optional.empty();
      }
      throw failure;
    }
    if (!session.isCustomer()) {
      throw new ApplicationException(
          ErrorCode.FORBIDDEN, "Ordering is available to guests and customers");
    }
    return Optional.of(session);
  }

  /** The cookie's value, or {@code null} when it is absent. Sent twice, it is refused outright. */
  private static String cookie(HttpServletRequest request, String name) {
    List<String> values = Cookies.values(request, name);
    if (values.size() > 1) {
      throw new ApplicationException(
          ErrorCode.UNAUTHENTICATED, "A valid checkout context is required");
    }
    return values.isEmpty() ? null : values.get(0);
  }
}
