package vn.songdem.inventory.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.UuidGenerator;

/** Tồn kho và mốc cảnh báo của một mặt hàng tại một cơ sở (TonKhoCoSo). */
@Entity
@Table(name = "ton_kho_co_so", uniqueConstraints = @UniqueConstraint(name = "uk_ton_kho_co_so", columnNames = {"branch_id", "item_id"}))
@Getter @Setter @NoArgsConstructor
public class ItemStock {
    @Id @GeneratedValue @UuidGenerator
    @Column(length = 36)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "branch_id", nullable = false)
    private Branch branch;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "item_id", nullable = false)
    private Item item;

    @Column(name = "current_stock", nullable = false)
    private int currentStock;

    /** Mốc cảnh báo tồn thấp tại cơ sở. */
    @Column(name = "min_stock", nullable = false)
    private int minStock;

    /** Mức tồn tối đa (tùy chọn) – cảnh báo tồn vượt mức. */
    @Column(name = "max_stock")
    private Integer maxStock;

    @Version
    private long version;

    public String stockStatus() {
        if (currentStock <= minStock) return "LOW";
        if (maxStock != null && maxStock > 0 && currentStock > maxStock) return "OVER";
        return "NORMAL";
    }
}
