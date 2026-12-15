package uz.obo.platform.identity.application;

import uz.obo.platform.identity.domain.Account;
import uz.obo.platform.identity.domain.Session;

/** The session a request arrived with, already checked. */
public record AuthenticatedSession(Session session) {

  public Account account() {
    return session.account();
  }
}
