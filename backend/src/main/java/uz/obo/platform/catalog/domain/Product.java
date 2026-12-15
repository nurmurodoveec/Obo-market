package uz.obo.platform.catalog.domain;

import java.util.List;
import java.util.UUID;

/**
 * A product on sale.
 *
 * @param allowedUnits the packages the shop sells it in, in the order the shop listed them
 * @param retailPrices prices for buyers without a wholesale agreement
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
    PriceList retailPrices) {

  public Product {
    allowedUnits = List.copyOf(allowedUnits);
  }

  /** What a guest sees: retail prices for the packages on sale. */
  public Offer retailOffer() {
    return Offer.of(packaging, allowedUnits, retailPrices);
  }
}
