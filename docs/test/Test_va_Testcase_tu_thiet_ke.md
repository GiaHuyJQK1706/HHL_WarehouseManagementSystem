# Test và Testcase tách từ tài liệu thiết kế 2.1 – 2.11

Nội dung về test, testcase và kết quả chạy thử ở giai đoạn thiết kế, tách ra để báo cáo thiết kế ngắn gọn. Dùng làm đầu vào cho bước 6 (Unit Test) và bước 7 (Integration Test); khi đó sẽ chạy lại trên code thật và cập nhật kết quả.

## 1. Ghi chú test theo mục thiết kế

| Mục nguồn | Nội dung |
|---|---|
| 2.2 DDL – kết quả chạy thử | Đã chạy thử trên PostgreSQL: tạo đủ 8 bảng và 15 index (gồm 3 unique), các CHECK hoạt động đúng (ví dụ: ghi lịch sử trạng thái 3 thiếu lý do bị chặn; chuyển đơn sang trạng thái 1 khi chưa có kho bị chặn); query BATCH-01 dùng đúng `ix_orders_batch_dispatch` (Index Only Scan). |
| 2.3 Dữ liệu test | Dữ liệu đơn hàng mẫu cho test (bước 7.2) đặt riêng ở `src/test/resources/db/testdata/`, không đưa vào migration. |
| 2.3.4 Tài khoản – kịch bản test | Đăng nhập `user03` + `K-TTT` → SYSS-2001 (user chỉ quản lý K-YL). |
| 2.7.0 Clock | Test thay bean `Clock` bằng `Clock.fixed` để thời gian cố định. |
| 2.7.11 CC-01 | CC-01: đã chạy thử trên PostgreSQL, phiên 2 gọi `pg_try_advisory_xact_lock` nhận `false`. |
| 2.7.11 CC-05 | CC-05: đã chạy thử, `SKIP LOCKED` chỉ trả các dòng không bị khóa. |
| 2.8.2 Cấu hình cho test | Profile `test` đặt `enabled: false` để test tự gọi `DispatchService.run(...)` và dùng `Clock.fixed`. |
| 2.8.4 | `WarehouseSelector` là hàm thuần nên unit test độc lập được, không cần DB/Spring. |
| 2.8.8 Hiệu năng – số đo | Đo thử thuật toán chọn kho: 100 đơn × 20 kho ≈ 0,2 ms/lượt (Java 21). |
| 2.9.2 Cấu hình cho test | Profile `test` đặt `enabled: false`, test gọi trực tiếp `ReturnService.run(...)` với `Clock.fixed` và GreenMail. |
| 2.9.6 | Bảng C-01 → C-05 đã chạy thử trên PostgreSQL 16 với 110 đơn mẫu, kết quả khớp thiết kế. |
| 2.9.6 C-03 | C-03: khi thử, F-08 chờ ~2 s rồi nhận status 4. |
| 2.9.6 C-05 | C-05: thử với K-SD, 380 + 33 → 390 = capacity. |
| 2.9.6 E-09 | E-09: thử 105 đơn → lượt 1 xử lý 100, lượt 2 xử lý 5. |
| 2.9.8 Hiệu năng – số đo | Đo thử: Q-RT-1 0,2 ms, cả T1 (kể cả kết nối psql) ≈ 50 ms. |
| 2.10.7 File test | `docs/images/b10/src/Demo.java` (10 test IM/LB/RP), `docs/images/b10/src/ScanCheck.java` (quét lại Code128 + QR từ ảnh nhãn). |

### 2.1.4 Thư viện dùng cho test

| Nhóm | Thư viện | Ghi chú |
|---|---|---|
| Test | `spring-boot-starter-test`, `spring-boot-starter-oauth2-resource-server` (test token), Testcontainers PostgreSQL image **`postgres:18`** (cùng image với compose, thiết kế 2.1.6), GreenMail | Dùng ở bước 6–7 |

### 2.3.5 Kiểm tra sau khi migrate (smoke test)

```sql
SELECT (SELECT count(*) FROM warehouse)        AS kho,        -- 20
       (SELECT sum(capacity) FROM warehouse)   AS suc_chua,   -- 5950
       (SELECT count(*) FROM fail_reason)      AS ly_do,      -- 5
       (SELECT count(*) FROM users)            AS tai_khoan,  -- 4
       (SELECT count(*) FROM user_warehouse)   AS phan_kho;   -- 30
```

Kết quả chạy thử V1 → V3 trên DB trống: đúng 20 / 5950 / 5 / 4 / 30.

### 2.10.7 Kiểm thử file (prototype)

Prototype Java 21 + Apache POI 5.4.1 + ZXing 3.5.3 (`WmsExcel.java`) đọc/ghi đúng 4 template trên, dùng lại ở bước Coding. Kết quả **10/10 PASS**; ngoài ra nhãn được in ra PDF rồi **quét lại** bằng ZXing: Code128 đọc ra `DH-261207-00001`, QR đọc ra `https://wms.example.vn/orders/DH-261207-00001`.

| # | Kiểm tra | Kết quả |
|---|---|---|
| IM-01 | File hợp lệ: 4 dòng (dòng 3, 4 là dữ liệu giả), 0 lỗi; ô Text giữ đủ `21.028761501460578`; ô số `105.7766` đọc đúng | PASS |
| IM-02 | Dòng trống bị bỏ qua; dòng lỗi báo đúng số dòng Excel (3, 5) | PASS |
| IM-03 | Nội dung "Thông tin lỗi" đúng quy tắc gộp của SRS | PASS |
| IM-04 | File lỗi giữ đủ dòng, có cột N, dòng hợp lệ để trống N | PASS |
| IM-05 | Sai dòng tiêu đề → SYSS-0012 | PASS |
| LB-01 | Mỗi đơn 1 sheet tên = mã đơn, không còn sheet `Template` | PASS |
| LB-02 | A5 + lề 1,9 / 1,4 / 0,8 cm (PDF ra 148 × 210 mm) | PASS |
| LB-03 | Mỗi sheet có 2 ảnh, không còn placeholder; quét lại Code128 + QR đúng | PASS |
| RP-01 | Report01: 1 sheet `BaoCao`, 7 ngày × 3 kho, kỳ trống = 0, tổng khớp dữ liệu | PASS |
| RP-02 | Report02: 3 sheet theo mã kho, tổng khớp, tiêu đề LD1 → LD5 | PASS |

## 2. Test case batch

### BATCH-01 Điều phối (nguồn: thiết kế 2.8)

| # | Tình huống | Kỳ vọng | Kết quả chạy thử |
|---|---|---|---|
| TC-01 | BNH nằm đúng tọa độ K-TTT | Chọn K-TTT, khoảng cách 0 | PASS |
| TC-02 | Kho gần nhất (K-TTT) hết chỗ | Chọn kho gần thứ 2 (K-MD, 2,33 km) | PASS |
| TC-03 | 2 kho cách BNH bằng nhau | Chọn mã kho nhỏ hơn (K-A) | PASS |
| TC-04 | Kho còn 1 chỗ, 2 đơn cùng vị trí | Đơn 1 vào kho đó, đơn 2 sang kho gần kế tiếp; `reserved` = 1 | PASS |
| TC-05 | Tất cả kho đầy | Đơn vào `skipped`, giữ status 0 | PASS |
| TC-06 | 100 đơn, tổng chỗ trống 30 | 30 được xếp, 70 bỏ qua, không kho nào âm | PASS |
| TC-07 | Haversine K-TTT → K-SS | ≈ 27,9 km (khớp bản đồ) | PASS |
| IT-01 | 101 đơn status 0 | Lượt 1 xử lý đúng 100 đơn cũ nhất; đơn thứ 101 ở lượt sau | Chờ bước 7 |
| IT-02 | Bấm nút khi cron đang chạy | 409 + `batch_log` SKIPPED | Đã thử khóa: phiên 2 nhận `false` |
| IT-03 | Xác nhận giao thành công trong lúc lượt chạy | `available` cuối = ban đầu − n + 1; câu đối soát `check_capacity.sql` trả rỗng | Chờ bước 7 |
| CK-01 | Đối soát sức chứa (thiết kế 2.2.6) khi dữ liệu đúng | 0 dòng | PASS (PostgreSQL, 15/12) |
| CK-02 | Giảm tay `available` của K-TTT đi 1 | 1 dòng K-TTT, `diff` = −1 | PASS (PostgreSQL, 15/12) |
| IT-04 | Khóa dòng kho bị giữ > 5s | Lượt FAILED, không đơn nào đổi trạng thái | Đã thử `lock_timeout`: lỗi 55P03 |
| IT-05 | Kiểm tra `order_history` | Mỗi đơn được xếp có đúng 1 dòng status 1, `performed_by` = system/username | Chờ bước 7 |

### BATCH-02 Hoàn hàng + mail (nguồn: thiết kế 2.9)

| # | Tình huống | Kỳ vọng | Kết quả chạy thử |
|---|---|---|---|
| M-01 | Render mẫu BNH | Nội dung khớp nguyên văn SRS, To = email BNH | PASS |
| M-02 | Render mẫu NCC | Nội dung khớp SRS, To = email NCC | PASS |
| M-03 | Dữ liệu chứa `$`, `\` | Render đúng, không lỗi regex | PASS |
| M-04 | 2 đơn | Thứ tự gửi: đơn 1 BNH, đơn 1 NCC, đơn 2 BNH, đơn 2 NCC | PASS |
| M-05 | BNH không có email | Bỏ qua BNH (`skipped = 1`), vẫn gửi NCC | PASS |
| M-06 | Mail BNH đơn 1 lỗi | `failed = 1`, 3 mail còn lại vẫn gửi | PASS |
| M-07 | SMTP sập, 50 đơn | Chỉ thử 3 lần, 100 mail tính lỗi | PASS |
| D-01 | 105 đơn đủ điều kiện + 3 đơn fail = 2 + 2 đơn status 2 | Lượt 1 lấy 100 đơn có `delivered_at` cũ nhất, đơn fail = 2 và đơn status 2 không đổi | PASS (PostgreSQL) |
| D-02 | Cộng chỗ | Mỗi kho + m; kho K-SD bị chặn ở `capacity` | PASS |
| D-03 | Lịch sử | 100 dòng `order_history` status 4, `system`, `runAt` | PASS |
| D-04 | C-01, C-02, C-03 ở 2.9.6 | Như bảng 2.9.6 | PASS |
| IT-01 | Testcontainers + GreenMail: 3 đơn → 1 lượt | 3 đơn status 4, GreenMail nhận 6 mail đúng thứ tự | Chờ bước 7 |
| IT-02 | Lỗi ở Q-RT-4 (giả lập) | Rollback, không mail nào, FAILED | Chờ bước 7 |
| IT-03 | Hai lượt cùng lúc | 1 SUCCESS, 1 SKIPPED | Chờ bước 7 |
| IT-04 | Cron | `CronExpression.parse("0 0 10-22 * * *")` cho 13 mốc từ 10:00 đến 22:00, lần kế tiếp sau 22:00 là 10:00 hôm sau | Chờ bước 6 |

## 3. Phân quyền (nguồn: thiết kế 2.11)

| # | Đầu vào (username, mã kho) | Kỳ vọng | Kết quả chạy thử trên seed V3 (PostgreSQL) |
|---|---|---|---|
| AU-01 | admin, K-SS | 200, `wh` = K-SS | Khớp |
| AU-02 | user01, K-TTT | 200, `wh` = K-TTT | Khớp |
| AU-03 | user01, `k-md` (chữ thường) | 200, `wh` = K-MD (chuyển chữ hoa) | Khớp |
| AU-04 | user01, K-YL (kho không quản lý) | 401 SYSS-2001 | Khớp |
| AU-05 | user01, K-XX (mã kho không tồn tại) | 401 SYSS-2001 | Khớp |
| AU-06 | user03, K-TTT | 401 SYSS-2001 | Khớp |
| AU-07 | nobody, K-TTT | 401 SYSS-2000 | Khớp |
| AU-08 | Gọi API-04 không có token / token hết hạn / sai chữ ký | 401 SYSS-0002 | Chờ bước 7 |
| AU-09 | user03 đăng nhập K-YL, xác nhận giao đơn thuộc K-TTT | 200 (PQ-03: không giới hạn theo kho) | Chờ bước 7 |
| AU-10 | `POST /api/auth/login`, `GET /actuator/health` không token | Không bị chặn | Chờ bước 7 |
| AU-11 | Mọi API khác (API-02 → API-13) không token | 401 | Chờ bước 7 |
| AU-12 | Token đúng chữ ký nhưng thiếu claim `uid` hoặc `wh` | 401 SYSS-0002 (validator của `NimbusJwtDecoder`) | Chờ bước 6 |
| AU-13 | Token ký bằng `JwtEncoder` lúc đăng nhập → gọi API-04 | 200, `CurrentUser` đúng `uid`, `username`, `wh` | Chờ bước 6 |
| AU-14 | Khởi động profile `prod` với `APP_PUBLIC_URL` trống / `http://localhost` / `JWT_SECRET` < 32 byte | BE không khởi động, log nêu đúng biến sai | Chờ bước 6 |

## 4. Import (nguồn: thiết kế 2.7.4, rủi ro R-01)

| # | Tình huống | Kỳ vọng | Kết quả chạy thử |
|---|---|---|---|
| IM-06 | Import 1.000 dòng hợp lệ | Ghi bằng `JdbcTemplate.batchUpdate` (10 lô × 100); 1.000 đơn + 1.000 dòng lịch sử; < 3 giây | Chờ bước 7 |
| IM-07 | Lỗi ở dòng thứ 900 khi ghi (giả lập) | Rollback toàn bộ, 0 đơn, `order_sequence` không tăng | Chờ bước 7 |


## 5. Report – giá trị biên khoảng thời gian và số kho (đầu vào task 6.1; nguồn: thiết kế 2.5.8, API-12/13, Q-09, Q-16)

Quy tắc chung: "cách nhau tối đa" = hiệu giữa 2 đầu. Theo ngày: `to − from ≤ 15` (tối đa 16 ngày dữ liệu). Theo tháng: `(năm×12 + tháng)` chênh ≤ 12 (tối đa 13 tháng dữ liệu).

| # | Kiểu | Từ | Đến | Kho | Kết quả mong đợi |
|---|---|---|---|---|---|
| RB-01 | Ngày | 01/12/2026 | 01/12/2026 | 1 | Hợp lệ, 1 ngày dữ liệu |
| RB-02 | Ngày | 01/12/2026 | 15/12/2026 | 1 | Hợp lệ (chênh 14) |
| RB-03 | Ngày | 01/12/2026 | 16/12/2026 | 1 | Hợp lệ (chênh 15, biên trên, 16 ngày dữ liệu) |
| RB-04 | Ngày | 01/12/2026 | 17/12/2026 | 1 | SYSS-0010 "Giá trị vượt quá quy định 15 ngày" (chênh 16) |
| RB-05 | Ngày | 20/11/2026 | 05/12/2026 | 1 | Hợp lệ (qua tháng, chênh 15) |
| RB-06 | Ngày | 22/12/2026 | 07/01/2027 | 1 | SYSS-0010 (qua năm, chênh 16) |
| RB-07 | Ngày | 02/12/2026 | 01/12/2026 | 1 | SYSS-0013 |
| RB-08 | Tháng | 12/2026 | 12/2026 | 1 | Hợp lệ, 1 tháng dữ liệu |
| RB-09 | Tháng | 01/2026 | 12/2026 | 1 | Hợp lệ (chênh 11) |
| RB-10 | Tháng | 01/2026 | 01/2027 | 1 | Hợp lệ (chênh 12, biên trên, 13 tháng dữ liệu) |
| RB-11 | Tháng | 01/2026 | 02/2027 | 1 | SYSS-0010 "Giá trị vượt quá quy định 12 tháng" (chênh 13) |
| RB-12 | Tháng | 12/2025 | 12/2026 | 1 | Hợp lệ (qua năm, chênh 12) |
| RB-13 | Tháng | 02/2027 | 01/2027 | 1 | SYSS-0013 |
| RB-14 | Ngày | (trống) | 01/12/2026 | 1 | SYSS-0008 |
| RB-15 | Ngày | 01/12/2026 | (trống) | 1 | SYSS-0009 |
| RB-16 | Ngày | 01/12/2026 | 05/12/2026 | 10 | Hợp lệ (biên trên số kho) |
| RB-17 | Ngày | 01/12/2026 | 05/12/2026 | 11 | SYSS-0010 "Giá trị vượt quá quy định 10 kho" |
| RB-18 | Ngày | 01/12/2026 | 05/12/2026 | 0 | SYSS-0011 |

Chạy mỗi case cho cả Report01 (API-12) và Report02 (API-13); validate ở FE và BE phải cho cùng kết quả.
