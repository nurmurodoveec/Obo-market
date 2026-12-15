package uz.obo.platform.catalog.domain;

import uz.obo.platform.common.money.Uzs;
import uz.obo.platform.common.pack.SaleUnit;

/** The price of one package. */
public record UnitPrice(SaleUnit unit, Uzs price) {}
