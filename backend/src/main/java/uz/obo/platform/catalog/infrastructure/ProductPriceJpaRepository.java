package uz.obo.platform.catalog.infrastructure;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface ProductPriceJpaRepository extends Repository<ProductPriceEntity, UUID> {

  List<ProductPriceEntity> findByTierAndProductIdIn(PriceTier tier, Collection<UUID> productIds);
}
