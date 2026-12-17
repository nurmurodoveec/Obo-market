package uz.obo.platform.catalog.domain.management;

import java.util.Optional;
import java.util.UUID;

/**
 * Which products the administrator wants to see.
 *
 * @param search part of a name in any language, of the SKU or of the barcode
 * @param active only products on sale, only archived ones, or both when empty
 */
public record ManagedProductFilter(
    Optional<String> search, Optional<UUID> categoryId, Optional<Boolean> active) {}
