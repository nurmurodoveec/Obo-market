package uz.obo.platform.testing;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import uz.obo.platform.common.security.Tokens;

/**
 * Writes employees, roles and their sessions for a test the way the system being replaced stores
 * them.
 */
public final class StaffFixture {

  private final JdbcClient jdbc;

  public StaffFixture(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** A role with these permissions, by their stored codes. */
  public UUID role(String name, boolean active, String... permissions) {
    UUID id = UUID.randomUUID();
    jdbc.sql("INSERT INTO employee_roles (id, name, active) VALUES (?, ?, ?)")
        .params(id, name, active)
        .update();
    for (String permission : permissions) {
      jdbc.sql("INSERT INTO employee_role_permissions (role_id, permission) VALUES (?, ?)")
          .params(id, permission)
          .update();
    }
    return id;
  }

  /** An employee created at a known moment, with a staff profile at a known version. */
  public UUID employee(String login, String displayName, String createdAt, int version) {
    UUID user = UUID.randomUUID();
    UUID employee = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO users (id, role, login, password_hash, enabled, must_change_password)
            VALUES (?, 'EMPLOYEE', ?, ?, true, false)
            """)
        .params(user, login, IdentityFixture.PASSWORD_HASH)
        .update();
    jdbc.sql(
            """
            INSERT INTO employees (id, user_id, display_name, created_at, profile_version)
            VALUES (?, ?, ?, ?, ?)
            """)
        .params(employee, user, displayName, Timestamp.from(Instant.parse(createdAt)), version)
        .update();
    return employee;
  }

  public UUID employee(String login, String displayName) {
    return employee(login, displayName, "2026-11-01T10:00:00Z", 1);
  }

  public UUID userOf(UUID employee) {
    return jdbc.sql("SELECT user_id FROM employees WHERE id = ?")
        .param(employee)
        .query(UUID.class)
        .single();
  }

  public void assign(UUID employee, UUID role, UUID assignedBy) {
    jdbc.sql(
            """
            INSERT INTO employee_role_assignments (employee_id, role_id, assigned_by)
            VALUES (?, ?, ?)
            """)
        .params(employee, role, assignedBy)
        .update();
  }

  /** A live session for the account as its credentials are now. */
  public void session(UUID user, String token) {
    jdbc.sql(
            """
            INSERT INTO auth_sessions (token_hash, csrf_token, user_id, credential_version,
                created_at, last_seen_at, expires_at)
            SELECT ?, ?, id, credential_version, now() - interval '5 minutes', now(),
                now() + interval '8 hours'
            FROM users WHERE id = ?
            """)
        .params(Tokens.sha256(token), IdentityFixture.CSRF_TOKEN, user)
        .update();
  }

  public int profileVersion(UUID employee) {
    return jdbc.sql("SELECT profile_version FROM employees WHERE id = ?")
        .param(employee)
        .query(Integer.class)
        .single();
  }

  public int credentialVersion(UUID employee) {
    return jdbc.sql(
            "SELECT credential_version FROM users WHERE id = (SELECT user_id FROM employees WHERE id = ?)")
        .param(employee)
        .query(Integer.class)
        .single();
  }
}
