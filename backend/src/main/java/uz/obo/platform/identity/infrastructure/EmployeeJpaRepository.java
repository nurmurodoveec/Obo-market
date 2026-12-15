package uz.obo.platform.identity.infrastructure;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

interface EmployeeJpaRepository extends Repository<EmployeeEntity, UUID> {

  Optional<EmployeeEntity> findByUserId(UUID userId);

  EmployeeEntity saveAndFlush(EmployeeEntity employee);
}
