package uz.obo.platform.identity.domain.staff;

import java.util.UUID;

/**
 * What staff see of a customer when looking one up to serve them.
 *
 * @param id the customer profile
 * @param wholesale whether the customer buys at wholesale prices
 */
public record CustomerCard(UUID id, String displayName, String phone, boolean wholesale) {}
