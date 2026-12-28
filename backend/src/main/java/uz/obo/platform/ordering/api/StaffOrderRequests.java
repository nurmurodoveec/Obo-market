package uz.obo.platform.ordering.api;

import java.math.BigInteger;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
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
import uz.obo.platform.ordering.application.StaffOrderService;
import uz.obo.platform.ordering.domain.OrderStatus;
import uz.obo.platform.ordering.domain.StaffOrder;
import uz.obo.platform.ordering.domain.StaffOrderFilter;

/**
 * What the staff's order endpoints accept. Anything else is one and the same {@code
 * INVALID_REQUEST}, worded as the API this one replaces words it.
 */
final class StaffOrderRequests {

  private static final String INVALID = "The checkout request is invalid";
  private static final int MAX_SEARCH_LENGTH = 160;
  private static final int MAX_REASON_LENGTH = 2000;
  private static final int MAX_LINES = 100;
  private static final int SEARCH_PAGE_SIZE = 24;
  private static final long DEEPEST_OFFSET = 1_000_000;
  private static final Pattern SEARCH_PAGE = Pattern.compile("[1-9][0-9]{0,5}");
  private static final Pattern MONEY = Pattern.compile("[1-9][0-9]{0,18}");
  private static final Set<String> SOURCES = Set.of("STORE", "WAREHOUSE", "BOTH");
  private static final Set<String> UNITS = Set.of("BOX", "BLOCK", "PIECE");
  private static final Set<String> CORRECTION_EXTRAS = Set.of("operationId", "additions");
  private static final Set<String> LINE =
      Set.of("position", "quantity", "fulfilledQuantity", "fulfillmentSource");
  private static final Set<String> LINE_EXTRAS = Set.of("unitPriceUzs", "unit", "variantId");
  private static final Set<String> ADDITION =
      Set.of("productId", "variantId", "unit", "quantity", "expectedUnitPriceUzs");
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
    Optional<String> reason =
        fields.has("reason") ? Optional.of(reason(fields.text("reason"))) : Optional.empty();
    if (status == OrderStatus.CANCELLED && reason.isEmpty()) {
      throw invalid();
    }
    return new Transition(expectedVersion, status, reason);
  }

  /**
   * The body of a correction. New lines, and a price, a unit or a variant for a line that stays,
   * are read by the running system's rules although neither is carried out here: a request that has
   * them wrongly is refused as malformed, and one that has them rightly for what they ask.
   */
  static StaffOrderService.Correction correction(Map<String, Object> body) {
    return checked(() -> {
      Fields fields = fields(body, Set.of("expectedVersion", "reason", "items"), CORRECTION_EXTRAS);
      int expectedVersion = positive(fields, "expectedVersion");
      String reason = reason(fields.text("reason"));
      boolean identified = fields.has("operationId");
      if (identified) {
        Uuids.parse(fields.text("operationId"));
      }
      boolean adds = identified;
      if (fields.has("additions")) {
        List<Fields> additions = objects(body.get("additions"), 0, ADDITION, Set.of());
        for (Fields addition : additions) {
          Uuids.parse(addition.text("productId"));
          if (!addition.isNull("variantId")) {
            Uuids.parse(addition.text("variantId"));
          }
          unit(addition.text("unit"));
          positive(addition, "quantity");
          money(addition.text("expectedUnitPriceUzs"));
        }
        if (!additions.isEmpty() && !identified) {
          throw invalid();
        }
        adds = adds || !additions.isEmpty();
      }
      boolean restates = false;
      List<StaffOrder.LineChange> lines = new ArrayList<>();
      Set<Integer> positions = new HashSet<>();
      for (Fields item : objects(body.get("items"), 1, LINE, LINE_EXTRAS)) {
        int position = positive(item, "position");
        int quantity = item.integer("quantity");
        int fulfilled = item.integer("fulfilledQuantity");
        String source = item.isNull("fulfillmentSource") ? null : item.text("fulfillmentSource");
        if (!positions.add(position)
            || quantity < 0
            || fulfilled < 0
            || fulfilled > quantity
            || (fulfilled > 0 && source == null)
            || (source != null && !SOURCES.contains(source))) {
          throw invalid();
        }
        if (item.has("unitPriceUzs")) {
          money(item.text("unitPriceUzs"));
        }
        if (item.has("unit")) {
          unit(item.text("unit"));
        }
        if (item.has("variantId") && !item.isNull("variantId")) {
          Uuids.parse(item.text("variantId"));
        }
        restates = restates || LINE_EXTRAS.stream().anyMatch(item::has);
        lines.add(new StaffOrder.LineChange(position, quantity, fulfilled, source));
      }
      return new StaffOrderService.Correction(expectedVersion, reason, adds, restates, lines);
    });
  }

  /** The search for a product to add as a new line. */
  static void productSearch(MultiValueMap<String, String> query) {
    checked(() -> {
      QueryParams params = QueryParams.of(query, "query", "page");
      String text = params.get("query").map(Whitespace::trim).orElse("");
      String page = params.get("page").orElse("1");
      if (text.length() > MAX_SEARCH_LENGTH
          || CONTROL_CHARACTER.matcher(text).find()
          || !SEARCH_PAGE.matcher(page).matches()
          || (Long.parseLong(page) - 1) * SEARCH_PAGE_SIZE > DEEPEST_OFFSET) {
        throw invalid();
      }
      return text;
    });
  }

  private static Fields fields(Map<String, Object> body, Set<String> required, Set<String> extra) {
    if (body == null
        || !body.keySet().containsAll(required)
        || !body.keySet().stream().allMatch(n -> required.contains(n) || extra.contains(n))) {
      throw invalid();
    }
    return Fields.exactly(INVALID, body, body.keySet().toArray(String[]::new));
  }

  /** A list of objects, each with the required fields and no others but the extra ones. */
  private static List<Fields> objects(
      Object value, int atLeast, Set<String> required, Set<String> extra) {
    if (!(value instanceof List<?> list) || list.size() < atLeast || list.size() > MAX_LINES) {
      throw invalid();
    }
    List<Fields> objects = new ArrayList<>(list.size());
    for (Object element : list) {
      if (!(element instanceof Map<?, ?> map)) {
        throw invalid();
      }
      Map<String, Object> typed = new LinkedHashMap<>();
      map.forEach((key, entry) -> typed.put(String.valueOf(key), entry));
      objects.add(fields(typed, required, extra));
    }
    return objects;
  }

  private static int positive(Fields fields, String name) {
    int value = fields.integer(name);
    if (value < 1) {
      throw invalid();
    }
    return value;
  }

  private static String reason(String given) {
    String text = Whitespace.trim(given);
    if (text.isEmpty()
        || text.length() > MAX_REASON_LENGTH
        || CONTROL_CHARACTER.matcher(text).find()) {
      throw invalid();
    }
    return text;
  }

  private static void unit(String name) {
    if (!UNITS.contains(name)) {
      throw invalid();
    }
  }

  /** A whole number of soums above nothing, as text, that fits the column it is kept in. */
  private static void money(String text) {
    if (!MONEY.matcher(text).matches()
        || new BigInteger(text).compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0) {
      throw invalid();
    }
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
