package uz.obo.platform.catalog.application;

import uz.obo.platform.catalog.domain.Offer;
import uz.obo.platform.catalog.domain.Product;

/** A product together with the prices the current buyer gets. */
public record PricedProduct(Product product, Offer offer) {}
