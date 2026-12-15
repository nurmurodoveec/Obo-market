package uz.obo.platform.ordering.api;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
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
import uz.obo.platform.common.web.MaxBody;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.identity.application.AuthSettings;
import uz.obo.platform.ordering.application.CheckoutQuote;
import uz.obo.platform.ordering.application.CheckoutService;
import uz.obo.platform.ordering.application.CheckoutService.Admission;
import uz.obo.platform.ordering.application.CheckoutService.Context;
import uz.obo.platform.ordering.domain.CheckoutLimiter.Action;

/** Checkout for guests and customers. Contract: {@code api/openapi/ordering.yaml}. */
@RestController
@RequestMapping("/api/orders")
class CheckoutController {

  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private final CheckoutService checkout;
  private final CheckoutRequests requests;
  private final JsonMapper json;
  private final Clock clock;
  private final String appOrigin;
  private final String guestCookie;
  private final boolean secureCookies;

  CheckoutController(
      CheckoutService checkout,
      CheckoutRequests requests,
      JsonMapper json,
      Clock clock,
      AuthSettings settings) {
    this.checkout = checkout;
    this.requests = requests;
    this.json = json;
    this.clock = clock;
    this.appOrigin = settings.appOrigin();
    this.guestCookie = requests.guestCookieName();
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
            requests.currentCustomer(request),
            requests.guestToken(request),
            request.getRemoteAddr());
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
  @MaxBody(64 * 1024)
  CheckoutQuote quote(
      @RequestBody(required = false) String body,
      @RequestParam MultiValueMap<String, String> query,
      HttpServletRequest request) {
    QueryParams.of(query);
    Admission admission = requests.admit(Action.QUOTE, request);
    QuoteBody quote = read(body);
    return checkout.quote(admission, quote.cart(), quote.fulfillmentDetails());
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
