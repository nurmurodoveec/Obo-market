package uz.obo.platform.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;
import static uz.obo.platform.testing.ApiResults.body;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.identity.application.AccountAdminService;
import uz.obo.platform.identity.application.AuthService;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.TemporaryAccess;
import uz.obo.platform.identity.domain.Role;
import uz.obo.platform.testing.IdentityFixture;

/** The administrator managing customer and employee accounts, end to end against PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AdminAccountsApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String ACCOUNTS = "/api/admin/accounts";
  private static final String OTHER_TOKEN = "t".repeat(43);

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;

  IdentityFixture fixture;
  UUID admin;

  @BeforeEach
  void signInTheAdministrator() {
    fixture = new IdentityFixture(jdbc, entityManager);
    admin = fixture.admin("owner");
    fixture.liveSession(admin);
  }

  @Nested
  class Listing {

    @Test
    void showsCustomersAndEmployeesNewestFirstAndNeverTheAdministrator() {
      UUID oldest = customerSince("2026-11-01T10:00:00Z", "+998901111111");
      UUID newest = customerSince("2026-11-03T10:00:00Z", "+998903333333");
      UUID between = customerSince("2026-11-02T10:00:00Z", "+998902222222");

      MvcTestResult result = list("");

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      assertThat(ids(result))
          .containsExactly(newest.toString(), between.toString(), oldest.toString());
      assertThat(result)
          .bodyJson()
          .extractingPath("$.pagination")
          .isEqualTo(Map.of("page", 1, "limit", 24, "total", 3, "totalPages", 1));
    }

    @Test
    void showsAnAccountWithoutItsSecrets() {
      UUID customer = fixture.customer("+998901111111", "Aziz Karimov");
      fixture.approveWholesale(customer);

      MvcTestResult result = list("");

      Map<String, Object> shown = JsonPath.read(body(result), "$.items[0]");
      assertThat(shown)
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
          .containsEntry("login", null)
          .containsEntry("phone", "+998901111111")
          .containsEntry("enabled", true)
          .containsEntry("mustChangePassword", false)
          .containsEntry("employeeId", null)
          .containsEntry("customerId", fixture.customerId(customer).toString())
          .containsEntry("displayName", "Aziz Karimov")
          .containsEntry("wholesaleApproved", true);
      assertThat(body(result)).doesNotContain("argon2");
    }

    @Test
    void narrowsToOneRole() {
      UUID customer = fixture.customer("+998901111111", "Aziz Karimov");
      UUID employee = fixture.employee("dilnoza.kassa", "Dilnoza");

      assertThat(ids(list("?role=CUSTOMER"))).containsExactly(customer.toString());
      assertThat(ids(list("?role=EMPLOYEE"))).containsExactly(employee.toString());
    }

    @Test
    void tellsRetailCustomersFromWholesaleOnesAndFromThoseWhoOweMoney() {
      UUID retail = fixture.customer("+998901111111", "Chakana");
      UUID wholesale = fixture.customer("+998902222222", "Ulgurji");
      UUID debtor = fixture.customer("+998903333333", "Qarzdor");
      UUID settled = fixture.customer("+998904444444", "Qarzini uzgan");
      List.of(wholesale, debtor, settled).forEach(fixture::approveWholesale);
      ledger(debtor, "OPENING", 250_000);
      ledger(debtor, "ADJUSTMENT", -50_000);
      ledger(settled, "OPENING", 90_000);
      ledger(settled, "ADJUSTMENT", -90_000);

      assertThat(ids(list("?role=CUSTOMER&customerType=RETAIL")))
          .containsExactly(retail.toString());
      assertThat(ids(list("?role=CUSTOMER&customerType=PERMANENT")))
          .containsExactlyInAnyOrder(wholesale.toString(), debtor.toString(), settled.toString());
      assertThat(ids(list("?role=CUSTOMER&customerType=DEBT"))).containsExactly(debtor.toString());
    }

    @Test
    void sortsByNameWithinOneRole() {
      UUID zafar = fixture.customer("+998901111111", "Zafar");
      UUID aziz = fixture.customer("+998902222222", "Aziz");
      UUID madina = fixture.customer("+998903333333", "Madina");
      fixture.employee("bobur.ombor", "Bobur");

      assertThat(ids(list("?role=CUSTOMER&sort=NAME")))
          .containsExactly(aziz.toString(), madina.toString(), zafar.toString());
      assertThat(ids(list("?role=CUSTOMER&sort=NEWEST")))
          .containsExactlyInAnyOrder(aziz.toString(), madina.toString(), zafar.toString());
    }

    @Test
    void findsByPartOfANameALoginOrAPhoneNumberHoweverItIsWritten() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");
      UUID employee = fixture.employee("dilnoza.kassa", "Dilnoza Yusupova");

      assertThat(ids(list("?query=karim"))).containsExactly(customer.toString());
      assertThat(ids(list("?query=YUSUP"))).containsExactly(employee.toString());
      assertThat(ids(list("?query=Noza.Kas"))).containsExactly(employee.toString());
      assertThat(ids(list("?query=%2B99890123"))).containsExactly(customer.toString());
      assertThat(ids(list("?query=(90)+123-45"))).containsExactly(customer.toString());
      assertThat(ids(list("?query=++karim++"))).containsExactly(customer.toString());
      assertThat(ids(list("?query=nobody"))).isEmpty();
      assertThat(ids(list("?query="))).hasSize(2);
    }

    @Test
    void findsByTheIdOfAnAccountOrOfACustomerProfile() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");
      fixture.employee("dilnoza.kassa", "Dilnoza");

      assertThat(ids(list("?query=" + customer))).containsExactly(customer.toString());
      assertThat(ids(list("?query=" + fixture.customerId(customer).toString().toUpperCase())))
          .containsExactly(customer.toString());
      assertThat(ids(list("?query=" + UUID.randomUUID()))).isEmpty();
    }

    @Test
    void takesSearchTextLiterally() {
      UUID percent = fixture.customer("+998901111111", "100% shirin");
      UUID underscore = fixture.customer("+998902222222", "obo_market");
      fixture.customer("+998903333333", "Oddiy do‘kon");

      assertThat(ids(list("?query=0%25+sh"))).containsExactly(percent.toString());
      assertThat(ids(list("?query=o_m"))).containsExactly(underscore.toString());
      assertThat(ids(list("?query=%25"))).containsExactly(percent.toString());
      assertThat(ids(list("?query=%5C"))).isEmpty();
    }

    @Test
    void pagesThroughTheList() {
      fixture.customer("+998901111111", "Aziz");
      fixture.customer("+998902222222", "Bobur");
      fixture.customer("+998903333333", "Madina");

      MvcTestResult second = list("?role=CUSTOMER&sort=NAME&limit=2&page=2");

      List<String> names = JsonPath.read(body(second), "$.items[*].displayName");
      assertThat(names).containsExactly("Madina");
      assertThat(second)
          .bodyJson()
          .extractingPath("$.pagination")
          .isEqualTo(Map.of("page", 2, "limit", 2, "total", 3, "totalPages", 2));
      assertThat(ids(list("?page=9"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "?role=ADMIN",
          "?role=customer",
          "?customerType=RETAIL",
          "?role=EMPLOYEE&customerType=RETAIL",
          "?role=CUSTOMER&customerType=VIP",
          "?sort=NAME",
          "?role=CUSTOMER&sort=OLDEST",
          "?limit=101",
          "?limit=0",
          "?page=0",
          "?page=1&page=2",
          "?query=aziz&query=dilnoza",
          "?search=aziz",
          "?query=a%00b",
          "?query=a%0Ab"
        })
    void refusesAQuestionItDoesNotUnderstand(String query) {
      assertError(list(query), 400, "INVALID_REQUEST", "The request is invalid");
    }

    @Test
    void refusesSearchTextLongerThanAHundredCharacters() {
      assertThat(list("?query=" + "a".repeat(100))).hasStatusOk();
      assertError(
          list("?query=" + "a".repeat(101)), 400, "INVALID_REQUEST", "The request is invalid");
    }

    /**
     * @param query a query string as a browser would send it, percent-encoded
     */
    private MvcTestResult list(String query) {
      MockMvcTester.MockMvcRequestBuilder request = asAdministrator(mvc.get().uri(ACCOUNTS));
      if (!query.isEmpty()) {
        for (String pair : query.substring(1).split("&")) {
          String[] nameAndValue = pair.split("=", 2);
          request.param(
              nameAndValue[0], URLDecoder.decode(nameAndValue[1], StandardCharsets.UTF_8));
        }
      }
      return request.exchange();
    }

    /** A customer whose account was created at a known moment. */
    private UUID customerSince(String instant, String phone) {
      UUID user = UUID.randomUUID();
      jdbc.sql(
              """
              INSERT INTO users (id, role, phone, password_hash, enabled, must_change_password,
                  created_at)
              VALUES (?, 'CUSTOMER', ?, ?, true, false, ?)
              """)
          .params(
              user, phone, IdentityFixture.PASSWORD_HASH, Timestamp.from(Instant.parse(instant)))
          .update();
      jdbc.sql("INSERT INTO customers (user_id, display_name) VALUES (?, 'Mijoz')")
          .param(user)
          .update();
      return user;
    }

    /** One entry in a customer's ledger, the way the system being replaced writes them. */
    private void ledger(UUID customer, String kind, long amountUzs) {
      jdbc.sql(
              """
              INSERT INTO customer_ledger (operation_id, customer_id, kind, amount_uzs, actor_id,
                  reason)
              VALUES (gen_random_uuid(), ?, CAST(? AS "LedgerKind"), ?, ?, 'Sinov yozuvi')
              """)
          .params(fixture.customerId(customer), kind, amountUzs, admin)
          .update();
    }
  }

  @Nested
  class Creating {

    @Test
    void createsAnEmployeeWhoSignsInWithATemporaryPassword() {
      MvcTestResult result =
          create(
              "{\"role\":\"EMPLOYEE\",\"displayName\":\"  Dilnoza  \",\"login\":\" Dilnoza.Kassa \"}");
      fixture.verifyIntegrity();

      assertThat(result).hasStatus(201).hasHeader("Cache-Control", "no-store");
      Map<String, Object> account = JsonPath.read(body(result), "$.account");
      String temporaryPassword = JsonPath.read(body(result), "$.temporaryPassword");
      assertThat(account)
          .containsEntry("role", "EMPLOYEE")
          .containsEntry("login", "dilnoza.kassa")
          .containsEntry("phone", null)
          .containsEntry("displayName", "Dilnoza")
          .containsEntry("enabled", true)
          .containsEntry("mustChangePassword", true)
          .containsEntry("customerId", null)
          .containsEntry("wholesaleApproved", false);
      assertThat(account.get("employeeId")).isNotNull();
      assertThat(temporaryPassword).matches("[A-Za-z0-9_-]{43}");
      assertThat(passwordHashOf(account))
          .startsWith("$argon2id$")
          .doesNotContain(temporaryPassword);

      MvcTestResult signedIn = signIn("EMPLOYEE", "dilnoza.kassa", temporaryPassword);
      assertThat(signedIn).hasStatusOk();
      assertThat(signedIn).bodyJson().extractingPath("$.user.mustChangePassword").isEqualTo(true);
    }

    @Test
    void createsACustomerWhoIsTrustedWithWholesalePricesFromTheStart() {
      MvcTestResult result =
          create(
              "{\"role\":\"CUSTOMER\",\"displayName\":\"Aziz Karimov\",\"phone\":\"90 123-45-67\"}");
      fixture.verifyIntegrity();

      assertThat(result).hasStatus(201);
      Map<String, Object> account = JsonPath.read(body(result), "$.account");
      assertThat(account)
          .containsEntry("role", "CUSTOMER")
          .containsEntry("login", null)
          .containsEntry("phone", "+998901234567")
          .containsEntry("displayName", "Aziz Karimov")
          .containsEntry("mustChangePassword", true)
          .containsEntry("employeeId", null)
          .containsEntry("wholesaleApproved", true);
      assertThat(account.get("customerId")).isNotNull();
      assertThat(
              signIn(
                  "CUSTOMER", "+998901234567", JsonPath.read(body(result), "$.temporaryPassword")))
          .hasStatusOk();
    }

    @Test
    void writesWhoCreatedTheAccountIntoTheAuditLog() {
      MvcTestResult result =
          create("{\"role\":\"EMPLOYEE\",\"displayName\":\"Dilnoza\",\"login\":\"dilnoza.kassa\"}");

      String created = JsonPath.read(body(result), "$.account.id");
      assertThat(audit(created))
          .containsExactly(
              Map.of(
                  "actor_id", admin,
                  "actor_role", "ADMIN",
                  "action", "AUTH_ACCOUNT_CREATED",
                  "entity_type", "USER",
                  "after",
                      "{\"role\": \"EMPLOYEE\", \"enabled\": true, \"mustChangePassword\": true}"));
    }

    @Test
    void refusesANameThatAlreadyHasAnAccount() {
      fixture.employee("dilnoza.kassa", "Dilnoza");
      fixture.customer("+998901234567", "Aziz Karimov");

      assertError(
          create("{\"role\":\"EMPLOYEE\",\"displayName\":\"Boshqa\",\"login\":\"DILNOZA.kassa\"}"),
          409,
          "ACCOUNT_CONFLICT",
          "An account with that identity already exists");
      assertError(
          create("{\"role\":\"CUSTOMER\",\"displayName\":\"Boshqa\",\"phone\":\"998901234567\"}"),
          409,
          "ACCOUNT_CONFLICT",
          "An account with that identity already exists");
      assertError(
          create("{\"role\":\"EMPLOYEE\",\"displayName\":\"Boshqa\",\"login\":\"owner\"}"),
          409,
          "ACCOUNT_CONFLICT",
          "An account with that identity already exists");
      assertThat(accountCount()).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "{}",
          "[]",
          "{\"role\":\"ADMIN\",\"displayName\":\"Ikkinchi\",\"login\":\"second.owner\"}",
          "{\"role\":\"employee\",\"displayName\":\"Dilnoza\",\"login\":\"dilnoza.kassa\"}",
          "{\"role\":\"EMPLOYEE\",\"displayName\":\"Dilnoza\"}",
          "{\"role\":\"EMPLOYEE\",\"displayName\":\"Dilnoza\",\"phone\":\"901234567\"}",
          "{\"role\":\"CUSTOMER\",\"displayName\":\"Aziz\",\"login\":\"aziz.karimov\"}",
          "{\"role\":\"EMPLOYEE\",\"displayName\":\"Dilnoza\",\"login\":\"dilnoza\",\"phone\":\"901234567\"}",
          "{\"role\":\"EMPLOYEE\",\"displayName\":\"Dilnoza\",\"login\":\"dilnoza\",\"enabled\":false}",
          "{\"role\":\"EMPLOYEE\",\"displayName\":\"   \",\"login\":\"dilnoza.kassa\"}",
          "{\"role\":\"EMPLOYEE\",\"displayName\":\"Dilnoza\",\"login\":\"di\"}",
          "{\"role\":\"EMPLOYEE\",\"displayName\":\"Dilnoza\",\"login\":\"dilnoza kassa\"}",
          "{\"role\":\"EMPLOYEE\",\"displayName\":\"Dilnoza\",\"login\":\".dilnoza\"}",
          "{\"role\":\"EMPLOYEE\",\"displayName\":\"Dilnoza\",\"login\":12345}",
          "{\"role\":\"EMPLOYEE\",\"displayName\":null,\"login\":\"dilnoza.kassa\"}",
          "{\"role\":\"CUSTOMER\",\"displayName\":\"Aziz\",\"phone\":\"12345\"}",
          "{\"role\":\"CUSTOMER\",\"displayName\":\"Aziz\",\"phone\":\"+7 901 234 56 78\"}",
          "{\"role\":\"CUSTOMER\",\"displayName\":\"Aziz\",\"phone\":901234567}"
        })
    void refusesAnAccountItCannotCreate(String request) {
      assertError(create(request), 400, "INVALID_REQUEST", "The request is invalid");
      assertThat(accountCount()).isEqualTo(1);
    }

    @Test
    void acceptsANameOfUpToAHundredAndSixtyCharacters() {
      String name = "A".repeat(160);

      assertThat(
              create(
                  "{\"role\":\"EMPLOYEE\",\"displayName\":\"%s\",\"login\":\"long.name\"}"
                      .formatted(name)))
          .hasStatus(201);
      assertError(
          create(
              "{\"role\":\"EMPLOYEE\",\"displayName\":\"%sA\",\"login\":\"longer.name\"}"
                  .formatted(name)),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
    }

    @Test
    void handsOutADifferentPasswordEveryTime() {
      String first =
          JsonPath.read(
              body(create("{\"role\":\"EMPLOYEE\",\"displayName\":\"A\",\"login\":\"first\"}")),
              "$.temporaryPassword");
      String second =
          JsonPath.read(
              body(create("{\"role\":\"EMPLOYEE\",\"displayName\":\"B\",\"login\":\"second\"}")),
              "$.temporaryPassword");

      assertThat(first).isNotEqualTo(second);
    }

    private MvcTestResult create(String request) {
      MvcTestResult result = asAdministrator(mvc.post().uri(ACCOUNTS)).content(request).exchange();
      fixture.sync();
      return result;
    }

    private String passwordHashOf(Map<String, Object> account) {
      return jdbc.sql("SELECT password_hash FROM users WHERE id = CAST(? AS uuid)")
          .param(account.get("id"))
          .query(String.class)
          .single();
    }
  }

  @Nested
  class LettingInAndKeepingOut {

    @Test
    void disablingEndsEverySessionAndStopsSignIn() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");
      fixture.session(customer, OTHER_TOKEN, Duration.ofHours(1), Duration.ofMinutes(1));

      MvcTestResult result = setEnabled(customer, "{\"enabled\":false}");

      assertThat(result).hasStatusOk();
      assertThat(result).bodyJson().extractingPath("$.account.id").isEqualTo(customer.toString());
      assertThat(result).bodyJson().extractingPath("$.account.enabled").isEqualTo(false);
      assertThat(credentialVersion(customer)).isEqualTo(2);
      assertError(session(OTHER_TOKEN), 401, "UNAUTHENTICATED", "Authentication is required");
      assertError(
          signIn("CUSTOMER", "+998901234567", IdentityFixture.PASSWORD),
          401,
          "INVALID_CREDENTIALS",
          "The credentials are invalid");
      assertThat(audit(customer.toString()))
          .containsExactly(
              Map.of(
                  "actor_id", admin,
                  "actor_role", "ADMIN",
                  "action", "AUTH_ACCOUNT_DISABLED",
                  "entity_type", "USER",
                  "after", "{\"enabled\": false, \"credentialVersion\": 2}"));
    }

    @Test
    void enablingLetsTheOwnerSignInAgain() {
      UUID employee = fixture.employee("dilnoza.kassa", "Dilnoza");
      fixture.disable(employee);

      MvcTestResult result = setEnabled(employee, "{\"enabled\":true}");

      assertThat(result).bodyJson().extractingPath("$.account.enabled").isEqualTo(true);
      assertThat(credentialVersion(employee)).isEqualTo(3);
      assertThat(signIn("EMPLOYEE", "dilnoza.kassa", IdentityFixture.PASSWORD)).hasStatusOk();
      assertThat(actions(employee)).containsExactly("AUTH_ACCOUNT_ENABLED", "AUTH_LOGIN");
    }

    @Test
    void askingForTheStateAnAccountIsAlreadyInChangesNothing() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");
      fixture.session(customer, OTHER_TOKEN, Duration.ofHours(1), Duration.ofMinutes(1));

      MvcTestResult result = setEnabled(customer, "{\"enabled\":true}");

      assertThat(result).bodyJson().extractingPath("$.account.enabled").isEqualTo(true);
      assertThat(credentialVersion(customer)).isEqualTo(1);
      assertThat(session(OTHER_TOKEN)).hasStatusOk();
      assertThat(actions(customer)).isEmpty();
    }

    @Test
    void theAdministratorsOwnAccountIsOutOfReach() {
      assertError(
          setEnabled(admin, "{\"enabled\":false}"),
          404,
          "ACCOUNT_NOT_FOUND",
          "The account was not found");
      assertError(
          setEnabled(UUID.randomUUID(), "{\"enabled\":false}"),
          404,
          "ACCOUNT_NOT_FOUND",
          "The account was not found");
      assertThat(session(IdentityFixture.SESSION_TOKEN)).hasStatusOk();
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "{}",
          "{\"enabled\":\"false\"}",
          "{\"enabled\":0}",
          "{\"enabled\":null}",
          "{\"enabled\":false,\"reason\":\"spam\"}"
        })
    void refusesAnythingButYesOrNo(String request) {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");

      assertError(setEnabled(customer, request), 400, "INVALID_REQUEST", "The request is invalid");
      assertThat(credentialVersion(customer)).isEqualTo(1);
    }

    @Test
    void refusesAnIdThatIsNotOne() {
      assertError(
          asAdministrator(mvc.patch().uri(ACCOUNTS + "/not-an-id"))
              .content("{\"enabled\":false}")
              .exchange(),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
    }

    private MvcTestResult setEnabled(UUID account, String request) {
      MvcTestResult result =
          asAdministrator(mvc.patch().uri(ACCOUNTS + "/" + account)).content(request).exchange();
      fixture.sync();
      return result;
    }
  }

  @Nested
  class WholesalePrices {

    @Test
    void grantingThemKeepsTheCustomerSignedIn() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");
      fixture.session(customer, OTHER_TOKEN, Duration.ofHours(1), Duration.ofMinutes(1));
      jdbc.sql("UPDATE users SET updated_at = now() - interval '30 days' WHERE id = ?")
          .param(customer)
          .update();

      MvcTestResult result = setWholesale(customer, true, false);

      assertThat(result).hasStatusOk();
      assertThat(result).bodyJson().extractingPath("$.account.wholesaleApproved").isEqualTo(true);
      assertThat(credentialVersion(customer)).isEqualTo(1);
      MvcTestResult stillSignedIn = session(OTHER_TOKEN);
      assertThat(stillSignedIn).hasStatusOk();
      assertThat(stillSignedIn)
          .bodyJson()
          .extractingPath("$.user.wholesaleApproved")
          .isEqualTo(true);
      // Whoever read the account before the decision can tell that it has changed since.
      assertThat(updatedAt(customer)).isAfter(Instant.now().minusSeconds(60));
      assertThat(audit(customer.toString()))
          .containsExactly(
              Map.of(
                  "actor_id", admin,
                  "actor_role", "ADMIN",
                  "action", "AUTH_CUSTOMER_WHOLESALE_CHANGED",
                  "entity_type", "USER",
                  "after", "{\"wholesaleApproved\": true, \"previousWholesaleApproved\": false}"));
    }

    @Test
    void withdrawingThemWorksTheSameWay() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");
      fixture.approveWholesale(customer);

      MvcTestResult result = setWholesale(customer, false, true);

      assertThat(result).bodyJson().extractingPath("$.account.wholesaleApproved").isEqualTo(false);
      assertThat(wholesaleApproved(customer)).isFalse();
    }

    @Test
    void refusesADecisionMadeOnWhatIsNoLongerTrue() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");
      fixture.approveWholesale(customer);

      assertError(
          setWholesale(customer, true, false),
          409,
          "ACCOUNT_STALE",
          "The account changed; refresh before saving");
      assertError(
          setWholesale(customer, false, false),
          409,
          "ACCOUNT_STALE",
          "The account changed; refresh before saving");
      assertThat(wholesaleApproved(customer)).isTrue();
      assertThat(actions(customer)).isEmpty();
    }

    @Test
    void askingForWhatIsAlreadySoChangesNothing() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");
      fixture.approveWholesale(customer);
      Instant before = updatedAt(customer);

      MvcTestResult result = setWholesale(customer, true, true);

      assertThat(result).bodyJson().extractingPath("$.account.wholesaleApproved").isEqualTo(true);
      assertThat(updatedAt(customer)).isEqualTo(before);
      assertThat(actions(customer)).isEmpty();
    }

    @Test
    void onlyCustomersHaveThem() {
      UUID employee = fixture.employee("dilnoza.kassa", "Dilnoza");

      for (UUID account : List.of(employee, admin, UUID.randomUUID())) {
        assertError(
            setWholesale(account, true, false),
            404,
            "ACCOUNT_NOT_FOUND",
            "The account was not found");
      }
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "{}",
          "{\"approved\":true}",
          "{\"expectedApproved\":false}",
          "{\"approved\":\"true\",\"expectedApproved\":false}",
          "{\"approved\":true,\"expectedApproved\":null}",
          "{\"approved\":true,\"expectedApproved\":false,\"note\":\"x\"}"
        })
    void needsBothTheDecisionAndWhatWasSeen(String request) {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");

      assertError(
          asAdministrator(mvc.patch().uri(ACCOUNTS + "/" + customer + "/wholesale"))
              .content(request)
              .exchange(),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
      assertThat(wholesaleApproved(customer)).isFalse();
    }

    private MvcTestResult setWholesale(UUID account, boolean approved, boolean expected) {
      MvcTestResult result =
          asAdministrator(mvc.patch().uri(ACCOUNTS + "/" + account + "/wholesale"))
              .content("{\"approved\":%s,\"expectedApproved\":%s}".formatted(approved, expected))
              .exchange();
      fixture.sync();
      return result;
    }

    private boolean wholesaleApproved(UUID customer) {
      return jdbc.sql("SELECT wholesale_approved FROM customers WHERE user_id = ?")
          .param(customer)
          .query(Boolean.class)
          .single();
    }

    private Instant updatedAt(UUID user) {
      return jdbc.sql("SELECT updated_at FROM users WHERE id = ?")
          .param(user)
          .query(Timestamp.class)
          .single()
          .toInstant();
    }
  }

  @Nested
  class ResettingAPassword {

    @Test
    void replacesThePasswordWithATemporaryOneAndEndsEverySession() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");
      fixture.session(customer, OTHER_TOKEN, Duration.ofHours(1), Duration.ofMinutes(1));

      MvcTestResult result = reset(customer, "{}");

      assertThat(result).hasStatusOk();
      String temporaryPassword = JsonPath.read(body(result), "$.temporaryPassword");
      assertThat(temporaryPassword).matches("[A-Za-z0-9_-]{43}");
      assertThat(result).bodyJson().extractingPath("$.account.id").isEqualTo(customer.toString());
      assertThat(result).bodyJson().extractingPath("$.account.mustChangePassword").isEqualTo(true);
      assertThat(credentialVersion(customer)).isEqualTo(2);
      assertError(session(OTHER_TOKEN), 401, "UNAUTHENTICATED", "Authentication is required");
      assertError(
          signIn("CUSTOMER", "+998901234567", IdentityFixture.PASSWORD),
          401,
          "INVALID_CREDENTIALS",
          "The credentials are invalid");
      MvcTestResult signedIn = signIn("CUSTOMER", "+998901234567", temporaryPassword);
      assertThat(signedIn).hasStatusOk();
      assertThat(signedIn).bodyJson().extractingPath("$.user.mustChangePassword").isEqualTo(true);
      assertThat(audit(customer.toString()).getFirst())
          .isEqualTo(
              Map.of(
                  "actor_id", admin,
                  "actor_role", "ADMIN",
                  "action", "AUTH_PASSWORD_RESET",
                  "entity_type", "USER",
                  "after", "{\"credentialVersion\": 2, \"mustChangePassword\": true}"));
    }

    @Test
    void aDisabledAccountStaysDisabled() {
      UUID employee = fixture.employee("dilnoza.kassa", "Dilnoza");
      fixture.disable(employee);

      MvcTestResult result = reset(employee, "{}");

      assertThat(result).bodyJson().extractingPath("$.account.enabled").isEqualTo(false);
      assertError(
          signIn("EMPLOYEE", "dilnoza.kassa", JsonPath.read(body(result), "$.temporaryPassword")),
          401,
          "INVALID_CREDENTIALS",
          "The credentials are invalid");
    }

    @Test
    void theAdministratorsOwnPasswordIsNotResetHere() {
      assertError(reset(admin, "{}"), 404, "ACCOUNT_NOT_FOUND", "The account was not found");
      assertError(
          reset(UUID.randomUUID(), "{}"), 404, "ACCOUNT_NOT_FOUND", "The account was not found");
      assertThat(credentialVersion(admin)).isEqualTo(1);
    }

    @Test
    void takesNoInstructions() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");

      assertError(
          reset(customer, "{\"password\":\"mine-123456\"}"),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
      assertThat(credentialVersion(customer)).isEqualTo(1);
    }

    private MvcTestResult reset(UUID account, String request) {
      MvcTestResult result =
          asAdministrator(mvc.post().uri(ACCOUNTS + "/" + account + "/reset-password"))
              .content(request)
              .exchange();
      fixture.sync();
      return result;
    }
  }

  @Nested
  class OnlyTheAdministrator {

    @Test
    void nobodyWithoutASessionGetsIn() {
      assertError(
          mvc.get().uri(ACCOUNTS).exchange(), 401, "UNAUTHENTICATED", "Authentication is required");
      assertError(
          json(mvc.post().uri(ACCOUNTS))
              .content("{\"role\":\"EMPLOYEE\",\"displayName\":\"X\",\"login\":\"intruder\"}")
              .exchange(),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
      assertThat(accountCount()).isEqualTo(1);
    }

    @Test
    void employeesAndCustomersAreForbidden() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");
      UUID employee = fixture.employee("dilnoza.kassa", "Dilnoza");

      for (UUID user : List.of(customer, employee)) {
        String token = UUID.randomUUID().toString().replace("-", "").repeat(2).substring(0, 43);
        fixture.session(user, token, Duration.ofMinutes(5), Duration.ZERO);
        Cookie cookie = new Cookie(SESSION_COOKIE, token);

        assertError(
            mvc.get().uri(ACCOUNTS).cookie(cookie).exchange(),
            403,
            "FORBIDDEN",
            "Access is forbidden");
        assertError(
            json(mvc.patch().uri(ACCOUNTS + "/" + customer + "/wholesale"))
                .cookie(cookie)
                .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
                .content("{\"approved\":true,\"expectedApproved\":false}")
                .exchange(),
            403,
            "FORBIDDEN",
            "Access is forbidden");
      }
      assertThat(actions(customer)).isEmpty();
    }

    @Test
    void aChangeNeedsTheSessionsOwnCsrfToken() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");
      Cookie cookie = new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN);

      assertError(
          json(mvc.patch().uri(ACCOUNTS + "/" + customer))
              .cookie(cookie)
              .content("{\"enabled\":false}")
              .exchange(),
          403,
          "CSRF_INVALID",
          "The request could not be verified");
      assertError(
          json(mvc.patch().uri(ACCOUNTS + "/" + customer))
              .cookie(cookie)
              .header("X-CSRF-Token", "x".repeat(43))
              .content("{\"enabled\":false}")
              .exchange(),
          403,
          "CSRF_INVALID",
          "The request could not be verified");
      assertThat(credentialVersion(customer)).isEqualTo(1);
    }

    @Test
    void aChangeMustComeFromTheShopItselfAndBeJson() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");

      assertError(
          mvc.post()
              .uri(ACCOUNTS + "/" + customer + "/reset-password")
              .header("Origin", "https://evil.test")
              .contentType(MediaType.APPLICATION_JSON)
              .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
              .content("{}")
              .exchange(),
          403,
          "ORIGIN_INVALID",
          "The request origin is not allowed");
      assertError(
          mvc.post()
              .uri(ACCOUNTS + "/" + customer + "/reset-password")
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_FORM_URLENCODED)
              .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
              .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
              .content("")
              .exchange(),
          415,
          "UNSUPPORTED_MEDIA_TYPE",
          "A JSON request is required");
      assertThat(credentialVersion(customer)).isEqualTo(1);
    }

    @Test
    void anAdministratorWithATemporaryPasswordMustReplaceItFirst() {
      jdbc.sql(
              """
              UPDATE users SET must_change_password = true,
                  credential_version = credential_version + 1 WHERE id = ?
              """)
          .param(admin)
          .update();
      String token = "u".repeat(43);
      jdbc.sql(
              """
              INSERT INTO auth_sessions (token_hash, csrf_token, user_id, credential_version,
                  created_at, last_seen_at, expires_at)
              VALUES (encode(sha256(convert_to(?, 'UTF8')), 'hex'), ?, ?, 2, now(), now(),
                  now() + interval '8 hours')
              """)
          .params(token, IdentityFixture.CSRF_TOKEN, admin)
          .update();
      fixture.sync();

      assertError(
          mvc.get().uri(ACCOUNTS).cookie(new Cookie(SESSION_COOKIE, token)).exchange(),
          403,
          "PASSWORD_CHANGE_REQUIRED",
          "A password change is required");
    }

    @Test
    void takesNoQueryStringOnAChange() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");

      assertError(
          asAdministrator(mvc.patch().uri(ACCOUNTS + "/" + customer + "?force=true"))
              .content("{\"enabled\":false}")
              .exchange(),
          400,
          "INVALID_REQUEST",
          "The request is invalid");
      assertThat(credentialVersion(customer)).isEqualTo(1);
    }
  }

  /** The service is the module's door for other code; it must not rely on a controller's check. */
  @Nested
  class CalledWithoutTheController {

    @Autowired AccountAdminService accounts;
    @Autowired AuthService auth;

    @Test
    void refusesASessionThatIsNotTheAdministrators() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");
      UUID employee = fixture.employee("dilnoza.kassa", "Dilnoza");
      fixture.session(employee, OTHER_TOKEN, Duration.ofMinutes(5), Duration.ZERO);
      fixture.sync();
      AuthenticatedSession notAnAdministrator = auth.authenticate(OTHER_TOKEN, Set.of(), false);

      assertFailsWith(
          ErrorCode.FORBIDDEN,
          () -> accounts.setWholesaleApproved(notAnAdministrator, customer, true, false));
      assertFailsWith(
          ErrorCode.FORBIDDEN, () -> accounts.setEnabled(notAnAdministrator, customer, false));
      assertFailsWith(
          ErrorCode.FORBIDDEN, () -> accounts.resetPassword(notAnAdministrator, customer));
      assertFailsWith(
          ErrorCode.FORBIDDEN,
          () -> accounts.create(notAnAdministrator, Role.EMPLOYEE, "Yangi", "yangi.xodim"));
      assertThat(actions(customer)).isEmpty();
      assertThat(accountCount()).isEqualTo(3);
    }

    @Test
    void refusesAnAdministratorWhoSignedOutMeanwhile() {
      UUID customer = fixture.customer("+998901234567", "Aziz Karimov");
      fixture.sync();
      AuthenticatedSession administrator =
          auth.authenticate(IdentityFixture.SESSION_TOKEN, Set.of(Role.ADMIN), false);
      auth.signOut(administrator);
      fixture.sync();

      assertFailsWith(
          ErrorCode.UNAUTHENTICATED, () -> accounts.setEnabled(administrator, customer, false));
      assertThat(credentialVersion(customer)).isEqualTo(1);
    }

    @Test
    void keepsTheTemporaryPasswordOutOfItsOwnDescription() {
      fixture.sync();
      AuthenticatedSession administrator =
          auth.authenticate(IdentityFixture.SESSION_TOKEN, Set.of(Role.ADMIN), false);

      TemporaryAccess access =
          accounts.create(administrator, Role.CUSTOMER, "Aziz Karimov", "901234567");

      assertThat(access.toString())
          .doesNotContain(access.temporaryPassword())
          .contains(access.account().id().toString());
    }
  }

  private MockMvcTester.MockMvcRequestBuilder asAdministrator(
      MockMvcTester.MockMvcRequestBuilder request) {
    return json(request)
        .cookie(new Cookie(SESSION_COOKIE, IdentityFixture.SESSION_TOKEN))
        .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN);
  }

  private static MockMvcTester.MockMvcRequestBuilder json(
      MockMvcTester.MockMvcRequestBuilder request) {
    return request.header("Origin", ORIGIN).contentType(MediaType.APPLICATION_JSON);
  }

  private MvcTestResult signIn(String role, String identifier, String password) {
    MvcTestResult result =
        json(mvc.post().uri("/api/auth/login"))
            .content(
                "{\"role\":\"%s\",\"identifier\":\"%s\",\"password\":\"%s\"}"
                    .formatted(role, identifier, password))
            .exchange();
    fixture.sync();
    return result;
  }

  private MvcTestResult session(String token) {
    MvcTestResult result =
        mvc.get().uri("/api/auth/session").cookie(new Cookie(SESSION_COOKIE, token)).exchange();
    fixture.sync();
    return result;
  }

  private static List<String> ids(MvcTestResult result) {
    assertThat(result).hasStatusOk();
    return JsonPath.read(body(result), "$.items[*].id");
  }

  private int credentialVersion(UUID user) {
    return jdbc.sql("SELECT credential_version FROM users WHERE id = ?")
        .param(user)
        .query(Integer.class)
        .single();
  }

  private int accountCount() {
    return jdbc.sql("SELECT count(*) FROM users").query(Integer.class).single();
  }

  /** What the audit log says happened to an account, oldest first. */
  private List<Map<String, Object>> audit(String accountId) {
    return jdbc.sql(
            """
            SELECT actor_id, actor_role::text AS actor_role, action, entity_type,
                after::text AS after
            FROM audit_log WHERE entity_id = ? ORDER BY created_at, action
            """)
        .param(accountId)
        .query()
        .listOfRows();
  }

  private List<String> actions(UUID account) {
    return audit(account.toString()).stream().map(row -> (String) row.get("action")).toList();
  }
}
