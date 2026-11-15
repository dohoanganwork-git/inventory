package vn.songdem.inventory.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.songdem.inventory.domain.*;
import vn.songdem.inventory.domain.Enums.StocktakeStatus;
import vn.songdem.inventory.dto.CatalogDtos.ItemDto;
import vn.songdem.inventory.repository.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class DashboardService {
    private final ItemStockRepository stockRepository;
    private final BranchRepository branchRepository;
    private final GoodsReceiptRepository receiptRepository;
    private final SalesExportRepository salesRepository;
    private final SalesExportLineRepository salesLineRepository;
    private final StocktakeRepository stocktakeRepository;
    private final DebtReconciliationRepository debtReconRepository;
    private final CatalogService catalogService;

    public record DailyPoint(LocalDate date, int quantity, BigDecimal revenue) {}
    public record TopItem(String code, String name, String unit, int quantity, BigDecimal revenue) {}
    public record DashboardDto(int itemCount, int lowStockCount, int outOfStockCount, int overStockCount,
                               BigDecimal stockValue, BigDecimal openDebt, BigDecimal overdueDebt, int openDebtReceipts,
                               int pendingStocktakes, int recountStocktakes, int openDebtRecons,
                               LocalDate latestSalesDate, boolean salesUpToDate,
                               List<DailyPoint> sales14, List<TopItem> topItems, List<ItemDto> lowStockItems) {}

    /**
     * @param branchId cơ sở đang xem; null = tất cả cơ sở (Kế toán).
     * Các chỉ số tồn kho đếm theo cặp mặt hàng – cơ sở.
     */
    @Transactional(readOnly = true)
    public DashboardDto get(Role role, String branchId) {
        boolean values = role != Role.STAFF;
        List<ItemStock> stocks = stockRepository.findAllWithRefs(branchId).stream().filter(s -> s.getItem().isActive()).toList();
        int itemCount = (int) stocks.stream().map(s -> s.getItem().getId()).distinct().count();
        int low = (int) stocks.stream().filter(s -> "LOW".equals(s.stockStatus())).count();
        int out = (int) stocks.stream().filter(s -> s.getCurrentStock() == 0).count();
        int over = (int) stocks.stream().filter(s -> "OVER".equals(s.stockStatus())).count();
        BigDecimal value = stocks.stream().map(s -> (s.getItem().getLastCost() == null ? BigDecimal.ZERO : s.getItem().getLastCost())
                .multiply(BigDecimal.valueOf(s.getCurrentStock()))).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal debt = BigDecimal.ZERO, overdue = BigDecimal.ZERO;
        int openReceipts = 0;
        LocalDate today = LocalDate.now();
        if (values) {
            for (GoodsReceipt r : receiptRepository.findOpenDebts(branchId)) {
                debt = debt.add(r.getRemainingAmount());
                openReceipts++;
                if (r.getDueDate() != null && r.getDueDate().isBefore(today)) overdue = overdue.add(r.getRemainingAmount());
            }
        }
        int pending = (int) stocktakeRepository.countByStatusForBranch(StocktakeStatus.PENDING_REVIEW, branchId);
        int recount = (int) stocktakeRepository.countByStatusForBranch(StocktakeStatus.RECOUNT_REQUESTED, branchId);
        int openRecons = role == Role.STAFF ? 0
                : (int) debtReconRepository.findAll().stream().filter(d -> d.getStatus() == Enums.DebtReconStatus.IN_PROGRESS).count();
        // Ngày bán mới nhất: với "tất cả cơ sở" lấy ngày cũ nhất trong các cơ sở để cảnh báo cơ sở nào còn thiếu.
        Optional<LocalDate> latest;
        if (branchId != null) {
            latest = salesRepository.findLatestSalesDate(branchId);
        } else {
            List<LocalDate> perBranch = new ArrayList<>();
            boolean missing = false;
            for (Branch b : branchRepository.findByActiveTrueOrderByCodeAsc()) {
                Optional<LocalDate> d = salesRepository.findLatestSalesDate(b.getId());
                if (d.isPresent()) perBranch.add(d.get()); else missing = true;
            }
            latest = missing || perBranch.isEmpty() ? Optional.empty() : perBranch.stream().min(Comparator.naturalOrder());
        }
        boolean upToDate = latest.isPresent() && !latest.get().isBefore(today.minusDays(1));

        LocalDate from = today.minusDays(13);
        Map<LocalDate, int[]> q = new TreeMap<>();
        Map<LocalDate, BigDecimal> rev = new TreeMap<>();
        Map<String, TopItem> top = new HashMap<>();
        LocalDate from30 = today.minusDays(29);
        for (SalesExportLine l : salesLineRepository.findActiveInPeriod(from30, today, branchId)) {
            LocalDate d = l.getSalesExport().getSalesDate();
            BigDecimal amount = l.getUnitPrice().multiply(BigDecimal.valueOf(l.getQuantity()));
            if (!d.isBefore(from)) {
                q.computeIfAbsent(d, k -> new int[1])[0] += l.getQuantity();
                rev.merge(d, amount, BigDecimal::add);
            }
            Item it = l.getItem();
            top.merge(it.getId(), new TopItem(it.getCode(), it.getName(), it.getUnit(), l.getQuantity(), amount),
                    (a, b) -> new TopItem(a.code(), a.name(), a.unit(), a.quantity() + b.quantity(), a.revenue().add(b.revenue())));
        }
        List<DailyPoint> series = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            series.add(new DailyPoint(d, q.containsKey(d) ? q.get(d)[0] : 0, values ? rev.getOrDefault(d, BigDecimal.ZERO) : null));
        }
        List<TopItem> topItems = top.values().stream().sorted(Comparator.comparingInt(TopItem::quantity).reversed()).limit(6)
                .map(t -> values ? t : new TopItem(t.code(), t.name(), t.unit(), t.quantity(), null)).toList();
        List<ItemDto> lowItems = stocks.stream().filter(s -> "LOW".equals(s.stockStatus()))
                .sorted(Comparator.comparingInt(ItemStock::getCurrentStock)).limit(8)
                .map(s -> catalogService.toDto(s.getItem(), List.of(s), s.getBranch().getId(), values)).toList();
        return new DashboardDto(itemCount, low, out, over, values ? value : null, values ? debt : null, values ? overdue : null,
                openReceipts, pending, recount, openRecons, latest.orElse(null), upToDate, series, topItems, lowItems);
    }
}
