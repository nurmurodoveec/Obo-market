package uz.obo.platform.identity.infrastructure;

import java.util.Optional;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.identity.domain.Account;
import uz.obo.platform.identity.domain.AccountRepository;
import uz.obo.platform.identity.domain.Role;

@Repository
class JpaAccountRepository implements AccountRepository {

  private final UserJpaRepository users;
  private final AccountMapper mapper;

  JpaAccountRepository(UserJpaRepository users, AccountMapper mapper) {
    this.users = users;
    this.mapper = mapper;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<Account> findBySignInName(Role role, String signInName) {
    Optional<UserEntity> user =
        role == Role.CUSTOMER
            ? users.findByRoleAndPhone(role, signInName)
            : users.findByRoleAndLogin(role, signInName);
    return user.map(mapper::toAccount);
  }
}
