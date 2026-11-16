package vn.songdem.inventory.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UuidGenerator;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** Hợp đồng cũ của nhà cung cấp, được lưu lại khi gia hạn bằng hợp đồng mới. */
@Entity
@Table(name = "lich_su_hop_dong", indexes = @Index(columnList = "supplier_id"))
@Getter @Setter @NoArgsConstructor
public class SupplierContract {
    @Id @GeneratedValue @UuidGenerator
    @Column(length = 36)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "supplier_id", nullable = false)
    private Supplier supplier;

    @Column(name = "contract_no", length = 50)
    private String contractNo;

    @Column(name = "contract_start")
    private LocalDate contractStart;

    @Column(name = "contract_end")
    private LocalDate contractEnd;

    @Column(name = "contract_note", columnDefinition = "TEXT")
    private String contractNote;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "contract_file_id")
    private StoredFile contractFile;

    /** Số hợp đồng mới thay thế hợp đồng này. */
    @Column(name = "replaced_by_no", length = 50)
    private String replacedByNo;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "archived_by")
    private User archivedBy;

    @CreationTimestamp
    @Column(name = "archived_at", updatable = false)
    private LocalDateTime archivedAt;
}
