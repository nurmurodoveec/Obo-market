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
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;
import uz.obo.platform.testing.MovableClock;
import uz.obo.platform.testing.OrderFixture;
import uz.obo.platform.testing.StaffFixture;

/**
 * What a customer owes beyond the settlement of an order, for the administrator, end to end against
 * PostgreSQL: a debt from before these records, payments of a debt, adjustments, and corrections of
 * payments.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(MovableClock.Configuration.class)
class FinanceDebtApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String ADMIN_TOKEN = IdentityFixture.SESSION_TOKEN;
  private static final String OTHER_TOKEN = "e".repeat(43);
  private static final String FINANCE = "/api/admin/finance";
  private static final String INVALID = "The financial request is invalid";
  private static final String NOT_FOUND = "The financial resource was not found";
  private static final String FORBIDDEN = "Access is forbidden";
  private static final String STALE = "The customer balance changed; refresh before recording";
  private static final String BELOW_NOTHING =
      "This operation would create an unsupported negative customer balance";
  private static final String OVERFLOW = "The customer balance exceeds the supported range";
  private static final String FUTURE = "Actual payment time cannot be in the future";
  private static final String BALANCE_REVIEW = "The customer balance needs an authorized review";
  private static final String WRONG_ORDER =
      "Repayment allocation requires this customer\u2019s settled order";

  /** What the order of {@link #completed()} comes to. */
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
    second = clock.instant().truncatedTo(ChronoUnit.SECONDS);
    clock.holdAt(second.plusNanos(123_456_000));
    moment = second.toString().replace("Z", ".123Z");
  }

  @AfterEach
  void putTheClockBack() {
    clock.reset();
  }

  @Nested
  class ADebtFromBefore {

    @Test
    void isRecordedOnceWithItsReason() {
      UUID operation = UUID.randomUUID();

      MvcTestResult result =
          post(
              opening(), movement(operation, 1, "1250000", "  Daftardagi \"eski\" qarz \\ 2025  "));

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .isEqualTo(receipt(operation, "OPENING", customer, null, null, null));
      assertThat(row("SELECT * FROM customer_ledger WHERE customer_id = ?", customer))
          .containsEntry("operation_id", operation)
          .containsEntry("kind", "OPENING")
          .containsEntry("amount_uzs", 1_250_000L)
          .containsEntry("order_id", null)
          .containsEntry("payment_id", null)
          .containsEntry("actor_id", admin)
          .containsEntry("reason", "Daftardagi \"eski\" qarz \\ 2025");
      assertThat(
              single(
                  "SELECT created_at = CAST(? AS timestamptz) FROM customer_ledger"
                      + " WHERE operation_id = ?",
                  Boolean.class,
                  moment,
                  operation))
          .isTrue();
      assertThat(financeVersion()).isEqualTo(2);
      assertThat(audit(operation))
          .containsExactly(
              audited(
                  "FINANCE_OPENING",
                  "Customer",
                  customer,
                  Map.of("balanceUzs", "0"),
                  Map.of("balanceUzs", "1250000", "amountUzs", "1250000"),
                  "Daftardagi \"eski\" qarz \\ 2025",
                  operation));
      String account = body(get(FINANCE + "/customers/" + customer));
      assertThat(JsonPath.<String>read(account, "$.balanceUzs")).isEqualTo("1250000");
      assertThat(JsonPath.<Boolean>read(account, "$.openingRecorded")).isTrue();
      assertThat(JsonPath.<String>read(account, "$.entries[0].kind")).isEqualTo("OPENING");
      assertThat(JsonPath.<Integer>read(account, "$.customer.version")).isEqualTo(2);
      assertThat(count("order_payments")).isZero();
      assertTheDatabaseAgrees();
    }

    @Test
    void isKeptUnderItsKeyAsTheRunningSystemKeepsIt() {
      UUID operation = UUID.randomUUID();

      post(opening(), movement(operation, 1, "500", " Eski \"qarz\" \\ ё "));

      String instructions =
          "{\"id\":\"%s\",\"input\":{\"amountUzs\":\"500\",\"confirmed\":true,".formatted(customer)
              + "\"expectedVersion\":1,\"operationId\":\"%s\",".formatted(operation)
              + "\"reason\":\"Eski \\\"qarz\\\" \\\\ ё\"},\"kind\":\"OPENING\"}";
      assertThat(hashOf(operation)).isEqualTo(Tokens.sha256(instructions));
    }

    @Test
    void isNotRecordedTwice() {
      post(opening(), movement(UUID.randomUUID(), 1, "500", "Eski qarz"));
      String before = everything();

      assertError(
          post(opening(), movement(UUID.randomUUID(), 2, "700", "Yana")),
          409,
          "OPENING_EXISTS",
          "Opening debt has already been recorded");
      assertThat(everything()).isEqualTo(before);
    }

    @Test
    void sentAgainIsAnsweredAsTheFirstTimeAndRecordsNothingMore() {
      UUID operation = UUID.randomUUID();
      String body = movement(operation, 1, "500", "Eski qarz");
      String first = body(post(opening(), body));
      String before = everything();

      // The account has its next version by now; the same instructions are still the same.
      MvcTestResult again = post(opening(), body);

      assertThat(again).hasStatusOk();
      assertThat(body(again)).isEqualTo(first);
      assertThat(everything()).isEqualTo(before);
      assertError(
          post(opening(), movement(operation, 1, "501", "Eski qarz")),
          409,
          "IDEMPOTENCY_CONFLICT",
          "This operation key already belongs to different financial instructions");
      assertError(
          post(adjustments(), movement(operation, 1, "500", "Eski qarz")),
          409,
          "IDEMPOTENCY_CONFLICT",
          "This operation key already belongs to different financial instructions");
      assertThat(everything()).isEqualTo(before);
      assertThat(JsonPath.<String>read(body(get(FINANCE + "/operations/" + operation)), "$.kind"))
          .isEqualTo("OPENING");
    }

    @Test
    void isRefusedForAnAccountThatChangedSinceTheDecision() {
      kept("ADJUSTMENT", 100);
      String before = everything();

      assertError(
          post(opening(), movement(UUID.randomUUID(), 2, "500", "Eski qarz")),
          409,
          "FINANCE_STALE",
          STALE);
      assertThat(everything()).isEqualTo(before);
    }

    @Test
    void isRefusedForNobody() {
      assertError(
          post(
              "/customers/" + UUID.randomUUID() + "/opening",
              movement(UUID.randomUUID(), 1, "500", "Eski qarz")),
          404,
          "NOT_FOUND",
          NOT_FOUND);
      assertThat(count("idempotency_records")).isZero();
    }

    @Test
    void isRefusedBeforeAnythingElseWhenTheAccountChanged() {
      // Stale, already entered and at its last version at once: stale is said first.
      kept("OPENING", 100);
      version(Integer.MAX_VALUE);

      assertError(
          post(opening(), movement(UUID.randomUUID(), 5, "500", "Eski qarz")),
          409,
          "FINANCE_STALE",
          STALE);
      assertError(
          post(opening(), movement(UUID.randomUUID(), Integer.MAX_VALUE, "500", "Eski qarz")),
          409,
          "FINANCE_LIMIT",
          "The customer account needs an authorized review");
    }

    @Test
    void isRefusedOnceEnteredEvenWhenTheBalanceIsUnsound() {
      kept("OPENING", 100);
      kept("ADJUSTMENT", -500);

      assertError(
          post(opening(), movement(UUID.randomUUID(), 1, "500", "Eski qarz")),
          409,
          "OPENING_EXISTS",
          "Opening debt has already been recorded");
    }

    @Test
    void isRefusedWhileTheBalanceIsBelowNothing() {
      kept("ADJUSTMENT", -500);

      assertError(
          post(opening(), movement(UUID.randomUUID(), 1, "500", "Eski qarz")),
          500,
          "FINANCE_INTEGRITY",
          BALANCE_REVIEW);
    }

    @Test
    void isRefusedWhenTheDebtWouldNotFit() {
      kept("ADJUSTMENT", Long.MAX_VALUE - 10);
      String before = everything();

      assertError(
          post(opening(), movement(UUID.randomUUID(), 1, "11", "Eski qarz")),
          400,
          "MONEY_OVERFLOW",
          OVERFLOW);
      assertThat(everything()).isEqualTo(before);
      assertThat(post(opening(), movement(UUID.randomUUID(), 1, "10", "Eski qarz"))).hasStatusOk();
      assertThat(balance()).isEqualTo(Long.MAX_VALUE);
    }
  }

  @Nested
  class AnAdjustment {

    @Test
    void raisesWhatIsOwed() {
      UUID operation = UUID.randomUUID();

      MvcTestResult result = post(adjustments(), movement(operation, 1, "75000", "Yetkazish haqi"));

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .isEqualTo(receipt(operation, "ADJUSTMENT", customer, null, null, null));
      assertThat(row("SELECT * FROM customer_ledger WHERE operation_id = ?", operation))
          .containsEntry("customer_id", customer)
          .containsEntry("kind", "ADJUSTMENT")
          .containsEntry("amount_uzs", 75_000L)
          .containsEntry("order_id", null)
          .containsEntry("payment_id", null)
          .containsEntry("actor_id", admin)
          .containsEntry("reason", "Yetkazish haqi");
      assertThat(financeVersion()).isEqualTo(2);
      assertThat(audit(operation))
          .containsExactly(
              audited(
                  "FINANCE_ADJUSTMENT",
                  "Customer",
                  customer,
                  Map.of("balanceUzs", "0"),
                  Map.of("balanceUzs", "75000", "amountUzs", "75000"),
                  "Yetkazish haqi",
                  operation));
      assertThat(
              JsonPath.<Boolean>read(
                  body(get(FINANCE + "/customers/" + customer)), "$.openingRecorded"))
          .isFalse();
      assertTheDatabaseAgrees();
    }

    @Test
    void lowersWhatIsOwedDownToNothing() {
      kept("ADJUSTMENT", 75_000);
      UUID operation = UUID.randomUUID();

      assertThat(post(adjustments(), movement(operation, 1, "-75000", "Kechirildi"))).hasStatusOk();

      assertThat(balance()).isZero();
      assertThat(
              single(
                  "SELECT amount_uzs FROM customer_ledger WHERE operation_id = ?",
                  Long.class,
                  operation))
          .isEqualTo(-75_000L);
      assertThat(audit(operation).get(0))
          .containsEntry("before", Map.of("balanceUzs", "75000"))
          .containsEntry("after", Map.of("balanceUzs", "0", "amountUzs", "-75000"));
      String instructions =
          "{\"id\":\"%s\",\"input\":{\"amountUzs\":\"-75000\",\"confirmed\":true,"
                  .formatted(customer)
              + "\"expectedVersion\":1,\"operationId\":\"%s\",".formatted(operation)
              + "\"reason\":\"Kechirildi\"},\"kind\":\"ADJUSTMENT\"}";
      assertThat(hashOf(operation)).isEqualTo(Tokens.sha256(instructions));
    }

    @Test
    void doesNotLowerItBelowNothing() {
      kept("ADJUSTMENT", 75_000);
      String before = everything();

      assertError(
          post(adjustments(), movement(UUID.randomUUID(), 1, "-75001", "Kechirildi")),
          409,
          "OVERPAYMENT",
          BELOW_NOTHING);
      assertThat(everything()).isEqualTo(before);
    }

    @Test
    void doesNotRaiseItPastWhatCanBeKept() {
      kept("ADJUSTMENT", Long.MAX_VALUE - 10);

      assertError(
          post(adjustments(), movement(UUID.randomUUID(), 1, "11", "Ko‘p")),
          400,
          "MONEY_OVERFLOW",
          OVERFLOW);
      assertThat(post(adjustments(), movement(UUID.randomUUID(), 1, "10", "Ko‘p"))).hasStatusOk();
    }

    @Test
    void isRefusedForAnAccountThatChangedAndForNobody() {
      kept("ADJUSTMENT", 75_000);
      String before = everything();

      assertError(
          post(adjustments(), movement(UUID.randomUUID(), 2, "-80000", "Kechirildi")),
          409,
          "FINANCE_STALE",
          STALE);
      assertError(
          post(
              "/customers/" + UUID.randomUUID() + "/adjustments",
              movement(UUID.randomUUID(), 1, "5", "Kechirildi")),
          404,
          "NOT_FOUND",
          NOT_FOUND);
      version(Integer.MAX_VALUE);
      assertError(
          post(adjustments(), movement(UUID.randomUUID(), Integer.MAX_VALUE, "5", "Kechirildi")),
          409,
          "FINANCE_LIMIT",
          "The customer account needs an authorized review");
      version(1);
      assertThat(everything()).isEqualTo(before);
    }

    @Test
    void isRefusedWhileTheBalanceIsBelowNothing() {
      kept("ADJUSTMENT", -500);

      assertError(
          post(adjustments(), movement(UUID.randomUUID(), 1, "900", "To‘g‘rilash")),
          500,
          "FINANCE_INTEGRITY",
          BALANCE_REVIEW);
    }

    @Test
    void mayFollowAnotherEachOnTheVersionBefore() {
      post(adjustments(), movement(UUID.randomUUID(), 1, "100", "Bir"));
      post(adjustments(), movement(UUID.randomUUID(), 2, "200", "Ikki"));
      post(opening(), movement(UUID.randomUUID(), 3, "300", "Eski qarz"));

      assertThat(balance()).isEqualTo(600);
      assertThat(financeVersion()).isEqualTo(4);
      String account = body(get(FINANCE + "/customers/" + customer));
      assertThat(JsonPath.<List<String>>read(account, "$.entries[*].balanceAfterUzs"))
          .containsExactly("100", "300", "600");
    }
  }

  @Nested
  class APaymentOfADebt {

    @Test
    void lowersWhatIsOwedAndKeepsThePayment() {
      kept("OPENING", 900_000);
      UUID operation = UUID.randomUUID();
      String received = second.minusSeconds(3600).toString().replace("Z", ".987654Z");

      MvcTestResult result =
          post(
              payments(),
              payment(operation, 1, "400000", "TRANSFER", received, " Bank orqali ", null));

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      UUID id =
          single("SELECT id FROM order_payments WHERE operation_id = ?", UUID.class, operation);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .isEqualTo(receipt(operation, "PAYMENT", customer, null, id, null));
      assertThat(row("SELECT * FROM order_payments WHERE id = ?", id))
          .containsEntry("customer_id", customer)
          .containsEntry("order_id", null)
          .containsEntry("amount_uzs", 400_000L)
          .containsEntry("actor_id", admin)
          .containsEntry("note", "Bank orqali");
      assertThat(
              row(
                  """
                  SELECT method::text AS method,
                    received_at = CAST(? AS timestamptz) AS received,
                    created_at = CAST(? AS timestamptz) AS recorded
                  FROM order_payments WHERE id = ?
                  """,
                  second.minusSeconds(3600).toString().replace("Z", ".987Z"),
                  moment,
                  id))
          .containsEntry("method", "TRANSFER")
          .containsEntry("received", true)
          .containsEntry("recorded", true);
      assertThat(row("SELECT * FROM customer_ledger WHERE operation_id = ?", operation))
          .containsEntry("customer_id", customer)
          .containsEntry("kind", "PAYMENT")
          .containsEntry("amount_uzs", -400_000L)
          .containsEntry("order_id", null)
          .containsEntry("payment_id", id)
          .containsEntry("actor_id", admin)
          .containsEntry("reason", "Bank orqali");
      assertThat(balance()).isEqualTo(500_000);
      assertThat(financeVersion()).isEqualTo(2);
      assertThat(audit(operation))
          .containsExactly(
              audited(
                  "FINANCE_PAYMENT",
                  "Customer",
                  customer,
                  Map.of("balanceUzs", "900000"),
                  Map.of("balanceUzs", "500000", "amountUzs", "400000", "paymentId", id.toString()),
                  "Bank orqali",
                  operation));
      String instructions =
          "{\"id\":\"%s\",\"input\":{\"amountUzs\":\"400000\",\"confirmed\":true,"
                  .formatted(customer)
              + "\"expectedVersion\":1,\"method\":\"TRANSFER\",\"operationId\":\"%s\","
                  .formatted(operation)
              + "\"reason\":\"Bank orqali\",\"receivedAt\":\"%s\"},\"kind\":\"PAYMENT\"}"
                  .formatted(received);
      assertThat(hashOf(operation)).isEqualTo(Tokens.sha256(instructions));
      String listed = body(get(FINANCE + "/customers/" + customer + "/payments"));
      assertThat(JsonPath.<String>read(listed, "$.items[0].id")).isEqualTo(id.toString());
      assertThat(JsonPath.<String>read(listed, "$.items[0].effectiveAmountUzs"))
          .isEqualTo("400000");
      assertThat(JsonPath.<Object>read(listed, "$.items[0].orderId")).isNull();
      assertTheDatabaseAgrees();
    }

    @Test
    void needsNoReason() {
      kept("OPENING", 900_000);
      UUID operation = UUID.randomUUID();
      String received = second.toString();

      assertThat(post(payments(), payment(operation, 1, "900000", "CASH", received, null, null)))
          .hasStatusOk();

      assertThat(row("SELECT * FROM order_payments WHERE operation_id = ?", operation))
          .containsEntry("note", null);
      assertThat(row("SELECT * FROM customer_ledger WHERE operation_id = ?", operation))
          .containsEntry("reason", null);
      assertThat(audit(operation).get(0)).containsEntry("reason", null);
      assertThat(balance()).isZero();
      String instructions =
          "{\"id\":\"%s\",\"input\":{\"amountUzs\":\"900000\",\"confirmed\":true,"
                  .formatted(customer)
              + "\"expectedVersion\":1,\"method\":\"CASH\",\"operationId\":\"%s\","
                  .formatted(operation)
              + "\"receivedAt\":\"%s\"},\"kind\":\"PAYMENT\"}".formatted(received);
      assertThat(hashOf(operation)).isEqualTo(Tokens.sha256(instructions));
    }

    @Test
    void isNoMoreThanIsOwed() {
      kept("OPENING", 900_000);
      String before = everything();

      assertError(
          post(
              payments(),
              payment(UUID.randomUUID(), 1, "900001", "CASH", second.toString(), null, null)),
          409,
          "OVERPAYMENT",
          BELOW_NOTHING);
      assertThat(everything()).isEqualTo(before);
    }

    @Test
    void countsTowardsARecordedOrderOfTheCustomer() {
      UUID order = settled("PARTIAL", 140_000);
      UUID operation = UUID.randomUUID();

      MvcTestResult result =
          post(payments(), payment(operation, 2, "300000", "CARD", second.toString(), null, order));

      assertThat(result).hasStatusOk();
      UUID id =
          single("SELECT id FROM order_payments WHERE operation_id = ?", UUID.class, operation);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .isEqualTo(receipt(operation, "PAYMENT", customer, order, id, null));
      assertThat(row("SELECT * FROM order_payments WHERE id = ?", id))
          .containsEntry("order_id", order)
          .containsEntry("customer_id", customer);
      assertThat(row("SELECT * FROM customer_ledger WHERE operation_id = ?", operation))
          .containsEntry("order_id", order)
          .containsEntry("payment_id", id)
          .containsEntry("amount_uzs", -300_000L);
      assertThat(orders.versionOf(order)).isEqualTo(3);
      assertThat(
              single(
                  "SELECT updated_at = CAST(? AS timestamptz) FROM orders WHERE id = ?",
                  Boolean.class,
                  moment,
                  order))
          .isTrue();
      assertThat(financeVersion()).isEqualTo(3);
      assertThat(balance()).isZero();
      String money = body(get(FINANCE + "/orders/" + order));
      assertThat(JsonPath.<String>read(money, "$.item.paidUzs")).isEqualTo("440000");
      assertThat(JsonPath.<String>read(money, "$.item.remainingUzs")).isEqualTo("0");
      assertThat(JsonPath.<Integer>read(money, "$.item.version")).isEqualTo(3);
      assertThat(JsonPath.<List<String>>read(money, "$.item.payments[*].amountUzs"))
          .containsExactlyInAnyOrder("140000", "300000");
      String instructions =
          "{\"id\":\"%s\",\"input\":{\"amountUzs\":\"300000\",\"confirmed\":true,"
                  .formatted(customer)
              + "\"expectedVersion\":2,\"method\":\"CARD\",\"operationId\":\"%s\","
                  .formatted(operation)
              + "\"orderId\":\"%s\",\"receivedAt\":\"%s\"},\"kind\":\"PAYMENT\"}"
                  .formatted(order, second);
      assertThat(hashOf(operation)).isEqualTo(Tokens.sha256(instructions));
      assertTheDatabaseAgrees();
    }

    @Test
    void isNoMoreThanIsUnpaidOfTheOrderItCountsTowards() {
      UUID order = settled("PARTIAL", 140_000);
      kept("ADJUSTMENT", 50_000);
      String before = everything();

      assertError(
          post(
              payments(),
              payment(UUID.randomUUID(), 2, "300001", "CARD", second.toString(), null, order)),
          409,
          "OVERPAYMENT",
          "This amount exceeds the unallocated order debt");
      assertThat(everything()).isEqualTo(before);
      // Without the order the same money is taken: the customer owes that much.
      assertThat(
              post(
                  payments(),
                  payment(UUID.randomUUID(), 2, "300001", "CARD", second.toString(), null, null)))
          .hasStatusOk();
    }

    @Test
    void countsWhatAnOrderIsPaidAsItsPaymentsWereCorrected() {
      UUID order = settled("PARTIAL", 140_000);
      UUID first = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      post(
          corrections(first),
          correction(UUID.randomUUID(), 2, 0, "100000", "CASH", second.toString(), "Kam"));
      kept("ADJUSTMENT", 10);
      // 340 000 of the order is unpaid now; the customer owes 10 more than that.

      assertError(
          post(
              payments(),
              payment(UUID.randomUUID(), 3, "340001", "CASH", second.toString(), null, order)),
          409,
          "OVERPAYMENT",
          "This amount exceeds the unallocated order debt");
      assertThat(
              post(
                  payments(),
                  payment(UUID.randomUUID(), 3, "340000", "CASH", second.toString(), null, order)))
          .hasStatusOk();
    }

    @Test
    void doesNotCountTowardsAnOrderThatIsNotRecordedOrNotTheirs() {
      kept("OPENING", 900_000);
      UUID unrecorded = completed().create();
      UUID open = order().status("READY").gathered().create();
      UUID walkIn = settledForAGuest();
      UUID otherUser = identity.customer("+998907778899", "Bobur Aliyev");
      identity.sync();
      UUID theirs =
          orderOfAGuest()
              .byCustomer(identity.customerId(otherUser), otherUser)
              .status("COMPLETED")
              .gathered()
              .create();
      settle(theirs, 1, "CREDIT", 0);
      String before = everything();

      for (UUID order : List.of(unrecorded, open, walkIn, theirs)) {
        assertError(
            post(
                payments(),
                payment(UUID.randomUUID(), 1, "1000", "CASH", second.toString(), null, order)),
            409,
            "PAYMENT_ORDER_INVALID",
            WRONG_ORDER);
      }
      assertError(
          post(
              payments(),
              payment(
                  UUID.randomUUID(),
                  1,
                  "1000",
                  "CASH",
                  second.toString(),
                  null,
                  UUID.randomUUID())),
          404,
          "NOT_FOUND",
          NOT_FOUND);
      assertThat(everything()).isEqualTo(before);
    }

    @Test
    void countsEachPaymentOfTheOrderAsItsNewestCorrectionSays() {
      UUID order = settled("PARTIAL", 140_000);
      UUID first = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      post(
          corrections(first),
          correction(UUID.randomUUID(), 2, 0, "100000", "CASH", second.toString(), "Kam"));
      post(
          corrections(first),
          correction(UUID.randomUUID(), 3, 1, "120000", "CASH", second.toString(), "Yana"));
      kept("ADJUSTMENT", 50_000);
      // 320 000 of the order is unpaid now; by the first correction it would be 340 000.

      assertError(
          post(
              payments(),
              payment(UUID.randomUUID(), 4, "320001", "CASH", second.toString(), null, order)),
          409,
          "OVERPAYMENT",
          "This amount exceeds the unallocated order debt");
      assertThat(
              post(
                  payments(),
                  payment(UUID.randomUUID(), 4, "320000", "CASH", second.toString(), null, order)))
          .hasStatusOk();
    }

    @Test
    void isRefusedWhileTheBalanceIsBelowNothing() {
      kept("ADJUSTMENT", -500);

      assertError(
          post(
              payments(),
              payment(UUID.randomUUID(), 1, "100", "CASH", second.toString(), null, null)),
          500,
          "FINANCE_INTEGRITY",
          BALANCE_REVIEW);
    }

    @Test
    void doesNotCountTowardsARecordedOrderWhoseStatusIsNotTheLastOfItsWorkflow() {
      kept("OPENING", 900_000);
      UUID order = order().ofTheStockWorkflow().status("ISSUED").gathered().create();
      settlement(order);
      jdbc.sql("UPDATE orders SET status = 'COMPLETED' WHERE id = ?").param(order).update();

      assertError(
          post(
              payments(),
              payment(UUID.randomUUID(), 1, "1000", "CASH", second.toString(), null, order)),
          409,
          "PAYMENT_ORDER_INVALID",
          WRONG_ORDER);
    }

    @Test
    void countsTowardsAnOrderOfTheStockWorkflowOnceItIsIssued() {
      UUID issued = order().ofTheStockWorkflow().status("ISSUED").gathered().create();
      settlement(issued);

      assertThat(
              post(
                  payments(),
                  payment(UUID.randomUUID(), 1, "1000", "CASH", second.toString(), null, issued)))
          .hasStatusOk();
    }

    @Test
    void wasNotReceivedLaterThanAMinuteFromNow() {
      kept("OPENING", 900_000);
      String before = everything();

      assertError(
          post(
              payments(),
              payment(
                  UUID.randomUUID(),
                  1,
                  "1000",
                  "CASH",
                  second.plusSeconds(61).toString(),
                  null,
                  null)),
          400,
          "INVALID_PAYMENT_TIME",
          FUTURE);
      assertThat(everything()).isEqualTo(before);
      assertThat(
              post(
                  payments(),
                  payment(
                      UUID.randomUUID(),
                      1,
                      "1000",
                      "CASH",
                      second.plusSeconds(60).toString(),
                      null,
                      null)))
          .hasStatusOk();
    }

    @Test
    void isRefusedInTheOrderTheRunningSystemRefusesIn() {
      UUID order = settled("PARTIAL", 140_000);
      String future = second.plusSeconds(3600).toString();
      String before = everything();

      // Stale, too much, a wrong order and a time to come at once: stale first.
      assertError(
          post(
              payments(),
              payment(UUID.randomUUID(), 1, "999999999", "CASH", future, null, UUID.randomUUID())),
          409,
          "FINANCE_STALE",
          STALE);
      // Then the customer's debt, before the order is looked at.
      assertError(
          post(
              payments(),
              payment(UUID.randomUUID(), 2, "999999999", "CASH", future, null, UUID.randomUUID())),
          409,
          "OVERPAYMENT",
          BELOW_NOTHING);
      // Then the order, before the time.
      assertError(
          post(
              payments(),
              payment(UUID.randomUUID(), 2, "1000", "CASH", future, null, UUID.randomUUID())),
          404,
          "NOT_FOUND",
          NOT_FOUND);
      jdbc.sql("UPDATE orders SET version = 2147483647 WHERE id = ?").param(order).update();
      assertError(
          post(payments(), payment(UUID.randomUUID(), 2, "1000", "CASH", future, null, order)),
          409,
          "ORDER_LIMIT",
          "The order cannot be edited further");
      jdbc.sql("UPDATE orders SET version = 2 WHERE id = ?").param(order).update();
      assertError(
          post(payments(), payment(UUID.randomUUID(), 2, "1000", "CASH", future, null, order)),
          400,
          "INVALID_PAYMENT_TIME",
          FUTURE);
      assertThat(everything()).isEqualTo(before);
    }

    @Test
    void sentAgainRecordsNothingMore() {
      kept("OPENING", 900_000);
      UUID operation = UUID.randomUUID();
      String body = payment(operation, 1, "1000", "CASH", second.toString(), "Naqd", null);
      String first = body(post(payments(), body));
      String before = everything();

      assertThat(body(post(payments(), body))).isEqualTo(first);
      assertThat(everything()).isEqualTo(before);
      for (String other :
          List.of(
              payment(operation, 1, "1001", "CASH", second.toString(), "Naqd", null),
              payment(operation, 1, "1000", "CARD", second.toString(), "Naqd", null),
              payment(
                  operation, 1, "1000", "CASH", second.minusSeconds(1).toString(), "Naqd", null),
              payment(operation, 1, "1000", "CASH", second.toString(), "Naqd!", null),
              payment(operation, 1, "1000", "CASH", second.toString(), null, null),
              payment(operation, 1, "1000", "CASH", second.toString(), "Naqd", UUID.randomUUID()),
              payment(operation, 2, "1000", "CASH", second.toString(), "Naqd", null))) {
        assertError(
            post(payments(), other),
            409,
            "IDEMPOTENCY_CONFLICT",
            "This operation key already belongs to different financial instructions");
      }
      assertThat(everything()).isEqualTo(before);
    }
  }

  @Nested
  class ACorrectionOfAPayment {

    @Test
    void toLessRaisesWhatTheCustomerOwes() {
      UUID order = settled("PARTIAL", 140_000);
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      UUID operation = UUID.randomUUID();
      String received = second.minusSeconds(7200).toString().replace("Z", ".5559Z");

      MvcTestResult result =
          post(
              corrections(payment),
              correction(operation, 2, 0, "100000", "CARD", received, " Kam sanalgan "));

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      UUID id =
          single("SELECT id FROM payment_corrections WHERE payment_id = ?", UUID.class, payment);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .isEqualTo(receipt(operation, "PAYMENT_CORRECTION", customer, order, payment, id));
      UUID adjustment =
          single("SELECT id FROM customer_ledger WHERE operation_id = ?", UUID.class, operation);
      assertThat(row("SELECT * FROM customer_ledger WHERE id = ?", adjustment))
          .containsEntry("customer_id", customer)
          .containsEntry("order_id", order)
          .containsEntry("payment_id", null)
          .containsEntry("kind", "ADJUSTMENT")
          .containsEntry("amount_uzs", 40_000L)
          .containsEntry("actor_id", admin)
          .containsEntry("reason", "Kam sanalgan");
      assertThat(row("SELECT * FROM payment_corrections WHERE id = ?", id))
          .containsEntry("operation_id", operation)
          .containsEntry("revision", 1)
          .containsEntry("amount_uzs", 100_000L)
          .containsEntry("adjustment_id", adjustment)
          .containsEntry("actor_id", admin)
          .containsEntry("reason", "Kam sanalgan");
      String kept = second.minusSeconds(7200).toString().replace("Z", ".555Z");
      assertThat(
              row(
                  """
                  SELECT method::text AS method,
                    received_at = CAST(? AS timestamptz) AS received,
                    created_at = CAST(? AS timestamptz) AS recorded
                  FROM payment_corrections WHERE id = ?
                  """,
                  kept,
                  moment,
                  id))
          .containsEntry("method", "CARD")
          .containsEntry("received", true)
          .containsEntry("recorded", true);
      // The payment itself stays as it was written.
      assertThat(
              row(
                  "SELECT amount_uzs, method::text AS method FROM order_payments WHERE id = ?",
                  payment))
          .containsEntry("amount_uzs", 140_000L)
          .containsEntry("method", "CASH");
      assertThat(balance()).isEqualTo(340_000);
      assertThat(financeVersion()).isEqualTo(3);
      assertThat(orders.versionOf(order)).isEqualTo(3);
      Map<String, Object> after = new LinkedHashMap<>();
      after.put("amountUzs", "100000");
      after.put("method", "CARD");
      after.put("receivedAt", kept);
      after.put("correctionId", id.toString());
      after.put("balanceUzs", "340000");
      assertThat(audit(operation))
          .containsExactly(
              audited(
                  "FINANCE_PAYMENT_CORRECTED",
                  "OrderPayment",
                  payment,
                  Map.of("amountUzs", "140000", "balanceUzs", "300000"),
                  after,
                  "Kam sanalgan",
                  operation));
      String instructions =
          "{\"id\":\"%s\",\"input\":{\"amountUzs\":\"100000\",\"confirmed\":true,"
                  .formatted(payment)
              + "\"expectedCorrectionRevision\":0,\"expectedVersion\":2,\"method\":\"CARD\","
              + "\"operationId\":\"%s\",\"reason\":\"Kam sanalgan\",\"receivedAt\":\"%s\"},"
                  .formatted(operation, received)
              + "\"kind\":\"PAYMENT_CORRECTION\"}";
      assertThat(hashOf(operation)).isEqualTo(Tokens.sha256(instructions));
      String money = body(get(FINANCE + "/orders/" + order));
      assertThat(JsonPath.<String>read(money, "$.item.paidUzs")).isEqualTo("100000");
      assertThat(JsonPath.<String>read(money, "$.item.remainingUzs")).isEqualTo("340000");
      assertThat(JsonPath.<String>read(money, "$.item.payments[0].amountUzs")).isEqualTo("140000");
      assertThat(JsonPath.<String>read(money, "$.item.payments[0].method")).isEqualTo("CARD");
      assertThat(JsonPath.<Integer>read(money, "$.item.payments[0].correctionRevision"))
          .isEqualTo(1);
      assertThat(JsonPath.<String>read(money, "$.item.payments[0].corrections[0].reason"))
          .isEqualTo("Kam sanalgan");
      assertTheDatabaseAgrees();
    }

    @Test
    void toMoreLowersWhatTheCustomerOwesUpToTheOrdersTotal() {
      UUID order = settled("PARTIAL", 140_000);
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      String before = everything();

      assertError(
          post(
              corrections(payment),
              correction(UUID.randomUUID(), 2, 0, "440001", "CASH", second.toString(), "Ko‘p")),
          409,
          "OVERPAYMENT",
          "The corrected payment would overpay this order");
      assertThat(everything()).isEqualTo(before);

      UUID operation = UUID.randomUUID();
      assertThat(
              post(
                  corrections(payment),
                  correction(operation, 2, 0, "440000", "CASH", second.toString(), "To‘liq")))
          .hasStatusOk();
      assertThat(
              single(
                  "SELECT amount_uzs FROM customer_ledger WHERE operation_id = ?",
                  Long.class,
                  operation))
          .isEqualTo(-300_000L);
      assertThat(balance()).isZero();
      assertTheDatabaseAgrees();
    }

    @Test
    void ofTheMethodOrTheTimeAloneMovesNoDebt() {
      UUID order = settled("PARTIAL", 140_000);
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      UUID operation = UUID.randomUUID();

      assertThat(
              post(
                  corrections(payment),
                  correction(operation, 2, 0, "140000", "TRANSFER", second.toString(), "Bank edi")))
          .hasStatusOk();

      assertThat(count("customer_ledger WHERE operation_id = ?", operation)).isZero();
      assertThat(row("SELECT * FROM payment_corrections WHERE operation_id = ?", operation))
          .containsEntry("adjustment_id", null)
          .containsEntry("amount_uzs", 140_000L);
      assertThat(balance()).isEqualTo(300_000);
      // The account and the order still get their next versions.
      assertThat(financeVersion()).isEqualTo(3);
      assertThat(orders.versionOf(order)).isEqualTo(3);
      assertThat(audit(operation).get(0))
          .containsEntry("before", Map.of("amountUzs", "140000", "balanceUzs", "300000"));
      // The time alone, a second earlier.
      assertThat(
              post(
                  corrections(payment),
                  correction(
                      UUID.randomUUID(),
                      3,
                      1,
                      "140000",
                      "TRANSFER",
                      second.minusSeconds(1).toString(),
                      "Vaqti")))
          .hasStatusOk();
      assertThat(count("payment_corrections WHERE payment_id = ?", payment)).isEqualTo(2);
      assertTheDatabaseAgrees();
    }

    @Test
    void thatChangesNothingIsRefused() {
      UUID order = settled("PARTIAL", 140_000);
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      String before = everything();

      // The settlement was received at this second; a finer time within its millisecond is the
      // same.
      assertError(
          post(
              corrections(payment),
              correction(
                  UUID.randomUUID(),
                  2,
                  0,
                  "140000",
                  "CASH",
                  second.toString().replace("Z", ".0004Z"),
                  "Hech")),
          409,
          "PAYMENT_UNCHANGED",
          "There are no payment changes to record");
      assertThat(everything()).isEqualTo(before);

      post(
          corrections(payment),
          correction(
              UUID.randomUUID(), 2, 0, "100000", "CARD", second.minusSeconds(5).toString(), "Bir"));
      // Compared with the newest correction, not with the payment as first written.
      assertError(
          post(
              corrections(payment),
              correction(
                  UUID.randomUUID(),
                  3,
                  1,
                  "100000",
                  "CARD",
                  second.minusSeconds(5).toString(),
                  "Hech")),
          409,
          "PAYMENT_UNCHANGED",
          "There are no payment changes to record");
      assertThat(
              post(
                  corrections(payment),
                  correction(
                      UUID.randomUUID(), 3, 1, "140000", "CASH", second.toString(), "Qaytdi")))
          .hasStatusOk();
      assertThat(balance()).isEqualTo(300_000);
    }

    @Test
    void ofAPaymentKeptWithoutItsTimeAlwaysChangesIt() {
      UUID order = settled("CREDIT", 0);
      UUID payment = orders.payment(order, 1_000, admin);
      jdbc.sql("SET LOCAL session_replication_role = replica").update();
      jdbc.sql("UPDATE order_payments SET received_at = NULL WHERE id = ?").param(payment).update();
      jdbc.sql("SET LOCAL session_replication_role = origin").update();

      assertThat(
              post(
                  corrections(payment),
                  correction(UUID.randomUUID(), 2, 0, "1000", "CASH", second.toString(), "Vaqti")))
          .hasStatusOk();
    }

    @Test
    void followsTheOneBefore() {
      UUID order = settled("PARTIAL", 140_000);
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      post(
          corrections(payment),
          correction(UUID.randomUUID(), 2, 0, "100000", "CASH", second.toString(), "Bir"));
      String before = everything();

      for (int revision : List.of(0, 2)) {
        assertError(
            post(
                corrections(payment),
                correction(
                    UUID.randomUUID(), 3, revision, "90000", "CASH", second.toString(), "Ikki")),
            409,
            "FINANCE_STALE",
            "The payment has already been corrected");
      }
      assertError(
          post(
              corrections(payment),
              correction(UUID.randomUUID(), 2, 1, "90000", "CASH", second.toString(), "Ikki")),
          409,
          "FINANCE_STALE",
          STALE);
      assertThat(everything()).isEqualTo(before);

      UUID operation = UUID.randomUUID();
      assertThat(
              post(
                  corrections(payment),
                  correction(operation, 3, 1, "90000", "CASH", second.toString(), "Ikki")))
          .hasStatusOk();
      assertThat(row("SELECT * FROM payment_corrections WHERE operation_id = ?", operation))
          .containsEntry("revision", 2);
      // The debt moves by the difference from the correction before, not from the payment.
      assertThat(
              single(
                  "SELECT amount_uzs FROM customer_ledger WHERE operation_id = ?",
                  Long.class,
                  operation))
          .isEqualTo(10_000L);
      assertThat(audit(operation).get(0))
          .containsEntry("before", Map.of("amountUzs", "100000", "balanceUzs", "340000"));
      assertThat(balance()).isEqualTo(350_000);
      assertTheDatabaseAgrees();
    }

    @Test
    void ofADebtPaymentMayTakeAllOfItBack() {
      kept("OPENING", 900_000);
      UUID paid = UUID.randomUUID();
      post(payments(), payment(paid, 1, "400000", "CASH", second.toString(), null, null));
      UUID payment =
          single("SELECT id FROM order_payments WHERE operation_id = ?", UUID.class, paid);
      UUID operation = UUID.randomUUID();

      MvcTestResult result =
          post(
              corrections(payment),
              correction(operation, 2, 0, "0", "CASH", second.toString(), "Pul qaytarildi"));

      assertThat(result).hasStatusOk();
      UUID id =
          single("SELECT id FROM payment_corrections WHERE payment_id = ?", UUID.class, payment);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .isEqualTo(receipt(operation, "PAYMENT_CORRECTION", customer, null, payment, id));
      assertThat(row("SELECT * FROM customer_ledger WHERE operation_id = ?", operation))
          .containsEntry("amount_uzs", 400_000L)
          .containsEntry("order_id", null);
      assertThat(balance()).isEqualTo(900_000);
      String listed = body(get(FINANCE + "/customers/" + customer + "/payments"));
      assertThat(JsonPath.<String>read(listed, "$.items[0].effectiveAmountUzs")).isEqualTo("0");
      assertTheDatabaseAgrees();
    }

    @Test
    void doesNotLeaveTheCustomerOwingLessThanNothing() {
      kept("OPENING", 900_000);
      UUID paid = UUID.randomUUID();
      post(payments(), payment(paid, 1, "400000", "CASH", second.toString(), null, null));
      UUID payment =
          single("SELECT id FROM order_payments WHERE operation_id = ?", UUID.class, paid);
      String before = everything();

      assertError(
          post(
              corrections(payment),
              correction(UUID.randomUUID(), 2, 0, "900001", "CASH", second.toString(), "Ko‘p")),
          409,
          "OVERPAYMENT",
          BELOW_NOTHING);
      assertThat(everything()).isEqualTo(before);
      assertThat(
              post(
                  corrections(payment),
                  correction(
                      UUID.randomUUID(), 2, 0, "900000", "CASH", second.toString(), "Hammasi")))
          .hasStatusOk();
      assertThat(balance()).isZero();
    }

    @Test
    void doesNotRaiseTheDebtPastWhatCanBeKept() {
      kept("OPENING", 900_000);
      UUID paid = UUID.randomUUID();
      post(payments(), payment(paid, 1, "400000", "CASH", second.toString(), null, null));
      UUID payment =
          single("SELECT id FROM order_payments WHERE operation_id = ?", UUID.class, paid);
      kept("ADJUSTMENT", Long.MAX_VALUE - 500_000 - 10);

      assertError(
          post(
              corrections(payment),
              correction(UUID.randomUUID(), 2, 0, "399989", "CASH", second.toString(), "Kam")),
          400,
          "MONEY_OVERFLOW",
          OVERFLOW);
      assertThat(
              post(
                  corrections(payment),
                  correction(UUID.randomUUID(), 2, 0, "399990", "CASH", second.toString(), "Kam")))
          .hasStatusOk();
    }

    @Test
    void ofAGuestsPaymentKeepsItsAmount() {
      UUID order = settledForAGuest();
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      String before = everything();

      for (String amount : List.of("439999", "440001", "0")) {
        assertError(
            post(
                corrections(payment),
                correction(UUID.randomUUID(), 2, 0, amount, "CARD", second.toString(), "Xato")),
            409,
            "GUEST_PAYMENT_CORRECTION_UNSUPPORTED",
            "Guest amount corrections that require debt or refunds are outside v1");
      }
      // The order's version is what the decision is made on, as a guest has no account.
      for (int version : List.of(1, 3)) {
        assertError(
            post(
                corrections(payment),
                correction(
                    UUID.randomUUID(), version, 0, "440000", "CARD", second.toString(), "Xato")),
            409,
            "FINANCE_STALE",
            "The payment history changed; refresh before correcting");
      }
      assertThat(everything()).isEqualTo(before);

      UUID operation = UUID.randomUUID();
      MvcTestResult result =
          post(
              corrections(payment),
              correction(operation, 2, 0, "440000", "CARD", second.toString(), "Karta edi"));

      assertThat(result).hasStatusOk();
      UUID id =
          single("SELECT id FROM payment_corrections WHERE payment_id = ?", UUID.class, payment);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .isEqualTo(receipt(operation, "PAYMENT_CORRECTION", null, order, payment, id));
      assertThat(count("customer_ledger")).isZero();
      assertThat(orders.versionOf(order)).isEqualTo(3);
      Map<String, Object> after = new LinkedHashMap<>();
      after.put("amountUzs", "440000");
      after.put("method", "CARD");
      after.put("receivedAt", second.toString().replace("Z", ".000Z"));
      after.put("correctionId", id.toString());
      assertThat(audit(operation))
          .containsExactly(
              audited(
                  "FINANCE_PAYMENT_CORRECTED",
                  "OrderPayment",
                  payment,
                  Map.of("amountUzs", "440000"),
                  after,
                  "Karta edi",
                  operation));
      assertTheDatabaseAgrees();
    }

    @Test
    void isRefusedInTheOrderTheRunningSystemRefusesIn() {
      UUID order = settled("PARTIAL", 140_000);
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      String future = second.plusSeconds(61).toString();
      String before = everything();

      assertError(
          post(
              corrections(UUID.randomUUID()),
              correction(UUID.randomUUID(), 2, 0, "1", "CASH", future, "Xato")),
          404,
          "NOT_FOUND",
          NOT_FOUND);
      // A stale account, a stale payment and a time to come at once: the account first.
      assertError(
          post(
              corrections(payment),
              correction(UUID.randomUUID(), 1, 7, "140000", "CASH", future, "Xato")),
          409,
          "FINANCE_STALE",
          STALE);
      jdbc.sql("UPDATE orders SET version = 2147483647 WHERE id = ?").param(order).update();
      assertError(
          post(
              corrections(payment),
              correction(UUID.randomUUID(), 2, 7, "140000", "CASH", future, "Xato")),
          409,
          "ORDER_LIMIT",
          "The order cannot be edited further");
      jdbc.sql("UPDATE orders SET version = 2 WHERE id = ?").param(order).update();
      // Then the payment's own corrections, before the time.
      assertError(
          post(
              corrections(payment),
              correction(UUID.randomUUID(), 2, 7, "140000", "CASH", future, "Xato")),
          409,
          "FINANCE_STALE",
          "The payment has already been corrected");
      // Then the time, before what is being changed is looked at.
      assertError(
          post(
              corrections(payment),
              correction(UUID.randomUUID(), 2, 0, "999999999", "CASH", future, "Xato")),
          400,
          "INVALID_PAYMENT_TIME",
          FUTURE);
      assertThat(
              post(
                  corrections(payment),
                  correction(
                      UUID.randomUUID(),
                      2,
                      0,
                      "140000",
                      "CASH",
                      second.plusSeconds(60).toString(),
                      "Vaqti")))
          .hasStatusOk();
      version(Integer.MAX_VALUE);
      assertError(
          post(
              corrections(payment),
              correction(
                  UUID.randomUUID(), Integer.MAX_VALUE, 1, "1", "CASH", second.toString(), "Xato")),
          409,
          "FINANCE_LIMIT",
          "The customer account needs an authorized review");
      version(3);
      assertThat(count("payment_corrections")).isEqualTo(1);
      assertThat(before).isNotEqualTo(everything());
    }

    @Test
    void isRefusedWhileTheBalanceIsBelowNothing() {
      UUID order = settled("PARTIAL", 140_000);
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      kept("ADJUSTMENT", -300_001);

      assertError(
          post(
              corrections(payment),
              correction(UUID.randomUUID(), 2, 0, "100000", "CASH", second.toString(), "Kam")),
          500,
          "FINANCE_INTEGRITY",
          BALANCE_REVIEW);
    }

    @Test
    void sentAgainRecordsNothingMore() {
      UUID order = settled("PARTIAL", 140_000);
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      UUID operation = UUID.randomUUID();
      String body = correction(operation, 2, 0, "100000", "CASH", second.toString(), "Kam");
      String first = body(post(corrections(payment), body));
      String before = everything();

      assertThat(body(post(corrections(payment), body))).isEqualTo(first);
      assertThat(everything()).isEqualTo(before);
      for (String other :
          List.of(
              correction(operation, 3, 0, "100000", "CASH", second.toString(), "Kam"),
              correction(operation, 2, 1, "100000", "CASH", second.toString(), "Kam"),
              correction(operation, 2, 0, "100001", "CASH", second.toString(), "Kam"),
              correction(operation, 2, 0, "100000", "CARD", second.toString(), "Kam"),
              correction(
                  operation, 2, 0, "100000", "CASH", second.minusSeconds(1).toString(), "Kam"),
              correction(operation, 2, 0, "100000", "CASH", second.toString(), "Ko‘p"))) {
        assertError(
            post(corrections(payment), other),
            409,
            "IDEMPOTENCY_CONFLICT",
            "This operation key already belongs to different financial instructions");
      }
      assertError(
          post(corrections(UUID.randomUUID()), body),
          409,
          "IDEMPOTENCY_CONFLICT",
          "This operation key already belongs to different financial instructions");
      assertThat(everything()).isEqualTo(before);
      assertThat(
              JsonPath.<String>read(
                  body(get(FINANCE + "/operations/" + operation)), "$.correctionId"))
          .isEqualTo(JsonPath.<String>read(first, "$.correctionId"));
    }
  }

  @Nested
  class ARequest {

    @ParameterizedTest
    @ValueSource(
        strings = {
          "",
          "{}",
          "{\"operationId\":\"%1$s\",\"expectedVersion\":1,\"amountUzs\":\"500\",\"reason\":\"Sabab\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":false,\"expectedVersion\":1,\"amountUzs\":\"500\",\"reason\":\"Sabab\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":\"true\",\"expectedVersion\":1,\"amountUzs\":\"500\",\"reason\":\"Sabab\"}",
          "{\"operationId\":\"not-an-id\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"reason\":\"Sabab\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":0,\"amountUzs\":\"500\",\"reason\":\"Sabab\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":\"1\",\"amountUzs\":\"500\",\"reason\":\"Sabab\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1.5,\"amountUzs\":\"500\",\"reason\":\"Sabab\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":500,\"reason\":\"Sabab\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"0\",\"reason\":\"Sabab\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"0500\",\"reason\":\"Sabab\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"+500\",\"reason\":\"Sabab\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"5.5\",\"reason\":\"Sabab\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"9223372036854775808\",\"reason\":\"Sabab\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"reason\":null}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"reason\":\"\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"reason\":\" \\u00a0\\n \"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"reason\":\"Bir\\nikki\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"reason\":\"Bir\\u007fikki\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"reason\":\"Bir\\ud800ikki\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"reason\":\"%2$s\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"reason\":\"Sabab\",\"orderId\":null}",
        })
    void thatIsNoMovementIsRefused(String shape) {
      kept("ADJUSTMENT", 1_000);
      String body = shape.formatted(UUID.randomUUID(), "x".repeat(2001));
      String before = everything();

      assertError(post(opening(), body), 400, "INVALID_REQUEST", INVALID);
      assertError(post(adjustments(), body), 400, "INVALID_REQUEST", INVALID);
      assertThat(everything()).isEqualTo(before);
    }

    @Test
    void forADebtFromBeforeIsAboveNothingAndAnAdjustmentEitherSide() {
      assertError(
          post(opening(), movement(UUID.randomUUID(), 1, "-500", "Sabab")),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(post(adjustments(), movement(UUID.randomUUID(), 1, "500", "x".repeat(2000))))
          .hasStatusOk();
      assertThat(
              post(
                  adjustments(),
                  movement(UUID.randomUUID(), 2, "-500", "\u00a0" + "x".repeat(2000) + " ")))
          .hasStatusOk();
      assertThat(post(opening(), movement(UUID.randomUUID(), 3, "9223372036854775807", "Hammasi")))
          .hasStatusOk();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"method\":\"CASH\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"receivedAt\":\"%2$s\"}",
          "{\"operationId\":\"%1$s\",\"expectedVersion\":1,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"0\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"-500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"method\":\"CHEQUE\",\"receivedAt\":\"%2$s\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"method\":null,\"receivedAt\":\"%2$s\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":null}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"2026-12-01T10:00:00+05:00\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"2026-12-01\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"reason\":null}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"reason\":\" \"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"orderId\":null}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"orderId\":\"7\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":1,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"mode\":\"FULL\"}",
        })
    void thatIsNoPaymentIsRefused(String shape) {
      kept("OPENING", 900_000);
      String before = everything();

      assertError(
          post(payments(), shape.formatted(UUID.randomUUID(), second)),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(everything()).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":2,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"reason\":\"Xato\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":2,\"expectedCorrectionRevision\":-1,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"reason\":\"Xato\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":2,\"expectedCorrectionRevision\":2147483647,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"reason\":\"Xato\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":2,\"expectedCorrectionRevision\":\"0\",\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"reason\":\"Xato\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":0,\"expectedCorrectionRevision\":0,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"reason\":\"Xato\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":2,\"expectedCorrectionRevision\":0,\"amountUzs\":\"-500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"reason\":\"Xato\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":2,\"expectedCorrectionRevision\":0,\"amountUzs\":\"00\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"reason\":\"Xato\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":2,\"expectedCorrectionRevision\":0,\"amountUzs\":\"9223372036854775808\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"reason\":\"Xato\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":2,\"expectedCorrectionRevision\":0,\"amountUzs\":\"500\",\"method\":null,\"receivedAt\":\"%2$s\",\"reason\":\"Xato\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":2,\"expectedCorrectionRevision\":0,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":null,\"reason\":\"Xato\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":2,\"expectedCorrectionRevision\":0,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":2,\"expectedCorrectionRevision\":0,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"reason\":\"  \"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":false,\"expectedVersion\":2,\"expectedCorrectionRevision\":0,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"reason\":\"Xato\"}",
          "{\"operationId\":\"%1$s\",\"confirmed\":true,\"expectedVersion\":2,\"expectedCorrectionRevision\":0,\"amountUzs\":\"500\",\"method\":\"CASH\",\"receivedAt\":\"%2$s\",\"reason\":\"Xato\",\"orderId\":\"%1$s\"}",
        })
    void thatIsNoCorrectionIsRefused(String shape) {
      UUID order = settled("PARTIAL", 140_000);
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      String before = everything();

      assertError(
          post(corrections(payment), shape.formatted(UUID.randomUUID(), second)),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(everything()).isEqualTo(before);
    }

    @Test
    void namesWhatItIsAboutByAnIdAndCarriesNoQuery() {
      kept("ADJUSTMENT", 900_000);
      String moving = movement(UUID.randomUUID(), 1, "500", "Sabab");
      String paying = payment(UUID.randomUUID(), 1, "500", "CASH", second.toString(), null, null);
      String correcting =
          correction(UUID.randomUUID(), 1, 0, "500", "CASH", second.toString(), "Sabab");

      // Each body is one its own address would take: only the address is wrong.
      for (List<String> request :
          List.of(
              List.of("/customers/7/opening", moving),
              List.of("/customers/7/payments", paying),
              List.of("/customers/7/adjustments", moving),
              List.of("/payments/7/corrections", correcting),
              List.of(opening() + "?page=1", moving),
              List.of(adjustments() + "?x=", moving),
              List.of(payments() + "?limit=5", paying),
              List.of(corrections(UUID.randomUUID()) + "?a=b", correcting))) {
        assertError(post(request.get(0), request.get(1)), 400, "INVALID_REQUEST", INVALID);
      }
      assertThat(count("idempotency_records")).isZero();
    }

    @Test
    void readsAnIdInAnyLetterCase() {
      kept("OPENING", 900_000);
      UUID operation = UUID.randomUUID();
      String upper =
          payment(operation, 1, "500", "CASH", second.toString(), null, null)
              .replace(
                  operation.toString(), operation.toString().toUpperCase(java.util.Locale.ROOT));

      assertThat(
              post(
                  "/customers/"
                      + customer.toString().toUpperCase(java.util.Locale.ROOT)
                      + "/payments",
                  upper))
          .hasStatusOk();
      assertThat(count("order_payments WHERE operation_id = ?", operation)).isEqualTo(1);
    }

    @Test
    void isTheAdministratorsAlone() {
      UUID order = settled("PARTIAL", 140_000);
      UUID payment = single("SELECT id FROM order_payments WHERE order_id = ?", UUID.class, order);
      UUID employee = staff.employee("dilnoza.kassa", "Dilnoza");
      staff.assign(
          employee,
          staff.role(
              "Smena", true, "orders.read.all", "orders.update", "orders.issue", "orders.pick"),
          admin);
      staff.session(staff.userOf(employee), OTHER_TOKEN);
      String asCustomer = "f".repeat(43);
      identity.session(customerUser, asCustomer, Duration.ofMinutes(1), Duration.ZERO);
      identity.sync();
      String before = everything();
      Map<String, String> requests =
          Map.of(
              opening(), movement(UUID.randomUUID(), 2, "500", "Sabab"),
              adjustments(), movement(UUID.randomUUID(), 2, "500", "Sabab"),
              payments(),
                  payment(UUID.randomUUID(), 2, "500", "CASH", second.toString(), null, null),
              corrections(payment),
                  correction(UUID.randomUUID(), 2, 0, "100000", "CASH", second.toString(), "Kam"));

      requests.forEach((path, body) -> {
        assertError(change(FINANCE + path, OTHER_TOKEN, body), 403, "FORBIDDEN", FORBIDDEN);
        assertError(change(FINANCE + path, asCustomer, body), 403, "FORBIDDEN", FORBIDDEN);
        assertError(
            mvc.post()
                .uri(FINANCE + path)
                .header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .exchange(),
            401,
            "UNAUTHENTICATED",
            "Authentication is required");
        assertThat(
                mvc.post()
                    .uri(FINANCE + path)
                    .header("Origin", ORIGIN)
                    .contentType(MediaType.APPLICATION_JSON)
                    .cookie(new Cookie(SESSION_COOKIE, ADMIN_TOKEN))
                    .content(body)
                    .exchange())
            .hasStatus(403);
      });
      assertThat(everything()).isEqualTo(before);
    }
  }

  /** Everything these operations write, to show that a refusal wrote none of it. */
  private String everything() {
    return single(
        """
        SELECT concat_ws(' ',
          (SELECT count(*) FROM customer_ledger), (SELECT coalesce(sum(amount_uzs), 0) FROM customer_ledger),
          (SELECT count(*) FROM order_payments), (SELECT count(*) FROM payment_corrections),
          (SELECT count(*) FROM order_settlements), (SELECT count(*) FROM idempotency_records),
          (SELECT count(*) FROM audit_log WHERE action LIKE 'FINANCE_%'),
          (SELECT string_agg(finance_version::text, ',' ORDER BY id) FROM customers),
          (SELECT string_agg(version::text, ',' ORDER BY id) FROM orders))
        """,
        String.class);
  }

  /** Runs now the checks the database would run when the change is kept. */
  private void assertTheDatabaseAgrees() {
    jdbc.sql("SET CONSTRAINTS ALL IMMEDIATE").update();
    jdbc.sql("SET CONSTRAINTS ALL DEFERRED").update();
  }

  private String opening() {
    return "/customers/" + customer + "/opening";
  }

  private String adjustments() {
    return "/customers/" + customer + "/adjustments";
  }

  private String payments() {
    return "/customers/" + customer + "/payments";
  }

  private static String corrections(UUID payment) {
    return "/payments/" + payment + "/corrections";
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

  /**
   * A completed order of the customer's recorded through the API, at this second. The order and the
   * customer's account are at version 2 after it.
   */
  private UUID settled(String mode, long paid) {
    UUID order = completed().create();
    settle(order, financeVersion(), mode, paid);
    return order;
  }

  private UUID settledForAGuest() {
    UUID order = orderOfAGuest().status("COMPLETED").gathered().create();
    settle(order, 1, "FULL", TOTAL);
    return order;
  }

  private void settle(UUID order, int ignored, String mode, long paid) {
    String body =
        ("{\"operationId\":\"%s\",\"confirmed\":true,\"expectedVersion\":1,"
                + "\"expectedRevision\":1,\"mode\":\"%s\",\"paidUzs\":\"%d\",\"method\":%s,"
                + "\"receivedAt\":%s}")
            .formatted(
                UUID.randomUUID(),
                mode,
                paid,
                paid == 0 ? "null" : "\"CASH\"",
                paid == 0 ? "null" : "\"" + second + "\"");
    assertThat(post("/orders/" + order + "/settlement", body)).hasStatusOk();
  }

  /** A settlement written straight into the records, for an order the API would not record. */
  private void settlement(UUID order) {
    UUID charge = UUID.randomUUID();
    UUID operation = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO customer_ledger (id, operation_id, customer_id, order_id, kind, amount_uzs,
              actor_id)
            VALUES (?, ?, ?, ?, 'CHARGE', ?, ?)
            """)
        .params(charge, operation, customer, order, TOTAL, admin)
        .update();
    jdbc.sql(
            """
            INSERT INTO order_settlements (operation_id, order_id, revision, mode, total_uzs,
              initial_paid_uzs, charge_id, actor_id)
            VALUES (?, ?, 1, 'CREDIT', ?, 0, ?, ?)
            """)
        .params(operation, order, TOTAL, charge, admin)
        .update();
  }

  /** A movement of the customer's account kept from before; the account's version stays. */
  private void kept(String kind, long amountUzs) {
    jdbc.sql(
            """
            INSERT INTO customer_ledger (operation_id, customer_id, kind, amount_uzs, actor_id,
              reason)
            VALUES (?, ?, CAST(? AS "LedgerKind"), ?, ?, 'Eski yozuv')
            """)
        .params(UUID.randomUUID(), customer, kind, amountUzs, admin)
        .update();
  }

  private void version(int version) {
    jdbc.sql("UPDATE customers SET finance_version = ? WHERE id = ?")
        .params(version, customer)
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

  private String hashOf(UUID operation) {
    return single(
        "SELECT request_hash::text FROM idempotency_records WHERE scope = ? AND key = ?",
        String.class,
        "p7:finance:" + admin,
        operation.toString());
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
      UUID operation, String kind, UUID customer, UUID order, UUID payment, UUID correction) {
    Map<String, Object> receipt = new LinkedHashMap<>();
    receipt.put("operationId", operation.toString());
    receipt.put("kind", kind);
    receipt.put("customerId", customer == null ? null : customer.toString());
    receipt.put("orderId", order == null ? null : order.toString());
    receipt.put("paymentId", payment == null ? null : payment.toString());
    receipt.put("correctionId", correction == null ? null : correction.toString());
    return receipt;
  }

  private Map<String, Object> audited(
      String action,
      String entityType,
      UUID entity,
      Map<String, Object> before,
      Map<String, Object> after,
      String reason,
      UUID operation) {
    Map<String, Object> row = new LinkedHashMap<>();
    row.put("actor_id", admin);
    row.put("actor_role", "ADMIN");
    row.put("action", action);
    row.put("entity_type", entityType);
    row.put("entity_id", entity.toString());
    row.put("before", before);
    row.put("after", after);
    row.put("reason", reason);
    row.put("created_at", moment);
    return row;
  }

  private List<Map<String, Object>> audit(UUID operation) {
    List<Map<String, Object>> rows =
        jdbc.sql(
                """
                SELECT actor_id, actor_role::text AS actor_role, action, entity_type, entity_id,
                  before::text AS before, after::text AS after, reason,
                  to_char(created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"') AS created_at
                FROM audit_log WHERE request_id = ? ORDER BY created_at
                """)
            .param(operation.toString())
            .query()
            .listOfRows();
    for (Map<String, Object> row : rows) {
      row.computeIfPresent("before", (key, json) -> JsonPath.read((String) json, "$"));
      row.computeIfPresent("after", (key, json) -> JsonPath.read((String) json, "$"));
    }
    return rows;
  }

  private static String movement(UUID operation, int version, String amount, String reason) {
    return ("{\"operationId\":\"%s\",\"confirmed\":true,\"expectedVersion\":%d,"
            + "\"amountUzs\":\"%s\",\"reason\":%s}")
        .formatted(operation, version, amount, json(reason));
  }

  private static String payment(
      UUID operation,
      int version,
      String amount,
      String method,
      String receivedAt,
      String reason,
      UUID order) {
    return ("{\"operationId\":\"%s\",\"confirmed\":true,\"expectedVersion\":%d,"
            + "\"amountUzs\":\"%s\",\"method\":\"%s\",\"receivedAt\":\"%s\"%s%s}")
        .formatted(
            operation,
            version,
            amount,
            method,
            receivedAt,
            reason == null ? "" : ",\"reason\":" + json(reason),
            order == null ? "" : ",\"orderId\":\"" + order + "\"");
  }

  private static String correction(
      UUID operation,
      int version,
      int revision,
      String amount,
      String method,
      String receivedAt,
      String reason) {
    return ("{\"operationId\":\"%s\",\"confirmed\":true,\"expectedVersion\":%d,"
            + "\"expectedCorrectionRevision\":%d,\"amountUzs\":\"%s\",\"method\":\"%s\","
            + "\"receivedAt\":\"%s\",\"reason\":%s}")
        .formatted(operation, version, revision, amount, method, receivedAt, json(reason));
  }

  private static String json(String text) {
    return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  private MvcTestResult post(String path, String body) {
    return change(FINANCE + path, ADMIN_TOKEN, body);
  }

  private MvcTestResult get(String path) {
    MvcTestResult result =
        mvc.get().uri(path).cookie(new Cookie(SESSION_COOKIE, ADMIN_TOKEN)).exchange();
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
