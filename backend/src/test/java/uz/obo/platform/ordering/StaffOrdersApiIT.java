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

/** Orders for the staff who handle them, end to end against PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(MovableClock.Configuration.class)
class StaffOrdersApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String ADMIN_TOKEN = IdentityFixture.SESSION_TOKEN;
  private static final String STAFF_TOKEN = "e".repeat(43);
  private static final String CUSTOMER_TOKEN = "k".repeat(43);
  private static final String ORDERS = "/api/admin/orders";
  private static final String INVALID = "The checkout request is invalid";
  private static final String NOT_FOUND = "The order resource was not found";
  private static final String FORBIDDEN = "Access is forbidden";

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired MovableClock clock;

  IdentityFixture identity;
  StaffFixture staff;
  OrderFixture orders;
  UUID admin;
  UUID chocolate;
  UUID azizUser;
  UUID aziz;
  UUID staffUser;

  @BeforeEach
  void setUp() {
    identity = new IdentityFixture(jdbc, entityManager);
    staff = new StaffFixture(jdbc);
    orders = new OrderFixture(jdbc);
    CatalogFixture catalog = new CatalogFixture(jdbc);
    chocolate = catalog.typeA("CH-001", catalog.category("Шоколад", 10)).create();
    admin = identity.admin("owner");
    identity.liveSession(admin);
    azizUser = identity.customer("+998901234567", "Aziz Karimov");
    aziz = identity.customerId(azizUser);
    identity.sync();
  }

  @AfterEach
  void putTheClockBack() {
    clock.reset();
  }

  @Nested
  class WhoMaySeeOrders {

    @Test
    void theAdministratorSeesEveryOrderAndWhatWasPaidForIt() {
      UUID byGuest = order().create();
      UUID byCustomer =
          order().byCustomer(aziz, azizUser).placedAt("2026-12-21T08:00:00Z").create();

      MvcTestResult result = get(ORDERS, ADMIN_TOKEN);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(ids(result)).containsExactly(byCustomer.toString(), byGuest.toString());
      Map<String, Object> first = JsonPath.read(body(result), "$.items[0]");
      assertThat(first)
          .containsOnlyKeys(
              "id",
              "number",
              "currency",
              "totalUzs",
              "deliveryMethod",
              "status",
              "createdAt",
              "origin",
              "version",
              "updatedAt",
              "inventoryWorkflow",
              "requestedAt",
              "contactName",
              "contactPhone",
              "customer",
              "settlementMode",
              "paidUzs",
              "remainingUzs")
          .containsEntry("currency", "UZS")
          .containsEntry("totalUzs", "380000")
          .containsEntry("status", "NEW")
          .containsEntry("origin", "CUSTOMER")
          .containsEntry("version", 1)
          .containsEntry("createdAt", "2026-12-21T08:00:00.000Z")
          .containsEntry("inventoryWorkflow", "LEGACY")
          .containsEntry("requestedAt", null)
          .containsEntry("settlementMode", null)
          .containsEntry("paidUzs", "0")
          .containsEntry("remainingUzs", "380000");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.items[0].customer"))
          .containsOnly(
              Map.entry("id", aziz.toString()),
              Map.entry("displayName", "Aziz Karimov"),
              Map.entry("phone", "+998901234567"));
      assertThat(JsonPath.<Object>read(body(result), "$.items[1].customer")).isNull();
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.pagination"))
          .containsEntry("page", 1)
          .containsEntry("limit", 24)
          .containsEntry("total", 2)
          .containsEntry("totalPages", 1);
    }

    @Test
    void anEmployeeWhoMaySeeAllOrdersSeesThemWithoutTheMoneyPaid() {
      employee("orders.read.all");
      UUID order = order().create();
      orders.payment(order, 1000, admin);

      MvcTestResult result = get(ORDERS, STAFF_TOKEN);

      assertThat(ids(result)).containsExactly(order.toString());
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.items[0]"))
          .doesNotContainKeys("settlementMode", "paidUzs", "remainingUzs")
          .containsKeys("version", "contactName", "customer");
      assertThat(get(ORDERS + "/" + order, STAFF_TOKEN)).hasStatusOk();
    }

    @Test
    void anEmployeeWhoMaySeeOnlyTheirOwnSeesNoOtherOrder() {
      UUID employee = employee("orders.read.own", "orders.read.all.typo");
      UUID own = order().byEmployee(employee, staffUser).create();
      UUID other = order().create();

      assertThat(ids(get(ORDERS, STAFF_TOKEN))).containsExactly(own.toString());
      assertThat(get(ORDERS + "/" + own, STAFF_TOKEN)).hasStatusOk();
      assertError(get(ORDERS + "/" + other, STAFF_TOKEN), 404, "NOT_FOUND", NOT_FOUND);
      assertError(get(ORDERS + "/" + other + "/print", STAFF_TOKEN), 404, "NOT_FOUND", NOT_FOUND);
    }

    @Test
    void anEmployeeWhoseRolesSayNothingAboutOrdersSeesNone() {
      employee("catalog.read", "orders.update", "orders.pick");
      UUID order = order().create();

      assertError(get(ORDERS, STAFF_TOKEN), 403, "FORBIDDEN", FORBIDDEN);
      assertError(get(ORDERS + "/" + order, STAFF_TOKEN), 403, "FORBIDDEN", FORBIDDEN);
      assertError(get(ORDERS + "/" + order + "/print", STAFF_TOKEN), 403, "FORBIDDEN", FORBIDDEN);
    }

    @Test
    void aRoleThatIsSwitchedOffGivesNothing() {
      UUID employee = staff.employee("dilnoza.kassa", "Dilnoza");
      staffUser = staff.userOf(employee);
      staff.assign(employee, staff.role("Eski rol", false, "orders.read.all"), admin);
      staff.session(staffUser, STAFF_TOKEN);
      identity.sync();

      assertError(get(ORDERS, STAFF_TOKEN), 403, "FORBIDDEN", FORBIDDEN);
    }

    @Test
    void aCustomerOrSomeoneNotSignedInSeesNone() {
      identity.session(
          azizUser, CUSTOMER_TOKEN, java.time.Duration.ofHours(1), java.time.Duration.ZERO);
      UUID order = order().byCustomer(aziz, azizUser).create();

      for (String path : List.of(ORDERS, ORDERS + "/" + order, ORDERS + "/" + order + "/print")) {
        assertError(get(path, CUSTOMER_TOKEN), 403, "FORBIDDEN", FORBIDDEN);
        assertError(
            mvc.get().uri(path).exchange(), 401, "UNAUTHENTICATED", "Authentication is required");
      }
      assertError(get("/api/admin/overview", CUSTOMER_TOKEN), 403, "FORBIDDEN", FORBIDDEN);
    }

    @Test
    void onlyTheAdministratorSeesTheOverview() {
      employee("orders.read.all", "orders.update");
      order().create();
      order().create();
      order().status("CONFIRMED").create();
      order().status("PREPARING").create();
      order().status("PICKING").create();
      order().status("READY").create();
      order().status("COMPLETED").create();
      order().status("ISSUED").create();
      order().status("CANCELLED").create();
      order().status("DELIVERING").create();

      MvcTestResult result = get("/api/admin/overview", ADMIN_TOKEN);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item"))
          .containsOnly(
              Map.entry("newOrders", 2),
              Map.entry("confirmedOrders", 1),
              Map.entry("preparingOrders", 2),
              Map.entry("readyOrders", 1),
              Map.entry("completedOrders", 2),
              Map.entry("customersWithDebt", 0),
              Map.entry("totalPermanentDebtUzs", "0"));
      assertError(get("/api/admin/overview", STAFF_TOKEN), 403, "FORBIDDEN", FORBIDDEN);
      assertError(
          get("/api/admin/overview", ADMIN_TOKEN, "page", "1"), 400, "INVALID_REQUEST", INVALID);
    }

    @Test
    void theOverviewCountsCustomersWhoOweAndWhatApprovedCustomersOwe() {
      UUID otherUser = identity.customer("+998911111111", "Boshqa mijoz");
      identity.approveWholesale(otherUser);
      owe(aziz, 500_000);
      owe(aziz, -500_000);
      owe(identity.customerId(otherUser), 700_000);
      owe(identity.customerId(otherUser), -200_000);
      UUID thirdUser = identity.customer("+998922222222", "Uchinchi mijoz");
      owe(identity.customerId(thirdUser), 90_000);

      assertThat(
              JsonPath.<Map<String, Object>>read(
                  body(get("/api/admin/overview", ADMIN_TOKEN)), "$.item"))
          .containsEntry("customersWithDebt", 2)
          .containsEntry("totalPermanentDebtUzs", "500000");
    }
  }

  @Nested
  class TheList {

    @Test
    void canBeNarrowedToAStatusACustomerAndAStretchOfTime() {
      UUID first = order().placedAt("2026-12-01T10:00:00Z").create();
      UUID second =
          order()
              .byCustomer(aziz, azizUser)
              .placedAt("2026-12-02T10:00:00Z")
              .status("CONFIRMED")
              .create();
      UUID third = order().placedAt("2026-12-03T10:00:00.500Z").status("CONFIRMED").create();

      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "status", "CONFIRMED")))
          .containsExactly(third.toString(), second.toString());
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "status", "ISSUED"))).isEmpty();
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "customerId", aziz.toString())))
          .containsExactly(second.toString());
      // From a moment on, that moment included; up to a moment, that moment left out.
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "from", "2026-12-02T10:00:00Z")))
          .containsExactly(third.toString(), second.toString());
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "to", "2026-12-02T10:00:00Z")))
          .containsExactly(first.toString());
      assertThat(
              ids(
                  get(
                      ORDERS,
                      ADMIN_TOKEN,
                      "from",
                      "2026-12-02T10:00Z",
                      "to",
                      "2026-12-03T10:00:00.500Z")))
          .containsExactly(second.toString());
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "from", "2026-12-03T10:00:00.5009Z")))
          .containsExactly(third.toString());
    }

    @Test
    void canBeSortedByTimeOrByTotal() {
      UUID small = order(1).placedAt("2026-12-01T10:00:00Z").create();
      UUID large = order(5).placedAt("2026-12-02T10:00:00Z").create();
      UUID alsoSmall = order(1).placedAt("2026-12-03T10:00:00Z").create();

      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "sort", "created_desc")))
          .containsExactly(alsoSmall.toString(), large.toString(), small.toString());
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "sort", "created_asc")))
          .containsExactly(small.toString(), large.toString(), alsoSmall.toString());
      // Orders of one total stay newest first, whichever way the totals run.
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "sort", "total_desc")))
          .containsExactly(large.toString(), alsoSmall.toString(), small.toString());
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "sort", "total_asc")))
          .containsExactly(alsoSmall.toString(), small.toString(), large.toString());
    }

    @Test
    void findsOrdersByNumberContactOrCustomer() {
      UUID byNumber = order().contact("Sardor", null).create();
      UUID byPhone = order().contact("Madina", "+998935550011").create();
      UUID byCustomer = order().byCustomer(aziz, azizUser).contact("Do'kon", null).create();
      String number = "obo-" + byNumber.toString().replace("-", "").substring(0, 12);

      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "search", number)))
          .containsExactly(byNumber.toString());
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "search", "  mADi  ")))
          .containsExactly(byPhone.toString());
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "search", "5550011")))
          .containsExactly(byPhone.toString());
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "search", "karim")))
          .containsExactly(byCustomer.toString());
      // The customer's own phone is not searched, only the one given for the order.
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "search", "901234567"))).isEmpty();
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "search", "   "))).hasSize(3);
    }

    @Test
    void readsSearchSignsAsTheyAreWritten() {
      UUID percent = order().contact("100% Savdo", null).create();
      UUID underscore = order().contact("a_b", null).create();
      order().contact("axb 1000 Savdo", null).create();

      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "search", "0% s")))
          .containsExactly(percent.toString());
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "search", "a_b")))
          .containsExactly(underscore.toString());
      assertThat(ids(get(ORDERS, ADMIN_TOKEN, "search", "\\"))).isEmpty();
    }

    @Test
    void comesInPages() {
      UUID oldest = order().placedAt("2026-12-01T10:00:00Z").create();
      order().placedAt("2026-12-02T10:00:00Z").create();
      order().placedAt("2026-12-03T10:00:00Z").create();

      MvcTestResult second = get(ORDERS, ADMIN_TOKEN, "page", "2", "limit", "2");

      assertThat(ids(second)).containsExactly(oldest.toString());
      assertThat(JsonPath.<Map<String, Object>>read(body(second), "$.pagination"))
          .containsEntry("page", 2)
          .containsEntry("limit", 2)
          .containsEntry("total", 3)
          .containsEntry("totalPages", 2);
    }

    @Test
    void showsWhatWasPaidAsLastCorrected() {
      UUID order = order().byCustomer(aziz, azizUser).create();
      orders.payment(order, 100_000, admin);
      UUID corrected = orders.payment(order, 50_000, admin);
      orders.correction(corrected, 1, 70_000, admin);
      orders.correction(corrected, 2, 30_000, admin);

      MvcTestResult result = get(ORDERS, ADMIN_TOKEN);

      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.items[0]"))
          .containsEntry("paidUzs", "130000")
          .containsEntry("remainingUzs", "250000");
    }

    @Test
    void refusesToShowAnOrderPaidMoreThanItCosts() {
      UUID order = order().create();
      orders.payment(order, 380_001, admin);

      assertError(
          get(ORDERS, ADMIN_TOKEN),
          500,
          "FINANCE_INTEGRITY",
          "The order payments need an authorized review");
    }

    @ParameterizedTest
    @CsvSource({
      "status, new",
      "status, ''",
      "sort, newest",
      "page, 0",
      "limit, 101",
      "customerId, not-an-id",
      "from, 2026-12-02",
      "from, 2026-12-02T10:00:00+05:00",
      "from, 2026-13-02T10:00:00Z",
      "to, 2026-12-02T24:00:00Z",
      "query, x",
    })
    void refusesAParameterItDoesNotUnderstand(String name, String value) {
      assertError(get(ORDERS, ADMIN_TOKEN, name, value), 400, "INVALID_REQUEST", INVALID);
    }

    @Test
    void refusesAStretchOfTimeThatEndsBeforeItStarts() {
      assertError(
          get(ORDERS, ADMIN_TOKEN, "from", "2026-12-02T10:00:00Z", "to", "2026-12-02T10:00:00Z"),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(get(ORDERS, ADMIN_TOKEN, "search", "0123456789".repeat(16))).hasStatusOk();
      assertError(
          get(ORDERS, ADMIN_TOKEN, "search", "0123456789".repeat(16) + "x"),
          400,
          "INVALID_REQUEST",
          INVALID);
    }
  }

  @Nested
  class OneOrder {

    @Test
    void isShownWithItsLinesItsRevisionsAndWhatHappenedToIt() {
      UUID order =
          orders
              .order()
              .byCustomer(aziz, azizUser)
              .withDriver("+998935550011", "Chorsu, 12")
              .note("Qo'ng'iroq qiling")
              .requestedAt("2027-01-05T09:30:00Z")
              .line(chocolate, "CH-001", "BOX", 2, 190_000)
              .line(chocolate, "CH-001", "BLOCK", 3, 16_000)
              .create();

      MvcTestResult result = get(ORDERS + "/" + order, ADMIN_TOKEN);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      Map<String, Object> item = JsonPath.read(body(result), "$.item");
      assertThat(item)
          .containsOnlyKeys(
              "id",
              "number",
              "currency",
              "totalUzs",
              "deliveryMethod",
              "status",
              "createdAt",
              "origin",
              "inventoryWorkflow",
              "requestedAt",
              "inventoryCommitted",
              "inventoryAllocations",
              "currentRevision",
              "version",
              "updatedAt",
              "customer",
              "fulfillment",
              "items",
              "revisions",
              "events")
          .containsEntry("id", order.toString())
          .containsEntry("totalUzs", "428000")
          .containsEntry("deliveryMethod", "DRIVER")
          .containsEntry("origin", "CUSTOMER")
          .containsEntry("requestedAt", "2027-01-05T09:30:00.000Z")
          .containsEntry("inventoryCommitted", false)
          .containsEntry("inventoryAllocations", List.of())
          .containsEntry("currentRevision", 1)
          .containsEntry("version", 1)
          .containsEntry("updatedAt", "2026-12-20T08:00:00.000Z");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item.fulfillment"))
          .containsOnly(
              Map.entry("deliveryMethod", "DRIVER"),
              Map.entry("contactName", "Aziz"),
              Map.entry("contactPhone", "+998935550011"),
              Map.entry("deliveryAddress", "Chorsu, 12"),
              Map.entry("note", "Qo'ng'iroq qiling"),
              nothing("carNumber"),
              nothing("deliveryDetails"));
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item.items[1]"))
          .containsOnly(
              Map.entry("position", 2),
              Map.entry("productId", chocolate.toString()),
              Map.entry("sku", "CH-001"),
              Map.entry("nameRu", "Товар CH-001"),
              Map.entry("nameUz", "Mahsulot CH-001"),
              Map.entry("packType", "A"),
              Map.entry("piecesPerBox", 720),
              Map.entry("blocksPerBox", 12),
              Map.entry("piecesPerBlock", 60),
              Map.entry("unit", "BLOCK"),
              Map.entry("quantity", 3),
              Map.entry("unitPriceUzs", "16000"),
              Map.entry("lineTotalUzs", "48000"),
              Map.entry("fulfilledQuantity", 0),
              nothing("fulfillmentSource"));
      assertThat(JsonPath.<List<Integer>>read(body(result), "$.item.revisions[*].revision"))
          .containsExactly(1);
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item.revisions[0]"))
          .containsOnlyKeys("revision", "totalUzs", "actor", "reason", "createdAt", "items")
          .containsEntry("totalUzs", "428000")
          .containsEntry("actor", null)
          .containsEntry("reason", null);
      assertThat(
              JsonPath.<List<Integer>>read(body(result), "$.item.revisions[0].items[*].position"))
          .containsExactly(1, 2);
      Map<String, Object> event = JsonPath.read(body(result), "$.item.events[0]");
      assertThat(event)
          .containsOnlyKeys(
              "id",
              "action",
              "fromStatus",
              "toStatus",
              "revision",
              "reason",
              "createdAt",
              "actor",
              "details")
          .containsEntry("action", "ORDER_CREATED")
          .containsEntry("fromStatus", null)
          .containsEntry("toStatus", "NEW")
          .containsEntry("revision", 1)
          .containsEntry("details", Map.of());
      // A customer is known by name; staff by their login.
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item.events[0].actor"))
          .containsOnly(
              Map.entry("id", azizUser.toString()),
              Map.entry("role", "CUSTOMER"),
              Map.entry("label", "Aziz Karimov"));
    }

    @Test
    void thatDoesNotExistIsNotFound() {
      assertError(get(ORDERS + "/" + UUID.randomUUID(), ADMIN_TOKEN), 404, "NOT_FOUND", NOT_FOUND);
      assertError(
          get(ORDERS + "/" + UUID.randomUUID() + "/print", ADMIN_TOKEN),
          404,
          "NOT_FOUND",
          NOT_FOUND);
    }

    @Test
    void isAskedForByAWholeIdAndNothingElse() {
      UUID order = order().create();

      assertError(get(ORDERS + "/1", ADMIN_TOKEN), 400, "INVALID_REQUEST", INVALID);
      assertError(
          get(ORDERS + "/" + order, ADMIN_TOKEN, "full", "1"), 400, "INVALID_REQUEST", INVALID);
      assertError(
          get(ORDERS + "/" + order + "/print", ADMIN_TOKEN, "copies", "2"),
          400,
          "INVALID_REQUEST",
          INVALID);
    }

    @Test
    void whoseLinesAreMissingIsNotShownAsIfItWereWhole() {
      UUID broken = orders.order().create();

      assertError(
          get(ORDERS + "/" + broken, ADMIN_TOKEN),
          500,
          "ORDER_INTEGRITY",
          "The order could not be loaded");
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONFIRMED", "PREPARING", "READY", "DELIVERING", "COMPLETED"})
    void canBePrintedOnceItIsConfirmed(String status) {
      UUID order = order().status(status).create();

      MvcTestResult result = get(ORDERS + "/" + order + "/print", ADMIN_TOKEN);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(JsonPath.<String>read(body(result), "$.item.id")).isEqualTo(order.toString());
      assertThat(JsonPath.<List<Object>>read(body(result), "$.item.items")).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"NEW", "CANCELLED"})
    void cannotBePrintedBeforeItIsConfirmedOrAfterItIsCancelled(String status) {
      UUID order = order().status(status).create();

      assertError(
          get(ORDERS + "/" + order + "/print", ADMIN_TOKEN),
          409,
          "ORDER_NOT_CONFIRMED",
          "Printing is available only for confirmed orders");
    }
  }

  @Nested
  class MovingAnOrderAlong {

    @Test
    void theAdministratorConfirmsANewOrder() {
      UUID order = order().create();
      // Near now, so that the session is neither from the future nor long idle.
      Instant second = clock.instant().truncatedTo(ChronoUnit.SECONDS);
      clock.holdAt(second.plusNanos(123_456_000));
      String moment = second.toString().replace("Z", ".123Z");

      MvcTestResult result = move(order, ADMIN_TOKEN, 1, "CONFIRMED");

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item"))
          .containsEntry("id", order.toString())
          .containsEntry("status", "CONFIRMED")
          .containsEntry("version", 2)
          .containsEntry("updatedAt", moment)
          .containsEntry("createdAt", "2026-12-20T08:00:00.000Z");
      Map<String, Object> event = JsonPath.read(body(result), "$.item.events[1]");
      assertThat(event)
          .containsEntry("action", "ORDER_STATUS_CHANGED")
          .containsEntry("fromStatus", "NEW")
          .containsEntry("toStatus", "CONFIRMED")
          .containsEntry("revision", 1)
          .containsEntry("reason", null)
          .containsEntry("createdAt", moment)
          .containsEntry("details", Map.of("fromVersion", 1, "toVersion", 2));
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$.item.events[1].actor"))
          .containsOnly(
              Map.entry("id", admin.toString()),
              Map.entry("role", "ADMIN"),
              Map.entry("label", "owner"));
      assertThat(audit(order))
          .containsExactly(
              Map.of(
                  "actor_id", admin,
                  "actor_role", "ADMIN",
                  "action", "ORDER_STATUS_CHANGED",
                  "entity_type", "Order",
                  "before", "{\"status\": \"NEW\", \"version\": 1}",
                  "after", "{\"status\": \"CONFIRMED\", \"version\": 2}",
                  "reason", "",
                  "created_at", moment));
    }

    @Test
    void anOrderPickedUpAtTheShopGoesStepByStepToCompleted() {
      UUID order = order().gathered().create();

      assertThat(move(order, ADMIN_TOKEN, 1, "CONFIRMED")).hasStatusOk();
      assertThat(move(order, ADMIN_TOKEN, 2, "PREPARING")).hasStatusOk();
      assertThat(move(order, ADMIN_TOKEN, 3, "READY")).hasStatusOk();
      assertError(
          move(order, ADMIN_TOKEN, 4, "DELIVERING"),
          409,
          "INVALID_TRANSITION",
          "This order status transition is not allowed");
      MvcTestResult completed = move(order, ADMIN_TOKEN, 4, "COMPLETED");

      assertThat(JsonPath.<List<String>>read(body(completed), "$.item.events[*].toStatus"))
          .containsExactly("NEW", "CONFIRMED", "PREPARING", "READY", "COMPLETED");
      assertThat(orders.versionOf(order)).isEqualTo(5);
    }

    @Test
    void anOrderSentWithADriverIsDeliveredBeforeItIsCompleted() {
      UUID order =
          order().withDriver("+998935550011", "Chorsu, 12").status("READY").gathered().create();

      assertError(
          move(order, ADMIN_TOKEN, 1, "COMPLETED"),
          409,
          "INVALID_TRANSITION",
          "This order status transition is not allowed");
      assertThat(move(order, ADMIN_TOKEN, 1, "DELIVERING")).hasStatusOk();
      assertThat(move(order, ADMIN_TOKEN, 2, "COMPLETED")).hasStatusOk();
      assertThat(orders.statusOf(order)).isEqualTo("COMPLETED");
    }

    @ParameterizedTest
    @CsvSource({
      "NEW, PREPARING",
      "NEW, READY",
      "NEW, COMPLETED",
      "NEW, NEW",
      "NEW, PICKING",
      "NEW, ISSUED",
      "CONFIRMED, NEW",
      "CONFIRMED, CONFIRMED",
      "CONFIRMED, READY",
      "CONFIRMED, PICKING",
      "PREPARING, CONFIRMED",
      "PREPARING, COMPLETED",
      "READY, PREPARING",
      "READY, ISSUED",
      "DELIVERING, READY",
      "DELIVERING, DELIVERING",
      "PICKING, READY",
    })
    void noStepCanBeSkippedRepeatedOrTakenBack(String from, String to) {
      UUID order = order().status(from).gathered().create();

      assertError(
          move(order, ADMIN_TOKEN, 1, to),
          409,
          "INVALID_TRANSITION",
          "This order status transition is not allowed");
      assertNothingChanged(order, from);
    }

    @Test
    void anOrderIsNotReadyUntilEveryLineIsGathered() {
      UUID order = order().status("PREPARING").create();

      assertError(
          move(order, ADMIN_TOKEN, 1, "READY"),
          409,
          "ORDER_NOT_PREPARED",
          "Mark every item prepared and select its assembly source");
      assertNothingChanged(order, "PREPARING");
    }

    @ParameterizedTest
    @ValueSource(strings = {"NEW", "CONFIRMED", "PREPARING", "READY", "DELIVERING", "PICKING"})
    void anOpenOrderCanBeCancelledWithAReason(String from) {
      UUID order = order().status(from).create();

      MvcTestResult result =
          move(
              order,
              ADMIN_TOKEN,
              "{\"expectedVersion\":1,\"status\":\"CANCELLED\",\"reason\":\"  Mijoz rad etdi \"}");

      assertThat(result).hasStatusOk();
      assertThat(JsonPath.<String>read(body(result), "$.item.status")).isEqualTo("CANCELLED");
      assertThat(JsonPath.<String>read(body(result), "$.item.events[1].reason"))
          .isEqualTo("Mijoz rad etdi");
      assertThat(audit(order).getFirst()).containsEntry("reason", "Mijoz rad etdi");
    }

    @ParameterizedTest
    @ValueSource(strings = {"COMPLETED", "CANCELLED", "ISSUED"})
    void nothingMoreHappensToAClosedOrder(String status) {
      UUID order = order().status(status).create();

      assertError(
          move(order, ADMIN_TOKEN, 1, "CONFIRMED"), 409, "ORDER_TERMINAL", "The order is closed");
      assertError(
          move(
              order,
              ADMIN_TOKEN,
              "{\"expectedVersion\":1,\"status\":\"CANCELLED\",\"reason\":\"Xato\"}"),
          409,
          "ORDER_TERMINAL",
          "The order is closed");
      assertNothingChanged(order, status);
    }

    @Test
    void aChangeDecidedOnAnOlderVersionIsRefused() {
      UUID order = order().create();
      assertThat(move(order, ADMIN_TOKEN, 1, "CONFIRMED")).hasStatusOk();

      assertError(
          move(order, ADMIN_TOKEN, 1, "PREPARING"),
          409,
          "ORDER_STALE",
          "The order changed; refresh before editing");
      assertError(
          move(order, ADMIN_TOKEN, 3, "PREPARING"),
          409,
          "ORDER_STALE",
          "The order changed; refresh before editing");
      assertThat(orders.statusOf(order)).isEqualTo("CONFIRMED");
      assertThat(orders.versionOf(order)).isEqualTo(2);
    }

    @Test
    void anOlderVersionIsSaidBeforeAnythingElseAboutTheOrder() {
      UUID closed = order().status("COMPLETED").create();

      assertError(
          move(closed, ADMIN_TOKEN, 7, "CONFIRMED"),
          409,
          "ORDER_STALE",
          "The order changed; refresh before editing");
    }

    @Test
    void anOrderOfTheStockWorkflowIsNotMovedHere() {
      UUID order = order().ofTheStockWorkflow().create();

      assertError(
          move(order, ADMIN_TOKEN, 1, "CONFIRMED"),
          409,
          "STOCK_ACTIVATION_REQUIRED",
          "Inventory requires verified opening counts and explicit activation");
      assertNothingChanged(order, "NEW");
    }

    @Test
    void anOrderThatDoesNotExistIsNotFound() {
      assertError(
          move(UUID.randomUUID(), ADMIN_TOKEN, 1, "CONFIRMED"), 404, "NOT_FOUND", NOT_FOUND);
    }

    @Test
    void anEmployeeDoesNotMoveOrdersWhateverTheirRolesAllow() {
      employee("orders.read.all", "orders.update", "orders.pick", "orders.issue");
      UUID order = order().create();

      for (String status : List.of("CONFIRMED", "READY", "ISSUED")) {
        assertError(
            move(order, STAFF_TOKEN, 1, status),
            403,
            "FORBIDDEN",
            "Only the Head Administrator can perform this operation");
      }
      assertError(
          move(
              order,
              STAFF_TOKEN,
              "{\"expectedVersion\":1,\"status\":\"CANCELLED\",\"reason\":\"Xato\"}"),
          403,
          "FORBIDDEN",
          "Only the Head Administrator can perform this operation");
      assertNothingChanged(order, "NEW");
    }

    @Test
    void anEmployeeWhoseRolesDoNotAllowTheChangeIsToldSoFirst() {
      employee("orders.read.all", "orders.pick");
      UUID order = order().create();

      assertError(move(order, STAFF_TOKEN, 1, "CONFIRMED"), 403, "FORBIDDEN", FORBIDDEN);
      assertError(move(order, STAFF_TOKEN, 1, "ISSUED"), 403, "FORBIDDEN", FORBIDDEN);
      assertError(
          move(UUID.randomUUID(), STAFF_TOKEN, 1, "CONFIRMED"), 403, "FORBIDDEN", FORBIDDEN);
      // What they are allowed is refused for the other reason, and only for an order that exists.
      assertError(
          move(order, STAFF_TOKEN, 1, "READY"),
          403,
          "FORBIDDEN",
          "Only the Head Administrator can perform this operation");
      assertError(move(UUID.randomUUID(), STAFF_TOKEN, 1, "READY"), 404, "NOT_FOUND", NOT_FOUND);
    }

    @Test
    void anEmployeeLearnsNothingAboutAnOrderTheyMayNotSee() {
      employee("orders.read.own", "orders.update");
      UUID other = order().create();

      assertError(move(other, STAFF_TOKEN, 1, "CONFIRMED"), 404, "NOT_FOUND", NOT_FOUND);
    }

    @Test
    void anEmployeeWhoMayNotSeeOrdersMayNotChangeThemEither() {
      employee("orders.update");
      UUID order = order().create();

      assertError(move(order, STAFF_TOKEN, 1, "CONFIRMED"), 403, "FORBIDDEN", FORBIDDEN);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "{}",
          "{\"status\":\"CONFIRMED\"}",
          "{\"expectedVersion\":1}",
          "{\"expectedVersion\":0,\"status\":\"CONFIRMED\"}",
          "{\"expectedVersion\":\"1\",\"status\":\"CONFIRMED\"}",
          "{\"expectedVersion\":1.5,\"status\":\"CONFIRMED\"}",
          "{\"expectedVersion\":2147483648,\"status\":\"CONFIRMED\"}",
          "{\"expectedVersion\":1,\"status\":\"confirmed\"}",
          "{\"expectedVersion\":1,\"status\":\"SHIPPED\"}",
          "{\"expectedVersion\":1,\"status\":null}",
          "{\"expectedVersion\":1,\"status\":\"CONFIRMED\",\"note\":\"x\"}",
          "{\"expectedVersion\":1,\"status\":\"CONFIRMED\",\"allocations\":[]}",
          "{\"expectedVersion\":1,\"status\":\"CONFIRMED\",\"reason\":\"   \"}",
          "{\"expectedVersion\":1,\"status\":\"CONFIRMED\",\"reason\":null}",
          "{\"expectedVersion\":1,\"status\":\"CONFIRMED\",\"reason\":7}",
          "{\"expectedVersion\":1,\"status\":\"CONFIRMED\",\"reason\":\"bir\\nikki\"}",
          "{\"expectedVersion\":1,\"status\":\"CANCELLED\"}",
          "{\"expectedVersion\":1,\"status\":\"CANCELLED\",\"reason\":\" \"}",
        })
    void aChangeThatIsNotSpelledOutExactlyIsRefused(String body) {
      UUID order = order().create();

      assertError(move(order, ADMIN_TOKEN, body), 400, "INVALID_REQUEST", INVALID);
      assertNothingChanged(order, "NEW");
    }

    @Test
    void aReasonHasItsLimit() {
      UUID order = order().create();
      String body = "{\"expectedVersion\":%d,\"status\":\"%s\",\"reason\":\"%s\"}";

      assertError(
          move(order, ADMIN_TOKEN, body.formatted(1, "CONFIRMED", "x".repeat(2001))),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(
              move(
                  order, ADMIN_TOKEN, body.formatted(1, "CONFIRMED", " " + "x".repeat(2000) + " ")))
          .hasStatusOk();
    }

    @Test
    void theOrderIsNamedByAWholeIdAndNothingElse() {
      UUID order = order().create();
      String body = "{\"expectedVersion\":1,\"status\":\"CONFIRMED\"}";

      assertError(
          change(ORDERS + "/7/transitions", ADMIN_TOKEN, body), 400, "INVALID_REQUEST", INVALID);
      assertError(
          change(ORDERS + "/" + order + "/transitions?force=1", ADMIN_TOKEN, body),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertNothingChanged(order, "NEW");
    }

    @Test
    void aChangeMustComeFromTheShopsOwnPagesWithTheSessionsToken() {
      UUID order = order().create();
      String body = "{\"expectedVersion\":1,\"status\":\"CONFIRMED\"}";
      String path = ORDERS + "/" + order + "/transitions";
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

    private void assertNothingChanged(UUID order, String status) {
      assertThat(orders.statusOf(order)).isEqualTo(status);
      assertThat(orders.versionOf(order)).isEqualTo(1);
      assertThat(audit(order)).isEmpty();
      assertThat(
              jdbc.sql(
                      "SELECT count(*) FROM order_events WHERE order_id = ? AND action <> 'ORDER_CREATED'")
                  .param(order)
                  .query(Integer.class)
                  .single())
          .isZero();
    }
  }

  /** A new order of two boxes of chocolate, placed by a guest for pickup at the shop. */
  private OrderFixture.Row order() {
    return order(2);
  }

  private OrderFixture.Row order(int boxes) {
    return orders.order().line(chocolate, "CH-001", "BOX", boxes, 190_000);
  }

  /** An employee signed in with {@link #STAFF_TOKEN}, holding one role with these permissions. */
  private UUID employee(String... permissions) {
    UUID employee = staff.employee("dilnoza.kassa", "Dilnoza");
    staffUser = staff.userOf(employee);
    String[] known =
        java.util.Arrays.stream(permissions)
            .filter(code -> !code.endsWith(".typo"))
            .toArray(String[]::new);
    staff.assign(employee, staff.role("Smena", true, known), admin);
    staff.session(staffUser, STAFF_TOKEN);
    identity.sync();
    return employee;
  }

  private void owe(UUID customer, long amountUzs) {
    jdbc.sql(
            """
            INSERT INTO customer_ledger (operation_id, customer_id, kind, amount_uzs, actor_id,
              reason, sequence)
            VALUES (?, ?, 'ADJUSTMENT', ?, ?, 'Sinov',
              (SELECT coalesce(max(sequence), 0) + 1 FROM customer_ledger))
            """)
        .params(UUID.randomUUID(), customer, amountUzs, admin)
        .update();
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

  private List<String> ids(MvcTestResult result) {
    assertThat(result).hasStatusOk();
    return JsonPath.read(body(result), "$.items[*].id");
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

  private MvcTestResult move(UUID order, String token, int expectedVersion, String status) {
    return move(
        order,
        token,
        "{\"expectedVersion\":%d,\"status\":\"%s\"}".formatted(expectedVersion, status));
  }

  private MvcTestResult move(UUID order, String token, String body) {
    return change(ORDERS + "/" + order + "/transitions", token, body);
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

  private static Map.Entry<String, Object> nothing(String key) {
    return new java.util.AbstractMap.SimpleEntry<>(key, null);
  }

  private static String body(MvcTestResult result) {
    try {
      return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    } catch (java.io.UnsupportedEncodingException impossible) {
      throw new IllegalStateException(impossible);
    }
  }
}
