package uz.obo.platform.identity.application;

import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import uz.obo.platform.common.error.RateLimitedException;

/**
 * The one budget for password hashing. Hashing is slow and memory-hungry on purpose, so more than
 * the configured number of operations at once are refused instead of queued, whoever asks.
 */
@Component
class PasswordWork {

  private final Semaphore slots;

  PasswordWork(AuthSettings settings) {
    this.slots = new Semaphore(settings.concurrentPasswordChecks());
  }

  /**
   * @throws RateLimitedException when every slot is taken
   */
  <T> T run(Supplier<T> hashing) {
    if (!slots.tryAcquire()) {
      throw new RateLimitedException(1);
    }
    try {
      return hashing.get();
    } finally {
      slots.release();
    }
  }
}
