package uz.obo.platform.catalog.application;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import uz.obo.platform.catalog.domain.management.CatalogAdministration;
import uz.obo.platform.catalog.domain.management.CategoryDraft;
import uz.obo.platform.catalog.domain.management.CustomerPrice;
import uz.obo.platform.catalog.domain.management.ManagedCategory;
import uz.obo.platform.catalog.domain.management.ManagedProduct;
import uz.obo.platform.catalog.domain.management.ManagedProductFilter;
import uz.obo.platform.catalog.domain.management.PersonalPrices;
import uz.obo.platform.catalog.domain.management.ProductDraft;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;
import uz.obo.platform.common.transaction.ConstraintViolations;
import uz.obo.platform.common.transaction.SnapshotTransactions;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.StaffAccessService;
import uz.obo.platform.media.application.ProductPhotos;
import uz.obo.platform.media.application.ProductPhotos.StoredPhoto;

/**
 * The administrator keeping the catalog: products with their packaging and both price lists, and
 * the categories they are shown in.
 *
 * <p>Every operation is one transaction that first checks, under lock, that the session is still
 * the administrator's, and that sees one unchanging picture of the catalog until it ends. A change
 * names the version of the record it was decided on; whoever saves second is told to reload.
 */
@Service
public class CatalogManagementService {

  private final CatalogAdministration catalog;
  private final PersonalPrices personalPrices;
  private final StaffAccessService staff;
  private final ProductPhotos photos;
  private final SnapshotTransactions transactions;
  private final Clock clock;

  CatalogManagementService(
      CatalogAdministration catalog,
      PersonalPrices personalPrices,
      StaffAccessService staff,
      ProductPhotos photos,
      SnapshotTransactions transactions,
      Clock clock) {
    this.catalog = catalog;
    this.personalPrices = personalPrices;
    this.staff = staff;
    this.photos = photos;
    this.transactions = transactions;
    this.clock = clock;
  }

  /** Products by Russian name, on sale or archived. */
  public PageResult<ManagedProduct> products(
      AuthenticatedSession session, ManagedProductFilter filter, PageQuery page) {
    return asAdministrator(session, administrator -> catalog.products(filter, page));
  }

  /**
   * @throws ApplicationException {@code NOT_FOUND}
   */
  public ManagedProduct product(AuthenticatedSession session, UUID id) {
    return asAdministrator(
        session,
        administrator -> catalog.product(id).orElseThrow(CatalogManagementService::missing));
  }

  /**
   * @throws ApplicationException {@code CATEGORY_NOT_FOUND}; {@code UZ_NAME_REQUIRED}; {@code
   *     CATALOG_CONFLICT} when the SKU is taken
   */
  public ManagedProduct createProduct(AuthenticatedSession session, ProductDraft draft) {
    return asAdministrator(
        session, administrator -> catalog.createProduct(draft, administrator, clock.instant()));
  }

  /**
   * @throws ApplicationException {@code NOT_FOUND}; {@code VERSION_CONFLICT}; {@code
   *     CATEGORY_NOT_FOUND}; {@code UZ_NAME_REQUIRED}; {@code OVERRIDE_INCOMPATIBLE}
   */
  public ManagedProduct updateProduct(
      AuthenticatedSession session, UUID id, ProductDraft draft, int expectedVersion) {
    return asAdministrator(
        session,
        administrator ->
            catalog.updateProduct(id, draft, expectedVersion, administrator, clock.instant()));
  }

  /**
   * @throws ApplicationException {@code NOT_FOUND}; {@code VERSION_CONFLICT}; {@code
   *     PRODUCT_ARCHIVE_REQUIRED}; {@code PRODUCT_IN_USE}
   */
  public void deleteProduct(AuthenticatedSession session, UUID id, int expectedVersion) {
    asAdministrator(
        session,
        administrator -> {
          catalog.deleteProduct(id, expectedVersion, administrator, clock.instant());
          return id;
        });
  }

  /**
   * Gives a product a new picture. The upload is checked and re-encoded before the product is
   * touched; if the product then turns out to have changed, the stored photo is removed again.
   *
   * @param filename the name the file had on the administrator's device
   * @param contentBase64 the file, in base64
   * @throws ApplicationException {@code NOT_FOUND}; {@code VERSION_CONFLICT}; {@code
   *     INVALID_IMAGE}; {@code INVALID_UPLOAD}; {@code MEDIA_BUSY}; {@code MEDIA_UNAVAILABLE}
   */
  public ManagedProduct replaceImage(
      AuthenticatedSession session,
      UUID id,
      String filename,
      String contentBase64,
      int expectedVersion) {
    // Decoding a picture is the expensive part: nobody but the administrator gets that far.
    asAdministrator(session, administrator -> administrator);
    StoredPhoto photo = photos.store(filename, contentBase64);
    try {
      return asAdministrator(
          session,
          administrator ->
              catalog.replaceImage(
                  id,
                  expectedVersion,
                  photo.url(),
                  photo.mimeType(),
                  photo.sizeBytes(),
                  administrator,
                  clock.instant()));
    } catch (ApplicationException refused) {
      // Every answer of the application here is given instead of a commit, so nothing refers to
      // the photo. After any other failure (the database gone mid-commit, say) the change may
      // have been saved: the photo is then left where it is.
      photos.discard(photo);
      throw refused;
    }
  }

  /** Every category in the shop's order, shown or hidden. */
  public List<ManagedCategory> categories(AuthenticatedSession session) {
    return asAdministrator(session, administrator -> catalog.categories());
  }

  public ManagedCategory createCategory(AuthenticatedSession session, CategoryDraft draft) {
    return asAdministrator(
        session, administrator -> catalog.createCategory(draft, administrator, clock.instant()));
  }

  /**
   * @throws ApplicationException {@code NOT_FOUND}; {@code VERSION_CONFLICT}; {@code
   *     UZ_NAME_REQUIRED}
   */
  public ManagedCategory updateCategory(
      AuthenticatedSession session, UUID id, CategoryDraft draft, int expectedVersion) {
    return asAdministrator(
        session,
        administrator ->
            catalog.updateCategory(id, draft, expectedVersion, administrator, clock.instant()));
  }

  /**
   * @throws ApplicationException {@code NOT_FOUND}; {@code VERSION_CONFLICT}; {@code
   *     CATEGORY_IN_USE}
   */
  public void deleteCategory(AuthenticatedSession session, UUID id, int expectedVersion) {
    asAdministrator(
        session,
        administrator -> {
          catalog.deleteCategory(id, expectedVersion, administrator, clock.instant());
          return id;
        });
  }

  /**
   * Runs {@code work} in its own transaction once the session has been checked under lock, and
   * turns what the database refuses into the answer the administrator can act on.
   */
  /**
   * The prices agreed with one customer, by product and then by package.
   *
   * @param customerId the customer's profile, not the account they sign in with
   * @throws ApplicationException {@code NOT_FOUND} when there is no such customer
   */
  public List<CustomerPrice> personalPrices(AuthenticatedSession session, UUID customerId) {
    return asAdministrator(
        session,
        administrator ->
            personalPrices.of(customerId).orElseThrow(CatalogManagementService::missing));
  }

  /**
   * Agrees a price with a customer for one package of a product, or changes the one agreed before.
   * From then on that is what the customer pays, whatever the price lists say.
   *
   * @param expectedVersion the version of the price being changed; empty for a first agreement
   * @throws ApplicationException {@code NOT_FOUND} when there is no such customer or product;
   *     {@code UNSUPPORTED_UNIT} for a package the product has no price of its own for; {@code
   *     INVALID_MONEY} when a piece would cost nothing; {@code VERSION_CONFLICT}; {@code
   *     CATALOG_CONFLICT} when someone agreed a first price at the same moment
   */
  public CustomerPrice agreePersonalPrice(
      AuthenticatedSession session,
      UUID customerId,
      UUID productId,
      SaleUnit unit,
      Uzs price,
      Optional<Integer> expectedVersion) {
    return asAdministrator(
        session,
        administrator ->
            personalPrices.agree(
                customerId,
                productId,
                unit,
                price,
                expectedVersion,
                administrator,
                clock.instant()));
  }

  /**
   * Withdraws a personal price: the customer pays by the price lists again.
   *
   * @throws ApplicationException {@code NOT_FOUND}; {@code VERSION_CONFLICT}
   */
  public void withdrawPersonalPrice(
      AuthenticatedSession session,
      UUID customerId,
      UUID productId,
      SaleUnit unit,
      int expectedVersion) {
    asAdministrator(
        session,
        administrator -> {
          personalPrices.withdraw(
              customerId, productId, unit, expectedVersion, administrator, clock.instant());
          return productId;
        });
  }

  private <T> T asAdministrator(AuthenticatedSession session, Function<UUID, T> work) {
    try {
      return transactions.run(
          () -> {
            AuthenticatedSession live = staff.requireAdministrator(session.tokenHash());
            return work.apply(live.userId());
          },
          () -> new ApplicationException(ErrorCode.CATALOG_BUSY));
    } catch (DuplicateKeyException taken) {
      throw new ApplicationException(ErrorCode.CATALOG_CONFLICT);
    } catch (DataIntegrityViolationException refused) {
      // A category deleted, or an order placed, between this transaction's look and its write.
      if (ConstraintViolations.isBrokenReference(refused)) {
        throw new ApplicationException(ErrorCode.CATALOG_REFERENCE_CONFLICT);
      }
      throw refused;
    }
  }

  private static ApplicationException missing() {
    return new ApplicationException(ErrorCode.NOT_FOUND, "The catalog record was not found");
  }
}
