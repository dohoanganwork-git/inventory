package vn.songdem.inventory.web;

import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import vn.songdem.inventory.domain.Role;
import vn.songdem.inventory.report.ItemFilter;
import vn.songdem.inventory.report.ReportExporter;
import vn.songdem.inventory.report.ReportService;
import vn.songdem.inventory.report.ReportTable;
import vn.songdem.inventory.security.CurrentUser;
import vn.songdem.inventory.service.*;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MiscController {
    private final FileStorageService fileStorageService;
    private final NotificationService notificationService;
    private final ReportService reportService;
    private final ReportExporter reportExporter;
    private final TemplateService templateService;
    private final DashboardService dashboardService;
    private final CurrentUser currentUser;

    @GetMapping("/files/{id}")
    public ResponseEntity<byte[]> file(@PathVariable String id, @RequestParam(defaultValue = "false") boolean inline) {
        var f = fileStorageService.load(id);
        String name = f.file().getOriginalName();
        if (name != null && name.toLowerCase(java.util.Locale.ROOT).endsWith(".csv")) {
            // Thêm BOM để Excel mở đúng tiếng Việt (áp dụng cả cho file đã lưu trước đây)
            return Downloads.file(name, "text/csv; charset=UTF-8", vn.songdem.inventory.util.CsvEncoding.forExcel(f.data()), inline);
        }
        return Downloads.file(name, f.file().getContentType(), f.data(), inline);
    }

    @GetMapping("/templates/{type}")
    public ResponseEntity<byte[]> template(@PathVariable String type) {
        var t = templateService.build(type);
        return Downloads.file(t.fileName(), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", t.data(), false);
    }

    @GetMapping("/dashboard")
    public DashboardService.DashboardDto dashboard(@RequestParam(required = false) String branchId) {
        return dashboardService.get(currentUser.role(), currentUser.scope(branchId));
    }

    // ----- Thông báo -----
    @GetMapping("/notifications")
    public Map<String, Object> notifications(@RequestParam(defaultValue = "30") int limit) {
        String uid = currentUser.principal().id();
        return Map.of("items", notificationService.list(uid, Math.min(limit, 100)), "unread", notificationService.unread(uid));
    }

    @GetMapping("/notifications/unread-count")
    public Map<String, Long> unread() {
        return Map.of("unread", notificationService.unread(currentUser.principal().id()));
    }

    @PostMapping("/notifications/{id}/read")
    public void read(@PathVariable String id) {
        notificationService.markRead(currentUser.principal().id(), id);
    }

    @PostMapping("/notifications/read-all")
    public void readAll() {
        notificationService.markAllRead(currentUser.principal().id());
    }

    // ----- Báo cáo -----
    @GetMapping("/reports")
    @PreAuthorize("hasAnyRole('MANAGER','ACCOUNTANT')") // Nhân viên không xem báo cáo
    public List<Map<String, String>> reportTypes() {
        boolean values = currentUser.canSeeValues();
        List<Map<String, String>> out = new ArrayList<>();
        ReportService.TYPES.forEach((k, v) -> {
            if (values || !k.equals("cong-no")) out.add(Map.of("key", k, "title", v));
        });
        return out;
    }

    @GetMapping("/reports/{type}")
    @PreAuthorize("hasAnyRole('MANAGER','ACCOUNTANT')") // Nhân viên không xem báo cáo
    public ReportTable report(@PathVariable String type,
                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                              @RequestParam(required = false) String branchId,
                              @RequestParam(required = false) String categoryId,
                              @RequestParam(required = false) String supplierId,
                              @RequestParam(required = false) List<String> itemIds) {
        return reportService.build(type, from, to, currentUser.role(), currentUser.scope(branchId),
                ItemFilter.of(categoryId, supplierId, itemIds));
    }

    @GetMapping("/reports/{type}/export")
    @PreAuthorize("hasAnyRole('MANAGER','ACCOUNTANT')") // Nhân viên không xem báo cáo
    public ResponseEntity<byte[]> export(@PathVariable String type, @RequestParam(defaultValue = "xlsx") String format,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                         @RequestParam(required = false) String branchId,
                                         @RequestParam(required = false) String categoryId,
                                         @RequestParam(required = false) String supplierId,
                                         @RequestParam(required = false) List<String> itemIds) {
        return exportTable(reportService.build(type, from, to, currentUser.role(), currentUser.scope(branchId),
                ItemFilter.of(categoryId, supplierId, itemIds)), type, format);
    }

    private ResponseEntity<byte[]> exportTable(ReportTable t, String type, String format) {
        String stamp = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        if ("pdf".equalsIgnoreCase(format)) {
            return Downloads.file("bao-cao-" + type + "-" + stamp + ".pdf", "application/pdf", reportExporter.toPdf(t), false);
        }
        return Downloads.file("bao-cao-" + type + "-" + stamp + ".xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", reportExporter.toExcel(t), false);
    }

    // ----- UC_27, UC_28: Kế toán so sánh giữa hai cơ sở; Quản lý chỉ xem bán chạy / tỉ lệ khách mua của cơ sở mình -----
    @GetMapping("/compare/{type}")
    @PreAuthorize("hasAnyRole('MANAGER','ACCOUNTANT')")
    public ReportTable compare(@PathVariable String type, @RequestParam(defaultValue = "WEEK") String period,
                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                               @RequestParam(required = false) String categoryId,
                               @RequestParam(required = false) String supplierId,
                               @RequestParam(required = false) List<String> itemIds,
                               @RequestParam(required = false) String branchId) {
        return reportService.compare(type, period, date, ItemFilter.of(categoryId, supplierId, itemIds), branchId, ownBranch());
    }

    /** Quản lý: chỉ cơ sở của mình (bỏ qua cơ sở gửi lên). Kế toán: null = cả hai cơ sở. */
    private String ownBranch() {
        return currentUser.role() == Role.MANAGER ? currentUser.branchId() : null;
    }

    @GetMapping("/compare/{type}/export")
    @PreAuthorize("hasAnyRole('MANAGER','ACCOUNTANT')")
    public ResponseEntity<byte[]> exportCompare(@PathVariable String type, @RequestParam(defaultValue = "xlsx") String format,
                                                @RequestParam(defaultValue = "WEEK") String period,
                                                @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                                @RequestParam(required = false) String categoryId,
                                                @RequestParam(required = false) String supplierId,
                                                @RequestParam(required = false) List<String> itemIds,
                                                @RequestParam(required = false) String branchId) {
        return exportTable(reportService.compare(type, period, date, ItemFilter.of(categoryId, supplierId, itemIds), branchId, ownBranch()), type, format);
    }
}
