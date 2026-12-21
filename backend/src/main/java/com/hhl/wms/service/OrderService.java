package com.hhl.wms.service;

import com.hhl.wms.common.ApiResponse.FieldErrorItem;
import com.hhl.wms.common.BusinessException;
import com.hhl.wms.common.ErrorCode;
import com.hhl.wms.common.PageResponse;
import com.hhl.wms.dto.order.OrderListItem;
import com.hhl.wms.dto.order.OrderSearchCriteria;
import com.hhl.wms.repository.OrderQueryRepository;
import com.hhl.wms.repository.OrderQueryRepository.Filter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Nghiệp vụ đơn hàng. 5.3: F-02 danh sách đơn. */
@Service
public class OrderService {

    private final OrderQueryRepository orderQuery;
    private final WarehouseCodeCache warehouseCodes;

    public OrderService(OrderQueryRepository orderQuery, WarehouseCodeCache warehouseCodes) {
        this.orderQuery = orderQuery;
        this.warehouseCodes = warehouseCodes;
    }

    /**
     * F-02. Đếm trước (Q-LS-1); không có đơn thì không chạy Q-LS-2. {@code page} vượt số trang trả
     * {@code items} rỗng, không báo lỗi.
     */
    @Transactional(readOnly = true)
    public PageResponse<OrderListItem> search(OrderSearchCriteria c) {
        Filter filter =
                new Filter(
                        c.orderCodeKeyword(),
                        c.phoneKeyword(),
                        c.statuses(),
                        toWarehouseIds(c.warehouseCodes()));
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
