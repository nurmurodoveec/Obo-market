package uz.obo.platform.ordering.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Which orders the staff's list shows.
 *
 * @param createdBy only orders this account placed
 * @param from placed at or after this moment
 * @param to placed before this moment
 * @param search part of the order's number, of the contact's name or phone, or of the customer's
 *     name
 */
public record StaffOrderFilter(
    Optional<UUID> createdBy,
    Optional<OrderStatus> status,
    Optional<UUID> customerId,
    Optional<Instant> from,
    Optional<Instant> to,
    Optional<String> search,
    Sort sort) {

  /** Newest first unless said otherwise. */
  public enum Sort {
    CREATED_DESC,
    CREATED_ASC,
    TOTAL_DESC,
    TOTAL_ASC
  }

  public StaffOrderFilter createdBy(UUID account) {
    return new StaffOrderFilter(Optional.of(account), status, customerId, from, to, search, sort);
  }
}
