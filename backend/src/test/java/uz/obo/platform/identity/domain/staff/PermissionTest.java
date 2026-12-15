package uz.obo.platform.identity.domain.staff;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PermissionTest {

  @Test
  void everyPermissionHasTheCodeItIsStoredAndSentUnder() {
    assertThat(Arrays.stream(Permission.values()).map(Permission::code))
        .containsExactly(
            "catalog.read",
            "catalog.write",
            "orders.read.own",
            "orders.read.all",
            "orders.create",
            "orders.update",
            "orders.pick",
            "orders.issue",
            "inventory.read",
            "inventory.receive",
            "inventory.writeoff",
            "inventory.adjust",
            "inventory.transfer",
            "locations.manage",
            "customers.lookup",
            "prices.read");
  }

  @Test
  void aCodeIsReadBackExactlyOrNotAtAll() {
    for (Permission permission : Permission.values()) {
      assertThat(Permission.ofCode(permission.code())).contains(permission);
    }
    assertThat(Permission.ofCode("orders.delete")).isEmpty();
    assertThat(Permission.ofCode("ORDERS_PICK")).isEmpty();
    assertThat(Permission.ofCode("Orders.Pick")).isEmpty();
    assertThat(Permission.ofCode("")).isEmpty();
    assertThat(Permission.ofCode(null)).isEmpty();
  }

  @Test
  void theAdministratorIsAllowedEverythingWithoutBeingAnEmployee() {
    StaffAccess administrator = StaffAccess.ofAdministrator();

    assertThat(administrator.headAdministrator()).isTrue();
    assertThat(administrator.employeeId()).isNull();
    assertThat(administrator.permissions()).containsExactly(Permission.values());
    assertThat(Arrays.stream(Permission.values()).allMatch(administrator::allows)).isTrue();
  }

  @Test
  void anEmployeeIsAllowedOnlyWhatIsListed() {
    StaffAccess picker = new StaffAccess(false, UUID.randomUUID(), List.of(Permission.ORDERS_PICK));

    assertThat(picker.allows(Permission.ORDERS_PICK)).isTrue();
    assertThat(picker.allows(Permission.ORDERS_ISSUE)).isFalse();
    assertThat(new StaffAccess(false, UUID.randomUUID(), List.of()).allows(Permission.CATALOG_READ))
        .isFalse();
  }
}
