package uz.obo.platform.identity.api;

import java.util.Map;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.common.web.QueryParams;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireSession;
import uz.obo.platform.identity.domain.Role;

/**
 * The signed-in user's own account, read afresh. Each kind of user has its own address, so a
 * session of one role is refused at another's. Contract: {@code api/openapi/identity.yaml}.
 */
@RestController
class ProfileController {

  @GetMapping("/api/account/profile")
  @RequireSession(roles = Role.CUSTOMER)
  Map<String, SessionResponse.User> customer(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    return profile(session, query);
  }

  @GetMapping("/api/employee/profile")
  @RequireSession(roles = Role.EMPLOYEE)
  Map<String, SessionResponse.User> employee(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    return profile(session, query);
  }

  @GetMapping("/api/admin/profile")
  @RequireSession(roles = Role.ADMIN)
  Map<String, SessionResponse.User> administrator(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    return profile(session, query);
  }

  private static Map<String, SessionResponse.User> profile(
      AuthenticatedSession session, MultiValueMap<String, String> query) {
    QueryParams.of(query);
    return Map.of("user", SessionResponse.from(session.session()).user());
  }
}
