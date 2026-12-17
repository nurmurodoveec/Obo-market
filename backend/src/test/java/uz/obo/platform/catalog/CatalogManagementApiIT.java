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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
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
import uz.obo.platform.catalog.domain.management.CategoryDraft;
import uz.obo.platform.catalog.domain.management.ManagedProductFilter;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.identity.application.AuthService;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;

/** The administrator keeping products and categories, end to end against PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CatalogManagementApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String PRODUCTS = "/api/admin/products";
  private static final String CATEGORIES = "/api/admin/categories";
  private static final String OTHER_TOKEN = "t".repeat(43);
  private static final String INVALID = "The request is invalid";
  private static final String UZ_NAME = "An Uzbek Latin name is required";
  private static final String MISSING = "The catalog record was not found";
  private static final String CHANGED = "The catalog record changed; reload it before saving";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired CatalogManagementService management;
  @Autowired AuthService auth;

  IdentityFixture identity;
  CatalogFixture catalog;
  UUID admin;
  UUID chocolate;

  @BeforeEach
  void signInTheAdministrator() {
    identity = new IdentityFixture(jdbc, entityManager);
    catalog = new CatalogFixture(jdbc);
    admin = identity.admin("owner");
    identity.liveSession(admin);
    chocolate = catalog.category("Шоколад", "Shokolad", null, null, 10, true);
  }

  @Nested
  class WhoMayManageTheCatalog {

    @Test
    void aGuestIsAskedToSignIn() {
      for (String address : List.of(PRODUCTS, PRODUCTS + "/" + UUID.randomUUID(), CATEGORIES)) {
        assertError(
            mvc.get().uri(address).exchange(),
            401,
            "UNAUTHENTICATED",
            "Authentication is required");
      }
    }

    @Test
    void anEmployeeAndACustomerAreRefused() {
      UUID employee = identity.employee("dilnoza.kassa", "Dilnoza");
      identity.session(employee, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);
      for (String address : List.of(PRODUCTS, CATEGORIES)) {
        assertThat(get(address, OTHER_TOKEN)).hasStatus(403);
      }
      assertThat(send(mvc.post().uri(CATEGORIES), OTHER_TOKEN, json(categoryBody())))
          .hasStatus(403);
      assertThat(count("categories")).isEqualTo(1);
    }

    @Test
    void aCustomerIsRefused() {
      UUID customer = identity.customer("+998901234567", "Aziz");
      identity.session(customer, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);

      assertThat(get(PRODUCTS, OTHER_TOKEN)).hasStatus(403);
      assertThat(send(mvc.post().uri(PRODUCTS), OTHER_TOKEN, json(typeA("CH-001")))).hasStatus(403);
      assertThat(count("products")).isZero();
    }

    @Test
    void whoeverIsNotTheAdministratorIsRefusedBeforeTheBodyIsLookedAt() {
      UUID employee = identity.employee("dilnoza.kassa", "Dilnoza");
      identity.session(employee, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);

      for (String collection : List.of(PRODUCTS, CATEGORIES)) {
        assertThat(send(mvc.post().uri(collection), OTHER_TOKEN, "{\"unknown\":1}")).hasStatus(403);
        assertThat(send(mvc.patch().uri(collection + "/not-an-id"), OTHER_TOKEN, "{}"))
            .hasStatus(403);
        assertThat(send(mvc.delete().uri(collection + "/not-an-id"), OTHER_TOKEN, "{}"))
            .hasStatus(403);
        assertThat(get(collection + "?unknown=1", OTHER_TOKEN)).hasStatus(403);
      }
      assertThat(get(PRODUCTS + "/not-an-id", OTHER_TOKEN)).hasStatus(403);
    }

    @Test
    void theOperationItselfChecksAgainThatTheSessionIsTheAdministrators() {
      UUID product = catalog.typeB("WF-001", chocolate).inactive().create();
      UUID employee = identity.employee("dilnoza.kassa", "Dilnoza");
      identity.session(employee, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);
      identity.sync();
      AuthenticatedSession notTheAdministrator = auth.authenticate(OTHER_TOKEN, Set.of(), false);
      ManagedProductFilter everything =
          new ManagedProductFilter(Optional.empty(), Optional.empty(), Optional.empty());
      CategoryDraft category =
          new CategoryDraft("Печенье", "Pechenye", Optional.empty(), Optional.empty(), 20, true);

      assertFailsWith(
          ErrorCode.FORBIDDEN,
          () -> management.products(notTheAdministrator, everything, new PageQuery(1, 24)));
      assertFailsWith(ErrorCode.FORBIDDEN, () -> management.product(notTheAdministrator, product));
      assertFailsWith(ErrorCode.FORBIDDEN, () -> management.categories(notTheAdministrator));
      assertFailsWith(
          ErrorCode.FORBIDDEN, () -> management.createCategory(notTheAdministrator, category));
      assertFailsWith(
          ErrorCode.FORBIDDEN,
          () -> management.updateCategory(notTheAdministrator, chocolate, category, 1));
      assertFailsWith(
          ErrorCode.FORBIDDEN, () -> management.deleteCategory(notTheAdministrator, chocolate, 1));
      assertFailsWith(
          ErrorCode.FORBIDDEN, () -> management.deleteProduct(notTheAdministrator, product, 1));
      assertThat(count("products")).isEqualTo(1);
      assertThat(count("categories")).isEqualTo(1);
      assertThat(count("audit_log")).isZero();
    }

    @Test
    void anAdministratorWhoSignedOutMeanwhileChangesNothing() {
      UUID product = catalog.typeB("WF-001", chocolate).inactive().create();
      identity.sync();
      AuthenticatedSession administrator =
          auth.authenticate(IdentityFixture.SESSION_TOKEN, Set.of(), false);
      auth.signOut(administrator);
      identity.sync();

      assertFailsWith(
          ErrorCode.UNAUTHENTICATED, () -> management.deleteProduct(administrator, product, 1));
      assertFailsWith(
          ErrorCode.UNAUTHENTICATED, () -> management.deleteCategory(administrator, chocolate, 1));
      assertFailsWith(ErrorCode.UNAUTHENTICATED, () -> management.categories(administrator));
      assertThat(count("products")).isEqualTo(1);
    }

    @Test
    void aChangeNeedsTheSessionsOwnCsrfTokenAndTheShopsOrigin() {
      MvcTestResult withoutToken =
          mvc.post()
              .uri(CATEGORIES)
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_JSON)
              .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .content(json(categoryBody()))
              .exchange();
      MvcTestResult fromElsewhere =
          mvc.delete()
              .uri(CATEGORIES + "/" + chocolate)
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
      assertThat(count("categories")).isEqualTo(1);
    }

    @Test
    void anAdministratorWhoMustFirstChangeATemporaryPasswordIsSentToDoThat() {
      jdbc.sql(
              "UPDATE users SET must_change_password = TRUE,"
                  + " credential_version = credential_version + 1 WHERE id = ?")
          .param(admin)
          .update();
      // The session they signed in to with that temporary password.
      jdbc.sql(
              """
              INSERT INTO auth_sessions (token_hash, csrf_token, user_id, credential_version,
                  created_at, last_seen_at, expires_at)
              VALUES (?, ?, ?, 2, now(), now(), now() + interval '8 hours')
              """)
          .params(Tokens.sha256(OTHER_TOKEN), IdentityFixture.CSRF_TOKEN, admin)
          .update();
      identity.sync();

      MvcTestResult result = get(CATEGORIES, OTHER_TOKEN);

      assertThat(result).hasStatus(403);
      assertThat(result)
          .bodyJson()
          .extractingPath("$.error.code")
          .isEqualTo("PASSWORD_CHANGE_REQUIRED");
    }
  }

  @Nested
  class ListingProducts {

    @Test
    void showsProductsOnSaleAndArchivedByRussianNameWithBothPriceLists() {
      UUID wafers =
          catalog
              .typeB("WF-001", chocolate)
              .names("Вафли", "Vafli")
              .retail(16_000, 300L)
              .wholesale(15_000, 280L)
              .create();
      UUID bar =
          catalog
              .typeA("CH-001", chocolate)
              .names("Батончик", "Batonchik")
              .wholesale(180_000, 15_500L)
              .inactive()
              .create();

      MvcTestResult result = get(PRODUCTS, IdentityFixture.SESSION_TOKEN);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      String json = body(result);
      assertThat(JsonPath.<List<String>>read(json, "$.items[*].id"))
          .containsExactly(bar.toString(), wafers.toString());
      assertThat(JsonPath.<Map<String, Object>>read(json, "$.items[0]"))
          .containsEntry("sku", "CH-001")
          .containsEntry("active", false)
          .containsEntry("packType", "A")
          .containsEntry("piecesPerBox", 720)
          .containsEntry("blocksPerBox", 12)
          .containsEntry("piecesPerBlock", 60)
          .containsEntry("version", 1)
          .containsEntry("allowedUnits", List.of("BOX", "BLOCK"))
          .containsEntry(
              "prices",
              Map.of(
                  "retail", Map.of("BOX", "190000", "BLOCK", "16000"),
                  "wholesale", Map.of("BOX", "180000", "BLOCK", "15500")));
      assertThat(JsonPath.<Map<String, Object>>read(json, "$.items[1]"))
          .containsEntry("blocksPerBox", null)
          .containsEntry("piecesPerBlock", null)
          .containsEntry("allowedUnits", List.of("BOX", "PIECE"))
          .containsEntry(
              "prices",
              Map.of(
                  "retail", Map.of("BOX", "16000", "PIECE", "300"),
                  "wholesale", Map.of("BOX", "15000", "PIECE", "280")));
      assertThat(JsonPath.<Map<String, Object>>read(json, "$.pagination"))
          .containsExactlyInAnyOrderEntriesOf(
              Map.of("page", 1, "limit", 24, "total", 2, "totalPages", 1));
    }

    @Test
    void ordersByRussianNameWhateverTheIds() {
      List<UUID> ids = new ArrayList<>();
      for (int i = 0; i < 3; i++) {
        ids.add(catalog.typeB("SKU-" + i, chocolate).create());
      }
      ids.sort((a, b) -> a.toString().compareTo(b.toString()));
      List<String> names = List.of("Яблочный", "Медовый", "Абрикосовый");
      for (int i = 0; i < 3; i++) {
        jdbc.sql("UPDATE products SET name_ru = ? WHERE id = ?")
            .params(names.get(i), ids.get(i))
            .update();
      }

      assertThat(
              JsonPath.<List<String>>read(
                  body(get(PRODUCTS, IdentityFixture.SESSION_TOKEN)), "$.items[*].nameRu"))
          .containsExactly("Абрикосовый", "Медовый", "Яблочный");
    }

    @Test
    void ordersProductsOfTheSameNameByIdAndCutsThePage() {
      List<String> ids = new ArrayList<>();
      for (int i = 0; i < 3; i++) {
        ids.add(catalog.typeB("SAME-" + i, chocolate).names("Вафли", "Vafli").create().toString());
      }
      ids.sort(String::compareTo);

      String first = body(get(PRODUCTS, "limit", "2"));
      String second = body(get(PRODUCTS, "limit", "2", "page", "2"));

      assertThat(JsonPath.<List<String>>read(first, "$.items[*].id"))
          .containsExactly(ids.get(0), ids.get(1));
      assertThat(JsonPath.<List<String>>read(second, "$.items[*].id")).containsExactly(ids.get(2));
      assertThat(JsonPath.<Map<String, Object>>read(second, "$.pagination"))
          .containsEntry("page", 2)
          .containsEntry("limit", 2)
          .containsEntry("total", 3)
          .containsEntry("totalPages", 2);
    }

    @Test
    void filtersByWhetherTheProductIsOnSale() {
      catalog.typeB("ON-SALE", chocolate).create();
      catalog.typeB("ARCHIVED", chocolate).inactive().create();

      assertThat(skus(get(PRODUCTS, "active", "true"))).containsExactly("ON-SALE");
      assertThat(skus(get(PRODUCTS, "active", "false"))).containsExactly("ARCHIVED");
      assertThat(skus(get(PRODUCTS, "active", "all")))
          .containsExactlyInAnyOrder("ON-SALE", "ARCHIVED");
    }

    @Test
    void filtersByCategoryEvenAHiddenOne() {
      UUID hidden = catalog.category("Скрытая", "Yashirin", null, null, 20, false);
      catalog.typeB("IN-HIDDEN", hidden).create();
      catalog.typeB("IN-CHOCOLATE", chocolate).create();

      assertThat(skus(get(PRODUCTS, "category", hidden.toString()))).containsExactly("IN-HIDDEN");
    }

    @Test
    void findsByAnyNameSkuOrBarcodeWhateverTheCase() {
      catalog
          .typeB("WF-001", chocolate)
          .names("Вафли", "Vafli")
          .nameUzc("Вафлилар")
          .nameEn("Wafers")
          .barcode("4780000000011")
          .create();
      catalog.typeB("CK-002", chocolate).names("Печенье", "Pechenye").create();

      for (String text : List.of("вафл", "VAFL", "вафлилар", "wafer", "wf-0", "000000001")) {
        assertThat(skus(get(PRODUCTS, "query", text))).as(text).containsExactly("WF-001");
      }
      assertThat(skus(get(PRODUCTS, "query", "  ck-002  "))).containsExactly("CK-002");
      assertThat(skus(get(PRODUCTS, "query", "   "))).hasSize(2);
    }

    @Test
    void treatsThePatternCharactersOfTheSearchAsText() {
      catalog.typeB("PCT", chocolate).names("Скидка 50%", "Chegirma 50%").create();
      catalog.typeB("UND", chocolate).names("a_b", "a_b").create();
      catalog.typeB("BSL", chocolate).names("c\\d", "c\\d").create();
      catalog.typeB("PLAIN", chocolate).names("Скидка 500", "axb").create();

      assertThat(skus(get(PRODUCTS, "query", "50%"))).containsExactly("PCT");
      assertThat(skus(get(PRODUCTS, "query", "a_b"))).containsExactly("UND");
      assertThat(skus(get(PRODUCTS, "query", "c\\d"))).containsExactly("BSL");
    }

    @Test
    void combinesItsFilters() {
      UUID other = catalog.category("Печенье", 20);
      catalog.typeB("A", chocolate).names("Вафли", "Vafli").create();
      catalog.typeB("B", chocolate).names("Вафли", "Vafli").inactive().create();
      catalog.typeB("C", other).names("Вафли", "Vafli").create();
      catalog.typeB("D", chocolate).names("Печенье", "Pechenye").create();

      MvcTestResult result =
          get(PRODUCTS, "active", "true", "category", chocolate.toString(), "query", "вафли");

      assertThat(skus(result)).containsExactly("A");
      assertThat(result).bodyJson().extractingPath("$.pagination.total").isEqualTo(1);
    }

    @Test
    void refusesAQueryItDoesNotUnderstand() {
      List<String[]> refused =
          List.of(
              new String[] {"sort", "name"},
              new String[] {"active", "yes"},
              new String[] {"active", ""},
              new String[] {"category", "chocolate"},
              new String[] {"limit", "101"},
              new String[] {"limit", "0"},
              new String[] {"page", "0"},
              new String[] {"page", "1.0"},
              new String[] {"page", "10002", "limit", "100"},
              new String[] {"query", "x".repeat(201)},
              new String[] {"query", "a\u0007b"});
      for (String[] parameters : refused) {
        assertError(get(PRODUCTS, parameters), 400, "INVALID_REQUEST", INVALID);
      }
      assertThat(get(PRODUCTS, "query", "x".repeat(200), "limit", "100", "page", "10001"))
          .hasStatusOk();
    }
  }

  @Nested
  class ReadingOneProduct {

    @Test
    void showsEverythingTheAdministratorManages() {
      UUID id =
          catalog
              .typeA("CH-001", chocolate)
              .names("Шоколад", "Shokolad")
              .nameUzc("Шоколад")
              .nameEn("Chocolate")
              .barcode("4780000000011")
              .descriptions("Описание", "Tavsif")
              .imageUrl("/api/media/0f8fad5b-d9cb-469f-a165-70867728950e.webp")
              .allowedUnits("{BLOCK}")
              .wholesale(180_000, 15_500L)
              .create();
      jdbc.sql(
              "UPDATE products SET created_at = '2026-11-02T08:09:10.123Z',"
                  + " updated_at = '2026-12-01T00:00:00Z' WHERE id = ?")
          .param(id)
          .update();

      MvcTestResult result = get(PRODUCTS + "/" + id, IdentityFixture.SESSION_TOKEN);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      Map<String, Object> item = JsonPath.read(body(result), "$.item");
      Map<String, Object> expected = new LinkedHashMap<>();
      expected.put("id", id.toString());
      expected.put("sku", "CH-001");
      expected.put("barcode", "4780000000011");
      expected.put("categoryId", chocolate.toString());
      expected.put("nameRu", "Шоколад");
      expected.put("nameUz", "Shokolad");
      expected.put("nameUzc", "Шоколад");
      expected.put("nameEn", "Chocolate");
      expected.put("descriptionRu", "Описание");
      expected.put("descriptionUz", "Tavsif");
      expected.put("packType", "A");
      expected.put("piecesPerBox", 720);
      expected.put("blocksPerBox", 12);
      expected.put("piecesPerBlock", 60);
      expected.put("imageUrl", "/api/media/0f8fad5b-d9cb-469f-a165-70867728950e.webp");
      expected.put("active", true);
      expected.put(
          "prices",
          Map.of(
              "retail", Map.of("BOX", "190000", "BLOCK", "16000"),
              "wholesale", Map.of("BOX", "180000", "BLOCK", "15500")));
      expected.put("allowedUnits", List.of("BLOCK"));
      expected.put("version", 1);
      expected.put("createdAt", "2026-11-02T08:09:10.123Z");
      expected.put("updatedAt", "2026-12-01T00:00:00.000Z");
      assertThat(item).containsExactlyInAnyOrderEntriesOf(expected);
    }

    @Test
    void showsMissingNamesAndTextsAsTheyAreStored() {
      UUID id = catalog.typeB("WF-001", chocolate).names("Вафли", "").create();

      Map<String, Object> item =
          JsonPath.read(body(get(PRODUCTS + "/" + id, IdentityFixture.SESSION_TOKEN)), "$.item");

      assertThat(item)
          .containsEntry("nameUz", "")
          .containsEntry("nameUzc", null)
          .containsEntry("nameEn", null)
          .containsEntry("barcode", null)
          .containsEntry("descriptionRu", null)
          .containsEntry("imageUrl", null);
    }

    @Test
    void showsAnArchivedProductThatWasStoredWithoutPrices() {
      UUID id = catalog.typeB("OLD-001", chocolate).inactive().create();
      jdbc.sql("DELETE FROM product_prices WHERE product_id = ?").param(id).update();
      catalog.verifyIntegrity();

      Map<String, Object> item =
          JsonPath.read(body(get(PRODUCTS + "/" + id, IdentityFixture.SESSION_TOKEN)), "$.item");

      assertThat(item).containsEntry("prices", Map.of("retail", Map.of(), "wholesale", Map.of()));
      assertThat(skus(get(PRODUCTS, "active", "false"))).containsExactly("OLD-001");
    }

    @Test
    void answersNotFoundForAnUnknownProductAndRefusesWhatIsNotAnId() {
      assertError(
          get(PRODUCTS + "/" + UUID.randomUUID(), IdentityFixture.SESSION_TOKEN),
          404,
          "NOT_FOUND",
          MISSING);
      assertError(
          get(PRODUCTS + "/CH-001", IdentityFixture.SESSION_TOKEN),
          400,
          "INVALID_REQUEST",
          INVALID);
      UUID id = catalog.typeB("WF-001", chocolate).create();
      assertError(get(PRODUCTS + "/" + id, "page", "1"), 400, "INVALID_REQUEST", INVALID);
    }
  }

  @Nested
  class CreatingAProduct {

    @Test
    void storesATypeAProductWithBothPriceListsAndRecordsWhoDidIt() {
      Map<String, Object> body = typeA("  CH-001 ");
      body.put("barcode", " 4780000000011 ");
      body.put("nameRu", " Шоколад ");
      body.put("nameUz", " Shokolad﻿");
      body.put("nameUzc", "Шоколад");
      body.put("nameEn", null);
      body.put("descriptionRu", "  Первая строка\nвторая\tстрока  ");
      body.put("descriptionUz", null);
      Instant before = Instant.now().minusMillis(1);

      MvcTestResult result = create(body);

      assertThat(result).hasStatus(201).hasHeader("Cache-Control", "no-store");
      Map<String, Object> item = JsonPath.read(body(result), "$.item");
      UUID id = UUID.fromString((String) item.get("id"));
      assertThat(item)
          .containsEntry("sku", "CH-001")
          .containsEntry("barcode", "4780000000011")
          .containsEntry("categoryId", chocolate.toString())
          .containsEntry("nameRu", "Шоколад")
          .containsEntry("nameUz", "Shokolad")
          .containsEntry("nameUzc", "Шоколад")
          .containsEntry("nameEn", null)
          .containsEntry("descriptionRu", "Первая строка\nвторая\tстрока")
          .containsEntry("descriptionUz", null)
          .containsEntry("packType", "A")
          .containsEntry("piecesPerBox", 720)
          .containsEntry("blocksPerBox", 12)
          .containsEntry("piecesPerBlock", 60)
          .containsEntry("imageUrl", null)
          .containsEntry("active", true)
          .containsEntry("version", 1)
          .containsEntry("allowedUnits", List.of("BOX", "BLOCK"))
          .containsEntry(
              "prices",
              Map.of(
                  "retail", Map.of("BOX", "190000", "BLOCK", "16000"),
                  "wholesale", Map.of("BOX", "180000", "BLOCK", "15500")));
      assertThat(item.get("createdAt")).isEqualTo(item.get("updatedAt"));
      assertThat(Instant.parse((String) item.get("createdAt"))).isAfter(before);

      catalog.verifyIntegrity();
      assertThat(
              jdbc.sql(
                      "SELECT tier || ':' || unit || ':' || pack_type || ':' || price_uzs"
                          + " FROM product_prices WHERE product_id = ? ORDER BY 1")
                  .param(id)
                  .query(String.class)
                  .list())
          .containsExactly(
              "RETAIL:BLOCK:A:16000",
              "RETAIL:BOX:A:190000",
              "WHOLESALE:BLOCK:A:15500",
              "WHOLESALE:BOX:A:180000");
      assertThat(
              jdbc.sql("SELECT array_to_string(allowed_units, ',') FROM products WHERE id = ?")
                  .param(id)
                  .query(String.class)
                  .single())
          .isEqualTo("BOX,BLOCK");

      Map<String, Object> audit = lastAudit();
      assertThat(audit)
          .containsEntry("actor_id", admin)
          .containsEntry("actor_role", "ADMIN")
          .containsEntry("action", "CATALOG_PRODUCT_CREATED")
          .containsEntry("entity_type", "CATALOG")
          .containsEntry("entity_id", id.toString())
          .containsEntry("before", null);
      // The record keeps exactly what the administrator was answered.
      assertThat(readJson((String) audit.get("after"))).containsExactlyInAnyOrderEntriesOf(item);
      assertThat(Instant.parse((String) item.get("createdAt")))
          .isEqualTo(((java.sql.Timestamp) audit.get("created_at")).toInstant());
    }

    @Test
    void storesATypeBProductWithItsOwnPiecePriceAndTheChosenPackages() {
      Map<String, Object> body = typeB("WF-001");
      body.put("allowedUnits", List.of("PIECE"));
      body.put("active", false);
      prices(body, "retail").put("PIECE", "300");

      MvcTestResult result = create(body);

      assertThat(result).hasStatus(201);
      Map<String, Object> item = JsonPath.read(body(result), "$.item");
      assertThat(item)
          .containsEntry("active", false)
          .containsEntry("blocksPerBox", null)
          .containsEntry("piecesPerBlock", null)
          .containsEntry("allowedUnits", List.of("PIECE"))
          .containsEntry(
              "prices",
              Map.of(
                  "retail", Map.of("BOX", "16000", "PIECE", "300"),
                  "wholesale", Map.of("BOX", "15000")));
      catalog.verifyIntegrity();
      assertThat(count("product_prices")).isEqualTo(3);
    }

    @Test
    void theNewProductIsOnSaleInTheShopAtOnce() {
      String id = JsonPath.read(body(create(typeB("WF-001"))), "$.item.id");

      MvcTestResult shop = mvc.get().uri("/api/products/" + id).exchange();

      assertThat(shop).hasStatusOk();
      assertThat(shop)
          .bodyJson()
          .extractingPath("$.item.pricing.prices[0].priceUzs")
          .isEqualTo("16000");
    }

    @Test
    void asksForTheUzbekNameBeforeLookingAtAnythingElse() {
      List<Consumer<Map<String, Object>>> withoutUzbekName =
          List.of(
              body -> body.remove("nameUz"),
              body -> body.put("nameUz", null),
              body -> body.put("nameUz", ""),
              body -> body.put("nameUz", "  \t"),
              body -> {
                body.remove("nameUz");
                body.put("unknown", 1);
                body.put("sku", "");
              });
      for (Consumer<Map<String, Object>> change : withoutUzbekName) {
        Map<String, Object> body = typeA("CH-001");
        change.accept(body);
        assertError(create(body), 400, "UZ_NAME_REQUIRED", UZ_NAME);
      }
      assertThat(count("products")).isZero();
    }

    @Test
    void refusesABodyThatIsNotExactlyAProduct() {
      List<Consumer<Map<String, Object>>> broken = new ArrayList<>();
      broken.add(body -> body.put("id", UUID.randomUUID().toString()));
      broken.add(body -> body.put("version", 1));
      broken.add(body -> body.put("imageUrl", null));
      for (String required :
          List.of(
              "sku",
              "barcode",
              "categoryId",
              "descriptionRu",
              "descriptionUz",
              "packType",
              "piecesPerBox",
              "blocksPerBox",
              "piecesPerBlock",
              "active",
              "prices")) {
        broken.add(body -> body.remove(required));
      }
      broken.add(body -> body.put("sku", ""));
      broken.add(body -> body.put("sku", "   "));
      broken.add(body -> body.put("sku", "x".repeat(81)));
      broken.add(body -> body.put("sku", "CH\u0009001"));
      broken.add(body -> body.put("sku", 1001));
      broken.add(body -> body.put("sku", null));
      broken.add(body -> body.put("barcode", ""));
      broken.add(body -> body.put("barcode", "9".repeat(81)));
      broken.add(body -> body.put("barcode", 4780000000011L));
      broken.add(body -> body.put("categoryId", "chocolate"));
      broken.add(body -> body.put("categoryId", null));
      broken.add(body -> body.put("nameUz", "x".repeat(241)));
      broken.add(body -> body.put("nameUz", "Shoko\u0000lad"));
      broken.add(body -> body.put("nameUz", 7));
      broken.add(body -> body.put("nameRu", null));
      broken.add(body -> body.put("nameRu", "я".repeat(241)));
      broken.add(body -> body.put("nameUzc", "я".repeat(241)));
      broken.add(body -> body.put("nameEn", "line\nbreak"));
      broken.add(body -> body.put("nameEn", List.of("Chocolate")));
      broken.add(body -> body.put("descriptionRu", "x".repeat(4001)));
      broken.add(body -> body.put("descriptionUz", "bell\u0007"));
      broken.add(body -> body.put("descriptionUz", 5));
      broken.add(body -> body.put("packType", "C"));
      broken.add(body -> body.put("packType", "a"));
      broken.add(body -> body.put("packType", null));
      broken.add(body -> body.put("piecesPerBox", 0));
      broken.add(body -> body.put("piecesPerBox", -720));
      broken.add(body -> body.put("piecesPerBox", 720.5));
      broken.add(body -> body.put("piecesPerBox", "720"));
      broken.add(body -> body.put("piecesPerBox", 2_147_483_648L));
      broken.add(body -> body.put("piecesPerBox", null));
      broken.add(body -> body.put("blocksPerBox", 0));
      broken.add(body -> body.put("piecesPerBlock", "60"));
      broken.add(body -> body.put("active", "true"));
      broken.add(body -> body.put("active", null));
      broken.add(body -> body.put("active", 1));
      broken.add(body -> body.put("prices", null));
      broken.add(body -> body.put("prices", List.of()));
      broken.add(body -> pricesOf(body).remove("wholesale"));
      broken.add(body -> pricesOf(body).put("special", Map.of("BOX", "1")));
      broken.add(body -> pricesOf(body).put("retail", null));
      broken.add(body -> prices(body, "retail").remove("BOX"));
      broken.add(body -> prices(body, "retail").put("BAG", "100"));
      for (Object money :
          new Object[] {
            "0",
            "01",
            "-5",
            "1.5",
            "1e5",
            " 100",
            "",
            "92233720368547758070",
            190000,
            null,
            "9223372036854775808"
          }) {
        broken.add(body -> prices(body, "wholesale").put("BOX", money));
      }
      broken.add(body -> body.put("allowedUnits", null));
      broken.add(body -> body.put("allowedUnits", List.of()));
      broken.add(body -> body.put("allowedUnits", List.of("BOX", "BOX")));
      broken.add(body -> body.put("allowedUnits", List.of("BOX", "BLOCK", "PIECE")));
      broken.add(body -> body.put("allowedUnits", List.of("PIECE")));
      broken.add(body -> body.put("allowedUnits", List.of("CRATE")));
      broken.add(body -> body.put("allowedUnits", "BOX"));
      broken.add(body -> body.put("allowedUnits", List.of(1)));

      for (int i = 0; i < broken.size(); i++) {
        Map<String, Object> body = typeA("CH-001");
        broken.get(i).accept(body);
        assertThat(create(body)).as("broken body %d: %s", i, body).hasStatus(400);
        assertError(create(body), 400, "INVALID_REQUEST", INVALID);
      }
      assertThat(count("products")).isZero();
      assertThat(count("audit_log")).isZero();
    }

    @Test
    void refusesPackagingAndPricesThatDoNotDescribeOneSellableBox() {
      List<Consumer<Map<String, Object>>> typeAMistakes =
          List.of(
              body -> body.put("piecesPerBox", 700),
              body -> body.put("blocksPerBox", null),
              body -> body.put("piecesPerBlock", null),
              body -> prices(body, "retail").put("PIECE", "300"),
              body -> prices(body, "wholesale").put("PIECE", "300"),
              body -> prices(body, "retail").remove("BLOCK"),
              body -> prices(body, "wholesale").remove("BLOCK"),
              // 60 pieces in a block that costs 29 so'm: a piece would cost nothing
              body -> prices(body, "retail").put("BLOCK", "29"),
              body -> prices(body, "wholesale").put("BLOCK", "29"));
      for (Consumer<Map<String, Object>> mistake : typeAMistakes) {
        Map<String, Object> body = typeA("CH-001");
        mistake.accept(body);
        assertError(create(body), 400, "INVALID_REQUEST", INVALID);
      }
      List<Consumer<Map<String, Object>>> typeBMistakes =
          List.of(
              body -> body.put("blocksPerBox", 1),
              body -> body.put("piecesPerBlock", 60),
              body -> prices(body, "retail").put("BLOCK", "16000"),
              body -> prices(body, "wholesale").put("BLOCK", "16000"),
              body -> body.put("allowedUnits", List.of("BLOCK")),
              // 60 pieces in a box that costs 29 so'm, even with a piece price of its own
              body -> prices(body, "retail").put("BOX", "29"),
              body -> {
                prices(body, "wholesale").put("BOX", "29");
                prices(body, "wholesale").put("PIECE", "1");
              });
      for (Consumer<Map<String, Object>> mistake : typeBMistakes) {
        Map<String, Object> body = typeB("WF-001");
        mistake.accept(body);
        assertError(create(body), 400, "INVALID_REQUEST", INVALID);
      }
      assertThat(count("products")).isZero();
    }

    @Test
    void acceptsTheSmallestPricesThatStillLeaveAPieceWorthOneSom() {
      Map<String, Object> typeA = typeA("CH-001");
      prices(typeA, "retail").put("BLOCK", "30");
      prices(typeA, "wholesale").put("BLOCK", "30");
      Map<String, Object> typeB = typeB("WF-001");
      typeB.put("piecesPerBox", 59);
      prices(typeB, "retail").put("BOX", "30");
      prices(typeB, "wholesale").put("BOX", "9223372036854775807");

      assertThat(create(typeA)).hasStatus(201);
      MvcTestResult second = create(typeB);

      assertThat(second).hasStatus(201);
      assertThat(second)
          .bodyJson()
          .extractingPath("$.item.prices.wholesale.BOX")
          .isEqualTo("9223372036854775807");
      catalog.verifyIntegrity();
    }

    @Test
    void acceptsWholeNumbersWrittenWithAFractionOfZeroAndTextAtItsLimits() {
      Map<String, Object> body = typeB("x".repeat(80));
      body.put("piecesPerBox", 60.0);
      body.put("barcode", "9".repeat(80));
      body.put("nameUz", "x".repeat(240));
      body.put("nameRu", "");
      body.put("descriptionRu", "я".repeat(4000));
      body.put("descriptionUz", "");

      MvcTestResult result = create(body);

      assertThat(result).hasStatus(201);
      assertThat(result).bodyJson().extractingPath("$.item.piecesPerBox").isEqualTo(60);
      assertThat(result).bodyJson().extractingPath("$.item.nameRu").isEqualTo("");
      assertThat(result).bodyJson().extractingPath("$.item.descriptionUz").isEqualTo("");
    }

    @Test
    void takesABodyOfUpToSixtyFourKibibytesAndNoMore() {
      Map<String, Object> body = typeB("WF-001");
      body.put("descriptionRu", "я".repeat(4000));
      body.put("descriptionUz", "я".repeat(4000));
      body.put("nameRu", "я".repeat(240));
      String accepted = json(body);
      assertThat(accepted.getBytes(java.nio.charset.StandardCharsets.UTF_8).length)
          .isGreaterThan(16 * 1024);

      assertThat(send(mvc.post().uri(PRODUCTS), accepted)).hasStatus(201);
      MvcTestResult tooLarge =
          send(mvc.post().uri(PRODUCTS), accepted.replace("WF-001", "x".repeat(64 * 1024)));

      assertThat(tooLarge).hasStatus(413);
      assertThat(tooLarge).bodyJson().extractingPath("$.error.code").isEqualTo("REQUEST_TOO_LARGE");
    }

    @Test
    void refusesACategoryThatDoesNotExist() {
      Map<String, Object> body = typeA("CH-001");
      body.put("categoryId", UUID.randomUUID().toString());

      assertError(create(body), 400, "CATEGORY_NOT_FOUND", "The selected category does not exist");
      assertThat(count("products")).isZero();
    }

    @Test
    void mayPutAProductIntoAHiddenCategory() {
      UUID hidden = catalog.category("Скрытая", "Yashirin", null, null, 20, false);
      Map<String, Object> body = typeA("CH-001");
      body.put("categoryId", hidden.toString());

      assertThat(create(body)).hasStatus(201);
    }

    @Test
    void refusesASkuThatIsTaken() {
      catalog.typeB("WF-001", chocolate).create();

      // The refused insert ends the test's transaction, so nothing is read after it.
      assertError(
          create(typeA("WF-001")),
          409,
          "CATALOG_CONFLICT",
          "A catalog record with this identity already exists");
    }

    @Test
    void refusesAQueryString() {
      assertError(
          send(mvc.post().uri(PRODUCTS + "?dryRun=true"), json(typeA("CH-001"))),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(count("products")).isZero();
    }

    @Test
    void refusesWhatIsNotAJsonObject() {
      for (String body : List.of("[]", "null", "\"CH-001\"", "{", "")) {
        assertError(send(mvc.post().uri(PRODUCTS), body), 400, "INVALID_REQUEST", INVALID);
      }
    }
  }

  @Nested
  class ChangingAProduct {

    UUID wafers;

    @BeforeEach
    void aProductOnSale() {
      wafers =
          catalog
              .typeB("WF-001", chocolate)
              .names("Вафли", "Vafli")
              .nameUzc("Вафлилар")
              .nameEn("Wafers")
              .barcode("4780000000011")
              .descriptions("Описание", "Tavsif")
              .imageUrl("/api/media/0f8fad5b-d9cb-469f-a165-70867728950e.webp")
              .retail(16_000, 300L)
              .wholesale(15_000, 280L)
              .create();
      jdbc.sql("UPDATE products SET created_at = '2026-11-02T08:09:10Z', updated_at = created_at")
          .update();
    }

    @Test
    void replacesTheDetailsAndBothPriceListsAndRecordsBeforeAndAfter() {
      UUID biscuits = catalog.category("Печенье", 20);
      Map<String, Object> before = stored(wafers);
      Map<String, Object> body = typeA("WF-001");
      body.put("version", 1);
      body.put("categoryId", biscuits.toString());
      body.put("barcode", null);
      body.put("nameRu", "Вафли в шоколаде");
      body.put("nameUz", "Shokoladli vafli");
      body.put("nameUzc", null);
      body.put("nameEn", "Chocolate wafers");
      body.put("descriptionRu", null);
      body.put("descriptionUz", "Yangi tavsif");
      body.put("active", false);

      MvcTestResult result = update(wafers, body);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      Map<String, Object> item = JsonPath.read(body(result), "$.item");
      assertThat(item)
          .containsEntry("id", wafers.toString())
          .containsEntry("sku", "WF-001")
          .containsEntry("barcode", null)
          .containsEntry("categoryId", biscuits.toString())
          .containsEntry("nameRu", "Вафли в шоколаде")
          .containsEntry("nameUz", "Shokoladli vafli")
          .containsEntry("nameUzc", null)
          .containsEntry("nameEn", "Chocolate wafers")
          .containsEntry("descriptionRu", null)
          .containsEntry("descriptionUz", "Yangi tavsif")
          .containsEntry("packType", "A")
          .containsEntry("piecesPerBox", 720)
          .containsEntry("blocksPerBox", 12)
          .containsEntry("piecesPerBlock", 60)
          .containsEntry("imageUrl", "/api/media/0f8fad5b-d9cb-469f-a165-70867728950e.webp")
          .containsEntry("active", false)
          .containsEntry("version", 2)
          .containsEntry("allowedUnits", List.of("BOX", "BLOCK"))
          .containsEntry("createdAt", "2026-11-02T08:09:10.000Z")
          .containsEntry(
              "prices",
              Map.of(
                  "retail", Map.of("BOX", "190000", "BLOCK", "16000"),
                  "wholesale", Map.of("BOX", "180000", "BLOCK", "15500")));
      assertThat(Instant.parse((String) item.get("updatedAt")))
          .isAfter(Instant.parse("2026-11-02T08:09:10Z"));
      catalog.verifyIntegrity();
      assertThat(count("product_prices")).isEqualTo(4);
      assertThat(stored(wafers)).containsExactlyInAnyOrderEntriesOf(item);

      Map<String, Object> audit = lastAudit();
      assertThat(audit)
          .containsEntry("actor_id", admin)
          .containsEntry("actor_role", "ADMIN")
          .containsEntry("action", "CATALOG_PRODUCT_UPDATED")
          .containsEntry("entity_type", "CATALOG")
          .containsEntry("entity_id", wafers.toString());
      assertThat(readJson((String) audit.get("before"))).containsExactlyInAnyOrderEntriesOf(before);
      assertThat(readJson((String) audit.get("after"))).containsExactlyInAnyOrderEntriesOf(item);
    }

    @Test
    void theShopShowsTheNewPriceAtOnce() {
      Map<String, Object> body = waferBody();
      prices(body, "retail").put("BOX", "17500");

      assertThat(update(wafers, body)).hasStatusOk();

      MvcTestResult shop = mvc.get().uri("/api/products/" + wafers).exchange();
      assertThat(shop)
          .bodyJson()
          .extractingPath("$.item.pricing.prices[0].priceUzs")
          .isEqualTo("17500");
    }

    @Test
    void whoeverSavesSecondIsToldToReload() {
      assertThat(update(wafers, waferBody())).hasStatusOk();

      Map<String, Object> stale = waferBody();
      stale.put("nameUz", "Kechikkan");
      assertError(update(wafers, stale), 409, "VERSION_CONFLICT", CHANGED);

      assertThat(stored(wafers)).containsEntry("nameUz", "Vafli").containsEntry("version", 2);
      assertThat(count("audit_log")).isEqualTo(1);
    }

    @Test
    void refusesAVersionAheadOfTheStoredOne() {
      Map<String, Object> body = waferBody();
      body.put("version", 2);

      assertError(update(wafers, body), 409, "VERSION_CONFLICT", CHANGED);
      assertThat(stored(wafers)).containsEntry("version", 1);
    }

    @Test
    void theSkuCannotBeChanged() {
      Map<String, Object> body = waferBody();
      body.put("sku", "WF-002");

      assertError(update(wafers, body), 409, "VERSION_CONFLICT", CHANGED);
      assertThat(stored(wafers)).containsEntry("sku", "WF-001").containsEntry("version", 1);
    }

    @Test
    void answersNotFoundForAnUnknownProduct() {
      assertError(update(UUID.randomUUID(), waferBody()), 404, "NOT_FOUND", MISSING);
    }

    @Test
    void looksAtTheCategoryBeforeTheProduct() {
      Map<String, Object> body = waferBody();
      body.put("categoryId", UUID.randomUUID().toString());

      assertError(
          update(wafers, body), 400, "CATEGORY_NOT_FOUND", "The selected category does not exist");
      assertError(
          update(UUID.randomUUID(), body),
          400,
          "CATEGORY_NOT_FOUND",
          "The selected category does not exist");
      assertThat(stored(wafers)).containsEntry("version", 1);
    }

    @Test
    void keepsTheCyrillicAndEnglishNamesItIsNotSentAndClearsTheOnesSentAsNull() {
      Map<String, Object> body = waferBody();
      body.remove("nameUzc");
      body.put("nameEn", null);

      assertThat(update(wafers, body)).hasStatusOk();

      assertThat(stored(wafers)).containsEntry("nameUzc", "Вафлилар").containsEntry("nameEn", null);

      Map<String, Object> next = waferBody();
      next.put("version", 2);
      next.put("nameUzc", null);
      next.remove("nameEn");
      assertThat(update(wafers, next)).hasStatusOk();
      assertThat(stored(wafers)).containsEntry("nameUzc", null).containsEntry("nameEn", null);
    }

    @Test
    void keepsTheChosenPackagesItIsNotSent() {
      jdbc.sql("UPDATE products SET allowed_units = '{PIECE}' WHERE id = ?").param(wafers).update();
      Map<String, Object> body = waferBody();

      assertThat(update(wafers, body)).hasStatusOk();
      assertThat(storedUnits(wafers)).isEqualTo("PIECE");

      body.put("version", 2);
      body.put("allowedUnits", List.of("PIECE", "BOX"));
      assertThat(update(wafers, body)).hasStatusOk();
      assertThat(storedUnits(wafers)).isEqualTo("PIECE,BOX");
      assertThat(stored(wafers)).containsEntry("allowedUnits", List.of("PIECE", "BOX"));
    }

    @Test
    void leavesAProductOlderThanTheChoiceOfPackagesWithoutOne() {
      assertThat(storedUnits(wafers)).isNull();

      assertThat(update(wafers, waferBody())).hasStatusOk();

      assertThat(storedUnits(wafers)).isNull();
      assertThat(stored(wafers)).containsEntry("allowedUnits", List.of("BOX", "PIECE"));
    }

    @Test
    void aNewPackTypeBringsItsOwnPackagesUnlessOthersAreChosen() {
      jdbc.sql("UPDATE products SET allowed_units = '{PIECE}' WHERE id = ?").param(wafers).update();
      Map<String, Object> toTypeA = typeA("WF-001");
      toTypeA.put("version", 1);

      assertThat(update(wafers, toTypeA)).hasStatusOk();
      assertThat(storedUnits(wafers)).isEqualTo("BOX,BLOCK");

      Map<String, Object> back = waferBody();
      back.put("version", 2);
      back.put("allowedUnits", List.of("BOX"));
      assertThat(update(wafers, back)).hasStatusOk();
      assertThat(storedUnits(wafers)).isEqualTo("BOX");
      catalog.verifyIntegrity();
    }

    @Test
    void aProductWithoutAnUzbekNameCanStillBeSavedWhileItsNamesStayAsTheyAre() {
      jdbc.sql("UPDATE products SET name_uz = '' WHERE id = ?").param(wafers).update();
      Map<String, Object> body = waferBody();
      body.put("nameUz", "");
      body.put("nameRu", " Вафли ");
      prices(body, "retail").put("BOX", "17000");

      assertThat(update(wafers, body)).hasStatusOk();
      assertThat(stored(wafers)).containsEntry("nameUz", "").containsEntry("version", 2);

      body.put("version", 2);
      body.remove("nameUz");
      assertThat(update(wafers, body)).hasStatusOk();
    }

    @Test
    void changingANameOfSuchAProductAsksForTheUzbekOne() {
      jdbc.sql("UPDATE products SET name_uz = '' WHERE id = ?").param(wafers).update();
      String message = "An Uzbek Latin name is required when creating or changing names";
      List<Consumer<Map<String, Object>>> renames =
          List.of(
              body -> body.put("nameRu", "Вафли новые"),
              body -> body.put("nameUzc", "Янги"),
              body -> body.put("nameUzc", null),
              body -> body.put("nameEn", "New wafers"));
      for (Consumer<Map<String, Object>> rename : renames) {
        Map<String, Object> body = waferBody();
        body.put("nameUz", "");
        rename.accept(body);
        assertError(update(wafers, body), 400, "UZ_NAME_REQUIRED", message);
      }
      Map<String, Object> removed = waferBody();
      removed.remove("nameUz");
      removed.put("nameRu", "Вафли новые");
      assertError(update(wafers, removed), 400, "UZ_NAME_REQUIRED", message);
      assertThat(stored(wafers)).containsEntry("version", 1);
      // someone who is looking at an old version is told that first
      removed.put("version", 2);
      assertError(update(wafers, removed), 409, "VERSION_CONFLICT", CHANGED);

      Map<String, Object> named = waferBody();
      named.put("nameRu", "Вафли новые");
      assertThat(update(wafers, named)).hasStatusOk();
    }

    @Test
    void takingTheUzbekNameAwayIsAChangeOfNames() {
      Map<String, Object> body = waferBody();
      body.put("nameUz", " ");

      assertError(
          update(wafers, body),
          400,
          "UZ_NAME_REQUIRED",
          "An Uzbek Latin name is required when creating or changing names");
    }

    @Test
    void anUzbekNameSentAsNullIsAskedForInTheShortWording() {
      Map<String, Object> body = waferBody();
      body.put("nameUz", null);
      body.put("unknown", true);

      assertError(update(wafers, body), 400, "UZ_NAME_REQUIRED", UZ_NAME);
    }

    @Test
    void refusesABodyThatIsNotExactlyAProductWithItsVersion() {
      List<Consumer<Map<String, Object>>> broken =
          List.of(
              body -> body.remove("version"),
              body -> body.put("version", 0),
              body -> body.put("version", "1"),
              body -> body.put("version", 1.5),
              body -> body.put("version", null),
              body -> body.put("expectedVersion", 1),
              body -> body.put("sku", ""),
              body -> body.put("piecesPerBox", 0),
              body -> prices(body, "retail").put("BOX", "0"),
              body -> {
                body.put("nameRu", "");
                body.put("nameUz", "");
                body.put("nameUzc", " ");
                body.put("nameEn", null);
              },
              body -> {
                // the names kept in the database do not make up for sending none
                body.remove("nameRu");
                body.remove("nameUz");
                body.remove("nameUzc");
                body.remove("nameEn");
              });
      for (Consumer<Map<String, Object>> change : broken) {
        Map<String, Object> body = waferBody();
        change.accept(body);
        assertError(update(wafers, body), 400, "INVALID_REQUEST", INVALID);
      }
      assertError(
          send(mvc.patch().uri(PRODUCTS + "/WF-001"), json(waferBody())),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertError(
          send(mvc.patch().uri(PRODUCTS + "/" + wafers + "?force=1"), json(waferBody())),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(stored(wafers)).containsEntry("version", 1);
      assertThat(count("audit_log")).isZero();
    }

    @Test
    void aPackTypeCannotChangeWhileCustomersHavePersonalPrices() {
      UUID customer = identity.customerId(identity.customer("+998901234567", "Aziz"));
      catalog.personalPrice(customer, wafers, "B", "BOX", 14_000);
      Map<String, Object> toTypeA = typeA("WF-001");
      toTypeA.put("version", 1);

      assertError(
          update(wafers, toTypeA),
          409,
          "OVERRIDE_INCOMPATIBLE",
          "Remove incompatible customer prices before changing the packaging type");
      assertThat(stored(wafers)).containsEntry("packType", "B").containsEntry("version", 1);
      assertThat(count("product_prices")).isEqualTo(4);
    }

    @Test
    void aPackageCannotGrowUntilAPersonalPriceWouldMakeAPieceFree() {
      UUID customer = identity.customerId(identity.customer("+998901234567", "Aziz"));
      catalog.personalPrice(customer, wafers, "B", "BOX", 30);
      catalog.personalPrice(customer, wafers, "B", "PIECE", 1);
      Map<String, Object> body = waferBody();
      body.put("piecesPerBox", 61);

      assertError(
          update(wafers, body),
          409,
          "OVERRIDE_INCOMPATIBLE",
          "Existing customer prices are incompatible with this package size");
      assertThat(stored(wafers)).containsEntry("piecesPerBox", 60).containsEntry("version", 1);

      body.put("piecesPerBox", 60);
      assertThat(update(wafers, body)).hasStatusOk();
      catalog.verifyIntegrity();
    }

    @Test
    void aTypeAPackageIsMeasuredAgainstThePersonalBlockPrice() {
      UUID bar = catalog.typeA("CH-001", chocolate).wholesale(180_000, 15_500L).create();
      UUID customer = identity.customerId(identity.customer("+998901234567", "Aziz"));
      catalog.personalPrice(customer, bar, "A", "BOX", 1);
      catalog.personalPrice(customer, bar, "A", "BLOCK", 30);
      Map<String, Object> body = typeA("CH-001");
      body.put("version", 1);
      body.put("piecesPerBox", 732);
      body.put("piecesPerBlock", 61);

      assertError(
          update(bar, body),
          409,
          "OVERRIDE_INCOMPATIBLE",
          "Existing customer prices are incompatible with this package size");

      body.put("piecesPerBox", 720);
      body.put("piecesPerBlock", 60);
      assertThat(update(bar, body)).hasStatusOk();
    }

    private Map<String, Object> waferBody() {
      Map<String, Object> body = typeB("WF-001");
      body.put("version", 1);
      body.put("nameRu", "Вафли");
      body.put("nameUz", "Vafli");
      body.put("nameUzc", "Вафлилар");
      body.put("nameEn", "Wafers");
      body.put("barcode", "4780000000011");
      body.put("descriptionRu", "Описание");
      body.put("descriptionUz", "Tavsif");
      prices(body, "retail").put("PIECE", "300");
      prices(body, "wholesale").put("PIECE", "280");
      return body;
    }
  }

  @Nested
  class DeletingAProduct {

    @Test
    void removesAnArchivedProductThatWasNeverOrderedAndRecordsIt() {
      UUID id =
          catalog
              .typeA("CH-001", chocolate)
              .imageUrl("/api/media/0f8fad5b-d9cb-469f-a165-70867728950e.webp")
              .allowedUnits("{BLOCK}")
              .inactive()
              .create();
      jdbc.sql(
              "INSERT INTO product_images (product_id, url, mime_type, size_bytes)"
                  + " VALUES (?, '/api/media/0f8fad5b-d9cb-469f-a165-70867728950e.webp',"
                  + " 'image/webp', 1000)")
          .param(id)
          .update();
      UUID other = catalog.typeB("WF-001", chocolate).create();
      Map<String, Object> before = stored(id);

      MvcTestResult result = delete(PRODUCTS, id, "{\"version\":1}");

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(result).bodyJson().isStrictlyEqualTo("{\"ok\":true}");
      catalog.verifyIntegrity();
      assertThat(jdbc.sql("SELECT id FROM products").query(UUID.class).list())
          .containsExactly(other);
      assertThat(count("product_images")).isZero();
      assertThat(
              jdbc.sql("SELECT DISTINCT product_id FROM product_prices").query(UUID.class).list())
          .containsExactly(other);

      Map<String, Object> audit = lastAudit();
      assertThat(audit)
          .containsEntry("actor_id", admin)
          .containsEntry("actor_role", "ADMIN")
          .containsEntry("action", "CATALOG_PRODUCT_DELETED")
          .containsEntry("entity_type", "CATALOG")
          .containsEntry("entity_id", id.toString());
      // As in the system being replaced, the record of a deleted product leaves its packages out.
      before.remove("allowedUnits");
      assertThat(readJson((String) audit.get("before"))).containsExactlyInAnyOrderEntriesOf(before);
      assertThat(readJson((String) audit.get("after")))
          .containsExactlyInAnyOrderEntriesOf(
              Map.of("deleted", true, "sku", "CH-001", "mediaRetained", true));
    }

    @Test
    void aProductOnSaleMustBeArchivedFirst() {
      UUID id = catalog.typeB("WF-001", chocolate).create();

      assertError(
          delete(PRODUCTS, id, "{\"version\":1}"),
          409,
          "PRODUCT_ARCHIVE_REQUIRED",
          "Archive the product before deleting it");
      assertThat(count("products")).isEqualTo(1);
    }

    @Test
    void aProductThatWasOrderedStaysArchived() {
      UUID id = catalog.typeB("WF-001", chocolate).create();
      UUID customer = identity.customer("+998901234567", "Aziz");
      identity.session(customer, OTHER_TOKEN, Duration.ofMinutes(1), Duration.ZERO);
      placeOrder(OTHER_TOKEN, id);
      jdbc.sql("UPDATE products SET active = FALSE WHERE id = ?").param(id).update();

      assertError(
          delete(PRODUCTS, id, "{\"version\":1}"),
          409,
          "PRODUCT_IN_USE",
          "This product has order history or personal prices; keep it archived");
      assertThat(count("products")).isEqualTo(1);
      assertThat(count("product_prices")).isEqualTo(2);
    }

    @Test
    void aProductWithAPersonalPriceStaysArchived() {
      UUID id = catalog.typeB("WF-001", chocolate).inactive().create();
      UUID customer = identity.customerId(identity.customer("+998901234567", "Aziz"));
      catalog.personalPrice(customer, id, "B", "BOX", 14_000);

      assertError(
          delete(PRODUCTS, id, "{\"version\":1}"),
          409,
          "PRODUCT_IN_USE",
          "This product has order history or personal prices; keep it archived");
      assertThat(count("products")).isEqualTo(1);
    }

    @Test
    void checksTheVersionBeforeAnythingElseAboutTheProduct() {
      UUID id = catalog.typeB("WF-001", chocolate).create();

      assertError(delete(PRODUCTS, id, "{\"version\":2}"), 409, "VERSION_CONFLICT", CHANGED);
      assertError(
          delete(PRODUCTS, UUID.randomUUID(), "{\"version\":1}"), 404, "NOT_FOUND", MISSING);
    }

    @Test
    void refusesABodyThatIsNotExactlyAVersion() {
      UUID id = catalog.typeB("WF-001", chocolate).inactive().create();

      for (String body :
          List.of(
              "{}",
              "{\"version\":0}",
              "{\"version\":\"1\"}",
              "{\"version\":1.5}",
              "{\"version\":null}",
              "{\"version\":1,\"force\":true}",
              "[1]")) {
        assertError(delete(PRODUCTS, id, body), 400, "INVALID_REQUEST", INVALID);
      }
      assertError(
          send(mvc.delete().uri(PRODUCTS + "/" + id + "?force=1"), "{\"version\":1}"),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertError(
          send(mvc.delete().uri(PRODUCTS + "/WF-001"), "{\"version\":1}"),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(count("products")).isEqualTo(1);
    }
  }

  @Nested
  class Categories {

    @Test
    void listsEveryCategoryInTheShopsOrderWithItsProducts() {
      UUID hidden = catalog.category("Архив", "Arxiv", "Архив", "Archive", 5, false);
      UUID biscuits = catalog.category("Печенье", 10);
      catalog.typeB("A", chocolate).create();
      catalog.typeB("B", chocolate).inactive().create();
      catalog.typeB("C", biscuits).create();
      // Two categories in the same place come by Russian name, whatever their ids.
      boolean chocolateHasTheSmallerId = chocolate.toString().compareTo(biscuits.toString()) < 0;
      jdbc.sql("UPDATE categories SET name_ru = ? WHERE id = ?")
          .params(chocolateHasTheSmallerId ? "Шоколад" : "Вафли", chocolate)
          .update();
      jdbc.sql("UPDATE categories SET name_ru = ? WHERE id = ?")
          .params(chocolateHasTheSmallerId ? "Печенье" : "Яблоки", biscuits)
          .update();
      UUID first = chocolateHasTheSmallerId ? biscuits : chocolate;
      UUID second = chocolateHasTheSmallerId ? chocolate : biscuits;

      MvcTestResult result = get(CATEGORIES, IdentityFixture.SESSION_TOKEN);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      String json = body(result);
      assertThat(JsonPath.<List<String>>read(json, "$.items[*].id"))
          .containsExactly(hidden.toString(), first.toString(), second.toString());
      assertThat(JsonPath.<Map<String, Object>>read(json, "$.items[0]"))
          .containsExactlyInAnyOrderEntriesOf(
              mapOf(
                  "id",
                  hidden.toString(),
                  "nameRu",
                  "Архив",
                  "nameUz",
                  "Arxiv",
                  "nameUzc",
                  "Архив",
                  "nameEn",
                  "Archive",
                  "sortOrder",
                  5,
                  "active",
                  false,
                  "version",
                  1,
                  "productCount",
                  0));
      assertThat(JsonPath.<List<Integer>>read(json, "$.items[*].productCount"))
          .containsExactly(0, chocolateHasTheSmallerId ? 1 : 2, chocolateHasTheSmallerId ? 2 : 1);
      assertThat(JsonPath.<Map<String, Object>>read(json, "$.items[2]"))
          .containsEntry("nameUzc", null)
          .containsEntry("nameEn", null);
      assertError(get(CATEGORIES, "page", "1"), 400, "INVALID_REQUEST", INVALID);
    }

    @Test
    void ordersCategoriesOfTheSamePlaceAndNameById() {
      jdbc.sql("DELETE FROM categories").update();
      List<String> ids = new ArrayList<>();
      for (int i = 0; i < 3; i++) {
        ids.add(catalog.category("Одинаковая", 1).toString());
      }
      ids.sort(String::compareTo);

      assertThat(
              JsonPath.<List<String>>read(
                  body(get(CATEGORIES, IdentityFixture.SESSION_TOKEN)), "$.items[*].id"))
          .containsExactlyElementsOf(ids);
    }

    @Test
    void listsAtMostTwoThousandCategories() {
      jdbc.sql(
              """
              INSERT INTO categories (id, name_ru, name_uz, sort_order, active)
              SELECT gen_random_uuid(), 'К' || n, 'K' || n, 100 + n, TRUE
              FROM generate_series(1, 2000) AS n
              """)
          .update();

      String json = body(get(CATEGORIES, IdentityFixture.SESSION_TOKEN));

      assertThat(JsonPath.<Integer>read(json, "$.items.length()")).isEqualTo(2000);
      assertThat(JsonPath.<String>read(json, "$.items[0].id")).isEqualTo(chocolate.toString());
      assertThat(JsonPath.<String>read(json, "$.items[1999].nameUz")).isEqualTo("K1999");
    }

    @Test
    void createsACategoryAndRecordsIt() {
      Map<String, Object> body = categoryBody();
      body.put("nameRu", " Печенье ");
      body.put("nameUz", " Pechenye ");
      body.put("nameEn", "Biscuits");

      MvcTestResult result = send(mvc.post().uri(CATEGORIES), json(body));

      assertThat(result).hasStatus(201).hasHeader("Cache-Control", "no-store");
      Map<String, Object> item = JsonPath.read(body(result), "$.item");
      String id = (String) item.get("id");
      Map<String, Object> expected =
          mapOf(
              "id",
              id,
              "nameRu",
              "Печенье",
              "nameUz",
              "Pechenye",
              "nameUzc",
              null,
              "nameEn",
              "Biscuits",
              "sortOrder",
              20,
              "active",
              true,
              "version",
              1,
              "productCount",
              0);
      assertThat(item).containsExactlyInAnyOrderEntriesOf(expected);
      assertThat(
              jdbc.sql(
                      "SELECT name_ru || '|' || name_uz || '|' || sort_order || '|' || active"
                          + " || '|' || (created_at = updated_at) FROM categories"
                          + " WHERE id = ?::uuid")
                  .param(id)
                  .query(String.class)
                  .single())
          .isEqualTo("Печенье|Pechenye|20|true|true");

      Map<String, Object> audit = lastAudit();
      assertThat(audit)
          .containsEntry("actor_id", admin)
          .containsEntry("actor_role", "ADMIN")
          .containsEntry("action", "CATALOG_CATEGORY_CREATED")
          .containsEntry("entity_type", "CATALOG")
          .containsEntry("entity_id", id)
          .containsEntry("before", null);
      expected.remove("productCount");
      assertThat(readJson((String) audit.get("after")))
          .containsExactlyInAnyOrderEntriesOf(expected);
    }

    @Test
    void aNewCategoryNeedsItsUzbekName() {
      List<Consumer<Map<String, Object>>> withoutUzbekName =
          List.of(
              body -> body.remove("nameUz"),
              body -> body.put("nameUz", null),
              body -> body.put("nameUz", "  "),
              body -> {
                body.put("nameUz", "");
                body.put("sortOrder", -1);
              });
      for (Consumer<Map<String, Object>> change : withoutUzbekName) {
        Map<String, Object> body = categoryBody();
        change.accept(body);
        assertError(send(mvc.post().uri(CATEGORIES), json(body)), 400, "UZ_NAME_REQUIRED", UZ_NAME);
      }
      assertThat(count("categories")).isEqualTo(1);
    }

    @Test
    void refusesABodyThatIsNotExactlyACategory() {
      List<Consumer<Map<String, Object>>> broken =
          List.of(
              body -> body.remove("sortOrder"),
              body -> body.remove("active"),
              body -> body.put("version", 1),
              body -> body.put("productCount", 0),
              body -> body.put("sortOrder", -1),
              body -> body.put("sortOrder", 1.5),
              body -> body.put("sortOrder", "20"),
              body -> body.put("sortOrder", 2_147_483_648L),
              body -> body.put("sortOrder", null),
              body -> body.put("active", "yes"),
              body -> body.put("nameUz", "x".repeat(201)),
              body -> body.put("nameUz", "Pech\u0001enye"),
              body -> body.put("nameUz", 20),
              body -> body.put("nameRu", null),
              body -> body.put("nameRu", "я".repeat(201)),
              body -> body.put("nameUzc", "line\nbreak"),
              body -> body.put("nameEn", 5));
      for (Consumer<Map<String, Object>> change : broken) {
        Map<String, Object> body = categoryBody();
        change.accept(body);
        assertError(send(mvc.post().uri(CATEGORIES), json(body)), 400, "INVALID_REQUEST", INVALID);
      }
      assertError(
          send(mvc.post().uri(CATEGORIES + "?x=1"), json(categoryBody())),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(count("categories")).isEqualTo(1);

      Map<String, Object> atTheLimits = categoryBody();
      atTheLimits.put("nameUz", "x".repeat(200));
      atTheLimits.put("sortOrder", 2_147_483_647);
      atTheLimits.remove("nameRu");
      MvcTestResult accepted = send(mvc.post().uri(CATEGORIES), json(atTheLimits));
      assertThat(accepted).hasStatus(201);
      assertThat(accepted).bodyJson().extractingPath("$.item.nameRu").isEqualTo("");
      assertThat(accepted).bodyJson().extractingPath("$.item.sortOrder").isEqualTo(2_147_483_647);
    }

    @Test
    void changesACategoryAndRecordsBeforeAndAfter() {
      catalog.typeB("A", chocolate).create();
      Map<String, Object> body = categoryBody();
      body.put("version", 1);
      body.put("nameRu", "Шоколад и конфеты");
      body.put("nameUz", "Shokolad va konfetlar");
      body.put("nameUzc", "Шоколад ва конфетлар");
      body.put("sortOrder", 3);
      body.put("active", false);

      MvcTestResult result = send(mvc.patch().uri(CATEGORIES + "/" + chocolate), json(body));

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      Map<String, Object> item = JsonPath.read(body(result), "$.item");
      Map<String, Object> expected =
          mapOf(
              "id",
              chocolate.toString(),
              "nameRu",
              "Шоколад и конфеты",
              "nameUz",
              "Shokolad va konfetlar",
              "nameUzc",
              "Шоколад ва конфетлар",
              "nameEn",
              null,
              "sortOrder",
              3,
              "active",
              false,
              "version",
              2,
              "productCount",
              1);
      assertThat(item).containsExactlyInAnyOrderEntriesOf(expected);
      assertThat(
              jdbc.sql("SELECT updated_at > created_at FROM categories WHERE id = ?")
                  .param(chocolate)
                  .query(Boolean.class)
                  .single())
          .isTrue();

      Map<String, Object> audit = lastAudit();
      assertThat(audit)
          .containsEntry("action", "CATALOG_CATEGORY_UPDATED")
          .containsEntry("entity_type", "CATALOG")
          .containsEntry("entity_id", chocolate.toString())
          .containsEntry("actor_id", admin);
      assertThat(readJson((String) audit.get("before")))
          .containsExactlyInAnyOrderEntriesOf(
              mapOf(
                  "id",
                  chocolate.toString(),
                  "nameRu",
                  "Шоколад",
                  "nameUz",
                  "Shokolad",
                  "nameUzc",
                  null,
                  "nameEn",
                  null,
                  "sortOrder",
                  10,
                  "active",
                  true,
                  "version",
                  1));
      expected.remove("productCount");
      assertThat(readJson((String) audit.get("after")))
          .containsExactlyInAnyOrderEntriesOf(expected);
    }

    @Test
    void hidingACategoryTakesItsProductsOutOfTheShop() {
      UUID product = catalog.typeB("A", chocolate).create();
      Map<String, Object> body = categoryBody();
      body.put("version", 1);
      body.put("nameUz", "Shokolad");
      body.put("active", false);

      assertThat(send(mvc.patch().uri(CATEGORIES + "/" + chocolate), json(body))).hasStatusOk();

      assertThat(mvc.get().uri("/api/products/" + product)).hasStatus(404);
    }

    @Test
    void keepsTheNamesItIsNotSentAndClearsTheOnesSentAsNull() {
      UUID full = catalog.category("Печенье", "Pechenye", "Печенье", "Biscuits", 20, true);
      Map<String, Object> body = categoryBody();
      body.put("version", 1);
      body.put("nameUzc", null);

      assertThat(send(mvc.patch().uri(CATEGORIES + "/" + full), json(body))).hasStatusOk();

      assertThat(
              jdbc.sql(
                      "SELECT coalesce(name_uzc, '-') || '|' || coalesce(name_en, '-')"
                          + " FROM categories WHERE id = ?")
                  .param(full)
                  .query(String.class)
                  .single())
          .isEqualTo("-|Biscuits");
    }

    @Test
    void whoeverSavesSecondIsToldToReload() {
      Map<String, Object> body = categoryBody();
      body.put("version", 1);
      assertThat(send(mvc.patch().uri(CATEGORIES + "/" + chocolate), json(body))).hasStatusOk();

      body.put("nameUz", "Kechikkan");
      assertError(
          send(mvc.patch().uri(CATEGORIES + "/" + chocolate), json(body)),
          409,
          "VERSION_CONFLICT",
          CHANGED);
      body.put("version", 3);
      assertError(
          send(mvc.patch().uri(CATEGORIES + "/" + chocolate), json(body)),
          409,
          "VERSION_CONFLICT",
          CHANGED);
      assertThat(
              jdbc.sql("SELECT name_uz || '|' || version FROM categories WHERE id = ?")
                  .param(chocolate)
                  .query(String.class)
                  .single())
          .isEqualTo("Pechenye|2");
      assertError(
          send(mvc.patch().uri(CATEGORIES + "/" + UUID.randomUUID()), json(body)),
          404,
          "NOT_FOUND",
          MISSING);
    }

    @Test
    void aCategoryWithoutAnUzbekNameCanBeReorderedButNotRenamed() {
      UUID legacy = catalog.category("Старая", "", null, null, 30, true);
      Map<String, Object> body = categoryBody();
      body.put("version", 1);
      body.put("nameRu", "Старая");
      body.remove("nameUz");
      body.put("sortOrder", 31);

      assertThat(send(mvc.patch().uri(CATEGORIES + "/" + legacy), json(body))).hasStatusOk();

      body.put("version", 2);
      body.put("nameRu", "Новая");
      assertError(
          send(mvc.patch().uri(CATEGORIES + "/" + legacy), json(body)),
          400,
          "UZ_NAME_REQUIRED",
          "An Uzbek Latin name is required when changing names");
      body.put("nameRu", "Старая");
      body.put("nameEn", "Old");
      assertError(
          send(mvc.patch().uri(CATEGORIES + "/" + legacy), json(body)),
          400,
          "UZ_NAME_REQUIRED",
          "An Uzbek Latin name is required when changing names");
      // someone who is looking at an old version is told that first
      body.put("version", 1);
      assertError(
          send(mvc.patch().uri(CATEGORIES + "/" + legacy), json(body)),
          409,
          "VERSION_CONFLICT",
          CHANGED);
    }

    @Test
    void aChangeThatLeavesNoNameAtAllIsAskedForTheUzbekOne() {
      Map<String, Object> body = categoryBody();
      body.put("version", 1);
      body.put("nameRu", " ");
      body.put("nameUz", "");

      assertError(
          send(mvc.patch().uri(CATEGORIES + "/" + chocolate), json(body)),
          400,
          "UZ_NAME_REQUIRED",
          UZ_NAME);
      body.put("nameUz", null);
      assertError(
          send(mvc.patch().uri(CATEGORIES + "/" + chocolate), json(body)),
          400,
          "UZ_NAME_REQUIRED",
          UZ_NAME);
      // anything else wrong with the body is said first
      body.put("nameUz", "");
      body.put("sortOrder", -1);
      assertError(
          send(mvc.patch().uri(CATEGORIES + "/" + chocolate), json(body)),
          400,
          "INVALID_REQUEST",
          INVALID);
      body.put("sortOrder", 1);
      body.remove("version");
      assertError(
          send(mvc.patch().uri(CATEGORIES + "/" + chocolate), json(body)),
          400,
          "INVALID_REQUEST",
          INVALID);
    }

    @Test
    void removesAnEmptyCategoryAndRecordsIt() {
      UUID empty = catalog.category("Пустая", "Bo'sh", null, "Empty", 40, false);

      MvcTestResult result = delete(CATEGORIES, empty, "{\"version\":1}");

      assertThat(result).hasStatusOk();
      assertThat(result).bodyJson().isStrictlyEqualTo("{\"ok\":true}");
      assertThat(jdbc.sql("SELECT id FROM categories").query(UUID.class).list())
          .containsExactly(chocolate);
      Map<String, Object> audit = lastAudit();
      assertThat(audit)
          .containsEntry("action", "CATALOG_CATEGORY_DELETED")
          .containsEntry("entity_type", "CATALOG")
          .containsEntry("entity_id", empty.toString())
          .containsEntry("actor_id", admin);
      assertThat(readJson((String) audit.get("before")))
          .containsExactlyInAnyOrderEntriesOf(
              mapOf(
                  "id",
                  empty.toString(),
                  "nameRu",
                  "Пустая",
                  "nameUz",
                  "Bo'sh",
                  "nameUzc",
                  null,
                  "nameEn",
                  "Empty",
                  "sortOrder",
                  40,
                  "active",
                  false,
                  "version",
                  1));
      assertThat(readJson((String) audit.get("after")))
          .containsExactlyInAnyOrderEntriesOf(Map.of("deleted", true));
    }

    @Test
    void aCategoryWithProductsCanOnlyBeHidden() {
      catalog.typeB("A", chocolate).inactive().create();

      assertError(
          delete(CATEGORIES, chocolate, "{\"version\":1}"),
          409,
          "CATEGORY_IN_USE",
          "This category contains products; hide it instead");
      assertThat(count("categories")).isEqualTo(1);
    }

    @Test
    void deletionChecksTheVersionAndTheBody() {
      assertError(
          delete(CATEGORIES, chocolate, "{\"version\":2}"), 409, "VERSION_CONFLICT", CHANGED);
      assertError(
          delete(CATEGORIES, UUID.randomUUID(), "{\"version\":1}"), 404, "NOT_FOUND", MISSING);
      assertError(delete(CATEGORIES, chocolate, "{}"), 400, "INVALID_REQUEST", INVALID);
      assertError(
          delete(CATEGORIES, chocolate, "{\"version\":1,\"cascade\":true}"),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertError(
          send(mvc.delete().uri(CATEGORIES + "/chocolate"), "{\"version\":1}"),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(count("categories")).isEqualTo(1);
    }
  }

  // --- requests ---

  private MvcTestResult get(String address, String... tokenOrParameters) {
    boolean ownToken = tokenOrParameters.length == 1;
    MockMvcTester.MockMvcRequestBuilder request =
        mvc.get()
            .uri(address)
            .cookie(
                new Cookie(
                    SESSION_COOKIE,
                    ownToken ? tokenOrParameters[0] : IdentityFixture.SESSION_TOKEN));
    for (int i = 0; !ownToken && i < tokenOrParameters.length; i += 2) {
      request.param(tokenOrParameters[i], tokenOrParameters[i + 1]);
    }
    MvcTestResult result = request.exchange();
    identity.sync();
    return result;
  }

  private MvcTestResult create(Map<String, Object> body) {
    return send(mvc.post().uri(PRODUCTS), json(body));
  }

  private MvcTestResult update(UUID id, Map<String, Object> body) {
    return send(mvc.patch().uri(PRODUCTS + "/" + id), json(body));
  }

  private MvcTestResult delete(String collection, UUID id, String body) {
    return send(mvc.delete().uri(collection + "/" + id), body);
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

  private void placeOrder(String token, UUID product) {
    Cookie session = new Cookie(SESSION_COOKIE, token);
    MvcTestResult quote =
        mvc.post()
            .uri("/api/orders/quote")
            .header("Origin", ORIGIN)
            .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
            .cookie(session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                """
                {"items":[{"productId":"%s","unit":"BOX","quantity":1}],
                 "fulfillment":{"deliveryMethod":"STORE","contactName":"Aziz","contactPhone":null,
                   "carNumber":null,"deliveryAddress":null,"deliveryDetails":null,"note":null}}
                """
                    .formatted(product))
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
  }

  // --- bodies ---

  /** 12 blocks of 60 pieces; box 190 000 and block 16 000 retail, 180 000 and 15 500 wholesale. */
  private Map<String, Object> typeA(String sku) {
    Map<String, Object> body = product(sku, "A", 720, 12, 60);
    prices(body, "retail").putAll(Map.of("BOX", "190000", "BLOCK", "16000"));
    prices(body, "wholesale").putAll(Map.of("BOX", "180000", "BLOCK", "15500"));
    return body;
  }

  /** 60 pieces in a box; box 16 000 retail and 15 000 wholesale, no piece price of its own. */
  private Map<String, Object> typeB(String sku) {
    Map<String, Object> body = product(sku, "B", 60, null, null);
    prices(body, "retail").put("BOX", "16000");
    prices(body, "wholesale").put("BOX", "15000");
    return body;
  }

  private Map<String, Object> product(
      String sku, String packType, int piecesPerBox, Integer blocksPerBox, Integer piecesPerBlock) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("sku", sku);
    body.put("barcode", null);
    body.put("categoryId", chocolate.toString());
    body.put("nameRu", "Товар");
    body.put("nameUz", "Mahsulot");
    body.put("descriptionRu", null);
    body.put("descriptionUz", null);
    body.put("packType", packType);
    body.put("piecesPerBox", piecesPerBox);
    body.put("blocksPerBox", blocksPerBox);
    body.put("piecesPerBlock", piecesPerBlock);
    body.put("active", true);
    Map<String, Object> prices = new LinkedHashMap<>();
    prices.put("retail", new LinkedHashMap<String, Object>());
    prices.put("wholesale", new LinkedHashMap<String, Object>());
    body.put("prices", prices);
    return body;
  }

  private Map<String, Object> categoryBody() {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("nameRu", "Печенье");
    body.put("nameUz", "Pechenye");
    body.put("sortOrder", 20);
    body.put("active", true);
    return body;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> pricesOf(Map<String, Object> body) {
    return (Map<String, Object>) body.get("prices");
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> prices(Map<String, Object> body, String tier) {
    return (Map<String, Object>) pricesOf(body).get(tier);
  }

  private static String json(Map<String, Object> body) {
    return JSON.writeValueAsString(body);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> readJson(String json) {
    return JSON.readValue(json, Map.class);
  }

  /** {@link Map#of} for maps that hold {@code null}. */
  private static Map<String, Object> mapOf(Object... keysAndValues) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i < keysAndValues.length; i += 2) {
      map.put((String) keysAndValues[i], keysAndValues[i + 1]);
    }
    return map;
  }

  // --- what is stored ---

  /** The product as the API shows it now. */
  private Map<String, Object> stored(UUID id) {
    return new LinkedHashMap<>(
        JsonPath.<Map<String, Object>>read(
            body(get(PRODUCTS + "/" + id, IdentityFixture.SESSION_TOKEN)), "$.item"));
  }

  private String storedUnits(UUID id) {
    return jdbc.sql("SELECT array_to_string(allowed_units, ',') FROM products WHERE id = ?")
        .param(id)
        .query(String.class)
        .optional()
        .orElse(null);
  }

  private List<String> skus(MvcTestResult result) {
    assertThat(result).hasStatusOk();
    return JsonPath.read(body(result), "$.items[*].sku");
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
}
