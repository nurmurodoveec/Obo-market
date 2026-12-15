package uz.obo.platform.ordering.domain;

/** Who placed an order: a guest or customer on the site, or staff on a buyer's behalf. */
public enum OrderOrigin {
  GUEST,
  CUSTOMER,
  EMPLOYEE,
  ADMIN
}
