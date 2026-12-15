package uz.obo.platform.ordering.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.pack.SaleUnit;

class CartItemTest {

  private static final UUID FIRST = UUID.fromString("10000000-0000-4000-8000-000000000001");
  private static final UUID SECOND = UUID.fromString("20000000-0000-4000-8000-000000000002");

  @Test
  void linesForTheSameProductAndPackageAreAddedUp() {
    List<CartItem> cart =
        CartItem.normalize(
            List.of(
                new CartItem(FIRST, null, SaleUnit.BOX, 2),
                new CartItem(FIRST, null, SaleUnit.BLOCK, 1),
                new CartItem(FIRST, null, SaleUnit.BOX, 3)));

    assertThat(cart)
        .containsExactly(
            new CartItem(FIRST, null, SaleUnit.BLOCK, 1),
            new CartItem(FIRST, null, SaleUnit.BOX, 5));
  }

  @Test
  void theSameCartIsTheSameHoweverTheBrowserOrderedIt() {
    CartItem a = new CartItem(SECOND, null, SaleUnit.PIECE, 4);
    CartItem b = new CartItem(FIRST, null, SaleUnit.BOX, 1);

    assertThat(CartItem.normalize(List.of(a, b))).isEqualTo(CartItem.normalize(List.of(b, a)));
    assertThat(CartItem.normalize(List.of(a, b))).containsExactly(b, a);
  }

  @Test
  void aCombinedQuantityBeyondWhatAnOrderCanHoldIsRefused() {
    assertFailsWith(
        ErrorCode.INVALID_QUANTITY,
        () ->
            CartItem.normalize(
                List.of(
                    new CartItem(FIRST, null, SaleUnit.BOX, Integer.MAX_VALUE),
                    new CartItem(FIRST, null, SaleUnit.BOX, 1))));
  }
}
