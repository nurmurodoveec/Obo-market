package uz.obo.platform.identity.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.identity.domain.Account;
import uz.obo.platform.identity.domain.Role;
import uz.obo.platform.identity.domain.Session;

/**
 * The session a request arrived with, already checked. Other modules read who is signed in through
 * the methods of this type, never through the identity module's own model.
 */
public record AuthenticatedSession(Session session) {

  public Account account() {
    return session.account();
  }

  public UUID userId() {
    return session.account().id();
  }

  public boolean isCustomer() {
    return session.account().role() == Role.CUSTOMER;
  }

  /** The customer profile; empty for staff. */
  public Optional<UUID> customerId() {
    return Optional.ofNullable(session.account().customerId());
  }

  /** Whether an administrator granted this customer wholesale prices. */
  public boolean wholesaleApproved() {
    return session.account().wholesaleApproved();
  }

  public String tokenHash() {
    return session.tokenHash();
  }

  public String csrfToken() {
    return session.csrfToken();
  }

  public int credentialVersion() {
    return session.credentialVersion();
  }

  public Instant expiresAt() {
    return session.expiresAt();
  }
}
