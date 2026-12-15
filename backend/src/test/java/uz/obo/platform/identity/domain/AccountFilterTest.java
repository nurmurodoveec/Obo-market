package uz.obo.platform.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import uz.obo.platform.identity.domain.AccountFilter.CustomerKind;
import uz.obo.platform.identity.domain.AccountFilter.Order;

class AccountFilterTest {

  @Test
  void anEmptyFilterListsEveryoneNewestFirst() {
    AccountFilter everyone = new AccountFilter(null, null, null, null);

    assertThat(everyone.byName()).isFalse();
    assertThat(everyone.search()).isNull();
    assertThat(new AccountFilter(null, null, Order.NEWEST, null).byName()).isFalse();
  }

  @Test
  void customersCanBeNarrowedByHowTheyBuy() {
    for (CustomerKind kind : CustomerKind.values()) {
      assertThat(new AccountFilter(Role.CUSTOMER, kind, null, null).customerKind()).isEqualTo(kind);
      assertThatIllegalArgumentException()
          .isThrownBy(() -> new AccountFilter(Role.EMPLOYEE, kind, null, null));
      assertThatIllegalArgumentException()
          .isThrownBy(() -> new AccountFilter(null, kind, null, null));
    }
  }

  @Test
  void sortingByNameNeedsOneRoleBecauseNamesLiveInTwoPlaces() {
    assertThat(new AccountFilter(Role.CUSTOMER, null, Order.NAME, null).byName()).isTrue();
    assertThat(new AccountFilter(Role.EMPLOYEE, null, Order.NAME, null).byName()).isTrue();
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new AccountFilter(null, null, Order.NAME, null));
  }

  @Test
  void theAdministratorIsNeverAskedFor() {
    assertThatIllegalArgumentException()
        .isThrownBy(() -> new AccountFilter(Role.ADMIN, null, null, null));
  }

  @Test
  void searchTextIsTrimmedAndBlankMeansNoSearch() {
    assertThat(new AccountFilter(null, null, null, "  aziz ").search()).isEqualTo("aziz");
    assertThat(new AccountFilter(null, null, null, "   ").search()).isNull();
    assertThat(new AccountFilter(null, null, null, "").search()).isNull();
  }
}
