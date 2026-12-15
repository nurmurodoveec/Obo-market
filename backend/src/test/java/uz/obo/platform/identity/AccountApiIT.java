package uz.obo.platform.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;
import static uz.obo.platform.testing.ApiResults.body;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import uz.obo.platform.testing.IdentityFixture;

/** Registering and changing a password, end to end against PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AccountApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String REGISTRATION_COOKIE = "__Host-obo_registration";
  private static final String REGISTRATION_TOKEN = "r".repeat(43);
  private static final String PHONE = "+998901234567";
  private static final String NEW_PASSWORD = "samarqand-non-2026";

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;

  IdentityFixture fixture;

  @BeforeEach
  void setUp() {
    fixture = new IdentityFixture(jdbc, entityManager);
  }

  @Nested
  class StartingARegistration {

    @Test
    void handsOutATokenInACookieAndInTheAnswer() {
      MvcTestResult result = mvc.get().uri("/api/auth/registration-context").exchange();

      String token = JsonPath.read(body(result), "$.csrfToken");
      assertThat(result).hasStatusOk();
      assertThat(token).matches("[A-Za-z0-9_-]{43}");
      assertThat(result.getResponse().getHeader("Set-Cookie"))
          .startsWith(REGISTRATION_COOKIE + "=" + token + "; Path=/; Max-Age=600;")
          .endsWith("Secure; HttpOnly; SameSite=Lax");
    }

    @Test
    void keepsATokenThatIsStillValidSoTwoTabsDoNotInvalidateEachOther() {
      MvcTestResult result =
          mvc.get()
              .uri("/api/auth/registration-context")
              .header("Origin", ORIGIN)
              .cookie(new Cookie(REGISTRATION_COOKIE, REGISTRATION_TOKEN))
              .exchange();

      assertThat((String) JsonPath.read(body(result), "$.csrfToken")).isEqualTo(REGISTRATION_TOKEN);
    }

    @Test
    void refusesOtherWebsites() {
      assertError(
          mvc.get()
              .uri("/api/auth/registration-context")
              .header("Origin", "https://evil.test")
              .exchange(),
          403,
          "ORIGIN_INVALID",
          "The request origin is not allowed");
      assertError(
          mvc.get()
              .uri("/api/auth/registration-context")
              .header("Sec-Fetch-Site", "cross-site")
              .exchange(),
          403,
          "ORIGIN_INVALID",
          "The request origin is not allowed");
    }
  }

  @Nested
  class Registering {

    @Test
    void createsACustomerAccountAndSignsItIn() {
      MvcTestResult result = register("  Aziz Karimov ", "90 123-45-67", NEW_PASSWORD);
      fixture.sync();
      fixture.verifyIntegrity();

      assertThat(result).hasStatus(201);
      assertThat(result)
          .bodyJson()
          .extractingPath("$.user")
          .asMap()
          .containsEntry("role", "CUSTOMER")
          .containsEntry("login", null)
          .containsEntry("phone", PHONE)
          .containsEntry("enabled", true)
          .containsEntry("mustChangePassword", false)
          .containsEntry("displayName", "Aziz Karimov")
          .containsEntry("wholesaleApproved", false);
      List<String> cookies = result.getResponse().getHeaders("Set-Cookie");
      assertThat(cookies).hasSize(2);
      assertThat(cookies.get(0)).startsWith(REGISTRATION_COOKIE + "=; Path=/; Max-Age=0;");
      assertThat(cookies.get(1)).matches(SESSION_COOKIE + "=[A-Za-z0-9_-]{43}; Path=/; .*");
      assertThat(
              jdbc.sql(
                      """
                      SELECT u.password_hash FROM users u JOIN customers c ON c.user_id = u.id
                      WHERE u.phone = ? AND u.role = 'CUSTOMER' AND u.enabled
                        AND NOT c.wholesale_approved AND c.display_name = 'Aziz Karimov'
                      """)
                  .param(PHONE)
                  .query(String.class)
                  .single())
          .startsWith("$argon2id$v=19$m=65536,t=3,p=1$")
          .doesNotContain(NEW_PASSWORD);
      assertThat(
              jdbc.sql("SELECT action || ' ' || after FROM audit_log").query(String.class).list())
          .containsExactly(
              "AUTH_CUSTOMER_REGISTERED {\"role\": \"CUSTOMER\", \"enabled\": true,"
                  + " \"phoneVerified\": false, \"wholesaleApproved\": false,"
                  + " \"mustChangePassword\": false}");
    }

    @Test
    void theNewCustomerIsSignedInAndCanSignInAgainLater() {
      String token = sessionToken(register("Aziz Karimov", PHONE, NEW_PASSWORD));

      assertThat(getSession(token)).hasStatusOk();
      assertThat(signIn("CUSTOMER", "901234567", NEW_PASSWORD)).hasStatusOk();
    }

    @Test
    void needsTheTokenOfARegistrationStartedOnTheShopsOwnPage() {
      String body = registrationBody("Aziz Karimov", PHONE, NEW_PASSWORD);

      List<MvcTestResult> refused =
          List.of(
              post("/api/auth/register", body).exchange(),
              post("/api/auth/register", body)
                  .header("X-CSRF-Token", REGISTRATION_TOKEN)
                  .exchange(),
              post("/api/auth/register", body)
                  .cookie(new Cookie(REGISTRATION_COOKIE, REGISTRATION_TOKEN))
                  .exchange(),
              post("/api/auth/register", body)
                  .header("X-CSRF-Token", "x".repeat(43))
                  .cookie(new Cookie(REGISTRATION_COOKIE, REGISTRATION_TOKEN))
                  .exchange(),
              post("/api/auth/register", "not json")
                  .header("X-CSRF-Token", "x".repeat(43))
                  .cookie(new Cookie(REGISTRATION_COOKIE, REGISTRATION_TOKEN))
                  .exchange());

      for (MvcTestResult result : refused) {
        assertError(result, 403, "CSRF_INVALID", "The request could not be verified");
      }
      fixture.sync();
      assertThat(jdbc.sql("SELECT count(*) FROM users").query(Long.class).single()).isZero();
    }

    @Test
    void someoneAlreadySignedInMustSignOutFirst() {
      fixture.liveSession(fixture.customer("+998911111111", "Boshqa mijoz"));

      MvcTestResult result =
          registration(registrationBody("Aziz Karimov", PHONE, NEW_PASSWORD))
              .cookie(
                  new Cookie(REGISTRATION_COOKIE, REGISTRATION_TOKEN),
                  new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .exchange();

      assertError(result, 409, "ALREADY_AUTHENTICATED", "Sign out before creating another account");
    }

    @Test
    void aPhoneNumberCanHaveOnlyOneAccount() {
      fixture.customer(PHONE, "Birinchi egasi");

      assertError(
          register("Aziz Karimov", "(90) 123 45 67", NEW_PASSWORD),
          409,
          "ACCOUNT_CONFLICT",
          "An account with that identity already exists");
    }

    @ParameterizedTest
    @CsvSource({
      "not a phone,        samarqand-non-2026, INVALID_PHONE",
      "+79991234567,       samarqand-non-2026, INVALID_PHONE",
      "901234567,          abcde,              INVALID_CUSTOMER_PASSWORD",
      "901234567,          Qwerty123,          BLOCKED_CUSTOMER_PASSWORD",
      "901234567,          90 123 45 67,       BLOCKED_CUSTOMER_PASSWORD",
      "901234567,          998901234567,       BLOCKED_CUSTOMER_PASSWORD"
    })
    void refusesAnUnusablePhoneOrPasswordWithItsOwnErrorCode(
        String phone, String password, String code) {
      MvcTestResult result = register("Aziz Karimov", phone, password);

      assertThat(result).hasStatus(400);
      assertThat((String) JsonPath.read(body(result), "$.error.code")).isEqualTo(code);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "{}",
          "{\"displayName\":\"Aziz\",\"phone\":\"901234567\"}",
          "{\"displayName\":\"  \",\"phone\":\"901234567\",\"password\":\"samarqand-non-2026\"}",
          "{\"displayName\":\"A\\u0007z\",\"phone\":\"901234567\",\"password\":\"samarqand-non-2026\"}",
          "{\"displayName\":\"Aziz\",\"phone\":\"901234567\",\"password\":\"samarqand-non-2026\","
              + "\"wholesaleApproved\":true}",
          "{\"displayName\":\"Aziz\",\"phone\":\"901234567\",\"password\":\"samarqand-non-2026\","
              + "\"role\":\"ADMIN\"}"
        })
    void aMalformedRequestIsInvalid(String body) {
      MvcTestResult result =
          registration(body).cookie(new Cookie(REGISTRATION_COOKIE, REGISTRATION_TOKEN)).exchange();

      assertError(result, 400, "INVALID_REQUEST", "The request is invalid");
    }

    @Test
    void theFourthAttemptForOnePhoneWithinFifteenMinutesIsRefused() {
      for (int attempt = 1; attempt <= 3; attempt++) {
        assertThat(register("Aziz Karimov", PHONE, "abcde")).hasStatus(400);
      }

      MvcTestResult fourth = register("Aziz Karimov", "90 123 45 67", NEW_PASSWORD);

      assertError(fourth, 429, "RATE_LIMITED", "Registration is temporarily rate limited");
      assertThat(Integer.parseInt(fourth.getResponse().getHeader("Retry-After"))).isBetween(1, 900);
    }

    private MvcTestResult register(String displayName, String phone, String password) {
      MvcTestResult result =
          registration(registrationBody(displayName, phone, password))
              .cookie(new Cookie(REGISTRATION_COOKIE, REGISTRATION_TOKEN))
              .exchange();
      fixture.sync();
      return result;
    }

    private MockMvcTester.MockMvcRequestBuilder registration(String body) {
      return post("/api/auth/register", body).header("X-CSRF-Token", REGISTRATION_TOKEN);
    }

    private static String registrationBody(String displayName, String phone, String password) {
      return "{\"displayName\":\"%s\",\"phone\":\"%s\",\"password\":\"%s\"}"
          .formatted(displayName, phone, password);
    }
  }

  @Nested
  class ChangingThePassword {

    @Test
    void replacesThePasswordAndEndsEverySessionOfTheAccountButTheNewOne() {
      UUID user = fixture.customer(PHONE, "Aziz Karimov");
      fixture.liveSession(user);
      fixture.session(user, "o".repeat(43), Duration.ofHours(2), Duration.ofMinutes(1));

      MvcTestResult result = changePassword(IdentityFixture.PASSWORD, NEW_PASSWORD);
      String newToken = sessionToken(result);

      assertThat(newToken).isNotEqualTo(IdentityFixture.SESSION_TOKEN);
      assertThat((Boolean) JsonPath.read(body(result), "$.user.mustChangePassword")).isFalse();
      assertThat(getSession(newToken)).hasStatusOk();
      assertError(
          getSession(IdentityFixture.SESSION_TOKEN),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
      assertError(getSession("o".repeat(43)), 401, "UNAUTHENTICATED", "Authentication is required");
      assertThat(
              jdbc.sql("SELECT credential_version FROM users WHERE id = ?")
                  .param(user)
                  .query(Integer.class)
                  .single())
          .isEqualTo(2);
      assertThat(
              jdbc.sql("SELECT action || ' ' || after FROM audit_log WHERE actor_id = ?")
                  .param(user)
                  .query(String.class)
                  .list())
          .containsExactly(
              "AUTH_PASSWORD_CHANGED {\"credentialVersion\": 2, \"mustChangePassword\": false}");
    }

    @Test
    void afterwardsOnlyTheNewPasswordSignsIn() {
      fixture.liveSession(fixture.customer(PHONE, "Aziz Karimov"));

      assertThat(changePassword(IdentityFixture.PASSWORD, NEW_PASSWORD)).hasStatusOk();

      assertThat(signIn("CUSTOMER", PHONE, IdentityFixture.PASSWORD)).hasStatus(401);
      assertThat(signIn("CUSTOMER", PHONE, NEW_PASSWORD)).hasStatusOk();
    }

    @Test
    void aUserWithATemporaryPasswordReplacesItAndIsThenFreeToContinue() {
      fixture.liveSession(fixture.customerWithTemporaryPassword(PHONE));

      MvcTestResult result = changePassword(IdentityFixture.PASSWORD, NEW_PASSWORD);

      assertThat(result).hasStatusOk();
      assertThat((Boolean) JsonPath.read(body(result), "$.user.mustChangePassword")).isFalse();
    }

    @Test
    void needsTheCurrentPassword() {
      UUID user = fixture.customer(PHONE, "Aziz Karimov");
      fixture.liveSession(user);

      assertError(
          changePassword("not the current one", NEW_PASSWORD),
          401,
          "INVALID_CREDENTIALS",
          "The credentials are invalid");
      assertThat(getSession(IdentityFixture.SESSION_TOKEN)).hasStatusOk();
      assertThat(
              jdbc.sql("SELECT credential_version FROM users WHERE id = ?")
                  .param(user)
                  .query(Integer.class)
                  .single())
          .isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({
      "abcde,                   INVALID_CUSTOMER_PASSWORD, 'Use 6 to 128 characters, up to 256 bytes'",
      "Correct-Horse-7-Battery, INVALID_CUSTOMER_PASSWORD, Choose a different Customer password",
      "iloveyou,                BLOCKED_CUSTOMER_PASSWORD,"
          + " Choose a password that is uncommon and differs from the account phone number",
      "+998 90 123 45 67,       BLOCKED_CUSTOMER_PASSWORD,"
          + " Choose a password that is uncommon and differs from the account phone number"
    })
    void aCustomersNewPasswordMustBeUsable(String newPassword, String code, String message) {
      fixture.liveSession(fixture.customer(PHONE, "Aziz Karimov"));

      assertError(changePassword(IdentityFixture.PASSWORD, newPassword), 400, code, message);
    }

    @Test
    void staffPasswordsNeedTwelveCharacters() {
      fixture.liveSession(fixture.employee("aziz.karimov", "Aziz (ombor)"));
      String message =
          "The new password must contain 12 to 128 characters and differ from the current password";

      assertError(
          changePassword(IdentityFixture.PASSWORD, "elevenchars"),
          400,
          "INVALID_PASSWORD",
          message);
      assertError(
          changePassword(IdentityFixture.PASSWORD, IdentityFixture.PASSWORD),
          400,
          "INVALID_PASSWORD",
          message);
      assertThat(changePassword(IdentityFixture.PASSWORD, "twelve-chars")).hasStatusOk();
    }

    @Test
    void needsASessionAndItsCsrfToken() {
      fixture.liveSession(fixture.customer(PHONE, "Aziz Karimov"));
      String body = changeBody(IdentityFixture.PASSWORD, NEW_PASSWORD);

      assertError(
          post("/api/auth/change-password", body).exchange(),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
      assertError(
          post("/api/auth/change-password", body)
              .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .exchange(),
          403,
          "CSRF_INVALID",
          "The request could not be verified");
    }

    @Test
    void aMalformedRequestIsInvalid() {
      fixture.liveSession(fixture.customer(PHONE, "Aziz Karimov"));

      for (String body :
          List.of(
              "{}",
              "{\"currentPassword\":\"x\"}",
              "{\"currentPassword\":\"x\",\"newPassword\":\"\"}",
              "{\"currentPassword\":\"x\",\"newPassword\":\"samarqand-non-2026\",\"all\":true}")) {
        assertError(change(body), 400, "INVALID_REQUEST", "The request is invalid");
      }
    }

    @Test
    void theSixthAttemptWithinFifteenMinutesIsRefused() {
      fixture.liveSession(fixture.customer(PHONE, "Aziz Karimov"));

      for (int attempt = 1; attempt <= 5; attempt++) {
        assertThat(changePassword("not the current one", NEW_PASSWORD)).hasStatus(401);
      }

      assertError(
          changePassword(IdentityFixture.PASSWORD, NEW_PASSWORD),
          429,
          "RATE_LIMITED",
          "Authentication is temporarily rate limited");
    }

    private MvcTestResult changePassword(String current, String next) {
      return change(changeBody(current, next));
    }

    private MvcTestResult change(String body) {
      MvcTestResult result =
          post("/api/auth/change-password", body)
              .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
              .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .exchange();
      fixture.sync();
      return result;
    }

    private static String changeBody(String current, String next) {
      return "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next);
    }
  }

  private MockMvcTester.MockMvcRequestBuilder post(String uri, String body) {
    return mvc.post()
        .uri(uri)
        .header("Origin", ORIGIN)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private MvcTestResult signIn(String role, String identifier, String password) {
    MvcTestResult result =
        post(
                "/api/auth/login",
                "{\"role\":\"%s\",\"identifier\":\"%s\",\"password\":\"%s\"}"
                    .formatted(role, identifier, password))
            .exchange();
    fixture.sync();
    return result;
  }

  private MvcTestResult getSession(String token) {
    MvcTestResult result =
        mvc.get().uri("/api/auth/session").cookie(new Cookie(SESSION_COOKIE, token)).exchange();
    fixture.sync();
    return result;
  }

  /** The token inside the session cookie a response sets. */
  private static String sessionToken(MvcTestResult result) {
    assertThat(result.getResponse().getStatus()).isBetween(200, 201);
    return result.getResponse().getHeaders("Set-Cookie").stream()
        .filter(cookie -> cookie.startsWith(SESSION_COOKIE + "="))
        .map(cookie -> cookie.substring(SESSION_COOKIE.length() + 1, cookie.indexOf(';')))
        .findFirst()
        .orElseThrow();
  }
}
