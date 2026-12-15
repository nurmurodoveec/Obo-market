package uz.obo.platform.identity.domain;

import java.util.Optional;

public interface AccountRepository {

  /**
   * @param signInName a phone number in stored form for a customer, a login name for staff
   */
  Optional<Account> findBySignInName(Role role, String signInName);
}
