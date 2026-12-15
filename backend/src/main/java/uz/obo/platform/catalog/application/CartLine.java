package uz.obo.platform.catalog.application;

import java.util.UUID;
import uz.obo.platform.common.pack.SaleUnit;

/** A quantity of one package of one product, as a buyer put it in the cart. */
public record CartLine(UUID productId, SaleUnit unit, int quantity) {}
