package uz.obo.platform.identity.domain.staff;

import java.time.Instant;
import java.util.UUID;

/**
 * One line of the audit log about an employee or a role.
 *
 * @param entityType {@code Employee} or {@code EmployeeRole}
 * @param reason what the administrator wrote when making the change
 * @param beforeJson the state before, as a JSON object; {@code null} for something new
 * @param afterJson the state after, as a JSON object
 */
public record AccessChange(
    UUID id,
    UUID actorId,
    String action,
    String entityType,
    String entityId,
    String reason,
    String beforeJson,
    String afterJson,
    Instant createdAt) {}
