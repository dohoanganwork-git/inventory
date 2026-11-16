package vn.songdem.inventory.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import vn.songdem.inventory.dto.CommonDtos.FileDto;
import vn.songdem.inventory.dto.CommonDtos.RefDto;
import vn.songdem.inventory.dto.CommonDtos.UserRef;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public final class CatalogDtos {
    private CatalogDtos() {}

    public record CategoryRequest(
            @NotBlank(message = "Vui lòng nhập mã loại hàng") @Size(max = 30, message = "Mã tối đa 30 ký tự") String code,
            @NotBlank(message = "Vui lòng nhập tên loại hàng") @Size(max = 100, message = "Tên tối đa 100 ký tự") String name,
            @Size(max = 500, message = "Mô tả tối đa 500 ký tự") String description) {}

    public record CategoryDto(String id, String code, String name, String description, boolean active,
                              long itemCount, LocalDateTime createdAt) {}

    public record SupplierRequest(
            @NotBlank(message = "Vui lòng nhập mã nhà cung cấp") @Size(max = 30, message = "Mã tối đa 30 ký tự") String code,
            @NotBlank(message = "Vui lòng nhập tên nhà cung cấp") @Size(max = 150) String name,
            @Size(max = 100) String contactName,
            @Pattern(regexp = "^$|^(\\+84|0)[0-9]{9,10}$", message = "Số điện thoại không đúng định dạng") String phone,
            @Email(message = "Email không đúng định dạng") String email,
            @Size(max = 255) String address,
            @Size(max = 20) String taxCode,
            @Size(max = 100) String paymentMethod,
            @Size(max = 150) String bankAccount,
            @Size(max = 50) String contractNo,
            LocalDate contractStart,
            LocalDate contractEnd,
            String contractNote) {}

    public record SupplierDto(String id, String code, String name, String contactName, String phone, String email,
                              String address, String taxCode, String paymentMethod, String bankAccount,
                              String contractNo, LocalDate contractStart, LocalDate contractEnd, String contractNote,
                              String contractStatus, FileDto contractFile, boolean active, long itemCount,
                              BigDecimal openDebt, LocalDateTime createdAt) {}

    /** Gia hạn hợp đồng: tạo hợp đồng mới thay thế hợp đồng hiện tại (hợp đồng cũ được lưu vào lịch sử). */
    public record ContractRenewRequest(
            @NotBlank(message = "Vui lòng nhập số hợp đồng mới") @Size(max = 50, message = "Số hợp đồng tối đa 50 ký tự") String contractNo,
            @NotNull(message = "Vui lòng chọn ngày bắt đầu") LocalDate contractStart,
            @NotNull(message = "Vui lòng chọn ngày kết thúc") LocalDate contractEnd,
            String contractNote) {}

    public record ContractHistoryDto(String id, String contractNo, LocalDate contractStart, LocalDate contractEnd, String contractNote,
                                     FileDto contractFile, String replacedByNo, UserRef archivedBy, LocalDateTime archivedAt) {}

    /** Mốc cảnh báo của mặt hàng tại một cơ sở (khai báo khi thêm mặt hàng – UC_07). */
    public record BranchThreshold(@NotBlank String branchId,
                                  @NotNull(message = "Vui lòng nhập mốc cảnh báo") @Min(value = 0, message = "Mốc cảnh báo không được nhỏ hơn 0") Integer minStock,
                                  @Min(value = 0, message = "Mức tồn tối đa không được nhỏ hơn 0") Integer maxStock) {}

    public record ItemRequest(
            @NotBlank(message = "Vui lòng nhập mã hàng") @Size(max = 30, message = "Mã hàng tối đa 30 ký tự") String code,
            @NotBlank(message = "Vui lòng nhập mã trên POS") @Size(max = 50, message = "Mã POS tối đa 50 ký tự") String posCode,
            @NotBlank(message = "Vui lòng nhập tên mặt hàng") @Size(max = 150) String name,
            @NotBlank(message = "Vui lòng nhập đơn vị tính") @Size(max = 20) String unit,
            @NotBlank(message = "Vui lòng chọn loại hàng") String categoryId,
            String supplierId,
            /** Mốc mặc định (dùng cho cơ sở không khai báo riêng; khi sửa: mốc của cơ sở người sửa). */
            @Min(value = 0, message = "Mốc cảnh báo không được nhỏ hơn 0") Integer minStock,
            @Min(value = 0, message = "Mức tồn tối đa không được nhỏ hơn 0") Integer maxStock,
            @DecimalMin(value = "0", message = "Giá bán không được âm") BigDecimal salePrice,
            List<@Valid BranchThreshold> thresholds) {}

    /** Tồn kho của mặt hàng tại một cơ sở. */
    public record BranchStockDto(String branchId, String branchCode, String branchName, int currentStock, int minStock,
                                 Integer maxStock, String stockStatus, BigDecimal stockValue) {}

    /**
     * Mặt hàng kèm tồn kho theo phạm vi xem: một cơ sở (các trường tồn là của cơ sở đó)
     * hoặc mọi cơ sở (các trường tồn là tổng; chi tiết từng cơ sở ở "stocks").
     */
    public record ItemDto(String id, String code, String posCode, String name, String unit,
                          RefDto category, RefDto supplier, int minStock, Integer maxStock, int currentStock,
                          BigDecimal lastCost, BigDecimal salePrice, BigDecimal stockValue, String stockStatus,
                          boolean active, LocalDateTime createdAt, List<BranchStockDto> stocks) {}

    public record ThresholdRequest(
            @NotNull(message = "Vui lòng nhập mốc cảnh báo") @Min(value = 0, message = "Mốc cảnh báo không được nhỏ hơn 0") Integer minStock,
            @Min(value = 0, message = "Mức tồn tối đa không được nhỏ hơn 0") Integer maxStock) {}

    public record BranchDto(String id, String code, String name, String address, boolean active) {
        public static BranchDto of(vn.songdem.inventory.domain.Branch b) {
            return b == null ? null : new BranchDto(b.getId(), b.getCode(), b.getName(), b.getAddress(), b.isActive());
        }
    }

    public record MovementDto(String id, String branchCode, String type, int quantityChange, int stockBefore, int stockAfter,
                              LocalDate movementDate, String refType, String refId, String refCode, String note,
                              String createdBy, LocalDateTime createdAt) {}
}
