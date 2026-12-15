package uz.obo.platform.ordering;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;
import static uz.obo.platform.testing.ApiResults.body;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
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

/** The payment step of a customer's checkout, end to end against PostgreSQL and image files. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(MovableClock.Configuration.class)
class PaymentCheckoutApiIT {

  /** A real one-pixel PNG, standing in for the shop's payment QR. */
  private static final byte[] QR_IMAGE =
      Base64.getDecoder()
          .decode(
              "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJ"
                  + "RU5ErkJggg==");

  private static final String QR_SHA256 = sha256(QR_IMAGE);
  private static final Path MEDIA = temporaryDirectory();
  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String OTHER_SESSION = "o".repeat(43);
  private static final String BASE = "/api/account/payment-checkouts";
  private static final String STORE_PICKUP =
      "{\"deliveryMethod\":\"STORE\",\"contactName\":\"Aziz\",\"contactPhone\":\"90 123 45 67\","
          + "\"carNumber\":null,\"deliveryAddress\":null,\"deliveryDetails\":null,\"note\":null}";

  /** Set the way an installation sets them, so the tests also prove the settings are wired up. */
  @DynamicPropertySource
  static void installation(DynamicPropertyRegistry registry) {
    registry.add("OBO_PAYMENT_QR_APPROVED_SHA256", () -> QR_SHA256);
    registry.add("OBO_MEDIA_LOCAL_ROOT", MEDIA::toString);
  }

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired MovableClock clock;

  CatalogFixture catalog;
  IdentityFixture identity;
  UUID product;
  UUID customerUser;
  UUID admin;
  UUID asset;
  String storageKey;

  @BeforeEach
  void setUp() throws IOException {
    clock.reset();
    catalog = new CatalogFixture(jdbc);
    identity = new IdentityFixture(jdbc, entityManager);
    product =
        catalog
            .typeA("CH-001", catalog.category("Шоколад", 10))
            .names("Шоколад", "Shokolad")
            .create();
    customerUser = identity.customer("+998901234567", "Aziz Karimov");
    identity.liveSession(customerUser);
    admin = identity.admin("owner");
    storageKey = UUID.randomUUID() + ".png";
    Files.write(MEDIA.resolve(storageKey), QR_IMAGE);
    asset = activateQr(storageKey, QR_SHA256, QR_IMAGE.length);
    identity.sync();
  }

  @Nested
  class TheCurrentStep {

    @Test
    void tellsACustomerWhetherTheyPayFirstAndWhichStepIsOpen() {
      MvcTestResult before = get(BASE, IdentityFixture.SESSION_TOKEN);
      String step = openStep(IdentityFixture.SESSION_TOKEN, 2);
      MvcTestResult during = get(BASE, IdentityFixture.SESSION_TOKEN);
      jdbc.sql("UPDATE payment_qr_configuration SET enabled = false").update();
      MvcTestResult switchedOff = get(BASE, IdentityFixture.SESSION_TOKEN);

      assertThat(before).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(JsonPath.<Map<String, Object>>read(body(before), "$"))
          .containsEntry("id", null)
          .containsEntry("qrEnabled", true)
          .hasSize(2);
      assertThat(JsonPath.<Map<String, Object>>read(body(during), "$"))
          .containsOnly(Map.entry("id", step), Map.entry("qrEnabled", true));
      assertThat(JsonPath.<Map<String, Object>>read(body(switchedOff), "$"))
          .containsOnly(Map.entry("id", step), Map.entry("qrEnabled", false));
    }

    @Test
    void isForSignedInCustomersOnly() {
      identity.session(
          identity.employee("aziz.ombor", "Aziz"),
          OTHER_SESSION,
          Duration.ofHours(1),
          Duration.ZERO);

      assertError(
          mvc.get().uri(BASE).exchange(), 401, "UNAUTHENTICATED", "Authentication is required");
      assertError(get(BASE, OTHER_SESSION), 403, "FORBIDDEN", "Access is forbidden");
      assertError(
          get(BASE + "?expand=1", IdentityFixture.SESSION_TOKEN),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
    }

    @Test
    void anyoneMayAskWhetherThePaymentQrIsOn() {
      MvcTestResult on = mvc.get().uri("/api/payment-qr/availability").exchange();
      jdbc.sql("UPDATE payment_qr_configuration SET enabled = false").update();
      MvcTestResult off = mvc.get().uri("/api/payment-qr/availability").exchange();

      assertThat(on).hasStatusOk().bodyJson().isLenientlyEqualTo("{\"qrEnabled\":true}");
      assertThat(off).hasStatusOk().bodyJson().isLenientlyEqualTo("{\"qrEnabled\":false}");
    }
  }

  @Nested
  class AStep {

    @Test
    void showsWhatToPayAndTheQrToPayWith() {
      String step = openStep(IdentityFixture.SESSION_TOKEN, 2);

      MvcTestResult result = get(BASE + "/" + step, IdentityFixture.SESSION_TOKEN);

      assertThat(result).hasStatusOk();
      String json = body(result);
      assertThat(JsonPath.<Map<String, Object>>read(json, "$"))
          .containsOnlyKeys("id", "number", "createdAt", "expiresAt", "status", "quote", "asset")
          .containsEntry("id", step)
          .containsEntry("number", "OBO-" + step.replace("-", "").toUpperCase())
          .containsEntry("status", "PENDING");
      assertThat((String) JsonPath.read(json, "$.expiresAt"))
          .matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{3}Z");
      assertThat((String) JsonPath.read(json, "$.quote.totalUzs")).isEqualTo("380000");
      assertThat((String) JsonPath.read(json, "$.quote.items[0].sku")).isEqualTo("CH-001");
      assertThat((String) JsonPath.read(json, "$.quote.fulfillment.contactPhone"))
          .isEqualTo("+998901234567");
      assertThat(JsonPath.<Object>read(json, "$.quote.quoteToken")).isNull();
      assertThat(JsonPath.<Map<String, Object>>read(json, "$.asset"))
          .containsOnlyKeys("id", "sha256", "sizeBytes", "width", "height", "createdAt")
          .containsEntry("id", asset.toString())
          .containsEntry("sha256", QR_SHA256)
          .containsEntry("sizeBytes", QR_IMAGE.length)
          .containsEntry("width", 600)
          .containsEntry("height", 600);
    }

    @Test
    void withholdsTheQrOnceItIsNoLongerTheShopsActiveOne() {
      String step = openStep(IdentityFixture.SESSION_TOKEN, 1);
      activateQr(UUID.randomUUID() + ".png", "b".repeat(64), 10);

      MvcTestResult result = get(BASE + "/" + step, IdentityFixture.SESSION_TOKEN);

      assertThat((String) JsonPath.read(body(result), "$.status")).isEqualTo("PENDING");
      assertThat(JsonPath.<Object>read(body(result), "$.asset")).isNull();
    }

    @Test
    void belongsToItsCustomerAlone() {
      String step = openStep(IdentityFixture.SESSION_TOKEN, 1);
      identity.session(
          identity.customer("+998911111111", "Boshqa mijoz"),
          OTHER_SESSION,
          Duration.ofHours(1),
          Duration.ZERO);

      assertError(
          get(BASE + "/" + step, OTHER_SESSION), 404, "NOT_FOUND", "The resource was not found");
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
          finish(step, OTHER_SESSION).exchange(), 404, "NOT_FOUND", "The resource was not found");
      assertError(
          get(BASE + "/" + step + "/image/" + asset, OTHER_SESSION),
          404,
          "PAYMENT_QR_UNAVAILABLE",
          "The payment QR is not available");
      assertThat(count("orders")).isZero();
    }
  }

  @Nested
  class FinishingAStep {

    @Test
    void createsTheOrderFromTheConfirmedQuoteWithTheStepsNumber() {
      String step = openStep(IdentityFixture.SESSION_TOKEN, 2);
      String quoteHash =
          jdbc.sql("SELECT quote_hash FROM payment_checkouts").query(String.class).single();
      // The customer has paid the confirmed amount; a later price change must not alter it.
      jdbc.sql("UPDATE product_prices SET price_uzs = price_uzs + 9000").update();
      identity.sync();

      MvcTestResult result = finish(step, IdentityFixture.SESSION_TOKEN).exchange();
      identity.sync();

      assertThat(result).hasStatusOk();
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$"))
          .containsOnlyKeys(
              "id",
              "number",
              "currency",
              "totalUzs",
              "deliveryMethod",
              "status",
              "createdAt",
              "publicToken")
          .containsEntry("id", step)
          .containsEntry("number", "OBO-" + step.replace("-", "").toUpperCase())
          .containsEntry("totalUzs", "380000")
          .containsEntry("deliveryMethod", "STORE")
          .containsEntry("status", "NEW")
          .containsEntry("publicToken", null);
      assertThat(
              jdbc.sql(
                      """
                      SELECT o.origin::text AS origin, o.customer_id, o.created_by_id, o.total_uzs,
                        o.contact_name, o.contact_phone, o.checkout_quote_hash,
                        i.sku_snapshot, i.quantity, i.unit_price_uzs, i.line_total_uzs,
                        p.finalized_order_id, p.finalized_at = o.created_at AS same_moment
                      FROM orders o
                      JOIN order_items i ON i.order_id = o.id
                      JOIN payment_checkouts p ON p.id = o.id
                      WHERE o.id = ?::uuid
                      """)
                  .param(step)
                  .query()
                  .singleRow())
          .containsEntry("origin", "CUSTOMER")
          .containsEntry("customer_id", identity.customerId(customerUser))
          .containsEntry("created_by_id", customerUser)
          .containsEntry("total_uzs", 380_000L)
          .containsEntry("contact_name", "Aziz")
          .containsEntry("contact_phone", "+998901234567")
          .containsEntry("checkout_quote_hash", quoteHash)
          .containsEntry("sku_snapshot", "CH-001")
          .containsEntry("quantity", 2)
          .containsEntry("unit_price_uzs", 190_000L)
          .containsEntry("line_total_uzs", 380_000L)
          .containsEntry("finalized_order_id", UUID.fromString(step))
          .containsEntry("same_moment", true);
      assertThat(count("order_events")).isEqualTo(1);
      assertThat(count("notification_outbox")).isEqualTo(1);
      identity.verifyIntegrity();
    }

    @Test
    void twiceGivesTheSameOrderAndClosesTheStep() {
      String step = openStep(IdentityFixture.SESSION_TOKEN, 1);

      MvcTestResult first = finish(step, IdentityFixture.SESSION_TOKEN).exchange();
      identity.sync();
      MvcTestResult again = finish(step, IdentityFixture.SESSION_TOKEN).exchange();
      identity.sync();

      assertThat(again).hasStatusOk();
      assertThat(JsonPath.<Map<String, Object>>read(body(again), "$"))
          .isEqualTo(JsonPath.<Map<String, Object>>read(body(first), "$"));
      assertThat(count("orders")).isEqualTo(1);
      MvcTestResult view = get(BASE + "/" + step, IdentityFixture.SESSION_TOKEN);
      assertThat((String) JsonPath.read(body(view), "$.status")).isEqualTo("FINALIZED");
      assertThat(JsonPath.<Object>read(body(view), "$.asset")).isNull();
      assertThat(JsonPath.<Object>read(body(get(BASE, IdentityFixture.SESSION_TOKEN)), "$.id"))
          .isNull();
      assertError(
          get(BASE + "/" + step + "/image/" + asset, IdentityFixture.SESSION_TOKEN),
          404,
          "PAYMENT_QR_UNAVAILABLE",
          "The payment QR is not available");
    }

    @Test
    void isRefusedOnceTheStepHasExpired() {
      String step = openStep(IdentityFixture.SESSION_TOKEN, 1);
      clock.advance(Duration.ofHours(24).plusSeconds(1));
      // A day later the customer is signed in afresh.
      identity.session(customerUser, OTHER_SESSION, Duration.ofHours(-24), Duration.ofHours(-24));

      assertError(
          finish(step, OTHER_SESSION).exchange(),
          409,
          "PAYMENT_CHECKOUT_EXPIRED",
          "The checkout expired; contact the shop with your reference if you paid");
      MvcTestResult view = get(BASE + "/" + step, OTHER_SESSION);
      assertThat((String) JsonPath.read(body(view), "$.status")).isEqualTo("EXPIRED");
      assertThat(JsonPath.<Object>read(body(view), "$.asset")).isNull();
      assertThat(JsonPath.<Object>read(body(get(BASE, OTHER_SESSION)), "$.id")).isNull();
      assertThat(count("orders")).isZero();
    }

    @Test
    void needsTheCustomersOwnVerifiedRequestWithAnEmptyBody() {
      String step = openStep(IdentityFixture.SESSION_TOKEN, 1);
      String path = BASE + "/" + step + "/finalize";
      Cookie session = new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN);

      assertError(
          mvc.post()
              .uri(path)
              .header("Origin", "https://evil.test")
              .cookie(session)
              .contentType(MediaType.APPLICATION_JSON)
              .content("{}")
              .exchange(),
          403,
          "ORIGIN_INVALID",
          "The request origin is not allowed");
      assertError(
          mvc.post()
              .uri(path)
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_JSON)
              .content("{}")
              .exchange(),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
      assertError(
          mvc.post()
              .uri(path)
              .header("Origin", ORIGIN)
              .header("X-CSRF-Token", "x".repeat(43))
              .cookie(session)
              .contentType(MediaType.APPLICATION_JSON)
              .content("{}")
              .exchange(),
          403,
          "CSRF_INVALID",
          "The request could not be verified");
      for (String body : List.of("", "[]", "{\"paid\":true}", "not json")) {
        assertError(
            finish(step, IdentityFixture.SESSION_TOKEN).content(body).exchange(),
            400,
            "INVALID_REQUEST",
            "The checkout request is invalid");
      }
      assertError(
          finish("not-a-uuid", IdentityFixture.SESSION_TOKEN).exchange(),
          400,
          "INVALID_REQUEST",
          "The checkout request is invalid");
      assertThat(count("orders")).isZero();
    }

    @Test
    void isLimitedToTwentyAMinutePerCustomer() {
      String unknown = UUID.randomUUID().toString();
      // Opening the step used one of the customer's forty requests a minute per address.
      for (int request = 1; request <= 20; request++) {
        assertThat(finish(unknown, IdentityFixture.SESSION_TOKEN)).hasStatus(404);
      }

      MvcTestResult tooMany = finish(unknown, IdentityFixture.SESSION_TOKEN).exchange();

      assertError(tooMany, 429, "RATE_LIMITED", "Checkout is temporarily rate limited");
      assertThat(tooMany.getResponse().getHeader("Retry-After")).isEqualTo("60");
    }
  }

  @Nested
  class TheQrImage {

    @Test
    void isServedToTheCustomerOfAPendingStepExactlyAsStored() {
      String step = openStep(IdentityFixture.SESSION_TOKEN, 1);

      MvcTestResult shown =
          get(BASE + "/" + step + "/image/" + asset, IdentityFixture.SESSION_TOKEN);
      MvcTestResult saved =
          get(BASE + "/" + step + "/download/" + asset, IdentityFixture.SESSION_TOKEN);

      assertThat(shown)
          .hasStatusOk()
          .hasHeader("Content-Type", "image/png")
          .hasHeader("Cache-Control", "no-store")
          .hasHeader("X-Content-Type-Options", "nosniff")
          .hasHeader("ETag", "\"" + QR_SHA256 + "\"")
          .hasHeader("Content-Disposition", "inline; filename=\"obo-payment-qr.png\"");
      assertThat(shown.getResponse().getContentAsByteArray()).isEqualTo(QR_IMAGE);
      assertThat(saved)
          .hasStatusOk()
          .hasHeader("Content-Disposition", "attachment; filename=\"obo-payment-qr.png\"");
      assertThat(saved.getResponse().getContentAsByteArray()).isEqualTo(QR_IMAGE);
    }

    @Test
    void isNotServedForAnotherImageOrOnceTheShopSwitchedItOff() {
      String step = openStep(IdentityFixture.SESSION_TOKEN, 1);
      String image = BASE + "/" + step + "/image/";

      assertError(
          get(image + UUID.randomUUID(), IdentityFixture.SESSION_TOKEN),
          404,
          "PAYMENT_QR_UNAVAILABLE",
          "The payment QR is not available");
      assertError(
          get(image + "not-a-uuid", IdentityFixture.SESSION_TOKEN),
          400,
          "INVALID_REQUEST",
          "The payment QR request is invalid");
      assertError(
          get(image + asset + "?size=2", IdentityFixture.SESSION_TOKEN),
          400,
          "INVALID_REQUEST",
          "The payment QR request is invalid");
      assertError(
          mvc.get().uri(image + asset).exchange(),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
      jdbc.sql("UPDATE payment_qr_configuration SET enabled = false").update();
      assertError(
          get(image + asset, IdentityFixture.SESSION_TOKEN),
          404,
          "PAYMENT_QR_UNAVAILABLE",
          "The payment QR is not available");
    }

    @Test
    void isRefusedWhenTheStoredFileIsNotTheRecordedImage() throws IOException {
      String step = openStep(IdentityFixture.SESSION_TOKEN, 1);
      String image = BASE + "/" + step + "/image/" + asset;
      byte[] tampered = QR_IMAGE.clone();
      tampered[tampered.length - 20] ^= 1;

      Files.write(MEDIA.resolve(storageKey), tampered);
      assertError(
          get(image, IdentityFixture.SESSION_TOKEN),
          503,
          "PAYMENT_QR_INTEGRITY",
          "The payment image could not be verified");
      Files.delete(MEDIA.resolve(storageKey));
      assertError(
          get(image, IdentityFixture.SESSION_TOKEN),
          503,
          "PAYMENT_QR_INTEGRITY",
          "The payment image could not be verified");
    }
  }

  /** Real responses checked against the published contract, api/openapi/ordering.yaml. */
  @Test
  void answersMatchThePublishedContract() {
    ResultMatcher matchesContract =
        openApi().isValid(Path.of("..", "api", "openapi", "ordering.yaml").toUri().toString());
    String step = openStep(IdentityFixture.SESSION_TOKEN, 2);

    for (String path :
        List.of(
            BASE,
            BASE + "/" + step,
            BASE + "/" + UUID.randomUUID(),
            BASE + "/" + step + "/image/" + asset,
            BASE + "/" + step + "/download/" + asset,
            BASE + "/" + step + "/image/" + UUID.randomUUID(),
            "/api/payment-qr/availability")) {
      assertThat(get(path, IdentityFixture.SESSION_TOKEN)).matches(matchesContract);
    }
    assertThat(mvc.get().uri(BASE).exchange()).hasStatus(401).matches(matchesContract);
    MvcTestResult finished = finish(step, IdentityFixture.SESSION_TOKEN).exchange();
    identity.sync();
    assertThat(finished).hasStatusOk().matches(matchesContract);
    assertThat(get(BASE + "/" + step, IdentityFixture.SESSION_TOKEN)).matches(matchesContract);
    assertThat(get(BASE, IdentityFixture.SESSION_TOKEN)).matches(matchesContract);
    assertThat(finish(UUID.randomUUID().toString(), IdentityFixture.SESSION_TOKEN))
        .hasStatus(404)
        .matches(matchesContract);
  }

  /** Quotes {@code boxes} boxes and submits the quote, which opens a payment step. */
  private String openStep(String sessionToken, int boxes) {
    Cookie session = new Cookie(SESSION_COOKIE, sessionToken);
    MvcTestResult quote =
        mvc.post()
            .uri("/api/orders/quote")
            .header("Origin", ORIGIN)
            .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
            .cookie(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"items\":[{\"productId\":\"%s\",\"unit\":\"BOX\",\"quantity\":%d}],\"fulfillment\":%s}"
                    .formatted(product, boxes, STORE_PICKUP))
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
    assertThat((String) JsonPath.read(body(submitted), "$.outcome")).isEqualTo("PAYMENT");
    return JsonPath.read(body(submitted), "$.id");
  }

  private MvcTestResult get(String path, String sessionToken) {
    MvcTestResult result =
        mvc.get().uri(path).cookie(new Cookie(SESSION_COOKIE, sessionToken)).exchange();
    identity.sync();
    return result;
  }

  private MockMvcTester.MockMvcRequestBuilder finish(String step, String sessionToken) {
    return mvc.post()
        .uri(BASE + "/" + step + "/finalize")
        .header("Origin", ORIGIN)
        .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
        .cookie(new Cookie(SESSION_COOKIE, sessionToken))
        .contentType(MediaType.APPLICATION_JSON)
        .content("{}");
  }

  /** Records a stored payment QR image and makes it the shop's active one. */
  private UUID activateQr(String key, String sha256, int sizeBytes) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO payment_qr_assets (id, storage_key, sha256, size_bytes, width, height,
              created_by_id)
            VALUES (?, ?, ?, ?, 600, 600, ?)
            """)
        .params(id, key, sha256, sizeBytes, admin)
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

  private long count(String table) {
    return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
  }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private static Path temporaryDirectory() {
    try {
      Path directory = Files.createTempDirectory("obo-media-test");
      directory.toFile().deleteOnExit();
      return directory;
    } catch (IOException failure) {
      throw new IllegalStateException(failure);
    }
  }
}
