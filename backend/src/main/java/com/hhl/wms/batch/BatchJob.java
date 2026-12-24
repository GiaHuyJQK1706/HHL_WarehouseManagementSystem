package com.hhl.wms.batch;

/** Tên batch, lưu ở {@code batch_log.job_name}. */
public enum BatchJob {
    /** BATCH-01 Điều phối đơn. */
    DISPATCH,
    /** BATCH-02 Hoàn hàng. */
    RETURN
}
