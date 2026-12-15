package uz.obo.platform.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;

/** The public catalog API, end to end against PostgreSQL. Contract: api/openapi/catalog.yaml. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CatalogApiIT {

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;

  CatalogFixture fixture;

  @BeforeEach
  void setUp() {
    fixture = new CatalogFixture(jdbc);
  }

  @Nested
  class Categories {

    @Test
    void listsActiveCategoriesInDisplayOrder() {
      UUID biscuits = fixture.category("Печенье", "Pechenye", null, null, 20, true);
      UUID chocolate = fixture.category("Шоколад", "Shokolad", "Шоколад уз", "Chocolate", 10, true);
      UUID alsoTwenty = fixture.category("Вафли", "Vafli", null, null, 20, true);
      fixture.category("Архив", "Arxiv", null, null, 5, false);

      assertThat(mvc.get().uri("/api/categories"))
          .hasStatusOk()
          .bodyJson()
          .isStrictlyEqualTo(
              """
              {"items": [
                {"id": "%s", "nameRu": "Шоколад", "nameUz": "Shokolad", "nameUzc": "Шоколад уз",
                 "nameEn": "Chocolate", "sortOrder": 10},
                {"id": "%s", "nameRu": "Вафли", "nameUz": "Vafli", "nameUzc": null,
                 "nameEn": null, "sortOrder": 20},
                {"id": "%s", "nameRu": "Печенье", "nameUz": "Pechenye", "nameUzc": null,
                 "nameEn": null, "sortOrder": 20}
              ]}
              """
                  .formatted(chocolate, alsoTwenty, biscuits));
    }

    @Test
    void takesNoParameters() {
      assertInvalidRequest(mvc.get().uri("/api/categories").param("active", "false").exchange());
    }
  }

  @Nested
  class ProductList {

    @Test
    void showsATypeAProductWithBoxAndBlockPrices() {
      UUID category = fixture.category("Шоколад", 10);
      UUID product =
          fixture
              .typeA("CH-001", category)
              .names("Шоколад молочный", "Sutli shokolad")
              .nameUzc("Сутли шоколад")
              .nameEn("Milk chocolate")
              .barcode("4780000000011")
              .descriptions("Описание", "Tavsif")
              .imageUrl("/api/media/0f8fad5b-d9cb-469f-a165-70867728950e.webp")
              .create();
      fixture.verifyIntegrity();

      assertThat(mvc.get().uri("/api/products"))
          .hasStatusOk()
          .bodyJson()
          .isStrictlyEqualTo(
              """
              {
                "items": [{
                  "id": "%s",
                  "sku": "CH-001",
                  "barcode": "4780000000011",
                  "nameRu": "Шоколад молочный",
                  "nameUz": "Sutli shokolad",
                  "nameUzc": "Сутли шоколад",
                  "nameEn": "Milk chocolate",
                  "allowedUnits": ["BOX", "BLOCK"],
                  "descriptionRu": "Описание",
                  "descriptionUz": "Tavsif",
                  "categoryId": "%s",
                  "packType": "A",
                  "piecesPerBox": 720,
                  "blocksPerBox": 12,
                  "piecesPerBlock": 60,
                  "imageUrl": "/api/media/0f8fad5b-d9cb-469f-a165-70867728950e.webp",
                  "active": true,
                  "pricing": {
                    "currency": "UZS",
                    "prices": [
                      {"unit": "BOX", "priceUzs": "190000"},
                      {"unit": "BLOCK", "priceUzs": "16000"}
                    ],
                    "informationalPiecePriceUzs": "267"
                  }
                }],
                "pagination": {"page": 1, "limit": 24, "total": 1, "totalPages": 1}
              }
              """
                  .formatted(product, category));
    }

    @Test
    void showsATypeBProductWithADerivedPiecePrice() {
      UUID product = fixture.typeB("WF-001", fixture.category("Вафли", 10)).create();
      fixture.verifyIntegrity();

      assertThat(mvc.get().uri("/api/products/{id}", product))
          .hasStatusOk()
          .bodyJson()
          .extractingPath("$.item.pricing")
          .isEqualTo(
              Map.of(
                  "currency",
                  "UZS",
                  "prices",
                  List.of(
                      Map.of("unit", "BOX", "priceUzs", "16000"),
                      Map.of("unit", "PIECE", "priceUzs", "267")),
                  "informationalPiecePriceUzs",
                  "267"));
    }

    @Test
    void showsOnlyTheUnitsTheShopAllowsAndKeepsTheShopsOrderOfThem() {
      UUID category = fixture.category("Мармелад", 10);
      UUID boxOnly = fixture.typeA("MR-001", category).allowedUnits("{BOX}").create();
      UUID pieceFirst =
          fixture
              .typeB("MR-002", category)
              .retail(540_000, 48_000L)
              .allowedUnits("{PIECE,BOX}")
              .create();
      fixture.verifyIntegrity();

      assertThat(mvc.get().uri("/api/products/{id}", boxOnly))
          .bodyJson()
          .extractingPath("$.item.pricing.prices[*].unit")
          .isEqualTo(List.of("BOX"));
      MvcTestResult second = mvc.get().uri("/api/products/{id}", pieceFirst).exchange();
      assertThat(second)
          .bodyJson()
          .extractingPath("$.item.allowedUnits")
          .isEqualTo(List.of("PIECE", "BOX"));
      assertThat(second)
          .bodyJson()
          .extractingPath("$.item.pricing.prices[*].priceUzs")
          .isEqualTo(List.of("540000", "48000"));
      assertThat(second)
          .bodyJson()
          .extractingPath("$.item.pricing.informationalPiecePriceUzs")
          .isEqualTo("48000");
    }

    @Test
    void neverShowsWholesalePrices() {
      fixture.typeA("CH-001", fixture.category("Шоколад", 10)).create();
      fixture.verifyIntegrity();

      assertThat(mvc.get().uri("/api/products"))
          .hasStatusOk()
          .bodyText()
          .doesNotContain("777")
          .doesNotContainIgnoringCase("wholesale");
    }

    @Test
    void hidesInactiveProductsAndProductsOfInactiveCategories() {
      UUID open = fixture.category("Шоколад", 10);
      UUID closed = fixture.category("Архив", "Arxiv", null, null, 20, false);
      fixture.typeA("ON-SALE", open).create();
      fixture.typeA("WITHDRAWN", open).inactive().create();
      fixture.typeA("IN-CLOSED-CATEGORY", closed).create();

      assertThat(skus(mvc.get().uri("/api/products").exchange())).containsExactly("ON-SALE");
    }

    @Test
    void ordersByRussianNameAndPages() {
      UUID category = fixture.category("Фрукты", 10);
      fixture.typeA("P3", category).names("Вишня", "Olcha").create();
      fixture.typeA("P1", category).names("Абрикос", "O‘rik").create();
      fixture.typeA("P2", category).names("Банан", "Banan").create();

      MvcTestResult firstPage = mvc.get().uri("/api/products").param("limit", "2").exchange();
      MvcTestResult secondPage =
          mvc.get().uri("/api/products").param("limit", "2").param("page", "2").exchange();

      assertThat(skus(firstPage)).containsExactly("P1", "P2");
      assertThat(skus(secondPage)).containsExactly("P3");
      assertThat(secondPage)
          .bodyJson()
          .extractingPath("$.pagination")
          .isEqualTo(Map.of("page", 2, "limit", 2, "total", 3, "totalPages", 2));
    }

    @Test
    void aPageBeyondTheEndIsEmptyNotAnError() {
      fixture.typeA("P1", fixture.category("Фрукты", 10)).create();

      MvcTestResult result = mvc.get().uri("/api/products").param("page", "9").exchange();

      assertThat(result).hasStatusOk();
      assertThat(skus(result)).isEmpty();
    }

    @Test
    void searchesNamesInEveryLanguageSkuAndBarcodeIgnoringCase() {
      UUID category = fixture.category("Шоколад", 10);
      fixture
          .typeA("CH-MILK", category)
          .names("Шоколад молочный", "Sutli shokolad")
          .nameUzc("Сутли шоколад")
          .nameEn("Milk chocolate")
          .barcode("4780000000011")
          .create();
      fixture.typeA("WF-NUT", category).names("Вафли с орехом", "Yong‘oqli vafli").create();

      assertThat(search("ШОКОЛАД")).containsExactly("CH-MILK");
      assertThat(search("sutli")).containsExactly("CH-MILK");
      assertThat(search("сутли")).containsExactly("CH-MILK");
      assertThat(search("milk CHOC")).containsExactly("CH-MILK");
      assertThat(search("ch-mi")).containsExactly("CH-MILK");
      assertThat(search("00000001")).containsExactly("CH-MILK");
      assertThat(search("  вафли  ")).containsExactly("WF-NUT");
      assertThat(search("мармелад")).isEmpty();
    }

    @Test
    void treatsSearchTextLiterally() {
      UUID category = fixture.category("Акции", 10);
      fixture.typeA("S1", category).names("Скидка 100% на всё", "Chegirma").create();
      fixture.typeA("S2", category).names("Скидка 1000 сум", "Chegirma").create();
      fixture.typeA("S3", category).names("Набор a_b", "To‘plam").create();
      fixture.typeA("S4", category).names("Набор axb", "To‘plam").create();

      assertThat(search("100%")).containsExactly("S1");
      assertThat(search("a_b")).containsExactly("S3");
      assertThat(search("' OR 1=1 --")).isEmpty();
    }

    @Test
    void filtersByCategory() {
      UUID chocolate = fixture.category("Шоколад", 10);
      UUID biscuits = fixture.category("Печенье", 20);
      fixture.typeA("CH-001", chocolate).create();
      fixture.typeA("BS-001", biscuits).create();

      MvcTestResult result =
          mvc.get().uri("/api/products").param("category", biscuits.toString()).exchange();

      assertThat(skus(result)).containsExactly("BS-001");
    }

    @Test
    void fillsABlankRussianOrUzbekNameFromTheOtherLanguages() {
      UUID category = fixture.category("Шоколад", 10);
      UUID onlyRussian = fixture.typeA("N1", category).names("Шоколад", "").create();
      UUID onlyEnglish = fixture.typeA("N2", category).names("", " ").nameEn("Wafers").create();

      assertThat(mvc.get().uri("/api/products/{id}", onlyRussian))
          .bodyJson()
          .extractingPath("$.item.nameUz")
          .isEqualTo("Шоколад");
      MvcTestResult english = mvc.get().uri("/api/products/{id}", onlyEnglish).exchange();
      assertThat(english).bodyJson().extractingPath("$.item.nameRu").isEqualTo("Wafers");
      assertThat(english).bodyJson().extractingPath("$.item.nameUz").isEqualTo("Wafers");
      assertThat(english).bodyJson().extractingPath("$.item.nameUzc").isNull();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "page=0",
          "limit=101",
          "page=1000001&limit=100",
          "category=invalid",
          "active=false",
          "role=ADMIN",
          "tier=WHOLESALE",
          "include=prices",
          "page=1&page=2",
          "query=a&query=b"
        })
    void rejectsInvalidUnknownAndRepeatedParameters(String queryString) {
      assertInvalidRequest(mvc.get().uri("/api/products?" + queryString).exchange());
    }

    private List<String> search(String text) {
      return skus(mvc.get().uri("/api/products").param("query", text).exchange());
    }
  }

  @Nested
  class ProductDetail {

    @Test
    void anUnknownInactiveOrHiddenProductIsNotFound() {
      UUID open = fixture.category("Шоколад", 10);
      UUID closed = fixture.category("Архив", "Arxiv", null, null, 20, false);
      UUID withdrawn = fixture.typeA("WITHDRAWN", open).inactive().create();
      UUID hidden = fixture.typeA("HIDDEN", closed).create();

      for (UUID id : List.of(UUID.randomUUID(), withdrawn, hidden)) {
        assertError(
            mvc.get().uri("/api/products/{id}", id).exchange(),
            404,
            "NOT_FOUND",
            "The resource was not found");
      }
    }

    @Test
    void rejectsAMalformedIdAndAnyParameter() {
      UUID product = fixture.typeA("CH-001", fixture.category("Шоколад", 10)).create();

      assertInvalidRequest(mvc.get().uri("/api/products/not-a-uuid").exchange());
      assertInvalidRequest(
          mvc.get().uri("/api/products/{id}", product).param("tier", "WHOLESALE").exchange());
    }
  }

  @Nested
  class PriceQuotes {

    @Test
    void quotesAQuantityOfOneUnitAtRetailPrice() {
      UUID product = fixture.typeB("WF-001", fixture.category("Вафли", 10)).create();

      assertThat(
              mvc.get()
                  .uri("/api/products/{id}/price", product)
                  .param("unit", "PIECE")
                  .param("quantity", "5"))
          .hasStatusOk()
          .bodyJson()
          .isStrictlyEqualTo(
              """
              {"unit": "PIECE", "currency": "UZS", "quantity": "5", "unitPriceUzs": "267",
               "lineTotalUzs": "1335"}
              """);
    }

    @Test
    void refusesAUnitTheProductIsNotSoldIn() {
      UUID category = fixture.category("Шоколад", 10);
      UUID typeA = fixture.typeA("CH-001", category).create();
      UUID boxOnly = fixture.typeA("CH-002", category).allowedUnits("{BOX}").create();

      assertError(
          quote(typeA, "PIECE", "1"), 400, "UNSUPPORTED_UNIT", "This sales unit is not allowed");
      assertError(
          quote(boxOnly, "BLOCK", "1"), 400, "UNSUPPORTED_UNIT", "This sales unit is not allowed");
    }

    @Test
    void refusesAQuantityAnOrderCouldNotHold() {
      UUID product = fixture.typeA("CH-001", fixture.category("Шоколад", 10)).create();

      assertThat(quote(product, "BOX", "2147483647")).hasStatusOk();
      assertError(
          quote(product, "BOX", "2147483648"), 400, "INVALID_QUANTITY", "Invalid domain input");
    }

    @Test
    void aProductThatIsNotOnSaleCannotBeQuoted() {
      assertError(
          quote(UUID.randomUUID(), "BOX", "1"),
          404,
          "NOT_FOUND",
          "The catalog record was not found");
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "unit=BOX",
          "quantity=1",
          "unit=box&quantity=1",
          "unit=BOX&quantity=0",
          "unit=BOX&quantity=1.5",
          "unit=BOX&quantity=1&tier=WHOLESALE"
        })
    void rejectsMalformedRequests(String queryString) {
      UUID product = fixture.typeA("CH-001", fixture.category("Шоколад", 10)).create();

      assertInvalidRequest(
          mvc.get().uri("/api/products/" + product + "/price?" + queryString).exchange());
    }

    private MvcTestResult quote(UUID product, String unit, String quantity) {
      return mvc.get()
          .uri("/api/products/{id}/price", product)
          .param("unit", unit)
          .param("quantity", quantity)
          .exchange();
    }
  }

  @Nested
  class EveryResponse {

    @Test
    void carriesTheStandardHeaders() {
      assertThat(mvc.get().uri("/api/categories"))
          .hasStatusOk()
          .hasHeader("Cache-Control", "no-store")
          .hasHeader("X-Content-Type-Options", "nosniff")
          .hasHeader("Referrer-Policy", "no-referrer")
          .hasHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
    }

    @Test
    void reportsAnUnknownPathInTheStandardErrorShape() {
      assertError(
          mvc.get().uri("/api/nothing-here").exchange(),
          404,
          "NOT_FOUND",
          "The resource was not found");
    }

    @Test
    void reportsAnUnsupportedMethodInTheStandardErrorShape() {
      assertError(
          mvc.post().uri("/api/products").exchange(),
          405,
          "METHOD_NOT_ALLOWED",
          "The method is not allowed");
    }

    @Test
    void givesEachErrorItsOwnRequestIdAndEchoesNothingFromTheRequest() {
      MvcTestResult first = mvc.get().uri("/api/products?customerId=SECRET").exchange();
      MvcTestResult second = mvc.get().uri("/api/products?customerId=SECRET").exchange();

      assertThat(first).bodyText().doesNotContain("SECRET", "customerId");
      assertThat(requestId(first)).isNotEqualTo(requestId(second));
      assertThat(UUID.fromString(requestId(first))).isNotNull();
    }
  }

  private static List<String> skus(MvcTestResult result) {
    assertThat(result).hasStatusOk();
    return JsonPath.read(body(result), "$.items[*].sku");
  }

  private static String requestId(MvcTestResult result) {
    return JsonPath.read(body(result), "$.error.requestId");
  }

  private static String body(MvcTestResult result) {
    try {
      return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    } catch (UnsupportedEncodingException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private static void assertInvalidRequest(MvcTestResult result) {
    assertError(result, 400, "INVALID_REQUEST", "The request is invalid");
  }

  private static void assertError(MvcTestResult result, int status, String code, String message) {
    assertThat(result).hasStatus(status).hasHeader("Cache-Control", "no-store");
    assertThat(result).bodyJson().extractingPath("$.error.code").isEqualTo(code);
    assertThat(result).bodyJson().extractingPath("$.error.message").isEqualTo(message);
    assertThat(result).bodyJson().extractingPath("$.error.requestId").asString().hasSize(36);
  }
}
