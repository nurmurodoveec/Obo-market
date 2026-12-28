package uz.obo.platform.catalog;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.testing.CatalogFixture;

/**
 * Every kind of response the catalog API gives is checked against the published contract,
 * api/openapi/catalog.yaml: documented status, documented fields, nothing extra.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CatalogContractIT {

  private static final ResultMatcher MATCHES_CONTRACT = openApi().isValid(contract());

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;

  UUID category;
  UUID typeA;
  UUID typeB;

  @BeforeEach
  void setUp() {
    CatalogFixture fixture = new CatalogFixture(jdbc);
    category = fixture.category("Шоколад", "Shokolad", "Шоколад", "Chocolate", 10, true);
    fixture.category("Печенье", 20);
    typeA =
        fixture
            .typeA("CH-001", category)
            .nameUzc("Шоколад")
            .nameEn("Chocolate")
            .barcode("4780000000011")
            .descriptions("Описание", "Tavsif")
            .imageUrl("/api/media/0f8fad5b-d9cb-469f-a165-70867728950e.webp")
            .create();
    typeB = fixture.typeB("WF-001", category).allowedUnits("{PIECE,BOX}").create();
    fixture.verifyIntegrity();
  }

  @Test
  void categories() {
    assertThat(mvc.get().uri("/api/categories")).hasStatusOk().matches(MATCHES_CONTRACT);
  }

  @Test
  void products() {
    assertThat(mvc.get().uri("/api/products")).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(
            mvc.get()
                .uri("/api/products")
                .param("page", "2")
                .param("limit", "1")
                .param("query", "товар")
                .param("category", category.toString())
                .param("active", "true"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void product() {
    assertThat(mvc.get().uri("/api/products/{id}", typeA)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri("/api/products/{id}", typeB)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri("/api/products/{id}", UUID.randomUUID()))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void priceQuote() {
    assertThat(quote(typeB, "PIECE", "5")).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(quote(typeA, "PIECE", "1")).hasStatus(400).matches(MATCHES_CONTRACT);
    assertThat(quote(UUID.randomUUID(), "BOX", "1")).hasStatus(404).matches(MATCHES_CONTRACT);
  }

  @Test
  void theCatalogAtTheViewersPrices() {
    String priced = "/api/catalog/products";
    assertThat(mvc.get().uri(priced)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(
            mvc.get()
                .uri(priced)
                .param("page", "2")
                .param("limit", "1")
                .param("query", "товар")
                .param("category", category.toString())
                .param("active", "true"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri(priced + "/{id}", typeA)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri(priced + "/{id}", typeB)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri(priced + "/{id}", UUID.randomUUID()))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
    assertThat(
            mvc.get()
                .uri(priced + "/{id}/price", typeB)
                .param("unit", "PIECE")
                .param("quantity", "5"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            mvc.get()
                .uri(priced + "/{id}/price", typeA)
                .param("unit", "PIECE")
                .param("quantity", "1"))
        .hasStatus(400)
        .matches(MATCHES_CONTRACT);
    // A session cookie no session has.
    Cookie stale = new Cookie("__Host-obo_session", "u".repeat(43));
    assertThat(mvc.get().uri(priced).cookie(stale)).hasStatus(401).matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri(priced + "/{id}", typeA).cookie(stale))
        .hasStatus(401)
        .matches(MATCHES_CONTRACT);
    assertThat(
            mvc.get()
                .uri(priced + "/{id}/price", typeA)
                .param("unit", "BOX")
                .param("quantity", "1")
                .cookie(stale))
        .hasStatus(401)
        .matches(MATCHES_CONTRACT);
  }

  private MockMvcTester.MockMvcRequestBuilder quote(UUID product, String unit, String quantity) {
    return mvc.get()
        .uri("/api/products/{id}/price", product)
        .param("unit", unit)
        .param("quantity", quantity);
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
