package uz.obo.platform.catalog.domain.management;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * The prices agreed with single customers, as the administrator keeps them. Everything runs inside
 * the caller's transaction.
 *
 * <p>A change names the version it was decided on and fails with {@code VERSION_CONFLICT} when the
 * price has changed since; it writes the price before and after to the audit log in the name of
 * {@code administratorId}.
 */
public interface PersonalPrices {

  /** The most personal prices of one customer that are read at once. */
  int MOST_AT_ONCE = 10_000;

  /**
   * A customer's personal prices, by product and then by package; nothing when there is no such
   * customer.
   */
  Optional<List<CustomerPrice>> of(UUID customerId);

  /**
   * Agrees a price, or changes the one agreed before.
   *
   * @param expectedVersion the version of the price being changed; empty when the customer is
   *     believed to have none for this package yet
   * @throws uz.obo.platform.common.error.ApplicationException {@code NOT_FOUND} when there is no
   *     such customer or product; {@code UNSUPPORTED_UNIT}; {@code INVALID_MONEY}; {@code
   *     VERSION_CONFLICT}
   */
  CustomerPrice agree(
      UUID customerId,
      UUID productId,
      SaleUnit unit,
      Uzs price,
      Optional<Integer> expectedVersion,
      UUID administratorId,
      Instant now);

  /**
   * Withdraws a personal price: the customer pays by the price lists again.
   *
   * @throws uz.obo.platform.common.error.ApplicationException {@code NOT_FOUND}; {@code
   *     VERSION_CONFLICT}
   */
  void withdraw(
      UUID customerId,
      UUID productId,
      SaleUnit unit,
      int expectedVersion,
      UUID administratorId,
      Instant now);
}
