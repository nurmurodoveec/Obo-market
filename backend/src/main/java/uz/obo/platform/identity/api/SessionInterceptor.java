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
import uz.obo.platform.identity.application.RequireCustomer;
import uz.obo.platform.identity.application.RequireSession;
import uz.obo.platform.identity.domain.Role;

/**
 * Guards every API call before its controller method runs, in this order:
 *
 * <ol>
 *   <li>a request that changes something must come from the shop's own origin and be JSON, which a
 *       form on another website cannot produce;
 *   <li>a method marked {@link RequireSession} needs a live session;
 *   <li>a changing request with a session must repeat that session's CSRF token.
 * </ol>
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
    if (rule != null || customersOnly) {
      AuthenticatedSession session =
          auth.authenticate(
              cookies.sessionToken(request),
              customersOnly ? Set.of(Role.CUSTOMER) : Set.of(rule.roles()),
              rule != null && rule.allowPasswordChange());
      if (changes) {
        auth.requireCsrfToken(session, request.getHeader("X-CSRF-Token"));
      }
      request.setAttribute(SESSION_ATTRIBUTE, session);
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
