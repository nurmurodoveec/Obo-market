package uz.obo.platform.catalog.domain;

import java.util.List;
import java.util.UUID;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * A product on sale.
 *
 * @param allowedUnits the packages the shop sells it in, in the order the shop listed them
 * @param prices the price list of the buyer the product was loaded for: retail for a guest,
 *     wholesale with personal prices on top for an approved customer
 */
public record Product(
    UUID id,
    String sku,
    String barcode,
    UUID categoryId,
    ProductNames names,
    String descriptionRu,
    String descriptionUz,
    Packaging packaging,
    List<SaleUnit> allowedUnits,
    String imageUrl,
    PriceList prices) {

  public Product {
    allowedUnits = List.copyOf(allowedUnits);
  }

  /** What the buyer sees: the packages on sale at their prices. */
  public Offer offer() {
    return Offer.of(packaging, allowedUnits, prices);
  }
}
