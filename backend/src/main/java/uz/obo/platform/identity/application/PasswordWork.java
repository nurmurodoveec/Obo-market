package uz.obo.platform.identity.application;

import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import uz.obo.platform.common.error.ErrorCode;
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
    return run(hashing, ErrorCode.RATE_LIMITED.message());
  }

  /**
   * @param busyMessage what the caller's client is told when every slot is taken
   * @throws RateLimitedException when every slot is taken
   */
  <T> T run(Supplier<T> hashing, String busyMessage) {
    if (!slots.tryAcquire()) {
      throw new RateLimitedException(1, busyMessage);
    }
    try {
      return hashing.get();
    } finally {
      slots.release();
    }
  }
}
