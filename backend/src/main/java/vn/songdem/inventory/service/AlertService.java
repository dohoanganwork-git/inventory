package vn.songdem.inventory.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.songdem.inventory.domain.ItemStock;
import vn.songdem.inventory.domain.SalesExport;
import vn.songdem.inventory.domain.SalesExportLine;
import vn.songdem.inventory.dto.CatalogDtos.ItemDto;
import vn.songdem.inventory.dto.CommonDtos.RefDto;
import vn.songdem.inventory.repository.ItemStockRepository;
import vn.songdem.inventory.repository.SalesExportLineRepository;

import java.time.LocalDate;
import java.util.*;

/** UC_25 – Xem cảnh báo tồn thấp, tồn vượt mức và bán vượt tồn (theo cơ sở). */
@Service
@RequiredArgsConstructor
public class AlertService {
    private final ItemStockRepository stockRepository;
    private final SalesExportLineRepository salesLineRepository;
    private final CatalogService catalogService;

    public record OverSoldDto(String salesId, String salesCode, RefDto branch, LocalDate salesDate, RefDto item, String unit,
                              int quantity, int stockBefore, int overQuantity) {}

    /** Mỗi dòng cảnh báo là một mặt hàng tại một cơ sở (ItemDto.stocks chứa đúng cơ sở đó). */
    public record AlertsDto(List<ItemDto> lowStock, List<ItemDto> overStock, List<OverSoldDto> overSold,
                            int outOfStock) {}

    @Transactional(readOnly = true)
    public AlertsDto alerts(boolean withValues, String branchId) {
        List<ItemStock> all = stockRepository.findAllWithRefs(branchId).stream().filter(s -> s.getItem().isActive()).toList();
        List<ItemDto> low = all.stream().filter(s -> "LOW".equals(s.stockStatus()))
                .sorted(Comparator.comparingDouble(s -> s.getMinStock() == 0 ? s.getCurrentStock() : (double) s.getCurrentStock() / s.getMinStock()))
                .map(s -> toDto(s, withValues)).toList();
        List<ItemDto> over = all.stream().filter(s -> "OVER".equals(s.stockStatus())).map(s -> toDto(s, withValues)).toList();

        // Gộp các dòng hóa đơn bán vượt tồn theo phiếu xuất + mặt hàng.
        Map<String, OverSoldDto> overSold = new LinkedHashMap<>();
        for (SalesExportLine l : salesLineRepository.findOverSoldSince(LocalDate.now().minusDays(30), branchId)) {
            SalesExport s = l.getSalesExport();
            String key = s.getId() + "|" + l.getItem().getId();
            OverSoldDto cur = overSold.get(key);
            if (cur == null) {
                overSold.put(key, new OverSoldDto(s.getId(), s.getCode(), RefDto.of(s.getBranch()), s.getSalesDate(), RefDto.of(l.getItem()),
                        l.getItem().getUnit(), l.getQuantity(), l.getStockBefore(), l.getOverQuantity()));
            } else {
                overSold.put(key, new OverSoldDto(cur.salesId(), cur.salesCode(), cur.branch(), cur.salesDate(), cur.item(), cur.unit(),
                        cur.quantity() + l.getQuantity(), Math.max(cur.stockBefore(), l.getStockBefore()),
                        cur.overQuantity() + l.getOverQuantity()));
            }
        }
        int outOfStock = (int) all.stream().filter(s -> s.getCurrentStock() == 0).count();
        return new AlertsDto(low, over, new ArrayList<>(overSold.values()), outOfStock);
    }

    private ItemDto toDto(ItemStock s, boolean withValues) {
        return catalogService.toDto(s.getItem(), List.of(s), s.getBranch().getId(), withValues);
    }
}
