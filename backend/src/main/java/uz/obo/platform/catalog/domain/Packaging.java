package uz.obo.platform.catalog.domain;

import java.util.List;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * How many pieces a product's packages hold.
 *
 * @param piecesPerBox pieces in one box
 * @param blocksPerBox blocks in one box; type A only, otherwise {@code null}
 * @param piecesPerBlock pieces in one block; type A only, otherwise {@code null}
 */
public record Packaging(
    PackType type, int piecesPerBox, Integer blocksPerBox, Integer piecesPerBlock) {

  public Packaging {
    boolean valid =
        type != null
            && piecesPerBox > 0
            && switch (type) {
              case A ->
                  blocksPerBox != null
                      && piecesPerBlock != null
                      && blocksPerBox > 0
                      && piecesPerBlock > 0
                      && (long) blocksPerBox * piecesPerBlock == piecesPerBox;
              case B -> blocksPerBox == null && piecesPerBlock == null;
            };
    if (!valid) {
      throw new ApplicationException(ErrorCode.INVALID_PACKAGING);
    }
  }

  public static Packaging typeA(int blocksPerBox, int piecesPerBlock) {
    long piecesPerBox = (long) blocksPerBox * piecesPerBlock;
    if (piecesPerBox > Integer.MAX_VALUE) {
      throw new ApplicationException(ErrorCode.INVALID_PACKAGING);
    }
    return new Packaging(PackType.A, (int) piecesPerBox, blocksPerBox, piecesPerBlock);
  }

  public static Packaging typeB(int piecesPerBox) {
    return new Packaging(PackType.B, piecesPerBox, null, null);
  }

  /** The packages this packaging can be sold in, largest first. */
  public List<SaleUnit> saleUnits() {
    return switch (type) {
      case A -> List.of(SaleUnit.BOX, SaleUnit.BLOCK);
      case B -> List.of(SaleUnit.BOX, SaleUnit.PIECE);
    };
  }
}
