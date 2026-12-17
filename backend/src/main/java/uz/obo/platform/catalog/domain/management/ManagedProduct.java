package uz.obo.platform.catalog.domain.management;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * A product as stored, with everything the administrator manages: both price lists, whether it is
 * on sale, and the version a change must name. Unlike a draft it is not checked: records written
 * before today's rules are shown as they are.
 *
 * @param allowedUnits the packages on sale; {@code null} only in the record of a deleted product
 * @param version grows with every change
 */
public record ManagedProduct(
    UUID id,
    String sku,
    String barcode,
    UUID categoryId,
    CatalogNames names,
    String descriptionRu,
    String descriptionUz,
    PackType packType,
    int piecesPerBox,
    Integer blocksPerBox,
    Integer piecesPerBlock,
    String imageUrl,
    boolean active,
    int version,
    Instant createdAt,
    Instant updatedAt,
    List<SaleUnit> allowedUnits,
    PriceList retail,
    PriceList wholesale) {

  public ManagedProduct {
    allowedUnits = allowedUnits == null ? null : List.copyOf(allowedUnits);
  }
}
