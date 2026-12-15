package uz.obo.platform.catalog.infrastructure;

import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface CategoryJpaRepository extends Repository<CategoryEntity, UUID> {

  List<CategoryEntity> findByActiveTrueOrderBySortOrderAscNameRuAscIdAsc();
}
