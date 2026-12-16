-- =====================================================================
-- WMS - V3: Tài khoản cố định  |  Thiết kế 2.3
-- SRS: chưa có chức năng thêm/sửa tài khoản -> cấu hình sẵn trong DB.
-- Mật khẩu lưu BCrypt (cost 10), tương thích Spring BCryptPasswordEncoder.
--   admin  / Admin@123 : toàn bộ 20 kho
--   user01 / User@123  : K-TTT, K-ND, K-LH, K-MD   (Cầu Giấy - Đống Đa)
--   user02 / User@123  : K-TD, K-LD, K-KG, K-HVT, K-YX (Hoàng Mai - Thanh Trì)
--   user03 / User@123  : K-YL                       (1 kho, test case đơn kho)
-- CHÚ Ý: mật khẩu chỉ dùng cho dev/test. Môi trường prod phải đổi
-- password_hash bằng script riêng, không commit mật khẩu thật.
-- =====================================================================

INSERT INTO users (username, password_hash, full_name) VALUES
    ('admin',  '$2a$10$tW.0mwDO8NhDaVaZyuAhp.C99/XMygxDtA1ESHlTNqQKDB1pDINXa', 'Quản trị hệ thống'),
    ('user01', '$2a$10$I0qrjus.IQwyzw5JVpjyCutBwmJBmTWcl9iE2gmywpBMOz1EPrggy', 'Nhân viên kho 01'),
    ('user02', '$2a$10$I0qrjus.IQwyzw5JVpjyCutBwmJBmTWcl9iE2gmywpBMOz1EPrggy', 'Nhân viên kho 02'),
    ('user03', '$2a$10$I0qrjus.IQwyzw5JVpjyCutBwmJBmTWcl9iE2gmywpBMOz1EPrggy', 'Nhân viên kho 03');

-- admin: tất cả kho
INSERT INTO user_warehouse (user_id, warehouse_id)
SELECT u.id, w.id FROM users u CROSS JOIN warehouse w WHERE u.username = 'admin';

-- user01..03: theo danh sách mã kho
INSERT INTO user_warehouse (user_id, warehouse_id)
SELECT u.id, w.id
FROM (VALUES ('user01', 'K-TTT'), ('user01', 'K-ND'), ('user01', 'K-LH'), ('user01', 'K-MD'),
             ('user02', 'K-TD'),  ('user02', 'K-LD'), ('user02', 'K-KG'), ('user02', 'K-HVT'), ('user02', 'K-YX'),
             ('user03', 'K-YL')) AS m(username, wh_code)
JOIN users u     ON u.username = m.username
JOIN warehouse w ON w.code     = m.wh_code;
