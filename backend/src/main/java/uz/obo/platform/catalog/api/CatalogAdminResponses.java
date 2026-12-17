package uz.obo.platform.catalog.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.catalog.domain.management.CustomerPrice;
import uz.obo.platform.catalog.domain.management.ManagedCategory;
import uz.obo.platform.catalog.domain.management.ManagedProduct;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

/** What the catalog management endpoints answer. Contract: {@code api/openapi/catalog.yaml}. */
final class CatalogAdminResponses {

  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private CatalogAdminResponses() {}

  /** The answer to an uploaded picture: the product as it is now. */
  record Uploaded(Product product) {}

  /** The answer to a deletion. */
  record Done(boolean ok) {
    static final Done OK = new Done(true);
  }

  /**
   * A product with everything the administrator manages.
   *
   * @param prices both price lists, as set by hand
   * @param version to be sent back with a change
   */
  record Product(
      UUID id,
      String sku,
      String barcode,
      UUID categoryId,
      String nameRu,
      String nameUz,
      String nameUzc,
      String nameEn,
      String descriptionRu,
      String descriptionUz,
      PackType packType,
      int piecesPerBox,
      Integer blocksPerBox,
      Integer piecesPerBlock,
      String imageUrl,
      boolean active,
      Prices prices,
      List<SaleUnit> allowedUnits,
      int version,
      String createdAt,
      String updatedAt) {

    static Product of(ManagedProduct product) {
      return new Product(
          product.id(),
          product.sku(),
          product.barcode(),
          product.categoryId(),
          product.names().ru(),
          product.names().uz(),
          product.names().uzc(),
          product.names().en(),
          product.descriptionRu(),
          product.descriptionUz(),
          product.packType(),
          product.piecesPerBox(),
          product.blocksPerBox(),
          product.piecesPerBlock(),
          product.imageUrl(),
          product.active(),
          new Prices(TierPrices.of(product.retail()), TierPrices.of(product.wholesale())),
          product.allowedUnits(),
          product.version(),
          TIMESTAMP.format(product.createdAt()),
          TIMESTAMP.format(product.updatedAt()));
    }
  }

  record Prices(TierPrices retail, TierPrices wholesale) {}

  /** One price list: whole so'm as decimal strings; a package without a price is left out. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  record TierPrices(String BOX, String BLOCK, String PIECE) {
    static TierPrices of(PriceList prices) {
      return new TierPrices(
          amount(prices, SaleUnit.BOX),
          amount(prices, SaleUnit.BLOCK),
          amount(prices, SaleUnit.PIECE));
    }

    private static String amount(PriceList prices, SaleUnit unit) {
      return prices.of(unit).map(Uzs::toDecimalString).orElse(null);
    }
  }

  /**
   * @param productCount products in the category, on sale or not
   */
  record Category(
      UUID id,
      String nameRu,
      String nameUz,
      String nameUzc,
      String nameEn,
      int sortOrder,
      boolean active,
      int version,
      long productCount) {

    static Category of(ManagedCategory category) {
      return new Category(
          category.id(),
          category.names().ru(),
          category.names().uz(),
          category.names().uzc(),
          category.names().en(),
          category.sortOrder(),
          category.active(),
          category.version(),
          category.productCount());
    }
  }

  /**
   * A price agreed with one customer.
   *
   * @param priceUzs whole so'm as a decimal string
   * @param version to be sent back with a change
   */
  record PersonalPrice(
      UUID id, UUID customerId, UUID productId, SaleUnit unit, String priceUzs, int version) {

    static PersonalPrice of(CustomerPrice price) {
      return new PersonalPrice(
          price.id(),
          price.customerId(),
          price.productId(),
          price.unit(),
          price.price().toDecimalString(),
          price.version());
    }
  }
}
