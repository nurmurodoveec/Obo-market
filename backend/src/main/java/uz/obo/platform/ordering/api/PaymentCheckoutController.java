package uz.obo.platform.ordering.api;

import jakarta.servlet.http.HttpServletRequest;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
import uz.obo.platform.common.web.MaxBody;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.common.web.Uuids;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireCustomer;
import uz.obo.platform.ordering.application.OrderView;
import uz.obo.platform.ordering.application.PaymentCheckoutService;
import uz.obo.platform.ordering.application.PaymentCheckoutService.Current;
import uz.obo.platform.ordering.application.PaymentCheckoutService.View;
import uz.obo.platform.payment.application.PaymentQr;
import uz.obo.platform.payment.application.PaymentQr.ActiveQr;

/**
 * A customer's payment step: what to pay, the QR to pay with, and finishing the step. Contract:
 * {@code api/openapi/ordering.yaml}.
 */
@RestController
@RequestMapping("/api/account/payment-checkouts")
class PaymentCheckoutController {

  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private final PaymentCheckoutService checkouts;
  private final PaymentQr paymentQr;
  private final JsonMapper json;

  PaymentCheckoutController(
      PaymentCheckoutService checkouts, PaymentQr paymentQr, JsonMapper json) {
    this.checkouts = checkouts;
    this.paymentQr = paymentQr;
    this.json = json;
  }

  @GetMapping
  @RequireCustomer
  Map<String, Object> current(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    Current current = checkouts.current(session);
    Map<String, Object> answer = new LinkedHashMap<>();
    answer.put("id", current.id().orElse(null));
    answer.put("qrEnabled", current.qrEnabled());
    return answer;
  }

  @GetMapping("/{id}")
  @RequireCustomer
  Map<String, Object> view(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    View view = checkouts.view(session, checkoutId(id));
    Map<String, Object> answer = new LinkedHashMap<>();
    answer.put("id", view.id());
    answer.put("number", view.number());
    answer.put("createdAt", TIMESTAMP.format(view.createdAt()));
    answer.put("expiresAt", TIMESTAMP.format(view.expiresAt()));
    answer.put("status", view.status());
    answer.put("quote", view.quote());
    answer.put("asset", view.asset().map(PaymentCheckoutController::asset).orElse(null));
    return answer;
  }

  /** {@code 200} whether this request created the order or it existed already. */
  @PostMapping("/{id}/finalize")
  @RequireCustomer
  @MaxBody(1024)
  OrderView finalizeCheckout(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody(required = false) String body,
      @RequestParam MultiValueMap<String, String> query,
      HttpServletRequest request) {
    QueryParams.of(query);
    requireEmptyObject(body);
    checkouts.countFinalize(session, request.getRemoteAddr());
    return checkouts.finalize(session, checkoutId(id));
  }

  /** The QR as a picture on the page. */
  @GetMapping("/{id}/image/{assetId}")
  @RequireCustomer
  ResponseEntity<byte[]> image(
      AuthenticatedSession session,
      @PathVariable String id,
      @PathVariable String assetId,
      @RequestParam MultiValueMap<String, String> query) {
    return picture(session, id, assetId, query, false);
  }

  /** The same picture, saved as a file so it can be opened in a banking app. */
  @GetMapping("/{id}/download/{assetId}")
  @RequireCustomer
  ResponseEntity<byte[]> download(
      AuthenticatedSession session,
      @PathVariable String id,
      @PathVariable String assetId,
      @RequestParam MultiValueMap<String, String> query) {
    return picture(session, id, assetId, query, true);
  }

  private ResponseEntity<byte[]> picture(
      AuthenticatedSession session,
      String id,
      String assetId,
      MultiValueMap<String, String> query,
      boolean download) {
    ActiveQr qr;
    try {
      QueryParams.of(query);
      qr = checkouts.pendingQr(session, Uuids.parse(id), Uuids.parse(assetId));
    } catch (ApplicationException failure) {
      if (failure.code() == ErrorCode.INVALID_REQUEST) {
        throw new ApplicationException(
            ErrorCode.INVALID_REQUEST, "The payment QR request is invalid");
      }
      throw failure;
    }
    ContentDisposition disposition =
        (download ? ContentDisposition.attachment() : ContentDisposition.inline())
            .filename("obo-payment-qr.png")
            .build();
    return ResponseEntity.ok()
        .contentType(MediaType.IMAGE_PNG)
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .eTag("\"" + qr.sha256() + "\"")
        .body(paymentQr.image(qr));
  }

  private static Map<String, Object> asset(ActiveQr qr) {
    Map<String, Object> asset = new LinkedHashMap<>();
    asset.put("id", qr.id());
    asset.put("sha256", qr.sha256());
    asset.put("sizeBytes", qr.sizeBytes());
    asset.put("width", qr.width());
    asset.put("height", qr.height());
    asset.put("createdAt", TIMESTAMP.format(qr.createdAt()));
    return asset;
  }

  private static UUID checkoutId(String id) {
    try {
      return Uuids.parse(id);
    } catch (ApplicationException malformed) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST, "The checkout request is invalid");
    }
  }

  private void requireEmptyObject(String body) {
    JsonNode node = null;
    try {
      node = body == null ? null : json.readTree(body);
    } catch (JacksonException malformed) {
      // Reported below, like any other body that is not `{}`.
    }
    if (node == null || !node.isObject() || !node.isEmpty()) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST, "The checkout request is invalid");
    }
  }
}
