package vn.songdem.inventory.service;

import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import vn.songdem.inventory.domain.*;
import vn.songdem.inventory.domain.Enums.*;
import vn.songdem.inventory.dto.CommonDtos.*;
import vn.songdem.inventory.dto.StockDtos.*;
import vn.songdem.inventory.repository.*;
import vn.songdem.inventory.util.TabularFile;
import vn.songdem.inventory.util.TextUtil;
import vn.songdem.inventory.web.ApiException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * UC_11, UC_12, UC_13 – Nhập file doanh số POS theo từng dòng hóa đơn và phiếu xuất bán của từng cơ sở.
 * Mỗi dòng file: mã hóa đơn, ngày bán, mã hàng trên POS, số lượng, đơn giá. Mỗi hóa đơn là một lượt khách.
 */
@Service
@RequiredArgsConstructor
public class SalesService {
    private final SalesExportRepository salesRepository;
    private final SalesExportLineRepository lineRepository;
    private final ItemRepository itemRepository;
    private final StocktakeRepository stocktakeRepository;
    private final InventoryService inventoryService;
    private final FileStorageService fileStorageService;
    private final AuditService auditService;
    private final NotificationService notificationService;

    /** Một dòng hóa đơn đã đọc từ file (đã gộp nếu cùng hóa đơn và mã hàng). */
    public record InvoiceLine(int rowNumber, String invoiceCode, String posCode, String fileName, int quantity, BigDecimal unitPrice) {}

    /** Kết quả đọc file: ngày bán (nếu xác định được) và các dòng hóa đơn. */
    public record ParsedSales(LocalDate salesDate, List<InvoiceLine> lines) {}

    static String fmt(LocalDate d) {
        return String.format("%02d/%02d/%d", d.getDayOfMonth(), d.getMonthValue(), d.getYear());
    }

    // ---------- Đọc file POS ----------

    public ParsedSales parse(String filename, byte[] data, List<String> errors) {
        TabularFile tf = TabularFile.read(filename, data);
        LinkedHashMap<String, String[]> spec = new LinkedHashMap<>();
        spec.put("invoice", new String[]{"Mã hóa đơn", "Mã HĐ", "Số hóa đơn", "Mã đơn hàng", "Mã đơn", "Hóa đơn", "Invoice"});
        spec.put("date", new String[]{"Ngày bán", "Ngày", "Ngày hóa đơn", "Thời gian", "Ngày tạo", "Date"});
        spec.put("code", new String[]{"Mã hàng POS", "Mã POS", "Mã hàng", "Mã SKU", "SKU", "Mã sản phẩm"});
        spec.put("qty", new String[]{"Số lượng", "SL", "Số lượng bán", "Quantity", "Qty"});
        spec.put("price", new String[]{"Đơn giá", "Giá bán", "Giá", "Đơn giá bán", "Price"});
        Map<String, String> cols = tf.requireColumns(spec);
        String nameCol = tf.findColumn("Tên hàng", "Tên sản phẩm", "Tên", "Sản phẩm", "Name");
        String priceCol = cols.get("price");
        String amountCol = tf.findColumn("Thành tiền", "Doanh thu", "Tiền hàng", "Amount");

        Map<String, InvoiceLine> merged = new LinkedHashMap<>();
        TreeSet<LocalDate> dates = new TreeSet<>();
        for (TabularFile.Row row : tf.rows()) {
            String inv = row.get(cols.get("invoice"));
            String code = row.get(cols.get("code"));
            String qtyRaw = row.get(cols.get("qty"));
            String dateRaw = row.get(cols.get("date"));
            if (TextUtil.isBlank(inv) && TextUtil.isBlank(code) && TextUtil.isBlank(qtyRaw)) continue;
            String at = "Dòng " + row.rowNumber() + ": ";
            if (TextUtil.isBlank(inv)) { errors.add(at + "thiếu mã hóa đơn"); continue; }
            if (TextUtil.isBlank(code)) { errors.add(at + "thiếu mã hàng"); continue; }
            if (TextUtil.isBlank(dateRaw)) { errors.add(at + "thiếu ngày bán"); continue; }
            try {
                dates.add(TabularFile.parseDate(dateRaw));
            } catch (IllegalArgumentException e) {
                errors.add(at + "ngày bán \"" + dateRaw + "\" không hợp lệ (dùng dạng dd/MM/yyyy)");
                continue;
            }
            Integer qty;
            try { qty = TextUtil.parseInt(qtyRaw); } catch (NumberFormatException e) { qty = null; }
            if (qty == null || qty <= 0) { errors.add(at + "số lượng \"" + (qtyRaw == null ? "" : qtyRaw) + "\" không hợp lệ (phải lớn hơn 0)"); continue; }
            BigDecimal price = null;
            try {
                if (priceCol != null) price = TextUtil.parseDecimal(row.get(priceCol));
                if (price == null && amountCol != null) {
                    BigDecimal amount = TextUtil.parseDecimal(row.get(amountCol));
                    if (amount != null) price = amount.divide(BigDecimal.valueOf(qty), 2, RoundingMode.HALF_UP);
                }
            } catch (NumberFormatException e) {
                errors.add(at + "đơn giá không hợp lệ");
                continue;
            }
            String key = inv.trim().toUpperCase(Locale.ROOT) + "|" + code.trim().toLowerCase(Locale.ROOT);
            InvoiceLine prev = merged.get(key);
            String name = nameCol == null ? null : row.get(nameCol);
            merged.put(key, prev == null
                    ? new InvoiceLine(row.rowNumber(), inv.trim(), code.trim(), name, qty, price)
                    : new InvoiceLine(prev.rowNumber(), prev.invoiceCode(), prev.posCode(), prev.fileName(), prev.quantity() + qty,
                        prev.unitPrice() != null ? prev.unitPrice() : price));
        }
        if (dates.size() > 1) {
            errors.add(0, "File chứa doanh số của nhiều ngày (" + String.join(", ", dates.stream().map(SalesService::fmt).toList())
                    + "). Mỗi file chỉ được chứa doanh số của một ngày.");
        }
        if (merged.isEmpty() && errors.isEmpty()) errors.add("File không có dòng doanh số nào");
        return new ParsedSales(dates.size() == 1 ? dates.first() : null, new ArrayList<>(merged.values()));
    }

    private void validateDate(Branch branch, LocalDate date) {
        if (date == null) throw ApiException.badRequest("Không xác định được ngày bán trong file");
        if (date.isAfter(LocalDate.now())) throw ApiException.badRequest("Ngày bán " + fmt(date) + " sau ngày hôm nay");
        if (salesRepository.existsByBranchIdAndSalesDateAndStatus(branch.getId(), date, DocStatus.ACTIVE)) {
            throw ApiException.conflict("DATE_IMPORTED", "Doanh số ngày " + fmt(date) + " của " + branch.getName()
                    + " đã được nhập. Hệ thống từ chối để tránh trừ tồn kho hai lần.");
        }
        stocktakeRepository.findLatestCompletedDate(branch.getId()).ifPresent(d -> {
            if (date.isBefore(d)) {
                throw ApiException.conflict("DATE_RECONCILED", "Ngày " + fmt(date) + " thuộc kỳ đã kiểm kê và đối soát hoàn tất ("
                        + fmt(d) + ") tại " + branch.getName() + ", không thể nhập thêm doanh số.");
            }
        });
    }

    private static Branch requireBranch(User actor) {
        if (actor.getBranch() == null) throw ApiException.forbidden("Chỉ Quản lý của cơ sở được nhập doanh số POS");
        return actor.getBranch();
    }

    /** Bước 2–3: kiểm tra và hiển thị bản xem trước (gộp theo mặt hàng). */
    @Transactional(readOnly = true)
    public SalesPreview preview(MultipartFile file, User actor) {
        Branch branch = requireBranch(actor);
        fileStorageService.validate(file, FileStorageService.DATA_EXT, "File doanh số");
        List<String> errors = new ArrayList<>();
        ParsedSales parsed = parse(file.getOriginalFilename(), FileStorageService.bytes(file), errors);
        if (parsed.salesDate() != null) {
            try {
                validateDate(branch, parsed.salesDate());
            } catch (ApiException e) {
                errors.add(0, e.getMessage());
            }
        }
        return buildPreview(branch, parsed, file.getOriginalFilename(), errors);
    }

    private record Resolved(Item item, List<InvoiceLine> lines) {}

    private SalesPreview buildPreview(Branch branch, ParsedSales parsed, String fileName, List<String> errors) {
        Map<String, Resolved> byItem = new LinkedHashMap<>();
        Map<String, String> unknown = new LinkedHashMap<>();
        Set<String> invoices = new HashSet<>();
        for (InvoiceLine l : parsed.lines()) {
            invoices.add(l.invoiceCode().toUpperCase(Locale.ROOT));
            Optional<Item> oi = itemRepository.findByPosCodeIgnoreCase(l.posCode());
            if (oi.isEmpty()) oi = itemRepository.findByCodeIgnoreCase(l.posCode());
            if (oi.isEmpty()) {
                unknown.putIfAbsent(l.posCode(), l.fileName());
                continue;
            }
            byItem.computeIfAbsent(oi.get().getId(), k -> new Resolved(null, new ArrayList<>()));
            Resolved r = byItem.get(oi.get().getId());
            if (r.item() == null) byItem.put(oi.get().getId(), r = new Resolved(oi.get(), r.lines()));
            r.lines().add(l);
        }
        if (!unknown.isEmpty()) {
            errors.add(0, "Có " + unknown.size() + " mã hàng không thuộc danh mục: " + String.join(", ", unknown.entrySet().stream()
                    .map(e -> e.getKey() + (e.getValue() == null ? "" : " (" + e.getValue() + ")")).toList())
                    + ". Vui lòng bổ sung danh mục hoặc sửa file rồi tải lại.");
        }
        if (!invoices.isEmpty()) {
            List<String> dup = lineRepository.findExistingInvoiceCodes(branch.getId(),
                    parsed.lines().stream().map(InvoiceLine::invoiceCode).distinct().toList());
            if (!dup.isEmpty()) {
                errors.add(0, "Có " + dup.size() + " mã hóa đơn đã được nhập trước đó tại " + branch.getName() + ": "
                        + String.join(", ", dup.stream().limit(10).toList()) + (dup.size() > 10 ? "…" : ""));
            }
        }
        List<SalesPreviewRow> rows = new ArrayList<>();
        int totalQty = 0, overItems = 0, lowItems = 0;
        BigDecimal total = BigDecimal.ZERO;
        for (Resolved r : byItem.values()) {
            Item it = r.item();
            int qty = r.lines().stream().mapToInt(InvoiceLine::quantity).sum();
            int inv = (int) r.lines().stream().map(l -> l.invoiceCode().toUpperCase(Locale.ROOT)).distinct().count();
            BigDecimal amount = r.lines().stream().map(l -> (l.unitPrice() != null ? l.unitPrice() : it.getSalePrice())
                    .multiply(BigDecimal.valueOf(l.quantity()))).reduce(BigDecimal.ZERO, BigDecimal::add);
            int stock = inventoryService.stockFor(branch, it).getCurrentStock();
            int min = inventoryService.stockFor(branch, it).getMinStock();
            int after = Math.max(0, stock - qty);
            int over = Math.max(0, qty - stock);
            if (over > 0) overItems++;
            if (after <= min) lowItems++;
            totalQty += qty;
            total = total.add(amount);
            rows.add(new SalesPreviewRow(r.lines().get(0).rowNumber(), it.getPosCode(), r.lines().get(0).fileName(), it.getId(),
                    it.getCode(), it.getName(), it.getUnit(), qty, inv, amount, stock, after, over, after <= min));
        }
        for (var e : unknown.entrySet()) {
            int qty = parsed.lines().stream().filter(l -> l.posCode().equals(e.getKey())).mapToInt(InvoiceLine::quantity).sum();
            rows.add(new SalesPreviewRow(0, e.getKey(), e.getValue(), null, null, null, null, qty, 0, BigDecimal.ZERO, 0, 0, 0, false));
        }
        return new SalesPreview(parsed.salesDate(), fileName, RefDto.of(branch), rows, errors, invoices.size(), parsed.lines().size(),
                totalQty, total, overItems, lowItems, errors.isEmpty() && !byItem.isEmpty());
    }

    /** Bước 4–7: xác nhận nhập, lưu file gốc, ghi nhận từng dòng hóa đơn, trừ tồn kho của cơ sở. */
    @Transactional
    public SalesDto importSales(MultipartFile file, User actor) {
        fileStorageService.validate(file, FileStorageService.DATA_EXT, "File doanh số");
        return importSales(requireBranch(actor), file.getOriginalFilename(), file.getContentType(), FileStorageService.bytes(file), actor);
    }

    @Transactional
    public SalesDto importSales(Branch branch, String fileName, String contentType, byte[] data, User actor) {
        List<String> errors = new ArrayList<>();
        ParsedSales parsed = parse(fileName, data, errors);
        if (parsed.salesDate() != null && errors.isEmpty()) validateDate(branch, parsed.salesDate());
        SalesPreview pv = buildPreview(branch, parsed, fileName, errors);
        if (!pv.canImport()) {
            throw ApiException.badRequest(pv.errors().isEmpty() ? "File không có dữ liệu hợp lệ" : pv.errors().get(0), pv.errors());
        }
        LocalDate date = parsed.salesDate();
        StoredFile stored = fileStorageService.storeBytes(fileName, contentType, data, "POS", actor);
        SalesExport s = new SalesExport();
        s.setCode(CodeGenerator.next("PX", date, salesRepository::countByCodeStartingWith));
        s.setBranch(branch);
        s.setSalesDate(date);
        s.setOriginalFile(stored);
        s.setImportedBy(actor);
        salesRepository.save(s);

        // Gom dòng theo mặt hàng: trừ tồn một lần cho mỗi mặt hàng rồi phân bổ lượng đã trừ cho từng dòng hóa đơn
        Map<Item, List<InvoiceLine>> byItem = new LinkedHashMap<>();
        Map<String, Item> cache = new HashMap<>();
        for (InvoiceLine l : parsed.lines()) {
            Item it = cache.computeIfAbsent(l.posCode().toLowerCase(Locale.ROOT), k -> itemRepository.findByPosCodeIgnoreCase(l.posCode())
                    .or(() -> itemRepository.findByCodeIgnoreCase(l.posCode())).orElseThrow());
            byItem.computeIfAbsent(it, k -> new ArrayList<>()).add(l);
        }
        var batch = inventoryService.batch();
        int no = 1, totalQty = 0, totalOver = 0;
        BigDecimal total = BigDecimal.ZERO;
        List<String> overList = new ArrayList<>();
        Set<String> invoices = new HashSet<>();
        for (var e : byItem.entrySet()) {
            Item it = e.getKey();
            ItemStock stock = inventoryService.stockFor(branch, it);
            int itemQty = e.getValue().stream().mapToInt(InvoiceLine::quantity).sum();
            int before = stock.getCurrentStock();
            int remaining = -inventoryService.change(batch, stock, -itemQty, MovementType.SALE, date, "SALES", s.getId(), s.getCode(),
                    "Xuất bán theo doanh số POS", actor, true);
            int running = before;
            for (InvoiceLine l : e.getValue()) {
                SalesExportLine line = new SalesExportLine();
                line.setSalesExport(s);
                line.setItem(it);
                line.setInvoiceCode(l.invoiceCode());
                line.setLineNo(no++);
                line.setQuantity(l.quantity());
                line.setUnitPrice(l.unitPrice() != null ? l.unitPrice() : it.getSalePrice());
                int deducted = Math.min(remaining, l.quantity());
                remaining -= deducted;
                line.setStockBefore(running);
                running -= deducted;
                line.setStockAfter(running);
                line.setDeductedQuantity(deducted);
                line.setOverQuantity(l.quantity() - deducted);
                s.getLines().add(line);
                totalQty += l.quantity();
                totalOver += line.getOverQuantity();
                total = total.add(line.getUnitPrice().multiply(BigDecimal.valueOf(l.quantity())));
                invoices.add(l.invoiceCode().toUpperCase(Locale.ROOT));
            }
            int over = itemQty - Math.min(itemQty, before);
            if (over > 0) overList.add(it.getName() + ": bán " + itemQty + ", tồn " + before + " (vượt " + over + ")");
        }
        s.setInvoiceCount(invoices.size());
        s.setTotalQuantity(totalQty);
        s.setTotalAmount(total);
        s.setOverQuantity(totalOver);
        inventoryService.finish(batch, "nhập doanh số POS ngày " + fmt(date));
        if (!overList.isEmpty()) {
            notificationService.notifyBranchRoles(branch, EnumSet.of(Role.MANAGER), NotificationType.OVER_SOLD,
                    "Bán vượt tồn kho ngày " + fmt(date) + " tại " + branch.getCode() + " (" + overList.size() + " mặt hàng)",
                    String.join("; ", overList) + ". Tồn kho đã được đặt về 0, vui lòng kiểm tra.", "/phieu-xuat/" + s.getId());
        }
        auditService.log("SALES", s.getId(), s.getCode(), "IMPORT", null,
                "File: " + fileName + " · " + invoices.size() + " hóa đơn", actor);
        return toDto(s, true);
    }

    // ---------- Truy vấn (UC_13) ----------

    @Transactional(readOnly = true)
    public List<SalesDto> list(LocalDate from, LocalDate to, String status, String itemId, String branchId) {
        Specification<SalesExport> spec = (root, query, cb) -> {
            List<Predicate> ps = new ArrayList<>();
            if (branchId != null) ps.add(cb.equal(root.get("branch").get("id"), branchId));
            if (from != null) ps.add(cb.greaterThanOrEqualTo(root.get("salesDate"), from));
            if (to != null) ps.add(cb.lessThanOrEqualTo(root.get("salesDate"), to));
            if (status != null && !status.isBlank()) ps.add(cb.equal(root.get("status"), DocStatus.valueOf(status)));
            if (itemId != null && !itemId.isBlank()) {
                var sub = query.subquery(String.class);
                var l = sub.from(SalesExportLine.class);
                sub.select(l.get("salesExport").get("id")).where(cb.equal(l.get("item").get("id"), itemId));
                ps.add(root.get("id").in(sub));
            }
            return cb.and(ps.toArray(new Predicate[0]));
        };
        return salesRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "salesDate", "importedAt")).stream()
                .map(s -> toDto(s, false)).toList();
    }

    @Transactional(readOnly = true)
    public SalesDto get(String id, String scopeBranchId) {
        SalesExport s = find(id);
        checkScope(s, scopeBranchId);
        return toDto(s, true);
    }

    private SalesExport find(String id) {
        return salesRepository.findById(id).orElseThrow(() -> ApiException.notFound("Không tìm thấy phiếu xuất"));
    }

    private static void checkScope(SalesExport s, String scopeBranchId) {
        if (scopeBranchId != null && !s.getBranch().getId().equals(scopeBranchId)) {
            throw ApiException.notFound("Không tìm thấy phiếu xuất tại cơ sở của bạn");
        }
    }

    private SalesDto toDto(SalesExport s, boolean detail) {
        List<SalesLineDto> lines = null;
        List<SalesItemDto> items = null;
        List<AuditDto> history = null;
        if (detail) {
            lines = s.getLines().stream().map(l -> new SalesLineDto(l.getId(), l.getInvoiceCode(), RefDto.of(l.getItem()), l.getItem().getUnit(),
                    l.getQuantity(), l.getDeductedQuantity(), l.getUnitPrice(),
                    l.getUnitPrice().multiply(BigDecimal.valueOf(l.getQuantity())), l.getStockBefore(), l.getStockAfter(),
                    l.getOverQuantity())).toList();
            Map<String, List<SalesExportLine>> byItem = new LinkedHashMap<>();
            s.getLines().forEach(l -> byItem.computeIfAbsent(l.getItem().getId(), k -> new ArrayList<>()).add(l));
            items = byItem.values().stream().map(ls -> {
                Item it = ls.get(0).getItem();
                int qty = ls.stream().mapToInt(SalesExportLine::getQuantity).sum();
                int inv = (int) ls.stream().map(SalesExportLine::getInvoiceCode).filter(Objects::nonNull).distinct().count();
                BigDecimal amount = ls.stream().map(l -> l.getUnitPrice().multiply(BigDecimal.valueOf(l.getQuantity())))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                return new SalesItemDto(RefDto.of(it), it.getUnit(), qty, inv, amount, ls.get(0).getStockBefore(),
                        ls.get(ls.size() - 1).getStockAfter(), ls.stream().mapToInt(SalesExportLine::getOverQuantity).sum());
            }).sorted(Comparator.comparingInt(SalesItemDto::quantity).reversed()).toList();
            history = auditService.history(List.of(s.getId()));
        }
        return new SalesDto(s.getId(), s.getCode(), RefDto.of(s.getBranch()), s.getSalesDate(), s.getInvoiceCount(), s.getTotalQuantity(),
                s.getTotalAmount(), s.getOverQuantity(), s.getStatus().name(), s.getLines().size(), s.getCancelReason(),
                UserRef.of(s.getImportedBy()), UserRef.of(s.getCancelledBy()), s.getImportedAt(), FileDto.of(s.getOriginalFile()),
                items, lines, history);
    }

    // ---------- Chỉnh sửa / hủy (UC_12) ----------

    private void ensureOwn(SalesExport s, User actor) {
        checkScope(s, actor.getBranch() == null ? null : actor.getBranch().getId());
        if (s.getStatus() == DocStatus.CANCELLED) throw ApiException.badRequest("Phiếu xuất đã bị hủy");
    }

    /** Sửa số lượng của các dòng hóa đơn (0 = bỏ dòng); tồn kho được hoàn lại rồi trừ lại theo số mới. */
    @Transactional
    public SalesDto update(String id, SalesUpdateRequest req, User actor) {
        SalesExport s = find(id);
        ensureOwn(s, actor);
        Map<String, Integer> newQty = new HashMap<>();
        req.lines().forEach(l -> newQty.put(l.lineId(), l.quantity()));
        var batch = inventoryService.batch();
        StringBuilder detail = new StringBuilder();
        int totalQty = 0, totalOver = 0;
        BigDecimal total = BigDecimal.ZERO;
        for (SalesExportLine l : s.getLines()) {
            Integer q = newQty.get(l.getId());
            if (q != null && q != l.getQuantity()) {
                ItemStock stock = inventoryService.stockFor(s.getBranch(), l.getItem());
                if (l.getDeductedQuantity() > 0) {
                    inventoryService.change(batch, stock, l.getDeductedQuantity(), MovementType.SALE_EDIT, s.getSalesDate(),
                            "SALES", s.getId(), s.getCode(), "Sửa phiếu xuất (hoàn lại): " + req.reason(), actor, true);
                }
                int before = stock.getCurrentStock();
                int applied = q == 0 ? 0 : inventoryService.change(batch, stock, -q, MovementType.SALE_EDIT, s.getSalesDate(),
                        "SALES", s.getId(), s.getCode(), "Sửa phiếu xuất (trừ lại): " + req.reason(), actor, true);
                detail.append("HĐ ").append(l.getInvoiceCode()).append(" – ").append(l.getItem().getName()).append(": ")
                        .append(l.getQuantity()).append(" → ").append(q).append("; ");
                l.setQuantity(q);
                l.setDeductedQuantity(-applied);
                l.setStockBefore(before);
                l.setStockAfter(stock.getCurrentStock());
                l.setOverQuantity(q + applied);
            }
            totalQty += l.getQuantity();
            totalOver += l.getOverQuantity();
            total = total.add(l.getUnitPrice().multiply(BigDecimal.valueOf(l.getQuantity())));
        }
        if (detail.isEmpty()) throw ApiException.badRequest("Không có thay đổi nào");
        s.setTotalQuantity(totalQty);
        s.setTotalAmount(total);
        s.setOverQuantity(totalOver);
        s.setInvoiceCount((int) s.getLines().stream().filter(l -> l.getQuantity() > 0).map(SalesExportLine::getInvoiceCode)
                .filter(Objects::nonNull).distinct().count());
        auditService.log("SALES", s.getId(), s.getCode(), "UPDATE", req.reason().trim(), detail.toString(), actor);
        inventoryService.finish(batch, "sửa phiếu xuất " + s.getCode());
        return toDto(s, true);
    }

    @Transactional
    public SalesDto cancel(String id, String reason, User actor) {
        if (TextUtil.isBlank(reason)) throw ApiException.badRequest("Vui lòng nhập lý do hủy phiếu");
        SalesExport s = find(id);
        ensureOwn(s, actor);
        var batch = inventoryService.batch();
        Map<Item, Integer> back = new LinkedHashMap<>();
        s.getLines().forEach(l -> { if (l.getDeductedQuantity() > 0) back.merge(l.getItem(), l.getDeductedQuantity(), Integer::sum); });
        back.forEach((item, q) -> inventoryService.change(batch, inventoryService.stockFor(s.getBranch(), item), q, MovementType.SALE_CANCEL,
                s.getSalesDate(), "SALES", s.getId(), s.getCode(), "Hủy phiếu xuất: " + reason, actor, false));
        s.setStatus(DocStatus.CANCELLED);
        s.setCancelledBy(actor);
        s.setCancelReason(reason.trim());
        auditService.log("SALES", s.getId(), s.getCode(), "CANCEL", reason.trim(), null, actor);
        inventoryService.finish(batch, "hủy phiếu xuất " + s.getCode());
        return toDto(s, true);
    }
}
