package vn.songdem.inventory.config;

import com.itextpdf.io.font.PdfEncodings;
import com.itextpdf.kernel.font.PdfFontFactory;
import com.itextpdf.kernel.pdf.PdfDocument;
import com.itextpdf.kernel.pdf.PdfWriter;
import com.itextpdf.layout.Document;
import com.itextpdf.layout.element.Paragraph;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import vn.songdem.inventory.domain.*;
import vn.songdem.inventory.dto.CatalogDtos.*;
import vn.songdem.inventory.dto.DebtDtos.Allocation;
import vn.songdem.inventory.dto.DebtDtos.PaymentRequest;
import vn.songdem.inventory.dto.StockDtos.ReceiptDto;
import vn.songdem.inventory.dto.StockDtos.ReceiptLineRequest;
import vn.songdem.inventory.dto.StockDtos.ReceiptRequest;
import vn.songdem.inventory.dto.StocktakeDtos.DecisionRequest;
import vn.songdem.inventory.dto.StocktakeDtos.StocktakeDto;
import vn.songdem.inventory.dto.StocktakeDtos.StocktakeLineDto;
import vn.songdem.inventory.dto.DebtDtos.DebtReconDto;
import vn.songdem.inventory.dto.DebtDtos.DebtReconLineDto;
import vn.songdem.inventory.repository.*;
import vn.songdem.inventory.service.*;
import vn.songdem.inventory.util.BytesMultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Tạo dữ liệu mẫu cho hai cơ sở LongWaits Jazz Club khi CSDL còn trống.
 * Dữ liệu được tạo qua các service nghiệp vụ để tồn kho, thẻ kho và công nợ luôn nhất quán.
 * Thông tin liên hệ nhà cung cấp và tên người dùng là dữ liệu giả lập phục vụ demo.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DataSeeder implements CommandLineRunner {
    private final UserRepository userRepository;
    private final BranchRepository branchRepository;
    private final ItemStockRepository stockRepository;
    private final NotificationRepository notificationRepository;
    private final ItemRepository itemRepository;
    private final SupplierRepository supplierRepository;
    private final SalesExportRepository salesRepository;
    private final StocktakeRepository stocktakeRepository;
    private final DebtReconciliationRepository debtReconRepository;
    private final PasswordEncoder passwordEncoder;
    private final CatalogService catalogService;
    private final ReceiptService receiptService;
    private final SalesService salesService;
    private final PaymentService paymentService;
    private final StocktakeService stocktakeService;
    private final DebtReconciliationService reconService;

    /** Bổ sung dữ liệu mẫu vào CSDL đã có đến ngày này (doanh số POS, nhập hàng, thanh toán, kiểm kê). */
    @Value("${app.seed.extend-to:}")
    private String extendTo;

    /** Chỉ dùng khi kiểm thử: coi ngày này là "hôm nay" khi tạo dữ liệu mẫu ban đầu. */
    @Value("${app.seed.base-date:}")
    private String baseDate;

    private LocalDate today() {
        return baseDate == null || baseDate.isBlank() ? LocalDate.now() : LocalDate.parse(baseDate.trim());
    }

    @Value("${app.seed.enabled:true}")
    private boolean enabled;

    public static final String DEMO_PASSWORD = "songdem123";

    private record ItemSeed(String code, String pos, String name, String unit, String cat, String sup,
                            int min, Integer max, int cost, int price, double rate) {}

    /** Danh mục mặt hàng mẫu: mã, mã POS, tên, ĐVT, loại, NCC, mốc, tối đa, giá vốn, giá bán, số bán bình quân/ngày. */
    private static final ItemSeed[] ITEMS = {
                new ItemSeed("TT-PALE", "SKU1001", "Bia Tê Tê Craft Beer Pale Ale 330ml", "Chai", "BIA", "TETE", 24, 150, 45000, 95000, 7),
                new ItemSeed("TT-IPA", "SKU1002", "Bia Tê Tê Craft Beer IPA 330ml", "Chai", "BIA", "TETE", 24, 150, 48000, 105000, 6),
                new ItemSeed("THOM-WIT", "SKU1003", "Bia thủ công Thơm Brewing Witbier 330ml", "Chai", "BIA", "THOM", 24, 150, 42000, 95000, 5),
                new ItemSeed("THOM-LAG", "SKU1004", "Bia thủ công Thơm Brewing Lager 330ml", "Chai", "BIA", "THOM", 24, 150, 40000, 90000, 4),
                new ItemSeed("HNC-TAO", "SKU1005", "Hanoi Cider vị Táo lon 330ml", "Lon", "DOLON", "HNCIDER", 24, 120, 32000, 75000, 5),
                new ItemSeed("HNC-DAO", "SKU1006", "Hanoi Cider vị Đào lon 330ml", "Lon", "DOLON", "HNCIDER", 24, 120, 32000, 75000, 4),
                new ItemSeed("BW-DO", "SKU2001", "Rượu vang đỏ Bewine chai 330ml", "Chai", "RUOU", "BEWINE", 12, 80, 65000, 150000, 3),
                new ItemSeed("BW-TRANG", "SKU2002", "Rượu vang trắng Bewine chai 330ml", "Chai", "RUOU", "BEWINE", 12, 80, 65000, 150000, 2),
                new ItemSeed("RIESLING", "SKU2003", "Rượu vang trắng Riesling 750ml", "Chai", "RUOU", "VANGNK", 6, 30, 320000, 850000, 0.9),
                new ItemSeed("VISTANA", "SKU2004", "Rượu vang đỏ Vistana 750ml", "Chai", "RUOU", "VANGNK", 6, 30, 280000, 750000, 0.8),
                new ItemSeed("JBC-GUNG", "SKU3001", "Trà Junbuncha vị Gừng 330ml", "Chai", "DOCHAI", "JUNBUN", 24, 120, 28000, 65000, 4),
                new ItemSeed("JBC-CHANHLEO", "SKU3002", "Trà Junbuncha vị Chanh leo 330ml", "Chai", "DOCHAI", "JUNBUN", 24, 120, 28000, 65000, 3),
                new ItemSeed("BDB-GINGER", "SKU3003", "Nước có ga Bundaberg Ginger Beer 375ml", "Chai", "DOCHAI", "BUNDA", 24, 120, 30000, 70000, 4),
                new ItemSeed("BDB-PINK", "SKU3004", "Nước có ga Bundaberg Pink Grapefruit 375ml", "Chai", "DOCHAI", "BUNDA", 24, 120, 30000, 70000, 3),
                new ItemSeed("CD-MUSE", "SKU4001", "Đĩa CD The Muse Poetry Jazz", "Đĩa", "MERCH", "LWMERCH", 5, 40, 120000, 250000, 0.6),
                new ItemSeed("CD-STEREO", "SKU4002", "Đĩa CD Stereoscopic", "Đĩa", "MERCH", "LWMERCH", 5, 40, 120000, 250000, 0.4),
                new ItemSeed("CD-CELLO", "SKU4003", "Đĩa CD The Six Cello Suites", "Đĩa", "MERCH", "LWMERCH", 5, 40, 130000, 280000, 0.3),
                new ItemSeed("USB-NANGTHO", "SKU4004", "USB Album Nàng Thơ", "Cái", "MERCH", "LWMERCH", 5, 30, 150000, 300000, 0.5),
                new ItemSeed("TOTE-LW", "SKU4005", "Túi Tote kỉ niệm LongWaits", "Cái", "MERCH", "LWMERCH", 10, 60, 60000, 150000, 1.2)};

    private final Map<String, String> categoryIds = new HashMap<>();
    private final Map<String, String> supplierIds = new HashMap<>();
    private final Map<String, String> itemIds = new LinkedHashMap<>();
    private final Map<String, ItemSeed> seeds = new LinkedHashMap<>();
    private final Random rnd = new Random(2026);

    /** Dữ liệu vận hành của một cơ sở trong kịch bản mẫu. */
    private record Site(Branch branch, User manager, User staff, String invoicePrefix, Map<String, Double> rateFactor,
                        Set<String> neglected, int weekdayGuests, int weekendGuests) {}

    @Override
    public void run(String... args) {
        if (!enabled) return;
        if (userRepository.count() == 0) seed();
        extendIfNeeded();
    }

    private void seed() {
        log.info("Đang tạo dữ liệu mẫu...");
        Branch cs1 = branch("CS1", "Cơ sở 1", "Số 5 phố Nguyễn Quang Bích, phường Hoàn Kiếm, Hà Nội");
        Branch cs2 = branch("CS2", "Cơ sở 2", "Cơ sở giả định – cùng mô hình kinh doanh với Cơ sở 1");
        User manager = user("quanly", "Trần Minh Quân", Role.MANAGER, cs1, "quanly@example.com", "0900000001", true);
        User staff = user("nhanvien", "Lê Thu Hà", Role.STAFF, cs1, "nhanvien@example.com", "0900000002", true);
        User manager2 = user("quanly2", "Ngô Hải Yến", Role.MANAGER, cs2, "quanly2@example.com", "0900000005", true);
        User staff2 = user("nhanvien2", "Đỗ Văn Bình", Role.STAFF, cs2, "nhanvien2@example.com", "0900000004", true);
        User accountant = user("ketoan", "Phạm Ngọc Anh", Role.ACCOUNTANT, null, "ketoan@example.com", "0900000003", true);
        user("nhanvien.cu", "Nguyễn Thị Cúc", Role.STAFF, cs1, null, null, false);

        categories(manager);
        suppliers(manager);
        items(manager, cs2);
        timeline(site1(cs1, manager, staff), site2(cs2, manager2, staff2), accountant);
        log.info("Đã tạo dữ liệu mẫu 2 cơ sở. Tài khoản demo: quanly, nhanvien (Cơ sở 1) / quanly2, nhanvien2 (Cơ sở 2) / ketoan – mật khẩu: {}",
                DEMO_PASSWORD);
    }

    /**
     * Bổ sung dữ liệu cho CSDL đã có (không xóa gì): từ ngày sau ngày doanh số POS mới nhất của mỗi cơ sở đến
     * {@code app.seed.extend-to} – nhập hàng khi chạm mốc, doanh số POS theo hóa đơn, thanh toán và một đợt kiểm kê;
     * sau đó hoàn tất dữ liệu cũ còn dang dở (đợt kiểm kê đang chờ, kỳ đối soát đang mở, công nợ cũ đã quá hạn).
     * Mỗi thao tác lỗi chỉ được bỏ qua và ghi nhật ký, không làm dừng ứng dụng.
     * Chạy một lần: khi doanh số của cả hai cơ sở đã đủ đến ngày đó thì không làm gì.
     */
    private void extendIfNeeded() {
        if (extendTo == null || extendTo.isBlank()) {
            log.info("Bổ sung dữ liệu mẫu: đã tắt (SEED_EXTEND_TO để trống).");
            return;
        }
        LocalDate until = LocalDate.parse(extendTo.trim());
        if (until.isAfter(LocalDate.now())) until = LocalDate.now();
        Optional<Branch> b1 = branchRepository.findByCodeIgnoreCase("CS1"), b2 = branchRepository.findByCodeIgnoreCase("CS2");
        if (b1.isEmpty() || b2.isEmpty()) {
            log.info("Bổ sung dữ liệu mẫu: bỏ qua vì không tìm thấy cơ sở CS1/CS2.");
            return;
        }
        LocalDate last1 = salesRepository.findLatestSalesDate(b1.get().getId()).orElse(until.minusDays(35));
        LocalDate last2 = salesRepository.findLatestSalesDate(b2.get().getId()).orElse(until.minusDays(35));
        log.info("Bổ sung dữ liệu mẫu: doanh số POS hiện có đến {} (Cơ sở 1), {} (Cơ sở 2); đích {}.", fmt(last1), fmt(last2), fmt(until));
        if (!last1.isBefore(until) && !last2.isBefore(until)) {
            log.info("Bổ sung dữ liệu mẫu: dữ liệu đã đủ, không cần bổ sung.");
            return;
        }

        // Nạp lại danh mục mẫu từ CSDL (bỏ qua mặt hàng đã bị xóa khỏi danh mục hoặc ngừng sử dụng)
        for (ItemSeed sd : ITEMS) {
            itemRepository.findByCodeIgnoreCase(sd.code()).filter(Item::isActive).ifPresent(i -> {
                itemIds.put(sd.code(), i.getId());
                seeds.put(sd.code(), sd);
            });
            supplierRepository.findByCodeIgnoreCase(sd.sup()).ifPresent(x -> supplierIds.put(sd.sup(), x.getId()));
        }
        // Mặt hàng có nhà cung cấp không còn trong danh mục thì không nhập bổ sung được
        seeds.values().removeIf(sd -> !supplierIds.containsKey(sd.sup()));
        if (seeds.isEmpty()) {
            log.info("Bổ sung dữ liệu mẫu: bỏ qua vì không còn mặt hàng mẫu nào đang sử dụng.");
            return;
        }
        User accountant = actor("ketoan", Role.ACCOUNTANT, null);
        Site s1 = site1(b1.get(), actor("quanly", Role.MANAGER, b1.get()), actor("nhanvien", Role.STAFF, b1.get()));
        Site s2 = site2(b2.get(), actor("quanly2", Role.MANAGER, b2.get()), actor("nhanvien2", Role.STAFF, b2.get()));
        if (accountant == null || s1.manager() == null || s1.staff() == null || s2.manager() == null || s2.staff() == null) {
            log.warn("Bổ sung dữ liệu mẫu: bỏ qua vì thiếu tài khoản Quản lý/Nhân viên/Kế toán đang hoạt động cho mỗi cơ sở.");
            return;
        }
        log.info("Đang bổ sung dữ liệu mẫu đến ngày {}...", fmt(until));
        LocalDateTime startedAt = LocalDateTime.now();
        DateTimeFormatter ymd = DateTimeFormatter.ofPattern("yyMMdd");
        Set<String> latePayers = Set.of("VANGNK", "HNCIDER");
        List<ReceiptDto> newReceipts = new ArrayList<>();
        int[] salesDays = {0};
        LocalDate stocktakeDay = until.minusDays(6);
        LocalDate first = (last1.isBefore(last2) ? last1 : last2).plusDays(1);
        // Đợt kiểm kê cũ còn mở được duyệt trước (không chặn doanh số những ngày sau) để có thể kiểm kê định kỳ mới
        finishOpenStocktakes(s1, last1.plusDays(1));
        finishOpenStocktakes(s2, last2.plusDays(1));
        for (LocalDate d = first; !d.isAfter(until); d = d.plusDays(1)) {
            final LocalDate day = d;
            for (Site site : List.of(s1, s2)) {
                LocalDate last = site == s1 ? last1 : last2;
                if (!day.isAfter(last)) continue;
                String tag = "-BS" + day.format(ymd) + site.branch().getCode().substring(site.branch().getCode().length() - 1);
                safely("nhập hàng " + fmt(day), () -> restock(site, day, newReceipts, sup -> sup.substring(0, 2) + tag));
                if (day.equals(stocktakeDay)) extensionStocktake(site, day);
                String over = site == s1 && day.equals(until.minusDays(2)) && seeds.containsKey("RIESLING") ? "RIESLING" : null;
                if (safely("doanh số POS " + site.branch().getName() + " " + fmt(day), () -> sales(site, day, over))) salesDays[0]++;
            }
            for (ReceiptDto r : newReceipts) {
                if (r.receiptDate().equals(day.minusDays(14)) && !latePayers.contains(r.supplier().code())) {
                    safely("thanh toán " + r.code(), () -> pay(accountant, r, r.totalAmount(), day));
                }
            }
        }
        completeOldData(until, List.of(s1, s2), accountant);
        // Thông báo phát sinh trong lúc bổ sung coi như đã đọc
        var created = notificationRepository.findAll().stream()
                .filter(n -> n.getCreatedAt() != null && !n.getCreatedAt().isBefore(startedAt)).toList();
        created.forEach(n -> n.setRead(true));
        notificationRepository.saveAll(created);
        log.info("Đã bổ sung dữ liệu mẫu đến ngày {}: {} ngày doanh số POS, {} phiếu nhập mới.", fmt(until), salesDays[0], newReceipts.size());
    }

    /** Chạy một bước của phần bổ sung dữ liệu; lỗi chỉ ghi nhật ký rồi đi tiếp. */
    private boolean safely(String what, Runnable step) {
        try {
            step.run();
            return true;
        } catch (RuntimeException e) {
            log.warn("Bổ sung dữ liệu mẫu – bỏ qua {}: {}", what, e.getMessage());
            return false;
        }
    }

    /**
     * Hoàn tất dữ liệu cũ còn dang dở: duyệt các đợt kiểm kê đang chờ (kể cả đợt đang chờ kiểm kê lại),
     * ghi chú và hoàn tất các kỳ đối soát công nợ đang mở, thanh toán các phiếu nhập cũ đã quá hạn.
     */
    private void completeOldData(LocalDate until, List<Site> sites, User accountant) {
        // 1. Đợt kiểm kê còn mở
        for (Site site : sites) finishOpenStocktakes(site, until);
        // 2. Kỳ đối soát công nợ đang xử lý
        for (DebtReconciliation dr : debtReconRepository.findAllWithSupplier()) {
            if (dr.getStatus() != Enums.DebtReconStatus.IN_PROGRESS) continue;
            safely("hoàn tất kỳ đối soát " + dr.getCode(), () -> {
                DebtReconDto d = reconService.get(dr.getId());
                for (DebtReconLineDto l : d.lines()) {
                    if (!"MATCHED".equals(l.result()) && (l.note() == null || l.note().isBlank())) {
                        reconService.updateLineNote(d.id(), l.id(), "Đã đối chiếu với nhà cung cấp, thống nhất theo chứng từ gốc", accountant);
                    }
                }
                reconService.complete(d.id(), "Đã xử lý toàn bộ chênh lệch với nhà cung cấp", accountant);
            });
        }
        // 3. Công nợ cũ: thanh toán các phiếu nhập trước kỳ 3 tuần gần nhất (phiếu mới vẫn còn nợ trong hạn)
        LocalDate cutoff = until.minusDays(21);
        int paid = 0;
        for (ReceiptDto r : receiptService.list(new ReceiptService.ReceiptFilter(null, null, cutoff, null, null, "ACTIVE", null, null, true), true)) {
            if (r.remainingAmount() == null || r.remainingAmount().signum() <= 0) continue;
            LocalDate due = r.dueDate() != null ? r.dueDate() : r.receiptDate().plusDays(14);
            LocalDate payDay = due.isAfter(until) ? until : due.isBefore(r.receiptDate()) ? r.receiptDate() : due;
            boolean ok = safely("thanh toán công nợ cũ " + r.code(), () -> pay(accountant, r, r.remainingAmount(), payDay));
            if (!ok && !payDay.equals(until)) ok = safely("thanh toán công nợ cũ " + r.code(), () -> pay(accountant, r, r.remainingAmount(), until));
            if (ok) paid++;
        }
        log.info("Hoàn tất dữ liệu cũ: đã thanh toán {} phiếu nhập cũ.", paid);
    }

    /** Duyệt các đợt kiểm kê còn mở của cơ sở có ngày kiểm kê không sau {@code maxDate}. */
    private void finishOpenStocktakes(Site site, LocalDate maxDate) {
        for (Stocktake st : stocktakeRepository.findByBranchIdAndStatusIn(site.branch().getId(),
                EnumSet.of(Enums.StocktakeStatus.PENDING_REVIEW, Enums.StocktakeStatus.RECOUNT_REQUESTED))) {
            if (st.getStocktakeDate().isAfter(maxDate)) continue;
            safely("hoàn tất đợt kiểm kê " + st.getCode(), () -> finishStocktake(st.getId(), site));
        }
    }

    /** Duyệt một đợt kiểm kê đang mở; đợt đang chờ kiểm kê lại thì gửi lại số đếm khớp sổ sách trước. */
    private void finishStocktake(String id, Site site) {
        StocktakeDto st = stocktakeService.get(id, null);
        if ("RECOUNT_REQUESTED".equals(st.status())) {
            StringBuilder csv = new StringBuilder("Mã hàng,Số lượng thực tế\n");
            for (StocktakeLineDto l : st.lines()) {
                if ("RECOUNT".equals(l.decision())) {
                    csv.append(l.item().code()).append(',').append(Math.max(0, l.bookQty() - l.damagedQty())).append('\n');
                }
            }
            st = stocktakeService.resubmit(id, new BytesMultipartFile("countFile", "kiem-ke-lai.csv", "text/csv",
                    csv.toString().getBytes(StandardCharsets.UTF_8)), null, site.staff());
        }
        if ("PENDING_REVIEW".equals(st.status())) {
            List<String> lines = new ArrayList<>();
            stocktakeService.get(id, null).lines().stream().filter(StocktakeLineDto::needsDecision).forEach(l -> lines.add(l.id()));
            stocktakeService.decide(id, new DecisionRequest(lines, List.of(), "Đã kiểm tra lại, đồng ý điều chỉnh theo số thực tế"), site.manager());
        }
    }

    /** Kiểm kê định kỳ khi bổ sung dữ liệu: chênh lệch nhỏ, Quản lý đồng ý điều chỉnh. Bỏ qua nếu cơ sở đang có đợt mở. */
    private void extensionStocktake(Site site, LocalDate d) {
        try {
            Map<String, Integer> diff = new HashMap<>();
            if (seeds.containsKey("TT-PALE")) diff.put("TT-PALE", -1);
            if (seeds.containsKey("JBC-GUNG")) diff.put("JBC-GUNG", 1);
            StocktakeDto st = stocktakeService.create(d, countFile(site.branch(), diff), null, site.staff());
            List<String> lines = new ArrayList<>();
            stocktakeService.get(st.id(), null).lines().stream().filter(l -> l.needsDecision()).forEach(l -> lines.add(l.id()));
            if (!lines.isEmpty()) {
                stocktakeService.decide(st.id(), new DecisionRequest(lines, List.of(), "Đối chiếu sổ bán hàng, chênh lệch do ghi nhận nhầm"), site.manager());
            }
        } catch (RuntimeException e) {
            log.info("Bỏ qua kiểm kê bổ sung tại {}: {}", site.branch().getName(), e.getMessage());
        }
    }

    /** Tài khoản mẫu theo tên đăng nhập; nếu đã đổi thì lấy tài khoản cùng vai trò, cùng cơ sở đang hoạt động. */
    private User actor(String username, Role role, Branch b) {
        return userRepository.findByUsernameWithBranch(username)
                .filter(u -> u.isActive() && u.getRole() == role && (b == null ? u.getBranch() == null : u.getBranch() != null && u.getBranch().getId().equals(b.getId())))
                .or(() -> userRepository.findAllByOrderByCreatedAtAsc().stream()
                        .filter(u -> u.isActive() && u.getRole() == role && (b == null || (u.getBranch() != null && u.getBranch().getId().equals(b.getId()))))
                        .findFirst())
                .orElse(null);
    }

    private static Site site1(Branch b, User manager, User staff) {
        return new Site(b, manager, staff, "HD1", Map.of(), Set.of("RIESLING", "USB-NANGTHO", "BDB-PINK", "CD-CELLO"), 26, 44);
    }

    /** Cơ sở 2: khách chuộng rượu vang và kombucha hơn, bán ít bia thủ công và đĩa nhạc hơn Cơ sở 1. */
    private static Site site2(Branch b, User manager, User staff) {
        Map<String, Double> f2 = new HashMap<>();
        for (ItemSeed sd : ITEMS) {
            f2.put(sd.code(), switch (sd.cat()) {
                case "RUOU" -> 1.7;
                case "DOCHAI" -> sd.code().startsWith("JBC") ? 1.6 : 1.1;
                case "BIA" -> sd.code().equals("THOM-WIT") ? 1.3 : 0.65;
                case "MERCH" -> sd.code().equals("TOTE-LW") ? 1.1 : 0.5;
                default -> 0.9;
            });
        }
        return new Site(b, manager, staff, "HD2", f2, Set.of("CD-MUSE", "HNC-DAO"), 20, 34);
    }

    private Branch branch(String code, String name, String address) {
        Branch b = new Branch();
        b.setCode(code);
        b.setName(name);
        b.setAddress(address);
        b.setActive(true);
        return branchRepository.save(b);
    }

    private User user(String username, String name, Role role, Branch branch, String email, String phone, boolean active) {
        User u = new User();
        u.setBranch(branch);
        u.setUsername(username);
        u.setFullName(name);
        u.setRole(role);
        u.setEmail(email);
        u.setPhone(phone);
        u.setActive(active);
        u.setPasswordHash(passwordEncoder.encode(DEMO_PASSWORD));
        return userRepository.save(u);
    }

    private void categories(User m) {
        String[][] cats = {
                {"BIA", "Bia thủ công", "Bia craft đóng chai, đóng lon"},
                {"RUOU", "Rượu vang", "Rượu vang đỏ, vang trắng các loại"},
                {"DOCHAI", "Đồ uống đóng chai", "Trà lên men, nước có ga đóng chai"},
                {"DOLON", "Đồ uống đóng lon", "Cider, nước giải khát đóng lon"},
                {"MERCH", "Merchandise", "Đĩa CD, USB album, túi tote và quà lưu niệm"}};
        for (String[] c : cats) {
            categoryIds.put(c[0], catalogService.createCategory(new CategoryRequest(c[0], c[1], c[2]), m).id());
        }
    }

    private void suppliers(User m) {
        LocalDate t = today();
        Object[][] sups = {
                {"BEWINE", "Nhà phân phối rượu vang Bewine", "Nguyễn Văn Khoa", "0901000101", "Chuyển khoản", "HĐ-2025/BW-01", t.minusMonths(10), t.plusMonths(14)},
                {"TETE", "Tê Tê Craft Beer", "Hoàng Minh Tú", "0901000102", "Chuyển khoản", "HĐ-2025/TT-02", t.minusMonths(8), t.plusDays(20)},
                {"THOM", "Thơm Brewing Co.", "Vũ Thảo Linh", "0901000103", "Chuyển khoản", "HĐ-2025/TB-03", t.minusMonths(6), t.plusMonths(18)},
                {"HNCIDER", "Hanoi Cider", "Bùi Đức Long", "0901000104", "Tiền mặt", "HĐ-2025/HC-04", t.minusMonths(12), t.minusDays(10)},
                {"BUNDA", "Nhà phân phối Bundaberg Hà Nội", "Đặng Quốc Huy", "0901000105", "Chuyển khoản", "HĐ-2026/BD-05", t.minusMonths(3), t.plusMonths(9)},
                {"JUNBUN", "Junbuncha Kombucha", "Trịnh Mai Phương", "0901000106", "Chuyển khoản", "HĐ-2026/JB-06", t.minusMonths(4), t.plusMonths(8)},
                {"VANGNK", "Công ty Rượu vang nhập khẩu Hà Nội", "Lý Hải Nam", "0901000107", "Chuyển khoản", "HĐ-2025/VN-07", t.minusMonths(9), t.plusMonths(3)},
                {"LWMERCH", "Xưởng in & sản xuất quà tặng Midnight", "Mai Anh Thư", "0901000108", "Tiền mặt", null, null, null}};
        for (Object[] s : sups) {
            String code = (String) s[0];
            var req = new SupplierRequest(code, (String) s[1], (String) s[2], (String) s[3],
                    "lienhe." + code.toLowerCase() + "@example.com", "Hà Nội", null, (String) s[4],
                    s[4].equals("Chuyển khoản") ? "Ngân hàng mẫu – STK 0000" + s[3].toString().substring(6) : null,
                    (String) s[5], (LocalDate) s[6], (LocalDate) s[7],
                    s[5] == null ? null : "Giao hàng tại hai cơ sở LongWaits, thanh toán trong 30 ngày kể từ ngày nhận hàng.");
            BytesMultipartFile contract = s[5] == null ? null : new BytesMultipartFile("contractFile", "hop-dong-" + code.toLowerCase() + ".pdf",
                    "application/pdf", pdf("HỢP ĐỒNG CUNG CẤP " + s[5], "Bên A: Công ty TNHH Sông Đêm – LongWaits Jazz Club",
                    "Bên B: " + s[1], "Tài liệu mẫu phục vụ demo hệ thống."));
            supplierIds.put(code, catalogService.createSupplier(req, contract, m).id());
        }
    }

    private void items(User m, Branch cs2) {
        for (ItemSeed s : ITEMS) {
            // Mốc cảnh báo riêng từng cơ sở: Cơ sở 2 nhỏ hơn với bia, cao hơn với rượu vang.
            int min2 = s.cat().equals("RUOU") ? s.min() + 4 : s.cat().equals("BIA") ? Math.max(12, s.min() - 6) : s.min();
            var req = new ItemRequest(s.code(), s.pos(), s.name(), s.unit(), categoryIds.get(s.cat()), supplierIds.get(s.sup()),
                    s.min(), s.max(), BigDecimal.valueOf(s.price()), List.of(new BranchThreshold(cs2.getId(), min2, s.max())));
            itemIds.put(s.code(), catalogService.createItem(req, m).id());
            seeds.put(s.code(), s);
        }
    }

    // ------------------------------------------------------------------

    private ReceiptDto receipt(User staff, String sup, String invoice, LocalDate date, Integer dueDays, Object... codeQty) {
        List<ReceiptLineRequest> lines = new ArrayList<>();
        for (int i = 0; i < codeQty.length; i += 2) {
            ItemSeed s = seeds.get((String) codeQty[i]);
            lines.add(new ReceiptLineRequest(itemIds.get(s.code()), (Integer) codeQty[i + 1], BigDecimal.valueOf(s.cost())));
        }
        return receiptService.create(new ReceiptRequest(supplierIds.get(sup), invoice, date,
                dueDays == null ? null : date.plusDays(dueDays), null, lines, null), null, staff);
    }

    private int stock(Branch b, String code) {
        return stockRepository.findByBranchIdAndItemId(b.getId(), itemIds.get(code)).orElseThrow().getCurrentStock();
    }

    private ItemSeed pick(Map<String, Double> weights) {
        double total = weights.values().stream().mapToDouble(Double::doubleValue).sum();
        double x = rnd.nextDouble() * total;
        for (var e : weights.entrySet()) {
            x -= e.getValue();
            if (x <= 0) return seeds.get(e.getKey());
        }
        return seeds.values().iterator().next();
    }

    /** Doanh số POS cuối ngày theo từng hóa đơn (mỗi hóa đơn là một lượt khách). */
    private void sales(Site site, LocalDate d, String overSoldCode) {
        boolean weekend = d.getDayOfWeek().getValue() >= 5;
        int guests = (int) Math.round((weekend ? site.weekendGuests() : site.weekdayGuests()) * (0.85 + rnd.nextDouble() * 0.3));
        Map<String, Integer> left = new HashMap<>();
        Map<String, Double> weights = new LinkedHashMap<>();
        for (ItemSeed s : seeds.values()) {
            left.put(s.code(), stock(site.branch(), s.code()));
            weights.put(s.code(), s.rate() * site.rateFactor().getOrDefault(s.code(), 1.0));
        }
        StringBuilder csv = new StringBuilder("Mã hóa đơn,Ngày bán,Mã hàng POS,Tên hàng,Số lượng,Đơn giá\n");
        String day = fmt(d);
        String prefix = site.invoicePrefix() + "-" + d.toString().replace("-", "") + "-";
        int lines = 0, inv = 0;
        for (int g = 0; g < guests; g++) {
            int n = rnd.nextDouble() < 0.55 ? 1 : rnd.nextDouble() < 0.8 ? 2 : 3;
            Set<String> chosen = new LinkedHashSet<>();
            for (int k = 0; k < n * 3 && chosen.size() < n; k++) {
                ItemSeed s = pick(weights);
                if (left.get(s.code()) > 0) chosen.add(s.code());
            }
            if (chosen.isEmpty()) continue;
            String code = prefix + String.format("%03d", ++inv);
            for (String c : chosen) {
                ItemSeed s = seeds.get(c);
                int q = s.cat().equals("MERCH") || s.cat().equals("RUOU") ? 1 : rnd.nextDouble() < 0.3 ? 2 : 1;
                q = Math.min(q, left.get(c));
                left.merge(c, -q, Integer::sum);
                csv.append(code).append(',').append(day).append(',').append(s.pos()).append(",\"").append(s.name()).append("\",")
                   .append(q).append(',').append(s.price()).append('\n');
                lines++;
            }
        }
        if (overSoldCode != null) {
            // Hóa đơn bán vượt tồn (POS vẫn bán được do tồn sổ sách lệch thực tế)
            ItemSeed s = seeds.get(overSoldCode);
            int q = Math.max(0, left.get(overSoldCode)) + 2;
            csv.append(prefix).append(String.format("%03d", ++inv)).append(',').append(day).append(',').append(s.pos())
               .append(",\"").append(s.name()).append("\",").append(q).append(',').append(s.price()).append('\n');
            lines++;
        }
        if (lines == 0) return;
        salesService.importSales(site.branch(), "doanh-so-pos-" + site.branch().getCode().toLowerCase() + "-" + d + ".csv", "text/csv",
                csv.toString().getBytes(StandardCharsets.UTF_8), site.manager());
    }

    private BytesMultipartFile evidence(String title, BigDecimal amount) {
        return new BytesMultipartFile("evidence", "uy-nhiem-chi-" + title.toLowerCase().replace(' ', '-') + ".pdf", "application/pdf",
                pdf("ỦY NHIỆM CHI (CHỨNG TỪ MẪU)", "Nội dung: Thanh toán " + title, "Số tiền: " + String.format("%,.0f", amount) + " đồng",
                        "Tài liệu mẫu phục vụ demo hệ thống."));
    }

    private void pay(User accountant, ReceiptDto r, BigDecimal amount, LocalDate date) {
        paymentService.create(new PaymentRequest(List.of(new Allocation(r.id(), amount)), date, "Chuyển khoản", "Thanh toán hóa đơn " + r.invoiceNo()),
                evidence(r.invoiceNo(), amount), accountant);
    }

    /** File kiểm kê: lấy tồn sổ sách, chỉnh lệch theo yêu cầu. */
    private BytesMultipartFile countFile(Branch b, Map<String, Integer> diff) {
        StringBuilder csv = new StringBuilder("Mã hàng,Tên hàng,Số lượng thực tế\n");
        for (ItemSeed s : seeds.values()) {
            int q = Math.max(0, stock(b, s.code()) + diff.getOrDefault(s.code(), 0));
            csv.append(s.code()).append(",\"").append(s.name()).append("\",").append(q).append('\n');
        }
        return new BytesMultipartFile("countFile", "kiem-ke-ton-thuc-te.csv", "text/csv", csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    private BytesMultipartFile damageFile(String code, int qty, String reason) {
        String csv = "Mã hàng,Tên hàng,Số lượng hỏng/hủy,Lý do\n" + code + ",\"" + seeds.get(code).name() + "\"," + qty + ",\"" + reason + "\"\n";
        return new BytesMultipartFile("damageFile", "hang-hong-huy.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    }

    private static int roundUp(int q, int step) {
        return ((q + step - 1) / step) * step;
    }

    /** Nhân viên nhập bổ sung khi mặt hàng của cơ sở chạm mốc cảnh báo. */
    private void restock(Site site, LocalDate d, List<ReceiptDto> autoReceipts, java.util.function.Function<String, String> invoiceNo) {
        Map<String, List<Object>> bySupplier = new LinkedHashMap<>();
        for (ItemSeed s : seeds.values()) {
            if (site.neglected().contains(s.code()) || !itemIds.containsKey(s.code())) continue;
            ItemStock st = stockRepository.findByBranchIdAndItemId(site.branch().getId(), itemIds.get(s.code())).orElseThrow();
            double rate = s.rate() * site.rateFactor().getOrDefault(s.code(), 1.0);
            if (st.getCurrentStock() <= st.getMinStock() + (int) Math.ceil(rate * 2)) {
                int step = s.unit().equals("Chai") || s.unit().equals("Lon") ? 6 : 5;
                int target = st.getMaxStock() != null ? st.getMaxStock() : st.getMinStock() * 4;
                int qty = roundUp(Math.max(step, target - st.getCurrentStock() - (int) Math.ceil(rate * 3)), step);
                bySupplier.computeIfAbsent(s.sup(), k -> new ArrayList<>()).addAll(List.of(s.code(), qty));
            }
        }
        for (var e : bySupplier.entrySet()) {
            String inv = invoiceNo.apply(e.getKey());
            autoReceipts.add(receipt(site.staff(), e.getKey(), inv, d, 21, e.getValue().toArray()));
        }
    }

    private void timeline(Site s1, Site s2, User accountant) {
        LocalDate t = today();
        LocalDate start = t.minusDays(35);
        User staff = s1.staff(), staff2 = s2.staff();
        Branch cs1 = s1.branch(), cs2 = s2.branch();
        // Nhập hàng ban đầu cho từng cơ sở
        Map<String, ReceiptDto> r = new LinkedHashMap<>();
        r.put("bw1", receipt(staff, "BEWINE", "BW-0001231", start, 30, "BW-DO", 60, "BW-TRANG", 48));
        r.put("tt1", receipt(staff, "TETE", "TT-2026-0412", start, 30, "TT-PALE", 120, "TT-IPA", 110));
        r.put("th1", receipt(staff, "THOM", "THB-55821", start, 30, "THOM-WIT", 100, "THOM-LAG", 90));
        r.put("hc1", receipt(staff, "HNCIDER", "HC-778120", start, 15, "HNC-TAO", 100, "HNC-DAO", 60));
        r.put("bd1", receipt(staff, "BUNDA", "BD-20260091", start, 30, "BDB-GINGER", 100, "BDB-PINK", 60));
        r.put("jb1", receipt(staff, "JUNBUN", "JB-00318", start, 30, "JBC-GUNG", 100, "JBC-CHANHLEO", 90));
        r.put("vn1", receipt(staff, "VANGNK", "VNK-102233", start, 20, "RIESLING", 24, "VISTANA", 24));
        r.put("lw1", receipt(staff, "LWMERCH", "MD-0042", start, null, "CD-MUSE", 25, "CD-STEREO", 20, "CD-CELLO", 15, "USB-NANGTHO", 18, "TOTE-LW", 50));

        r.put("bw2", receipt(staff2, "BEWINE", "BW-0001232", start, 30, "BW-DO", 72, "BW-TRANG", 60));
        r.put("tt2a", receipt(staff2, "TETE", "TT-2026-0413", start, 30, "TT-PALE", 72, "TT-IPA", 60));
        r.put("th2", receipt(staff2, "THOM", "THB-55822", start, 30, "THOM-WIT", 100, "THOM-LAG", 60));
        r.put("hc2", receipt(staff2, "HNCIDER", "HC-778121", start, 15, "HNC-TAO", 80, "HNC-DAO", 40));
        r.put("bd2", receipt(staff2, "BUNDA", "BD-20260092", start, 30, "BDB-GINGER", 90, "BDB-PINK", 60));
        r.put("jb2", receipt(staff2, "JUNBUN", "JB-00319", start, 30, "JBC-GUNG", 120, "JBC-CHANHLEO", 120));
        r.put("vn2", receipt(staff2, "VANGNK", "VNK-102234", start, 20, "RIESLING", 30, "VISTANA", 30));
        r.put("lw2a", receipt(staff2, "LWMERCH", "MD-0043", start, null, "CD-MUSE", 12, "CD-STEREO", 15, "CD-CELLO", 10, "USB-NANGTHO", 15, "TOTE-LW", 50));

        Set<String> latePayers = Set.of("VANGNK", "HNCIDER");
        List<ReceiptDto> autoReceipts = new ArrayList<>();
        int[] invoiceSeq = {500};

        for (LocalDate d = start; d.isBefore(t); d = d.plusDays(1)) {
            long ago = java.time.temporal.ChronoUnit.DAYS.between(d, t);
            if (ago < 35 && ago > 1) {
                restock(s1, d, autoReceipts, sup -> sup.substring(0, 2) + "-HD" + (invoiceSeq[0]++));
                restock(s2, d, autoReceipts, sup -> sup.substring(0, 2) + "-HD" + (invoiceSeq[0]++));
            }
            for (ReceiptDto ar : autoReceipts) {
                if (ar.receiptDate().equals(d.minusDays(14)) && !latePayers.contains(ar.supplier().code())) {
                    pay(accountant, ar, ar.totalAmount(), d);
                }
            }
            if (ago == 30) {
                pay(accountant, r.get("bw1"), r.get("bw1").totalAmount(), d);
                pay(accountant, r.get("th1"), r.get("th1").totalAmount(), d);
                pay(accountant, r.get("bw2"), r.get("bw2").totalAmount(), d);
            }
            if (ago == 25) {
                pay(accountant, r.get("tt1"), r.get("tt1").totalAmount(), d);
                pay(accountant, r.get("jb1"), BigDecimal.valueOf(3_000_000), d);
                pay(accountant, r.get("lw1"), r.get("lw1").totalAmount(), d);
                pay(accountant, r.get("tt2a"), r.get("tt2a").totalAmount(), d);
                pay(accountant, r.get("th2"), r.get("th2").totalAmount(), d);
            }
            if (ago == 22) {
                r.put("tt2", receipt(staff, "TETE", "TT-2026-0498", d, 30, "TT-PALE", 36, "TT-IPA", 24));
            }
            if (ago == 14) {
                // Kiểm kê tuần Cơ sở 1: lệch nhỏ và một chai vỡ – Quản lý đồng ý điều chỉnh
                StocktakeDto st = stocktakeService.create(d, countFile(cs1, Map.of("TT-IPA", -2, "TOTE-LW", 1, "BW-DO", -1)),
                        damageFile("BW-DO", 1, "Vỡ chai khi sắp xếp kệ"), staff);
                List<String> lines = new ArrayList<>();
                stocktakeService.get(st.id(), null).lines().stream().filter(l -> l.needsDecision()).forEach(l -> lines.add(l.id()));
                stocktakeService.decide(st.id(), new DecisionRequest(lines, List.of(), "Đã kiểm tra lại camera, chênh lệch do bán không ghi nhận"), s1.manager());
            }
            if (ago == 12) {
                pay(accountant, r.get("bd1"), r.get("bd1").totalAmount(), d);
                pay(accountant, r.get("jb2"), r.get("jb2").totalAmount(), d);
            }
            if (ago == 10) {
                // Kiểm kê Cơ sở 2: thiếu 1 chai vang – Quản lý Cơ sở 2 đồng ý điều chỉnh
                StocktakeDto st = stocktakeService.create(d, countFile(cs2, Map.of("VISTANA", -1)), null, staff2);
                List<String> lines = new ArrayList<>();
                stocktakeService.get(st.id(), null).lines().stream().filter(l -> l.needsDecision()).forEach(l -> lines.add(l.id()));
                stocktakeService.decide(st.id(), new DecisionRequest(lines, List.of(), "Xác nhận 1 chai phục vụ khách thử rượu chưa ghi nhận"), s2.manager());
            }
            if (ago == 7) {
                // Kiểm kê tuần Cơ sở 1: khớp toàn bộ
                stocktakeService.create(d, countFile(cs1, Map.of()), null, staff);
            }
            if (ago == 4) {
                pay(accountant, r.get("tt2"), BigDecimal.valueOf(1_500_000), d);
            }
            if (ago == 2) {
                // Nhập dư túi tote cho sự kiện – minh họa cảnh báo tồn vượt mức tại Cơ sở 1
                int over = Math.max(5, 60 - stock(cs1, "TOTE-LW") + 15);
                r.put("lw2", receipt(staff, "LWMERCH", "MD-0057", d, 30, "TOTE-LW", over));
            }
            sales(s1, d, ago == 3 ? "HNC-DAO" : null);
            sales(s2, d, ago == 5 ? "CD-MUSE" : null);
        }

        // Đối soát công nợ (gộp phiếu nhập của cả hai cơ sở): Bewine đã hoàn tất, Tê Tê đang xử lý chênh lệch
        var bwFrom = start.minusDays(5);
        var bwTo = start.plusDays(10);
        StringBuilder bwCsv = new StringBuilder("Số hóa đơn,Ngày hóa đơn,Số tiền,Đã thanh toán\n");
        for (ReceiptDto x : receiptService.list(new ReceiptService.ReceiptFilter(null, bwFrom, bwTo, supplierIds.get("BEWINE"), null, "ACTIVE", null, null, null), true)) {
            bwCsv.append(x.invoiceNo()).append(',').append(fmt(x.receiptDate())).append(',').append(x.totalAmount().toPlainString())
                 .append(',').append(x.paidAmount().toPlainString()).append('\n');
        }
        var bw = reconService.create(supplierIds.get("BEWINE"), bwFrom, bwTo,
                new BytesMultipartFile("invoiceFile", "bang-ke-hoa-don-bewine.csv", "text/csv", bwCsv.toString().getBytes(StandardCharsets.UTF_8)), null, accountant);
        reconService.complete(bw.id(), "Đã đối chiếu với bảng kê của nhà cung cấp, khớp toàn bộ", accountant);

        StringBuilder ttCsv = new StringBuilder("Số hóa đơn,Ngày hóa đơn,Số tiền,Đã thanh toán\n");
        String tt2Invoice = r.get("tt2").invoiceNo();
        for (ReceiptDto x : receiptService.list(new ReceiptService.ReceiptFilter(null, start, t.minusDays(10), supplierIds.get("TETE"), null, "ACTIVE", null, null, null), true)) {
            BigDecimal amount = x.invoiceNo().equals(tt2Invoice) ? x.totalAmount().add(BigDecimal.valueOf(240000)) : x.totalAmount();
            ttCsv.append(x.invoiceNo()).append(',').append(fmt(x.receiptDate())).append(',').append(amount.toPlainString())
                 .append(',').append(x.paidAmount().toPlainString()).append('\n');
        }
        ttCsv.append("TT-2026-0455,").append(fmt(start.plusDays(6))).append(",1440000,0\n");
        reconService.create(supplierIds.get("TETE"), start, t.minusDays(10),
                new BytesMultipartFile("invoiceFile", "bang-ke-hoa-don-te-te.csv", "text/csv", ttCsv.toString().getBytes(StandardCharsets.UTF_8)), null, accountant);

        // Các thông báo cũ coi như đã đọc; tạo đợt kiểm kê hôm nay của Cơ sở 1 đang chờ Quản lý xem xét
        var old = notificationRepository.findAll();
        old.forEach(n -> n.setRead(true));
        notificationRepository.saveAll(old);
        stocktakeService.create(t, countFile(cs1, Map.of("THOM-WIT", -3, "JBC-CHANHLEO", 2, "CD-STEREO", -1)),
                damageFile("HNC-TAO", 2, "Lon bị móp, rò rỉ"), staff);
    }

    private static String fmt(LocalDate d) {
        return String.format("%02d/%02d/%d", d.getDayOfMonth(), d.getMonthValue(), d.getYear());
    }

    private static byte[] pdf(String... lines) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream(); InputStream font = new ClassPathResource("fonts/DejaVuSans.ttf").getInputStream()) {
            PdfDocument p = new PdfDocument(new PdfWriter(out));
            Document doc = new Document(p);
            doc.setFont(PdfFontFactory.createFont(font.readAllBytes(), PdfEncodings.IDENTITY_H, PdfFontFactory.EmbeddingStrategy.PREFER_EMBEDDED));
            for (String l : lines) doc.add(new Paragraph(l));
            doc.close();
            return out.toByteArray();
        } catch (Exception e) {
            return ("%PDF-1.4\n% " + String.join(" ", lines)).getBytes(StandardCharsets.UTF_8);
        }
    }
}
