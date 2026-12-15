package uz.obo.platform.catalog.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static uz.obo.platform.testing.Failures.assertFailsWith;

import org.junit.jupiter.api.Test;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

class PackagingTest {

  @Test
  void typeAIsSoldByTheBoxAndTheBlock() {
    Packaging packaging = Packaging.typeA(12, 60);

    assertThat(packaging.piecesPerBox()).isEqualTo(720);
    assertThat(packaging.saleUnits()).containsExactly(SaleUnit.BOX, SaleUnit.BLOCK);
  }

  @Test
  void typeBIsSoldByTheBoxAndThePiece() {
    assertThat(Packaging.typeB(60).saleUnits()).containsExactly(SaleUnit.BOX, SaleUnit.PIECE);
  }

  @Test
  void typeANeedsBlocksThatFillTheBoxExactly() {
    assertFailsWith(ErrorCode.INVALID_PACKAGING, () -> new Packaging(PackType.A, 721, 12, 60));
    assertFailsWith(ErrorCode.INVALID_PACKAGING, () -> new Packaging(PackType.A, 720, null, 60));
    assertFailsWith(ErrorCode.INVALID_PACKAGING, () -> new Packaging(PackType.A, 720, 12, null));
    assertFailsWith(ErrorCode.INVALID_PACKAGING, () -> Packaging.typeA(0, 60));
    assertFailsWith(ErrorCode.INVALID_PACKAGING, () -> Packaging.typeA(12, -1));
    assertFailsWith(ErrorCode.INVALID_PACKAGING, () -> Packaging.typeA(Integer.MAX_VALUE, 2));
  }

  @Test
  void typeBHasNoBlocks() {
    assertFailsWith(ErrorCode.INVALID_PACKAGING, () -> new Packaging(PackType.B, 60, 12, null));
    assertFailsWith(ErrorCode.INVALID_PACKAGING, () -> new Packaging(PackType.B, 60, null, 5));
    assertFailsWith(ErrorCode.INVALID_PACKAGING, () -> Packaging.typeB(0));
    assertFailsWith(ErrorCode.INVALID_PACKAGING, () -> Packaging.typeB(-1));
  }

  @Test
  void aPackTypeIsRequired() {
    assertFailsWith(ErrorCode.INVALID_PACKAGING, () -> new Packaging(null, 60, null, null));
  }
}
