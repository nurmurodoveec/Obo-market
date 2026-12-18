package uz.obo.platform.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;

import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.testing.IdentityFixture;
import uz.obo.platform.testing.MovableClock;

/** A customer's profile as the administrator reads and corrects it, end to end on PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(MovableClock.Configuration.class)
class CustomerProfileApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String ADMIN_TOKEN = IdentityFixture.SESSION_TOKEN;
  private static final String CUSTOMER_TOKEN = "k".repeat(43);
  private static final String PHONE = "+998901234567";
  private static final String INVALID = "The customer profile request is invalid";
  private static final String NOT_FOUND = "The customer profile was not found";
  private static final String STALE = "The customer profile changed; refresh before saving";
  private static final String REVIEW = "\"reason\":\"Mijoz so‘radi\",\"confirmed\":true";

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired MovableClock clock;

  IdentityFixture identity;
  UUID admin;
  UUID account;
  UUID customer;

  @BeforeEach
  void anAdministratorAndASignedInCustomer() {
    identity = new IdentityFixture(jdbc, entityManager);
    admin = identity.admin("owner");
    identity.liveSession(admin);
    account = identity.customer(PHONE, "Aziz Karimov");
    customer = identity.customerId(account);
    identity.session(account, CUSTOMER_TOKEN, Duration.ofHours(1), Duration.ofMinutes(5));
  }

  @AfterEach
  void putTheClockBack() {
    clock.reset();
  }

  @Nested
  class Reading {

    @Test
    void givesTheNameThePhoneNumberAndTheVersion() {
      MvcTestResult result = read(customer);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(result)
          .bodyJson()
          .isStrictlyEqualTo(
              """
              {"item":{"customerId":"%s","userId":"%s","displayName":"Aziz Karimov",
               "phone":"+998901234567","version":1}}
              """
                  .formatted(customer, account));
    }

    /** The address names the profile; the account's id is another thing and finds nothing. */
    @Test
    void findsNothingByAnAccountsIdOrAnIdNobodyHas() {
      assertError(read(account), 404, "NOT_FOUND", NOT_FOUND);
      assertError(read(UUID.randomUUID()), 404, "NOT_FOUND", NOT_FOUND);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "/api/admin/customers/not-an-id/profile",
          "/api/admin/customers/3d8c88ecd78146d59f2bbf171ea1a14e/profile",
          "/api/admin/customers/%s/profile?include=orders",
          "/api/admin/customers/%s/profile?",
        })
    void refusesAnAddressThatIsNotExactlyOneProfiles(String address) {
      MvcTestResult result = get(address.formatted(customer), ADMIN_TOKEN);

      if (address.endsWith("?")) {
        // An empty query string is no query at all.
        assertThat(result).hasStatusOk();
      } else {
        assertError(result, 400, "INVALID_REQUEST", INVALID);
      }
    }

    @Test
    void writesNothing() {
      String before = everything();

      assertThat(read(customer)).hasStatusOk();

      assertThat(everything()).isEqualTo(before);
    }
  }

  @Nested
  class Changing {

    @Test
    void aNewNameKeepsTheCustomerSignedIn() {
      clock.advance(Duration.ofMinutes(3));
      MvcTestResult result = change(customer, body(1, "  Aziz Karimov do‘koni\u00a0", PHONE));

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(result)
          .bodyJson()
          .isStrictlyEqualTo(
              """
              {"item":{"customerId":"%s","userId":"%s","displayName":"Aziz Karimov do‘koni",
               "phone":"+998901234567","version":2}}
              """
                  .formatted(customer, account));
      assertThat(stored()).isEqualTo("Aziz Karimov do‘koni|2|+998901234567|1");
      assertThat(get("/api/auth/session", CUSTOMER_TOKEN)).hasStatusOk();
      assertThat(audit())
          .containsExactly(
              Map.of(
                  "actor_id", admin,
                  "actor_role", "ADMIN",
                  "action", "CUSTOMER_PROFILE_UPDATED",
                  "entity_type", "Customer",
                  "entity_id", customer.toString(),
                  "reason", "Mijoz so‘radi",
                  "before",
                      "{\"phone\": \"+998901234567\", \"version\": 1, \"displayName\": \"Aziz Karimov\"}",
                  "after",
                      "{\"phone\": \"+998901234567\", \"version\": 2, \"displayName\": \"Aziz Karimov do‘koni\","
                          + " \"phoneChanged\": false, \"sessionsRevoked\": false}",
                  "by_the_applications_clock", true));
    }

    @Test
    void aNewPhoneNumberSignsTheCustomerOutAndIsWhatTheySignInWithFromThenOn() {
      clock.advance(Duration.ofMinutes(3));
      MvcTestResult result = change(customer, body(1, "Aziz Karimov", "93 555-00-11"));

      assertThat(result).bodyJson().extractingPath("$.item.phone").isEqualTo("+998935550011");
      assertThat(result).bodyJson().extractingPath("$.item.version").isEqualTo(2);
      assertThat(stored()).isEqualTo("Aziz Karimov|2|+998935550011|2");
      // The account's own "changed at" follows the application's clock, as its other changes do.
      assertThat(
              jdbc.sql("SELECT updated_at FROM users WHERE id = ?")
                  .param(account)
                  .query(java.sql.Timestamp.class)
                  .single()
                  .toInstant())
          .isAfter(Instant.now().plus(Duration.ofMinutes(2)));
      assertError(
          get("/api/auth/session", CUSTOMER_TOKEN),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
      assertThat(signIn("+998935550011")).hasStatusOk();
      assertThat(signIn(PHONE)).hasStatus(401);
      assertThat(audit().getFirst().get("after"))
          .isEqualTo(
              "{\"phone\": \"+998935550011\", \"version\": 2, \"displayName\": \"Aziz Karimov\","
                  + " \"phoneChanged\": true, \"sessionsRevoked\": true}");
      // The administrator who made the change stays signed in.
      assertThat(read(customer)).hasStatusOk();
    }

    @Test
    void bothCanChangeAtOnceAndEachChangeIsOneVersion() {
      assertThat(change(customer, body(1, "Baraka savdo", "+998 (93) 555.00.11"))).hasStatusOk();
      assertThat(change(customer, body(2, "Baraka", "998935550011"))).hasStatusOk();

      assertThat(stored()).isEqualTo("Baraka|3|+998935550011|2");
      assertThat(audit()).hasSize(2);
    }

    @Test
    void refusesAChangeMadeToAVersionThatIsNoLongerTheProfiles() {
      assertThat(change(customer, body(1, "Baraka savdo", PHONE))).hasStatusOk();
      String before = everything();

      assertError(change(customer, body(1, "Aziz", PHONE)), 409, "CUSTOMER_PROFILE_STALE", STALE);
      assertError(change(customer, body(3, "Aziz", PHONE)), 409, "CUSTOMER_PROFILE_STALE", STALE);

      assertThat(everything()).isEqualTo(before);
    }

    @Test
    void refusesAChangeThatChangesNothingHoweverThePhoneNumberIsWritten() {
      String before = everything();

      assertError(
          change(customer, body(1, " Aziz Karimov ", "(90) 123-45-67")),
          409,
          "CUSTOMER_PROFILE_UNCHANGED",
          "There are no customer profile changes to save");

      assertThat(everything()).isEqualTo(before);
    }

    /**
     * The database refuses the statement, which ends this test's own transaction too: what is left
     * stored afterwards is shown on the packaged application, over real HTTP.
     */
    @Test
    void refusesAPhoneNumberAnotherAccountHas() {
      identity.customer("+998935550011", "Baraka savdo");

      assertError(
          change(customer, body(1, "Aziz Karimov", "+998935550011")),
          409,
          "ACCOUNT_CONFLICT",
          "The phone number is already assigned to an account");
    }

    @Test
    void refusesAnyChangeOnceAVersionCannotGoUp() {
      UUID worn =
          identity.customerId(identity.customer("+998935550011", "Eski mijoz", 2147483647, 1));
      UUID manyPhones =
          identity.customerId(identity.customer("+998935550022", "Ko‘p raqamli", 5, 2147483647));
      String before = everything();

      assertError(
          change(worn, body(2147483647, "Yangi nom", "+998935550011")),
          409,
          "CUSTOMER_PROFILE_LIMIT",
          "The customer profile needs an operator review");
      assertError(
          change(manyPhones, body(5, "Ko‘p raqamli", "+998935550033")),
          409,
          "CUSTOMER_CREDENTIAL_LIMIT",
          "The customer credentials need an operator review");
      assertThat(everything()).isEqualTo(before);

      // A new name is no new credential.
      assertThat(change(manyPhones, body(5, "Bir raqamli", "+998935550022"))).hasStatusOk();
    }

    @Test
    void findsNothingByAnAccountsIdOrAnIdNobodyHas() {
      assertError(change(account, body(1, "Baraka", PHONE)), 404, "NOT_FOUND", NOT_FOUND);
      assertError(change(UUID.randomUUID(), body(1, "Baraka", PHONE)), 404, "NOT_FOUND", NOT_FOUND);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "12345",
          "+998 90 123 45 6",
          "+7 900 123 45 67",
          "telefon",
          "+998901234567x",
          "++998901234567",
        })
    void refusesWhatIsNotAPhoneNumberOfUzbekistan(String typed) {
      assertError(
          change(customer, body(1, "Aziz Karimov", typed)),
          400,
          "INVALID_PHONE",
          "Invalid domain input");
      assertThat(stored()).isEqualTo("Aziz Karimov|1|+998901234567|1");
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          // a field missing, one too many, of another type
          "{\"displayName\":\"A\",\"phone\":\"901234567\",\"reason\":\"r\",\"confirmed\":true}",
          "{\"expectedVersion\":1,\"phone\":\"901234567\",\"reason\":\"r\",\"confirmed\":true}",
          "{\"expectedVersion\":1,\"displayName\":\"A\",\"reason\":\"r\",\"confirmed\":true}",
          "{\"expectedVersion\":1,\"displayName\":\"A\",\"phone\":\"901234567\",\"confirmed\":true}",
          "{\"expectedVersion\":1,\"displayName\":\"A\",\"phone\":\"901234567\",\"reason\":\"r\"}",
          "{\"expectedVersion\":1,\"displayName\":\"A\",\"phone\":\"901234567\",\"reason\":\"r\","
              + "\"confirmed\":true,\"wholesaleApproved\":true}",
          "{\"expectedVersion\":\"1\",\"displayName\":\"A\",\"phone\":\"901234567\",\"reason\":\"r\","
              + "\"confirmed\":true}",
          "{\"expectedVersion\":1,\"displayName\":7,\"phone\":\"901234567\",\"reason\":\"r\","
              + "\"confirmed\":true}",
          "{\"expectedVersion\":1,\"displayName\":\"A\",\"phone\":901234567,\"reason\":\"r\","
              + "\"confirmed\":true}",
          "{\"expectedVersion\":1,\"displayName\":\"A\",\"phone\":\"901234567\",\"reason\":null,"
              + "\"confirmed\":true}",
          // not confirmed
          "{\"expectedVersion\":1,\"displayName\":\"A\",\"phone\":\"901234567\",\"reason\":\"r\","
              + "\"confirmed\":false}",
          "{\"expectedVersion\":1,\"displayName\":\"A\",\"phone\":\"901234567\",\"reason\":\"r\","
              + "\"confirmed\":\"true\"}",
          // a version that is none
          "{\"expectedVersion\":0,\"displayName\":\"A\",\"phone\":\"901234567\",\"reason\":\"r\","
              + "\"confirmed\":true}",
          "{\"expectedVersion\":1.5,\"displayName\":\"A\",\"phone\":\"901234567\",\"reason\":\"r\","
              + "\"confirmed\":true}",
          "{\"expectedVersion\":2147483648,\"displayName\":\"A\",\"phone\":\"901234567\","
              + "\"reason\":\"r\",\"confirmed\":true}",
          // nothing but space, or a control character inside
          "{\"expectedVersion\":1,\"displayName\":\"  \",\"phone\":\"901234567\",\"reason\":\"r\","
              + "\"confirmed\":true}",
          "{\"expectedVersion\":1,\"displayName\":\"A\",\"phone\":\" \",\"reason\":\"r\","
              + "\"confirmed\":true}",
          "{\"expectedVersion\":1,\"displayName\":\"A\",\"phone\":\"901234567\",\"reason\":\"\\u00a0\","
              + "\"confirmed\":true}",
          "{\"expectedVersion\":1,\"displayName\":\"A\\u0007B\",\"phone\":\"901234567\","
              + "\"reason\":\"r\",\"confirmed\":true}",
          "{\"expectedVersion\":1,\"displayName\":\"A\",\"phone\":\"90\\t1234567\",\"reason\":\"r\","
              + "\"confirmed\":true}",
          "{\"expectedVersion\":1,\"displayName\":\"A\",\"phone\":\"901234567\","
              + "\"reason\":\"bir\\nikki\",\"confirmed\":true}",
          // a control character the running system does not count as space around the text
          "{\"expectedVersion\":1,\"displayName\":\"A\\u001f\",\"phone\":\"901234567\","
              + "\"reason\":\"r\",\"confirmed\":true}",
        })
    void refusesABodyThatIsNotExactlyTheChange(String body) {
      assertError(change(customer, body), 400, "INVALID_REQUEST", INVALID);
      assertThat(stored()).isEqualTo("Aziz Karimov|1|+998901234567|1");
    }

    /**
     * As everywhere in this API, a body that is no JSON object is refused before the handler sees
     * it, in the general words; the running system words this refusal like the others here.
     */
    @ParameterizedTest
    @ValueSource(strings = {"[]", "null", "\"text\"", "{"})
    void refusesABodyThatIsNoObjectInTheGeneralWords(String body) {
      assertError(change(customer, body), 400, "INVALID_REQUEST", "The request is invalid");
      assertThat(stored()).isEqualTo("Aziz Karimov|1|+998901234567|1");
    }

    @Test
    void measuresTheNameThePhoneNumberAndTheReasonWithoutTheSpaceAroundThem() {
      String longestName = "N".repeat(160);
      String longestReason = "s".repeat(2000);
      // Sixty-four characters that read as one number: its digits with space between them.
      String longestPhone = "93" + " ".repeat(55) + "5550011";

      assertThat(
              change(
                  customer,
                  "{\"expectedVersion\":1,\"displayName\":\" %s \",\"phone\":\" %s \",\"reason\":\" %s \","
                          .formatted(longestName, longestPhone, longestReason)
                      + "\"confirmed\":true}"))
          .hasStatusOk();
      assertThat(stored()).isEqualTo(longestName + "|2|+998935550011|2");
      assertThat(audit().getFirst().get("reason")).isEqualTo(longestReason);

      assertError(
          change(customer, body(2, longestName + "N", "93 555 00 11")),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertError(
          change(
              customer,
              "{\"expectedVersion\":2,\"displayName\":\"A\",\"phone\":\"93 555 00 11\",\"reason\":\"%s\","
                      .formatted(longestReason + "s")
                  + "\"confirmed\":true}"),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertError(change(customer, body(2, "A", "9".repeat(65))), 400, "INVALID_REQUEST", INVALID);
      // Sixty-four characters are read, and then are no phone number.
      assertError(
          change(customer, body(2, "A", "9".repeat(64))),
          400,
          "INVALID_PHONE",
          "Invalid domain input");
    }

    @Test
    void refusesAnAddressThatIsNotExactlyOneProfiles() {
      assertError(
          change(mvc.patch().uri("/api/admin/customers/not-an-id/profile"), body(1, "A", PHONE)),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertError(
          change(
              mvc.patch().uri("/api/admin/customers/" + customer + "/profile?dryRun=true"),
              body(1, "A", PHONE)),
          400,
          "INVALID_REQUEST",
          INVALID);
    }

    @Test
    void refusesABodyOverEightKibibytesBeforeReadingIt() {
      String body = body(1, "A", PHONE).replace("Mijoz so‘radi", "s".repeat(8 * 1024));

      assertError(
          change(customer, body), 413, "REQUEST_TOO_LARGE", "The request exceeds the allowed size");
    }
  }

  @Nested
  class OnlyTheAdministrator {

    @Test
    void aGuestIsAskedToSignIn() {
      assertError(
          mvc.get().uri(address(customer)).exchange(),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
    }

    @Test
    void aCustomerCannotReadOrChangeEvenTheirOwnProfileHere() {
      assertError(get(address(customer), CUSTOMER_TOKEN), 403, "FORBIDDEN", "Access is forbidden");
      assertError(
          send(mvc.patch().uri(address(customer)), CUSTOMER_TOKEN, body(1, "Men", PHONE)),
          403,
          "FORBIDDEN",
          "Access is forbidden");
      assertThat(stored()).isEqualTo("Aziz Karimov|1|+998901234567|1");
    }

    @Test
    void anEmployeeCannotEither() {
      UUID employee = identity.employee("dilnoza.kassa", "Dilnoza");
      identity.session(employee, "e".repeat(43), Duration.ofHours(1), Duration.ofMinutes(5));

      assertError(get(address(customer), "e".repeat(43)), 403, "FORBIDDEN", "Access is forbidden");
      assertError(
          send(mvc.patch().uri(address(customer)), "e".repeat(43), body(1, "Men", PHONE)),
          403,
          "FORBIDDEN",
          "Access is forbidden");
    }

    @Test
    void aChangeNeedsTheOriginAndTheCsrfToken() {
      MvcTestResult withoutToken =
          mvc.patch()
              .uri(address(customer))
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_JSON)
              .cookie(new Cookie(SESSION_COOKIE, ADMIN_TOKEN))
              .content(body(1, "Baraka", PHONE))
              .exchange();
      MvcTestResult fromElsewhere =
          mvc.patch()
              .uri(address(customer))
              .header("Origin", "https://elsewhere.test")
              .contentType(MediaType.APPLICATION_JSON)
              .cookie(new Cookie(SESSION_COOKIE, ADMIN_TOKEN))
              .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
              .content(body(1, "Baraka", PHONE))
              .exchange();
      identity.sync();

      assertThat(withoutToken).hasStatus(403);
      assertThat(withoutToken).bodyJson().extractingPath("$.error.code").isEqualTo("CSRF_INVALID");
      assertThat(fromElsewhere).hasStatus(403);
      assertThat(fromElsewhere)
          .bodyJson()
          .extractingPath("$.error.code")
          .isEqualTo("ORIGIN_INVALID");
      assertThat(stored()).isEqualTo("Aziz Karimov|1|+998901234567|1");
    }
  }

  private static String address(UUID customerId) {
    return "/api/admin/customers/" + customerId + "/profile";
  }

  private static String body(int expectedVersion, String displayName, String phone) {
    return "{\"expectedVersion\":%d,\"displayName\":\"%s\",\"phone\":\"%s\",%s}"
        .formatted(expectedVersion, displayName, phone, REVIEW);
  }

  private MvcTestResult read(UUID customerId) {
    return get(address(customerId), ADMIN_TOKEN);
  }

  private MvcTestResult get(String address, String token) {
    MvcTestResult result =
        mvc.get().uri(address).cookie(new Cookie(SESSION_COOKIE, token)).exchange();
    identity.sync();
    return result;
  }

  private MvcTestResult change(UUID customerId, String body) {
    return change(mvc.patch().uri(address(customerId)), body);
  }

  /** A change the administrator makes, with everything the gate asks for. */
  private MvcTestResult change(MockMvcTester.MockMvcRequestBuilder request, String body) {
    return send(request, ADMIN_TOKEN, body);
  }

  private MvcTestResult send(
      MockMvcTester.MockMvcRequestBuilder request, String token, String body) {
    MvcTestResult result =
        request
            .header("Origin", ORIGIN)
            .contentType(MediaType.APPLICATION_JSON)
            .cookie(new Cookie(SESSION_COOKIE, token))
            .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
            .content(body)
            .exchange();
    identity.sync();
    return result;
  }

  private MvcTestResult signIn(String phone) {
    MvcTestResult result =
        mvc.post()
            .uri("/api/auth/login")
            .header("Origin", ORIGIN)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"role\":\"CUSTOMER\",\"identifier\":\"%s\",\"password\":\"%s\"}"
                    .formatted(phone, IdentityFixture.PASSWORD))
            .exchange();
    identity.sync();
    return result;
  }

  /** The customer's name, profile version, phone number and credential version, as stored. */
  private String stored() {
    return jdbc.sql(
            """
            SELECT c.display_name || '|' || c.profile_version || '|' || u.phone || '|'
                || u.credential_version
            FROM customers c JOIN users u ON u.id = c.user_id WHERE c.id = ?
            """)
        .param(customer)
        .query(String.class)
        .single();
  }

  /** The audit lines about the customer's profile, oldest first. */
  private List<Map<String, Object>> audit() {
    return jdbc.sql(
            """
            SELECT actor_id, actor_role::text AS actor_role, action, entity_type, entity_id, reason,
                before::text AS before, after::text AS after,
                created_at > now() + interval '2 minutes' AS by_the_applications_clock
            FROM audit_log WHERE action = 'CUSTOMER_PROFILE_UPDATED' ORDER BY after ->> 'version'
            """)
        .query()
        .listOfRows();
  }

  /** Everything a change may touch, as one text: to show that nothing of it changed. */
  private String everything() {
    return jdbc.sql(
            """
            SELECT coalesce((SELECT string_agg(c.id || c.display_name || c.profile_version, ','
                                 ORDER BY c.id) FROM customers c), '')
                || '/' || (SELECT string_agg(u.id || coalesce(u.phone, '') || u.credential_version
                                 || u.updated_at, ',' ORDER BY u.id) FROM users u)
                || '/' || (SELECT count(*) FROM audit_log WHERE action = 'CUSTOMER_PROFILE_UPDATED')
                || '/' || (SELECT count(*) FROM auth_sessions WHERE revoked_at IS NOT NULL)
            """)
        .query(String.class)
        .single();
  }
}
