package uz.obo.platform.identity.api;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.page.PageQuery;
import uz.obo.platform.common.web.Fields;
import uz.obo.platform.common.web.PageParams;
import uz.obo.platform.common.web.PageResponse;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.common.web.Uuids;
import uz.obo.platform.identity.application.AccountAdminService;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireSession;
import uz.obo.platform.identity.application.TemporaryAccess;
import uz.obo.platform.identity.domain.Account;
import uz.obo.platform.identity.domain.AccountFilter;
import uz.obo.platform.identity.domain.Role;

/**
 * The administrator's view of customer and employee accounts. Contract: {@code
 * api/openapi/identity.yaml}.
 */
@RestController
@RequestMapping("/api/admin/accounts")
class AdminAccountController {

  private static final Pattern CONTROL_CHARACTER = Pattern.compile("[\\u0000-\\u001f\\u007f]");
  private static final int MAX_SEARCH_LENGTH = 100;
  private static final int MAX_NAME_LENGTH = 160;
  private static final int MAX_LOGIN_LENGTH = 80;
  private static final int MAX_PHONE_LENGTH = 40;

  private final AccountAdminService accounts;

  AdminAccountController(AccountAdminService accounts) {
    this.accounts = accounts;
  }

  /** One account, as every answer here shows it. */
  record AccountResponse(SessionResponse.User account) {
    static AccountResponse of(Account account) {
      return new AccountResponse(SessionResponse.User.of(account));
    }
  }

  /**
   * @param temporaryPassword shown this once; the administrator passes it on to the account's owner
   */
  record TemporaryAccessResponse(SessionResponse.User account, String temporaryPassword) {
    static TemporaryAccessResponse of(TemporaryAccess access) {
      return new TemporaryAccessResponse(
          SessionResponse.User.of(access.account()), access.temporaryPassword());
    }
  }

  @GetMapping
  @RequireSession(roles = Role.ADMIN)
  PageResponse<SessionResponse.User> list(@RequestParam MultiValueMap<String, String> query) {
    QueryParams params =
        QueryParams.of(query, "page", "limit", "role", "customerType", "sort", "query");
    PageQuery page = PageParams.of(params);
    return PageResponse.of(accounts.list(filter(params), page), page, SessionResponse.User::of);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @RequireSession(roles = Role.ADMIN)
  TemporaryAccessResponse create(
      AuthenticatedSession session,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    // An employee signs in with a login name, a customer with a phone number: the role decides
    // which of the two fields the body has.
    Role role = oneOf(Role.class, body == null ? null : body.get("role"));
    if (role == Role.ADMIN) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    String signInField = role == Role.EMPLOYEE ? "login" : "phone";
    Fields fields = Fields.exactly(body, "role", "displayName", signInField);
    String displayName = bounded(fields.text("displayName"), 1, MAX_NAME_LENGTH);
    String signInName =
        role == Role.EMPLOYEE
            ? bounded(fields.text(signInField), 3, MAX_LOGIN_LENGTH)
            : bounded(fields.text(signInField), 1, MAX_PHONE_LENGTH);
    return TemporaryAccessResponse.of(accounts.create(session, role, displayName, signInName));
  }

  @PatchMapping("/{id}")
  @RequireSession(roles = Role.ADMIN)
  AccountResponse setEnabled(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    boolean enabled = Fields.exactly(body, "enabled").flag("enabled");
    return AccountResponse.of(accounts.setEnabled(session, Uuids.parse(id), enabled));
  }

  @PatchMapping("/{id}/wholesale")
  @RequireSession(roles = Role.ADMIN)
  AccountResponse setWholesaleApproved(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    Fields fields = Fields.exactly(body, "approved", "expectedApproved");
    return AccountResponse.of(
        accounts.setWholesaleApproved(
            session, Uuids.parse(id), fields.flag("approved"), fields.flag("expectedApproved")));
  }

  @PostMapping("/{id}/reset-password")
  @RequireSession(roles = Role.ADMIN)
  TemporaryAccessResponse resetPassword(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    Fields.exactly(body);
    return TemporaryAccessResponse.of(accounts.resetPassword(session, Uuids.parse(id)));
  }

  private static AccountFilter filter(QueryParams params) {
    Role role = params.get("role").map(value -> oneOf(Role.class, value)).orElse(null);
    AccountFilter.CustomerKind kind =
        params
            .get("customerType")
            .map(value -> oneOf(AccountFilter.CustomerKind.class, value))
            .orElse(null);
    AccountFilter.Order order =
        params.get("sort").map(value -> oneOf(AccountFilter.Order.class, value)).orElse(null);
    Optional<String> search =
        params.get("query").map(value -> bounded(value, 0, MAX_SEARCH_LENGTH));
    if (search.filter(text -> CONTROL_CHARACTER.matcher(text).find()).isPresent()) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    try {
      return new AccountFilter(role, kind, order, search.orElse(null));
    } catch (IllegalArgumentException meaningless) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
  }

  /** Text without the space around it, when its length is within the limits. */
  private static String bounded(String text, int min, int max) {
    String stripped = text.strip();
    if (stripped.length() < min || stripped.length() > max) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    return stripped;
  }

  /** Reads one of an enumeration's names, exactly as written in the contract. */
  private static <E extends Enum<E>> E oneOf(Class<E> type, Object value) {
    for (E constant : type.getEnumConstants()) {
      if (constant.name().equals(value)) {
        return constant;
      }
    }
    throw new ApplicationException(ErrorCode.INVALID_REQUEST);
  }
}
