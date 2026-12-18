package uz.obo.platform.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SessionTest {

  private static final Duration IDLE = Duration.ofMinutes(30);
  private static final Instant SIGNED_IN = Instant.parse("2026-12-15T08:00:00Z");
  private static final Instant LAST_SEEN = SIGNED_IN.plus(Duration.ofHours(1));
  private static final Instant ENDS = SIGNED_IN.plus(Duration.ofHours(8));

  @Test
  void isLiveWhileUsedWithinTheIdleTimeoutAndBeforeItsEnd() {
    Session session = session(account(true, 3), 3, null);

    assertThat(session.isLiveAt(LAST_SEEN, IDLE)).isTrue();
    assertThat(session.isLiveAt(LAST_SEEN.plus(IDLE).minusMillis(1), IDLE)).isTrue();
  }

  @Test
  void endsWhenIdleForTheWholeTimeout() {
    assertThat(session(account(true, 3), 3, null).isLiveAt(LAST_SEEN.plus(IDLE), IDLE)).isFalse();
  }

  @Test
  void endsAtItsFixedEndHoweverRecentlyItWasUsed() {
    Session usedToTheEnd =
        new Session(
            "hash", "csrf", account(true, 3), 3, SIGNED_IN, ENDS.minusMillis(1), ENDS, null);

    assertThat(usedToTheEnd.isLiveAt(ENDS.minusMillis(1), IDLE)).isTrue();
    assertThat(usedToTheEnd.isLiveAt(ENDS, IDLE)).isFalse();
  }

  @Test
  void endsWhenRevokedWhenTheAccountIsDisabledOrWhenItsCredentialsChanged() {
    assertThat(session(account(true, 3), 3, LAST_SEEN).isLiveAt(LAST_SEEN, IDLE)).isFalse();
    assertThat(session(account(false, 3), 3, null).isLiveAt(LAST_SEEN, IDLE)).isFalse();
    assertThat(session(account(true, 4), 3, null).isLiveAt(LAST_SEEN, IDLE)).isFalse();
  }

  @Test
  void wasMarkedAsUsedWithinASpanUntilThatSpanHasPassed() {
    Session session = session(account(true, 3), 3, null);
    Duration minute = Duration.ofMinutes(1);

    assertThat(session.markedUsedWithin(minute, LAST_SEEN)).isTrue();
    assertThat(session.markedUsedWithin(minute, LAST_SEEN.plus(minute).minusMillis(1))).isTrue();
    assertThat(session.markedUsedWithin(minute, LAST_SEEN.plus(minute))).isFalse();
    assertThat(session.markedUsedWithin(minute, LAST_SEEN.plus(IDLE))).isFalse();
  }

  @Test
  void isNotLiveBeforeItWasCreated() {
    assertThat(session(account(true, 3), 3, null).isLiveAt(SIGNED_IN.minusMillis(1), IDLE))
        .isFalse();
  }

  private static Session session(Account account, int credentialVersion, Instant revokedAt) {
    return new Session(
        "hash", "csrf", account, credentialVersion, SIGNED_IN, LAST_SEEN, ENDS, revokedAt);
  }

  private static Account account(boolean enabled, int credentialVersion) {
    return new Account(
        UUID.randomUUID(),
        Role.CUSTOMER,
        null,
        "+998901234567",
        "hash",
        enabled,
        false,
        credentialVersion,
        null,
        UUID.randomUUID(),
        "Aziz",
        false);
  }
}
