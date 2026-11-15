package vn.songdem.inventory.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import vn.songdem.inventory.domain.StockMovement;

import java.time.LocalDate;
import java.util.List;

public interface StockMovementRepository extends JpaRepository<StockMovement, String> {
    @Query("select m from StockMovement m join fetch m.branch left join fetch m.createdBy where m.item.id = :itemId " +
           "and (:branchId is null or m.branch.id = :branchId) order by m.createdAt desc")
    List<StockMovement> findByItem(String itemId, String branchId);

    @Query("select m from StockMovement m where m.movementDate >= :from and (:branchId is null or m.branch.id = :branchId)")
    List<StockMovement> findFromDate(LocalDate from, String branchId);
}
