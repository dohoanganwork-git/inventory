package vn.songdem.inventory.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import vn.songdem.inventory.domain.SupplierContract;

import java.util.List;

public interface SupplierContractRepository extends JpaRepository<SupplierContract, String> {
    @Query("select c from SupplierContract c left join fetch c.contractFile left join fetch c.archivedBy " +
           "where c.supplier.id = :supplierId order by c.archivedAt desc")
    List<SupplierContract> findHistory(String supplierId);

    boolean existsBySupplierIdAndContractNoIgnoreCase(String supplierId, String contractNo);
}
