package uz.obo.platform.identity.domain;

/** What kind of account signs in. A customer signs in by phone, staff by login name. */
public enum Role {
  CUSTOMER,
  EMPLOYEE,
  ADMIN
}
