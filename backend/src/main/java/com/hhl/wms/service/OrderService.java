package com.hhl.wms.service;

import com.hhl.wms.common.ApiResponse.FieldErrorItem;
import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.common.HistoryEntry;
import com.hhl.wms.common.OrderCodeGenerator;
import com.hhl.wms.common.OrderHistoryWriter;
import com.hhl.wms.common.PageResponse;
import com.hhl.wms.common.validation.PartyInput;
import com.hhl.wms.dto.order.CreateOrderRequest;
import com.hhl.wms.dto.order.CreateOrderResponse;
import com.hhl.wms.dto.order.OrderDetail;
import com.hhl.wms.dto.order.OrderListItem;
import com.hhl.wms.dto.order.OrderSearchCriteria;
import com.hhl.wms.entity.OrderStatus;
import com.hhl.wms.repository.OrderCommandRepository;
import com.hhl.wms.repository.OrderCommandRepository.NewOrder;
import com.hhl.wms.repository.OrderQueryRepository;
import com.hhl.wms.repository.OrderQueryRepository.Filter;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Nghiệp vụ đơn hàng: F-02 danh sách đơn (5.3), F-03 tạo đơn (5.4), F-06 chi tiết đơn (5.6). */
@Service
public class OrderService {

    /** Định dạng mã đơn {@code DH-yyMMdd-XXXXX} (AD-04). */
    private static final Pattern ORDER_CODE = Pattern.compile("^DH-\\d{6}-\\d{5}$");

    private final OrderQueryRepository orderQuery;
    private final OrderCommandRepository orderCommand;
    private final WarehouseCodeCache warehouseCodes;
    private final OrderCodeGenerator codeGenerator;
    private final OrderHistoryWriter historyWriter;
    private final Clock clock;

    public OrderService(
            OrderQueryRepository orderQuery,
            OrderCommandRepository orderCommand,
            WarehouseCodeCache warehouseCodes,
            OrderCodeGenerator codeGenerator,
            OrderHistoryWriter historyWriter,
            Clock clock) {
        this.orderQuery = orderQuery;
        this.orderCommand = orderCommand;
        this.warehouseCodes = warehouseCodes;
        this.codeGenerator = codeGenerator;
        this.historyWriter = historyWriter;
        this.clock = clock;
    }

    /**
     * F-03 tạo đơn, 1 transaction. Input đã qua {@code @Valid} ở controller (bước 1).
     *
     * <ol>
     *   <li>{@code now} lấy 1 lần từ {@link Clock} (giờ VN): dùng chung cho ngày của mã đơn, {@code
     *       created_at} và lịch sử, để 3 giá trị luôn khớp nhau.
     *   <li>Sinh mã (Q-CR-1). UPSERT khóa dòng {@code order_sequence} của ngày đến khi commit; quá
     *       99.999 đơn/ngày → 400 SYSS-0010 và rollback toàn bộ.
     *   <li>Insert đơn trạng thái 0, chưa có kho (Q-CR-2), rồi ghi lịch sử trạng thái 0 (Q-CR-3).
     * </ol>
     */
    @Transactional
    public CreateOrderResponse create(CreateOrderRequest req, String username) {
        OffsetDateTime now = OffsetDateTime.now(clock);
        String orderCode = codeGenerator.next(now.toLocalDate());
        // Lưu bản đã trim (validator cũng đánh giá trên bản trim) để độ dài trong DB khớp lúc kiểm.
        PartyInput supplier = req.supplier().normalized();
        PartyInput receiver = req.receiver().normalized();

        long orderId =
                orderCommand.insertNew(new NewOrder(orderCode, supplier, receiver), now, username);
        historyWriter.write(HistoryEntry.created(orderId, username, now));

        OrderStatus status = OrderStatus.NEW;
        return new CreateOrderResponse(orderCode, now, status.value(), status.label());
    }

    /**
     * F-02. Đếm trước (Q-LS-1); không có đơn thì không chạy Q-LS-2. {@code page} vượt số trang trả
     * {@code items} rỗng, không báo lỗi.
     */
    @Transactional(readOnly = true)
    public PageResponse<OrderListItem> search(OrderSearchCriteria c) {
        Filter filter =
                new Filter(
                        c.orderCode(), c.phone(), c.statuses(), toWarehouseIds(c.warehouseCodes()));
        int page = c.pageOrDefault();
        int size = c.sizeOrDefault();

        long total = orderQuery.count(filter);
        List<OrderListItem> items =
                total == 0 || (long) (page - 1) * size >= total
                        ? List.of()
                        : orderQuery.findPage(filter, page, size);
        return PageResponse.of(items, page, size, total);
    }

    /**
     * F-06. Mã sai định dạng (gõ tay trên URL) hoặc không có trong DB → 404 SYSS-1100; sai định
     * dạng thì không truy vấn DB.
     *
     * <p>{@code REPEATABLE_READ}: đơn và lịch sử đọc bằng 2 câu SQL. Ở mức mặc định, batch hoặc
     * người khác đổi trạng thái giữa 2 câu sẽ làm trạng thái đơn lệch với dòng lịch sử mới nhất.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OrderDetail getDetail(String orderCode) {
        if (!ORDER_CODE.matcher(orderCode).matches()) {
            throw BusinessException.orderNotFound();
        }
        return orderQuery.findDetail(orderCode).orElseThrow(BusinessException::orderNotFound);
    }

    /**
     * Đổi mã kho → id qua cache (F-02 bước 2). Mã không tồn tại → 400 SYSS-0002 + errors[]
     * SYSS-0005 cho từng phần tử, field dạng {@code warehouseCodes[i]}. Mã so sánh không phân biệt
     * hoa thường.
     */
    private List<Long> toWarehouseIds(List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        List<FieldErrorItem> errors = new ArrayList<>();
        for (int i = 0; i < codes.size(); i++) {
            String code = codes.get(i) == null ? "" : codes.get(i).strip().toUpperCase(Locale.ROOT);
            var id = warehouseCodes.idOf(code);
            if (id.isPresent()) {
                ids.add(id.get());
            } else {
                errors.add(
                        new FieldErrorItem(
                                "warehouseCodes[" + i + "]",
                                ErrorCode.SYSS_0005.code(),
                                ErrorCode.SYSS_0005.message()));
            }
        }
        if (!errors.isEmpty()) {
            throw new BusinessException(ErrorCode.SYSS_0002, HttpStatus.BAD_REQUEST)
                    .withErrors(errors);
        }
        return ids;
    }
}
