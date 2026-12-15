package uz.obo.platform.ordering.domain;

/** How an order reaches its buyer. */
public enum DeliveryMethod {
  /** The buyer collects it inside the shop. */
  STORE,
  /** Brought out to the buyer's car at the car park. */
  PARKING,
  /** Sent with a driver to an address. */
  DRIVER,
  /** Wheeled to the buyer on a market trolley. */
  TROLLEY
}
