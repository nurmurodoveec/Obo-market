package uz.obo.platform.common.transaction;

import java.util.function.Supplier;
import org.springframework.dao.ConcurrencyFailureException;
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

  private static final int ATTEMPTS = 5;

  private final TransactionTemplate transaction;

  public SerializableTransactions(PlatformTransactionManager manager) {
    this.transaction = new TransactionTemplate(manager);
    this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
  }

  /**
   * @param work must be safe to run more than once; nothing it did in a refused attempt is kept
   * @throws ApplicationException {@code ORDER_BUSY} when every attempt collided
   */
  public <T> T run(Supplier<T> work) {
    for (int attempt = 1; ; attempt++) {
      try {
        return transaction.execute(status -> work.get());
      } catch (ConcurrencyFailureException | DuplicateKeyException collision) {
        if (attempt == ATTEMPTS) {
          throw new ApplicationException(ErrorCode.ORDER_BUSY);
        }
        pause(5L * attempt);
      }
    }
  }

  private static void pause(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      throw new ApplicationException(ErrorCode.ORDER_BUSY);
    }
  }
}
