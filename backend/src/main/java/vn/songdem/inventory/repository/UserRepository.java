package vn.songdem.inventory.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import vn.songdem.inventory.domain.Role;
import vn.songdem.inventory.domain.User;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, String> {
    Optional<User> findByUsernameIgnoreCase(String username);
    boolean existsByUsernameIgnoreCase(String username);
    long countByRoleAndActiveTrue(Role role);
    List<User> findByRoleInAndActiveTrue(Collection<Role> roles);
    List<User> findByRoleInAndActiveTrueAndBranchId(Collection<Role> roles, String branchId);
    @Query("select u from User u left join fetch u.branch order by u.createdAt asc")
    List<User> findAllByOrderByCreatedAtAsc();

    @Query("select u from User u left join fetch u.branch where u.id = :id")
    Optional<User> findWithBranch(String id);

    @Query("select u from User u left join fetch u.branch where lower(u.username) = lower(:username)")
    Optional<User> findByUsernameWithBranch(String username);
}
