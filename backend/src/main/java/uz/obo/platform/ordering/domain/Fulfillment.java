package uz.obo.platform.ordering.domain;

import java.time.Instant;
import java.util.regex.Pattern;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;

/**
 * Who receives an order and how. Which details are needed depends on the delivery method:
 *
 * <ul>
 *   <li>car park: a phone number and the car's number;
 *   <li>driver: a phone number and an address;
 *   <li>trolley: a phone number, or else a description of where to find the buyer.
 * </ul>
 *
 * @param contactPhone in stored form ({@code +998} and nine digits), or {@code null}
 * @param carNumber kept only for the car park
 * @param deliveryAddress kept only for a driver
 * @param requestedAt when the buyer wants it; optional
 */
public record Fulfillment(
    DeliveryMethod deliveryMethod,
    String contactName,
    String contactPhone,
    String carNumber,
    String deliveryAddress,
    String deliveryDetails,
    String note,
    Instant requestedAt) {

  private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\u0000-\\u001f\\u007f]");

  public Fulfillment {
    boolean phone = contactPhone != null;
    boolean complete =
        deliveryMethod != null
            && switch (deliveryMethod) {
              case STORE -> true;
              case PARKING -> phone && carNumber != null;
              case DRIVER -> phone && deliveryAddress != null;
              case TROLLEY -> phone || deliveryDetails != null;
            };
    boolean valid =
        complete
            && isText(contactName, 160)
            && contactName != null
            && isText(carNumber, 40)
            && isText(deliveryAddress, 1000)
            && isText(deliveryDetails, 2000)
            && isText(note, 2000);
    if (!valid) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST, "The checkout request is invalid");
    }
  }

  /**
   * Builds a fulfillment from what the buyer typed: surrounding space is dropped, blank answers
   * count as not given, the phone number is put in its stored form, and details that do not belong
   * to the chosen delivery method are discarded.
   */
  public static Fulfillment fromInput(
      DeliveryMethod method,
      String contactName,
      String contactPhone,
      String carNumber,
      String deliveryAddress,
      String deliveryDetails,
      String note,
      Instant requestedAt) {
    String phone = blankToNull(contactPhone);
    return new Fulfillment(
        method,
        blankToNull(contactName),
        phone == null ? null : PhoneNumber.parse(phone).value(),
        method == DeliveryMethod.PARKING ? blankToNull(carNumber) : null,
        method == DeliveryMethod.DRIVER ? blankToNull(deliveryAddress) : null,
        blankToNull(deliveryDetails),
        blankToNull(note),
        requestedAt);
  }

  private static String blankToNull(String text) {
    return text == null || text.isBlank() ? null : text.strip();
  }

  /**
   * {@code null} is "not given" and always fine; otherwise bounded and without control characters.
   */
  private static boolean isText(String text, int maxLength) {
    return text == null
        || (!text.isEmpty()
            && text.length() <= maxLength
            && !CONTROL_CHARACTER.matcher(text).find());
  }
}
