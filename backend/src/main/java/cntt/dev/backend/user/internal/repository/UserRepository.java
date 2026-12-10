package cntt.dev.backend.user.internal.repository;

import cntt.dev.backend.user.internal.entity.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, String>, JpaSpecificationExecutor<User> {
    boolean existsByEmailIgnoreCase(String email);

    boolean existsByUsernameIgnoreCase(String username);

    boolean existsByPhone(String phone);

    @EntityGraph(attributePaths = {"profile", "userRoles", "userRoles.role"})
    Optional<User> findWithDetailsByEmailIgnoreCase(String email);

    @EntityGraph(attributePaths = {"profile", "userRoles", "userRoles.role"})
    Optional<User> findWithDetailsByUsernameIgnoreCase(String username);

    @EntityGraph(attributePaths = {"profile", "userRoles", "userRoles.role"})
    Optional<User> findWithDetailsById(String id);
}
