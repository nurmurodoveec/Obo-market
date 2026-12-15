package uz.obo.platform.catalog.application;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.catalog.application.PricedLine.ProductSummary;
import uz.obo.platform.catalog.application.PricedLine.Status;
import uz.obo.platform.catalog.domain.CatalogRepository;
import uz.obo.platform.catalog.domain.PriceQuote;
import uz.obo.platform.catalog.domain.Product;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/** Prices a cart for its buyer. Used by checkout; the only place cart prices come from. */
@Service
public class CartPricing {

  private final CatalogRepository catalog;

  public CartPricing(CatalogRepository catalog) {
    this.catalog = catalog;
  }

  /**
   * Must be called inside the caller's transaction: the products stay locked until it ends, so what
   * was priced is what gets ordered.
   *
   * @param wholesaleCustomerId an approved customer; empty for a guest or a retail customer
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public List<PricedLine> price(List<CartLine> lines, Optional<UUID> wholesaleCustomerId) {
    Map<UUID, Product> onSale =
        catalog.lockProductsOnSale(
            lines.stream().map(CartLine::productId).collect(Collectors.toSet()),
            wholesaleCustomerId);
    return lines.stream().map(line -> price(line, onSale.get(line.productId()))).toList();
  }

  private static PricedLine price(CartLine line, Product product) {
    if (product == null) {
      return new PricedLine(line, Status.UNAVAILABLE, null, null, null);
    }
    ProductSummary summary =
        new ProductSummary(
            product.sku(),
            product.names().ruOrFirstAvailable(),
            product.names().uzOrFirstAvailable(),
            product.packaging().type(),
            product.packaging().piecesPerBox(),
            product.packaging().blocksPerBox(),
            product.packaging().piecesPerBlock());
    try {
      PriceQuote quote = PriceQuote.of(product.offer(), line.unit(), line.quantity());
      return new PricedLine(line, Status.AVAILABLE, summary, quote.unitPrice(), quote.lineTotal());
    } catch (ApplicationException failure) {
      if (failure.code() == ErrorCode.UNSUPPORTED_UNIT) {
        return new PricedLine(line, Status.UNSUPPORTED_UNIT, summary, null, null);
      }
      throw failure;
    }
  }
}
