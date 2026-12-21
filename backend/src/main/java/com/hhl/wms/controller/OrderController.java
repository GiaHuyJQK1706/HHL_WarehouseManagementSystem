package com.hhl.wms.controller;

import com.hhl.wms.common.ApiResponse;
import com.hhl.wms.common.PageResponse;
import com.hhl.wms.dto.order.OrderListItem;
import com.hhl.wms.dto.order.OrderSearchCriteria;
import com.hhl.wms.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** API đơn hàng. 5.3: API-04 danh sách đơn. */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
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
}
