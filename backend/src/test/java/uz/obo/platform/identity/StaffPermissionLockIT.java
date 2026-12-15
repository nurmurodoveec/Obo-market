package uz.obo.platform.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.StaffAccessService;
import uz.obo.platform.identity.application.StaffAdminService;
import uz.obo.platform.identity.domain.Account;
import uz.obo.platform.identity.domain.Role;
import uz.obo.platform.identity.domain.Session;
import uz.obo.platform.identity.domain.staff.Permission;

/**
 * The lock that orders permission changes against everything that relies on permissions, tried with
 * a second database connection. Not transactional on purpose, and it writes nothing: every call
 * here is made with a session that does not exist, so one that gets past the lock ends in {@code
 * UNAUTHENTICATED}, and one that has to wait runs into the lock timeout instead.
 */
@SpringBootTest
@ActiveProfiles("test")
class StaffPermissionLockIT {

  /** The same number as in the system being replaced; both must wait for each other. */
  private static final long PERMISSION_LOCK = 4_274_260_001L;

  @Autowired DataSource dataSource;
  @Autowired JdbcClient jdbc;
  @Autowired PlatformTransactionManager transactions;
  @Autowired StaffAccessService access;
  @Autowired StaffAdminService administration;

  @Test
  void aChangeWaitsWhileAnyStaffOperationIsInProgress() throws SQLException {
    try (Connection operation = holding("pg_advisory_xact_lock_shared")) {
      assertThat(outcome(() -> administration.createRole(nobody(), "Rol", List.of(), "Sabab")))
          .isEqualTo("waited");
      assertThat(
              outcome(
                  () -> administration.setEnabled(nobody(), UUID.randomUUID(), false, 1, "Sabab")))
          .isEqualTo("waited");
      operation.rollback();
    }
  }

  @Test
  void staffOperationsDoNotWaitForEachOther() throws SQLException {
    try (Connection operation = holding("pg_advisory_xact_lock_shared")) {
      assertThat(outcome(() -> access.requirePermission("no such session", Permission.ORDERS_PICK)))
          .isEqualTo("got past the lock");
      assertThat(outcome(() -> administration.roles(nobody()))).isEqualTo("got past the lock");
      assertThat(outcome(() -> access.access(nobody()))).isEqualTo("got past the lock");
      operation.rollback();
    }
  }

  @Test
  void everyStaffOperationWaitsWhileAChangeIsInProgress() throws SQLException {
    try (Connection change = holding("pg_advisory_xact_lock")) {
      assertThat(outcome(() -> access.requirePermission("no such session", Permission.ORDERS_PICK)))
          .isEqualTo("waited");
      assertThat(outcome(() -> administration.roles(nobody()))).isEqualTo("waited");
      assertThat(outcome(() -> administration.createRole(nobody(), "Rol", List.of(), "Sabab")))
          .isEqualTo("waited");
      change.rollback();
    }
  }

  @Test
  void nothingWaitsOnceTheLockIsFree() {
    assertThat(outcome(() -> administration.createRole(nobody(), "Rol", List.of(), "Sabab")))
        .isEqualTo("got past the lock");
    assertThat(jdbc.sql("SELECT count(*) FROM employee_roles").query(Integer.class).single())
        .isZero();
  }

  /** A second connection inside a transaction that holds the permission lock in this mode. */
  private Connection holding(String lockFunction) throws SQLException {
    Connection connection = dataSource.getConnection();
    connection.setAutoCommit(false);
    try (Statement statement = connection.createStatement()) {
      statement.execute("SELECT " + lockFunction + "(" + PERMISSION_LOCK + ")");
    }
    return connection;
  }

  /**
   * Runs a staff call that may wait at most a moment for a lock, in a transaction that is always
   * rolled back.
   */
  private String outcome(Supplier<?> call) {
    Throwable failure =
        catchThrowable(() ->
            new TransactionTemplate(transactions)
                .execute(status -> {
                  status.setRollbackOnly();
                  jdbc.sql("SET LOCAL lock_timeout = '250ms'").update();
                  return call.get();
                }));
    boolean pastTheLock =
        failure instanceof ApplicationException refused
            && refused.code() == ErrorCode.UNAUTHENTICATED;
    return pastTheLock ? "got past the lock" : "waited";
  }

  /** A session that looks real and is not in the database. */
  private static AuthenticatedSession nobody() {
    Instant now = Instant.now();
    Account account =
        new Account(
            UUID.randomUUID(),
            Role.ADMIN,
            "ghost",
            null,
            null,
            true,
            false,
            1,
            null,
            null,
            "Ghost",
            false);
    return new AuthenticatedSession(
        new Session(
            "0".repeat(64), "c".repeat(43), account, 1, now, now, now.plusSeconds(60), null));
  }
}
