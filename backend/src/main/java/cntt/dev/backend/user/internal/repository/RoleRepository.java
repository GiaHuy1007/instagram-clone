package cntt.dev.backend.user.internal.repository;

import cntt.dev.backend.user.internal.entity.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface RoleRepository extends JpaRepository<Role, String> {
    Optional<Role> findByCode(String code);

    Optional<Role> findByDefaultRoleTrue();
}
