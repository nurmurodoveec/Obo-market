package uz.obo.platform.catalog.domain.management;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;

/**
 * The catalog as the administrator changes it. Everything runs inside the caller's transaction.
 *
 * <p>A change names the version it was decided on and fails with {@code VERSION_CONFLICT} when the
 * record has changed since; it writes the record before and after to the audit log in the name of
 * {@code actor}.
 */
public interface CatalogAdministration {

  /** Products by Russian name. */
  PageResult<ManagedProduct> products(ManagedProductFilter filter, PageQuery page);

  Optional<ManagedProduct> product(UUID id);

  /** The products that have one of these SKUs, by SKU; the others are simply not there. */
  List<ManagedProduct> productsWithSkus(Collection<String> skus);

  /**
   * @throws uz.obo.platform.common.error.ApplicationException {@code CATEGORY_NOT_FOUND}; {@code
   *     UZ_NAME_REQUIRED}
   */
  ManagedProduct createProduct(ProductDraft draft, UUID administratorId, Instant now);

  /**
   * Replaces a product's details and both price lists. The SKU identifies a product for good and
   * cannot be changed.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code NOT_FOUND}; {@code
   *     VERSION_CONFLICT}; {@code CATEGORY_NOT_FOUND}; {@code UZ_NAME_REQUIRED}; {@code
   *     OVERRIDE_INCOMPATIBLE} when customers' personal prices would no longer fit
   */
  ManagedProduct updateProduct(
      UUID id, ProductDraft draft, int expectedVersion, UUID administratorId, Instant now);

  /**
   * Makes a stored photo the product's picture, in place of the one it had.
   *
   * @param photoUrl the address the shop serves the photo at
   * @throws uz.obo.platform.common.error.ApplicationException {@code NOT_FOUND}; {@code
   *     VERSION_CONFLICT}
   */
  ManagedProduct replaceImage(
      UUID id,
      int expectedVersion,
      String photoUrl,
      String mimeType,
      int sizeBytes,
      UUID administratorId,
      Instant now);

  /**
   * Removes a product for good. Only an archived product that was never ordered and has no personal
   * prices can go; anything else stays archived.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code NOT_FOUND}; {@code
   *     VERSION_CONFLICT}; {@code PRODUCT_ARCHIVE_REQUIRED}; {@code PRODUCT_IN_USE}
   */
  void deleteProduct(UUID id, int expectedVersion, UUID administratorId, Instant now);

  /** Every category in the shop's order, at most two thousand. */
  List<ManagedCategory> categories();

  ManagedCategory createCategory(CategoryDraft draft, UUID administratorId, Instant now);

  /**
   * @throws uz.obo.platform.common.error.ApplicationException {@code NOT_FOUND}; {@code
   *     VERSION_CONFLICT}; {@code UZ_NAME_REQUIRED}
   */
  ManagedCategory updateCategory(
      UUID id, CategoryDraft draft, int expectedVersion, UUID administratorId, Instant now);

  /**
   * Removes an empty category.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code NOT_FOUND}; {@code
   *     VERSION_CONFLICT}; {@code CATEGORY_IN_USE}
   */
  void deleteCategory(UUID id, int expectedVersion, UUID administratorId, Instant now);
}
