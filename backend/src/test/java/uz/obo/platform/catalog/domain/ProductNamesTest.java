package uz.obo.platform.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ProductNamesTest {

  @Test
  void eachLanguageUsesItsOwnNameWhenItHasOne() {
    ProductNames names = new ProductNames("Shokolad", "Шоколад", "Шоколад (уз)", "Chocolate");

    assertThat(names.uzOrFirstAvailable()).isEqualTo("Shokolad");
    assertThat(names.ruOrFirstAvailable()).isEqualTo("Шоколад");
  }

  @Test
  void aBlankNameFallsBackToUzbekThenRussianThenCyrillicThenEnglish() {
    assertThat(new ProductNames("", "Шоколад", null, "Chocolate").uzOrFirstAvailable())
        .isEqualTo("Шоколад");
    assertThat(new ProductNames("Shokolad", "  ", null, "Chocolate").ruOrFirstAvailable())
        .isEqualTo("Shokolad");
    assertThat(new ProductNames("", "", "Шоколад (уз)", "Chocolate").ruOrFirstAvailable())
        .isEqualTo("Шоколад (уз)");
    assertThat(new ProductNames(null, null, null, "Chocolate").uzOrFirstAvailable())
        .isEqualTo("Chocolate");
  }

  @Test
  void surroundingWhitespaceIsRemoved() {
    assertThat(new ProductNames("  Shokolad ", "", null, null).ruOrFirstAvailable())
        .isEqualTo("Shokolad");
  }

  @Test
  void noNameAtAllGivesAnEmptyString() {
    assertThat(new ProductNames("", " ", null, null).uzOrFirstAvailable()).isEmpty();
  }
}
