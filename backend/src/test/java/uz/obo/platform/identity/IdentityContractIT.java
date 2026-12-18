package uz.obo.platform.identity;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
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
import uz.obo.platform.testing.ApiResults;
import uz.obo.platform.testing.IdentityFixture;

/** Real sign-in responses checked against the published contract, api/openapi/identity.yaml. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class IdentityContractIT {

  private static final ResultMatcher MATCHES_CONTRACT = openApi().isValid(contract());
  private static final String COOKIE = "__Host-obo_session";

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;

  @BeforeEach
  void setUp() {
    IdentityFixture fixture = new IdentityFixture(jdbc, entityManager);
    fixture.liveSession(fixture.customer("+998901234567", "Aziz Karimov"));
    fixture.employee("aziz.karimov", "Aziz (ombor)");
    fixture.verifyIntegrity();
  }

  @Test
  void signIn() {
    assertThat(login("CUSTOMER", "901234567", IdentityFixture.PASSWORD))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(login("EMPLOYEE", "aziz.karimov", IdentityFixture.PASSWORD))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(login("CUSTOMER", "901234567", "wrong password"))
        .hasStatus(401)
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void ownProfile() {
    assertThat(
            mvc.get()
                .uri("/api/account/profile")
                .cookie(new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN)))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            mvc.get()
                .uri("/api/admin/profile")
                .cookie(new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN)))
        .hasStatus(403)
        .matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri("/api/employee/profile")).hasStatus(401).matches(MATCHES_CONTRACT);
  }

  @Test
  void currentSession() {
    assertThat(
            mvc.get()
                .uri("/api/auth/session")
                .cookie(new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN)))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri("/api/auth/session")).hasStatus(401).matches(MATCHES_CONTRACT);
  }

  @Test
  void signOut() {
    assertThat(logout("x".repeat(43))).hasStatus(403).matches(MATCHES_CONTRACT);
    assertThat(logout(IdentityFixture.CSRF_TOKEN)).hasStatusOk().matches(MATCHES_CONTRACT);
  }

  @Test
  void registration() {
    assertThat(mvc.get().uri("/api/auth/registration-context"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(register("901234567")).hasStatus(409).matches(MATCHES_CONTRACT);
    assertThat(register("not a phone")).hasStatus(400).matches(MATCHES_CONTRACT);
    assertThat(register("935550011")).hasStatus(201).matches(MATCHES_CONTRACT);
  }

  @Test
  void passwordChange() {
    assertThat(changePassword("wrong", "samarqand-non-2026"))
        .hasStatus(401)
        .matches(MATCHES_CONTRACT);
    assertThat(changePassword(IdentityFixture.PASSWORD, "abcde"))
        .hasStatus(400)
        .matches(MATCHES_CONTRACT);
    assertThat(changePassword(IdentityFixture.PASSWORD, "samarqand-non-2026"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void accountsForTheAdministrator() {
    IdentityFixture fixture = new IdentityFixture(jdbc, entityManager);
    UUID customer = fixture.customer("+998935550011", "Dilshod Rahimov");
    String token = "a".repeat(43);
    fixture.session(fixture.admin("owner"), token, Duration.ofMinutes(5), Duration.ZERO);
    fixture.sync();
    String accounts = "/api/admin/accounts";

    assertThat(asAdministrator(mvc.get().uri(accounts), token))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(mvc.get().uri(accounts), token)
                .param("role", "CUSTOMER")
                .param("customerType", "RETAIL")
                .param("sort", "NAME")
                .param("query", "rahim")
                .param("limit", "5"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(asAdministrator(mvc.get().uri(accounts), token).param("sort", "NAME"))
        .hasStatus(400)
        .matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri(accounts).cookie(new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN)))
        .hasStatus(403)
        .matches(MATCHES_CONTRACT);

    String employee =
        "{\"role\":\"EMPLOYEE\",\"displayName\":\"Dilnoza\",\"login\":\"dilnoza.kassa\"}";
    assertThat(asAdministrator(mvc.post().uri(accounts), token).content(employee))
        .hasStatus(201)
        .matches(MATCHES_CONTRACT);
    assertThat(asAdministrator(mvc.post().uri(accounts), token).content(employee))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(mvc.post().uri(accounts), token)
                .content(
                    "{\"role\":\"CUSTOMER\",\"displayName\":\"Madina\",\"phone\":\"97 111 22 33\"}"))
        .hasStatus(201)
        .matches(MATCHES_CONTRACT);

    String one = accounts + "/" + customer;
    assertThat(
            asAdministrator(mvc.patch().uri(one + "/wholesale"), token)
                .content("{\"approved\":true,\"expectedApproved\":false}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(mvc.patch().uri(one + "/wholesale"), token)
                .content("{\"approved\":true,\"expectedApproved\":false}"))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(asAdministrator(mvc.patch().uri(one), token).content("{\"enabled\":false}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(asAdministrator(mvc.post().uri(one + "/reset-password"), token).content("{}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(
                    mvc.post().uri(accounts + "/" + UUID.randomUUID() + "/reset-password"), token)
                .content("{}"))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void aCustomersProfileForTheAdministrator() {
    IdentityFixture fixture = new IdentityFixture(jdbc, entityManager);
    UUID customer = fixture.customerId(fixture.customer("+998935550011", "Dilshod Rahimov"));
    String token = "a".repeat(43);
    fixture.session(fixture.admin("owner"), token, Duration.ofMinutes(5), Duration.ZERO);
    fixture.sync();
    String profile = "/api/admin/customers/" + customer + "/profile";
    String review = "\"reason\":\"Mijoz so‘radi\",\"confirmed\":true";
    String renamed =
        "{\"expectedVersion\":1,\"displayName\":\"Dilshod savdo\",\"phone\":\"93 555 00 11\","
            + review
            + "}";

    assertThat(asAdministrator(mvc.get().uri(profile), token))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(
                mvc.get().uri("/api/admin/customers/" + UUID.randomUUID() + "/profile"), token))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri(profile).cookie(new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN)))
        .hasStatus(403)
        .matches(MATCHES_CONTRACT);
    assertThat(mvc.get().uri(profile)).hasStatus(401).matches(MATCHES_CONTRACT);

    assertThat(asAdministrator(mvc.patch().uri(profile), token).content(renamed))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    // The same change again was decided on a version that is no longer the profile's.
    assertThat(asAdministrator(mvc.patch().uri(profile), token).content(renamed))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(mvc.patch().uri(profile), token)
                .content(
                    "{\"expectedVersion\":2,\"displayName\":\"Dilshod savdo\",\"phone\":\"12345\","
                        + review
                        + "}"))
        .hasStatus(400)
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(
                    mvc.patch().uri("/api/admin/customers/" + UUID.randomUUID() + "/profile"),
                    token)
                .content(renamed))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(mvc.patch().uri(profile), token)
                .content(
                    "{\"expectedVersion\":2,\"displayName\":\"Dilshod\",\"phone\":\"+998 97 111 22 33\","
                        + review
                        + "}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
  }

  @Test
  void staffForTheAdministrator() {
    IdentityFixture fixture = new IdentityFixture(jdbc, entityManager);
    String token = "a".repeat(43);
    fixture.session(fixture.admin("owner"), token, Duration.ofMinutes(5), Duration.ZERO);
    fixture.sync();
    String review = "\"reason\":\"Yangi smena\",\"confirmed\":true";

    assertThat(asAdministrator(mvc.get().uri("/api/admin/access"), token))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(mvc.get().uri("/api/admin/customer-lookup"), token)
                .param("query", "aziz"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            mvc.get()
                .uri("/api/admin/access")
                .cookie(new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN)))
        .hasStatus(403)
        .matches(MATCHES_CONTRACT);

    MvcTestResult role =
        asAdministrator(mvc.post().uri("/api/admin/roles"), token)
            .content("{\"name\":\"Terimchi\",\"permissions\":[\"orders.pick\"]," + review + "}")
            .exchange();
    assertThat(role).hasStatus(201).matches(MATCHES_CONTRACT);
    String roleId = JsonPath.read(ApiResults.body(role), "$.item.id");
    assertThat(
            asAdministrator(mvc.patch().uri("/api/admin/roles/" + roleId), token)
                .content(
                    "{\"name\":\"Terimchi\",\"permissions\":[\"orders.pick\",\"orders.issue\"],"
                        + "\"active\":true,\"expectedVersion\":1,"
                        + review
                        + "}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(mvc.patch().uri("/api/admin/roles/" + roleId), token)
                .content(
                    "{\"name\":\"Terimchi\",\"permissions\":[],\"active\":true,"
                        + "\"expectedVersion\":1,"
                        + review
                        + "}"))
        .hasStatus(409)
        .matches(MATCHES_CONTRACT);
    assertThat(asAdministrator(mvc.get().uri("/api/admin/roles"), token))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);

    MvcTestResult employee =
        asAdministrator(mvc.post().uri("/api/admin/employees"), token)
            .content("{\"displayName\":\"Dilnoza\",\"login\":\"dilnoza.kassa\"," + review + "}")
            .exchange();
    assertThat(employee).hasStatus(201).matches(MATCHES_CONTRACT);
    String one = "/api/admin/employees/" + JsonPath.read(ApiResults.body(employee), "$.item.id");
    assertThat(
            asAdministrator(mvc.put().uri(one + "/roles"), token)
                .content("{\"roleIds\":[\"" + roleId + "\"],\"expectedVersion\":1," + review + "}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(mvc.patch().uri(one + "/profile"), token)
                .content(
                    "{\"displayName\":\"Dilnoza Y.\",\"login\":\"dilnoza.kassa\","
                        + "\"expectedVersion\":2,"
                        + review
                        + "}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(mvc.patch().uri(one + "/enabled"), token)
                .content("{\"enabled\":false,\"expectedVersion\":3," + review + "}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(mvc.post().uri(one + "/reset-password"), token)
                .content("{\"expectedVersion\":4," + review + "}"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(mvc.put().uri(one + "/roles"), token)
                .content(
                    "{\"roleIds\":[\""
                        + UUID.randomUUID()
                        + "\"],\"expectedVersion\":5,"
                        + review
                        + "}"))
        .hasStatus(400)
        .matches(MATCHES_CONTRACT);
    assertThat(asAdministrator(mvc.get().uri("/api/admin/employees"), token).param("query", "dil"))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(
                mvc.get()
                    .uri("/api/admin/access-history/" + one.substring(one.lastIndexOf('/') + 1)),
                token))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(asAdministrator(mvc.get().uri("/api/admin/access-history/" + roleId), token))
        .hasStatusOk()
        .matches(MATCHES_CONTRACT);
    assertThat(
            asAdministrator(
                    mvc.post().uri("/api/admin/employees/" + UUID.randomUUID() + "/reset-password"),
                    token)
                .content("{\"expectedVersion\":1," + review + "}"))
        .hasStatus(404)
        .matches(MATCHES_CONTRACT);
  }

  private static MockMvcTester.MockMvcRequestBuilder asAdministrator(
      MockMvcTester.MockMvcRequestBuilder request, String token) {
    return request
        .header("Origin", "https://shop.test")
        .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
        .cookie(new Cookie(COOKIE, token))
        .contentType(MediaType.APPLICATION_JSON);
  }

  private MockMvcTester.MockMvcRequestBuilder register(String phone) {
    return mvc.post()
        .uri("/api/auth/register")
        .header("Origin", "https://shop.test")
        .header("X-CSRF-Token", "r".repeat(43))
        .cookie(new Cookie("__Host-obo_registration", "r".repeat(43)))
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            "{\"displayName\":\"Yangi mijoz\",\"phone\":\"%s\",\"password\":\"samarqand-non-2026\"}"
                .formatted(phone));
  }

  private MockMvcTester.MockMvcRequestBuilder changePassword(String current, String next) {
    return mvc.post()
        .uri("/api/auth/change-password")
        .header("Origin", "https://shop.test")
        .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
        .cookie(new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next));
  }

  private MockMvcTester.MockMvcRequestBuilder login(String role, String name, String password) {
    return mvc.post()
        .uri("/api/auth/login")
        .header("Origin", "https://shop.test")
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            "{\"role\":\"%s\",\"identifier\":\"%s\",\"password\":\"%s\"}"
                .formatted(role, name, password));
  }

  private MockMvcTester.MockMvcRequestBuilder logout(String csrfToken) {
    return mvc.post()
        .uri("/api/auth/logout")
        .header("Origin", "https://shop.test")
        .header("X-CSRF-Token", csrfToken)
        .cookie(new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN))
        .contentType(MediaType.APPLICATION_JSON)
        .content("{}");
  }

  private static String contract() {
    Path file = Path.of("..", "api", "openapi", "identity.yaml");
    if (!Files.isReadable(file)) {
      throw new IllegalStateException("Run the build from the backend directory");
    }
    return file.toUri().toString();
  }
}
