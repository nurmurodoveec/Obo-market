package uz.obo.platform.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;
import static uz.obo.platform.testing.ApiResults.body;

import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;

/**
 * The catalog at the viewer's prices ({@code /api/catalog/products}), through HTTP on PostgreSQL:
 * who sees which prices, and what a session cookie that is not live is answered.
 *
 * <p>The chocolate is type A: 12 blocks of 60 pieces; retail box 190 000 and block 16 000,
 * wholesale box 150 000 and block 13 000. The wafers are type B: 60 pieces in a box; retail box 16
 * 000, wholesale box 12 000, no piece price of their own. The shop lists the wafers' packages as
 * piece, then box.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PricedCatalogApiIT {

  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String RETAIL_CHOCOLATE =
      """
      {"currency": "UZS", "informationalPiecePriceUzs": "267",
       "prices": [{"unit": "BOX", "priceUzs": "190000"}, {"unit": "BLOCK", "priceUzs": "16000"}]}
      """;
  private static final String RETAIL_WAFERS =
      """
      {"currency": "UZS", "informationalPiecePriceUzs": "267",
       "prices": [{"unit": "PIECE", "priceUzs": "267"}, {"unit": "BOX", "priceUzs": "16000"}]}
      """;

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;

  CatalogFixture catalog;
  IdentityFixture identity;
  UUID category;
  UUID chocolate;
  UUID wafers;

  @BeforeEach
  void storeTwoProducts() {
    catalog = new CatalogFixture(jdbc);
    identity = new IdentityFixture(jdbc, entityManager);
    category = catalog.category("Сладости", 10);
    chocolate =
        catalog
            .typeA("PRICED-CH", category)
            .names("А шоколад", "Shokolad")
            .wholesale(150_000, 13_000L)
            .create();
    wafers =
        catalog
            .typeB("PRICED-WF", category)
            .names("Б вафли", "Vafli")
            .allowedUnits("{PIECE,BOX}")
            .wholesale(12_000, null)
            .create();
  }

  @Nested
  class WhoSeesWhichPrices {

    @Test
    void aGuestSeesRetailPrices() {
      assertPricing(product(chocolate, null), RETAIL_CHOCOLATE);
      assertPricing(product(wafers, null), RETAIL_WAFERS);
    }

    @Test
    void aCustomerWhoIsNotApprovedSeesRetailPricesEvenWithAPersonalPriceOnRecord() {
      UUID user = identity.customer("+998907770101", "Chakana mijoz");
      catalog.personalPrice(identity.customerId(user), chocolate, "A", "BLOCK", 9_000);
      identity.liveSession(user);

      assertPricing(product(chocolate, IdentityFixture.SESSION_TOKEN), RETAIL_CHOCOLATE);
      assertPricing(product(wafers, IdentityFixture.SESSION_TOKEN), RETAIL_WAFERS);
    }

    @Test
    void anApprovedCustomerSeesWholesalePrices() {
      signInApproved("+998907770102");

      assertPricing(
          product(chocolate, IdentityFixture.SESSION_TOKEN),
          """
          {"currency": "UZS", "informationalPiecePriceUzs": "217",
           "prices": [{"unit": "BOX", "priceUzs": "150000"}, {"unit": "BLOCK", "priceUzs": "13000"}]}
          """);
      assertPricing(
          product(wafers, IdentityFixture.SESSION_TOKEN),
          """
          {"currency": "UZS", "informationalPiecePriceUzs": "200",
           "prices": [{"unit": "PIECE", "priceUzs": "200"}, {"unit": "BOX", "priceUzs": "12000"}]}
          """);
    }

    @Test
    void aPersonalPriceReplacesTheWholesalePriceOfItsPackageOnly() {
      UUID customer = signInApproved("+998907770103");
      catalog.personalPrice(customer, chocolate, "A", "BLOCK", 12_000);

      // The block is personal, the box stays wholesale; a piece is worked out from the block.
      assertPricing(
          product(chocolate, IdentityFixture.SESSION_TOKEN),
          """
          {"currency": "UZS", "informationalPiecePriceUzs": "200",
           "prices": [{"unit": "BOX", "priceUzs": "150000"}, {"unit": "BLOCK", "priceUzs": "12000"}]}
          """);
    }

    @Test
    void aPersonalBoxPriceAlsoSetsThePieceWorkedOutFromTheBox() {
      UUID customer = signInApproved("+998907770104");
      catalog.personalPrice(customer, wafers, "B", "BOX", 9_000);

      assertPricing(
          product(wafers, IdentityFixture.SESSION_TOKEN),
          """
          {"currency": "UZS", "informationalPiecePriceUzs": "150",
           "prices": [{"unit": "PIECE", "priceUzs": "150"}, {"unit": "BOX", "priceUzs": "9000"}]}
          """);
    }

    @Test
    void aPersonalPiecePriceIsThePiecePriceAndLeavesTheBoxAlone() {
      UUID customer = signInApproved("+998907770105");
      catalog.personalPrice(customer, wafers, "B", "PIECE", 170);

      assertPricing(
          product(wafers, IdentityFixture.SESSION_TOKEN),
          """
          {"currency": "UZS", "informationalPiecePriceUzs": "170",
           "prices": [{"unit": "PIECE", "priceUzs": "170"}, {"unit": "BOX", "priceUzs": "12000"}]}
          """);
    }

    @Test
    void anotherCustomersPersonalPriceIsNotShown() {
      UUID other = identity.customer("+998907770106", "Boshqa mijoz");
      identity.approveWholesale(other);
      catalog.personalPrice(identity.customerId(other), chocolate, "A", "BLOCK", 1_000);
      signInApproved("+998907770107");

      assertThat(product(chocolate, IdentityFixture.SESSION_TOKEN))
          .bodyJson()
          .extractingPath("$.item.pricing.prices[1].priceUzs")
          .isEqualTo("13000");
    }

    @Test
    void staffSeeRetailPrices() {
      identity.liveSession(identity.employee("priced-seller", "Sotuvchi"));
      assertPricing(product(chocolate, IdentityFixture.SESSION_TOKEN), RETAIL_CHOCOLATE);
    }

    @Test
    void theAdministratorSeesRetailPrices() {
      identity.liveSession(identity.admin("priced-owner"));
      assertPricing(product(wafers, IdentityFixture.SESSION_TOKEN), RETAIL_WAFERS);
    }

    @Test
    void theProductIsOtherwiseWhatThePublicCatalogShows() {
      String open = body(mvc.get().uri("/api/products/{id}", chocolate).exchange());
      assertThat(product(chocolate, null)).hasStatusOk().bodyJson().isStrictlyEqualTo(open);
    }
  }

  @Nested
  class ThePage {

    @Test
    void pricesEachProductForTheViewer() {
      UUID customer = signInApproved("+998907770108");
      catalog.personalPrice(customer, wafers, "B", "BOX", 9_000);

      MvcTestResult page =
          mvc.get()
              .uri("/api/catalog/products")
              .param("category", category.toString())
              .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .exchange();

      assertThat(page).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(page)
          .bodyJson()
          .extractingPath("$.pagination")
          .asMap()
          .containsEntry("total", 2)
          .containsEntry("page", 1);
      assertThat(page).bodyJson().extractingPath("$.items[0].id").isEqualTo(chocolate.toString());
      assertThat(page)
          .bodyJson()
          .extractingPath("$.items[0].pricing.prices[0].priceUzs")
          .isEqualTo("150000");
      assertThat(page).bodyJson().extractingPath("$.items[1].id").isEqualTo(wafers.toString());
      assertThat(page)
          .bodyJson()
          .extractingPath("$.items[1].pricing.prices[1].priceUzs")
          .isEqualTo("9000");
    }

    @Test
    void searchesAndPagesLikeThePublicCatalog() {
      MvcTestResult page =
          mvc.get()
              .uri("/api/catalog/products")
              .param("query", "priced-wf")
              .param("page", "1")
              .param("limit", "1")
              .param("active", "true")
              .exchange();

      assertThat(page).hasStatusOk();
      assertThat(page).bodyJson().extractingPath("$.items[0].id").isEqualTo(wafers.toString());
      assertThat(page).bodyJson().extractingPath("$.pagination.total").isEqualTo(1);
    }

    @Test
    void refusesAParameterItDoesNotKnow() {
      assertError(
          mvc.get().uri("/api/catalog/products").param("tier", "WHOLESALE").exchange(),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
    }
  }

  @Nested
  class WhatIsNotOnSale {

    @Test
    void isNotFound() {
      UUID withdrawn = catalog.typeB("PRICED-OFF", category).inactive().create();
      UUID closed = catalog.category("Закрыто", "Yopiq", null, null, 20, false);
      UUID inClosed = catalog.typeB("PRICED-CLOSED", closed).create();
      signInApproved("+998907770109");

      for (UUID id : new UUID[] {withdrawn, inClosed, UUID.randomUUID()}) {
        assertError(
            product(id, IdentityFixture.SESSION_TOKEN),
            404,
            "NOT_FOUND",
            "The catalog record was not found");
        assertError(
            quote(id, "BOX", "1", null), 404, "NOT_FOUND", "The catalog record was not found");
      }
    }

    @Test
    void aProductAddressTakesNoParameters() {
      assertError(
          mvc.get().uri("/api/catalog/products/{id}", chocolate).param("unit", "BOX").exchange(),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
      assertError(
          mvc.get().uri("/api/catalog/products/{id}", "not-an-id").exchange(),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
    }
  }

  @Nested
  class ThePriceOfAQuantity {

    @Test
    void isRetailForAGuest() {
      assertThat(quote(chocolate, "BLOCK", "3", null))
          .hasStatusOk()
          .bodyJson()
          .isStrictlyEqualTo(
              """
              {"unit": "BLOCK", "currency": "UZS", "quantity": "3", "unitPriceUzs": "16000",
               "lineTotalUzs": "48000"}
              """);
    }

    @Test
    void isThePersonalPriceForTheCustomerItWasAgreedWith() {
      UUID customer = signInApproved("+998907770110");
      catalog.personalPrice(customer, chocolate, "A", "BLOCK", 12_000);

      assertThat(quote(chocolate, "BLOCK", "3", IdentityFixture.SESSION_TOKEN))
          .hasStatusOk()
          .bodyJson()
          .isStrictlyEqualTo(
              """
              {"unit": "BLOCK", "currency": "UZS", "quantity": "3", "unitPriceUzs": "12000",
               "lineTotalUzs": "36000"}
              """);
      // The box has no personal price: wholesale.
      assertThat(quote(chocolate, "BOX", "2", IdentityFixture.SESSION_TOKEN))
          .bodyJson()
          .extractingPath("$.lineTotalUzs")
          .isEqualTo("300000");
    }

    @Test
    void refusesAPackageTheProductIsNotSoldIn() {
      UUID boxesOnly = catalog.typeB("PRICED-BOX", category).allowedUnits("{BOX}").create();

      assertError(
          quote(chocolate, "PIECE", "1", null),
          400,
          "UNSUPPORTED_UNIT",
          "This sales unit is not allowed");
      assertError(
          quote(boxesOnly, "PIECE", "1", null),
          400,
          "UNSUPPORTED_UNIT",
          "This sales unit is not allowed");
    }

    @Test
    void refusesAQuantityOrUnitThatIsNotInTheDocumentedForm() {
      for (String[] wrong :
          new String[][] {{"BOX", "0"}, {"BOX", "1.5"}, {"BOX", "12345678901"}, {"CRATE", "1"}}) {
        assertError(
            quote(chocolate, wrong[0], wrong[1], null),
            400,
            "INVALID_REQUEST",
            "The request is invalid");
      }
      assertError(
          mvc.get().uri("/api/catalog/products/{id}/price", chocolate).exchange(),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
    }
  }

  @Nested
  class ASessionCookieThatIsNotLive {

    @Test
    void unusedForTooLongIsRefusedAndNeverReadAsAGuest() {
      UUID user = identity.customer("+998907770111", "Eski sessiya");
      identity.session(user, "i".repeat(43), Duration.ofHours(1), Duration.ofMinutes(31));

      assertRefusedEverywhere("i".repeat(43));
    }

    @Test
    void ofASessionThatWasSignedOutIsRefused() {
      identity.liveSession(identity.customer("+998907770116", "Chiqqan mijoz"));
      jdbc.sql("UPDATE auth_sessions SET revoked_at = now() WHERE csrf_token = ?")
          .param(IdentityFixture.CSRF_TOKEN)
          .update();
      identity.sync();

      assertRefusedEverywhere(IdentityFixture.SESSION_TOKEN);
    }

    @Test
    void thatNoSessionHasOrThatIsNotATokenIsRefused() {
      assertRefusedEverywhere("u".repeat(43));
      assertRefusedEverywhere("short");
    }

    @Test
    void ofACustomersAccountWithNoCustomerRecordIsForbidden() {
      UUID user = identity.customer("+998907770117", "Yozuvsiz");
      identity.liveSession(user);
      jdbc.sql("DELETE FROM customers WHERE user_id = ?").param(user).update();
      identity.sync();

      assertError(
          product(chocolate, IdentityFixture.SESSION_TOKEN),
          403,
          "FORBIDDEN",
          "Customer access is unavailable");
    }

    @Test
    void sentTwiceIsRefused() {
      identity.liveSession(identity.customer("+998907770112", "Ikki cookie"));

      assertUnauthenticated(
          mvc.get()
              .uri("/api/catalog/products/{id}", chocolate)
              .cookie(
                  new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN),
                  new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .exchange());
    }

    @Test
    void ofADisabledAccountIsRefused() {
      UUID user = identity.customer("+998907770113", "O‘chirilgan");
      identity.liveSession(user);
      identity.disable(user);

      assertUnauthenticated(product(chocolate, IdentityFixture.SESSION_TOKEN));
    }

    @Test
    void ofAUserWhoMustFirstChangeATemporaryPasswordIsRefused() {
      identity.liveSession(identity.customerWithTemporaryPassword("+998907770114"));

      assertError(
          product(chocolate, IdentityFixture.SESSION_TOKEN),
          403,
          "PASSWORD_CHANGE_REQUIRED",
          "A password change is required");
    }

    @Test
    void doesNotTroubleThePublicCatalogWhichAlwaysShowsRetailPrices() {
      UUID customer = signInApproved("+998907770115");
      catalog.personalPrice(customer, chocolate, "A", "BLOCK", 12_000);

      for (String token : new String[] {IdentityFixture.SESSION_TOKEN, "u".repeat(43)}) {
        assertThat(
                mvc.get()
                    .uri("/api/products/{id}", chocolate)
                    .cookie(new Cookie(SESSION_COOKIE, token)))
            .hasStatusOk()
            .bodyJson()
            .extractingPath("$.item.pricing.prices[1].priceUzs")
            .isEqualTo("16000");
      }
    }
  }

  /** A customer approved for wholesale prices, signed in; the id of the customer record. */
  private UUID signInApproved(String phone) {
    UUID user = identity.customer(phone, "Ulgurji mijoz");
    identity.approveWholesale(user);
    identity.liveSession(user);
    return identity.customerId(user);
  }

  private MvcTestResult product(UUID id, String sessionToken) {
    MockMvcTester.MockMvcRequestBuilder request = mvc.get().uri("/api/catalog/products/{id}", id);
    return (sessionToken == null
            ? request
            : request.cookie(new Cookie(SESSION_COOKIE, sessionToken)))
        .exchange();
  }

  private MvcTestResult quote(UUID id, String unit, String quantity, String sessionToken) {
    MockMvcTester.MockMvcRequestBuilder request =
        mvc.get()
            .uri("/api/catalog/products/{id}/price", id)
            .param("unit", unit)
            .param("quantity", quantity);
    return (sessionToken == null
            ? request
            : request.cookie(new Cookie(SESSION_COOKIE, sessionToken)))
        .exchange();
  }

  private static void assertPricing(MvcTestResult result, String expected) {
    assertThat(result)
        .hasStatusOk()
        .bodyJson()
        .extractingPath("$.item.pricing")
        .asMap()
        .satisfies(pricing ->
            org.skyscreamer.jsonassert.JSONAssert.assertEquals(
                expected, new org.json.JSONObject(pricing), true));
  }

  private void assertRefusedEverywhere(String token) {
    assertUnauthenticated(product(chocolate, token));
    assertUnauthenticated(quote(chocolate, "BOX", "1", token));
    assertUnauthenticated(
        mvc.get()
            .uri("/api/catalog/products")
            .cookie(new Cookie(SESSION_COOKIE, token))
            .exchange());
  }

  private static void assertUnauthenticated(MvcTestResult result) {
    assertError(result, 401, "UNAUTHENTICATED", "Authentication is required");
  }
}
