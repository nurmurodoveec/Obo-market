package uz.obo.platform.identity.api;

import java.util.Map;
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
import uz.obo.platform.common.web.Fields;
import uz.obo.platform.common.web.ItemResponse;
import uz.obo.platform.common.web.ItemsResponse;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireSession;
import uz.obo.platform.identity.application.StaffAdminService;
import uz.obo.platform.identity.domain.Role;

/** The roles employees can be given, managed by the administrator. */
@RestController
@RequestMapping("/api/admin/roles")
class StaffRoleController {

  private static final int MAX_NAME_LENGTH = 120;

  private final StaffAdminService staff;

  StaffRoleController(StaffAdminService staff) {
    this.staff = staff;
  }

  @GetMapping
  @RequireSession(roles = Role.ADMIN)
  ItemsResponse<StaffResponses.Role> list(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    StaffRequests.noQuery(query);
    return new ItemsResponse<>(staff.roles(session).stream().map(StaffResponses.Role::of).toList());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @RequireSession(roles = Role.ADMIN)
  ItemResponse<StaffResponses.Role> create(
      AuthenticatedSession session,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    StaffRequests.noQuery(query);
    Fields fields = StaffRequests.change(body, "name", "permissions");
    return new ItemResponse<>(
        StaffResponses.Role.of(
            staff.createRole(
                session,
                StaffRequests.text(fields, "name", MAX_NAME_LENGTH),
                StaffRequests.permissions(fields),
                StaffRequests.reason(fields))));
  }

  @PatchMapping("/{id}")
  @RequireSession(roles = Role.ADMIN)
  ItemResponse<StaffResponses.Role> update(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    StaffRequests.noQuery(query);
    Fields fields = StaffRequests.change(body, "name", "permissions", "active", "expectedVersion");
    return new ItemResponse<>(
        StaffResponses.Role.of(
            staff.updateRole(
                session,
                StaffRequests.id(id),
                StaffRequests.text(fields, "name", MAX_NAME_LENGTH),
                StaffRequests.permissions(fields),
                fields.flag("active"),
                StaffRequests.expectedVersion(fields),
                StaffRequests.reason(fields))));
  }
}
