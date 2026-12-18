package uz.obo.platform.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.identity.domain.customer.CustomerProfile;
import uz.obo.platform.identity.domain.customer.CustomerProfiles;
import uz.obo.platform.testing.IdentityFixture;

/**
 * The row locks a change to a customer's profile takes, tried with a second database connection:
 * the account's row, then the profile's, the order sign-in and every other change to an account
 * take. Two that lock in different orders can stop each other for good.
 *
 * <p>Not transactional on purpose: both connections need to see the customer. What it stores it
 * removes again, and the change under test is always rolled back, so it leaves no audit line.
 */
@SpringBootTest
@ActiveProfiles("test")
class CustomerProfileLockIT {

  private static final PhoneNumber PHONE = new PhoneNumber("+998907770022");

  @Autowired DataSource dataSource;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;
  @Autowired PlatformTransactionManager transactions;
  @Autowired CustomerProfiles profiles;

  UUID administrator;
  UUID account;
  UUID customer;

  @BeforeEach
  void storeACustomer() {
    new TransactionTemplate(transactions)
        .executeWithoutResult(status -> {
          IdentityFixture identity = new IdentityFixture(jdbc, entityManager);
          administrator = identity.admin("lock-owner");
          account = identity.customer(PHONE.value(), "Qulf mijozi");
          customer = identity.customerId(account);
        });
  }

  @AfterEach
  void removeWhatWasStored() {
    new TransactionTemplate(transactions)
        .executeWithoutResult(status -> {
          jdbc.sql("DELETE FROM customers WHERE id = ?").param(customer).update();
          jdbc.sql("DELETE FROM users WHERE id IN (?, ?)").params(account, administrator).update();
        });
    assertThat(jdbc.sql("SELECT count(*) FROM audit_log").query(Integer.class).single()).isZero();
  }

  @Test
  void aChangeWaitsForTheAccountsRow() throws SQLException {
    try (Connection other = holding("users", account)) {
      assertThat(change("250ms"))
          .hasMessageContaining("SQL state [55P03]")
          .hasMessageContaining("FROM users WHERE id = ? FOR UPDATE");
      other.rollback();
    }
  }

  @Test
  void aChangeWaitsForTheProfilesRow() throws SQLException {
    try (Connection other = holding("customers", customer)) {
      assertThat(change("250ms"))
          .hasMessageContaining("SQL state [55P03]")
          .hasMessageContaining("FROM customers WHERE id = ? FOR UPDATE");
      other.rollback();
    }
  }

  /** While it waits for the profile's row it already holds the account's: that one came first. */
  @Test
  void aChangeTakesTheAccountsRowBeforeTheProfiles() throws Exception {
    try (Connection other = holding("customers", customer)) {
      CompletableFuture<Throwable> waiting = CompletableFuture.supplyAsync(() -> change("3s"));
      boolean accountHeld = false;
      for (int tries = 0; tries < 100 && !accountHeld && !waiting.isDone(); tries++) {
        Thread.sleep(20);
        accountHeld = isLocked("users", account);
      }
      other.rollback();

      assertThat(accountHeld).isTrue();
      // The profile's row is free now: the change goes through, and is rolled back.
      assertThat(waiting.get(10, TimeUnit.SECONDS)).isNull();
    }
    assertThat(stored()).isEqualTo("Qulf mijozi|1|+998907770022|1");
  }

  @Test
  void readingAProfileWaitsForNothing() throws SQLException {
    try (Connection account = holding("users", this.account);
        Connection profile = holding("customers", customer)) {
      CustomerProfile read =
          new TransactionTemplate(transactions)
              .execute(status -> {
                jdbc.sql("SET LOCAL lock_timeout = '250ms'").update();
                return profiles.find(customer).orElseThrow();
              });

      assertThat(read.displayName()).isEqualTo("Qulf mijozi");
      account.rollback();
      profile.rollback();
    }
  }

  @Test
  void nothingWaitsOnceTheRowsAreFree() {
    assertThat(change("250ms")).isNull();
    assertThat(stored()).isEqualTo("Qulf mijozi|1|+998907770022|1");
  }

  /** A second connection inside a transaction that holds one row of a table. */
  private Connection holding(String table, UUID id) throws SQLException {
    Connection connection = dataSource.getConnection();
    connection.setAutoCommit(false);
    try (Statement statement = connection.createStatement()) {
      statement.execute("SELECT id FROM " + table + " WHERE id = '" + id + "' FOR UPDATE");
    }
    return connection;
  }

  /**
   * Whether some transaction holds the row: asked without waiting, from a connection of its own.
   */
  private boolean isLocked(String table, UUID id) throws SQLException {
    try (Connection connection = dataSource.getConnection();
        Statement statement = connection.createStatement()) {
      connection.setAutoCommit(false);
      try {
        statement.execute("SELECT id FROM " + table + " WHERE id = '" + id + "' FOR UPDATE NOWAIT");
        return false;
      } catch (SQLException held) {
        return "55P03".equals(held.getSQLState());
      } finally {
        connection.rollback();
      }
    }
  }

  /**
   * A change of the name that may wait this long for a lock, in a transaction that is always rolled
   * back.
   *
   * @return what stopped it, or {@code null} when it went through
   */
  private Throwable change(String lockTimeout) {
    return catchThrowable(() ->
        new TransactionTemplate(transactions)
            .executeWithoutResult(status -> {
              status.setRollbackOnly();
              jdbc.sql("SET LOCAL lock_timeout = '" + lockTimeout + "'").update();
              CustomerProfile changed =
                  profiles.change(
                      customer, "Yangi nom", PHONE, 1, "Qulf sinovi", administrator, Instant.now());
              assertThat(changed.version()).isEqualTo(2);
            }));
  }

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
}
