package uz.obo.platform.ordering.domain;

/** Where an order is on its way from being placed to being handed over. */
public enum OrderStatus {
  NEW,
  CONFIRMED,
  PREPARING,
  READY,
  DELIVERING,
  COMPLETED,
  CANCELLED,
  PICKING,
  ISSUED
}
