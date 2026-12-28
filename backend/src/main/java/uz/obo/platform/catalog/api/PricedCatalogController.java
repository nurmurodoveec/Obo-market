package uz.obo.platform.catalog.api;

import java.util.Optional;
import java.util.UUID;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.catalog.api.CatalogParams.ProductSearch;
import uz.obo.platform.catalog.api.CatalogParams.QuoteRequest;
import uz.obo.platform.catalog.application.CatalogService;
import uz.obo.platform.catalog.application.CatalogViewer;
import uz.obo.platform.common.web.ItemResponse;
import uz.obo.platform.common.web.PageResponse;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.SessionIfPresent;

/**
 * The catalog at the prices of whoever is looking: wholesale, with personal prices on top, for a
 * signed-in customer approved for them; retail for everyone else, signed in or not. The answers
 * have the shape of the public catalog's. The request is read first and the viewer worked out
 * after, the order the running system refuses in. Contract: {@code api/openapi/catalog.yaml}.
 */
@RestController
@RequestMapping("/api/catalog/products")
class PricedCatalogController {

  private final CatalogService catalog;

  PricedCatalogController(CatalogService catalog) {
    this.catalog = catalog;
  }

  @GetMapping
  @SessionIfPresent
  PageResponse<ProductResponse> listProducts(
      Optional<AuthenticatedSession> session, @RequestParam MultiValueMap<String, String> query) {
    ProductSearch search =
        CatalogParams.productSearch(
            QueryParams.of(query, "page", "limit", "query", "category", "active"));
    return PageResponse.of(
        catalog.listProductsFor(CatalogViewer.of(session), search.filter(), search.page()),
        search.page(),
        ProductResponse::from);
  }

  @GetMapping("/{id}")
  @SessionIfPresent
  ItemResponse<ProductResponse> getProduct(
      Optional<AuthenticatedSession> session,
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    UUID product = CatalogParams.uuid(id);
    return new ItemResponse<>(
        ProductResponse.from(catalog.getProductFor(CatalogViewer.of(session), product)));
  }

  @GetMapping("/{id}/price")
  @SessionIfPresent
  PriceQuoteResponse quotePrice(
      Optional<AuthenticatedSession> session,
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> query) {
    // The running system reads the product's id before the unit and quantity here.
    UUID product = CatalogParams.uuid(id);
    QuoteRequest request = CatalogParams.quoteRequest(QueryParams.of(query, "unit", "quantity"));
    return PriceQuoteResponse.from(
        catalog.quoteFor(CatalogViewer.of(session), product, request.unit(), request.quantity()));
  }
}
