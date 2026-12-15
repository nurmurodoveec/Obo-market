package uz.obo.platform.identity.application;

import uz.obo.platform.identity.domain.Account;

/**
 * An account together with the temporary password just set for it. The password exists in readable
 * form only here, once: the administrator passes it on, and the database keeps its hash.
 */
public record TemporaryAccess(Account account, String temporaryPassword) {

  /** Keeps the password out of logs and error messages. */
  @Override
  public String toString() {
    return "TemporaryAccess[account=" + account.id() + "]";
  }
}
