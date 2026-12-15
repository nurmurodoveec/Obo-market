package uz.obo.platform.catalog.api;

import java.util.List;
import java.util.UUID;
import uz.obo.platform.catalog.application.PricedProduct;
import uz.obo.platform.catalog.domain.Offer;
import uz.obo.platform.catalog.domain.PackType;
import uz.obo.platform.catalog.domain.Product;
import uz.obo.platform.catalog.domain.SaleUnit;

/**
 * A product as the shop shows it. {@code nameRu} and {@code nameUz} are never blank: when one is
 * not filled in, it carries the first name that is. {@code nameUzc} and {@code nameEn} are exactly
 * what is stored.
 */
record ProductResponse(
    UUID id,
    String sku,
    String barcode,
    String nameRu,
    String nameUz,
    String nameUzc,
    String nameEn,
    List<SaleUnit> allowedUnits,
    String descriptionRu,
    String descriptionUz,
    UUID categoryId,
    PackType packType,
    int piecesPerBox,
    Integer blocksPerBox,
    Integer piecesPerBlock,
    String imageUrl,
    boolean active,
    Pricing pricing) {

  record Pricing(String currency, List<Price> prices, String informationalPiecePriceUzs) {

    static Pricing from(Offer offer) {
      return new Pricing(
          "UZS",
          offer.prices().stream()
              .map(price -> new Price(price.unit(), price.price().toDecimalString()))
              .toList(),
          offer.informationalPiecePrice().toDecimalString());
    }
  }

  record Price(SaleUnit unit, String priceUzs) {}

  static ProductResponse from(PricedProduct priced) {
    Product product = priced.product();
    return new ProductResponse(
        product.id(),
        product.sku(),
        product.barcode(),
        product.names().ruOrFirstAvailable(),
        product.names().uzOrFirstAvailable(),
        product.names().uzc(),
        product.names().en(),
        product.allowedUnits(),
        product.descriptionRu(),
        product.descriptionUz(),
        product.categoryId(),
        product.packaging().type(),
        product.packaging().piecesPerBox(),
        product.packaging().blocksPerBox(),
        product.packaging().piecesPerBlock(),
        product.imageUrl(),
        true,
        Pricing.from(priced.offer()));
  }
}
