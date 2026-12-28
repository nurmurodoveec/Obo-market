package uz.obo.platform.ordering.api;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.common.web.MaxBody;
import uz.obo.platform.common.web.PageResponse;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireAdministrator;
import uz.obo.platform.identity.application.RequireStaff;
import uz.obo.platform.ordering.application.StaffOrderService;
import uz.obo.platform.ordering.domain.OrderReceipt;
import uz.obo.platform.ordering.domain.OrderRecord;
import uz.obo.platform.ordering.domain.StaffOrder;

/** Orders for the staff who handle them. Contract: {@code api/openapi/ordering.yaml}. */
@RestController
@RequestMapping("/api/admin")
class StaffOrderController {

  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private final StaffOrderService orders;

  StaffOrderController(StaffOrderService orders) {
    this.orders = orders;
  }

  @GetMapping("/overview")
  @RequireAdministrator
  Map<String, Object> overview(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    StaffOrderRequests.noQuery(query);
    return Map.of("item", orders.overview(session));
  }

  @GetMapping("/orders")
  @RequireStaff
  PageResponse<Map<String, Object>> list(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    StaffOrderRequests.Listing listing = StaffOrderRequests.listing(query);
    StaffOrderService.Listing found = orders.list(session, listing.filter(), listing.page());
    return PageResponse.of(
        found.page(), listing.page(), order -> summary(order, found.withMoney()));
  }

  @GetMapping("/orders/{id}")
  @RequireStaff
  Map<String, Object> detail(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> query) {
    StaffOrderRequests.noQuery(query);
    return Map.of("item", detail(orders.detail(session, StaffOrderRequests.id(id))));
  }

  /** The order as the sheet it is gathered from shows it; only once it is confirmed. */
  @GetMapping("/orders/{id}/print")
  @RequireStaff
  Map<String, Object> print(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> query) {
    StaffOrderRequests.noQuery(query);
    return Map.of("item", detail(orders.printable(session, StaffOrderRequests.id(id))));
  }

  @PostMapping("/orders/{id}/transitions")
  @RequireStaff
  Map<String, Object> transition(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody(required = false) Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    StaffOrderRequests.noQuery(query);
    var orderId = StaffOrderRequests.id(id);
    StaffOrderRequests.Transition change = StaffOrderRequests.transition(body);
    return Map.of(
        "item",
        detail(
            orders.transition(
                session, orderId, change.expectedVersion(), change.status(), change.reason())));
  }

  /** Changes how many of each line are ordered and gathered; see {@link StaffOrderService}. */
  @PostMapping("/orders/{id}/corrections")
  @RequireStaff
  @MaxBody(32 * 1024)
  Map<String, Object> correct(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody(required = false) Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    StaffOrderRequests.noQuery(query);
    var orderId = StaffOrderRequests.id(id);
    return Map.of(
        "item", detail(orders.correct(session, orderId, StaffOrderRequests.correction(body))));
  }

  /**
   * The products a new line could be chosen from. Kept at the running system's address; it answers
   * as that system does while its stock workflow is off, with a refusal.
   */
  @GetMapping("/orders/{id}/correction-products")
  @RequireAdministrator
  void correctionProducts(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> query) {
    var orderId = StaffOrderRequests.id(id);
    StaffOrderRequests.productSearch(query);
    orders.productsForNewLine(session, orderId);
  }

  private static Map<String, Object> summary(StaffOrder.Summary order, boolean withMoney) {
    Map<String, Object> item = receipt(order.receipt());
    item.put("origin", order.origin());
    item.put("version", order.version());
    item.put("updatedAt", TIMESTAMP.format(order.updatedAt()));
    item.put("inventoryWorkflow", order.inventoryWorkflow());
    item.put("requestedAt", timestamp(order.requestedAt()));
    item.put("contactName", order.contactName());
    item.put("contactPhone", order.contactPhone());
    item.put("customer", order.customer());
    if (withMoney) {
      item.put("settlementMode", order.settlementMode());
      item.put("paidUzs", order.paidUzs().toString());
      item.put(
          "remainingUzs",
          java.math.BigInteger.valueOf(order.receipt().totalUzs())
              .subtract(order.paidUzs())
              .toString());
    }
    return item;
  }

  private static Map<String, Object> detail(StaffOrder order) {
    Map<String, Object> item = receipt(order.receipt());
    item.put("origin", order.origin());
    item.put("inventoryWorkflow", order.inventoryWorkflow());
    item.put("requestedAt", timestamp(order.delivery().requestedAt()));
    item.put("inventoryCommitted", order.stockCommitted());
    item.put(
        "inventoryAllocations",
        order.allocations().stream().map(StaffOrderController::allocation).toList());
    item.put("currentRevision", order.currentRevision());
    item.put("version", order.version());
    item.put("updatedAt", TIMESTAMP.format(order.updatedAt()));
    item.put("customer", order.customer());
    item.put("fulfillment", fulfillment(order));
    item.put("items", lines(order.lines()));
    item.put("revisions", order.revisions().stream().map(StaffOrderController::revision).toList());
    item.put("events", order.events().stream().map(StaffOrderController::event).toList());
    return item;
  }

  private static Map<String, Object> receipt(OrderReceipt receipt) {
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("id", receipt.id());
    item.put("number", receipt.number());
    item.put("currency", "UZS");
    item.put("totalUzs", Long.toString(receipt.totalUzs()));
    item.put("deliveryMethod", receipt.deliveryMethod());
    item.put("status", receipt.status());
    item.put("createdAt", TIMESTAMP.format(receipt.createdAt()));
    return item;
  }

  private static Map<String, Object> fulfillment(StaffOrder order) {
    OrderRecord.Delivery delivery = order.delivery();
    Map<String, Object> fulfillment = new LinkedHashMap<>();
    fulfillment.put("deliveryMethod", order.receipt().deliveryMethod());
    fulfillment.put("contactName", delivery.contactName());
    fulfillment.put("contactPhone", delivery.contactPhone());
    fulfillment.put("carNumber", delivery.carNumber());
    fulfillment.put("deliveryAddress", delivery.deliveryAddress());
    fulfillment.put("deliveryDetails", delivery.deliveryDetails());
    fulfillment.put("note", delivery.note());
    return fulfillment;
  }

  private static Map<String, Object> revision(StaffOrder.Revision revision) {
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("revision", revision.revision());
    item.put("totalUzs", Long.toString(revision.totalUzs()));
    item.put("actor", revision.actor());
    item.put("reason", revision.reason());
    item.put("createdAt", TIMESTAMP.format(revision.createdAt()));
    item.put("items", lines(revision.lines()));
    return item;
  }

  private static Map<String, Object> event(StaffOrder.Event event) {
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("id", event.id());
    item.put("action", event.action());
    item.put("fromStatus", event.fromStatus());
    item.put("toStatus", event.toStatus());
    item.put("revision", event.revision());
    item.put("reason", event.reason());
    item.put("createdAt", TIMESTAMP.format(event.createdAt()));
    item.put("actor", event.actor());
    item.put("details", event.details());
    return item;
  }

  private static Map<String, Object> allocation(StaffOrder.Allocation allocation) {
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("position", allocation.position());
    item.put("stockItemId", allocation.stockItemId());
    item.put("locationId", allocation.locationId());
    item.put("productId", allocation.productId());
    item.put("quantityPieces", allocation.quantityPieces());
    item.put("code", allocation.code());
    item.put("kind", allocation.kind());
    item.put("names", allocation.names());
    item.put("locationName", allocation.locationName());
    return item;
  }

  private static List<Map<String, Object>> lines(List<StaffOrder.Line> lines) {
    return lines.stream().map(StaffOrderController::line).toList();
  }

  /** The names in the other two languages and the variant are left out when the line has none. */
  private static Map<String, Object> line(StaffOrder.Line numbered) {
    OrderRecord.Line line = numbered.line();
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("position", numbered.position());
    item.put("productId", line.productId());
    item.put("sku", line.sku());
    item.put("nameRu", line.nameRu());
    item.put("nameUz", line.nameUz());
    if (line.nameEn() != null) {
      item.put("nameEn", line.nameEn());
    }
    if (line.nameUzc() != null) {
      item.put("nameUzc", line.nameUzc());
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
    if (line.variant() != null) {
      item.put("variantId", line.variant().id());
      item.put("variant", line.variant());
    }
    return item;
  }

  private static String timestamp(Instant moment) {
    return moment == null ? null : TIMESTAMP.format(moment);
  }
}
