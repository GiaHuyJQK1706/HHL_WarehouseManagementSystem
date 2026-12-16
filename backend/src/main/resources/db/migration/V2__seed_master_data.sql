-- =====================================================================
-- WMS - V2: Master data  |  Thiết kế 2.3
-- 20 kho (SRS III.1, tổng sức chứa 5.950) + lý do giao thất bại LD1–LD5
-- available khởi tạo = capacity (BR-04)
-- =====================================================================

INSERT INTO warehouse (code, name, address, latitude, longitude, capacity, available) VALUES
    ('K-TTT', 'Kho Tôn Thất Thuyết', 'Số 7 Tôn Thất Thuyết, Gần Tòa Án Nhân Dân quận Cầu Giấy, Hà Nội', 21.027661501460578, 105.78492171249927, 300, 300),
    ('K-SD', 'Kho Sơn Đồng', '111 thôn Rô, Sơn Đồng, Hoài Đức, Hà Nội', 21.046154996720368, 105.70200275897638, 390, 390),
    ('K-YL', 'Kho Ỷ Lan', '360 đường Ỷ Lan, Đặng Xá, Gia Lâm, Hà Nội', 21.023106432235874, 105.96294146676955, 500, 500),
    ('K-TD', 'Kho Trương Định', 'Số 585, Trương Định, Thịnh Liệt, Hoàng Mai, Hà Nội', 20.98128284900327, 105.84550713675242, 250, 250),
    ('K-LD', 'Kho Linh Đàm', 'số A2 TT2, Bắc Linh Đàm, Phố Linh Đàm, P. Đại Kim, Hoàng Mai, Hà Nội', 20.971184735638236, 105.82831235657186, 270, 270),
    ('K-KG', 'Kho Kim Giang', 'Số 160, đường Kim Giang, phường Đại Kim, quận Hoàng Mai, thành phố Hà Nội', 20.98062832680405, 105.81780459434461, 330, 330),
    ('K-ND', 'Kho Nghĩa Đô', 'Số 29, đường Nghĩa Đô, phường Nghĩa Đô, quận Cầu Giấy, thành phố Hà Nội', 21.048788959669587, 105.79544506176323, 240, 240),
    ('K-HVT', 'Kho Hoàng Văn Thái', 'Số 146 Hoàng Văn Thái, phường Khương Mai, quận Thanh Xuân, thành phố Hà Nội', 20.996219822727173, 105.82990221274233, 180, 180),
    ('K-LT', 'Kho La Thành', 'Số 120, La Thành, phường Ô Chợ Dừa, Đống Đa, Hà Nội', 21.020123768288737, 105.8281049198806, 260, 260),
    ('K-AC', 'Kho Âu Cơ', '213 Âu Cơ, Quảng An, Tây Hồ, Hà Nội', 21.065802561955337, 105.82819945764042, 380, 380),
    ('K-DN', 'Kho Dương Nội', 'B46, Khu tái định cư Dương Nội, phường Dương Nội, quận Hà Đông, Hà Nội', 20.973489305204232, 105.74921957095043, 420, 420),
    ('K-YX', 'Kho Yên Xá', 'Lô L20 Yên Xá, xã Tân Triều, huyện Thanh Trì, thành phố Hà Nội', 20.964689069809115, 105.7946162170381, 380, 380),
    ('K-PNL', 'Kho Phạm Ngũ Lão', 'Số 4, Phạm Ngũ Lão, phường Phan Chu Trinh, quận Hoàn Kiếm, thành phố Hà Nội', 21.024150312713907, 105.85905078795756, 210, 210),
    ('K-ML2', 'Kho Mê Linh 2', 'Thôn Do Hạ, xã Tiền Phong, huyện Mê Linh, thành phố Hà Nội', 21.155274008283367, 105.76666379547012, 320, 320),
    ('K-PK', 'Kho Phùng Khoang', 'Số 28 lô 2, Ngõ 67 Phùng Khoang, phường Trung Văn, quận Từ Liêm, thành phố Hà Nội', 20.9869047111767, 105.79327224960747, 110, 110),
    ('K-MD', 'Kho Miếu Đầm', 'Số 30 Miếu Đầm, Mễ Trì, Từ Liêm, Hà Nội', 21.006967212035708, 105.78155270366291, 180, 180),
    ('K-XL', 'Kho Xuân La', 'Số 340, đường Lạc Long Quân, phường Xuân La, quận Tây Hồ, thành phố Hà Nội', 21.06436040973613, 105.81002883224086, 270, 270),
    ('K-LH', 'Kho Láng Hạ', 'Số 103, Láng Hạ, phường Láng Hạ, quận Đống Đa, thành phố Hà Nội', 21.013300833374203, 105.81329616510386, 220, 220),
    ('K-XP', 'Kho Xuân Phương', '345 Xuân Phương, phường Xuân Phương, quận Nam Từ Liêm', 21.030689150865776, 105.73974958339308, 360, 360),
    ('K-SS', 'Kho Sóc Sơn', 'Số 156, Phố Mã, Phù Linh, Sóc Sơn, Hà Nội', 21.270158427648912, 105.85541352650213, 380, 380);

INSERT INTO fail_reason (code, description, sort_order) VALUES
    ('LD1', 'Khách hàng vắng, hẹn giao sau', 1),
    ('LD2', 'Không liên hệ được với khách hàng', 2),
    ('LD3', 'Từ chối nhận vì hàng không như mô tả', 3),
    ('LD4', 'Từ chối nhận vì kiện hàng rách/móp', 4),
    ('LD5', 'Lý do khác', 5);
