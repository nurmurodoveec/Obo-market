package uz.obo.platform.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;
import static uz.obo.platform.testing.ApiResults.body;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.catalog.application.CatalogManagementService;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.identity.application.AuthService;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;

/**
 * The administrator agreeing prices with single customers, end to end against PostgreSQL: three
 * endpoints at the running system's addresses, with its answers.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PersonalPricesApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String OTHER_TOKEN = "t".repeat(43);
  private static final String INVALID = "The request is invalid";
  private static final String MISSING = "The catalog record was not found";
  private static final String CHANGED = "The catalog record changed; reload it before saving";
  private static final String NO_SUCH_PACKAGE =
      "This product does not support this independent price unit";
  private static final String NO_PIECE_PRICE = "Derived piece price must remain positive";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired CatalogManagementService management;
  @Autowired AuthService auth;

  IdentityFixture identity;
  CatalogFixture catalog;
  UUID admin;
  UUID customerUser;
  UUID customer;

  /** Type A: a box of 12 blocks of 60 pieces. */
  UUID bar;

  /** Type B: a box of 60 pieces. */
  UUID wafers;

  @BeforeEach
  void signInTheAdministrator() {
    identity = new IdentityFixture(jdbc, entityManager);
    catalog = new CatalogFixture(jdbc);
    admin = identity.admin("owner");
    identity.liveSession(admin);
    customerUser = identity.customer("+998901234567", "Baraka savdo");
    customer = identity.customerId(customerUser);
    UUID chocolate = catalog.category("Шоколад", 10);
    bar = catalog.typeA("CH-001", chocolate).create();
    wafers = catalog.typeB("WF-001", chocolate).create();
    identity.sync();
  }

  @Nested
  class WhoMayAgreePrices {

    @Test
    void aGuestIsAskedToSignIn() {
      assertError(
          mvc.get().uri(prices(customer)).exchange(),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
    }

    @Test
    void anEmployeeAndTheCustomerThemselvesAreRefused() {
      UUID employee = identity.employee("dilnoza.kassa", "Dilnoza");
      for (UUID notTheAdministrator : List.of(employee, customerUser)) {
        identity.session(notTheAdministrator, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);

        assertThat(get(prices(customer), OTHER_TOKEN)).hasStatus(403);
        assertThat(send(mvc.put().uri(price(bar, "BOX")), OTHER_TOKEN, agreement("170000", null)))
            .hasStatus(403);
        assertThat(send(mvc.delete().uri(price(bar, "BOX")), OTHER_TOKEN, "{\"version\":1}"))
            .hasStatus(403);
        jdbc.sql("DELETE FROM auth_sessions WHERE token_hash = ?")
            .param(Tokens.sha256(OTHER_TOKEN))
            .update();
      }
      assertThat(count("customer_price_overrides")).isZero();
    }

    @Test
    void whoeverIsNotTheAdministratorIsRefusedBeforeAnythingIsLookedAt() {
      UUID employee = identity.employee("dilnoza.kassa", "Dilnoza");
      identity.session(employee, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);

      // Neither a customer that does not exist nor a body that makes no sense is told apart.
      assertThat(get(prices(UUID.randomUUID()), OTHER_TOKEN)).hasStatus(403);
      assertThat(get("/api/admin/customers/not-an-id/price-overrides", OTHER_TOKEN)).hasStatus(403);
      assertThat(send(mvc.put().uri(price(bar, "CRATE")), OTHER_TOKEN, "{}")).hasStatus(403);
    }

    @Test
    void theOperationItselfChecksAgainThatTheSessionIsTheAdministrators() {
      catalog.personalPrice(customer, bar, "A", "BOX", 170_000);
      UUID employee = identity.employee("dilnoza.kassa", "Dilnoza");
      identity.session(employee, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);
      identity.sync();
      AuthenticatedSession notTheAdministrator = auth.authenticate(OTHER_TOKEN, Set.of(), false);

      assertFailsWith(
          ErrorCode.FORBIDDEN, () -> management.personalPrices(notTheAdministrator, customer));
      assertFailsWith(
          ErrorCode.FORBIDDEN,
          () ->
              management.agreePersonalPrice(
                  notTheAdministrator, customer, bar, SaleUnit.BOX, Uzs.of(1), Optional.of(1)));
      assertFailsWith(
          ErrorCode.FORBIDDEN,
          () ->
              management.withdrawPersonalPrice(
                  notTheAdministrator, customer, bar, SaleUnit.BOX, 1));
      assertThat(storedPrice(bar, "BOX")).isEqualTo(170_000);
      assertThat(count("audit_log")).isZero();
    }

    @Test
    void anAdministratorWhoSignedOutMeanwhileChangesNothing() {
      AuthenticatedSession administrator =
          auth.authenticate(IdentityFixture.SESSION_TOKEN, Set.of(), false);
      auth.signOut(administrator);
      identity.sync();

      assertFailsWith(
          ErrorCode.UNAUTHENTICATED,
          () ->
              management.agreePersonalPrice(
                  administrator, customer, bar, SaleUnit.BOX, Uzs.of(170_000), Optional.empty()));
      assertThat(count("customer_price_overrides")).isZero();
    }

    @Test
    void aChangeNeedsTheSessionsOwnCsrfTokenAndTheShopsOrigin() {
      MvcTestResult withoutToken =
          mvc.put()
              .uri(price(bar, "BOX"))
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_JSON)
              .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .content(agreement("170000", null))
              .exchange();
      MvcTestResult fromElsewhere =
          mvc.delete()
              .uri(price(bar, "BOX"))
              .header("Origin", "https://elsewhere.test")
              .contentType(MediaType.APPLICATION_JSON)
              .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
              .content("{\"version\":1}")
              .exchange();

      assertThat(withoutToken).hasStatus(403);
      assertThat(withoutToken).bodyJson().extractingPath("$.error.code").isEqualTo("CSRF_INVALID");
      assertThat(fromElsewhere).hasStatus(403);
      assertThat(fromElsewhere)
          .bodyJson()
          .extractingPath("$.error.code")
          .isEqualTo("ORIGIN_INVALID");
      assertThat(count("customer_price_overrides")).isZero();
    }
  }

  @Nested
  class TheList {

    @Test
    void aCustomerWithoutPersonalPricesHasAnEmptyList() {
      MvcTestResult result = get(prices(customer));

      assertThat(result).hasStatusOk();
      assertThat(body(result)).isEqualTo("{\"items\":[]}");
    }

    @Test
    void showsEveryPriceOfThatCustomerByProductAndThenByPackage() {
      UUID other = identity.customerId(identity.customer("+998911111111", "Boshqa mijoz"));
      catalog.personalPrice(customer, bar, "A", "BLOCK", 14_500);
      catalog.personalPrice(customer, bar, "A", "BOX", 170_000);
      catalog.personalPrice(customer, wafers, "B", "PIECE", 250);
      catalog.personalPrice(customer, wafers, "B", "BOX", 14_000);
      catalog.personalPrice(other, bar, "A", "BOX", 1);

      String json = body(get(prices(customer)));

      // The database orders ids as their text reads, which is not how Java compares them.
      List<UUID> byId =
          List.of(bar, wafers).stream().sorted(Comparator.comparing(UUID::toString)).toList();
      boolean barFirst = byId.get(0).equals(bar);
      List<String> expected =
          barFirst
              ? List.of("BOX:170000", "BLOCK:14500", "BOX:14000", "PIECE:250")
              : List.of("BOX:14000", "PIECE:250", "BOX:170000", "BLOCK:14500");
      List<Map<String, Object>> items = JsonPath.read(json, "$.items");
      assertThat(items.stream().map(item -> item.get("unit") + ":" + item.get("priceUzs")))
          .containsExactlyElementsOf(expected);
      assertThat(items.stream().map(item -> item.get("productId")))
          .containsExactly(
              byId.get(0).toString(),
              byId.get(0).toString(),
              byId.get(1).toString(),
              byId.get(1).toString());
      // Each price with everything a change needs, and nothing else.
      Map<String, Object> first = items.get(0);
      assertThat(first.keySet())
          .containsExactly("id", "customerId", "productId", "unit", "priceUzs", "version");
      assertThat(first)
          .containsEntry("customerId", customer.toString())
          .containsEntry("version", 1);
      assertThat((String) first.get("id")).matches("[0-9a-f-]{36}");
    }

    @Test
    void thereIsNoListForACustomerWhoDoesNotExist() {
      assertError(get(prices(UUID.randomUUID())), 404, "NOT_FOUND", MISSING);
      // The address takes the customer's profile, not the account they sign in with.
      assertError(get(prices(customerUser)), 404, "NOT_FOUND", MISSING);
    }

    @Test
    void refusesWhatIsNotAnIdAndAQueryItDoesNotKnow() {
      assertError(
          get("/api/admin/customers/not-an-id/price-overrides"), 400, "INVALID_REQUEST", INVALID);
      MvcTestResult withQuery =
          mvc.get()
              .uri(prices(customer))
              .param("page", "2")
              .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .exchange();
      assertError(withQuery, 400, "INVALID_REQUEST", INVALID);
    }
  }

  @Nested
  class AgreeingAPrice {

    @Test
    void aFirstPriceIsStoredWithItsProductsPackTypeAndRecordedInTheAudit() {
      Instant before = Instant.now();

      MvcTestResult result = put(bar, "BLOCK", agreement("14500", null));

      assertThat(result).hasStatusOk();
      Map<String, Object> item = JsonPath.read(body(result), "$.item");
      assertThat(JsonPath.<Map<String, Object>>read(body(result), "$").keySet())
          .containsExactly("item");
      assertThat(item.keySet())
          .containsExactly("id", "customerId", "productId", "unit", "priceUzs", "version");
      assertThat(item)
          .containsEntry("customerId", customer.toString())
          .containsEntry("productId", bar.toString())
          .containsEntry("unit", "BLOCK")
          .containsEntry("priceUzs", "14500")
          .containsEntry("version", 1);
      Map<String, Object> stored =
          jdbc.sql(
                  """
                  SELECT id::text AS id, customer_id, product_id, pack_type::text AS pack_type,
                      unit::text AS unit, special_price_uzs, version, created_at, updated_at
                  FROM customer_price_overrides
                  """)
              .query()
              .singleRow();
      assertThat(stored)
          .containsEntry("id", item.get("id"))
          .containsEntry("customer_id", customer)
          .containsEntry("product_id", bar)
          .containsEntry("pack_type", "A")
          .containsEntry("unit", "BLOCK")
          .containsEntry("special_price_uzs", 14_500L)
          .containsEntry("version", 1);
      assertThat(stored.get("created_at")).isEqualTo(stored.get("updated_at"));
      assertThat(((java.sql.Timestamp) stored.get("created_at")).toInstant())
          .isBetween(before.minusMillis(1), Instant.now());

      Map<String, Object> audit = lastAudit();
      assertThat(audit)
          .containsEntry("actor_id", admin)
          .containsEntry("actor_role", "ADMIN")
          .containsEntry("action", "CATALOG_OVERRIDE_SET")
          .containsEntry("entity_type", "CATALOG")
          .containsEntry("entity_id", item.get("id"))
          .containsEntry("before", null);
      assertThat(readJson((String) audit.get("after"))).isEqualTo(item);
      assertThat(count("audit_log")).isEqualTo(1);
    }

    @Test
    void agreeingAPriceWritesToTheProductsRowSoThatAChangeOfTheProductCannotPassItBy() {
      String before = rowVersionOf(bar);

      assertThat(put(bar, "BLOCK", agreement("14500", null))).hasStatusOk();

      // A new version of the row, with nothing in it changed: see PersonalPriceOrderingIT.
      assertThat(rowVersionOf(bar)).isNotEqualTo(before);
      assertThat(
              jdbc.sql("SELECT version FROM products WHERE id = ?")
                  .param(bar)
                  .query(Integer.class)
                  .single())
          .isEqualTo(1);
      // Withdrawing a price can break no rule of the product, and leaves its row alone.
      String agreed = rowVersionOf(bar);
      assertThat(delete(bar, "BLOCK", "{\"version\":1}")).hasStatusOk();
      assertThat(rowVersionOf(bar)).isEqualTo(agreed);
    }

    @Test
    void theCustomerPaysTheAgreedPriceFromThenOn() {
      identity.approveWholesale(customerUser);
      identity.session(customerUser, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);
      String cart =
          "{\"items\":[{\"productId\":\"%s\",\"unit\":\"BLOCK\",\"quantity\":2}]}".formatted(bar);
      String listPrice = unitPriceInAQuote(cart);

      assertThat(put(bar, "BLOCK", agreement("14500", null))).hasStatusOk();

      assertThat(listPrice).isNotEqualTo("14500");
      assertThat(unitPriceInAQuote(cart)).isEqualTo("14500");

      assertThat(delete(bar, "BLOCK", "{\"version\":1}")).hasStatusOk();
      assertThat(unitPriceInAQuote(cart)).isEqualTo(listPrice);
    }

    @Test
    void aChangeNamesTheVersionItWasDecidedOnAndMovesItOn() {
      String id = JsonPath.read(body(put(wafers, "BOX", agreement("14000", null))), "$.item.id");
      catalog.personalPrice(customer, wafers, "B", "PIECE", 250);
      catalog.personalPrice(customer, bar, "A", "BOX", 170_000);
      jdbc.sql(
              "UPDATE customer_price_overrides SET created_at = created_at - interval '1 day',"
                  + " updated_at = updated_at - interval '1 day'")
          .update();
      Instant createdAt = timestamp("created_at", id);

      MvcTestResult result = put(wafers, "BOX", agreement("13500", 1));

      assertThat(result).hasStatusOk();
      Map<String, Object> item = JsonPath.read(body(result), "$.item");
      assertThat(item)
          .containsEntry("id", id)
          .containsEntry("priceUzs", "13500")
          .containsEntry("version", 2);
      assertThat(storedPrice(wafers, "BOX")).isEqualTo(13_500);
      assertThat(storedVersion(wafers, "BOX")).isEqualTo(2);
      // The customer's other prices are as they were.
      assertThat(storedPrice(wafers, "PIECE")).isEqualTo(250);
      assertThat(storedVersion(wafers, "PIECE")).isEqualTo(1);
      assertThat(storedPrice(bar, "BOX")).isEqualTo(170_000);
      assertThat(count("customer_price_overrides")).isEqualTo(3);
      // The price is the same record, a day old; only its last change is of now.
      assertThat(timestamp("created_at", id)).isEqualTo(createdAt);
      assertThat(timestamp("updated_at", id)).isAfter(createdAt.plus(Duration.ofHours(23)));

      Map<String, Object> audit = lastAudit();
      assertThat(audit)
          .containsEntry("action", "CATALOG_OVERRIDE_SET")
          .containsEntry("entity_id", id);
      assertThat(readJson((String) audit.get("before")))
          .isEqualTo(Map.of("priceUzs", "14000", "version", 1));
      assertThat(readJson((String) audit.get("after"))).isEqualTo(item);
    }

    @Test
    void whoeverDecidedOnAnotherVersionIsToldToLookAgain() {
      // a first agreement that names a version: there is nothing of that version
      assertError(put(bar, "BOX", agreement("170000", 1)), 409, "VERSION_CONFLICT", CHANGED);
      assertThat(count("customer_price_overrides")).isZero();

      catalog.personalPrice(customer, bar, "A", "BOX", 170_000);
      // somebody agreed a price meanwhile: this is no first agreement any more
      assertError(put(bar, "BOX", agreement("160000", null)), 409, "VERSION_CONFLICT", CHANGED);
      // and it is at version 1, not 2
      assertError(put(bar, "BOX", agreement("160000", 2)), 409, "VERSION_CONFLICT", CHANGED);
      assertThat(storedPrice(bar, "BOX")).isEqualTo(170_000);
      assertThat(count("audit_log")).isZero();
    }

    @Test
    void thereMustBeSuchACustomerAndSuchAProduct() {
      assertError(
          send(mvc.put().uri(price(UUID.randomUUID(), bar, "BOX")), agreement("170000", null)),
          404,
          "NOT_FOUND",
          MISSING);
      assertError(
          send(mvc.put().uri(price(customerUser, bar, "BOX")), agreement("170000", null)),
          404,
          "NOT_FOUND",
          MISSING);
      assertError(
          put(UUID.randomUUID(), "BOX", agreement("170000", null)), 404, "NOT_FOUND", MISSING);
      assertThat(count("customer_price_overrides")).isZero();
    }

    @Test
    void onlyAPackageTheProductHasItsOwnPriceForCanHaveAPersonalOne() {
      assertError(
          put(bar, "PIECE", agreement("300", null)), 400, "UNSUPPORTED_UNIT", NO_SUCH_PACKAGE);
      assertError(
          put(wafers, "BLOCK", agreement("15000", null)), 400, "UNSUPPORTED_UNIT", NO_SUCH_PACKAGE);
      assertThat(put(bar, "BOX", agreement("170000", null))).hasStatusOk();
      assertThat(put(bar, "BLOCK", agreement("14500", null))).hasStatusOk();
      assertThat(put(wafers, "BOX", agreement("14000", null))).hasStatusOk();
      assertThat(put(wafers, "PIECE", agreement("250", null))).hasStatusOk();
      assertThat(count("customer_price_overrides")).isEqualTo(4);
      catalog.verifyIntegrity();
    }

    @Test
    void anAgreedPriceMustLeaveAPieceWorthOneSom() {
      // a block of 60 pieces, a box of 60 pieces: 30 so'm is the least
      assertError(put(bar, "BLOCK", agreement("29", null)), 400, "INVALID_MONEY", NO_PIECE_PRICE);
      assertError(put(wafers, "BOX", agreement("29", null)), 400, "INVALID_MONEY", NO_PIECE_PRICE);
      assertThat(count("customer_price_overrides")).isZero();

      assertThat(put(bar, "BLOCK", agreement("30", null))).hasStatusOk();
      assertThat(put(wafers, "BOX", agreement("30", null))).hasStatusOk();
      // no piece is worked out from the box of a type-A product, or from a piece
      assertThat(put(bar, "BOX", agreement("1", null))).hasStatusOk();
      assertThat(put(wafers, "PIECE", agreement("1", null))).hasStatusOk();
      // the database, which checks the same at the end of the transaction, agrees
      catalog.verifyIntegrity();
    }

    @Test
    void anArchivedProductCanStillBeGivenAPrice() {
      UUID archived = catalog.typeB("OLD-001", catalog.category("Архив", 90)).inactive().create();

      assertThat(put(archived, "BOX", agreement("14000", null))).hasStatusOk();
    }

    @Test
    void refusesAnAddressOrABodyItDoesNotUnderstand() {
      for (String unit : List.of("CRATE", "box", "Box", "BOX ", "")) {
        MvcTestResult result =
            send(
                mvc.put().uri(prices(customer) + "/" + bar + "/" + unit),
                agreement("170000", null));
        assertThat(result.getResponse().getStatus()).as(unit).isIn(400, 404, 405);
      }
      assertError(put(bar, "CRATE", agreement("170000", null)), 400, "INVALID_REQUEST", INVALID);
      assertError(
          send(mvc.put().uri(prices(customer) + "/not-an-id/BOX"), agreement("170000", null)),
          400,
          "INVALID_REQUEST",
          INVALID);
      for (String body :
          List.of(
              "{}",
              "{\"priceUzs\":\"170000\"}",
              "{\"version\":null}",
              "{\"priceUzs\":\"170000\",\"version\":null,\"unit\":\"BOX\"}",
              "{\"priceUzs\":170000,\"version\":null}",
              "{\"priceUzs\":\"0\",\"version\":null}",
              "{\"priceUzs\":\"-5\",\"version\":null}",
              "{\"priceUzs\":\"017\",\"version\":null}",
              "{\"priceUzs\":\"170 000\",\"version\":null}",
              "{\"priceUzs\":\"1.5\",\"version\":null}",
              "{\"priceUzs\":\"99999999999999999999\",\"version\":null}",
              "{\"priceUzs\":\"9223372036854775808\",\"version\":null}",
              "{\"priceUzs\":\"170000\",\"version\":0}",
              "{\"priceUzs\":\"170000\",\"version\":-1}",
              "{\"priceUzs\":\"170000\",\"version\":\"1\"}",
              "{\"priceUzs\":\"170000\",\"version\":1.5}",
              "[]")) {
        MvcTestResult result = put(bar, "BOX", body);
        assertThat(result).as(body).hasStatus(400);
        assertThat(result).bodyJson().extractingPath("$.error.code").isEqualTo("INVALID_REQUEST");
      }
      MvcTestResult withQuery =
          mvc.put()
              .uri(price(bar, "BOX"))
              .param("force", "true")
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_JSON)
              .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
              .content(agreement("170000", null))
              .exchange();
      assertError(withQuery, 400, "INVALID_REQUEST", INVALID);
      assertThat(count("customer_price_overrides")).isZero();
    }

    @Test
    void takesTheLargestAmountThatCanBeStored() {
      assertThat(put(bar, "BOX", agreement("9223372036854775807", null))).hasStatusOk();
      assertThat(storedPrice(bar, "BOX")).isEqualTo(Long.MAX_VALUE);
    }
  }

  @Nested
  class WithdrawingAPrice {

    @Test
    void thePriceIsGoneAndTheAuditSaysWhatItWas() {
      String id = JsonPath.read(body(put(bar, "BLOCK", agreement("14500", null))), "$.item.id");
      catalog.personalPrice(customer, bar, "A", "BOX", 170_000);

      MvcTestResult result = delete(bar, "BLOCK", "{\"version\":1}");

      assertThat(result).hasStatusOk();
      assertThat(body(result)).isEqualTo("{\"ok\":true}");
      assertThat(count("customer_price_overrides")).isEqualTo(1);
      assertThat(storedPrice(bar, "BOX")).isEqualTo(170_000);
      Map<String, Object> audit = lastAudit();
      assertThat(audit)
          .containsEntry("actor_id", admin)
          .containsEntry("action", "CATALOG_OVERRIDE_DELETED")
          .containsEntry("entity_type", "CATALOG")
          .containsEntry("entity_id", id);
      assertThat(readJson((String) audit.get("before")))
          .isEqualTo(
              Map.of(
                  "customerId",
                  customer.toString(),
                  "productId",
                  bar.toString(),
                  "unit",
                  "BLOCK",
                  "priceUzs",
                  "14500",
                  "version",
                  1));
      assertThat(readJson((String) audit.get("after"))).isEqualTo(Map.of("deleted", true));
      catalog.verifyIntegrity();
    }

    @Test
    void whoeverDecidedOnAnotherVersionIsToldToLookAgain() {
      catalog.personalPrice(customer, bar, "A", "BOX", 170_000);

      assertError(delete(bar, "BOX", "{\"version\":2}"), 409, "VERSION_CONFLICT", CHANGED);
      assertThat(storedPrice(bar, "BOX")).isEqualTo(170_000);
      assertThat(count("audit_log")).isZero();
    }

    @Test
    void thereIsNothingToWithdrawWhereNoPriceWasAgreed() {
      catalog.personalPrice(customer, bar, "A", "BOX", 170_000);
      UUID other = identity.customerId(identity.customer("+998911111111", "Boshqa mijoz"));

      // another package, another product, another customer
      assertError(delete(bar, "BLOCK", "{\"version\":1}"), 404, "NOT_FOUND", MISSING);
      assertError(delete(wafers, "BOX", "{\"version\":1}"), 404, "NOT_FOUND", MISSING);
      assertError(
          send(mvc.delete().uri(price(other, bar, "BOX")), "{\"version\":1}"),
          404,
          "NOT_FOUND",
          MISSING);
      assertThat(count("customer_price_overrides")).isEqualTo(1);
    }

    @Test
    void refusesABodyItDoesNotUnderstand() {
      catalog.personalPrice(customer, bar, "A", "BOX", 170_000);

      for (String body :
          List.of(
              "{}", "{\"version\":0}", "{\"version\":\"1\"}", "{\"version\":1,\"force\":true}")) {
        assertError(delete(bar, "BOX", body), 400, "INVALID_REQUEST", INVALID);
      }
      assertError(delete(bar, "CRATE", "{\"version\":1}"), 400, "INVALID_REQUEST", INVALID);
      assertThat(count("customer_price_overrides")).isEqualTo(1);
    }

    @Test
    void aProductWhosePersonalPricesAreAllWithdrawnCanChangeItsPackagingAgain() {
      assertThat(put(wafers, "BOX", agreement("14000", null))).hasStatusOk();
      assertThat(delete(wafers, "BOX", "{\"version\":1}")).hasStatusOk();

      // Nothing of the price is left behind for the product's own rules to trip over.
      assertThat(
              jdbc.sql("SELECT count(*) FROM customer_price_overrides WHERE product_id = ?")
                  .param(wafers)
                  .query(Long.class)
                  .single())
          .isZero();
    }
  }

  // --- requests ---

  private String prices(UUID customerId) {
    return "/api/admin/customers/" + customerId + "/price-overrides";
  }

  private String price(UUID product, String unit) {
    return price(customer, product, unit);
  }

  private String price(UUID customerId, UUID product, String unit) {
    return prices(customerId) + "/" + product + "/" + unit;
  }

  private static String agreement(String priceUzs, Integer version) {
    return "{\"priceUzs\":\"%s\",\"version\":%s}".formatted(priceUzs, version);
  }

  private MvcTestResult get(String address) {
    return get(address, IdentityFixture.SESSION_TOKEN);
  }

  private MvcTestResult get(String address, String token) {
    MvcTestResult result =
        mvc.get().uri(address).cookie(new Cookie(SESSION_COOKIE, token)).exchange();
    identity.sync();
    return result;
  }

  private MvcTestResult put(UUID product, String unit, String body) {
    return send(mvc.put().uri(price(product, unit)), body);
  }

  private MvcTestResult delete(UUID product, String unit, String body) {
    return send(mvc.delete().uri(price(product, unit)), body);
  }

  /** A change the administrator makes, with everything the door asks for. */
  private MvcTestResult send(MockMvcTester.MockMvcRequestBuilder request, String body) {
    return send(request, IdentityFixture.SESSION_TOKEN, body);
  }

  private MvcTestResult send(
      MockMvcTester.MockMvcRequestBuilder request, String token, String body) {
    MvcTestResult result =
        request
            .header("Origin", ORIGIN)
            .contentType(MediaType.APPLICATION_JSON)
            .cookie(new Cookie(SESSION_COOKIE, token))
            .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
            .content(body)
            .exchange();
    identity.sync();
    return result;
  }

  /** What the customer is asked for one unit of the only line of a cart. */
  private String unitPriceInAQuote(String cart) {
    MvcTestResult result =
        mvc.post()
            .uri("/api/orders/quote")
            .header("Origin", ORIGIN)
            .contentType(MediaType.APPLICATION_JSON)
            .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
            .cookie(new Cookie(SESSION_COOKIE, OTHER_TOKEN))
            .content(cart)
            .exchange();
    identity.sync();
    assertThat(result).hasStatusOk();
    return JsonPath.read(body(result), "$.items[0].unitPriceUzs");
  }

  // --- what is stored ---

  private long storedPrice(UUID product, String unit) {
    return jdbc.sql(
            "SELECT special_price_uzs FROM customer_price_overrides"
                + " WHERE customer_id = ? AND product_id = ? AND unit = CAST(? AS \"SaleUnit\")")
        .params(customer, product, unit)
        .query(Long.class)
        .single();
  }

  /** Where the database keeps the current version of a product's row; any write moves it. */
  private String rowVersionOf(UUID product) {
    return jdbc.sql("SELECT ctid::text FROM products WHERE id = ?")
        .param(product)
        .query(String.class)
        .single();
  }

  private int storedVersion(UUID product, String unit) {
    return jdbc.sql(
            "SELECT version FROM customer_price_overrides"
                + " WHERE customer_id = ? AND product_id = ? AND unit = CAST(? AS \"SaleUnit\")")
        .params(customer, product, unit)
        .query(Integer.class)
        .single();
  }

  private Instant timestamp(String column, String priceId) {
    return jdbc.sql("SELECT " + column + " FROM customer_price_overrides WHERE id = ?")
        .param(UUID.fromString(priceId))
        .query(java.sql.Timestamp.class)
        .single()
        .toInstant();
  }

  private long count(String table) {
    return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
  }

  private Map<String, Object> lastAudit() {
    return jdbc.sql(
            """
            SELECT actor_id, actor_role::text AS actor_role, action, entity_type, entity_id,
                before::text AS before, after::text AS after, created_at
            FROM audit_log ORDER BY created_at DESC, id LIMIT 1
            """)
        .query()
        .singleRow();
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> readJson(String json) {
    return JSON.readValue(json, Map.class);
  }
}
