package uz.obo.platform.catalog.api;

import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.catalog.api.CatalogParams.ProductSearch;
import uz.obo.platform.catalog.api.CatalogParams.QuoteRequest;
import uz.obo.platform.catalog.application.CatalogService;
import uz.obo.platform.common.web.ItemResponse;
import uz.obo.platform.common.web.ItemsResponse;
import uz.obo.platform.common.web.PageResponse;
import uz.obo.platform.common.web.QueryParams;

/** The public catalog. Contract: {@code api/openapi/catalog.yaml}. */
@RestController
@RequestMapping("/api")
class CatalogController {

  private final CatalogService catalog;

  CatalogController(CatalogService catalog) {
    this.catalog = catalog;
  }

  @GetMapping("/categories")
  ItemsResponse<CategoryResponse> listCategories(
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    return new ItemsResponse<>(
        catalog.listCategories().stream().map(CategoryResponse::from).toList());
  }

  @GetMapping("/products")
  PageResponse<ProductResponse> listProducts(@RequestParam MultiValueMap<String, String> query) {
    ProductSearch search =
        CatalogParams.productSearch(
            QueryParams.of(query, "page", "limit", "query", "category", "active"));
    return PageResponse.of(
        catalog.listProducts(search.filter(), search.page()), search.page(), ProductResponse::from);
  }

  @GetMapping("/products/{id}")
  ItemResponse<ProductResponse> getProduct(
      @PathVariable String id, @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    return new ItemResponse<>(ProductResponse.from(catalog.getProduct(CatalogParams.uuid(id))));
  }

  @GetMapping("/products/{id}/price")
  PriceQuoteResponse quotePrice(
      @PathVariable String id, @RequestParam MultiValueMap<String, String> query) {
    QuoteRequest request = CatalogParams.quoteRequest(QueryParams.of(query, "unit", "quantity"));
    return PriceQuoteResponse.from(
        catalog.quote(CatalogParams.uuid(id), request.unit(), request.quantity()));
  }
}
