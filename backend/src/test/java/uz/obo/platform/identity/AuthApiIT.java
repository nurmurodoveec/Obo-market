package uz.obo.platform.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;
import static uz.obo.platform.testing.ApiResults.body;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.testing.IdentityFixture;

/** Signing in, the session and signing out, end to end against PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AuthApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String COOKIE = "__Host-obo_session";
  private static final String PHONE = "+998901234567";

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;

  IdentityFixture fixture;

  @BeforeEach
  void setUp() {
    fixture = new IdentityFixture(jdbc, entityManager);
  }

  @Nested
  class SigningIn {

    @Test
    void aCustomerSignsInByPhoneAndGetsASessionCookie() {
      UUID user = fixture.customer(PHONE, "Aziz Karimov");
      fixture.verifyIntegrity();
      UUID customer =
          jdbc.sql("SELECT id FROM customers WHERE user_id = ?")
              .param(user)
              .query(UUID.class)
              .single();

      MvcTestResult result = signIn("CUSTOMER", "90 123-45-67", IdentityFixture.PASSWORD);

      assertThat(result)
          .hasStatusOk()
          .bodyJson()
          .extractingPath("$.user")
          .asMap()
          .containsEntry("id", user.toString())
          .containsEntry("role", "CUSTOMER")
          .containsEntry("login", null)
          .containsEntry("phone", PHONE)
          .containsEntry("enabled", true)
          .containsEntry("mustChangePassword", false)
          .containsEntry("employeeId", null)
          .containsEntry("customerId", customer.toString())
          .containsEntry("displayName", "Aziz Karimov")
          .containsEntry("wholesaleApproved", false)
          .hasSize(10);
      assertThat(body(result)).doesNotContain("password", "argon2");
      assertThat((String) JsonPath.read(body(result), "$.csrfToken")).matches("[A-Za-z0-9_-]{43}");
      assertThat((String) JsonPath.read(body(result), "$.expiresAt"))
          .matches("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d\\.\\d{3}Z");
      assertThat(result.getResponse().getHeader("Set-Cookie"))
          .matches(
              "__Host-obo_session=[A-Za-z0-9_-]{43}; Path=/; Max-Age=28(800|799); Expires=[^;]+;"
                  + " Secure; HttpOnly; SameSite=Lax");
    }

    @Test
    void theDatabaseStoresOnlyAHashOfTheTokenAndRecordsTheSignIn() {
      UUID user = fixture.customer(PHONE, "Aziz Karimov");

      String token = sessionToken(signIn("CUSTOMER", PHONE, IdentityFixture.PASSWORD));
      fixture.sync();

      assertThat(
              jdbc.sql("SELECT token_hash FROM auth_sessions WHERE user_id = ?")
                  .param(user)
                  .query(String.class)
                  .list())
          .containsExactly(Tokens.sha256(token));
      assertThat(
              jdbc.sql(
                      """
                      SELECT action || ' ' || actor_role || ' ' || entity_type || ' ' || after
                      FROM audit_log WHERE actor_id = ?
                      """)
                  .param(user)
                  .query(String.class)
                  .list())
          .containsExactly("AUTH_LOGIN CUSTOMER USER {\"credentialVersion\": 1}");
    }

    @Test
    void staffSignInByLoginName() {
      UUID employee = fixture.employee("aziz.karimov", "Aziz (ombor)");
      UUID admin = fixture.admin("boss");
      fixture.verifyIntegrity();

      MvcTestResult asEmployee = signIn("EMPLOYEE", " Aziz.Karimov ", IdentityFixture.PASSWORD);
      MvcTestResult asAdmin = signIn("ADMIN", "boss", IdentityFixture.PASSWORD);

      assertThat(asEmployee).hasStatusOk();
      assertThat((String) JsonPath.read(body(asEmployee), "$.user.id"))
          .isEqualTo(employee.toString());
      assertThat((String) JsonPath.read(body(asEmployee), "$.user.displayName"))
          .isEqualTo("Aziz (ombor)");
      assertThat((String) JsonPath.read(body(asEmployee), "$.user.employeeId")).isNotNull();
      assertThat(asAdmin).hasStatusOk();
      assertThat((String) JsonPath.read(body(asAdmin), "$.user.id")).isEqualTo(admin.toString());
      assertThat((String) JsonPath.read(body(asAdmin), "$.user.displayName")).isEqualTo("boss");
    }

    @Test
    void everyFailedSignInLooksTheSameAndStartsNoSession() {
      fixture.customer(PHONE, "Aziz Karimov");
      fixture.employee("aziz.karimov", "Aziz");
      fixture.disable(fixture.customer("+998911111111", "Yopilgan mijoz"));

      List<MvcTestResult> failures =
          List.of(
              signIn("CUSTOMER", PHONE, "wrong password"),
              signIn("CUSTOMER", "+998909999999", IdentityFixture.PASSWORD),
              signIn("CUSTOMER", "not a phone", IdentityFixture.PASSWORD),
              signIn("CUSTOMER", "+998911111111", IdentityFixture.PASSWORD),
              signIn("EMPLOYEE", PHONE, IdentityFixture.PASSWORD),
              signIn("ADMIN", "aziz.karimov", IdentityFixture.PASSWORD));

      for (MvcTestResult failure : failures) {
        assertError(failure, 401, "INVALID_CREDENTIALS", "The credentials are invalid");
        assertThat(failure.getResponse().getHeader("Set-Cookie")).isNull();
      }
      fixture.sync();
      assertThat(jdbc.sql("SELECT count(*) FROM auth_sessions").query(Long.class).single())
          .isZero();
    }

    @Test
    void theSixthAttemptOnOneAccountWithinFifteenMinutesIsRefusedEvenWithTheRightPassword() {
      fixture.customer(PHONE, "Aziz Karimov");

      for (int attempt = 1; attempt <= 5; attempt++) {
        assertThat(signIn("CUSTOMER", PHONE, "wrong password")).hasStatus(401);
      }
      MvcTestResult sixth = signIn("CUSTOMER", "90 123 45 67", IdentityFixture.PASSWORD);

      assertError(sixth, 429, "RATE_LIMITED", "Authentication is temporarily rate limited");
      assertThat(Integer.parseInt(sixth.getResponse().getHeader("Retry-After"))).isBetween(1, 900);
    }

    @Test
    void aRequestFromAnotherOriginIsRefused() {
      fixture.customer(PHONE, "Aziz Karimov");
      String body = signInBody("CUSTOMER", PHONE, IdentityFixture.PASSWORD);

      MvcTestResult noOrigin =
          mvc.post()
              .uri("/api/auth/login")
              .contentType(MediaType.APPLICATION_JSON)
              .content(body)
              .exchange();
      MvcTestResult otherOrigin =
          mvc.post()
              .uri("/api/auth/login")
              .header("Origin", "https://evil.test")
              .contentType(MediaType.APPLICATION_JSON)
              .content(body)
              .exchange();

      assertError(noOrigin, 403, "ORIGIN_INVALID", "The request origin is not allowed");
      assertError(otherOrigin, 403, "ORIGIN_INVALID", "The request origin is not allowed");
    }

    @Test
    void aRequestThatIsNotJsonIsRefused() {
      MvcTestResult form =
          mvc.post()
              .uri("/api/auth/login")
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_FORM_URLENCODED)
              .content("role=CUSTOMER&identifier=901234567&password=x")
              .exchange();

      assertError(form, 415, "UNSUPPORTED_MEDIA_TYPE", "A JSON request is required");
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "{}",
          "not json",
          "{\"role\":\"CUSTOMER\",\"identifier\":\"901234567\"}",
          "{\"role\":\"CUSTOMER\",\"identifier\":\"901234567\",\"password\":\"\"}",
          "{\"role\":\"CUSTOMER\",\"identifier\":\"   \",\"password\":\"x\"}",
          "{\"role\":\"CUSTOMER\",\"identifier\":901234567,\"password\":\"x\"}",
          "{\"role\":\"OWNER\",\"identifier\":\"901234567\",\"password\":\"x\"}",
          "{\"role\":\"customer\",\"identifier\":\"901234567\",\"password\":\"x\"}",
          "{\"role\":\"CUSTOMER\",\"identifier\":\"901234567\",\"password\":\"x\",\"admin\":true}"
        })
    void aMalformedRequestIsInvalid(String body) {
      assertError(post("/api/auth/login", body), 400, "INVALID_REQUEST", "The request is invalid");
    }

    @Test
    void anOverlongPasswordOrAQueryStringIsInvalid() {
      assertError(
          signIn("CUSTOMER", PHONE, "p".repeat(129)),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
      assertError(
          post("/api/auth/login?next=/admin", signInBody("CUSTOMER", PHONE, "x")),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
    }
  }

  @Nested
  class TheSession {

    private Timestamp lastSeen() {
      return jdbc.sql("SELECT last_seen_at FROM auth_sessions").query(Timestamp.class).single();
    }

    @Test
    void aSessionStartedByTheSystemBeingReplacedIsAcceptedAndMarkedAsUsed() {
      UUID user = fixture.customer(PHONE, "Aziz Karimov");
      fixture.liveSession(user);

      MvcTestResult result = getSession(IdentityFixture.SESSION_TOKEN);
      fixture.sync();

      assertThat(result).hasStatusOk();
      assertThat((String) JsonPath.read(body(result), "$.user.id")).isEqualTo(user.toString());
      assertThat((String) JsonPath.read(body(result), "$.csrfToken"))
          .isEqualTo(IdentityFixture.CSRF_TOKEN);
      assertThat(
              jdbc.sql("SELECT last_seen_at > now() - interval '1 minute' FROM auth_sessions")
                  .query(Boolean.class)
                  .single())
          .isTrue();
    }

    /**
     * Marking a session as used is a write under the account's lock; the requests one page sends
     * together must not each make it.
     */
    @Test
    void aSessionMarkedAsUsedWithinTheLastMinuteIsNotWrittenAgain() {
      UUID user = fixture.customer(PHONE, "Aziz Karimov");
      fixture.session(
          user, IdentityFixture.SESSION_TOKEN, Duration.ofHours(1), Duration.ofSeconds(50));
      Timestamp marked = lastSeen();

      assertThat(getSession(IdentityFixture.SESSION_TOKEN)).hasStatusOk();
      assertThat(getSession(IdentityFixture.SESSION_TOKEN)).hasStatusOk();
      fixture.sync();

      assertThat(lastSeen()).isEqualTo(marked);
    }

    @Test
    void aSessionLastMarkedAsUsedOverAMinuteAgoIsMarkedAgain() {
      UUID user = fixture.customer(PHONE, "Aziz Karimov");
      fixture.session(
          user, IdentityFixture.SESSION_TOKEN, Duration.ofHours(1), Duration.ofSeconds(70));
      Timestamp marked = lastSeen();

      assertThat(getSession(IdentityFixture.SESSION_TOKEN)).hasStatusOk();
      fixture.sync();

      assertThat(lastSeen()).isAfter(marked);
      assertThat(lastSeen().toInstant()).isAfter(Instant.now().minusSeconds(10));
    }

    @Test
    void theCookieFromSigningInOpensTheSession() {
      fixture.customer(PHONE, "Aziz Karimov");
      MvcTestResult signedIn = signIn("CUSTOMER", PHONE, IdentityFixture.PASSWORD);
      fixture.sync();

      MvcTestResult session = getSession(sessionToken(signedIn));

      assertThat(session).hasStatusOk().bodyJson().isStrictlyEqualTo(body(signedIn));
    }

    @Test
    void aUserWhoMustChangeATemporaryPasswordCanStillSeeTheirSession() {
      fixture.liveSession(fixture.customerWithTemporaryPassword(PHONE));

      MvcTestResult result = getSession(IdentityFixture.SESSION_TOKEN);

      assertThat(result).hasStatusOk();
      assertThat((Boolean) JsonPath.read(body(result), "$.user.mustChangePassword")).isTrue();
    }

    @Test
    void withoutAValidCookieNobodyIsSignedIn() {
      fixture.liveSession(fixture.customer(PHONE, "Aziz Karimov"));

      assertUnauthenticated(mvc.get().uri("/api/auth/session").exchange());
      assertUnauthenticated(getSession("too-short"));
      assertUnauthenticated(getSession("x".repeat(43)));
      assertUnauthenticated(
          mvc.get()
              .uri("/api/auth/session")
              .cookie(
                  new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN),
                  new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN))
              .exchange());
    }

    @Test
    void aSessionEndsAfterThirtyIdleMinutes() {
      UUID user = fixture.customer(PHONE, "Aziz Karimov");
      fixture.session(user, "a".repeat(43), Duration.ofHours(2), Duration.ofMinutes(29));
      fixture.session(user, "b".repeat(43), Duration.ofHours(2), Duration.ofMinutes(31));

      assertThat(getSession("a".repeat(43))).hasStatusOk();
      assertUnauthenticated(getSession("b".repeat(43)));
    }

    @Test
    void aSessionEndsEightHoursAfterSigningInHoweverActive() {
      UUID user = fixture.customer(PHONE, "Aziz Karimov");
      fixture.session(user, "a".repeat(43), Duration.ofMinutes(8 * 60 - 1), Duration.ofMinutes(2));
      fixture.session(user, "b".repeat(43), Duration.ofMinutes(8 * 60 + 1), Duration.ofMinutes(2));

      assertThat(getSession("a".repeat(43))).hasStatusOk();
      assertUnauthenticated(getSession("b".repeat(43)));
    }

    @Test
    void disablingAnAccountEndsItsSessions() {
      UUID user = fixture.customer(PHONE, "Aziz Karimov");
      fixture.liveSession(user);
      assertThat(getSession(IdentityFixture.SESSION_TOKEN)).hasStatusOk();

      fixture.disable(user);

      assertUnauthenticated(getSession(IdentityFixture.SESSION_TOKEN));
    }

    @Test
    void takesNoParameters() {
      fixture.liveSession(fixture.customer(PHONE, "Aziz Karimov"));

      assertError(
          mvc.get()
              .uri("/api/auth/session?verbose=1")
              .cookie(new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN))
              .exchange(),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
    }
  }

  @Nested
  class TheProfile {

    @Test
    void showsEachKindOfUserTheirOwnAccountAtTheirOwnAddress() {
      UUID customer = fixture.customer(PHONE, "Aziz Karimov");
      fixture.approveWholesale(customer);
      fixture.session(customer, "c".repeat(43), Duration.ofHours(1), Duration.ZERO);
      fixture.session(
          fixture.employee("aziz.ombor", "Aziz (ombor)"),
          "e".repeat(43),
          Duration.ofHours(1),
          Duration.ZERO);
      fixture.session(fixture.admin("owner"), "a".repeat(43), Duration.ofHours(1), Duration.ZERO);
      fixture.sync();

      MvcTestResult own = profile("account", "c".repeat(43));

      assertThat(own).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(JsonPath.<Map<String, Object>>read(body(own), "$")).containsOnlyKeys("user");
      assertThat(JsonPath.<Map<String, Object>>read(body(own), "$.user"))
          .containsOnlyKeys(
              "id",
              "role",
              "login",
              "phone",
              "enabled",
              "mustChangePassword",
              "employeeId",
              "customerId",
              "displayName",
              "wholesaleApproved")
          .containsEntry("id", customer.toString())
          .containsEntry("role", "CUSTOMER")
          .containsEntry("phone", PHONE)
          .containsEntry("displayName", "Aziz Karimov")
          .containsEntry("wholesaleApproved", true);
      assertThat((String) JsonPath.read(body(profile("employee", "e".repeat(43))), "$.user.login"))
          .isEqualTo("aziz.ombor");
      assertThat((String) JsonPath.read(body(profile("admin", "a".repeat(43))), "$.user.role"))
          .isEqualTo("ADMIN");
      for (String[] wrong :
          new String[][] {
            {"admin", "c".repeat(43)},
            {"employee", "c".repeat(43)},
            {"account", "e".repeat(43)},
            {"admin", "e".repeat(43)},
            {"account", "a".repeat(43)},
          }) {
        assertError(profile(wrong[0], wrong[1]), 403, "FORBIDDEN", "Access is forbidden");
      }
    }

    @Test
    void isClosedToGuestsAndUntilATemporaryPasswordIsChanged() {
      fixture.liveSession(fixture.customerWithTemporaryPassword(PHONE));

      assertUnauthenticated(mvc.get().uri("/api/account/profile").exchange());
      assertError(
          profile("account", IdentityFixture.SESSION_TOKEN),
          403,
          "PASSWORD_CHANGE_REQUIRED",
          "A password change is required");
    }

    @Test
    void takesNoParameters() {
      fixture.liveSession(fixture.customer(PHONE, "Aziz Karimov"));

      assertError(
          mvc.get()
              .uri("/api/account/profile?fields=phone")
              .cookie(new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN))
              .exchange(),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
    }

    private MvcTestResult profile(String who, String token) {
      return mvc.get().uri("/api/" + who + "/profile").cookie(new Cookie(COOKIE, token)).exchange();
    }
  }

  @Nested
  class SigningOut {

    @Test
    void endsTheSessionClearsTheCookieAndRecordsTheSignOut() {
      UUID user = fixture.customer(PHONE, "Aziz Karimov");
      fixture.liveSession(user);

      MvcTestResult result =
          signOut(IdentityFixture.SESSION_TOKEN, IdentityFixture.CSRF_TOKEN, "{}");
      fixture.sync();

      assertThat(result).hasStatusOk().bodyJson().isStrictlyEqualTo("{\"ok\": true}");
      assertThat(result.getResponse().getHeader("Set-Cookie"))
          .startsWith("__Host-obo_session=; Path=/; Max-Age=0;")
          .endsWith("Secure; HttpOnly; SameSite=Lax");
      assertThat(
              jdbc.sql("SELECT revoked_at IS NOT NULL FROM auth_sessions WHERE user_id = ?")
                  .param(user)
                  .query(Boolean.class)
                  .single())
          .isTrue();
      assertThat(
              jdbc.sql("SELECT action FROM audit_log WHERE actor_id = ?")
                  .param(user)
                  .query(String.class)
                  .list())
          .containsExactly("AUTH_LOGOUT");
      assertUnauthenticated(getSession(IdentityFixture.SESSION_TOKEN));
      assertUnauthenticated(
          signOut(IdentityFixture.SESSION_TOKEN, IdentityFixture.CSRF_TOKEN, "{}"));
    }

    @Test
    void needsTheSessionsOwnCsrfToken() {
      fixture.liveSession(fixture.customer(PHONE, "Aziz Karimov"));

      MvcTestResult missing =
          mvc.post()
              .uri("/api/auth/logout")
              .header("Origin", ORIGIN)
              .cookie(new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN))
              .contentType(MediaType.APPLICATION_JSON)
              .content("{}")
              .exchange();
      MvcTestResult wrong = signOut(IdentityFixture.SESSION_TOKEN, "x".repeat(43), "{}");

      assertError(missing, 403, "CSRF_INVALID", "The request could not be verified");
      assertError(wrong, 403, "CSRF_INVALID", "The request could not be verified");
      assertThat(getSession(IdentityFixture.SESSION_TOKEN)).hasStatusOk();
    }

    @Test
    void checksTheOriginBeforeAnythingElseAndTheSessionBeforeTheBody() {
      fixture.liveSession(fixture.customer(PHONE, "Aziz Karimov"));

      MvcTestResult otherOrigin =
          mvc.post()
              .uri("/api/auth/logout")
              .header("Origin", "https://evil.test")
              .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
              .cookie(new Cookie(COOKIE, IdentityFixture.SESSION_TOKEN))
              .contentType(MediaType.APPLICATION_JSON)
              .content("{}")
              .exchange();

      assertError(otherOrigin, 403, "ORIGIN_INVALID", "The request origin is not allowed");
      assertUnauthenticated(signOut("x".repeat(43), IdentityFixture.CSRF_TOKEN, "not json"));
      assertError(
          signOut(IdentityFixture.SESSION_TOKEN, IdentityFixture.CSRF_TOKEN, "{\"all\":true}"),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
      assertThat(getSession(IdentityFixture.SESSION_TOKEN)).hasStatusOk();
    }
  }

  private MvcTestResult signIn(String role, String identifier, String password) {
    return post("/api/auth/login", signInBody(role, identifier, password));
  }

  private static String signInBody(String role, String identifier, String password) {
    return "{\"role\":\"%s\",\"identifier\":\"%s\",\"password\":\"%s\"}"
        .formatted(role, identifier, password);
  }

  private MvcTestResult post(String uri, String body) {
    return mvc.post()
        .uri(uri)
        .header("Origin", ORIGIN)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body)
        .exchange();
  }

  private MvcTestResult getSession(String token) {
    MvcTestResult result =
        mvc.get().uri("/api/auth/session").cookie(new Cookie(COOKIE, token)).exchange();
    fixture.sync();
    return result;
  }

  private MvcTestResult signOut(String token, String csrfToken, String body) {
    return mvc.post()
        .uri("/api/auth/logout")
        .header("Origin", ORIGIN)
        .header("X-CSRF-Token", csrfToken)
        .cookie(new Cookie(COOKIE, token))
        .contentType(MediaType.APPLICATION_JSON)
        .content(body)
        .exchange();
  }

  /** The token inside the session cookie a response sets. */
  private static String sessionToken(MvcTestResult result) {
    assertThat(result).hasStatusOk();
    String cookie = result.getResponse().getHeader("Set-Cookie");
    return cookie.substring(COOKIE.length() + 1, cookie.indexOf(';'));
  }

  private static void assertUnauthenticated(MvcTestResult result) {
    assertError(result, 401, "UNAUTHENTICATED", "Authentication is required");
  }
}
