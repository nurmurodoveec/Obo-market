package uz.obo.platform.catalog.infrastructure;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface CustomerPriceOverrideJpaRepository extends Repository<CustomerPriceOverrideEntity, UUID> {

  List<CustomerPriceOverrideEntity> findByCustomerIdAndProductIdIn(
      UUID customerId, Collection<UUID> productIds);
}
