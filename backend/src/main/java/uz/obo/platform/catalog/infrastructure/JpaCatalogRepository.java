package uz.obo.platform.catalog.infrastructure;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import uz.obo.platform.catalog.domain.CatalogRepository;
import uz.obo.platform.catalog.domain.Category;
import uz.obo.platform.catalog.domain.PriceList;
import uz.obo.platform.catalog.domain.Product;
import uz.obo.platform.catalog.domain.ProductFilter;
import uz.obo.platform.catalog.domain.SaleUnit;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;

@Repository
class JpaCatalogRepository implements CatalogRepository {

  private final CategoryJpaRepository categories;
  private final ProductJpaRepository products;
  private final ProductPriceJpaRepository prices;

  JpaCatalogRepository(
      CategoryJpaRepository categories,
      ProductJpaRepository products,
      ProductPriceJpaRepository prices) {
    this.categories = categories;
    this.products = products;
    this.prices = prices;
  }

  @Override
  public List<Category> findActiveCategories() {
    return categories.findByActiveTrueOrderBySortOrderAscNameRuAscIdAsc().stream()
        .map(CategoryEntity::toDomain)
        .toList();
  }

  @Override
  public PageResult<Product> findProductsOnSale(ProductFilter filter, PageQuery page) {
    Page<ProductEntity> found =
        products.findOnSale(
            filter.categoryId().orElse(null),
            filter.text().map(JpaCatalogRepository::containsPattern).orElse(null),
            PageRequest.of(page.page() - 1, page.limit()));
    return new PageResult<>(withRetailPrices(found.getContent()), found.getTotalElements());
  }

  @Override
  public Optional<Product> findProductOnSale(UUID id) {
    return products.findOnSaleById(id).map(entity -> withRetailPrices(List.of(entity)).get(0));
  }

  /** One query for the prices of the whole page instead of one per product. */
  private List<Product> withRetailPrices(List<ProductEntity> entities) {
    if (entities.isEmpty()) {
      return List.of();
    }
    Map<UUID, Map<SaleUnit, Long>> pricesByProduct = new HashMap<>();
    List<UUID> ids = entities.stream().map(ProductEntity::id).toList();
    for (ProductPriceEntity price : prices.findByTierAndProductIdIn(PriceTier.RETAIL, ids)) {
      pricesByProduct
          .computeIfAbsent(price.productId(), id -> new EnumMap<>(SaleUnit.class))
          .put(price.unit(), price.priceUzs());
    }
    try {
      return entities.stream()
          .map(entity ->
              entity.toDomain(priceList(pricesByProduct.getOrDefault(entity.id(), Map.of()))))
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
