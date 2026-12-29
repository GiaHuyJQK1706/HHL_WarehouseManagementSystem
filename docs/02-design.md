# Thiết kế hệ thống WMS – Mục 2.1 đến 2.11

Các điểm mơ hồ của SRS được xử lý theo giả định ở mục 1.7 (Q-01 → Q-17) của tài liệu phân tích yêu cầu. Mentor đã đồng ý áp dụng các giả định này (review 15/12/2026). Ký hiệu **[GĐ]** đánh dấu điểm là giả định của thiết kế, SRS không quy định; khi code và test vẫn áp dụng như quy tắc bắt buộc (ví dụ mail hoàn hàng luôn gửi BNH trước, NCC sau).

## 2.1 Thiết kế kiến trúc tổng thể

### 2.1.1 Sơ đồ kiến trúc

![Kiến trúc tổng thể và tương tác giữa các thành phần](images/2.1-architecture.png)

Hệ thống theo mô hình **3 tầng**: Vue 3 SPA **chạy trong trình duyệt** (Nginx chỉ phục vụ file tĩnh và chuyển tiếp `/api/**`), Backend Spring Boot cung cấp **REST API**, dữ liệu lưu ở **PostgreSQL**. Backend là một khối duy nhất (modular monolith) chia package theo chức năng. Trong Backend, request đi **một chiều** Security → Controller → Service → Repository; Scheduler, Excel và Mail là thành phần phụ trợ chạy cùng tiến trình. Chỉ Nginx mở ra ngoài, BE và DB chỉ truy cập trong mạng Docker.

**Bảng tương tác (theo số trên sơ đồ)**

| # | Từ → Đến | Cách giao tiếp | Dữ liệu trao đổi | Khi nào |
|---|---|---|---|---|
| 1 | Trình duyệt → Nginx | HTTPS GET | `index.html`, JS, CSS của SPA | Mở web lần đầu, tải lại trang |
| 2 | API client (Axios) → Nginx | HTTPS, REST `/api/**`, header `Authorization: Bearer <JWT>` (trừ đăng nhập) | JSON; `multipart/form-data` khi import | Mọi thao tác trên SCR-01 → SCR-05 |
| 3 | Nginx → trình duyệt (phản hồi) | HTTPS | JSON `{code, message, data, errors}` hoặc file `.xlsx` (stream). 401 → FE xóa token, về `/login?redirect=…` | Kết thúc mỗi request |
| 4 | Nginx → Security Filter (BE) | HTTP nội bộ `proxy_pass wms-be:8080`, giữ nguyên header và body | Request gốc | Mọi request `/api/**` |
| 5 | Security Filter → Controller | Gọi trong JVM | `CurrentUser(uid, username, wh)` lấy từ JWT | Token hợp lệ hoặc API `permitAll`. Sai/thiếu token → trả 401 SYSS-0002 ngay, không vào Controller |
| 6 | Controller → Service | Gọi Java | DTO đã validate + `username` (ghi `created_by`, `performed_by`) | Sau Bean Validation. DTO sai → 400 + `errors[]`, không vào Service |
| 7 | Service → Repository | Gọi Java trong transaction `@Transactional` | Entity, tham số truy vấn | Mỗi nghiệp vụ; lỗi nghiệp vụ → `BusinessException` → rollback → `GlobalExceptionHandler` trả mã SYSS |
| 8 | Repository → PostgreSQL | JDBC qua HikariCP | SQL (JPA, `JdbcTemplate`, native SQL), `FOR UPDATE` (đơn), `FOR NO KEY UPDATE` (kho), advisory lock | Mọi đọc/ghi dữ liệu |
| 9 | Service → Excel | Gọi Java | Đọc file upload (import); ghi workbook từ template classpath, trả stream (file lỗi, nhãn, report) | F-04, F-07, F-10 |
| 10 | ReturnService → Mail → SMTP | SMTP qua `JavaMailSender` | 2 mail text/plain UTF-8: BNH trước, NCC sau [GĐ] | BATCH-02, **sau khi** transaction cập nhật đơn đã commit (AD-07) |
| 11 | Scheduler → Service | Gọi Java theo cron, không qua HTTP, không cần token | `runAt`, người thực hiện = `system` | BATCH-01 mỗi 20 phút, BATCH-02 mỗi giờ 10:00 → 22:00. Nút thủ công API-10 gọi cùng `DispatchService` qua HTTP |
| 12 | Điện thoại/máy quét → Nginx | HTTPS GET `/orders/{mã đơn}` (link trong QR) | — | Nginx trả SPA, router mở SCR-04; chưa đăng nhập thì về `/login?redirect=/orders/{mã đơn}` rồi quay lại |
| 13 | Config (Flyway) → PostgreSQL | JDBC | Migration V1 → V4 | Khi BE khởi động, trước khi nhận request. Profile `prod` kiểm tra biến môi trường trước (2.1.6) |

**Luồng xử lý một request API** (áp dụng cho mọi API trừ tải file tĩnh; chi tiết từng chức năng ở 2.7). Mọi phản hồi đều đi ngược qua Nginx về trình duyệt.

![Luồng xử lý một request API](images/2.1-request-flow.png)

Ở môi trường dev, FE chạy bằng Vite dev server (`:5173`) và proxy `/api` sang `localhost:8080` thay cho Nginx, nên không cần cấu hình CORS.

### 2.1.2 Thành phần và trách nhiệm

| Thành phần | Công nghệ | Trách nhiệm |
|---|---|---|
| Frontend (SPA) | Vue 3 (Composition API, TS), Vite, Vue Router, Pinia, Axios, Element Plus | Chạy trong trình duyệt. 5 màn hình (SCR-01 → SCR-05) + 2 popup (POP-01, POP-02) + 1 dialog xác nhận (DLG-01) theo 2.4.1; validate phía client; lưu JWT trong Pinia + `sessionStorage`; router guard; tải file Excel trả về |
| Web server | Nginx (container `wms-fe`) | Phục vụ file tĩnh FE (route lạ trả `index.html`); reverse proxy `/api/**` sang BE; kết thúc HTTPS; header bảo mật |
| Security | Spring Security + OAuth2 Resource Server (JWT HS256, Nimbus), BCrypt | Đăng nhập 3 trường (SYSS-2000/2001); token chứa `username` + `warehouseCode`; mọi API trừ `/api/auth/login` phải có token |
| Controller | Spring Web MVC, Bean Validation | Nhận/validate DTO, trả JSON chuẩn hoặc stream file |
| Service | Spring `@Transactional` | Nghiệp vụ: tạo/import đơn, điều phối, xác nhận giao, hoàn hàng, nhãn, báo cáo; ghi `order_history` cho mọi lần đổi trạng thái |
| Repository | Spring Data JPA (Hibernate), `JdbcTemplate`, HikariCP | Truy cập 8 bảng; query động cho danh sách (Specification), batch insert khi import, native SQL cho báo cáo |
| Scheduler | `@Scheduled` + PostgreSQL advisory lock | BATCH-01 Điều phối `0 */20 * * * *`; BATCH-02 Hoàn hàng `0 0 10-22 * * *` (zone Asia/Ho_Chi_Minh); ghi `batch_log` |
| File | Apache POI, ZXing | Đọc import + sinh file lỗi; nhãn A5 (Code128 + QR); Report01/02 theo template |
| Mail | Spring Boot Mail (JavaMailSender) | 2 mẫu mail hoàn hàng (BNH, NCC); gửi sau khi commit; lỗi chỉ ghi log |
| Database | PostgreSQL 18 + Flyway | Schema + seed theo version (V1–V4); `pg_trgm` cho tìm kiếm tương đối; advisory lock cho batch |
| SMTP | Mailpit (dev), GreenMail (test), SMTP công ty (prod) | Nhận mail hoàn hàng từ BE |

#### 2.1.2.1 System Context Diagram (C4 – mức 1)

![System Context Diagram](images/2.1-context.png)

Sơ đồ coi WMS là **một hộp đen** và chỉ thể hiện ai/hệ thống nào tương tác với nó, bằng **hành động** gì:

| Tác nhân / hệ thống | Loại | Hành động với WMS | WMS trả lại / gửi đi |
|---|---|---|---|
| Nhân viên kho (User) | Người dùng | A1 Đăng nhập · A2 Tạo đơn · A3 Import đơn · A4 Tra cứu · A5 Xem chi tiết / quét QR · A6 Điều phối thủ công · A7 Xuất nhãn · A8 Xác nhận giao · A9 Xuất report | Màn hình kết quả, mã SYSS, file Excel (nhãn, report, file lỗi import) |
| Bộ lập lịch (System-Batch) | Tác nhân tự động (chạy trong BE) | B1 Điều phối mỗi 20 phút · B2 Hoàn hàng mỗi giờ 10:00 → 22:00 | Cập nhật trạng thái đơn, `batch_log` |
| Mail Server (SMTP) | Hệ thống bên ngoài | Nhận mail từ WMS (M1) | — |
| Người nhận (BNH), Nhà cung cấp (NCC) | Người bên ngoài, không dùng WMS | Nhận mail thông báo hoàn hàng qua Mail Server | — |

#### 2.1.2.2 Container Diagram (C4 – mức 2)

![Container Diagram](images/2.1-container.png)

Sơ đồ mở WMS thành các container (Web App, Nginx, Backend API, Database) và lần theo **từng hành động** A1 → A9, B1, B2 của System Context Diagram: màn hình nào → API nào → module nào trong Backend → bảng nào trong DB → hệ thống ngoài nào. Module là cặp Controller + Service cùng chức năng (package ở 2.1.4). Sơ đồ 2.1.1 bổ sung phần bên trong từng container (Security, Common, Config, Excel, Mail).

### 2.1.3 Quyết định kiến trúc chính

| # | Vấn đề | Quyết định | Lý do |
|---|---|---|---|
| AD-01 | Xác thực | JWT stateless, hết hạn 8 giờ; FE lưu trong Pinia + `sessionStorage` | Đơn giản, không cần session store; khớp 1 ca làm việc |
| AD-02 | Chuẩn response | `{ "code": "SYSS-xxxx", "message": "...", "data": ..., "errors": [{field, code}] }` | Bảng mã SYSS của SRS dùng thống nhất cho FE |
| AD-03 | Chống chạy trùng batch (BR-08) | `pg_try_advisory_xact_lock(key)` trong transaction của lượt chạy; batch tự động và nút thủ công dùng chung key | Không cần thêm bảng ShedLock; tự nhả lock khi commit/rollback |
| AD-04 | Cập nhật sức chứa (BR-05, BR-06, BR-08) | Luôn cập nhật **theo chênh lệch**, không ghi đè giá trị tuyệt đối: trừ `available = available − n` (điều kiện `available ≥ n`), cộng `available = LEAST(capacity, available + 1)`. Khóa dòng `warehouse` bằng `SELECT … FOR NO KEY UPDATE` (không dùng `FOR UPDATE`, xem 2.8.5) trong cùng transaction với việc đổi trạng thái đơn; CHECK `0 ≤ available ≤ capacity` ở DB | Lượt +1 từ xác nhận giao / hoàn hàng chạy cùng lúc với điều phối không bị mất |
| AD-05 | Sinh mã đơn | Bảng `order_sequence` + `INSERT ... ON CONFLICT DO UPDATE ... RETURNING` | Nguyên tử, không trùng khi tạo đồng thời; reset theo ngày |
| AD-06 | Import all-or-nothing | Validate toàn bộ file trước, rồi lưu trong 1 transaction; có lỗi thì không ghi DB và trả file lỗi | NFR-02 |
| AD-07 | Mail (NFR-07) | BATCH-02 xử lý từng đơn theo ngày giao tăng dần: chuyển trạng thái 4 + ghi lịch sử, sau đó mới gửi mail, **BNH trước rồi NCC** [GĐ: SRS không quy định thứ tự giữa 2 mail]. T1 (đơn + lịch sử + sức chứa) chạy bằng `TransactionTemplate`; sau khi T1 commit mới gửi mail **tuần tự trên cùng thread** (2.9.3). Thiếu email → tăng `batch_log.skipped_count`; gửi lỗi → tăng `batch_log.error_count`; cả hai chỉ ghi log WARN | Q-08: lỗi mail không rollback đơn |
| AD-08 | File sinh ra | Stream thẳng về trình duyệt, không lưu trên server; template đặt trong `classpath:/templates/excel/` | Không cần file storage, không phát sinh dọn file |
| AD-09 | Múi giờ | DB lưu `TIMESTAMPTZ`; JVM, Jackson, cron và `order_sequence.seq_date` dùng `Asia/Ho_Chi_Minh` | Ngày trong mã đơn, report theo ngày VN |
| AD-10 | Link QR | `${app.public-url}/orders/{orderCode}`, cấu hình theo môi trường. Profile `prod` **không khởi động** nếu `app.public-url` trống, không phải `https://` hoặc chứa `localhost`/`127.0.0.1` (2.1.6) | QR in ra giấy không sửa được, phải chặn cấu hình sai trước khi in |

### 2.1.4 Cấu trúc source code

```
backend/src/main/java/com/hhl/wms/
├─ config/        SecurityConfig, JwtConfig, AppProperties, SchedulingConfig, MailConfig
├─ common/        ApiResponse, ErrorCode(SYSS), BusinessException, GlobalExceptionHandler,
│                 OrderInputValidator, OrderCodeGenerator, OrderHistoryWriter
├─ controller/    AuthController, OrderController, ImportController, LabelController,
│                 DispatchController, ReportController, MasterDataController
├─ service/       AuthService, OrderService, ImportService, LabelService, DeliveryService,
│                 DispatchService, ReturnService, ReportService, WarehouseCapacityService
├─ service/dispatch/ WarehouseSelector (chọn kho, Haversine – 2.8.4)
├─ service/mail/  ReturnMailSender, MailTemplateRenderer,
│                 MailGateway, SmtpMailGateway
├─ file/          WmsExcel (POI + ZXing)
├─ batch/         DispatchJob, ReturnJob, BatchLockService, BatchLogService
├─ repository/    WarehouseRepository, UserRepository, OrderQueryRepository (danh sách, chi tiết),
│                 OrderCommandRepository (tạo, import), DispatchRepository (F-05),
│                 DeliveryRepository (F-08); F-07, F-09, F-10 đặt tên <Chức năng>Repository.
│                 order_sequence, batch_log, fail_reason truy vấn trong OrderCodeGenerator,
│                 BatchLogService, MasterDataService
├─ entity/  dto/  (request/response)
backend/src/main/resources/
├─ db/migration/  V1__init_schema.sql, V2__seed_master_data.sql, V3__seed_accounts.sql,
│                 V4__comment_batch_log_counts.sql (migration mới bắt đầu từ V5)
├─ templates/excel/ INB_ImportData.xlsx, LabelTemp.xlsx, Report01.xlsx, Report02.xlsx
├─ templates/mail/  return-receiver.txt, return-supplier.txt
└─ application.yml, application-{dev,test,prod}.yml   (application-local.yml: không commit)

frontend/src/
├─ api/ (axios client, auth, order, report)  ├─ stores/ (auth, master)
├─ views/ (5 màn hình: LoginView SCR-01, OrderListView SCR-02, OrderCreateView SCR-03,
│          OrderDetailView SCR-04, ReportView SCR-05)
├─ components/ (ImportDialog POP-01, DeliveryDialog POP-02, DispatchDialog DLG-01,
│               OrderStatusTag, PartyFieldset, AppLayout)
└─ router/ (route guard)
```

### 2.1.5 Thư viện dự kiến (Backend)

| Nhóm | Thư viện | Ghi chú |
|---|---|---|
| Web/Security | `spring-boot-starter-webmvc`, `spring-boot-starter-security`, `spring-boot-starter-oauth2-resource-server`, `spring-boot-starter-validation` | Boot 4 tách starter theo module. JWT ký/kiểm tra bằng Nimbus (`NimbusJwtEncoder`/`NimbusJwtDecoder`) có sẵn trong Spring Security, **không dùng `jjwt`** vì Boot 4 dùng Jackson 3, còn `jjwt-jackson` phụ thuộc Jackson 2 |
| Dữ liệu | `spring-boot-starter-data-jpa`, `postgresql`, `spring-boot-starter-flyway` + `flyway-database-postgresql` | Boot 4 cần starter Flyway riêng. Ghi nhiều dòng (import) dùng `JdbcTemplate.batchUpdate` (2.7.4) |
| File | `poi-ooxml`, `com.google.zxing:core` + `javase` | Excel A5, margin, ảnh barcode/QR |
| Mail | `spring-boot-starter-mail` | Mailpit ở dev |
| Vận hành | `spring-boot-starter-actuator` | Chỉ mở `/actuator/health` (health của mail tắt để SMTP sập không làm BE DOWN, Q-08) |

### 2.1.6 Mô hình triển khai (docker-compose)

| Service | Image | Cổng | Ghi chú |
|---|---|---|---|
| `wms-db` | `postgres:18` | 5432 | Volume gắn vào `/var/lib/postgresql` (từ bản 18 image lưu dữ liệu ở `/var/lib/postgresql/18/docker`). Flyway chạy khi BE khởi động. Testcontainers ở UT/IT dùng **cùng image** `postgres:18`. Nâng major = việc riêng (dump/restore hoặc `pg_upgrade`) |
| `wms-be` | `eclipse-temurin:21-jre` + jar (build: `eclipse-temurin:21-jdk` + Maven Wrapper) | 8080 | Biến môi trường: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `MAIL_*`, `APP_PUBLIC_URL`, `TZ=Asia/Ho_Chi_Minh` |
| `wms-fe` | `nginx:1.30` + bản build Vite (build: `node:22`) | 443 (prod) · 8081 (compose dev) | Proxy `/api` → `wms-be:8080`; header bảo mật (2.11.4) |
| `mailpit` (dev) | `axllent/mailpit:v1.35.1` | 1025 / 8025 | Xem mail hoàn hàng trên web |

**Quy tắc version image (áp dụng cho task 4.3 và 8.2 của Schedule)**

| # | Quy tắc | Lý do |
|---|---|---|
| VI-01 | **Không dùng tag trôi** `latest`, `stable`, `mainline`. Mọi image ghi version cố định trong `docker-compose.yml`, `Dockerfile` và Testcontainers | Mỗi lần pull, tag trôi có thể nhảy sang major mới: volume PostgreSQL không đọc được (từ bản 18 đổi cả đường dẫn dữ liệu), Flyway và `pg_trgm` có thể đổi hành vi |
| VI-02 | PostgreSQL cố định **major 18** (`postgres:18`) giống nhau ở dev (compose), test (Testcontainers) và prod (8.2). Khi bàn giao, ghi lại bản vá đang chạy (ví dụ 18.7) vào biên bản deploy | Bản vá (18.x) chỉ sửa lỗi, không đổi định dạng dữ liệu; đổi major mới phải dump/restore hoặc `pg_upgrade`. Chọn 18 thay vì 17 vì bước 4 đã dựng và chạy test trên 18 |
| VI-03 | Nginx dùng nhánh stable có số version (`nginx:1.30`), Java `21`, Node `22`, Mailpit `v1.35.1` | Cùng một bản build cho mọi môi trường |
| VI-04 | Nâng version image là **một task riêng**: đổi tag ở cả 3 nơi (compose, Dockerfile, Testcontainers) cùng một commit, chạy lại UT/IT, Flyway trên DB trống, smoke test 2.3.5 rồi mới deploy | Tránh lệch version giữa dev/test/prod |

Chỉ chạy **1 instance BE** ở giai đoạn này; advisory lock (AD-03) vẫn đúng nếu sau này chạy nhiều instance.

**Kiểm tra cấu hình khi khởi động (profile `prod`).** `AppProperties` (`@ConfigurationProperties("app")` + `@Validated`) dừng BE ngay lúc khởi động, kèm thông báo rõ biến môi trường bị sai, nếu:

| Biến | Điều kiện bắt buộc |
|---|---|
| `APP_PUBLIC_URL` → `app.public-url` | Không trống, bắt đầu bằng `https://`, không chứa `localhost` / `127.0.0.1`, không có `/` ở cuối (AD-10) |
| `JWT_SECRET` → `app.jwt.secret` | Không trống, ≥ 32 byte (HS256) |
| `MAIL_HOST` → `spring.mail.host` | Không trống, khác `localhost` |

Ở dev/test cho phép `http://localhost:5173`. Mỗi lần khởi động BE ghi 1 dòng INFO `public-url=…` để đối chiếu với link trên nhãn in thử.

## 2.2 Thiết kế cơ sở dữ liệu

### 2.2.1 ERD

![ERD](images/2.2-erd.png)

```mermaid
erDiagram
    users ||--o{ user_warehouse : "phân kho"
    warehouse ||--o{ user_warehouse : "giao cho"
    warehouse |o--o{ orders : "lưu đơn"
    orders ||--|{ order_history : "có lịch sử"
    warehouse |o--o{ order_history : "tại kho"
    fail_reason |o--o{ order_history : "lý do thất bại"
```

`order_sequence` và `batch_log` là bảng kỹ thuật, không có khóa ngoại.

**Quy ước chung:** tên `snake_case`; PK `BIGINT GENERATED ALWAYS AS IDENTITY` (trừ bảng master có mã tự nhiên); thời gian `TIMESTAMPTZ`; trạng thái đơn `SMALLINT` + CHECK, ánh xạ sang enum Java `OrderStatus`. Vì `order` và `user` là từ khóa SQL nên tên bảng là **`orders`** và **`users`**.

### 2.2.2 Định nghĩa bảng

**① `warehouse` – Kho hàng (master, 20 dòng)**

| Cột | Kiểu | Null | Ràng buộc / mặc định | Mô tả |
|---|---|---|---|---|
| id | BIGINT | N | PK, identity | |
| code | VARCHAR(10) | N | UNIQUE | Mã kho (K-TTT…) |
| name | VARCHAR(100) | N | | Tên kho |
| address | VARCHAR(255) | N | | Địa chỉ |
| latitude | DOUBLE PRECISION | N | −90..90 | Vĩ độ |
| longitude | DOUBLE PRECISION | N | −180..180 | Kinh độ |
| capacity | INTEGER | N | > 0 | Sức chứa (số đơn) |
| available | INTEGER | N | 0..capacity | Số chỗ còn trống (BR-04 → BR-06) |
| created_at / updated_at | TIMESTAMPTZ | N | now() | |

**② `users` – Tài khoản (cấu hình sẵn, không có màn hình quản lý)**

| Cột | Kiểu | Null | Ràng buộc | Mô tả |
|---|---|---|---|---|
| id | BIGINT | N | PK | |
| username | VARCHAR(50) | N | UNIQUE | Tên đăng nhập |
| password_hash | VARCHAR(100) | N | | BCrypt |
| full_name | VARCHAR(100) | N | | Hiển thị trên header |
| created_at / updated_at | TIMESTAMPTZ | N | now() | |

**③ `user_warehouse` – Kho thuộc quản lý của user (n-n)**

| Cột | Kiểu | Null | Ràng buộc | Mô tả |
|---|---|---|---|---|
| user_id | BIGINT | N | PK, FK → users (cascade) | |
| warehouse_id | BIGINT | N | PK, FK → warehouse | |
| created_at | TIMESTAMPTZ | N | now() | |

Đăng nhập hợp lệ khi tồn tại cặp (user, kho) với `warehouse.code` = mã kho nhập; nếu không → SYSS-2001.

**④ `fail_reason` – Lý do giao thất bại (master, LD1–LD5)**

| Cột | Kiểu | Null | Ràng buộc | Mô tả |
|---|---|---|---|---|
| code | VARCHAR(10) | N | PK | LD1…LD5 |
| description | VARCHAR(200) | N | | Nội dung lý do |
| sort_order | SMALLINT | N | | Thứ tự trong combobox |

**⑤ `orders` – Đơn hàng**

| Cột | Kiểu | Null | Ràng buộc / mặc định | Mô tả |
|---|---|---|---|---|
| id | BIGINT | N | PK | |
| order_code | VARCHAR(15) | N | UNIQUE, regex `^DH-\d{6}-\d{5}$` | Mã đơn DH-yyMMdd-XXXXX |
| status | SMALLINT | N | 0..4, mặc định 0 | 0 Mới · 1 Lưu kho · 2 Giao thành công · 3 Giao thất bại · 4 Hoàn hàng |
| warehouse_id | BIGINT | Y | FK → warehouse; bắt buộc khi status ≠ 0 | Kho lưu đơn (gán khi điều phối) |
| supplier_name | VARCHAR(50) | N | | Tên NCC |
| supplier_address | VARCHAR(200) | N | | Địa chỉ NCC |
| supplier_phone | VARCHAR(11) | N | chỉ chữ số | SĐT NCC |
| supplier_email | VARCHAR(50) | Y | | Email NCC |
| supplier_lat / supplier_lon | DOUBLE PRECISION | N | ±90 / ±180 | Tọa độ NCC (bắt buộc theo giả định Q-05) |
| receiver_name | VARCHAR(50) | N | | Tên BNH |
| receiver_address | VARCHAR(200) | N | | Địa chỉ BNH |
| receiver_phone | VARCHAR(11) | N | chỉ chữ số | SĐT BNH |
| receiver_email | VARCHAR(50) | Y | | Email BNH (nhận mail hoàn hàng) |
| receiver_lat / receiver_lon | DOUBLE PRECISION | N | ±90 / ±180 | Tọa độ BNH, dùng để điều phối |
| created_at | TIMESTAMPTZ | N | | Thời điểm nhận request tạo đơn |
| stored_at | TIMESTAMPTZ | Y | | Ngày giờ lưu kho (0→1) |
| delivered_at | TIMESTAMPTZ | Y | | Ngày giờ xác nhận giao gần nhất |
| fail_count | SMALLINT | N | ≥ 0, mặc định 0 | Số lần giao thất bại |
| returned_at | TIMESTAMPTZ | Y | | Ngày giờ hoàn hàng (3→4) |
| created_by | VARCHAR(50) | N | | Username tạo/import |
| updated_at | TIMESTAMPTZ | N | now() | |

Mã kho, tên kho, địa chỉ kho hiển thị ở danh sách và chi tiết lấy bằng JOIN `warehouse`, không lưu trùng trong `orders`.

**⑥ `order_history` – Lịch sử đơn (mỗi lần tạo/đổi trạng thái ghi đúng 1 dòng)**

| Cột | Kiểu | Null | Ràng buộc | Mô tả |
|---|---|---|---|---|
| id | BIGINT | N | PK | |
| order_id | BIGINT | N | FK → orders | Mã đơn (JOIN ra `order_code`) |
| warehouse_id | BIGINT | Y | FK → warehouse | Mã kho tại thời điểm ghi (NULL khi trạng thái 0) |
| status | SMALLINT | N | 0..4 | Trạng thái sau thay đổi |
| fail_reason_code | VARCHAR(10) | Y | FK → fail_reason; **bắt buộc khi và chỉ khi status = 3** | Lý do giao thất bại |
| performed_by | VARCHAR(50) | N | | Username hoặc `system` |
| performed_at | TIMESTAMPTZ | N | | Thời gian thực hiện |

**⑦ `order_sequence` – Bộ đếm mã đơn theo ngày**

| Cột | Kiểu | Null | Ràng buộc | Mô tả |
|---|---|---|---|---|
| seq_date | DATE | N | PK | Ngày tạo đơn (giờ VN) |
| last_value | INTEGER | N | 1..99999 | Số thứ tự đã cấp gần nhất |
| updated_at | TIMESTAMPTZ | N | now() | |

**⑧ `batch_log` – Nhật ký chạy batch**

| Cột | Kiểu | Null | Ràng buộc | Mô tả |
|---|---|---|---|---|
| id | BIGINT | N | PK | |
| job_name | VARCHAR(30) | N | DISPATCH / RETURN | BATCH-01 / BATCH-02 |
| trigger_type | VARCHAR(10) | N | SCHEDULE / MANUAL | Tự động hay nút thủ công |
| triggered_by | VARCHAR(50) | N | | `system` hoặc username |
| status | VARCHAR(10) | N | RUNNING / SUCCESS / FAILED / SKIPPED | SKIPPED = lượt khác đang chạy |
| started_at / finished_at | TIMESTAMPTZ | N / Y | | |
| total_count | INTEGER | N | 0 | Số đơn lấy ra (≤ 100) |
| success_count | INTEGER | N | 0 | Số đơn xử lý thành công |
| skipped_count | INTEGER | N | 0 | DISPATCH: số đơn không còn kho trống (giữ trạng thái 0) · RETURN: số mail bỏ qua do BNH/NCC không có email |
| error_count | INTEGER | N | 0 | DISPATCH: luôn 0 · RETURN: số mail gửi lỗi (SMTP lỗi, sai hộp thư) |
| message | TEXT | Y | | Thông tin lỗi/ghi chú |

### 2.2.3 Index

| Index | Bảng (cột) | Phục vụ |
|---|---|---|
| uq_warehouse_code | warehouse (code) UNIQUE | Đăng nhập theo mã kho, lọc theo mã kho |
| uq_users_username | users (username) UNIQUE | Đăng nhập |
| ix_user_warehouse_wh | user_warehouse (warehouse_id) | Tra user theo kho |
| uq_orders_code | orders (order_code) UNIQUE | Chi tiết đơn, xuất nhãn, chống trùng mã |
| ix_orders_wh_status_created | orders (warehouse_id, status, created_at DESC) | Danh sách: lọc kho + trạng thái, sắp xếp mới nhất |
| ix_orders_created | orders (created_at DESC) | Danh sách không lọc |
| ix_orders_code_trgm / ix_orders_sup_phone_trgm / ix_orders_rcv_phone_trgm | orders GIN `gin_trgm_ops` | Tìm tương đối `LIKE '%x%'` theo mã đơn, SĐT NCC, SĐT BNH |
| ix_orders_batch_dispatch | orders (created_at, id) WHERE status = 0 | BATCH-01: 100 đơn mới cũ nhất |
| ix_orders_batch_return | orders (delivered_at, id) WHERE status = 3 AND fail_count ≥ 3 | BATCH-02: 100 đơn cần hoàn |
| ix_orders_report_stored | orders (warehouse_id, stored_at) WHERE stored_at IS NOT NULL | Report01 |
| ix_history_order | order_history (order_id, performed_at DESC, id DESC) | Lịch sử ở màn chi tiết |
| ix_history_report_dlv | order_history (warehouse_id, performed_at) INCLUDE (status, fail_reason_code) WHERE status IN (2,3) | Report02 |
| ix_batch_log_job_started | batch_log (job_name, started_at DESC) | Tra lượt chạy gần nhất |

### 2.2.4 SQL DDL

DDL đầy đủ ở `docs/db/migration/V1__init_schema.sql` (khi dựng khung dự án ở bước 4 thì chép vào `backend/src/main/resources/db/migration/`).

### 2.2.5 SQL nghiệp vụ chính (chỉ tham chiếu)

SQL nghiệp vụ chỉ viết **một nơi duy nhất** là Detail Design (2.7 → 2.9), mỗi câu có mã `Q-xx-n`. Mục này chỉ là mục lục để tra nhanh; khi code, lấy SQL đúng theo mã ở mục được dẫn, không chép lại ở đây để tránh hai bản lệch nhau.

| Nghiệp vụ | Mã SQL | Viết ở mục | Bảng / index chính |
|---|---|---|---|
| Đăng nhập, kho user quản lý | Q-LG-1, Q-LG-2 | 2.7.1 | `users`, `user_warehouse`, `uq_users_username` |
| Danh sách đơn (đếm + trang) | Q-LS-1, Q-LS-2 | 2.7.2 | `ix_orders_wh_status_created`, `ix_orders_created`, GIN `pg_trgm` |
| Cấp số thứ tự mã đơn (n số liên tiếp) | Q-CR-1 | 2.7.3 | `order_sequence` (UPSERT) |
| Tạo đơn, ghi lịch sử | Q-CR-2, Q-CR-3 | 2.7.3 | `orders`, `order_history` |
| Import: lịch sử cho N đơn | Q-IM-1 (+ Q-CR-1, Q-CR-2) | 2.7.4 | `orders`, `order_history` |
| Điều phối (khóa, lấy đơn, đọc kho, xếp, trừ chỗ) | Q-DP-1 → Q-DP-5 | **2.8.5** (2.7.5 chỉ mô tả luồng API) | `ix_orders_batch_dispatch`, `warehouse` |
| Chọn kho (Haversine) | `WarehouseSelector.distanceKm` | **2.8.4** | — (tính trong bộ nhớ) |
| Chi tiết đơn + lịch sử | Q-DT-1, Q-DT-2 | 2.7.6 | `uq_orders_code`, `ix_history_order` |
| Xuất nhãn | Q-LB-1 | 2.7.7 | `uq_orders_code` |
| Xác nhận giao, cộng chỗ | Q-DV-1 → Q-DV-3 | 2.7.8 | `orders`, `order_history`, `warehouse` |
| Hoàn hàng (khóa, lấy đơn, đổi trạng thái, lịch sử, cộng chỗ) | Q-RT-0 → Q-RT-4 | **2.9.6** (2.7.9 chỉ mô tả luồng) | `ix_orders_batch_return`, `warehouse` |
| Report01, Report02 | Q-RP-1, Q-RP-2 | 2.7.10 | `ix_orders_report_stored`, `ix_history_report_dlv` |
| Đối soát sức chứa (vận hành) | `check_capacity.sql` | 2.2.6 | `warehouse`, `orders` |

### 2.2.6 Đối soát sức chứa (vận hành)

`available` được cập nhật theo chênh lệch (AD-04), nên nếu có lỗi code hoặc ai đó sửa tay DB thì số lệch sẽ tồn tại mãi. Quy tắc bất biến dùng để đối soát:

> `available = capacity − số đơn của kho có status ∈ {1 Lưu kho, 3 Giao thất bại}`

```sql
-- docs/db/ops/check_capacity.sql (chỉ đọc; rỗng = khớp)
SELECT w.code, w.capacity, w.available,
       w.capacity - COALESCE(o.occupied, 0) AS expected_available
  FROM warehouse w
  LEFT JOIN (SELECT warehouse_id, count(*) AS occupied FROM orders
              WHERE status IN (1, 3) GROUP BY warehouse_id) o ON o.warehouse_id = w.id
 WHERE w.available <> w.capacity - COALESCE(o.occupied, 0);
```

| Mục | Thiết kế |
|---|---|
| Khi chạy | Sau mỗi lần deploy, sau khi sửa dữ liệu bằng script, và hằng ngày sau lượt BATCH-02 22:00 (vận hành chạy tay hoặc cron DB) |
| Có lệch | Không tự sửa. Ghi lại kho lệch, tra `order_history` + `batch_log` để tìm nguyên nhân, sửa code nếu là lỗi |
| Sửa số | Câu `UPDATE` mẫu trong cùng file: giữ 2 advisory lock `WMS_DISPATCH`, `WMS_RETURN` rồi đặt `available` = giá trị kỳ vọng cho từng kho lệch |
| Kiểm thử | IT chạy câu đối soát sau mỗi kịch bản đồng thời (điều phối + giao + hoàn) và yêu cầu kết quả rỗng |

## 2.3 Thiết kế dữ liệu khởi tạo (seed / migration)

### 2.3.1 Danh sách migration (Flyway)

| File | Nội dung | Môi trường |
|---|---|---|
| `V1__init_schema.sql` | Extension `pg_trgm`, 8 bảng, CHECK, FK, 15 index, comment | Tất cả |
| `V2__seed_master_data.sql` | 20 kho (tọa độ, sức chứa đúng SRS; `available = capacity`) + LD1–LD5 | Tất cả |
| `V3__seed_accounts.sql` | 4 tài khoản cố định + phân kho | Tất cả (prod đổi mật khẩu, xem lưu ý) |
| `V4__comment_batch_log_counts.sql` | Cập nhật comment cột `batch_log.skipped_count`, `error_count` theo nghĩa mới (2.2.2). Không sửa V1 vì V1 đã chạy trên DB dev (Flyway kiểm checksum) | Tất cả |

Cấu hình Spring: `spring.flyway.locations=classpath:db/migration`, `spring.jpa.hibernate.ddl-auto=validate`. Không sửa file đã chạy; thay đổi schema thì thêm file mới, bắt đầu từ `V5__...`.

### 2.3.2 Dữ liệu kho (20 kho, tổng sức chứa 5.950)

| Mã | Tên | Sức chứa | | Mã | Tên | Sức chứa |
|---|---|---|---|---|---|---|
| K-TTT | Kho Tôn Thất Thuyết | 300 | | K-DN | Kho Dương Nội | 420 |
| K-SD | Kho Sơn Đồng | 390 | | K-YX | Kho Yên Xá | 380 |
| K-YL | Kho Ỷ Lan | 500 | | K-PNL | Kho Phạm Ngũ Lão | 210 |
| K-TD | Kho Trương Định | 250 | | K-ML2 | Kho Mê Linh 2 | 320 |
| K-LD | Kho Linh Đàm | 270 | | K-PK | Kho Phùng Khoang | 110 |
| K-KG | Kho Kim Giang | 330 | | K-MD | Kho Miếu Đầm | 180 |
| K-ND | Kho Nghĩa Đô | 240 | | K-XL | Kho Xuân La | 270 |
| K-HVT | Kho Hoàng Văn Thái | 180 | | K-LH | Kho Láng Hạ | 220 |
| K-LT | Kho La Thành | 260 | | K-XP | Kho Xuân Phương | 360 |
| K-AC | Kho Âu Cơ | 380 | | K-SS | Kho Sóc Sơn | 380 |

Địa chỉ, vĩ độ, kinh độ được chép nguyên văn từ SRS (đủ 15 chữ số thập phân) trong `V2__seed_master_data.sql`.

### 2.3.3 Lý do giao thất bại

| Mã | Nội dung |
|---|---|
| LD1 | Khách hàng vắng, hẹn giao sau |
| LD2 | Không liên hệ được với khách hàng |
| LD3 | Từ chối nhận vì hàng không như mô tả |
| LD4 | Từ chối nhận vì kiện hàng rách/móp |
| LD5 | Lý do khác |

### 2.3.4 Tài khoản cố định

| Username | Mật khẩu (dev) | Kho quản lý | Mục đích |
|---|---|---|---|
| admin | Admin@123 | Toàn bộ 20 kho | Đăng nhập bằng mã kho bất kỳ, báo cáo nhiều kho |
| user01 | User@123 | K-TTT, K-ND, K-LH, K-MD | User nhiều kho (Cầu Giấy – Đống Đa) |
| user02 | User@123 | K-TD, K-LD, K-KG, K-HVT, K-YX | User nhiều kho (Hoàng Mai – Thanh Trì) |
| user03 | User@123 | K-YL | User 1 kho |

Mật khẩu lưu BCrypt cost 10 (`$2a$10$...`). Đây là mật khẩu môi trường dev; khi deploy prod (bước 8.4) cập nhật `password_hash` bằng script chạy tay ngoài Git.

## 2.4 Danh sách màn hình và screen flow

### 2.4.1 Danh sách màn hình

| ID | Tên màn hình | Route / loại | Chức năng chính | FR / UC | API dự kiến |
|---|---|---|---|---|---|
| SCR-01 | Đăng nhập | `/login` · trang | Nhập username, mật khẩu, mã kho; báo SYSS-2000/2001; quay lại trang trước nếu có `?redirect=` | FR-01 / UC-01 | `POST /api/auth/login` |
| SCR-02 | Danh sách đơn hàng | `/orders` · trang (mặc định sau đăng nhập) | Tìm mã đơn, SĐT NCC/BNH (tương đối); lọc trạng thái, nhiều mã kho; phân trang 10; chọn đơn (checkbox) để xuất nhãn; nút Tạo đơn, Import, Điều phối, Xuất nhãn | FR-02, 05, 07 / UC-02, 05, 07 | `GET /api/orders`, `POST /api/dispatch/run`, `POST /api/labels` (trả file) |
| SCR-03 | Tạo đơn hàng | `/orders/new` · trang | Form NCC + BNH (tên, địa chỉ, SĐT, email, vĩ độ, kinh độ); validate theo 1.5; Lưu → về SCR-02 kèm thông báo mã đơn | FR-03 / UC-03 | `POST /api/orders` |
| SCR-04 | Chi tiết đơn hàng | `/orders/:orderCode` · trang (đích của QR) | Thông tin đơn, kho, NCC, BNH; bảng lịch sử mới nhất trước (kèm lý do thất bại); nút Xác nhận giao hàng; SYSS-1100 nếu mã không tồn tại | FR-06 / UC-06 | `GET /api/orders/{code}` (gồm lịch sử) |
| SCR-05 | Báo cáo thống kê | `/reports` · trang, 2 tab | Tab Report01 (số đơn về kho) và Report02 (hiệu suất giao): chọn theo ngày/tháng, từ – đến, tối đa 10 kho; nút Xuất Excel; SYSS-0008/0009/0010 | FR-10, 11 / UC-10 | `POST /api/reports/01`, `POST /api/reports/02` (trả file) |
| POP-01 | Import đơn hàng | Dialog trên SCR-02 | Tải file mẫu INB_ImportData.xlsx; chọn file; Import; thành công → báo số đơn tạo; lỗi → tự tải INB_ImportError_yyyyMMdd.xlsx | FR-04 / UC-04 | `GET /api/orders/import/template`, `POST /api/orders/import` |
| POP-02 | Xác nhận giao hàng | Dialog trên SCR-04 | Hiển thị giờ hiện tại; radio Thành công/Thất bại; combobox LD1–LD5 khi thất bại; confirm "Xác nhận giao hàng thành công/thất bại?"; SYSS-1100/1101 | FR-08 / UC-08 | `GET /api/fail-reasons`, `POST /api/orders/{code}/delivery` |
| DLG-01 | Xác nhận điều phối | Confirm trên SCR-02 | "Chạy điều phối đơn hàng mới?" → hiển thị kết quả: đã xếp / không còn kho / đang có lượt khác chạy | FR-05 / UC-05 | `POST /api/dispatch/run` |

**Thành phần dùng chung:** `AppLayout` (header: tên user, mã kho đăng nhập, Đăng xuất; menu: Đơn hàng, Báo cáo), `OrderStatusTag` (màu theo 5 trạng thái), toast thông báo theo mã SYSS, trang 404.

### 2.4.2 Screen flow chung cho cả hệ thống

![Screen flow](images/2.4-screen-flow.png)

Mũi tên hai đầu (⇄) = đi tới màn hình/popup và quay về; nhãn ghi hành động đi ⇄ hành động về. Nét đứt = file tự tải khi có lỗi.

```mermaid
flowchart TB
    START(["Mở web"]):::term --> S01
    QR(["Quét QR trên nhãn<br/>mở /orders/{mã}"]):::term --> G{{"Đã đăng nhập?"}}:::dec
    G -- "Chưa: đăng nhập rồi<br/>quay lại (?redirect)" --> S01
    S01["SCR-01 · Đăng nhập"]:::scr <-->|"Đăng nhập OK<br/>⇄ Đăng xuất / hết phiên"| S02
    S02["SCR-02 · Danh sách đơn hàng"]:::scr
    S02 <-->|"⑦ Tạo đơn ⇄ Lưu / Hủy"| S03["SCR-03 · Tạo đơn hàng"]:::scr
    S02 <-->|"⑧ Import ⇄ Đóng"| P01["POP-01 · Import đơn"]:::pop
    S02 <-->|"⑨ Điều phối ⇄ Đóng"| C1["DLG-01 · Xác nhận điều phối"]:::pop
    S02 <-->|"Bấm mã đơn ⇄ ① Quay lại"| S05["SCR-04 · Chi tiết đơn hàng"]:::scr
    S02 <-->|"Menu Báo cáo<br/>⇄ Menu Đơn hàng"| S06["SCR-05 · Báo cáo thống kê"]:::scr
    G -- "Rồi" --> S05
    S05 <-->|"② Xác nhận giao ⇄ Đóng"| P02["POP-02 · Xác nhận giao hàng"]:::pop
    S02 -->|"⑩ Xuất nhãn ≤ 10 đơn"| F2[/"Labels_yyyyMMdd.xlsx"/]:::file
    P01 -.->|"Có dòng lỗi"| F1[/"INB_ImportError_yyyyMMdd.xlsx"/]:::file
    S06 -->|"⑥ Xuất Excel"| F3[/"Report01 / Report02<br/>_yyyyMMddHHmmss.xlsx"/]:::file
    classDef term fill:#2f3b4c,stroke:#2f3b4c,color:#ffffff
    classDef dec fill:#fff7e6,stroke:#e0a526,color:#3b2a05
    classDef scr fill:#eef4fb,stroke:#6b9bd1,stroke-width:1.5px,color:#14325c
    classDef pop fill:#fff7e6,stroke:#e0a526,stroke-width:1.5px,color:#3b2a05
    classDef file fill:#e9f6ec,stroke:#3aa55a,color:#123d1e
```

### 2.4.3 Quy tắc điều hướng và trạng thái nút

| # | Quy tắc |
|---|---|
| NV-01 | Mọi route trừ `/login` cần token hợp lệ; chưa đăng nhập → `/login?redirect=<route gốc>` (áp dụng cho link QR). Token hết hạn (401) → về SCR-01. |
| NV-02 | Sau đăng nhập, SCR-02 mặc định lọc theo mã kho đã đăng nhập (Q-04); user bỏ lọc để xem tất cả. Bộ lọc giữ nguyên khi quay lại từ SCR-03/SCR-04. |
| NV-03 | Nút **Xuất nhãn** chỉ bật khi đã chọn 1–10 đơn; chọn quá 10 → chặn ở FE, BE vẫn kiểm tra (SYSS-0010). |
| NV-04 | Nút **Xác nhận giao hàng** ở SCR-04 chỉ bật khi trạng thái là 1 hoặc 3; BE vẫn kiểm tra (SYSS-1101). Sau khi xác nhận, SCR-04 tải lại thông tin và lịch sử. |
| NV-05 | Nút **Điều phối** khóa trong lúc đang gọi API để tránh bấm nhiều lần; trùng với batch đang chạy → thông báo "Đang có lượt điều phối khác chạy, vui lòng thử lại sau." |
| NV-06 | Combobox lý do ở POP-02 chỉ hiện và bắt buộc khi chọn "Giao hàng thất bại". |
| NV-07 | SCR-03 có dữ liệu chưa lưu mà bấm Hủy/rời trang → hỏi xác nhận. |

## 2.5 Thiết kế UI (Mockup + mô tả item)

### 2.5.0 Quy ước chung

| # | Quy ước |
|---|---|
| C-00 | **Mockup.** Ảnh trong `docs/images/ui/`, mã HTML gốc trong `docs/images/ui/src/`. Số đỏ ① ② … trên mockup ứng với cột **#** của bảng item. |
| C-01 | **Mã lỗi.** Hiển thị dạng `SYSS-xxxx: <nội dung>`, lấy từ bảng mã SRS. Lỗi của từng field hiện ngay dưới field (viền đỏ). Lỗi chung hoặc lỗi nghiệp vụ từ BE hiện ở alert/toast. FE validate trước, BE validate lại và kết quả BE là kết quả cuối cùng. |
| C-02 | **Mã bổ sung** (theo giả định Q-07, Q-15): **SYSS-0011** Thông tin bắt buộc nhập · **SYSS-0012** File không đúng định dạng/mẫu · **SYSS-0013** Thời gian bắt đầu lớn hơn thời gian kết thúc · **SYSS-0014** Đơn hàng không ở trạng thái cho phép xuất nhãn. SYSS-1101 giữ đúng nghĩa SRS, chỉ dùng cho Xác nhận giao. |
| C-03 | **SYSS-0010** thay `<số><đơn vị tính>` bằng giới hạn thực tế, ví dụ "Giá trị vượt quá quy định 15 ngày", "… 10 kho", "… 10 đơn hàng". |
| C-04 | **Chuỗi** được trim 2 đầu trước khi kiểm tra. Độ dài tính theo số ký tự (tiếng Việt có dấu tính 1 ký tự). Ô nhập đặt `maxlength` bằng giới hạn nên trên UI không gõ quá được; BE vẫn trả SYSS-0003 nếu nhận chuỗi quá dài (ví dụ qua import). |
| C-05 | **Ngày giờ** hiển thị `dd/MM/yyyy HH:mm:ss` (danh sách rút gọn `dd/MM/yyyy HH:mm`), múi giờ Asia/Ho_Chi_Minh. Ô trống hiển thị "–". |
| C-06 | **Trạng thái** hiển thị dạng tag màu: 0 Đơn hàng mới (xanh dương) · 1 Lưu kho (xám) · 2 Giao thành công (xanh lá) · 3 Giao thất bại (đỏ) · 4 Hoàn hàng (cam). |
| C-07 | **Header chung** (mọi màn trừ SCR-01): tên hệ thống, menu Đơn hàng / Báo cáo, mã kho đăng nhập, username + họ tên, nút Đăng xuất (xóa token, về SCR-01). |
| C-08 | **Nút gửi request** bị khóa và hiện loading khi đang chờ phản hồi, tránh bấm nhiều lần. |
| C-09 | **Lỗi hệ thống** (HTTP 5xx, mất kết nối): toast "SYSS-0002: Thất bại". Lỗi 401: về SCR-01 (NV-01). |
| C-10 | **Flow màn hình.** Mỗi màn hình/popup có 1 flow vẽ sau bảng item (nguồn `docs/images/ui/flow/src/*.mmd`). Màu: xanh dương = thao tác người dùng · cam = gọi API · vàng = điều kiện · xanh lá = kết quả thành công · đỏ = lỗi (kèm mã SYSS) · nút viền xanh ↺ / ↻ = quay lại bước đã ghi hoặc gọi lại API (thay cho mũi tên vòng ngược để sơ đồ không có đường cắt nhau). Nhánh lỗi đặt bên trái, nhánh thành công bên phải. Số ① ② … trùng số item trên mockup. |

### 2.5.1 SCR-01 Đăng nhập (`/login`)

![SCR-01](images/ui/scr01.png)

| # | Item | Control / kiểu | Bắt buộc | Độ dài / giới hạn | Mô tả, xử lý | Mã lỗi |
|---|---|---|---|---|---|---|
| 1 | Tên tài khoản | Text / String | ✔ | ≤ 50 | Focus khi mở trang. | Trống → SYSS-0011 · Không tồn tại → SYSS-2000 |
| 2 | Mật khẩu | Password / String | ✔ | ≤ 100 | Che ký tự, có nút 👁 hiện/ẩn. Không trim. | Trống → SYSS-0011 · Sai → SYSS-2001 |
| 3 | Mã kho | Text / String | ✔ | ≤ 10 | Tự chuyển chữ hoa (ví dụ `k-ttt` → `K-TTT`). Phải là kho thuộc quản lý của user (`user_warehouse`). | Trống → SYSS-0011 · Không thuộc user → SYSS-2001 |
| 4 | Đăng nhập | Button (Enter cũng gửi) | | | `POST /api/auth/login`. Thành công: lưu JWT, mở `?redirect=` nếu có, nếu không thì mở SCR-02. | |
| 5 | Thông báo lỗi | Alert | | | Hiện lỗi BE trả về. Không cho biết sai mật khẩu hay sai mã kho (cùng SYSS-2001). | SYSS-2000, SYSS-2001, SYSS-0002 |

**Flow xử lý từng action**

![Flow SCR-01](images/ui/flow/scr01.png)

### 2.5.2 SCR-02 Danh sách đơn hàng (`/orders`)

![SCR-02](images/ui/scr02.png)

| # | Item | Control / kiểu | Bắt buộc | Độ dài / giới hạn | Mô tả, xử lý | Mã lỗi |
|---|---|---|---|---|---|---|
| 1 | Mã đơn hàng | Text / String | | ≤ 15 | Tìm tương đối, không phân biệt hoa/thường (`ILIKE '%x%'`). | Quá dài → SYSS-0003 |
| 2 | SĐT NCC / BNH | Text / String số | | ≤ 11, chỉ số | Tìm tương đối trên cả SĐT NCC và SĐT BNH. | Có ký tự khác số → SYSS-0004 · Quá dài → SYSS-0003 |
| 3 | Trạng thái | Multi-select / số 0–4 | | 5 giá trị | Bỏ trống = tất cả trạng thái. | |
| 4 | Mã kho | Multi-select / mã kho | | 20 kho | Danh sách 20 kho (`GET /api/warehouses`). Mặc định là kho đăng nhập (NV-02). Bỏ trống = tất cả kho, kể cả đơn chưa có kho. | |
| 5 | Tìm kiếm | Button | | | `GET /api/orders` với điều kiện ①–④, về trang 1. Enter trong ①② cũng tìm. | |
| 6 | Xóa điều kiện | Button | | | Trả ①–④ về mặc định rồi tìm lại. | |
| 7 | + Tạo đơn | Button | | | Mở SCR-03. | |
| 8 | Import | Button | | | Mở POP-01. | |
| 9 | Điều phối | Button | | | Mở DLG-01 (mục 2.5.3). | |
| 10 | Xuất nhãn (n/10) | Button | | 1–10 đơn | Bật khi đã chọn 1–10 đơn. `POST /api/labels` với danh sách mã đơn, tải `Labels_yyyyMMdd.xlsx`. | Quá 10 → SYSS-0010 · Đơn không tồn tại → SYSS-1100 · Đơn không ở trạng thái 1 hoặc 3 → SYSS-0014 (báo lỗi cả lần xuất, Q-11, Q-15) |
| 11 | Chọn đơn | Checkbox (dòng + chọn tất cả trên trang) | | ≤ 10 | Giữ lựa chọn khi chuyển trang. Chỉ đơn trạng thái 1 (Lưu kho) hoặc 3 (Giao thất bại) chọn được để in nhãn (Q-11); dòng trạng thái 0, 2, 4 có checkbox bị khóa. Chọn đơn thứ 11 bị chặn và báo SYSS-0010. | SYSS-0010 |
| 12 | Bảng danh sách | Table | | | Cột: Mã đơn (link → SCR-04), Ngày tạo, Trạng thái (tag), Mã kho, Tên kho, NCC (tên, địa chỉ, SĐT, email), BNH (tên, địa chỉ, SĐT, email), Ngày lưu kho, Ngày giao, Số lần thất bại, Ngày hoàn. Sắp xếp Ngày tạo giảm dần. Không có dữ liệu: "Không có đơn hàng phù hợp". | |
| 13 | Phân trang | Pagination | | 10 / 20 / 50 | Mặc định 10 bản ghi/trang, hiện tổng số đơn. | |

**Flow xử lý từng action**

![Flow SCR-02](images/ui/flow/scr02.png)

### 2.5.3 DLG-01 Điều phối đơn hàng (trên SCR-02)

![DLG-01](images/ui/dlg01.png)

| # | Item | Control | Mô tả, xử lý | Mã lỗi |
|---|---|---|---|---|
| 1 | Chạy điều phối | Button trong dialog xác nhận | `POST /api/dispatch/run` (chạy giống BATCH-01: tối đa 100 đơn trạng thái 0, cũ nhất trước). Hủy thì đóng dialog. | |
| 2 | Kết quả | Alert | Thành công: "Đã xếp kho X/Y đơn", kèm số đơn chưa có kho trống. Lượt khác đang chạy: "Đang có lượt điều phối khác chạy, vui lòng thử lại sau." Không có đơn mới: "Không có đơn hàng mới cần điều phối". Đóng dialog thì SCR-02 tìm lại với điều kiện đang có. | SYSS-0001, SYSS-0002 |

**Flow xử lý từng action**

![Flow DLG-01](images/ui/flow/dlg01.png)

### 2.5.4 SCR-03 Tạo đơn hàng (`/orders/new`)

![SCR-03](images/ui/scr03.png)

NCC (① → ⑥) và BNH (⑦ → ⑫) có quy tắc giống nhau:

| # | Item | Control / kiểu | Bắt buộc | Độ dài / giới hạn | Mô tả, xử lý | Mã lỗi |
|---|---|---|---|---|---|---|
| 1 / 7 | Tên | Text / String | ✔ | ≤ 50 | | Trống → SYSS-0011 · > 50 → SYSS-0003 |
| 2 / 8 | Địa chỉ | Text / String | ✔ | ≤ 200 | | Trống → SYSS-0011 · > 200 → SYSS-0003 |
| 3 / 9 | Số điện thoại | Text / String số | ✔ | ≤ 11, chỉ ký tự số | Giữ số 0 đầu, nên kiểu String. | Trống → SYSS-0011 · Có ký tự khác số → SYSS-0004 · > 11 → SYSS-0003 |
| 4 / 10 | Email | Text / String | | ≤ 50 | Định dạng `x@y.z`. | Sai định dạng → SYSS-0005 · > 50 → SYSS-0003 |
| 5 / 11 | Vĩ độ | Text / Decimal | ✔ | −90 → +90, tối đa 15 chữ số thập phân | Dấu thập phân là dấu chấm. BNH dùng để chọn kho gần nhất. | Trống → SYSS-0011 · Không phải số → SYSS-0005 · < −90 → SYSS-0006 · > 90 → SYSS-0007 |
| 6 / 12 | Kinh độ | Text / Decimal | ✔ | −180 → +180, tối đa 15 chữ số thập phân | Như trên. | Trống → SYSS-0011 · Không phải số → SYSS-0005 · < −180 → SYSS-0006 · > 180 → SYSS-0007 |
| 13 | Hủy | Button | | | Về SCR-02. Form đã có dữ liệu thì hỏi "Hủy tạo đơn? Dữ liệu đã nhập sẽ mất" (NV-07). | |
| 14 | Lưu đơn hàng | Button | | | Validate toàn bộ form. Nếu hợp lệ thì `POST /api/orders`. Thành công: toast "SYSS-0001: Tạo đơn DH-yyMMdd-XXXXX thành công", về SCR-02. BE trả lỗi field thì hiện dưới từng field. | SYSS-0001, SYSS-0002, lỗi theo field |

Mã đơn, ngày tạo, trạng thái 0 và người tạo do hệ thống sinh, không có trên form.

**Flow xử lý từng action**

![Flow SCR-03](images/ui/flow/scr03.png)

### 2.5.5 POP-01 Import đơn hàng (trên SCR-02)

![POP-01](images/ui/pop01.png)

| # | Item | Control / kiểu | Bắt buộc | Giới hạn | Mô tả, xử lý | Mã lỗi |
|---|---|---|---|---|---|---|
| 1 | Tải file mẫu | Link | | | `GET /api/orders/import/template` → `INB_ImportData.xlsx`. | |
| 2 | Chọn file | File upload (kéo thả / chọn) | ✔ | `.xlsx`, ≤ 5 MB, 1 → 1.000 dòng dữ liệu (Q-10) | Chỉ chọn 1 file, hiện tên + dung lượng, có nút xóa file. | Chưa chọn → SYSS-0011 · Sai đuôi, sai mẫu hoặc không có dòng dữ liệu → SYSS-0012 · > 5 MB hoặc > 1.000 dòng → SYSS-0010 |
| 3 | Import | Button | | | Bật khi đã chọn file. `POST /api/orders/import` (multipart). Mỗi dòng được kiểm tra như SCR-03; tất cả hợp lệ thì lưu trong 1 transaction. | |
| 4 | Kết quả lỗi | Alert + tự tải file | | | Có ≥ 1 dòng lỗi: rollback toàn bộ, không lưu đơn nào. Trả về `INB_ImportError_yyyyMMdd.xlsx` gồm toàn bộ các dòng, thêm cột **Thông tin lỗi**, ví dụ `Chuỗi vượt quá số ký tự(Tên NCC, Địa chỉ BNH); Thông tin không đúng định dạng(Email BNH)`. | SYSS-0002 |
| 5 | Kết quả thành công | Alert | | | "Import thành công N đơn hàng". Đóng popup thì SCR-02 tìm lại. | SYSS-0001 |

**Cột của file import** (layout và mapping chi tiết ở 2.10.2–2.10.3). Dòng 1 là tiêu đề, dữ liệu bắt đầu từ dòng 2:

| Cột | A | B | C | D | E | F | G | H | I | J | K | L | M |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Tên cột | STT | Tên NCC | Địa chỉ NCC | SĐT NCC | Email NCC | Vĩ độ NCC | Kinh độ NCC | Tên BNH | Địa chỉ BNH | SĐT BNH | Email BNH | Vĩ độ BNH | Kinh độ BNH |

Quy tắc từng cột B → M giống item ① → ⑫ của SCR-03. Ô SĐT phải định dạng Text trong Excel để giữ số 0 đầu. Quy tắc cột **Thông tin lỗi**: mỗi loại lỗi ghi một lần, các cột lỗi liệt kê trong ngoặc, cách nhau bằng dấu phẩy; nhiều loại lỗi cách nhau bằng dấu `;`. Tên cột dùng đúng tên ở dòng tiêu đề.

**Flow xử lý từng action**

![Flow POP-01](images/ui/flow/pop01.png)

### 2.5.6 SCR-04 Chi tiết đơn hàng (`/orders/:orderCode`)

![SCR-04](images/ui/scr04.png)

| # | Item | Control | Mô tả, xử lý | Mã lỗi |
|---|---|---|---|---|
| 1 | Quay lại | Button | Về SCR-02, giữ nguyên điều kiện tìm kiếm (NV-02). | |
| 2 | Xác nhận giao hàng | Button | Chỉ bật khi trạng thái là 1 hoặc 3 (NV-04). Mở POP-02. | |
| 3 | Thông tin đơn hàng | Label (chỉ đọc) | Mã đơn, Ngày tạo đơn, Trạng thái, Ngày giao hàng, Số lần thất bại, Ngày hoàn hàng. | |
| 4 | Thông tin lưu kho | Label | Mã kho, Tên kho, Địa chỉ kho, Ngày lưu kho. Đơn trạng thái 0 hiện "Chưa điều phối". | |
| 5 | Nhà cung cấp | Label | Tên, Địa chỉ, SĐT, Email. | |
| 6 | Bên nhận hàng | Label | Tên, Địa chỉ, SĐT, Email. | |
| 7 | Lịch sử đơn hàng | Table | Cột: Thời gian, Trạng thái, Mã kho, Lý do giao thất bại (chỉ dòng trạng thái 3, dạng `LDx – nội dung`), Người thực hiện. Sắp xếp mới nhất trước, không phân trang. | |
| – | Đơn không tồn tại | Trang thông báo | Mã đơn trên URL không có trong DB (gõ tay hoặc QR cũ): hiện "SYSS-1100: Đơn hàng không tồn tại trong hệ thống" + nút Về danh sách. | SYSS-1100 |

API: `GET /api/orders/{orderCode}` (thông tin + lịch sử).

**Flow xử lý từng action**

![Flow SCR-04](images/ui/flow/scr04.png)

### 2.5.7 POP-02 Xác nhận giao hàng (trên SCR-04)

![POP-02](images/ui/pop02.png)

| # | Item | Control / kiểu | Bắt buộc | Giới hạn | Mô tả, xử lý | Mã lỗi |
|---|---|---|---|---|---|---|
| 1 | Ngày giờ hiện tại | Label / DateTime | | | Đồng hồ chạy theo giây, chỉ để hiển thị. `delivered_at` lấy theo giờ server khi nhận request. | |
| 2 | Kết quả giao hàng | Radio | ✔ | Thành công / Thất bại | Mặc định chưa chọn. | Chưa chọn → SYSS-0011 |
| 3 | Lý do giao thất bại | Combobox / mã LD | ✔ khi chọn "Thất bại" | LD1–LD5 | Chỉ hiện khi chọn "Giao hàng thất bại". Dữ liệu từ `GET /api/fail-reasons`, hiển thị `LDx – nội dung`. | Chưa chọn → SYSS-0011 |
| 4 | Xác nhận | Button | | | Validate ②③ rồi mở hộp ⑥. | |
| 5 | Hủy / ✕ | Button | | | Đóng popup, không lưu. | |
| 6 | Hộp xác nhận | Confirm | | | Nội dung "Xác nhận giao hàng thành công?" hoặc "Xác nhận giao hàng thất bại?". **Bỏ qua mọi lần bấm trong 0,5 giây đầu** sau khi hộp hiện (hộp hiện đè lên nút ④, bấm đúp ④ thì lần bấm thứ hai rơi đúng vào "Đồng ý"). Không thì quay về popup, giữ lựa chọn. Đồng ý thì `POST /api/orders/{code}/delivery` `{result, failReasonCode}`, đang gửi thì không cho đóng popup (C-08). Thành công: toast SYSS-0001, đóng popup, SCR-04 tải lại. Lỗi field (400 + `errors[]`): hiện dưới field, giữ popup. Lỗi khác (404, 409, 5xx, mất mạng): báo lỗi, **đóng popup và tải lại đơn**, vì đơn đã khác lúc mở popup hoặc BE có thể đã ghi xong (gửi lại "thất bại" sẽ bị tính 2 lần). | 400 → lỗi dưới field · Đơn không tồn tại → SYSS-1100 · Trạng thái khác 1/3 (vd. vừa được người khác cập nhật) → SYSS-1101 · 5xx / mất mạng → SYSS-0002 |

**Flow xử lý từng action**

![Flow POP-02](images/ui/flow/pop02.png)

### 2.5.8 SCR-05 Báo cáo thống kê (`/reports`)

![SCR-05](images/ui/scr05.png)

Hai tab dùng chung bộ điều kiện, chỉ khác API và file xuất.

| # | Item | Control / kiểu | Bắt buộc | Giới hạn | Mô tả, xử lý | Mã lỗi |
|---|---|---|---|---|---|---|
| 1 | Tab báo cáo | Tabs | | | **Report01** Số lượng đơn về kho: đếm đơn theo ngày lưu kho. **Report02** Hiệu suất giao hàng: số lượt giao thành công, thất bại và theo từng lý do LD1–LD5. | |
| 2 | Thống kê theo | Radio | ✔ | Ngày / Tháng | Mặc định Ngày. Đổi kiểu thì ③④ đổi định dạng và xóa giá trị. | |
| 3 | Từ ngày / Từ tháng | Date picker | ✔ | `dd/MM/yyyy` hoặc `MM/yyyy` | | Trống → SYSS-0008 |
| 4 | Đến ngày / Đến tháng | Date picker | ✔ | Cách ③ tối đa 15 ngày hoặc 12 tháng | Cùng một cách tính "cách nhau" cho cả 2 kiểu. **Theo ngày** (Q-09): Đến − Từ ≤ 15 ngày, tối đa 16 ngày dữ liệu tính cả 2 đầu; ví dụ 01/12 → 16/12 hợp lệ, 01/12 → 17/12 lỗi. **Theo tháng** (Q-16): (năm×12 + tháng) của Đến − của Từ ≤ 12, tối đa 13 tháng dữ liệu; ví dụ 01/2026 → 01/2027 hợp lệ, 01/2026 → 02/2027 lỗi. | Trống → SYSS-0009 · Vượt giới hạn → SYSS-0010 · Từ > Đến → SYSS-0013 |
| 5 | Kho hàng | Multi-select / mã kho | ✔ | 1–10 kho | Danh sách 20 kho, mặc định kho đăng nhập, hiển thị số kho đã chọn `n/10`. | Trống → SYSS-0011 · > 10 → SYSS-0010 |
| 6 | Xuất Excel | Button | | | Report01: `POST /api/reports/01` → `Report01_yyyyMMddHHmmss.xlsx`, sheet `BaoCao`. Report02: `POST /api/reports/02` → `Report02_yyyyMMddHHmmss.xlsx`, mỗi kho 1 sheet tên là mã kho. Không có dữ liệu vẫn xuất file với số 0. | SYSS-0002 |
| 7 | Xóa điều kiện | Button | | | Trả ②–⑤ về mặc định. | |

**Flow xử lý từng action**

![Flow SCR-05](images/ui/flow/scr05.png)

### 2.5.9 Tổng hợp API theo màn hình (đầu vào cho 2.6)

| Màn hình | API |
|---|---|
| SCR-01 | `POST /api/auth/login` |
| Header | Đăng xuất: không gọi API, FE xóa token (xem 2.6.2) |
| SCR-02 / DLG-01 | `GET /api/warehouses`, `GET /api/orders`, `POST /api/dispatch/run`, `POST /api/labels` |
| SCR-03 | `POST /api/orders` |
| POP-01 | `GET /api/orders/import/template`, `POST /api/orders/import` |
| SCR-04 / POP-02 | `GET /api/orders/{code}`, `GET /api/fail-reasons`, `POST /api/orders/{code}/delivery` |
| SCR-05 | `GET /api/warehouses`, `POST /api/reports/01`, `POST /api/reports/02` |

## 2.6 Thiết kế API (API specification)

### 2.6.1 Quy ước chung

| # | Quy ước |
|---|---|
| A-00 | **Bản máy đọc** `docs/api/openapi.yaml` (OpenAPI 3.1, 14 endpoint): mở bằng Swagger Editor / Redoc hoặc dùng sinh client TypeScript cho FE. |
| A-01 | **Base URL** `/api`. Dev: Vite proxy `/api` → `http://localhost:8080` (không cần CORS). Prod: Nginx proxy cùng domain. |
| A-02 | **Định dạng.** JSON UTF-8, tên field `camelCase`. Thời gian ISO-8601 có offset, ví dụ `2026-11-30T16:45:10+07:00`. Ngày `yyyy-MM-dd`, tháng `yyyy-MM`. Tọa độ là số (`number`). Field không có giá trị trả `null`. |
| A-03 | **Response JSON chuẩn** cho mọi API trả JSON (cả thành công và lỗi): `{ "code", "message", "data", "errors" }`. `errors` chỉ có khi lỗi validate, mỗi phần tử `{ "field", "code", "message" }`. |
| A-04 | **API trả file** (`.xlsx`): thành công trả HTTP 200, `Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`, `Content-Disposition: attachment; filename="<tên file>"`. Lỗi validate/nghiệp vụ vẫn trả JSON chuẩn (FE kiểm tra `Content-Type` để phân biệt). Header được expose: `Content-Disposition`, `X-Result-Code`, `X-Total-Rows`, `X-Error-Rows`. |
| A-05 | **Phân trang.** Query `page` (bắt đầu từ 1, mặc định 1), `size` (10 / 20 / 50, mặc định 10). `data` = `{ items, page, size, totalItems, totalPages }`. |
| A-06 | **Validate.** Kiểm tra toàn bộ field rồi trả **tất cả** lỗi một lần trong `errors` (không dừng ở lỗi đầu). `field` dùng đường dẫn JSON, ví dụ `supplier.phone`, `warehouseCodes`. |
| A-07 | **Transaction.** Mỗi API ghi dữ liệu chạy trong 1 transaction; lỗi thì rollback toàn bộ (kể cả lịch sử và sức chứa kho). |
| A-08 | **Phân quyền** (theo Q-04, chi tiết ở 2.11): mọi user đã đăng nhập được gọi mọi API và xem tất cả đơn; mã kho đăng nhập chỉ dùng làm bộ lọc mặc định trên FE. |

**Ví dụ response:**

```json
// Thành công
{ "code": "SYSS-0001", "message": "Thành công", "data": { "orderCode": "DH-261130-00012" } }

// Lỗi validate (HTTP 400)
{ "code": "SYSS-0002", "message": "Thất bại", "data": null,
  "errors": [
    { "field": "supplier.phone",    "code": "SYSS-0004", "message": "Chuỗi chỉ bao gồm số" },
    { "field": "receiver.latitude", "code": "SYSS-0007", "message": "Số vượt quá giá trị tối đa" } ] }

// Lỗi nghiệp vụ (HTTP 404)
{ "code": "SYSS-1100", "message": "Đơn hàng không tồn tại trong hệ thống", "data": null }
```

**Cấu trúc response chung (A-03).** Mọi API trả JSON đều dùng vỏ này. Mục 2.6.5 chỉ mô tả phần `data` của từng API.

| Field | Kiểu | Null | Mô tả |
|---|---|---|---|
| code | string | | Mã kết quả: `SYSS-0001` khi thành công, các mã khác khi lỗi (2.6.3) |
| message | string | | Nội dung của mã, lấy từ bảng mã; SYSS-0010 đã thay tham số (C-03) |
| data | object / array | ✔ | Dữ liệu trả về; `null` khi lỗi |
| errors | array | ✔ | Chỉ có khi lỗi validate (HTTP 400); không có field này khi thành công |
| errors[].field | string | | Đường dẫn field lỗi, ví dụ `supplier.phone`, `orderCodes[2]` |
| errors[].code | string | | Mã lỗi của field, ví dụ `SYSS-0004` |
| errors[].message | string | | Nội dung lỗi để FE hiện dưới field |

Mọi API trừ API-01 và API-14 cần token; thiếu hoặc hết hạn token → 401 SYSS-0002 (FE về SCR-01). Lỗi không mong muốn → 500 SYSS-0002. Hai lỗi này không nhắc lại ở từng API.

### 2.6.2 Xác thực (JWT)

| Mục | Thiết kế |
|---|---|
| Cơ chế | JWT HS256, stateless. Ký bằng `NimbusJwtEncoder`, kiểm tra bằng `NimbusJwtDecoder` (Spring Security OAuth2 Resource Server). Khóa ký đọc từ biến môi trường `JWT_SECRET` (≥ 32 byte), không commit |
| Cấp token | `POST /api/auth/login` (API duy nhất không cần token, cùng với `GET /actuator/health`) |
| Gửi token | Header `Authorization: Bearer <accessToken>` ở mọi API còn lại |
| Claims | `sub` = username · `uid` = users.id · `wh` = mã kho đăng nhập · `iat` · `exp` |
| Thời hạn | 8 giờ (`expiresIn` = 28800 giây). Không có refresh token: hết hạn thì đăng nhập lại |
| Đăng xuất | Không có API. FE xóa token trong Pinia + `sessionStorage` rồi về SCR-01 (stateless). Token cũ vẫn hợp lệ đến khi hết hạn (chấp nhận: hệ thống nội bộ, tài khoản cố định); thu hồi khẩn cấp = đổi `JWT_SECRET` rồi khởi động lại BE (mọi phiên đăng nhập lại) |
| Lỗi token | Thiếu / sai chữ ký / hết hạn → HTTP 401, `SYSS-0002`, message "Chưa đăng nhập hoặc phiên đăng nhập đã hết hạn". FE interceptor bắt 401 (trừ API login) → về `/login?redirect=…` |
| Mật khẩu | So khớp BCrypt (`BCryptPasswordEncoder`) với `users.password_hash` |

### 2.6.3 HTTP status và mã lỗi

| HTTP | Khi nào | `code` |
|---|---|---|
| 200 | Thành công (đọc, cập nhật, chạy batch, tải file) | SYSS-0001 |
| 201 | Tạo đơn thành công | SYSS-0001 |
| 400 | Lỗi validate input (field) | SYSS-0002 + `errors[]` với SYSS-0003 → 0011, 0013 |
| 400 | File import / tham số sai mẫu | SYSS-0012 |
| 401 | Đăng nhập sai | SYSS-2000 / SYSS-2001 |
| 401 | Thiếu / hết hạn token | SYSS-0002 |
| 404 | Không tìm thấy đơn | SYSS-1100 |
| 409 | Trạng thái đơn không hợp lệ cho thao tác | SYSS-1101 (Xác nhận giao) · SYSS-0014 (Xuất nhãn) |
| 409 | Đang có lượt điều phối khác chạy ("…, vui lòng thử lại sau.") | SYSS-0002 |
| 413 | File upload > 5 MB | SYSS-0010 |
| 422 | Import có dòng lỗi (body là file lỗi `.xlsx`) | Header `X-Result-Code: SYSS-0002` |
| 500 | Lỗi không mong muốn (log stack trace, không trả chi tiết) | SYSS-0002 |

**Bảng mã dùng trong API** (SRS + 4 mã bổ sung theo Q-07, Q-15):

| Mã | Nội dung | Mã | Nội dung |
|---|---|---|---|
| SYSS-0001 | Thành công | SYSS-0009 | Thiếu thông tin thời gian kết thúc |
| SYSS-0002 | Thất bại | SYSS-0010 | Giá trị vượt quá quy định `<số><đơn vị tính>` |
| SYSS-0003 | Chuỗi vượt quá số ký tự | SYSS-0011 * | Thông tin bắt buộc nhập |
| SYSS-0004 | Chuỗi chỉ bao gồm số | SYSS-0012 * | File không đúng định dạng/mẫu |
| SYSS-0005 | Thông tin không đúng định dạng | SYSS-0013 * | Thời gian bắt đầu lớn hơn thời gian kết thúc |
| SYSS-0006 | Số nhỏ hơn giá trị tối thiểu | SYSS-1100 | Đơn hàng không tồn tại trong hệ thống |
| SYSS-0007 | Số vượt quá giá trị tối đa | SYSS-1101 | Đơn hàng không ở trạng thái xác nhận |
| SYSS-0008 | Thiếu thông tin thời gian bắt đầu | SYSS-2000 / 2001 | Tên tài khoản không tồn tại trong hệ thống / Thông tin đăng nhập chưa chính xác |
| SYSS-0014 * | Đơn hàng không ở trạng thái cho phép xuất nhãn | | |

`*` mã bổ sung. Java: `enum ErrorCode { SYSS_0001("SYSS-0001","Thành công"), … }`, message SYSS-0010 nhận tham số (`"15 ngày"`, `"10 kho"`, `"10 đơn hàng"`, `"5 MB"`, `"1000 dòng"`).

### 2.6.4 Danh sách endpoint

| # | Method | Endpoint | Mô tả | Màn hình | Kết quả |
|---|---|---|---|---|---|
| API-01 | POST | `/api/auth/login` | Đăng nhập, cấp JWT | SCR-01 | JSON |
| API-02 | GET | `/api/warehouses` | Danh sách 20 kho | SCR-02, SCR-05 | JSON |
| API-03 | GET | `/api/fail-reasons` | Danh sách LD1–LD5 | POP-02 | JSON |
| API-04 | GET | `/api/orders` | Tìm kiếm, lọc, phân trang đơn | SCR-02 | JSON |
| API-05 | POST | `/api/orders` | Tạo đơn | SCR-03 | JSON |
| API-06 | GET | `/api/orders/{orderCode}` | Chi tiết đơn + lịch sử | SCR-04 | JSON |
| API-07 | POST | `/api/orders/{orderCode}/delivery` | Xác nhận giao thành công/thất bại | POP-02 | JSON |
| API-08 | GET | `/api/orders/import/template` | Tải file mẫu INB_ImportData.xlsx | POP-01 | File |
| API-09 | POST | `/api/orders/import` | Import đơn từ Excel | POP-01 | JSON / File lỗi |
| API-10 | POST | `/api/dispatch/run` | Chạy điều phối thủ công | DLG-01 | JSON |
| API-11 | POST | `/api/labels` | Xuất nhãn ≤ 10 đơn | SCR-02 | File |
| API-12 | POST | `/api/reports/01` | Xuất Report01 – Số đơn về kho | SCR-05 | File |
| API-13 | POST | `/api/reports/02` | Xuất Report02 – Hiệu suất giao | SCR-05 | File |
| API-14 | GET | `/actuator/health` | Kiểm tra sống (không cần token) | Vận hành | JSON |

Hai batch (BATCH-01, BATCH-02) chạy bằng scheduler, không có API riêng; API-10 gọi chung `DispatchService` với BATCH-01.

### 2.6.5 Đặc tả chi tiết

#### API-01 · POST `/api/auth/login` — Đăng nhập

Không cần token. Request:

| Field | Kiểu | Bắt buộc | Ràng buộc | Mã lỗi |
|---|---|---|---|---|
| username | string | ✔ | ≤ 50, trim | SYSS-0011, SYSS-0003 |
| password | string | ✔ | ≤ 100, không trim | SYSS-0011, SYSS-0003 |
| warehouseCode | string | ✔ | ≤ 10, trim, chuyển chữ hoa | SYSS-0011, SYSS-0003 |

```json
{ "username": "user01", "password": "User@123", "warehouseCode": "K-TTT" }
```

Response 200:

```json
{ "code": "SYSS-0001", "message": "Thành công", "data": {
    "accessToken": "eyJhbGciOiJIUzI1NiJ9...", "tokenType": "Bearer", "expiresIn": 28800,
    "user": { "username": "user01", "fullName": "Nhân viên kho 01" },
    "warehouse": { "code": "K-TTT", "name": "Kho Tôn Thất Thuyết" },
    "managedWarehouseCodes": ["K-LH", "K-MD", "K-ND", "K-TTT"] } }
```

| Field | Kiểu | Null | Mô tả |
|---|---|---|---|
| accessToken | string | | JWT HS256 (2.6.2); FE gửi lại trong header `Authorization: Bearer <token>` |
| tokenType | string | | Luôn `Bearer` |
| expiresIn | int | | Số giây token còn hiệu lực (28800 = 8 giờ) |
| user.username | string | | Tên tài khoản, hiện trên header (C-07) |
| user.fullName | string | | Họ tên nhân viên |
| warehouse.code | string | | Mã kho đăng nhập, dùng làm bộ lọc mặc định (NV-02) |
| warehouse.name | string | | Tên kho đăng nhập |
| managedWarehouseCodes | string[] | | Các kho user quản lý (`user_warehouse`), sắp theo mã |

| Lỗi | HTTP | Mã |
|---|---|---|
| Thiếu / quá dài field | 400 | SYSS-0002 + errors |
| Username không tồn tại | 401 | SYSS-2000 |
| Sai mật khẩu, hoặc mã kho không thuộc user / không tồn tại | 401 | SYSS-2001 |

Xử lý: tìm user theo username → so BCrypt → kiểm tra `user_warehouse` JOIN `warehouse.code` → ký JWT.

#### API-02 · GET `/api/warehouses` — Danh sách kho

Không có tham số. Sắp xếp theo `code`.

```json
{ "code": "SYSS-0001", "message": "Thành công", "data": [
    { "code": "K-AC", "name": "Kho Âu Cơ", "address": "213 Âu Cơ, Quảng An, Tây Hồ, Hà Nội",
      "latitude": 21.065802561955337, "longitude": 105.82819945764042, "capacity": 380, "available": 375 } ] }
```

`data` là mảng 20 phần tử:

| Field | Kiểu | Null | Mô tả |
|---|---|---|---|
| code | string | | Mã kho, ví dụ `K-AC` |
| name | string | | Tên kho |
| address | string | | Địa chỉ kho |
| latitude | number | | Vĩ độ |
| longitude | number | | Kinh độ |
| capacity | int | | Sức chứa tối đa |
| available | int | | Số chỗ còn trống hiện tại (cập nhật theo AD-04) |

Không có lỗi nghiệp vụ riêng.

#### API-03 · GET `/api/fail-reasons` — Lý do giao thất bại

Sắp xếp theo `sort_order`.

```json
{ "code": "SYSS-0001", "message": "Thành công", "data": [
    { "code": "LD1", "description": "Khách hàng vắng, hẹn giao sau" },
    { "code": "LD5", "description": "Lý do khác" } ] }
```

`data` là mảng 5 phần tử:

| Field | Kiểu | Null | Mô tả |
|---|---|---|---|
| code | string | | Mã lý do `LD1` → `LD5`, gửi lại ở `failReasonCode` của API-07 |
| description | string | | Nội dung lý do, hiện trong combobox ③ của POP-02 |

Không có lỗi nghiệp vụ riêng.

#### API-04 · GET `/api/orders` — Danh sách đơn

| Query | Kiểu | Bắt buộc | Ràng buộc | Mã lỗi |
|---|---|---|---|---|
| orderCode | string | | ≤ 15; tìm tương đối, không phân biệt hoa/thường | SYSS-0003 |
| phone | string | | ≤ 11, chỉ số; tìm tương đối trên SĐT NCC **hoặc** BNH | SYSS-0003, SYSS-0004 |
| statuses | int[] | | Mỗi giá trị 0–4; lặp tham số `statuses=0&statuses=3` | SYSS-0005 |
| warehouseCodes | string[] | | Mã kho tồn tại; lặp tham số | SYSS-0005 |
| page | int | | ≥ 1, mặc định 1 | SYSS-0006 |
| size | int | | 10 / 20 / 50, mặc định 10 | SYSS-0005 |

Sắp xếp cố định `createdAt` giảm dần, rồi `id` giảm dần. Bỏ trống `statuses` / `warehouseCodes` = không lọc. Response 200:

```json
{ "code": "SYSS-0001", "message": "Thành công", "data": {
    "page": 1, "size": 10, "totalItems": 128, "totalPages": 13,
    "items": [ {
      "orderCode": "DH-261129-00041", "createdAt": "2026-11-29T16:40:12+07:00",
      "status": 3, "statusName": "Giao thất bại",
      "warehouse": { "code": "K-ND", "name": "Kho Nghĩa Đô" },
      "supplier": { "name": "NCC Ví Dụ A", "address": "Số 1 đường Ví Dụ, tỉnh Không Có Thật", "phone": "0000000101", "email": "ncc-a@example.com" },
      "receiver": { "name": "BNH Ví Dụ A", "address": "Số 2 đường Ví Dụ, tỉnh Không Có Thật", "phone": "0000000201", "email": "bnh-a@example.com" },
      "storedAt": "2026-11-29T17:00:02+07:00", "deliveredAt": "2026-11-30T10:05:33+07:00",
      "failCount": 2, "returnedAt": null } ] } }
```

| Field | Kiểu | Null | Mô tả |
|---|---|---|---|
| page | int | | Trang hiện tại |
| size | int | | Số bản ghi/trang |
| totalItems | long | | Tổng số đơn khớp điều kiện |
| totalPages | int | | Tổng số trang; 0 khi không có đơn |
| items | array | | Danh sách đơn của trang; `[]` khi không có đơn (FE hiện "Không có đơn hàng phù hợp") |
| items[].orderCode | string | | Mã đơn `DH-yyMMdd-XXXXX` |
| items[].createdAt | datetime | | Ngày giờ tạo đơn |
| items[].status | int | | Trạng thái 0–4 (C-06) |
| items[].statusName | string | | Tên trạng thái |
| items[].warehouse | object | ✔ | `{ code, name }` kho đang giữ đơn; `null` khi đơn ở trạng thái 0 |
| items[].supplier.name | string | | Tên |
| items[].supplier.address | string | | Địa chỉ |
| items[].supplier.phone | string | | Số điện thoại |
| items[].supplier.email | string | ✔ | Email, `null` nếu không nhập |
| items[].receiver.name | string | | Tên |
| items[].receiver.address | string | | Địa chỉ |
| items[].receiver.phone | string | | Số điện thoại |
| items[].receiver.email | string | ✔ | Email, `null` nếu không nhập |
| items[].storedAt | datetime | ✔ | Ngày giờ lưu kho (điều phối) |
| items[].deliveredAt | datetime | ✔ | Ngày giờ giao gần nhất (thành công hoặc thất bại) |
| items[].failCount | int | | Số lần giao thất bại |
| items[].returnedAt | datetime | ✔ | Ngày giờ hoàn hàng |

| Lỗi | HTTP | Mã |
|---|---|---|
| Tham số sai (quá dài, không phải số, trạng thái/mã kho không hợp lệ) | 400 | SYSS-0002 + errors |

#### API-05 · POST `/api/orders` — Tạo đơn

Request: 2 object `supplier`, `receiver` cùng cấu trúc.

| Field (`supplier.*`, `receiver.*`) | Kiểu | Bắt buộc | Ràng buộc | Mã lỗi |
|---|---|---|---|---|
| name | string | ✔ | ≤ 50 | SYSS-0011, SYSS-0003 |
| address | string | ✔ | ≤ 200 | SYSS-0011, SYSS-0003 |
| phone | string | ✔ | ≤ 11, regex `^[0-9]+$` | SYSS-0011, SYSS-0004, SYSS-0003 |
| email | string | | ≤ 50, định dạng email | SYSS-0005, SYSS-0003 |
| latitude | number | ✔ | −90 → 90 | SYSS-0011, SYSS-0005, SYSS-0006, SYSS-0007 |
| longitude | number | ✔ | −180 → 180 | SYSS-0011, SYSS-0005, SYSS-0006, SYSS-0007 |

```json
{ "supplier": { "name": "NCC Ví Dụ C", "address": "Số 5 đường Ví Dụ, tỉnh Không Có Thật", "phone": "0000000103",
                "email": "ncc-c@example.com", "latitude": 21.0133, "longitude": 105.8133 },
  "receiver": { "name": "BNH Ví Dụ C", "address": "Số 6 đường Ví Dụ, tỉnh Không Có Thật", "phone": "0000000203",
                "email": null, "latitude": 21.0362, "longitude": 105.7906 } }
```

Response 201:

```json
{ "code": "SYSS-0001", "message": "Thành công", "data": {
    "orderCode": "DH-261130-00012", "createdAt": "2026-11-30T15:02:41+07:00", "status": 0, "statusName": "Đơn hàng mới" } }
```

| Field | Kiểu | Null | Mô tả |
|---|---|---|---|
| orderCode | string | | Mã đơn vừa sinh, FE hiện trong toast SYSS-0001 |
| createdAt | datetime | | Ngày giờ tạo |
| status | int | | Luôn 0 |
| statusName | string | | Luôn "Đơn hàng mới" |

| Lỗi | HTTP | Mã |
|---|---|---|
| Thiếu / sai field (A-06, trả tất cả lỗi) | 400 | SYSS-0002 + errors |
| Vượt 99.999 đơn/ngày | 400 | SYSS-0010 ("99999 đơn hàng/ngày") |

Xử lý (1 transaction): validate → lấy số thứ tự từ `order_sequence` (ngày VN) → sinh `DH-yyMMdd-XXXXX` → insert `orders` (status 0, `created_at` = thời điểm nhận request, `created_by` = username) → insert `order_history` (status 0, kho NULL). Vượt 99.999 đơn/ngày → 400 SYSS-0010 ("99999 đơn hàng/ngày").

#### API-06 · GET `/api/orders/{orderCode}` — Chi tiết đơn

Path `orderCode`: sai định dạng `^DH-\d{6}-\d{5}$` hoặc không tồn tại → 404 SYSS-1100. Response 200:

```json
{ "code": "SYSS-0001", "message": "Thành công", "data": {
    "orderCode": "DH-261129-00041", "createdAt": "2026-11-29T16:40:12+07:00",
    "status": 3, "statusName": "Giao thất bại", "canConfirmDelivery": true,
    "warehouse": { "code": "K-ND", "name": "Kho Nghĩa Đô",
                   "address": "Số 29, đường Nghĩa Đô, phường Nghĩa Đô, quận Cầu Giấy, thành phố Hà Nội" },
    "storedAt": "2026-11-29T17:00:02+07:00", "deliveredAt": "2026-11-30T10:05:33+07:00",
    "failCount": 2, "returnedAt": null,
    "supplier": { "name": "NCC Ví Dụ A", "address": "…", "phone": "0000000101", "email": "ncc-a@example.com",
                  "latitude": 21.046, "longitude": 105.796 },
    "receiver": { "name": "BNH Ví Dụ A", "address": "…", "phone": "0000000201", "email": "bnh-a@example.com",
                  "latitude": 21.045, "longitude": 105.792 },
    "histories": [
      { "performedAt": "2026-11-30T10:05:33+07:00", "status": 3, "statusName": "Giao thất bại",
        "warehouseCode": "K-ND", "failReason": { "code": "LD1", "description": "Khách hàng vắng, hẹn giao sau" },
        "performedBy": "user01" },
      { "performedAt": "2026-11-29T16:40:12+07:00", "status": 0, "statusName": "Đơn hàng mới",
        "warehouseCode": null, "failReason": null, "performedBy": "user01" } ] } }
```

Các field giống API-04 (`orderCode`, `createdAt`, `status`, `statusName`, `storedAt`, `deliveredAt`, `failCount`, `returnedAt`, `supplier.*`, `receiver.*`) không nhắc lại. Field thêm:

| Field | Kiểu | Null | Mô tả |
|---|---|---|---|
| canConfirmDelivery | boolean | | `true` khi status ∈ {1, 3}; FE dùng để bật nút Xác nhận giao hàng (NV-04) |
| warehouse.address | string | | Địa chỉ kho (`warehouse` = `null` khi trạng thái 0) |
| supplier.latitude, supplier.longitude | number | | Tọa độ NCC |
| receiver.latitude, receiver.longitude | number | | Tọa độ BNH |
| histories | array | | Lịch sử đơn, mới nhất trước; luôn có ít nhất 1 dòng (lúc tạo) |
| histories[].performedAt | datetime | | Thời điểm thao tác |
| histories[].status, statusName | int, string | | Trạng thái sau thao tác |
| histories[].warehouseCode | string | ✔ | Mã kho; `null` ở dòng tạo đơn (Q-14) |
| histories[].failReason | object | ✔ | `{ code, description }` khi trạng thái 3; `null` với trạng thái khác |
| histories[].performedBy | string | | Username, hoặc `system` khi do batch thực hiện |

| Lỗi | HTTP | Mã |
|---|---|---|
| Mã đơn sai định dạng hoặc không tồn tại | 404 | SYSS-1100 |

#### API-07 · POST `/api/orders/{orderCode}/delivery` — Xác nhận giao hàng

| Field | Kiểu | Bắt buộc | Ràng buộc | Mã lỗi |
|---|---|---|---|---|
| result | string | ✔ | `SUCCESS` \| `FAILED` | SYSS-0011, SYSS-0005 |
| failReasonCode | string | ✔ khi `FAILED` | Mã tồn tại trong `fail_reason`; bỏ qua khi `SUCCESS` | SYSS-0011, SYSS-0005 |

```json
{ "result": "FAILED", "failReasonCode": "LD1" }
```

Response 200:

```json
{ "code": "SYSS-0001", "message": "Thành công", "data": {
    "orderCode": "DH-261129-00041", "status": 3, "statusName": "Giao thất bại",
    "deliveredAt": "2026-11-30T16:45:12+07:00", "failCount": 3 } }
```

| Field | Kiểu | Null | Mô tả |
|---|---|---|---|
| orderCode | string | | Mã đơn |
| status | int | | 2 (giao thành công) hoặc 3 (giao thất bại) |
| statusName | string | | Tên trạng thái mới |
| deliveredAt | datetime | | Giờ server ghi nhận lần giao này |
| failCount | int | | Số lần thất bại sau cập nhật (BATCH-02 hoàn hàng khi ≥ 3) |

FE hiện toast SYSS-0001 rồi gọi lại API-06 để lấy lịch sử mới.

| Lỗi | HTTP | Mã |
|---|---|---|
| Thiếu / sai field | 400 | SYSS-0002 + errors |
| Đơn không tồn tại | 404 | SYSS-1100 |
| Trạng thái khác 1 hoặc 3 | 409 | SYSS-1101 |

Xử lý (1 transaction): `SELECT … FOR UPDATE` đơn → kiểm tra trạng thái → cập nhật `delivered_at` = giờ server, `status` = 2 hoặc 3, `fail_count + 1` nếu thất bại → insert `order_history` (kèm lý do nếu thất bại) → nếu **thành công**: khóa dòng kho (`FOR NO KEY UPDATE`) và `available = LEAST(capacity, available + 1)` (BR-06, AD-04).

#### API-08 · GET `/api/orders/import/template` — File mẫu

Không có tham số. Response 200 là file (A-04):

| Thành phần | Giá trị |
|---|---|
| `Content-Type` | `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` |
| `Content-Disposition` | `attachment; filename="INB_ImportData.xlsx"` |
| Body | File mẫu lấy từ `classpath:/templates/excel/`, chỉ có dòng tiêu đề (cấu trúc ở 2.10.2) |

Không có lỗi nghiệp vụ riêng; thiếu file mẫu trên server → 500 SYSS-0002.

#### API-09 · POST `/api/orders/import` — Import đơn

Request `multipart/form-data`, part `file`.

| Kiểm tra | HTTP | Mã |
|---|---|---|
| Không có file | 400 | SYSS-0011 |
| Không phải `.xlsx`, sai dòng tiêu đề, không có dòng dữ liệu | 400 | SYSS-0012 |
| File > 5 MB | 413 | SYSS-0010 ("5 MB") |
| > 1.000 dòng dữ liệu | 400 | SYSS-0010 ("1000 dòng") |
| ≥ 1 dòng lỗi (validate như API-05) | **422** | Trả file lỗi, header `X-Result-Code: SYSS-0002` |

Thành công (200, JSON), đã lưu toàn bộ trong 1 transaction:

```json
{ "code": "SYSS-0001", "message": "Thành công", "data": {
    "totalRows": 250, "createdCount": 250,
    "firstOrderCode": "DH-261130-00013", "lastOrderCode": "DH-261130-00262" } }
```

| Field | Kiểu | Null | Mô tả |
|---|---|---|---|
| totalRows | int | | Số dòng dữ liệu trong file |
| createdCount | int | | Số đơn đã tạo; luôn bằng `totalRows` vì lưu tất cả hoặc không lưu gì |
| firstOrderCode | string | | Mã đơn đầu tiên được sinh |
| lastOrderCode | string | | Mã đơn cuối cùng được sinh |

Có dòng lỗi (422): body là file `INB_ImportError_yyyyMMdd.xlsx` (toàn bộ dòng + cột "Thông tin lỗi", ví dụ `Chuỗi vượt quá số ký tự(Tên NCC, Địa chỉ BNH); Thông tin không đúng định dạng(Email BNH)`). Header `X-Total-Rows: 250`, `X-Error-Rows: 3`. Không có bản ghi nào được lưu.

| Thành phần (422) | Giá trị |
|---|---|
| `Content-Type` | `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` |
| `Content-Disposition` | `attachment; filename="INB_ImportError_yyyyMMdd.xlsx"` |
| `X-Result-Code` | `SYSS-0002`; FE dùng để biết đây là file lỗi, không phải thành công |
| `X-Total-Rows` / `X-Error-Rows` | Tổng số dòng / số dòng lỗi, FE dùng để báo số dòng lỗi |
| Body | File lỗi (cấu trúc ở 2.10.3) |

Các lỗi ở bảng kiểm tra phía trên (400, 413) trả JSON chuẩn, không có file.

#### API-10 · POST `/api/dispatch/run` — Chạy điều phối thủ công

Không có body. Dùng chung `DispatchService` với BATCH-01: advisory lock → tối đa 100 đơn trạng thái 0 (cũ nhất trước) → kho còn trống gần BNH nhất (Haversine) → trạng thái 1, `stored_at` = thời điểm lượt chạy → lịch sử (`performed_by` = username; batch tự chạy ghi `system`) → trừ `available` theo chênh lệch (AD-04) → ghi `batch_log` (`trigger_type` = MANUAL).

```json
{ "code": "SYSS-0001", "message": "Thành công", "data": {
    "batchLogId": 152, "totalCount": 100, "assignedCount": 87, "skippedCount": 13,
    "startedAt": "2026-11-30T16:50:00+07:00", "finishedAt": "2026-11-30T16:50:01+07:00" } }
```

| Lỗi | HTTP | Mã |
|---|---|---|
| Lượt khác (batch hoặc user khác) đang chạy | 409 | SYSS-0002, message "Đang có lượt điều phối khác chạy, vui lòng thử lại sau." (`batch_log` ghi SKIPPED) |

Không có đơn mới → 200 với `totalCount` = 0.

| Field | Kiểu | Null | Mô tả |
|---|---|---|---|
| batchLogId | long | | Id dòng `batch_log` của lượt chạy |
| totalCount | int | | Số đơn trạng thái 0 lấy ra trong lượt (≤ 100) |
| assignedCount | int | | Số đơn đã xếp kho (sang trạng thái 1) |
| skippedCount | int | | Số đơn chưa xếp được vì không còn kho trống, giữ trạng thái 0 |
| startedAt / finishedAt | datetime | | Thời điểm bắt đầu / kết thúc lượt |

FE hiện "Đã xếp kho `assignedCount`/`totalCount` đơn" và số đơn chưa có kho trống (DLG-01).

#### API-11 · POST `/api/labels` — Xuất nhãn

| Field | Kiểu | Bắt buộc | Ràng buộc | Mã lỗi |
|---|---|---|---|---|
| orderCodes | string[] | ✔ | 1–10 phần tử, bỏ trùng | SYSS-0011, SYSS-0010 ("10 đơn hàng") |

```json
{ "orderCodes": ["DH-261130-00003", "DH-261129-00041"] }
```

Response 200 là file (A-04):

| Thành phần | Giá trị |
|---|---|
| `Content-Type` | `application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` |
| `Content-Disposition` | `attachment; filename="Labels_yyyyMMdd.xlsx"` (ngày xuất) |
| Body | Mỗi đơn 1 sheet tên là mã đơn, theo thứ tự gửi lên; khổ A5, Code128 + QR `${app.public-url}/orders/{orderCode}` (cấu trúc ở 2.10.4) |

| Lỗi | HTTP | Mã |
|---|---|---|
| Có mã không tồn tại | 404 | SYSS-1100, `errors[]` liệt kê từng mã (`field` = `orderCodes[i]`) |
| Có đơn không ở trạng thái 1 hoặc 3 (Q-11, Q-15) | 409 | SYSS-0014, `errors[]` liệt kê mã; không xuất file nào |
| Danh sách rỗng hoặc > 10 mã | 400 | SYSS-0002 + errors (SYSS-0011 / SYSS-0010) |

#### API-12 · POST `/api/reports/01` và API-13 · POST `/api/reports/02` — Báo cáo

Cùng request:

| Field | Kiểu | Bắt buộc | Ràng buộc | Mã lỗi |
|---|---|---|---|---|
| periodType | string | ✔ | `DAY` \| `MONTH` | SYSS-0011, SYSS-0005 |
| from | string | ✔ | `yyyy-MM-dd` (DAY) hoặc `yyyy-MM` (MONTH) | Thiếu → SYSS-0008 · sai định dạng → SYSS-0005 |
| to | string | ✔ | Như `from`; `to` ≥ `from`; DAY: `to − from` ≤ 15 ngày (Q-09); MONTH: `(năm×12 + tháng)` chênh ≤ 12 (Q-16) | Thiếu → SYSS-0009 · `from` > `to` → SYSS-0013 · vượt → SYSS-0010 ("15 ngày" / "12 tháng") |
| warehouseCodes | string[] | ✔ | 1–10 mã kho tồn tại | SYSS-0011 · > 10 → SYSS-0010 ("10 kho") · không tồn tại → SYSS-0005 |

```json
{ "periodType": "DAY", "from": "2026-11-16", "to": "2026-11-30", "warehouseCodes": ["K-TTT", "K-ND"] }
```

| API | Dữ liệu | File trả về |
|---|---|---|
| API-12 Report01 | Số đơn có `stored_at` trong kỳ, theo kho × ngày/tháng | `Report01_yyyyMMddHHmmss.xlsx`, sheet `BaoCao` |
| API-13 Report02 | Từ `order_history` status 2/3: số lượt giao thành công, thất bại, LD1 → LD5, theo kho × ngày/tháng | `Report02_yyyyMMddHHmmss.xlsx`, mỗi kho 1 sheet tên = mã kho |

Response 200 là file (A-04): `Content-Type` như API-11, `Content-Disposition: attachment; filename="Report01_yyyyMMddHHmmss.xlsx"` (hoặc `Report02_…`). Cấu trúc file ở 2.10.5 và 2.10.6. Ngày/tháng không có dữ liệu vẫn có dòng với giá trị 0.

| Lỗi | HTTP | Mã |
|---|---|---|
| Thiếu / sai điều kiện (bảng request phía trên) | 400 | SYSS-0002 + errors (SYSS-0005, 0008, 0009, 0010, 0011, 0013) |

#### API-14 · GET `/actuator/health` — Kiểm tra sống

Không cần token, dùng để kiểm tra BE còn sống khi deploy (bước 8) và khi giám sát. Response do Spring Boot Actuator trả, **không** dùng vỏ chuẩn A-03.

```json
{ "status": "UP" }
```

| HTTP | `status` | Khi nào |
|---|---|---|
| 200 | `UP` | Ứng dụng chạy và kết nối được DB |
| 503 | `DOWN` | Không kết nối được DB (health của mail đã tắt, Q-08) |

### 2.6.6 Ánh xạ sang code (gợi ý cho bước Coding)

| Endpoint | Controller → Service | DTO request / response |
|---|---|---|
| API-01 | `AuthController.login` → `AuthService` | `LoginRequest` / `LoginResponse` |
| API-02, 03 | `MasterDataController` → repo trực tiếp | – / `WarehouseDto`, `FailReasonDto` |
| API-04 → 07 | `OrderController` → `OrderService`, `DeliveryService` | `OrderSearchCriteria`, `CreateOrderRequest`, `DeliveryRequest` / `OrderListItem`, `OrderDetail`, `PageResponse<T>` |
| API-08, 09 | `ImportController` → `ImportService` | `MultipartFile` / `ImportResult` hoặc `byte[]` |
| API-10 | `DispatchController` → `DispatchService` | – / `DispatchResult` |
| API-11 | `LabelController` → `LabelService` | `LabelRequest` / `byte[]` |
| API-12, 13 | `ReportController` → `ReportService` | `ReportRequest` / `byte[]` |

Validate bằng Bean Validation với message key là mã lỗi, ví dụ `@NotBlank(message = "SYSS-0011")`, `@Size(max = 50, message = "SYSS-0003")`, `@Pattern(regexp = "^[0-9]*$", message = "SYSS-0004")`, `@DecimalMin(value = "-90", message = "SYSS-0006")`. `GlobalExceptionHandler` chuyển `MethodArgumentNotValidException` thành `errors[]`, và `BusinessException(ErrorCode, HttpStatus)` thành response chuẩn.

## 2.7 Detail Design (sequence, SQL, transaction)

### 2.7.0 Danh sách function và quy ước chung

| ID | Function | API / Trigger | FR / UC |
|---|---|---|---|
| F-01 | Đăng nhập | API-01 | FR-01 / UC-01 |
| F-02 | Danh sách đơn | API-04 (+ API-02) | FR-02 / UC-02 |
| F-03 | Tạo đơn | API-05 | FR-03 / UC-03 |
| F-04 | Import đơn | API-08, API-09 | FR-04 / UC-04 |
| F-05 | Điều phối đơn | BATCH-01 + API-10 | FR-05 / UC-05 |
| F-06 | Chi tiết đơn | API-06 | FR-06 / UC-06 |
| F-07 | Xuất nhãn | API-11 | FR-07 / UC-07 |
| F-08 | Xác nhận giao hàng | API-07 (+ API-03) | FR-08 / UC-08 |
| F-09 | Hoàn hàng | BATCH-02 | FR-09 / UC-09 |
| F-10 | Report01 / Report02 | API-12, API-13 | FR-10, FR-11 / UC-10 |

**Thành phần dùng chung**

| Thành phần | Trách nhiệm |
|---|---|
| Security (OAuth2 Resource Server) | `NimbusJwtDecoder` đọc `Authorization: Bearer`, kiểm tra chữ ký + hạn; `CurrentUserConverter` đặt `CurrentUser(uid, username, warehouseCode)` vào `SecurityContext`. Lỗi → 401 SYSS-0002 (2.11.4) |
| `GlobalExceptionHandler` | `MethodArgumentNotValidException` → 400 + `errors[]`; `BusinessException(code, http, args)` → response chuẩn; `MaxUploadSizeExceededException` → 413 SYSS-0010; `Exception` khác → log + 500 SYSS-0002 |
| `OrderInputValidator` | Validate 1 bộ NCC + BNH, trả danh sách `FieldError(field, code)`. Dùng chung cho F-03 (qua Bean Validation) và F-04 (từng dòng Excel) để quy tắc giống hệt nhau |
| `OrderCodeGenerator` | Cấp 1 hoặc N số thứ tự trong ngày từ `order_sequence`, trả mã `DH-yyMMdd-XXXXX` |
| `OrderHistoryWriter` | Ghi 1 dòng `order_history` cho mỗi lần tạo/đổi trạng thái (NFR-02) |
| `WarehouseCapacityService` | `reserve(whId, n)` và `release(whId, n)`: khóa dòng kho + cập nhật theo chênh lệch (BR-05, BR-06) |
| `BatchLockService` | `tryLock(key)` = `pg_try_advisory_xact_lock(hashtext(key))`, key `WMS_DISPATCH`, `WMS_RETURN` |
| `BatchLogService` | Ghi/cập nhật `batch_log` trong transaction riêng (`REQUIRES_NEW`) để log vẫn còn khi lượt chạy rollback |
| `Clock` (bean) | `Clock.system(ZoneId.of("Asia/Ho_Chi_Minh"))`. Mỗi request/lượt batch lấy `now` **một lần** rồi dùng cho mọi cột thời gian. |

**Chính sách transaction và khóa**

| Function | Transaction | Khóa |
|---|---|---|
| F-01, F-02, F-07, F-10 | `@Transactional(readOnly = true)` | Không |
| F-06 Chi tiết đơn | `@Transactional(readOnly = true, isolation = REPEATABLE_READ)` | Không |
| F-03 Tạo đơn | 1 transaction | Dòng `order_sequence` của ngày (do UPSERT) đến khi commit |
| F-04 Import | Validate ngoài transaction; lưu trong 1 transaction | Như F-03 |
| F-05 Điều phối | 1 transaction / lượt (T1) + log `REQUIRES_NEW` | Advisory `WMS_DISPATCH` → các đơn (`FOR UPDATE SKIP LOCKED`) → các kho (`FOR NO KEY UPDATE`, theo id) |
| F-08 Xác nhận giao | 1 transaction | Đơn (`FOR UPDATE`) → kho (`FOR NO KEY UPDATE`) |
| F-09 Hoàn hàng | 1 transaction / lượt (T1), gửi mail sau commit | Advisory `WMS_RETURN` → các đơn (`FOR UPDATE SKIP LOCKED`) → các kho (`FOR NO KEY UPDATE`, theo id) |

- Isolation mặc định **READ COMMITTED** của PostgreSQL; tính đúng đắn dựa vào khóa dòng, không cần SERIALIZABLE. Riêng **F-06** đọc bằng **REPEATABLE READ** (xem 2.7.6).
- **Thứ tự khóa cố định:** advisory lock → dòng `orders` → dòng `warehouse` (id tăng dần). Mọi function theo cùng thứ tự nên không xảy ra deadlock.
- **Dòng `warehouse` luôn khóa bằng `FOR NO KEY UPDATE`, không dùng `FOR UPDATE`.** Khóa ngoại `orders.warehouse_id` và `order_history.warehouse_id` làm mỗi lần UPDATE/INSERT đơn hoặc lịch sử giữ khóa `KEY SHARE` trên dòng kho. `FOR UPDATE` xung đột với `KEY SHARE`, nên 2 transaction cùng đụng 1 kho (ví dụ F-08 và BATCH-01) chờ nhau và PostgreSQL báo `deadlock detected` (đã tái hiện bằng test ở bước Coding). `FOR NO KEY UPDATE` không xung đột với `KEY SHARE` nhưng vẫn chặn 2 transaction cùng sửa `available`, nên vẫn giữ được AD-04. Câu UPDATE không đổi khóa chính nên PostgreSQL cũng chỉ lấy khóa mức này.
- Dòng `orders` vẫn khóa bằng `FOR UPDATE` (Q-DV-1) và `FOR UPDATE SKIP LOCKED` (Q-DP-2, Q-RT-1).
- Mọi `RuntimeException` trong transaction → rollback toàn bộ (đơn, lịch sử, số chỗ kho).
- Log: mỗi request ghi `username`, API, thời gian xử lý; batch ghi `batch_log` + log INFO tóm tắt; mail lỗi log WARN kèm mã đơn.

**Quy ước sequence diagram** (áp dụng cho F-01 → F-10, sơ đồ luồng request ở 2.1.1 và BATCH-01/02 ở 2.8, 2.9; nguồn `docs/images/dd/src/*.mmd`)

| # | Quy ước |
|---|---|
| SD-01 | **Thành phần (participant).** `User` (actor) → `FE (SCR-xx / POP-xx)` → Controller → Service → thành phần dùng chung → `PostgreSQL`. Tên class đúng như cấu trúc source 2.1.4. Batch bắt đầu từ `DispatchJob` / `ReturnJob`. |
| SD-02 | **Mũi tên.** Chỉ dùng 2 loại: nét liền `->>` là gọi hàm / gửi request / chạy SQL; nét đứt `-->>` là trả kết quả / response / ném exception. Xử lý nội bộ (validate, tính toán, gán biến) ghi bằng note vàng bên phải lifeline của thành phần đó, không vẽ mũi tên tự gọi (tránh nhãn chồng lên số bước). Câu SQL INSERT/UPDATE không vẽ mũi tên trả về; SELECT luôn có mũi tên trả về kèm tên kết quả. |
| SD-03 | **Nội dung message.** Gọi hàm: `method(tham số)`. Request: `METHOD /đường-dẫn {body}`. SQL: mã câu SQL ở 2.7/2.8/2.9 (Q-xx) + mô tả ngắn. Response: `<HTTP> <mã>`, ví dụ `200 SYSS-0001 + data`, `404 SYSS-1100`. |
| SD-04 | **Biểu thức điều kiện** của `alt` / `else` / `opt` / `loop` viết dạng `biến toán_tử giá_trị`, dùng `=`, `≠`, `>`, `≥`, `∈`, `∉`, `∅`, `∧`, `∨`; tên biến theo code (`errors`, `order`, `status`, `locked`). Mỗi `alt` phủ đủ mọi trường hợp: nhánh `else` cuối ghi điều kiện ngược lại (không ghi chung chung "Hợp lệ"). Nhánh lỗi đặt trước, nhánh thành công đặt cuối. |
| SD-05 | **Thứ tự kiểm tra** giống nhau ở mọi API: FE `validate(form)` → Controller `@Valid` (lỗi → `400 SYSS-0002 + errors[]`) → Service kiểm tra nghiệp vụ. |
| SD-06 | **Lỗi nghiệp vụ.** Service `throw BusinessException(mã)` → Controller trả `<HTTP> <mã>` (qua `GlobalExceptionHandler`) → FE hiển thị cho User. Mọi nhánh kết thúc ở User (hoặc ở Job với batch). |
| SD-07 | **Transaction** ghi bằng note trên Service và PostgreSQL: `BEGIN` / `COMMIT` / `ROLLBACK`; đọc dữ liệu: `BEGIN (readOnly)` … `END`. Batch dùng `T1` cho transaction chính. |
| SD-08 | Mọi sơ đồ đánh số bước (`autonumber`), số đặt ở đầu mũi tên phía bên gửi. Số ① ② … trong message là số item trên mockup ở 2.5. Khung `alt` / `opt` / `loop` vẽ nét liền, điều kiện in đậm ngay cạnh nhãn khung. |

### 2.7.1 F-01 Đăng nhập

![F-01](images/dd/f01.png)

**Xử lý**

1. Bean Validation `LoginRequest`: thiếu/quá dài → 400 (SYSS-0011, SYSS-0003). Trim `username`, `warehouseCode`; `warehouseCode` chuyển chữ hoa.
2. Tìm user theo username (Q-LG-1). Không có → 401 **SYSS-2000**.
3. `BCryptPasswordEncoder.matches(password, password_hash)`. Sai → 401 **SYSS-2001**.
4. Lấy các kho user quản lý (Q-LG-2). `warehouseCode` không nằm trong danh sách (kể cả mã kho không tồn tại) → 401 **SYSS-2001**.
5. Ký JWT bằng `JwtEncoder` (Nimbus, HS256, `JWT_SECRET`): `sub` = username, `uid`, `wh` = mã kho, `iat`, `exp` = now + 8h. Trả `LoginResponse` (user, kho đăng nhập, `managedWarehouseCodes`).

```sql
-- Q-LG-1
SELECT id, username, password_hash, full_name FROM users WHERE username = :username;
-- Q-LG-2
SELECT w.code, w.name
  FROM user_warehouse uw JOIN warehouse w ON w.id = uw.warehouse_id
 WHERE uw.user_id = :userId ORDER BY w.code;
```

### 2.7.2 F-02 Danh sách đơn

![F-02](images/dd/f02.png)

**Xử lý**

1. Validate query (2.6, API-04). `orderCode`, `phone` rỗng sau trim → coi như không lọc.
2. Dựng điều kiện động (JPA `Specification` hoặc `NamedParameterJdbcTemplate`), chỉ thêm điều kiện có giá trị. Bộ lọc kho: đổi `warehouseCodes` sang `whIds` bằng danh sách 20 kho đã cache (master data, không đổi khi chạy) rồi lọc **`o.warehouse_id = ANY(:whIds)`** để dùng được `ix_orders_wh_status_created`. Mã kho không tồn tại đã bị chặn ở bước 1 (400 SYSS-0005, API-04), nên việc đổi mã → id luôn đủ.
3. Chạy Q-LS-1 (đếm) → nếu `totalItems = 0` trả trang rỗng, không chạy Q-LS-2.
4. Chạy Q-LS-2, map sang `OrderListItem` (`statusName` theo enum, `warehouse` = null khi chưa điều phối).
5. `page` lớn hơn `totalPages` → trả `items` rỗng (không báo lỗi).

```sql
-- Điều kiện động <W> (chỉ ghép phần có tham số)
--   o.order_code ILIKE '%' || :orderCode || '%'
--   (o.supplier_phone LIKE '%' || :phone || '%' OR o.receiver_phone LIKE '%' || :phone || '%')
--   o.status = ANY(:statuses)
--   o.warehouse_id = ANY(:whIds)       -- whIds đổi từ warehouseCodes ở bước 2
-- Q-LS-1
SELECT count(*) FROM orders o LEFT JOIN warehouse w ON w.id = o.warehouse_id WHERE <W>;
-- Q-LS-2
SELECT o.order_code, o.created_at, o.status, w.code AS wh_code, w.name AS wh_name,
       o.supplier_name, o.supplier_address, o.supplier_phone, o.supplier_email,
       o.receiver_name, o.receiver_address, o.receiver_phone, o.receiver_email,
       o.stored_at, o.delivered_at, o.fail_count, o.returned_at
  FROM orders o LEFT JOIN warehouse w ON w.id = o.warehouse_id
 WHERE <W>
 ORDER BY o.created_at DESC, o.id DESC
 LIMIT :size OFFSET (:page - 1) * :size;
```

Ký tự `%` và `_` trong từ khóa được escape trước khi ghép `LIKE`. Index dùng: GIN `pg_trgm` (mã đơn, SĐT), `ix_orders_wh_status_created`, `ix_orders_created`.

### 2.7.3 F-03 Tạo đơn

![F-03](images/dd/f03.png)

**Xử lý** (1 transaction)

1. Bean Validation `CreateOrderRequest` (quy tắc 2.5.4). Lỗi → 400 + `errors[]`, không mở transaction.
2. `now` = `Clock` tại thời điểm nhận request; `today` = `now.toLocalDate()` (giờ VN).
3. `OrderCodeGenerator.next(today)` (Q-CR-1). `last_value` > 99.999 → DB báo vi phạm `ck_order_seq_range` → bắt lỗi, trả 400 **SYSS-0010** ("99999 đơn hàng/ngày").
4. Insert đơn (Q-CR-2): `status` 0, `warehouse_id` NULL, `created_at` = `now`, `created_by` = username.
5. `OrderHistoryWriter`: status 0, kho NULL (Q-14), `performed_by` = username, `performed_at` = `now` (Q-CR-3).
6. Commit, trả `orderCode`, `createdAt`, `status`.

```sql
-- Q-CR-1: cấp n số liên tiếp (tạo đơn n = 1; import n = số dòng)
INSERT INTO order_sequence (seq_date, last_value) VALUES (:today, :n)
ON CONFLICT (seq_date) DO UPDATE
   SET last_value = order_sequence.last_value + :n, updated_at = now()
RETURNING last_value;           -- số được cấp: last_value - n + 1 .. last_value
-- Q-CR-2
INSERT INTO orders (order_code, status, supplier_name, supplier_address, supplier_phone, supplier_email,
                    supplier_lat, supplier_lon, receiver_name, receiver_address, receiver_phone,
                    receiver_email, receiver_lat, receiver_lon, created_at, created_by)
VALUES (:orderCode, 0, :sName, :sAddress, :sPhone, :sEmail, :sLat, :sLon,
        :rName, :rAddress, :rPhone, :rEmail, :rLat, :rLon, :now, :username)
RETURNING id;
-- Q-CR-3 (OrderHistoryWriter, dùng chung mọi function)
INSERT INTO order_history (order_id, warehouse_id, status, fail_reason_code, performed_by, performed_at)
VALUES (:orderId, :warehouseId, :status, :failReasonCode, :performedBy, :performedAt);
```

**Đồng thời:** UPSERT khóa dòng `order_sequence` của ngày đến khi commit, nên 2 request tạo đơn cùng lúc nhận 2 số khác nhau; request sau chờ request trước commit (vài ms). Nếu transaction rollback, số đã cấp cũng rollback, nên mã đơn không bị nhảy cóc.

### 2.7.4 F-04 Import đơn

![F-04](images/dd/f04.png)

**Xử lý**

1. Controller: không có part `file` → 400 SYSS-0011. Spring `max-file-size = 5MB` → 413 SYSS-0010 ("5 MB").
2. Mở workbook bằng POI (`XSSFWorkbook`). Lỗi đọc / không phải `.xlsx` / dòng 1 khác tiêu đề mẫu (13 cột A → M) / không có dòng dữ liệu → 400 **SYSS-0012**. Dòng dữ liệu > 1.000 → 400 **SYSS-0010** ("1000 dòng"). Dòng trống hoàn toàn bị bỏ qua.
3. Đọc mỗi ô dạng chuỗi (`DataFormatter`, giữ số 0 đầu ở SĐT), trim. Gọi `OrderInputValidator` cho từng dòng, gom lỗi theo dòng.
4. **Có ≥ 1 dòng lỗi:** không mở transaction. Copy toàn bộ dòng sang file lỗi, thêm cột N "Thông tin lỗi" theo quy tắc: gom theo loại lỗi, mỗi loại ghi một lần với danh sách cột trong ngoặc, cách nhau dấu phẩy; các loại cách nhau `; ` (ví dụ `Chuỗi vượt quá số ký tự(Tên NCC, Địa chỉ BNH); Thông tin không đúng định dạng(Email BNH)`). Trả **422** + file `INB_ImportError_yyyyMMdd.xlsx`, header `X-Total-Rows`, `X-Error-Rows`.
5. **Tất cả hợp lệ** (1 transaction): Q-CR-1 với `n` = số dòng để giữ N số liên tiếp → insert N đơn bằng `JdbcTemplate.batchUpdate` (lô 100 dòng, JDBC URL có `reWriteBatchedInserts=true`), `created_at` = cùng một `now`. **Không** dùng `saveAll` của JPA: entity có PK `IDENTITY` nên Hibernate tắt JDBC batch, 1.000 dòng sẽ thành 1.000 câu INSERT. Không cần lấy lại id vì Q-IM-1 tìm theo `order_code` → ghi lịch sử bằng Q-IM-1 → commit. Bất kỳ lỗi nào (kể cả vượt 99.999) → rollback toàn bộ, không đơn nào được lưu (NFR-02).
6. Trả `totalRows`, `createdCount`, `firstOrderCode`, `lastOrderCode`.

```sql
-- Q-IM-1: lịch sử trạng thái 0 cho toàn bộ đơn vừa import
INSERT INTO order_history (order_id, warehouse_id, status, fail_reason_code, performed_by, performed_at)
SELECT id, NULL, 0, NULL, created_by, created_at FROM orders WHERE order_code = ANY(:orderCodes);
```

API-08 (file mẫu): đọc `classpath:/templates/excel/INB_ImportData.xlsx`, stream nguyên file.

### 2.7.5 F-05 Điều phối đơn (BATCH-01 + nút thủ công)

![F-05](images/dd/f05.png)

| Mục | BATCH-01 | Nút thủ công (API-10) |
|---|---|---|
| Trigger | `@Scheduled(cron = "0 */20 * * * *", zone = "Asia/Ho_Chi_Minh")` | `POST /api/dispatch/run` |
| `performed_by` | `system` | username |
| `batch_log.trigger_type` | SCHEDULE | MANUAL |
| Khi lượt khác đang chạy | Ghi SKIPPED, kết thúc | Ghi SKIPPED, trả 409 "Đang có lượt điều phối khác chạy, vui lòng thử lại sau." |

**Xử lý** (`DispatchService.run`, transaction T1)

1. `runAt` = `Clock.now()`. `BatchLockService.tryLock("WMS_DISPATCH")` (Q-DP-1). `false` → ghi SKIPPED và trả `Optional.empty()` (job kết thúc, nút trả 409 như bảng trên).
2. `BatchLogService.start(...)` → `batch_log` RUNNING (`REQUIRES_NEW`).
3. Lấy tối đa 100 đơn trạng thái 0 có `created_at <= runAt`, cũ nhất trước, khóa dòng (Q-DP-2, BR-01). Không có đơn → `totalCount` = 0, commit, log SUCCESS.
4. Đọc 20 kho với `available` (Q-DP-3), giữ `free[kho]` trong bộ nhớ. Không khóa ở bước này vì trong lúc chạy chỉ có thao tác **cộng** chỗ (F-08, F-09) chen vào, nên `free` trong bộ nhớ không bao giờ lớn hơn thực tế.
5. Với từng đơn theo thứ tự: lọc kho `free > 0` (BR-02); tính Haversine tới tọa độ BNH; chọn khoảng cách nhỏ nhất, hòa thì mã kho nhỏ hơn (BR-03). Có kho → Q-DP-4 + `OrderHistoryWriter` (status 1, kho, `performed_by`, `runAt`) → `free[kho]--`, `n[kho]++`. Không còn kho → `skipped++`, đơn giữ trạng thái 0 (BR-07).
6. Với từng kho có `n > 0`, theo id tăng dần: `WarehouseCapacityService.reserve(whId, n)` (Q-DP-5, BR-05). Số dòng cập nhật = 0 → ném lỗi → rollback cả lượt.
7. Commit T1 (nhả advisory lock). `BatchLogService.finish(SUCCESS, total, assigned, skipped)`, trả `Optional.of(DispatchResult)`.
8. Exception ở bước 3 → 6 → rollback T1, `batch_log` FAILED + `message`; nút thủ công trả 500 SYSS-0002.

Thuật toán chọn kho và hàm Haversine (`WarehouseSelector.distanceKm`, có chặn `Math.min(1.0, a)`) chỉ viết ở **2.8.4**; SQL Q-DP-1 → Q-DP-5 chỉ viết ở **2.8.5**. API-10 và BATCH-01 gọi cùng `DispatchService`, nên dùng đúng các thành phần đó.

### 2.7.6 F-06 Chi tiết đơn

![F-06](images/dd/f06.png)

**Xử lý**

1. `orderCode` sai định dạng `^DH-\d{6}-\d{5}$` → 404 **SYSS-1100** (không truy vấn DB).
2. Q-DT-1. Không có → 404 **SYSS-1100**.
3. Q-DT-2 lấy lịch sử, mới nhất trước.

Transaction `readOnly`, isolation **REPEATABLE READ**: Q-DT-1 và Q-DT-2 là 2 câu SQL. Ở mức mặc định READ COMMITTED, nếu F-08 hoặc batch commit giữa 2 câu thì trạng thái đơn (đọc trước) và lịch sử (đọc sau) không khớp nhau, ví dụ trạng thái 1 nhưng lịch sử đã có dòng giao thất bại. REPEATABLE READ dùng 1 snapshot cho cả 2 câu nên luôn khớp; transaction chỉ đọc nên không phát sinh lỗi serialization.
4. `canConfirmDelivery` = `status ∈ {1, 3}`.

```sql
-- Q-DT-1
SELECT o.*, w.code AS wh_code, w.name AS wh_name, w.address AS wh_address
  FROM orders o LEFT JOIN warehouse w ON w.id = o.warehouse_id
 WHERE o.order_code = :orderCode;
-- Q-DT-2
SELECT h.performed_at, h.status, w.code AS warehouse_code,
       h.fail_reason_code, fr.description AS fail_reason, h.performed_by
  FROM order_history h
  LEFT JOIN warehouse   w  ON w.id   = h.warehouse_id
  LEFT JOIN fail_reason fr ON fr.code = h.fail_reason_code
 WHERE h.order_id = :orderId
 ORDER BY h.performed_at DESC, h.id DESC;
```

### 2.7.7 F-07 Xuất nhãn

![F-07](images/dd/f07.png)

**Xử lý** (read-only)

1. Validate `orderCodes`: rỗng → SYSS-0011; bỏ trùng; > 10 → SYSS-0010 ("10 đơn hàng").
2. Q-LB-1. Mã không có trong kết quả → 404 **SYSS-1100**, `errors[]` liệt kê từng mã. Báo lỗi cả lần xuất (Q-11).
3. Đơn có `status ∉ {1, 3}` → 409 **SYSS-0014**, `errors[]` liệt kê mã (Q-11, Q-15).
4. Mở `LabelTemp.xlsx`; với mỗi đơn theo thứ tự người dùng chọn: clone sheet mẫu, đặt tên sheet = mã đơn, điền dữ liệu, chèn ảnh Code128 (ZXing `Code128Writer`, nội dung = mã đơn) và QR (`QRCodeWriter`, nội dung = `${app.public-url}/orders/{orderCode}`). Xóa sheet mẫu.
5. Page setup mỗi sheet: A5, lề trên/dưới 1,9 cm, trái/phải 1,4 cm, header/footer 0,8 cm (NFR-06). Trả file `Labels_yyyyMMdd.xlsx` (ngày theo `Clock`).

```sql
-- Q-LB-1
SELECT o.order_code, o.status, o.created_at,
       o.supplier_name, o.supplier_address, o.supplier_phone,
       o.receiver_name, o.receiver_address, o.receiver_phone,
       w.code AS wh_code, w.name AS wh_name, w.address AS wh_address
  FROM orders o LEFT JOIN warehouse w ON w.id = o.warehouse_id
 WHERE o.order_code = ANY(:orderCodes);
```

Vị trí ô trên nhãn: xem 2.10.4.

### 2.7.8 F-08 Xác nhận giao hàng

![F-08](images/dd/f08.png)

**Xử lý** (1 transaction)

1. Validate `DeliveryRequest`: thiếu `result` → SYSS-0011; `FAILED` mà thiếu `failReasonCode` → SYSS-0011; mã lý do không có trong `fail_reason` → SYSS-0005. `SUCCESS` thì bỏ qua `failReasonCode`.
2. Q-DV-1 khóa dòng đơn. Không có → 404 **SYSS-1100**. **Có khóa rồi mới lấy** `now` = `Clock.now()`: nếu lấy `now` trước rồi phải chờ transaction khác (F-08 của người khác, BATCH-02) nhả khóa, lần giao ghi sau sẽ có `delivered_at` / `performed_at` sớm hơn lần ghi trước và lịch sử bị đảo thứ tự.
3. `status ∉ {1, 3}` → 409 **SYSS-1101** (kiểm tra **sau khi khóa**, nên nếu BATCH-02 vừa chuyển đơn sang 4 thì người dùng nhận đúng lỗi này).
4. Q-DV-2: `SUCCESS` → status 2; `FAILED` → status 3, `fail_count + 1`. `delivered_at` = `now` cho cả hai.
5. `OrderHistoryWriter`: status mới, `warehouse_id` của đơn, lý do (chỉ khi 3), username, `now`.
6. Nếu `SUCCESS`: `WarehouseCapacityService.release(whId, 1)` (Q-DV-3, BR-06). Thất bại thì số chỗ không đổi.
7. Commit, trả `status`, `deliveredAt`, `failCount`.

```sql
-- Q-DV-1
SELECT id, status, warehouse_id, fail_count FROM orders WHERE order_code = :orderCode FOR UPDATE;
-- Q-DV-2
UPDATE orders SET status = :newStatus, delivered_at = :now,
       fail_count = fail_count + :inc, updated_at = :now      -- :inc = 1 nếu FAILED, 0 nếu SUCCESS
 WHERE id = :orderId;
-- Q-DV-3: release(whId, n)  (dùng chung với F-09)
SELECT available FROM warehouse WHERE id = :whId FOR NO KEY UPDATE;
UPDATE warehouse SET available = LEAST(capacity, available + :n), updated_at = :now WHERE id = :whId;
```

API-03 (lý do): `SELECT code, description FROM fail_reason ORDER BY sort_order;` — có thể cache trong bộ nhớ vì là master data.

### 2.7.9 F-09 Hoàn hàng (BATCH-02)

![F-09](images/dd/f09.png)

**Xử lý** (`ReturnService.run`, transaction T1 rồi gửi mail)

1. Trigger `@Scheduled(cron = "0 0 10-22 * * *", zone = "Asia/Ho_Chi_Minh")` (gồm lần 22:00, Q-08). `runAt` = `Clock.now()`.
2. `tryLock("WMS_RETURN")` (NFR-04). `false` → `batch_log` SKIPPED, kết thúc. `true` → `batch_log` RUNNING.
3. Q-RT-1: tối đa 100 đơn trạng thái 3, `fail_count ≥ 3`, theo `delivered_at` tăng dần, khóa dòng (`SKIP LOCKED` để không chờ đơn đang được người dùng xác nhận giao).
4. Với từng đơn theo thứ tự: Q-RT-2 (status 4, `returned_at` = `runAt`) → `OrderHistoryWriter` (status 4, kho, `system`, `runAt`) → `m[kho]++` → thêm vào danh sách mail.
5. Sau khi xử lý hết đơn: với từng kho có `m > 0` theo id → `release(whId, m)` (Q-DV-3).
6. Commit T1.
7. Gửi mail theo đúng thứ tự đơn ở bước 4; mỗi đơn gửi **BNH trước, NCC sau** [GĐ: SRS/NFR-07 không quy định thứ tự giữa 2 mail], nội dung theo 2 mẫu SRS (`<Tên BNH>`, `<Mã đơn hàng>`, `<Tên NCC>`, `<Địa chỉ NCC/BNH>`, `<Số lần giao thất bại>`). Người nhận không có email → bỏ qua mail người đó, `skipped_count++`, log WARN `NO_EMAIL`; gửi lỗi → `error_count++`, log WARN `SEND_FAIL`. Cả hai trường hợp đơn vẫn ở trạng thái 4, không rollback (Q-08; giống 2.9.3 bước 7–8, A-04, E-05, E-06).
8. `batch_log` SUCCESS (`total_count`, `success_count`, `skipped_count`, `error_count`, nghĩa từng cột ở 2.2.2). Exception ở bước 3 → 6 → rollback T1, `batch_log` FAILED, không gửi mail nào.

SQL Q-RT-0 → Q-RT-4 (khóa, lấy đơn, đổi trạng thái, ghi lịch sử, cộng chỗ) chỉ viết ở **2.9.6**; mẫu mail ở 2.9.4.

### 2.7.10 F-10 Report01 / Report02

![F-10](images/dd/f10.png)

**Xử lý** (read-only)

1. Validate `ReportRequest`: thiếu `from` → SYSS-0008; thiếu `to` → SYSS-0009; sai định dạng → SYSS-0005; `from > to` → SYSS-0013; DAY: `to − from > 15 ngày` → SYSS-0010 ("15 ngày") (Q-09); MONTH: `(năm_to×12 + tháng_to) − (năm_from×12 + tháng_from) > 12` → SYSS-0010 ("12 tháng") (Q-16; cùng cách tính "cách nhau" với Q-09, ví dụ 2026-01 → 2027-01 hợp lệ); kho rỗng → SYSS-0011; > 10 kho → SYSS-0010 ("10 kho"); mã kho không tồn tại → SYSS-0005.
2. Chuẩn hóa kỳ: DAY → `start = from`, `end = to`, bước `1 day`; MONTH → `start = ngày 1 của from`, `end = ngày 1 của to`, bước `1 month`.
3. Q-RP-1 (Report01) hoặc Q-RP-2 (Report02). `generate_series` tạo đủ mọi kỳ, nên kỳ không có dữ liệu vẫn có dòng giá trị 0. Giờ được quy đổi theo `Asia/Ho_Chi_Minh` để ngày báo cáo đúng ngày VN.
4. Ghi Excel từ template: Report01 → 1 sheet `BaoCao`; Report02 → mỗi kho 1 sheet tên = mã kho (thứ tự theo danh sách chọn). Tên file `Report01_yyyyMMddHHmmss.xlsx` / `Report02_…` theo `Clock`.

```sql
-- Q-RP-1: Report01 – số đơn lưu kho theo kho × kỳ
WITH p AS (
  SELECT gs::date AS period_start, (gs + :step::interval)::date AS period_end
    FROM generate_series(:start::date, :end::date, :step::interval) gs)
SELECT w.code, w.name, p.period_start, count(o.id) AS total
  FROM warehouse w CROSS JOIN p
  LEFT JOIN orders o ON o.warehouse_id = w.id
       AND o.stored_at >= p.period_start::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh'
       AND o.stored_at <  p.period_end::timestamp   AT TIME ZONE 'Asia/Ho_Chi_Minh'
 WHERE w.code = ANY(:warehouseCodes)
 GROUP BY w.code, w.name, p.period_start
 ORDER BY w.code, p.period_start;

-- Q-RP-2: Report02 – lượt giao thành công / thất bại / theo lý do
WITH p AS (… giống Q-RP-1 …)
SELECT w.code, p.period_start,
       count(h.id) FILTER (WHERE h.status = 2)              AS success,
       count(h.id) FILTER (WHERE h.status = 3)              AS failed,
       count(h.id) FILTER (WHERE h.fail_reason_code = 'LD1') AS ld1,
       count(h.id) FILTER (WHERE h.fail_reason_code = 'LD2') AS ld2,
       count(h.id) FILTER (WHERE h.fail_reason_code = 'LD3') AS ld3,
       count(h.id) FILTER (WHERE h.fail_reason_code = 'LD4') AS ld4,
       count(h.id) FILTER (WHERE h.fail_reason_code = 'LD5') AS ld5
  FROM warehouse w CROSS JOIN p
  LEFT JOIN order_history h ON h.warehouse_id = w.id AND h.status IN (2, 3)
       AND h.performed_at >= p.period_start::timestamp AT TIME ZONE 'Asia/Ho_Chi_Minh'
       AND h.performed_at <  p.period_end::timestamp   AT TIME ZONE 'Asia/Ho_Chi_Minh'
 WHERE w.code = ANY(:warehouseCodes)
 GROUP BY w.code, p.period_start
 ORDER BY w.code, p.period_start;
```

Index dùng: `ix_orders_report_stored`, `ix_history_report_dlv`. Theo Q-09: Report01 đếm theo ngày lưu kho; Report02 đếm số **lượt** giao trong lịch sử (một đơn thất bại 2 lần được đếm 2).

### 2.7.11 Kịch bản đồng thời đã xét

| # | Tình huống | Kết quả theo thiết kế |
|---|---|---|
| CC-01 | Bấm Điều phối khi BATCH-01 đang chạy | Advisory lock trả `false` → 409, `batch_log` SKIPPED |
| CC-02 | 2 user tạo đơn cùng lúc | UPSERT `order_sequence` khóa dòng → 2 số khác nhau, không trùng mã |
| CC-03 | Xác nhận giao thành công trong lúc BATCH-01 chạy | F-08 cộng 1 chỗ đã commit; F-05 trừ theo chênh lệch nên không ghi đè mất lượt +1 |
| CC-04 | Xác nhận giao trên đơn mà BATCH-02 đang khóa | F-08 chờ khóa dòng; sau khi BATCH-02 commit thấy status 4 → 409 SYSS-1101 |
| CC-05 | BATCH-02 gặp đơn đang bị F-08 khóa | `SKIP LOCKED` bỏ qua, xử lý ở lượt sau |
| CC-06 | 2 user xác nhận giao cùng một đơn | Người sau chờ khóa dòng, đọc trạng thái mới rồi kiểm tra lại (ví dụ đã thành 2 → SYSS-1101) |
| CC-07 | Import 1.000 dòng trong lúc người khác tạo đơn | Người tạo đơn chờ import commit (giữ dòng `order_sequence`), mã đơn vẫn liên tiếp, không trùng |

## 2.8 Thiết kế batch Điều phối (BATCH-01)

### 2.8.1 Đặc tả batch

| Mục | Giá trị |
|---|---|
| Mã / tên | BATCH-01 · Điều phối đơn hàng về kho (`DISPATCH`) |
| Lịch | `0 */20 * * * *` (Spring cron 6 trường), zone `Asia/Ho_Chi_Minh` → chạy lúc phút 00, 20, 40 mỗi giờ, **72 lượt/ngày** |
| Chạy thủ công | `POST /api/dispatch/run` (DLG-01 trên SCR-02), đồng bộ, trả kết quả ngay |
| Đầu vào | Đơn `status = 0`, tối đa **100** đơn/lượt, `created_at` tăng dần (BR-01) · Snapshot 20 kho (`available`) |
| Đầu ra | Đơn được xếp: `status = 1`, `warehouse_id`, `stored_at = runAt` · 1 dòng `order_history`/đơn · `warehouse.available` giảm theo số đơn nhận · 1 dòng `batch_log` |
| Người thực hiện | `system` (cron) hoặc username (nút) — ghi vào `order_history.performed_by`, `batch_log.triggered_by` |
| Khóa chống chạy trùng | PostgreSQL advisory lock `pg_try_advisory_xact_lock(hashtext('WMS_DISPATCH'))`, dùng chung cho cron và nút |
| Transaction | 1 transaction / lượt (all-or-nothing). `batch_log` ghi ở transaction riêng (`REQUIRES_NEW`) |
| Thời gian dự kiến | < 1 giây / lượt (2.8.8) |

### 2.8.2 Cấu hình (`application.yml`)

```yaml
spring:
  task:
    scheduling:
      pool:
        size: 2                  # BATCH-01 và BATCH-02 chạy trên 2 thread riêng, không chờ nhau
wms:
  batch:
    dispatch:
      enabled: true              # tắt batch tự động khi cần (nút thủ công vẫn dùng được)
      cron: "0 */20 * * * *"
      zone: Asia/Ho_Chi_Minh
      batch-size: 100            # BR-01 / NFR-03
      lock-key: WMS_DISPATCH
      lock-timeout: 5s           # chờ khóa dòng warehouse tối đa 5s (SET LOCAL lock_timeout)
      statement-timeout: 60s     # chặn câu SQL treo
```

```java
@Component
@ConditionalOnProperty(prefix = "wms.batch.dispatch", name = "enabled", havingValue = "true")
public class DispatchJob {                       // đặt ở class: enabled = false thì không tạo bean, không lên lịch
    @Scheduled(cron = "${wms.batch.dispatch.cron}", zone = "${wms.batch.dispatch.zone}")
    public void run() { dispatchService.run(TriggerType.SCHEDULE, "system"); }
}
```

`@ConditionalOnProperty` phải đặt ở **class** `DispatchJob`. Đặt trên method `@Scheduled` không có tác dụng (annotation này chỉ quyết định có tạo bean hay không), nên batch vẫn chạy dù `enabled: false`.

### 2.8.3 Luồng xử lý

![Luồng BATCH-01](images/b8/b8-flow.png)

Ký hiệu flow chart (dùng chung cho 2.8.3 và 2.9.3): hình bo tròn màu đậm = **Bắt đầu / Kết thúc** (mỗi sơ đồ có đúng 1 điểm bắt đầu và 1 điểm kết thúc) · hình chữ nhật = thao tác, đánh số trùng cột **Bước** của bảng bên dưới · hình thoi = điều kiện, mỗi nhánh ghi rõ giá trị · xanh lá = kết thúc thành công · đỏ = nhánh bỏ qua / lỗi · khung nét đứt = các bước chạy trong transaction T1, mũi tên nét đứt đi ra từ khung = exception ở bất kỳ bước nào trong khung · nút viền xanh ↻ = quay lại bước đã ghi (thay cho mũi tên vòng ngược). Nguồn: `docs/images/b8/src/b8-flow.mmd`, `docs/images/b9/src/b9-flow.mmd`.

| Bước | Xử lý | SQL / thành phần |
|---|---|---|
| 1 | `runAt = Clock.now()` (dùng cho mọi cột thời gian của lượt). Mở T1, đặt `SET LOCAL lock_timeout = '5s'`, `SET LOCAL statement_timeout = '60s'` | `DispatchService` |
| 2 | Lấy khóa lượt. `false` → rollback T1, ghi `batch_log` SKIPPED → cron: kết thúc; nút: 409 "Đang có lượt điều phối khác chạy, vui lòng thử lại sau." | Q-DP-1 |
| 3 | Ghi `batch_log` RUNNING (`REQUIRES_NEW`, commit ngay để nhìn thấy lượt đang chạy) | `BatchLogService.start` |
| 4 | Lấy ≤ 100 đơn `status = 0` và `created_at <= runAt` (để `stored_at = runAt` không sớm hơn ngày tạo), theo `created_at, id`, khóa dòng `FOR UPDATE SKIP LOCKED`. Rỗng → bước 8 | Q-DP-2 |
| 5 | Đọc 20 kho (id, code, tọa độ, `available`) — không khóa | Q-DP-3 |
| 6 | Chạy thuật toán chọn kho trong bộ nhớ (2.8.4) → danh sách `assigned`, `skipped`, `reserved[kho] = n` | `WarehouseSelector.select` |
| 7 | Ghi DB: cập nhật đơn được xếp + lịch sử (JDBC batch); sau đó với từng kho có `n > 0` theo **id tăng dần**: khóa dòng kho, trừ `n` | Q-DP-4, Q-DP-4b, Q-DP-5 |
| 8 | Commit T1 (advisory lock tự nhả) → `batch_log` SUCCESS với `total_count`, `success_count` = số đơn được xếp, `skipped_count` = số đơn không còn kho | `BatchLogService.finish` |
| E | Lỗi bất kỳ ở bước 4 → 7 → rollback T1 (đơn, lịch sử, số chỗ đều không đổi) → `batch_log` FAILED + `message`; nút trả 500 SYSS-0002 | 2.8.6 |

**Sequence diagram BATCH-01** (đường chạy theo cron; đường bấm nút thủ công API-10 xem F-05 ở 2.7.5). Số bước trong message trùng cột **Bước** ở bảng trên, quy ước vẽ theo SD-01 → SD-08 (2.7.0).

![Sequence BATCH-01](images/b8/b8-seq.png)

### 2.8.4 Thuật toán chọn kho

**Quy tắc** (BR-02, BR-03, BR-07, Q-02, Q-03)

1. Duyệt đơn theo thứ tự `created_at, id` tăng dần — đơn tạo trước được ưu tiên chọn kho trước.
2. Kho ứng viên: `free[kho] > 0`. `free` khởi tạo bằng `available` đầu lượt và giảm ngay khi một đơn được xếp, nên đơn sau trong cùng lượt thấy số chỗ đã trừ (BR-02).
3. Khoảng cách: Haversine (đường chim bay) từ tọa độ **BNH** tới tọa độ kho, R = 6.371 km.
4. Chọn kho có khoảng cách nhỏ nhất; bằng nhau thì chọn **mã kho nhỏ hơn** (so sánh chuỗi) — kết quả luôn xác định.
5. Không còn kho nào `free > 0` → đơn bị bỏ qua, giữ `status = 0`, lượt sau xử lý lại (BR-07).

**Công thức Haversine** (φ vĩ độ, λ kinh độ, đổi sang radian):

d = 2R · arcsin( √( sin²((φ₂ − φ₁)/2) + cos φ₁ · cos φ₂ · sin²((λ₂ − λ₁)/2) ) )

**Mã nguồn** (đặt ở `service/dispatch/WarehouseSelector.java`):

```java
public final class WarehouseSelector {
    public record Warehouse(long id, String code, double lat, double lon, int available) {}
    public record Order(long id, String code, double lat, double lon) {}
    public record Assignment(Order order, Warehouse warehouse, double distanceKm) {}
    public record Result(List<Assignment> assigned, List<Order> skipped, Map<Long, Integer> reservedByWarehouse) {}

    static final double EARTH_RADIUS_KM = 6371.0;

    public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double a = Math.pow(Math.sin(dLat / 2), 2)
                 + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(dLon / 2), 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(Math.min(1.0, a)));   // min(1,a): chặn sai số làm tròn
    }

    /** orders: đã sắp xếp created_at, id; warehouses: snapshot available đầu lượt. */
    public static Result select(List<Order> orders, List<Warehouse> warehouses) {
        Map<Long, Integer> free = new HashMap<>();
        warehouses.forEach(w -> free.put(w.id(), w.available()));
        Map<Long, Integer> reserved = new TreeMap<>();          // TreeMap: id tăng dần = thứ tự khóa kho
        List<Assignment> assigned = new ArrayList<>();
        List<Order> skipped = new ArrayList<>();
        for (Order o : orders) {
            Warehouse best = null;
            double bestDist = Double.MAX_VALUE;
            for (Warehouse w : warehouses) {
                if (free.get(w.id()) <= 0) continue;                                         // BR-02
                double d = distanceKm(o.lat(), o.lon(), w.lat(), w.lon());
                if (d < bestDist || (d == bestDist && w.code().compareTo(best.code()) < 0)) {  // BR-03
                    best = w; bestDist = d;
                }
            }
            if (best == null) { skipped.add(o); continue; }                                 // BR-07
            free.merge(best.id(), -1, Integer::sum);
            reserved.merge(best.id(), 1, Integer::sum);
            assigned.add(new Assignment(o, best, bestDist));
        }
        return new Result(assigned, skipped, reserved);
    }
}
```

`WarehouseSelector` là hàm thuần (không gọi DB, không phụ thuộc Spring) nên quy tắc chọn kho tách biệt khỏi DB; `DispatchService` chỉ lo đọc/ghi DB và transaction.

### 2.8.5 Khóa chống chạy trùng và tính đúng của sức chứa

**Vì sao dùng advisory lock của PostgreSQL**

| Tiêu chí | `pg_try_advisory_xact_lock` (chọn) | ShedLock | `synchronized` / `ReentrantLock` trong JVM |
|---|---|---|---|
| Chặn cron và nút cùng lúc | Có (chung key) | Có (nếu nút cũng gọi qua ShedLock) | Có, nhưng chỉ trong 1 instance |
| Chạy nhiều instance BE | Đúng (khóa nằm ở DB) | Đúng | Sai |
| Tự nhả khi lỗi/crash | Có — nhả khi commit, rollback hoặc mất kết nối | Có — khi hết `lockAtMostFor` | Có |
| Cần thêm bảng / thư viện | Không | Bảng `shedlock` + thư viện | Không |
| Không chờ, trả kết quả ngay | Có (`try`) | Có | Tùy cách viết |

Mục 1.6 của bản phân tích có nêu ShedLock như một lựa chọn dự kiến; thiết kế chọn advisory lock vì đáp ứng cùng yêu cầu NFR-04/BR-08 mà ít thành phần hơn. Key: `hashtext('WMS_DISPATCH')` (int4); BATCH-02 dùng key `WMS_RETURN` riêng nên 2 batch không chặn nhau.

**Bất biến về sức chứa** (BR-04, BR-05, BR-06, BR-08)

| # | Bất biến | Cách đảm bảo |
|---|---|---|
| I-1 | `0 ≤ available ≤ capacity` | CHECK `ck_warehouse_available` ở DB; trừ có điều kiện `available >= n`; cộng dùng `LEAST(capacity, …)` |
| I-2 | Không có 2 lượt điều phối cùng trừ chỗ | Advisory lock: tại mỗi thời điểm chỉ 1 lượt chạy |
| I-3 | `free` trong bộ nhớ không bao giờ lớn hơn chỗ trống thật | Trong lúc lượt chạy, chỉ có thao tác **cộng** chỗ (xác nhận giao thành công, BATCH-02) xen vào, nên giá trị thật chỉ tăng so với snapshot |
| I-4 | Không mất lượt +1 chạy đồng thời | Trừ **theo chênh lệch** `available = available − n` (không ghi đè giá trị tuyệt đối), khóa dòng `FOR NO KEY UPDATE` trong cùng transaction |
| I-5 | Không deadlock | Thứ tự khóa cố định: advisory → dòng `orders` → dòng `warehouse` theo id tăng dần (giống F-08, F-09). Dòng kho khóa bằng `FOR NO KEY UPDATE` để không xung đột với khóa `KEY SHARE` do khóa ngoại của `orders` / `order_history` giữ (2.7.0) |
| I-6 | Đơn không bị xếp 2 lần | `FOR UPDATE SKIP LOCKED` khi lấy đơn + điều kiện `WHERE status = 0` khi cập nhật |

Nhờ I-3, câu `UPDATE … WHERE available >= n` luôn cập nhật đúng 1 dòng. Nếu trả về 0 dòng thì có lỗi logic → ném `IllegalStateException` → rollback cả lượt (không để số chỗ sai).

```sql
-- Q-DP-1
SELECT pg_try_advisory_xact_lock(hashtext('WMS_DISPATCH'));
-- Q-DP-2
SELECT id, order_code, receiver_lat, receiver_lon FROM orders
 WHERE status = 0 AND created_at <= :runAt          -- không xếp đơn tạo sau thời điểm chạy (stored_at ≥ created_at)
 ORDER BY created_at, id LIMIT :batchSize FOR UPDATE SKIP LOCKED;
-- Q-DP-3
SELECT id, code, latitude, longitude, available FROM warehouse ORDER BY code;
-- Q-DP-4 (JDBC batch, 1 câu / đơn được xếp)
UPDATE orders SET status = 1, warehouse_id = :whId, stored_at = :runAt, updated_at = :runAt
 WHERE id = :orderId AND status = 0;
-- Q-DP-4b (JDBC batch)
INSERT INTO order_history (order_id, warehouse_id, status, fail_reason_code, performed_by, performed_at)
VALUES (:orderId, :whId, 1, NULL, :performer, :runAt);
-- Q-DP-5 (mỗi kho có n > 0, theo id tăng dần)
SELECT available FROM warehouse WHERE id = :whId FOR NO KEY UPDATE;
UPDATE warehouse SET available = available - :n, updated_at = :runAt
 WHERE id = :whId AND available >= :n;       -- phải = 1 dòng
```

### 2.8.6 Xử lý lỗi và phục hồi

| # | Tình huống | Xử lý | Trạng thái sau |
|---|---|---|---|
| E-01 | Lượt trước chưa xong khi tới lịch mới (hoặc User bấm nút) | `tryLock = false` → SKIPPED | Lượt sau chạy bình thường |
| E-02 | Không có đơn `status = 0` | Commit, SUCCESS với `total_count = 0` | — |
| E-03 | Tất cả kho đầy | Mọi đơn vào `skipped`, không trừ kho, SUCCESS | Đơn giữ status 0, lượt sau thử lại |
| E-04 | Chờ khóa dòng kho quá 5s (`lock_timeout`, SQLSTATE 55P03) | Rollback cả lượt, FAILED, message "lock timeout" | Không đổi gì; lượt sau (≤ 20 phút) chạy lại |
| E-05 | `UPDATE warehouse` trả 0 dòng | `IllegalStateException` → rollback, FAILED | Không đổi gì |
| E-06 | Mất kết nối DB / DB restart giữa chừng | Exception → rollback (DB tự hủy transaction), FAILED nếu ghi được log | Advisory lock tự nhả khi phiên đóng |
| E-07 | BE bị kill giữa lượt | Transaction chưa commit bị DB hủy; khóa tự nhả | Dòng `batch_log` còn RUNNING → khi BE khởi động, `BatchLogService` chuyển các dòng RUNNING cũ hơn 30 phút sang FAILED ("interrupted") |
| E-08 | Câu SQL chạy quá 60s | `statement_timeout` hủy → rollback, FAILED | Không đổi gì |

Không có retry trong cùng lượt: vì lịch chạy dày (20 phút) và mỗi lượt là all-or-nothing, lượt kế tiếp chính là cơ chế retry an toàn.

### 2.8.7 Nhật ký và giám sát

| `batch_log` | Giá trị |
|---|---|
| `job_name` | `DISPATCH` |
| `trigger_type` / `triggered_by` | `SCHEDULE` / `system` hoặc `MANUAL` / username |
| `status` | `RUNNING` → `SUCCESS` · `FAILED` · `SKIPPED` |
| `total_count` | Số đơn lấy ra (≤ 100) |
| `success_count` | Số đơn được xếp kho |
| `skipped_count` | Số đơn không còn kho trống |
| `message` | Tóm tắt, ví dụ `K-TTT:12, K-ND:5, K-LH:3` (số đơn theo kho) hoặc lỗi |

Log ứng dụng (INFO), mỗi lượt 1 dòng:

```
[DISPATCH] id=152 trigger=SCHEDULE by=system total=100 assigned=87 skipped=13 warehouses={K-TTT=12, K-ND=5, …} took=184ms
```

Giám sát vận hành: lượt gần nhất `SELECT * FROM batch_log WHERE job_name = 'DISPATCH' ORDER BY started_at DESC LIMIT 20;` (dùng `ix_batch_log_job_started`). Cảnh báo khi có ≥ 3 lượt FAILED liên tiếp hoặc `skipped_count` > 0 nhiều lượt liền (kho sắp đầy).

### 2.8.8 Hiệu năng dự kiến

| Hạng mục | Ước lượng |
|---|---|
| Tính khoảng cách | 100 đơn × 20 kho = 2.000 lần Haversine → ≈ **0,2 ms** / lượt (Java 21) |
| Truy vấn | 1 SELECT đơn (dùng `ix_orders_batch_dispatch`, Index Only Scan) + 1 SELECT 20 kho + 2 batch (≤ 100 UPDATE, ≤ 100 INSERT) + ≤ 20 cặp khóa/cập nhật kho |
| Tổng | < 1 giây / lượt. Thời gian giữ khóa dòng kho chỉ ở cuối lượt (vài ms), nên xác nhận giao hàng gần như không phải chờ |
| Năng lực | 100 đơn × 72 lượt = 7.200 đơn/ngày qua batch, cộng thêm lượt bấm tay khi cần |

### 2.8.9 Thiết kế lớp

![Class BATCH-01](images/b8/b8-class.png)

| Lớp | Package | Trách nhiệm |
|---|---|---|
| `DispatchJob` | `batch` | `@ConditionalOnProperty` ở class, `@Scheduled` theo cấu hình, gọi `DispatchService.run(SCHEDULE, "system")` |
| `DispatchController` | `controller` | API-10, gọi `run(MANUAL, username)`; `Optional` rỗng (lượt bị bỏ qua) → 409 SYSS-0002, có giá trị → 200 `DispatchResult` |
| `DispatchService` | `service` | Transaction, khóa, đọc/ghi DB, gọi selector, ghi log. `run(trigger, performer)` trả `Optional<DispatchResult>`: **rỗng** khi bị bỏ qua (lượt khác đang chạy, `batch_log` SKIPPED), có giá trị khi chạy xong |
| `WarehouseSelector` | `service.dispatch` | Thuật toán chọn kho (hàm thuần) |
| `BatchLockService`, `BatchLogService`, `WarehouseCapacityService`, `OrderHistoryWriter` | `common` / `batch` | Thành phần dùng chung (2.7.0), dùng lại cho BATCH-02 |
| `DispatchProperties` | `config` | `@ConfigurationProperties("wms.batch.dispatch")` |

## 2.9 Thiết kế batch Hoàn hàng (BATCH-02) và mẫu mail

### 2.9.1 Đặc tả batch

| Mục | Giá trị |
|---|---|
| Mã / tên | BATCH-02 · Hoàn hàng đơn quá số lần giao (`RETURN`) |
| Lịch | `0 0 10-22 * * *`, zone `Asia/Ho_Chi_Minh` → chạy lúc 10:00, 11:00, …, 22:00 (gồm 22:00, Q-08), **13 lượt/ngày** |
| Đầu vào | Đơn `status = 3` và `fail_count >= 3`, sắp xếp `delivered_at, id` tăng dần, tối đa **100** đơn/lượt (NFR-03) |
| Đầu ra DB | `orders.status = 4`, `returned_at = runAt`, `updated_at = runAt`; 1 dòng `order_history` (status 4, kho của đơn, `performed_by = 'system'`, `performed_at = runAt`); `warehouse.available += m` (m = số đơn hoàn của kho, không vượt `capacity`) |
| Đầu ra mail | 2 mail/đơn theo mẫu SRS (2.9.4): BNH rồi NCC [GĐ], theo đúng thứ tự đơn |
| Người thực hiện | `system` |
| Khóa chống chạy trùng | Advisory lock `pg_try_advisory_xact_lock(hashtext('WMS_RETURN'))`, khác khóa của BATCH-01 nên 2 batch chạy song song được |
| Transaction | T1 duy nhất cho phần DB (all-or-nothing). Gửi mail ở ngoài T1, sau khi T1 commit |
| Thời gian chạy | Phần DB < 0,1 giây; phần mail ≈ 10–40 giây cho 200 mail (2.9.8) |

### 2.9.2 Cấu hình (`application.yml`)

```yaml
wms:
  batch:
    return:
      enabled: true
      cron: "0 0 10-22 * * *"
      zone: Asia/Ho_Chi_Minh
      batch-size: 100              # NFR-03
      min-fail-count: 3            # BR / FR-09
      lock-key: WMS_RETURN
      lock-timeout: 5s             # chờ khóa dòng warehouse tối đa 5s
      statement-timeout: 60s
  mail:
    from: "WMS <no-reply@wms.local>"   # đặt lại theo SMTP thật ở prod
    smtp-down-threshold: 3             # 3 lần liên tiếp không kết nối được SMTP → ngừng gửi trong lượt
spring:
  mail:
    host: ${MAIL_HOST:localhost}       # dev: Mailpit 1025
    port: ${MAIL_PORT:1025}
    username: ${MAIL_USER:}
    password: ${MAIL_PASSWORD:}
    default-encoding: UTF-8
    properties:
      mail.smtp.connectiontimeout: 5000
      mail.smtp.timeout: 10000
      mail.smtp.writetimeout: 10000
```

```java
@Component
@ConditionalOnProperty(prefix = "wms.batch.return", name = "enabled", havingValue = "true")
public class ReturnJob {                         // đặt ở class, cùng lý do với DispatchJob (2.8.2)
    @Scheduled(cron = "${wms.batch.return.cron}", zone = "${wms.batch.return.zone}")
    public void run() { returnService.run(TriggerType.SCHEDULE, "system"); }
}
```

Mật khẩu SMTP chỉ lấy từ biến môi trường (`MAIL_*`), không ghi vào file cấu hình commit lên Git.

### 2.9.3 Luồng xử lý

![Luồng BATCH-02](images/b9/b9-flow.png)

| Bước | Xử lý | SQL / thành phần |
|---|---|---|
| 0 | `runAt = Clock.now()`. Mở T1 bằng `TransactionTemplate`, `SET LOCAL lock_timeout = '5s'`, `statement_timeout = '60s'` | `ReturnService` |
| 0b | Lấy khóa lượt. `false` → rollback, `batch_log` SKIPPED, kết thúc. `true` → `batch_log` RUNNING (`REQUIRES_NEW`) | Q-RT-0 |
| 1 | Lấy ≤ 100 đơn `status = 3 AND fail_count >= 3` theo `delivered_at, id`, khóa `FOR UPDATE SKIP LOCKED`. Rỗng → commit, SUCCESS `total_count = 0` | Q-RT-1 (`ix_orders_batch_return`) |
| 2 | Theo đúng thứ tự trên: cập nhật đơn sang 4, `returned_at = runAt` (JDBC batch) | Q-RT-2 |
| 3 | Ghi `order_history` cho từng đơn (status 4, kho, `system`, `runAt`) | Q-RT-3 |
| 4 | Đếm `m[kho]`, đưa đơn vào `mailQueue` (giữ thứ tự) | bộ nhớ |
| 5 | Với từng kho có `m > 0` theo **id tăng dần**: khóa dòng kho, `available = LEAST(capacity, available + m)` | Q-RT-4 (= Q-DV-3 của 2.7.8) |
| 6 | Commit T1 (advisory lock tự nhả). Từ đây trạng thái đơn đã chốt | — |
| 7–8 | Duyệt `mailQueue`: với mỗi đơn render + gửi mail BNH, rồi render + gửi mail NCC [GĐ]. Thiếu email → bỏ qua người đó; gửi lỗi → log WARN, đếm lỗi, **không rollback** | `ReturnMailSender` (2.9.5) |
| 9 | `batch_log` SUCCESS: `total_count`, `success_count`, `skipped_count`, `error_count` (2.9.7) | `BatchLogService.finish` |
| E | Lỗi ở bước 1 → 5 → rollback T1 (đơn, lịch sử, sức chứa không đổi), `batch_log` FAILED, **không gửi mail nào** | 2.9.6 |

**Vì sao gửi mail sau commit, không gửi trong transaction:** nếu gửi trong T1 mà T1 rollback thì khách đã nhận mail "hoàn hàng" cho đơn vẫn ở trạng thái 3. Gửi sau commit đảm bảo mail chỉ đi khi đơn **đã** là 4 và đã có lịch sử (NFR-07). Đổi lại, mail có thể mất nếu BE dừng giữa pha 2 (at-most-once, xem 2.9.6 E-08). `ReturnService.run` không gắn `@Transactional`; T1 chạy bằng `TransactionTemplate`, sau đó gọi `ReturnMailSender` đồng bộ trên cùng thread để giữ đúng thứ tự (cụ thể hóa AD-07).

**Sequence diagram BATCH-02**, tách 2 hình theo 2 pha của lượt chạy. Số bước trong message trùng cột **Bước** ở bảng trên, quy ước vẽ theo SD-01 → SD-08 (2.7.0).

![Sequence BATCH-02 – Pha 1: transaction T1 (cập nhật đơn, lịch sử, sức chứa)](images/b9/b9-seq-p1.png)

![Sequence BATCH-02 – Pha 2: gửi mail sau commit](images/b9/b9-seq-p2.png)

### 2.9.4 Mẫu mail (mail template)

Hai mẫu cố định theo SRS (NFR-07), lưu ở `src/main/resources/templates/mail/`. Dòng 1 là tiêu đề, dòng 2 để trống, phần còn lại là nội dung. Mail dạng **text/plain, UTF-8**. Phần nội dung giữ **nguyên văn** SRS, chỉ thay các tham số.

**Mẫu 1 – Gửi BNH** (`return-receiver.txt`)

```
Subject: [WMS] Thông báo hoàn trả đơn hàng {{orderCode}}

Xin chào {{receiverName}}, bạn có đơn hàng từ
Mã đơn: {{orderCode}}
Người gửi: {{supplierName}}
Địa chỉ gửi: {{supplierAddress}}
Do đã quá {{failCount}} lần thực hiện giao hàng không thành công. Đơn hàng của bạn sẽ được hoàn trả về người gửi hàng.
Trân trọng cảm ơn.
```

**Mẫu 2 – Gửi NCC** (`return-supplier.txt`)

```
Subject: [WMS] Thông báo hoàn trả đơn hàng {{orderCode}}

Xin chào {{supplierName}}, bạn có đơn hàng từ
Mã đơn: {{orderCode}}
Người nhận: {{receiverName}}
Địa chỉ nhận: {{receiverAddress}}
Do đã quá {{failCount}} lần thực hiện giao hàng không thành công. Đơn hàng của bạn sẽ được hoàn trả về người gửi hàng.
Trân trọng cảm ơn.
```

**Bảng tham số**

| Tham số | Tham số trong SRS | Nguồn dữ liệu | Dùng ở |
|---|---|---|---|
| `{{orderCode}}` | `<Mã đơn hàng>` | `orders.order_code` | Tiêu đề + 2 mẫu |
| `{{receiverName}}` | `<Tên BNH>` | `orders.receiver_name` | 2 mẫu |
| `{{receiverAddress}}` | `<Địa chỉ BNH>` | `orders.receiver_address` | Mẫu NCC |
| `{{supplierName}}` | `<Tên NCC>` | `orders.supplier_name` | 2 mẫu |
| `{{supplierAddress}}` | `<Địa chỉ NCC>` | `orders.supplier_address` | Mẫu BNH |
| `{{failCount}}` | `<Số lần giao thất bại>` | `orders.fail_count` (giá trị thật, ví dụ 3 hoặc 4) | 2 mẫu |
| Người nhận (To) | — | `receiver_email` (mẫu 1) / `supplier_email` (mẫu 2) | Header |
| Người gửi (From) | — | `wms.mail.from` | Header |

**Ví dụ mail BNH sau khi render**

```
From: WMS <no-reply@wms.local>
To: bnh-a@example.com
Subject: [WMS] Thông báo hoàn trả đơn hàng DH-261204-00001

Xin chào BNH Ví Dụ A, bạn có đơn hàng từ
Mã đơn: DH-261204-00001
Người gửi: NCC Ví Dụ A
Địa chỉ gửi: Số 1 đường Ví Dụ, tỉnh Không Có Thật
Do đã quá 3 lần thực hiện giao hàng không thành công. Đơn hàng của bạn sẽ được hoàn trả về người gửi hàng.
Trân trọng cảm ơn.
```

**Giả định tạm thời** (SRS chưa nêu, xử lý theo nguyên tắc mục 1.7):

| # | Điểm SRS chưa nêu | Giả định |
|---|---|---|
| A-01 | Tiêu đề mail | `[WMS] Thông báo hoàn trả đơn hàng <Mã đơn>` cho cả 2 mẫu |
| A-02 | Định dạng mail | text/plain UTF-8, không HTML, không đính kèm |
| A-03 | Câu chữ "Do đã quá … lần" | Giữ nguyên văn SRS, chèn đúng `fail_count` hiện có của đơn |
| A-04 | Email NCC/BNH không bắt buộc (cột cho phép NULL) | Thiếu email người nào thì bỏ qua mail người đó, đếm `skipped_count`, log WARN |
| A-05 | Gửi lại mail bị lỗi | Không gửi lại tự động (tránh trùng mail). Mail lỗi ghi log WARN kèm mã đơn để vận hành gửi tay khi cần |

**Render:** `MailTemplateRenderer` thay `{{tên}}` bằng giá trị thật bằng `Matcher.quoteReplacement` (dữ liệu chứa `$`, `\` không làm hỏng mẫu). Thiếu giá trị cho một tham số thì ném `IllegalStateException`, nên lỗi mẫu được phát hiện ngay ở test.

### 2.9.5 Gửi mail: thứ tự, lỗi, SMTP sập

```java
public MailSummary sendAll(List<ReturnedOrder> orders) {          // orders đúng thứ tự delivered_at, id
    int sent = 0, skipped = 0, failed = 0, down = 0;
    for (ReturnedOrder o : orders) {
        for (Kind k : List.of(Kind.RECEIVER, Kind.SUPPLIER)) {      // BNH trước, NCC sau [GĐ]
            Mail mail = render(o, k);
            if (mail.to() == null || mail.to().isBlank()) { skipped++; log.warn("[RETURN] NO_EMAIL {} {}", o.orderCode(), k); continue; }
            if (down >= props.smtpDownThreshold()) { failed++; log.warn("[RETURN] SMTP_DOWN {} {}", o.orderCode(), k); continue; }
            try { gateway.send(mail); sent++; down = 0; }
            catch (MailConnectException e) { failed++; down++; log.warn("[RETURN] SEND_FAIL {} {}", o.orderCode(), k, e); }
            catch (MailException e)        { failed++; down = 0; log.warn("[RETURN] SEND_FAIL {} {}", o.orderCode(), k, e); }
        }
    }
    return new MailSummary(sent, skipped, failed);
}
```

| Quy tắc | Lý do |
|---|---|
| Gửi tuần tự, 1 thread, theo `mailQueue` | Giữ đúng thứ tự đơn (NFR-07) và BNH → NCC [GĐ]. 200 mail/lượt nên không cần gửi song song |
| Lỗi 1 mail không dừng mail sau, không rollback đơn | Q-08 |
| SMTP không kết nối được 3 lần **liên tiếp** → ngừng thử trong lượt | Tránh 200 × 10s timeout làm lượt kéo dài. Mail còn lại tính `failed` và có log mã đơn |
| Timeout kết nối 5s, đọc/ghi 10s | Một mail treo không giữ lượt quá lâu |

### 2.9.6 Khóa, tính đúng và xử lý lỗi

**Thứ tự khóa:** advisory `WMS_RETURN` → các dòng `orders` (`FOR UPDATE SKIP LOCKED`) → các dòng `warehouse` (`FOR NO KEY UPDATE`, theo id tăng dần). Cùng quy ước với BATCH-01 và F-08, nên không có deadlock (lý do dùng `FOR NO KEY UPDATE` ở 2.7.0).

| # | Tình huống đồng thời | Kết quả |
|---|---|---|
| C-01 | Lượt trước chưa xong khi tới giờ mới | Lượt 2 gọi `pg_try_advisory_xact_lock` nhận `false` → SKIPPED. Khóa `WMS_DISPATCH` vẫn lấy được (`true`), BATCH-01 không bị ảnh hưởng |
| C-02 | User đang xác nhận giao (F-08) một đơn đủ điều kiện, đang giữ khóa dòng | Batch **bỏ qua** đơn đó (`SKIP LOCKED`), xử lý 4/5 đơn còn lại. Đơn bị bỏ qua được lượt sau lấy nếu vẫn ở trạng thái 3 |
| C-03 | Batch đang giữ đơn, User xác nhận giao đúng đơn đó | F-08 chờ đến khi batch commit, đọc lại thấy `status = 4` → 409 **SYSS-1101** |
| C-04 | User xác nhận giao thành công trước khi batch chạy (Q-12) | Đơn thành 2, không còn khớp điều kiện, batch không đụng tới |
| C-05 | Kho sắp đầy chỗ trống (available + m > capacity) | `LEAST(capacity, …)` giữ `available ≤ capacity`. |

| # | Lỗi | Xử lý | Trạng thái sau |
|---|---|---|---|
| E-01 | Không có đơn đủ điều kiện | Commit, SUCCESS `total_count = 0` | — |
| E-02 | Lỗi SQL / mất kết nối ở bước 1–5 | Rollback T1, FAILED, không gửi mail | Đơn giữ status 3, lượt sau (1 giờ) xử lý lại |
| E-03 | Chờ khóa dòng kho quá 5s (SQLSTATE 55P03) | Rollback T1, FAILED "lock timeout" | Như E-02 |
| E-04 | Câu SQL quá 60s | `statement_timeout` → rollback, FAILED | Như E-02 |
| E-05 | Đơn thiếu email BNH hoặc NCC | Bỏ qua người đó, `skipped_count++`, WARN `NO_EMAIL` | Đơn vẫn là 4 |
| E-06 | Gửi 1 mail lỗi (sai hộp thư, 5xx…) | `error_count++`, WARN `SEND_FAIL`, gửi tiếp | Đơn vẫn là 4 (Q-08) |
| E-07 | SMTP sập | Sau 3 lần liên tiếp không kết nối → ngừng thử, mail còn lại tính lỗi | Đơn vẫn là 4; log liệt kê mã đơn chưa gửi |
| E-08 | BE dừng sau commit, trước/khi đang gửi mail | Đơn đã là 4, một phần mail chưa gửi (at-most-once). Dòng `batch_log` còn RUNNING → khi BE khởi động chuyển sang FAILED "interrupted" (như 2.8.6 E-07) | Vận hành tra `batch_log` + log để gửi bù |
| E-09 | 1 lượt > 100 đơn đủ điều kiện | Lấy 100 đơn cũ nhất, phần còn lại để lượt sau | — |

```sql
-- Q-RT-0
SELECT pg_try_advisory_xact_lock(hashtext('WMS_RETURN'));
-- Q-RT-1  (ix_orders_batch_return: (delivered_at, id) WHERE status = 3 AND fail_count >= 3)
SELECT id, order_code, warehouse_id, fail_count, delivered_at,
       supplier_name, supplier_address, supplier_email,
       receiver_name, receiver_address, receiver_email
  FROM orders
 WHERE status = 3 AND fail_count >= :minFail
 ORDER BY delivered_at, id
 LIMIT :batchSize FOR UPDATE SKIP LOCKED;
-- Q-RT-2 (JDBC batch, theo thứ tự Q-RT-1)
UPDATE orders SET status = 4, returned_at = :runAt, updated_at = :runAt
 WHERE id = :orderId AND status = 3;                       -- 0 dòng → IllegalStateException → rollback
-- Q-RT-3
INSERT INTO order_history (order_id, warehouse_id, status, fail_reason_code, performed_by, performed_at)
VALUES (:orderId, :whId, 4, NULL, 'system', :runAt);
-- Q-RT-4 (mỗi kho có m > 0, id tăng dần)
SELECT available FROM warehouse WHERE id = :whId FOR NO KEY UPDATE;
UPDATE warehouse SET available = LEAST(capacity, available + :m), updated_at = :runAt WHERE id = :whId;
```

### 2.9.7 Nhật ký và giám sát

| `batch_log` | Giá trị cho BATCH-02 |
|---|---|
| `job_name` | `RETURN` |
| `trigger_type` / `triggered_by` | `SCHEDULE` / `system` |
| `status` | `RUNNING` → `SUCCESS` · `FAILED` · `SKIPPED` |
| `total_count` | Số đơn lấy ra (≤ 100) |
| `success_count` | Số đơn đã chuyển sang 4 |
| `skipped_count` | Số mail bỏ qua do thiếu email |
| `error_count` | Số mail gửi lỗi |
| `message` | Ví dụ `mail sent=196 skipped=2 failed=2; K-TTT:34, K-SD:33, K-YL:33` hoặc nội dung lỗi |

```
[RETURN] id=318 trigger=SCHEDULE total=100 returned=100 warehouses={K-TTT=34, K-SD=33, K-YL=33} txTook=42ms
[RETURN] SEND_FAIL DH-261204-00017 RECEIVER  550 5.1.1 mailbox unavailable
[RETURN] id=318 mail sent=196 skipped=2 failed=2 took=31.4s
```

Cảnh báo vận hành: `error_count > 0` ở 2 lượt liên tiếp (kiểm tra SMTP), hoặc lượt FAILED. Dev xem mail thật trên Mailpit (`http://localhost:8025`).

### 2.9.8 Hiệu năng dự kiến

| Hạng mục | Ước lượng |
|---|---|
| Phần DB (T1) | 1 SELECT qua index một phần + 2 batch (100 UPDATE, 100 INSERT) + ≤ 20 cặp khóa/cập nhật kho. |
| Giữ khóa | Khóa dòng đơn/kho chỉ trong T1 (vài chục ms), **không** giữ khóa khi gửi mail |
| Phần mail | 200 mail × 50–200 ms ≈ 10–40 s. SMTP sập: tối đa 3 × 5–10 s rồi dừng |
| Năng lực | 100 đơn × 13 lượt = 1.300 đơn hoàn/ngày |

### 2.9.9 Thiết kế lớp

![Class BATCH-02](images/b9/b9-class.png)

| Lớp | Package | Trách nhiệm |
|---|---|---|
| `ReturnJob` | `batch` | `@ConditionalOnProperty` ở class, `@Scheduled`, gọi `ReturnService.run(SCHEDULE, "system")` |
| `ReturnService` | `service` | Lock, T1 (Q-RT-1 → Q-RT-4), gọi gửi mail sau commit, ghi `batch_log` |
| `ReturnMailSender` | `service.mail` | Duyệt `mailQueue`, BNH → NCC [GĐ], đếm sent/skipped/failed, ngưỡng SMTP sập |
| `MailTemplateRenderer` | `service.mail` | Đọc 2 mẫu trong `templates/mail/`, thay `{{tham số}}` |
| `MailGateway` / `SmtpMailGateway` | `service.mail` | Interface gửi mail; bản thật bọc `JavaMailSender` (dễ thay bằng fake khi UT) |
| `BatchLockService`, `BatchLogService`, `OrderHistoryWriter`, `WarehouseCapacityService` | `common` / `service` | Dùng chung với BATCH-01 và F-08 |
| `ReturnProperties` | `config` | `@ConfigurationProperties("wms.batch.return")` + `wms.mail` |

Hai mẫu mail lưu tại `docs/mail/` (copy nguyên vào `src/main/resources/templates/mail/` ở bước Coding). Mã nguồn tham khảo (renderer) lưu tại `docs/images/b9/src/`.

## 2.10 Thiết kế file (Import, file lỗi, Nhãn, Report01, Report02)

### 2.10.1 Danh sách file và quy ước chung

| File | Tên file trả về | Template (`classpath:/templates/excel/`) | Sheet | API / Function |
|---|---|---|---|---|
| File mẫu import | `INB_ImportData.xlsx` | `INB_ImportData.xlsx` (trả nguyên file) | `DuLieu` (đọc) + `HuongDan` | API-08 / F-04 |
| File lỗi import | `INB_ImportError_yyyyMMdd.xlsx` | Chính file người dùng upload | `DuLieu` + cột N | API-09 / F-04 |
| Nhãn | `Labels_yyyyMMdd.xlsx` | `LabelTemp.xlsx` | 1 sheet/đơn, tên = mã đơn | API-11 / F-07 |
| Report01 | `Report01_yyyyMMddHHmmss.xlsx` | `Report01.xlsx` | `BaoCao` | API-12 / F-10 |
| Report02 | `Report02_yyyyMMddHHmmss.xlsx` | `Report02.xlsx` | 1 sheet/kho, tên = mã kho | API-13 / F-10 |

| # | Quy ước |
|---|---|
| FL-01 | Mentor không có mẫu nên 4 template được **tự thiết kế** theo field trong SRS, DDL (2.2) và SQL (2.7) (Q-01). File nằm ở `docs/templates/excel/`, khi code copy vào `src/main/resources/templates/excel/` |
| FL-02 | Ô cần điền dữ liệu chứa **placeholder** `${tên}`. Code mở template, thay placeholder bằng giá trị thật (cùng cách với mẫu mail 2.9.4). Sửa giao diện (font, màu, vị trí) chỉ cần sửa template, không phải sửa code |
| FL-03 | Bảng có số dòng/cột thay đổi (report) dùng **dòng mẫu**: template có 1 dòng dữ liệu và 1 dòng Tổng đã định dạng sẵn, code lấy style của dòng mẫu rồi ghi đủ số dòng. Cột/dòng Tổng dùng công thức `SUM` để người xem tự kiểm được |
| FL-04 | Font Arial. Ngày giờ `dd/MM/yyyy HH:mm`, ngày `dd/MM/yyyy`, tháng `MM/yyyy`. Thời điểm trong tên file và nội dung lấy từ `Clock` (Asia/Ho_Chi_Minh) |
| FL-05 | `cloneSheet` của POI không mang theo page setup và vùng in, nên code **đặt lại** khổ giấy, lề, vùng in cho mỗi sheet được clone |
| FL-06 | File sinh ra stream thẳng về trình duyệt, không lưu trên server (AD-08) |
| FL-07 | **Tên file** dùng mẫu định dạng Java: `yyyy` năm, `MM` tháng, `dd` ngày, `HH` giờ 0–23, `mm` phút, `ss` giây. SRS ghi `Labels_YYYYmmDD` và `Report0x_yyyyMMddHHMMSS`; thiết kế diễn giải lại thành `Labels_yyyyMMdd` và `Report0x_yyyyMMddHHmmss` vì `mm` là phút, `MM` là tháng **[GĐ, Q-17 – chờ mentor xác nhận]**. Ví dụ `Labels_20261219.xlsx`, `Report01_20261219231845.xlsx` |

### 2.10.2 File import `INB_ImportData.xlsx`

![Template import](images/b10/import-template.png)

Sheet đầu tiên `DuLieu` là sheet được đọc. Dòng 1 là tiêu đề, phải khớp chính xác 13 cột A → M, nếu không thì báo **SYSS-0012**. Dữ liệu bắt đầu từ dòng 2, tối đa 1.000 dòng. Mọi ô định dạng **Text** để giữ số 0 đầu ở SĐT và đủ 15 chữ số lẻ ở tọa độ (Excel chỉ giữ 15 chữ số có nghĩa nếu ô là kiểu số). Sheet `HuongDan` có hướng dẫn và 1 dòng ví dụ. Mỗi ô tiêu đề có ghi chú quy tắc; Data Validation của Excel chỉ cảnh báo, kiểm tra thật nằm ở server.

| Cột | Tiêu đề | Ghi vào `orders` | Bắt buộc | Quy tắc → mã lỗi |
|---|---|---|---|---|
| A | STT | — (không đọc) | | |
| B / H | Tên NCC / Tên BNH | `supplier_name` / `receiver_name` | ✔ | > 50 ký tự → 0003 |
| C / I | Địa chỉ NCC / BNH | `supplier_address` / `receiver_address` | ✔ | > 200 → 0003 |
| D / J | SĐT NCC / BNH | `supplier_phone` / `receiver_phone` | ✔ | Khác chữ số → 0004 · > 11 → 0003 |
| E / K | Email NCC / BNH | `supplier_email` / `receiver_email` | | Sai dạng `x@y.z` → 0005 · > 50 → 0003 |
| F / L | Vĩ độ NCC / BNH | `supplier_lat` / `receiver_lat` | ✔ | Không phải số hoặc > 15 số lẻ → 0005 · < −90 → 0006 · > 90 → 0007 |
| G / M | Kinh độ NCC / BNH | `supplier_lon` / `receiver_lon` | ✔ | Như trên với −180 / 180 |

Ô trống ở cột bắt buộc → 0011. Dòng trống hoàn toàn (B → M) bị bỏ qua. Các cột còn lại của `orders` (`order_code`, `status = 0`, `created_at`, `created_by`) do server sinh như tạo đơn (2.7.4). Ô kiểu số (người dùng gõ vào ô General) được đọc bằng `BigDecimal.valueOf(...).toPlainString()` để không bị làm tròn theo định dạng hiển thị.

### 2.10.3 File lỗi `INB_ImportError_yyyyMMdd.xlsx`

![File lỗi](images/b10/import-error.png)

| Quy tắc | Chi tiết |
|---|---|
| Nguồn | Ghi thẳng lên **chính file đã upload**: giữ nguyên mọi dòng, giá trị và định dạng người dùng nhập (Q-10). Bỏ sheet `HuongDan` |
| Cột N "Thông tin lỗi" | Tiêu đề cùng style dòng 1. Dòng lỗi: chữ đỏ, xuống dòng; dòng hợp lệ để trống |
| Ô lỗi | Tô nền hồng `#FFC7CE` để người dùng tìm nhanh |
| Nội dung cột N | Gom theo loại lỗi, mỗi loại ghi một lần, các cột lỗi trong ngoặc theo thứ tự A → M, cách nhau `, `; các loại cách nhau `; ` |
| Thứ tự loại lỗi | 0011 Thông tin bắt buộc nhập → 0003 Chuỗi vượt quá số ký tự → 0004 Chuỗi chỉ bao gồm số → 0005 Thông tin không đúng định dạng → 0006 Số nhỏ hơn giá trị tối thiểu → 0007 Số vượt quá giá trị tối đa |
| Ví dụ | `Chuỗi vượt quá số ký tự(Tên NCC, Địa chỉ BNH); Chuỗi chỉ bao gồm số(SĐT BNH); Thông tin không đúng định dạng(Email NCC); Số vượt quá giá trị tối đa(Vĩ độ BNH)` |

### 2.10.4 Nhãn `Labels_yyyyMMdd.xlsx` (template `LabelTemp.xlsx`)

![Nhãn A5](images/b10/label.png)

**Page setup** (NFR-06, đặt bằng code cho từng sheet): A5 dọc, lề trên/dưới 1,9 cm, trái/phải 1,4 cm, header/footer 0,8 cm, vùng in `A1:F20`, vừa 1 trang, căn giữa ngang. Lưới 6 cột × ~2 cm = 12 cm, đúng bề rộng in được của A5.

| Ô | Nội dung | Nguồn (Q-LB-1) |
|---|---|---|
| A1:F1 | `PHIẾU GIAO HÀNG` (cố định) | |
| A2:F2 | `Mã đơn: ${orderCode}` | `order_code` |
| A3:F3 | Ảnh **Code128**, nội dung = mã đơn; rộng ~10 cm, cao ~2 cm | ZXing `Code128Writer` |
| A5:D5 | `BÊN NHẬN HÀNG` | |
| B6 / B7 / B8 | `${receiverName}` / `${receiverAddress}` / `${receiverPhone}` | `receiver_name`, `receiver_address`, `receiver_phone` |
| E5:F8 | Ảnh **QR** ~3,4 cm, nội dung `${app.public-url}/orders/{orderCode}`, mức sửa lỗi M | ZXing `QRCodeWriter` (AD-10) |
| B11 / B12 / B13 | `${supplierName}` / `${supplierAddress}` / `${supplierPhone}` | `supplier_*` |
| B16 | `${warehouseCode} – ${warehouseName}` | `warehouse.code`, `warehouse.name` |
| B17 | `${warehouseAddress}` | `warehouse.address` |
| A19 / D19 | `Ngày tạo đơn: ${createdAt}` / `Ngày in: ${printedAt}` | `created_at` / `Clock.now()` |
| A20 | Dòng hướng dẫn quét QR (cố định) | |

Ô địa chỉ cao đủ 4–5 dòng chữ 9pt để chứa 200 ký tự. Mỗi đơn: `cloneSheet(Template, orderCode)` → thay placeholder → chèn 2 ảnh → đặt page setup + vùng in. Cuối cùng xóa sheet `Template`.

### 2.10.5 Report01 `Report01_yyyyMMddHHmmss.xlsx` (sheet `BaoCao`)

![Report01](images/b10/report01.png)

| Vùng | Ô | Nội dung / nguồn |
|---|---|---|
| Tiêu đề | A1 | `BÁO CÁO SỐ LƯỢNG ĐƠN HÀNG VỀ KHO` |
| Điều kiện | C2 → C6 | `${periodType}` (Ngày/Tháng) · `${from} – ${to}` · `${warehouseCodes}` · `${exportedBy}` (username) · `${exportedAt}` |
| Tiêu đề bảng | A8:B9, C8…, cột cuối | STT, Ngày/Tháng; mỗi kho 1 cột: dòng 8 mã kho, dòng 9 tên kho (thứ tự theo danh sách chọn, ≤ 10); cột cuối "Tổng" |
| Dữ liệu | Từ dòng 10 | Mỗi kỳ 1 dòng (đủ mọi kỳ, kỳ không có đơn = 0); ô = `total` của Q-RP-1 theo (kho, kỳ); cột Tổng = `SUM` hàng |
| Tổng | Dòng cuối | `SUM` từng cột |

Khổ A4 ngang, vừa chiều rộng 1 trang, cố định khung ở C10.

### 2.10.6 Report02 `Report02_yyyyMMddHHmmss.xlsx` (1 sheet/kho)

![Report02](images/b10/report02.png)

| Vùng | Ô | Nội dung / nguồn |
|---|---|---|
| Tiêu đề, điều kiện | A1, C2 → C6 | `BÁO CÁO HIỆU SUẤT GIAO HÀNG`; như Report01, dòng kho = `${whCode} – ${whName}` |
| Tiêu đề bảng | A8 → K9 | STT · Ngày/Tháng · Giao thành công · Giao thất bại · Tổng lượt giao · Tỷ lệ thành công · nhóm "Số lượt thất bại theo lý do" G9 → K9 = `LDx: <tên lý do>` lấy từ bảng `fail_reason` |
| Dữ liệu | Từ dòng 10 | C = `success`, D = `failed`, G → K = `ld1` → `ld5` (Q-RP-2); E = `C+D`; F = `IF(E=0,0,C/E)` định dạng `0.0%` |
| Tổng | Dòng cuối | `SUM` các cột số; F tính lại theo dòng Tổng |

Mỗi kho: `cloneSheet(Template, whCode)` → ghi dữ liệu → đặt A4 ngang. Xóa sheet `Template`. Kiểm tra chéo: D (thất bại) luôn bằng tổng G → K vì mỗi lượt thất bại có đúng 1 lý do.

### 2.10.7 File bàn giao

`WmsExcel.java` (Java 21 + Apache POI 5.4.1 + ZXing 3.5.3) là code tham khảo đọc/ghi đúng 4 template trên, dùng lại ở bước Coding.

| Thư mục (Project Files) | Nội dung |
|---|---|
| `docs/templates/excel/` | 4 template: `INB_ImportData.xlsx`, `LabelTemp.xlsx`, `Report01.xlsx`, `Report02.xlsx` |
| `docs/templates/samples/` | File mẫu sinh từ template: file import hợp lệ, file import có lỗi, `INB_ImportError_20261207.xlsx`, `Labels_20261207.xlsx`, `Report01_…`, `Report02_…` |
| `docs/images/b10/src/` | `gen_templates.py` (sinh template), `WmsExcel.java` (đọc/ghi) |

## 2.11 Thiết kế phân quyền theo mã kho đăng nhập

### 2.11.1 Nguyên tắc phân quyền

| # | Nguyên tắc | Cơ sở |
|---|---|---|
| PQ-01 | SRS không định nghĩa vai trò, nên mọi tài khoản có **cùng một vai trò** `USER`. Tài khoản `admin` chỉ khác ở chỗ quản lý cả 20 kho, không có quyền riêng | FR-01, Q-04 |
| PQ-02 | **Mã kho chỉ giới hạn việc đăng nhập:** user chỉ đăng nhập được bằng mã kho có trong `user_warehouse` của mình | FR-01, SRS mục Đăng nhập |
| PQ-03 | **Sau khi đăng nhập, không giới hạn dữ liệu theo kho:** user xem và thao tác được với đơn của mọi kho. Mã kho đăng nhập là **kho làm việc**, dùng làm bộ lọc mặc định | Q-04, A-08 |
| PQ-04 | Muốn đổi kho làm việc thì đăng xuất và đăng nhập lại bằng mã kho khác. Không có chức năng chuyển kho trong phiên | Thiết kế 2.4 |
| PQ-05 | Lịch sử đơn ghi **người thực hiện** (`username` hoặc `system`), không ghi kho đăng nhập | SRS mục lịch sử, DDL `order_history` |
| PQ-06 | Batch chạy trong BE, không qua HTTP, nên không cần token; người thực hiện là `system` | FR-05, FR-09 |

### 2.11.2 Ma trận đăng nhập (user × mã kho)

Lấy theo dữ liệu khởi tạo V3 (2.3.4). Đăng nhập thành công khi mã kho (đã trim và chuyển chữ hoa) có trong danh sách của user.

| User | Mã kho được dùng để đăng nhập | Số kho | Đăng nhập bằng kho khác hoặc mã kho không tồn tại |
|---|---|---|---|
| admin | Toàn bộ 20 kho | 20 | — |
| user01 | K-TTT, K-ND, K-MD, K-LH | 4 | 401 SYSS-2001 |
| user02 | K-TD, K-LD, K-KG, K-HVT, K-YX | 5 | 401 SYSS-2001 |
| user03 | K-YL | 1 | 401 SYSS-2001 |
| (không tồn tại) | — | — | 401 SYSS-2000 |

Sai mật khẩu và sai mã kho dùng **chung** mã SYSS-2001 để không lộ thông tin user quản lý kho nào (SRS mục Đăng nhập).

### 2.11.3 Authorization matrix (chức năng × chủ thể)

✔ = được phép · ✖ = bị chặn (401). Cột "Mã kho đăng nhập dùng để" cho biết kho làm việc có tác dụng gì ở chức năng đó.

| Chức năng | API / trigger | Khách (chưa đăng nhập) | User (đăng nhập tại kho bất kỳ) | System | Phạm vi dữ liệu | Mã kho đăng nhập dùng để | Người thực hiện ghi vào lịch sử |
|---|---|---|---|---|---|---|---|
| Đăng nhập | API-01 | ✔ | ✔ | — | — | Kiểm tra thuộc `user_warehouse`, ghi vào claim `wh` | — |
| Kiểm tra sống | API-14 | ✔ | ✔ | — | — | — | — |
| Danh sách kho, lý do | API-02, API-03 | ✖ | ✔ | — | 20 kho, LD1–LD5 | — | — |
| Danh sách đơn | API-04 | ✖ | ✔ | — | Mọi kho, kể cả đơn chưa có kho | **Lọc mặc định** trên SCR-02 (NV-02), user bỏ lọc được | — |
| Tạo đơn | API-05 | ✖ | ✔ | — | — | Không dùng (kho do điều phối chọn) | `username` (status 0) |
| Chi tiết đơn | API-06 | ✖ | ✔ | — | Mọi đơn | — | — |
| Xác nhận giao hàng | API-07 | ✖ | ✔ | — | Đơn của mọi kho, trạng thái 1 hoặc 3 | Không dùng | `username` (status 2/3) |
| File mẫu, Import | API-08, API-09 | ✖ | ✔ | — | — | Không dùng | `username` (status 0) |
| Điều phối thủ công | API-10 | ✖ | ✔ | — | 100 đơn trạng thái 0 cũ nhất, toàn hệ thống | Không dùng (xếp theo khoảng cách, BR-01) | `username` (status 1) |
| Xuất nhãn | API-11 | ✖ | ✔ | — | Đơn của mọi kho, trạng thái 1 hoặc 3 | Không dùng | — |
| Report01, Report02 | API-12, API-13 | ✖ | ✔ | — | Tối đa 10 kho bất kỳ | **Kho chọn mặc định** trên SCR-05 | — (`exportedBy` = username trên file) |
| Điều phối tự động | BATCH-01 | — | — | ✔ | 100 đơn mới | — | `system` |
| Hoàn hàng | BATCH-02 | — | — | ✔ | 100 đơn thất bại ≥ 3 lần | — | `system` |
| Màn hình SCR-02 → SCR-05, POP, DLG | Route FE | ✖ (về `/login?redirect=…`) | ✔ | — | — | Hiện ở header (C-07) | — |

Không có chức năng nào trả **403**, vì không có trường hợp "đã đăng nhập nhưng không đủ quyền". Mọi lỗi quyền đều là 401.

### 2.11.4 Thực thi kỹ thuật

| Thành phần | Thiết kế |
|---|---|
| `SecurityConfig` | `SecurityFilterChain` stateless (`SessionCreationPolicy.STATELESS`), tắt CSRF (token gửi qua header, không qua cookie), tắt form login/basic. `permitAll`: `POST /api/auth/login`, `GET /actuator/health`. Còn lại: `authenticated()` |
| `JwtConfig` | Dùng **OAuth2 Resource Server** có sẵn của Spring Security (không tự viết filter, không dùng `jjwt`). Bean `SecretKey` (HmacSHA256 từ `JWT_SECRET`), `JwtEncoder` = `NimbusJwtEncoder` (ký lúc đăng nhập), `JwtDecoder` = `NimbusJwtDecoder.withSecretKey(key).macAlgorithm(HS256)` + validator: `exp`/`nbf` (mặc định lệch giờ 60s) và bắt buộc có `sub`, `uid`, `wh` |
| `CurrentUserConverter` | `Converter<Jwt, AbstractAuthenticationToken>`: chuyển claim thành `CurrentUser(uid, username, warehouseCode)` với quyền `ROLE_USER`. Token thiếu / sai chữ ký / hết hạn → 401 qua `AuthenticationEntryPoint` |
| `AuthenticationEntryPoint` | Trả JSON chuẩn: HTTP 401, `SYSS-0002`, "Chưa đăng nhập hoặc phiên đăng nhập đã hết hạn" (2.6.2) |
| `CurrentUser` | Lấy bằng `@AuthenticationPrincipal CurrentUser user` ở controller. Service nhận `username` để ghi `created_by` / `performed_by`; batch truyền `"system"` |
| Kiểm tra lại `user_warehouse` | Chỉ kiểm tra lúc đăng nhập, **không** truy vấn DB ở mỗi request (tài khoản cố định, không có chức năng sửa). Nếu dữ liệu `user_warehouse` đổi bằng script thì có hiệu lực từ lần đăng nhập sau (tối đa 8 giờ) |
| FE | Router guard `meta.requiresAuth` cho mọi route trừ `/login`. Pinia `auth` lưu `username`, `warehouseCode`, `managedWarehouseCodes`. Không ẩn/hiện nút theo quyền, vì mọi user có cùng quyền. **Không dùng `v-html`** (dữ liệu đơn do người dùng nhập/import), để token trong `sessionStorage` không bị lộ qua XSS |
| Theo dõi đăng nhập sai | BE log WARN `LOGIN_FAIL username ip` mỗi lần sai. SRS không yêu cầu khóa/giới hạn số lần đăng nhập nên không chặn (bám SRS) |
| Header bảo mật (Nginx) | `Content-Security-Policy: default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: same-origin`; HTTPS ở prod (`Strict-Transport-Security`) |

```java
@Bean
SecurityFilterChain api(HttpSecurity http, CurrentUserConverter converter, JsonAuthEntryPoint entry) throws Exception {
    return http
        .csrf(c -> c.disable())
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(a -> a
            .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
            .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
            .anyRequest().authenticated())
        .oauth2ResourceServer(o -> o
            .jwt(j -> j.jwtAuthenticationConverter(converter))
            .authenticationEntryPoint(entry))
        .exceptionHandling(e -> e.authenticationEntryPoint(entry))
        .build();
}

@Bean
JwtEncoder jwtEncoder(SecretKey key) {
    return new NimbusJwtEncoder(new ImmutableSecret<>(key));
}

@Bean
JwtDecoder jwtDecoder(SecretKey key) {
    NimbusJwtDecoder d = NimbusJwtDecoder.withSecretKey(key)
        .macAlgorithm(MacAlgorithm.HS256).build();
    d.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
        JwtValidators.createDefault(),                       // exp, nbf
        new JwtClaimValidator<Object>("sub", Objects::nonNull),
        new JwtClaimValidator<Object>("uid", Objects::nonNull),
        new JwtClaimValidator<Object>("wh", Objects::nonNull)));
    return d;
}

// AuthService: ký token khi đăng nhập
JwtClaimsSet claims = JwtClaimsSet.builder()
    .subject(username).claim("uid", userId).claim("wh", warehouseCode)
    .issuedAt(now).expiresAt(now.plus(Duration.ofHours(8))).build();
JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims))
    .getTokenValue();
```

```nginx
# wms-fe: nginx.conf (trích)
server {
    # CSP phải nằm trên 1 dòng (header HTTP không được chứa xuống dòng)
    add_header Content-Security-Policy "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'" always;
    add_header X-Content-Type-Options nosniff always;
    add_header X-Frame-Options DENY always;
    add_header Referrer-Policy same-origin always;
    location /api/ { proxy_pass http://wms-be:8080; }
    location / { try_files $uri $uri/ /index.html; }
}
```

### 2.11.5 Điểm mở rộng khi cần giới hạn theo kho

Theo Q-04 hiện chưa giới hạn dữ liệu theo kho. Nếu khi review (2.12) mentor yêu cầu "user chỉ thao tác với đơn thuộc kho mình quản lý", chỉ cần thêm một chỗ kiểm tra, không phải sửa thiết kế khác:

| Mục | Thiết kế sẵn |
|---|---|
| Điểm chèn | Interface `WarehouseScopePolicy.check(CurrentUser, orderWarehouseId)`, gọi ở API-07 (xác nhận giao) và API-11 (xuất nhãn). Hiện dùng bản `AllowAll` |
| Cấu hình | `wms.security.warehouse-scope: ALL` (hiện tại) hoặc `MANAGED` (chỉ kho trong `user_warehouse`) |
| Lỗi khi bị chặn | HTTP 403, mã mới **SYSS-2002** "Không có quyền thao tác với đơn của kho này" (cần bổ sung bảng mã) |
| Đơn chưa có kho (status 0) | Không bị chặn vì chưa thuộc kho nào |
