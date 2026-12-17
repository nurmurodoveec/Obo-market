package uz.obo.platform.catalog.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.obo.platform.catalog.domain.Packaging;
import uz.obo.platform.catalog.domain.management.CustomerPrice;
import uz.obo.platform.catalog.domain.management.PersonalPrice;
import uz.obo.platform.catalog.domain.management.PersonalPrices;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.PackType;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * Personal prices in {@code customer_price_overrides}, one row for each customer, product and
 * package. The audit lines are written in the shape the system being replaced writes them.
 */
@Repository
class JdbcPersonalPrices implements PersonalPrices {

  private static final String PRICES =
      "SELECT id, customer_id, product_id, unit, special_price_uzs, version"
          + " FROM customer_price_overrides";

  private final JdbcClient jdbc;
  private final CatalogAuditLog auditLog;

  JdbcPersonalPrices(JdbcClient jdbc, CatalogAuditLog auditLog) {
    this.jdbc = jdbc;
    this.auditLog = auditLog;
  }

  @Override
  public Optional<List<CustomerPrice>> of(UUID customerId) {
    if (!customerExists(customerId)) {
      return Optional.empty();
    }
    return Optional.of(
        jdbc.sql(PRICES + " WHERE customer_id = :customer ORDER BY product_id, unit LIMIT :most")
            .param("customer", customerId)
            .param("most", MOST_AT_ONCE)
            .query(JdbcPersonalPrices::price)
            .list());
  }

  @Override
  public CustomerPrice agree(
      UUID customerId,
      UUID productId,
      SaleUnit unit,
      Uzs price,
      Optional<Integer> expectedVersion,
      UUID administratorId,
      Instant now) {
    if (!customerExists(customerId)) {
      throw missing();
    }
    Packaging packaging = packagingHeld(productId).orElseThrow(JdbcPersonalPrices::missing);
    PersonalPrice.requireAllowed(packaging, unit, price);
    Optional<CustomerPrice> before = locked(customerId, productId, unit);
    if (!before.map(CustomerPrice::version).equals(expectedVersion)) {
      throw changed();
    }
    CustomerPrice saved =
        before.isPresent()
            ? repriced(before.get(), price, now)
            : added(customerId, productId, packaging.type(), unit, price, now);
    auditLog.record(
        administratorId,
        "CATALOG_OVERRIDE_SET",
        saved.id(),
        before.map(JdbcPersonalPrices::priceAndVersion).orElse(null),
        describe(saved),
        now);
    return saved;
  }

  @Override
  public void withdraw(
      UUID customerId,
      UUID productId,
      SaleUnit unit,
      int expectedVersion,
      UUID administratorId,
      Instant now) {
    CustomerPrice before =
        locked(customerId, productId, unit).orElseThrow(JdbcPersonalPrices::missing);
    if (before.version() != expectedVersion) {
      throw changed();
    }
    jdbc.sql("DELETE FROM customer_price_overrides WHERE id = :id")
        .param("id", before.id())
        .update();
    Map<String, Object> was = new LinkedHashMap<>();
    was.put("customerId", customerId.toString());
    was.put("productId", productId.toString());
    was.put("unit", unit.name());
    was.putAll(priceAndVersion(before));
    auditLog.record(
        administratorId,
        "CATALOG_OVERRIDE_DELETED",
        before.id(),
        was,
        Map.of("deleted", true),
        now);
  }

  private boolean customerExists(UUID customerId) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM customers WHERE id = :id)")
        .param("id", customerId)
        .query(Boolean.class)
        .single();
  }

  /**
   * The product's packaging, which decides the packages that can have a personal price, read by
   * writing to the product's row (nothing in it changes).
   *
   * <p>A plain read would not do. Each transaction works on its own picture of the data: a change
   * of this product's packaging made at the same moment would check the personal prices without
   * seeing this one, and this one would be measured against the packaging of before. Two
   * transactions that write the same row cannot both go on: the database stops whichever comes
   * second, and it is run again on what is true by then.
   */
  private Optional<Packaging> packagingHeld(UUID productId) {
    return jdbc.sql(
            "UPDATE products SET version = version WHERE id = :id"
                + " RETURNING pack_type, pieces_per_box, blocks_per_box, pieces_per_block")
        .param("id", productId)
        .query((row, index) ->
            new Packaging(
                PackType.valueOf(row.getString("pack_type")),
                row.getInt("pieces_per_box"),
                row.getObject("blocks_per_box", Integer.class),
                row.getObject("pieces_per_block", Integer.class)))
        .optional();
  }

  /** The stored price, held until the transaction ends so that nobody changes it meanwhile. */
  private Optional<CustomerPrice> locked(UUID customerId, UUID productId, SaleUnit unit) {
    return jdbc.sql(
            PRICES
                + " WHERE customer_id = :customer AND product_id = :product"
                + " AND unit = CAST(:unit AS \"SaleUnit\") FOR UPDATE")
        .param("customer", customerId)
        .param("product", productId)
        .param("unit", unit.name())
        .query(JdbcPersonalPrices::price)
        .optional();
  }

  private CustomerPrice repriced(CustomerPrice before, Uzs price, Instant now) {
    jdbc.sql(
            """
            UPDATE customer_price_overrides
            SET special_price_uzs = :price, version = version + 1, updated_at = :now
            WHERE id = :id
            """)
        .param("price", price.amount())
        .param("now", Timestamp.from(now))
        .param("id", before.id())
        .update();
    return new CustomerPrice(
        before.id(),
        before.customerId(),
        before.productId(),
        before.unit(),
        price,
        before.version() + 1);
  }

  private CustomerPrice added(
      UUID customerId, UUID productId, PackType packType, SaleUnit unit, Uzs price, Instant now) {
    UUID id = UUID.randomUUID();
    jdbc.sql(
            """
            INSERT INTO customer_price_overrides (id, customer_id, product_id, pack_type, unit,
                special_price_uzs, created_at, updated_at)
            VALUES (:id, :customer, :product, CAST(:packType AS "PackType"),
                CAST(:unit AS "SaleUnit"), :price, :now, :now)
            """)
        .param("id", id)
        .param("customer", customerId)
        .param("product", productId)
        .param("packType", packType.name())
        .param("unit", unit.name())
        .param("price", price.amount())
        .param("now", Timestamp.from(now))
        .update();
    return new CustomerPrice(id, customerId, productId, unit, price, 1);
  }

  private static Map<String, Object> priceAndVersion(CustomerPrice price) {
    Map<String, Object> described = new LinkedHashMap<>();
    described.put("priceUzs", price.price().toDecimalString());
    described.put("version", price.version());
    return described;
  }

  private static Map<String, Object> describe(CustomerPrice price) {
    Map<String, Object> described = new LinkedHashMap<>();
    described.put("id", price.id().toString());
    described.put("customerId", price.customerId().toString());
    described.put("productId", price.productId().toString());
    described.put("unit", price.unit().name());
    described.putAll(priceAndVersion(price));
    return described;
  }

  private static CustomerPrice price(ResultSet row, int index) throws SQLException {
    return new CustomerPrice(
        row.getObject("id", UUID.class),
        row.getObject("customer_id", UUID.class),
        row.getObject("product_id", UUID.class),
        SaleUnit.valueOf(row.getString("unit")),
        Uzs.of(row.getLong("special_price_uzs")),
        row.getInt("version"));
  }

  private static ApplicationException changed() {
    return new ApplicationException(ErrorCode.VERSION_CONFLICT);
  }

  private static ApplicationException missing() {
    return new ApplicationException(ErrorCode.NOT_FOUND, "The catalog record was not found");
  }
}
