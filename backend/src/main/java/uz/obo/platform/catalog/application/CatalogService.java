package uz.obo.platform.catalog.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.catalog.domain.CatalogRepository;
import uz.obo.platform.catalog.domain.Category;
import uz.obo.platform.catalog.domain.PriceQuote;
import uz.obo.platform.catalog.domain.Product;
import uz.obo.platform.catalog.domain.ProductFilter;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;

/**
 * The catalog as buyers browse it. The public addresses always show retail prices; the addresses
 * under {@code /api/catalog} show the prices of whoever is looking.
 */
@Service
@Transactional(readOnly = true)
public class CatalogService {

  private static final Optional<UUID> RETAIL = Optional.empty();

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
    return catalog.findProductsOnSale(filter, page, RETAIL).map(CatalogService::priced);
  }

  public PricedProduct getProduct(UUID id) {
    return catalog
        .findProductOnSale(id, RETAIL)
        .map(CatalogService::priced)
        .orElseThrow(() -> new ApplicationException(ErrorCode.NOT_FOUND));
  }

  public PriceQuote quote(UUID productId, SaleUnit unit, long quantity) {
    return PriceQuote.of(priced(onSale(productId, RETAIL)).offer(), unit, quantity);
  }

  /** A page of the catalog at the viewer's prices. */
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public PageResult<PricedProduct> listProductsFor(
      CatalogViewer viewer, ProductFilter filter, PageQuery page) {
    return catalog
        .findProductsOnSale(filter, page, viewer.wholesaleCustomerId())
        .map(CatalogService::pricedAsListed);
  }

  /** One product at the viewer's prices. */
  public PricedProduct getProductFor(CatalogViewer viewer, UUID id) {
    return pricedAsListed(onSale(id, viewer.wholesaleCustomerId()));
  }

  /** What a quantity of one package costs the viewer. */
  public PriceQuote quoteFor(CatalogViewer viewer, UUID productId, SaleUnit unit, long quantity) {
    return PriceQuote.of(getProductFor(viewer, productId).offer(), unit, quantity);
  }

  private Product onSale(UUID id, Optional<UUID> wholesaleCustomerId) {
    return catalog
        .findProductOnSale(id, wholesaleCustomerId)
        .orElseThrow(() ->
            new ApplicationException(ErrorCode.NOT_FOUND, "The catalog record was not found"));
  }

  /**
   * Stored prices or packaging that break the pricing rules are a fault in our data, not in the
   * request, so they are reported as a server error.
   */
  private static PricedProduct priced(Product product) {
    try {
      return new PricedProduct(product, product.offer());
    } catch (ApplicationException invalidData) {
      throw new ApplicationException(ErrorCode.CATALOG_DATA_INVALID);
    }
  }

  /** {@link #priced}, the packages in the order the shop listed them for the product. */
  private static PricedProduct pricedAsListed(Product product) {
    PricedProduct priced = priced(product);
    return new PricedProduct(product, priced.offer().inOrderOf(product.allowedUnits()));
  }
}
