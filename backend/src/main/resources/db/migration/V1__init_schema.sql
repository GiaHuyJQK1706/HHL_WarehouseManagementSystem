-- =====================================================================
-- WMS - V1: Khởi tạo schema (PostgreSQL)  |  Thiết kế 2.2
-- Quy ước: snake_case, PK surrogate BIGINT IDENTITY, thời gian TIMESTAMPTZ
-- (múi giờ hiển thị Asia/Ho_Chi_Minh). "order"/"user" là từ khóa SQL
-- nên bảng đặt tên orders / users.
-- =====================================================================

CREATE EXTENSION IF NOT EXISTS pg_trgm;   -- tìm kiếm tương đối LIKE '%x%'

-- 1. Kho hàng (master data) ------------------------------------------
CREATE TABLE warehouse (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    code            VARCHAR(10)      NOT NULL,
    name            VARCHAR(100)     NOT NULL,
    address         VARCHAR(255)     NOT NULL,
    latitude        DOUBLE PRECISION NOT NULL,
    longitude       DOUBLE PRECISION NOT NULL,
    capacity        INTEGER          NOT NULL,
    available       INTEGER          NOT NULL,
    created_at      TIMESTAMPTZ      NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ      NOT NULL DEFAULT now(),
    CONSTRAINT uq_warehouse_code      UNIQUE (code),
    CONSTRAINT ck_warehouse_lat       CHECK (latitude  BETWEEN -90  AND 90),
    CONSTRAINT ck_warehouse_lon       CHECK (longitude BETWEEN -180 AND 180),
    CONSTRAINT ck_warehouse_capacity  CHECK (capacity > 0),
    CONSTRAINT ck_warehouse_available CHECK (available BETWEEN 0 AND capacity)
);
COMMENT ON TABLE  warehouse           IS 'Danh sách 20 kho (SRS III.1)';
COMMENT ON COLUMN warehouse.capacity  IS 'Sức chứa tối đa (số đơn)';
COMMENT ON COLUMN warehouse.available IS 'Số chỗ còn trống: -1 khi 0->1, +1 khi 1/3->2 hoặc 3->4';

-- 2. Tài khoản --------------------------------------------------------
CREATE TABLE users (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    username        VARCHAR(50)  NOT NULL,
    password_hash   VARCHAR(100) NOT NULL,
    full_name       VARCHAR(100) NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT uq_users_username UNIQUE (username)
);
COMMENT ON COLUMN users.password_hash IS 'BCrypt (cost 10)';

-- 3. Phân kho cho user (n-n) ------------------------------------------
CREATE TABLE user_warehouse (
    user_id         BIGINT      NOT NULL REFERENCES users(id)     ON DELETE CASCADE,
    warehouse_id    BIGINT      NOT NULL REFERENCES warehouse(id),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_user_warehouse PRIMARY KEY (user_id, warehouse_id)
);
CREATE INDEX ix_user_warehouse_wh ON user_warehouse (warehouse_id);

-- 4. Lý do giao thất bại (master data) -------------------------------
CREATE TABLE fail_reason (
    code            VARCHAR(10)  PRIMARY KEY,
    description     VARCHAR(200) NOT NULL,
    sort_order      SMALLINT     NOT NULL
);

-- 5. Đơn hàng ---------------------------------------------------------
CREATE TABLE orders (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_code        VARCHAR(15)      NOT NULL,
    status            SMALLINT         NOT NULL DEFAULT 0,
    warehouse_id      BIGINT           REFERENCES warehouse(id),
    -- Nhà cung cấp (NCC)
    supplier_name     VARCHAR(50)      NOT NULL,
    supplier_address  VARCHAR(200)     NOT NULL,
    supplier_phone    VARCHAR(11)      NOT NULL,
    supplier_email    VARCHAR(50),
    supplier_lat      DOUBLE PRECISION NOT NULL,
    supplier_lon      DOUBLE PRECISION NOT NULL,
    -- Bên nhận hàng (BNH)
    receiver_name     VARCHAR(50)      NOT NULL,
    receiver_address  VARCHAR(200)     NOT NULL,
    receiver_phone    VARCHAR(11)      NOT NULL,
    receiver_email    VARCHAR(50),
    receiver_lat      DOUBLE PRECISION NOT NULL,
    receiver_lon      DOUBLE PRECISION NOT NULL,
    -- Mốc thời gian & bộ đếm
    created_at        TIMESTAMPTZ      NOT NULL,
    stored_at         TIMESTAMPTZ,
    delivered_at      TIMESTAMPTZ,
    fail_count        SMALLINT         NOT NULL DEFAULT 0,
    returned_at       TIMESTAMPTZ,
    created_by        VARCHAR(50)      NOT NULL,
    updated_at        TIMESTAMPTZ      NOT NULL DEFAULT now(),
    CONSTRAINT uq_orders_code        UNIQUE (order_code),
    CONSTRAINT ck_orders_code_fmt    CHECK (order_code ~ '^DH-[0-9]{6}-[0-9]{5}$'),
    CONSTRAINT ck_orders_status      CHECK (status BETWEEN 0 AND 4),
    CONSTRAINT ck_orders_sup_phone   CHECK (supplier_phone ~ '^[0-9]{1,11}$'),
    CONSTRAINT ck_orders_rcv_phone   CHECK (receiver_phone ~ '^[0-9]{1,11}$'),
    CONSTRAINT ck_orders_sup_lat     CHECK (supplier_lat BETWEEN -90  AND 90),
    CONSTRAINT ck_orders_sup_lon     CHECK (supplier_lon BETWEEN -180 AND 180),
    CONSTRAINT ck_orders_rcv_lat     CHECK (receiver_lat BETWEEN -90  AND 90),
    CONSTRAINT ck_orders_rcv_lon     CHECK (receiver_lon BETWEEN -180 AND 180),
    CONSTRAINT ck_orders_fail_count  CHECK (fail_count >= 0),
    CONSTRAINT ck_orders_wh_required CHECK (status = 0 OR warehouse_id IS NOT NULL)
);
COMMENT ON COLUMN orders.status       IS '0 Mới | 1 Lưu kho | 2 Giao thành công | 3 Giao thất bại | 4 Hoàn hàng';
COMMENT ON COLUMN orders.delivered_at IS 'Thời điểm xác nhận giao gần nhất (thành công hoặc thất bại)';

-- Danh sách: lọc kho/trạng thái, sắp xếp ngày tạo giảm dần
CREATE INDEX ix_orders_wh_status_created ON orders (warehouse_id, status, created_at DESC);
CREATE INDEX ix_orders_created           ON orders (created_at DESC);
-- Tìm kiếm tương đối mã đơn / SĐT NCC / SĐT BNH
CREATE INDEX ix_orders_code_trgm         ON orders USING gin (order_code     gin_trgm_ops);
CREATE INDEX ix_orders_sup_phone_trgm    ON orders USING gin (supplier_phone gin_trgm_ops);
CREATE INDEX ix_orders_rcv_phone_trgm    ON orders USING gin (receiver_phone gin_trgm_ops);
-- BATCH-01: đơn mới theo ngày tạo tăng dần
CREATE INDEX ix_orders_batch_dispatch    ON orders (created_at, id) WHERE status = 0;
-- BATCH-02: đơn thất bại >= 3 lần theo ngày giao tăng dần
CREATE INDEX ix_orders_batch_return      ON orders (delivered_at, id) WHERE status = 3 AND fail_count >= 3;
-- REPORT-01: số đơn lưu kho theo kho + ngày lưu kho
CREATE INDEX ix_orders_report_stored     ON orders (warehouse_id, stored_at) WHERE stored_at IS NOT NULL;

-- 6. Lịch sử đơn ------------------------------------------------------
CREATE TABLE order_history (
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id          BIGINT      NOT NULL REFERENCES orders(id),
    warehouse_id      BIGINT      REFERENCES warehouse(id),
    status            SMALLINT    NOT NULL,
    fail_reason_code  VARCHAR(10) REFERENCES fail_reason(code),
    performed_by      VARCHAR(50) NOT NULL,
    performed_at      TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_history_status CHECK (status BETWEEN 0 AND 4),
    CONSTRAINT ck_history_reason CHECK ((status = 3) = (fail_reason_code IS NOT NULL))
);
COMMENT ON COLUMN order_history.performed_by IS 'username hoặc ''system'' (batch)';

-- Chi tiết đơn: lịch sử mới nhất trước
CREATE INDEX ix_history_order       ON order_history (order_id, performed_at DESC, id DESC);
-- REPORT-02: số lượt giao thành công/thất bại theo kho + ngày
CREATE INDEX ix_history_report_dlv  ON order_history (warehouse_id, performed_at)
    INCLUDE (status, fail_reason_code) WHERE status IN (2, 3);

-- 7. Sequence mã đơn theo ngày (DH-yyMMdd-XXXXX) ---------------------
CREATE TABLE order_sequence (
    seq_date    DATE        PRIMARY KEY,
    last_value  INTEGER     NOT NULL,
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_order_seq_range CHECK (last_value BETWEEN 1 AND 99999)
);
COMMENT ON TABLE order_sequence IS 'Lấy số: INSERT .. ON CONFLICT (seq_date) DO UPDATE SET last_value = last_value + 1 RETURNING last_value';

-- 8. Nhật ký batch ----------------------------------------------------
CREATE TABLE batch_log (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_name        VARCHAR(30)  NOT NULL,
    trigger_type    VARCHAR(10)  NOT NULL,
    triggered_by    VARCHAR(50)  NOT NULL,
    status          VARCHAR(10)  NOT NULL,
    started_at      TIMESTAMPTZ  NOT NULL,
    finished_at     TIMESTAMPTZ,
    total_count     INTEGER      NOT NULL DEFAULT 0,
    success_count   INTEGER      NOT NULL DEFAULT 0,
    skipped_count   INTEGER      NOT NULL DEFAULT 0,
    error_count     INTEGER      NOT NULL DEFAULT 0,
    message         TEXT,
    CONSTRAINT ck_batch_job     CHECK (job_name IN ('DISPATCH', 'RETURN')),
    CONSTRAINT ck_batch_trigger CHECK (trigger_type IN ('SCHEDULE', 'MANUAL')),
    CONSTRAINT ck_batch_status  CHECK (status IN ('RUNNING', 'SUCCESS', 'FAILED', 'SKIPPED'))
);
COMMENT ON COLUMN batch_log.skipped_count IS 'DISPATCH: số đơn không còn kho trống | SKIPPED: lượt bị bỏ do lượt khác đang chạy';
COMMENT ON COLUMN batch_log.error_count   IS 'RETURN: số mail gửi lỗi';
CREATE INDEX ix_batch_log_job_started ON batch_log (job_name, started_at DESC);
