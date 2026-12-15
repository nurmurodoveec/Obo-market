package uz.obo.platform.identity.domain;

import java.time.Instant;
import java.util.UUID;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;

/**
 * The accounts of customers and employees, as the administrator manages them. The administrator's
 * own account is not part of it: it is neither listed nor changed here.
 *
 * <p>Every change runs inside the caller's transaction, locks the account it changes and writes a
 * line to the audit log in the name of {@code actor}.
 */
public interface AccountDirectory {

  PageResult<Account> list(AccountFilter filter, PageQuery page);

  /**
   * @throws uz.obo.platform.common.error.ApplicationException {@code ACCOUNT_CONFLICT} when the
   *     login or phone number already has an account
   */
  Account create(NewAccount account, Account actor, Instant now);

  /**
   * Lets an account sign in, or stops it. Either way every session of the account ends. Does
   * nothing when the account is already in the wanted state.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code ACCOUNT_NOT_FOUND}
   */
  Account setEnabled(UUID accountId, boolean enabled, Account actor, Instant now);

  /**
   * Grants or withdraws a customer's wholesale prices. The customer stays signed in.
   *
   * @param expected what the administrator saw before deciding
   * @throws uz.obo.platform.common.error.ApplicationException {@code ACCOUNT_NOT_FOUND} when there
   *     is no such customer; {@code ACCOUNT_STALE} when someone changed the approval meanwhile
   */
  Account setWholesaleApproved(
      UUID accountId, boolean approved, boolean expected, Account actor, Instant now);

  /**
   * Replaces the password with a temporary one. Every session of the account ends, and its owner
   * must choose a new password at the next sign-in.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code ACCOUNT_NOT_FOUND}
   */
  Account resetPassword(UUID accountId, String temporaryPasswordHash, Account actor, Instant now);
}
