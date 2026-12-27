package com.hhl.wms.dto.order;

import java.time.OffsetDateTime;

/** API-07 response: đơn sau khi xác nhận giao. {@code status} là 2 hoặc 3. */
public record DeliveryResponse(
        String orderCode,
        int status,
        String statusName,
        OffsetDateTime deliveredAt,
        int failCount) {}
