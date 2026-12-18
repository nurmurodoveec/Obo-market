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
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import uz.obo.platform.common.contact.PhoneNumber;
import uz.obo.platform.common.error.ApplicationException;
import uz.obo.platform.common.error.ErrorCode;
import uz.obo.platform.common.transaction.SerializableTransactions;
import uz.obo.platform.identity.domain.Account;
import uz.obo.platform.identity.domain.Role;
import uz.obo.platform.identity.domain.Session;
import uz.obo.platform.identity.domain.customer.CustomerProfile;
import uz.obo.platform.identity.domain.customer.CustomerProfiles;

/**
 * What the service adds around the store: who may ask, what it hands over, and what it answers when
 * the database refuses the transaction. The store and the database are hand-made here; the real
 * ones are tried in {@code CustomerProfileApiIT}.
 */
class CustomerProfileServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-18T09:00:00.123456789Z");
  private static final PhoneNumber PHONE = new PhoneNumber("+998901234567");
  private static final UUID CUSTOMER = UUID.randomUUID();
  private static final CustomerProfile STORED =
      new CustomerProfile(CUSTOMER, UUID.randomUUID(), "Aziz Karimov", PHONE, 3);

  private final OneSessionStore sessions = new OneSessionStore();
  private final Profiles profiles = new Profiles();
  private final Transactions database = new Transactions();
  private final AuthSettings settings =
      new AuthSettings("https://obo.markets", true, Duration.ofHours(8), Duration.ofMinutes(30), 4);
  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
  private final CustomerProfileService service =
      new CustomerProfileService(
          profiles,
          new AuthService(null, sessions, null, null, null, settings, null, clock),
          new SerializableTransactions(database),
          clock);

  @Test
  void readsAProfileForTheAdministrator() {
    AuthenticatedSession administrator = signedIn(Role.ADMIN);

    assertThat(service.read(administrator, CUSTOMER)).isSameAs(STORED);
    assertThat(database.committed).isEqualTo(1);
  }

  @Test
  void saysAProfileThatIsNotThereInItsOwnWords() {
    assertRefused(
        () -> service.read(signedIn(Role.ADMIN), UUID.randomUUID()),
        ErrorCode.NOT_FOUND,
        "The customer profile was not found");
  }

  @Test
  void handsTheChangeToTheStoreWithWhoMadeItAndWhenToTheMillisecond() {
    AuthenticatedSession administrator = signedIn(Role.ADMIN);

    CustomerProfile changed =
        service.change(administrator, CUSTOMER, "Baraka savdo", PHONE, 3, "Mijoz so‘radi");

    assertThat(changed.displayName()).isEqualTo("Baraka savdo");
    assertThat(profiles.changes)
        .containsExactly(
            new Change(
                CUSTOMER,
                "Baraka savdo",
                PHONE,
                3,
                "Mijoz so‘radi",
                administrator.userId(),
                Instant.parse("2026-12-18T09:00:00.123Z")));
  }

  /** The session is checked again under lock, inside the transaction, before anything is read. */
  @Test
  void letsNobodyButTheAdministratorThrough() {
    for (Role role : List.of(Role.CUSTOMER, Role.EMPLOYEE)) {
      AuthenticatedSession other = signedIn(role);

      assertRefused(
          () -> service.read(other, CUSTOMER), ErrorCode.FORBIDDEN, "Access is forbidden");
      assertRefused(
          () -> service.change(other, CUSTOMER, "Men", PHONE, 3, "Sabab"),
          ErrorCode.FORBIDDEN,
          "Access is forbidden");
    }
    assertThat(profiles.finds).isZero();
    assertThat(profiles.changes).isEmpty();
    assertThat(database.committed).isZero();
  }

  @Test
  void refusesASessionThatEndedSinceTheRequestCameIn() {
    AuthenticatedSession administrator = signedIn(Role.ADMIN);
    sessions.session = null;

    assertRefused(
        () -> service.read(administrator, CUSTOMER),
        ErrorCode.UNAUTHENTICATED,
        "Authentication is required");
    assertThat(profiles.finds).isZero();
  }

  @Test
  void startsOverWhenTheDatabaseRefusesTheTransactionAndGivesTheAnswerOfTheOneThatWent() {
    profiles.collisions = 2;

    assertThat(service.read(signedIn(Role.ADMIN), CUSTOMER)).isSameAs(STORED);
    assertThat(profiles.finds).isEqualTo(3);
    assertThat(database.rolledBack).isEqualTo(2);
    assertThat(database.committed).isEqualTo(1);
  }

  @Test
  void asksForARefreshWhenEveryAttemptCollided() {
    profiles.collisions = Integer.MAX_VALUE;
    AuthenticatedSession administrator = signedIn(Role.ADMIN);

    assertRefused(
        () -> service.change(administrator, CUSTOMER, "Baraka", PHONE, 3, "Sabab"),
        ErrorCode.CUSTOMER_PROFILE_STALE,
        "Refresh the customer profile before saving");
    assertThat(profiles.changes).hasSize(5);
    assertThat(database.committed).isZero();

    assertRefused(
        () -> service.read(administrator, CUSTOMER),
        ErrorCode.CUSTOMER_PROFILE_STALE,
        "Refresh the customer profile before saving");
  }

  /** A phone number another account has is an answer, not a collision: it is not tried again. */
  @Test
  void saysAPhoneNumberIsTakenWithoutTryingAgain() {
    profiles.phoneTaken = true;

    assertRefused(
        () -> service.change(signedIn(Role.ADMIN), CUSTOMER, "Baraka", PHONE, 3, "Sabab"),
        ErrorCode.ACCOUNT_CONFLICT,
        "The phone number is already assigned to an account");
    assertThat(profiles.changes).hasSize(1);
    assertThat(database.rolledBack).isEqualTo(1);
  }

  private static void assertRefused(Supplier<?> call, ErrorCode code, String message) {
    assertThatExceptionOfType(ApplicationException.class)
        .isThrownBy(call::get)
        .satisfies(refused -> {
          assertThat(refused.code()).isEqualTo(code);
          assertThat(refused.getMessage()).isEqualTo(message);
        });
  }

  /** Puts a live session of that role in the store and returns it as a request carries it. */
  private AuthenticatedSession signedIn(Role role) {
    Account account =
        new Account(
            UUID.randomUUID(),
            role,
            role == Role.CUSTOMER ? null : "someone",
            role == Role.CUSTOMER ? "+998935550011" : null,
            "hash",
            true,
            false,
            1,
            null,
            null,
            "Someone",
            false);
    Instant signedIn = NOW.minus(Duration.ofHours(1));
    sessions.session =
        new Session(
            "hash-of-the-token",
            "csrf",
            account,
            1,
            signedIn,
            NOW.minusSeconds(5),
            signedIn.plus(Duration.ofHours(8)),
            null);
    return new AuthenticatedSession(sessions.session);
  }

  private record Change(
      UUID customerId,
      String displayName,
      PhoneNumber phone,
      int expectedVersion,
      String reason,
      UUID administratorId,
      Instant now) {}

  /** One stored profile; told how often to collide and whether the phone number is taken. */
  private static final class Profiles implements CustomerProfiles {

    private final List<Change> changes = new ArrayList<>();
    private int finds;
    private int collisions;
    private boolean phoneTaken;

    @Override
    public Optional<CustomerProfile> find(UUID customerId) {
      finds++;
      collideIfTold();
      return Optional.of(STORED).filter(profile -> profile.customerId().equals(customerId));
    }

    @Override
    public CustomerProfile change(
        UUID customerId,
        String displayName,
        PhoneNumber phone,
        int expectedVersion,
        String reason,
        UUID administratorId,
        Instant now) {
      changes.add(
          new Change(
              customerId, displayName, phone, expectedVersion, reason, administratorId, now));
      collideIfTold();
      if (phoneTaken) {
        throw new DuplicateKeyException("users_phone_key");
      }
      return new CustomerProfile(
          customerId, STORED.userId(), displayName, phone, expectedVersion + 1);
    }

    private void collideIfTold() {
      if (collisions > 0) {
        collisions--;
        throw new PessimisticLockingFailureException("40001");
      }
    }
  }

  /** Counts what would have been committed and what rolled back. */
  private static final class Transactions implements PlatformTransactionManager {

    private int committed;
    private int rolledBack;

    @Override
    public TransactionStatus getTransaction(TransactionDefinition definition) {
      assertThat(definition.getIsolationLevel())
          .isEqualTo(TransactionDefinition.ISOLATION_SERIALIZABLE);
      return new SimpleTransactionStatus();
    }

    @Override
    public void commit(TransactionStatus status) {
      committed++;
    }

    @Override
    public void rollback(TransactionStatus status) {
      rolledBack++;
    }
  }
}
