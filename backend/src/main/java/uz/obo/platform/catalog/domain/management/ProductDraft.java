package uz.obo.platform.catalog.domain.management;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * A product as the administrator wants to save it. Creating one checks everything that can be
 * checked without the database: the packaging describes one box, both price lists price exactly the
 * packages this packaging is sold in, and no price is so small that a single piece would cost
 * nothing.
 *
 * @param nameUzc {@link Optional#empty()} to leave the stored Cyrillic name as it is
 * @param nameEn {@link Optional#empty()} to leave the stored English name as it is
 * @param allowedUnits the packages on sale; empty to keep the stored choice, or for something new
 *     every package of the packaging
 */
public record ProductDraft(
    String sku,
    String barcode,
    UUID categoryId,
    String nameRu,
    String nameUz,
    Optional<Optional<String>> nameUzc,
    Optional<Optional<String>> nameEn,
    String descriptionRu,
    String descriptionUz,
    Packaging packaging,
    boolean active,
    PriceList retail,
    PriceList wholesale,
    Optional<List<SaleUnit>> allowedUnits) {

  public ProductDraft {
    allowedUnits = allowedUnits.map(List::copyOf);
    boolean unitsValid =
        allowedUnits
            .map(units ->
                !units.isEmpty()
                    && units.stream().distinct().count() == units.size()
                    && packaging.saleUnits().containsAll(units))
            .orElse(true);
    if (!unitsValid) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    for (PriceList prices : List.of(retail, wholesale)) {
      requireSellable(packaging, prices);
    }
  }

  /** The names as they will be stored, given what is stored now. */
  public CatalogNames namesOver(CatalogNames previous) {
    return new CatalogNames(
        nameRu,
        nameUz,
        CatalogNames.sentOrKept(nameUzc, previous == null ? null : previous.uzc()),
        CatalogNames.sentOrKept(nameEn, previous == null ? null : previous.en()));
  }

  /**
   * A price list fits a packaging when it prices the box, prices the block of a type-A product and
   * only of one, never prices the piece of a type-A product, and leaves a single piece worth at
   * least one so'm after rounding half up.
   */
  private static void requireSellable(Packaging packaging, PriceList prices) {
    boolean typeA = packaging.type() == PackType.A;
    // The package a piece's price is worked out from when nobody set one.
    SaleUnit holdsThePieces = typeA ? SaleUnit.BLOCK : SaleUnit.BOX;
    int pieces = typeA ? packaging.piecesPerBlock() : packaging.piecesPerBox();
    boolean valid =
        prices.has(SaleUnit.BOX)
            && prices.has(SaleUnit.BLOCK) == typeA
            && !(typeA && prices.has(SaleUnit.PIECE))
            && prices.of(holdsThePieces).orElseThrow().amount() >= (pieces + 1L) / 2;
    if (!valid) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
  }
}
