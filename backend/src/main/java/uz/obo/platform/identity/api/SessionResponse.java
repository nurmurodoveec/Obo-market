package uz.obo.platform.identity.api;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import uz.obo.platform.identity.domain.Account;
import uz.obo.platform.identity.domain.Role;
import uz.obo.platform.identity.domain.Session;

/**
 * Who is signed in, and what the browser needs to act for them.
 *
 * @param csrfToken to be sent back in the {@code X-CSRF-Token} header of every changing request
 * @param expiresAt UTC, always with milliseconds, for example {@code 2026-12-15T12:00:00.000Z}
 */
record SessionResponse(User user, String csrfToken, String expiresAt) {

  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  record User(
      UUID id,
      Role role,
      String login,
      String phone,
      boolean enabled,
      boolean mustChangePassword,
      UUID employeeId,
      UUID customerId,
      String displayName,
      boolean wholesaleApproved) {

    /** What may be shown of an account. Its password hash and credential version stay inside. */
    static User of(Account account) {
      return new User(
          account.id(),
          account.role(),
          account.login(),
          account.phone(),
          account.enabled(),
          account.mustChangePassword(),
          account.employeeId(),
          account.customerId(),
          account.displayName(),
          account.wholesaleApproved());
    }
  }

  static SessionResponse from(Session session) {
    return new SessionResponse(
        User.of(session.account()), session.csrfToken(), TIMESTAMP.format(session.expiresAt()));
  }
}
