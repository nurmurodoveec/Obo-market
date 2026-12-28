package uz.obo.platform.common.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.transaction.support.TransactionTemplate;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/**
 * The time limits taken over from the running system, tried on PostgreSQL: a statement that waits
 * for another transaction's lock is cancelled instead of waiting without end, and a transaction
 * past its time is refused its next statement. The lock test lowers the statement limit to one
 * second for its own transaction so that it does not wait five; the application's configuration is
 * used as it is (a context of its own would also take ten more connections).
 *
 * <p>Not transactional on purpose: the lock is held by a second connection. Nothing is written.
 */
@SpringBootTest
@ActiveProfiles("test")
class TimeLimitsIT {

  /** A row every database of this application has: the single row of the shop's settings. */
  private static final String LOCK_A_ROW = "SELECT id FROM shop_settings LIMIT 1 FOR UPDATE";

  @Autowired DataSource dataSource;
  @Autowired JdbcClient jdbc;
  @Autowired PlatformTransactionManager transactions;
  @Autowired SerializableTransactions serializable;

  @Test
  void everyConnectionCancelsAStatementThatTakesTooLong() {
    assertThat(jdbc.sql("SHOW statement_timeout").query(String.class).single()).isEqualTo("5s");
  }

  @Test
  void aStatementWaitingForALockIsCancelledAndNotRunAgain() throws SQLException {
    try (Connection other = dataSource.getConnection()) {
      other.setAutoCommit(false);
      try (Statement holding = other.createStatement()) {
        holding.execute(LOCK_A_ROW);
        int[] attempts = {0};
        Instant begun = Instant.now();

        Throwable refused =
            catchThrowable(() ->
                serializable.run(
                    () -> {
                      attempts[0]++;
                      jdbc.sql("SET LOCAL statement_timeout = 1000").update();
                      return jdbc.sql(LOCK_A_ROW).query(Object.class).list();
                    },
                    () -> new ApplicationException(ErrorCode.ORDER_BUSY)));

        // Cancelled by the database: a failure of the request, not a collision to try again.
        assertThat(refused)
            .isInstanceOf(DataAccessException.class)
            .isNotInstanceOf(ConcurrencyFailureException.class)
            .hasStackTraceContaining("statement timeout");
        assertThat(attempts[0]).isEqualTo(1);
        assertThat(Duration.between(begun, Instant.now()))
            .isBetween(Duration.ofMillis(900), Duration.ofSeconds(4));
      } finally {
        other.rollback();
      }
    }
  }

  @Test
  void aTransactionPastItsTimeIsRefusedItsNextStatement() {
    TransactionTemplate oneSecond = new TransactionTemplate(transactions);
    oneSecond.setTimeout(1);

    Throwable refused =
        catchThrowable(() ->
            oneSecond.executeWithoutResult(status -> {
              jdbc.sql("SELECT pg_sleep(0.6)").query(Object.class).list();
              jdbc.sql("SELECT pg_sleep(0.6)").query(Object.class).list();
              jdbc.sql("SELECT 1").query(Integer.class).single();
            }));

    assertThat(refused)
        .isInstanceOfAny(TransactionTimedOutException.class, DataAccessException.class);
  }

  @Test
  void aTransactionThatNamesNoLimitHasTenSeconds() {
    assertThat(
            ((org.springframework.transaction.support.AbstractPlatformTransactionManager)
                    transactions)
                .getDefaultTimeout())
        .isEqualTo(10);
  }
}
