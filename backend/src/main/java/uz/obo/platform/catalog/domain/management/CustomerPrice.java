package uz.obo.platform.catalog.domain.management;

import java.util.UUID;
import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;

/**
 * A personal price as it is stored: the price one customer pays for one package of one product,
 * whatever the price lists say.
 *
 * @param customerId the customer's profile, not the account they sign in with
 * @param version to be sent back with a change
 */
public record CustomerPrice(
    UUID id, UUID customerId, UUID productId, SaleUnit unit, Uzs price, int version) {}
