package uz.obo.platform.common.transaction;

import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/**
 * Runs work that must see and leave the database as if nothing else ran at the same time
 * (serializable isolation). The database may refuse such a transaction when it collides with
 * another one; the work is then simply run again, a few times at most.
 */
@Component
public class SerializableTransactions {

  /**
   * How long one attempt may take, as in the running system (its {@code timeout: 20_000}). Past it
   * the next statement is refused and the attempt is rolled back; it is not run again.
   */
  static final int TIME_LIMIT_SECONDS = 20;

  private final TransactionTemplate transaction;

  public SerializableTransactions(PlatformTransactionManager manager) {
    this.transaction = new TransactionTemplate(manager);
    this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
    this.transaction.setTimeout(TIME_LIMIT_SECONDS);
  }

  /**
   * For work where two attempts at the same new row are a collision too (first one wins, the other
   * runs again and finds it).
   *
   * @param work must be safe to run more than once; nothing it did in a refused attempt is kept
   * @throws ApplicationException {@code ORDER_BUSY} when every attempt collided
   */
  public <T> T run(Supplier<T> work) {
    return run(work, true, () -> new ApplicationException(ErrorCode.ORDER_BUSY));
  }

  /**
   * For work where a row that already exists is the caller's answer, not a collision: a {@link
   * DuplicateKeyException} is passed on at once.
   *
   * @param work must be safe to run more than once; nothing it did in a refused attempt is kept
   * @param whenBusy what to throw when every attempt collided
   */
  public <T> T run(Supplier<T> work, Supplier<? extends ApplicationException> whenBusy) {
    return run(work, false, whenBusy);
  }

  /**
   * For work where two attempts at the same new row are a collision, with its own refusal when
   * every attempt collided.
   *
   * @param work must be safe to run more than once; nothing it did in a refused attempt is kept
   * @param whenBusy what to throw when every attempt collided
   */
  public <T> T runAgainOnDuplicates(
      Supplier<T> work, Supplier<? extends ApplicationException> whenBusy) {
    return run(work, true, whenBusy);
  }

  private <T> T run(
      Supplier<T> work,
      boolean duplicateIsCollision,
      Supplier<? extends ApplicationException> whenBusy) {
    return Retrying.run(transaction, work, duplicateIsCollision, whenBusy);
  }
}
