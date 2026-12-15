package uz.obo.platform.ordering.domain;

import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;

/** A customer's own orders, read back. Every method runs inside the caller's transaction. */
public interface OrderHistory {

  /** Newest first. Orders staff placed for the customer are theirs too. */
  PageResult<OrderRecord.Summary> list(UUID customerId, PageQuery page);

  /**
   * One of the customer's orders with the lines of its current revision.
   *
   * @return empty when the customer has no such order; an order whose current revision is missing
   *     comes back with no lines
   */
  Optional<OrderRecord> find(UUID customerId, UUID orderId);

  /**
   * Whether the customer may still be shown how to pay for this order: one they placed themselves
   * on the site that has not been cancelled.
   */
  boolean isPayable(UUID customerId, UUID orderId);
}
