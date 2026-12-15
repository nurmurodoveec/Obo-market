package uz.obo.platform.ordering;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.body;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.testing.CatalogFixture;

/** Real checkout responses checked against the published contract, api/openapi/ordering.yaml. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class OrderingContractIT {

  private static final ResultMatcher MATCHES_CONTRACT = openApi().isValid(contract());

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;

  @Test
  void contextAndQuotes() {
    CatalogFixture catalog = new CatalogFixture(jdbc);
    UUID product = catalog.typeA("CH-001", catalog.category("Шоколад", 10)).create();
    MvcTestResult context = mvc.get().uri("/api/orders/context").exchange();
    String cookie = context.getResponse().getHeader("Set-Cookie");
    String token = cookie.substring(cookie.indexOf('=') + 1, cookie.indexOf(';'));
    String csrf = JsonPath.read(body(context), "$.csrfToken");
    String shopping =
        "{\"items\":[{\"productId\":\"%s\",\"unit\":\"BOX\",\"quantity\":2},".formatted(product)
            + "{\"productId\":\"%s\",\"unit\":\"PIECE\",\"quantity\":1},".formatted(product)
            + "{\"productId\":\"%s\",\"unit\":\"BOX\",\"quantity\":1}]}"
                .formatted(UUID.randomUUID());
    String ordering =
        "{\"items\":[{\"productId\":\"%s\",\"unit\":\"BLOCK\",\"quantity\":3}],".formatted(product)
            + "\"fulfillment\":{\"deliveryMethod\":\"DRIVER\",\"contactName\":\"Aziz\","
            + "\"contactPhone\":\"901234567\",\"carNumber\":null,"
            + "\"deliveryAddress\":\"Chorsu, 12\",\"deliveryDetails\":null,\"note\":null,"
            + "\"requestedAt\":\"2027-01-05T09:30:00Z\"}}";

    assertThat(context).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(quote(shopping, token, csrf)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(quote(ordering, token, csrf)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(quote(shopping, token, "x".repeat(43))).hasStatus(403).matches(MATCHES_CONTRACT);
    assertThat(quote(shopping, "y".repeat(43), csrf)).hasStatus(401).matches(MATCHES_CONTRACT);
  }

  @Test
  void ordersAndTheirLookup() {
    CatalogFixture catalog = new CatalogFixture(jdbc);
    UUID product = catalog.typeA("CH-001", catalog.category("Шоколад", 10)).create();
    MvcTestResult context = mvc.get().uri("/api/orders/context").exchange();
    String cookie = context.getResponse().getHeader("Set-Cookie");
    String token = cookie.substring(cookie.indexOf('=') + 1, cookie.indexOf(';'));
    String csrf = JsonPath.read(body(context), "$.csrfToken");
    String cart =
        "{\"items\":[{\"productId\":\"%s\",\"unit\":\"BOX\",\"quantity\":1}],".formatted(product)
            + "\"fulfillment\":{\"deliveryMethod\":\"TROLLEY\",\"contactName\":\"Aziz\","
            + "\"contactPhone\":null,\"carNumber\":null,\"deliveryAddress\":null,"
            + "\"deliveryDetails\":\"3-qator, ko'k do'kon\",\"note\":null}}";
    String first = JsonPath.read(body(quote(cart, token, csrf).exchange()), "$.quoteToken");
    String second = JsonPath.read(body(quote(cart, token, csrf).exchange()), "$.quoteToken");
    // Two real requests never share a transaction; here they do, so write the quotes out first.
    entityManager.flush();
    String key = UUID.randomUUID().toString();

    MvcTestResult placed = submit(first, key, token, csrf).exchange();
    assertThat(placed).hasStatus(201).matches(MATCHES_CONTRACT);
    assertThat(submit(first, key, token, csrf)).hasStatus(200).matches(MATCHES_CONTRACT);
    assertThat(submit(first, UUID.randomUUID().toString(), token, csrf))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(submit("q".repeat(43), UUID.randomUUID().toString(), token, csrf))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
    jdbc.sql("UPDATE product_prices SET price_uzs = price_uzs + 1000").update();
    entityManager.flush();
    entityManager.clear();
    assertThat(submit(second, UUID.randomUUID().toString(), token, csrf))
        .hasStatus(200)
        .bodyJson()
        .extractingPath("$.outcome")
        .isEqualTo("REQUOTE");
    assertThat(submit(second, UUID.randomUUID().toString(), token, csrf))
        .hasStatus(200)
        .matches(MATCHES_CONTRACT);
    assertThat(lookUp(JsonPath.read(body(placed), "$.order.publicToken")))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(lookUp("u".repeat(43))).hasStatus(404).matches(MATCHES_CONTRACT);
  }

  private MockMvcTester.MockMvcRequestBuilder submit(
      String quoteToken, String requestKey, String token, String csrf) {
    return mvc.post()
        .uri("/api/orders")
        .header("Origin", "https://shop.test")
        .header("X-CSRF-Token", csrf)
        .cookie(new Cookie("__Host-obo_checkout", token))
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"quoteToken\":\"%s\",\"requestKey\":\"%s\"}".formatted(quoteToken, requestKey));
  }

  private MockMvcTester.MockMvcRequestBuilder lookUp(String publicToken) {
    return mvc.post()
        .uri("/api/orders/public")
        .header("Origin", "https://shop.test")
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"token\":\"%s\"}".formatted(publicToken));
  }

  private MockMvcTester.MockMvcRequestBuilder quote(String body, String token, String csrf) {
    return mvc.post()
        .uri("/api/orders/quote")
        .header("Origin", "https://shop.test")
        .header("X-CSRF-Token", csrf)
        .cookie(new Cookie("__Host-obo_checkout", token))
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private static String contract() {
    Path file = Path.of("..", "api", "openapi", "ordering.yaml");
    if (!Files.isReadable(file)) {
      throw new IllegalStateException("Run the build from the backend directory");
    }
    return file.toUri().toString();
  }
}
