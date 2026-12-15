package uz.obo.platform.identity.infrastructure;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface CustomerJpaRepository extends Repository<CustomerEntity, UUID> {

  Optional<CustomerEntity> findByUserId(UUID userId);

  CustomerEntity saveAndFlush(CustomerEntity customer);
}
