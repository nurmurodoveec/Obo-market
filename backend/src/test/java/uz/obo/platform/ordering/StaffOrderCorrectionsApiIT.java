package uz.obo.platform.ordering;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

/** Corrections of orders by the staff, end to end against PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(MovableClock.Configuration.class)
class StaffOrderCorrectionsApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String ADMIN_TOKEN = IdentityFixture.SESSION_TOKEN;
  private static final String STAFF_TOKEN = "e".repeat(43);
  private static final String ORDERS = "/api/admin/orders";
  private static final String INVALID = "The checkout request is invalid";
  private static final String NOT_FOUND = "The order resource was not found";
  private static final String FORBIDDEN = "Access is forbidden";
  private static final String ADMIN_ONLY =
      "Only the Head Administrator can correct unconfirmed orders";
  private static final String UNCHANGED = "There are no order changes to save";
  private static final String LINES_CHANGED =
      "Corrections must include every current order line exactly once";
  private static final String NO_NEW_LINES = "New-line corrections require an unconfirmed V5 order";

  /** Both lines as the order has them: two boxes and three blocks, nothing gathered. */
  private static final String AS_IT_IS = line(1, 2, 0, null) + "," + line(2, 3, 0, null);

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
  UUID staffUser;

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
    identity.sync();
  }

  @AfterEach
  void putTheClockBack() {
    clock.reset();
  }

  @Nested
  class ACorrection {

    @Test
    void changesHowManyAreOrderedAndGatheredAndWhatTheOrderComesTo() {
      UUID order = order().create();
      // Near now, so that the session is neither from the future nor long idle.
      Instant second = clock.instant().truncatedTo(ChronoUnit.SECONDS);
      clock.holdAt(second.plusNanos(123_456_000));
      String moment = second.toString().replace("Z", ".123Z");

      MvcTestResult result =
          correct(
              order,
              ADMIN_TOKEN,
              1,
              "  Bir quti qolmagan ",
              line(1, 1, 1, "STORE"),
              line(2, 3, 0, null));

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item"))
          .containsEntry("id", order.toString())
          .containsEntry("status", "NEW")
          .containsEntry("totalUzs", "250000")
          .containsEntry("version", 2)
          .containsEntry("currentRevision", 2)
          .containsEntry("updatedAt", moment);
      assertThat(JsonPath.<List<Map<String, Object>>>read(body(result), "$.item.items")).hasSize(2);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item.items[0]"))
          .containsEntry("position", 1)
          .containsEntry("sku", "CH-001")
          .containsEntry("unit", "BOX")
          .containsEntry("quantity", 1)
          .containsEntry("unitPriceUzs", "190000")
          .containsEntry("lineTotalUzs", "190000")
          .containsEntry("fulfilledQuantity", 1)
          .containsEntry("fulfillmentSource", "STORE");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item.items[1]"))
          .containsEntry("position", 2)
          .containsEntry("sku", "WF-002")
          .containsEntry("unit", "BLOCK")
          .containsEntry("quantity", 3)
          .containsEntry("lineTotalUzs", "60000")
          .containsEntry("fulfilledQuantity", 0)
          .containsEntry("fulfillmentSource", null);
      assertThat(JsonPath.<List<Object>>read(body(result), "$.item.revisions[*].revision"))
          .containsExactly(2, 1);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item.revisions[1]"))
          .containsEntry("totalUzs", "440000");
      assertThat(JsonPath.<Object>read(body(result), "$.item.revisions[1].items[0].quantity"))
          .isEqualTo(2);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item.revisions[0]"))
          .containsEntry("totalUzs", "250000")
          .containsEntry("reason", "Bir quti qolmagan")
          .containsEntry("createdAt", moment)
          .containsEntry(
              "actor", Map.of("id", admin.toString(), "role", "ADMIN", "label", "owner"));
      Map<String, Object> event = JsonPath.read(body(result), "$.item.events[1]");
      assertThat(event)
          .containsEntry("action", "ORDER_CORRECTED")
          .containsEntry("fromStatus", "NEW")
          .containsEntry("toStatus", "NEW")
          .containsEntry("revision", 2)
          .containsEntry("reason", "Bir quti qolmagan")
          .containsEntry("createdAt", moment)
          .containsEntry(
              "details",
              Map.of(
                  "fromVersion", 1,
                  "toVersion", 2,
                  "fromRevision", 1,
                  "beforeTotalUzs", "440000",
                  "totalUzs", "250000"));
      assertThat(audit(order))
          .containsExactly(
              Map.of(
                  "actor_id", admin,
                  "actor_role", "ADMIN",
                  "action", "ORDER_CORRECTED",
                  "entity_type", "Order",
                  "before", "{\"version\": 1, \"revision\": 1, \"totalUzs\": \"440000\"}",
                  "after", "{\"version\": 2, \"revision\": 2, \"totalUzs\": \"250000\"}",
                  "reason", "Bir quti qolmagan",
                  "created_at", moment));
      assertTheDatabaseAgrees();
    }

    @Test
    void keepsEveryEarlierRevisionAndWhatEachLineWasSoldAs() {
      UUID order = order().create();

      assertThat(correct(order, ADMIN_TOKEN, 1, "Kam", line(1, 1, 0, null), line(2, 3, 0, null)))
          .hasStatusOk();

      assertThat(stored(order, 1))
          .extracting(row -> row.get("position"), row -> row.get("quantity"))
          .containsExactly(
              org.assertj.core.groups.Tuple.tuple(1, 2), org.assertj.core.groups.Tuple.tuple(2, 3));
      List<Map<String, Object>> before = stored(order, 1);
      List<Map<String, Object>> after = stored(order, 2);
      assertThat(after).hasSize(2);
      for (int i = 0; i < 2; i++) {
        Map<String, Object> was = new java.util.HashMap<>(before.get(i));
        Map<String, Object> is = new java.util.HashMap<>(after.get(i));
        for (String changing : List.of("quantity", "line_total_uzs")) {
          was.remove(changing);
          is.remove(changing);
        }
        assertThat(is).isEqualTo(was);
      }
      assertThat(after.get(0))
          .containsEntry("quantity", 1)
          .containsEntry("line_total_uzs", 190000L);
      assertTheDatabaseAgrees();
    }

    @Test
    void takesOutALineOfWhichNoneIsLeft() {
      UUID order = order().create();

      MvcTestResult result =
          correct(order, ADMIN_TOKEN, 1, "Vafli yo'q", line(1, 2, 0, null), line(2, 0, 0, null));

      assertThat(result).hasStatusOk();
      assertThat(JsonPath.<List<Object>>read(body(result), "$.item.items[*].position"))
          .containsExactly(1);
      assertThat(JsonPath.<String>read(body(result), "$.item.totalUzs")).isEqualTo("380000");
      assertTheDatabaseAgrees();
      // The line is gone from the order: the next correction names only what is left.
      assertError(
          correct(order, ADMIN_TOKEN, 2, "Yana", line(1, 1, 0, null), line(2, 1, 0, null)),
          409,
          "ORDER_ITEMS_CHANGED",
          LINES_CHANGED);
      MvcTestResult next = correct(order, ADMIN_TOKEN, 2, "Yana", line(1, 1, 0, null));
      assertThat(next).hasStatusOk();
      assertThat(JsonPath.<Object>read(body(next), "$.item.currentRevision")).isEqualTo(3);
      assertThat(JsonPath.<String>read(body(next), "$.item.totalUzs")).isEqualTo("190000");
      assertTheDatabaseAgrees();
    }

    @Test
    void marksLinesGatheredSoThatTheOrderCanBeReady() {
      UUID order = order().status("PREPARING").create();
      assertError(
          move(order, 1, "READY"),
          409,
          "ORDER_NOT_PREPARED",
          "Mark every item prepared and select its assembly source");

      assertThat(
              correct(
                  order, ADMIN_TOKEN, 1, "Yig'ildi", line(1, 2, 2, "STORE"), line(2, 3, 1, "BOTH")))
          .hasStatusOk();
      assertError(
          move(order, 2, "READY"),
          409,
          "ORDER_NOT_PREPARED",
          "Mark every item prepared and select its assembly source");
      assertThat(
              correct(
                  order, ADMIN_TOKEN, 2, "Hammasi", line(1, 2, 2, "STORE"), line(2, 3, 3, "BOTH")))
          .hasStatusOk();

      MvcTestResult ready = move(order, 3, "READY");

      assertThat(ready).hasStatusOk();
      assertThat(JsonPath.<String>read(body(ready), "$.item.status")).isEqualTo("READY");
      assertThat(JsonPath.<Object>read(body(ready), "$.item.version")).isEqualTo(4);
      assertTheDatabaseAgrees();
    }

    @Test
    void isShownAfterwardsToWhoeverReadsTheOrderOrPrintsIt() {
      UUID order = order().status("CONFIRMED").create();
      correct(order, ADMIN_TOKEN, 1, "Kam", line(1, 1, 0, null), line(2, 0, 0, null));

      for (String path : List.of("", "/print")) {
        MvcTestResult read = get(ORDERS + "/" + order + path, ADMIN_TOKEN);
        assertThat(read).hasStatusOk();
        assertThat(JsonPath.<List<Object>>read(body(read), "$.item.items[*].quantity"))
            .containsExactly(1);
        assertThat(JsonPath.<String>read(body(read), "$.item.totalUzs")).isEqualTo("190000");
      }
      MvcTestResult list = get(ORDERS, ADMIN_TOKEN);
      assertThat(JsonPath.<List<Object>>read(body(list), "$.items[*].totalUzs"))
          .containsExactly("190000");
      assertThat(JsonPath.<List<Object>>read(body(list), "$.items[*].version")).containsExactly(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"READY", "DELIVERING"})
    void ofAnOrderAlreadyGatheredMayOnlyLeaveItGathered(String status) {
      UUID order =
          order().withDriver("+998901112233", "Chilonzor 5").status(status).gathered().create();
      String gathered = "Prepared orders must keep every remaining item prepared";

      assertError(
          correct(order, ADMIN_TOKEN, 1, "Xato", line(1, 2, 1, "STORE"), line(2, 3, 3, "STORE")),
          409,
          "ORDER_NOT_PREPARED",
          gathered);
      assertError(
          correct(order, ADMIN_TOKEN, 1, "Xato", line(1, 2, 2, "STORE"), line(2, 4, 3, "STORE")),
          409,
          "ORDER_NOT_PREPARED",
          gathered);
      assertNothingChanged(order, status);

      MvcTestResult fewer =
          correct(order, ADMIN_TOKEN, 1, "Kam", line(1, 1, 1, "BOTH"), line(2, 0, 0, null));
      assertThat(fewer).hasStatusOk();
      assertThat(JsonPath.<String>read(body(fewer), "$.item.status")).isEqualTo(status);
      assertThat(JsonPath.<String>read(body(fewer), "$.item.totalUzs")).isEqualTo("190000");
      assertTheDatabaseAgrees();
    }

    @ParameterizedTest
    @ValueSource(strings = {"NEW", "CONFIRMED", "PREPARING"})
    void ofAnOrderNotYetReadyMayUndoWhatWasGathered(String status) {
      UUID order = order().status(status).gathered().create();

      MvcTestResult result =
          correct(order, ADMIN_TOKEN, 1, "Qaytarildi", line(1, 2, 0, null), line(2, 3, 3, "STORE"));

      assertThat(result).hasStatusOk();
      assertThat(JsonPath.<List<Object>>read(body(result), "$.item.items[*].fulfilledQuantity"))
          .containsExactly(0, 3);
      assertThat(JsonPath.<String>read(body(result), "$.item.totalUzs")).isEqualTo("440000");
      assertTheDatabaseAgrees();
    }
  }

  @Nested
  class IsRefused {

    @Test
    void whenItNamesOtherLinesThanTheOrderHas() {
      UUID order = order().create();

      assertError(
          correct(order, ADMIN_TOKEN, 1, "Xato", line(1, 1, 0, null)),
          409,
          "ORDER_ITEMS_CHANGED",
          LINES_CHANGED);
      assertError(
          correct(order, ADMIN_TOKEN, 1, "Xato", line(1, 1, 0, null), line(3, 3, 0, null)),
          409,
          "ORDER_ITEMS_CHANGED",
          LINES_CHANGED);
      assertError(
          correct(
              order,
              ADMIN_TOKEN,
              1,
              "Xato",
              line(1, 1, 0, null),
              line(2, 3, 0, null),
              line(3, 1, 0, null)),
          409,
          "ORDER_ITEMS_CHANGED",
          LINES_CHANGED);
      assertNothingChanged(order, "NEW");
    }

    @Test
    void whenItChangesNothing() {
      UUID order = order().create();
      UUID gathered = order().gathered().create();

      assertError(
          correct(order, ADMIN_TOKEN, 1, "Xato", AS_IT_IS), 409, "ORDER_UNCHANGED", UNCHANGED);
      assertError(
          correct(gathered, ADMIN_TOKEN, 1, "Xato", line(1, 2, 2, "STORE"), line(2, 3, 3, "STORE")),
          409,
          "ORDER_UNCHANGED",
          UNCHANGED);
      assertNothingChanged(order, "NEW");
      // Where a line was gathered from is a change too.
      assertThat(
              correct(
                  gathered, ADMIN_TOKEN, 1, "Ombor", line(1, 2, 2, "STORE"), line(2, 3, 3, "BOTH")))
          .hasStatusOk();
    }

    @Test
    void whenNoLineWouldBeLeft() {
      UUID order = order().create();

      assertError(
          correct(order, ADMIN_TOKEN, 1, "Hammasi yo'q", line(1, 0, 0, null), line(2, 0, 0, null)),
          409,
          "EMPTY_ORDER",
          "An order must contain an item; use cancellation instead");
      assertNothingChanged(order, "NEW");
    }

    @Test
    void whenItWasDecidedOnAnOlderVersion() {
      UUID order = order().create();
      assertThat(move(order, 1, "CONFIRMED")).hasStatusOk();

      assertError(
          correct(order, ADMIN_TOKEN, 1, "Kam", line(1, 1, 0, null), line(2, 3, 0, null)),
          409,
          "ORDER_STALE",
          "The order changed; refresh before editing");
      assertError(
          correct(order, ADMIN_TOKEN, 3, "Kam", line(1, 1, 0, null), line(2, 3, 0, null)),
          409,
          "ORDER_STALE",
          "The order changed; refresh before editing");
      assertThat(orders.versionOf(order)).isEqualTo(2);
      assertThat(stored(order, 2)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"COMPLETED", "CANCELLED"})
    void whenTheOrderIsClosed(String status) {
      UUID order = order().status(status).gathered().create();

      assertError(
          correct(order, ADMIN_TOKEN, 1, "Kam", line(1, 1, 1, "STORE"), line(2, 3, 3, "STORE")),
          409,
          "ORDER_TERMINAL",
          "The order is closed");
      // An older version is said first, whatever else is wrong.
      assertError(
          correct(order, ADMIN_TOKEN, 2, "Kam", line(1, 1, 1, "STORE"), line(2, 3, 3, "STORE")),
          409,
          "ORDER_STALE",
          "The order changed; refresh before editing");
      assertNothingChanged(order, status);
    }

    @Test
    void whenItCanBeCorrectedNoFurther() {
      UUID order = order().create();
      jdbc.sql("UPDATE orders SET version = 2147483647 WHERE id = ?").param(order).update();

      assertError(
          correct(order, ADMIN_TOKEN, 2147483647, "Kam", line(1, 1, 0, null), line(2, 3, 0, null)),
          409,
          "ORDER_LIMIT",
          "The order cannot be edited further");
      assertThat(stored(order, 2)).isEmpty();
    }

    @Test
    void whenItHasAsManyRevisionsAsCanBeNumbered() {
      UUID order = order().create();
      jdbc.sql("UPDATE orders SET current_revision = 2147483647 WHERE id = ?")
          .param(order)
          .update();

      assertError(
          correct(order, ADMIN_TOKEN, 1, "Kam", line(1, 1, 0, null), line(2, 3, 0, null)),
          409,
          "ORDER_LIMIT",
          "The order cannot be edited further");
      assertThat(orders.versionOf(order)).isEqualTo(1);
    }

    @Test
    void whenTheOrderWouldComeToMoreThanCanBeKept() {
      UUID order =
          orders.order().line(chocolate, "CH-001", "BOX", 1, 5_000_000_000_000_000_000L).create();

      assertError(
          correct(order, ADMIN_TOKEN, 1, "Ko'p", line(1, 2, 0, null)),
          400,
          "MONEY_OVERFLOW",
          "The corrected total exceeds the supported range");
      assertNothingChanged(order, "NEW");
    }

    @Test
    void whenItBringsNewLines() {
      UUID order = order().create();
      String operation = ",\"operationId\":\"" + UUID.randomUUID() + "\"";
      String addition =
          ",\"additions\":[{\"productId\":\"%s\",\"variantId\":null,\"unit\":\"BOX\","
                  .formatted(wafers)
              + "\"quantity\":1,\"expectedUnitPriceUzs\":\"190000\"}]";

      assertError(
          correct(order, ADMIN_TOKEN, body(1, "Yana", AS_IT_IS) + operation + addition + "}"),
          409,
          "STOCK_COMMITTED_CORRECTION",
          NO_NEW_LINES);
      // The identifier alone, or with an empty list, asks for the same.
      assertError(
          correct(order, ADMIN_TOKEN, body(1, "Yana", AS_IT_IS) + operation + "}"),
          409,
          "STOCK_COMMITTED_CORRECTION",
          NO_NEW_LINES);
      assertError(
          correct(order, ADMIN_TOKEN, body(1, "Yana", AS_IT_IS) + operation + ",\"additions\":[]}"),
          409,
          "STOCK_COMMITTED_CORRECTION",
          NO_NEW_LINES);
      assertError(
          correct(order, ADMIN_TOKEN, body(2, "Yana", AS_IT_IS) + operation + addition + "}"),
          409,
          "ORDER_STALE",
          "The order changed; refresh before editing");
      assertNothingChanged(order, "NEW");
      // An empty list without the identifier brings nothing, and is no more than a correction.
      assertError(
          correct(order, ADMIN_TOKEN, body(1, "Yana", AS_IT_IS) + ",\"additions\":[]}"),
          409,
          "ORDER_UNCHANGED",
          UNCHANGED);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "\"unitPriceUzs\":\"190000\"",
          "\"unit\":\"BOX\"",
          "\"variantId\":null",
          "\"variantId\":\"6f1c2a9e-3b7d-4c58-9a10-2e4f6b8d0c13\""
        })
    void whenItSaysWhatAKeptLineIsSoldAs(String extra) {
      UUID order = order().create();
      String first =
          "{\"position\":1,\"quantity\":1,\"fulfilledQuantity\":0,\"fulfillmentSource\":null,"
              + extra
              + "}";

      assertError(
          correct(order, ADMIN_TOKEN, body(1, "Narx", first + "," + line(2, 3, 0, null)) + "}"),
          400,
          "INVALID_REQUEST",
          "Legacy correction requests cannot supply snapshot prices, units or variants");
      assertNothingChanged(order, "NEW");
    }

    @Test
    void whenTheOrderBelongsToTheStockWorkflow() {
      UUID order = order().ofTheStockWorkflow().create();

      assertError(
          correct(order, ADMIN_TOKEN, 1, "Kam", line(1, 1, 0, null), line(2, 3, 0, null)),
          409,
          "STOCK_ACTIVATION_REQUIRED",
          "The V5 workflow is not active");
      assertNothingChanged(order, "NEW");
    }

    @Test
    void whenTheOrderDoesNotExist() {
      assertError(
          correct(UUID.randomUUID(), ADMIN_TOKEN, 1, "Kam", line(1, 1, 0, null)),
          404,
          "NOT_FOUND",
          NOT_FOUND);
    }
  }

  @Nested
  class AnEmployee {

    @Test
    void doesNotCorrectOrdersWhateverTheirRolesAllow() {
      employee("orders.read.all", "orders.update", "orders.pick", "orders.issue");
      UUID order = order().status("PREPARING").create();

      assertError(
          correct(
              order, STAFF_TOKEN, 1, "Yig'ildi", line(1, 2, 2, "STORE"), line(2, 3, 3, "STORE")),
          403,
          "FORBIDDEN",
          ADMIN_ONLY);
      assertNothingChanged(order, "PREPARING");
    }

    @Test
    void isToldAboutTheirRolesBeforeAnythingAboutTheOrder() {
      employee("orders.read.all", "orders.update");
      UUID order = order().create();

      assertError(
          correct(order, STAFF_TOKEN, 1, "Kam", line(1, 1, 0, null), line(2, 3, 0, null)),
          403,
          "FORBIDDEN",
          FORBIDDEN);
      assertError(
          correct(UUID.randomUUID(), STAFF_TOKEN, 1, "Kam", line(1, 1, 0, null)),
          403,
          "FORBIDDEN",
          FORBIDDEN);
    }

    @Test
    void whoMayGatherLearnsOnlyWhatAnAdministratorWouldBeforeBeingRefused() {
      employee("orders.read.all", "orders.pick");
      UUID order = order().create();
      UUID closed = order().status("COMPLETED").gathered().create();

      assertError(
          correct(UUID.randomUUID(), STAFF_TOKEN, 1, "Kam", line(1, 1, 0, null)),
          404,
          "NOT_FOUND",
          NOT_FOUND);
      assertError(
          correct(order, STAFF_TOKEN, 2, "Kam", line(1, 1, 0, null), line(2, 3, 0, null)),
          409,
          "ORDER_STALE",
          "The order changed; refresh before editing");
      assertError(
          correct(closed, STAFF_TOKEN, 1, "Kam", line(1, 1, 1, "STORE"), line(2, 3, 3, "STORE")),
          409,
          "ORDER_TERMINAL",
          "The order is closed");
      // What is wrong with the correction itself is never reached.
      assertError(correct(order, STAFF_TOKEN, 1, "Kam", AS_IT_IS), 403, "FORBIDDEN", ADMIN_ONLY);
      assertError(
          correct(order, STAFF_TOKEN, 1, "Kam", line(1, 1, 0, null)), 403, "FORBIDDEN", ADMIN_ONLY);
    }

    @Test
    void mayNotAskForNewLinesEvenOfAnOrderThatDoesNotExist() {
      employee("orders.read.all", "orders.pick");
      String operation = ",\"operationId\":\"" + UUID.randomUUID() + "\"}";

      assertError(
          correct(UUID.randomUUID(), STAFF_TOKEN, body(1, "Yana", AS_IT_IS) + operation),
          403,
          "FORBIDDEN",
          "Only the Head Administrator can add order lines");
    }

    @Test
    void learnsNothingAboutAnOrderTheyMayNotSee() {
      employee("orders.read.own", "orders.pick");
      UUID other = order().create();

      assertError(
          correct(other, STAFF_TOKEN, 1, "Kam", line(1, 1, 0, null), line(2, 3, 0, null)),
          404,
          "NOT_FOUND",
          NOT_FOUND);
      assertNothingChanged(other, "NEW");
    }

    @Test
    void whoMayNotSeeOrdersMayNotCorrectThemEither() {
      employee("orders.pick");
      UUID order = order().create();

      assertError(
          correct(order, STAFF_TOKEN, 1, "Kam", line(1, 1, 0, null), line(2, 3, 0, null)),
          403,
          "FORBIDDEN",
          FORBIDDEN);
    }

    @Test
    void isNotShownProductsForNewLines() {
      employee("orders.read.all", "orders.pick");
      UUID order = order().create();

      assertError(
          get(ORDERS + "/" + order + "/correction-products", STAFF_TOKEN),
          403,
          "FORBIDDEN",
          FORBIDDEN);
    }
  }

  @Nested
  class TheRequest {

    @ParameterizedTest
    @ValueSource(
        strings = {
          "",
          "{}",
          "{\"expectedVersion\":1,\"reason\":\"Kam\"}",
          "{\"expectedVersion\":1,\"items\":[%1$s]}",
          "{\"reason\":\"Kam\",\"items\":[%1$s]}",
          "{\"expectedVersion\":0,\"reason\":\"Kam\",\"items\":[%1$s]}",
          "{\"expectedVersion\":\"1\",\"reason\":\"Kam\",\"items\":[%1$s]}",
          "{\"expectedVersion\":1.5,\"reason\":\"Kam\",\"items\":[%1$s]}",
          "{\"expectedVersion\":2147483648,\"reason\":\"Kam\",\"items\":[%1$s]}",
          "{\"expectedVersion\":1,\"reason\":\"   \",\"items\":[%1$s]}",
          "{\"expectedVersion\":1,\"reason\":null,\"items\":[%1$s]}",
          "{\"expectedVersion\":1,\"reason\":\"Bir\\nikki\",\"items\":[%1$s]}",
          "{\"expectedVersion\":1,\"reason\":\"Kam\",\"items\":[]}",
          "{\"expectedVersion\":1,\"reason\":\"Kam\",\"items\":{}}",
          "{\"expectedVersion\":1,\"reason\":\"Kam\",\"items\":[1]}",
          "{\"expectedVersion\":1,\"reason\":\"Kam\",\"items\":[%1$s],\"status\":\"NEW\"}",
          "{\"expectedVersion\":1,\"reason\":\"Kam\",\"items\":[%1$s],\"operationId\":\"abc\"}",
          "{\"expectedVersion\":1,\"reason\":\"Kam\",\"items\":[%1$s],\"operationId\":null}",
          "{\"expectedVersion\":1,\"reason\":\"Kam\",\"items\":[%1$s],\"additions\":null}",
          "{\"expectedVersion\":1,\"reason\":\"Kam\",\"items\":[%1$s],\"additions\":[{}]}",
          // New lines without the identifier that makes the request safe to repeat.
          "{\"expectedVersion\":1,\"reason\":\"Kam\",\"items\":[%1$s],\"additions\":[%2$s]}",
        })
    void mustBeSpelledOutExactly(String template) {
      UUID order = order().create();
      String addition =
          "{\"productId\":\"%s\",\"variantId\":null,\"unit\":\"BOX\",\"quantity\":1,"
                  .formatted(wafers)
              + "\"expectedUnitPriceUzs\":\"190000\"}";

      assertError(
          correct(order, ADMIN_TOKEN, template.formatted(AS_IT_IS, addition)),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertNothingChanged(order, "NEW");
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "{\"position\":1,\"quantity\":1,\"fulfilledQuantity\":0}",
          "{\"position\":1,\"quantity\":1,\"fulfillmentSource\":null}",
          "{\"position\":1,\"fulfilledQuantity\":0,\"fulfillmentSource\":null}",
          "{\"quantity\":1,\"fulfilledQuantity\":0,\"fulfillmentSource\":null}",
          "{\"position\":0,\"quantity\":1,\"fulfilledQuantity\":0,\"fulfillmentSource\":null}",
          "{\"position\":2,\"quantity\":1,\"fulfilledQuantity\":0,\"fulfillmentSource\":null}",
          "{\"position\":1,\"quantity\":-1,\"fulfilledQuantity\":0,\"fulfillmentSource\":null}",
          "{\"position\":1,\"quantity\":\"1\",\"fulfilledQuantity\":0,\"fulfillmentSource\":null}",
          "{\"position\":1,\"quantity\":1,\"fulfilledQuantity\":-1,\"fulfillmentSource\":null}",
          "{\"position\":1,\"quantity\":1,\"fulfilledQuantity\":2,\"fulfillmentSource\":\"STORE\"}",
          "{\"position\":1,\"quantity\":1,\"fulfilledQuantity\":1,\"fulfillmentSource\":null}",
          "{\"position\":1,\"quantity\":1,\"fulfilledQuantity\":1,\"fulfillmentSource\":\"SHELF\"}",
          "{\"position\":1,\"quantity\":1,\"fulfilledQuantity\":0,\"fulfillmentSource\":\"store\"}",
          "{\"position\":1,\"quantity\":1,\"fulfilledQuantity\":0,\"fulfillmentSource\":null,"
              + "\"note\":\"x\"}",
          "{\"position\":1,\"quantity\":1,\"fulfilledQuantity\":0,\"fulfillmentSource\":null,"
              + "\"unitPriceUzs\":\"0\"}",
          "{\"position\":1,\"quantity\":1,\"fulfilledQuantity\":0,\"fulfillmentSource\":null,"
              + "\"unitPriceUzs\":190000}",
          "{\"position\":1,\"quantity\":1,\"fulfilledQuantity\":0,\"fulfillmentSource\":null,"
              + "\"unitPriceUzs\":\"9223372036854775808\"}",
          "{\"position\":1,\"quantity\":1,\"fulfilledQuantity\":0,\"fulfillmentSource\":null,"
              + "\"unit\":\"PALLET\"}",
          "{\"position\":1,\"quantity\":1,\"fulfilledQuantity\":0,\"fulfillmentSource\":null,"
              + "\"variantId\":\"abc\"}",
        })
    void namesEachLineOnceAndInFull(String first) {
      UUID order = order().create();

      assertError(
          correct(order, ADMIN_TOKEN, body(1, "Kam", first + "," + line(2, 3, 0, null)) + "}"),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertNothingChanged(order, "NEW");
    }

    @Test
    void mayNameAHundredLinesAndNoMore() {
      UUID order = order().create();
      StringBuilder lines = new StringBuilder(line(1, 1, 0, null));
      for (int position = 2; position <= 100; position++) {
        lines.append(',').append(line(position, 1, 0, null));
      }

      assertError(
          correct(order, ADMIN_TOKEN, body(1, "Kam", lines.toString()) + "}"),
          409,
          "ORDER_ITEMS_CHANGED",
          LINES_CHANGED);
      lines.append(',').append(line(101, 1, 0, null));
      assertError(
          correct(order, ADMIN_TOKEN, body(1, "Kam", lines.toString()) + "}"),
          400,
          "INVALID_REQUEST",
          INVALID);
    }

    @Test
    void hasAReasonOfNoMoreThanTwoThousandSigns() {
      UUID order = order().create();
      String lines = line(1, 1, 0, null) + "," + line(2, 3, 0, null);

      assertError(
          correct(order, ADMIN_TOKEN, body(1, "x".repeat(2001), lines) + "}"),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(correct(order, ADMIN_TOKEN, body(1, " " + "x".repeat(2000) + " ", lines) + "}"))
          .hasStatusOk();
    }

    @Test
    void mayBeLargerThanMostButNotThanThirtyTwoKibibytes() {
      UUID order = order().create();
      String lines = line(1, 1, 0, null) + "," + line(2, 3, 0, null);

      assertError(
          correct(order, ADMIN_TOKEN, body(1, "Kam", lines) + " ".repeat(33 * 1024) + "}"),
          413,
          "REQUEST_TOO_LARGE",
          "The request exceeds the allowed size");
      assertNothingChanged(order, "NEW");
      assertThat(correct(order, ADMIN_TOKEN, body(1, "Kam", lines) + " ".repeat(20 * 1024) + "}"))
          .hasStatusOk();
    }

    @Test
    void namesTheOrderByAWholeIdAndCarriesNoParameters() {
      UUID order = order().create();
      String body = body(1, "Kam", line(1, 1, 0, null) + "," + line(2, 3, 0, null)) + "}";

      assertError(
          change(ORDERS + "/not-an-id/corrections", ADMIN_TOKEN, body),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertError(
          change(ORDERS + "/" + order + "/corrections?force=true", ADMIN_TOKEN, body),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertNothingChanged(order, "NEW");
    }

    @Test
    void mustComeFromTheShopsOwnPagesWithTheSessionsToken() {
      UUID order = order().create();
      String body = body(1, "Kam", line(1, 1, 0, null) + "," + line(2, 3, 0, null)) + "}";
      String path = ORDERS + "/" + order + "/corrections";
      Cookie session = new Cookie(SESSION_COOKIE, ADMIN_TOKEN);

      assertError(
          mvc.post()
              .uri(path)
              .cookie(session)
              .contentType(MediaType.APPLICATION_JSON)
              .header("Origin", "https://elsewhere.test")
              .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
              .content(body)
              .exchange(),
          403,
          "ORIGIN_INVALID",
          "The request origin is not allowed");
      assertError(
          mvc.post()
              .uri(path)
              .cookie(session)
              .contentType(MediaType.APPLICATION_JSON)
              .header("Origin", ORIGIN)
              .content(body)
              .exchange(),
          403,
          "CSRF_INVALID",
          "The request could not be verified");
      assertError(
          mvc.post()
              .uri(path)
              .contentType(MediaType.APPLICATION_JSON)
              .header("Origin", ORIGIN)
              .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
              .content(body)
              .exchange(),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
      identity.sync();
      assertNothingChanged(order, "NEW");
    }
  }

  @Nested
  class ProductsForANewLine {

    private static final String REFUSAL = "New lines can be added only before V5 confirmation";

    @ParameterizedTest
    @ValueSource(strings = {"NEW", "PREPARING", "COMPLETED"})
    void areOfferedForNoOrder(String status) {
      UUID order = order().status(status).gathered().create();
      String path = ORDERS + "/" + order + "/correction-products";

      assertError(get(path, ADMIN_TOKEN), 409, "STOCK_COMMITTED_CORRECTION", REFUSAL);
      assertError(
          get(path, ADMIN_TOKEN, "query", " shokolad ", "page", "3"),
          409,
          "STOCK_COMMITTED_CORRECTION",
          REFUSAL);
      assertError(
          get(path, ADMIN_TOKEN, "query", "x".repeat(160), "page", "41667"),
          409,
          "STOCK_COMMITTED_CORRECTION",
          REFUSAL);
    }

    @Test
    void areNotFoundForAnOrderThatDoesNotExist() {
      assertError(
          get(ORDERS + "/" + UUID.randomUUID() + "/correction-products", ADMIN_TOKEN),
          404,
          "NOT_FOUND",
          NOT_FOUND);
    }

    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = {
          "page|0",
          "page|01",
          "page|1.0",
          "page|1000000",
          "page|41669",
          "limit|24",
          "search|shokolad",
        })
    void areAskedForWithASearchAndAPageAndNothingElse(String name, String value) {
      UUID order = order().create();
      String path = ORDERS + "/" + order + "/correction-products";

      assertError(get(path, ADMIN_TOKEN, name, value), 400, "INVALID_REQUEST", INVALID);
    }

    @Test
    void areSearchedForInNoMoreThanAHundredAndSixtySignsWithoutControlSigns() {
      UUID order = order().create();
      String path = ORDERS + "/" + order + "/correction-products";

      assertError(
          get(path, ADMIN_TOKEN, "query", "x".repeat(161)), 400, "INVALID_REQUEST", INVALID);
      assertError(get(path, ADMIN_TOKEN, "query", "a\tb"), 400, "INVALID_REQUEST", INVALID);
      assertError(
          get(ORDERS + "/not-an-id/correction-products", ADMIN_TOKEN),
          400,
          "INVALID_REQUEST",
          INVALID);
    }
  }

  private void assertNothingChanged(UUID order, String status) {
    assertThat(orders.statusOf(order)).isEqualTo(status);
    assertThat(orders.versionOf(order)).isEqualTo(1);
    assertThat(audit(order)).isEmpty();
    assertThat(stored(order, 2)).isEmpty();
    assertThat(
            jdbc.sql(
                    "SELECT count(*) FROM order_events WHERE order_id = ? AND action <> 'ORDER_CREATED'")
                .param(order)
                .query(Integer.class)
                .single())
        .isZero();
  }

  /**
   * Runs now the checks the database would run when the change is kept: that every revision comes
   * to the sum of its lines and that the order shows its current one.
   */
  private void assertTheDatabaseAgrees() {
    jdbc.sql("SET CONSTRAINTS ALL IMMEDIATE").update();
    jdbc.sql("SET CONSTRAINTS ALL DEFERRED").update();
    assertThat(
            jdbc.sql(
                    """
                    SELECT count(*) FROM orders o
                    JOIN order_revisions r ON r.order_id = o.id AND r.revision = o.current_revision
                    WHERE o.total_uzs <> r.total_uzs OR r.total_uzs <> (
                      SELECT sum(i.line_total_uzs) FROM order_items i
                      WHERE i.order_id = o.id AND i.revision = r.revision)
                    """)
                .query(Integer.class)
                .single())
        .isZero();
  }

  /** The lines of one revision as they are stored, in order, without what names the row. */
  private List<Map<String, Object>> stored(UUID order, int revision) {
    List<Map<String, Object>> rows =
        jdbc.sql(
                """
                SELECT position, product_id, sku_snapshot, name_ru_snapshot, name_uz_snapshot,
                  name_en_snapshot, name_uzc_snapshot, pack_type_snapshot::text AS pack_type,
                  pieces_per_box_snapshot, blocks_per_box_snapshot, pieces_per_block_snapshot,
                  variant_id, variant_kind_snapshot, variant_name_ru_snapshot, unit::text AS unit,
                  quantity, unit_price_uzs, line_total_uzs, fulfilled_quantity,
                  fulfillment_source::text AS fulfillment_source
                FROM order_items WHERE order_id = ? AND revision = ? ORDER BY position
                """)
            .params(order, revision)
            .query()
            .listOfRows();
    return rows;
  }

  /** A new order of two boxes of chocolate and three blocks of wafers, for pickup at the shop. */
  private OrderFixture.Row order() {
    return orders
        .order()
        .line(chocolate, "CH-001", "BOX", 2, 190_000)
        .line(wafers, "WF-002", "BLOCK", 3, 20_000);
  }

  /** An employee signed in with {@link #STAFF_TOKEN}, holding one role with these permissions. */
  private void employee(String... permissions) {
    UUID employee = staff.employee("dilnoza.kassa", "Dilnoza");
    staffUser = staff.userOf(employee);
    staff.assign(employee, staff.role("Smena", true, permissions), admin);
    staff.session(staffUser, STAFF_TOKEN);
    identity.sync();
  }

  private List<Map<String, Object>> audit(UUID order) {
    return jdbc.sql(
            """
            SELECT actor_id, actor_role::text AS actor_role, action, entity_type,
              before::text AS before, after::text AS after, coalesce(reason, '') AS reason,
              to_char(created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.MS"Z"') AS created_at
            FROM audit_log WHERE entity_id = ? ORDER BY created_at
            """)
        .param(order.toString())
        .query()
        .listOfRows();
  }

  private static String line(int position, int quantity, int fulfilled, String source) {
    return "{\"position\":%d,\"quantity\":%d,\"fulfilledQuantity\":%d,\"fulfillmentSource\":%s}"
        .formatted(position, quantity, fulfilled, source == null ? "null" : "\"" + source + "\"");
  }

  /** A correction's body up to, and without, its closing brace. */
  private static String body(int expectedVersion, String reason, String lines) {
    return "{\"expectedVersion\":%d,\"reason\":\"%s\",\"items\":[%s]"
        .formatted(expectedVersion, reason, lines);
  }

  private MvcTestResult correct(
      UUID order, String token, int expectedVersion, String reason, String... lines) {
    return correct(order, token, body(expectedVersion, reason, String.join(",", lines)) + "}");
  }

  private MvcTestResult correct(UUID order, String token, String body) {
    return change(ORDERS + "/" + order + "/corrections", token, body);
  }

  private MvcTestResult move(UUID order, int expectedVersion, String status) {
    return change(
        ORDERS + "/" + order + "/transitions",
        ADMIN_TOKEN,
        "{\"expectedVersion\":%d,\"status\":\"%s\"}".formatted(expectedVersion, status));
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
