package uz.obo.platform.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;

import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireCustomer;
import uz.obo.platform.testing.IdentityFixture;

/**
 * {@code @RequireCustomer} on its own, with an endpoint that does nothing else: the rule must hold
 * before a controller method runs, not only because a service happens to check again.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(CustomerOnlyIT.Probe.class)
class CustomerOnlyIT {

  @RestController
  static class Probe {

    @GetMapping("/api/test/customers-only")
    @RequireCustomer
    String whoAmI(AuthenticatedSession session) {
      return session.userId().toString();
    }
  }

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;

  IdentityFixture identity;

  @BeforeEach
  void setUp() {
    identity = new IdentityFixture(jdbc, entityManager);
  }

  @Test
  void aCustomerIsLetIn() {
    UUID customer = identity.customer("+998901234567", "Aziz Karimov");

    assertThat(asUser(customer)).hasStatusOk().hasBodyTextEqualTo(customer.toString());
  }

  @Test
  void staffAreForbidden() {
    assertError(
        asUser(identity.employee("aziz.ombor", "Aziz")), 403, "FORBIDDEN", "Access is forbidden");
    assertError(asUser(identity.admin("owner")), 403, "FORBIDDEN", "Access is forbidden");
  }

  @Test
  void aCustomerWithATemporaryPasswordMustChangeItFirst() {
    assertError(
        asUser(identity.customerWithTemporaryPassword("+998911111111")),
        403,
        "PASSWORD_CHANGE_REQUIRED",
        "A password change is required");
  }

  @Test
  void nobodyElseIsLetIn() {
    assertError(
        mvc.get().uri("/api/test/customers-only").exchange(),
        401,
        "UNAUTHENTICATED",
        "Authentication is required");
  }

  private MvcTestResult asUser(UUID user) {
    String token = UUID.randomUUID().toString().replace("-", "").repeat(2).substring(0, 43);
    identity.session(user, token, java.time.Duration.ofMinutes(5), java.time.Duration.ZERO);
    identity.sync();
    return mvc.get()
        .uri("/api/test/customers-only")
        .cookie(new Cookie("__Host-obo_session", token))
        .exchange();
  }
}
