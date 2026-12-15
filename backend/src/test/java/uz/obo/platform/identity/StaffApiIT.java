package uz.obo.platform.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.ApiResults.assertError;
import static uz.obo.platform.testing.ApiResults.body;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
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
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.identity.application.AuthService;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.EmployeeAccess;
import uz.obo.platform.identity.application.StaffAccessService;
import uz.obo.platform.identity.application.StaffAdminService;
import uz.obo.platform.identity.domain.staff.Permission;
import uz.obo.platform.testing.IdentityFixture;
import uz.obo.platform.testing.MovableClock;
import uz.obo.platform.testing.StaffFixture;

/** Employees, roles and permissions, end to end against PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(MovableClock.Configuration.class)
class StaffApiIT {

  private static final String ORIGIN = "https://shop.test";
  private static final String SESSION_COOKIE = "__Host-obo_session";
  private static final String ADMIN_TOKEN = IdentityFixture.SESSION_TOKEN;
  private static final String STAFF_TOKEN = "e".repeat(43);
  private static final String INVALID = "The employee access request is invalid";
  private static final String NOT_FOUND = "The employee or role was not found";
  private static final String STALE = "Refresh before applying this access change";
  private static final String TAKEN = "The name or login is already assigned";
  private static final String REVIEW = "\"reason\":\"Yangi smena\",\"confirmed\":true";
  private static final List<String> EVERY_PERMISSION =
      List.of(
          "catalog.read",
          "catalog.write",
          "orders.read.own",
          "orders.read.all",
          "orders.create",
          "orders.update",
          "orders.pick",
          "orders.issue",
          "inventory.read",
          "inventory.receive",
          "inventory.writeoff",
          "inventory.adjust",
          "inventory.transfer",
          "locations.manage",
          "customers.lookup",
          "prices.read");

  @Autowired MockMvcTester mvc;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired MovableClock clock;

  IdentityFixture identity;
  StaffFixture staff;
  UUID admin;

  @BeforeEach
  void signInTheAdministrator() {
    identity = new IdentityFixture(jdbc, entityManager);
    staff = new StaffFixture(jdbc);
    admin = identity.admin("owner");
    identity.liveSession(admin);
  }

  @AfterEach
  void putTheClockBack() {
    clock.reset();
  }

  @Nested
  class WhatStaffMayDo {

    @Test
    void theAdministratorMayDoEverythingWithoutHoldingARole() {
      MvcTestResult result = get("/api/admin/access", ADMIN_TOKEN);

      assertThat(result).hasStatusOk().hasHeader("Cache-Control", "no-store");
      Map<String, Object> access = JsonPath.read(body(result), "$");
      assertThat(access)
          .containsOnlyKeys("headAdministrator", "employeeId", "permissions")
          .containsEntry("headAdministrator", true)
          .containsEntry("employeeId", null)
          .containsEntry("permissions", EVERY_PERMISSION);
    }

    @Test
    void anEmployeeMayDoWhatTheirActiveRolesAllowTogether() {
      UUID employee = signedInEmployee();
      staff.assign(employee, staff.role("Terimchi", true, "orders.pick", "catalog.read"), admin);
      staff.assign(employee, staff.role("Sotuvchi", true, "orders.create", "catalog.read"), admin);
      staff.assign(employee, staff.role("Eski rol", false, "catalog.write"), admin);
      staff.role("Berilmagan rol", true, "inventory.adjust");

      MvcTestResult result = get("/api/admin/access", STAFF_TOKEN);

      assertThat(result).hasStatusOk();
      assertThat(result).bodyJson().extractingPath("$.headAdministrator").isEqualTo(false);
      assertThat(result).bodyJson().extractingPath("$.employeeId").isEqualTo(employee.toString());
      assertThat(result)
          .bodyJson()
          .extractingPath("$.permissions")
          .isEqualTo(List.of("catalog.read", "orders.create", "orders.pick"));
    }

    @Test
    void theDatabaseAllowsExactlyThePermissionsThisCodeKnows() {
      String rule =
          jdbc.sql(
                  """
                  SELECT pg_get_constraintdef(oid) FROM pg_constraint
                  WHERE conname = 'employee_role_permissions_permission_check'
                  """)
              .query(String.class)
              .single();

      List<String> allowed =
          Pattern.compile("'([a-z.]+)'")
              .matcher(rule)
              .results()
              .map(match -> match.group(1))
              .toList();

      assertThat(allowed)
          .containsExactlyElementsOf(
              Arrays.stream(Permission.values()).map(Permission::code).toList());
    }

    @Test
    void anEmployeeWithoutRolesMayDoNothing() {
      signedInEmployee();

      assertThat(get("/api/admin/access", STAFF_TOKEN))
          .bodyJson()
          .extractingPath("$.permissions")
          .isEqualTo(List.of());
    }

    @Test
    void customersAndStrangersAreNotStaff() {
      UUID customer = identity.customer("+998901234567", "Aziz Karimov");
      staff.session(customer, STAFF_TOKEN);

      assertError(get("/api/admin/access", STAFF_TOKEN), 403, "FORBIDDEN", "Access is forbidden");
      assertError(
          mvc.get().uri("/api/admin/access").exchange(),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
    }

    @Test
    void takesNoQueryString() {
      assertError(
          mvc.get()
              .uri("/api/admin/access")
              .param("as", "employee")
              .cookie(new Cookie(SESSION_COOKIE, ADMIN_TOKEN))
              .exchange(),
          400,
          "INVALID_REQUEST",
          INVALID);
    }
  }

  @Nested
  class AskedByOtherModules {

    @Autowired StaffAccessService access;

    @Test
    void theAdministratorPassesEveryCheck() {
      for (Permission permission : Permission.values()) {
        assertThat(access.requirePermission(Tokens.sha256(ADMIN_TOKEN), permission).userId())
            .isEqualTo(admin);
      }
    }

    @Test
    void anEmployeePassesOnlyForWhatARoleGrants() {
      UUID employee = signedInEmployee();
      staff.assign(employee, staff.role("Terimchi", true, "orders.pick"), admin);
      String session = Tokens.sha256(STAFF_TOKEN);

      assertThat(access.requirePermission(session, Permission.ORDERS_PICK).userId())
          .isEqualTo(staff.userOf(employee));
      assertFailsWith(
          ErrorCode.FORBIDDEN, () -> access.requirePermission(session, Permission.ORDERS_ISSUE));
    }

    @Test
    void aCustomerAndASessionThatEndedPassNothing() {
      UUID customer = identity.customer("+998901234567", "Aziz Karimov");
      staff.session(customer, STAFF_TOKEN);

      assertFailsWith(
          ErrorCode.FORBIDDEN,
          () -> access.requirePermission(Tokens.sha256(STAFF_TOKEN), Permission.CATALOG_READ));
      assertFailsWith(
          ErrorCode.UNAUTHENTICATED,
          () -> access.requirePermission(Tokens.sha256("z".repeat(43)), Permission.CATALOG_READ));
    }
  }

  /** The services are the module's door for other code; they must not rely on a controller. */
  @Nested
  class CalledWithoutTheController {

    @Autowired StaffAccessService access;
    @Autowired StaffAdminService administration;
    @Autowired AuthService auth;

    @Test
    void aCustomerHasNoStaffAccessToAskAbout() {
      UUID customer = identity.customer("+998901234567", "Aziz Karimov");
      staff.session(customer, STAFF_TOKEN);
      AuthenticatedSession session = auth.authenticate(STAFF_TOKEN, Set.of(), false);

      assertFailsWith(ErrorCode.FORBIDDEN, () -> access.access(session));
      assertFailsWith(
          ErrorCode.FORBIDDEN,
          () -> access.customers(session, Optional.empty(), new PageQuery(1, 24)));
    }

    @Test
    void anEmployeeCannotManageStaffEvenWithEveryPermission() {
      UUID employee = signedInEmployee();
      staff.assign(
          employee, staff.role("Hammasi", true, EVERY_PERMISSION.toArray(String[]::new)), admin);
      AuthenticatedSession session = auth.authenticate(STAFF_TOKEN, Set.of(), false);

      assertFailsWith(ErrorCode.FORBIDDEN, () -> administration.roles(session));
      assertFailsWith(
          ErrorCode.FORBIDDEN,
          () -> administration.employees(session, Optional.empty(), new PageQuery(1, 24)));
      assertFailsWith(
          ErrorCode.FORBIDDEN,
          () ->
              administration.createRole(session, "O‘zimga", List.of(Permission.values()), "Sabab"));
      assertFailsWith(
          ErrorCode.FORBIDDEN,
          () -> administration.setEnabled(session, employee, true, 1, "Sabab"));
      assertFailsWith(
          ErrorCode.FORBIDDEN,
          () -> administration.history(session, employee, new PageQuery(1, 24)));
      assertThat(jdbc.sql("SELECT count(*) FROM employee_roles").query(Integer.class).single())
          .isEqualTo(1);
    }

    @Test
    void anAdministratorWhoSignedOutMeanwhileChangesNothing() {
      UUID employee = staff.employee("dilnoza.kassa", "Dilnoza");
      identity.sync();
      AuthenticatedSession administrator = auth.authenticate(ADMIN_TOKEN, Set.of(), false);
      auth.signOut(administrator);
      identity.sync();

      assertFailsWith(
          ErrorCode.UNAUTHENTICATED,
          () -> administration.setEnabled(administrator, employee, false, 1, "Sabab"));
      assertThat(staff.credentialVersion(employee)).isEqualTo(1);
    }

    @Test
    void keepsATemporaryPasswordOutOfItsOwnDescription() {
      identity.sync();
      AuthenticatedSession administrator = auth.authenticate(ADMIN_TOKEN, Set.of(), false);

      EmployeeAccess created =
          administration.createEmployee(administrator, "Dilnoza", "dilnoza.kassa", "Yangi xodim");

      assertThat(created.toString())
          .doesNotContain(created.temporaryPassword())
          .contains(created.employee().id().toString());
    }
  }

  @Nested
  class LookingUpACustomer {

    @Test
    void showsCustomersWhoCanSignInByName() {
      UUID zafar = identity.customer("+998901111111", "zafar");
      UUID aziz = identity.customer("+998902222222", "Aziz");
      identity.approveWholesale(aziz);
      identity.disable(identity.customer("+998903333333", "Bloklangan"));

      MvcTestResult result = lookup(ADMIN_TOKEN);

      assertThat(result).hasStatusOk();
      List<Map<String, Object>> items = JsonPath.read(body(result), "$.items");
      assertThat(items)
          .containsExactly(
              Map.of(
                  "id", identity.customerId(aziz).toString(),
                  "displayName", "Aziz",
                  "phone", "+998902222222",
                  "type", "PERMANENT"),
              Map.of(
                  "id", identity.customerId(zafar).toString(),
                  "displayName", "zafar",
                  "phone", "+998901111111",
                  "type", "RETAIL"));
      assertThat(result)
          .bodyJson()
          .extractingPath("$.pagination")
          .isEqualTo(Map.of("page", 1, "limit", 24, "total", 2, "totalPages", 1));
    }

    @Test
    void findsByNameByPhoneHoweverItIsWrittenAndByProfileId() {
      UUID aziz = identity.customer("+998901234567", "Aziz Karimov");
      identity.customer("+998935550011", "100% shirin");

      assertThat(names(lookup(ADMIN_TOKEN, "query", "karim"))).containsExactly("Aziz Karimov");
      assertThat(names(lookup(ADMIN_TOKEN, "query", "(90) 123-45")))
          .containsExactly("Aziz Karimov");
      assertThat(names(lookup(ADMIN_TOKEN, "query", identity.customerId(aziz).toString())))
          .containsExactly("Aziz Karimov");
      assertThat(names(lookup(ADMIN_TOKEN, "query", "0%"))).containsExactly("100% shirin");
      assertThat(names(lookup(ADMIN_TOKEN, "query", "nobody"))).isEmpty();
      assertThat(names(lookup(ADMIN_TOKEN, "limit", "1", "page", "2")))
          .containsExactly("Aziz Karimov");
    }

    @Test
    void anEmployeeNeedsThePermission() {
      UUID employee = signedInEmployee();
      identity.customer("+998901234567", "Aziz Karimov");

      assertError(lookup(STAFF_TOKEN), 403, "FORBIDDEN", "Access is forbidden");

      staff.assign(employee, staff.role("Kassir", true, "customers.lookup"), admin);
      assertThat(names(lookup(STAFF_TOKEN))).containsExactly("Aziz Karimov");
    }

    @ParameterizedTest
    @ValueSource(
        strings = {"limit=101", "page=0", "page=100001", "role=CUSTOMER", "query=a\u0001b"})
    void refusesAQuestionItDoesNotUnderstand(String parameter) {
      String[] nameAndValue = parameter.split("=");

      assertError(
          lookup(ADMIN_TOKEN, nameAndValue[0], nameAndValue[1]), 400, "INVALID_REQUEST", INVALID);
    }

    @Test
    void readsNoFurtherThanPageAHundredThousand() {
      assertThat(lookup(ADMIN_TOKEN, "page", "100000", "limit", "1")).hasStatusOk();
      assertError(
          lookup(ADMIN_TOKEN, "page", "100001", "limit", "1"), 400, "INVALID_REQUEST", INVALID);
    }

    private MvcTestResult lookup(String token, String... parameters) {
      MockMvcTester.MockMvcRequestBuilder request =
          mvc.get().uri("/api/admin/customer-lookup").cookie(new Cookie(SESSION_COOKIE, token));
      for (int i = 0; i < parameters.length; i += 2) {
        request.param(parameters[i], parameters[i + 1]);
      }
      return request.exchange();
    }

    private List<String> names(MvcTestResult result) {
      assertThat(result).hasStatusOk();
      return JsonPath.read(body(result), "$.items[*].displayName");
    }
  }

  @Nested
  class Roles {

    @Test
    void aNewRoleStartsActiveAtVersionOne() {
      MvcTestResult result =
          change(
              mvc.post().uri("/api/admin/roles"),
              "{\"name\":\"  Terimchi \",\"permissions\":[\"orders.pick\",\"catalog.read\"],"
                  + REVIEW
                  + "}");

      assertThat(result).hasStatus(201);
      Map<String, Object> role = JsonPath.read(body(result), "$.item");
      assertThat(role)
          .containsOnlyKeys("id", "name", "active", "version", "permissions")
          .containsEntry("name", "Terimchi")
          .containsEntry("active", true)
          .containsEntry("version", 1)
          .containsEntry("permissions", List.of("catalog.read", "orders.pick"));
      assertThat(audit((String) role.get("id")))
          .containsExactly(
              Map.of(
                  "actor_id", admin,
                  "actor_role", "ADMIN",
                  "action", "EMPLOYEE_ROLE_CREATED",
                  "entity_type", "EmployeeRole",
                  "reason", "Yangi smena",
                  "before", "none",
                  "after_name", "Terimchi"));
    }

    @Test
    void listsEveryRoleByName() {
      staff.role("terimchi", true, "orders.pick");
      staff.role("Kassir", false);
      staff.role("Omborchi", true, "inventory.read", "inventory.adjust");

      MvcTestResult result = get("/api/admin/roles", ADMIN_TOKEN);

      assertThat(result).hasStatusOk();
      List<String> names = JsonPath.read(body(result), "$.items[*].name");
      assertThat(names).containsExactly("Kassir", "Omborchi", "terimchi");
      assertThat(result)
          .bodyJson()
          .extractingPath("$.items[1].permissions")
          .isEqualTo(List.of("inventory.adjust", "inventory.read"));
      assertThat(result).bodyJson().extractingPath("$.items[0].active").isEqualTo(false);
      assertThat(result).bodyJson().extractingPath("$.items[0].permissions").isEqualTo(List.of());
    }

    @Test
    void changingARoleEndsTheSessionsOfEveryoneWhoHoldsIt() {
      UUID role = staff.role("Terimchi", true, "orders.pick");
      UUID holder = signedInEmployee();
      staff.assign(holder, role, admin);
      UUID other = staff.employee("bobur.ombor", "Bobur");
      staff.session(staff.userOf(other), "o".repeat(43));

      MvcTestResult result =
          change(
              mvc.patch().uri("/api/admin/roles/" + role),
              "{\"name\":\"Katta terimchi\",\"permissions\":[\"orders.pick\",\"orders.issue\"],"
                  + "\"active\":true,\"expectedVersion\":1,"
                  + REVIEW
                  + "}");

      assertThat(result).hasStatusOk();
      assertThat(result)
          .bodyJson()
          .extractingPath("$.item")
          .isEqualTo(
              Map.of(
                  "id",
                  role.toString(),
                  "name",
                  "Katta terimchi",
                  "active",
                  true,
                  "version",
                  2,
                  "permissions",
                  List.of("orders.issue", "orders.pick")));
      assertThat(staff.credentialVersion(holder)).isEqualTo(2);
      assertThat(staff.credentialVersion(other)).isEqualTo(1);
      assertError(
          get("/api/auth/session", STAFF_TOKEN),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
      assertThat(get("/api/auth/session", "o".repeat(43))).hasStatusOk();
      assertThat(
              jdbc.sql(
                      """
                      SELECT (before ->> 'name') || ' v' || (before ->> 'version') || ' -> '
                          || (after ->> 'name') || ' v' || (after ->> 'version') || ', holders '
                          || (after ->> 'affectedEmployeeCount') || ', revoked '
                          || (after ->> 'sessionsRevoked')
                      FROM audit_log WHERE action = 'EMPLOYEE_ROLE_UPDATED' AND entity_id = ?
                      """)
                  .param(role.toString())
                  .query(String.class)
                  .single())
          .isEqualTo("Terimchi v1 -> Katta terimchi v2, holders 1, revoked true");
    }

    @Test
    void aRoleThatWasSwitchedOffGrantsNothing() {
      UUID role = staff.role("Terimchi", true, "orders.pick");
      UUID holder = staff.employee("dilnoza.kassa", "Dilnoza");
      staff.assign(holder, role, admin);

      change(
          mvc.patch().uri("/api/admin/roles/" + role),
          "{\"name\":\"Terimchi\",\"permissions\":[\"orders.pick\"],\"active\":false,"
              + "\"expectedVersion\":1,"
              + REVIEW
              + "}");
      staff.session(staff.userOf(holder), STAFF_TOKEN);

      assertThat(get("/api/admin/access", STAFF_TOKEN))
          .bodyJson()
          .extractingPath("$.permissions")
          .isEqualTo(List.of());
    }

    @Test
    void refusesAChangeDecidedOnAnOlderVersion() {
      UUID role = staff.role("Terimchi", true, "orders.pick");

      assertError(
          change(
              mvc.patch().uri("/api/admin/roles/" + role),
              "{\"name\":\"Boshqa\",\"permissions\":[],\"active\":true,\"expectedVersion\":2,"
                  + REVIEW
                  + "}"),
          409,
          "RBAC_STALE",
          STALE);
      assertThat(jdbc.sql("SELECT name FROM employee_roles").query(String.class).single())
          .isEqualTo("Terimchi");
    }

    @Test
    void aRoleAtItsLastVersionNeedsAnOperator() {
      UUID role = UUID.randomUUID();
      jdbc.sql("INSERT INTO employee_roles (id, name, version) VALUES (?, 'Eski', 2147483647)")
          .param(role)
          .update();

      assertError(
          change(
              mvc.patch().uri("/api/admin/roles/" + role),
              "{\"name\":\"Eski\",\"permissions\":[],\"active\":true,\"expectedVersion\":2147483647,"
                  + REVIEW
                  + "}"),
          409,
          "RBAC_VERSION_LIMIT",
          "An authorized operator review is required");
    }

    @Test
    void aRoleThatDoesNotExistIsNotFound() {
      assertError(
          change(
              mvc.patch().uri("/api/admin/roles/" + UUID.randomUUID()),
              "{\"name\":\"Yo‘q\",\"permissions\":[],\"active\":true,\"expectedVersion\":1,"
                  + REVIEW
                  + "}"),
          404,
          "NOT_FOUND",
          NOT_FOUND);
    }

    @Test
    void twoRolesCannotShareAName() {
      staff.role("Terimchi", true);

      assertError(
          change(
              mvc.post().uri("/api/admin/roles"),
              "{\"name\":\" TERIMCHI \",\"permissions\":[]," + REVIEW + "}"),
          409,
          "ACCOUNT_CONFLICT",
          TAKEN);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "{}",
          "{\"name\":\"Terimchi\",\"permissions\":[],\"reason\":\"Sabab\"}",
          "{\"name\":\"Terimchi\",\"permissions\":[],\"reason\":\"Sabab\",\"confirmed\":false}",
          "{\"name\":\"Terimchi\",\"permissions\":[],\"reason\":\"Sabab\",\"confirmed\":\"true\"}",
          "{\"name\":\"Terimchi\",\"permissions\":[],\"reason\":\"   \",\"confirmed\":true}",
          "{\"name\":\"Terimchi\",\"permissions\":[],\"reason\":\"a\\u0007b\",\"confirmed\":true}",
          "{\"name\":\"  \",\"permissions\":[],\"reason\":\"Sabab\",\"confirmed\":true}",
          "{\"name\":\"Ter\\nimchi\",\"permissions\":[],\"reason\":\"Sabab\",\"confirmed\":true}",
          "{\"name\":\"Terimchi\",\"permissions\":[\"orders.delete\"],\"reason\":\"Sabab\",\"confirmed\":true}",
          "{\"name\":\"Terimchi\",\"permissions\":[\"orders.pick\",\"orders.pick\"],\"reason\":\"Sabab\",\"confirmed\":true}",
          "{\"name\":\"Terimchi\",\"permissions\":\"orders.pick\",\"reason\":\"Sabab\",\"confirmed\":true}",
          "{\"name\":\"Terimchi\",\"permissions\":[7],\"reason\":\"Sabab\",\"confirmed\":true}",
          "{\"name\":\"Terimchi\",\"permissions\":[],\"reason\":\"Sabab\",\"confirmed\":true,\"active\":false}"
        })
    void refusesARoleItCannotCreate(String request) {
      assertError(
          change(mvc.post().uri("/api/admin/roles"), request), 400, "INVALID_REQUEST", INVALID);
      assertThat(jdbc.sql("SELECT count(*) FROM employee_roles").query(Integer.class).single())
          .isZero();
    }

    @Test
    void aNameMayHaveAHundredAndTwentyCharactersAndAReasonTwoThousand() {
      String body = "{\"name\":\"%s\",\"permissions\":[],\"reason\":\"%s\",\"confirmed\":true}";

      assertThat(
              change(
                  mvc.post().uri("/api/admin/roles"),
                  body.formatted("N".repeat(120), "R".repeat(2000))))
          .hasStatus(201);
      assertError(
          change(mvc.post().uri("/api/admin/roles"), body.formatted("M".repeat(121), "Sabab")),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertError(
          change(mvc.post().uri("/api/admin/roles"), body.formatted("Qisqa", "R".repeat(2001))),
          400,
          "INVALID_REQUEST",
          INVALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "1.5", "\"1\"", "2147483648", "null"})
    void refusesAVersionThatIsNotOne(String version) {
      UUID role = staff.role("Terimchi", true);

      assertError(
          change(
              mvc.patch().uri("/api/admin/roles/" + role),
              "{\"name\":\"Terimchi\",\"permissions\":[],\"active\":true,\"expectedVersion\":%s,%s}"
                  .formatted(version, REVIEW)),
          400,
          "INVALID_REQUEST",
          INVALID);
    }
  }

  @Nested
  class Employees {

    @Test
    void aNewEmployeeHasNoRolesAndATemporaryPassword() {
      MvcTestResult result =
          change(
              mvc.post().uri("/api/admin/employees"),
              "{\"displayName\":\" Dilnoza \",\"login\":\" Dilnoza.Kassa \"," + REVIEW + "}");
      identity.sync();
      identity.verifyIntegrity();

      assertThat(result).hasStatus(201);
      Map<String, Object> item = JsonPath.read(body(result), "$.item");
      String temporaryPassword = JsonPath.read(body(result), "$.temporaryPassword");
      assertThat(item)
          .containsOnlyKeys(
              "id",
              "userId",
              "displayName",
              "login",
              "enabled",
              "mustChangePassword",
              "version",
              "roles")
          .containsEntry("displayName", "Dilnoza")
          .containsEntry("login", "dilnoza.kassa")
          .containsEntry("enabled", true)
          .containsEntry("mustChangePassword", true)
          .containsEntry("version", 1)
          .containsEntry("roles", List.of());
      assertThat(temporaryPassword).matches("[A-Za-z0-9_-]{43}");
      assertThat(signIn("dilnoza.kassa", temporaryPassword))
          .bodyJson()
          .extractingPath("$.user.employeeId")
          .isEqualTo(item.get("id"));
      assertThat(
              jdbc.sql(
                      """
                      SELECT action || ' ' || entity_type || ' ' || (after ->> 'login') || ' '
                          || (after -> 'roleIds')::text || ' ' || (before IS NULL)::text
                          || ' ' || (after::text LIKE '%' || ? || '%')::text
                          || ' ' || (after::text LIKE '%argon2%')::text
                      FROM audit_log WHERE entity_id = ?
                      """)
                  .params(temporaryPassword, item.get("id"))
                  .query(String.class)
                  .single())
          .isEqualTo("EMPLOYEE_CREATED Employee dilnoza.kassa [] true false false");
    }

    @Test
    void listsEmployeesNewestFirstWithTheRolesTheyHold() {
      UUID older = staff.employee("aziz.ombor", "Aziz", "2026-11-01T10:00:00Z", 1);
      UUID newer = staff.employee("dilnoza.kassa", "Dilnoza", "2026-11-05T10:00:00Z", 3);
      UUID picker = staff.role("terimchi", true, "orders.pick");
      UUID cashier = staff.role("Kassir", false);
      staff.assign(newer, picker, admin);
      staff.assign(newer, cashier, admin);
      identity.customer("+998901234567", "Mijoz");

      MvcTestResult result = get("/api/admin/employees", ADMIN_TOKEN);

      assertThat(result).hasStatusOk();
      List<Map<String, Object>> items = JsonPath.read(body(result), "$.items");
      assertThat(items).hasSize(2);
      assertThat(items.get(0))
          .containsEntry("id", newer.toString())
          .containsEntry("userId", staff.userOf(newer).toString())
          .containsEntry("login", "dilnoza.kassa")
          .containsEntry("version", 3)
          .containsEntry(
              "roles",
              List.of(
                  Map.of("id", cashier.toString(), "name", "Kassir", "active", false),
                  Map.of("id", picker.toString(), "name", "terimchi", "active", true)));
      assertThat(items.get(1))
          .containsEntry("id", older.toString())
          .containsEntry("roles", List.of());
      assertThat(result)
          .bodyJson()
          .extractingPath("$.pagination")
          .isEqualTo(Map.of("page", 1, "limit", 24, "total", 2, "totalPages", 1));
      assertThat(body(result)).doesNotContain("argon2", "credentialVersion");
    }

    @Test
    void findsEmployeesByNameOrLoginAndPagesThroughThem() {
      staff.employee("aziz.ombor", "Aziz Karimov", "2026-11-01T10:00:00Z", 1);
      staff.employee("dilnoza.kassa", "Dilnoza", "2026-11-02T10:00:00Z", 1);
      staff.employee("bobur_100", "Bobur", "2026-11-03T10:00:00Z", 1);

      assertThat(logins(employees("query", "KARIM"))).containsExactly("aziz.ombor");
      assertThat(logins(employees("query", ".kas"))).containsExactly("dilnoza.kassa");
      assertThat(logins(employees("query", "r_1"))).containsExactly("bobur_100");
      assertThat(logins(employees("query", "%"))).isEmpty();
      assertThat(logins(employees("limit", "2", "page", "2"))).containsExactly("aziz.ombor");
      assertThat(employees("limit", "2", "page", "2"))
          .bodyJson()
          .extractingPath("$.pagination")
          .isEqualTo(Map.of("page", 2, "limit", 2, "total", 3, "totalPages", 2));
    }

    @Test
    void renamingKeepsTheEmployeeSignedInButANewLoginDoesNot() {
      UUID employee = signedInEmployee();

      MvcTestResult renamed =
          change(
              mvc.patch().uri("/api/admin/employees/" + employee + "/profile"),
              "{\"displayName\":\"Dilnoza Yusupova\",\"login\":\"dilnoza.kassa\",\"expectedVersion\":1,"
                  + REVIEW
                  + "}");

      assertThat(renamed)
          .bodyJson()
          .extractingPath("$.item.displayName")
          .isEqualTo("Dilnoza Yusupova");
      assertThat(renamed).bodyJson().extractingPath("$.item.version").isEqualTo(2);
      assertThat(staff.credentialVersion(employee)).isEqualTo(1);
      assertThat(get("/api/auth/session", STAFF_TOKEN)).hasStatusOk();

      MvcTestResult moved =
          change(
              mvc.patch().uri("/api/admin/employees/" + employee + "/profile"),
              "{\"displayName\":\"Dilnoza Yusupova\",\"login\":\"Dilnoza.Y\",\"expectedVersion\":2,"
                  + REVIEW
                  + "}");

      assertThat(moved).bodyJson().extractingPath("$.item.login").isEqualTo("dilnoza.y");
      assertThat(moved).bodyJson().extractingPath("$.item.version").isEqualTo(3);
      assertThat(staff.credentialVersion(employee)).isEqualTo(2);
      assertError(
          get("/api/auth/session", STAFF_TOKEN),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
      assertThat(signIn("dilnoza.y", IdentityFixture.PASSWORD)).hasStatusOk();
      assertThat(
              jdbc.sql(
                      """
                      SELECT (before ->> 'login') || ' -> ' || (after ->> 'login') || ' '
                          || (after ->> 'sessionsRevoked')
                      FROM audit_log WHERE action = 'EMPLOYEE_PROFILE_UPDATED'
                      ORDER BY (after ->> 'version')::int
                      """)
                  .query(String.class)
                  .list())
          .containsExactly(
              "dilnoza.kassa -> dilnoza.kassa false", "dilnoza.kassa -> dilnoza.y true");
    }

    @Test
    void givingRolesReplacesTheOnesHeldAndEndsTheEmployeesSessions() {
      UUID employee = signedInEmployee();
      UUID old = staff.role("Eski", true, "catalog.read");
      UUID picker = staff.role("Terimchi", true, "orders.pick");
      UUID cashier = staff.role("Kassir", true, "customers.lookup");
      staff.assign(employee, old, admin);

      MvcTestResult result = assign(employee, 1, picker, cashier);

      assertThat(result).hasStatusOk();
      List<String> held = JsonPath.read(body(result), "$.item.roles[*].name");
      assertThat(held).containsExactly("Kassir", "Terimchi");
      assertThat(result).bodyJson().extractingPath("$.item.version").isEqualTo(2);
      assertThat(staff.credentialVersion(employee)).isEqualTo(2);
      assertError(
          get("/api/auth/session", STAFF_TOKEN),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
      assertThat(
              jdbc.sql(
                      """
                      SELECT assigned_by FROM employee_role_assignments
                      WHERE employee_id = ? AND role_id = ?
                      """)
                  .params(employee, picker)
                  .query(UUID.class)
                  .single())
          .isEqualTo(admin);
      assertThat(
              jdbc.sql(
                      """
                      SELECT jsonb_array_length(before -> 'roleIds') || ' -> '
                          || jsonb_array_length(after -> 'roleIds') || ' v' || (after ->> 'version')
                      FROM audit_log WHERE action = 'EMPLOYEE_ROLES_UPDATED'
                      """)
                  .query(String.class)
                  .single())
          .isEqualTo("1 -> 2 v2");

      assertThat(assign(employee, 2))
          .bodyJson()
          .extractingPath("$.item.roles")
          .isEqualTo(List.of());
    }

    @Test
    void onlyActiveExistingRolesCanBeGiven() {
      UUID employee = staff.employee("dilnoza.kassa", "Dilnoza");
      UUID retired = staff.role("Eski", false, "catalog.read");
      UUID active = staff.role("Terimchi", true, "orders.pick");

      for (UUID unavailable : List.of(retired, UUID.randomUUID())) {
        assertError(
            assign(employee, 1, active, unavailable),
            400,
            "ROLE_UNAVAILABLE",
            "Select only active existing roles");
      }
      assertThat(staff.profileVersion(employee)).isEqualTo(1);
      assertThat(
              jdbc.sql("SELECT count(*) FROM employee_role_assignments")
                  .query(Integer.class)
                  .single())
          .isZero();
    }

    @Test
    void refusesTheSameRoleTwiceOrMoreRolesThanFifty() {
      UUID employee = staff.employee("dilnoza.kassa", "Dilnoza");
      UUID role = staff.role("Terimchi", true);
      String fiftyOne =
          String.join(
              ",", IntStream.range(0, 51).mapToObj(n -> "\"" + UUID.randomUUID() + "\"").toList());

      for (String roleIds :
          List.of("\"" + role + "\",\"" + role + "\"", fiftyOne, "\"not-an-id\"", "7")) {
        assertError(
            change(
                mvc.put().uri("/api/admin/employees/" + employee + "/roles"),
                "{\"roleIds\":[%s],\"expectedVersion\":1,%s}".formatted(roleIds, REVIEW)),
            400,
            "INVALID_REQUEST",
            INVALID);
      }
    }

    @Test
    void disablingStopsSignInAndEnablingAllowsItAgain() {
      UUID employee = signedInEmployee();

      MvcTestResult disabled = setEnabled(employee, false, 1);

      assertThat(disabled).bodyJson().extractingPath("$.item.enabled").isEqualTo(false);
      assertThat(disabled).bodyJson().extractingPath("$.item.version").isEqualTo(2);
      assertError(
          get("/api/auth/session", STAFF_TOKEN),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
      assertError(
          signIn("dilnoza.kassa", IdentityFixture.PASSWORD),
          401,
          "INVALID_CREDENTIALS",
          "The credentials are invalid");

      MvcTestResult enabled = setEnabled(employee, true, 2);

      assertThat(enabled).bodyJson().extractingPath("$.item.enabled").isEqualTo(true);
      assertThat(staff.credentialVersion(employee)).isEqualTo(3);
      assertThat(signIn("dilnoza.kassa", IdentityFixture.PASSWORD)).hasStatusOk();
      assertThat(
              jdbc.sql(
                      """
                      SELECT action || ' ' || (before ->> 'enabled') || '->' || (after ->> 'enabled')
                      FROM audit_log WHERE entity_type = 'Employee' ORDER BY (after ->> 'version')::int
                      """)
                  .query(String.class)
                  .list())
          .containsExactly("EMPLOYEE_DISABLED true->false", "EMPLOYEE_ENABLED false->true");
    }

    @Test
    void resettingAPasswordHandsOutATemporaryOne() {
      UUID employee = signedInEmployee();

      MvcTestResult result =
          change(
              mvc.post().uri("/api/admin/employees/" + employee + "/reset-password"),
              "{\"expectedVersion\":1," + REVIEW + "}");
      identity.sync();

      assertThat(result).hasStatusOk();
      String temporaryPassword = JsonPath.read(body(result), "$.temporaryPassword");
      assertThat(result).bodyJson().extractingPath("$.item.mustChangePassword").isEqualTo(true);
      assertThat(result).bodyJson().extractingPath("$.item.version").isEqualTo(2);
      assertError(
          get("/api/auth/session", STAFF_TOKEN),
          401,
          "UNAUTHENTICATED",
          "Authentication is required");
      assertError(
          signIn("dilnoza.kassa", IdentityFixture.PASSWORD),
          401,
          "INVALID_CREDENTIALS",
          "The credentials are invalid");
      assertThat(signIn("dilnoza.kassa", temporaryPassword))
          .bodyJson()
          .extractingPath("$.user.mustChangePassword")
          .isEqualTo(true);
      assertThat(
              jdbc.sql(
                      """
                      SELECT (before ->> 'version') || '->' || (after ->> 'version') || ' '
                          || (after ->> 'mustChangePassword')
                      FROM audit_log WHERE action = 'EMPLOYEE_PASSWORD_RESET'
                      """)
                  .query(String.class)
                  .single())
          .isEqualTo("1->2 true");
      assertThat(
              jdbc.sql(
                      """
                      SELECT count(*) FROM audit_log
                      WHERE after::text LIKE '%argon2%' OR after::text LIKE '%' || ? || '%'
                      """)
                  .param(temporaryPassword)
                  .query(Integer.class)
                  .single())
          .as("neither a password nor its hash is ever written to the record of changes")
          .isZero();
    }

    @Test
    void everyChangeNeedsTheCurrentVersionOfAnExistingEmployee() {
      UUID employee = staff.employee("dilnoza.kassa", "Dilnoza", "2026-11-01T10:00:00Z", 4);
      UUID nobody = UUID.randomUUID();
      String profile =
          "{\"displayName\":\"Yangi\",\"login\":\"yangi.login\",\"expectedVersion\":%d,"
              + REVIEW
              + "}";
      String reset = "{\"expectedVersion\":%d," + REVIEW + "}";

      assertError(
          change(
              mvc.patch().uri("/api/admin/employees/" + employee + "/profile"),
              profile.formatted(3)),
          409,
          "RBAC_STALE",
          STALE);
      assertError(assign(employee, 5), 409, "RBAC_STALE", STALE);
      assertError(setEnabled(employee, false, 1), 409, "RBAC_STALE", STALE);
      assertError(
          change(
              mvc.post().uri("/api/admin/employees/" + employee + "/reset-password"),
              reset.formatted(3)),
          409,
          "RBAC_STALE",
          STALE);
      assertError(
          change(
              mvc.patch().uri("/api/admin/employees/" + nobody + "/profile"), profile.formatted(1)),
          404,
          "NOT_FOUND",
          NOT_FOUND);
      assertError(assign(nobody, 1), 404, "NOT_FOUND", NOT_FOUND);
      assertError(setEnabled(nobody, false, 1), 404, "NOT_FOUND", NOT_FOUND);
      assertError(
          change(
              mvc.post().uri("/api/admin/employees/" + nobody + "/reset-password"),
              reset.formatted(1)),
          404,
          "NOT_FOUND",
          NOT_FOUND);
      assertThat(staff.profileVersion(employee)).isEqualTo(4);
      assertThat(staff.credentialVersion(employee)).isEqualTo(1);
      assertThat(jdbc.sql("SELECT count(*) FROM audit_log").query(Integer.class).single()).isZero();
    }

    @Test
    void anEmployeeAtTheLastVersionNeedsAnOperator() {
      UUID employee =
          staff.employee("dilnoza.kassa", "Dilnoza", "2026-11-01T10:00:00Z", 2147483647);

      assertError(
          setEnabled(employee, false, 2147483647),
          409,
          "RBAC_VERSION_LIMIT",
          "An authorized operator review is required");
    }

    @Test
    void aCustomerIsNotAnEmployeeAndTheAdministratorIsNotOne() {
      UUID customer = identity.customer("+998901234567", "Aziz Karimov");

      for (UUID notAnEmployee : List.of(customer, identity.customerId(customer), admin)) {
        assertError(setEnabled(notAnEmployee, false, 1), 404, "NOT_FOUND", NOT_FOUND);
      }
      assertThat(get("/api/auth/session", ADMIN_TOKEN)).hasStatusOk();
    }

    @Test
    void twoEmployeesCannotShareALogin() {
      staff.employee("dilnoza.kassa", "Dilnoza");

      assertError(
          change(
              mvc.post().uri("/api/admin/employees"),
              "{\"displayName\":\"Boshqa\",\"login\":\"DILNOZA.KASSA\"," + REVIEW + "}"),
          409,
          "ACCOUNT_CONFLICT",
          TAKEN);
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "{\"displayName\":\"Dilnoza\",\"login\":\"di\"",
          "{\"displayName\":\"Dilnoza\",\"login\":\"dilnoza kassa\"",
          "{\"displayName\":\"Dilnoza\",\"login\":\"-dilnoza\"",
          "{\"displayName\":\"  \",\"login\":\"dilnoza\"",
          "{\"displayName\":\"Dil\\tnoza\",\"login\":\"dilnoza\"",
          "{\"displayName\":\"Dilnoza\",\"login\":\"dilnoza\",\"role\":\"ADMIN\"",
          "{\"displayName\":\"Dilnoza\""
        })
    void refusesAnEmployeeItCannotCreate(String start) {
      assertError(
          change(mvc.post().uri("/api/admin/employees"), start + "," + REVIEW + "}"),
          400,
          "INVALID_REQUEST",
          INVALID);
      assertThat(jdbc.sql("SELECT count(*) FROM employees").query(Integer.class).single()).isZero();
    }

    private MvcTestResult employees(String... parameters) {
      MockMvcTester.MockMvcRequestBuilder request =
          mvc.get().uri("/api/admin/employees").cookie(new Cookie(SESSION_COOKIE, ADMIN_TOKEN));
      for (int i = 0; i < parameters.length; i += 2) {
        request.param(parameters[i], parameters[i + 1]);
      }
      return request.exchange();
    }

    private List<String> logins(MvcTestResult result) {
      assertThat(result).hasStatusOk();
      return JsonPath.read(body(result), "$.items[*].login");
    }

    private MvcTestResult assign(UUID employee, int expectedVersion, UUID... roles) {
      String ids =
          String.join(",", List.of(roles).stream().map(role -> "\"" + role + "\"").toList());
      return change(
          mvc.put().uri("/api/admin/employees/" + employee + "/roles"),
          "{\"roleIds\":[%s],\"expectedVersion\":%d,%s}".formatted(ids, expectedVersion, REVIEW));
    }

    private MvcTestResult setEnabled(UUID employee, boolean enabled, int expectedVersion) {
      return change(
          mvc.patch().uri("/api/admin/employees/" + employee + "/enabled"),
          "{\"enabled\":%s,\"expectedVersion\":%d,%s}".formatted(enabled, expectedVersion, REVIEW));
    }
  }

  @Nested
  class TheRecordOfChanges {

    @Test
    void showsWhatWasDoneToAnEmployeeNewestFirst() {
      UUID employee = staff.employee("dilnoza.kassa", "Dilnoza");
      change(
          mvc.patch().uri("/api/admin/employees/" + employee + "/enabled"),
          "{\"enabled\":false,\"expectedVersion\":1,\"reason\":\"Ta’tilda\",\"confirmed\":true}");
      clock.advance(Duration.ofMinutes(1));
      change(
          mvc.patch().uri("/api/admin/employees/" + employee + "/enabled"),
          "{\"enabled\":true,\"expectedVersion\":2,\"reason\":\"Qaytdi\",\"confirmed\":true}");
      identity.sync();

      MvcTestResult result = get("/api/admin/access-history/" + employee, ADMIN_TOKEN);

      assertThat(result).hasStatusOk();
      List<Map<String, Object>> items = JsonPath.read(body(result), "$.items");
      assertThat(items).hasSize(2);
      assertThat(items.get(0))
          .containsOnlyKeys(
              "id",
              "actorId",
              "action",
              "entityType",
              "entityId",
              "reason",
              "before",
              "after",
              "createdAt")
          .containsEntry("actorId", admin.toString())
          .containsEntry("action", "EMPLOYEE_ENABLED")
          .containsEntry("entityType", "Employee")
          .containsEntry("entityId", employee.toString())
          .containsEntry("reason", "Qaytdi")
          .containsEntry("before", Map.of("enabled", false, "version", 2))
          .containsEntry("after", Map.of("enabled", true, "version", 3, "sessionsRevoked", true));
      assertThat((String) items.get(0).get("createdAt"))
          .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z");
      assertThat(items.get(1))
          .containsEntry("action", "EMPLOYEE_DISABLED")
          .containsEntry("reason", "Ta’tilda");
      assertThat(result)
          .bodyJson()
          .extractingPath("$.pagination")
          .isEqualTo(Map.of("page", 1, "limit", 24, "total", 2, "totalPages", 1));
    }

    @Test
    void showsANewRoleWithNothingBeforeIt() {
      String role =
          JsonPath.read(
              body(
                  change(
                      mvc.post().uri("/api/admin/roles"),
                      "{\"name\":\"Terimchi\",\"permissions\":[\"orders.pick\"]," + REVIEW + "}")),
              "$.item.id");

      MvcTestResult result = get("/api/admin/access-history/" + role, ADMIN_TOKEN);

      Map<String, Object> entry = JsonPath.read(body(result), "$.items[0]");
      assertThat(entry)
          .containsEntry("action", "EMPLOYEE_ROLE_CREATED")
          .containsEntry("entityType", "EmployeeRole")
          .containsEntry("before", null)
          .containsEntry(
              "after",
              Map.of(
                  "id",
                  role,
                  "name",
                  "Terimchi",
                  "active",
                  true,
                  "version",
                  1,
                  "permissions",
                  List.of("orders.pick")));
    }

    @Test
    void showsNothingAboutAccountsThatAreNotStaffRecords() {
      UUID employee = signedInEmployee();
      signIn("dilnoza.kassa", IdentityFixture.PASSWORD);

      MvcTestResult ofTheAccount =
          get("/api/admin/access-history/" + staff.userOf(employee), ADMIN_TOKEN);

      assertThat(ofTheAccount).bodyJson().extractingPath("$.items").isEqualTo(List.of());
      assertThat(ofTheAccount).bodyJson().extractingPath("$.pagination.total").isEqualTo(0);
    }

    @Test
    void refusesAnIdThatIsNotOne() {
      assertError(
          get("/api/admin/access-history/not-an-id", ADMIN_TOKEN), 400, "INVALID_REQUEST", INVALID);
    }
  }

  @Nested
  class OnlyTheAdministratorManagesStaff {

    @Test
    void anEmployeeWithEveryPermissionStillCannot() {
      UUID employee = signedInEmployee();
      staff.assign(
          employee, staff.role("Hammasi", true, EVERY_PERMISSION.toArray(String[]::new)), admin);
      Cookie cookie = new Cookie(SESSION_COOKIE, STAFF_TOKEN);

      for (String address :
          List.of(
              "/api/admin/roles",
              "/api/admin/employees",
              "/api/admin/access-history/" + employee)) {
        assertError(
            mvc.get().uri(address).cookie(cookie).exchange(),
            403,
            "FORBIDDEN",
            "Access is forbidden");
      }
      assertError(
          mvc.post()
              .uri("/api/admin/roles")
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_JSON)
              .cookie(cookie)
              .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
              .content("{\"name\":\"O‘zimga\",\"permissions\":[]," + REVIEW + "}")
              .exchange(),
          403,
          "FORBIDDEN",
          "Access is forbidden");
      assertThat(jdbc.sql("SELECT count(*) FROM employee_roles").query(Integer.class).single())
          .isEqualTo(1);
    }

    @Test
    void aChangeNeedsTheSessionsOwnCsrfTokenAndTheShopsOrigin() {
      String role = "{\"name\":\"Terimchi\",\"permissions\":[]," + REVIEW + "}";
      Cookie cookie = new Cookie(SESSION_COOKIE, ADMIN_TOKEN);

      assertError(
          mvc.post()
              .uri("/api/admin/roles")
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_JSON)
              .cookie(cookie)
              .content(role)
              .exchange(),
          403,
          "CSRF_INVALID",
          "The request could not be verified");
      assertError(
          mvc.post()
              .uri("/api/admin/roles")
              .header("Origin", "https://evil.test")
              .contentType(MediaType.APPLICATION_JSON)
              .cookie(cookie)
              .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
              .content(role)
              .exchange(),
          403,
          "ORIGIN_INVALID",
          "The request origin is not allowed");
      assertThat(jdbc.sql("SELECT count(*) FROM employee_roles").query(Integer.class).single())
          .isZero();
    }

    @Test
    void aChangeTakesNoQueryString() {
      assertError(
          mvc.post()
              .uri("/api/admin/roles")
              .param("dryRun", "true")
              .header("Origin", ORIGIN)
              .contentType(MediaType.APPLICATION_JSON)
              .cookie(new Cookie(SESSION_COOKIE, ADMIN_TOKEN))
              .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
              .content("{\"name\":\"Terimchi\",\"permissions\":[]," + REVIEW + "}")
              .exchange(),
          400,
          "INVALID_REQUEST",
          INVALID);
    }
  }

  /** An employee "Dilnoza" (dilnoza.kassa) with a live session under {@link #STAFF_TOKEN}. */
  private UUID signedInEmployee() {
    UUID employee = staff.employee("dilnoza.kassa", "Dilnoza");
    staff.session(staff.userOf(employee), STAFF_TOKEN);
    return employee;
  }

  private MvcTestResult get(String address, String token) {
    MvcTestResult result =
        mvc.get().uri(address).cookie(new Cookie(SESSION_COOKIE, token)).exchange();
    identity.sync();
    return result;
  }

  /** A change the administrator makes, with everything the gate asks for. */
  private MvcTestResult change(MockMvcTester.MockMvcRequestBuilder request, String body) {
    MvcTestResult result =
        request
            .header("Origin", ORIGIN)
            .contentType(MediaType.APPLICATION_JSON)
            .cookie(new Cookie(SESSION_COOKIE, ADMIN_TOKEN))
            .header("X-CSRF-Token", IdentityFixture.CSRF_TOKEN)
            .content(body)
            .exchange();
    identity.sync();
    return result;
  }

  private MvcTestResult signIn(String login, String password) {
    MvcTestResult result =
        mvc.post()
            .uri("/api/auth/login")
            .header("Origin", ORIGIN)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"role\":\"EMPLOYEE\",\"identifier\":\"%s\",\"password\":\"%s\"}"
                    .formatted(login, password))
            .exchange();
    identity.sync();
    return result;
  }

  /** The audit lines about one role or employee, with what the tests compare. */
  private List<Map<String, Object>> audit(String entityId) {
    return jdbc.sql(
            """
            SELECT actor_id, actor_role::text AS actor_role, action, entity_type, reason,
                coalesce(before::text, 'none') AS before, after ->> 'name' AS after_name
            FROM audit_log WHERE entity_id = ? ORDER BY created_at
            """)
        .param(entityId)
        .query()
        .listOfRows();
  }
}
