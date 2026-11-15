package vn.songdem.inventory.security;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import vn.songdem.inventory.domain.Branch;
import vn.songdem.inventory.domain.Role;
import vn.songdem.inventory.domain.User;
import vn.songdem.inventory.repository.UserRepository;
import vn.songdem.inventory.web.ApiException;

/**
 * Truy xuất người dùng đang đăng nhập và phạm vi cơ sở.
 * Quản lý, Nhân viên chỉ làm việc với dữ liệu cơ sở của mình; Kế toán (không gắn cơ sở) xem mọi cơ sở.
 */
@Component
@RequiredArgsConstructor
public class CurrentUser {
    private final UserRepository userRepository;

    public AppUserPrincipal principal() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AppUserPrincipal p)) {
            throw ApiException.unauthorized("UNAUTHORIZED", "Phiên đăng nhập đã hết hạn, vui lòng đăng nhập lại");
        }
        return p;
    }

    /** Người dùng kèm cơ sở (đã nạp sẵn để dùng ngoài giao dịch). */
    public User get() {
        return userRepository.findWithBranch(principal().id())
                .orElseThrow(() -> ApiException.unauthorized("UNAUTHORIZED", "Không tìm thấy tài khoản"));
    }

    public Role role() {
        return principal().role();
    }

    /** Nhân viên không được xem số liệu giá trị và công nợ. */
    public boolean canSeeValues() {
        return role() != Role.STAFF;
    }

    /** Cơ sở của người dùng; null với Kế toán. */
    public String branchId() {
        return principal().branchId();
    }

    /** Cơ sở làm việc bắt buộc cho các nghiệp vụ kho (Quản lý, Nhân viên). */
    public Branch requireBranch(User u) {
        if (u.getBranch() == null) {
            throw ApiException.forbidden("Tài khoản chưa được gán cơ sở làm việc. Vui lòng liên hệ Quản lý.");
        }
        return u.getBranch();
    }

    /**
     * Phạm vi dữ liệu được xem: Quản lý, Nhân viên luôn bị giới hạn ở cơ sở của mình;
     * Kế toán dùng cơ sở được chọn (null = tất cả).
     */
    public String scope(String requestedBranchId) {
        String own = branchId();
        if (own != null) return own;
        return requestedBranchId == null || requestedBranchId.isBlank() ? null : requestedBranchId;
    }

    /** Chặn truy cập dữ liệu của cơ sở khác (trả về "không tìm thấy" để không lộ dữ liệu). */
    public void checkBranch(Branch b, String what) {
        String own = branchId();
        if (own != null && b != null && !own.equals(b.getId())) {
            throw ApiException.notFound("Không tìm thấy " + what + " tại cơ sở của bạn");
        }
    }
}
