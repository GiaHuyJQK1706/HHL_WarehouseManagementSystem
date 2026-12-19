-- Thiết kế cập nhật 19/12/2026: làm rõ ý nghĩa skipped_count / error_count của batch_log.
-- Không sửa V1 vì V1 đã chạy trên DB dev (Flyway kiểm checksum).
COMMENT ON COLUMN batch_log.skipped_count IS 'DISPATCH: số đơn không còn kho trống | RETURN: số mail bỏ qua do BNH/NCC không có email';
COMMENT ON COLUMN batch_log.error_count   IS 'DISPATCH: luôn 0 | RETURN: số mail gửi lỗi';
