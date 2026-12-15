package uz.obo.platform.ordering.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.catalog.application.CartLine;
import uz.obo.platform.catalog.application.CartPricing;
import uz.obo.platform.catalog.application.PricedLine;
import uz.obo.platform.catalog.application.PricedLine.Status;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.identity.application.AuthService;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.ordering.application.CheckoutQuote.FulfillmentView;
import uz.obo.platform.ordering.application.CheckoutService.Admission;
import uz.obo.platform.ordering.domain.Buyer;
import uz.obo.platform.ordering.domain.CartItem;
import uz.obo.platform.ordering.domain.CheckoutRepository;

/**
 * The steps that quoting a cart and submitting an order share: who the buyer is right now, what
 * their cart costs right now, and how a quote is stored. Every method runs inside the caller's
 * transaction.
 */
@Component
class Quoting {

  static final Duration QUOTE_LIFETIME = Duration.ofMinutes(15);
  static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private final CheckoutRepository checkouts;
  private final CartPricing pricing;
  private final AuthService auth;
  private final JsonMapper json;
  private final SecureRandom random = new SecureRandom();

  Quoting(CheckoutRepository checkouts, CartPricing pricing, AuthService auth, JsonMapper json) {
    this.checkouts = checkouts;
    this.pricing = pricing;
    this.auth = auth;
    this.json = json;
  }

  /** The cart and fulfillment a stored quote was made from. */
  record StoredRequest(List<StoredItem> items, FulfillmentView fulfillment) {

    List<CartItem> cart() {
      return CartItem.normalize(
          items.stream()
              .map(item ->
                  new CartItem(item.productId(), item.variantId(), item.unit(), item.quantity()))
              .toList());
    }
  }

  record StoredItem(
      UUID productId,
      SaleUnit unit,
      int quantity,
      @JsonInclude(JsonInclude.Include.NON_NULL) UUID variantId) {

    static StoredItem from(CartItem item) {
      return new StoredItem(item.productId(), item.unit(), item.quantity(), item.variantId());
    }
  }

  /** The buyer as they are right now, locked until the transaction ends. */
  Buyer resolve(Admission admission, Instant now) {
    if (admission.customer()) {
      AuthenticatedSession session = auth.lockLiveSession(admission.secret());
      if (!session.isCustomer()) {
        throw new ApplicationException(ErrorCode.FORBIDDEN);
      }
      return new Buyer.Customer(
          session.userId(),
          session
              .customerId()
              .orElseThrow(() ->
                  new ApplicationException(ErrorCode.FORBIDDEN, "Customer access is unavailable")),
          session.tokenHash(),
          session.credentialVersion(),
          session.wholesaleApproved());
    }
    String contextHash = Tokens.sha256(admission.secret());
    checkouts
        .lockContext(contextHash)
        .filter(context -> context.isLiveAt(now))
        .orElseThrow(() -> new ApplicationException(ErrorCode.CHECKOUT_CONTEXT_REQUIRED));
    return new Buyer.Guest(contextHash);
  }

  /**
   * Prices a cart at today's prices for its buyer.
   *
   * @param items a normalized cart
   */
  CheckoutQuote price(List<CartItem> items, Optional<FulfillmentView> fulfillment, Buyer buyer) {
    List<PricedLine> priced =
        pricing.price(
            items.stream()
                .map(item -> new CartLine(item.productId(), item.unit(), item.quantity()))
                .toList(),
            buyer.wholesaleCustomerId());
    List<CheckoutQuote.Item> lines = new ArrayList<>();
    long total = 0;
    boolean allAvailable = true;
    Iterator<PricedLine> each = priced.iterator();
    for (CartItem item : items) {
      PricedLine line = each.next();
      // Variants are not sold yet: a line that asks for one cannot be bought.
      Status status = item.variantId() != null ? Status.UNAVAILABLE : line.status();
      PricedLine.ProductSummary product = status == Status.UNAVAILABLE ? null : line.product();
      boolean available = status == Status.AVAILABLE;
      allAvailable &= available;
      if (available) {
        try {
          total = Math.addExact(total, line.lineTotal().amount());
        } catch (ArithmeticException overflow) {
          throw new ApplicationException(
              ErrorCode.MONEY_OVERFLOW, "The checkout total exceeds the supported range");
        }
      }
      lines.add(
          new CheckoutQuote.Item(
              item.productId(),
              item.unit(),
              item.quantity(),
              item.variantId(),
              status,
              product == null ? null : product.sku(),
              product == null ? null : product.nameRu(),
              product == null ? null : product.nameUz(),
              product == null ? null : product.packType(),
              product == null ? null : product.piecesPerBox(),
              product == null ? null : product.blocksPerBox(),
              product == null ? null : product.piecesPerBlock(),
              available ? line.unitPrice().toDecimalString() : null,
              available ? line.lineTotal().toDecimalString() : null));
    }
    return new CheckoutQuote(
        lines,
        "UZS",
        Long.toString(total),
        fulfillment.isPresent() && allAvailable,
        null,
        null,
        fulfillment.orElse(null));
  }

  /**
   * Stores a quote that can become an order and hands it back with its one-time token. A quote that
   * cannot be submitted is returned as it is and nothing is stored.
   */
  CheckoutQuote save(Buyer buyer, List<CartItem> items, CheckoutQuote quote, Instant now) {
    if (!quote.canSubmit()) {
      return quote;
    }
    String token = Tokens.generate(random);
    Instant expiresAt = now.plus(QUOTE_LIFETIME);
    checkouts.saveQuote(
        Tokens.sha256(token),
        buyer,
        json.writeValueAsString(
            new StoredRequest(items.stream().map(StoredItem::from).toList(), quote.fulfillment())),
        json.writeValueAsString(quote),
        now,
        expiresAt);
    return quote.submittableWith(token, TIMESTAMP.format(expiresAt));
  }

  /** The cart and fulfillment of a stored quote. */
  StoredRequest restore(String requestJson) {
    try {
      return json.readValue(requestJson, StoredRequest.class);
    } catch (JacksonException unreadable) {
      throw new ApplicationException(ErrorCode.QUOTE_INVALID);
    }
  }
}
