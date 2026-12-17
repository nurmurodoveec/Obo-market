package uz.obo.platform.catalog.domain.importing;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.catalog.domain.management.CatalogNames;
import uz.obo.platform.catalog.domain.management.ManagedProduct;
import uz.obo.platform.catalog.domain.management.ProductDraft;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * One product an import is about to save.
 *
 * @param id the product's id; a new one for a product being created
 * @param stored the product as it is now; empty for one being created
 * @param draft everything it will be
 */
public record PlannedChange(UUID id, Optional<ManagedProduct> stored, ProductDraft draft) {

  /** The names as they will be stored. */
  public CatalogNames names() {
    return draft.namesOver(stored.map(ManagedProduct::names).orElse(null));
  }

  /** The packages it will be on sale in; an import always states them. */
  public List<SaleUnit> units() {
    return draft.allowedUnits().orElseThrow();
  }

  /** The version it will have once saved. */
  public int nextVersion() {
    return stored.map(ManagedProduct::version).orElse(0) + 1;
  }
}
