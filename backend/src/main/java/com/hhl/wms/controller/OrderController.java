package com.hhl.wms.controller;

import com.hhl.wms.common.ApiResponse;
import com.hhl.wms.common.PageResponse;
import com.hhl.wms.dto.order.CreateOrderRequest;
import com.hhl.wms.dto.order.CreateOrderResponse;
import com.hhl.wms.dto.order.DeliveryRequest;
import com.hhl.wms.dto.order.DeliveryResponse;
import com.hhl.wms.dto.order.OrderDetail;
import com.hhl.wms.dto.order.OrderListItem;
import com.hhl.wms.dto.order.OrderSearchCriteria;
import com.hhl.wms.security.CurrentUser;
import com.hhl.wms.service.DeliveryService;
import com.hhl.wms.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API đơn hàng: API-04 danh sách (5.3), API-05 tạo đơn (5.4), API-06 chi tiết (5.6), API-07 xác
 * nhận giao (5.8).
 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;
    private final DeliveryService deliveryService;

    public OrderController(OrderService orderService, DeliveryService deliveryService) {
        this.orderService = orderService;
        this.deliveryService = deliveryService;
    }

    /**
     * API-04. {@code @ModelAttribute} bind query string vào record (constructor binding); sai kiểu
     * (vd. {@code page=abc}) cũng thành lỗi field → 400 SYSS-0002 + errors[].
     */
    @GetMapping
    public ApiResponse<PageResponse<OrderListItem>> search(
            @Valid @ModelAttribute OrderSearchCriteria criteria) {
        return ApiResponse.ok(orderService.search(criteria));
    }

    /**
     * API-05. Lỗi field (A-06, trả tất cả) do {@code @ValidParty} kiểm trước khi vào service, nên
     * request sai không mở transaction. Người tạo lấy từ JWT, không nhận từ body.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CreateOrderResponse> create(
            @Valid @RequestBody CreateOrderRequest request,
            @AuthenticationPrincipal CurrentUser user) {
        return ApiResponse.ok(orderService.create(request, user.username()));
    }

    /** API-06: thông tin đơn + lịch sử. Không có đơn → 404 SYSS-1100. */
    @GetMapping("/{orderCode}")
    public ApiResponse<OrderDetail> detail(@PathVariable String orderCode) {
        return ApiResponse.ok(orderService.getDetail(orderCode));
    }

    /**
     * API-07: xác nhận giao thành công / thất bại. Không có đơn → 404 SYSS-1100; đơn không ở trạng
     * thái 1 hoặc 3 → 409 SYSS-1101.
     */
    @PostMapping("/{orderCode}/delivery")
    public ApiResponse<DeliveryResponse> confirmDelivery(
            @PathVariable String orderCode,
            @Valid @RequestBody DeliveryRequest request,
            @AuthenticationPrincipal CurrentUser user) {
        return ApiResponse.ok(deliveryService.confirm(orderCode, request, user.username()));
    }
}
