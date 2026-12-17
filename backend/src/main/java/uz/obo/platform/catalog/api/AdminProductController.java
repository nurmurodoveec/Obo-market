package uz.obo.platform.catalog.api;

import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.catalog.api.CatalogAdminRequests.ImageUpload;
import uz.obo.platform.catalog.api.CatalogAdminRequests.ProductChange;
import uz.obo.platform.catalog.api.CatalogAdminRequests.ProductListing;
import uz.obo.platform.catalog.application.CatalogManagementService;
import uz.obo.platform.catalog.domain.management.ManagedProduct;
import uz.obo.platform.common.web.ItemResponse;
import uz.obo.platform.common.web.MaxBody;
import uz.obo.platform.common.web.PageResponse;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireAdministrator;

/**
 * The administrator's products: every one of them, on sale or archived, with both price lists.
 * Contract: {@code api/openapi/catalog.yaml}.
 */
@RestController
@RequestMapping("/api/admin/products")
class AdminProductController {

  /** Room for two descriptions of four thousand characters in any script. */
  private static final long MAX_PRODUCT_BYTES = 64 * 1024;

  /** A picture of five mebibytes in base64, with room for the rest of the body. */
  private static final long MAX_IMAGE_BODY_BYTES = 8 * 1024 * 1024;

  private final CatalogManagementService catalog;

  AdminProductController(CatalogManagementService catalog) {
    this.catalog = catalog;
  }

  @GetMapping
  @RequireAdministrator
  PageResponse<CatalogAdminResponses.Product> list(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    ProductListing listing =
        CatalogAdminRequests.productListing(
            QueryParams.of(query, "page", "limit", "query", "category", "active"));
    return PageResponse.of(
        catalog.products(session, listing.filter(), listing.page()),
        listing.page(),
        CatalogAdminResponses.Product::of);
  }

  @GetMapping("/{id}")
  @RequireAdministrator
  ItemResponse<CatalogAdminResponses.Product> get(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    return item(catalog.product(session, CatalogParams.uuid(id)));
  }

  @PostMapping
  @MaxBody(MAX_PRODUCT_BYTES)
  @ResponseStatus(HttpStatus.CREATED)
  @RequireAdministrator
  ItemResponse<CatalogAdminResponses.Product> create(
      AuthenticatedSession session,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    return item(catalog.createProduct(session, CatalogAdminRequests.newProduct(body)));
  }

  @PatchMapping("/{id}")
  @MaxBody(MAX_PRODUCT_BYTES)
  @RequireAdministrator
  ItemResponse<CatalogAdminResponses.Product> update(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    UUID productId = CatalogParams.uuid(id);
    ProductChange change = CatalogAdminRequests.productChange(body);
    return item(catalog.updateProduct(session, productId, change.draft(), change.version()));
  }

  /** Removes an archived product that was never ordered; anything else stays archived. */
  @DeleteMapping("/{id}")
  @RequireAdministrator
  CatalogAdminResponses.Done delete(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    UUID productId = CatalogParams.uuid(id);
    catalog.deleteProduct(session, productId, CatalogAdminRequests.deletion(body));
    return CatalogAdminResponses.Done.OK;
  }

  /**
   * Replaces the product's picture with an uploaded JPEG, PNG or WebP, which is stored re-encoded
   * as WebP.
   */
  @PostMapping("/{id}/image")
  @MaxBody(MAX_IMAGE_BODY_BYTES)
  @RequireAdministrator
  CatalogAdminResponses.Uploaded image(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    UUID productId = CatalogParams.uuid(id);
    ImageUpload upload = CatalogAdminRequests.imageUpload(body);
    return new CatalogAdminResponses.Uploaded(
        CatalogAdminResponses.Product.of(
            catalog.replaceImage(
                session, productId, upload.filename(), upload.contentBase64(), upload.version())));
  }

  private static ItemResponse<CatalogAdminResponses.Product> item(ManagedProduct product) {
    return new ItemResponse<>(CatalogAdminResponses.Product.of(product));
  }
}
