package uz.obo.platform.identity.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;
import uz.obo.platform.identity.domain.staff.AccessChange;
import uz.obo.platform.identity.domain.staff.CustomerCard;
import uz.obo.platform.identity.domain.staff.Employee;
import uz.obo.platform.identity.domain.staff.Permission;
import uz.obo.platform.identity.domain.staff.StaffDirectory;
import uz.obo.platform.identity.domain.staff.StaffRole;

/**
 * Plain SQL, because every statement here is also a statement of the system being replaced and the
 * two must lock the same rows in the same order while they run side by side: the permission lock,
 * then accounts by id, then the staff profile.
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
class JdbcStaffDirectory implements StaffDirectory {

  /** The advisory lock both systems use to order permission changes. The number is arbitrary. */
  static final long PERMISSION_LOCK = 4_274_260_001L;

  static final String NOT_FOUND_MESSAGE = "The employee or role was not found";

  private static final String ROLES =
      """
      SELECT r.id, r.name, r.active, r.version,
             coalesce(array_agg(p.permission ORDER BY p.permission)
                          FILTER (WHERE p.permission IS NOT NULL),
                      ARRAY[]::varchar[]) AS permissions
      FROM employee_roles r LEFT JOIN employee_role_permissions p ON p.role_id = r.id
      """;

  private static final String EMPLOYEES =
      """
      SELECT e.id, e.user_id, e.display_name, e.profile_version, u.login, u.enabled,
             u.must_change_password, u.credential_version
      FROM employees e JOIN users u ON u.id = e.user_id AND u.role = 'EMPLOYEE'
      """;

  private static final String ACTIVE_CUSTOMERS =
      " FROM customers c JOIN users u ON u.id = c.user_id AND u.role = 'CUSTOMER' AND u.enabled ";

  private static final Pattern LIKE_SPECIAL = Pattern.compile("[\\\\%_]");
  private static final Pattern PHONE_PUNCTUATION = Pattern.compile("[\\s()\\-]");

  private final JdbcClient jdbc;
  private final JsonMapper json;

  JdbcStaffDirectory(JdbcClient jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  /** An employee row with the one thing callers outside must not see. */
  private record Stored(Employee employee, int credentialVersion) {}

  @Override
  public void lockPermissions(boolean forChange) {
    jdbc.sql(
            forChange
                ? "SELECT true FROM pg_advisory_xact_lock(:lock)"
                : "SELECT true FROM pg_advisory_xact_lock_shared(:lock)")
        .param("lock", PERMISSION_LOCK)
        .query(Boolean.class)
        .single();
  }

  @Override
  public List<Permission> permissionsOf(UUID employeeId) {
    List<String> codes =
        jdbc.sql(
                """
                SELECT DISTINCT p.permission FROM employee_role_assignments a
                JOIN employee_roles r ON r.id = a.role_id AND r.active
                JOIN employee_role_permissions p ON p.role_id = r.id
                WHERE a.employee_id = :employee ORDER BY p.permission
                """)
            .param("employee", employeeId)
            .query(String.class)
            .list();
    return codes.stream()
        .map(code ->
            Permission.ofCode(code)
                .orElseThrow(() -> new ApplicationException(ErrorCode.FORBIDDEN)))
        .toList();
  }

  @Override
  public List<StaffRole> roles() {
    return jdbc.sql(ROLES + "GROUP BY r.id ORDER BY lower(r.name), r.id")
        .query((row, index) -> role(row))
        .list();
  }

  @Override
  public StaffRole createRole(
      String name, List<Permission> permissions, String reason, UUID actorId, Instant now) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO employee_roles (id, name, created_at, updated_at)
            VALUES (:id, :name, :now, :now)
            """)
        .param("id", id)
        .param("name", name)
        .param("now", Timestamp.from(now))
        .update();
    grant(id, permissions);
    StaffRole role = role(id).orElseThrow();
    audit(actorId, "EMPLOYEE_ROLE_CREATED", "EmployeeRole", id, reason, null, describe(role), now);
    return role;
  }

  @Override
  public StaffRole updateRole(
      UUID roleId,
      String name,
      List<Permission> permissions,
      boolean active,
      int expectedVersion,
      String reason,
      UUID actorId,
      Instant now) {
    StaffRole before = role(roleId).orElseThrow(JdbcStaffDirectory::notFound);
    requireCurrent(before.version(), expectedVersion);
    List<UUID> holders =
        jdbc.sql(
                """
                SELECT employee_id FROM employee_role_assignments
                WHERE role_id = :role ORDER BY employee_id
                """)
            .param("role", roleId)
            .query(UUID.class)
            .list();
    endSessionsOf(holders, now);
    jdbc.sql(
            """
            UPDATE employee_roles
            SET name = :name, active = :active, version = version + 1, updated_at = :now
            WHERE id = :id
            """)
        .param("name", name)
        .param("active", active)
        .param("now", Timestamp.from(now))
        .param("id", roleId)
        .update();
    jdbc.sql("DELETE FROM employee_role_permissions WHERE role_id = :id")
        .param("id", roleId)
        .update();
    grant(roleId, permissions);
    StaffRole role = role(roleId).orElseThrow();
    Map<String, Object> after = describe(role);
    after.put("affectedEmployeeCount", holders.size());
    after.put("sessionsRevoked", true);
    audit(
        actorId,
        "EMPLOYEE_ROLE_UPDATED",
        "EmployeeRole",
        roleId,
        reason,
        describe(before),
        after,
        now);
    return role;
  }

  @Override
  public PageResult<Employee> employees(Optional<String> search, PageQuery page) {
    String filter =
        search.isPresent() ? " WHERE (e.display_name ILIKE :text OR u.login ILIKE :text)" : "";
    Optional<String> text = search.map(JdbcStaffDirectory::containing);
    List<Stored> rows =
        withText(
                jdbc.sql(
                    EMPLOYEES
                        + filter
                        + " ORDER BY e.created_at DESC, e.id LIMIT :limit OFFSET :offset"),
                text)
            .param("limit", page.limit())
            .param("offset", page.offset())
            .query((row, index) -> stored(row))
            .list();
    long total =
        withText(
                jdbc.sql(
                    """
                    SELECT count(*) FROM employees e
                    JOIN users u ON u.id = e.user_id AND u.role = 'EMPLOYEE'
                    """
                        + filter),
                text)
            .query(Long.class)
            .single();
    return new PageResult<>(withRoles(rows), total);
  }

  @Override
  public Employee createEmployee(
      String displayName,
      String login,
      String passwordHash,
      String reason,
      UUID actorId,
      Instant now) {
    UUID userId = UUID.randomUUID();
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO users (id, role, login, password_hash, enabled, must_change_password,
                credential_version, created_at, updated_at)
            VALUES (:id, 'EMPLOYEE', :login, :hash, true, true, 1, :now, :now)
            """)
        .param("id", userId)
        .param("login", login)
        .param("hash", passwordHash)
        .param("now", Timestamp.from(now))
        .update();
    jdbc.sql(
            """
            INSERT INTO employees (id, user_id, role, display_name, created_at)
            VALUES (:id, :user, 'EMPLOYEE', :name, :now)
            """)
        .param("id", id)
        .param("user", userId)
        .param("name", displayName)
        .param("now", Timestamp.from(now))
        .update();
    Employee employee = employee(id);
    Map<String, Object> after = describe(employee);
    after.put("roleIds", List.of());
    after.put("mustChangePassword", true);
    audit(actorId, "EMPLOYEE_CREATED", "Employee", id, reason, null, after, now);
    return employee;
  }

  @Override
  public Employee updateEmployee(
      UUID employeeId,
      String displayName,
      String login,
      int expectedVersion,
      String reason,
      UUID actorId,
      Instant now) {
    Stored before = lock(employeeId);
    requireCurrent(before.employee().version(), expectedVersion);
    boolean newLogin = !login.equals(before.employee().login());
    if (newLogin) {
      // The login is part of the credentials: whoever is signed in under the old one is out.
      requireRoomForAnotherVersion(before);
      jdbc.sql(
              """
              UPDATE users
              SET login = :login, credential_version = credential_version + 1, updated_at = :now
              WHERE id = :id
              """)
          .param("login", login)
          .param("now", Timestamp.from(now))
          .param("id", before.employee().userId())
          .update();
    }
    jdbc.sql(
            """
            UPDATE employees SET display_name = :name, profile_version = profile_version + 1
            WHERE id = :id
            """)
        .param("name", displayName)
        .param("id", employeeId)
        .update();
    Employee employee = employee(employeeId);
    Map<String, Object> was = new LinkedHashMap<>();
    was.put("displayName", before.employee().displayName());
    was.put("login", before.employee().login());
    was.put("version", before.employee().version());
    Map<String, Object> after = describe(employee);
    after.put("sessionsRevoked", newLogin);
    audit(actorId, "EMPLOYEE_PROFILE_UPDATED", "Employee", employeeId, reason, was, after, now);
    return employee;
  }

  @Override
  public Employee assignRoles(
      UUID employeeId,
      List<String> roleIds,
      int expectedVersion,
      String reason,
      UUID actorId,
      Instant now) {
    Stored before = lock(employeeId);
    requireCurrent(before.employee().version(), expectedVersion);
    List<String> assignable =
        roles().stream().filter(StaffRole::active).map(role -> role.id().toString()).toList();
    if (!assignable.containsAll(roleIds)) {
      throw new ApplicationException(ErrorCode.ROLE_UNAVAILABLE);
    }
    endSessionsOf(List.of(employeeId), now);
    jdbc.sql("DELETE FROM employee_role_assignments WHERE employee_id = :id")
        .param("id", employeeId)
        .update();
    for (String roleId : roleIds.stream().sorted().toList()) {
      jdbc.sql(
              """
              INSERT INTO employee_role_assignments (employee_id, role_id, assigned_by, assigned_at)
              VALUES (:employee, :role, :actor, :now)
              """)
          .param("employee", employeeId)
          .param("role", UUID.fromString(roleId))
          .param("actor", actorId)
          .param("now", Timestamp.from(now))
          .update();
    }
    Employee employee = bumped(employeeId);
    Map<String, Object> was = new LinkedHashMap<>();
    was.put("roleIds", ids(before.employee().roleIds()));
    was.put("version", before.employee().version());
    Map<String, Object> after = new LinkedHashMap<>();
    after.put("roleIds", ids(employee.roleIds()));
    after.put("version", employee.version());
    after.put("sessionsRevoked", true);
    audit(actorId, "EMPLOYEE_ROLES_UPDATED", "Employee", employeeId, reason, was, after, now);
    return employee;
  }

  @Override
  public Employee setEnabled(
      UUID employeeId,
      boolean enabled,
      int expectedVersion,
      String reason,
      UUID actorId,
      Instant now) {
    Stored before = lock(employeeId);
    requireCurrent(before.employee().version(), expectedVersion);
    requireRoomForAnotherVersion(before);
    jdbc.sql(
            """
            UPDATE users
            SET enabled = :enabled, credential_version = credential_version + 1, updated_at = :now
            WHERE id = :id
            """)
        .param("enabled", enabled)
        .param("now", Timestamp.from(now))
        .param("id", before.employee().userId())
        .update();
    Employee employee = bumped(employeeId);
    Map<String, Object> was = new LinkedHashMap<>();
    was.put("enabled", before.employee().enabled());
    was.put("version", before.employee().version());
    Map<String, Object> after = new LinkedHashMap<>();
    after.put("enabled", employee.enabled());
    after.put("version", employee.version());
    after.put("sessionsRevoked", true);
    audit(
        actorId,
        enabled ? "EMPLOYEE_ENABLED" : "EMPLOYEE_DISABLED",
        "Employee",
        employeeId,
        reason,
        was,
        after,
        now);
    return employee;
  }

  @Override
  public Employee resetPassword(
      UUID employeeId,
      String temporaryPasswordHash,
      int expectedVersion,
      String reason,
      UUID actorId,
      Instant now) {
    Stored before = lock(employeeId);
    requireCurrent(before.employee().version(), expectedVersion);
    requireRoomForAnotherVersion(before);
    jdbc.sql(
            """
            UPDATE users
            SET password_hash = :hash, must_change_password = true,
                credential_version = credential_version + 1, updated_at = :now
            WHERE id = :id
            """)
        .param("hash", temporaryPasswordHash)
        .param("now", Timestamp.from(now))
        .param("id", before.employee().userId())
        .update();
    Employee employee = bumped(employeeId);
    Map<String, Object> after = new LinkedHashMap<>();
    after.put("version", employee.version());
    after.put("sessionsRevoked", true);
    after.put("mustChangePassword", true);
    audit(
        actorId,
        "EMPLOYEE_PASSWORD_RESET",
        "Employee",
        employeeId,
        reason,
        Map.of("version", before.employee().version()),
        after,
        now);
    return employee;
  }

  @Override
  public PageResult<AccessChange> history(UUID employeeOrRoleId, PageQuery page) {
    String about =
        " FROM audit_log WHERE entity_type IN ('Employee', 'EmployeeRole') AND entity_id = :id ";
    List<AccessChange> rows =
        jdbc.sql(
                """
                SELECT id, actor_id, action, entity_type, entity_id, reason,
                       before::text AS before, after::text AS after, created_at
                """
                    + about
                    + "ORDER BY created_at DESC, id DESC LIMIT :limit OFFSET :offset")
            .param("id", employeeOrRoleId.toString())
            .param("limit", page.limit())
            .param("offset", page.offset())
            .query((row, index) ->
                new AccessChange(
                    row.getObject("id", UUID.class),
                    row.getObject("actor_id", UUID.class),
                    row.getString("action"),
                    row.getString("entity_type"),
                    row.getString("entity_id"),
                    row.getString("reason"),
                    row.getString("before"),
                    row.getString("after"),
                    row.getTimestamp("created_at").toInstant()))
            .list();
    long total =
        jdbc.sql("SELECT count(*)" + about)
            .param("id", employeeOrRoleId.toString())
            .query(Long.class)
            .single();
    return new PageResult<>(rows, total);
  }

  @Override
  public PageResult<CustomerCard> customers(Optional<String> search, PageQuery page) {
    String filter =
        search.isPresent()
            ? " WHERE (c.display_name ILIKE :text OR u.phone LIKE :phone OR c.id::text = :exact)"
            : "";
    List<CustomerCard> rows =
        matching(
                jdbc.sql(
                    "SELECT c.id, c.display_name, u.phone, c.wholesale_approved"
                        + ACTIVE_CUSTOMERS
                        + filter
                        + " ORDER BY lower(c.display_name), c.id LIMIT :limit OFFSET :offset"),
                search)
            .param("limit", page.limit())
            .param("offset", page.offset())
            .query((row, index) ->
                new CustomerCard(
                    row.getObject("id", UUID.class),
                    row.getString("display_name"),
                    row.getString("phone"),
                    row.getBoolean("wholesale_approved")))
            .list();
    long total =
        matching(jdbc.sql("SELECT count(*)" + ACTIVE_CUSTOMERS + filter), search)
            .query(Long.class)
            .single();
    return new PageResult<>(rows, total);
  }

  /** A phone number is found however it was typed: spaces, brackets and dashes do not count. */
  private static JdbcClient.StatementSpec matching(
      JdbcClient.StatementSpec statement, Optional<String> search) {
    if (search.isEmpty()) {
      return statement;
    }
    String typed = search.get();
    String digits = PHONE_PUNCTUATION.matcher(typed).replaceAll("");
    return statement
        .param("text", containing(typed))
        .param("phone", containing(digits.isEmpty() ? typed : digits))
        .param("exact", typed);
  }

  private static JdbcClient.StatementSpec withText(
      JdbcClient.StatementSpec statement, Optional<String> text) {
    return text.map(value -> statement.param("text", value)).orElse(statement);
  }

  /** A LIKE pattern that finds {@code text} anywhere, taking {@code %} and {@code _} literally. */
  private static String containing(String text) {
    return "%" + LIKE_SPECIAL.matcher(text).replaceAll("\\\\$0") + "%";
  }

  private void grant(UUID roleId, List<Permission> permissions) {
    for (String code : permissions.stream().map(Permission::code).sorted().toList()) {
      jdbc.sql("INSERT INTO employee_role_permissions (role_id, permission) VALUES (:role, :code)")
          .param("role", roleId)
          .param("code", code)
          .update();
    }
  }

  private Optional<StaffRole> role(UUID id) {
    return jdbc.sql(ROLES + "WHERE r.id = :id GROUP BY r.id")
        .param("id", id)
        .query((row, index) -> role(row))
        .optional();
  }

  private static StaffRole role(ResultSet row) throws SQLException {
    List<Permission> permissions =
        Arrays.stream((String[]) row.getArray("permissions").getArray())
            .map(code ->
                Permission.ofCode(code)
                    .orElseThrow(() -> new ApplicationException(ErrorCode.INTERNAL_ERROR)))
            .toList();
    return new StaffRole(
        row.getObject("id", UUID.class),
        row.getString("name"),
        row.getBoolean("active"),
        row.getInt("version"),
        permissions);
  }

  /** Locks the account, then the profile: the order every credential change uses. */
  private Stored lock(UUID employeeId) {
    jdbc.sql(
            """
            SELECT u.id FROM users u JOIN employees e ON e.user_id = u.id
            WHERE e.id = :id ORDER BY u.id FOR UPDATE OF u
            """)
        .param("id", employeeId)
        .query(UUID.class)
        .list();
    jdbc.sql("SELECT id FROM employees WHERE id = :id FOR UPDATE")
        .param("id", employeeId)
        .query(UUID.class)
        .list();
    return withRoles(find(employeeId));
  }

  private Employee employee(UUID employeeId) {
    return withRoles(find(employeeId)).employee();
  }

  /** Marks the employee's record as changed and reads it back. */
  private Employee bumped(UUID employeeId) {
    jdbc.sql("UPDATE employees SET profile_version = profile_version + 1 WHERE id = :id")
        .param("id", employeeId)
        .update();
    return employee(employeeId);
  }

  private Stored find(UUID employeeId) {
    return jdbc.sql(EMPLOYEES + " WHERE e.id = :id")
        .param("id", employeeId)
        .query((row, index) -> stored(row))
        .optional()
        .orElseThrow(JdbcStaffDirectory::notFound);
  }

  private static Stored stored(ResultSet row) throws SQLException {
    return new Stored(
        new Employee(
            row.getObject("id", UUID.class),
            row.getObject("user_id", UUID.class),
            row.getString("display_name"),
            row.getString("login"),
            row.getBoolean("enabled"),
            row.getBoolean("must_change_password"),
            row.getInt("profile_version"),
            List.of()),
        row.getInt("credential_version"));
  }

  private Stored withRoles(Stored stored) {
    return new Stored(withRoles(List.of(stored)).getFirst(), stored.credentialVersion());
  }

  /** Adds to each employee the roles they hold, read with one statement for all of them. */
  private List<Employee> withRoles(List<Stored> rows) {
    if (rows.isEmpty()) {
      return List.of();
    }
    record Held(UUID employeeId, StaffRole.Reference role) {}
    Map<UUID, List<StaffRole.Reference>> held =
        jdbc
            .sql(
                """
                SELECT a.employee_id, r.id, r.name, r.active
                FROM employee_role_assignments a JOIN employee_roles r ON r.id = a.role_id
                WHERE a.employee_id IN (:ids) ORDER BY lower(r.name), r.id
                """)
            .param("ids", rows.stream().map(row -> row.employee().id()).toList())
            .query((row, index) ->
                new Held(
                    row.getObject("employee_id", UUID.class),
                    new StaffRole.Reference(
                        row.getObject("id", UUID.class),
                        row.getString("name"),
                        row.getBoolean("active"))))
            .list()
            .stream()
            .collect(
                Collectors.groupingBy(
                    Held::employeeId, Collectors.mapping(Held::role, Collectors.toList())));
    return rows.stream()
        .map(Stored::employee)
        .map(employee ->
            new Employee(
                employee.id(),
                employee.userId(),
                employee.displayName(),
                employee.login(),
                employee.enabled(),
                employee.mustChangePassword(),
                employee.version(),
                held.getOrDefault(employee.id(), List.of())))
        .toList();
  }

  /**
   * Advances the credential version of each employee's account, which makes the database end all of
   * that account's sessions. Accounts are locked in id order so two changes cannot deadlock.
   */
  private void endSessionsOf(List<UUID> employeeIds, Instant now) {
    if (employeeIds.isEmpty()) {
      return;
    }
    List<Integer> versions =
        jdbc.sql(
                """
                SELECT u.credential_version FROM users u JOIN employees e ON e.user_id = u.id
                WHERE e.id IN (:ids) ORDER BY u.id FOR UPDATE OF u
                """)
            .param("ids", employeeIds)
            .query(Integer.class)
            .list();
    if (versions.contains(Integer.MAX_VALUE)) {
      throw new ApplicationException(ErrorCode.RBAC_VERSION_LIMIT);
    }
    jdbc.sql(
            """
            UPDATE users SET credential_version = credential_version + 1, updated_at = :now
            WHERE id IN (SELECT user_id FROM employees WHERE id IN (:ids))
            """)
        .param("now", Timestamp.from(now))
        .param("ids", employeeIds)
        .update();
  }

  private static void requireCurrent(int version, int expected) {
    if (version != expected) {
      throw new ApplicationException(ErrorCode.RBAC_STALE);
    }
    if (version == Integer.MAX_VALUE) {
      throw new ApplicationException(ErrorCode.RBAC_VERSION_LIMIT);
    }
  }

  private static void requireRoomForAnotherVersion(Stored stored) {
    if (stored.credentialVersion() == Integer.MAX_VALUE) {
      throw new ApplicationException(ErrorCode.RBAC_VERSION_LIMIT);
    }
  }

  private static ApplicationException notFound() {
    return new ApplicationException(ErrorCode.NOT_FOUND, NOT_FOUND_MESSAGE);
  }

  private void audit(
      UUID actorId,
      String action,
      String entityType,
      UUID entityId,
      String reason,
      Map<String, Object> before,
      Map<String, Object> after,
      Instant now) {
    jdbc.sql(
            """
            INSERT INTO audit_log (actor_id, actor_role, action, entity_type, entity_id, reason,
                before, after, created_at)
            VALUES (:actor, 'ADMIN', :action, :type, :entity, :reason,
                CAST(:before AS jsonb), CAST(:after AS jsonb), :now)
            """)
        .param("actor", actorId)
        .param("action", action)
        .param("type", entityType)
        .param("entity", entityId.toString())
        .param("reason", reason)
        .param(
            "before",
            before == null ? null : json.writeValueAsString(before),
            java.sql.Types.VARCHAR)
        .param("after", json.writeValueAsString(after))
        .param("now", Timestamp.from(now))
        .update();
  }

  private static Map<String, Object> describe(StaffRole role) {
    Map<String, Object> described = new LinkedHashMap<>();
    described.put("id", role.id().toString());
    described.put("name", role.name());
    described.put("active", role.active());
    described.put("version", role.version());
    described.put("permissions", role.permissions().stream().map(Permission::code).toList());
    return described;
  }

  private static Map<String, Object> describe(Employee employee) {
    Map<String, Object> described = new LinkedHashMap<>();
    described.put("id", employee.id().toString());
    described.put("userId", employee.userId().toString());
    described.put("displayName", employee.displayName());
    described.put("login", employee.login());
    described.put("enabled", employee.enabled());
    described.put("mustChangePassword", employee.mustChangePassword());
    described.put("version", employee.version());
    List<Map<String, Object>> roles = new ArrayList<>();
    for (StaffRole.Reference role : employee.roles()) {
      Map<String, Object> reference = new LinkedHashMap<>();
      reference.put("id", role.id().toString());
      reference.put("name", role.name());
      reference.put("active", role.active());
      roles.add(reference);
    }
    described.put("roles", roles);
    return described;
  }

  private static List<String> ids(List<UUID> ids) {
    return ids.stream().map(UUID::toString).toList();
  }
}
