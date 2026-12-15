package uz.obo.platform.catalog.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import uz.obo.platform.catalog.domain.PackType;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.catalog.domain.Product;
import uz.obo.platform.catalog.domain.ProductNames;
import uz.obo.platform.catalog.domain.SaleUnit;

@Entity
@Table(name = "products")
class ProductEntity {

  @Id private UUID id;

  @Column(nullable = false)
  private String sku;

  private String barcode;

  @Column(name = "category_id", nullable = false, insertable = false, updatable = false)
  private UUID categoryId;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "category_id")
  private CategoryEntity category;

  @Column(name = "name_ru", nullable = false)
  private String nameRu;

  @Column(name = "name_uz", nullable = false)
  private String nameUz;

  @Column(name = "name_uzc")
  private String nameUzc;

  @Column(name = "name_en")
  private String nameEn;

  @Column(name = "description_ru")
  private String descriptionRu;

  @Column(name = "description_uz")
  private String descriptionUz;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.NAMED_ENUM)
  @Column(name = "pack_type", nullable = false, columnDefinition = "\"PackType\"")
  private PackType packType;

  @Column(name = "pieces_per_box", nullable = false)
  private int piecesPerBox;

  @Column(name = "blocks_per_box")
  private Integer blocksPerBox;

  @Column(name = "pieces_per_block")
  private Integer piecesPerBlock;

  /** {@code null} for products created before the shop could restrict sale units. */
  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "allowed_units", columnDefinition = "\"SaleUnit\"[]")
  private SaleUnit[] allowedUnits;

  @Column(name = "image_url")
  private String imageUrl;

  @Column(nullable = false)
  private boolean active;

  protected ProductEntity() {}

  UUID id() {
    return id;
  }

  Product toDomain(PriceList retailPrices) {
    Packaging packaging = new Packaging(packType, piecesPerBox, blocksPerBox, piecesPerBlock);
    return new Product(
        id,
        sku,
        barcode,
        categoryId,
        new ProductNames(nameUz, nameRu, nameUzc, nameEn),
        descriptionRu,
        descriptionUz,
        packaging,
        allowedUnits == null ? packaging.saleUnits() : List.of(allowedUnits),
        imageUrl,
        retailPrices);
  }
}
