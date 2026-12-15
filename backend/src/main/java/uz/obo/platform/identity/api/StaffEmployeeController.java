package uz.obo.platform.identity.api;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.common.web.Fields;
import uz.obo.platform.common.web.ItemResponse;
import uz.obo.platform.common.web.PageResponse;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireSession;
import uz.obo.platform.identity.application.StaffAdminService;
import uz.obo.platform.identity.domain.Role;
import uz.obo.platform.identity.domain.staff.Employee;

/**
 * Employees, managed by the administrator: who they are, which roles they hold, whether they may
 * sign in, and the record of every such change.
 */
@RestController
class StaffEmployeeController {

  private static final String EMPLOYEES = "/api/admin/employees";
  private static final int MAX_NAME_LENGTH = 160;

  private final StaffAdminService staff;

  StaffEmployeeController(StaffAdminService staff) {
    this.staff = staff;
  }

  @GetMapping(EMPLOYEES)
  @RequireSession(roles = Role.ADMIN)
  PageResponse<StaffResponses.EmployeeItem> list(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    StaffRequests.Listing listing = StaffRequests.listing(query);
    return PageResponse.of(
        staff.employees(session, listing.search(), listing.page()),
        listing.page(),
        StaffResponses.EmployeeItem::of);
  }

  @PostMapping(EMPLOYEES)
  @ResponseStatus(HttpStatus.CREATED)
  @RequireSession(roles = Role.ADMIN)
  StaffResponses.EmployeeWithPassword create(
      AuthenticatedSession session,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    StaffRequests.noQuery(query);
    Fields fields = StaffRequests.change(body, "displayName", "login");
    return StaffResponses.EmployeeWithPassword.of(
        staff.createEmployee(
            session,
            StaffRequests.text(fields, "displayName", MAX_NAME_LENGTH),
            StaffRequests.login(fields),
            StaffRequests.reason(fields)));
  }

  @PatchMapping(EMPLOYEES + "/{id}/profile")
  @RequireSession(roles = Role.ADMIN)
  ItemResponse<StaffResponses.EmployeeItem> updateProfile(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    StaffRequests.noQuery(query);
    Fields fields = StaffRequests.change(body, "displayName", "login", "expectedVersion");
    return item(
        staff.updateEmployee(
            session,
            StaffRequests.id(id),
            StaffRequests.text(fields, "displayName", MAX_NAME_LENGTH),
            StaffRequests.login(fields),
            StaffRequests.expectedVersion(fields),
            StaffRequests.reason(fields)));
  }

  @PutMapping(EMPLOYEES + "/{id}/roles")
  @RequireSession(roles = Role.ADMIN)
  ItemResponse<StaffResponses.EmployeeItem> assignRoles(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    StaffRequests.noQuery(query);
    Fields fields = StaffRequests.change(body, "roleIds", "expectedVersion");
    return item(
        staff.assignRoles(
            session,
            StaffRequests.id(id),
            StaffRequests.roleIds(fields),
            StaffRequests.expectedVersion(fields),
            StaffRequests.reason(fields)));
  }

  @PatchMapping(EMPLOYEES + "/{id}/enabled")
  @RequireSession(roles = Role.ADMIN)
  ItemResponse<StaffResponses.EmployeeItem> setEnabled(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    StaffRequests.noQuery(query);
    Fields fields = StaffRequests.change(body, "enabled", "expectedVersion");
    return item(
        staff.setEnabled(
            session,
            StaffRequests.id(id),
            fields.flag("enabled"),
            StaffRequests.expectedVersion(fields),
            StaffRequests.reason(fields)));
  }

  @PostMapping(EMPLOYEES + "/{id}/reset-password")
  @RequireSession(roles = Role.ADMIN)
  StaffResponses.EmployeeWithPassword resetPassword(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestBody Map<String, Object> body,
      @RequestParam MultiValueMap<String, String> query) {
    StaffRequests.noQuery(query);
    Fields fields = StaffRequests.change(body, "expectedVersion");
    return StaffResponses.EmployeeWithPassword.of(
        staff.resetPassword(
            session,
            StaffRequests.id(id),
            StaffRequests.expectedVersion(fields),
            StaffRequests.reason(fields)));
  }

  @GetMapping("/api/admin/access-history/{id}")
  @RequireSession(roles = Role.ADMIN)
  PageResponse<StaffResponses.Change> history(
      AuthenticatedSession session,
      @PathVariable String id,
      @RequestParam MultiValueMap<String, String> query) {
    StaffRequests.Listing listing = StaffRequests.listing(query);
    return PageResponse.of(
        staff.history(session, StaffRequests.id(id), listing.page()),
        listing.page(),
        StaffResponses.Change::of);
  }

  private static ItemResponse<StaffResponses.EmployeeItem> item(Employee employee) {
    return new ItemResponse<>(StaffResponses.EmployeeItem.of(employee));
  }
}
