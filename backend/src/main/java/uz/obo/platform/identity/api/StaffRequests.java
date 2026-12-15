package uz.obo.platform.identity.api;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.util.MultiValueMap;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.web.Fields;
import uz.obo.platform.common.web.PageParams;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.common.web.Uuids;
import uz.obo.platform.identity.domain.staff.Permission;

/**
 * How the staff endpoints read what they are sent. They share their rules and the wording of their
 * refusal, which differs from the rest of the API because the system being replaced words it so.
 */
final class StaffRequests {

  static final String INVALID = "The employee access request is invalid";

  private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\u0000-\\u001f\\u007f]");
  private static final Pattern LOGIN = Pattern.compile("[a-z0-9][a-z0-9._-]{2,79}");
  private static final int MAX_PAGE = 100_000;
  private static final int MAX_SEARCH_LENGTH = 100;
  private static final int MAX_REASON_LENGTH = 2000;
  private static final int MAX_ROLES_PER_EMPLOYEE = 50;

  private StaffRequests() {}

  static ApplicationException invalid() {
    return new ApplicationException(ErrorCode.INVALID_REQUEST, INVALID);
  }

  /** A body with exactly these fields besides the two every change carries. */
  static Fields change(Map<String, Object> body, String... names) {
    String[] all = new String[names.length + 2];
    System.arraycopy(names, 0, all, 0, names.length);
    all[names.length] = "reason";
    all[names.length + 1] = "confirmed";
    Fields fields = Fields.exactly(INVALID, body, all);
    // The administrator ticks a box before any change to who may do what; nothing else will do.
    if (!fields.flag("confirmed")) {
      throw invalid();
    }
    return fields;
  }

  static String reason(Fields fields) {
    return text(fields, "reason", MAX_REASON_LENGTH);
  }

  /**
   * Text without the space around it: something, within {@code max}, without control characters.
   */
  static String text(Fields fields, String name, int max) {
    String text = fields.text(name).strip();
    if (text.isEmpty() || text.length() > max || CONTROL_CHARACTER.matcher(text).find()) {
      throw invalid();
    }
    return text;
  }

  /** A login in its stored form: trimmed and in lower case. */
  static String login(Fields fields) {
    String login = fields.text("login").strip().toLowerCase(Locale.ROOT);
    if (!LOGIN.matcher(login).matches()) {
      throw invalid();
    }
    return login;
  }

  /** The version of the record the administrator was looking at. */
  static int expectedVersion(Fields fields) {
    int version = fields.integer("expectedVersion");
    if (version < 1) {
      throw invalid();
    }
    return version;
  }

  static List<Permission> permissions(Fields fields) {
    List<String> codes = fields.texts("permissions");
    if (new HashSet<>(codes).size() != codes.size()) {
      throw invalid();
    }
    return codes.stream()
        .map(code -> Permission.ofCode(code).orElseThrow(StaffRequests::invalid))
        .toList();
  }

  /** Role ids as written: each one an id, none twice, no more than an employee can hold. */
  static List<String> roleIds(Fields fields) {
    List<String> ids = fields.texts("roleIds");
    if (ids.size() > MAX_ROLES_PER_EMPLOYEE || new HashSet<>(ids).size() != ids.size()) {
      throw invalid();
    }
    ids.forEach(StaffRequests::id);
    return ids;
  }

  static UUID id(String value) {
    try {
      return Uuids.parse(value);
    } catch (ApplicationException notAnId) {
      throw invalid();
    }
  }

  /** No query string at all. */
  static void noQuery(MultiValueMap<String, String> query) {
    list(query, new String[0]);
  }

  /** The query string of a list: {@code page}, {@code limit} and a search text. */
  record Listing(PageQuery page, Optional<String> search) {}

  static Listing listing(MultiValueMap<String, String> query) {
    return list(query, "page", "limit", "query");
  }

  private static Listing list(MultiValueMap<String, String> query, String... accepted) {
    try {
      QueryParams params = QueryParams.of(query, accepted);
      PageQuery page = PageParams.of(params);
      Optional<String> search = params.get("query").map(String::strip);
      boolean valid =
          page.page() <= MAX_PAGE
              && search
                  .filter(text ->
                      text.length() > MAX_SEARCH_LENGTH || CONTROL_CHARACTER.matcher(text).find())
                  .isEmpty();
      if (!valid) {
        throw invalid();
      }
      return new Listing(page, search.filter(text -> !text.isEmpty()));
    } catch (ApplicationException refused) {
      throw invalid();
    }
  }
}
