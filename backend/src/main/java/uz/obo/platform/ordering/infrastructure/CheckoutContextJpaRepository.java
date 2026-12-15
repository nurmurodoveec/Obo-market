package uz.obo.platform.ordering.infrastructure;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface CheckoutContextJpaRepository extends Repository<CheckoutContextEntity, String> {

  Optional<CheckoutContextEntity> findById(String tokenHash);

  /** A shared lock: many checkouts of one guest may run, but the context cannot be removed. */
  @Lock(LockModeType.PESSIMISTIC_READ)
  @Query("select c from CheckoutContextEntity c where c.tokenHash = :tokenHash")
  Optional<CheckoutContextEntity> lockById(String tokenHash);

  CheckoutContextEntity save(CheckoutContextEntity context);
}
