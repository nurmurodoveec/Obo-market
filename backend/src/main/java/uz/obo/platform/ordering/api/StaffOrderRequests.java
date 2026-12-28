package uz.obo.platform.ordering.api;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.util.MultiValueMap;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.text.Whitespace;
import uz.obo.platform.common.web.Fields;
import uz.obo.platform.common.web.PageParams;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.common.web.Uuids;
import uz.obo.platform.ordering.domain.OrderStatus;
import uz.obo.platform.ordering.domain.StaffOrderFilter;

/**
 * What the staff's order endpoints accept. Anything else is one and the same {@code
 * INVALID_REQUEST}, worded as the API this one replaces words it.
 */
final class StaffOrderRequests {

  private static final String INVALID = "The checkout request is invalid";
  private static final int MAX_SEARCH_LENGTH = 160;
  private static final int MAX_REASON_LENGTH = 2000;
  private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\u0000-\\u001f\\u007f]");

  /** A moment in UTC; the seconds may be left out. */
  private static final Pattern UTC_MOMENT =
      Pattern.compile(
          "(\\d{4}-\\d\\d-\\d\\dT(?:[01]\\d|2[0-3]):[0-5]\\d)(:[0-5]\\d(?:\\.\\d+)?)?Z");

  private StaffOrderRequests() {}

  record Listing(StaffOrderFilter filter, PageQuery page) {}

  /** What changing an order's status takes. */
  record Transition(int expectedVersion, OrderStatus status, Optional<String> reason) {}

  static void noQuery(MultiValueMap<String, String> query) {
    checked(() -> QueryParams.of(query));
  }

  static UUID id(String value) {
    return checked(() -> Uuids.parse(value));
  }

  static Listing listing(MultiValueMap<String, String> query) {
    return checked(() -> {
      QueryParams params =
          QueryParams.of(
              query, "page", "limit", "status", "from", "to", "search", "customerId", "sort");
      Optional<Instant> from = params.get("from").map(StaffOrderRequests::moment);
      Optional<Instant> to = params.get("to").map(StaffOrderRequests::moment);
      if (from.isPresent() && to.isPresent() && !from.get().isBefore(to.get())) {
        throw invalid();
      }
      Optional<String> search = params.get("search").map(Whitespace::trim);
      if (search.filter(text -> text.length() > MAX_SEARCH_LENGTH).isPresent()) {
        throw invalid();
      }
      return new Listing(
          new StaffOrderFilter(
              Optional.empty(),
              params.get("status").map(StaffOrderRequests::status),
              params.get("customerId").map(Uuids::parse),
              from,
              to,
              search.filter(text -> !text.isEmpty()),
              params
                  .get("sort")
                  .map(StaffOrderRequests::sort)
                  .orElse(StaffOrderFilter.Sort.CREATED_DESC)),
          PageParams.of(params));
    });
  }

  /**
   * The body of a status change. Stock set aside for the order's lines ({@code allocations}) is not
   * accepted: this system keeps no stock.
   */
  static Transition transition(Map<String, Object> body) {
    if (body == null
        || !body.keySet().containsAll(Set.of("expectedVersion", "status"))
        || !Set.of("expectedVersion", "status", "reason").containsAll(body.keySet())) {
      throw invalid();
    }
    Fields fields = Fields.exactly(INVALID, body, body.keySet().toArray(String[]::new));
    int expectedVersion = fields.integer("expectedVersion");
    if (expectedVersion < 1) {
      throw invalid();
    }
    OrderStatus status = status(fields.text("status"));
    Optional<String> reason = Optional.empty();
    if (fields.has("reason")) {
      String text = Whitespace.trim(fields.text("reason"));
      if (text.isEmpty()
          || text.length() > MAX_REASON_LENGTH
          || CONTROL_CHARACTER.matcher(text).find()) {
        throw invalid();
      }
      reason = Optional.of(text);
    }
    if (status == OrderStatus.CANCELLED && reason.isEmpty()) {
      throw invalid();
    }
    return new Transition(expectedVersion, status, reason);
  }

  private static OrderStatus status(String name) {
    for (OrderStatus status : OrderStatus.values()) {
      if (status.name().equals(name)) {
        return status;
      }
    }
    throw invalid();
  }

  private static StaffOrderFilter.Sort sort(String name) {
    return switch (name) {
      case "created_desc" -> StaffOrderFilter.Sort.CREATED_DESC;
      case "created_asc" -> StaffOrderFilter.Sort.CREATED_ASC;
      case "total_desc" -> StaffOrderFilter.Sort.TOTAL_DESC;
      case "total_asc" -> StaffOrderFilter.Sort.TOTAL_ASC;
      default -> throw invalid();
    };
  }

  /** To the millisecond, as orders are stored. */
  private static Instant moment(String text) {
    Matcher parts = UTC_MOMENT.matcher(text);
    if (!parts.matches()) {
      throw invalid();
    }
    try {
      return Instant.parse(parts.group(1) + (parts.group(2) == null ? ":00" : parts.group(2)) + "Z")
          .truncatedTo(ChronoUnit.MILLIS);
    } catch (DateTimeException impossible) {
      throw invalid();
    }
  }

  private static <T> T checked(Supplier<T> reading) {
    try {
      return reading.get();
    } catch (ApplicationException malformed) {
      if (malformed.code() == ErrorCode.INVALID_REQUEST) {
        throw invalid();
      }
      throw malformed;
    }
  }

  private static ApplicationException invalid() {
    return new ApplicationException(ErrorCode.INVALID_REQUEST, INVALID);
  }
}
