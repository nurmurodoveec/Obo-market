package uz.obo.platform.common.money;

import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/**
 * A positive amount of Uzbek so'm. So'm has no minor unit, so amounts are whole numbers: {@code
 * long} here, {@code bigint} in the database, a decimal string in JSON.
 */
public record Uzs(long amount) implements Comparable<Uzs> {

  public Uzs {
    if (amount <= 0) {
      throw new ApplicationException(ErrorCode.INVALID_MONEY);
    }
  }

  public static Uzs of(long amount) {
    return new Uzs(amount);
  }

  /** The price of {@code quantity} items at this price each. */
  public Uzs times(int quantity) {
    if (quantity <= 0) {
      throw new ApplicationException(ErrorCode.INVALID_QUANTITY);
    }
    try {
      return new Uzs(Math.multiplyExact(amount, quantity));
    } catch (ArithmeticException overflow) {
      throw new ApplicationException(ErrorCode.MONEY_OVERFLOW);
    }
  }

  /**
   * This amount split into {@code parts}, rounded half up to a whole so'm. Fails when the result
   * would round to zero, because nothing is sold for free.
   */
  public Uzs dividedHalfUp(int parts) {
    if (parts <= 0) {
      throw new ApplicationException(ErrorCode.INVALID_PACKAGING);
    }
    long quotient = amount / parts;
    long remainder = amount % parts;
    return new Uzs(remainder * 2 >= parts ? quotient + 1 : quotient);
  }

  /** The form used in JSON, for example {@code "486000"}. */
  public String toDecimalString() {
    return Long.toString(amount);
  }

  @Override
  public int compareTo(Uzs other) {
    return Long.compare(amount, other.amount);
  }
}
