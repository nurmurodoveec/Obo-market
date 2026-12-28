package uz.obo.platform.catalog.domain;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

  /**
   * Products on sale, ordered by Russian name, with the prices of the buyer who is looking.
   *
   * @param wholesaleCustomerId an approved customer, who sees wholesale prices with any personal
   *     prices on top; empty for retail
   */
  PageResult<Product> findProductsOnSale(
      ProductFilter filter, PageQuery page, Optional<UUID> wholesaleCustomerId);

  /**
   * @param wholesaleCustomerId as for {@link #findProductsOnSale}
   */
  Optional<Product> findProductOnSale(UUID id, Optional<UUID> wholesaleCustomerId);

  /**
   * The products of a cart that are on sale, with the buyer's prices, locked against change until
   * the surrounding transaction ends: nobody can reprice or withdraw them between pricing a cart
   * and recording the order.
   *
   * @param wholesaleCustomerId an approved customer, who pays wholesale prices with any personal
   *     prices on top; empty for retail
   */
  Map<UUID, Product> lockProductsOnSale(Set<UUID> ids, Optional<UUID> wholesaleCustomerId);
}
