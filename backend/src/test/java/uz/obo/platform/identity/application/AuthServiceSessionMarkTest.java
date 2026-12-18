package uz.obo.platform.identity.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.identity.domain.Account;
import uz.obo.platform.identity.domain.Role;
import uz.obo.platform.identity.domain.Session;
import uz.obo.platform.identity.domain.SessionRepository;

/**
 * When a request marks its session as used. The mark is a write under the account's lock; a request
 * whose session was marked a moment ago must not even ask for it.
 */
class AuthServiceSessionMarkTest {

  private static final String TOKEN = "t".repeat(43);
  private static final Instant NOW = Instant.parse("2026-12-18T09:00:00Z");
  private static final Duration IDLE = Duration.ofMinutes(30);
  private static final Duration MINUTE = Duration.ofMinutes(1);

  private final Store store = new Store();
  private final AuthService auth =
      new AuthService(
          null,
          store,
          null,
          null,
          null,
          new AuthSettings("https://obo.markets", true, Duration.ofHours(8), IDLE, 4),
          null,
          Clock.fixed(NOW, ZoneOffset.UTC));

  @Test
  void doesNotAskForTheMarkWhileTheLastOneIsUnderAMinuteOld() {
    store.session = lastSeen(NOW.minus(MINUTE).plusMillis(1));

    assertThat(auth.authenticate(TOKEN, Set.of(), false).session()).isSameAs(store.session);
    assertThat(store.marks).isEmpty();
  }

  @Test
  void asksForTheMarkOnceTheLastOneIsAMinuteOld() {
    store.session = lastSeen(NOW.minus(MINUTE));

    assertThat(auth.authenticate(TOKEN, Set.of(), false).session()).isSameAs(store.session);
    // The store is told the same span: of requests that ask together, only the first writes.
    assertThat(store.marks).containsExactly(new Mark(Tokens.sha256(TOKEN), NOW, IDLE, MINUTE));
  }

  /** Signed out, disabled or re-credentialed between the look and the lock. */
  @Test
  void refusesTheRequestWhenTheSessionEndedBeforeItCouldBeMarked() {
    store.session = lastSeen(NOW.minus(Duration.ofMinutes(5)));
    store.stillLive = false;

    assertThatExceptionOfType(ApplicationException.class)
        .isThrownBy(() -> auth.authenticate(TOKEN, Set.of(), false))
        .satisfies(refused -> assertThat(refused.code()).isEqualTo(ErrorCode.UNAUTHENTICATED));
    assertThat(store.marks).hasSize(1);
  }

  private static Session lastSeen(Instant moment) {
    Account account =
        new Account(
            UUID.randomUUID(),
            Role.CUSTOMER,
            null,
            "+998901234567",
            "hash",
            true,
            false,
            1,
            null,
            UUID.randomUUID(),
            "Aziz",
            false);
    Instant signedIn = NOW.minus(Duration.ofHours(1));
    return new Session(
        Tokens.sha256(TOKEN),
        "csrf",
        account,
        1,
        signedIn,
        moment,
        signedIn.plus(Duration.ofHours(8)),
        null);
  }

  private record Mark(String tokenHash, Instant now, Duration idleTimeout, Duration unlessWithin) {}

  /** Holds one session and remembers every mark asked of it; nothing else is used here. */
  private static final class Store implements SessionRepository {

    private final List<Mark> marks = new ArrayList<>();
    private Session session;
    private boolean stillLive = true;

    @Override
    public Optional<Session> find(String tokenHash) {
      return Optional.of(session).filter(found -> found.tokenHash().equals(tokenHash));
    }

    @Override
    public boolean touch(
        String tokenHash, Instant now, Duration idleTimeout, Duration unlessWithin) {
      marks.add(new Mark(tokenHash, now, idleTimeout, unlessWithin));
      return stillLive;
    }

    @Override
    public Optional<Session> create(
        UUID accountId,
        int expectedCredentialVersion,
        String tokenHash,
        String csrfToken,
        Instant now,
        Instant expiresAt) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Session registerCustomer(
        String displayName,
        PhoneNumber phone,
        String passwordHash,
        String tokenHash,
        String csrfToken,
        Instant now,
        Instant expiresAt) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Optional<Session> changePassword(
        Session current,
        String newPasswordHash,
        String newTokenHash,
        String newCsrfToken,
        Instant now,
        Instant expiresAt,
        Duration idleTimeout) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Optional<Session> lockLive(String tokenHash, Instant now, Duration idleTimeout) {
      throw new UnsupportedOperationException();
    }

    @Override
    public void revoke(String tokenHash, Instant now) {
      throw new UnsupportedOperationException();
    }
  }
}
