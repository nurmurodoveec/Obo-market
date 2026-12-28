package uz.obo.platform.catalog.infrastructure;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import uz.obo.platform.catalog.domain.CatalogRepository;
import uz.obo.platform.catalog.domain.Category;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.catalog.domain.Product;
import uz.obo.platform.catalog.domain.ProductFilter;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;

@Repository
class JpaCatalogRepository implements CatalogRepository {

  private final CategoryJpaRepository categories;
  private final ProductJpaRepository products;
  private final ProductPriceJpaRepository prices;
  private final CustomerPriceOverrideJpaRepository overrides;
  private final JdbcClient jdbc;

  JpaCatalogRepository(
      CategoryJpaRepository categories,
      ProductJpaRepository products,
      ProductPriceJpaRepository prices,
      CustomerPriceOverrideJpaRepository overrides,
      JdbcClient jdbc) {
    this.categories = categories;
    this.products = products;
    this.prices = prices;
    this.overrides = overrides;
    this.jdbc = jdbc;
  }

  @Override
  public List<Category> findActiveCategories() {
    return categories.findByActiveTrueOrderBySortOrderAscNameRuAscIdAsc().stream()
        .map(CategoryEntity::toDomain)
        .toList();
  }

  @Override
  public PageResult<Product> findProductsOnSale(
      ProductFilter filter, PageQuery page, Optional<UUID> wholesaleCustomerId) {
    Page<ProductEntity> found =
        products.findOnSale(
            filter.categoryId().orElse(null),
            filter.text().map(JpaCatalogRepository::containsPattern).orElse(null),
            PageRequest.of(page.page() - 1, page.limit()));
    return new PageResult<>(
        withBuyerPrices(found.getContent(), wholesaleCustomerId), found.getTotalElements());
  }

  @Override
  public Optional<Product> findProductOnSale(UUID id, Optional<UUID> wholesaleCustomerId) {
    return products
        .findOnSaleById(id)
        .map(entity -> withBuyerPrices(List.of(entity), wholesaleCustomerId).get(0));
  }

  /**
   * Row locks in a fixed order (categories, products, prices, personal prices; each by id), so two
   * checkouts and an administrator editing the same products queue up instead of deadlocking.
   */
  @Override
  public Map<UUID, Product> lockProductsOnSale(Set<UUID> ids, Optional<UUID> wholesaleCustomerId) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    List<UUID> sorted = ids.stream().sorted().toList();
    jdbc.sql(
            """
            SELECT id FROM categories
            WHERE id IN (SELECT category_id FROM products WHERE id IN (:ids))
            ORDER BY id FOR SHARE
            """)
        .param("ids", sorted)
        .query(UUID.class)
        .list();
    jdbc.sql("SELECT id FROM products WHERE id IN (:ids) ORDER BY id FOR UPDATE")
        .param("ids", sorted)
        .query(UUID.class)
        .list();
    jdbc.sql("SELECT id FROM product_prices WHERE product_id IN (:ids) ORDER BY id FOR SHARE")
        .param("ids", sorted)
        .query(UUID.class)
        .list();
    wholesaleCustomerId.ifPresent(customer ->
        jdbc.sql(
                """
                SELECT id FROM customer_price_overrides
                WHERE customer_id = :customer AND product_id IN (:ids)
                ORDER BY id FOR SHARE
                """)
            .param("customer", customer)
            .param("ids", sorted)
            .query(UUID.class)
            .list());

    return withBuyerPrices(products.findOnSaleByIdIn(sorted), wholesaleCustomerId).stream()
        .collect(Collectors.toMap(Product::id, product -> product));
  }

  /**
   * Retail prices for a guest or a customer who is not approved; for an approved customer the
   * wholesale prices, with that customer's personal prices in place of the ones they set.
   */
  private List<Product> withBuyerPrices(
      List<ProductEntity> entities, Optional<UUID> wholesaleCustomerId) {
    if (entities.isEmpty()) {
      return List.of();
    }
    PriceTier tier = wholesaleCustomerId.isPresent() ? PriceTier.WHOLESALE : PriceTier.RETAIL;
    Map<UUID, Map<SaleUnit, Long>> personal = new HashMap<>();
    wholesaleCustomerId.ifPresent(customer ->
        overrides
            .findByCustomerIdAndProductIdIn(
                customer, entities.stream().map(ProductEntity::id).toList())
            .forEach(override ->
                personal
                    .computeIfAbsent(override.productId(), id -> new EnumMap<>(SaleUnit.class))
                    .put(override.unit(), override.specialPriceUzs())));
    return withPrices(entities, tier, personal);
  }

  /** One query for the prices of all the products instead of one per product. */
  private List<Product> withPrices(
      List<ProductEntity> entities, PriceTier tier, Map<UUID, Map<SaleUnit, Long>> personal) {
    if (entities.isEmpty()) {
      return List.of();
    }
    Map<UUID, Map<SaleUnit, Long>> pricesByProduct = new HashMap<>();
    List<UUID> ids = entities.stream().map(ProductEntity::id).toList();
    for (ProductPriceEntity price : prices.findByTierAndProductIdIn(tier, ids)) {
      pricesByProduct
          .computeIfAbsent(price.productId(), id -> new EnumMap<>(SaleUnit.class))
          .put(price.unit(), price.priceUzs());
    }
    try {
      return entities.stream()
          .map(entity ->
              entity.toDomain(
                  priceList(pricesByProduct.getOrDefault(entity.id(), Map.of()))
                      .overlaidWith(priceList(personal.getOrDefault(entity.id(), Map.of())))))
          .toList();
    } catch (ApplicationException invalidRow) {
      // The database constraints rule this out; if they are ever bypassed it is our fault.
      throw new ApplicationException(ErrorCode.CATALOG_DATA_INVALID);
    }
  }

  private static PriceList priceList(Map<SaleUnit, Long> amounts) {
    Map<SaleUnit, Uzs> prices = new EnumMap<>(SaleUnit.class);
    amounts.forEach((unit, amount) -> prices.put(unit, Uzs.of(amount)));
    return new PriceList(prices);
  }

  /** A pattern that finds {@code text} anywhere and treats every character of it literally. */
  private static String containsPattern(String text) {
    return "%" + text.replaceAll("[!%_]", "!$0") + "%";
  }
}
