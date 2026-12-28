package uz.obo.platform.ordering.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;

/** Orders for the staff who handle them. Every method runs inside the caller's transaction. */
public interface StaffOrders {

  StaffOrder.Overview overview();

  PageResult<StaffOrder.Summary> list(StaffOrderFilter filter, PageQuery page);

  Optional<StaffOrder> find(UUID orderId);

  /** Keeps anyone else from changing the order until the transaction ends. */
  void lock(UUID orderId);

  /**
   * Gives the order its new status and the next version, and records the change in the order's
   * history and in the audit log.
   *
   * @param order the order as it is, locked
   * @param actorId the administrator making the change
   */
  void changeStatus(StaffOrder order, OrderStatus status, String reason, UUID actorId, Instant now);
}
