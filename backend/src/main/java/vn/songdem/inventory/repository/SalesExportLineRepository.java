package vn.songdem.inventory.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import vn.songdem.inventory.domain.SalesExportLine;

import java.time.LocalDate;
import java.util.List;

public interface SalesExportLineRepository extends JpaRepository<SalesExportLine, String> {
    /** Dòng doanh số trong kỳ; branchId = null nghĩa là mọi cơ sở. */
    @Query("select l from SalesExportLine l join fetch l.salesExport s join fetch s.branch b join fetch l.item i left join fetch i.category " +
           "where s.status = 'ACTIVE' and s.salesDate between :from and :to and (:branchId is null or b.id = :branchId)")
    List<SalesExportLine> findActiveInPeriod(LocalDate from, LocalDate to, String branchId);

    @Query("select l from SalesExportLine l join fetch l.salesExport s join fetch s.branch b join fetch l.item " +
           "where s.status = 'ACTIVE' and l.overQuantity > 0 and s.salesDate >= :from and (:branchId is null or b.id = :branchId) order by s.salesDate desc")
    List<SalesExportLine> findOverSoldSince(LocalDate from, String branchId);

    /** Mã hóa đơn đã được nhập trước đó tại cơ sở (chặn trùng hóa đơn POS). */
    @Query("select distinct l.invoiceCode from SalesExportLine l where l.salesExport.status = 'ACTIVE' " +
           "and l.salesExport.branch.id = :branchId and l.invoiceCode in :codes")
    List<String> findExistingInvoiceCodes(String branchId, java.util.Collection<String> codes);
}
