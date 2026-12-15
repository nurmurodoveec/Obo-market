package uz.obo.platform.ordering;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;
import static uz.obo.platform.testing.ApiResults.body;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;
import uz.obo.platform.testing.MovableClock;
import uz.obo.platform.testing.PaymentQrFixture;

/** A customer's own orders, end to end against PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(MovableClock.Configuration.class)
class AccountOrdersApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String OTHER_SESSION = "o".repeat(43);
  private static final String BASE = "/api/account/orders";
  private static final String STORE_PICKUP =
      "{\"deliveryMethod\":\"STORE\",\"contactName\":\"Aziz\",\"contactPhone\":null,"
          + "\"carNumber\":null,\"deliveryAddress\":null,\"deliveryDetails\":null,\"note\":null}";
  private static final String BY_DRIVER =
      "{\"deliveryMethod\":\"DRIVER\",\"contactName\":\"Dilnoza\",\"contactPhone\":\"93 555 00 11\","
          + "\"carNumber\":null,\"deliveryAddress\":\"Chorsu, 12\",\"deliveryDetails\":null,"
          + "\"note\":\"Qo'ng'iroq qiling\",\"requestedAt\":\"2027-01-05T09:30:00Z\"}";

  @DynamicPropertySource
  static void installation(DynamicPropertyRegistry registry) {
    registry.add("OBO_PAYMENT_QR_APPROVED_SHA256", () -> PaymentQrFixture.SHA256);
    registry.add("OBO_MEDIA_LOCAL_ROOT", PaymentQrFixture.MEDIA::toString);
  }

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired MovableClock clock;

  CatalogFixture catalog;
  IdentityFixture identity;
  UUID chocolate;
  UUID wafers;
  UUID customerUser;
  UUID otherUser;
  UUID admin;

  @BeforeEach
  void setUp() {
    clock.reset();
    catalog = new CatalogFixture(jdbc);
    identity = new IdentityFixture(jdbc, entityManager);
    UUID category = catalog.category("Шоколад", 10);
    chocolate = catalog.typeA("CH-001", category).names("Шоколад", "Shokolad").create();
    wafers = catalog.typeB("WF-001", category).names("Вафли", "Vafli").create();
    customerUser = identity.customer("+998901234567", "Aziz Karimov");
    identity.liveSession(customerUser);
    otherUser = identity.customer("+998911111111", "Boshqa mijoz");
    identity.session(otherUser, OTHER_SESSION, Duration.ofHours(1), Duration.ZERO);
    admin = identity.admin("owner");
    identity.sync();
  }

  @Nested
  class TheList {

    @Test
    void showsACustomerTheirOwnOrdersNewestFirst() {
      String first = order(IdentityFixture.SESSION_TOKEN, item(chocolate, "BOX", 1), STORE_PICKUP);
      clock.advance(Duration.ofSeconds(1));
      String second = order(IdentityFixture.SESSION_TOKEN, item(wafers, "BOX", 2), BY_DRIVER);
      clock.advance(Duration.ofSeconds(1));
      order(OTHER_SESSION, item(chocolate, "BOX", 5), STORE_PICKUP);
      UUID byStaff = orderRow(customerUser, "ADMIN", "NEW");

      MvcTestResult result = get(BASE, IdentityFixture.SESSION_TOKEN);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      String json = body(result);
      assertThat(JsonPath.<List<String>>read(json, "$.items[*].id"))
          .containsExactly(byStaff.toString(), second, first);
      assertThat(JsonPath.<Map<String, Object>>read(json, "$.items[1]"))
          .containsOnlyKeys(
              "id",
              "number",
              "totalUzs",
              "currency",
              "deliveryMethod",
              "status",
              "createdAt",
              "origin")
          .containsEntry("number", "OBO-" + second.replace("-", "").toUpperCase())
          .containsEntry("totalUzs", "32000")
          .containsEntry("currency", "UZS")
          .containsEntry("deliveryMethod", "DRIVER")
          .containsEntry("status", "NEW")
          .containsEntry("origin", "CUSTOMER");
      assertThat((String) JsonPath.read(json, "$.items[0].origin")).isEqualTo("ADMIN");
      assertThat(JsonPath.<Map<String, Object>>read(json, "$.pagination"))
          .containsOnly(
              Map.entry("page", 1),
              Map.entry("limit", 24),
              Map.entry("total", 3),
              Map.entry("totalPages", 1));
    }

    @Test
    void isReadAPageAtATime() {
      String first = order(IdentityFixture.SESSION_TOKEN, item(chocolate, "BOX", 1), STORE_PICKUP);
      clock.advance(Duration.ofSeconds(1));
      String second = order(IdentityFixture.SESSION_TOKEN, item(chocolate, "BOX", 2), STORE_PICKUP);
      clock.advance(Duration.ofSeconds(1));
      String third = order(IdentityFixture.SESSION_TOKEN, item(chocolate, "BOX", 3), STORE_PICKUP);

      String pageOne = body(get(BASE + "?limit=2", IdentityFixture.SESSION_TOKEN));
      String pageTwo = body(get(BASE + "?limit=2&page=2", IdentityFixture.SESSION_TOKEN));
      String beyond = body(get(BASE + "?limit=2&page=3", IdentityFixture.SESSION_TOKEN));

      assertThat(JsonPath.<List<String>>read(pageOne, "$.items[*].id"))
          .containsExactly(third, second);
      assertThat(JsonPath.<List<String>>read(pageTwo, "$.items[*].id")).containsExactly(first);
      assertThat(JsonPath.<List<String>>read(beyond, "$.items[*].id")).isEmpty();
      assertThat(JsonPath.<Map<String, Object>>read(pageTwo, "$.pagination"))
          .containsOnly(
              Map.entry("page", 2),
              Map.entry("limit", 2),
              Map.entry("total", 3),
              Map.entry("totalPages", 2));
    }

    @Test
    void isEmptyForACustomerWhoHasNotOrdered() {
      order(OTHER_SESSION, item(chocolate, "BOX", 1), STORE_PICKUP);

      String json = body(get(BASE, IdentityFixture.SESSION_TOKEN));

      assertThat(JsonPath.<List<Object>>read(json, "$.items")).isEmpty();
      assertThat((Integer) JsonPath.read(json, "$.pagination.total")).isZero();
      assertThat((Integer) JsonPath.read(json, "$.pagination.totalPages")).isZero();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {"?page=0", "?limit=101", "?limit=0", "?page=x", "?sort=total", "?page=1&page=2"})
    void refusesParametersItDoesNotKnow(String query) {
      assertError(
          get(BASE + query, IdentityFixture.SESSION_TOKEN),
          400,
          "INVALID_REQUEST",
          "The checkout request is invalid");
    }

    @Test
    void isForSignedInCustomersOnly() {
      identity.session(
          identity.employee("aziz.ombor", "Aziz"),
          "e".repeat(43),
          Duration.ofHours(1),
          Duration.ZERO);

      assertError(
          mvc.get().uri(BASE).exchange(), 401, "UNAUTHENTICATED", "Authentication is required");
      assertError(get(BASE, "e".repeat(43)), 403, "FORBIDDEN", "Access is forbidden");
    }
  }

  @Nested
  class AnOrder {

    @Test
    void isShownAsItWasAgreedWhateverTheCatalogSaysToday() {
      String id =
          order(
              IdentityFixture.SESSION_TOKEN,
              item(wafers, "PIECE", 5) + "," + item(chocolate, "BOX", 2),
              BY_DRIVER);
      jdbc.sql("UPDATE product_prices SET price_uzs = price_uzs + 7000").update();
      jdbc.sql("UPDATE products SET name_ru = 'Новое имя', pieces_per_box = 10 WHERE id = ?")
          .param(wafers)
          .update();
      identity.sync();

      MvcTestResult result = get(BASE + "/" + id, IdentityFixture.SESSION_TOKEN);

      assertThat(result).hasStatusOk();
      String json = body(result);
      assertThat(JsonPath.<Map<String, Object>>read(json, "$")).containsOnlyKeys("item");
      assertThat(JsonPath.<Map<String, Object>>read(json, "$.item"))
          .containsOnlyKeys(
              "id",
              "number",
              "totalUzs",
              "currency",
              "deliveryMethod",
              "status",
              "createdAt",
              "origin",
              "currentRevision",
              "inventoryWorkflow",
              "fulfillment",
              "items")
          .containsEntry("id", id)
          .containsEntry("totalUzs", "381335")
          .containsEntry("deliveryMethod", "DRIVER")
          .containsEntry("status", "NEW")
          .containsEntry("origin", "CUSTOMER")
          .containsEntry("currentRevision", 1)
          .containsEntry("inventoryWorkflow", "LEGACY");
      assertThat(JsonPath.<Map<String, Object>>read(json, "$.item.fulfillment"))
          .containsOnlyKeys(
              "deliveryMethod",
              "contactName",
              "contactPhone",
              "carNumber",
              "deliveryAddress",
              "deliveryDetails",
              "note",
              "requestedAt")
          .containsEntry("deliveryMethod", "DRIVER")
          .containsEntry("contactName", "Dilnoza")
          .containsEntry("contactPhone", "+998935550011")
          .containsEntry("deliveryAddress", "Chorsu, 12")
          .containsEntry("note", "Qo'ng'iroq qiling")
          .containsEntry("requestedAt", "2027-01-05T09:30:00.000Z")
          .containsEntry("carNumber", null)
          .containsEntry("deliveryDetails", null);
      assertThat(JsonPath.<List<String>>read(json, "$.item.items[*].sku")).hasSize(2);
      assertThat(JsonPath.<List<Map<String, Object>>>read(json, "$.item.items[?(@.sku=='WF-001')]"))
          .singleElement()
          .satisfies(line ->
              assertThat(line)
                  .containsOnlyKeys(
                      "productId",
                      "sku",
                      "nameRu",
                      "nameUz",
                      "packType",
                      "piecesPerBox",
                      "blocksPerBox",
                      "piecesPerBlock",
                      "unit",
                      "quantity",
                      "unitPriceUzs",
                      "lineTotalUzs",
                      "fulfilledQuantity",
                      "fulfillmentSource")
                  .containsEntry("productId", wafers.toString())
                  .containsEntry("nameRu", "Вафли")
                  .containsEntry("nameUz", "Vafli")
                  .containsEntry("packType", "B")
                  .containsEntry("piecesPerBox", 60)
                  .containsEntry("blocksPerBox", null)
                  .containsEntry("unit", "PIECE")
                  .containsEntry("quantity", 5)
                  .containsEntry("unitPriceUzs", "267")
                  .containsEntry("lineTotalUzs", "1335")
                  .containsEntry("fulfilledQuantity", 0)
                  .containsEntry("fulfillmentSource", null));
    }

    @Test
    void showsTheLinesOfItsCurrentRevisionAfterStaffCorrectedIt() {
      String id = order(IdentityFixture.SESSION_TOKEN, item(chocolate, "BOX", 2), STORE_PICKUP);
      jdbc.sql(
              """
              INSERT INTO order_revisions (order_id, revision, total_uzs, actor_id, reason)
              VALUES (?::uuid, 2, 190000, ?, 'One box was damaged')
              """)
          .params(id, admin)
          .update();
      jdbc.sql(
              """
              INSERT INTO order_items (order_id, revision, position, product_id, sku_snapshot,
                name_ru_snapshot, name_uz_snapshot, name_en_snapshot, pack_type_snapshot,
                pieces_per_box_snapshot, blocks_per_box_snapshot, pieces_per_block_snapshot, unit,
                quantity, unit_price_uzs, line_total_uzs, fulfilled_quantity, fulfillment_source)
              VALUES (?::uuid, 2, 1, ?, 'CH-001', 'Шоколад', 'Shokolad', 'Chocolate', 'A', 720, 12,
                60, 'BOX', 1, 190000, 190000, 1, 'WAREHOUSE')
              """)
          .params(id, chocolate)
          .update();
      jdbc.sql("UPDATE orders SET current_revision = 2, total_uzs = 190000 WHERE id = ?::uuid")
          .param(id)
          .update();

      String json = body(get(BASE + "/" + id, IdentityFixture.SESSION_TOKEN));

      assertThat((Integer) JsonPath.read(json, "$.item.currentRevision")).isEqualTo(2);
      assertThat((String) JsonPath.read(json, "$.item.totalUzs")).isEqualTo("190000");
      assertThat(JsonPath.<List<Map<String, Object>>>read(json, "$.item.items"))
          .singleElement()
          .satisfies(line ->
              assertThat(line)
                  .containsEntry("quantity", 1)
                  .containsEntry("nameEn", "Chocolate")
                  .containsEntry("fulfilledQuantity", 1)
                  .containsEntry("fulfillmentSource", "WAREHOUSE")
                  .doesNotContainKeys("nameUzc", "variant", "variantId"));
    }

    @Test
    void belongsToItsCustomerAlone() {
      String id = order(IdentityFixture.SESSION_TOKEN, item(chocolate, "BOX", 1), STORE_PICKUP);

      assertThat(get(BASE + "/" + id, IdentityFixture.SESSION_TOKEN)).hasStatusOk();
      assertError(
          get(BASE + "/" + id, OTHER_SESSION), 404, "NOT_FOUND", "The resource was not found");
      assertError(
          get(BASE + "/" + UUID.randomUUID(), IdentityFixture.SESSION_TOKEN),
          404,
          "NOT_FOUND",
          "The resource was not found");
      assertError(
          get(BASE + "/not-a-uuid", IdentityFixture.SESSION_TOKEN),
          400,
          "INVALID_REQUEST",
          "The checkout request is invalid");
      assertError(
          get(BASE + "/" + id + "?expand=1", IdentityFixture.SESSION_TOKEN),
          400,
          "INVALID_REQUEST",
          "The checkout request is invalid");
      assertError(
          mvc.get().uri(BASE + "/" + id).exchange(),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
    }

    @Test
    void thatLostItsLinesIsReportedAsBrokenNotShownEmpty() {
      UUID broken = orderRow(customerUser, "CUSTOMER", "NEW");

      assertError(
          get(BASE + "/" + broken, IdentityFixture.SESSION_TOKEN),
          500,
          "ORDER_INTEGRITY",
          "The order could not be loaded");
    }
  }

  @Nested
  class ThePaymentQrOfAnOrder {

    @Test
    void isOfferedWithItsImageWhileTheShopsApprovedQrIsOn() {
      String id = order(IdentityFixture.SESSION_TOKEN, item(chocolate, "BOX", 1), STORE_PICKUP);
      UUID asset = PaymentQrFixture.activate(jdbc, admin);

      MvcTestResult info = get(BASE + "/" + id + "/payment-qr", IdentityFixture.SESSION_TOKEN);
      MvcTestResult shown =
          get(BASE + "/" + id + "/payment-qr/image/" + asset, IdentityFixture.SESSION_TOKEN);
      MvcTestResult saved =
          get(BASE + "/" + id + "/payment-qr/download/" + asset, IdentityFixture.SESSION_TOKEN);

      assertThat(JsonPath.<Map<String, Object>>read(body(info), "$"))
          .containsOnlyKeys("available", "asset")
          .containsEntry("available", true);
      assertThat(JsonPath.<Map<String, Object>>read(body(info), "$.asset"))
          .containsOnlyKeys("id", "sha256", "sizeBytes", "width", "height", "createdAt")
          .containsEntry("id", asset.toString())
          .containsEntry("sha256", PaymentQrFixture.SHA256);
      assertThat(shown)
          .hasStatusOk()
          .hasHeader("Content-Type", "image/png")
          .hasHeader("Cache-Control", "no-store")
          .hasHeader("ETag", "\"" + PaymentQrFixture.SHA256 + "\"")
          .hasHeader("Content-Disposition", "inline; filename=\"obo-payment-qr.png\"");
      assertThat(shown.getResponse().getContentAsByteArray()).isEqualTo(PaymentQrFixture.IMAGE);
      assertThat(saved)
          .hasStatusOk()
          .hasHeader("Content-Disposition", "attachment; filename=\"obo-payment-qr.png\"");
    }

    @Test
    void saysWhyWhenItCannotBeShown() {
      String id = order(IdentityFixture.SESSION_TOKEN, item(chocolate, "BOX", 1), STORE_PICKUP);
      String path = BASE + "/" + id + "/payment-qr";

      assertThat(
              JsonPath.<Map<String, Object>>read(
                  body(get(path, IdentityFixture.SESSION_TOKEN)), "$"))
          .containsOnly(Map.entry("available", false), Map.entry("reason", "NOT_CONFIGURED"));

      UUID unapproved =
          PaymentQrFixture.record(
              jdbc, admin, UUID.randomUUID() + ".png", "b".repeat(64), 10, true);
      assertThat(
              JsonPath.<Map<String, Object>>read(
                  body(get(path, IdentityFixture.SESSION_TOKEN)), "$"))
          .containsOnly(Map.entry("available", false), Map.entry("reason", "UNVERIFIED"));
      assertError(
          get(path + "/image/" + unapproved, IdentityFixture.SESSION_TOKEN),
          404,
          "PAYMENT_QR_UNAVAILABLE",
          "The payment QR is not available");

      UUID approved = PaymentQrFixture.activate(jdbc, admin);
      jdbc.sql("UPDATE payment_qr_configuration SET enabled = false").update();
      assertThat(
              JsonPath.<Map<String, Object>>read(
                  body(get(path, IdentityFixture.SESSION_TOKEN)), "$"))
          .containsOnly(Map.entry("available", false), Map.entry("reason", "DISABLED"));
      assertError(
          get(path + "/image/" + approved, IdentityFixture.SESSION_TOKEN),
          404,
          "PAYMENT_QR_UNAVAILABLE",
          "The payment QR is not available");
    }

    @Test
    void isOnlyForAnOrderTheCustomerPlacedThemselvesThatIsNotCancelled() {
      String own = order(IdentityFixture.SESSION_TOKEN, item(chocolate, "BOX", 1), STORE_PICKUP);
      UUID asset = PaymentQrFixture.activate(jdbc, admin);
      UUID byStaff = orderRow(customerUser, "ADMIN", "NEW");
      UUID cancelled = orderRow(customerUser, "CUSTOMER", "CANCELLED");

      assertThat(get(BASE + "/" + own + "/payment-qr", IdentityFixture.SESSION_TOKEN))
          .hasStatusOk();
      for (String path :
          List.of(
              BASE + "/" + byStaff + "/payment-qr",
              BASE + "/" + cancelled + "/payment-qr",
              BASE + "/" + cancelled + "/payment-qr/image/" + asset,
              BASE + "/" + UUID.randomUUID() + "/payment-qr")) {
        assertError(
            get(path, IdentityFixture.SESSION_TOKEN), 404, "NOT_FOUND", "The order was not found");
      }
      assertError(
          get(BASE + "/" + own + "/payment-qr", OTHER_SESSION),
          404,
          "NOT_FOUND",
          "The order was not found");
      assertError(
          get(BASE + "/" + own + "/payment-qr/image/" + asset, OTHER_SESSION),
          404,
          "NOT_FOUND",
          "The order was not found");
      assertError(
          get(
              BASE + "/" + own + "/payment-qr/image/" + UUID.randomUUID(),
              IdentityFixture.SESSION_TOKEN),
          404,
          "PAYMENT_QR_UNAVAILABLE",
          "The payment QR is not available");
      assertError(
          get(BASE + "/not-a-uuid/payment-qr", IdentityFixture.SESSION_TOKEN),
          400,
          "INVALID_REQUEST",
          "The payment QR request is invalid");
      assertError(
          get(BASE + "/" + own + "/payment-qr/image/nope", IdentityFixture.SESSION_TOKEN),
          400,
          "INVALID_REQUEST",
          "The payment QR request is invalid");
    }
  }

  /** Real responses checked against the published contract, api/openapi/ordering.yaml. */
  @Test
  void answersMatchThePublishedContract() {
    ResultMatcher matchesContract =
        openApi().isValid(Path.of("..", "api", "openapi", "ordering.yaml").toUri().toString());
    String id = order(IdentityFixture.SESSION_TOKEN, item(chocolate, "BOX", 2), BY_DRIVER);
    String qr = BASE + "/" + id + "/payment-qr";

    assertThat(get(qr, IdentityFixture.SESSION_TOKEN)).hasStatusOk().matches(matchesContract);
    UUID asset = PaymentQrFixture.activate(jdbc, admin);
    for (String path :
        List.of(
            BASE,
            BASE + "?page=2&limit=1",
            BASE + "/" + id,
            qr,
            qr + "/image/" + asset,
            qr + "/download/" + asset)) {
      assertThat(get(path, IdentityFixture.SESSION_TOKEN)).hasStatusOk().matches(matchesContract);
    }
    assertThat(get(BASE + "/" + UUID.randomUUID(), IdentityFixture.SESSION_TOKEN))
        .hasStatus(404)
        .matches(matchesContract);
    assertThat(get(BASE + "?limit=101", IdentityFixture.SESSION_TOKEN))
        .hasStatus(400)
        .matches(matchesContract);
    assertThat(mvc.get().uri(BASE).exchange()).hasStatus(401).matches(matchesContract);
  }

  /** Places an order through the API as the customer signed in with this session. */
  private String order(String sessionToken, String itemsJson, String fulfillment) {
    Cookie session = new Cookie(SESSION_COOKIE, sessionToken);
    MvcTestResult quote =
        mvc.post()
            .uri("/api/orders/quote")
            .header("Origin", ORIGIN)
            .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
            .cookie(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"items\":[%s],\"fulfillment\":%s}".formatted(itemsJson, fulfillment))
            .exchange();
    identity.sync();
    MvcTestResult submitted =
        mvc.post()
            .uri("/api/orders")
            .header("Origin", ORIGIN)
            .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
            .cookie(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"quoteToken\":\"%s\",\"requestKey\":\"%s\"}"
                    .formatted(
                        JsonPath.<String>read(body(quote), "$.quoteToken"), UUID.randomUUID()))
            .exchange();
    identity.sync();
    assertThat(submitted).hasStatus(201);
    return JsonPath.read(body(submitted), "$.order.id");
  }

  /**
   * An order row written directly, with no lines: placed by the customer or, for them, by the
   * administrator.
   */
  private UUID orderRow(UUID user, String origin, String status) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO orders (id, number, public_token_hash, origin, customer_id, created_by_id,
              contact_name, delivery_method, total_uzs, status, created_at)
            VALUES (?, ?, ?, ?::"OrderOrigin", ?, ?, 'Aziz', 'STORE', 1000, ?::"OrderStatus",
              now() + interval '1 hour')
            """)
        .params(
            id,
            "OBO-" + id.toString().replace("-", "").toUpperCase(),
            UUID.randomUUID().toString().replace("-", "").repeat(2),
            origin,
            identity.customerId(user),
            origin.equals("ADMIN") ? admin : user,
            status)
        .update();
    return id;
  }

  private MvcTestResult get(String path, String sessionToken) {
    MvcTestResult result =
        mvc.get().uri(path).cookie(new Cookie(SESSION_COOKIE, sessionToken)).exchange();
    identity.sync();
    return result;
  }

  private static String item(UUID product, String unit, int quantity) {
    return "{\"productId\":\"%s\",\"unit\":\"%s\",\"quantity\":%d}"
        .formatted(product, unit, quantity);
  }
}
