package uz.obo.platform.catalog.domain.management;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

class PersonalPriceTest {

  private static final Packaging TYPE_A = new Packaging(PackType.A, 720, 12, 60);
  private static final Packaging TYPE_B = new Packaging(PackType.B, 60, null, null);
  private static final String REMOVE_FIRST =
      "Remove incompatible customer prices before changing the packaging type";
  private static final String TOO_CHEAP =
      "Existing customer prices are incompatible with this package size";

  private static void assertRefused(
      List<PersonalPrice> personal, PackType stored, Packaging packaging, String why) {
    assertThatThrownBy(() -> PersonalPrice.requireStillFit(personal, stored, packaging))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(ErrorCode.OVERRIDE_INCOMPATIBLE);
              assertThat(refused.getMessage()).isEqualTo(why);
            });
  }

  private static void assertFits(
      List<PersonalPrice> personal, PackType stored, Packaging packaging) {
    assertThatCode(() -> PersonalPrice.requireStillFit(personal, stored, packaging))
        .doesNotThrowAnyException();
  }

  @Test
  void aProductWithoutPersonalPricesMayChangeAsItLikes() {
    assertFits(List.of(), PackType.A, TYPE_B);
    assertFits(List.of(), PackType.B, TYPE_A);
    assertFits(List.of(), PackType.B, TYPE_B);
  }

  @Test
  void personalPricesDoNotSurviveAChangeOfPackType() {
    List<PersonalPrice> agreed = List.of(new PersonalPrice(SaleUnit.BOX, 180_000));

    assertRefused(agreed, PackType.A, TYPE_B, REMOVE_FIRST);
    assertRefused(agreed, PackType.B, TYPE_A, REMOVE_FIRST);
    assertFits(agreed, PackType.A, TYPE_A);
    assertFits(agreed, PackType.B, TYPE_B);
  }

  @Test
  void theAgreedPriceOfThePackageHoldingThePiecesMustLeaveAPieceWorthOneSom() {
    // type A: the block holds the pieces; 60 pieces need 30 so'm
    assertFits(List.of(new PersonalPrice(SaleUnit.BLOCK, 30)), PackType.A, TYPE_A);
    assertRefused(List.of(new PersonalPrice(SaleUnit.BLOCK, 29)), PackType.A, TYPE_A, TOO_CHEAP);
    assertFits(List.of(new PersonalPrice(SaleUnit.BOX, 1)), PackType.A, TYPE_A);
    // type B: the box does
    assertFits(List.of(new PersonalPrice(SaleUnit.BOX, 30)), PackType.B, TYPE_B);
    assertRefused(List.of(new PersonalPrice(SaleUnit.BOX, 29)), PackType.B, TYPE_B, TOO_CHEAP);
    assertFits(List.of(new PersonalPrice(SaleUnit.PIECE, 1)), PackType.B, TYPE_B);
    // 61 pieces need 31
    Packaging odd = new Packaging(PackType.B, 61, null, null);
    assertFits(List.of(new PersonalPrice(SaleUnit.BOX, 31)), PackType.B, odd);
    assertRefused(List.of(new PersonalPrice(SaleUnit.BOX, 30)), PackType.B, odd, TOO_CHEAP);
    // any one agreement that no longer fits is enough
    assertRefused(
        List.of(new PersonalPrice(SaleUnit.BOX, 16_000), new PersonalPrice(SaleUnit.BOX, 29)),
        PackType.B,
        TYPE_B,
        TOO_CHEAP);
  }

  // --- agreeing a price ---

  private static void assertNotAllowed(
      Packaging packaging, SaleUnit unit, long amount, ErrorCode code, String why) {
    assertThatThrownBy(() -> PersonalPrice.requireAllowed(packaging, unit, Uzs.of(amount)))
        .isInstanceOfSatisfying(
            ApplicationException.class,
            refused -> {
              assertThat(refused.code()).isEqualTo(code);
              assertThat(refused.getMessage()).isEqualTo(why);
            });
  }

  private static void assertAllowed(Packaging packaging, SaleUnit unit, long amount) {
    assertThatCode(() -> PersonalPrice.requireAllowed(packaging, unit, Uzs.of(amount)))
        .doesNotThrowAnyException();
  }

  @Test
  void onlyAPackageTheProductHasItsOwnPriceForCanHaveAPersonalOne() {
    String why = "This product does not support this independent price unit";

    assertAllowed(TYPE_A, SaleUnit.BOX, 180_000);
    assertAllowed(TYPE_A, SaleUnit.BLOCK, 15_000);
    assertNotAllowed(TYPE_A, SaleUnit.PIECE, 300, ErrorCode.UNSUPPORTED_UNIT, why);
    assertAllowed(TYPE_B, SaleUnit.BOX, 15_000);
    assertAllowed(TYPE_B, SaleUnit.PIECE, 300);
    assertNotAllowed(TYPE_B, SaleUnit.BLOCK, 15_000, ErrorCode.UNSUPPORTED_UNIT, why);
  }

  @Test
  void anAgreedPriceMustLeaveAPieceWorthOneSom() {
    String why = "Derived piece price must remain positive";

    // type A: a piece is worked out from the block of 60; under 30 so'm it rounds to nothing
    assertAllowed(TYPE_A, SaleUnit.BLOCK, 30);
    assertNotAllowed(TYPE_A, SaleUnit.BLOCK, 29, ErrorCode.INVALID_MONEY, why);
    // type B: from the box of 60
    assertAllowed(TYPE_B, SaleUnit.BOX, 30);
    assertNotAllowed(TYPE_B, SaleUnit.BOX, 29, ErrorCode.INVALID_MONEY, why);
    // an odd number of pieces: half of 25 is 12.5, so 13 so'm is the least
    Packaging oddBox = new Packaging(PackType.B, 25, null, null);
    assertAllowed(oddBox, SaleUnit.BOX, 13);
    assertNotAllowed(oddBox, SaleUnit.BOX, 12, ErrorCode.INVALID_MONEY, why);
  }

  @Test
  void aPackageNoPieceIsWorkedOutFromMayCostAnything() {
    // the box of a type-A product, and the piece of a type-B one, lead to no other price
    assertAllowed(TYPE_A, SaleUnit.BOX, 1);
    assertAllowed(TYPE_B, SaleUnit.PIECE, 1);
  }
}
