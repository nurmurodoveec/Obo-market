package uz.obo.platform.payment;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
import uz.obo.platform.testing.IdentityFixture;
import uz.obo.platform.testing.OrderFixture;

/** Real finance requests and answers checked against the contract, api/openapi/payment.yaml. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class FinanceContractIT {

  private static final ResultMatcher MATCHES_CONTRACT = openApi().isValid(contract());
  private static final String FINANCE = "/api/admin/finance";

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;

  @Test
  void settlementsAndWhatIsReadOfThem() {
    IdentityFixture identity = new IdentityFixture(jdbc, entityManager);
    CatalogFixture catalog = new CatalogFixture(jdbc);
    OrderFixture orders = new OrderFixture(jdbc);
    UUID product = catalog.typeA("CH-001", catalog.category("Шоколад", 10)).create();
    UUID admin = identity.admin("owner");
    identity.liveSession(admin);
    UUID user = identity.customer("+998901112233", "Aziz Karimov");
    UUID customer = identity.customerId(user);
    identity.sync();
    UUID partly = completed(orders, product).byCustomer(customer, user).create();
    UUID owed = completed(orders, product).byCustomer(customer, user).create();
    UUID guest = completed(orders, product).create();
    UUID open = orders.order().line(product, "CH-001", "BOX", 2, 190_000).create();
    UUID corrected = completed(orders, product).byCustomer(customer, user).create();
    UUID payment = orders.payment(corrected, 100_000, admin);
    orders.correction(payment, 1, 90_000, admin);
    UUID operation = UUID.randomUUID();
    String received =
        Instant.now().minus(5, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS).toString();
    String partial = body(operation, "PARTIAL", 100_000, "CASH", received);

    assertThat(settle(partly, partial)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(settle(partly, partial)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(settle(owed, body(UUID.randomUUID(), "CREDIT", 0, null, null)))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(settle(guest, body(UUID.randomUUID(), "FULL", 380_000, "TRANSFER", received)))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(settle(open, body(UUID.randomUUID(), "FULL", 380_000, "CARD", received)))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(
            settle(UUID.randomUUID(), body(UUID.randomUUID(), "FULL", 380_000, "CARD", received)))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
    assertThat(settle(open, partial.replace("PARTIAL", "FULL")))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);

    assertThat(get("/operations/" + operation)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(get("/operations/" + UUID.randomUUID())).hasStatus(404).matches(MATCHES_CONTRACT);
    for (UUID order : new UUID[] {partly, owed, guest, open, corrected}) {
      assertThat(get("/orders/" + order)).hasStatusOk().matches(MATCHES_CONTRACT);
    }
    assertThat(get("/orders/" + UUID.randomUUID())).hasStatus(404).matches(MATCHES_CONTRACT);
    assertThat(get("/orders/7")).hasStatus(400).matches(MATCHES_CONTRACT);
    assertThat(get("/customers")).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(get("/customers", "search", "aziz", "page", "1", "limit", "5"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(get("/customers/" + customer)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(get("/customers/" + customer, "from", "2020-01-01T00:00:00Z", "limit", "2"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(get("/customers/" + customer + "/payments")).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(get("/customers/" + UUID.randomUUID())).hasStatus(404).matches(MATCHES_CONTRACT);
    assertThat(get("/customers/" + UUID.randomUUID() + "/payments"))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri(FINANCE + "/customers").exchange())
        .hasStatus(401)
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void debtsPaymentsAdjustmentsAndCorrections() {
    IdentityFixture identity = new IdentityFixture(jdbc, entityManager);
    CatalogFixture catalog = new CatalogFixture(jdbc);
    OrderFixture orders = new OrderFixture(jdbc);
    UUID product = catalog.typeA("CH-001", catalog.category("Шоколад", 10)).create();
    identity.liveSession(identity.admin("owner"));
    UUID user = identity.customer("+998901112233", "Aziz Karimov");
    UUID customer = identity.customerId(user);
    identity.sync();
    UUID order = completed(orders, product).byCustomer(customer, user).create();
    String received =
        Instant.now().minus(5, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS).toString();
    String account = "/customers/" + customer;
    String start = "{\"operationId\":\"%s\",\"confirmed\":true,\"expectedVersion\":%d,";
    String opening =
        (start + "\"amountUzs\":\"500000\",\"reason\":\"Eski qarz\"}")
            .formatted(UUID.randomUUID(), 1);

    assertThat(post(account + "/opening", opening)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(post(account + "/opening", opening)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(
            post(
                account + "/opening",
                (start + "\"amountUzs\":\"1\",\"reason\":\"Yana\"}")
                    .formatted(UUID.randomUUID(), 2)))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(
            post(
                account + "/adjustments",
                (start + "\"amountUzs\":\"-1000\",\"reason\":\"Kechirildi\"}")
                    .formatted(UUID.randomUUID(), 2)))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            post(
                account + "/adjustments",
                (start + "\"amountUzs\":\"-999999999\",\"reason\":\"Ko‘p\"}")
                    .formatted(UUID.randomUUID(), 3)))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(settle(order, body(UUID.randomUUID(), "PARTIAL", 100_000, "CASH", received)))
        .hasStatusOk();
    String paying =
        (start + "\"amountUzs\":\"80000\",\"method\":\"CARD\",\"receivedAt\":\"%s\"")
            .formatted(UUID.randomUUID(), 4, received);
    assertThat(post(account + "/payments", paying + ",\"orderId\":\"" + order + "\"}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            post(
                account + "/payments",
                (start
                        + "\"amountUzs\":\"1000\",\"method\":\"CASH\",\"receivedAt\":\"%s\","
                        + "\"reason\":\"Naqd\"}")
                    .formatted(UUID.randomUUID(), 5, received)))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(post(account + "/payments", paying + "}")).hasStatus(409).matches(MATCHES_CONTRACT);
    UUID payment =
        jdbc.sql("SELECT id FROM order_payments WHERE order_id = ? AND amount_uzs = 80000")
            .param(order)
            .query(UUID.class)
            .single();
    String correcting =
        (start
                + "\"expectedCorrectionRevision\":%d,\"amountUzs\":\"70000\","
                + "\"method\":\"TRANSFER\",\"receivedAt\":\"%s\",\"reason\":\"Kam\"}")
            .formatted(UUID.randomUUID(), 6, 0, received);
    assertThat(post("/payments/" + payment + "/corrections", correcting))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            post(
                "/payments/" + UUID.randomUUID() + "/corrections",
                correcting.replace("70000", "7")))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(
            post(
                "/payments/" + UUID.randomUUID() + "/corrections",
                correcting.replaceFirst("[0-9a-f-]{36}", UUID.randomUUID().toString())))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
    assertThat(get(account)).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(get(account + "/payments")).hasStatusOk().matches(MATCHES_CONTRACT);
    assertThat(get("/orders/" + order)).hasStatusOk().matches(MATCHES_CONTRACT);
  }

  private MvcTestResult post(String path, String body) {
    return mvc.post()
        .uri(FINANCE + path)
        .header("Origin", "https://shop.test")
        .contentType(MediaType.APPLICATION_JSON)
        .cookie(new Cookie("__Host-obo_session", IdentityFixture.SESSION_TOKEN))
        .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
        .content(body)
        .exchange();
  }

  private static OrderFixture.Row completed(OrderFixture orders, UUID product) {
    return orders.order().line(product, "CH-001", "BOX", 2, 190_000).status("COMPLETED").gathered();
  }

  private static String body(UUID operation, String mode, long paid, String method, String at) {
    return ("{\"operationId\":\"%s\",\"confirmed\":true,\"expectedVersion\":1,"
            + "\"expectedRevision\":1,\"mode\":\"%s\",\"paidUzs\":\"%d\",\"method\":%s,"
            + "\"receivedAt\":%s}")
        .formatted(
            operation,
            mode,
            paid,
            method == null ? "null" : "\"" + method + "\"",
            at == null ? "null" : "\"" + at + "\"");
  }

  private MvcTestResult settle(UUID order, String body) {
    return mvc.post()
        .uri(FINANCE + "/orders/" + order + "/settlement")
        .header("Origin", "https://shop.test")
        .contentType(MediaType.APPLICATION_JSON)
        .cookie(new Cookie("__Host-obo_session", IdentityFixture.SESSION_TOKEN))
        .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
        .content(body)
        .exchange();
  }

  private MvcTestResult get(String path, String... parameters) {
    MockMvcTester.MockMvcRequestBuilder request =
        mvc.get()
            .uri(FINANCE + path)
            .cookie(new Cookie("__Host-obo_session", IdentityFixture.SESSION_TOKEN));
    for (int i = 0; i < parameters.length; i += 2) {
      request.param(parameters[i], parameters[i + 1]);
    }
    return request.exchange();
  }

  private static String contract() {
    Path file = Path.of("..", "api", "openapi", "payment.yaml");
    if (!Files.isReadable(file)) {
      throw new IllegalStateException("Run the build from the backend directory");
    }
    return file.toUri().toString();
  }
}
