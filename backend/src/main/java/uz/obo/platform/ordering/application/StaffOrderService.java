package uz.obo.platform.ordering.application;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;
import uz.obo.platform.common.transaction.SerializableTransactions;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.OrderDeskAccess;
import uz.obo.platform.identity.application.OrderWork;
import uz.obo.platform.identity.application.StaffAccessService;
import uz.obo.platform.ordering.domain.OrderProgress;
import uz.obo.platform.ordering.domain.OrderStatus;
import uz.obo.platform.ordering.domain.StaffOrder;
import uz.obo.platform.ordering.domain.StaffOrderFilter;
import uz.obo.platform.ordering.domain.StaffOrders;

/**
 * Orders for the staff who handle them: the list, one order with its history, the sheet it is
 * gathered from, and moving it along. The administrator sees every order; an employee those their
 * roles allow, and an order they may not see does not exist for them. Only the administrator moves
 * an order along: employees gather orders of the stock workflow, which this system does not run.
 */
@Service
public class StaffOrderService {

  private static final String STOCK_WORKFLOW = "V5";

  private final StaffOrders orders;
  private final StaffAccessService staff;
  private final SerializableTransactions transactions;
  private final Clock clock;

  StaffOrderService(
      StaffOrders orders,
      StaffAccessService staff,
      SerializableTransactions transactions,
      Clock clock) {
    this.orders = orders;
    this.staff = staff;
    this.transactions = transactions;
    this.clock = clock;
  }

  /** How many orders wait at each step and how much customers owe; for the administrator. */
  public StaffOrder.Overview overview(AuthenticatedSession session) {
    return transactions.run(
        () -> {
          staff.requireAdministrator(session.tokenHash());
          return orders.overview();
        },
        StaffOrderService::busy);
  }

  /**
   * One page of the list.
   *
   * @param withMoney whether the reader may see what was paid for each order
   */
  public record Listing(PageResult<StaffOrder.Summary> page, boolean withMoney) {}

  public Listing list(AuthenticatedSession session, StaffOrderFilter filter, PageQuery page) {
    return transactions.run(
        () -> {
          OrderDeskAccess access = staff.requireOrderDesk(session.tokenHash(), Optional.empty());
          PageResult<StaffOrder.Summary> found =
              orders.list(access.ownOnly() ? filter.createdBy(access.userId()) : filter, page);
          for (StaffOrder.Summary order : found.items()) {
            if (order.paidUzs().compareTo(BigInteger.valueOf(order.receipt().totalUzs())) > 0) {
              throw new ApplicationException(ErrorCode.FINANCE_INTEGRITY);
            }
          }
          return new Listing(found, access.administrator());
        },
        StaffOrderService::busy);
  }

  public StaffOrder detail(AuthenticatedSession session, UUID orderId) {
    return transactions.run(
        () ->
            visible(
                staff.requireOrderDesk(session.tokenHash(), Optional.empty()),
                orders.find(orderId)),
        StaffOrderService::busy);
  }

  /**
   * The order as the sheet it is gathered from shows it.
   *
   * @throws ApplicationException {@code ORDER_NOT_CONFIRMED} for an order that is not confirmed yet
   *     or was cancelled
   */
  public StaffOrder printable(AuthenticatedSession session, UUID orderId) {
    return transactions.run(
        () -> {
          StaffOrder order =
              visible(
                  staff.requireOrderDesk(session.tokenHash(), Optional.empty()),
                  orders.find(orderId));
          OrderStatus status = order.receipt().status();
          if (status == OrderStatus.NEW || status == OrderStatus.CANCELLED) {
            throw new ApplicationException(ErrorCode.ORDER_NOT_CONFIRMED);
          }
          if (STOCK_WORKFLOW.equals(order.inventoryWorkflow()) && !order.stockCommitted()) {
            throw new ApplicationException(
                ErrorCode.ORDER_NOT_CONFIRMED,
                "The stock commitment must be recorded before printing");
          }
          return order;
        },
        StaffOrderService::busy);
  }

  /**
   * Moves an order to its next step, or cancels it.
   *
   * @param expectedVersion the version of the order the change was decided on
   * @param reason why; a cancellation must give one
   * @throws ApplicationException {@code ORDER_STALE} when the order changed since; {@code
   *     ORDER_TERMINAL} when it is closed; {@code INVALID_TRANSITION} for any status but the next
   *     one; {@code ORDER_NOT_PREPARED} when it is to be ready before every line is gathered
   */
  public StaffOrder transition(
      AuthenticatedSession session,
      UUID orderId,
      int expectedVersion,
      OrderStatus wanted,
      Optional<String> reason) {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    return transactions.run(
        () -> {
          OrderDeskAccess access =
              staff.requireOrderDesk(session.tokenHash(), Optional.of(workFor(wanted)));
          orders.lock(orderId);
          StaffOrder order = visible(access, orders.find(orderId));
          if (!access.administrator()) {
            throw new ApplicationException(
                ErrorCode.FORBIDDEN, "Only the Head Administrator can perform this operation");
          }
          if (STOCK_WORKFLOW.equals(order.inventoryWorkflow())) {
            throw new ApplicationException(ErrorCode.STOCK_ACTIVATION_REQUIRED);
          }
          OrderStatus current = order.receipt().status();
          if (order.version() != expectedVersion) {
            throw new ApplicationException(ErrorCode.ORDER_STALE);
          }
          if (OrderProgress.isClosed(current)) {
            throw new ApplicationException(ErrorCode.ORDER_TERMINAL);
          }
          if (order.version() == Integer.MAX_VALUE) {
            throw new ApplicationException(ErrorCode.ORDER_LIMIT);
          }
          if (!OrderProgress.allows(current, order.receipt().deliveryMethod(), wanted)) {
            throw new ApplicationException(ErrorCode.INVALID_TRANSITION);
          }
          if (wanted == OrderStatus.READY && !order.isPrepared()) {
            throw new ApplicationException(ErrorCode.ORDER_NOT_PREPARED);
          }
          orders.changeStatus(order, wanted, reason.orElse(null), access.userId(), now);
          return complete(orders.find(orderId));
        },
        StaffOrderService::busy);
  }

  /** What an employee's roles must allow before an order is given this status. */
  private static OrderWork workFor(OrderStatus wanted) {
    return switch (wanted) {
      case ISSUED -> OrderWork.ISSUE;
      case PICKING, READY -> OrderWork.PICK;
      default -> OrderWork.UPDATE;
    };
  }

  private static StaffOrder visible(OrderDeskAccess access, Optional<StaffOrder> found) {
    StaffOrder order = found.orElseThrow(StaffOrderService::notFound);
    if (access.ownOnly() && !access.userId().equals(order.createdById())) {
      throw notFound();
    }
    return complete(Optional.of(order));
  }

  private static StaffOrder complete(Optional<StaffOrder> found) {
    StaffOrder order = found.orElseThrow(StaffOrderService::notFound);
    if (order.lines().isEmpty()) {
      throw new ApplicationException(ErrorCode.ORDER_INTEGRITY);
    }
    return order;
  }

  private static ApplicationException notFound() {
    return new ApplicationException(ErrorCode.NOT_FOUND, "The order resource was not found");
  }

  private static ApplicationException busy() {
    return new ApplicationException(
        ErrorCode.ORDER_BUSY, "The order is busy; refresh before retrying");
  }
}
