package uz.obo.platform.catalog.api;

import java.util.UUID;
import uz.obo.platform.catalog.domain.Category;

record CategoryResponse(
    UUID id, String nameRu, String nameUz, String nameUzc, String nameEn, int sortOrder) {

  static CategoryResponse from(Category category) {
    return new CategoryResponse(
        category.id(),
        category.nameRu(),
        category.nameUz(),
        category.nameUzc(),
        category.nameEn(),
        category.sortOrder());
  }
}
