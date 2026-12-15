package uz.obo.platform.identity.api;

import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.obo.platform.common.web.PageResponse;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.identity.application.RequireSession;
import uz.obo.platform.identity.application.StaffAccessService;
import uz.obo.platform.identity.domain.Role;

/** What staff may do, and what they need to serve a customer. */
@RestController
class StaffAccessController {

  private final StaffAccessService access;

  StaffAccessController(StaffAccessService access) {
    this.access = access;
  }

  @GetMapping("/api/admin/access")
  @RequireSession(roles = {Role.ADMIN, Role.EMPLOYEE})
  StaffResponses.Access access(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    StaffRequests.noQuery(query);
    return StaffResponses.Access.of(access.access(session));
  }

  @GetMapping("/api/admin/customer-lookup")
  @RequireSession(roles = {Role.ADMIN, Role.EMPLOYEE})
  PageResponse<StaffResponses.Customer> customers(
      AuthenticatedSession session, @RequestParam MultiValueMap<String, String> query) {
    StaffRequests.Listing listing = StaffRequests.listing(query);
    return PageResponse.of(
        access.customers(session, listing.search(), listing.page()),
        listing.page(),
        StaffResponses.Customer::of);
  }
}
