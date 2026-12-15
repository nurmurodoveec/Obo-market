package uz.obo.platform.catalog.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;

/**
 * Read access to what the shop shows to buyers. A product is on sale when it is active and its
 * category is active.
 */
public interface CatalogRepository {

  /** Active categories in display order. */
  List<Category> findActiveCategories();

  /** Products on sale, ordered by Russian name. */
  PageResult<Product> findProductsOnSale(ProductFilter filter, PageQuery page);

  Optional<Product> findProductOnSale(UUID id);
}
