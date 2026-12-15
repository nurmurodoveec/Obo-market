package uz.obo.platform.ordering.api;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.web.PageParams;
import uz.obo.platform.common.web.PageResponse;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.common.web.Uuids;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireCustomer;
import uz.obo.platform.ordering.application.OrderHistoryService;
import uz.obo.platform.ordering.domain.OrderRecord;
import uz.obo.platform.payment.application.PaymentQr;

/** A customer's own orders. Contract: {@code api/openapi/ordering.yaml}. */
@RestController
@RequestMapping("/api/account/orders")
class AccountOrderController {

  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private final OrderHistoryService orders;
  private final QrPictures pictures;

  AccountOrderController(OrderHistoryService orders, QrPictures pictures) {
    this.orders = orders;
    this.pictures = pictures;
  }

  @GetMapping
  @RequireCustomer
  PageResponse<Map<String, Object>> list(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    PageQuery page = checked(() -> PageParams.of(QueryParams.of(query, "page", "limit")));
    return PageResponse.of(orders.list(session, page), page, AccountOrderController::summary);
  }

  @GetMapping("/{id}")
  @RequireCustomer
  Map<String, Object> detail(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> query) {
    UUID orderId =
        checked(() -> {
          QueryParams.of(query);
          return Uuids.parse(id);
        });
    OrderRecord order = orders.detail(session, orderId);
    Map<String, Object> item = summary(new OrderRecord.Summary(order.receipt(), order.origin()));
    item.put("currentRevision", order.currentRevision());
    item.put("inventoryWorkflow", order.inventoryWorkflow());
    item.put("fulfillment", fulfillment(order));
    item.put("items", order.lines().stream().map(AccountOrderController::line).toList());
    return Map.of("item", item);
  }

  /** Whether this order can be paid by the payment QR right now, and with which image. */
  @GetMapping("/{orderId}/payment-qr")
  @RequireCustomer
  Map<String, Object> paymentQr(
      AuthenticatedSession session,
      @PathVariable String orderId,
      @RequestParam MultiValueMap<String, String> query) {
    UUID id;
    try {
      QueryParams.of(query);
      id = Uuids.parse(orderId);
    } catch (ApplicationException malformed) {
      throw new ApplicationException(
          ErrorCode.INVALID_REQUEST, "The payment QR request is invalid");
    }
    PaymentQr.Status status = orders.paymentQr(session, id);
    Map<String, Object> answer = new LinkedHashMap<>();
    answer.put("available", status.qr().isPresent());
    status
        .qr()
        .ifPresentOrElse(
            qr -> answer.put("asset", QrPictures.describe(qr)),
            () -> answer.put("reason", status.state()));
    return answer;
  }

  @GetMapping("/{orderId}/payment-qr/image/{assetId}")
  @RequireCustomer
  ResponseEntity<byte[]> image(
      AuthenticatedSession session,
      @PathVariable String orderId,
      @PathVariable String assetId,
      @RequestParam MultiValueMap<String, String> query) {
    return picture(session, orderId, assetId, query, false);
  }

  @GetMapping("/{orderId}/payment-qr/download/{assetId}")
  @RequireCustomer
  ResponseEntity<byte[]> download(
      AuthenticatedSession session,
      @PathVariable String orderId,
      @PathVariable String assetId,
      @RequestParam MultiValueMap<String, String> query) {
    return picture(session, orderId, assetId, query, true);
  }

  private ResponseEntity<byte[]> picture(
      AuthenticatedSession session,
      String orderId,
      String assetId,
      MultiValueMap<String, String> query,
      boolean download) {
    return pictures.picture(
        () -> {
          QueryParams.of(query);
          return orders.paymentQrImage(session, Uuids.parse(orderId), Uuids.parse(assetId));
        },
        download);
  }

  private static Map<String, Object> summary(OrderRecord.Summary order) {
    Map<String, Object> summary = new LinkedHashMap<>();
    summary.put("id", order.receipt().id());
    summary.put("number", order.receipt().number());
    summary.put("totalUzs", Long.toString(order.receipt().totalUzs()));
    summary.put("currency", "UZS");
    summary.put("deliveryMethod", order.receipt().deliveryMethod());
    summary.put("status", order.receipt().status());
    summary.put("createdAt", TIMESTAMP.format(order.receipt().createdAt()));
    summary.put("origin", order.origin());
    return summary;
  }

  private static Map<String, Object> fulfillment(OrderRecord order) {
    OrderRecord.Delivery delivery = order.delivery();
    Map<String, Object> fulfillment = new LinkedHashMap<>();
    fulfillment.put("deliveryMethod", order.receipt().deliveryMethod());
    fulfillment.put("contactName", delivery.contactName());
    fulfillment.put("contactPhone", delivery.contactPhone());
    fulfillment.put("carNumber", delivery.carNumber());
    fulfillment.put("deliveryAddress", delivery.deliveryAddress());
    fulfillment.put("deliveryDetails", delivery.deliveryDetails());
    fulfillment.put("note", delivery.note());
    if (delivery.requestedAt() != null) {
      fulfillment.put("requestedAt", TIMESTAMP.format(delivery.requestedAt()));
    }
    return fulfillment;
  }

  /** Optional names and the variant are left out when the order has none. */
  private static Map<String, Object> line(OrderRecord.Line line) {
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("productId", line.productId());
    item.put("sku", line.sku());
    item.put("nameRu", line.nameRu());
    item.put("nameUz", line.nameUz());
    if (line.nameEn() != null && !line.nameEn().isEmpty()) {
      item.put("nameEn", line.nameEn());
    }
    if (line.nameUzc() != null && !line.nameUzc().isEmpty()) {
      item.put("nameUzc", line.nameUzc());
    }
    if (line.variant() != null) {
      item.put("variantId", line.variant().id());
      item.put("variant", line.variant());
    }
    item.put("packType", line.packType());
    item.put("piecesPerBox", line.piecesPerBox());
    item.put("blocksPerBox", line.blocksPerBox());
    item.put("piecesPerBlock", line.piecesPerBlock());
    item.put("unit", line.unit());
    item.put("quantity", line.quantity());
    item.put("unitPriceUzs", Long.toString(line.unitPriceUzs()));
    item.put("lineTotalUzs", Long.toString(line.lineTotalUzs()));
    item.put("fulfilledQuantity", line.fulfilledQuantity());
    item.put("fulfillmentSource", line.fulfillmentSource());
    return item;
  }

  /** Reads request parameters; a malformed one is an invalid checkout request, as elsewhere. */
  private static <T> T checked(java.util.function.Supplier<T> reading) {
    try {
      return reading.get();
    } catch (ApplicationException malformed) {
      if (malformed.code() == ErrorCode.INVALID_REQUEST) {
        throw new ApplicationException(
            ErrorCode.INVALID_REQUEST, "The checkout request is invalid");
      }
      throw malformed;
    }
  }
}
