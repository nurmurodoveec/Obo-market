package uz.obo.platform.identity.infrastructure;

import java.util.Optional;
import org.springframework.stereotype.Component;
import uz.obo.platform.identity.domain.Account;
import uz.obo.platform.identity.domain.Role;

/** Builds an {@link Account} from a user row and the profile row that goes with its role. */
@Component
class AccountMapper {

  /** The single administrator has no profile row, so no stored display name. */
  private static final String ADMIN_DISPLAY_NAME = "Obo Admin";

  private final CustomerJpaRepository customers;
  private final EmployeeJpaRepository employees;

  AccountMapper(CustomerJpaRepository customers, EmployeeJpaRepository employees) {
    this.customers = customers;
    this.employees = employees;
  }

  Account toAccount(UserEntity user) {
    Optional<CustomerEntity> customer =
        user.role() == Role.CUSTOMER ? customers.findByUserId(user.id()) : Optional.empty();
    Optional<EmployeeEntity> employee =
        user.role() == Role.EMPLOYEE ? employees.findByUserId(user.id()) : Optional.empty();
    String displayName =
        employee
            .map(EmployeeEntity::displayName)
            .or(() -> customer.map(CustomerEntity::displayName))
            .or(() -> Optional.ofNullable(user.login()))
            .orElse(ADMIN_DISPLAY_NAME);
    return new Account(
        user.id(),
        user.role(),
        user.login(),
        user.phone(),
        user.passwordHash(),
        user.enabled(),
        user.mustChangePassword(),
        user.credentialVersion(),
        employee.map(EmployeeEntity::id).orElse(null),
        customer.map(CustomerEntity::id).orElse(null),
        displayName,
        customer.map(CustomerEntity::wholesaleApproved).orElse(false));
  }
}
