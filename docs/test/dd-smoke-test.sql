\set ON_ERROR_STOP 1
BEGIN;
INSERT INTO order_sequence (seq_date, last_value) VALUES (DATE '2026-12-03', 6)
ON CONFLICT (seq_date) DO UPDATE SET last_value = order_sequence.last_value + 6, updated_at = now()
RETURNING last_value;
INSERT INTO orders (order_code, status, supplier_name, supplier_address, supplier_phone, supplier_email, supplier_lat, supplier_lon,
  receiver_name, receiver_address, receiver_phone, receiver_email, receiver_lat, receiver_lon, created_at, created_by)
SELECT format('DH-261203-%s', lpad(g::text,5,'0')), 0, 'NCC '||g, 'Địa chỉ NCC', '0000000103', 'ncc@example.com', 21.0, 105.8,
  'BNH '||g, 'Địa chỉ BNH', '000000020'||g, 'bnh@example.com', 21.027 + g*0.001, 105.785, timestamptz '2026-12-03 08:00+07' + g*interval '1 min', 'user01'
FROM generate_series(1,6) g;
INSERT INTO order_history (order_id, warehouse_id, status, fail_reason_code, performed_by, performed_at)
SELECT id, NULL, 0, NULL, created_by, created_at FROM orders WHERE order_code = ANY(ARRAY['DH-261203-00001','DH-261203-00002','DH-261203-00003','DH-261203-00004','DH-261203-00005','DH-261203-00006']);
COMMIT;
SELECT id, username, full_name FROM users WHERE username = 'user01';
SELECT w.code, w.name FROM user_warehouse uw JOIN warehouse w ON w.id = uw.warehouse_id WHERE uw.user_id = 2 ORDER BY w.code;
BEGIN;
SELECT pg_try_advisory_xact_lock(hashtext('WMS_DISPATCH')) AS locked;
SELECT count(*) FROM (SELECT id FROM orders WHERE status = 0 ORDER BY created_at, id LIMIT 100 FOR UPDATE SKIP LOCKED) x;
UPDATE orders SET status = 1, warehouse_id = 1, stored_at = now(), updated_at = now() WHERE id = ANY(ARRAY[1,2,3,4,5,6]::bigint[]) AND status = 0;
INSERT INTO order_history (order_id, warehouse_id, status, fail_reason_code, performed_by, performed_at)
SELECT id, warehouse_id, 1, NULL, 'system', stored_at FROM orders WHERE id = ANY(ARRAY[1,2,3,4,5,6]::bigint[]);
SELECT id, available FROM warehouse WHERE id = ANY(ARRAY[1]::bigint[]) ORDER BY id FOR UPDATE;
UPDATE warehouse SET available = available - 6, updated_at = now() WHERE id = 1 AND available >= 6;
COMMIT;
BEGIN;
SELECT id, status, warehouse_id, fail_count FROM orders WHERE order_code = 'DH-261203-00004' FOR UPDATE;
UPDATE orders SET status = 2, delivered_at = now(), updated_at = now() WHERE id = 4;
INSERT INTO order_history (order_id, warehouse_id, status, fail_reason_code, performed_by, performed_at) VALUES (4, 1, 2, NULL, 'user01', now());
SELECT available FROM warehouse WHERE id = 1 FOR UPDATE;
UPDATE warehouse SET available = LEAST(capacity, available + 1), updated_at = now() WHERE id = 1;
COMMIT;
DO $$ BEGIN FOR i IN 1..3 LOOP
  UPDATE orders SET status = 3, delivered_at = now() - (10-i)*interval '1 hour', fail_count = fail_count + 1, updated_at = now() WHERE id IN (1,2,3);
  INSERT INTO order_history (order_id, warehouse_id, status, fail_reason_code, performed_by, performed_at)
  SELECT id, 1, 3, 'LD'||i, 'user01', now() - (10-i)*interval '1 hour' FROM orders WHERE id IN (1,2,3);
END LOOP; END $$;
BEGIN;
SELECT pg_try_advisory_xact_lock(hashtext('WMS_RETURN')) AS locked;
SELECT o.id, o.order_code, o.warehouse_id, o.fail_count FROM orders o WHERE o.status = 3 AND o.fail_count >= 3 ORDER BY o.delivered_at, o.id LIMIT 100 FOR UPDATE SKIP LOCKED;
UPDATE orders SET status = 4, returned_at = now(), updated_at = now() WHERE id = ANY(ARRAY[1,2,3]::bigint[]) AND status = 3;
INSERT INTO order_history (order_id, warehouse_id, status, fail_reason_code, performed_by, performed_at)
SELECT id, warehouse_id, 4, NULL, 'system', returned_at FROM orders WHERE id = ANY(ARRAY[1,2,3]::bigint[]);
SELECT id, available FROM warehouse WHERE id = ANY(ARRAY[1]::bigint[]) ORDER BY id FOR UPDATE;
UPDATE warehouse SET available = LEAST(capacity, available + 3), updated_at = now() WHERE id = 1;
COMMIT;
SELECT code, capacity, available FROM warehouse WHERE id = 1;
SELECT count(*) FROM orders o LEFT JOIN warehouse w ON w.id = o.warehouse_id
 WHERE o.order_code ILIKE '%' || '2612' || '%' AND (o.supplier_phone LIKE '%' || '9876' || '%' OR o.receiver_phone LIKE '%' || '9876' || '%')
   AND o.status = ANY(ARRAY[2,4]::smallint[]) AND w.code = ANY(ARRAY['K-TTT','K-ND']);
SELECT h.performed_at::timestamp(0), h.status, w.code AS warehouse_code, h.fail_reason_code, fr.description, h.performed_by
  FROM order_history h LEFT JOIN warehouse w ON w.id = h.warehouse_id LEFT JOIN fail_reason fr ON fr.code = h.fail_reason_code
 WHERE h.order_id = 1 ORDER BY h.performed_at DESC, h.id DESC;
WITH p AS (
  SELECT gs::date AS period_start, (gs + interval '1 day')::date AS period_end
    FROM generate_series(DATE '2026-12-01', DATE '2026-12-04', interval '1 day') gs)
SELECT w.code, p.period_start, count(o.id) AS total
  FROM warehouse w CROSS JOIN p
  LEFT JOIN orders o ON o.warehouse_id = w.id
       AND o.stored_at >= p.period_start::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh'
       AND o.stored_at <  p.period_end::timestamp   AT TIME ZONE 'Asia/Ho_Chi_Minh'
 WHERE w.code = ANY(ARRAY['K-TTT','K-ND'])
 GROUP BY w.code, p.period_start ORDER BY w.code, p.period_start;
WITH p AS (
  SELECT gs::date AS period_start, (gs + interval '1 month')::date AS period_end
    FROM generate_series(DATE '2026-11-01', DATE '2026-12-01', interval '1 month') gs)
SELECT w.code, p.period_start,
       count(h.id) FILTER (WHERE h.status = 2) AS success, count(h.id) FILTER (WHERE h.status = 3) AS failed,
       count(h.id) FILTER (WHERE h.fail_reason_code = 'LD1') AS ld1, count(h.id) FILTER (WHERE h.fail_reason_code = 'LD2') AS ld2,
       count(h.id) FILTER (WHERE h.fail_reason_code = 'LD3') AS ld3
  FROM warehouse w CROSS JOIN p
  LEFT JOIN order_history h ON h.warehouse_id = w.id AND h.status IN (2, 3)
       AND h.performed_at >= p.period_start::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh'
       AND h.performed_at <  p.period_end::timestamp   AT TIME ZONE 'Asia/Ho_Chi_Minh'
 WHERE w.code = ANY(ARRAY['K-TTT','K-ND'])
 GROUP BY w.code, p.period_start ORDER BY w.code, p.period_start;
