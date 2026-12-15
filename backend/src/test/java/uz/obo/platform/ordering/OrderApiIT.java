package uz.obo.platform.ordering;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;
import static uz.obo.platform.testing.ApiResults.body;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;
import uz.obo.platform.testing.MovableClock;

/** Placing orders, end to end against PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(MovableClock.Configuration.class)
// Set the way an installation sets it, so the test also proves the setting is wired up.
@TestPropertySource(properties = "OBO_PAYMENT_QR_APPROVED_SHA256=" + OrderApiIT.APPROVED_QR)
class OrderApiIT {

  static final String APPROVED_QR =
      "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String GUEST_COOKIE = "__Host-obo_checkout";
  private static final String STORE_PICKUP =
      "{\"deliveryMethod\":\"STORE\",\"contactName\":\" Aziz \",\"contactPhone\":\"90 123 45 67\","
          + "\"carNumber\":null,\"deliveryAddress\":null,\"deliveryDetails\":null,\"note\":\"\"}";
  private static final String BY_DRIVER =
      "{\"deliveryMethod\":\"DRIVER\",\"contactName\":\"Dilnoza\",\"contactPhone\":\"+998935550011\","
          + "\"carNumber\":\"ignored\",\"deliveryAddress\":\" Chorsu, 12 \",\"deliveryDetails\":null,"
          + "\"note\":\"Qo'ng'iroq qiling\",\"requestedAt\":\"2027-01-05T09:30:00.000Z\"}";

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired MovableClock clock;

  CatalogFixture catalog;
  IdentityFixture identity;
  UUID typeA;
  UUID typeB;
  Buyer guest;
  Buyer customer;
  UUID customerUser;

  /** What a request is sent with: a cookie and the CSRF token that belongs to it. */
  record Buyer(String cookieName, String cookieValue, String csrf) {}

  @BeforeEach
  void setUp() {
    clock.reset();
    catalog = new CatalogFixture(jdbc);
    identity = new IdentityFixture(jdbc, entityManager);
    UUID category = catalog.category("Шоколад", 10);
    typeA =
        catalog
            .typeA("CH-001", category)
            .names("Шоколад", "Shokolad")
            .wholesale(180_000, 15_000L)
            .create();
    typeB = catalog.typeB("WF-001", category).names("Вафли", "Vafli").create();
    guest = newGuest();
    customerUser = identity.customer("+998901234567", "Ulgurji mijoz");
    identity.approveWholesale(customerUser);
    identity.liveSession(customerUser);
    customer = new Buyer(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN, IdentityFixture.CSRF_TOKEN);
    identity.sync();
  }

  @Nested
  class PlacingAnOrder {

    @Test
    void aGuestsQuoteBecomesAnOrderExactlyAsQuoted() {
      String token =
          quoteToken(guest, items(item(typeB, "PIECE", 5), item(typeA, "BOX", 2)), BY_DRIVER);
      String key = UUID.randomUUID().toString();

      MvcTestResult result = submit(guest, token, key);

      assertThat(result).hasStatus(201).hasHeader("Cache-Control", "no-store");
      String json = body(result);
      assertThat((String) JsonPath.read(json, "$.outcome")).isEqualTo("ORDER");
      String id = JsonPath.read(json, "$.order.id");
      assertThat(JsonPath.<Map<String, Object>>read(json, "$.order"))
          .containsOnlyKeys(
              "id",
              "number",
              "currency",
              "totalUzs",
              "deliveryMethod",
              "status",
              "createdAt",
              "publicToken")
          .containsEntry("number", "OBO-" + id.replace("-", "").toUpperCase())
          .containsEntry("currency", "UZS")
          .containsEntry("totalUzs", "381335")
          .containsEntry("deliveryMethod", "DRIVER")
          .containsEntry("status", "NEW");
      assertThat((String) JsonPath.read(json, "$.order.createdAt"))
          .matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{3}Z");
      String publicToken = JsonPath.read(json, "$.order.publicToken");
      assertThat(publicToken).matches("[A-Za-z0-9_-]{43}");

      assertThat(
              jdbc.sql(
                      """
                      SELECT origin::text AS origin, customer_id, created_by_id, contact_name,
                        contact_phone, delivery_method::text AS delivery_method, car_number,
                        delivery_address, delivery_details, note, status::text AS status,
                        current_revision, total_uzs, inventory_workflow, public_token_hash,
                        checkout_quote_hash, to_char(requested_at AT TIME ZONE 'UTC',
                          'YYYY-MM-DD"T"HH24:MI') AS requested_at
                      FROM orders WHERE id = ?::uuid
                      """)
                  .param(id)
                  .query()
                  .singleRow())
          .containsEntry("origin", "GUEST")
          .containsEntry("customer_id", null)
          .containsEntry("created_by_id", null)
          .containsEntry("contact_name", "Dilnoza")
          .containsEntry("contact_phone", "+998935550011")
          .containsEntry("delivery_method", "DRIVER")
          .containsEntry("car_number", null)
          .containsEntry("delivery_address", "Chorsu, 12")
          .containsEntry("delivery_details", null)
          .containsEntry("note", "Qo'ng'iroq qiling")
          .containsEntry("status", "NEW")
          .containsEntry("current_revision", 1)
          .containsEntry("total_uzs", 381_335L)
          .containsEntry("inventory_workflow", "LEGACY")
          .containsEntry("public_token_hash", Tokens.sha256(publicToken))
          .containsEntry("checkout_quote_hash", Tokens.sha256(token))
          .containsEntry("requested_at", "2027-01-05T09:30");
      List<Map<String, Object>> lines =
          jdbc.sql(
                  """
                  SELECT position, sku_snapshot, name_ru_snapshot, name_uz_snapshot,
                    pack_type_snapshot::text AS pack_type, pieces_per_box_snapshot,
                    blocks_per_box_snapshot, pieces_per_block_snapshot, unit::text AS unit,
                    quantity, unit_price_uzs, line_total_uzs, fulfilled_quantity, revision
                  FROM order_items WHERE order_id = ?::uuid ORDER BY position
                  """)
              .param(id)
              .query()
              .listOfRows();
      assertThat(lines).hasSize(2);
      assertThat(lines)
          .filteredOn(line -> line.get("sku_snapshot").equals("WF-001"))
          .singleElement()
          .satisfies(line ->
              assertThat(line)
                  .containsEntry("name_ru_snapshot", "Вафли")
                  .containsEntry("name_uz_snapshot", "Vafli")
                  .containsEntry("pack_type", "B")
                  .containsEntry("pieces_per_box_snapshot", 60)
                  .containsEntry("blocks_per_box_snapshot", null)
                  .containsEntry("unit", "PIECE")
                  .containsEntry("quantity", 5)
                  .containsEntry("unit_price_uzs", 267L)
                  .containsEntry("line_total_uzs", 1_335L)
                  .containsEntry("fulfilled_quantity", 0)
                  .containsEntry("revision", 1));
      assertThat(lines.stream().map(line -> line.get("position"))).containsExactly(1, 2);
      assertThat(
              jdbc.sql(
                      """
                      SELECT r.total_uzs, r.actor_id, e.action, e.to_status::text AS to_status,
                        o.payload::text AS payload, o.status::text AS outbox_status, o.event_key
                      FROM order_revisions r
                      JOIN order_events e ON e.order_id = r.order_id
                      JOIN notification_outbox o ON o.event_id = e.id
                      WHERE r.order_id = ?::uuid
                      """)
                  .param(id)
                  .query()
                  .singleRow())
          .containsEntry("total_uzs", 381_335L)
          .containsEntry("actor_id", null)
          .containsEntry("action", "ORDER_CREATED")
          .containsEntry("to_status", "NEW")
          .containsEntry("outbox_status", "PENDING")
          .containsEntry("event_key", "order:" + id + ":created:v1")
          .satisfies(row ->
              assertThat(JsonPath.<Map<String, Object>>read((String) row.get("payload"), "$"))
                  .containsOnly(
                      Map.entry("kind", "ORDER_CREATED"),
                      Map.entry("orderId", id),
                      Map.entry("number", JsonPath.read(json, "$.order.number")),
                      Map.entry("origin", "GUEST"),
                      Map.entry("totalUzs", "381335"),
                      Map.entry("lineCount", 2),
                      Map.entry("deliveryMethod", "DRIVER")));
      identity.verifyIntegrity();
    }

    @Test
    void aCustomersOrderIsTheirsAtTheirPricesAndHasNoPublicToken() {
      String token = quoteToken(customer, items(item(typeA, "BLOCK", 3)), STORE_PICKUP);
      String key = UUID.randomUUID().toString();

      MvcTestResult result = submit(customer, token, key);

      assertThat(result).hasStatus(201);
      String json = body(result);
      assertThat((String) JsonPath.read(json, "$.order.totalUzs")).isEqualTo("45000");
      assertThat(JsonPath.<Object>read(json, "$.order.publicToken")).isNull();
      String id = JsonPath.read(json, "$.order.id");
      assertThat(
              jdbc.sql(
                      """
                      SELECT origin::text AS origin, customer_id, created_by_id, contact_name,
                        contact_phone FROM orders WHERE id = ?::uuid
                      """)
                  .param(id)
                  .query()
                  .singleRow())
          .containsEntry("origin", "CUSTOMER")
          .containsEntry("customer_id", identity.customerId(customerUser))
          .containsEntry("created_by_id", customerUser)
          .containsEntry("contact_name", "Aziz")
          .containsEntry("contact_phone", "+998901234567");
      assertThat(
              jdbc.sql(
                      """
                      SELECT scope, key, actor_id, status::text AS status, response_code,
                        response::text AS response FROM idempotency_records
                      """)
                  .query()
                  .singleRow())
          .containsEntry("scope", "p5:customer:" + customerUser)
          .containsEntry("key", key)
          .containsEntry("actor_id", customerUser)
          .containsEntry("status", "COMPLETED")
          .containsEntry("response_code", 201)
          .satisfies(row ->
              assertThat(JsonPath.<Map<String, Object>>read((String) row.get("response"), "$"))
                  .containsEntry("id", id)
                  .containsEntry("status", "NEW")
                  .containsEntry("publicToken", null)
                  .hasSize(8));
      identity.verifyIntegrity();
    }

    @Test
    void repeatingARequestGivesTheSameAnswerAndNeverASecondOrder() {
      String token = quoteToken(guest, items(item(typeA, "BOX", 1)), STORE_PICKUP);
      String key = UUID.randomUUID().toString();

      MvcTestResult first = submit(guest, token, key);
      MvcTestResult again = submit(guest, token, key);

      assertThat(first).hasStatus(201);
      assertThat(again).hasStatus(200);
      assertThat(JsonPath.<Map<String, Object>>read(body(again), "$"))
          .isEqualTo(JsonPath.<Map<String, Object>>read(body(first), "$"));
      assertThat(count("orders")).isEqualTo(1);
      assertThat(count("notification_outbox")).isEqualTo(1);
    }

    @Test
    void aRequestKeyBelongsToOneQuoteAndAQuoteToOneOrder() {
      String first = quoteToken(guest, items(item(typeA, "BOX", 1)), STORE_PICKUP);
      String second = quoteToken(guest, items(item(typeA, "BOX", 2)), STORE_PICKUP);
      String key = UUID.randomUUID().toString();
      assertThat(submit(guest, first, key)).hasStatus(201);

      assertError(
          submit(guest, second, key),
          409,
          "IDEMPOTENCY_CONFLICT",
          "This request key was already used for another checkout");
      assertError(
          submit(guest, first, UUID.randomUUID().toString()),
          409,
          "QUOTE_USED",
          "This checkout already created an order");
      assertThat(count("orders")).isEqualTo(1);
    }

    @Test
    void aQuoteLastsFifteenMinutes() {
      String token = quoteToken(guest, items(item(typeA, "BOX", 1)), STORE_PICKUP);

      clock.advance(Duration.ofMinutes(14).plusSeconds(50));
      String late = quoteToken(guest, items(item(typeA, "BOX", 3)), STORE_PICKUP);
      clock.advance(Duration.ofSeconds(11));

      assertError(
          submit(guest, token, UUID.randomUUID().toString()),
          409,
          "QUOTE_EXPIRED",
          "Review the current checkout before submitting");
      assertThat(submit(guest, late, UUID.randomUUID().toString())).hasStatus(201);
      assertThat(count("orders")).isEqualTo(1);
    }

    @Test
    void aChangedPriceSendsBackAFreshQuoteInsteadOfAnOrder() {
      String token = quoteToken(guest, items(item(typeA, "BOX", 2)), STORE_PICKUP);
      jdbc.sql(
              """
              UPDATE product_prices SET price_uzs = 210000
              WHERE product_id = ? AND tier = 'RETAIL' AND unit = 'BOX'
              """)
          .param(typeA)
          .update();

      MvcTestResult result = submit(guest, token, UUID.randomUUID().toString());

      assertThat(result).hasStatus(200);
      String json = body(result);
      assertThat((String) JsonPath.read(json, "$.outcome")).isEqualTo("REQUOTE");
      assertThat((String) JsonPath.read(json, "$.quote.totalUzs")).isEqualTo("420000");
      assertThat((Boolean) JsonPath.read(json, "$.quote.canSubmit")).isTrue();
      String fresh = JsonPath.read(json, "$.quote.quoteToken");
      assertThat(fresh).matches("[A-Za-z0-9_-]{43}").isNotEqualTo(token);
      assertThat((String) JsonPath.read(json, "$.quote.fulfillment.contactPhone"))
          .isEqualTo("+998901234567");
      assertThat(count("orders")).isZero();
      assertThat(count("idempotency_records")).isZero();

      MvcTestResult accepted = submit(guest, fresh, UUID.randomUUID().toString());
      assertThat(accepted).hasStatus(201);
      assertThat((String) JsonPath.read(body(accepted), "$.order.totalUzs")).isEqualTo("420000");
    }

    @Test
    void aProductThatLeftTheShelfSendsBackAQuoteThatCannotBeSubmitted() {
      String token =
          quoteToken(guest, items(item(typeA, "BOX", 1), item(typeB, "BOX", 1)), STORE_PICKUP);
      jdbc.sql("UPDATE products SET active = false WHERE id = ?").param(typeB).update();

      MvcTestResult result = submit(guest, token, UUID.randomUUID().toString());

      assertThat(result).hasStatus(200);
      String json = body(result);
      assertThat((String) JsonPath.read(json, "$.outcome")).isEqualTo("REQUOTE");
      assertThat((Boolean) JsonPath.read(json, "$.quote.canSubmit")).isFalse();
      assertThat(JsonPath.<Object>read(json, "$.quote.quoteToken")).isNull();
      assertThat(JsonPath.<List<String>>read(json, "$.quote.items[*].status"))
          .containsExactlyInAnyOrder("AVAILABLE", "UNAVAILABLE");
      assertThat(count("orders")).isZero();
    }

    @Test
    void aCustomerWhoLostWholesaleApprovalIsShownRetailPricesFirst() {
      String token = quoteToken(customer, items(item(typeA, "BLOCK", 3)), STORE_PICKUP);
      jdbc.sql("UPDATE customers SET wholesale_approved = false WHERE user_id = ?")
          .param(customerUser)
          .update();

      MvcTestResult result = submit(customer, token, UUID.randomUUID().toString());

      assertThat(result).hasStatus(200);
      assertThat((String) JsonPath.read(body(result), "$.outcome")).isEqualTo("REQUOTE");
      assertThat((String) JsonPath.read(body(result), "$.quote.totalUzs")).isEqualTo("48000");
      assertThat(count("orders")).isZero();
    }

    @Test
    void onlyTheBuyerTheQuoteWasMadeForCanSubmitIt() {
      String guests = quoteToken(guest, items(item(typeA, "BOX", 1)), STORE_PICKUP);
      String customers = quoteToken(customer, items(item(typeA, "BOX", 1)), STORE_PICKUP);
      Buyer stranger = newGuest();
      identity.session(customerUser, "t".repeat(43), Duration.ofMinutes(5), Duration.ZERO);
      Buyer otherTab = new Buyer(SESSION_COOKIE, "t".repeat(43), IdentityFixture.CSRF_TOKEN);

      for (MvcTestResult refused :
          List.of(
              submit(stranger, guests, UUID.randomUUID().toString()),
              submit(customer, guests, UUID.randomUUID().toString()),
              submit(guest, customers, UUID.randomUUID().toString()),
              submit(otherTab, customers, UUID.randomUUID().toString()),
              submit(guest, "q".repeat(43), UUID.randomUUID().toString()))) {
        assertError(refused, 404, "NOT_FOUND", "The resource was not found");
      }
      assertThat(count("orders")).isZero();
      assertThat(submit(guest, guests, UUID.randomUUID().toString())).hasStatus(201);
      assertThat(submit(customer, customers, UUID.randomUUID().toString())).hasStatus(201);
    }

    @Test
    void needsTheBuyersContextBeforeTheBodyIsEvenRead() {
      String token = quoteToken(guest, items(item(typeA, "BOX", 1)), STORE_PICKUP);
      String body = submission(token, UUID.randomUUID().toString());

      assertError(
          post(body).header("X-CSRF-Token", guest.csrf()).exchange(),
          401,
          "CHECKOUT_CONTEXT_REQUIRED",
          "Refresh the checkout context");
      assertError(
          post("not json")
              .header("X-CSRF-Token", "x".repeat(43))
              .cookie(new Cookie(guest.cookieName(), guest.cookieValue()))
              .exchange(),
          403,
          "CSRF_INVALID",
          "The request could not be verified");
      assertError(
          mvc.post()
              .uri("/api/orders")
              .header("Origin", "https://evil.test")
              .contentType(MediaType.APPLICATION_JSON)
              .content(body)
              .exchange(),
          403,
          "ORIGIN_INVALID",
          "The request origin is not allowed");
      assertError(
          post(body).contentType(MediaType.TEXT_PLAIN).exchange(),
          415,
          "UNSUPPORTED_MEDIA_TYPE",
          "A JSON request is required");
      assertThat(count("orders")).isZero();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "",
          "not json",
          "[]",
          "{}",
          "{\"quoteToken\":\"%1$s\"}",
          "{\"requestKey\":\"%2$s\"}",
          "{\"quoteToken\":\"short\",\"requestKey\":\"%2$s\"}",
          "{\"quoteToken\":\"%1$s\",\"requestKey\":\"not-a-uuid\"}",
          "{\"quoteToken\":\"%1$s\",\"requestKey\":123}",
          "{\"quoteToken\":\"%1$s\",\"requestKey\":\"%2$s\",\"requirePaymentQr\":false}",
          "{\"quoteToken\":\"%1$s\",\"requestKey\":\"%2$s\",\"requirePaymentQr\":null}",
          "{\"quoteToken\":\"%1$s\",\"requestKey\":\"%2$s\",\"requirePaymentQr\":\"true\"}",
          "{\"quoteToken\":\"%1$s\",\"requestKey\":\"%2$s\",\"totalUzs\":\"1\"}"
        })
    void aMalformedSubmissionIsInvalid(String template) {
      String token = quoteToken(guest, items(item(typeA, "BOX", 1)), STORE_PICKUP);

      MvcTestResult result =
          post(template.formatted(token, UUID.randomUUID()))
              .header("X-CSRF-Token", guest.csrf())
              .cookie(new Cookie(guest.cookieName(), guest.cookieValue()))
              .exchange();

      assertError(result, 400, "INVALID_REQUEST", "The checkout request is invalid");
      assertThat(count("orders")).isZero();
    }

    @Test
    void aBodyLargerThanAKilobyteIsRefusedOutright() {
      MvcTestResult result =
          post("{\"quoteToken\":\"" + "a".repeat(1024) + "\"}")
              .header("X-CSRF-Token", guest.csrf())
              .cookie(new Cookie(guest.cookieName(), guest.cookieValue()))
              .exchange();

      assertError(result, 413, "REQUEST_TOO_LARGE", "The request exceeds the allowed size");
    }

    @Test
    void isLimitedToTwentyAMinutePerBuyer() {
      String body = submission("q".repeat(43), UUID.randomUUID().toString());
      for (int request = 1; request <= 20; request++) {
        assertThat(submitRaw(guest, body)).hasStatus(404);
      }

      MvcTestResult tooMany = submitRaw(guest, body);

      assertError(tooMany, 429, "RATE_LIMITED", "Checkout is temporarily rate limited");
      assertThat(tooMany.getResponse().getHeader("Retry-After")).isEqualTo("60");
    }
  }

  @Nested
  class ThePaymentStep {

    UUID admin;
    UUID asset;

    @BeforeEach
    void switchThePaymentQrOn() {
      admin = identity.admin("owner");
      asset = paymentQr(APPROVED_QR);
    }

    @Test
    void aCustomerPaysFirstSoAPaymentStepIsOpenedInsteadOfAnOrder() {
      String token = quoteToken(customer, items(item(typeA, "BLOCK", 3)), STORE_PICKUP);
      String key = UUID.randomUUID().toString();

      MvcTestResult result = submit(customer, token, key, true);

      assertThat(result).hasStatus(201);
      String json = body(result);
      assertThat(JsonPath.<Map<String, Object>>read(json, "$"))
          .containsOnlyKeys("outcome", "id")
          .containsEntry("outcome", "PAYMENT");
      String id = JsonPath.read(json, "$.id");
      assertThat(
              jdbc.sql(
                      """
                      SELECT number, customer_id, quote_hash, asset_id, inventory_workflow,
                        quote_snapshot::text AS snapshot, finalized_at,
                        extract(epoch FROM expires_at - created_at)::int AS lifetime
                      FROM payment_checkouts WHERE id = ?::uuid
                      """)
                  .param(id)
                  .query()
                  .singleRow())
          .containsEntry("number", "OBO-" + id.replace("-", "").toUpperCase())
          .containsEntry("customer_id", identity.customerId(customerUser))
          .containsEntry("quote_hash", Tokens.sha256(token))
          .containsEntry("asset_id", asset)
          .containsEntry("inventory_workflow", "LEGACY")
          .containsEntry("finalized_at", null)
          .containsEntry("lifetime", 86_400)
          .satisfies(row -> {
            String snapshot = (String) row.get("snapshot");
            assertThat((String) JsonPath.read(snapshot, "$.totalUzs")).isEqualTo("45000");
            assertThat((Boolean) JsonPath.read(snapshot, "$.canSubmit")).isTrue();
            assertThat(JsonPath.<Object>read(snapshot, "$.quoteToken")).isNull();
            assertThat((String) JsonPath.read(snapshot, "$.fulfillment.contactName"))
                .isEqualTo("Aziz");
          });
      assertThat(count("orders")).isZero();

      MvcTestResult again = submit(customer, token, key, true);
      assertThat(again).hasStatus(200);
      assertThat((String) JsonPath.read(body(again), "$.id")).isEqualTo(id);
      assertThat(count("payment_checkouts")).isEqualTo(1);
    }

    @Test
    void whileOnePaymentStepIsOpenEveryNewCheckoutLeadsBackToIt() {
      String first = quoteToken(customer, items(item(typeA, "BLOCK", 3)), STORE_PICKUP);
      String id =
          JsonPath.read(body(submit(customer, first, UUID.randomUUID().toString())), "$.id");
      String second = quoteToken(customer, items(item(typeA, "BOX", 1)), STORE_PICKUP);

      MvcTestResult other = submit(customer, second, UUID.randomUUID().toString());
      MvcTestResult sameQuoteNewKey = submit(customer, first, UUID.randomUUID().toString());

      assertThat(other).hasStatus(200);
      assertThat((String) JsonPath.read(body(other), "$.outcome")).isEqualTo("PAYMENT");
      assertThat((String) JsonPath.read(body(other), "$.id")).isEqualTo(id);
      assertThat((String) JsonPath.read(body(sameQuoteNewKey), "$.id")).isEqualTo(id);
      assertThat(count("payment_checkouts")).isEqualTo(1);
      assertThat(count("orders")).isZero();
    }

    @Test
    void aGuestOrdersDirectlyAndCannotAskForThePaymentStep() {
      String token = quoteToken(guest, items(item(typeA, "BOX", 1)), STORE_PICKUP);

      assertError(
          submit(guest, token, UUID.randomUUID().toString(), true),
          403,
          "FORBIDDEN",
          "Sign in as a customer to use the payment QR");
      MvcTestResult direct = submit(guest, token, UUID.randomUUID().toString());
      assertThat(direct).hasStatus(201);
      assertThat((String) JsonPath.read(body(direct), "$.outcome")).isEqualTo("ORDER");
      assertThat(count("payment_checkouts")).isZero();
    }

    @Test
    void withoutTheApprovedImageThereIsNoPaymentStep() {
      jdbc.sql("UPDATE payment_qr_configuration SET enabled = false").update();
      String switchedOff = quoteToken(customer, items(item(typeA, "BOX", 1)), STORE_PICKUP);

      assertError(
          submit(customer, switchedOff, UUID.randomUUID().toString(), true),
          409,
          "PAYMENT_QR_UNAVAILABLE",
          "The payment QR is unavailable; review the checkout again");
      MvcTestResult direct = submit(customer, switchedOff, UUID.randomUUID().toString());
      assertThat(direct).hasStatus(201);
      assertThat((String) JsonPath.read(body(direct), "$.outcome")).isEqualTo("ORDER");

      paymentQr("b".repeat(64));
      String swappedImage = quoteToken(customer, items(item(typeA, "BOX", 2)), STORE_PICKUP);
      MvcTestResult stillDirect = submit(customer, swappedImage, UUID.randomUUID().toString());
      assertThat(stillDirect).hasStatus(201);
      assertThat((String) JsonPath.read(body(stillDirect), "$.outcome")).isEqualTo("ORDER");
      assertThat(count("payment_checkouts")).isZero();
    }

    @Test
    void anOrderPlacedWithoutThePaymentStepCannotBeRepeatedAsOneWithIt() {
      jdbc.sql("UPDATE payment_qr_configuration SET enabled = false").update();
      String token = quoteToken(customer, items(item(typeA, "BOX", 1)), STORE_PICKUP);
      String key = UUID.randomUUID().toString();
      assertThat(submit(customer, token, key)).hasStatus(201);

      assertError(
          submit(customer, token, key, true),
          409,
          "PAYMENT_QR_UNAVAILABLE",
          "The payment QR is unavailable; review the checkout again");
    }

    @Test
    void aQuoteFromBeforeAFinishedPaymentIsAStaleTabAndIsQuotedAgain() {
      String paidFor = quoteToken(customer, items(item(typeA, "BOX", 1)), STORE_PICKUP);
      String stale = quoteToken(customer, items(item(typeA, "BLOCK", 3)), STORE_PICKUP);
      UUID paid = UUID.randomUUID();
      customerOrderRow(paid, Tokens.sha256("p".repeat(43)));
      jdbc.sql(
              """
              INSERT INTO payment_checkouts (id, number, customer_id, quote_hash, asset_id,
                quote_snapshot, inventory_workflow, created_at, expires_at, finalized_order_id,
                finalized_at)
              VALUES (?, 'OBO-PAID', ?, ?, ?, '{}', 'LEGACY', now() - interval '1 hour',
                now() + interval '23 hours', ?, now() + interval '1 second')
              """)
          .params(paid, identity.customerId(customerUser), Tokens.sha256(paidFor), asset, paid)
          .update();

      MvcTestResult result = submit(customer, stale, UUID.randomUUID().toString());

      assertThat(result).hasStatus(200);
      assertThat((String) JsonPath.read(body(result), "$.outcome")).isEqualTo("REQUOTE");
      assertThat((String) JsonPath.read(body(result), "$.quote.totalUzs")).isEqualTo("45000");
      assertThat(count("payment_checkouts")).isEqualTo(1);

      clock.advance(Duration.ofSeconds(2));
      String fresh = quoteToken(customer, items(item(typeA, "BLOCK", 3)), STORE_PICKUP);
      MvcTestResult next = submit(customer, fresh, UUID.randomUUID().toString());
      assertThat(next).hasStatus(201);
      assertThat((String) JsonPath.read(body(next), "$.outcome")).isEqualTo("PAYMENT");
    }

    /** Stores a payment QR image with this content hash and switches the payment QR on. */
    private UUID paymentQr(String sha256) {
      UUID id = UUID.randomUUID();
      jdbc.sql(
              """
              INSERT INTO payment_qr_assets (id, storage_key, sha256, size_bytes, width, height,
                created_by_id)
              VALUES (?, ?, ?, 1024, 600, 600, ?)
              """)
          .params(id, UUID.randomUUID() + ".png", sha256, admin)
          .update();
      jdbc.sql(
              """
              UPDATE payment_qr_configuration
              SET asset_id = ?, enabled = true, verified_at = now(), verified_by_id = ?,
                version = version + 1
              """)
          .params(id, admin)
          .update();
      return id;
    }
  }

  @Nested
  class LookingUpAGuestOrder {

    @Test
    void theTokenShowsTheOrderAsItIsNowWithoutItsId() {
      String token = quoteToken(guest, items(item(typeA, "BOX", 1)), STORE_PICKUP);
      String placed = body(submit(guest, token, UUID.randomUUID().toString()));
      String publicToken = JsonPath.read(placed, "$.order.publicToken");
      jdbc.sql("UPDATE orders SET status = 'CONFIRMED' WHERE id = ?::uuid")
          .param(JsonPath.<String>read(placed, "$.order.id"))
          .update();

      MvcTestResult result = lookUp("{\"token\":\"%s\"}".formatted(publicToken));

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .containsOnly(
              Map.entry("number", JsonPath.read(placed, "$.order.number")),
              Map.entry("currency", "UZS"),
              Map.entry("totalUzs", "190000"),
              Map.entry("deliveryMethod", "STORE"),
              Map.entry("status", "CONFIRMED"),
              Map.entry("createdAt", JsonPath.read(placed, "$.order.createdAt")));
    }

    @Test
    void aCustomersOrderAndUnknownTokensAreNotFound() {
      String token = quoteToken(customer, items(item(typeA, "BOX", 1)), STORE_PICKUP);
      assertThat(submit(customer, token, UUID.randomUUID().toString())).hasStatus(201);
      customerOrderRow(UUID.randomUUID(), Tokens.sha256("k".repeat(43)));

      for (String unknown : List.of("k".repeat(43), "u".repeat(43))) {
        assertError(
            lookUp("{\"token\":\"%s\"}".formatted(unknown)),
            404,
            "NOT_FOUND",
            "The resource was not found");
      }
      for (String malformed :
          List.of(
              "",
              "{}",
              "{\"token\":\"short\"}",
              "{\"token\":1}",
              "{\"token\":\"" + "u".repeat(43) + "\",\"id\":1}")) {
        assertError(lookUp(malformed), 400, "INVALID_REQUEST", "The checkout request is invalid");
      }
      assertError(
          mvc.post()
              .uri("/api/orders/public")
              .header("Origin", "https://evil.test")
              .contentType(MediaType.APPLICATION_JSON)
              .content("{}")
              .exchange(),
          403,
          "ORIGIN_INVALID",
          "The request origin is not allowed");
    }

    private MvcTestResult lookUp(String body) {
      return mvc.post()
          .uri("/api/orders/public")
          .header("Origin", ORIGIN)
          .contentType(MediaType.APPLICATION_JSON)
          .content(body)
          .exchange();
    }
  }

  /** An order row of the customer's, written directly: only what looking it up reads. */
  private void customerOrderRow(UUID id, String publicTokenHash) {
    jdbc.sql(
            """
            INSERT INTO orders (id, number, public_token_hash, origin, customer_id, created_by_id,
              contact_name, delivery_method, total_uzs)
            VALUES (?, ?, ?, 'CUSTOMER', ?, ?, 'Aziz', 'STORE', 1000)
            """)
        .params(
            id,
            "OBO-" + id.toString().replace("-", "").toUpperCase(),
            publicTokenHash,
            identity.customerId(customerUser),
            customerUser)
        .update();
  }

  private Buyer newGuest() {
    MvcTestResult context = mvc.get().uri("/api/orders/context").exchange();
    String cookie = context.getResponse().getHeader("Set-Cookie");
    assertThat(cookie).startsWith(GUEST_COOKIE + "=");
    return new Buyer(
        GUEST_COOKIE,
        cookie.substring(GUEST_COOKIE.length() + 1, cookie.indexOf(';')),
        JsonPath.read(body(context), "$.csrfToken"));
  }

  /** Quotes a cart with fulfillment details and returns the token to submit it with. */
  private String quoteToken(Buyer buyer, String itemsJson, String fulfillment) {
    MvcTestResult result =
        mvc.post()
            .uri("/api/orders/quote")
            .header("Origin", ORIGIN)
            .header("X-CSRF-Token", buyer.csrf())
            .cookie(new Cookie(buyer.cookieName(), buyer.cookieValue()))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"items\":%s,\"fulfillment\":%s}".formatted(itemsJson, fulfillment))
            .exchange();
    identity.sync();
    assertThat(result).hasStatusOk();
    return JsonPath.read(body(result), "$.quoteToken");
  }

  private MvcTestResult submit(Buyer buyer, String quoteToken, String requestKey) {
    return submitRaw(buyer, submission(quoteToken, requestKey));
  }

  private MvcTestResult submit(
      Buyer buyer, String quoteToken, String requestKey, boolean paymentRequired) {
    assertThat(paymentRequired).isTrue();
    return submitRaw(
        buyer,
        "{\"quoteToken\":\"%s\",\"requestKey\":\"%s\",\"requirePaymentQr\":true}"
            .formatted(quoteToken, requestKey));
  }

  private MvcTestResult submitRaw(Buyer buyer, String body) {
    MvcTestResult result =
        post(body)
            .header("X-CSRF-Token", buyer.csrf())
            .cookie(new Cookie(buyer.cookieName(), buyer.cookieValue()))
            .exchange();
    identity.sync();
    return result;
  }

  private MockMvcTester.MockMvcRequestBuilder post(String body) {
    return mvc.post()
        .uri("/api/orders")
        .header("Origin", ORIGIN)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private static String submission(String quoteToken, String requestKey) {
    return "{\"quoteToken\":\"%s\",\"requestKey\":\"%s\"}".formatted(quoteToken, requestKey);
  }

  private long count(String table) {
    return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
  }

  private static String items(String... each) {
    return "[" + String.join(",", each) + "]";
  }

  private static String item(UUID product, String unit, int quantity) {
    return "{\"productId\":\"%s\",\"unit\":\"%s\",\"quantity\":%d}"
        .formatted(product, unit, quantity);
  }
}
