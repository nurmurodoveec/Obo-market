package uz.obo.platform.catalog.application;

import java.util.Optional;
import java.util.UUID;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.identity.application.AuthenticatedSession;

/**
 * Whose prices the catalog is shown at.
 *
 * @param wholesaleCustomerId the customer, when an administrator has approved them for wholesale
 *     prices: they see those, with their personal prices on top. Empty for everyone else (a guest,
 *     an employee, the administrator, a customer who is not approved), who see retail prices.
 */
public record CatalogViewer(Optional<UUID> wholesaleCustomerId) {

  /**
   * @param session the session the request arrived with, if any
   * @throws ApplicationException {@code FORBIDDEN} for a customer's account that has no customer
   *     record, as in the running system
   */
  public static CatalogViewer of(Optional<AuthenticatedSession> session) {
    if (session.isEmpty() || !session.get().isCustomer()) {
      return new CatalogViewer(Optional.empty());
    }
    UUID customer =
        session
            .get()
            .customerId()
            .orElseThrow(() ->
                new ApplicationException(ErrorCode.FORBIDDEN, "Customer access is unavailable"));
    return new CatalogViewer(
        session.get().wholesaleApproved() ? Optional.of(customer) : Optional.empty());
  }
}
