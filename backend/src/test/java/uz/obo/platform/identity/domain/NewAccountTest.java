package uz.obo.platform.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import uz.obo.platform.common.contact.PhoneNumber;

class NewAccountTest {

  private static final PhoneNumber PHONE = new PhoneNumber("+998901234567");

  @Test
  void anEmployeeHasALoginAndACustomerHasAPhoneNumber() {
    NewAccount employee = NewAccount.employee("Dilnoza", "dilnoza.kassa", "hash");
    NewAccount customer = NewAccount.customer("Aziz", PHONE, "hash");

    assertThat(employee.role()).isEqualTo(Role.EMPLOYEE);
    assertThat(employee.phone()).isNull();
    assertThat(customer.role()).isEqualTo(Role.CUSTOMER);
    assertThat(customer.login()).isNull();
  }

  @Test
  void noOtherMixtureIsAnAccount() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new NewAccount(Role.EMPLOYEE, "Dilnoza", null, PHONE, "hash"));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new NewAccount(Role.EMPLOYEE, "Dilnoza", "dilnoza", PHONE, "hash"));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new NewAccount(Role.CUSTOMER, "Aziz", "aziz", null, "hash"));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new NewAccount(Role.CUSTOMER, "Aziz", "aziz", PHONE, "hash"));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new NewAccount(Role.ADMIN, "Ikkinchi", "second.owner", null, "hash"));
  }

  @Test
  void itNeedsANameAndAPassword() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> NewAccount.employee("  ", "dilnoza", "hash"));
    assertThatIllegalArgumentException()
        .isThrownBy(() -> NewAccount.employee(null, "dilnoza", "hash"));
    assertThatIllegalArgumentException().isThrownBy(() -> NewAccount.customer("Aziz", PHONE, null));
  }
}
