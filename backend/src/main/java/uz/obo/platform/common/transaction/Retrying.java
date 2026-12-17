package uz.obo.platform.common.transaction;

import java.util.function.Supplier;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;
import uz.obo.platform.common.error.ApplicationException;

/**
 * Runs a transaction again when the database refused it because it collided with another one. Such
 * a refusal leaves nothing behind, so the work can simply start over, a few times at most.
 */
final class Retrying {

  private static final int ATTEMPTS = 5;

  private Retrying() {}

  /**
   * @param work must be safe to run more than once
   * @param duplicateIsCollision whether a row that already exists means "someone else was first,
   *     look again" (true) or is the caller's answer and is passed on at once (false)
   * @param whenBusy what to throw when every attempt collided
   */
  static <T> T run(
      TransactionTemplate transaction,
      Supplier<T> work,
      boolean duplicateIsCollision,
      Supplier<? extends ApplicationException> whenBusy) {
    for (int attempt = 1; ; attempt++) {
      try {
        return transaction.execute(status -> work.get());
      } catch (ConcurrencyFailureException | DuplicateKeyException collision) {
        if (collision instanceof DuplicateKeyException && !duplicateIsCollision) {
          throw collision;
        }
        if (attempt == ATTEMPTS) {
          throw whenBusy.get();
        }
        pause(5L * attempt, whenBusy);
      }
    }
  }

  private static void pause(long millis, Supplier<? extends ApplicationException> whenBusy) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw whenBusy.get();
    }
  }
}
