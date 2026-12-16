-- Mô phỏng T1 của ReturnService (runAt cố định 2026-12-04 10:00 +07)
\set runAt '''2026-12-04 10:00:00+07'''
BEGIN;
SET LOCAL lock_timeout = '5s'; SET LOCAL statement_timeout = '60s';
SELECT pg_try_advisory_xact_lock(hashtext('WMS_RETURN')) AS got_lock \gset
\echo got_lock=:got_lock
CREATE TEMP TABLE picked ON COMMIT DROP AS
SELECT id, order_code, warehouse_id, fail_count, delivered_at FROM orders
 WHERE status = 3 AND fail_count >= 3 ORDER BY delivered_at, id LIMIT 100 FOR UPDATE SKIP LOCKED;
SELECT count(*) AS picked, min(order_code) first_code, (array_agg(order_code ORDER BY delivered_at,id))[1:3] AS first3 FROM picked;
UPDATE orders o SET status = 4, returned_at = :runAt, updated_at = :runAt FROM picked p WHERE o.id = p.id AND o.status = 3;
INSERT INTO order_history (order_id, warehouse_id, status, fail_reason_code, performed_by, performed_at)
SELECT id, warehouse_id, 4, NULL, 'system', :runAt FROM picked ORDER BY delivered_at, id;
-- release theo id kho tăng dần
SELECT w.id, w.code, w.available AS before, m.n FROM warehouse w JOIN (SELECT warehouse_id, count(*) n FROM picked GROUP BY 1) m ON m.warehouse_id = w.id ORDER BY w.id FOR UPDATE OF w;
UPDATE warehouse w SET available = LEAST(w.capacity, w.available + m.n), updated_at = :runAt
  FROM (SELECT warehouse_id, count(*) n FROM picked GROUP BY 1) m WHERE w.id = m.warehouse_id;
COMMIT;
