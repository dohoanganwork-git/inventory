package vn.songdem.inventory.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.songdem.inventory.domain.Branch;

import java.util.List;
import java.util.Optional;

public interface BranchRepository extends JpaRepository<Branch, String> {
    Optional<Branch> findByCodeIgnoreCase(String code);
    List<Branch> findAllByOrderByCodeAsc();
    List<Branch> findByActiveTrueOrderByCodeAsc();
}
