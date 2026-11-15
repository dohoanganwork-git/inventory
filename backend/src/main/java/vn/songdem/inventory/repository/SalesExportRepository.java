package vn.songdem.inventory.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import vn.songdem.inventory.domain.Enums.DocStatus;
import vn.songdem.inventory.domain.SalesExport;

import java.time.LocalDate;
import java.util.Optional;

public interface SalesExportRepository extends JpaRepository<SalesExport, String>, JpaSpecificationExecutor<SalesExport> {
    boolean existsByBranchIdAndSalesDateAndStatus(String branchId, LocalDate salesDate, DocStatus status);
    long countByCodeStartingWith(String prefix);

    @Query("select max(s.salesDate) from SalesExport s where s.status = 'ACTIVE' and s.branch.id = :branchId")
    Optional<LocalDate> findLatestSalesDate(String branchId);

    /** Các ngày đã nhập doanh số của cơ sở trong kỳ (để cảnh báo thiếu ngày khi so sánh). */
    @Query("select distinct s.salesDate from SalesExport s where s.status = 'ACTIVE' and s.branch.id = :branchId and s.salesDate between :from and :to")
    java.util.List<LocalDate> findImportedDates(String branchId, LocalDate from, LocalDate to);
}
