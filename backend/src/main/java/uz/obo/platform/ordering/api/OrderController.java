package uz.obo.platform.ordering.api;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.common.web.MaxBody;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.common.web.Uuids;
import uz.obo.platform.ordering.application.CheckoutService.Admission;
import uz.obo.platform.ordering.application.OrderService;
import uz.obo.platform.ordering.application.OrderView;
import uz.obo.platform.ordering.application.SubmitResult;
import uz.obo.platform.ordering.domain.CheckoutLimiter.Action;

/** Placing an order from a quote. Contract: {@code api/openapi/ordering.yaml}. */
@RestController
@RequestMapping("/api/orders")
class OrderController {

  private static final long SMALL_BODY = 1024;

  private final OrderService orders;
  private final CheckoutRequests requests;
  private final JsonMapper json;

  OrderController(OrderService orders, CheckoutRequests requests, JsonMapper json) {
    this.orders = orders;
    this.requests = requests;
    this.json = json;
  }

  /**
   * {@code 201} when this request placed the order (or opened the payment step), {@code 200} when
   * it repeats an earlier answer or sends back a fresh quote. As with quoting, the body is read
   * only after the buyer has been admitted.
   */
  @PostMapping
  @MaxBody(SMALL_BODY)
  ResponseEntity<Map<String, Object>> submit(
      @RequestBody(required = false) String body,
      @RequestParam MultiValueMap<String, String> query,
      HttpServletRequest request) {
    QueryParams.of(query);
    Admission admission = requests.admit(Action.SUBMIT, request);
    JsonNode fields = object(body, Set.of("quoteToken", "requestKey", "requirePaymentQr"));
    String quoteToken = text(fields, "quoteToken");
    String requestKey = text(fields, "requestKey");
    JsonNode paymentRequired = fields.get("requirePaymentQr");
    if (!Tokens.isWellFormed(quoteToken)
        || (paymentRequired != null
            && !(paymentRequired.isBoolean() && paymentRequired.asBoolean()))) {
      throw invalid();
    }
    try {
      Uuids.parse(requestKey);
    } catch (ApplicationException malformed) {
      throw invalid();
    }
    SubmitResult result = orders.submit(admission, quoteToken, requestKey, paymentRequired != null);
    Map<String, Object> answer = new LinkedHashMap<>();
    switch (result) {
      case SubmitResult.Placed placed -> {
        answer.put("outcome", "ORDER");
        answer.put("order", placed.order());
      }
      case SubmitResult.Requote requote -> {
        answer.put("outcome", "REQUOTE");
        answer.put("quote", requote.quote());
      }
      case SubmitResult.PaymentRequired payment -> {
        answer.put("outcome", "PAYMENT");
        answer.put("id", payment.id());
      }
    }
    return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(answer);
  }

  /**
   * Lets a guest see the order they placed, by the token they were given for it. The token goes in
   * the body, not the address, so it stays out of logs and history.
   */
  @PostMapping("/public")
  @MaxBody(SMALL_BODY)
  Map<String, Object> guestOrder(
      @RequestBody(required = false) String body,
      @RequestParam MultiValueMap<String, String> query,
      HttpServletRequest request) {
    QueryParams.of(query);
    orders.countGuestLookup(request.getRemoteAddr());
    String token = text(object(body, Set.of("token")), "token");
    if (!Tokens.isWellFormed(token)) {
      throw invalid();
    }
    OrderView order = orders.guestOrder(token);
    Map<String, Object> answer = new LinkedHashMap<>();
    answer.put("number", order.number());
    answer.put("currency", order.currency());
    answer.put("totalUzs", order.totalUzs());
    answer.put("deliveryMethod", order.deliveryMethod());
    answer.put("status", order.status());
    answer.put("createdAt", order.createdAt());
    return answer;
  }

  /** The body as a JSON object with no fields other than {@code allowed}. */
  private JsonNode object(String body, Set<String> allowed) {
    if (body == null) {
      throw invalid();
    }
    JsonNode node;
    try {
      node = json.readTree(body);
    } catch (JacksonException malformed) {
      throw invalid();
    }
    if (node == null || !node.isObject() || !allowed.containsAll(node.propertyNames())) {
      throw invalid();
    }
    return node;
  }

  /** A required string field. */
  private static String text(JsonNode object, String field) {
    JsonNode value = object.get(field);
    if (value == null || !value.isString()) {
      throw invalid();
    }
    return value.asString();
  }

  private static ApplicationException invalid() {
    return new ApplicationException(ErrorCode.INVALID_REQUEST, "The checkout request is invalid");
  }
}
