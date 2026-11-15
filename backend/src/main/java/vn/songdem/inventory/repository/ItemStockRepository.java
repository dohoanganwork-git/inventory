package vn.songdem.inventory.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import vn.songdem.inventory.domain.ItemStock;

import java.util.List;
import java.util.Optional;

public interface ItemStockRepository extends JpaRepository<ItemStock, String> {
    Optional<ItemStock> findByBranchIdAndItemId(String branchId, String itemId);

    @Query("select s from ItemStock s join fetch s.branch where s.item.id = :itemId order by s.branch.code")
    List<ItemStock> findByItem(String itemId);

    /** Tồn kho kèm mặt hàng; branchId = null nghĩa là mọi cơ sở. */
    @Query("select s from ItemStock s join fetch s.branch b join fetch s.item i left join fetch i.category left join fetch i.supplier " +
           "where (:branchId is null or b.id = :branchId) order by i.name, b.code")
    List<ItemStock> findAllWithRefs(String branchId);
}
