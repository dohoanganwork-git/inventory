package vn.songdem.inventory.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import vn.songdem.inventory.domain.Enums;
import vn.songdem.inventory.domain.Notification;

import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, String> {
    /** Bỏ qua thông báo "bán vượt tồn" cũ (chức năng đã bỏ). */
    List<Notification> findByUserIdAndTypeNotOrderByCreatedAtDesc(String userId, Enums.NotificationType type, Pageable pageable);
    long countByUserIdAndReadFalseAndTypeNot(String userId, Enums.NotificationType type);

    @Modifying
    @Query("update Notification n set n.read = true where n.user.id = :userId and n.read = false")
    int markAllRead(String userId);
}
