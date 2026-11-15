package vn.songdem.inventory.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.UuidGenerator;

/** Cơ sở kinh doanh (ChiNhanh). */
@Entity
@Table(name = "chi_nhanh")
@Getter @Setter @NoArgsConstructor
public class Branch {
    @Id @GeneratedValue @UuidGenerator
    @Column(length = 36)
    private String id;

    @Column(nullable = false, unique = true, length = 30)
    private String code;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(length = 255)
    private String address;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;
}
