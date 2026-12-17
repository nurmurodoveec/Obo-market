package uz.obo.platform.catalog.domain.management;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class CatalogNamesTest {

  @Test
  void aNameInAnyOneLanguageIsAName() {
    assertThat(new CatalogNames("Вафли", "", null, null).hasAny()).isTrue();
    assertThat(new CatalogNames("", "Vafli", null, null).hasAny()).isTrue();
    assertThat(new CatalogNames("", "", "Вафлилар", null).hasAny()).isTrue();
    assertThat(new CatalogNames("", "", null, "Wafers").hasAny()).isTrue();
    assertThat(new CatalogNames(null, null, null, null).hasAny()).isFalse();
    assertThat(new CatalogNames(" ", "\t", "", " ").hasAny()).isFalse();
  }

  @Test
  void somethingNewNeedsItsUzbekName() {
    assertThat(new CatalogNames("Вафли", "", null, null).lacksRequiredUzbek(null)).isTrue();
    assertThat(new CatalogNames("Вафли", " ", null, null).lacksRequiredUzbek(null)).isTrue();
    assertThat(new CatalogNames("Вафли", "Vafli", null, null).lacksRequiredUzbek(null)).isFalse();
  }

  @Test
  void anOldRecordWithoutOneCanBeSavedWhileItsNamesStayAsTheyAre() {
    CatalogNames stored = new CatalogNames("Вафли", "", "Вафлилар", null);

    assertThat(new CatalogNames("Вафли", "", "Вафлилар", null).lacksRequiredUzbek(stored))
        .isFalse();
    // space around a name and "no name" written two ways are not a change
    assertThat(new CatalogNames(" Вафли ", " ", "Вафлилар", "").lacksRequiredUzbek(stored))
        .isFalse();
  }

  @Test
  void changingAnyNameOfSuchARecordNeedsTheUzbekOne() {
    CatalogNames stored = new CatalogNames("Вафли", "", "Вафлилар", "Wafers");

    assertThat(new CatalogNames("Вафли новые", "", "Вафлилар", "Wafers").lacksRequiredUzbek(stored))
        .isTrue();
    assertThat(new CatalogNames("Вафли", "", "Янги", "Wafers").lacksRequiredUzbek(stored)).isTrue();
    assertThat(new CatalogNames("Вафли", "", null, "Wafers").lacksRequiredUzbek(stored)).isTrue();
    assertThat(new CatalogNames("Вафли", "", "Вафлилар", "New").lacksRequiredUzbek(stored))
        .isTrue();
    assertThat(new CatalogNames("Вафли новые", "Yangi", "Янги", "New").lacksRequiredUzbek(stored))
        .isFalse();
  }

  @Test
  void takingTheUzbekNameAwayIsAChangeOfNames() {
    CatalogNames stored = new CatalogNames("Вафли", "Vafli", null, null);

    assertThat(new CatalogNames("Вафли", "", null, null).lacksRequiredUzbek(stored)).isTrue();
    assertThat(new CatalogNames("Вафли", "Vafli", null, null).lacksRequiredUzbek(stored)).isFalse();
  }

  @Test
  void aNameLeftOutOfAChangeIsKeptAndOneSentAsNothingIsCleared() {
    assertThat(CatalogNames.sentOrKept(Optional.empty(), "Вафлилар")).isEqualTo("Вафлилар");
    assertThat(CatalogNames.sentOrKept(Optional.empty(), null)).isNull();
    assertThat(CatalogNames.sentOrKept(Optional.of(Optional.empty()), "Вафлилар")).isNull();
    assertThat(CatalogNames.sentOrKept(Optional.of(Optional.of("Янги")), "Вафлилар"))
        .isEqualTo("Янги");
    assertThat(CatalogNames.sentOrKept(Optional.of(Optional.of("")), "Вафлилар")).isEmpty();
  }

  @Test
  void missingRussianAndUzbekNamesAreStoredAsEmptyText() {
    CatalogNames names = new CatalogNames(null, null, null, null);

    assertThat(names.ru()).isEmpty();
    assertThat(names.uz()).isEmpty();
    assertThat(names.uzc()).isNull();
    assertThat(names.en()).isNull();
  }
}
