package uz.obo.platform.identity.infrastructure;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface AuthSessionJpaRepository extends Repository<AuthSessionEntity, UUID> {

  Optional<AuthSessionEntity> findByTokenHash(String tokenHash);

  /** Reads only the owner, so the session row itself is first loaded under its lock. */
  @Query("select s.userId from AuthSessionEntity s where s.tokenHash = :tokenHash")
  Optional<UUID> findUserIdByTokenHash(String tokenHash);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select s from AuthSessionEntity s where s.tokenHash = :tokenHash")
  Optional<AuthSessionEntity> lockByTokenHash(String tokenHash);

  AuthSessionEntity save(AuthSessionEntity session);
}
