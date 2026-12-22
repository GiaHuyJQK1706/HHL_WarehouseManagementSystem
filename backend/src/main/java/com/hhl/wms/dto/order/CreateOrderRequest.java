package com.hhl.wms.dto.order;

import com.hhl.wms.common.validation.PartyInput;
import com.hhl.wms.common.validation.ValidParty;

/**
 * Body của API-05 {@code POST /api/orders}: NCC và BNH cùng cấu trúc. Quy tắc từng field ở {@link
 * com.hhl.wms.common.validation.OrderInputValidator} (dùng chung với import), lỗi gắn vào {@code
 * supplier.x} / {@code receiver.x}.
 */
public record CreateOrderRequest(
        @ValidParty PartyInput supplier, @ValidParty PartyInput receiver) {}
