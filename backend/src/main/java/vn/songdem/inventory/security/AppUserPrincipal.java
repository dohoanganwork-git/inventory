package vn.songdem.inventory.security;

import vn.songdem.inventory.domain.Role;

/** Thông tin người dùng đang đăng nhập; branchId = null với Kế toán (xem mọi cơ sở). */
public record AppUserPrincipal(String id, String username, String fullName, Role role, String branchId) {
}
