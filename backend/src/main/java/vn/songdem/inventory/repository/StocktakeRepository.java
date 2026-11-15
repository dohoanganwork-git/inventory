package vn.songdem.inventory.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import vn.songdem.inventory.domain.Enums.StocktakeStatus;
import vn.songdem.inventory.domain.Stocktake;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StocktakeRepository extends JpaRepository<Stocktake, String> {
    long countByCodeStartingWith(String prefix);
    @Query("select s from Stocktake s join fetch s.branch b where (:branchId is null or b.id = :branchId) order by s.stocktakeDate desc, s.createdAt desc")
    List<Stocktake> findForBranch(String branchId);
    List<Stocktake> findByBranchIdAndStatusIn(String branchId, Collection<StocktakeStatus> statuses);
    boolean existsByBranchIdAndStocktakeDateAndStatus(String branchId, LocalDate date, StocktakeStatus status);

    @Query("select count(s) from Stocktake s where s.status = :status and (:branchId is null or s.branch.id = :branchId)")
    long countByStatusForBranch(StocktakeStatus status, String branchId);

    @Query("select max(s.stocktakeDate) from Stocktake s where s.status = 'COMPLETED' and s.branch.id = :branchId")
    Optional<LocalDate> findLatestCompletedDate(String branchId);

    @Query("select s from Stocktake s join fetch s.branch b where s.stocktakeDate between :from and :to and (:branchId is null or b.id = :branchId) order by s.stocktakeDate desc")
    List<Stocktake> findInPeriod(LocalDate from, LocalDate to, String branchId);
}
