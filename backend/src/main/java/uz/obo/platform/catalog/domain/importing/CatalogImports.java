package uz.obo.platform.catalog.domain.importing;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import uz.obo.platform.catalog.domain.management.PersonalPrice;

/**
 * Where reviewed imports are kept between the review and the decision, and how an approved one is
 * written. Everything runs inside the caller's transaction.
 */
public interface CatalogImports {

  /**
   * A reviewed import waiting for the administrator's decision.
   *
   * @param tokenHash the SHA-256 of the token the administrator applies it with
   * @param sourceHash the SHA-256 of the uploaded file
   * @param credentialVersion of the administrator's sign-in at the time of the review
   */
  record NewPreview(
      String tokenHash,
      String sourceHash,
      UUID administratorId,
      int credentialVersion,
      List<ImportRow> rows,
      Instant createdAt,
      Instant expiresAt) {}

  /**
   * @param result what applying it did; empty while it has not been applied
   */
  record StoredPreview(
      UUID id,
      UUID administratorId,
      int credentialVersion,
      Instant expiresAt,
      Optional<ImportResult> result) {}

  /** Which of these categories exist. */
  Set<UUID> categoriesAmong(Collection<UUID> ids);

  /** Customers' personal prices for these products, by product; no entry for a product without. */
  Map<UUID, List<PersonalPrice>> personalPrices(Collection<UUID> productIds);

  void keep(NewPreview preview);

  /**
   * Finds a reviewed import and holds it until the transaction ends, so that it is applied once
   * however many times it is asked for.
   */
  Optional<StoredPreview> lock(String tokenHash);

  /**
   * The rows of a reviewed import.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code INVALID_IMPORT} when what is
   *     stored is not a list of valid rows
   */
  List<ImportRow> rows(UUID previewId);

  /**
   * Saves every change, with its prices, and records each in the audit log.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code IMPORT_CONFLICT} when a
   *     product is no longer at the version the change was planned on
   */
  void write(List<PlannedChange> changes, UUID previewId, UUID administratorId, Instant now);

  /** Marks the import applied, so that asking again answers the same and changes nothing. */
  void finish(UUID previewId, ImportResult result, UUID administratorId, Instant now);
}
