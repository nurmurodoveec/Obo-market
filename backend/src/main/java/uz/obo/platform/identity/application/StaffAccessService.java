package uz.obo.platform.identity.application;

import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.page.PageResult;
import uz.obo.platform.common.transaction.SerializableTransactions;
import uz.obo.platform.identity.domain.staff.CustomerCard;
import uz.obo.platform.identity.domain.staff.Permission;
import uz.obo.platform.identity.domain.staff.StaffAccess;
import uz.obo.platform.identity.domain.staff.StaffDirectory;

/**
 * What a member of staff may do, and the check other modules make before a staff operation. The
 * administrator may do everything; an employee what their active roles allow; nobody anything by
 * default.
 */
@Service
public class StaffAccessService {

  private final StaffGate gate;
  private final StaffDirectory directory;
  private final SerializableTransactions transactions;

  StaffAccessService(
      StaffGate gate, StaffDirectory directory, SerializableTransactions transactions) {
    this.gate = gate;
    this.directory = directory;
    this.transactions = transactions;
  }

  /** What the signed-in member of staff may do right now. */
  public StaffAccess access(AuthenticatedSession session) {
    return transactions.run(
        () -> gate.accessOf(gate.staff(session.tokenHash())), StaffAccessService::busy);
  }

  /**
   * For a staff operation of any module, as the first step inside its own transaction: checks the
   * session under lock and that it may do this. Until the transaction ends the permission cannot be
   * taken away, so the operation is never half authorised.
   *
   * @throws ApplicationException {@code UNAUTHENTICATED}, {@code PASSWORD_CHANGE_REQUIRED} or
   *     {@code FORBIDDEN}
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public AuthenticatedSession requirePermission(String tokenHash, Permission permission) {
    AuthenticatedSession staff = gate.staff(tokenHash);
    if (!gate.accessOf(staff).allows(permission)) {
      throw new ApplicationException(ErrorCode.FORBIDDEN);
    }
    return staff;
  }

  /**
   * For an operation only the administrator may perform, in any module, as the first step inside
   * its own transaction: checks the session under lock and that it is the administrator's.
   *
   * @throws ApplicationException {@code UNAUTHENTICATED}, {@code PASSWORD_CHANGE_REQUIRED} or
   *     {@code FORBIDDEN}
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public AuthenticatedSession requireAdministrator(String tokenHash) {
    return gate.administrator(tokenHash, false);
  }

  /**
   * For reading orders, in the ordering module, as the first step inside its own transaction:
   * checks the session under lock and that this member of staff may see orders at all.
   *
   * @param work what is about to be done to an order, if anything; the employee's roles must allow
   *     that too
   * @throws ApplicationException {@code UNAUTHENTICATED}, {@code PASSWORD_CHANGE_REQUIRED} or
   *     {@code FORBIDDEN}
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public OrderDeskAccess requireOrderDesk(String tokenHash, Optional<OrderWork> work) {
    AuthenticatedSession staff = gate.staff(tokenHash);
    StaffAccess access = gate.accessOf(staff);
    if (access.headAdministrator()) {
      return new OrderDeskAccess(staff.userId(), true, false);
    }
    boolean all = access.allows(Permission.ORDERS_READ_ALL);
    if (access.employeeId() == null || !(all || access.allows(Permission.ORDERS_READ_OWN))) {
      throw new ApplicationException(ErrorCode.FORBIDDEN);
    }
    work.ifPresent(kind -> {
      Permission needed =
          switch (kind) {
            case UPDATE -> Permission.ORDERS_UPDATE;
            case PICK -> Permission.ORDERS_PICK;
            case ISSUE -> Permission.ORDERS_ISSUE;
          };
      if (!access.allows(needed)) {
        throw new ApplicationException(ErrorCode.FORBIDDEN);
      }
    });
    return new OrderDeskAccess(staff.userId(), false, !all);
  }

  /**
   * Customers who can sign in, for staff who serve them. Needs {@link Permission#CUSTOMERS_LOOKUP}.
   *
   * @param search part of a name or a phone number, or a whole customer profile id
   */
  public PageResult<CustomerCard> customers(
      AuthenticatedSession session, Optional<String> search, PageQuery page) {
    return transactions.run(
        () -> {
          requirePermission(session.tokenHash(), Permission.CUSTOMERS_LOOKUP);
          return directory.customers(search, page);
        },
        StaffAccessService::busy);
  }

  static ApplicationException busy() {
    return new ApplicationException(ErrorCode.RBAC_STALE);
  }
}
