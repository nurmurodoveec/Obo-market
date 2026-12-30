package uz.obo.platform.payment.api;

import java.math.BigInteger;
import java.time.DateTimeException;
import java.time.Instant;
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
import uz.obo.platform.payment.application.FinanceService;
import uz.obo.platform.payment.domain.Finance;

/**
 * What the finance endpoints accept. Anything else is one and the same {@code INVALID_REQUEST},
 * worded as the API this one replaces words it.
 */
final class FinanceRequests {

  private static final String INVALID = "The financial request is invalid";
  private static final int MAX_SEARCH_LENGTH = 160;
  private static final Pattern AMOUNT = Pattern.compile("0|[1-9][0-9]{0,18}");
  private static final Pattern SIGNED_AMOUNT = Pattern.compile("-?[1-9][0-9]{0,18}");
  private static final int MAX_REASON_LENGTH = 2000;
  private static final int LAST_REVISION_TO_CORRECT = Integer.MAX_VALUE - 1;
  private static final BigInteger LARGEST = BigInteger.valueOf(Long.MAX_VALUE);

  /** A moment in UTC; the seconds may be left out. */
  private static final Pattern UTC_MOMENT =
      Pattern.compile(
          "(\\d{4}-\\d\\d-\\d\\dT(?:[01]\\d|2[0-3]):[0-5]\\d)(:[0-5]\\d(?:\\.\\d+)?)?Z");

  private FinanceRequests() {}

  record CustomerListing(Optional<String> search, PageQuery page) {}

  /** A part of an account: one page, and the time it was recorded in. */
  record Period(Optional<Instant> from, Optional<Instant> to, PageQuery page) {}

  static void noQuery(MultiValueMap<String, String> query) {
    checked(() -> QueryParams.of(query));
  }

  static UUID id(String value) {
    return checked(() -> Uuids.parse(value));
  }

  static CustomerListing customers(MultiValueMap<String, String> query) {
    return checked(() -> {
      QueryParams params = QueryParams.of(query, "page", "limit", "search");
      Optional<String> search = params.get("search").map(Whitespace::trim);
      if (search.filter(text -> text.length() > MAX_SEARCH_LENGTH).isPresent()) {
        throw invalid();
      }
      return new CustomerListing(search.filter(text -> !text.isEmpty()), PageParams.of(params));
    });
  }

  static Period period(MultiValueMap<String, String> query) {
    return checked(() -> {
      QueryParams params = QueryParams.of(query, "page", "limit", "from", "to");
      PageQuery page = PageParams.of(params);
      Optional<Instant> from = params.get("from").map(FinanceRequests::moment);
      Optional<Instant> to = params.get("to").map(FinanceRequests::moment);
      if (from.isPresent() && to.isPresent() && !from.get().isBefore(to.get())) {
        throw invalid();
      }
      return new Period(from, to, page);
    });
  }

  /**
   * The body that records an order as paid for. Nothing paid goes with {@code CREDIT} and neither a
   * method nor a time; anything paid goes with another mode and both.
   */
  static FinanceService.Settlement settlement(Map<String, Object> body) {
    return checked(() -> {
      if (body == null) {
        throw invalid();
      }
      Fields fields =
          Fields.exactly(
              INVALID,
              body,
              "operationId",
              "confirmed",
              "expectedVersion",
              "expectedRevision",
              "mode",
              "paidUzs",
              "method",
              "receivedAt");
      UUID operation = Uuids.parse(fields.text("operationId"));
      if (!fields.flag("confirmed")) {
        throw invalid();
      }
      int version = positive(fields, "expectedVersion");
      int revision = positive(fields, "expectedRevision");
      Finance.SettlementMode mode = named(Finance.SettlementMode.class, fields.text("mode"));
      String amount = fields.text("paidUzs");
      if (!AMOUNT.matcher(amount).matches()
          || new BigInteger(amount).compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0) {
        throw invalid();
      }
      long paid = Long.parseLong(amount);
      Finance.PaymentMethod method =
          fields.isNull("method")
              ? null
              : named(Finance.PaymentMethod.class, fields.text("method"));
      String receivedAt = fields.isNull("receivedAt") ? null : fields.text("receivedAt");
      Instant received = receivedAt == null ? null : moment(receivedAt);
      boolean credit = mode == Finance.SettlementMode.CREDIT;
      if (paid == 0
          ? !credit || method != null || received != null
          : credit || method == null || received == null) {
        throw invalid();
      }
      return new FinanceService.Settlement(
          operation, version, revision, mode, paid, method, receivedAt, received);
    });
  }

  /** The body that records a debt from before these records: an amount above nothing. */
  static FinanceService.Movement opening(Map<String, Object> body) {
    return checked(() -> {
      FinanceService.Movement movement = movement(body);
      if (movement.amountUzs() < 0) {
        throw invalid();
      }
      return movement;
    });
  }

  /** The body that adjusts what a customer owes: an amount above or below nothing, never none. */
  static FinanceService.Movement adjustment(Map<String, Object> body) {
    return checked(() -> movement(body));
  }

  private static FinanceService.Movement movement(Map<String, Object> body) {
    Fields fields =
        Fields.exactly(
            INVALID, body, "operationId", "confirmed", "expectedVersion", "amountUzs", "reason");
    UUID operation = operation(fields);
    int version = positive(fields, "expectedVersion");
    return new FinanceService.Movement(
        operation, version, amount(fields, SIGNED_AMOUNT), reason(fields));
  }

  /**
   * The body that records a payment of a debt. A reason and the order it is counted towards may be
   * left out; neither may be {@code null}.
   */
  static FinanceService.DebtPayment debtPayment(Map<String, Object> body) {
    return checked(() -> {
      Fields fields =
          Fields.of(
              body,
              Set.of(
                  "operationId",
                  "confirmed",
                  "expectedVersion",
                  "amountUzs",
                  "method",
                  "receivedAt"),
              Set.of("reason", "orderId"));
      UUID operation = operation(fields);
      int version = positive(fields, "expectedVersion");
      long amount = amount(fields, SIGNED_AMOUNT);
      if (amount < 0) {
        throw invalid();
      }
      Finance.PaymentMethod method = named(Finance.PaymentMethod.class, fields.text("method"));
      String receivedAt = fields.text("receivedAt");
      return new FinanceService.DebtPayment(
          operation,
          version,
          amount,
          method,
          receivedAt,
          moment(receivedAt),
          fields.has("reason") ? reason(fields) : null,
          fields.has("orderId") ? Uuids.parse(fields.text("orderId")) : null);
    });
  }

  /** The body that records what a payment really was; the amount may be nothing. */
  static FinanceService.Correction correction(Map<String, Object> body) {
    return checked(() -> {
      Fields fields =
          Fields.exactly(
              INVALID,
              body,
              "operationId",
              "confirmed",
              "expectedVersion",
              "expectedCorrectionRevision",
              "amountUzs",
              "method",
              "receivedAt",
              "reason");
      UUID operation = operation(fields);
      int version = positive(fields, "expectedVersion");
      int revision = fields.integer("expectedCorrectionRevision");
      if (revision < 0 || revision > LAST_REVISION_TO_CORRECT) {
        throw invalid();
      }
      long amount = amount(fields, AMOUNT);
      Finance.PaymentMethod method = named(Finance.PaymentMethod.class, fields.text("method"));
      String receivedAt = fields.text("receivedAt");
      return new FinanceService.Correction(
          operation,
          version,
          revision,
          amount,
          method,
          receivedAt,
          moment(receivedAt),
          reason(fields));
    });
  }

  private static UUID operation(Fields fields) {
    UUID operation = Uuids.parse(fields.text("operationId"));
    if (!fields.flag("confirmed")) {
      throw invalid();
    }
    return operation;
  }

  private static long amount(Fields fields, Pattern shape) {
    String amount = fields.text("amountUzs");
    if (!shape.matcher(amount).matches() || new BigInteger(amount).abs().compareTo(LARGEST) > 0) {
      throw invalid();
    }
    return Long.parseLong(amount);
  }

  /**
   * Why: 1 to 2000 characters once the space around them is gone, none of them a control character,
   * and all of them text the database can keep.
   */
  private static String reason(Fields fields) {
    String reason = Whitespace.trim(fields.text("reason"));
    if (reason.isEmpty()
        || reason.length() > MAX_REASON_LENGTH
        || reason.chars().anyMatch(c -> c < 0x20 || c == 0x7f)
        || !java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(reason)) {
      throw invalid();
    }
    return reason;
  }

  private static int positive(Fields fields, String name) {
    int value = fields.integer(name);
    if (value < 1) {
      throw invalid();
    }
    return value;
  }

  private static <E extends Enum<E>> E named(Class<E> type, String name) {
    for (E value : type.getEnumConstants()) {
      if (value.name().equals(name)) {
        return value;
      }
    }
    throw invalid();
  }

  private static Instant moment(String text) {
    Matcher parts = UTC_MOMENT.matcher(text);
    if (!parts.matches()) {
      throw invalid();
    }
    try {
      return Instant.parse(
          parts.group(1) + (parts.group(2) == null ? ":00" : parts.group(2)) + "Z");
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
