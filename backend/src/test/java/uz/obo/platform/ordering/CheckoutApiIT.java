package uz.obo.platform.ordering;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;
import static uz.obo.platform.testing.ApiResults.body;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;

/** The checkout context and cart quotes, end to end against PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CheckoutApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String GUEST_COOKIE = "__Host-obo_checkout";
  private static final String STORE_PICKUP =
      "{\"deliveryMethod\":\"STORE\",\"contactName\":\" Aziz \",\"contactPhone\":\"90 123 45 67\","
          + "\"carNumber\":null,\"deliveryAddress\":null,\"deliveryDetails\":null,\"note\":\"\"}";

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;

  CatalogFixture catalog;
  IdentityFixture identity;
  UUID typeA;
  UUID typeB;

  /** The guest context most tests check out under. */
  String guestToken;

  String guestCsrf;

  @BeforeEach
  void setUp() {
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
    MvcTestResult context = mvc.get().uri("/api/orders/context").exchange();
    guestToken = cookieValue(context, GUEST_COOKIE);
    guestCsrf = JsonPath.read(body(context), "$.csrfToken");
    identity.sync();
  }

  @Nested
  class TheContext {

    @Test
    void aGuestGetsACheckoutContextThatLastsADay() {
      MvcTestResult first = mvc.get().uri("/api/orders/context").exchange();
      String token = cookieValue(first, GUEST_COOKIE);
      identity.sync();

      assertThat(first).hasStatusOk();
      assertThat((String) JsonPath.read(body(first), "$.audience")).isEqualTo("GUEST");
      assertThat(first.getResponse().getHeader("Set-Cookie"))
          .matches(GUEST_COOKIE + "=[A-Za-z0-9_-]{43}; Path=/; Max-Age=86(400|399); .*")
          .endsWith("Secure; HttpOnly; SameSite=Lax");
      assertThat(
              jdbc.sql("SELECT csrf_token FROM checkout_contexts WHERE token_hash = ?")
                  .param(Tokens.sha256(token))
                  .query(String.class)
                  .single())
          .isEqualTo(JsonPath.read(body(first), "$.csrfToken"));
    }

    @Test
    void aLiveContextIsKept() {
      MvcTestResult again =
          mvc.get()
              .uri("/api/orders/context")
              .cookie(new Cookie(GUEST_COOKIE, guestToken))
              .exchange();

      assertThat((String) JsonPath.read(body(again), "$.csrfToken")).isEqualTo(guestCsrf);
      assertThat(again.getResponse().getHeader("Set-Cookie")).isNull();
    }

    @Test
    void aSignedInCustomerChecksOutUnderTheirSession() {
      identity.liveSession(identity.customer("+998901234567", "Aziz Karimov"));

      MvcTestResult result =
          mvc.get()
              .uri("/api/orders/context")
              .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .exchange();

      assertThat(result).hasStatusOk();
      assertThat((String) JsonPath.read(body(result), "$.audience")).isEqualTo("CUSTOMER");
      assertThat((String) JsonPath.read(body(result), "$.csrfToken"))
          .isEqualTo(IdentityFixture.CSRF_TOKEN);
      assertThat(result.getResponse().getHeader("Set-Cookie")).isNull();
    }

    @Test
    void anInvalidSessionCookieMakesTheBrowserAGuestAndStaffCannotOrder() {
      identity.liveSession(identity.employee("aziz.karimov", "Aziz (ombor)"));

      MvcTestResult stale =
          mvc.get()
              .uri("/api/orders/context")
              .cookie(new Cookie(SESSION_COOKIE, "x".repeat(43)))
              .exchange();
      MvcTestResult staff =
          mvc.get()
              .uri("/api/orders/context")
              .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .exchange();

      assertThat((String) JsonPath.read(body(stale), "$.audience")).isEqualTo("GUEST");
      assertError(staff, 403, "FORBIDDEN", "Ordering is available to guests and customers");
    }

    @Test
    void refusesOtherWebsitesAndTooManyRequests() {
      assertError(
          mvc.get().uri("/api/orders/context").header("Origin", "https://evil.test").exchange(),
          403,
          "ORIGIN_INVALID",
          "The request origin is not allowed");
      for (int request = 2; request <= 40; request++) {
        assertThat(mvc.get().uri("/api/orders/context")).hasStatusOk();
      }
      MvcTestResult tooMany = mvc.get().uri("/api/orders/context").exchange();
      assertError(tooMany, 429, "RATE_LIMITED", "Checkout is temporarily rate limited");
      assertThat(tooMany.getResponse().getHeader("Retry-After")).isEqualTo("60");
    }
  }

  @Nested
  class AQuote {

    @Test
    void pricesAGuestsCartAtRetailPricesAndAddsUpRepeatedLines() {
      MvcTestResult result =
          guestQuote(
              items(
                  item(typeB, "PIECE", 2),
                  item(typeA, "BOX", 6),
                  item(typeB, "PIECE", 3),
                  item(typeA, "BLOCK", 12)),
              null);

      assertThat(result).hasStatusOk();
      String json = body(result);
      assertThat(JsonPath.<List<String>>read(json, "$.items[*].sku"))
          .containsExactlyInAnyOrder("CH-001", "CH-001", "WF-001");
      assertThat(JsonPath.<List<Map<String, Object>>>read(json, "$.items[?(@.unit=='PIECE')]"))
          .singleElement()
          .satisfies(line ->
              assertThat(line)
                  .containsEntry("quantity", 5)
                  .containsEntry("status", "AVAILABLE")
                  .containsEntry("nameRu", "Вафли")
                  .containsEntry("nameUz", "Vafli")
                  .containsEntry("packType", "B")
                  .containsEntry("piecesPerBox", 60)
                  .containsEntry("blocksPerBox", null)
                  .containsEntry("unitPriceUzs", "267")
                  .containsEntry("lineTotalUzs", "1335")
                  .doesNotContainKey("variantId"));
      assertThat((String) JsonPath.read(json, "$.totalUzs")).isEqualTo("1333335");
      assertThat((String) JsonPath.read(json, "$.currency")).isEqualTo("UZS");
      assertThat((Boolean) JsonPath.read(json, "$.canSubmit")).isFalse();
      assertThat(JsonPath.<Object>read(json, "$.quoteToken")).isNull();
      assertThat(JsonPath.<Object>read(json, "$.fulfillment")).isNull();
      assertThat(json).doesNotContain("180000", "15000");
    }

    @Test
    void marksWhatCannotBeBoughtAndLeavesItOutOfTheTotal() {
      UUID category = catalog.category("Архив", "Arxiv", null, null, 90, false);
      UUID hidden = catalog.typeA("HIDDEN", category).create();
      UUID unknown = UUID.randomUUID();

      MvcTestResult result =
          guestQuote(
              items(
                  item(typeA, "PIECE", 1),
                  item(hidden, "BOX", 1),
                  item(unknown, "BOX", 1),
                  "{\"productId\":\"%s\",\"variantId\":\"%s\",\"unit\":\"BOX\",\"quantity\":1}"
                      .formatted(typeB, UUID.randomUUID()),
                  item(typeB, "BOX", 2)),
              STORE_PICKUP);

      String json = body(result);
      assertThat(JsonPath.<List<String>>read(json, "$.items[*].status"))
          .containsExactlyInAnyOrder(
              "UNSUPPORTED_UNIT", "UNAVAILABLE", "UNAVAILABLE", "UNAVAILABLE", "AVAILABLE");
      assertThat(JsonPath.<List<Object>>read(json, "$.items[?(@.status=='UNAVAILABLE')].sku"))
          .containsOnlyNulls();
      assertThat(JsonPath.<List<String>>read(json, "$.items[?(@.status=='UNSUPPORTED_UNIT')].sku"))
          .containsExactly("CH-001");
      assertThat((String) JsonPath.read(json, "$.totalUzs")).isEqualTo("32000");
      assertThat((Boolean) JsonPath.read(json, "$.canSubmit")).isFalse();
      assertThat(JsonPath.<Object>read(json, "$.quoteToken")).isNull();
    }

    @Test
    void anApprovedCustomerPaysWholesaleAndPersonalPricesOthersPayRetail() {
      UUID approved = identity.customer("+998901234567", "Ulgurji mijoz");
      identity.approveWholesale(approved);
      catalog.personalPrice(identity.customerId(approved), typeA, "A", "BLOCK", 14_500);
      identity.liveSession(approved);
      UUID retail = identity.customer("+998911111111", "Oddiy mijoz");
      identity.session(
          retail, "t".repeat(43), java.time.Duration.ofHours(1), java.time.Duration.ofMinutes(1));

      String cart = items(item(typeA, "BOX", 1), item(typeA, "BLOCK", 2));
      MvcTestResult wholesale = customerQuote(IdentityFixture.SESSION_TOKEN, cart);
      MvcTestResult plain = customerQuote("t".repeat(43), cart);

      assertThat((String) JsonPath.read(body(wholesale), "$.totalUzs")).isEqualTo("209000");
      assertThat(JsonPath.<List<String>>read(body(wholesale), "$.items[*].unitPriceUzs"))
          .containsExactlyInAnyOrder("180000", "14500");
      assertThat((String) JsonPath.read(body(plain), "$.totalUzs")).isEqualTo("222000");
    }

    @Test
    void withFulfillmentDetailsTheQuoteIsStoredAndCanBeSubmitted() {
      MvcTestResult result = guestQuote(items(item(typeA, "BOX", 6)), STORE_PICKUP);
      identity.sync();

      String json = body(result);
      String token = JsonPath.read(json, "$.quoteToken");
      assertThat((Boolean) JsonPath.read(json, "$.canSubmit")).isTrue();
      assertThat(token).matches("[A-Za-z0-9_-]{43}");
      assertThat((String) JsonPath.read(json, "$.expiresAt"))
          .matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{3}Z");
      assertThat(JsonPath.<Map<String, Object>>read(json, "$.fulfillment"))
          .containsEntry("deliveryMethod", "STORE")
          .containsEntry("contactName", "Aziz")
          .containsEntry("contactPhone", "+998901234567")
          .containsEntry("note", null)
          .doesNotContainKey("requestedAt");
      assertThat(
              jdbc.sql(
                      """
                      SELECT concat_ws(' ', guest_context_hash = :context, actor_user_id IS NULL,
                        snapshot_json->>'totalUzs', snapshot_json->>'quoteToken' IS NULL,
                        snapshot_json->'items'->0->>'unitPriceUzs',
                        request_json->'items'->0->>'quantity',
                        request_json->'fulfillment'->>'contactPhone',
                        expires_at - created_at)
                      FROM checkout_quotes WHERE token_hash = :token
                      """)
                  .param("context", Tokens.sha256(guestToken))
                  .param("token", Tokens.sha256(token))
                  .query(String.class)
                  .single())
          .isEqualTo("t t 1140000 t 190000 6 +998901234567 00:15:00");
    }

    @Test
    void aCustomersStoredQuoteNamesTheCustomerAndTheirSession() {
      UUID user = identity.customer("+998901234567", "Aziz Karimov");
      identity.liveSession(user);

      MvcTestResult result =
          customerQuote(
              IdentityFixture.SESSION_TOKEN,
              "{\"items\":[%s],\"fulfillment\":%s}".formatted(item(typeB, "BOX", 1), STORE_PICKUP));
      identity.sync();

      assertThat((Boolean) JsonPath.read(body(result), "$.canSubmit")).isTrue();
      assertThat(
              jdbc.sql(
                      """
                      SELECT concat_ws(' ', actor_user_id, actor_session_hash, credential_version,
                        guest_context_hash IS NULL) FROM checkout_quotes
                      """)
                  .query(String.class)
                  .single())
          .isEqualTo(user + " " + Tokens.sha256(IdentityFixture.SESSION_TOKEN) + " 1 t");
    }

    @Test
    void theFulfillmentDetailsMustFitTheDeliveryMethod() {
      String parkingWithoutCar = STORE_PICKUP.replace("\"STORE\"", "\"PARKING\"");
      String driver =
          STORE_PICKUP
              .replace("\"STORE\"", "\"DRIVER\"")
              .replace("\"deliveryAddress\":null", "\"deliveryAddress\":\"Chorsu, 12-do‘kon\"");
      String badPhone = STORE_PICKUP.replace("90 123 45 67", "+7 999 123 45 67");

      assertError(
          guestQuote(items(item(typeA, "BOX", 1)), parkingWithoutCar),
          400,
          "INVALID_REQUEST",
          "The checkout request is invalid");
      assertThat(guestQuote(items(item(typeA, "BOX", 1)), driver)).hasStatusOk();
      assertThat(guestQuote(items(item(typeA, "BOX", 1)), badPhone)).hasStatus(400);
    }

    @Test
    void needsALiveContextAndItsCsrfToken() {
      String cart = "{\"items\":[%s]}".formatted(item(typeA, "BOX", 1));

      assertError(
          post(cart).header("X-CSRF-Token", guestCsrf).exchange(),
          401,
          "CHECKOUT_CONTEXT_REQUIRED",
          "Refresh the checkout context");
      assertError(
          post(cart)
              .header("X-CSRF-Token", "x".repeat(43))
              .cookie(new Cookie(GUEST_COOKIE, guestToken))
              .exchange(),
          403,
          "CSRF_INVALID",
          "The request could not be verified");
      assertError(
          post("not json").cookie(new Cookie(GUEST_COOKIE, guestToken)).exchange(),
          403,
          "CSRF_INVALID",
          "The request could not be verified");
      assertError(
          mvc.post()
              .uri("/api/orders/quote")
              .header("Origin", "https://evil.test")
              .contentType(MediaType.APPLICATION_JSON)
              .content(cart)
              .exchange(),
          403,
          "ORIGIN_INVALID",
          "The request origin is not allowed");
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "{}",
          "{\"items\":[]}",
          "{\"items\":[{\"productId\":\"not-a-uuid\",\"unit\":\"BOX\",\"quantity\":1}]}",
          "{\"items\":[{\"productId\":\"5b000000-0000-4000-8000-000000000001\",\"unit\":\"BOX\",\"quantity\":0}]}",
          "{\"items\":[{\"productId\":\"5b000000-0000-4000-8000-000000000001\",\"unit\":\"BOX\",\"quantity\":1.5}]}",
          "{\"items\":[{\"productId\":\"5b000000-0000-4000-8000-000000000001\",\"unit\":\"BOX\",\"quantity\":\"1\"}]}",
          "{\"items\":[{\"productId\":\"5b000000-0000-4000-8000-000000000001\",\"unit\":\"PALLET\",\"quantity\":1}]}",
          "{\"items\":[{\"productId\":\"5b000000-0000-4000-8000-000000000001\",\"unit\":\"BOX\",\"quantity\":1,"
              + "\"priceUzs\":\"1\"}]}",
          "{\"items\":[{\"productId\":\"5b000000-0000-4000-8000-000000000001\",\"unit\":\"BOX\",\"quantity\":1}],"
              + "\"tier\":\"WHOLESALE\"}"
        })
    void aMalformedCartIsInvalid(String cart) {
      assertError(
          post(cart)
              .header("X-CSRF-Token", guestCsrf)
              .cookie(new Cookie(GUEST_COOKIE, guestToken))
              .exchange(),
          400,
          "INVALID_REQUEST",
          "The checkout request is invalid");
    }

    private MvcTestResult guestQuote(String itemsJson, String fulfillment) {
      String cart =
          fulfillment == null
              ? "{\"items\":%s}".formatted(itemsJson)
              : "{\"items\":%s,\"fulfillment\":%s}".formatted(itemsJson, fulfillment);
      MvcTestResult result =
          post(cart)
              .header("X-CSRF-Token", guestCsrf)
              .cookie(new Cookie(GUEST_COOKIE, guestToken))
              .exchange();
      identity.sync();
      return result;
    }

    private MvcTestResult customerQuote(String sessionToken, String cart) {
      String body = cart.startsWith("{") ? cart : "{\"items\":%s}".formatted(cart);
      MvcTestResult result =
          post(body)
              .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
              .cookie(new Cookie(SESSION_COOKIE, sessionToken))
              .exchange();
      identity.sync();
      return result;
    }

    private MockMvcTester.MockMvcRequestBuilder post(String body) {
      return mvc.post()
          .uri("/api/orders/quote")
          .header("Origin", ORIGIN)
          .contentType(MediaType.APPLICATION_JSON)
          .content(body);
    }
  }

  private static String items(String... each) {
    return "[" + String.join(",", each) + "]";
  }

  private static String item(UUID product, String unit, int quantity) {
    return "{\"productId\":\"%s\",\"unit\":\"%s\",\"quantity\":%d}"
        .formatted(product, unit, quantity);
  }

  private static String cookieValue(MvcTestResult result, String name) {
    String cookie = result.getResponse().getHeader("Set-Cookie");
    assertThat(cookie).startsWith(name + "=");
    return cookie.substring(name.length() + 1, cookie.indexOf(';'));
  }
}
