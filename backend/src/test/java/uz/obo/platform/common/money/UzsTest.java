package uz.obo.platform.common.money;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uz.obo.platform.common.error.ErrorCode;

class UzsTest {

  @ParameterizedTest
  @ValueSource(longs = {0, -1, Long.MIN_VALUE})
  void anAmountMustBePositive(long amount) {
    assertFailsWith(ErrorCode.INVALID_MONEY, () -> Uzs.of(amount));
  }

  @Test
  void multipliesExactly() {
    assertThat(Uzs.of(190_000).times(6)).isEqualTo(Uzs.of(1_140_000));
    assertThat(Uzs.of(Long.MAX_VALUE).times(1)).isEqualTo(Uzs.of(Long.MAX_VALUE));
  }

  @Test
  void refusesATotalBeyondWhatTheDatabaseCanStore() {
    assertFailsWith(ErrorCode.MONEY_OVERFLOW, () -> Uzs.of(Long.MAX_VALUE).times(2));
  }

  @Test
  void refusesANonPositiveQuantity() {
    assertFailsWith(ErrorCode.INVALID_QUANTITY, () -> Uzs.of(100).times(0));
  }

  @Test
  void dividesRoundingHalfUp() {
    assertThat(Uzs.of(16_000).dividedHalfUp(60)).isEqualTo(Uzs.of(267)); // 266.67
    assertThat(Uzs.of(5).dividedHalfUp(2)).isEqualTo(Uzs.of(3)); // 2.5
    assertThat(Uzs.of(4).dividedHalfUp(3)).isEqualTo(Uzs.of(1)); // 1.33
    assertThat(Uzs.of(Long.MAX_VALUE).dividedHalfUp(2))
        .isEqualTo(Uzs.of(4_611_686_018_427_387_904L));
  }

  @Test
  void refusesAShareThatRoundsToNothing() {
    assertFailsWith(ErrorCode.INVALID_MONEY, () -> Uzs.of(1).dividedHalfUp(60));
  }

  @Test
  void isWrittenAsAPlainDecimalString() {
    assertThat(Uzs.of(9_007_199_254_740_993L).toDecimalString()).isEqualTo("9007199254740993");
  }
}
