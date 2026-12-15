package uz.obo.platform.identity.api;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.identity.application.AuthService;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.IssuedSession;
import uz.obo.platform.identity.application.RequireSession;

/** Signing in and out. Contract: {@code api/openapi/identity.yaml}. */
@RestController
@RequestMapping("/api/auth")
class AuthController {

  private final AuthService auth;
  private final SessionCookie cookie;
  private final Clock clock;

  AuthController(AuthService auth, SessionCookie cookie, Clock clock) {
    this.auth = auth;
    this.cookie = cookie;
    this.clock = clock;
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
        .header(
            HttpHeaders.SET_COOKIE,
            cookie.issue(issued.token(), clock.instant(), issued.session().expiresAt()))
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
        .header(HttpHeaders.SET_COOKIE, cookie.clear())
        .body(Map.of("ok", true));
  }
}
