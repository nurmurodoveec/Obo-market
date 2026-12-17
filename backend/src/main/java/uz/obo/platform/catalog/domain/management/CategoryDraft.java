package uz.obo.platform.catalog.domain.management;

import java.util.Optional;

/**
 * A category as the administrator wants to save it.
 *
 * @param nameUzc {@link Optional#empty()} to leave the stored Cyrillic name as it is
 * @param nameEn {@link Optional#empty()} to leave the stored English name as it is
 * @param sortOrder where it stands among the categories; smaller comes first
 */
public record CategoryDraft(
    String nameRu,
    String nameUz,
    Optional<Optional<String>> nameUzc,
    Optional<Optional<String>> nameEn,
    int sortOrder,
    boolean active) {

  /** The names as they will be stored, given what is stored now. */
  public CatalogNames namesOver(CatalogNames previous) {
    return new CatalogNames(
        nameRu,
        nameUz,
        CatalogNames.sentOrKept(nameUzc, previous == null ? null : previous.uzc()),
        CatalogNames.sentOrKept(nameEn, previous == null ? null : previous.en()));
  }
}
