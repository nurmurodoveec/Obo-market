package uz.obo.platform.identity;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import uz.obo.platform.common.security.Tokens;
import uz.obo.platform.identity.domain.SessionRepository;
import uz.obo.platform.testing.IdentityFixture;

/**
 * Marking a session as used, asked of the store itself: what several requests that arrive together
 * each do once they hold the account's lock. Only the first of them still has to write.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class SessionMarkIT {

  private static final Duration IDLE = Duration.ofMinutes(30);
  private static final Duration MINUTE = Duration.ofMinutes(1);
  private static final String HASH = Tokens.sha256(IdentityFixture.SESSION_TOKEN);

  @Autowired SessionRepository sessions;
  @Autowired JdbcClient jdbc;
  @Autowired EntityManager entityManager;

  private IdentityFixture fixture;
  private UUID user;

  @BeforeEach
  void aCustomer() {
    fixture = new IdentityFixture(jdbc, entityManager);
    user = fixture.customer("+998901234567", "Aziz Karimov");
  }

  @Test
  void writesTheMarkWhenTheLastOneIsOlderThanTheSpan() {
    fixture.session(
        user, IdentityFixture.SESSION_TOKEN, Duration.ofHours(1), MINUTE.plusSeconds(10));
    Instant now = Instant.now();

    assertThat(sessions.touch(HASH, now, IDLE, MINUTE)).isTrue();
    fixture.sync();

    assertThat(lastSeen().toInstant()).isAfterOrEqualTo(now.minusMillis(1));
  }

  @Test
  void leavesAMarkMadeWithinTheSpanAsItIs() {
    fixture.session(
        user, IdentityFixture.SESSION_TOKEN, Duration.ofHours(1), Duration.ofSeconds(50));
    Timestamp marked = lastSeen();

    assertThat(sessions.touch(HASH, Instant.now(), IDLE, MINUTE)).isTrue();
    fixture.sync();

    assertThat(lastSeen()).isEqualTo(marked);
  }

  /** The span is the caller's: with none, every call writes. */
  @Test
  void writesEveryTimeWhenNoSpanIsGiven() {
    fixture.session(
        user, IdentityFixture.SESSION_TOKEN, Duration.ofHours(1), Duration.ofSeconds(50));
    Timestamp marked = lastSeen();

    assertThat(sessions.touch(HASH, Instant.now(), IDLE, Duration.ZERO)).isTrue();
    fixture.sync();

    assertThat(lastSeen()).isAfter(marked);
  }

  @Test
  void refusesASessionThatIsNoLongerLiveAndWritesNothing() {
    fixture.session(user, IdentityFixture.SESSION_TOKEN, Duration.ofHours(1), IDLE.plusMinutes(1));
    Timestamp marked = lastSeen();

    assertThat(sessions.touch(HASH, Instant.now(), IDLE, MINUTE)).isFalse();
    assertThat(sessions.touch("no such session", Instant.now(), IDLE, MINUTE)).isFalse();
    fixture.sync();

    assertThat(lastSeen()).isEqualTo(marked);
  }

  private Timestamp lastSeen() {
    return jdbc.sql("SELECT last_seen_at FROM auth_sessions").query(Timestamp.class).single();
  }
}
