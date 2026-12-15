package uz.obo.platform.catalog.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import uz.obo.platform.catalog.domain.SaleUnit;

@Entity
@Table(name = "product_prices")
class ProductPriceEntity {

  @Id private UUID id;

  @Column(name = "product_id", nullable = false)
  private UUID productId;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.NAMED_ENUM)
  @Column(nullable = false, columnDefinition = "\"PriceTier\"")
  private PriceTier tier;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.NAMED_ENUM)
  @Column(nullable = false, columnDefinition = "\"SaleUnit\"")
  private SaleUnit unit;

  @Column(name = "price_uzs", nullable = false)
  private long priceUzs;

  protected ProductPriceEntity() {}

  UUID productId() {
    return productId;
  }

  SaleUnit unit() {
    return unit;
  }

  long priceUzs() {
    return priceUzs;
  }
}
