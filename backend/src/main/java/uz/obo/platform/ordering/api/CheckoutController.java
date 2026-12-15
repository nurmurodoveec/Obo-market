package uz.obo.platform.ordering.api;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.web.Cookies;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.identity.application.AuthService;
import uz.obo.platform.identity.application.AuthSettings;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.ordering.application.CheckoutQuote;
import uz.obo.platform.ordering.application.CheckoutService;
import uz.obo.platform.ordering.application.CheckoutService.Admission;
import uz.obo.platform.ordering.application.CheckoutService.Context;
import uz.obo.platform.ordering.domain.CheckoutLimiter.Action;

/**
 * Checkout for guests and customers. Contract: {@code api/openapi/ordering.yaml}.
 *
 * <p>A signed-in customer checks out under their session. Anyone else is a guest with a checkout
 * context of their own; an expired or invalid session cookie simply makes the browser a guest, it
 * never grants a customer's prices.
 */
@RestController
@RequestMapping("/api/orders")
class CheckoutController {

  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private final CheckoutService checkout;
  private final AuthService auth;
  private final JsonMapper json;
  private final Clock clock;
  private final String appOrigin;
  private final String sessionCookie;
  private final String guestCookie;
  private final boolean secureCookies;

  CheckoutController(
      CheckoutService checkout,
      AuthService auth,
      JsonMapper json,
      Clock clock,
      AuthSettings settings) {
    this.checkout = checkout;
    this.auth = auth;
    this.json = json;
    this.clock = clock;
    this.appOrigin = settings.appOrigin();
    this.sessionCookie = settings.sessionCookieName();
    this.guestCookie = settings.cookieName("obo_checkout");
    this.secureCookies = settings.secureCookies();
  }

  @GetMapping("/context")
  ResponseEntity<Map<String, String>> context(
      @RequestParam MultiValueMap<String, String> query, HttpServletRequest request) {
    QueryParams.of(query);
    String origin = request.getHeader("Origin");
    if ((origin != null && !origin.equals(appOrigin))
        || "cross-site".equals(request.getHeader("Sec-Fetch-Site"))) {
      throw new ApplicationException(ErrorCode.ORIGIN_INVALID);
    }
    Context context =
        checkout.context(
            currentCustomer(request), cookie(request, guestCookie), request.getRemoteAddr());
    ResponseEntity.BodyBuilder response = ResponseEntity.ok();
    context
        .newGuestToken()
        .ifPresent(token ->
            response.header(
                HttpHeaders.SET_COOKIE,
                ResponseCookie.from(guestCookie, token)
                    .path("/")
                    .httpOnly(true)
                    .secure(secureCookies)
                    .sameSite("Lax")
                    .maxAge(Duration.between(clock.instant(), context.expiresAt()))
                    .build()
                    .toString()));
    return response.body(
        Map.of(
            "audience", context.audience(),
            "csrfToken", context.csrfToken(),
            "expiresAt", TIMESTAMP.format(context.expiresAt())));
  }

  /**
   * The body is read by hand, after the buyer has been admitted, so a request without a valid
   * checkout context learns nothing about what a valid cart is.
   */
  @PostMapping("/quote")
  CheckoutQuote quote(
      @RequestBody(required = false) String body,
      @RequestParam MultiValueMap<String, String> query,
      HttpServletRequest request) {
    QueryParams.of(query);
    Admission admission =
        checkout.admit(
            Action.QUOTE,
            currentCustomer(request),
            cookie(request, guestCookie),
            request.getHeader("X-CSRF-Token"),
            request.getRemoteAddr());
    QuoteBody quote = read(body);
    return checkout.quote(admission, quote.cart(), quote.fulfillmentDetails());
  }

  /** The signed-in customer, if the request carries a live session. Staff do not order here. */
  private Optional<AuthenticatedSession> currentCustomer(HttpServletRequest request) {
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

  private QuoteBody read(String body) {
    if (body == null) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST, "The checkout request is invalid");
    }
    try {
      return json.readValue(body, QuoteBody.class);
    } catch (JacksonException malformed) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST, "The checkout request is invalid");
    }
  }
}
