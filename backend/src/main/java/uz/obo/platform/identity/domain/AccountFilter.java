package uz.obo.platform.identity.domain;

/**
 * Which accounts an administrator wants to see. The administrator's own account is never listed.
 *
 * @param role only customers or only employees; {@code null} for both
 * @param customerKind narrows customers further; {@code null} for all
 * @param order {@code null} means {@link Order#NEWEST}
 * @param search matched against names, sign-in names and ids; {@code null} or blank for no search
 */
public record AccountFilter(Role role, CustomerKind customerKind, Order order, String search) {

  /** How a customer buys. */
  public enum CustomerKind {
    /** Not approved for wholesale prices. */
    RETAIL,
    /** Approved for wholesale prices. */
    PERMANENT,
    /** Approved for wholesale prices and currently owing money. */
    DEBT
  }

  public enum Order {
    NEWEST,
    /** By display name; needs a {@code role}, because customers and employees are named apart. */
    NAME
  }

  public AccountFilter {
    boolean valid =
        role != Role.ADMIN
            && (customerKind == null || role == Role.CUSTOMER)
            && (order != Order.NAME || role != null);
    if (!valid) {
      throw new IllegalArgumentException("this combination of filters lists nothing meaningful");
    }
    search = search == null || search.isBlank() ? null : search.strip();
  }

  public boolean byName() {
    return order == Order.NAME;
  }
}
