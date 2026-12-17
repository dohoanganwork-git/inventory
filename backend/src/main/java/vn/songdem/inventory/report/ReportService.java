package vn.songdem.inventory.report;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.songdem.inventory.domain.*;
import vn.songdem.inventory.domain.Enums.MovementType;
import vn.songdem.inventory.report.ReportTable.Column;
import vn.songdem.inventory.repository.*;
import vn.songdem.inventory.service.StocktakeService;
import vn.songdem.inventory.web.ApiException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** UC_26 – Báo cáo thống kê: tồn kho, nhập–xuất–tồn, tiêu thụ, công nợ, kiểm kê. */
@Service
@RequiredArgsConstructor
public class ReportService {
    private final ItemRepository itemRepository;
    private final CategoryRepository categoryRepository;
    private final SupplierRepository supplierRepository;
    private final ItemStockRepository stockRepository;
    private final BranchRepository branchRepository;
    private final SalesExportRepository salesRepository;
    private final StockMovementRepository movementRepository;
    private final SalesExportLineRepository salesLineRepository;
    private final GoodsReceiptRepository receiptRepository;
    private final PaymentRepository paymentRepository;
    private final StocktakeRepository stocktakeRepository;

    private static final DateTimeFormatter DF = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public static final Map<String, String> TYPES = new LinkedHashMap<>();
    static {
        TYPES.put("ton-kho", "Báo cáo giá trị tồn kho");
        TYPES.put("nhap-xuat-ton", "Báo cáo nhập – xuất – tồn");
        TYPES.put("tieu-thu", "Báo cáo tiêu thụ sản phẩm");
        TYPES.put("cong-no", "Báo cáo công nợ nhà cung cấp");
        TYPES.put("kiem-ke", "Báo cáo kiểm kê và tỉ lệ chính xác kho");
    }

    public static final Map<String, String> COMPARE_TYPES = new LinkedHashMap<>();
    static {
        COMPARE_TYPES.put("so-sanh-ban-chay", "So sánh mặt hàng bán chạy giữa hai cơ sở");
        COMPARE_TYPES.put("ti-le-khach-mua", "Tỉ lệ khách mua mặt hàng");
    }

    private String period(LocalDate from, LocalDate to, String branchId) {
        return "Từ ngày " + from.format(DF) + " đến ngày " + to.format(DF) + " · " + scopeLabel(branchId);
    }

    private String scopeLabel(String branchId) {
        if (branchId == null) return "Tất cả cơ sở";
        return branchRepository.findById(branchId).map(Branch::getName).orElse("Cơ sở");
    }

    /**
     * UC_26 – Báo cáo theo phạm vi cơ sở.
     * @param branchId cơ sở cần xem; null = tất cả cơ sở (chỉ Kế toán).
     */
    @Transactional(readOnly = true)
    public ReportTable build(String type, LocalDate from, LocalDate to, Role role, String branchId) {
        return build(type, from, to, role, branchId, ItemFilter.NONE);
    }

    /**
     * @param filter lọc theo loại hàng, nhà cung cấp, mặt hàng: áp dụng cho tồn kho, nhập – xuất – tồn, tiêu thụ;
     *               báo cáo công nợ chỉ dùng điều kiện nhà cung cấp; báo cáo kiểm kê không lọc.
     */
    @Transactional(readOnly = true)
    public ReportTable build(String type, LocalDate from, LocalDate to, Role role, String branchId, ItemFilter filter) {
        ItemFilter f0 = filter == null ? ItemFilter.NONE : filter;
        boolean values = role != Role.STAFF;
        LocalDate t = to == null ? LocalDate.now() : to;
        LocalDate f = from == null ? t.withDayOfMonth(1) : from;
        if (t.isBefore(f)) throw ApiException.badRequest("Ngày kết thúc phải sau ngày bắt đầu");
        ReportTable table = switch (type) {
            case "ton-kho" -> inventory(values, branchId, f0);
            case "nhap-xuat-ton" -> movement(f, t, values, branchId, f0);
            case "tieu-thu" -> consumption(f, t, values, branchId, f0);
            case "cong-no" -> {
                if (!values) throw ApiException.forbidden("Báo cáo công nợ chỉ dành cho Quản lý và Kế toán");
                yield debts(f, t, branchId, f0.supplierId());
            }
            case "kiem-ke" -> stocktakes(f, t, branchId);
            default -> throw ApiException.notFound("Không có loại báo cáo này");
        };
        ItemFilter shown = switch (type) {
            case "cong-no" -> new ItemFilter(null, f0.supplierId(), Set.of());
            case "kiem-ke" -> ItemFilter.NONE;
            default -> f0;
        };
        return withFilterLabel(table, shown);
    }

    private static Map<String, Object> row() {
        return new LinkedHashMap<>();
    }

    /** Ghi điều kiện lọc vào dòng mô tả của báo cáo (hiển thị trên màn hình và trong file Excel/PDF). */
    private ReportTable withFilterLabel(ReportTable t, ItemFilter f) {
        if (f.isEmpty()) return t;
        List<String> parts = new ArrayList<>();
        if (f.categoryId() != null) {
            parts.add("Loại hàng: " + categoryRepository.findById(f.categoryId()).map(Category::getName).orElse("?"));
        }
        if (f.supplierId() != null) {
            parts.add("Nhà cung cấp: " + supplierRepository.findById(f.supplierId()).map(Supplier::getName).orElse("?"));
        }
        if (!f.itemIds().isEmpty()) {
            List<String> names = itemRepository.findAllById(f.itemIds()).stream().map(Item::getCode).sorted().toList();
            parts.add("Mặt hàng: " + (names.size() <= 4 ? String.join(", ", names) : names.size() + " mặt hàng đã chọn"));
        }
        Map<String, Object> extra = new LinkedHashMap<>(t.extra());
        extra.put("filterLabel", String.join(" · ", parts));
        return new ReportTable(t.key(), t.title(), t.subtitle() + " · Lọc: " + String.join(" · ", parts), t.columns(), t.rows(), t.totals(), extra);
    }

    private static String statusLabel(String s) {
        return switch (s) {
            case "LOW" -> "Tồn thấp";
            case "OVER" -> "Vượt mức";
            default -> "Bình thường";
        };
    }

    // 1. Giá trị tồn kho tại thời điểm hiện tại
    private ReportTable inventory(boolean values, String branchId, ItemFilter filter) {
        List<Column> cols = new ArrayList<>();
        if (branchId == null) cols.add(new Column("branch", "Cơ sở", "text"));
        cols.addAll(List.of(
                new Column("code", "Mã hàng", "text"), new Column("name", "Tên mặt hàng", "text"),
                new Column("category", "Loại hàng", "text"), new Column("unit", "ĐVT", "text"),
                new Column("stock", "Tồn kho", "int"), new Column("minStock", "Mốc cảnh báo", "int"),
                new Column("status", "Trạng thái", "text")));
        if (values) {
            cols.add(new Column("cost", "Giá vốn gần nhất", "money"));
            cols.add(new Column("value", "Giá trị tồn", "money"));
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        int totalQty = 0;
        BigDecimal totalValue = BigDecimal.ZERO;
        Map<String, BigDecimal> byCatValue = new LinkedHashMap<>();
        Map<String, Integer> byCatQty = new LinkedHashMap<>();
        Set<String> itemIds = new HashSet<>();
        for (ItemStock st : stockRepository.findAllWithRefs(branchId)) {
            Item i = st.getItem();
            if (!filter.matches(i)) continue;
            if (!i.isActive() && st.getCurrentStock() == 0) continue;
            itemIds.add(i.getId());
            BigDecimal cost = i.getLastCost() == null ? BigDecimal.ZERO : i.getLastCost();
            BigDecimal value = cost.multiply(BigDecimal.valueOf(st.getCurrentStock()));
            var r = row();
            if (branchId == null) r.put("branch", st.getBranch().getName());
            r.put("code", i.getCode());
            r.put("name", i.getName());
            r.put("category", i.getCategory().getName());
            r.put("unit", i.getUnit());
            r.put("stock", st.getCurrentStock());
            r.put("minStock", st.getMinStock());
            r.put("status", statusLabel(st.stockStatus()));
            if (values) {
                r.put("cost", cost);
                r.put("value", value);
            }
            rows.add(r);
            totalQty += st.getCurrentStock();
            totalValue = totalValue.add(value);
            byCatValue.merge(i.getCategory().getName(), value, BigDecimal::add);
            byCatQty.merge(i.getCategory().getName(), st.getCurrentStock(), Integer::sum);
        }
        Map<String, Object> totals = row();
        totals.put("name", "Tổng cộng (" + itemIds.size() + " mặt hàng)");
        totals.put("stock", totalQty);
        if (values) totals.put("value", totalValue);
        List<Map<String, Object>> cat = new ArrayList<>();
        byCatQty.forEach((k, v) -> {
            var m = row();
            m.put("category", k);
            m.put("quantity", v);
            if (values) m.put("value", byCatValue.get(k));
            cat.add(m);
        });
        return new ReportTable("ton-kho", TYPES.get("ton-kho"), "Tại thời điểm " + LocalDate.now().format(DF) + " · " + scopeLabel(branchId), cols, rows, totals,
                Map.of("byCategory", cat));
    }

    // 2. Nhập – xuất – tồn theo kỳ
    private ReportTable movement(LocalDate from, LocalDate to, boolean values, String branchId, ItemFilter filter) {
        List<Column> cols = new ArrayList<>(List.of(
                new Column("code", "Mã hàng", "text"), new Column("name", "Tên mặt hàng", "text"), new Column("unit", "ĐVT", "text"),
                new Column("opening", "Tồn đầu kỳ", "int"), new Column("in", "Nhập trong kỳ", "int"),
                new Column("out", "Xuất bán", "int"), new Column("adjust", "Điều chỉnh / hỏng hủy", "int"),
                new Column("closing", "Tồn cuối kỳ", "int")));
        if (values) cols.add(new Column("closingValue", "Giá trị tồn cuối", "money"));
        Map<String, int[]> agg = new HashMap<>(); // [afterTo, in, out, adjust]
        for (StockMovement m : movementRepository.findFromDate(from, branchId)) {
            int[] a = agg.computeIfAbsent(m.getItem().getId(), k -> new int[4]);
            int q = m.getQuantityChange();
            if (m.getMovementDate().isAfter(to)) { a[0] += q; continue; }
            MovementType ty = m.getType();
            switch (ty) {
                case RECEIPT, RECEIPT_EDIT, RECEIPT_CANCEL -> a[1] += q;
                case SALE, SALE_EDIT, SALE_CANCEL -> a[2] -= q;
                case ADJUSTMENT, DAMAGE -> a[3] += q;
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        int tOpen = 0, tIn = 0, tOut = 0, tAdj = 0, tClose = 0;
        BigDecimal tValue = BigDecimal.ZERO;
        Map<String, Integer> current = currentStock(branchId);
        for (Item i : itemRepository.findAllWithRefs()) {
            if (!filter.matches(i)) continue;
            int[] a = agg.getOrDefault(i.getId(), new int[4]);
            int closing = current.getOrDefault(i.getId(), 0) - a[0];
            int opening = closing - a[1] + a[2] - a[3];
            if (!i.isActive() && opening == 0 && closing == 0 && a[1] == 0 && a[2] == 0) continue;
            BigDecimal cost = i.getLastCost() == null ? BigDecimal.ZERO : i.getLastCost();
            var r = row();
            r.put("code", i.getCode());
            r.put("name", i.getName());
            r.put("unit", i.getUnit());
            r.put("opening", opening);
            r.put("in", a[1]);
            r.put("out", a[2]);
            r.put("adjust", a[3]);
            r.put("closing", closing);
            if (values) {
                BigDecimal v = cost.multiply(BigDecimal.valueOf(closing));
                r.put("closingValue", v);
                tValue = tValue.add(v);
            }
            rows.add(r);
            tOpen += opening; tIn += a[1]; tOut += a[2]; tAdj += a[3]; tClose += closing;
        }
        Map<String, Object> totals = row();
        totals.put("name", "Tổng cộng");
        totals.put("opening", tOpen);
        totals.put("in", tIn);
        totals.put("out", tOut);
        totals.put("adjust", tAdj);
        totals.put("closing", tClose);
        if (values) totals.put("closingValue", tValue);
        return new ReportTable("nhap-xuat-ton", TYPES.get("nhap-xuat-ton"), period(from, to, branchId) + " · Tồn cuối = Tồn đầu + Nhập − Xuất + Điều chỉnh",
                cols, rows, totals, Map.of());
    }

    // 3. Tiêu thụ theo doanh số POS
    private ReportTable consumption(LocalDate from, LocalDate to, boolean values, String branchId, ItemFilter filter) {
        List<Column> cols = new ArrayList<>(List.of(
                new Column("rank", "Hạng", "int"), new Column("code", "Mã hàng", "text"), new Column("name", "Tên mặt hàng", "text"),
                new Column("category", "Loại hàng", "text"), new Column("unit", "ĐVT", "text"),
                new Column("quantity", "Số lượng bán", "int"), new Column("share", "Tỉ trọng SL", "percent"),
                new Column("days", "Số ngày có bán", "int")));
        if (values) {
            cols.add(new Column("revenue", "Doanh thu", "money"));
            cols.add(new Column("avgPrice", "Giá bán bình quân", "money"));
        }
        record Agg(Item item, int[] qty, BigDecimal[] revenue, Set<LocalDate> days) {}
        Map<String, Agg> map = new LinkedHashMap<>();
        Map<LocalDate, int[]> dailyQty = new TreeMap<>();
        Map<LocalDate, BigDecimal> dailyRev = new TreeMap<>();
        Map<String, Integer> byCat = new LinkedHashMap<>();
        Map<String, BigDecimal> byCatRev = new LinkedHashMap<>();
        for (SalesExportLine l : salesLineRepository.findActiveInPeriod(from, to, branchId)) {
            if (!filter.matches(l.getItem())) continue;
            Agg a = map.computeIfAbsent(l.getItem().getId(), k -> new Agg(l.getItem(), new int[1], new BigDecimal[]{BigDecimal.ZERO}, new HashSet<>()));
            BigDecimal rev = l.getUnitPrice().multiply(BigDecimal.valueOf(l.getQuantity()));
            a.qty()[0] += l.getQuantity();
            a.revenue()[0] = a.revenue()[0].add(rev);
            a.days().add(l.getSalesExport().getSalesDate());
            LocalDate d = l.getSalesExport().getSalesDate();
            dailyQty.computeIfAbsent(d, k -> new int[1])[0] += l.getQuantity();
            dailyRev.merge(d, rev, BigDecimal::add);
            byCat.merge(l.getItem().getCategory().getName(), l.getQuantity(), Integer::sum);
            byCatRev.merge(l.getItem().getCategory().getName(), rev, BigDecimal::add);
        }
        int totalQty = map.values().stream().mapToInt(a -> a.qty()[0]).sum();
        BigDecimal totalRev = map.values().stream().map(a -> a.revenue()[0]).reduce(BigDecimal.ZERO, BigDecimal::add);
        List<Agg> sorted = new ArrayList<>(map.values());
        sorted.sort((x, y) -> Integer.compare(y.qty()[0], x.qty()[0]));
        List<Map<String, Object>> rows = new ArrayList<>();
        int rank = 1;
        for (Agg a : sorted) {
            var r = row();
            r.put("rank", rank++);
            r.put("code", a.item().getCode());
            r.put("name", a.item().getName());
            r.put("category", a.item().getCategory().getName());
            r.put("unit", a.item().getUnit());
            r.put("quantity", a.qty()[0]);
            r.put("share", totalQty == 0 ? 0 : Math.round(1000.0 * a.qty()[0] / totalQty) / 10.0);
            r.put("days", a.days().size());
            if (values) {
                r.put("revenue", a.revenue()[0]);
                r.put("avgPrice", a.qty()[0] == 0 ? BigDecimal.ZERO : a.revenue()[0].divide(BigDecimal.valueOf(a.qty()[0]), 0, RoundingMode.HALF_UP));
            }
            rows.add(r);
        }
        // Mặt hàng không bán được trong kỳ (giúp Ban lãnh đạo nhận diện hàng khó bán)
        List<Map<String, Object>> unsold = new ArrayList<>();
        Map<String, Integer> current = currentStock(branchId);
        for (Item i : itemRepository.findAllWithRefs()) {
            if (i.isActive() && filter.matches(i) && !map.containsKey(i.getId())) {
                var m = row();
                m.put("code", i.getCode());
                m.put("name", i.getName());
                m.put("stock", current.getOrDefault(i.getId(), 0));
                unsold.add(m);
            }
        }
        Map<String, Object> totals = row();
        totals.put("name", "Tổng cộng (" + rows.size() + " mặt hàng)");
        totals.put("quantity", totalQty);
        totals.put("share", totalQty == 0 ? 0 : 100.0);
        if (values) totals.put("revenue", totalRev);
        List<Map<String, Object>> daily = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            var m = row();
            m.put("date", d.toString());
            m.put("quantity", dailyQty.containsKey(d) ? dailyQty.get(d)[0] : 0);
            if (values) m.put("revenue", dailyRev.getOrDefault(d, BigDecimal.ZERO));
            daily.add(m);
        }
        List<Map<String, Object>> cat = new ArrayList<>();
        byCat.forEach((k, v) -> {
            var m = row();
            m.put("category", k);
            m.put("quantity", v);
            if (values) m.put("revenue", byCatRev.get(k));
            cat.add(m);
        });
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("daily", daily);
        extra.put("byCategory", cat);
        extra.put("unsold", unsold);
        return new ReportTable("tieu-thu", TYPES.get("tieu-thu"), period(from, to, branchId) + " · Theo dữ liệu doanh số POS", cols, rows, totals, extra);
    }

    // 4. Công nợ theo nhà cung cấp
    private ReportTable debts(LocalDate from, LocalDate to, String branchId, String supplierId) {
        List<Column> cols = List.of(
                new Column("code", "Mã NCC", "text"), new Column("name", "Nhà cung cấp", "text"),
                new Column("opening", "Nợ đầu kỳ", "money"), new Column("purchased", "Phát sinh nhập", "money"),
                new Column("paid", "Đã thanh toán", "money"), new Column("closing", "Nợ cuối kỳ", "money"),
                new Column("receipts", "Số phiếu nhập", "int"), new Column("overdue", "Quá hạn hiện tại", "money"));
        record Agg(Supplier s, BigDecimal[] v, int[] n) {}
        Map<String, Agg> map = new LinkedHashMap<>();
        LocalDate today = LocalDate.now();
        for (GoodsReceipt r : receiptRepository.findAllActiveWithSupplier(branchId)) {
            if (r.getReceiptDate().isAfter(to)) continue;
            if (supplierId != null && !supplierId.equals(r.getSupplier().getId())) continue;
            Agg a = map.computeIfAbsent(r.getSupplier().getId(), k -> new Agg(r.getSupplier(),
                    new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO}, new int[1]));
            if (r.getReceiptDate().isBefore(from)) a.v()[0] = a.v()[0].add(r.getTotalAmount());
            else { a.v()[1] = a.v()[1].add(r.getTotalAmount()); a.n()[0]++; }
            if (r.getDueDate() != null && r.getDueDate().isBefore(today) && r.getRemainingAmount().signum() > 0) {
                a.v()[3] = a.v()[3].add(r.getRemainingAmount());
            }
        }
        for (Payment p : paymentRepository.findActiveInPeriod(LocalDate.of(2000, 1, 1), to, branchId)) {
            Agg a = map.get(p.getReceipt().getSupplier().getId());
            if (a == null || p.getReceipt().getReceiptDate().isAfter(to)) continue;
            if (p.getPaidAt().isBefore(from)) a.v()[0] = a.v()[0].subtract(p.getAmount());
            else a.v()[2] = a.v()[2].add(p.getAmount());
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal tOpen = BigDecimal.ZERO, tPur = BigDecimal.ZERO, tPaid = BigDecimal.ZERO, tClose = BigDecimal.ZERO, tOver = BigDecimal.ZERO;
        int tN = 0;
        for (Agg a : map.values()) {
            BigDecimal closing = a.v()[0].add(a.v()[1]).subtract(a.v()[2]);
            var r = row();
            r.put("code", a.s().getCode());
            r.put("name", a.s().getName());
            r.put("opening", a.v()[0]);
            r.put("purchased", a.v()[1]);
            r.put("paid", a.v()[2]);
            r.put("closing", closing);
            r.put("receipts", a.n()[0]);
            r.put("overdue", a.v()[3]);
            rows.add(r);
            tOpen = tOpen.add(a.v()[0]); tPur = tPur.add(a.v()[1]); tPaid = tPaid.add(a.v()[2]);
            tClose = tClose.add(closing); tOver = tOver.add(a.v()[3]); tN += a.n()[0];
        }
        rows.sort((x, y) -> ((BigDecimal) y.get("closing")).compareTo((BigDecimal) x.get("closing")));
        Map<String, Object> totals = row();
        totals.put("name", "Tổng cộng");
        totals.put("opening", tOpen);
        totals.put("purchased", tPur);
        totals.put("paid", tPaid);
        totals.put("closing", tClose);
        totals.put("receipts", tN);
        totals.put("overdue", tOver);
        return new ReportTable("cong-no", TYPES.get("cong-no"), period(from, to, branchId) + " · Nợ cuối = Nợ đầu + Phát sinh − Đã thanh toán",
                cols, rows, totals, Map.of());
    }

    // 5. Kiểm kê và tỉ lệ chính xác kho
    private ReportTable stocktakes(LocalDate from, LocalDate to, String branchId) {
        List<Column> cols = new ArrayList<>();
        if (branchId == null) cols.add(new Column("branch", "Cơ sở", "text"));
        cols.addAll(List.of(
                new Column("code", "Mã đợt", "text"), new Column("date", "Ngày kiểm kê", "date"),
                new Column("status", "Trạng thái", "text"), new Column("total", "Số MH kiểm", "int"),
                new Column("matched", "Số MH khớp", "int"), new Column("variance", "Số MH lệch", "int"),
                new Column("accuracy", "Tỉ lệ chính xác", "percent"), new Column("surplus", "Tổng thừa", "int"),
                new Column("shortage", "Tổng thiếu", "int"), new Column("damaged", "Hỏng/hủy", "int"),
                new Column("rounds", "Số lần kiểm", "int")));
        List<Map<String, Object>> rows = new ArrayList<>();
        int tTotal = 0, tMatched = 0, tVar = 0, tSur = 0, tSho = 0, tDam = 0;
        List<Stocktake> list = new ArrayList<>(stocktakeRepository.findInPeriod(from, to, branchId));
        list.sort(Comparator.comparing(Stocktake::getStocktakeDate));
        for (Stocktake s : list) {
            int surplus = 0, shortage = 0, damaged = 0, variance = 0;
            for (StocktakeLine l : s.getLines()) {
                if (l.getInitialVarianceQty() > 0) surplus += l.getInitialVarianceQty();
                if (l.getInitialVarianceQty() < 0) shortage -= l.getInitialVarianceQty();
                if (l.getInitialVarianceQty() != 0) variance++;
                damaged += l.getDamagedQty();
            }
            var r = row();
            if (branchId == null) r.put("branch", s.getBranch().getName());
            r.put("code", s.getCode());
            r.put("date", s.getStocktakeDate().toString());
            r.put("status", StocktakeService.statusLabel(s.getStatus()));
            r.put("total", s.getTotalLines());
            r.put("matched", s.getMatchedLines());
            r.put("variance", variance);
            r.put("accuracy", s.getTotalLines() == 0 ? 0 : Math.round(1000.0 * s.getMatchedLines() / s.getTotalLines()) / 10.0);
            r.put("surplus", surplus);
            r.put("shortage", shortage);
            r.put("damaged", damaged);
            r.put("rounds", s.getRound());
            rows.add(r);
            tTotal += s.getTotalLines(); tMatched += s.getMatchedLines(); tVar += variance;
            tSur += surplus; tSho += shortage; tDam += damaged;
        }
        Collections.reverse(rows);
        Map<String, Object> totals = row();
        totals.put("code", "Tổng (" + rows.size() + " đợt)");
        totals.put("total", tTotal);
        totals.put("matched", tMatched);
        totals.put("variance", tVar);
        totals.put("accuracy", tTotal == 0 ? 0 : Math.round(1000.0 * tMatched / tTotal) / 10.0);
        totals.put("surplus", tSur);
        totals.put("shortage", tSho);
        totals.put("damaged", tDam);
        return new ReportTable("kiem-ke", TYPES.get("kiem-ke"), period(from, to, branchId) + " · Tỉ lệ chính xác = số mặt hàng khớp ở lần đếm đầu / tổng số mặt hàng kiểm",
                cols, rows, totals, Map.of());
    }

    /** Tồn hiện tại theo mặt hàng trong phạm vi (cộng các cơ sở khi branchId = null). */
    private Map<String, Integer> currentStock(String branchId) {
        Map<String, Integer> m = new HashMap<>();
        for (ItemStock st : stockRepository.findAllWithRefs(branchId)) {
            m.merge(st.getItem().getId(), st.getCurrentStock(), Integer::sum);
        }
        return m;
    }

    // ===================== UC_27, UC_28 – So sánh giữa hai cơ sở =====================

    /** Kỳ so sánh: tuần (thứ Hai – Chủ nhật) hoặc tháng chứa ngày được chọn. */
    public record Period(String type, LocalDate from, LocalDate to, String label) {
        public static Period of(String type, LocalDate anchor) {
            LocalDate a = anchor == null ? LocalDate.now() : anchor;
            if ("MONTH".equalsIgnoreCase(type)) {
                LocalDate f = a.withDayOfMonth(1);
                return new Period("MONTH", f, a.withDayOfMonth(a.lengthOfMonth()),
                        "Tháng " + a.getMonthValue() + "/" + a.getYear());
            }
            LocalDate f = a.minusDays(a.getDayOfWeek().getValue() - 1L);
            LocalDate t = f.plusDays(6);
            int week = a.get(java.time.temporal.IsoFields.WEEK_OF_WEEK_BASED_YEAR);
            return new Period("WEEK", f, t, "Tuần " + week + " (" + f.format(DF) + " – " + t.format(DF) + ")");
        }
    }

    /** Thông tin dữ liệu của từng cơ sở trong kỳ, dùng để cảnh báo kỳ chưa đủ dữ liệu. */
    private Map<String, Object> coverage(Branch b, Period p, int invoices) {
        LocalDate today = LocalDate.now();
        Set<LocalDate> imported = new TreeSet<>(salesRepository.findImportedDates(b.getId(), p.from(), p.to()));
        // Ngày cần có doanh số: từ đầu kỳ đến hôm qua (hôm nay chỉ tính nếu đã nhập).
        LocalDate lastExpected = p.to().isBefore(today) ? p.to() : today.minusDays(1);
        List<String> missing = new ArrayList<>();
        int expected = 0;
        for (LocalDate d = p.from(); !d.isAfter(lastExpected); d = d.plusDays(1)) {
            expected++;
            if (!imported.contains(d)) missing.add(d.format(DF));
        }
        var m = row();
        m.put("id", b.getId());
        m.put("code", b.getCode());
        m.put("name", b.getName());
        m.put("importedDays", imported.size());
        m.put("expectedDays", Math.max(expected, imported.size()));
        m.put("periodDays", (int) (p.to().toEpochDay() - p.from().toEpochDay() + 1));
        m.put("missingDates", missing);
        m.put("invoiceCount", invoices);
        return m;
    }

    private List<String> coverageWarnings(List<Map<String, Object>> cov) {
        List<String> w = new ArrayList<>();
        for (var c : cov) {
            @SuppressWarnings("unchecked") List<String> missing = (List<String>) c.get("missingDates");
            if ((int) c.get("importedDays") == 0) {
                w.add(c.get("name") + " chưa có doanh số POS nào trong kỳ.");
            } else if (!missing.isEmpty()) {
                w.add(c.get("name") + " thiếu doanh số " + missing.size() + " ngày (" + String.join(", ",
                        missing.size() > 6 ? missing.subList(0, 6) : missing) + (missing.size() > 6 ? ", …" : "")
                        + "). Báo cáo chỉ tính " + c.get("importedDays") + " ngày đã nhập.");
            }
        }
        return w;
    }

    private static boolean inCategory(Item i, ItemFilter filter) {
        return filter.matches(i);
    }

    /** Xếp hạng đồng hạng: các mặt hàng cùng số lượng có cùng thứ hạng (1, 1, 3…); số lượng 0 không xếp hạng. */
    private static Map<String, Integer> rank(Map<String, Integer> qty) {
        List<Map.Entry<String, Integer>> list = qty.entrySet().stream().filter(e -> e.getValue() > 0)
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).toList();
        Map<String, Integer> out = new HashMap<>();
        int pos = 0, rank = 0, prev = -1;
        for (var e : list) {
            pos++;
            if (e.getValue() != prev) { rank = pos; prev = e.getValue(); }
            out.put(e.getKey(), rank);
        }
        return out;
    }

    /**
     * @param periodType WEEK | MONTH
     * @param anchor ngày bất kỳ trong kỳ
     * @param branchId chỉ áp dụng cho tỉ lệ khách mua (null = cả hai cơ sở)
     */
    @Transactional(readOnly = true)
    public ReportTable compare(String type, String periodType, LocalDate anchor, String categoryId, String branchId) {
        return compare(type, periodType, anchor, ItemFilter.of(categoryId, null, null), branchId);
    }

    @Transactional(readOnly = true)
    public ReportTable compare(String type, String periodType, LocalDate anchor, ItemFilter filter, String branchId) {
        return compare(type, periodType, anchor, filter, branchId, null);
    }

    /**
     * @param onlyBranchId khác null (Quản lý): chỉ tính cơ sở này cho cả hai báo cáo,
     *                     bỏ qua branchId gửi lên.
     */
    @Transactional(readOnly = true)
    public ReportTable compare(String type, String periodType, LocalDate anchor, ItemFilter filter, String branchId,
                               String onlyBranchId) {
        ItemFilter itemFilter = filter == null ? ItemFilter.NONE : filter;
        Period p = Period.of(periodType, anchor);
        if (p.from().isAfter(LocalDate.now())) throw ApiException.badRequest("Kỳ so sánh chưa bắt đầu");
        List<Branch> branches = branchRepository.findByActiveTrueOrderByCodeAsc();
        if (onlyBranchId != null) {
            branches = branches.stream().filter(b -> b.getId().equals(onlyBranchId)).toList();
            if (branches.isEmpty()) throw ApiException.badRequest("Tài khoản chưa được gắn cơ sở");
        }
        String rateBranchId = onlyBranchId != null ? onlyBranchId : branchId;
        List<Branch> allowed = branches;
        ReportTable t = switch (type) {
            case "so-sanh-ban-chay" -> bestSellers(p, itemFilter, allowed);
            case "ti-le-khach-mua" -> {
                List<Branch> chosen = rateBranchId == null || rateBranchId.isBlank() ? allowed
                        : allowed.stream().filter(b -> b.getId().equals(rateBranchId)).toList();
                if (chosen.isEmpty()) throw ApiException.badRequest("Cơ sở không hợp lệ");
                yield purchaseRate(p, itemFilter, chosen);
            }
            default -> throw ApiException.notFound("Không có loại báo cáo này");
        };
        return withFilterLabel(t, itemFilter);
    }

    private record SalesAgg(Map<String, Map<String, Integer>> qty, Map<String, Map<String, Set<String>>> invoicesByItem,
                            Map<String, Set<String>> invoices, Map<String, Item> items) {}

    private SalesAgg aggregate(Period p, ItemFilter itemFilter) {
        Map<String, Map<String, Integer>> qty = new HashMap<>();
        Map<String, Map<String, Set<String>>> byItem = new HashMap<>();
        Map<String, Set<String>> invoices = new HashMap<>();
        Map<String, Item> items = new HashMap<>();
        for (SalesExportLine l : salesLineRepository.findActiveInPeriod(p.from(), p.to(), null)) {
            String b = l.getSalesExport().getBranch().getId();
            String inv = l.getInvoiceCode() == null ? l.getSalesExport().getId() : l.getInvoiceCode();
            // Tổng số hóa đơn (lượt khách) tính trên mọi mặt hàng, không phụ thuộc bộ lọc mặt hàng.
            invoices.computeIfAbsent(b, k -> new HashSet<>()).add(inv);
            if (!inCategory(l.getItem(), itemFilter)) continue;
            items.put(l.getItem().getId(), l.getItem());
            qty.computeIfAbsent(b, k -> new HashMap<>()).merge(l.getItem().getId(), l.getQuantity(), Integer::sum);
            byItem.computeIfAbsent(b, k -> new HashMap<>()).computeIfAbsent(l.getItem().getId(), k -> new HashSet<>()).add(inv);
        }
        return new SalesAgg(qty, byItem, invoices, items);
    }

    // UC_27
    private ReportTable bestSellers(Period p, ItemFilter itemFilter, List<Branch> branches) {
        SalesAgg agg = aggregate(p, itemFilter);
        List<Map<String, Object>> cov = new ArrayList<>();
        for (Branch b : branches) cov.add(coverage(b, p, agg.invoices().getOrDefault(b.getId(), Set.of()).size()));
        List<Column> cols = new ArrayList<>(List.of(new Column("code", "Mã hàng", "text"), new Column("name", "Tên mặt hàng", "text"),
                new Column("category", "Loại hàng", "text"), new Column("unit", "ĐVT", "text")));
        Map<String, Map<String, Integer>> ranks = new HashMap<>();
        for (Branch b : branches) {
            cols.add(new Column("qty_" + b.getCode(), "SL bán " + b.getName(), "int"));
            cols.add(new Column("rank_" + b.getCode(), "Hạng " + b.getName(), "int"));
            ranks.put(b.getId(), rank(agg.qty().getOrDefault(b.getId(), Map.of())));
        }
        boolean two = branches.size() == 2;
        if (two) cols.add(new Column("diff", "Chênh lệch (" + branches.get(0).getName() + " − " + branches.get(1).getName() + ")", "int"));
        if (branches.size() > 1) cols.add(new Column("total", "Tổng SL", "int"));

        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Integer> totalQty = new LinkedHashMap<>();
        for (Item i : agg.items().values()) {
            var r = row();
            r.put("code", i.getCode());
            r.put("name", i.getName());
            r.put("category", i.getCategory().getName());
            r.put("unit", i.getUnit());
            int total = 0;
            for (Branch b : branches) {
                int q = agg.qty().getOrDefault(b.getId(), Map.of()).getOrDefault(i.getId(), 0);
                r.put("qty_" + b.getCode(), q);
                r.put("rank_" + b.getCode(), ranks.get(b.getId()).get(i.getId()));
                totalQty.merge(b.getCode(), q, Integer::sum);
                total += q;
            }
            if (two) r.put("diff", (int) r.get("qty_" + branches.get(0).getCode()) - (int) r.get("qty_" + branches.get(1).getCode()));
            r.put("total", total);
            rows.add(r);
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> (int) r.get("total")).reversed()
                .thenComparing(r -> (String) r.get("name")));
        Map<String, Object> totals = row();
        totals.put("name", "Tổng cộng (" + rows.size() + " mặt hàng)");
        int grand = 0;
        for (Branch b : branches) {
            totals.put("qty_" + b.getCode(), totalQty.getOrDefault(b.getCode(), 0));
            grand += totalQty.getOrDefault(b.getCode(), 0);
        }
        if (two) totals.put("diff", totalQty.getOrDefault(branches.get(0).getCode(), 0) - totalQty.getOrDefault(branches.get(1).getCode(), 0));
        totals.put("total", grand);

        // Bảng xếp hạng riêng của từng cơ sở
        Map<String, Object> rankings = new LinkedHashMap<>();
        for (Branch b : branches) {
            Map<String, Integer> q = agg.qty().getOrDefault(b.getId(), Map.of());
            Map<String, Integer> rk = ranks.get(b.getId());
            List<Map<String, Object>> list = new ArrayList<>();
            q.entrySet().stream().filter(e -> e.getValue() > 0)
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                            .thenComparing(e -> agg.items().get(e.getKey()).getName()))
                    .forEach(e -> {
                        Item i = agg.items().get(e.getKey());
                        var m = row();
                        m.put("rank", rk.get(e.getKey()));
                        m.put("code", i.getCode());
                        m.put("name", i.getName());
                        m.put("unit", i.getUnit());
                        m.put("quantity", e.getValue());
                        list.add(m);
                    });
            rankings.put(b.getCode(), list);
        }
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("period", Map.of("type", p.type(), "from", p.from().toString(), "to", p.to().toString(), "label", p.label()));
        extra.put("branches", cov);
        extra.put("warnings", coverageWarnings(cov));
        extra.put("rankings", rankings);
        extra.put("noData", rows.isEmpty());
        if (branches.size() == 1) {
            rows.forEach(r -> r.remove("total"));
            totals.remove("total");
        }
        String title = branches.size() == 1 ? "Mặt hàng bán chạy – " + branches.get(0).getName()
                : COMPARE_TYPES.get("so-sanh-ban-chay");
        return new ReportTable("so-sanh-ban-chay", title,
                p.label() + " · Xếp hạng theo số lượng bán từ doanh số POS đã nhập", cols, rows, totals, extra);
    }

    // UC_28
    private ReportTable purchaseRate(Period p, ItemFilter itemFilter, List<Branch> branches) {
        SalesAgg agg = aggregate(p, itemFilter);
        List<Map<String, Object>> cov = new ArrayList<>();
        for (Branch b : branches) cov.add(coverage(b, p, agg.invoices().getOrDefault(b.getId(), Set.of()).size()));
        List<Column> cols = new ArrayList<>(List.of(new Column("code", "Mã hàng", "text"), new Column("name", "Tên mặt hàng", "text"),
                new Column("category", "Loại hàng", "text")));
        for (Branch b : branches) {
            cols.add(new Column("inv_" + b.getCode(), "Số HĐ có mặt hàng – " + b.getName(), "int"));
            cols.add(new Column("rate_" + b.getCode(), "Tỉ lệ khách mua – " + b.getName(), "percent"));
        }
        boolean two = branches.size() == 2;
        if (two) cols.add(new Column("rateDiff", "Chênh lệch tỉ lệ (điểm %)", "percent"));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Item i : itemRepository.findAllWithRefs()) {
            if (!inCategory(i, itemFilter)) continue;
            if (!i.isActive() && !agg.items().containsKey(i.getId())) continue;
            var r = row();
            r.put("code", i.getCode());
            r.put("name", i.getName());
            r.put("category", i.getCategory().getName());
            for (Branch b : branches) {
                int total = agg.invoices().getOrDefault(b.getId(), Set.of()).size();
                int withItem = agg.invoicesByItem().getOrDefault(b.getId(), Map.of()).getOrDefault(i.getId(), Set.of()).size();
                r.put("inv_" + b.getCode(), withItem);
                r.put("rate_" + b.getCode(), total == 0 ? null : Math.round(1000.0 * withItem / total) / 10.0);
            }
            if (two) {
                Object a = r.get("rate_" + branches.get(0).getCode()), c = r.get("rate_" + branches.get(1).getCode());
                r.put("rateDiff", a == null || c == null ? null : Math.round(((double) a - (double) c) * 10) / 10.0);
            }
            rows.add(r);
        }
        String sortKey = "rate_" + branches.get(0).getCode();
        rows.sort(Comparator.comparing((Map<String, Object> r) -> r.get(sortKey) == null ? -1.0 : (double) r.get(sortKey)).reversed()
                .thenComparing(r -> (String) r.get("name")));
        Map<String, Object> totals = row();
        totals.put("name", "Tổng số hóa đơn (lượt khách)");
        for (Branch b : branches) totals.put("inv_" + b.getCode(), agg.invoices().getOrDefault(b.getId(), Set.of()).size());

        List<String> warnings = new ArrayList<>(coverageWarnings(cov));
        for (var c : cov) {
            if ((int) c.get("invoiceCount") == 0 && (int) c.get("importedDays") > 0) {
                warnings.add(c.get("name") + " chưa có hóa đơn nào trong kỳ, không tính tỉ lệ.");
            }
        }
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("period", Map.of("type", p.type(), "from", p.from().toString(), "to", p.to().toString(), "label", p.label()));
        extra.put("branches", cov);
        extra.put("warnings", warnings);
        extra.put("noData", cov.stream().allMatch(c -> (int) c.get("invoiceCount") == 0));
        String rateTitle = COMPARE_TYPES.get("ti-le-khach-mua") + (branches.size() == 1 ? " – " + branches.get(0).getName() : "");
        return new ReportTable("ti-le-khach-mua", rateTitle,
                p.label() + " · Tỉ lệ khách mua = số hóa đơn có mặt hàng ÷ tổng số hóa đơn của cơ sở × 100%", cols, rows, totals, extra);
    }
}
