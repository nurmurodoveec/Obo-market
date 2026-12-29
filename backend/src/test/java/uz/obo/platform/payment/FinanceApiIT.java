package uz.obo.platform.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;
import uz.obo.platform.testing.MovableClock;
import uz.obo.platform.testing.OrderFixture;
import uz.obo.platform.testing.StaffFixture;

/** Money received and owed, for the administrator, end to end against PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(MovableClock.Configuration.class)
class FinanceApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String ADMIN_TOKEN = IdentityFixture.SESSION_TOKEN;
  private static final String OTHER_TOKEN = "e".repeat(43);
  private static final String FINANCE = "/api/admin/finance";
  private static final String INVALID = "The financial request is invalid";
  private static final String NOT_FOUND = "The financial resource was not found";
  private static final String FORBIDDEN = "Access is forbidden";
  private static final String STALE = "The order changed; review its approved total";
  private static final String NOT_COMPLETED =
      "Only a completed or issued order can be financially recorded";
  private static final String MODE = "The payment mode must match the actual paid amount";
  private static final String BALANCE_REVIEW = "The customer balance needs an authorized review";

  /** What the order of {@link #order()} comes to. */
  private static final long TOTAL = 440_000;

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired MovableClock clock;

  IdentityFixture identity;
  StaffFixture staff;
  OrderFixture orders;
  UUID admin;
  UUID chocolate;
  UUID wafers;
  UUID customerUser;
  UUID customer;
  Instant second;
  String moment;

  @BeforeEach
  void setUp() {
    identity = new IdentityFixture(jdbc, entityManager);
    staff = new StaffFixture(jdbc);
    orders = new OrderFixture(jdbc);
    CatalogFixture catalog = new CatalogFixture(jdbc);
    UUID sweets = catalog.category("Шоколад", 10);
    chocolate = catalog.typeA("CH-001", sweets).create();
    wafers = catalog.typeA("WF-002", sweets).create();
    admin = identity.admin("owner");
    identity.liveSession(admin);
    customerUser = identity.customer("+998901112233", "Aziz Karimov");
    customer = identity.customerId(customerUser);
    identity.sync();
    // Near now, so that the session is neither from the future nor long idle.
    second = clock.instant().truncatedTo(ChronoUnit.SECONDS);
    clock.holdAt(second.plusNanos(123_456_000));
    moment = second.toString().replace("Z", ".123Z");
  }

  @AfterEach
  void putTheClockBack() {
    clock.reset();
  }

  @Nested
  class RecordingAnOrderAsPaidFor {

    @Test
    void inFullKeepsThePaymentAndNothingOwed() {
      UUID order = completed().create();
      UUID operation = UUID.randomUUID();
      String received = second.minusSeconds(600).toString();

      MvcTestResult result = settle(order, body(operation, 1, 1, "FULL", TOTAL, "CARD", received));

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .isEqualTo(receipt(operation, customer, order, payment));
      assertThat(row("SELECT * FROM order_payments WHERE id = ?", payment))
          .containsEntry("operation_id", operation)
          .containsEntry("customer_id", customer)
          .containsEntry("amount_uzs", TOTAL)
          .containsEntry("actor_id", admin)
          .containsEntry("note", null);
      assertThat(
              row(
                  """
                  SELECT method::text AS method, actor_role::text AS role,
                    received_at = CAST(? AS timestamptz) AS received,
                    created_at = CAST(? AS timestamptz) AS recorded
                  FROM order_payments WHERE id = ?
                  """,
                  received,
                  moment,
                  payment))
          .isEqualTo(Map.of("method", "CARD", "role", "ADMIN", "received", true, "recorded", true));
      assertThat(count("customer_ledger WHERE customer_id = ?", customer)).isZero();
      assertThat(
              row(
                  """
                  SELECT operation_id, revision, mode, total_uzs, initial_paid_uzs, payment_id,
                    charge_id, actor_id, actor_role::text AS role,
                    created_at = CAST(? AS timestamptz) AS recorded
                  FROM order_settlements WHERE order_id = ?
                  """,
                  moment,
                  order))
          .containsEntry("operation_id", operation)
          .containsEntry("revision", 1)
          .containsEntry("mode", "FULL")
          .containsEntry("total_uzs", TOTAL)
          .containsEntry("initial_paid_uzs", TOTAL)
          .containsEntry("payment_id", payment)
          .containsEntry("charge_id", null)
          .containsEntry("actor_id", admin)
          .containsEntry("role", "ADMIN")
          .containsEntry("recorded", true);
      assertThat(
              row(
                  "SELECT status::text AS status, version, current_revision, total_uzs,"
                      + " updated_at = CAST(? AS timestamptz) AS touched FROM orders WHERE id = ?",
                  moment,
                  order))
          .isEqualTo(
              Map.of(
                  "status",
                  "COMPLETED",
                  "version",
                  2,
                  "current_revision",
                  1,
                  "total_uzs",
                  TOTAL,
                  "touched",
                  true));
      assertThat(financeVersion()).isEqualTo(2);
      assertThat(audit(order)).containsExactly(audited(order, operation, "FULL", TOTAL, 0));
      assertTheDatabaseAgrees();
    }

    @Test
    void inPartKeepsThePaymentAndChargesTheCustomerTheRest() {
      UUID order = completed().create();
      UUID operation = UUID.randomUUID();

      MvcTestResult result =
          settle(order, body(operation, 1, 1, "PARTIAL", 140_000, "CASH", second.toString()));

      assertThat(result).hasStatusOk();
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .isEqualTo(receipt(operation, customer, order, payment));
      Map<String, Object> charge =
          row(
              """
              SELECT id, operation_id, order_id, payment_id, kind::text AS kind, amount_uzs,
                actor_id, reason, created_at = CAST(? AS timestamptz) AS recorded
              FROM customer_ledger WHERE customer_id = ?
              """,
              moment,
              customer);
      assertThat(charge)
          .containsEntry("operation_id", operation)
          .containsEntry("order_id", order)
          .containsEntry("payment_id", null)
          .containsEntry("kind", "CHARGE")
          .containsEntry("amount_uzs", 300_000L)
          .containsEntry("actor_id", admin)
          .containsEntry("reason", null)
          .containsEntry("recorded", true);
      assertThat(
              row(
                  "SELECT mode, initial_paid_uzs, payment_id, charge_id FROM order_settlements"
                      + " WHERE order_id = ?",
                  order))
          .isEqualTo(
              Map.of(
                  "mode",
                  "PARTIAL",
                  "initial_paid_uzs",
                  140_000L,
                  "payment_id",
                  payment,
                  "charge_id",
                  charge.get("id")));
      assertThat(financeVersion()).isEqualTo(2);
      assertThat(orders.versionOf(order)).isEqualTo(2);
      assertThat(audit(order))
          .containsExactly(audited(order, operation, "PARTIAL", 140_000, 300_000));
      assertTheDatabaseAgrees();
    }

    @Test
    void onCreditKeepsNoPaymentAndChargesTheCustomerAllOfIt() {
      UUID order = completed().create();
      UUID operation = UUID.randomUUID();

      MvcTestResult result = settle(order, body(operation, 1, 1, "CREDIT", 0, null, null));

      assertThat(result).hasStatusOk();
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .isEqualTo(receipt(operation, customer, order, null));
      assertThat(count("order_payments WHERE order_id = ?", order)).isZero();
      assertThat(
              single(
                  "SELECT amount_uzs FROM customer_ledger WHERE order_id = ? AND kind = 'CHARGE'",
                  Long.class,
                  order))
          .isEqualTo(TOTAL);
      assertThat(
              row(
                  "SELECT mode, initial_paid_uzs, payment_id FROM order_settlements"
                      + " WHERE order_id = ?",
                  order))
          .containsEntry("mode", "CREDIT")
          .containsEntry("initial_paid_uzs", 0L)
          .containsEntry("payment_id", null);
      assertThat(audit(order)).containsExactly(audited(order, operation, "CREDIT", 0, TOTAL));
      assertTheDatabaseAgrees();
    }

    @Test
    void forAGuestInFullTouchesNoCustomer() {
      UUID order = orderOfAGuest().status("COMPLETED").gathered().create();
      UUID operation = UUID.randomUUID();

      MvcTestResult result =
          settle(order, body(operation, 1, 1, "FULL", TOTAL, "TRANSFER", second.toString()));

      assertThat(result).hasStatusOk();
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .isEqualTo(receipt(operation, null, order, payment));
      assertThat(
              row(
                  "SELECT customer_id, method::text AS method FROM order_payments WHERE id = ?",
                  payment))
          .containsEntry("customer_id", null)
          .containsEntry("method", "TRANSFER");
      assertThat(count("customer_ledger")).isZero();
      assertThat(financeVersion()).isEqualTo(1);
      assertTheDatabaseAgrees();
    }

    @ParameterizedTest
    @CsvSource({"PARTIAL,140000,CASH", "CREDIT,0,"})
    void forAGuestMustBeInFull(String mode, long paid, String method) {
      UUID order = orderOfAGuest().status("COMPLETED").gathered().create();

      MvcTestResult result =
          settle(
              order,
              body(
                  UUID.randomUUID(),
                  1,
                  1,
                  mode,
                  paid,
                  method,
                  method == null ? null : second.toString()));

      assertError(result, 409, "GUEST_DEBT_FORBIDDEN", "Guest orders require full actual payment");
      assertNothingRecorded(order);
    }

    @Test
    void theTimeTheMoneyCameIsKeptToTheMillisecondAndMayLeaveItsSecondsOut() {
      UUID order = completed().create();
      UUID other = completed().create();
      String minute = second.truncatedTo(ChronoUnit.MINUTES).minusSeconds(120).toString();
      String withoutSeconds = minute.substring(0, 16) + "Z";
      String fine = second.minusSeconds(5).toString().replace("Z", ".987654Z");

      assertThat(
              settle(order, body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", withoutSeconds)))
          .hasStatusOk();
      assertThat(settle(other, body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", fine)))
          .hasStatusOk();

      assertThat(
              single(
                  "SELECT received_at = CAST(? AS timestamptz) FROM order_payments WHERE order_id = ?",
                  Boolean.class,
                  minute,
                  order))
          .isTrue();
      assertThat(
              single(
                  "SELECT received_at = CAST(? AS timestamptz) FROM order_payments WHERE order_id = ?",
                  Boolean.class,
                  second.minusSeconds(5).toString().replace("Z", ".987Z"),
                  other))
          .isTrue();
    }

    @Test
    void theMoneyCannotHaveComeLaterThanAMinuteFromNow() {
      UUID order = completed().create();
      Instant now = second.plusMillis(123);
      String late = now.plusSeconds(60).plusMillis(1).toString();
      String justInTime = now.plusSeconds(60).toString();

      assertError(
          settle(order, body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", late)),
          400,
          "INVALID_PAYMENT_TIME",
          "Actual payment time cannot be in the future");
      assertNothingRecorded(order);

      assertThat(settle(order, body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", justInTime)))
          .hasStatusOk();
    }
  }

  @Nested
  class TheSameOperationAgain {

    @Test
    void isAnsweredAsTheFirstTimeAndRecordsNothingMore() {
      UUID order = completed().create();
      String body = body(UUID.randomUUID(), 1, 1, "PARTIAL", 140_000, "CASH", second.toString());
      MvcTestResult first = settle(order, body);
      clock.advance(Duration.ofMinutes(3));

      MvcTestResult again = settle(order, body);

      assertThat(again).hasStatusOk();
      assertThat(body(again)).isEqualTo(body(first));
      assertThat(count("order_payments WHERE order_id = ?", order)).isOne();
      assertThat(count("customer_ledger WHERE order_id = ?", order)).isOne();
      assertThat(count("order_settlements WHERE order_id = ?", order)).isOne();
      assertThat(count("idempotency_records WHERE scope = ?", "p7:finance:" + admin)).isOne();
      assertThat(orders.versionOf(order)).isEqualTo(2);
      assertThat(financeVersion()).isEqualTo(2);
      assertThat(audit(order)).hasSize(1);
    }

    @Test
    void isAnsweredTheSameHoweverItsNumbersAreWritten() {
      UUID order = completed().create();
      UUID operation = UUID.randomUUID();
      String body = body(operation, 1, 1, "FULL", TOTAL, "CASH", second.toString());
      MvcTestResult first = settle(order, body);

      MvcTestResult again =
          settle(
              order,
              body.replace("\"expectedVersion\":1", "\"expectedVersion\":1.0")
                  .replace(operation.toString(), operation.toString().toUpperCase()));

      assertThat(again).hasStatusOk();
      assertThat(body(again)).isEqualTo(body(first));
    }

    @Test
    void isKeptAsTheRunningSystemKeepsIt() {
      UUID order = completed().create();
      UUID operation = UUID.randomUUID();
      String received = second.toString();

      settle(order, body(operation, 1, 1, "PARTIAL", 140_000, "CASH", received));

      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      String instructions =
          "{\"id\":\"%s\",\"input\":{\"confirmed\":true,\"expectedRevision\":1,".formatted(order)
              + "\"expectedVersion\":1,\"method\":\"CASH\",\"mode\":\"PARTIAL\","
              + "\"operationId\":\"%s\",\"paidUzs\":\"140000\",\"receivedAt\":\"%s\"},"
                  .formatted(operation, received)
              + "\"kind\":\"SETTLEMENT\"}";
      Map<String, Object> kept =
          row(
              """
              SELECT key, request_hash::text AS hash, actor_id, status::text AS status,
                response_code, response::text AS response,
                created_at = CAST(? AS timestamptz) AS recorded,
                expires_at = CAST(? AS timestamptz) + interval '36500 days' AS kept_for
              FROM idempotency_records WHERE scope = ?
              """,
              moment,
              moment,
              "p7:finance:" + admin);
      assertThat(kept)
          .containsEntry("key", operation.toString())
          .containsEntry("hash", uz.obo.platform.common.security.Tokens.sha256(instructions))
          .containsEntry("actor_id", admin)
          .containsEntry("status", "COMPLETED")
          .containsEntry("response_code", 200)
          .containsEntry("recorded", true)
          .containsEntry("kept_for", true);
      assertThat(JsonPath.<Map<String, Object>>read((String) kept.get("response"), "$"))
          .isEqualTo(receipt(operation, customer, order, payment));
    }

    @Test
    void onCreditIsKeptWithNoMethodAndNoTime() {
      UUID order = completed().create();
      UUID operation = UUID.randomUUID();

      settle(order, body(operation, 1, 1, "CREDIT", 0, null, null));

      String instructions =
          "{\"id\":\"%s\",\"input\":{\"confirmed\":true,\"expectedRevision\":1,".formatted(order)
              + "\"expectedVersion\":1,\"method\":null,\"mode\":\"CREDIT\","
              + "\"operationId\":\"%s\",\"paidUzs\":\"0\",\"receivedAt\":null},"
                  .formatted(operation)
              + "\"kind\":\"SETTLEMENT\"}";
      assertThat(
              single(
                  "SELECT request_hash::text FROM idempotency_records WHERE key = ?",
                  String.class,
                  operation.toString()))
          .isEqualTo(uz.obo.platform.common.security.Tokens.sha256(instructions));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "\"mode\":\"PARTIAL\"|\"mode\":\"FULL\"",
          "\"paidUzs\":\"140000\"|\"paidUzs\":\"140001\"",
          "\"method\":\"CASH\"|\"method\":\"CARD\"",
          "\"expectedVersion\":1|\"expectedVersion\":2",
          "\"expectedRevision\":1|\"expectedRevision\":2",
          ":00Z\"|:00.000Z\"",
        })
    void withOtherInstructionsIsRefused(String change) {
      UUID order = completed().create();
      String received = second.truncatedTo(ChronoUnit.MINUTES).minusSeconds(60).toString();
      String withSeconds = received.length() == 17 ? received.replace("Z", ":00Z") : received;
      String body = body(UUID.randomUUID(), 1, 1, "PARTIAL", 140_000, "CASH", withSeconds);
      settle(order, body);
      String[] parts = change.split("\\|");
      assertThat(body).contains(parts[0]);

      MvcTestResult other = settle(order, body.replace(parts[0], parts[1]));

      assertError(
          other,
          409,
          "IDEMPOTENCY_CONFLICT",
          "This operation key already belongs to different financial instructions");
      assertThat(count("order_settlements WHERE order_id = ?", order)).isOne();
    }

    @Test
    void thatIsStillBeingRecordedElsewhereIsToBeSentAgain() {
      UUID order = completed().create();
      UUID operation = UUID.randomUUID();
      String instructions =
          "{\"id\":\"%s\",\"input\":{\"confirmed\":true,\"expectedRevision\":1,".formatted(order)
              + "\"expectedVersion\":1,\"method\":null,\"mode\":\"CREDIT\","
              + "\"operationId\":\"%s\",\"paidUzs\":\"0\",\"receivedAt\":null},"
                  .formatted(operation)
              + "\"kind\":\"SETTLEMENT\"}";
      beingRecorded(operation, uz.obo.platform.common.security.Tokens.sha256(instructions));

      assertError(
          settle(order, body(operation, 1, 1, "CREDIT", 0, null, null)),
          409,
          "FINANCE_BUSY",
          "Retry the same financial operation");
      // Other instructions under the key are refused as such, finished or not.
      assertError(
          settle(order, body(operation, 1, 1, "FULL", TOTAL, "CASH", second.toString())),
          409,
          "IDEMPOTENCY_CONFLICT",
          "This operation key already belongs to different financial instructions");
      // And nothing is read back of it until it is finished.
      assertError(
          get(FINANCE + "/operations/" + operation, ADMIN_TOKEN), 404, "NOT_FOUND", NOT_FOUND);
      assertThat(count("order_settlements WHERE order_id = ?", order)).isZero();
      assertThat(orders.versionOf(order)).isEqualTo(1);
    }

    @Test
    void forAnotherOrderIsRefused() {
      UUID order = completed().create();
      UUID other = completed().create();
      String body = body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", second.toString());
      settle(order, body);

      assertError(
          settle(other, body),
          409,
          "IDEMPOTENCY_CONFLICT",
          "This operation key already belongs to different financial instructions");
      assertThat(count("order_settlements WHERE order_id = ?", other)).isZero();
      assertThat(orders.versionOf(other)).isEqualTo(1);
    }

    @Test
    void isOnlyTheSameUnderTheAdministratorsOwnKeys() {
      UUID order = completed().create();
      UUID operation = UUID.randomUUID();
      String body = body(operation, 1, 1, "CREDIT", 0, null, null);
      remembered("p7:finance:" + UUID.randomUUID(), operation, order);
      remembered("checkout:" + admin, operation, order);

      assertThat(settle(order, body)).hasStatusOk();

      assertThat(count("order_settlements WHERE order_id = ?", order)).isOne();
    }
  }

  @Nested
  class IsRefused {

    @ParameterizedTest
    @CsvSource({"2,1", "1,2", "2,2"})
    void whenTheOrderChangedSinceItWasDecided(int version, int revision) {
      UUID order = completed().create();

      MvcTestResult result =
          settle(
              order,
              body(UUID.randomUUID(), version, revision, "FULL", TOTAL, "CASH", second.toString()));

      assertError(result, 409, "ORDER_STALE", STALE);
      assertNothingRecorded(order);
    }

    @ParameterizedTest
    @ValueSource(strings = {"NEW", "CONFIRMED", "PREPARING", "READY", "DELIVERING", "CANCELLED"})
    void untilTheOrderIsCompleted(String status) {
      UUID order = order().status(status).gathered().create();

      MvcTestResult result =
          settle(order, body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", second.toString()));

      assertError(result, 409, "ORDER_NOT_COMPLETED", NOT_COMPLETED);
      assertNothingRecorded(order);
    }

    @Test
    void forACompletedOrderKeptWithStockRecords() {
      UUID order = completed().ofTheStockWorkflow().create();

      MvcTestResult result =
          settle(order, body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", second.toString()));

      assertError(result, 409, "ORDER_NOT_COMPLETED", NOT_COMPLETED);
    }

    @Test
    void forAnOrderRecordedAlready() {
      UUID order = completed().create();
      settle(order, body(UUID.randomUUID(), 1, 1, "CREDIT", 0, null, null));

      MvcTestResult again =
          settle(order, body(UUID.randomUUID(), 2, 1, "FULL", TOTAL, "CASH", second.toString()));

      assertError(again, 409, "ORDER_SETTLED", "This order has already been financially recorded");
      assertThat(count("order_payments WHERE order_id = ?", order)).isZero();
      assertThat(orders.versionOf(order)).isEqualTo(2);
    }

    @Test
    void forAnOrderWithPaymentsKeptFromBefore() {
      UUID order = completed().create();
      orders.payment(order, 1_000, admin);

      MvcTestResult result =
          settle(order, body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", second.toString()));

      assertError(
          result,
          409,
          "FINANCE_LEGACY_REVIEW",
          "Existing financial history needs an explicit review before settlement");
      assertThat(count("order_settlements WHERE order_id = ?", order)).isZero();
    }

    @Test
    void forAnOrderWithMovementsKeptFromBefore() {
      UUID order = completed().create();
      movement("ADJUSTMENT", 5_000, order);

      MvcTestResult result =
          settle(order, body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", second.toString()));

      assertError(
          result,
          409,
          "FINANCE_LEGACY_REVIEW",
          "Existing financial history needs an explicit review before settlement");
    }

    @ParameterizedTest
    @CsvSource({
      "FULL,439999",
      "FULL,440001",
      "FULL,1",
      "PARTIAL,440000",
      "PARTIAL,440001",
      "PARTIAL,9223372036854775807"
    })
    void whenTheAmountDoesNotFitTheMode(String mode, long paid) {
      UUID order = completed().create();

      MvcTestResult result =
          settle(order, body(UUID.randomUUID(), 1, 1, mode, paid, "CASH", second.toString()));

      assertError(result, 409, "INVALID_SETTLEMENT", MODE);
      assertNothingRecorded(order);
    }

    @ParameterizedTest
    @CsvSource({"PARTIAL,1", "PARTIAL,439999"})
    void notWhenPartOfItIsPaid(String mode, long paid) {
      UUID order = completed().create();

      assertThat(
              settle(order, body(UUID.randomUUID(), 1, 1, mode, paid, "CASH", second.toString())))
          .hasStatusOk();
      assertThat(balance()).isEqualTo(TOTAL - paid);
    }

    @Test
    void forAnOrderThatDoesNotExist() {
      MvcTestResult result =
          settle(
              UUID.randomUUID(),
              body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", second.toString()));

      assertError(result, 404, "NOT_FOUND", NOT_FOUND);
    }

    @Test
    void whenTheOrderCannotBeChangedAnyMore() {
      UUID order = completed().create();
      jdbc.sql("UPDATE orders SET version = 2147483647 WHERE id = ?").param(order).update();

      MvcTestResult result =
          settle(
              order,
              body(UUID.randomUUID(), 2147483647, 1, "FULL", TOTAL, "CASH", second.toString()));

      assertError(result, 409, "ORDER_LIMIT", "The order cannot be edited further");
    }

    @Test
    void whenTheCustomersAccountCannotBeChangedAnyMore() {
      UUID order = completed().create();
      jdbc.sql("UPDATE customers SET finance_version = 2147483647 WHERE id = ?")
          .param(customer)
          .update();

      MvcTestResult result =
          settle(order, body(UUID.randomUUID(), 2, 1, "FULL", TOTAL, "CASH", second.toString()));

      assertError(result, 409, "FINANCE_LIMIT", "The customer account needs an authorized review");
    }

    @Test
    void whenTheCustomerWouldOweMoreThanCanBeKept() {
      UUID order = completed().create();
      movement("OPENING", Long.MAX_VALUE - TOTAL + 1, null);

      assertError(
          settle(order, body(UUID.randomUUID(), 1, 1, "CREDIT", 0, null, null)),
          400,
          "MONEY_OVERFLOW",
          "The customer balance exceeds the supported range");
      assertThat(count("order_settlements WHERE order_id = ?", order)).isZero();
      assertThat(
              settle(order, body(UUID.randomUUID(), 1, 1, "PARTIAL", 1, "CASH", second.toString())))
          .hasStatusOk();
      assertThat(balance()).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    void whenTheCustomersAccountIsBelowNothing() {
      UUID order = completed().create();
      movement("ADJUSTMENT", -1, null);

      assertError(
          settle(order, body(UUID.randomUUID(), 1, 1, "CREDIT", 0, null, null)),
          500,
          "FINANCE_INTEGRITY",
          BALANCE_REVIEW);
      // Paid in full, a guest's order asks nothing of an account; a customer's still does.
      assertError(
          settle(order, body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", second.toString())),
          500,
          "FINANCE_INTEGRITY",
          BALANCE_REVIEW);
    }

    @Test
    void inTheRunningSystemsOrder() {
      UUID open = order().create();
      UUID done = completed().create();
      settle(done, body(UUID.randomUUID(), 1, 1, "CREDIT", 0, null, null));
      String wrongAmount =
          body(UUID.randomUUID(), 9, 9, "FULL", 1, "CASH", second.plusSeconds(600).toString());

      // An order that changed is said first, whatever else is wrong with the request.
      assertError(settle(open, wrongAmount), 409, "ORDER_STALE", STALE);
      // Then its status, before what was sent is looked at.
      assertError(
          settle(
              open,
              wrongAmount.replace(
                  "\"expectedVersion\":9,\"expectedRevision\":9",
                  "\"expectedVersion\":1,\"expectedRevision\":1")),
          409,
          "ORDER_NOT_COMPLETED",
          NOT_COMPLETED);
      // Then that it is recorded already.
      assertError(
          settle(
              done,
              wrongAmount.replace(
                  "\"expectedVersion\":9,\"expectedRevision\":9",
                  "\"expectedVersion\":2,\"expectedRevision\":1")),
          409,
          "ORDER_SETTLED",
          "This order has already been financially recorded");
      // The amount is weighed before the time the money is said to have come.
      UUID fresh = completed().create();
      assertError(
          settle(
              fresh,
              wrongAmount.replace(
                  "\"expectedVersion\":9,\"expectedRevision\":9",
                  "\"expectedVersion\":1,\"expectedRevision\":1")),
          409,
          "INVALID_SETTLEMENT",
          MODE);
    }
  }

  @Nested
  class ARequest {

    @ParameterizedTest
    @ValueSource(
        strings = {
          "",
          "null",
          "{}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"CREDIT\",\"paidUzs\":\"0\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\",\"reason\":\"x\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":false,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":\"true\",\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"not-an-id\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":null,\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":0,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1.5,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":\"1\",\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":2147483648,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":0,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"full\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":440000,\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"0440000\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"-1\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000.0\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"PARTIAL\",\"paidUzs\":\"9223372036854775808\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CHEQUE\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":null,\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":null}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"CREDIT\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"CREDIT\",\"paidUzs\":\"0\",\"method\":\"CASH\",\"receivedAt\":null}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"CREDIT\",\"paidUzs\":\"0\",\"method\":null,\"receivedAt\":\"%AT%\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"0\",\"method\":null,\"receivedAt\":null}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"PARTIAL\",\"paidUzs\":\"0\",\"method\":null,\"receivedAt\":null}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"2026-12-28T09:15:30+05:00\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"2026-12-28 09:15:30Z\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"2026-02-30T09:15:30Z\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"2026-12-28T24:00:00Z\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":\"2026-12-28\"}",
          "{\"operationId\":\"%OP%\",\"confirmed\":true,\"expectedVersion\":1,\"expectedRevision\":1,\"mode\":\"FULL\",\"paidUzs\":\"440000\",\"method\":\"CASH\",\"receivedAt\":1798449330000}",
        })
    void thatIsNotASettlementIsRefusedAndRecordsNothing(String template) {
      UUID order = completed().create();
      String body =
          template.replace("%OP%", UUID.randomUUID().toString()).replace("%AT%", second.toString());

      assertError(settle(order, body), 400, "INVALID_REQUEST", INVALID);
      assertNothingRecorded(order);
    }

    @Test
    void forSomethingThatIsNoIdOrWithAQueryIsRefused() {
      UUID order = completed().create();
      String body = body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", second.toString());

      assertError(
          change(FINANCE + "/orders/not-an-id/settlement", ADMIN_TOKEN, body),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertError(
          change(FINANCE + "/orders/" + order + "/settlement?force=1", ADMIN_TOKEN, body),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertNothingRecorded(order);
    }

    @Test
    void isTheAdministratorsAlone() {
      UUID order = completed().create();
      String path = FINANCE + "/orders/" + order + "/settlement";
      String body = body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", second.toString());
      identity.session(customerUser, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);
      identity.sync();

      assertError(change(path, OTHER_TOKEN, body), 403, "FORBIDDEN", FORBIDDEN);
      assertError(
          mvc.post()
              .uri(path)
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_JSON)
              .content(body)
              .exchange(),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
      assertThat(
              mvc.post()
                  .uri(path)
                  .header("Origin", ORIGIN)
                  .contentType(MediaType.APPLICATION_JSON)
                  .cookie(new Cookie(SESSION_COOKIE, ADMIN_TOKEN))
                  .content(body)
                  .exchange())
          .hasStatus(403);
      for (String read :
          List.of(
              "/customers",
              "/customers/" + customer,
              "/customers/" + customer + "/payments",
              "/orders/" + order,
              "/operations/" + UUID.randomUUID())) {
        assertError(get(FINANCE + read, OTHER_TOKEN), 403, "FORBIDDEN", FORBIDDEN);
        assertError(
            mvc.get().uri(FINANCE + read).exchange(),
            401,
            "UNAUTHENTICATED",
            "Authentication is required");
      }
      assertNothingRecorded(order);
    }

    @Test
    void isNotAnEmployeesWhateverTheirRolesAllow() {
      UUID order = completed().create();
      UUID employee = staff.employee("dilnoza.kassa", "Dilnoza");
      staff.assign(
          employee,
          staff.role(
              "Smena", true, "orders.read.all", "orders.update", "orders.issue", "orders.pick"),
          admin);
      staff.session(staff.userOf(employee), OTHER_TOKEN);
      identity.sync();

      assertError(
          change(
              FINANCE + "/orders/" + order + "/settlement",
              OTHER_TOKEN,
              body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", second.toString())),
          403,
          "FORBIDDEN",
          FORBIDDEN);
      assertError(get(FINANCE + "/orders/" + order, OTHER_TOKEN), 403, "FORBIDDEN", FORBIDDEN);
      assertError(get(FINANCE + "/customers", OTHER_TOKEN), 403, "FORBIDDEN", FORBIDDEN);
      assertNothingRecorded(order);
    }
  }

  @Nested
  class AnOperation {

    @Test
    void isReadBackByItsKey() {
      UUID order = completed().create();
      UUID operation = UUID.randomUUID();
      MvcTestResult recorded =
          settle(order, body(operation, 1, 1, "PARTIAL", 140_000, "CASH", second.toString()));

      MvcTestResult read = get(FINANCE + "/operations/" + operation, ADMIN_TOKEN);

      assertThat(read).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(body(read)).isEqualTo(body(recorded));
    }

    @Test
    void thatWasNotRecordedIsNotFound() {
      UUID order = completed().create();
      UUID refused = UUID.randomUUID();
      settle(order, body(refused, 7, 1, "FULL", TOTAL, "CASH", second.toString()));

      assertError(
          get(FINANCE + "/operations/" + refused, ADMIN_TOKEN), 404, "NOT_FOUND", NOT_FOUND);
      assertError(
          get(FINANCE + "/operations/" + UUID.randomUUID(), ADMIN_TOKEN),
          404,
          "NOT_FOUND",
          NOT_FOUND);
    }

    @Test
    void keptUnderOtherKeysIsNotFound() {
      UUID order = completed().create();
      UUID operation = UUID.randomUUID();
      remembered("p7:finance:" + UUID.randomUUID(), operation, order);
      remembered("checkout:" + admin, operation, order);

      assertError(
          get(FINANCE + "/operations/" + operation, ADMIN_TOKEN), 404, "NOT_FOUND", NOT_FOUND);
    }

    @Test
    void isAskedForByAnIdAndNothingElse() {
      assertError(get(FINANCE + "/operations/1", ADMIN_TOKEN), 400, "INVALID_REQUEST", INVALID);
      assertError(
          get(FINANCE + "/operations/" + UUID.randomUUID(), ADMIN_TOKEN, "page", "1"),
          400,
          "INVALID_REQUEST",
          INVALID);
    }
  }

  @Nested
  class AnOrdersMoney {

    @Test
    void isNothingPaidAndAllOfItRemainingUntilItIsRecorded() {
      UUID order = completed().create();

      MvcTestResult result = get(FINANCE + "/orders/" + order, ADMIN_TOKEN);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      Map<String, Object> expected = new LinkedHashMap<>();
      expected.put("orderId", order.toString());
      expected.put("number", single("SELECT number FROM orders WHERE id = ?", String.class, order));
      expected.put("status", "COMPLETED");
      expected.put("version", 1);
      expected.put("currentRevision", 1);
      expected.put("totalUzs", "440000");
      expected.put("customerId", customer.toString());
      expected.put("customerVersion", 1);
      expected.put("paidUzs", "0");
      expected.put("remainingUzs", "440000");
      expected.put("settlement", null);
      expected.put("payments", List.of());
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item")).isEqualTo(expected);
    }

    @Test
    void showsHowItWasRecordedAndWhatWasPaid() {
      UUID order = completed().create();
      UUID operation = UUID.randomUUID();
      String received = second.minusSeconds(90).toString();
      settle(order, body(operation, 1, 1, "PARTIAL", 140_000, "CARD", received));

      MvcTestResult result = get(FINANCE + "/orders/" + order, ADMIN_TOKEN);

      Map<String, Object> item = JsonPath.read(body(result), "$.item");
      assertThat(item)
          .containsEntry("version", 2)
          .containsEntry("customerVersion", 2)
          .containsEntry("paidUzs", "140000")
          .containsEntry("remainingUzs", "300000");
      Map<String, Object> actor = Map.of("id", admin.toString(), "label", "owner");
      Map<String, Object> settlement = new LinkedHashMap<>();
      settlement.put(
          "id",
          single("SELECT id FROM order_settlements WHERE order_id = ?", UUID.class, order)
              .toString());
      settlement.put("mode", "PARTIAL");
      settlement.put("revision", 1);
      settlement.put("totalUzs", "440000");
      settlement.put("initialPaidUzs", "140000");
      settlement.put("settledAt", moment);
      settlement.put("actor", actor);
      assertThat(item.get("settlement")).isEqualTo(settlement);
      Map<String, Object> payment = new LinkedHashMap<>();
      payment.put(
          "id",
          single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order).toString());
      payment.put("operationId", operation.toString());
      payment.put("orderId", order.toString());
      payment.put("amountUzs", "140000");
      payment.put("effectiveAmountUzs", "140000");
      payment.put("method", "CARD");
      payment.put("receivedAt", received.replace("Z", ".000Z"));
      payment.put("recordedAt", moment);
      payment.put("correctionRevision", 0);
      payment.put("actor", actor);
      payment.put("corrections", List.of());
      assertThat(item.get("payments")).isEqualTo(List.of(payment));
    }

    @Test
    void countsAPaymentAsItsNewestCorrectionSaysItWas() {
      UUID order = completed().create();
      UUID payment = orders.payment(order, 100_000, admin);
      orders.correction(payment, 1, 90_000, admin);
      orders.correction(payment, 2, 95_000, admin);
      orders.payment(order, 5_000, admin);

      MvcTestResult result = get(FINANCE + "/orders/" + order, ADMIN_TOKEN);

      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item"))
          .containsEntry("paidUzs", "100000")
          .containsEntry("remainingUzs", "340000")
          .containsEntry("settlement", null);
      Map<String, Object> corrected =
          JsonPath.<List<Map<String, Object>>>read(
                  body(result), "$.item.payments[?(@.id == '" + payment + "')]")
              .get(0);
      assertThat(corrected)
          .containsEntry("amountUzs", "100000")
          .containsEntry("effectiveAmountUzs", "95000")
          .containsEntry("correctionRevision", 2);
      assertThat(JsonPath.<List<Object>>read(corrected, "$.corrections[*].revision"))
          .containsExactly(2, 1);
      assertThat(JsonPath.<Map<String, Object>>read(corrected, "$.corrections[0]"))
          .containsEntry("amountUzs", "95000")
          .containsEntry("method", "CASH")
          .containsEntry("reason", "Xato kiritilgan")
          .containsEntry("actor", Map.of("id", admin.toString(), "label", "owner"))
          .containsKeys("id", "receivedAt", "createdAt");
    }

    @Test
    void ofAGuestNamesNoCustomer() {
      UUID order = orderOfAGuest().status("COMPLETED").gathered().create();

      MvcTestResult result = get(FINANCE + "/orders/" + order, ADMIN_TOKEN);

      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item"))
          .containsEntry("customerId", null)
          .containsEntry("customerVersion", null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"NEW", "PREPARING", "CANCELLED"})
    void isReadAtAnyStatus(String status) {
      UUID order = order().status(status).create();

      assertThat(
              JsonPath.<String>read(
                  body(get(FINANCE + "/orders/" + order, ADMIN_TOKEN)), "$.item.status"))
          .isEqualTo(status);
    }

    @Test
    void isNotShownWhenMoreIsPaidThanItCosts() {
      UUID order = completed().create();
      orders.payment(order, TOTAL + 1, admin);

      assertError(
          get(FINANCE + "/orders/" + order, ADMIN_TOKEN),
          500,
          "FINANCE_INTEGRITY",
          "The order payments need an authorized review");
    }

    @Test
    void isAskedForByAnIdAndNothingElse() {
      UUID order = completed().create();

      assertError(
          get(FINANCE + "/orders/" + UUID.randomUUID(), ADMIN_TOKEN), 404, "NOT_FOUND", NOT_FOUND);
      assertError(get(FINANCE + "/orders/7", ADMIN_TOKEN), 400, "INVALID_REQUEST", INVALID);
      assertError(
          get(FINANCE + "/orders/" + order, ADMIN_TOKEN, "page", "1"),
          400,
          "INVALID_REQUEST",
          INVALID);
    }
  }

  @Nested
  class Customers {

    @Test
    void areListedByNameWithWhatEachOwes() {
      UUID bobur = identity.customerId(identity.customer("+998935550011", "bobur Aliyev"));
      UUID zarina = identity.customerId(identity.customer("+998977770022", "Zarina"));
      movement(zarina, "OPENING", 70_000, null);
      movement(zarina, "ADJUSTMENT", -20_000, null);
      settle(completed().create(), body(UUID.randomUUID(), 1, 1, "CREDIT", 0, null, null));

      MvcTestResult result = get(FINANCE + "/customers", ADMIN_TOKEN);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(JsonPath.<List<Map<String, Object>>>read(body(result), "$.items"))
          .containsExactlyInAnyOrder(
              listed(customer, "Aziz Karimov", "+998901112233", 2, "440000"),
              listed(bobur, "bobur Aliyev", "+998935550011", 1, "0"),
              listed(zarina, "Zarina", "+998977770022", 1, "50000"));
      assertThat(JsonPath.<List<String>>read(body(result), "$.items[*].displayName"))
          .isEqualTo(
              jdbc.sql("SELECT display_name FROM customers ORDER BY display_name, id")
                  .query(String.class)
                  .list());
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.pagination"))
          .isEqualTo(Map.of("page", 1, "limit", 24, "total", 3, "totalPages", 1));
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = {
          "karim|Aziz Karimov",
          "KARIM|Aziz Karimov",
          "  Aziz  |Aziz Karimov",
          "9355|Bobur",
          "+99893|Bobur",
          "a|Aziz Karimov,Zarina",
          "%|",
          "_|",
          "zzz|",
        })
    void areFoundByPartOfANameOrOfAPhoneNumber(String search, String names) {
      identity.customer("+998935550011", "Bobur");
      identity.customer("+998977770022", "Zarina");

      MvcTestResult result = get(FINANCE + "/customers", ADMIN_TOKEN, "search", search);

      assertThat(JsonPath.<List<String>>read(body(result), "$.items[*].displayName"))
          .containsExactlyInAnyOrder(names == null ? new String[0] : names.split(","));
    }

    @Test
    void areFoundWithTheSignsASearchMeansLiterally() {
      identity.customer("+998935550011", "50% chegirma_do'kon\\1");

      for (String search : List.of("50%", "a_d", "n\\1")) {
        assertThat(
                JsonPath.<List<String>>read(
                    body(get(FINANCE + "/customers", ADMIN_TOKEN, "search", search)),
                    "$.items[*].displayName"))
            .containsExactly("50% chegirma_do'kon\\1");
      }
    }

    @Test
    void comeAPageAtATime() {
      identity.customer("+998935550011", "Bobur");
      identity.customer("+998977770022", "Zarina");

      MvcTestResult result = get(FINANCE + "/customers", ADMIN_TOKEN, "page", "2", "limit", "2");

      assertThat(JsonPath.<List<String>>read(body(result), "$.items[*].displayName"))
          .containsExactly("Zarina");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.pagination"))
          .isEqualTo(Map.of("page", 2, "limit", 2, "total", 3, "totalPages", 2));
    }

    @Test
    void anEmptySearchIsNoSearch() {
      assertThat(
              JsonPath.<List<Object>>read(
                  body(get(FINANCE + "/customers", ADMIN_TOKEN, "search", "   ")), "$.items"))
          .hasSize(1);
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = {
          "page|0",
          "page|01",
          "page|x",
          "limit|0",
          "limit|101",
          "limit|1000",
          "query|a",
          "from|2026-01-01T00:00:00Z"
        })
    void areAskedForWithAPageAndASearchAndNothingElse(String name, String value) {
      assertError(
          get(FINANCE + "/customers", ADMIN_TOKEN, name, value), 400, "INVALID_REQUEST", INVALID);
    }

    @Test
    void areNotPagedPastAMillion() {
      assertThat(get(FINANCE + "/customers", ADMIN_TOKEN, "page", "41667", "limit", "24"))
          .hasStatusOk();
      assertError(
          get(FINANCE + "/customers", ADMIN_TOKEN, "page", "41668", "limit", "24"),
          400,
          "INVALID_REQUEST",
          INVALID);
    }

    @Test
    void areSearchedForInNoMoreThanAHundredAndSixtySigns() {
      assertThat(get(FINANCE + "/customers", ADMIN_TOKEN, "search", " " + "x".repeat(160) + " "))
          .hasStatusOk();
      assertError(
          get(FINANCE + "/customers", ADMIN_TOKEN, "search", "x".repeat(161)),
          400,
          "INVALID_REQUEST",
          INVALID);
    }

    @Test
    void areNotListedWhenAnAccountIsBelowNothing() {
      movement("ADJUSTMENT", -1, null);

      assertError(
          get(FINANCE + "/customers", ADMIN_TOKEN), 500, "FINANCE_INTEGRITY", BALANCE_REVIEW);
    }
  }

  @Nested
  class ACustomersAccount {

    @Test
    void showsEveryMovementWithTheBalanceAfterIt() {
      UUID opening = movement("OPENING", 70_000, null);
      UUID order = completed().create();
      UUID operation = UUID.randomUUID();
      settle(order, body(operation, 1, 1, "PARTIAL", 140_000, "CASH", second.toString()));
      UUID adjustment = movement("ADJUSTMENT", -30_000, null);

      MvcTestResult result = get(FINANCE + "/customers/" + customer, ADMIN_TOKEN);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.customer"))
          .isEqualTo(
              Map.of(
                  "id",
                  customer.toString(),
                  "displayName",
                  "Aziz Karimov",
                  "phone",
                  "+998901112233",
                  "version",
                  2));
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .containsEntry("balanceUzs", "340000")
          .containsEntry("openingRecorded", true)
          .containsOnlyKeys("customer", "balanceUzs", "openingRecorded", "entries", "pagination");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.pagination"))
          .isEqualTo(Map.of("page", 1, "limit", 24, "total", 3, "totalPages", 1));
      List<Map<String, Object>> entries = JsonPath.read(body(result), "$.entries");
      assertThat(entries)
          .extracting(entry -> entry.get("id"))
          .containsExactly(
              opening.toString(),
              single("SELECT id FROM customer_ledger WHERE order_id = ?", UUID.class, order)
                  .toString(),
              adjustment.toString());
      assertThat(entries)
          .extracting(entry -> entry.get("kind"))
          .containsExactly("OPENING", "CHARGE", "ADJUSTMENT");
      assertThat(entries)
          .extracting(entry -> entry.get("amountUzs"))
          .containsExactly("70000", "300000", "-30000");
      assertThat(entries)
          .extracting(entry -> entry.get("balanceAfterUzs"))
          .containsExactly("70000", "370000", "340000");
      Map<String, Object> charge = new LinkedHashMap<>();
      charge.put("id", entries.get(1).get("id"));
      charge.put(
          "sequence",
          single(
              "SELECT sequence::text FROM customer_ledger WHERE order_id = ?",
              String.class,
              order));
      charge.put("operationId", operation.toString());
      charge.put("kind", "CHARGE");
      charge.put("amountUzs", "300000");
      charge.put("balanceAfterUzs", "370000");
      charge.put("createdAt", moment);
      charge.put("reason", null);
      charge.put("actor", Map.of("id", admin.toString(), "label", "owner"));
      charge.put(
          "order",
          Map.of(
              "id",
              order.toString(),
              "number",
              single("SELECT number FROM orders WHERE id = ?", String.class, order)));
      charge.put("paymentId", null);
      assertThat(entries.get(1)).isEqualTo(charge);
      assertThat(entries.get(0)).containsEntry("reason", "Eski qarz").containsEntry("order", null);
    }

    @Test
    void ofSomeoneWhoOwesNothingIsEmpty() {
      MvcTestResult result = get(FINANCE + "/customers/" + customer, ADMIN_TOKEN);

      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .containsEntry("balanceUzs", "0")
          .containsEntry("openingRecorded", false)
          .containsEntry("entries", List.of());
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.pagination"))
          .isEqualTo(Map.of("page", 1, "limit", 24, "total", 0, "totalPages", 0));
    }

    @Test
    void cutToATimeStillCountsTheBalanceOverAllOfIt() {
      movement("OPENING", 70_000, null, "2026-03-01T10:00:00Z");
      movement("ADJUSTMENT", 5_000, null, "2026-03-02T10:00:00Z");
      movement("ADJUSTMENT", -1_000, null, "2026-03-03T10:00:00Z");

      MvcTestResult result =
          get(
              FINANCE + "/customers/" + customer,
              ADMIN_TOKEN,
              "from",
              "2026-03-02T10:00:00Z",
              "to",
              "2026-03-03T10:00Z");

      assertThat(JsonPath.<List<String>>read(body(result), "$.entries[*].balanceAfterUzs"))
          .containsExactly("75000");
      assertThat(JsonPath.<String>read(body(result), "$.balanceUzs")).isEqualTo("74000");
      assertThat(JsonPath.<Integer>read(body(result), "$.pagination.total")).isEqualTo(1);
      assertThat(
              JsonPath.<List<String>>read(
                  body(
                      get(
                          FINANCE + "/customers/" + customer,
                          ADMIN_TOKEN,
                          "from",
                          "2026-03-02T10:00:00.001Z")),
                  "$.entries[*].balanceAfterUzs"))
          .containsExactly("74000");
      assertThat(
              JsonPath.<List<String>>read(
                  body(
                      get(
                          FINANCE + "/customers/" + customer,
                          ADMIN_TOKEN,
                          "to",
                          "2026-03-02T10:00:00Z")),
                  "$.entries[*].balanceAfterUzs"))
          .containsExactly("70000");
    }

    @Test
    void comesAPageAtATimeInTheOrderItWasRecorded() {
      movement("OPENING", 70_000, null, "2026-03-03T10:00:00Z");
      movement("ADJUSTMENT", 5_000, null, "2026-03-01T10:00:00Z");
      movement("ADJUSTMENT", -1_000, null, "2026-03-02T10:00:00Z");

      MvcTestResult result =
          get(FINANCE + "/customers/" + customer, ADMIN_TOKEN, "page", "2", "limit", "2");

      assertThat(JsonPath.<List<String>>read(body(result), "$.entries[*].balanceAfterUzs"))
          .containsExactly("74000");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.pagination"))
          .isEqualTo(Map.of("page", 2, "limit", 2, "total", 3, "totalPages", 2));
    }

    @Test
    void doesNotShowAnotherCustomersMovements() {
      UUID other = identity.customerId(identity.customer("+998935550011", "Bobur"));
      movement(other, "OPENING", 9_000, null);
      movement("OPENING", 70_000, null);

      MvcTestResult result = get(FINANCE + "/customers/" + customer, ADMIN_TOKEN);

      assertThat(JsonPath.<List<String>>read(body(result), "$.entries[*].balanceAfterUzs"))
          .containsExactly("70000");
      assertThat(JsonPath.<String>read(body(result), "$.balanceUzs")).isEqualTo("70000");
    }

    @Test
    void isNotShownWhenItIsBelowNothing() {
      movement("ADJUSTMENT", -1, null);

      assertError(
          get(FINANCE + "/customers/" + customer, ADMIN_TOKEN),
          500,
          "FINANCE_INTEGRITY",
          BALANCE_REVIEW);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/payments"})
    void isAskedForByAnIdAPageAndATime(String part) {
      String path = FINANCE + "/customers/" + customer + part;

      assertError(
          get(FINANCE + "/customers/" + UUID.randomUUID() + part, ADMIN_TOKEN),
          404,
          "NOT_FOUND",
          NOT_FOUND);
      assertError(
          get(FINANCE + "/customers/7" + part, ADMIN_TOKEN), 400, "INVALID_REQUEST", INVALID);
      for (String[] query :
          List.of(
              new String[] {"search", "a"},
              new String[] {"page", "0"},
              new String[] {"limit", "101"},
              new String[] {"from", "2026-03-02"},
              new String[] {"to", "2026-03-02T10:00:00+05:00"},
              new String[] {"from", "2026-02-30T10:00:00Z"},
              new String[] {"from", "2026-03-02T10:00:00Z", "to", "2026-03-02T10:00:00Z"},
              new String[] {"from", "2026-03-03T10:00:00Z", "to", "2026-03-02T10:00:00Z"})) {
        assertError(get(path, ADMIN_TOKEN, query), 400, "INVALID_REQUEST", INVALID);
      }
      assertThat(
              get(
                  path,
                  ADMIN_TOKEN,
                  "from",
                  "2026-03-02T10:00:00Z",
                  "to",
                  "2026-03-02T10:00:00.001Z"))
          .hasStatusOk();
    }
  }

  @Nested
  class ACustomersPayments {

    @Test
    void areListedOldestFirst() {
      UUID first = completed().create();
      UUID second = completed().create();
      UUID operation = UUID.randomUUID();
      String received = FinanceApiIT.this.second.minusSeconds(30).toString();
      settle(first, body(operation, 1, 1, "PARTIAL", 140_000, "CASH", received));
      clock.advance(Duration.ofSeconds(2));
      settle(second, body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "TRANSFER", received));
      UUID guest = orderOfAGuest().status("COMPLETED").gathered().create();
      settle(guest, body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", received));

      MvcTestResult result = get(FINANCE + "/customers/" + customer + "/payments", ADMIN_TOKEN);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(JsonPath.<List<String>>read(body(result), "$.items[*].orderId"))
          .containsExactly(first.toString(), second.toString());
      assertThat(JsonPath.<List<String>>read(body(result), "$.items[*].method"))
          .containsExactly("CASH", "TRANSFER");
      Map<String, Object> payment = new LinkedHashMap<>();
      payment.put(
          "id",
          single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, first).toString());
      payment.put("operationId", operation.toString());
      payment.put("orderId", first.toString());
      payment.put("amountUzs", "140000");
      payment.put("effectiveAmountUzs", "140000");
      payment.put("method", "CASH");
      payment.put("receivedAt", received.replace("Z", ".000Z"));
      payment.put("recordedAt", moment);
      payment.put("correctionRevision", 0);
      payment.put("actor", Map.of("id", admin.toString(), "label", "owner"));
      payment.put("corrections", List.of());
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.items[0]")).isEqualTo(payment);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.pagination"))
          .isEqualTo(Map.of("page", 1, "limit", 24, "total", 2, "totalPages", 1));
    }

    @Test
    void areCutToWhenTheyWereRecordedAndComeAPageAtATime() {
      UUID first = completed().create();
      UUID second = completed().create();
      String received = FinanceApiIT.this.second.minusSeconds(30).toString();
      settle(first, body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CASH", received));
      clock.advance(Duration.ofSeconds(2));
      settle(second, body(UUID.randomUUID(), 1, 1, "FULL", TOTAL, "CARD", received));
      String path = FINANCE + "/customers/" + customer + "/payments";
      String between = FinanceApiIT.this.second.plusSeconds(1).toString();

      assertThat(
              JsonPath.<List<String>>read(
                  body(get(path, ADMIN_TOKEN, "to", between)), "$.items[*].method"))
          .containsExactly("CASH");
      assertThat(
              JsonPath.<List<String>>read(
                  body(get(path, ADMIN_TOKEN, "from", between)), "$.items[*].method"))
          .containsExactly("CARD");
      MvcTestResult page = get(path, ADMIN_TOKEN, "page", "2", "limit", "1");
      assertThat(JsonPath.<List<String>>read(body(page), "$.items[*].method"))
          .containsExactly("CARD");
      assertThat(JsonPath.<Map<String, Object>>read(body(page), "$.pagination"))
          .isEqualTo(Map.of("page", 2, "limit", 1, "total", 2, "totalPages", 2));
    }

    @Test
    void showWhatACorrectedPaymentCountsAs() {
      UUID order = completed().create();
      UUID payment = orders.payment(order, 100_000, admin);
      orders.correction(payment, 1, 90_000, admin);

      MvcTestResult result = get(FINANCE + "/customers/" + customer + "/payments", ADMIN_TOKEN);

      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.items[0]"))
          .containsEntry("amountUzs", "100000")
          .containsEntry("effectiveAmountUzs", "90000")
          .containsEntry("correctionRevision", 1);
      assertThat(JsonPath.<List<Object>>read(body(result), "$.items[0].corrections")).hasSize(1);
    }
  }

  private void assertNothingRecorded(UUID order) {
    assertThat(count("order_settlements WHERE order_id = ?", order)).isZero();
    assertThat(count("order_payments WHERE order_id = ?", order)).isZero();
    assertThat(count("customer_ledger WHERE order_id = ?", order)).isZero();
    assertThat(count("idempotency_records WHERE scope LIKE 'p7:finance:%'")).isZero();
    assertThat(orders.versionOf(order)).isEqualTo(1);
    assertThat(audit(order)).isEmpty();
    assertThat(financeVersion()).isEqualTo(1);
  }

  /** Runs now the checks the database would run when the change is kept. */
  private void assertTheDatabaseAgrees() {
    jdbc.sql("SET CONSTRAINTS ALL IMMEDIATE").update();
    jdbc.sql("SET CONSTRAINTS ALL DEFERRED").update();
  }

  /** Two boxes of chocolate and three blocks of wafers, placed by the customer. */
  private OrderFixture.Row order() {
    return orderOfAGuest().byCustomer(customer, customerUser);
  }

  private OrderFixture.Row completed() {
    return order().status("COMPLETED").gathered();
  }

  private OrderFixture.Row orderOfAGuest() {
    return orders
        .order()
        .line(chocolate, "CH-001", "BOX", 2, 190_000)
        .line(wafers, "WF-002", "BLOCK", 3, 20_000);
  }

  private UUID movement(String kind, long amountUzs, UUID order) {
    return movement(customer, kind, amountUzs, order);
  }

  private UUID movement(String kind, long amountUzs, UUID order, String at) {
    UUID id = movement(customer, kind, amountUzs, order);
    jdbc.sql("SET LOCAL session_replication_role = replica").update();
    jdbc.sql("UPDATE customer_ledger SET created_at = CAST(? AS timestamptz) WHERE id = ?")
        .params(at, id)
        .update();
    jdbc.sql("SET LOCAL session_replication_role = origin").update();
    return id;
  }

  /** A movement of a customer's account kept from before, recorded by the administrator. */
  private UUID movement(UUID owner, String kind, long amountUzs, UUID order) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO customer_ledger (id, operation_id, customer_id, order_id, kind, amount_uzs,
              actor_id, reason)
            VALUES (?, ?, ?, ?, CAST(? AS "LedgerKind"), ?, ?, 'Eski qarz')
            """)
        .params(id, UUID.randomUUID(), owner, order, kind, amountUzs, admin)
        .update();
    return id;
  }

  /** An answer kept under some other keys than this administrator's. */
  private void remembered(String scope, UUID operation, UUID order) {
    jdbc.sql(
            """
            INSERT INTO idempotency_records (scope, key, request_hash, actor_id, status,
              response_code, response, expires_at)
            VALUES (?, ?, ?, ?, 'COMPLETED', 200, CAST(? AS jsonb), now() + interval '1 day')
            """)
        .params(
            scope,
            operation.toString(),
            "0".repeat(64),
            admin,
            "{\"operationId\":\"%s\",\"kind\":\"SETTLEMENT\",\"customerId\":null,\"orderId\":\"%s\",\"paymentId\":null,\"correctionId\":null}"
                .formatted(operation, order))
        .update();
  }

  /** An operation of this administrator's that some request has begun and not finished. */
  private void beingRecorded(UUID operation, String hash) {
    jdbc.sql(
            """
            INSERT INTO idempotency_records (scope, key, request_hash, actor_id, status,
              lease_token, lease_until, expires_at)
            VALUES (?, ?, ?, ?, 'PROCESSING', gen_random_uuid(), now() + interval '1 minute',
              now() + interval '1 day')
            """)
        .params("p7:finance:" + admin, operation.toString(), hash, admin)
        .update();
  }

  private long balance() {
    return single(
        "SELECT coalesce(sum(amount_uzs), 0)::bigint FROM customer_ledger WHERE customer_id = ?",
        Long.class,
        customer);
  }

  private int financeVersion() {
    return single("SELECT finance_version FROM customers WHERE id = ?", Integer.class, customer);
  }

  private int count(String from, Object... params) {
    return jdbc.sql("SELECT count(*) FROM " + from).params(params).query(Integer.class).single();
  }

  private <T> T single(String sql, Class<T> type, Object... params) {
    return jdbc.sql(sql).params(params).query(type).single();
  }

  private Map<String, Object> row(String sql, Object... params) {
    return jdbc.sql(sql).params(params).query().singleRow();
  }

  private static Map<String, Object> receipt(
      UUID operation, UUID customer, UUID order, UUID payment) {
    Map<String, Object> receipt = new LinkedHashMap<>();
    receipt.put("operationId", operation.toString());
    receipt.put("kind", "SETTLEMENT");
    receipt.put("customerId", customer == null ? null : customer.toString());
    receipt.put("orderId", order.toString());
    receipt.put("paymentId", payment == null ? null : payment.toString());
    receipt.put("correctionId", null);
    return receipt;
  }

  private static Map<String, Object> listed(
      UUID id, String name, String phone, int version, String balance) {
    return Map.of(
        "id",
        id.toString(),
        "displayName",
        name,
        "phone",
        phone,
        "version",
        version,
        "balanceUzs",
        balance);
  }

  private Map<String, Object> audited(
      UUID order, UUID operation, String mode, long paid, long charged) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("actor_id", admin);
    row.put("actor_role", "ADMIN");
    row.put("action", "ORDER_SETTLED");
    row.put("entity_type", "Order");
    row.put("before", null);
    row.put(
        "after",
        Map.of(
            "revision",
            1,
            "totalUzs",
            Long.toString(TOTAL),
            "mode",
            mode,
            "paidUzs",
            Long.toString(paid),
            "chargedUzs",
            Long.toString(charged)));
    row.put("reason", null);
    row.put("request_id", operation.toString());
    row.put("created_at", moment);
    return row;
  }

  private List<Map<String, Object>> audit(UUID order) {
    List<Map<String, Object>> rows =
        jdbc.sql(
                """
                SELECT actor_id, actor_role::text AS actor_role, action, entity_type,
                  before::text AS before, after::text AS after, reason, request_id,
                  to_char(created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"') AS created_at
                FROM audit_log WHERE entity_id = ? ORDER BY created_at
                """)
            .param(order.toString())
            .query()
            .listOfRows();
    rows.forEach(
        row -> row.computeIfPresent("after", (key, json) -> JsonPath.read((String) json, "$")));
    return rows;
  }

  private static String body(
      UUID operation,
      int version,
      int revision,
      String mode,
      long paid,
      String method,
      String receivedAt) {
    return ("{\"operationId\":\"%s\",\"confirmed\":true,\"expectedVersion\":%d,"
            + "\"expectedRevision\":%d,\"mode\":\"%s\",\"paidUzs\":\"%d\",\"method\":%s,"
            + "\"receivedAt\":%s}")
        .formatted(operation, version, revision, mode, paid, quoted(method), quoted(receivedAt));
  }

  private static String quoted(String value) {
    return value == null ? "null" : "\"" + value + "\"";
  }

  private MvcTestResult settle(UUID order, String body) {
    return change(FINANCE + "/orders/" + order + "/settlement", ADMIN_TOKEN, body);
  }

  private MvcTestResult get(String path, String token, String... parameters) {
    MockMvcTester.MockMvcRequestBuilder request =
        mvc.get().uri(path).cookie(new Cookie(SESSION_COOKIE, token));
    for (int i = 0; i < parameters.length; i += 2) {
      request.param(parameters[i], parameters[i + 1]);
    }
    MvcTestResult result = request.exchange();
    identity.sync();
    return result;
  }

  private MvcTestResult change(String path, String token, String body) {
    MvcTestResult result =
        mvc.post()
            .uri(path)
            .header("Origin", ORIGIN)
            .contentType(MediaType.APPLICATION_JSON)
            .cookie(new Cookie(SESSION_COOKIE, token))
            .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
            .content(body)
            .exchange();
    identity.sync();
    return result;
  }

  private static String body(MvcTestResult result) {
    try {
      return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    } catch (java.io.UnsupportedEncodingException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
