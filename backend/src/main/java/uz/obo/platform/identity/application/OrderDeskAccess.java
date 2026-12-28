package uz.obo.platform.identity.application;

import java.util.UUID;

/**
 * Which orders a member of staff may see right now.
 *
 * @param userId the account of the member of staff
 * @param administrator the administrator sees every order and what was paid for it
 * @param ownOnly an employee who may see only the orders they placed themselves
 */
public record OrderDeskAccess(UUID userId, boolean administrator, boolean ownOnly) {}
