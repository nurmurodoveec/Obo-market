package uz.obo.platform.ordering.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;
import uz.obo.platform.catalog.application.CartLine;
import uz.obo.platform.catalog.application.CartPricing;
import uz.obo.platform.catalog.application.PricedLine;
import uz.obo.platform.catalog.application.PricedLine.Status;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.error.RateLimitedException;
import uz.obo.platform.common.pack.SaleUnit;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.common.transaction.SerializableTransactions;
import uz.obo.platform.identity.application.AuthService;
import uz.obo.platform.identity.application.AuthenticatedSession;
import uz.obo.platform.ordering.application.CheckoutQuote.FulfillmentView;
import uz.obo.platform.ordering.domain.Buyer;
import uz.obo.platform.ordering.domain.CartItem;
import uz.obo.platform.ordering.domain.CheckoutContext;
import uz.obo.platform.ordering.domain.CheckoutLimiter;
import uz.obo.platform.ordering.domain.CheckoutLimiter.Action;
import uz.obo.platform.ordering.domain.CheckoutRepository;
import uz.obo.platform.ordering.domain.Fulfillment;

/**
 * Checkout for guests and customers: the context that lets a browser check out, and the quote that
 * prices a cart. Prices are always computed here, never taken from the browser.
 */
@Service
public class CheckoutService {

  static final Duration GUEST_CONTEXT_LIFETIME = Duration.ofHours(24);
  static final Duration QUOTE_LIFETIME = Duration.ofMinutes(15);
  private static final long RETRY_AFTER_SECONDS = 60;
  private static final DateTimeFormatter TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private final CheckoutRepository checkouts;
  private final CheckoutLimiter limiter;
  private final CartPricing pricing;
  private final AuthService auth;
  private final SerializableTransactions transactions;
  private final JsonMapper json;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  public CheckoutService(
      CheckoutRepository checkouts,
      CheckoutLimiter limiter,
      CartPricing pricing,
      AuthService auth,
      SerializableTransactions transactions,
      JsonMapper json,
      Clock clock) {
    this.checkouts = checkouts;
    this.limiter = limiter;
    this.pricing = pricing;
    this.auth = auth;
    this.transactions = transactions;
    this.json = json;
    this.clock = clock;
  }

  /**
   * What a browser needs before it may quote or order.
   *
   * @param audience {@code CUSTOMER} or {@code GUEST}
   * @param csrfToken to be sent back in {@code X-CSRF-Token} with every checkout change
   * @param newGuestToken set when a guest context was just created: the value for its cookie
   */
  public record Context(
      String audience, String csrfToken, Instant expiresAt, Optional<String> newGuestToken) {}

  /**
   * A signed-in customer checks out under their session. A guest gets a checkout context that lasts
   * a day; a context that is still live is kept.
   *
   * @param guestToken the guest's context cookie, or {@code null}
   */
  public Context context(
      Optional<AuthenticatedSession> customer, String guestToken, String clientAddress) {
    Instant now = now();
    count(Action.CONTEXT, clientAddress, null, now);
    if (customer.isPresent()) {
      AuthenticatedSession session = customer.get();
      return new Context("CUSTOMER", session.csrfToken(), session.expiresAt(), Optional.empty());
    }
    Optional<CheckoutContext> existing = liveContext(guestToken, now);
    if (existing.isPresent()) {
      return new Context(
          "GUEST", existing.get().csrfToken(), existing.get().expiresAt(), Optional.empty());
    }
    String token = Tokens.generate(random);
    CheckoutContext created =
        new CheckoutContext(
            Tokens.sha256(token), Tokens.generate(random), now, now.plus(GUEST_CONTEXT_LIFETIME));
    checkouts.createContext(created);
    return new Context("GUEST", created.csrfToken(), created.expiresAt(), Optional.of(token));
  }

  /**
   * Who a checkout change comes from, once its CSRF token has been checked.
   *
   * @param secret the customer's session hash, or the guest's context token
   */
  public record Admission(boolean customer, String secret) {}

  /**
   * Admits a checkout change: counts it, and checks the CSRF token against the customer's session
   * or the guest's context.
   */
  public Admission admit(
      Action action,
      Optional<AuthenticatedSession> customer,
      String guestToken,
      String csrfToken,
      String clientAddress) {
    Instant now = now();
    count(action, clientAddress, null, now);
    Admission admission;
    if (customer.isPresent()) {
      auth.requireCsrfToken(customer.get(), csrfToken);
      admission = new Admission(true, customer.get().tokenHash());
    } else {
      CheckoutContext context =
          liveContext(guestToken, now)
              .orElseThrow(() -> new ApplicationException(ErrorCode.CHECKOUT_CONTEXT_REQUIRED));
      if (!Tokens.isWellFormed(csrfToken) || !Tokens.matches(context.csrfToken(), csrfToken)) {
        throw new ApplicationException(ErrorCode.CSRF_INVALID);
      }
      admission = new Admission(false, guestToken);
    }
    count(
        action,
        null,
        admission.customer() ? admission.secret() : Tokens.sha256(admission.secret()),
        now);
    return admission;
  }

  /**
   * Prices a cart for its buyer. With fulfillment details and every line available, the quote is
   * stored and comes back with a token that turns it into an order within fifteen minutes.
   *
   * @param fulfillment how and to whom the order goes; empty while the buyer is still shopping
   */
  public CheckoutQuote quote(
      Admission admission, List<CartItem> cart, Optional<Fulfillment> fulfillment) {
    List<CartItem> items = CartItem.normalize(cart);
    Instant now = now();
    return transactions.run(() -> {
      Buyer buyer = resolve(admission, now);
      CheckoutQuote quote = price(items, fulfillment, buyer);
      if (!quote.canSubmit()) {
        return quote;
      }
      String token = Tokens.generate(random);
      Instant expiresAt = now.plus(QUOTE_LIFETIME);
      checkouts.saveQuote(
          Tokens.sha256(token),
          buyer,
          json.writeValueAsString(
              new StoredRequest(
                  items.stream().map(StoredItem::from).toList(), quote.fulfillment())),
          json.writeValueAsString(quote),
          now,
          expiresAt);
      return quote.submittableWith(token, TIMESTAMP.format(expiresAt));
    });
  }

  /** The cart and fulfillment a stored quote was made from. */
  private record StoredRequest(List<StoredItem> items, FulfillmentView fulfillment) {}

  private record StoredItem(
      UUID productId,
      SaleUnit unit,
      int quantity,
      @JsonInclude(JsonInclude.Include.NON_NULL) UUID variantId) {

    static StoredItem from(CartItem item) {
      return new StoredItem(item.productId(), item.unit(), item.quantity(), item.variantId());
    }
  }

  /** Inside the transaction: the buyer as they are right now, locked until it ends. */
  private Buyer resolve(Admission admission, Instant now) {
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

  private CheckoutQuote price(
      List<CartItem> items, Optional<Fulfillment> fulfillment, Buyer buyer) {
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
        fulfillment.map(FulfillmentView::from).orElse(null));
  }

  private Optional<CheckoutContext> liveContext(String guestToken, Instant now) {
    if (!Tokens.isWellFormed(guestToken)) {
      return Optional.empty();
    }
    return checkouts
        .findContext(Tokens.sha256(guestToken))
        .filter(context -> context.isLiveAt(now));
  }

  private void count(Action action, String clientAddress, String buyerKey, Instant now) {
    if (!limiter.allow(action, clientAddress, buyerKey, now)) {
      throw new RateLimitedException(RETRY_AFTER_SECONDS, "Checkout is temporarily rate limited");
    }
  }

  private Instant now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS);
  }
}
