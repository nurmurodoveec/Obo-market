package uz.obo.platform.common.transaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

class RetryingTest {

  private static final Supplier<ApplicationException> BUSY =
      () -> new ApplicationException(ErrorCode.CATALOG_BUSY);

  private final RecordingManager manager = new RecordingManager();
  private final SnapshotTransactions snapshots = new SnapshotTransactions(manager);
  private final AtomicInteger attempts = new AtomicInteger();

  @AfterEach
  void clearTheInterruption() {
    Thread.interrupted();
  }

  @Test
  void runsTheWorkOnceInARepeatableReadTransactionAndCommits() {
    String result = snapshots.run(() -> "saved " + attempts.incrementAndGet(), BUSY);

    assertThat(result).isEqualTo("saved 1");
    assertThat(manager.isolation).isEqualTo(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    assertThat(manager.commits).isEqualTo(1);
    assertThat(manager.rollbacks).isZero();
  }

  @Test
  void givesAnAttemptTheTimeTheRunningSystemGivesIt() {
    snapshots.run(() -> "catalog", BUSY);
    assertThat(manager.timeout).isEqualTo(30);

    new SerializableTransactions(manager).run(() -> "order");
    assertThat(manager.isolation).isEqualTo(TransactionDefinition.ISOLATION_SERIALIZABLE);
    assertThat(manager.timeout).isEqualTo(20);
  }

  @Test
  void startsOverWhenTheDatabaseRefusedTheTransactionForCollidingWithAnother() {
    String result =
        snapshots.run(
            () -> {
              if (attempts.incrementAndGet() < 5) {
                throw new CannotAcquireLockException("could not serialize access");
              }
              return "saved";
            },
            BUSY);

    assertThat(result).isEqualTo("saved");
    assertThat(attempts).hasValue(5);
    assertThat(manager.rollbacks).isEqualTo(4);
    assertThat(manager.commits).isEqualTo(1);
  }

  @Test
  void givesUpAfterFiveCollisionsWithTheCallersOwnAnswer() {
    assertThatThrownBy(() ->
            snapshots.run(
                () -> {
                  attempts.incrementAndGet();
                  throw new PessimisticLockingFailureException("deadlock detected");
                },
                BUSY))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            busy -> assertThat(busy.code()).isEqualTo(ErrorCode.CATALOG_BUSY));
    assertThat(attempts).hasValue(5);
    assertThat(manager.commits).isZero();
  }

  @Test
  void aRowThatAlreadyExistsIsTheCallersAnswerNotACollision() {
    assertThatThrownBy(() ->
            snapshots.run(
                () -> {
                  attempts.incrementAndGet();
                  throw new DuplicateKeyException("products_sku_key");
                },
                BUSY))
        .isInstanceOf(DuplicateKeyException.class);
    assertThat(attempts).hasValue(1);
  }

  @Test
  void anAnswerOfTheApplicationIsPassedOnAtOnce() {
    assertThatThrownBy(() ->
            snapshots.run(
                () -> {
                  attempts.incrementAndGet();
                  throw new ApplicationException(ErrorCode.VERSION_CONFLICT);
                },
                BUSY))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> assertThat(refused.code()).isEqualTo(ErrorCode.VERSION_CONFLICT));
    assertThat(attempts).hasValue(1);
    assertThat(manager.rollbacks).isEqualTo(1);
  }

  @Test
  void aCollisionFoundOnlyAtCommitStartsTheWorkOverToo() {
    manager.failCommits = 2;

    String result = snapshots.run(() -> "saved " + attempts.incrementAndGet(), BUSY);

    assertThat(result).isEqualTo("saved 3");
  }

  @Test
  void aThreadToldToStopDoesNotWaitForAnotherAttempt() {
    assertThatThrownBy(() ->
            snapshots.run(
                () -> {
                  attempts.incrementAndGet();
                  Thread.currentThread().interrupt();
                  throw new CannotAcquireLockException("could not serialize access");
                },
                BUSY))
        .isInstanceOf(ApplicationException.class);
    assertThat(attempts).hasValue(1);
    assertThat(Thread.currentThread().isInterrupted()).isTrue();
  }

  @Test
  void tellsABrokenReferenceFromAnyOtherRefusedWrite() {
    assertThat(ConstraintViolations.isBrokenReference(refused("23503"))).isTrue();
    assertThat(ConstraintViolations.isBrokenReference(refused("23514"))).isFalse();
    assertThat(ConstraintViolations.isBrokenReference(refused("P0001"))).isFalse();
    assertThat(ConstraintViolations.isBrokenReference(refused(null))).isFalse();
    assertThat(
            ConstraintViolations.isBrokenReference(new DataIntegrityViolationException("no cause")))
        .isFalse();
  }

  private static DataIntegrityViolationException refused(String sqlState) {
    return new DataIntegrityViolationException(
        "refused", new IllegalStateException(new SQLException("refused", sqlState)));
  }

  /** A transaction manager that only counts what it is asked to do. */
  private static final class RecordingManager implements PlatformTransactionManager {
    int isolation;
    int timeout;
    int commits;
    int rollbacks;
    int failCommits;

    @Override
    public TransactionStatus getTransaction(TransactionDefinition definition) {
      isolation = definition.getIsolationLevel();
      timeout = definition.getTimeout();
      return new SimpleTransactionStatus();
    }

    @Override
    public void commit(TransactionStatus status) {
      if (failCommits > 0) {
        failCommits--;
        throw new CannotAcquireLockException("could not serialize access at commit");
      }
      commits++;
    }

    @Override
    public void rollback(TransactionStatus status) {
      rollbacks++;
    }
  }
}
