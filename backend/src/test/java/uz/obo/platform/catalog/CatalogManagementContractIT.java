package uz.obo.platform.catalog;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.testing.ApiResults;
import uz.obo.platform.testing.CatalogFixture;
import uz.obo.platform.testing.IdentityFixture;
import uz.obo.platform.testing.Pictures;
import uz.obo.platform.testing.Workbooks;

/**
 * Every kind of answer catalog management gives, and every request these tests send, is checked
 * against the published contract, api/openapi/catalog.yaml: documented status, documented fields,
 * nothing extra.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CatalogManagementContractIT {

  private static final ResultMatcher MATCHES_CONTRACT = openApi().isValid(contract());
  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String PRODUCTS = "/api/admin/products";
  private static final String CATEGORIES = "/api/admin/categories";
  private static final String IMPORT = PRODUCTS + "/import";
  private static final String IMPORT_COLUMNS =
      "sku,name_uz,name_ru,name_uzc,name_en,category_id,pack_type,pieces_per_box,blocks_per_box,"
          + "pieces_per_block,retail_box_price_uzs,retail_block_price_uzs,"
          + "wholesale_box_price_uzs,wholesale_block_price_uzs,barcode";
  private static final String EMPLOYEE_TOKEN = "e".repeat(43);
  private static final Path MEDIA = temporaryDirectory();

  /** Product photos are stored for real, in a directory of this test's own. */
  @DynamicPropertySource
  static void installation(DynamicPropertyRegistry registry) {
    registry.add("OBO_MEDIA_LOCAL_ROOT", MEDIA::toString);
  }

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;

  IdentityFixture identity;
  CatalogFixture catalog;
  UUID category;
  UUID typeA;
  UUID typeB;

  @BeforeEach
  void setUp() {
    identity = new IdentityFixture(jdbc, entityManager);
    identity.liveSession(identity.admin("owner"));
    catalog = new CatalogFixture(jdbc);
    category = catalog.category("Шоколад", "Shokolad", "Шоколад", "Chocolate", 10, true);
    catalog.category("Старая", "", null, null, 20, false);
    typeA =
        catalog
            .typeA("CH-001", category)
            .nameUzc("Шоколад")
            .nameEn("Chocolate")
            .barcode("4780000000011")
            .descriptions("Описание", "Tavsif")
            .imageUrl("/api/media/0f8fad5b-d9cb-469f-a165-70867728950e.webp")
            .create();
    typeB = catalog.typeB("WF-001", category).allowedUnits("{PIECE,BOX}").inactive().create();
    // Archived before prices were required: stored with none.
    UUID unpriced = catalog.typeB("OLD-001", category).inactive().create();
    jdbc.sql("DELETE FROM product_prices WHERE product_id = ?").param(unpriced).update();
    catalog.verifyIntegrity();
  }

  @Test
  void products() {
    assertThat(get(PRODUCTS)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(
            get(
                PRODUCTS,
                "page",
                "1",
                "limit",
                "1",
                "query",
                "товар",
                "category",
                category.toString(),
                "active",
                "false"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(get(PRODUCTS, "active", "all", "page", "9")).hasStatusOk().matches(MATCHES_CONTRACT);
  }

  @Test
  void product() {
    assertThat(get(PRODUCTS + "/" + typeA)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(get(PRODUCTS + "/" + typeB)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(get(PRODUCTS + "/" + UUID.randomUUID())).hasStatus(404).matches(MATCHES_CONTRACT);
  }

  @Test
  void creatingAProduct() {
    assertThat(send(mvc.post().uri(PRODUCTS), typeABody("CH-002", "")))
        .hasStatus(201)
        .matches(MATCHES_CONTRACT);
    assertThat(
            send(
                mvc.post().uri(PRODUCTS),
                """
                {"sku":"WF-002","barcode":"4780000000028","categoryId":"%s","nameRu":"",
                 "nameUz":"Vafli","nameUzc":null,"nameEn":"Wafers","descriptionRu":"Описание",
                 "descriptionUz":null,"packType":"B","piecesPerBox":60,"blocksPerBox":null,
                 "piecesPerBlock":null,"active":false,"allowedUnits":["PIECE"],
                 "prices":{"retail":{"BOX":"16000","PIECE":"300"},"wholesale":{"BOX":"15000"}}}
                """
                    .formatted(category)))
        .hasStatus(201)
        .matches(MATCHES_CONTRACT);
    assertThat(
            send(
                mvc.post().uri(PRODUCTS),
                typeABody("CH-003", "").replace(category.toString(), UUID.randomUUID().toString())))
        .hasStatus(400)
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void aSkuThatIsTaken() {
    assertThat(send(mvc.post().uri(PRODUCTS), typeABody("WF-001", "")))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void changingAProduct() {
    String body = typeABody("CH-001", "\"version\":1,");

    assertThat(send(mvc.patch().uri(PRODUCTS + "/" + typeA), body))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(send(mvc.patch().uri(PRODUCTS + "/" + typeA), body))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(send(mvc.patch().uri(PRODUCTS + "/" + UUID.randomUUID()), body))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void deletingAProduct() {
    assertThat(send(mvc.delete().uri(PRODUCTS + "/" + typeA), "{\"version\":1}"))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(send(mvc.delete().uri(PRODUCTS + "/" + typeB), "{\"version\":1}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(send(mvc.delete().uri(PRODUCTS + "/" + typeB), "{\"version\":1}"))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void aProductsPicture() {
    String upload =
        "{\"filename\":\"photo.jpg\",\"contentBase64\":\"%s\",\"version\":1}"
            .formatted(Pictures.base64(Pictures.jpeg(60, 40)));
    String address = PRODUCTS + "/" + typeA + "/image";

    MvcTestResult uploaded = send(mvc.post().uri(address), upload);
    assertThat(uploaded).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(send(mvc.post().uri(address), upload)).hasStatus(409).matches(MATCHES_CONTRACT);
    assertThat(send(mvc.post().uri(PRODUCTS + "/" + UUID.randomUUID() + "/image"), upload))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
    assertThat(send(mvc.post().uri(address), upload.replace("photo.jpg", "photo.gif")))
        .hasStatus(400)
        .matches(MATCHES_CONTRACT);

    String photo = JsonPath.read(ApiResults.body(uploaded), "$.product.imageUrl");
    assertThat(mvc.get().uri(photo)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri("/api/media/0f0e0d0c-0b0a-4908-8706-050403020100.webp"))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void categories() {
    assertThat(get(CATEGORIES)).hasStatusOk().matches(MATCHES_CONTRACT);
  }

  @Test
  void creatingChangingAndDeletingACategory() {
    MvcTestResult created =
        send(
            mvc.post().uri(CATEGORIES),
            "{\"nameRu\":\"Печенье\",\"nameUz\":\"Pechenye\",\"nameUzc\":null,"
                + "\"nameEn\":\"Biscuits\",\"sortOrder\":30,\"active\":true}");
    assertThat(created).hasStatus(201).matches(MATCHES_CONTRACT);
    String id = JsonPath.read(ApiResults.body(created), "$.item.id");

    String change = "{\"version\":1,\"nameUz\":\"Pechenye\",\"sortOrder\":0,\"active\":false}";
    assertThat(send(mvc.patch().uri(CATEGORIES + "/" + id), change))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(send(mvc.patch().uri(CATEGORIES + "/" + id), change))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(send(mvc.patch().uri(CATEGORIES + "/" + UUID.randomUUID()), change))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);

    assertThat(send(mvc.delete().uri(CATEGORIES + "/" + category), "{\"version\":1}"))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(send(mvc.delete().uri(CATEGORIES + "/" + id), "{\"version\":2}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(send(mvc.delete().uri(CATEGORIES + "/" + id), "{\"version\":2}"))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void theImportTemplate() {
    assertThat(get(IMPORT + "/template")).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(get(IMPORT + "/template", "format", "xlsx"))
        .hasStatus(400)
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void reviewingAnImport() {
    // every column there is: a new product, and a change that says everything a row can say
    String everything =
        IMPORT_COLUMNS
            + ",allowed_units,retail_piece_price_uzs,wholesale_piece_price_uzs\n"
            + "CH-002,Shokolad,Шоколад,Шоколад,Chocolate,%s,A,720,12,60,190000,16000,180000,15500,4780000000028,BOX|BLOCK,,\n"
                .formatted(category)
            + "WF-001,,,,,%s,B,60,,,16000,,15000,,4780000000035,PIECE;BOX,300,280\n"
                .formatted(category)
            + "WF-002,Vafli,,,,%s,B,60,,,16000,,15000,,,,,\n".formatted(category);
    assertThat(preview("products.csv", everything.getBytes(StandardCharsets.UTF_8)))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            preview(
                "products.xlsx",
                Workbooks.xlsx(
                    List.of(
                        List.of(
                            "sku",
                            "name_uz",
                            "category_id",
                            "pack_type",
                            "pieces_per_box",
                            "retail_box_price_uzs",
                            "wholesale_box_price_uzs"),
                        List.of("WF-003", "Vafli", category.toString(), "B", 60, 16000, 15000)))))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);

    // rows refused in every way a row can be
    String wrong =
        IMPORT_COLUMNS
            + "\n"
            + ",=Nom,,,,sweets,C,sixty,,,0,,15000,,\n"
            + "CH-009,,Без узбекского,,,%s,B,60,,,16000,,15000,,\n".formatted(category)
            + "CH-009,Takror,,,,%s,B,60,,,16000,,15000,,\n".formatted(category)
            + "CH-011,Shokolad,,,,%s,B,60,,,16000,,15000,,\n".formatted(UUID.randomUUID())
            + "CH-010,Qisqa,,\n";
    MvcTestResult refused = preview("products.csv", wrong.getBytes(StandardCharsets.UTF_8));
    assertThat(refused).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(JsonPath.<List<String>>read(ApiResults.body(refused), "$.rows[*].errors[*].code"))
        .contains(
            "COLUMN_COUNT",
            "FORMULA",
            "PACKAGING",
            "INVALID_VALUE",
            "DUPLICATE_SKU",
            "CATEGORY_NOT_FOUND",
            "UZ_NAME_REQUIRED");

    assertThat(preview("products.pdf", new byte[] {1})).hasStatus(400).matches(MATCHES_CONTRACT);
    assertThat(preview("products.csv", (IMPORT_COLUMNS + "\n").getBytes(StandardCharsets.UTF_8)))
        .hasStatus(400)
        .matches(MATCHES_CONTRACT);
    assertThat(
            send(
                mvc.post().uri(IMPORT + "/preview"),
                "{\"filename\":\"a.csv\",\"contentBase64\":\"AQI\"}"))
        .hasStatus(400)
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void applyingAnImport() {
    String file =
        IMPORT_COLUMNS
            + "\n"
            + "CH-002,Shokolad,,,,%s,A,720,12,60,190000,16000,180000,15500,\n".formatted(category)
            + "WF-001,,,,,%s,B,48,,,17000,,16500,,\n".formatted(category);
    String token =
        JsonPath.read(
            ApiResults.body(preview("products.csv", file.getBytes(StandardCharsets.UTF_8))),
            "$.previewToken");
    String stale =
        JsonPath.read(
            ApiResults.body(preview("products.csv", file.getBytes(StandardCharsets.UTF_8))),
            "$.previewToken");

    assertThat(apply(token)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(apply(token)).hasStatusOk().matches(MATCHES_CONTRACT);
    // the second review of the same file was of products that have changed since
    assertThat(apply(stale)).hasStatus(409).matches(MATCHES_CONTRACT);
    assertThat(apply("x".repeat(43))).hasStatus(404).matches(MATCHES_CONTRACT);
  }

  @Test
  void personalPrices() {
    UUID customer = identity.customerId(identity.customer("+998901234567", "Baraka savdo"));
    String prices = "/api/admin/customers/" + customer + "/price-overrides";
    String block = prices + "/" + typeA + "/BLOCK";

    assertThat(get(prices)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(send(mvc.put().uri(block), "{\"priceUzs\":\"14500\",\"version\":null}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(send(mvc.put().uri(block), "{\"priceUzs\":\"14000\",\"version\":1}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    MvcTestResult listed = get(prices);
    assertThat(listed).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(JsonPath.<List<String>>read(ApiResults.body(listed), "$.items[*].priceUzs"))
        .containsExactly("14000");

    assertThat(send(mvc.put().uri(block), "{\"priceUzs\":\"13000\",\"version\":1}"))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(send(mvc.put().uri(block), "{\"priceUzs\":\"29\",\"version\":2}"))
        .hasStatus(400)
        .matches(MATCHES_CONTRACT);
    assertThat(
            send(
                mvc.put().uri(prices + "/" + typeB + "/BLOCK"),
                "{\"priceUzs\":\"14000\",\"version\":null}"))
        .hasStatus(400)
        .matches(MATCHES_CONTRACT);
    assertThat(
            send(
                mvc.put().uri(prices + "/" + UUID.randomUUID() + "/BOX"),
                "{\"priceUzs\":\"14000\",\"version\":null}"))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
    assertThat(get("/api/admin/customers/" + UUID.randomUUID() + "/price-overrides"))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);

    assertThat(send(mvc.delete().uri(block), "{\"version\":1}"))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(send(mvc.delete().uri(block), "{\"version\":2}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(send(mvc.delete().uri(block), "{\"version\":2}"))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);

    assertThat(mvc.get().uri(prices)).hasStatus(401).matches(MATCHES_CONTRACT);
    identity.session(
        identity.employee("dilnoza.kassa", "Dilnoza"),
        EMPLOYEE_TOKEN,
        Duration.ofMinutes(1),
        Duration.ZERO);
    assertThat(mvc.get().uri(prices).cookie(new Cookie(SESSION_COOKIE, EMPLOYEE_TOKEN)))
        .hasStatus(403)
        .matches(MATCHES_CONTRACT);
    assertThat(
            mvc.put()
                .uri(block)
                .header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
                .content("{\"priceUzs\":\"14500\",\"version\":null}"))
        .hasStatus(403)
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void whoeverIsNotTheAdministrator() {
    assertThat(mvc.get().uri(PRODUCTS)).hasStatus(401).matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri(CATEGORIES)).hasStatus(401).matches(MATCHES_CONTRACT);
    identity.session(
        identity.employee("dilnoza.kassa", "Dilnoza"),
        EMPLOYEE_TOKEN,
        Duration.ofMinutes(1),
        Duration.ZERO);
    assertThat(mvc.get().uri(PRODUCTS).cookie(new Cookie(SESSION_COOKIE, EMPLOYEE_TOKEN)))
        .hasStatus(403)
        .matches(MATCHES_CONTRACT);
    assertThat(
            mvc.delete()
                .uri(CATEGORIES + "/" + category)
                .header("Origin", ORIGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
                .content("{\"version\":1}"))
        .hasStatus(403)
        .matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri(IMPORT + "/template")).hasStatus(401).matches(MATCHES_CONTRACT);
    for (String step : List.of("/preview", "/apply")) {
      assertThat(
              mvc.post()
                  .uri(IMPORT + step)
                  .header("Origin", ORIGIN)
                  .contentType(MediaType.APPLICATION_JSON)
                  .cookie(new Cookie(SESSION_COOKIE, EMPLOYEE_TOKEN))
                  .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
                  .content(
                      step.equals("/apply")
                          ? "{\"previewToken\":\"%s\"}".formatted("x".repeat(43))
                          : "{\"filename\":\"a.csv\",\"contentBase64\":\"AQID\"}"))
          .hasStatus(403)
          .matches(MATCHES_CONTRACT);
    }
  }

  private MvcTestResult preview(String filename, byte[] file) {
    return send(
        mvc.post().uri(IMPORT + "/preview"),
        "{\"filename\":\"%s\",\"contentBase64\":\"%s\"}"
            .formatted(filename, Workbooks.base64(file)));
  }

  private MvcTestResult apply(String token) {
    return send(mvc.post().uri(IMPORT + "/apply"), "{\"previewToken\":\"%s\"}".formatted(token));
  }

  private String typeABody(String sku, String version) {
    return """
    {%s"sku":"%s","barcode":null,"categoryId":"%s","nameRu":"Шоколад","nameUz":"Shokolad",
     "descriptionRu":null,"descriptionUz":"Tavsif","packType":"A","piecesPerBox":720,
     "blocksPerBox":12,"piecesPerBlock":60,"active":true,
     "prices":{"retail":{"BOX":"190000","BLOCK":"16000"},
               "wholesale":{"BOX":"180000","BLOCK":"15500"}}}
    """
        .formatted(version, sku, category);
  }

  private MvcTestResult get(String address, String... parameters) {
    MockMvcTester.MockMvcRequestBuilder request =
        mvc.get().uri(address).cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN));
    for (int i = 0; i < parameters.length; i += 2) {
      request.param(parameters[i], parameters[i + 1]);
    }
    MvcTestResult result = request.exchange();
    identity.sync();
    return result;
  }

  private MvcTestResult send(MockMvcTester.MockMvcRequestBuilder request, String body) {
    MvcTestResult result =
        request
            .header("Origin", ORIGIN)
            .contentType(MediaType.APPLICATION_JSON)
            .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
            .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
            .content(body)
            .exchange();
    identity.sync();
    return result;
  }

  private static Path temporaryDirectory() {
    try {
      Path directory = Files.createTempDirectory("obo-contract-photos");
      directory.toFile().deleteOnExit();
      return directory;
    } catch (IOException failure) {
      throw new IllegalStateException(failure);
    }
  }

  /** The contract lives at the repository root so the frontend and other clients share it. */
  private static String contract() {
    Path file = Path.of("..", "api", "openapi", "catalog.yaml");
    if (!Files.isReadable(file)) {
      throw new IllegalStateException("Run the build from the backend directory");
    }
    return file.toUri().toString();
  }
}
