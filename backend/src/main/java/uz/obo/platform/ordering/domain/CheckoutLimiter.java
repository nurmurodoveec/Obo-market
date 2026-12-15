package uz.obo.platform.ordering.domain;

import java.time.Instant;

/** Per-minute limits on checkout requests, per client address and per buyer. */
public interface CheckoutLimiter {

  enum Action {
    CONTEXT(40, 40),
    QUOTE(120, 80),
    SUBMIT(40, 20),
    /** Looking up a guest's order by its public token. */
    PUBLIC(120, 80);

    private final int perAddress;
    private final int perBuyer;

    Action(int perAddress, int perBuyer) {
      this.perAddress = perAddress;
      this.perBuyer = perBuyer;
    }

    public int perAddress() {
      return perAddress;
    }

    public int perBuyer() {
      return perBuyer;
    }
  }

  /**
   * Counts one request against whichever of the two identities is given.
   *
   * @param clientAddress {@code null} to skip the per-address count
   * @param buyerKey what identifies the buyer (a session or context hash); {@code null} to skip
   * @return {@code false} when a limit is exceeded
   */
  boolean allow(Action action, String clientAddress, String buyerKey, Instant now);
}
