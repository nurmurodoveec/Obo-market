package uz.obo.platform.catalog.application;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.catalog.domain.CatalogRepository;
import uz.obo.platform.catalog.domain.Category;
import uz.obo.platform.catalog.domain.PriceQuote;
import uz.obo.platform.catalog.domain.Product;
import uz.obo.platform.catalog.domain.ProductFilter;
import uz.obo.platform.catalog.domain.SaleUnit;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;

/** The public catalog: what any visitor can browse, at retail prices. */
@Service
@Transactional(readOnly = true)
public class CatalogService {

  private final CatalogRepository catalog;

  public CatalogService(CatalogRepository catalog) {
    this.catalog = catalog;
  }

  public List<Category> listCategories() {
    return catalog.findActiveCategories();
  }

  // Repeatable read keeps the page and its total consistent with each other.
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public PageResult<PricedProduct> listProducts(ProductFilter filter, PageQuery page) {
    return catalog.findProductsOnSale(filter, page).map(CatalogService::atRetailPrices);
  }

  public PricedProduct getProduct(UUID id) {
    return catalog
        .findProductOnSale(id)
        .map(CatalogService::atRetailPrices)
        .orElseThrow(() -> new ApplicationException(ErrorCode.NOT_FOUND));
  }

  public PriceQuote quote(UUID productId, SaleUnit unit, long quantity) {
    Product product =
        catalog
            .findProductOnSale(productId)
            .orElseThrow(() ->
                new ApplicationException(ErrorCode.NOT_FOUND, "The catalog record was not found"));
    return PriceQuote.of(atRetailPrices(product).offer(), unit, quantity);
  }

  /**
   * Stored prices or packaging that break the pricing rules are a fault in our data, not in the
   * request, so they are reported as a server error.
   */
  private static PricedProduct atRetailPrices(Product product) {
    try {
      return new PricedProduct(product, product.retailOffer());
    } catch (ApplicationException invalidData) {
      throw new ApplicationException(ErrorCode.CATALOG_DATA_INVALID);
    }
  }
}
