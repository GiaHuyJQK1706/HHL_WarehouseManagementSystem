package com.hhl.wms.service;

import com.hhl.wms.common.ApiResponse.FieldErrorItem;
import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.common.HistoryEntry;
import com.hhl.wms.common.OrderCodeGenerator;
import com.hhl.wms.common.OrderHistoryWriter;
import com.hhl.wms.dto.order.DeliveryRequest;
import com.hhl.wms.dto.order.DeliveryResponse;
import com.hhl.wms.entity.OrderStatus;
import com.hhl.wms.repository.DeliveryRepository;
import com.hhl.wms.repository.DeliveryRepository.LockedOrder;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** F-08 Xác nhận giao hàng thành công / thất bại (thiết kế 2.7.8, FR-08, BR-06). */
@Service
public class DeliveryService {

    private final DeliveryRepository deliveries;
    private final OrderHistoryWriter historyWriter;
    private final WarehouseCapacityService capacity;
    private final Clock clock;

    public DeliveryService(
            DeliveryRepository deliveries,
            OrderHistoryWriter historyWriter,
            WarehouseCapacityService capacity,
            Clock clock) {
        this.deliveries = deliveries;
        this.historyWriter = historyWriter;
        this.capacity = capacity;
        this.clock = clock;
    }

    /**
     * Chuyển đơn 1/3 → 2 (thành công) hoặc 3 (thất bại). Đơn, lịch sử và số chỗ kho nằm trong 1
     * transaction: lỗi ở bước nào thì cả 3 cùng rollback.
     *
     * <p>An toàn khi chạy đồng thời:
     *
     * <ul>
     *   <li>Khóa đơn <b>rồi mới</b> kiểm trạng thái. Hai người cùng xác nhận 1 đơn, hoặc BATCH-02
     *       vừa hoàn đơn đó, thì người sau chờ rồi thấy trạng thái mới → SYSS-1101; kho không bị
     *       cộng chỗ 2 lần (CC-04, CC-06).
     *   <li>Thứ tự khóa đơn → kho, giống BATCH-01 và BATCH-02, nên không deadlock (I-5).
     *   <li>{@code now} lấy <b>sau khi có khóa</b>: nếu lấy trước rồi mới chờ, lần giao ghi sau lại
     *       mang giờ sớm hơn lần ghi trước, làm lịch sử (xếp theo thời gian) bị đảo thứ tự.
     * </ul>
     *
     * @throws BusinessException 400 mã lý do không tồn tại, 404 SYSS-1100, 409 SYSS-1101
     */
    @Transactional
    public DeliveryResponse confirm(String orderCode, DeliveryRequest req, String username) {
        if (req.failed() && !deliveries.failReasonExists(req.failReasonCode())) {
            throw unknownFailReason();
        }
        LockedOrder order = lock(orderCode);
        if (!order.status().canConfirmDelivery()) {
            throw BusinessException.invalidOrderStatus();
        }

        OffsetDateTime now = OffsetDateTime.now(clock);
        long orderId = order.id();
        long warehouseId = order.warehouseId(); // status 1, 3 luôn có kho (ck_orders_wh_required)
        OrderStatus result = req.failed() ? OrderStatus.FAILED : OrderStatus.DELIVERED;

        int failCount = deliveries.updateResult(orderId, result, now);
        historyWriter.write(
                req.failed()
                        ? HistoryEntry.failed(
                                orderId, warehouseId, req.failReasonCode(), username, now)
                        : HistoryEntry.delivered(orderId, warehouseId, username, now));
        // Giao thất bại thì hàng vẫn nằm ở kho, không trả chỗ (BR-06).
        if (!req.failed()) {
            capacity.release(warehouseId, 1, now);
        }
        return new DeliveryResponse(orderCode, result.value(), result.label(), now, failCount);
    }

    /** Mã sai định dạng thì chắc chắn không có đơn, không cần truy vấn DB (giống F-06). */
    private LockedOrder lock(String orderCode) {
        if (!OrderCodeGenerator.isValid(orderCode)) {
            throw BusinessException.orderNotFound();
        }
        return deliveries.lockByCode(orderCode).orElseThrow(BusinessException::orderNotFound);
    }

    private static BusinessException unknownFailReason() {
        ErrorCode code = ErrorCode.SYSS_0005;
        return new BusinessException(ErrorCode.SYSS_0002, HttpStatus.BAD_REQUEST)
                .withErrors(
                        List.of(new FieldErrorItem("failReasonCode", code.code(), code.message())));
    }
}
