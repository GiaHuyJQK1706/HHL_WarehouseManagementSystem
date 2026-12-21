package com.hhl.wms.dto.order;

import java.time.OffsetDateTime;

/** {@code data} của API-05: mã đơn vừa sinh (FE hiện trong toast SYSS-0001). */
public record CreateOrderResponse(
        String orderCode, OffsetDateTime createdAt, int status, String statusName) {}
