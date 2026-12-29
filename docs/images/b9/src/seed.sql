-- 105 đơn đủ điều kiện (status 3, fail>=3) + 3 đơn fail=2 + 2 đơn status 2; kho 1,2,3
INSERT INTO orders (order_code,status,warehouse_id,supplier_name,supplier_address,supplier_phone,supplier_email,supplier_lat,supplier_lon,
  receiver_name,receiver_address,receiver_phone,receiver_email,receiver_lat,receiver_lon,created_at,created_by,stored_at,delivered_at,fail_count)
SELECT 'DH-261204-'||lpad(g::text,5,'0'), 3, 1+(g%3), 'NCC '||g, 'Địa chỉ NCC '||g, '0000000100', CASE WHEN g=7 THEN NULL ELSE 'ncc'||g||'@example.com' END, 21.0,105.8,
  'BNH '||g, 'Địa chỉ BNH '||g, '0000000200', CASE WHEN g=5 THEN NULL ELSE 'bnh'||g||'@example.com' END, 21.03,105.78,
  timestamptz '2026-12-01 08:00+07', 'admin', timestamptz '2026-12-01 08:20+07',
  timestamptz '2026-12-03 08:00+07' + ((200-g)||' minutes')::interval, 3 + (g%2)
FROM generate_series(1,105) g;
INSERT INTO orders (order_code,status,warehouse_id,supplier_name,supplier_address,supplier_phone,supplier_lat,supplier_lon,
  receiver_name,receiver_address,receiver_phone,receiver_lat,receiver_lon,created_at,created_by,stored_at,delivered_at,fail_count)
SELECT 'DH-261204-'||lpad(g::text,5,'0'), CASE WHEN g<=203 THEN 3 ELSE 2 END, 1, 'NCC','A','0000000100',21,105.8,'BNH','B','0000000200',21,105.8,
  timestamptz '2026-12-01 08:00+07','admin',timestamptz '2026-12-01 08:20+07', timestamptz '2026-12-01 09:00+07', CASE WHEN g<=203 THEN 2 ELSE 3 END
FROM generate_series(201,205) g;
-- sức chứa đang bị chiếm: trừ đúng số đơn đang nằm kho (status 1/3)
UPDATE warehouse w SET available = capacity - (SELECT count(*) FROM orders o WHERE o.warehouse_id=w.id AND o.status IN (1,3));
-- kho 2 đặt sát trần để kiểm tra LEAST
UPDATE warehouse SET available = capacity - 10 WHERE id = 2;
