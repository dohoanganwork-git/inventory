package vn.songdem.inventory.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.songdem.inventory.domain.ItemStock;
import vn.songdem.inventory.dto.CatalogDtos.ItemDto;
import vn.songdem.inventory.repository.ItemStockRepository;

import java.util.*;

/** UC_25 – Xem cảnh báo tồn thấp và tồn vượt mức (theo cơ sở). */
@Service
@RequiredArgsConstructor
public class AlertService {
    private final ItemStockRepository stockRepository;
    private final CatalogService catalogService;

    /** Mỗi dòng cảnh báo là một mặt hàng tại một cơ sở (ItemDto.stocks chứa đúng cơ sở đó). */
    public record AlertsDto(List<ItemDto> lowStock, List<ItemDto> overStock, int outOfStock) {}

    @Transactional(readOnly = true)
    public AlertsDto alerts(boolean withValues, String branchId) {
        List<ItemStock> all = stockRepository.findAllWithRefs(branchId).stream().filter(s -> s.getItem().isActive()).toList();
        List<ItemDto> low = all.stream().filter(s -> "LOW".equals(s.stockStatus()))
                .sorted(Comparator.comparingDouble(s -> s.getMinStock() == 0 ? s.getCurrentStock() : (double) s.getCurrentStock() / s.getMinStock()))
                .map(s -> toDto(s, withValues)).toList();
        List<ItemDto> over = all.stream().filter(s -> "OVER".equals(s.stockStatus())).map(s -> toDto(s, withValues)).toList();
        int outOfStock = (int) all.stream().filter(s -> s.getCurrentStock() == 0).count();
        return new AlertsDto(low, over, outOfStock);
    }

    private ItemDto toDto(ItemStock s, boolean withValues) {
        return catalogService.toDto(s.getItem(), List.of(s), s.getBranch().getId(), withValues);
    }
}
