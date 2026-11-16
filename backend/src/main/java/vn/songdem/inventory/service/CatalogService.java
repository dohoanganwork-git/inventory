package vn.songdem.inventory.service;

import lombok.RequiredArgsConstructor;
import org.modelmapper.ModelMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import vn.songdem.inventory.domain.*;
import vn.songdem.inventory.dto.CatalogDtos.*;
import vn.songdem.inventory.dto.CommonDtos.FileDto;
import vn.songdem.inventory.dto.CommonDtos.RefDto;
import vn.songdem.inventory.dto.CommonDtos.UserRef;
import vn.songdem.inventory.repository.*;
import vn.songdem.inventory.util.TextUtil;
import vn.songdem.inventory.web.ApiException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/** UC_07, UC_08, UC_09, UC_24 – Quản lý danh mục loại hàng, mặt hàng, nhà cung cấp. */
@Service
@RequiredArgsConstructor
public class CatalogService {
    private final CategoryRepository categoryRepository;
    private final SupplierRepository supplierRepository;
    private final SupplierContractRepository contractRepository;
    private final ItemRepository itemRepository;
    private final GoodsReceiptRepository receiptRepository;
    private final StockMovementRepository movementRepository;
    private final ItemStockRepository stockRepository;
    private final BranchRepository branchRepository;
    private final InventoryService inventoryService;
    private final FileStorageService fileStorageService;
    private final AuditService auditService;
    private final ModelMapper modelMapper;

    // ===================== Loại hàng =====================

    @Transactional(readOnly = true)
    public List<CategoryDto> listCategories(String q, Boolean active) {
        Map<String, Long> counts = itemRepository.findAll().stream()
                .collect(Collectors.groupingBy(i -> i.getCategory().getId(), Collectors.counting()));
        String nq = TextUtil.normalize(q);
        return categoryRepository.findAllByOrderByNameAsc().stream()
                .filter(c -> active == null || c.isActive() == active)
                .filter(c -> nq.isEmpty() || TextUtil.normalize(c.getName() + " " + c.getCode()).contains(nq))
                .map(c -> new CategoryDto(c.getId(), c.getCode(), c.getName(), c.getDescription(), c.isActive(),
                        counts.getOrDefault(c.getId(), 0L), c.getCreatedAt()))
                .toList();
    }

    @Transactional
    public CategoryDto createCategory(CategoryRequest req, User actor) {
        if (categoryRepository.existsByCodeIgnoreCase(req.code().trim())) {
            throw ApiException.conflict("DUPLICATE_CODE", "Mã loại hàng \"" + req.code() + "\" đã tồn tại");
        }
        Category c = new Category();
        modelMapper.map(req, c);
        c.setCode(req.code().trim().toUpperCase(Locale.ROOT));
        c.setName(req.name().trim());
        categoryRepository.save(c);
        auditService.log("CATEGORY", c.getId(), c.getCode(), "CREATE", null, c.getName(), actor);
        return new CategoryDto(c.getId(), c.getCode(), c.getName(), c.getDescription(), true, 0, c.getCreatedAt());
    }

    @Transactional
    public CategoryDto updateCategory(String id, CategoryRequest req, User actor) {
        Category c = categoryRepository.findById(id).orElseThrow(() -> ApiException.notFound("Không tìm thấy loại hàng"));
        categoryRepository.findByCodeIgnoreCase(req.code().trim()).filter(o -> !o.getId().equals(id)).ifPresent(o -> {
            throw ApiException.conflict("DUPLICATE_CODE", "Mã loại hàng \"" + req.code() + "\" đã tồn tại");
        });
        c.setCode(req.code().trim().toUpperCase(Locale.ROOT));
        c.setName(req.name().trim());
        c.setDescription(TextUtil.trimToNull(req.description()));
        auditService.log("CATEGORY", c.getId(), c.getCode(), "UPDATE", null, null, actor);
        return new CategoryDto(c.getId(), c.getCode(), c.getName(), c.getDescription(), c.isActive(),
                itemRepository.countByCategoryId(id), c.getCreatedAt());
    }

    @Transactional
    public void setCategoryActive(String id, boolean active, User actor) {
        Category c = categoryRepository.findById(id).orElseThrow(() -> ApiException.notFound("Không tìm thấy loại hàng"));
        c.setActive(active);
        auditService.log("CATEGORY", c.getId(), c.getCode(), active ? "ACTIVATE" : "DEACTIVATE", null, null, actor);
    }

    // ===================== Nhà cung cấp =====================

    public static String contractStatus(Supplier s) {
        if (s.getContractEnd() == null) return s.getContractNo() == null ? "NONE" : "ACTIVE";
        LocalDate today = LocalDate.now();
        if (s.getContractEnd().isBefore(today)) return "EXPIRED";
        if (!s.getContractEnd().isAfter(today.plusDays(30))) return "EXPIRING";
        return "ACTIVE";
    }

    private SupplierDto toDto(Supplier s, long itemCount, BigDecimal openDebt) {
        return new SupplierDto(s.getId(), s.getCode(), s.getName(), s.getContactName(), s.getPhone(), s.getEmail(),
                s.getAddress(), s.getTaxCode(), s.getPaymentMethod(), s.getBankAccount(), s.getContractNo(),
                s.getContractStart(), s.getContractEnd(), s.getContractNote(), contractStatus(s),
                FileDto.of(s.getContractFile()), s.isActive(), itemCount, openDebt, s.getCreatedAt());
    }

    @Transactional(readOnly = true)
    public List<SupplierDto> listSuppliers(String q, Boolean active, boolean withValues, String branchId) {
        Map<String, Long> counts = itemRepository.findAll().stream().filter(i -> i.getSupplier() != null)
                .collect(Collectors.groupingBy(i -> i.getSupplier().getId(), Collectors.counting()));
        Map<String, BigDecimal> debts = new HashMap<>();
        if (withValues) {
            for (GoodsReceipt r : receiptRepository.findOpenDebts(branchId)) {
                debts.merge(r.getSupplier().getId(), r.getRemainingAmount(), BigDecimal::add);
            }
        }
        String nq = TextUtil.normalize(q);
        return supplierRepository.findAllByOrderByNameAsc().stream()
                .filter(s -> active == null || s.isActive() == active)
                .filter(s -> nq.isEmpty() || TextUtil.normalize(String.join(" ", s.getName(), s.getCode(),
                        Objects.toString(s.getContactName(), ""), Objects.toString(s.getPhone(), ""),
                        Objects.toString(s.getContractNo(), ""))).contains(nq))
                .map(s -> toDto(s, counts.getOrDefault(s.getId(), 0L), withValues ? debts.getOrDefault(s.getId(), BigDecimal.ZERO) : null))
                .toList();
    }

    @Transactional(readOnly = true)
    public SupplierDto getSupplier(String id, boolean withValues, String branchId) {
        Supplier s = supplierRepository.findById(id).orElseThrow(() -> ApiException.notFound("Không tìm thấy nhà cung cấp"));
        BigDecimal debt = null;
        if (withValues) {
            debt = receiptRepository.findOpenDebts(branchId).stream().filter(r -> r.getSupplier().getId().equals(id))
                    .map(GoodsReceipt::getRemainingAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
        return toDto(s, itemRepository.countBySupplierId(id), debt);
    }

    private void applySupplier(Supplier s, SupplierRequest req) {
        if (req.contractStart() != null && req.contractEnd() != null && req.contractEnd().isBefore(req.contractStart())) {
            throw ApiException.badRequest("Ngày kết thúc hợp đồng phải sau ngày bắt đầu");
        }
        s.setCode(req.code().trim().toUpperCase(Locale.ROOT));
        s.setName(req.name().trim());
        s.setContactName(TextUtil.trimToNull(req.contactName()));
        s.setPhone(TextUtil.trimToNull(req.phone()));
        s.setEmail(TextUtil.trimToNull(req.email()));
        s.setAddress(TextUtil.trimToNull(req.address()));
        s.setTaxCode(TextUtil.trimToNull(req.taxCode()));
        s.setPaymentMethod(TextUtil.trimToNull(req.paymentMethod()));
        s.setBankAccount(TextUtil.trimToNull(req.bankAccount()));
        s.setContractNo(TextUtil.trimToNull(req.contractNo()));
        s.setContractStart(req.contractStart());
        s.setContractEnd(req.contractEnd());
        s.setContractNote(TextUtil.trimToNull(req.contractNote()));
    }

    @Transactional
    public SupplierDto createSupplier(SupplierRequest req, MultipartFile contractFile, User actor) {
        if (supplierRepository.existsByCodeIgnoreCase(req.code().trim())) {
            throw ApiException.conflict("DUPLICATE_CODE", "Mã nhà cung cấp \"" + req.code() + "\" đã tồn tại");
        }
        Supplier s = new Supplier();
        applySupplier(s, req);
        if (contractFile != null && !contractFile.isEmpty()) {
            s.setContractFile(fileStorageService.store(contractFile, FileStorageService.DOCUMENT_EXT, "Tệp hợp đồng", "CONTRACT", actor));
        }
        supplierRepository.save(s);
        auditService.log("SUPPLIER", s.getId(), s.getCode(), "CREATE", null, s.getName(), actor);
        return toDto(s, 0, BigDecimal.ZERO);
    }

    @Transactional
    public SupplierDto updateSupplier(String id, SupplierRequest req, MultipartFile contractFile, User actor) {
        Supplier s = supplierRepository.findById(id).orElseThrow(() -> ApiException.notFound("Không tìm thấy nhà cung cấp"));
        supplierRepository.findByCodeIgnoreCase(req.code().trim()).filter(o -> !o.getId().equals(id)).ifPresent(o -> {
            throw ApiException.conflict("DUPLICATE_CODE", "Mã nhà cung cấp \"" + req.code() + "\" đã tồn tại");
        });
        applySupplier(s, req);
        if (contractFile != null && !contractFile.isEmpty()) {
            s.setContractFile(fileStorageService.store(contractFile, FileStorageService.DOCUMENT_EXT, "Tệp hợp đồng", "CONTRACT", actor));
        }
        auditService.log("SUPPLIER", s.getId(), s.getCode(), "UPDATE", null, null, actor);
        return toDto(s, itemRepository.countBySupplierId(id), null);
    }

    /**
     * Gia hạn hợp đồng: lưu hợp đồng hiện tại vào lịch sử rồi lập hợp đồng mới cho nhà cung cấp.
     * Hợp đồng mới phải có số khác các hợp đồng đã có và bắt đầu không sớm hơn hợp đồng hiện tại.
     */
    @Transactional
    public SupplierDto renewContract(String id, ContractRenewRequest req, MultipartFile contractFile, User actor) {
        Supplier s = supplierRepository.findById(id).orElseThrow(() -> ApiException.notFound("Không tìm thấy nhà cung cấp"));
        if (!s.isActive()) throw ApiException.badRequest("Nhà cung cấp đã ngừng hợp tác, hãy hợp tác lại trước khi gia hạn hợp đồng");
        String no = req.contractNo().trim();
        if (!req.contractEnd().isAfter(req.contractStart())) throw ApiException.badRequest("Ngày kết thúc phải sau ngày bắt đầu");
        if (s.getContractNo() != null && s.getContractNo().equalsIgnoreCase(no)
                || contractRepository.existsBySupplierIdAndContractNoIgnoreCase(id, no)) {
            throw ApiException.conflict("DUPLICATE_CONTRACT", "Số hợp đồng \"" + no + "\" đã được dùng cho nhà cung cấp này");
        }
        if (s.getContractStart() != null && req.contractStart().isBefore(s.getContractStart())) {
            throw ApiException.badRequest("Hợp đồng mới phải bắt đầu từ ngày " + SalesService.fmt(s.getContractStart()) + " trở về sau");
        }
        String old = s.getContractNo();
        if (old != null || s.getContractStart() != null || s.getContractEnd() != null || s.getContractFile() != null) {
            SupplierContract h = new SupplierContract();
            h.setSupplier(s);
            h.setContractNo(old);
            h.setContractStart(s.getContractStart());
            h.setContractEnd(s.getContractEnd());
            h.setContractNote(s.getContractNote());
            h.setContractFile(s.getContractFile());
            h.setReplacedByNo(no);
            h.setArchivedBy(actor);
            contractRepository.save(h);
        }
        s.setContractNo(no);
        s.setContractStart(req.contractStart());
        s.setContractEnd(req.contractEnd());
        s.setContractNote(TextUtil.trimToNull(req.contractNote()));
        s.setContractFile(contractFile != null && !contractFile.isEmpty()
                ? fileStorageService.store(contractFile, FileStorageService.DOCUMENT_EXT, "Tệp hợp đồng", "CONTRACT", actor) : null);
        auditService.log("SUPPLIER", s.getId(), s.getCode(), "RENEW_CONTRACT", null,
                (old == null ? "Lập hợp đồng " : "Gia hạn hợp đồng " + old + " → ") + no + " (" + SalesService.fmt(req.contractStart())
                        + " – " + SalesService.fmt(req.contractEnd()) + ")", actor);
        return toDto(s, itemRepository.countBySupplierId(id), null);
    }

    @Transactional(readOnly = true)
    public List<ContractHistoryDto> contractHistory(String id) {
        return contractRepository.findHistory(id).stream().map(c -> new ContractHistoryDto(c.getId(), c.getContractNo(),
                c.getContractStart(), c.getContractEnd(), c.getContractNote(), FileDto.of(c.getContractFile()), c.getReplacedByNo(),
                UserRef.of(c.getArchivedBy()), c.getArchivedAt())).toList();
    }

    @Transactional
    public void setSupplierActive(String id, boolean active, User actor) {
        Supplier s = supplierRepository.findById(id).orElseThrow(() -> ApiException.notFound("Không tìm thấy nhà cung cấp"));
        s.setActive(active);
        auditService.log("SUPPLIER", s.getId(), s.getCode(), active ? "ACTIVATE" : "DEACTIVATE", null, null, actor);
    }

    // ===================== Mặt hàng =====================

    private static BigDecimal cost(Item i) {
        return i.getLastCost() == null ? BigDecimal.ZERO : i.getLastCost();
    }

    private static BranchStockDto stockDto(ItemStock s, boolean withValues) {
        return new BranchStockDto(s.getBranch().getId(), s.getBranch().getCode(), s.getBranch().getName(), s.getCurrentStock(),
                s.getMinStock(), s.getMaxStock(), s.stockStatus(),
                withValues ? cost(s.getItem()).multiply(BigDecimal.valueOf(s.getCurrentStock())) : null);
    }

    /**
     * @param stocks tồn kho của mặt hàng trong phạm vi xem
     * @param branchId cơ sở đang xem; null = tổng các cơ sở
     */
    public ItemDto toDto(Item i, List<ItemStock> stocks, String branchId, boolean withValues) {
        List<BranchStockDto> list = stocks.stream().map(s -> stockDto(s, withValues)).toList();
        int current, min;
        Integer max;
        String status;
        if (branchId != null) {
            ItemStock s = stocks.stream().filter(x -> x.getBranch().getId().equals(branchId)).findFirst().orElse(null);
            current = s == null ? 0 : s.getCurrentStock();
            min = s == null ? 0 : s.getMinStock();
            max = s == null ? null : s.getMaxStock();
            status = s == null ? "LOW" : s.stockStatus();
        } else {
            current = stocks.stream().mapToInt(ItemStock::getCurrentStock).sum();
            min = stocks.stream().mapToInt(ItemStock::getMinStock).sum();
            max = null;
            status = stocks.stream().anyMatch(x -> "LOW".equals(x.stockStatus())) ? "LOW"
                    : stocks.stream().anyMatch(x -> "OVER".equals(x.stockStatus())) ? "OVER" : "NORMAL";
        }
        return new ItemDto(i.getId(), i.getCode(), i.getPosCode(), i.getName(), i.getUnit(),
                RefDto.of(i.getCategory()), RefDto.of(i.getSupplier()), min, max, current,
                withValues ? cost(i) : null, i.getSalePrice(),
                withValues ? cost(i).multiply(BigDecimal.valueOf(current)) : null,
                status, i.isActive(), i.getCreatedAt(), list);
    }

    /** Tồn kho của các mặt hàng trong phạm vi, nhóm theo mặt hàng. */
    private Map<String, List<ItemStock>> stocksByItem(String branchId) {
        Map<String, List<ItemStock>> m = new HashMap<>();
        for (ItemStock s : stockRepository.findAllWithRefs(branchId)) {
            m.computeIfAbsent(s.getItem().getId(), k -> new ArrayList<>()).add(s);
        }
        return m;
    }

    @Transactional(readOnly = true)
    public List<ItemDto> listItems(String q, String categoryId, String supplierId, Boolean active, String stockStatus,
                                   boolean withValues, String branchId) {
        String nq = TextUtil.normalize(q);
        Map<String, List<ItemStock>> stocks = stocksByItem(branchId);
        return itemRepository.findAllWithRefs().stream()
                .filter(i -> active == null || i.isActive() == active)
                .filter(i -> categoryId == null || categoryId.isBlank() || i.getCategory().getId().equals(categoryId))
                .filter(i -> supplierId == null || supplierId.isBlank() || (i.getSupplier() != null && i.getSupplier().getId().equals(supplierId)))
                .filter(i -> nq.isEmpty() || TextUtil.normalize(i.getName() + " " + i.getCode() + " " + i.getPosCode()).contains(nq))
                .map(i -> toDto(i, stocks.getOrDefault(i.getId(), List.of()), branchId, withValues))
                .filter(d -> stockStatus == null || stockStatus.isBlank() || d.stockStatus().equals(stockStatus))
                .toList();
    }

    @Transactional(readOnly = true)
    public ItemDto getItem(String id, boolean withValues, String branchId) {
        Item i = findItem(id);
        List<ItemStock> stocks = stockRepository.findByItem(id).stream()
                .filter(s -> branchId == null || s.getBranch().getId().equals(branchId)).toList();
        return toDto(i, stocks, branchId, withValues);
    }

    @Transactional(readOnly = true)
    public List<MovementDto> movements(String itemId, String branchId) {
        return movementRepository.findByItem(itemId, branchId).stream()
                .map(m -> new MovementDto(m.getId(), m.getBranch().getCode(), m.getType().name(), m.getQuantityChange(),
                        m.getStockBefore(), m.getStockAfter(), m.getMovementDate(), m.getRefType(), m.getRefId(), m.getRefCode(),
                        m.getNote(), m.getCreatedBy() == null ? null : m.getCreatedBy().getFullName(), m.getCreatedAt()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BranchDto> branches() {
        return branchRepository.findAllByOrderByCodeAsc().stream().map(BranchDto::of).toList();
    }

    public Item findItem(String id) {
        return itemRepository.findById(id).orElseThrow(() -> ApiException.notFound("Không tìm thấy mặt hàng"));
    }

    private static void checkThreshold(Integer min, Integer max) {
        if (min != null && max != null && max > 0 && max <= min) {
            throw ApiException.badRequest("Mức tồn tối đa phải lớn hơn mốc cảnh báo tồn thấp");
        }
    }

    private void applyItem(Item i, ItemRequest req, String selfId) {
        String code = req.code().trim().toUpperCase(Locale.ROOT);
        String pos = req.posCode().trim();
        itemRepository.findByCodeIgnoreCase(code).filter(o -> !o.getId().equals(selfId)).ifPresent(o -> {
            throw ApiException.conflict("DUPLICATE_CODE", "Mã hàng \"" + code + "\" đã tồn tại");
        });
        itemRepository.findByPosCodeIgnoreCase(pos).filter(o -> !o.getId().equals(selfId)).ifPresent(o -> {
            throw ApiException.conflict("DUPLICATE_POS_CODE", "Mã POS \"" + pos + "\" đã được dùng cho mặt hàng \"" + o.getName() + "\"");
        });
        Category c = categoryRepository.findById(req.categoryId())
                .orElseThrow(() -> ApiException.badRequest("Loại hàng chưa tồn tại, vui lòng thêm loại hàng trước"));
        if (!c.isActive() && (i.getCategory() == null || !i.getCategory().getId().equals(c.getId()))) {
            throw ApiException.badRequest("Loại hàng \"" + c.getName() + "\" đã ngừng sử dụng");
        }
        Supplier s = null;
        if (req.supplierId() != null && !req.supplierId().isBlank()) {
            s = supplierRepository.findById(req.supplierId())
                    .orElseThrow(() -> ApiException.badRequest("Nhà cung cấp chưa tồn tại, vui lòng thêm nhà cung cấp trước"));
        }
        i.setCode(code);
        i.setPosCode(pos);
        i.setName(req.name().trim());
        i.setUnit(req.unit().trim());
        i.setCategory(c);
        i.setSupplier(s);
        i.setSalePrice(req.salePrice() == null ? BigDecimal.ZERO : req.salePrice());
    }

    /** UC_07 – Thêm mặt hàng: dùng chung cho các cơ sở, tạo tồn kho 0 và mốc cảnh báo cho từng cơ sở. */
    @Transactional
    public ItemDto createItem(ItemRequest req, User actor) {
        Map<String, BranchThreshold> byBranch = new HashMap<>();
        if (req.thresholds() != null) req.thresholds().forEach(t -> byBranch.put(t.branchId(), t));
        if (byBranch.isEmpty() && req.minStock() == null) throw ApiException.badRequest("Vui lòng nhập mốc cảnh báo tồn thấp");
        checkThreshold(req.minStock(), req.maxStock());
        byBranch.values().forEach(t -> checkThreshold(t.minStock(), t.maxStock()));
        Item i = new Item();
        applyItem(i, req, null);
        itemRepository.save(i);
        for (Branch b : branchRepository.findByActiveTrueOrderByCodeAsc()) {
            BranchThreshold t = byBranch.get(b.getId());
            ItemStock st = new ItemStock();
            st.setBranch(b);
            st.setItem(i);
            st.setMinStock(t != null ? t.minStock() : req.minStock() == null ? 0 : req.minStock());
            Integer max = t != null ? t.maxStock() : req.maxStock();
            st.setMaxStock(max == null || max == 0 ? null : max);
            stockRepository.save(st);
        }
        auditService.log("ITEM", i.getId(), i.getCode(), "CREATE", null, i.getName(), actor);
        return getItem(i.getId(), true, actor.getBranch() == null ? null : actor.getBranch().getId());
    }

    /** UC_08 – Sửa mặt hàng; mốc cảnh báo (nếu gửi) áp dụng cho cơ sở của người sửa. */
    @Transactional
    public ItemDto updateItem(String id, ItemRequest req, User actor) {
        Item i = findItem(id);
        applyItem(i, req, id);
        String detail = null;
        if (actor.getBranch() != null && req.minStock() != null) {
            checkThreshold(req.minStock(), req.maxStock());
            ItemStock st = inventoryService.stockFor(actor.getBranch(), i);
            if (st.getMinStock() != req.minStock()) {
                detail = "Mốc cảnh báo tại " + actor.getBranch().getCode() + ": " + st.getMinStock() + " → " + req.minStock();
            }
            st.setMinStock(req.minStock());
            st.setMaxStock(req.maxStock() == null || req.maxStock() == 0 ? null : req.maxStock());
        }
        auditService.log("ITEM", i.getId(), i.getCode(), "UPDATE", null, detail, actor);
        return getItem(id, true, actor.getBranch() == null ? null : actor.getBranch().getId());
    }

    /** UC_08 – Ngừng sử dụng mặt hàng (cảnh báo nếu còn tồn ở bất kỳ cơ sở nào). */
    @Transactional
    public ItemDto setItemActive(String id, boolean active, boolean confirm, User actor) {
        Item i = findItem(id);
        List<ItemStock> stocks = stockRepository.findByItem(id);
        int total = stocks.stream().mapToInt(ItemStock::getCurrentStock).sum();
        if (!active && total != 0 && !confirm) {
            String where = stocks.stream().filter(s -> s.getCurrentStock() != 0)
                    .map(s -> s.getBranch().getCode() + ": " + s.getCurrentStock()).reduce((x, y) -> x + ", " + y).orElse("");
            throw ApiException.conflict("NEED_CONFIRM", "Mặt hàng \"" + i.getName() + "\" vẫn còn tồn kho (" + where + " " + i.getUnit()
                    + "). Bạn có chắc muốn ngừng sử dụng?");
        }
        if (active && !i.getCategory().isActive()) {
            throw ApiException.badRequest("Loại hàng của mặt hàng này đang ngừng sử dụng");
        }
        i.setActive(active);
        auditService.log("ITEM", i.getId(), i.getCode(), active ? "ACTIVATE" : "DEACTIVATE", null,
                "Tồn kho tại thời điểm: " + total, actor);
        return getItem(id, true, actor.getBranch() == null ? null : actor.getBranch().getId());
    }

    /** UC_24 – Thiết lập mốc cảnh báo tồn thấp tại cơ sở của Quản lý. */
    @Transactional
    public ItemDto updateThreshold(String id, ThresholdRequest req, User actor) {
        Item i = findItem(id);
        Branch b = actor.getBranch();
        if (b == null) throw ApiException.forbidden("Chỉ Quản lý của cơ sở được thiết lập mốc cảnh báo");
        checkThreshold(req.minStock(), req.maxStock());
        ItemStock st = inventoryService.stockFor(b, i);
        String detail = b.getCode() + " – mốc tồn thấp: " + st.getMinStock() + " → " + req.minStock();
        st.setMinStock(req.minStock());
        st.setMaxStock(req.maxStock() == null || req.maxStock() == 0 ? null : req.maxStock());
        auditService.log("ITEM", i.getId(), i.getCode(), "THRESHOLD", null, detail, actor);
        return getItem(id, true, b.getId());
    }
}
