package uz.obo.platform.identity.application;

/** The kinds of change to an order that an employee's roles can allow. */
public enum OrderWork {
  /** Moving an order along, or cancelling it. */
  UPDATE,
  /** Gathering its goods. */
  PICK,
  /** Handing it over. */
  ISSUE
}
