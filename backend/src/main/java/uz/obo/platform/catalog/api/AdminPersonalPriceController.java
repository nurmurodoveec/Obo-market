package uz.obo.platform.catalog.api;

import java.util.Map;
import java.util.UUID;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.catalog.api.CatalogAdminRequests.PriceAgreement;
import uz.obo.platform.catalog.application.CatalogManagementService;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.web.ItemResponse;
import uz.obo.platform.common.web.ItemsResponse;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireAdministrator;

/**
 * The prices the administrator agrees with single customers: what one customer pays for one package
 * of one product, whatever the price lists say. Contract: {@code api/openapi/catalog.yaml}.
 */
@RestController
@RequestMapping("/api/admin/customers/{customerId}/price-overrides")
class AdminPersonalPriceController {

  private final CatalogManagementService catalog;

  AdminPersonalPriceController(CatalogManagementService catalog) {
    this.catalog = catalog;
  }

  @GetMapping
  @RequireAdministrator
  ItemsResponse<CatalogAdminResponses.PersonalPrice> list(
      AuthenticatedSession session,
      @PathVariable String customerId,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    UUID customer = CatalogParams.uuid(customerId);
    return new ItemsResponse<>(
        catalog.personalPrices(session, customer).stream()
            .map(CatalogAdminResponses.PersonalPrice::of)
            .toList());
  }

  /** Agrees a first price, or changes the one there is; the answer is the same either way. */
  @PutMapping("/{productId}/{unit}")
  @RequireAdministrator
  ItemResponse<CatalogAdminResponses.PersonalPrice> agree(
      AuthenticatedSession session,
      @PathVariable String customerId,
      @PathVariable String productId,
      @PathVariable String unit,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    UUID customer = CatalogParams.uuid(customerId);
    UUID product = CatalogParams.uuid(productId);
    SaleUnit saleUnit = CatalogAdminRequests.saleUnit(unit);
    PriceAgreement agreement = CatalogAdminRequests.priceAgreement(body);
    return new ItemResponse<>(
        CatalogAdminResponses.PersonalPrice.of(
            catalog.agreePersonalPrice(
                session, customer, product, saleUnit, agreement.price(), agreement.version())));
  }

  @DeleteMapping("/{productId}/{unit}")
  @RequireAdministrator
  CatalogAdminResponses.Done withdraw(
      AuthenticatedSession session,
      @PathVariable String customerId,
      @PathVariable String productId,
      @PathVariable String unit,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    UUID customer = CatalogParams.uuid(customerId);
    UUID product = CatalogParams.uuid(productId);
    SaleUnit saleUnit = CatalogAdminRequests.saleUnit(unit);
    catalog.withdrawPersonalPrice(
        session, customer, product, saleUnit, CatalogAdminRequests.deletion(body));
    return CatalogAdminResponses.Done.OK;
  }
}
