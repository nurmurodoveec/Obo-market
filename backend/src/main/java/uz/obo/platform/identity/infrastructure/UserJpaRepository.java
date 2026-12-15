package uz.obo.platform.identity.infrastructure;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import uz.obo.platform.identity.domain.Role;

interface UserJpaRepository extends Repository<UserEntity, UUID> {

  Optional<UserEntity> findById(UUID id);

  Optional<UserEntity> findByRoleAndPhone(Role role, String phone);

  Optional<UserEntity> findByRoleAndLogin(Role role, String login);

  boolean existsByPhone(String phone);

  boolean existsByLogin(String login);

  /** Writes at once, so database rules run now and in a known order. */
  UserEntity saveAndFlush(UserEntity user);

  /** Takes the row lock that orders every change to one account's credentials and sessions. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select u from UserEntity u where u.id = :id")
  Optional<UserEntity> lockById(UUID id);
}
