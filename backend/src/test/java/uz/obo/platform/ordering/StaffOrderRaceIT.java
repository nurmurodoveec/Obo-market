package uz.obo.platform.ordering;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
import uz.obo.platform.ordering.application.StaffOrderService;
import uz.obo.platform.ordering.domain.OrderStatus;
import uz.obo.platform.ordering.domain.StaffOrder;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;
import uz.obo.platform.testing.OrderFixture;

/**
 * Changes to one order asked for at the same moment, each in a transaction of its own. All of them
 * were decided on the same version of the order, so exactly one may be made.
 *
 * <p>Not transactional on purpose: the requests need an order all of them can see. An order's
 * events and lines and the audit log can never be removed, so what this stores is taken out again
 * with the database's triggers switched off for that one transaction.
 */
@SpringBootTest
@ActiveProfiles("test")
class StaffOrderRaceIT {

  private static final int AT_ONCE = 6;
  private static final String TOKEN = "r".repeat(43);

  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired PlatformTransactionManager transactions;
  @Autowired StaffAccessService access;
  @Autowired StaffOrderService orders;

  UUID admin;
  UUID category;
  UUID product;
  UUID order;
  AuthenticatedSession session;

  @BeforeEach
  void storeAnOrder() {
    TransactionTemplate transaction = new TransactionTemplate(transactions);
    transaction.executeWithoutResult(status -> {
      IdentityFixture identity = new IdentityFixture(jdbc, entityManager);
      CatalogFixture catalog = new CatalogFixture(jdbc);
      admin = identity.admin("race-owner");
      identity.session(admin, TOKEN, Duration.ofHours(1), Duration.ofMinutes(5));
      category = catalog.category("Пойга", 991);
      product = catalog.typeA("RACE-001", category).create();
      order = new OrderFixture(jdbc).order().line(product, "RACE-001", "BOX", 2, 150_000).create();
    });
    session = transaction.execute(status -> access.requireAdministrator(Tokens.sha256(TOKEN)));
  }

  @AfterEach
  void removeWhatWasStored() {
    new TransactionTemplate(transactions)
        .executeWithoutResult(status -> {
          // Append-only tables refuse a delete; this makes them accept it until the commit.
          jdbc.sql("SET LOCAL session_replication_role = replica").update();
          jdbc.sql("DELETE FROM audit_log WHERE actor_id = ?").param(admin).update();
          for (String table : List.of("order_events", "order_items", "order_revisions")) {
            jdbc.sql("DELETE FROM " + table + " WHERE order_id = ?").param(order).update();
          }
          jdbc.sql("DELETE FROM orders WHERE id = ?").param(order).update();
          jdbc.sql("DELETE FROM product_prices WHERE product_id = ?").param(product).update();
          jdbc.sql("DELETE FROM products WHERE id = ?").param(product).update();
          jdbc.sql("DELETE FROM categories WHERE id = ?").param(category).update();
          jdbc.sql("DELETE FROM auth_sessions WHERE user_id = ?").param(admin).update();
          jdbc.sql("DELETE FROM users WHERE id = ?").param(admin).update();
        });
    for (String table :
        List.of("orders", "order_events", "order_items", "order_revisions", "audit_log", "users")) {
      assertThat(count("SELECT count(*) FROM " + table)).as(table).isZero();
    }
  }

  @Test
  void theSameStepAskedForManyTimesAtOnceIsTakenOnce() throws Exception {
    List<String> outcomes = atOnce(AT_ONCE, turn -> moveTo(OrderStatus.CONFIRMED));

    assertThat(outcomes).filteredOn("ok"::equals).hasSize(1);
    assertThat(outcomes).filteredOn(outcome -> !"ok".equals(outcome)).hasSize(AT_ONCE - 1);
    assertThat(outcomes).isSubsetOf("ok", "ORDER_STALE", "ORDER_BUSY");
    assertThat(new OrderFixture(jdbc).statusOf(order)).isEqualTo("CONFIRMED");
    assertThat(new OrderFixture(jdbc).versionOf(order)).isEqualTo(2);
    assertThat(changesRecorded()).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM audit_log WHERE entity_type = 'Order'")).isEqualTo(1);
  }

  @Test
  void anOrderConfirmedAndCancelledAtOnceEndsAsOneOfTheTwo() throws Exception {
    List<String> outcomes =
        atOnce(
            AT_ONCE, turn -> moveTo(turn % 2 == 0 ? OrderStatus.CONFIRMED : OrderStatus.CANCELLED));

    assertThat(outcomes).filteredOn("ok"::equals).hasSize(1);
    assertThat(outcomes).isSubsetOf("ok", "ORDER_STALE", "ORDER_BUSY");
    assertThat(new OrderFixture(jdbc).statusOf(order)).isIn("CONFIRMED", "CANCELLED");
    assertThat(new OrderFixture(jdbc).versionOf(order)).isEqualTo(2);
    // What is recorded says the same as the order itself.
    assertThat(
            jdbc.sql(
                    "SELECT to_status::text FROM order_events"
                        + " WHERE order_id = ? AND action = 'ORDER_STATUS_CHANGED'")
                .param(order)
                .query(String.class)
                .list())
        .containsExactly(new OrderFixture(jdbc).statusOf(order));
    assertThat(count("SELECT count(*) FROM audit_log WHERE entity_type = 'Order'")).isEqualTo(1);
  }

  @Test
  void theSameCorrectionAskedForManyTimesAtOnceIsMadeOnce() throws Exception {
    List<String> outcomes = atOnce(AT_ONCE, turn -> leave(1));

    assertThat(outcomes).filteredOn("ok"::equals).hasSize(1);
    assertThat(outcomes).isSubsetOf("ok", "ORDER_STALE", "ORDER_BUSY");
    assertThat(new OrderFixture(jdbc).versionOf(order)).isEqualTo(2);
    // Kept for good, so the database has run the checks it leaves until then.
    assertThat(
            jdbc.sql(
                    "SELECT revision || ':' || total_uzs FROM order_revisions"
                        + " WHERE order_id = ? ORDER BY revision")
                .param(order)
                .query(String.class)
                .list())
        .containsExactly("1:300000", "2:150000");
    assertThat(
            jdbc.sql(
                    "SELECT revision || ':' || quantity || ':' || line_total_uzs FROM order_items"
                        + " WHERE order_id = ? ORDER BY revision")
                .param(order)
                .query(String.class)
                .list())
        .containsExactly("1:2:300000", "2:1:150000");
    assertThat(
            jdbc.sql("SELECT current_revision || ':' || total_uzs FROM orders WHERE id = ?")
                .param(order)
                .query(String.class)
                .single())
        .isEqualTo("2:150000");
    assertThat(recorded("ORDER_CORRECTED")).isEqualTo(1);
    assertThat(count("SELECT count(*) FROM audit_log WHERE entity_type = 'Order'")).isEqualTo(1);
  }

  @Test
  void anOrderCorrectedAndConfirmedAtOnceTakesOneOfTheTwo() throws Exception {
    List<String> outcomes =
        atOnce(AT_ONCE, turn -> turn % 2 == 0 ? leave(1) : moveTo(OrderStatus.CONFIRMED));

    assertThat(outcomes).filteredOn("ok"::equals).hasSize(1);
    assertThat(outcomes).isSubsetOf("ok", "ORDER_STALE", "ORDER_BUSY");
    assertThat(new OrderFixture(jdbc).versionOf(order)).isEqualTo(2);
    boolean confirmed = "CONFIRMED".equals(new OrderFixture(jdbc).statusOf(order));
    assertThat(recorded("ORDER_STATUS_CHANGED")).isEqualTo(confirmed ? 1 : 0);
    assertThat(recorded("ORDER_CORRECTED")).isEqualTo(confirmed ? 0 : 1);
    assertThat(count("SELECT count(*) FROM order_revisions")).isEqualTo(confirmed ? 1 : 2);
    assertThat(count("SELECT count(*) FROM audit_log WHERE entity_type = 'Order'")).isEqualTo(1);
  }

  private Runnable moveTo(OrderStatus status) {
    return () -> orders.transition(session, order, 1, status, Optional.of("Bir vaqtda"));
  }

  /** A correction, decided on version 1, that leaves this many boxes of the order's one line. */
  private Runnable leave(int boxes) {
    return () ->
        orders.correct(
            session,
            order,
            new StaffOrderService.Correction(
                1,
                "Bir vaqtda",
                false,
                false,
                List.of(new StaffOrder.LineChange(1, boxes, 0, null))));
  }

  /** Asks for a change that many times at the same moment, each decided on version 1. */
  private List<String> atOnce(int times, java.util.function.IntFunction<Runnable> wanted)
      throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(times);
    CountDownLatch ready = new CountDownLatch(times);
    CountDownLatch go = new CountDownLatch(1);
    try {
      List<Future<String>> asked = new ArrayList<>();
      for (int turn = 0; turn < times; turn++) {
        Runnable asking = wanted.apply(turn);
        Callable<String> change =
            () -> {
              ready.countDown();
              go.await();
              try {
                asking.run();
                return "ok";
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

  private int changesRecorded() {
    return recorded("ORDER_STATUS_CHANGED");
  }

  private int recorded(String action) {
    return jdbc.sql("SELECT count(*) FROM order_events WHERE order_id = ? AND action = ?")
        .params(order, action)
        .query(Integer.class)
        .single();
  }

  private int count(String query) {
    return jdbc.sql(query).query(Integer.class).single();
  }
}
