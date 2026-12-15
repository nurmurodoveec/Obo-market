package uz.obo.platform.identity;

import static com.atlassian.oai.validator.mockmvc.OpenApiValidationMatchers.openApi;
import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.nio.file.Path;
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
import org.springframework.transaction.annotation.Transactional;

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
