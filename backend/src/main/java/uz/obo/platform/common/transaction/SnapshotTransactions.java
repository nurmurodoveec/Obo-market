package uz.obo.platform.common.transaction;

import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import uz.obo.platform.common.error.ApplicationException;

/**
 * Runs work that must see one unchanging picture of the database from its first read to its last
 * write (repeatable read): what it checked is still true when it saves. When two such transactions
 * change the same row the database refuses the later one, and the work is run again.
 */
@Component
public class SnapshotTransactions {

  /**
   * How long one attempt may take, as in the running system's catalog management (its {@code
   * timeout: 30_000}). Past it the next statement is refused and the attempt is rolled back; it is
   * not run again.
   */
  static final int TIME_LIMIT_SECONDS = 30;

  private final TransactionTemplate transaction;

  public SnapshotTransactions(PlatformTransactionManager manager) {
    this.transaction = new TransactionTemplate(manager);
    this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    this.transaction.setTimeout(TIME_LIMIT_SECONDS);
  }

  /**
   * A row that already exists is passed on as a {@link
   * org.springframework.dao.DuplicateKeyException}: it is the caller's answer, not a collision.
   *
   * @param work must be safe to run more than once; nothing it did in a refused attempt is kept
   * @param whenBusy what to throw when every attempt collided
   */
  public <T> T run(Supplier<T> work, Supplier<? extends ApplicationException> whenBusy) {
    return Retrying.run(transaction, work, false, whenBusy);
  }
}
