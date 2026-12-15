package uz.obo.platform.ordering.application;

import java.util.UUID;

/** What submitting a quote led to. */
public sealed interface SubmitResult {

  /** Whether this request created something, as opposed to repeating an earlier answer. */
  boolean created();

  /** The order now exists. */
  record Placed(OrderView order, boolean created) implements SubmitResult {}

  /**
   * Prices, products or the buyer's own situation changed since the quote was shown. Nothing was
   * ordered; the buyer reviews this fresh quote and submits it instead.
   */
  record Requote(CheckoutQuote quote) implements SubmitResult {
    @Override
    public boolean created() {
      return false;
    }
  }

  /**
   * The customer pays first: a payment step was opened (or is already open) and the order is
   * created when they finish it.
   *
   * @param id the payment step
   */
  record PaymentRequired(UUID id, boolean created) implements SubmitResult {}
}
