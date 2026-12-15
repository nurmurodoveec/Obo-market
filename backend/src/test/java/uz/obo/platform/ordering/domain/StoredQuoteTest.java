package uz.obo.platform.ordering.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class StoredQuoteTest {

  private static final Instant MADE = Instant.parse("2026-12-15T10:00:00Z");
  private static final UUID USER = UUID.randomUUID();
  private static final String SESSION = "a".repeat(64);
  private static final String CONTEXT = "b".repeat(64);

  private final StoredQuote customers =
      new StoredQuote(USER, SESSION, 3, null, "{}", "{}", MADE, MADE.plusSeconds(900));
  private final StoredQuote guests =
      new StoredQuote(null, null, null, CONTEXT, "{}", "{}", MADE, MADE.plusSeconds(900));

  @Test
  void aCustomersQuoteBelongsToThatAccountSessionAndPassword() {
    assertThat(customers.belongsTo(customer(USER, SESSION, 3))).isTrue();
    assertThat(customers.belongsTo(customer(UUID.randomUUID(), SESSION, 3))).isFalse();
    assertThat(customers.belongsTo(customer(USER, "c".repeat(64), 3))).isFalse();
    assertThat(customers.belongsTo(customer(USER, SESSION, 4))).isFalse();
    assertThat(customers.belongsTo(new Buyer.Guest(CONTEXT))).isFalse();
  }

  @Test
  void aGuestsQuoteBelongsToThatCheckoutContext() {
    assertThat(guests.belongsTo(new Buyer.Guest(CONTEXT))).isTrue();
    assertThat(guests.belongsTo(new Buyer.Guest("d".repeat(64)))).isFalse();
    assertThat(guests.belongsTo(customer(USER, SESSION, 3))).isFalse();
  }

  @Test
  void aQuoteThatCarriesBothIdentitiesBelongsToNobody() {
    StoredQuote confused =
        new StoredQuote(USER, SESSION, 3, CONTEXT, "{}", "{}", MADE, MADE.plusSeconds(900));

    assertThat(confused.belongsTo(customer(USER, SESSION, 3))).isFalse();
    assertThat(confused.belongsTo(new Buyer.Guest(CONTEXT))).isFalse();
  }

  @Test
  void isLiveFromTheMomentItWasMadeUntilJustBeforeItExpires() {
    assertThat(customers.isLiveAt(MADE.minusMillis(1))).isFalse();
    assertThat(customers.isLiveAt(MADE)).isTrue();
    assertThat(customers.isLiveAt(MADE.plusSeconds(900).minusMillis(1))).isTrue();
    assertThat(customers.isLiveAt(MADE.plusSeconds(900))).isFalse();
  }

  private static Buyer customer(UUID user, String session, int credentialVersion) {
    return new Buyer.Customer(user, UUID.randomUUID(), session, credentialVersion, false);
  }
}
