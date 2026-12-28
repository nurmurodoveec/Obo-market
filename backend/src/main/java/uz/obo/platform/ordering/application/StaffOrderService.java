package uz.obo.platform.ordering.application;

import java.math.BigInteger;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
  private static final BigInteger LARGEST_AMOUNT = BigInteger.valueOf(Long.MAX_VALUE);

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

  /**
   * A correction as it was asked for.
   *
   * @param expectedVersion the version of the order the correction was decided on
   * @param addsLines whether it brings new lines, or the identifier such a request must carry
   * @param restatesLines whether it names a price, a unit or a variant for a line it keeps
   * @param lines what each line of the order is to become
   */
  public record Correction(
      int expectedVersion,
      String reason,
      boolean addsLines,
      boolean restatesLines,
      List<StaffOrder.LineChange> lines) {
    public Correction {
      lines = List.copyOf(lines);
    }
  }

  /**
   * Changes how many of each line are ordered and gathered, and takes lines out. What a line was
   * sold as and at what price stays as it was, and no line is added: both belong to the stock
   * workflow, which is not in use.
   *
   * @throws ApplicationException {@code ORDER_STALE}, {@code ORDER_TERMINAL} and {@code
   *     ORDER_LIMIT} as for a change of status; {@code STOCK_COMMITTED_CORRECTION} for new lines;
   *     {@code ORDER_ITEMS_CHANGED} unless every line the order has is named once; {@code
   *     ORDER_UNCHANGED} when nothing would change; {@code EMPTY_ORDER} when no line would stay;
   *     {@code ORDER_NOT_PREPARED} when an order that is ready or on its way would have a line not
   *     fully gathered
   */
  public StaffOrder correct(AuthenticatedSession session, UUID orderId, Correction correction) {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    return transactions.run(
        () -> {
          OrderDeskAccess access =
              staff.requireOrderDesk(session.tokenHash(), Optional.of(OrderWork.PICK));
          if (correction.addsLines() && !access.administrator()) {
            throw new ApplicationException(
                ErrorCode.FORBIDDEN, "Only the Head Administrator can add order lines");
          }
          orders.lock(orderId);
          StaffOrder order = orders.find(orderId).orElseThrow(StaffOrderService::notFound);
          if (access.ownOnly() && !access.userId().equals(order.createdById())) {
            throw notFound();
          }
          if (order.version() != correction.expectedVersion()) {
            throw new ApplicationException(ErrorCode.ORDER_STALE);
          }
          OrderStatus status = order.receipt().status();
          if (OrderProgress.isClosed(status)) {
            throw new ApplicationException(ErrorCode.ORDER_TERMINAL);
          }
          if (order.version() == Integer.MAX_VALUE
              || order.currentRevision() == Integer.MAX_VALUE) {
            throw new ApplicationException(ErrorCode.ORDER_LIMIT);
          }
          if (correction.addsLines()) {
            throw new ApplicationException(ErrorCode.STOCK_COMMITTED_CORRECTION);
          }
          boolean stock = STOCK_WORKFLOW.equals(order.inventoryWorkflow());
          if (!stock && correction.restatesLines()) {
            throw new ApplicationException(
                ErrorCode.INVALID_REQUEST,
                "Legacy correction requests cannot supply snapshot prices, units or variants");
          }
          if (!access.administrator()) {
            throw new ApplicationException(
                ErrorCode.FORBIDDEN, "Only the Head Administrator can correct unconfirmed orders");
          }
          if (stock) {
            throw new ApplicationException(
                ErrorCode.STOCK_ACTIVATION_REQUIRED, "The V5 workflow is not active");
          }
          List<StaffOrder.Line> current = order.lines();
          if (current.isEmpty()) {
            throw new ApplicationException(ErrorCode.ORDER_INTEGRITY);
          }
          Map<Integer, StaffOrder.LineChange> changes = new HashMap<>();
          correction.lines().forEach(change -> changes.put(change.position(), change));
          if (changes.size() != current.size()
              || !current.stream().allMatch(line -> changes.containsKey(line.position()))) {
            throw new ApplicationException(ErrorCode.ORDER_ITEMS_CHANGED);
          }
          if (current.stream().allMatch(line -> isSame(line, changes.get(line.position())))) {
            throw new ApplicationException(ErrorCode.ORDER_UNCHANGED);
          }
          List<StaffOrder.LineChange> kept = new ArrayList<>();
          BigInteger total = BigInteger.ZERO;
          boolean gathered = status == OrderStatus.READY || status == OrderStatus.DELIVERING;
          for (StaffOrder.Line line : current) {
            StaffOrder.LineChange change = changes.get(line.position());
            if (change.quantity() == 0) {
              continue;
            }
            BigInteger lineTotal =
                BigInteger.valueOf(line.line().unitPriceUzs())
                    .multiply(BigInteger.valueOf(change.quantity()));
            total = total.add(lineTotal);
            if (total.compareTo(LARGEST_AMOUNT) > 0) {
              throw new ApplicationException(
                  ErrorCode.MONEY_OVERFLOW, "The corrected total exceeds the supported range");
            }
            if (gathered
                && (change.fulfilledQuantity() != change.quantity()
                    || change.fulfillmentSource() == null)) {
              throw new ApplicationException(
                  ErrorCode.ORDER_NOT_PREPARED,
                  "Prepared orders must keep every remaining item prepared");
            }
            kept.add(change);
          }
          if (kept.isEmpty()) {
            throw new ApplicationException(ErrorCode.EMPTY_ORDER);
          }
          orders.correct(
              order, kept, total.longValueExact(), correction.reason(), access.userId(), now);
          return complete(orders.find(orderId));
        },
        StaffOrderService::busy);
  }

  /**
   * The products a new line could be chosen from. Lines are added only under the stock workflow, so
   * this refuses every order there is.
   *
   * @throws ApplicationException {@code STOCK_COMMITTED_CORRECTION}, always, for an order that
   *     exists
   */
  public void productsForNewLine(AuthenticatedSession session, UUID orderId) {
    transactions.run(
        () -> {
          staff.requireAdministrator(session.tokenHash());
          orders.find(orderId).orElseThrow(StaffOrderService::notFound);
          throw new ApplicationException(
              ErrorCode.STOCK_COMMITTED_CORRECTION,
              "New lines can be added only before V5 confirmation");
        },
        StaffOrderService::busy);
  }

  private static boolean isSame(StaffOrder.Line line, StaffOrder.LineChange change) {
    return change.quantity() == line.line().quantity()
        && change.fulfilledQuantity() == line.line().fulfilledQuantity()
        && Objects.equals(change.fulfillmentSource(), line.line().fulfillmentSource());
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
