package uz.obo.platform.testing;

import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import uz.obo.platform.common.security.Tokens;

/**
 * Writes accounts and sessions for a test the way the system being replaced stores them, so the
 * tests also prove that this backend accepts that system's rows.
 */
public final class IdentityFixture {

  public static final String PASSWORD = "Correct-Horse-7-Battery";

  /** Argon2id hash of {@link #PASSWORD}, produced by the system being replaced. */
  public static final String PASSWORD_HASH =
      "$argon2id$v=19$m=65536,p=1,t=3$MDEyMzQ1Njc4OWFiY2RlZg"
          + "$lR49/ZNlNzsREsnm2/G3AcNIS2qckLD7auWsepm6x/8";

  public static final String SESSION_TOKEN = "s".repeat(43);
  public static final String CSRF_TOKEN = "c".repeat(43);

  private final JdbcClient jdbc;
  private final EntityManager entityManager;

  public IdentityFixture(JdbcClient jdbc, EntityManager entityManager) {
    this.jdbc = jdbc;
    this.entityManager = entityManager;
  }

  public UUID customer(String phone, String displayName) {
    UUID user = user("CUSTOMER", null, phone, true, false);
    jdbc.sql("INSERT INTO customers (user_id, display_name) VALUES (?, ?)")
        .params(user, displayName)
        .update();
    return user;
  }

  /**
   * A customer whose profile and credentials have already been changed that many times; for what
   * happens when a version cannot go up any more.
   */
  public UUID customer(
      String phone, String displayName, int profileVersion, int credentialVersion) {
    UUID user = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO users (id, role, phone, password_hash, enabled, must_change_password,
                credential_version)
            VALUES (?, 'CUSTOMER', ?, ?, true, false, ?)
            """)
        .params(user, phone, PASSWORD_HASH, credentialVersion)
        .update();
    jdbc.sql("INSERT INTO customers (user_id, display_name, profile_version) VALUES (?, ?, ?)")
        .params(user, displayName, profileVersion)
        .update();
    return user;
  }

  public UUID employee(String login, String displayName) {
    UUID user = user("EMPLOYEE", login, null, true, false);
    jdbc.sql("INSERT INTO employees (user_id, display_name) VALUES (?, ?)")
        .params(user, displayName)
        .update();
    return user;
  }

  public UUID admin(String login) {
    return user("ADMIN", login, null, true, false);
  }

  /** A customer an administrator created and who has not yet replaced the temporary password. */
  public UUID customerWithTemporaryPassword(String phone) {
    UUID user = user("CUSTOMER", null, phone, true, true);
    jdbc.sql("INSERT INTO customers (user_id, display_name) VALUES (?, ?)")
        .params(user, "Yangi mijoz")
        .update();
    return user;
  }

  /** The customer profile behind a customer's account. */
  public UUID customerId(UUID user) {
    return jdbc.sql("SELECT id FROM customers WHERE user_id = ?")
        .param(user)
        .query(UUID.class)
        .single();
  }

  /** What an administrator does to give a customer wholesale prices. */
  public void approveWholesale(UUID user) {
    jdbc.sql("UPDATE customers SET wholesale_approved = true WHERE user_id = ?")
        .param(user)
        .update();
    sync();
  }

  /** Disabling is a credential change: the database ends the account's sessions with it. */
  public void disable(UUID user) {
    jdbc.sql(
            """
            UPDATE users SET enabled = false, credential_version = credential_version + 1
            WHERE id = ?
            """)
        .param(user)
        .update();
    sync();
  }

  /** A session that started {@code age} ago and was last used {@code idle} ago. */
  public void session(UUID user, String token, Duration age, Duration idle) {
    Instant now = Instant.now();
    Instant created = now.minus(age);
    jdbc.sql(
            """
            INSERT INTO auth_sessions (token_hash, csrf_token, user_id, credential_version,
                created_at, last_seen_at, expires_at)
            VALUES (?, ?, ?, 1, ?, ?, ?)
            """)
        .params(
            Tokens.sha256(token),
            CSRF_TOKEN,
            user,
            Timestamp.from(created),
            Timestamp.from(now.minus(idle)),
            Timestamp.from(created.plus(Duration.ofHours(8))))
        .update();
  }

  /** A live session with {@link #SESSION_TOKEN} and {@link #CSRF_TOKEN}. */
  public void liveSession(UUID user) {
    session(user, SESSION_TOKEN, Duration.ofHours(1), Duration.ofMinutes(5));
  }

  /**
   * Makes rows written through the application visible to plain SQL and forgets what the
   * application has loaded, as happens between two real requests.
   */
  public void sync() {
    entityManager.flush();
    entityManager.clear();
  }

  /** Makes the database run its deferred integrity checks now instead of at commit. */
  public void verifyIntegrity() {
    jdbc.sql("SET CONSTRAINTS ALL IMMEDIATE").update();
    jdbc.sql("SET CONSTRAINTS ALL DEFERRED").update();
  }

  private UUID user(
      String role, String login, String phone, boolean enabled, boolean mustChangePassword) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO users (id, role, login, phone, password_hash, enabled,
                must_change_password)
            VALUES (?, CAST(? AS "UserRole"), ?, ?, ?, ?, ?)
            """)
        .params(id, role, login, phone, PASSWORD_HASH, enabled, mustChangePassword)
        .update();
    return id;
  }
}
