package com.hhl.wms.dto.dispatch;

import java.time.OffsetDateTime;

/**
 * {@code data} của API-10: kết quả 1 lượt điều phối.
 *
 * @param totalCount số đơn trạng thái 0 lấy ra trong lượt (≤ 100)
 * @param assignedCount số đơn đã xếp kho
 * @param skippedCount số đơn không còn kho trống, giữ trạng thái 0
 */
public record DispatchResult(
        long batchLogId,
        int totalCount,
        int assignedCount,
        int skippedCount,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt) {}
