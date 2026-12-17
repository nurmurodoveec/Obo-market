package uz.obo.platform.common.transaction;

import java.sql.SQLException;
import org.springframework.dao.DataIntegrityViolationException;

/** Tells apart the reasons the database refuses a write that breaks one of its rules. */
public final class ConstraintViolations {

  private static final String FOREIGN_KEY_VIOLATION = "23503";

  private ConstraintViolations() {}

  /**
   * Whether the write was refused because a row it refers to is gone, or a row still refers to the
   * one being removed: a foreign key, not a value the caller sent.
   */
  public static boolean isBrokenReference(DataIntegrityViolationException refused) {
    return refused.getMostSpecificCause() instanceof SQLException cause
        && FOREIGN_KEY_VIOLATION.equals(cause.getSQLState());
  }
}
