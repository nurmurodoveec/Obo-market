package uz.obo.platform.catalog.application;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import uz.obo.platform.catalog.application.UploadedSheets.Sheet;
import uz.obo.platform.catalog.domain.importing.CatalogImports;
import uz.obo.platform.catalog.domain.importing.CatalogImports.NewPreview;
import uz.obo.platform.catalog.domain.importing.CatalogImports.StoredPreview;
import uz.obo.platform.catalog.domain.importing.ImportPlan;
import uz.obo.platform.catalog.domain.importing.ImportResult;
import uz.obo.platform.catalog.domain.importing.ImportReview;
import uz.obo.platform.catalog.domain.importing.ImportRow;
import uz.obo.platform.catalog.domain.importing.ImportSheet;
import uz.obo.platform.catalog.domain.importing.PlannedChange;
import uz.obo.platform.catalog.domain.management.CatalogAdministration;
import uz.obo.platform.catalog.domain.management.ManagedProduct;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.common.transaction.ConstraintViolations;
import uz.obo.platform.common.transaction.SnapshotTransactions;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.StaffAccessService;

/**
 * The administrator bringing products in from a file, in two steps.
 *
 * <p>First the file is reviewed: every row is checked and compared with the catalog, and the
 * administrator is shown what applying it would create and change. Nothing is saved but the review
 * itself. Then, within a quarter of an hour, the administrator applies exactly what was reviewed:
 * every row or none, and only if no product it touches has changed in the meantime.
 */
@Service
public class CatalogImportService {

  /** How long a review can be applied. */
  private static final Duration REVIEW_TIME = Duration.ofMinutes(15);

  private final CatalogImports imports;
  private final CatalogAdministration catalog;
  private final UploadedSheets uploads;
  private final StaffAccessService staff;
  private final SnapshotTransactions transactions;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  CatalogImportService(
      CatalogImports imports,
      CatalogAdministration catalog,
      UploadedSheets uploads,
      StaffAccessService staff,
      SnapshotTransactions transactions,
      Clock clock) {
    this.imports = imports;
    this.catalog = catalog;
    this.uploads = uploads;
    this.staff = staff;
    this.transactions = transactions;
    this.clock = clock;
  }

  /**
   * A reviewed file.
   *
   * @param token what to apply it with; empty when a row was refused, because then there is nothing
   *     to apply
   * @param expiresAt until when it can be applied; empty exactly when {@code token} is
   */
  public record Reviewed(
      Optional<String> token, Optional<Instant> expiresAt, ImportReview review) {}

  /** The file to start from: the column names and no rows, as CSV. */
  public String template(AuthenticatedSession session) {
    return asAdministrator(session, administrator -> ImportSheet.template());
  }

  /**
   * Reads an uploaded file and compares it with the catalog.
   *
   * @param filename the name the file had on the administrator's device
   * @param contentBase64 the file, in base64
   * @throws ApplicationException {@code IMPORT_BUSY} when too many files are being read; {@code
   *     INVALID_UPLOAD}; {@code INVALID_IMPORT_FILE} when the file as a whole cannot be imported
   */
  public Reviewed review(AuthenticatedSession session, String filename, String contentBase64) {
    // Reading a spreadsheet is the expensive part: nobody but the administrator gets that far.
    asAdministrator(session, administrator -> administrator);
    Sheet sheet = uploads.read(filename, contentBase64);
    String token = Tokens.generate(random);
    return asAdministrator(session, administrator -> review(sheet, token, administrator));
  }

  private Reviewed review(Sheet sheet, String token, AuthenticatedSession administrator) {
    List<ImportRow> readable =
        sheet.rows().stream().flatMap(row -> row.product().stream()).toList();
    ImportReview review =
        ImportReview.of(
            sheet.rows(),
            imports.categoriesAmong(
                readable.stream().map(ImportRow::categoryId).collect(Collectors.toSet())),
            storedBySku(readable));
    if (!review.isClean()) {
      return new Reviewed(Optional.empty(), Optional.empty(), review);
    }
    Instant now = now();
    Instant expiresAt = now.plus(REVIEW_TIME);
    imports.keep(
        new NewPreview(
            Tokens.sha256(token),
            sheet.sourceHash(),
            administrator.userId(),
            administrator.credentialVersion(),
            review.accepted(),
            now,
            expiresAt));
    return new Reviewed(Optional.of(token), Optional.of(expiresAt), review);
  }

  /**
   * Saves a reviewed file: every row, or nothing. Asking again for a file that was applied answers
   * what it did the first time and changes nothing.
   *
   * @param previewToken the token its review answered with
   * @throws ApplicationException {@code NOT_FOUND} when there is no such review, or it is someone
   *     else's or from before the administrator signed in anew; {@code IMPORT_EXPIRED}; {@code
   *     IMPORT_CONFLICT} when a product it touches was created, changed or deleted since; {@code
   *     CATEGORY_NOT_FOUND}; {@code UZ_NAME_REQUIRED}; {@code OVERRIDE_INCOMPATIBLE}; {@code
   *     INVALID_IMPORT}
   */
  public ImportResult apply(AuthenticatedSession session, String previewToken) {
    if (!Tokens.isWellFormed(previewToken)) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST, "The preview token is invalid");
    }
    String tokenHash = Tokens.sha256(previewToken);
    try {
      return asAdministrator(session, administrator -> apply(tokenHash, administrator));
    } catch (DuplicateKeyException createdMeanwhile) {
      // A product with one of the new SKUs appeared while this import was being written.
      throw new ApplicationException(ErrorCode.IMPORT_CONFLICT);
    }
  }

  private ImportResult apply(String tokenHash, AuthenticatedSession administrator) {
    Instant now = now();
    StoredPreview preview =
        imports
            .lock(tokenHash)
            .filter(found ->
                found.administratorId().equals(administrator.userId())
                    && found.credentialVersion() == administrator.credentialVersion())
            .orElseThrow(() ->
                new ApplicationException(ErrorCode.NOT_FOUND, "The catalog record was not found"));
    if (!preview.expiresAt().isAfter(now)) {
      throw new ApplicationException(ErrorCode.IMPORT_EXPIRED);
    }
    if (preview.result().isPresent()) {
      return preview.result().get();
    }
    List<ImportRow> rows = imports.rows(preview.id());
    Map<String, ManagedProduct> stored = storedBySku(rows);
    Set<UUID> categories =
        imports.categoriesAmong(
            rows.stream().map(ImportRow::categoryId).collect(Collectors.toSet()));
    List<PlannedChange> changes =
        ImportPlan.of(
            rows,
            stored,
            categories,
            imports.personalPrices(stored.values().stream().map(ManagedProduct::id).toList()));
    imports.write(changes, preview.id(), administrator.userId(), now);
    int updated = (int) changes.stream().filter(change -> change.stored().isPresent()).count();
    ImportResult result = new ImportResult(changes.size() - updated, updated);
    imports.finish(preview.id(), result, administrator.userId(), now);
    return result;
  }

  /**
   * The time as the database keeps it, to the millisecond: what is answered about a review is then
   * exactly what is stored about it.
   */
  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }

  private Map<String, ManagedProduct> storedBySku(List<ImportRow> rows) {
    return catalog.productsWithSkus(rows.stream().map(ImportRow::sku).toList()).stream()
        .collect(Collectors.toMap(ManagedProduct::sku, Function.identity()));
  }

  /**
   * Runs {@code work} in its own transaction once the session has been checked under lock: every
   * step of an import is the administrator's alone, and sees one unchanging picture of the catalog.
   */
  private <T> T asAdministrator(
      AuthenticatedSession session, Function<AuthenticatedSession, T> work) {
    try {
      return transactions.run(
          () -> work.apply(staff.requireAdministrator(session.tokenHash())),
          () -> new ApplicationException(ErrorCode.CATALOG_BUSY));
    } catch (DataIntegrityViolationException refused) {
      // A category deleted between this transaction's look and its write.
      if (ConstraintViolations.isBrokenReference(refused)) {
        throw new ApplicationException(ErrorCode.CATALOG_REFERENCE_CONFLICT);
      }
      throw refused;
    }
  }
}
