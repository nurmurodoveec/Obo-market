package uz.obo.platform.catalog.domain;

import java.util.UUID;

/**
 * A group of products shown together in the shop.
 *
 * @param nameUzc Uzbek in Cyrillic script; may be {@code null}
 * @param nameEn may be {@code null}
 * @param sortOrder position in the category list, smallest first
 */
public record Category(
    UUID id, String nameRu, String nameUz, String nameUzc, String nameEn, int sortOrder) {}
