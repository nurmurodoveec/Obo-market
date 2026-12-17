package uz.obo.platform.catalog.domain.management;

import java.util.UUID;

/**
 * A category as the administrator manages it.
 *
 * @param active an inactive category and its products are hidden from the shop
 * @param version grows with every change
 * @param productCount products in the category, on sale or not
 */
public record ManagedCategory(
    UUID id, CatalogNames names, int sortOrder, boolean active, int version, long productCount) {}
