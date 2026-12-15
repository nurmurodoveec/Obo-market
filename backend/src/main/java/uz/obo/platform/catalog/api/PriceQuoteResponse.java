package uz.obo.platform.catalog.api;

import uz.obo.platform.catalog.domain.PriceQuote;
import uz.obo.platform.catalog.domain.SaleUnit;

record PriceQuoteResponse(
    SaleUnit unit, String currency, String quantity, String unitPriceUzs, String lineTotalUzs) {

  static PriceQuoteResponse from(PriceQuote quote) {
    return new PriceQuoteResponse(
        quote.unit(),
        "UZS",
        Integer.toString(quote.quantity()),
        quote.unitPrice().toDecimalString(),
        quote.lineTotal().toDecimalString());
  }
}
