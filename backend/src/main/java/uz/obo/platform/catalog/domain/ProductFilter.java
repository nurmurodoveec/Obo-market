package uz.obo.platform.catalog.domain;

import java.util.Optional;
import java.util.UUID;

/**
 * Which products to list.
 *
 * @param text matches any name, the SKU or the barcode, ignoring case
 */
public record ProductFilter(Optional<String> text, Optional<UUID> categoryId) {

  public static ProductFilter all() {
    return new ProductFilter(Optional.empty(), Optional.empty());
  }
}
