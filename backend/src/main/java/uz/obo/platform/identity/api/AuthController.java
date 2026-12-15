package uz.obo.platform.identity.api;

import jakarta.servlet.http.HttpServletRequest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.identity.application.AuthService;
import uz.obo.platform.identity.application.AuthSettings;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.IssuedSession;
import uz.obo.platform.identity.application.RequireSession;
import uz.obo.platform.identity.domain.SessionToken;

/** Signing in and out, registering, changing a password. Contract: api/openapi/identity.yaml. */
@RestController
@RequestMapping("/api/auth")
class AuthController {

  private final AuthService auth;
  private final AuthCookies cookies;
  private final JsonMapper json;
  private final Clock clock;
  private final String appOrigin;
  private final SecureRandom random = new SecureRandom();

  AuthController(
      AuthService auth, AuthCookies cookies, JsonMapper json, Clock clock, AuthSettings settings) {
    this.auth = auth;
    this.cookies = cookies;
    this.json = json;
    this.clock = clock;
    this.appOrigin = settings.appOrigin();
  }

  @PostMapping("/login")
  ResponseEntity<SessionResponse> signIn(
      @RequestBody SignInRequest body,
      @RequestParam MultiValueMap<String, String> query,
      HttpServletRequest request) {
    QueryParams.of(query);
    IssuedSession issued =
        auth.signIn(body.role(), body.identifier(), body.password(), request.getRemoteAddr());
    return ResponseEntity.ok()
        .header(HttpHeaders.SET_COOKIE, sessionCookie(issued))
        .body(SessionResponse.from(issued.session()));
  }

  /**
   * Starts a registration: sets the registration cookie and returns the same token for the page to
   * send back in {@code X-CSRF-Token}. Another website can neither read this answer nor set that
   * header, so only a page of the shop can complete a registration. A token that is still valid is
   * kept, so two open registration tabs do not invalidate each other.
   */
  @GetMapping("/registration-context")
  ResponseEntity<Map<String, String>> registrationContext(
      @RequestParam MultiValueMap<String, String> query, HttpServletRequest request) {
    QueryParams.of(query);
    String origin = request.getHeader("Origin");
    if ((origin != null && !origin.equals(appOrigin))
        || "cross-site".equals(request.getHeader("Sec-Fetch-Site"))) {
      throw new ApplicationException(ErrorCode.ORIGIN_INVALID);
    }
    String current = cookies.registrationToken(request);
    String token = SessionToken.isWellFormed(current) ? current : SessionToken.generate(random);
    return ResponseEntity.ok()
        .header(HttpHeaders.SET_COOKIE, cookies.registration(token))
        .body(Map.of("csrfToken", token));
  }

  /**
   * The body is read by hand, after the registration token and the "already signed in" check, so a
   * request that did not start on a page of the shop learns nothing about what a valid body is.
   */
  @PostMapping("/register")
  ResponseEntity<SessionResponse> register(
      @RequestBody(required = false) String body,
      @RequestParam MultiValueMap<String, String> query,
      HttpServletRequest request) {
    QueryParams.of(query);
    String supplied = request.getHeader("X-CSRF-Token");
    String expected = cookies.registrationToken(request);
    if (!SessionToken.isWellFormed(supplied)
        || !SessionToken.isWellFormed(expected)
        || !SessionToken.matches(expected, supplied)) {
      throw new ApplicationException(ErrorCode.CSRF_INVALID);
    }
    if (isSignedIn(request)) {
      throw new ApplicationException(ErrorCode.ALREADY_AUTHENTICATED);
    }
    RegistrationRequest registration = read(body, RegistrationRequest.class);
    IssuedSession issued =
        auth.registerCustomer(
            registration.displayName(),
            registration.phone(),
            registration.password(),
            request.getRemoteAddr());
    return ResponseEntity.status(HttpStatus.CREATED)
        .header(HttpHeaders.SET_COOKIE, cookies.clearedRegistration(), sessionCookie(issued))
        .body(SessionResponse.from(issued.session()));
  }

  @GetMapping("/session")
  @RequireSession(allowPasswordChange = true)
  SessionResponse currentSession(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    return SessionResponse.from(session.session());
  }

  @PostMapping("/logout")
  @RequireSession(allowPasswordChange = true)
  ResponseEntity<Map<String, Boolean>> signOut(
      AuthenticatedSession session,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    QueryParams.of(query);
    if (!body.isEmpty()) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    auth.signOut(session);
    return ResponseEntity.ok()
        .header(HttpHeaders.SET_COOKIE, cookies.clearedSession())
        .body(Map.of("ok", true));
  }

  @PostMapping("/change-password")
  @RequireSession(allowPasswordChange = true)
  ResponseEntity<SessionResponse> changePassword(
      AuthenticatedSession session,
      @RequestBody PasswordChangeRequest body,
      @RequestParam MultiValueMap<String, String> query,
      HttpServletRequest request) {
    QueryParams.of(query);
    IssuedSession issued =
        auth.changePassword(
            session, body.currentPassword(), body.newPassword(), request.getRemoteAddr());
    return ResponseEntity.ok()
        .header(HttpHeaders.SET_COOKIE, sessionCookie(issued))
        .body(SessionResponse.from(issued.session()));
  }

  private String sessionCookie(IssuedSession issued) {
    return cookies.session(issued.token(), clock.instant(), issued.session().expiresAt());
  }

  private boolean isSignedIn(HttpServletRequest request) {
    try {
      auth.authenticate(cookies.sessionToken(request), Set.of(), true);
      return true;
    } catch (ApplicationException notSignedIn) {
      if (notSignedIn.code() == ErrorCode.UNAUTHENTICATED) {
        return false;
      }
      throw notSignedIn;
    }
  }

  private <T> T read(String body, Class<T> type) {
    if (body == null) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
    try {
      return json.readValue(body, type);
    } catch (JacksonException malformed) {
      throw new ApplicationException(ErrorCode.INVALID_REQUEST);
    }
  }
}
