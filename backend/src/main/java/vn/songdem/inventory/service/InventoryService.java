package vn.songdem.inventory.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import vn.songdem.inventory.domain.*;
import vn.songdem.inventory.domain.Enums.MovementType;
import vn.songdem.inventory.domain.Enums.NotificationType;
import vn.songdem.inventory.repository.ItemStockRepository;
import vn.songdem.inventory.repository.StockMovementRepository;
import vn.songdem.inventory.web.ApiException;

import java.time.LocalDate;
import java.util.*;

/** Mọi thay đổi tồn kho (theo từng cơ sở) đi qua lớp này để ghi thẻ kho và kiểm tra cảnh báo. */
@Service
@RequiredArgsConstructor
public class InventoryService {
    private final StockMovementRepository movementRepository;
    private final ItemStockRepository stockRepository;
    private final NotificationService notificationService;

    /** Ngữ cảnh một nghiệp vụ: gom các biến động để kiểm tra cảnh báo một lần. */
    public static class StockBatch {
        private final Map<String, Integer> firstBefore = new LinkedHashMap<>();
        private final Map<String, ItemStock> stocks = new LinkedHashMap<>();
    }

    public StockBatch batch() {
        return new StockBatch();
    }

    /** Tồn kho của mặt hàng tại cơ sở; tạo mới (tồn 0) nếu chưa có. */
    public ItemStock stockFor(Branch branch, Item item) {
        return stockRepository.findByBranchIdAndItemId(branch.getId(), item.getId()).orElseGet(() -> {
            ItemStock s = new ItemStock();
            s.setBranch(branch);
            s.setItem(item);
            s.setCurrentStock(0);
            s.setMinStock(0);
            return stockRepository.save(s);
        });
    }

    /**
     * Thay đổi tồn kho của mặt hàng tại một cơ sở.
     * @param clampAtZero true: tồn không xuống dưới 0 (trả về lượng thực thay đổi)
     * @return lượng thay đổi thực tế
     */
    public int change(StockBatch batch, ItemStock stock, int delta, MovementType type, LocalDate date,
                      String refType, String refId, String refCode, String note, User user, boolean clampAtZero) {
        int before = stock.getCurrentStock();
        int after = before + delta;
        if (after < 0) {
            if (!clampAtZero) {
                throw ApiException.conflict("NEGATIVE_STOCK",
                        "Thao tác làm tồn kho của \"" + stock.getItem().getName() + "\" tại " + stock.getBranch().getName()
                                + " bị âm (tồn hiện tại " + before + ")");
            }
            after = 0;
        }
        int applied = after - before;
        batch.firstBefore.putIfAbsent(stock.getId(), before);
        batch.stocks.put(stock.getId(), stock);
        if (applied == 0) return 0;
        stock.setCurrentStock(after);
        StockMovement m = new StockMovement();
        m.setBranch(stock.getBranch());
        m.setItem(stock.getItem());
        m.setType(type);
        m.setQuantityChange(applied);
        m.setStockBefore(before);
        m.setStockAfter(after);
        m.setMovementDate(date);
        m.setRefType(refType);
        m.setRefId(refId);
        m.setRefCode(refCode);
        m.setNote(note);
        m.setCreatedBy(user);
        movementRepository.save(m);
        return applied;
    }

    /** Kiểm tra mốc tồn thấp sau nghiệp vụ và gửi cảnh báo cho Quản lý, Nhân viên của cơ sở liên quan. */
    public List<ItemStock> finish(StockBatch batch, String source) {
        Map<String, List<ItemStock>> crossedByBranch = new LinkedHashMap<>();
        Map<String, Branch> branches = new HashMap<>();
        for (var e : batch.stocks.entrySet()) {
            ItemStock s = e.getValue();
            int before = batch.firstBefore.get(e.getKey());
            if (s.getItem().isActive() && s.getCurrentStock() <= s.getMinStock() && before > s.getMinStock()) {
                crossedByBranch.computeIfAbsent(s.getBranch().getId(), k -> new ArrayList<>()).add(s);
                branches.put(s.getBranch().getId(), s.getBranch());
            }
        }
        List<ItemStock> all = new ArrayList<>();
        crossedByBranch.forEach((branchId, list) -> {
            StringBuilder sb = new StringBuilder();
            for (ItemStock s : list) {
                if (sb.length() > 0) sb.append("; ");
                sb.append(s.getItem().getName()).append(": còn ").append(s.getCurrentStock()).append(" ").append(s.getItem().getUnit())
                  .append(" (mốc ").append(s.getMinStock()).append(")");
            }
            Branch b = branches.get(branchId);
            notificationService.notifyBranchRoles(b, EnumSet.of(Role.MANAGER, Role.STAFF), NotificationType.LOW_STOCK,
                    list.size() + " mặt hàng sắp hết tại " + b.getName() + " sau " + source, sb.toString(), "/canh-bao");
            all.addAll(list);
        });
        return all;
    }
}
