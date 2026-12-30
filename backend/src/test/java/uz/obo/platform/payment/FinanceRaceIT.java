package uz.obo.platform.payment;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.StaffAccessService;
import uz.obo.platform.payment.application.FinanceService;
import uz.obo.platform.payment.domain.Finance;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;
import uz.obo.platform.testing.OrderFixture;

/**
 * One order recorded as paid for many times at the same moment, each in a transaction of its own.
 *
 * <p>Not transactional on purpose: the requests need an order all of them can see, and the database
 * runs some of its checks only when a change is kept. Payments, movements and settlements can never
 * be removed, so what this stores is taken out again with the database's triggers switched off for
 * that one transaction.
 */
@SpringBootTest
@ActiveProfiles("test")
class FinanceRaceIT {

  private static final int AT_ONCE = 6;
  private static final String TOKEN = "f".repeat(43);

  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired PlatformTransactionManager transactions;
  @Autowired StaffAccessService access;
  @Autowired FinanceService finance;

  UUID admin;
  UUID customerUser;
  UUID customer;
  UUID category;
  UUID product;
  UUID order;
  AuthenticatedSession session;

  @BeforeEach
  void storeACompletedOrder() {
    TransactionTemplate transaction = new TransactionTemplate(transactions);
    transaction.executeWithoutResult(status -> {
      IdentityFixture identity = new IdentityFixture(jdbc, entityManager);
      CatalogFixture catalog = new CatalogFixture(jdbc);
      admin = identity.admin("finance-race-owner");
      identity.session(admin, TOKEN, Duration.ofHours(1), Duration.ofMinutes(5));
      customerUser = identity.customer("+998901230099", "Poyga mijozi");
      customer = identity.customerId(customerUser);
      category = catalog.category("Пойга", 992);
      product = catalog.typeA("RACE-002", category).create();
      order =
          new OrderFixture(jdbc)
              .order()
              .byCustomer(customer, customerUser)
              .line(product, "RACE-002", "BOX", 2, 150_000)
              .status("COMPLETED")
              .gathered()
              .create();
    });
    session = transaction.execute(status -> access.requireAdministrator(Tokens.sha256(TOKEN)));
  }

  @AfterEach
  void removeWhatWasStored() {
    new TransactionTemplate(transactions)
        .executeWithoutResult(status -> {
          // Append-only tables refuse a delete; this makes them accept it until the commit.
          jdbc.sql("SET LOCAL session_replication_role = replica").update();
          jdbc.sql("DELETE FROM idempotency_records WHERE actor_id = ?").param(admin).update();
          jdbc.sql("DELETE FROM audit_log WHERE actor_id = ?").param(admin).update();
          jdbc.sql(
                  "DELETE FROM payment_corrections WHERE payment_id IN"
                      + " (SELECT id FROM order_payments WHERE customer_id = ?)")
              .param(customer)
              .update();
          jdbc.sql("DELETE FROM order_settlements WHERE order_id = ?").param(order).update();
          jdbc.sql("DELETE FROM customer_ledger WHERE customer_id = ?").param(customer).update();
          jdbc.sql("DELETE FROM order_payments WHERE customer_id = ?").param(customer).update();
          for (String table :
              List.of(
                  "order_settlements",
                  "customer_ledger",
                  "order_payments",
                  "order_events",
                  "order_items",
                  "order_revisions")) {
            jdbc.sql("DELETE FROM " + table + " WHERE order_id = ?").param(order).update();
          }
          jdbc.sql("DELETE FROM orders WHERE id = ?").param(order).update();
          jdbc.sql("DELETE FROM product_prices WHERE product_id = ?").param(product).update();
          jdbc.sql("DELETE FROM products WHERE id = ?").param(product).update();
          jdbc.sql("DELETE FROM categories WHERE id = ?").param(category).update();
          jdbc.sql("DELETE FROM auth_sessions WHERE user_id = ?").param(admin).update();
          jdbc.sql("DELETE FROM customers WHERE id = ?").param(customer).update();
          jdbc.sql("DELETE FROM users WHERE id IN (?, ?)").params(admin, customerUser).update();
        });
    for (String table :
        List.of(
            "orders",
            "order_settlements",
            "order_payments",
            "payment_corrections",
            "customer_ledger",
            "idempotency_records",
            "audit_log",
            "customers",
            "users")) {
      assertThat(count("SELECT count(*) FROM " + table)).as(table).isZero();
    }
  }

  @Test
  void theSameOperationSentManyTimesAtOnceIsRecordedOnceAndAnsweredTheSame() throws Exception {
    UUID operation = UUID.randomUUID();

    List<String> outcomes = atOnce(AT_ONCE, turn -> () -> partial(operation, 100_000));

    assertThat(outcomes).filteredOn(outcome -> outcome.startsWith("ok")).isNotEmpty();
    assertThat(outcomes.stream().filter(outcome -> outcome.startsWith("ok")).distinct()).hasSize(1);
    assertThat(outcomes)
        .allMatch(outcome -> outcome.startsWith("ok") || outcome.equals("FINANCE_BUSY"));
    assertRecordedOnce(100_000);
    // Sent once more afterwards, it is answered as it was.
    assertThat("ok " + partial(operation, 100_000))
        .isEqualTo(outcomes.stream().filter(outcome -> outcome.startsWith("ok")).findFirst().get());
    assertRecordedOnce(100_000);
  }

  @Test
  void manyOperationsForOneOrderAtOnceRecordItOnce() throws Exception {
    List<String> outcomes =
        atOnce(AT_ONCE, turn -> () -> partial(UUID.randomUUID(), 100_000 + turn));

    assertThat(outcomes).filteredOn(outcome -> outcome.startsWith("ok")).hasSize(1);
    assertThat(outcomes)
        .allMatch(outcome ->
            outcome.startsWith("ok")
                || List.of("ORDER_STALE", "ORDER_SETTLED", "FINANCE_BUSY").contains(outcome));
    long paid =
        jdbc.sql("SELECT amount_uzs FROM order_payments WHERE order_id = ?")
            .param(order)
            .query(Long.class)
            .single();
    assertRecordedOnce(paid);
  }

  @Test
  void manyChangesOfOneAccountDecidedOnOneVersionRecordOne() throws Exception {
    List<String> outcomes =
        atOnce(
            AT_ONCE,
            turn ->
                () ->
                    finance
                        .adjust(
                            session,
                            customer,
                            new FinanceService.Movement(
                                UUID.randomUUID(), 1, 1_000 + turn, "Poyga " + turn))
                        .toString());

    assertThat(outcomes).filteredOn(outcome -> outcome.startsWith("ok")).hasSize(1);
    assertThat(outcomes)
        .allMatch(outcome ->
            outcome.startsWith("ok") || List.of("FINANCE_STALE", "FINANCE_BUSY").contains(outcome));
    assertThat(count("SELECT count(*) FROM customer_ledger")).isOne();
    assertThat(count("SELECT count(*) FROM idempotency_records")).isOne();
    assertThat(count("SELECT count(*) FROM audit_log WHERE action = 'FINANCE_ADJUSTMENT'")).isOne();
    assertThat(count("SELECT finance_version FROM customers")).isEqualTo(2);
    assertThat(count("SELECT sum(amount_uzs) FROM customer_ledger")).isBetween(1_000, 1_005);
  }

  @Test
  void aDebtPaidManyTimesAtOnceIsPaidOnce() throws Exception {
    finance.opening(
        session, customer, new FinanceService.Movement(UUID.randomUUID(), 1, 5_000, "Eski qarz"));
    Instant received = Instant.parse("2026-12-01T09:00:00Z");

    // Each asks for more than half of what is owed: two of them would leave less than nothing.
    List<String> outcomes =
        atOnce(
            AT_ONCE,
            turn ->
                () ->
                    finance
                        .pay(
                            session,
                            customer,
                            new FinanceService.DebtPayment(
                                UUID.randomUUID(),
                                2,
                                3_000,
                                Finance.PaymentMethod.CASH,
                                received.toString(),
                                received,
                                null,
                                null))
                        .toString());

    assertThat(outcomes).filteredOn(outcome -> outcome.startsWith("ok")).hasSize(1);
    assertThat(outcomes)
        .allMatch(outcome ->
            outcome.startsWith("ok") || List.of("FINANCE_STALE", "FINANCE_BUSY").contains(outcome));
    assertThat(count("SELECT count(*) FROM order_payments")).isOne();
    assertThat(count("SELECT sum(amount_uzs) FROM customer_ledger")).isEqualTo(2_000);
    assertThat(count("SELECT finance_version FROM customers")).isEqualTo(3);
  }

  @Test
  void aPaymentCorrectedManyTimesAtOnceGetsOneCorrection() throws Exception {
    partial(UUID.randomUUID(), 100_000);
    UUID payment = jdbc.sql("SELECT id FROM order_payments").query(UUID.class).single();
    Instant received = Instant.parse("2026-12-01T09:00:00Z");

    List<String> outcomes =
        atOnce(
            AT_ONCE,
            turn ->
                () ->
                    finance
                        .correct(
                            session,
                            payment,
                            new FinanceService.Correction(
                                UUID.randomUUID(),
                                2,
                                0,
                                90_000 + turn,
                                Finance.PaymentMethod.CARD,
                                received.toString(),
                                received,
                                "Poyga " + turn))
                        .toString());

    assertThat(outcomes).filteredOn(outcome -> outcome.startsWith("ok")).hasSize(1);
    assertThat(outcomes)
        .allMatch(outcome ->
            outcome.startsWith("ok") || List.of("FINANCE_STALE", "FINANCE_BUSY").contains(outcome));
    assertThat(count("SELECT count(*) FROM payment_corrections")).isOne();
    int counted = count("SELECT amount_uzs FROM payment_corrections");
    // The charge of the settlement and the one adjustment: the customer owes the rest of the order.
    assertThat(count("SELECT count(*) FROM customer_ledger")).isEqualTo(2);
    assertThat(count("SELECT sum(amount_uzs) FROM customer_ledger")).isEqualTo(300_000 - counted);
    assertThat(new OrderFixture(jdbc).versionOf(order)).isEqualTo(3);
    assertThat(count("SELECT finance_version FROM customers")).isEqualTo(3);
  }

  /** Kept for good, so the database has run the checks it leaves until then. */
  private void assertRecordedOnce(long paid) {
    assertThat(
            jdbc.sql(
                    """
                    SELECT s.mode || ':' || s.total_uzs || ':' || s.initial_paid_uzs || ':' ||
                      p.amount_uzs || ':' || l.amount_uzs || ':' || l.kind::text
                    FROM order_settlements s JOIN order_payments p ON p.id = s.payment_id
                      JOIN customer_ledger l ON l.id = s.charge_id
                    WHERE s.order_id = ? AND p.operation_id = s.operation_id
                      AND l.operation_id = s.operation_id
                    """)
                .param(order)
                .query(String.class)
                .list())
        .containsExactly("PARTIAL:300000:%d:%d:%d:CHARGE".formatted(paid, paid, 300_000 - paid));
    assertThat(count("SELECT count(*) FROM order_payments")).isOne();
    assertThat(count("SELECT count(*) FROM customer_ledger")).isOne();
    assertThat(count("SELECT count(*) FROM idempotency_records")).isOne();
    assertThat(count("SELECT count(*) FROM audit_log WHERE action = 'ORDER_SETTLED'")).isOne();
    assertThat(new OrderFixture(jdbc).versionOf(order)).isEqualTo(2);
    assertThat(count("SELECT finance_version FROM customers")).isEqualTo(2);
  }

  /** Records the order, decided on its first version, as paid for in part. */
  private String partial(UUID operation, long paid) {
    Instant received = Instant.parse("2026-12-01T09:00:00Z");
    Finance.Receipt receipt =
        finance.settle(
            session,
            order,
            new FinanceService.Settlement(
                operation,
                1,
                1,
                Finance.SettlementMode.PARTIAL,
                paid,
                Finance.PaymentMethod.CASH,
                received.toString(),
                received));
    return receipt.toString();
  }

  /** Asks that many times at the same moment; each answer is "ok" and what came back, or a code. */
  private List<String> atOnce(int times, java.util.function.IntFunction<Supplier<String>> wanted)
      throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(times);
    CountDownLatch ready = new CountDownLatch(times);
    CountDownLatch go = new CountDownLatch(1);
    try {
      List<Future<String>> asked = new ArrayList<>();
      for (int turn = 0; turn < times; turn++) {
        Supplier<String> asking = wanted.apply(turn);
        Callable<String> change =
            () -> {
              ready.countDown();
              go.await();
              try {
                return "ok " + asking.get();
              } catch (ApplicationException refused) {
                return refused.code().name();
              }
            };
        asked.add(pool.submit(change));
      }
      assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
      go.countDown();
      List<String> outcomes = new ArrayList<>();
      for (Future<String> answer : asked) {
        outcomes.add(answer.get(30, TimeUnit.SECONDS));
      }
      return outcomes;
    } finally {
      pool.shutdownNow();
    }
  }

  private int count(String query) {
    return jdbc.sql(query).query(Integer.class).single();
  }
}
