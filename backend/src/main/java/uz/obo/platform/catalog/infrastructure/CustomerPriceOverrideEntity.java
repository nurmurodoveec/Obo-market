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
import uz.obo.platform.common.pack.SaleUnit;

/** A price agreed with one customer for one package of one product. */
@Entity
@Table(name = "customer_price_overrides")
class CustomerPriceOverrideEntity {

  @Id private UUID id;

  @Column(name = "customer_id", nullable = false)
  private UUID customerId;

  @Column(name = "product_id", nullable = false)
  private UUID productId;

  @Enumerated(EnumType.STRING)
  @JdbcTypeCode(SqlTypes.NAMED_ENUM)
  @Column(nullable = false, columnDefinition = "\"SaleUnit\"")
  private SaleUnit unit;

  @Column(name = "special_price_uzs", nullable = false)
  private long specialPriceUzs;

  protected CustomerPriceOverrideEntity() {}

  UUID productId() {
    return productId;
  }

  SaleUnit unit() {
    return unit;
  }

  long specialPriceUzs() {
    return specialPriceUzs;
  }
}
