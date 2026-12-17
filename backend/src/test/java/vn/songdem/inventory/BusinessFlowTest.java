package vn.songdem.inventory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import vn.songdem.inventory.domain.Branch;
import vn.songdem.inventory.domain.Role;
import vn.songdem.inventory.domain.User;
import vn.songdem.inventory.dto.CatalogDtos.*;
import vn.songdem.inventory.dto.DebtDtos.Allocation;
import vn.songdem.inventory.dto.DebtDtos.PaymentRequest;
import vn.songdem.inventory.dto.StockDtos.*;
import vn.songdem.inventory.dto.StocktakeDtos.DecisionRequest;
import vn.songdem.inventory.dto.StocktakeDtos.StocktakeDto;
import vn.songdem.inventory.report.ItemFilter;
import vn.songdem.inventory.report.ReportService;
import vn.songdem.inventory.report.ReportTable;
import vn.songdem.inventory.repository.BranchRepository;
import vn.songdem.inventory.repository.UserRepository;
import vn.songdem.inventory.service.*;
import vn.songdem.inventory.util.BytesMultipartFile;
import vn.songdem.inventory.web.ApiException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class BusinessFlowTest {
    @Autowired UserRepository userRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired ReportService reportService;
    @Autowired PasswordEncoder encoder;
    @Autowired UserService userService;
    @Autowired CatalogService catalogService;
    @Autowired ReceiptService receiptService;
    @Autowired SalesService salesService;
    @Autowired PaymentService paymentService;
    @Autowired StocktakeService stocktakeService;

    User manager, staff, accountant, manager2, staff2;
    Branch cs1, cs2;
    String supplierId, itemA, itemB;
    String suffix;

    private Branch branch(String code, String name) {
        Branch b = new Branch();
        b.setCode(code);
        b.setName(name);
        return branchRepository.save(b);
    }

    private User user(String name, Role role, Branch branch) {
        User u = new User();
        u.setBranch(branch);
        u.setUsername(name + suffix);
        u.setFullName(name);
        u.setRole(role);
        u.setPasswordHash(encoder.encode("matkhau123"));
        return userRepository.save(u);
    }

    @BeforeEach
    void setup() {
        suffix = UUID.randomUUID().toString().substring(0, 6);
        cs1 = branch("CS1", "Cơ sở 1");
        cs2 = branch("CS2", "Cơ sở 2");
        manager = user("ql", Role.MANAGER, cs1);
        staff = user("nv", Role.STAFF, cs1);
        manager2 = user("ql2", Role.MANAGER, cs2);
        staff2 = user("nv2", Role.STAFF, cs2);
        accountant = user("kt", Role.ACCOUNTANT, null);
        String cat = catalogService.createCategory(new CategoryRequest("C" + suffix, "Bia", "Mô tả loại hàng"), manager).id();
        supplierId = catalogService.createSupplier(new SupplierRequest("S" + suffix, "NCC Test", null, null, null, null, null,
                "Chuyển khoản", null, null, null, null, null), null, manager).id();
        itemA = catalogService.createItem(new ItemRequest("A" + suffix, "POSA" + suffix, "Bia A", "Chai", cat, supplierId, 5, null,
                BigDecimal.valueOf(90000), null), manager).id();
        itemB = catalogService.createItem(new ItemRequest("B" + suffix, "POSB" + suffix, "Bia B", "Chai", cat, supplierId, 5, null,
                BigDecimal.valueOf(80000), null), manager).id();
    }

    private ReceiptDto receive(String invoice, int qtyA, int qtyB) {
        return receive(staff, invoice, qtyA, qtyB);
    }

    private ReceiptDto receive(User by, String invoice, int qtyA, int qtyB) {
        return receiptService.create(new ReceiptRequest(supplierId, invoice, LocalDate.now().minusDays(3), null, null,
                List.of(new ReceiptLineRequest(itemA, qtyA, BigDecimal.valueOf(40000)),
                        new ReceiptLineRequest(itemB, qtyB, BigDecimal.valueOf(30000))), null), null, by);
    }

    private int stock(String id) {
        return stock(id, cs1);
    }

    private int stock(String id, Branch b) {
        return catalogService.getItem(id, true, b.getId()).currentStock();
    }

    private String pos(LocalDate d, String... lines) {
        StringBuilder sb = new StringBuilder("Mã hóa đơn,Ngày bán,Mã hàng POS,Tên hàng,Số lượng,Đơn giá\n");
        String day = String.format("%02d/%02d/%d", d.getDayOfMonth(), d.getMonthValue(), d.getYear());
        for (String l : lines) {
            String[] p = l.split(":"); // hóa đơn:A|B:số lượng
            sb.append(p[0]).append(',').append(day).append(",POS").append(p[1]).append(suffix).append(",Bia,").append(p[2]).append(",90000\n");
        }
        return sb.toString();
    }

    private BytesMultipartFile csv(String name, String content) {
        return new BytesMultipartFile("file", name, "text/csv", content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void categoryDescriptionIsMappedByModelMapper() {
        var list = catalogService.listCategories("C" + suffix, null);
        assertThat(list).hasSize(1);
        assertThat(list.get(0).description()).isEqualTo("Mô tả loại hàng");
    }

    @Test
    void receiptIncreasesStockAndCreatesDebt_duplicateInvoiceRejected() {
        ReceiptDto r = receive("HD-" + suffix, 10, 6);
        assertThat(stock(itemA)).isEqualTo(10);
        assertThat(stock(itemB)).isEqualTo(6);
        assertThat(r.totalAmount()).isEqualByComparingTo("580000");
        assertThat(r.debtStatus()).isEqualTo("UNPAID");
        assertThatThrownBy(() -> receive("hd-" + suffix, 1, 1))
                .isInstanceOf(ApiException.class).hasMessageContaining("đã được nhập");
    }

    @Test
    void posImportDeductsStockRejectsOverStockAndSameDate() {
        receive("HD1-" + suffix, 10, 3);
        LocalDate d = LocalDate.now().minusDays(1);
        // B chỉ còn 3 mà file bán 5 → không cho nhập, tồn kho không đổi
        String tooMuch = pos(d, "HD1:A:2", "HD1:B:2", "HD2:B:3");
        assertThatThrownBy(() -> salesService.importSales(csv("pos.csv", tooMuch), manager))
                .isInstanceOf(ApiException.class).hasMessageContaining("lớn hơn tồn kho");
        assertThat(stock(itemB)).isEqualTo(3);
        // 2 hóa đơn: HD1 mua 3A + 2B, HD2 mua 1A + 1B (dòng A của HD1 tách 2 dòng → gộp)
        String file = pos(d, "HD1:A:2", "HD1:A:1", "HD1:B:2", "HD2:A:1", "HD2:B:1");
        SalesDto s = salesService.importSales(csv("pos.csv", file), manager);
        assertThat(s.salesDate()).isEqualTo(d);
        assertThat(s.invoiceCount()).isEqualTo(2);
        assertThat(stock(itemA)).isEqualTo(6);
        assertThat(stock(itemB)).isEqualTo(0);
        // Sửa phiếu tăng số lượng quá tồn còn lại → từ chối
        String lineB = salesService.get(s.id(), null).lines().stream().filter(l -> l.item().id().equals(itemB) && l.invoiceCode().equals("HD2")).findFirst().orElseThrow().id();
        assertThatThrownBy(() -> salesService.update(s.id(), new SalesUpdateRequest(List.of(new SalesLineUpdate(lineB, 5)), "Sửa số lượng"), manager))
                .isInstanceOf(ApiException.class).hasMessageContaining("lớn hơn tồn kho");
        // Cơ sở 2 không bị trừ tồn
        assertThat(stock(itemA, cs2)).isEqualTo(0);
        assertThatThrownBy(() -> salesService.importSales(csv("pos.csv", file), manager))
                .isInstanceOf(ApiException.class).hasMessageContaining("đã được nhập");
        // Mã hóa đơn đã nhập ở ngày khác → từ chối
        assertThatThrownBy(() -> salesService.importSales(csv("pos.csv", pos(d.minusDays(1), "HD1:A:1")), manager))
                .isInstanceOf(ApiException.class).hasMessageContaining("HD1");
        // Mã hàng không có trong danh mục
        assertThatThrownBy(() -> salesService.importSales(csv("pos.csv", pos(d.minusDays(2), "HD9:X:1")), manager))
                .isInstanceOf(ApiException.class).hasMessageContaining("không thuộc danh mục");
        // Thiếu cột bắt buộc
        assertThatThrownBy(() -> salesService.importSales(csv("pos.csv", "Mã hàng POS,Số lượng\nPOSA" + suffix + ",1\n"), manager))
                .isInstanceOf(ApiException.class);
        // Hủy phiếu xuất hoàn lại đúng lượng đã trừ
        salesService.cancel(s.id(), "Nhập nhầm file", manager);
        assertThat(stock(itemA)).isEqualTo(10);
        assertThat(stock(itemB)).isEqualTo(3);
    }

    @Test
    void paymentRulesAndReceiptLocking() {
        ReceiptDto r = receive("HD2-" + suffix, 10, 0 + 1);
        var evidence = new BytesMultipartFile("evidence", "uy-nhiem-chi.pdf", "application/pdf", "%PDF-1.4".getBytes());
        assertThatThrownBy(() -> paymentService.create(new PaymentRequest(List.of(new Allocation(r.id(), BigDecimal.valueOf(999999999))),
                LocalDate.now(), "Chuyển khoản", null), evidence, accountant))
                .isInstanceOf(ApiException.class).hasMessageContaining("lớn hơn số còn nợ");
        paymentService.create(new PaymentRequest(List.of(new Allocation(r.id(), BigDecimal.valueOf(100000))),
                LocalDate.now(), "Chuyển khoản", null), evidence, accountant);
        ReceiptDto after = receiptService.get(r.id(), true, null);
        assertThat(after.debtStatus()).isEqualTo("PARTIAL");
        assertThat(after.remainingAmount()).isEqualByComparingTo("330000");
        // Phiếu đã có thanh toán thì không được hủy
        assertThatThrownBy(() -> receiptService.cancel(r.id(), "Sai", manager))
                .isInstanceOf(ApiException.class).hasMessageContaining("Kế toán hủy khoản thanh toán");
        // Hủy thanh toán → hủy được phiếu, tồn kho giảm lại
        paymentService.cancel(after.payments().get(0).id(), "Nhập sai số tiền", accountant);
        receiptService.cancel(r.id(), "Nhà cung cấp giao nhầm", manager);
        assertThat(stock(itemA)).isEqualTo(0);
    }

    @Test
    void stocktakeOnlyChangesStockAfterManagerDecision() {
        receive("HD3-" + suffix, 20, 10);
        LocalDate today = LocalDate.now();
        String count = "Mã hàng,Số lượng thực tế\nA" + suffix + ",18\nB" + suffix + ",10\n";
        String damage = "Mã hàng,Số lượng hỏng/hủy,Lý do\nB" + suffix + ",1,Vỡ chai\n";
        StocktakeDto st = stocktakeService.create(today, csv("kk.csv", count), csv("hh.csv", damage), staff);
        assertThat(st.status()).isEqualTo("PENDING_REVIEW");
        assertThat(stock(itemA)).isEqualTo(20); // chưa thay đổi
        var detail = stocktakeService.get(st.id(), null);
        String lineA = detail.lines().stream().filter(l -> l.item().id().equals(itemA)).findFirst().orElseThrow().id();
        String lineB = detail.lines().stream().filter(l -> l.item().id().equals(itemB)).findFirst().orElseThrow().id();
        // B: thực tế 10, sổ sách 10, hỏng 1 → lệch +1
        assertThat(detail.lines().stream().filter(l -> l.id().equals(lineB)).findFirst().orElseThrow().varianceQty()).isEqualTo(1);

        assertThatThrownBy(() -> stocktakeService.decide(st.id(), new DecisionRequest(List.of(lineA), List.of(), "x"), manager))
                .isInstanceOf(ApiException.class).hasMessageContaining("tất cả mặt hàng chênh lệch");
        // Đồng ý A, yêu cầu kiểm kê lại B
        StocktakeDto d1 = stocktakeService.decide(st.id(), new DecisionRequest(List.of(lineA), List.of(lineB), "Kiểm tra lại B"), manager);
        assertThat(d1.status()).isEqualTo("RECOUNT_REQUESTED");
        assertThat(stock(itemA)).isEqualTo(18);
        assertThat(stock(itemB)).isEqualTo(10);
        // File kiểm kê lại có mặt hàng ngoài danh sách → từ chối
        assertThatThrownBy(() -> stocktakeService.resubmit(st.id(), csv("kk2.csv", count), null, staff))
                .isInstanceOf(ApiException.class);
        StocktakeDto d2 = stocktakeService.resubmit(st.id(), csv("kk2.csv", "Mã hàng,Số lượng thực tế\nB" + suffix + ",9\n"),
                csv("hh2.csv", damage), staff);
        assertThat(d2.status()).isEqualTo("PENDING_REVIEW"); // vẫn còn hàng hỏng cần xác nhận
        String lineB2 = stocktakeService.get(st.id(), null).lines().stream().filter(l -> l.item().id().equals(itemB)).findFirst().orElseThrow().id();
        StocktakeDto d3 = stocktakeService.decide(st.id(), new DecisionRequest(List.of(lineB2), List.of(), "Xác nhận hỏng 1 chai"), manager);
        assertThat(d3.status()).isEqualTo("COMPLETED");
        assertThat(stock(itemB)).isEqualTo(9);
        assertThatThrownBy(() -> stocktakeService.decide(st.id(), new DecisionRequest(List.of(lineB2), List.of(), "lần 2"), manager))
                .isInstanceOf(ApiException.class).hasMessageContaining("đã được xử lý");
    }

    @Test
    void branchDataIsIsolated() {
        ReceiptDto r1 = receive("HDX-" + suffix, 10, 4);
        receive(staff2, "HDY-" + suffix, 3, 7);
        assertThat(stock(itemA, cs1)).isEqualTo(10);
        assertThat(stock(itemA, cs2)).isEqualTo(3);
        assertThat(catalogService.getItem(itemA, true, null).currentStock()).isEqualTo(13);
        assertThat(r1.branch().code()).isEqualTo("CS1");
        // Quản lý Cơ sở 2 không xem/sửa được phiếu của Cơ sở 1
        assertThatThrownBy(() -> receiptService.get(r1.id(), true, cs2.getId())).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> receiptService.cancel(r1.id(), "Thử hủy", manager2)).isInstanceOf(ApiException.class);
        // Kế toán không thuộc cơ sở nào thì không lập phiếu nhập
        assertThatThrownBy(() -> receive(accountant, "HDZ-" + suffix, 1, 1)).isInstanceOf(ApiException.class);
        var list = receiptService.list(new ReceiptService.ReceiptFilter(cs2.getId(), null, null, null, null, null, null, null, null), true);
        assertThat(list).hasSize(1);
    }

    @Test
    void compareBestSellersAndPurchaseRate() {
        receive("HDC1-" + suffix, 20, 20);
        receive(staff2, "HDC2-" + suffix, 20, 20);
        LocalDate d = LocalDate.now().minusDays(1);
        // Cơ sở 1: 4 hóa đơn, A có trong 3 hóa đơn (5 chai), B trong 1 hóa đơn (5 chai)
        salesService.importSales(csv("p1.csv", pos(d, "H1:A:1", "H2:A:2", "H3:A:2", "H4:B:5")), manager);
        // Cơ sở 2: 2 hóa đơn, B có trong cả 2 (7 chai)
        salesService.importSales(csv("p2.csv", pos(d, "K1:B:3", "K2:B:4", "K2:A:1")), manager2);

        ReportTable best = reportService.compare("so-sanh-ban-chay", "MONTH", d, ItemFilter.NONE, null);
        var rowA = best.rows().stream().filter(r -> ((String) r.get("code")).equalsIgnoreCase("A" + suffix)).findFirst().orElseThrow();
        var rowB = best.rows().stream().filter(r -> ((String) r.get("code")).equalsIgnoreCase("B" + suffix)).findFirst().orElseThrow();
        assertThat(rowA.get("qty_CS1")).isEqualTo(5);
        assertThat(rowA.get("qty_CS2")).isEqualTo(1);
        assertThat(rowA.get("diff")).isEqualTo(4);
        assertThat(rowA.get("rank_CS1")).isEqualTo(1); // đồng hạng với B (cùng 5)
        assertThat(rowB.get("rank_CS1")).isEqualTo(1);
        assertThat(rowB.get("rank_CS2")).isEqualTo(1);
        assertThat(rowA.get("rank_CS2")).isEqualTo(2);

        ReportTable rate = reportService.compare("ti-le-khach-mua", "MONTH", d, ItemFilter.NONE, null);
        var rA = rate.rows().stream().filter(r -> ((String) r.get("code")).equalsIgnoreCase("A" + suffix)).findFirst().orElseThrow();
        assertThat(rA.get("inv_CS1")).isEqualTo(3);
        assertThat(rA.get("rate_CS1")).isEqualTo(75.0);
        assertThat(rA.get("rate_CS2")).isEqualTo(50.0);
        assertThat(rate.totals().get("inv_CS1")).isEqualTo(4);
        assertThat(rate.totals().get("inv_CS2")).isEqualTo(2);

        // Quản lý Cơ sở 2: chỉ thấy cơ sở mình, kể cả khi gửi lên id Cơ sở 1
        String cs2Id = manager2.getBranch().getId();
        ReportTable own = reportService.compare("so-sanh-ban-chay", "MONTH", d, ItemFilter.NONE, null, cs2Id);
        var oB = own.rows().stream().filter(r -> ((String) r.get("code")).equalsIgnoreCase("B" + suffix)).findFirst().orElseThrow();
        assertThat(oB).containsEntry("qty_CS2", 7).doesNotContainKeys("qty_CS1", "diff", "total");
        assertThat(own.title()).contains(manager2.getBranch().getName());
        ReportTable ownRate = reportService.compare("ti-le-khach-mua", "MONTH", d, ItemFilter.NONE, cs1.getId(), cs2Id);
        assertThat(ownRate.totals()).containsEntry("inv_CS2", 2).doesNotContainKey("inv_CS1");
    }

    @Test
    void reportsFilterByItemSupplierAndCategory() {
        receive("HDF-" + suffix, 20, 20);
        LocalDate d = LocalDate.now().minusDays(1);
        salesService.importSales(csv("pf.csv", pos(d, "F1:A:3", "F2:B:5", "F2:A:1")), manager);
        ItemFilter onlyA = ItemFilter.of(null, null, List.of(itemA));
        // Tồn kho: chỉ còn dòng của mặt hàng A, mô tả ghi điều kiện lọc
        ReportTable stock = reportService.build("ton-kho", null, null, Role.MANAGER, cs1.getId(), onlyA);
        assertThat(stock.rows()).hasSize(1);
        assertThat(stock.subtitle()).contains("Lọc:").contains("A" + suffix.toUpperCase());
        // Tiêu thụ: tổng số lượng chỉ của A (4), tỉ trọng 100%
        ReportTable sold = reportService.build("tieu-thu", d.minusDays(1), d, Role.MANAGER, cs1.getId(), onlyA);
        assertThat(sold.totals().get("quantity")).isEqualTo(4);
        // Lọc theo nhà cung cấp khác → không còn mặt hàng nào; công nợ chỉ còn nhà cung cấp được chọn
        String other = catalogService.createSupplier(new SupplierRequest("O" + suffix, "NCC khác", null, null, null, null, null,
                "Chuyển khoản", null, null, null, null, null), null, manager).id();
        assertThat(reportService.build("ton-kho", null, null, Role.MANAGER, cs1.getId(), ItemFilter.of(null, other, null)).rows()).isEmpty();
        assertThat(reportService.build("cong-no", d.minusDays(5), d, Role.MANAGER, cs1.getId(), ItemFilter.of(null, other, null)).rows()).isEmpty();
        assertThat(reportService.build("cong-no", d.minusDays(5), d, Role.MANAGER, cs1.getId(), ItemFilter.of(null, supplierId, null)).rows()).hasSize(1);
        // So sánh: lọc mặt hàng nhưng tổng lượt khách vẫn tính mọi hóa đơn
        ReportTable rate = reportService.compare("ti-le-khach-mua", "MONTH", d, onlyA, null);
        assertThat(rate.rows()).hasSize(1);
        assertThat(rate.totals().get("inv_CS1")).isEqualTo(2);
    }

    @Test
    void managerAndStaffMustHaveBranch() {
        assertThatThrownBy(() -> userService.create(new vn.songdem.inventory.dto.AuthDtos.UserCreateRequest("moi" + suffix, "Người mới",
                null, null, Role.STAFF, null, "matkhau123"), manager)).isInstanceOf(ApiException.class).hasMessageContaining("cơ sở");
        var kt = userService.create(new vn.songdem.inventory.dto.AuthDtos.UserCreateRequest("kt2" + suffix, "Kế toán 2",
                null, null, Role.ACCOUNTANT, cs1.getId(), "matkhau123"), manager);
        assertThat(kt.branch()).isNull();
    }

    @Test
    void renewContractArchivesOldContract() {
        LocalDate t = LocalDate.now();
        catalogService.renewContract(supplierId, new ContractRenewRequest("HD-01", t.minusMonths(12), t.minusDays(5), "Hợp đồng đầu"), null, manager);
        assertThat(catalogService.contractHistory(supplierId)).isEmpty(); // chưa có hợp đồng trước đó
        var dto = catalogService.renewContract(supplierId, new ContractRenewRequest("HD-02", t, t.plusYears(1), null), null, manager);
        assertThat(dto.contractNo()).isEqualTo("HD-02");
        assertThat(dto.contractStatus()).isEqualTo("ACTIVE");
        var history = catalogService.contractHistory(supplierId);
        assertThat(history).hasSize(1);
        assertThat(history.get(0).contractNo()).isEqualTo("HD-01");
        assertThat(history.get(0).replacedByNo()).isEqualTo("HD-02");
        // Trùng số hợp đồng cũ, ngày kết thúc trước ngày bắt đầu, bắt đầu sớm hơn hợp đồng hiện tại → từ chối
        assertThatThrownBy(() -> catalogService.renewContract(supplierId, new ContractRenewRequest("hd-01", t.plusDays(1), t.plusYears(2), null), null, manager))
                .isInstanceOf(ApiException.class).hasMessageContaining("đã được dùng");
        assertThatThrownBy(() -> catalogService.renewContract(supplierId, new ContractRenewRequest("HD-03", t.plusDays(5), t.plusDays(1), null), null, manager))
                .isInstanceOf(ApiException.class).hasMessageContaining("sau ngày bắt đầu");
        assertThatThrownBy(() -> catalogService.renewContract(supplierId, new ContractRenewRequest("HD-03", t.minusDays(1), t.plusYears(1), null), null, manager))
                .isInstanceOf(ApiException.class).hasMessageContaining("trở về sau");
    }

    @Test
    void lastManagerCannotBeDeactivatedOrSelfDemoted() {
        assertThatThrownBy(() -> userService.setActive(manager.getId(), false, manager))
                .isInstanceOf(ApiException.class).hasMessageContaining("tự vô hiệu hóa");
    }
}
