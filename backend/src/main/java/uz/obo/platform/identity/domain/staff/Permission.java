package uz.obo.platform.identity.domain.staff;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Everything an employee can be allowed to do. Roles are free to name and combine; what they can
 * grant is this fixed list, which the database also enforces. The administrator has all of them
 * without holding a role.
 */
public enum Permission {
  CATALOG_READ("catalog.read"),
  CATALOG_WRITE("catalog.write"),
  ORDERS_READ_OWN("orders.read.own"),
  ORDERS_READ_ALL("orders.read.all"),
  ORDERS_CREATE("orders.create"),
  ORDERS_UPDATE("orders.update"),
  ORDERS_PICK("orders.pick"),
  ORDERS_ISSUE("orders.issue"),
  INVENTORY_READ("inventory.read"),
  INVENTORY_RECEIVE("inventory.receive"),
  INVENTORY_WRITEOFF("inventory.writeoff"),
  INVENTORY_ADJUST("inventory.adjust"),
  INVENTORY_TRANSFER("inventory.transfer"),
  LOCATIONS_MANAGE("locations.manage"),
  CUSTOMERS_LOOKUP("customers.lookup"),
  PRICES_READ("prices.read");

  private static final Map<String, Permission> BY_CODE =
      Arrays.stream(values()).collect(Collectors.toMap(Permission::code, Function.identity()));

  private final String code;

  Permission(String code) {
    this.code = code;
  }

  /** The name the permission is stored and sent under, for example {@code orders.pick}. */
  public String code() {
    return code;
  }

  public static Optional<Permission> ofCode(String code) {
    return Optional.ofNullable(BY_CODE.get(code));
  }
}
