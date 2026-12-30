package uz.obo.platform.payment.api;

import java.math.BigInteger;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.common.web.PageResponse;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireAdministrator;
import uz.obo.platform.payment.application.FinanceService;
import uz.obo.platform.payment.domain.Finance;

/** Money received and owed, for the administrator. Contract: {@code api/openapi/payment.yaml}. */
@RestController
@RequestMapping("/api/admin/finance")
class FinanceController {

  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private final FinanceService finance;

  FinanceController(FinanceService finance) {
    this.finance = finance;
  }

  @GetMapping("/customers")
  @RequireAdministrator
  PageResponse<Map<String, Object>> customers(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    FinanceRequests.CustomerListing listing = FinanceRequests.customers(query);
    return PageResponse.of(
        finance.customers(session, listing.search(), listing.page()),
        listing.page(),
        found -> {
          Map<String, Object> item = customer(found.customer());
          item.put("balanceUzs", found.balanceUzs().toString());
          return item;
        });
  }

  /** What an operation recorded; for a client that sent one and did not get the answer. */
  @GetMapping("/operations/{id}")
  @RequireAdministrator
  Map<String, Object> operation(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> query) {
    FinanceRequests.noQuery(query);
    return receipt(finance.operation(session, FinanceRequests.id(id)));
  }

  @GetMapping("/customers/{id}")
  @RequireAdministrator
  Map<String, Object> customer(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> query) {
    var customerId = FinanceRequests.id(id);
    FinanceRequests.Period period = FinanceRequests.period(query);
    FinanceService.Account account =
        finance.customer(session, customerId, period.from(), period.to(), period.page());
    PageResponse<Map<String, Object>> entries =
        PageResponse.of(account.entries(), period.page(), FinanceController::entry);
    Map<String, Object> answer = new LinkedHashMap<>();
    answer.put("customer", customer(account.customer()));
    answer.put("balanceUzs", account.balanceUzs().toString());
    answer.put("openingRecorded", account.openingRecorded());
    answer.put("entries", entries.items());
    answer.put("pagination", entries.pagination());
    return answer;
  }

  @GetMapping("/customers/{id}/payments")
  @RequireAdministrator
  PageResponse<Map<String, Object>> payments(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> query) {
    var customerId = FinanceRequests.id(id);
    FinanceRequests.Period period = FinanceRequests.period(query);
    return PageResponse.of(
        finance.payments(session, customerId, period.from(), period.to(), period.page()),
        period.page(),
        FinanceController::payment);
  }

  @GetMapping("/orders/{id}")
  @RequireAdministrator
  Map<String, Object> order(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> query) {
    FinanceRequests.noQuery(query);
    Finance.OrderFinance order = finance.order(session, FinanceRequests.id(id));
    BigInteger paid = order.paidUzs();
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("orderId", order.orderId());
    item.put("number", order.number());
    item.put("status", order.status());
    item.put("version", order.version());
    item.put("currentRevision", order.currentRevision());
    item.put("totalUzs", Long.toString(order.totalUzs()));
    item.put("customerId", order.customerId());
    item.put("customerVersion", order.customerVersion());
    item.put("paidUzs", paid.toString());
    item.put("remainingUzs", BigInteger.valueOf(order.totalUzs()).subtract(paid).toString());
    item.put("settlement", order.settlement() == null ? null : settlement(order.settlement()));
    item.put("payments", order.payments().stream().map(FinanceController::payment).toList());
    return Map.of("item", item);
  }

  /** Records a completed order as paid for; see {@link FinanceService#settle}. */
  @PostMapping("/orders/{id}/settlement")
  @RequireAdministrator
  Map<String, Object> settle(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody(required = false) Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    FinanceRequests.noQuery(query);
    var orderId = FinanceRequests.id(id);
    return receipt(finance.settle(session, orderId, FinanceRequests.settlement(body)));
  }

  /** Records a debt from before these records; see {@link FinanceService#opening}. */
  @PostMapping("/customers/{id}/opening")
  @RequireAdministrator
  Map<String, Object> opening(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody(required = false) Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    FinanceRequests.noQuery(query);
    var customerId = FinanceRequests.id(id);
    return receipt(finance.opening(session, customerId, FinanceRequests.opening(body)));
  }

  /** Records a payment of what a customer owes; see {@link FinanceService#pay}. */
  @PostMapping("/customers/{id}/payments")
  @RequireAdministrator
  Map<String, Object> pay(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody(required = false) Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    FinanceRequests.noQuery(query);
    var customerId = FinanceRequests.id(id);
    return receipt(finance.pay(session, customerId, FinanceRequests.debtPayment(body)));
  }

  /** Raises or lowers what a customer owes; see {@link FinanceService#adjust}. */
  @PostMapping("/customers/{id}/adjustments")
  @RequireAdministrator
  Map<String, Object> adjust(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody(required = false) Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    FinanceRequests.noQuery(query);
    var customerId = FinanceRequests.id(id);
    return receipt(finance.adjust(session, customerId, FinanceRequests.adjustment(body)));
  }

  /** Records what a payment really was; see {@link FinanceService#correct}. */
  @PostMapping("/payments/{id}/corrections")
  @RequireAdministrator
  Map<String, Object> correct(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody(required = false) Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    FinanceRequests.noQuery(query);
    var paymentId = FinanceRequests.id(id);
    return receipt(finance.correct(session, paymentId, FinanceRequests.correction(body)));
  }

  private static Map<String, Object> receipt(Finance.Receipt receipt) {
    Map<String, Object> answer = new LinkedHashMap<>();
    answer.put("operationId", receipt.operationId());
    answer.put("kind", receipt.kind());
    answer.put("customerId", receipt.customerId());
    answer.put("orderId", receipt.orderId());
    answer.put("paymentId", receipt.paymentId());
    answer.put("correctionId", receipt.correctionId());
    return answer;
  }

  private static Map<String, Object> customer(Finance.Customer customer) {
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("id", customer.id());
    item.put("displayName", customer.displayName());
    item.put("phone", customer.phone());
    item.put("version", customer.version());
    return item;
  }

  private static Map<String, Object> entry(Finance.LedgerEntry entry) {
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("id", entry.id());
    item.put("sequence", Long.toString(entry.sequence()));
    item.put("operationId", entry.operationId());
    item.put("kind", entry.kind());
    item.put("amountUzs", Long.toString(entry.amountUzs()));
    item.put("balanceAfterUzs", entry.balanceAfterUzs().toString());
    item.put("createdAt", TIMESTAMP.format(entry.createdAt()));
    item.put("reason", entry.reason());
    item.put("actor", actor(entry.actor()));
    item.put(
        "order",
        entry.order() == null
            ? null
            : Map.of("id", entry.order().id(), "number", entry.order().number()));
    item.put("paymentId", entry.paymentId());
    return item;
  }

  private static Map<String, Object> payment(Finance.Payment payment) {
    boolean corrected = !payment.corrections().isEmpty();
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("id", payment.id());
    item.put("operationId", payment.operationId());
    item.put("orderId", payment.orderId());
    item.put("amountUzs", Long.toString(payment.amountUzs()));
    item.put("effectiveAmountUzs", Long.toString(payment.effectiveAmountUzs()));
    item.put("method", corrected ? payment.corrections().get(0).method() : payment.method());
    item.put(
        "receivedAt",
        timestamp(corrected ? payment.corrections().get(0).receivedAt() : payment.receivedAt()));
    item.put("recordedAt", TIMESTAMP.format(payment.recordedAt()));
    item.put("correctionRevision", corrected ? payment.corrections().get(0).revision() : 0);
    item.put("actor", actor(payment.actor()));
    item.put(
        "corrections", payment.corrections().stream().map(FinanceController::correction).toList());
    return item;
  }

  private static Map<String, Object> correction(Finance.PaymentCorrection correction) {
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("id", correction.id());
    item.put("revision", correction.revision());
    item.put("amountUzs", Long.toString(correction.amountUzs()));
    item.put("method", correction.method());
    item.put("receivedAt", TIMESTAMP.format(correction.receivedAt()));
    item.put("reason", correction.reason());
    item.put("createdAt", TIMESTAMP.format(correction.createdAt()));
    item.put("actor", actor(correction.actor()));
    return item;
  }

  private static Map<String, Object> settlement(Finance.Settlement settlement) {
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("id", settlement.id());
    item.put("mode", settlement.mode());
    item.put("revision", settlement.revision());
    item.put("totalUzs", Long.toString(settlement.totalUzs()));
    item.put("initialPaidUzs", Long.toString(settlement.initialPaidUzs()));
    item.put("settledAt", TIMESTAMP.format(settlement.settledAt()));
    item.put("actor", actor(settlement.actor()));
    return item;
  }

  /** Who recorded something; an account without a sign-in name is "Administrator". */
  private static Map<String, Object> actor(Finance.Actor actor) {
    return Map.of(
        "id", actor.id(), "label", actor.login() == null ? "Administrator" : actor.login());
  }

  private static String timestamp(Instant moment) {
    return moment == null ? null : TIMESTAMP.format(moment);
  }
}
