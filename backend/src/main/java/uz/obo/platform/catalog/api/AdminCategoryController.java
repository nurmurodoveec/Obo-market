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
import uz.obo.platform.catalog.api.CatalogAdminRequests.CategoryChange;
import uz.obo.platform.catalog.application.CatalogManagementService;
import uz.obo.platform.catalog.domain.management.ManagedCategory;
import uz.obo.platform.common.web.ItemResponse;
import uz.obo.platform.common.web.ItemsResponse;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireAdministrator;

/**
 * The administrator's categories: all of them, shown in the shop or hidden. Contract: {@code
 * api/openapi/catalog.yaml}.
 */
@RestController
@RequestMapping("/api/admin/categories")
class AdminCategoryController {

  private final CatalogManagementService catalog;

  AdminCategoryController(CatalogManagementService catalog) {
    this.catalog = catalog;
  }

  @GetMapping
  @RequireAdministrator
  ItemsResponse<CatalogAdminResponses.Category> list(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    return new ItemsResponse<>(
        catalog.categories(session).stream().map(CatalogAdminResponses.Category::of).toList());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @RequireAdministrator
  ItemResponse<CatalogAdminResponses.Category> create(
      AuthenticatedSession session,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    return item(catalog.createCategory(session, CatalogAdminRequests.newCategory(body)));
  }

  @PatchMapping("/{id}")
  @RequireAdministrator
  ItemResponse<CatalogAdminResponses.Category> update(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    UUID categoryId = CatalogParams.uuid(id);
    CategoryChange change = CatalogAdminRequests.categoryChange(body);
    return item(catalog.updateCategory(session, categoryId, change.draft(), change.version()));
  }

  /** Removes an empty category; one with products can only be hidden. */
  @DeleteMapping("/{id}")
  @RequireAdministrator
  CatalogAdminResponses.Done delete(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    UUID categoryId = CatalogParams.uuid(id);
    catalog.deleteCategory(session, categoryId, CatalogAdminRequests.deletion(body));
    return CatalogAdminResponses.Done.OK;
  }

  private static ItemResponse<CatalogAdminResponses.Category> item(ManagedCategory category) {
    return new ItemResponse<>(CatalogAdminResponses.Category.of(category));
  }
}
