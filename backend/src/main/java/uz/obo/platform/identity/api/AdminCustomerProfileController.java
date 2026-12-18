package uz.obo.platform.identity.api;

import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.text.Whitespace;
import uz.obo.platform.common.web.Fields;
import uz.obo.platform.common.web.ItemResponse;
import uz.obo.platform.common.web.MaxBody;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.common.web.Uuids;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.CustomerProfileService;
import uz.obo.platform.identity.application.RequireSession;
import uz.obo.platform.identity.domain.Role;
import uz.obo.platform.identity.domain.customer.CustomerProfile;

/**
 * A customer's profile, for the administrator. The address names the profile, not the account.
 * Contract: {@code api/openapi/identity.yaml}.
 */
@RestController
class AdminCustomerProfileController {

  static final String INVALID = "The customer profile request is invalid";

  private static final String PROFILE = "/api/admin/customers/{customerId}/profile";
  private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\u0000-\\u001f\\u007f]");
  private static final int MAX_NAME_LENGTH = 160;
  private static final int MAX_PHONE_LENGTH = 64;
  private static final int MAX_REASON_LENGTH = 2000;

  private final CustomerProfileService profiles;

  AdminCustomerProfileController(CustomerProfileService profiles) {
    this.profiles = profiles;
  }

  record Profile(UUID customerId, UUID userId, String displayName, String phone, int version) {
    static ItemResponse<Profile> of(CustomerProfile profile) {
      return new ItemResponse<>(
          new Profile(
              profile.customerId(),
              profile.userId(),
              profile.displayName(),
              profile.phone().value(),
              profile.version()));
    }
  }

  @GetMapping(PROFILE)
  @RequireSession(roles = Role.ADMIN)
  ItemResponse<Profile> read(
      AuthenticatedSession session,
      @PathVariable String customerId,
      @RequestParam MultiValueMap<String, String> query) {
    noQuery(query);
    return Profile.of(profiles.read(session, id(customerId)));
  }

  @PatchMapping(PROFILE)
  @MaxBody(8 * 1024)
  @RequireSession(roles = Role.ADMIN)
  ItemResponse<Profile> change(
      AuthenticatedSession session,
      @PathVariable String customerId,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    noQuery(query);
    UUID id = id(customerId);
    Fields fields =
        Fields.exactly(
            INVALID, body, "expectedVersion", "displayName", "phone", "reason", "confirmed");
    int expectedVersion = fields.integer("expectedVersion");
    // The administrator ticks a box before a customer's identity is changed; nothing else will do.
    if (expectedVersion < 1 || !fields.flag("confirmed")) {
      throw fields.invalid();
    }
    String displayName = text(fields, "displayName", MAX_NAME_LENGTH);
    String typedPhone = text(fields, "phone", MAX_PHONE_LENGTH);
    String reason = text(fields, "reason", MAX_REASON_LENGTH);
    return Profile.of(
        profiles.change(session, id, displayName, phone(typedPhone), expectedVersion, reason));
  }

  /** Text without the space around it: something, within {@code max}, no control characters. */
  private static String text(Fields fields, String name, int max) {
    String text = Whitespace.trim(fields.text(name));
    if (text.isEmpty() || text.length() > max || CONTROL_CHARACTER.matcher(text).find()) {
      throw fields.invalid();
    }
    return text;
  }

  /** A phone number as typed. One that is none is refused in the running system's words. */
  private static PhoneNumber phone(String typed) {
    try {
      return PhoneNumber.parse(typed);
    } catch (ApplicationException notANumber) {
      throw new ApplicationException(ErrorCode.INVALID_PHONE, "Invalid domain input");
    }
  }

  private static UUID id(String value) {
    try {
      return Uuids.parse(value);
    } catch (ApplicationException notAnId) {
      throw invalid();
    }
  }

  private static void noQuery(MultiValueMap<String, String> query) {
    try {
      QueryParams.of(query);
    } catch (ApplicationException unexpected) {
      throw invalid();
    }
  }

  private static ApplicationException invalid() {
    return new ApplicationException(ErrorCode.INVALID_REQUEST, INVALID);
  }
}
