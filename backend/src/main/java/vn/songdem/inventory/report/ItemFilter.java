package vn.songdem.inventory.report;

import vn.songdem.inventory.domain.Item;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Bộ lọc mặt hàng của báo cáo: theo loại hàng, nhà cung cấp chính và danh sách mặt hàng.
 * Các điều kiện kết hợp với nhau (và); điều kiện để trống = không lọc.
 */
public record ItemFilter(String categoryId, String supplierId, Set<String> itemIds) {
    public static final ItemFilter NONE = new ItemFilter(null, null, Set.of());

    public static ItemFilter of(String categoryId, String supplierId, Collection<String> itemIds) {
        Set<String> ids = new LinkedHashSet<>();
        if (itemIds != null) {
            for (String s : itemIds) {
                if (s == null) continue;
                // Hỗ trợ cả dạng "a,b,c" trong một tham số
                Arrays.stream(s.split(",")).map(String::trim).filter(x -> !x.isEmpty()).forEach(ids::add);
            }
        }
        return new ItemFilter(blank(categoryId) ? null : categoryId.trim(), blank(supplierId) ? null : supplierId.trim(), ids);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    public boolean isEmpty() {
        return categoryId == null && supplierId == null && itemIds.isEmpty();
    }

    public boolean matches(Item i) {
        if (categoryId != null && (i.getCategory() == null || !categoryId.equals(i.getCategory().getId()))) return false;
        if (supplierId != null && (i.getSupplier() == null || !supplierId.equals(i.getSupplier().getId()))) return false;
        return itemIds.isEmpty() || itemIds.contains(i.getId());
    }
}
