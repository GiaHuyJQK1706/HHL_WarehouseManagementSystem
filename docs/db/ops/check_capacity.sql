-- Đối soát sức chứa kho (vận hành). Chỉ đọc, chạy bất cứ lúc nào.
-- Quy tắc: available phải = capacity - số đơn đang chiếm chỗ (status 1 Lưu kho, 3 Giao thất bại).
-- Kết quả rỗng = khớp. Có dòng = lệch -> xem hướng dẫn sửa ở cuối file.
SELECT w.id, w.code, w.capacity, w.available,
       w.capacity - COALESCE(o.occupied, 0)               AS expected_available,
       w.available - (w.capacity - COALESCE(o.occupied, 0)) AS diff
  FROM warehouse w
  LEFT JOIN (SELECT warehouse_id, count(*) AS occupied
               FROM orders WHERE status IN (1, 3)
              GROUP BY warehouse_id) o ON o.warehouse_id = w.id
 WHERE w.available <> w.capacity - COALESCE(o.occupied, 0)
 ORDER BY w.code;

-- Sửa lệch (chỉ khi đã xác nhận nguyên nhân, ngoài giờ batch 10:00-22:00 và mốc 20 phút của BATCH-01):
-- BEGIN;
-- SELECT pg_advisory_xact_lock(hashtext('WMS_DISPATCH'));
-- SELECT pg_advisory_xact_lock(hashtext('WMS_RETURN'));
-- UPDATE warehouse w
--    SET available = GREATEST(0, w.capacity - (SELECT count(*) FROM orders o
--                                              WHERE o.warehouse_id = w.id AND o.status IN (1, 3))),
--        updated_at = now()
--  WHERE w.id = :whId;          -- từng kho lệch
-- COMMIT;
