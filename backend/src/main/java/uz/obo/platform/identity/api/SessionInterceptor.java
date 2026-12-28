package uz.obo.platform.identity.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.identity.application.AuthService;
import uz.obo.platform.identity.application.AuthSettings;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireAdministrator;
import uz.obo.platform.identity.application.RequireCustomer;
import uz.obo.platform.identity.application.RequireSession;
import uz.obo.platform.identity.application.RequireStaff;
import uz.obo.platform.identity.application.SessionIfPresent;
import uz.obo.platform.identity.domain.Role;

/**
 * Guards every API call before its controller method runs, in this order:
 *
 * <ol>
 *   <li>a request that changes something must come from the shop's own origin and be JSON, which a
 *       form on another website cannot produce;
 *   <li>a method marked {@link RequireSession}, {@link RequireCustomer}, {@link RequireStaff} or
 *       {@link RequireAdministrator} needs a live session of a role it allows;
 *   <li>a changing request with a session must repeat that session's CSRF token.
 * </ol>
 *
 * <p>A method marked {@link SessionIfPresent} is open to everyone; a session cookie, when the
 * request carries one, is checked the same way.
 */
@Component
class SessionInterceptor implements HandlerInterceptor {

  static final String SESSION_ATTRIBUTE = SessionInterceptor.class.getName() + ".session";
  private static final Set<String> READ_ONLY_METHODS = Set.of("GET", "HEAD", "OPTIONS");
  private static final Pattern JSON_CONTENT_TYPE =
      Pattern.compile("application/json(?:\\s*;\\s*charset=utf-8)?", Pattern.CASE_INSENSITIVE);

  private final AuthService auth;
  private final AuthCookies cookies;
  private final String appOrigin;

  SessionInterceptor(AuthService auth, AuthCookies cookies, AuthSettings settings) {
    this.auth = auth;
    this.cookies = cookies;
    this.appOrigin = settings.appOrigin();
  }

  @Override
  public boolean preHandle(
      HttpServletRequest request, HttpServletResponse response, Object handler) {
    if (!(handler instanceof HandlerMethod method)) {
      return true;
    }
    boolean changes = !READ_ONLY_METHODS.contains(request.getMethod());
    if (changes) {
      requireOwnOriginAndJson(request);
    }
    RequireSession rule = method.getMethodAnnotation(RequireSession.class);
    boolean customersOnly = method.hasMethodAnnotation(RequireCustomer.class);
    boolean administratorOnly = method.hasMethodAnnotation(RequireAdministrator.class);
    boolean staffOnly = method.hasMethodAnnotation(RequireStaff.class);
    if (rule != null || customersOnly || administratorOnly || staffOnly) {
      Set<Role> roles =
          customersOnly
              ? Set.of(Role.CUSTOMER)
              : administratorOnly
                  ? Set.of(Role.ADMIN)
                  : staffOnly ? Set.of(Role.ADMIN, Role.EMPLOYEE) : Set.of(rule.roles());
      AuthenticatedSession session =
          auth.authenticate(
              cookies.sessionToken(request), roles, rule != null && rule.allowPasswordChange());
      if (changes) {
        auth.requireCsrfToken(session, request.getHeader("X-CSRF-Token"));
      }
      request.setAttribute(SESSION_ATTRIBUTE, session);
    } else if (method.hasMethodAnnotation(SessionIfPresent.class)
        && cookies.hasSessionCookie(request)) {
      // Sent twice, the token reads as null and is refused like any other that is not live.
      request.setAttribute(
          SESSION_ATTRIBUTE, auth.authenticate(cookies.sessionToken(request), Set.of(), false));
    }
    return true;
  }

  private void requireOwnOriginAndJson(HttpServletRequest request) {
    if (!appOrigin.equals(request.getHeader("Origin"))) {
      throw new ApplicationException(ErrorCode.ORIGIN_INVALID);
    }
    String contentType = request.getContentType();
    if (contentType == null || !JSON_CONTENT_TYPE.matcher(contentType).matches()) {
      throw new ApplicationException(ErrorCode.UNSUPPORTED_MEDIA_TYPE);
    }
  }
}
