package uz.obo.platform.identity.application;

import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.identity.domain.Role;
import uz.obo.platform.identity.domain.staff.StaffAccess;
import uz.obo.platform.identity.domain.staff.StaffDirectory;

/**
 * The first thing every staff operation does inside its transaction: take the permission lock, then
 * check the session again under lock. From then until the transaction ends, nobody can change what
 * this member of staff may do, sign them out or disable them.
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
class StaffGate {

  private final AuthService auth;
  private final StaffDirectory directory;

  StaffGate(AuthService auth, StaffDirectory directory) {
    this.auth = auth;
    this.directory = directory;
  }

  /**
   * @param forChange {@code true} when the operation changes roles, employees or their access
   * @throws ApplicationException {@code UNAUTHENTICATED}, {@code PASSWORD_CHANGE_REQUIRED} or, for
   *     anyone but the administrator, {@code FORBIDDEN}
   */
  AuthenticatedSession administrator(String tokenHash, boolean forChange) {
    directory.lockPermissions(forChange);
    return live(tokenHash, Set.of(Role.ADMIN));
  }

  /** The administrator or an employee. */
  AuthenticatedSession staff(String tokenHash) {
    directory.lockPermissions(false);
    return live(tokenHash, Set.of(Role.ADMIN, Role.EMPLOYEE));
  }

  StaffAccess accessOf(AuthenticatedSession staff) {
    if (staff.account().role() == Role.ADMIN) {
      return StaffAccess.ofAdministrator();
    }
    return new StaffAccess(
        false, staff.account().employeeId(), directory.permissionsOf(staff.account().employeeId()));
  }

  private AuthenticatedSession live(String tokenHash, Set<Role> allowed) {
    AuthenticatedSession session = auth.lockLiveSession(tokenHash);
    if (!allowed.contains(session.account().role())) {
      throw new ApplicationException(ErrorCode.FORBIDDEN);
    }
    return session;
  }
}
