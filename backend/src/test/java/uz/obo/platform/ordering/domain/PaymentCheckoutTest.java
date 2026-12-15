package uz.obo.platform.ordering.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uz.obo.platform.ordering.domain.PaymentCheckout.Status;

class PaymentCheckoutTest {

  private static final Instant OPENED = Instant.parse("2026-12-15T10:00:00Z");
  private static final Instant DEADLINE = OPENED.plusSeconds(86_400);

  @Test
  void isPendingUntilItsDeadlineAndExpiredFromThenOn() {
    PaymentCheckout step = step(null);

    assertThat(step.statusAt(OPENED)).isEqualTo(Status.PENDING);
    assertThat(step.statusAt(DEADLINE.minusMillis(1))).isEqualTo(Status.PENDING);
    assertThat(step.statusAt(DEADLINE)).isEqualTo(Status.EXPIRED);
  }

  @Test
  void onceFinishedItStaysFinishedEvenAfterTheDeadline() {
    PaymentCheckout step = step(OPENED.plusSeconds(60));

    assertThat(step.statusAt(OPENED.plusSeconds(61))).isEqualTo(Status.FINALIZED);
    assertThat(step.statusAt(DEADLINE.plusSeconds(1))).isEqualTo(Status.FINALIZED);
  }

  private static PaymentCheckout step(Instant finalizedAt) {
    UUID id = UUID.randomUUID();
    return new PaymentCheckout(
        id,
        OrderReceipt.numberOf(id),
        "a".repeat(64),
        UUID.randomUUID(),
        "{}",
        OPENED,
        DEADLINE,
        finalizedAt);
  }
}
