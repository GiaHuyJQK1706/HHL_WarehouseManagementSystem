# HHL Warehouse Management System (WMS)

[![CI](https://github.com/GiaHuyJQK1706/HHL_WarehouseManagementSystem/actions/workflows/ci.yml/badge.svg)](https://github.com/GiaHuyJQK1706/HHL_WarehouseManagementSystem/actions/workflows/ci.yml)

Hệ thống quản lý đa kho cơ bản xây dựng theo SRS: nhận đơn (tạo tay hoặc import Excel), tự điều phối đơn vào kho gần nhất còn chỗ, xác nhận giao hàng, tự hoàn hàng và gửi mail sau 3 lần giao thất bại, in nhãn A5 có mã vạch + QR, xuất báo cáo Excel.

## Mục lục

- [Chức năng](#chức-năng)
- [Kiến trúc và công nghệ](#kiến-trúc-và-công-nghệ)
- [Cấu trúc thư mục](#cấu-trúc-thư-mục)
- [Yêu cầu cài đặt](#yêu-cầu-cài-đặt)
- [Thiết lập Windows (làm 1 lần)](#thiết-lập-windows-làm-1-lần)
- [Docker Desktop: script và task VS Code](#docker-desktop-script-và-task-vs-code)
- [Chạy dự án (dev)](#chạy-dự-án-dev)
- [Cấu hình và biến môi trường](#cấu-hình-và-biến-môi-trường)
- [Dữ liệu khởi tạo](#dữ-liệu-khởi-tạo)
- [API](#api)
- [Build, test, lint](#build-test-lint)
- [Xử lý sự cố thường gặp](#xử-lý-sự-cố-thường-gặp)
- [Tài liệu](#tài-liệu)
- [Tiến độ](#tiến-độ)
- [Quy ước](#quy-ước)

## Chức năng

| Mã | Chức năng | Màn hình |
|---|---|---|
| FR-01 | Đăng nhập bằng tài khoản + mật khẩu + mã kho (JWT 8 giờ) | SCR-01 `/login` |
| FR-02 | Danh sách đơn: tìm tương đối theo mã đơn/SĐT, lọc trạng thái và nhiều kho, phân trang | SCR-02 `/orders` |
| FR-03 | Tạo đơn, sinh mã `DH-yyMMdd-XXXXX` | SCR-03 `/orders/new` |
| FR-04 | Import đơn từ `INB_ImportData.xlsx` (tối đa 1.000 dòng, 5 MB, lỗi 1 dòng thì không lưu dòng nào và trả file lỗi) | POP-01 |
| FR-05 | Điều phối: đơn mới vào kho gần nhất còn chỗ (Haversine), 100 đơn/lượt, tự chạy mỗi 20 phút hoặc bấm tay | DLG-01, BATCH-01 |
| FR-06 | Chi tiết đơn + lịch sử trạng thái (đích của mã QR trên nhãn) | SCR-04 `/orders/:orderCode` |
| FR-07 | Xuất nhãn A5 cho tối đa 10 đơn (Code128 + QR) | SCR-02 |
| FR-08 | Xác nhận giao thành công / thất bại (lý do LD1–LD5) | POP-02 |
| FR-09 | Hoàn hàng: đơn giao thất bại ≥ 3 lần, gửi mail cho người nhận rồi người gửi, chạy mỗi giờ 10h–22h | BATCH-02 |
| FR-10, 11 | Report01 (số đơn về kho), Report02 (hiệu suất giao) theo ngày/tháng, tối đa 10 kho | SCR-05 `/reports` |

Các chức năng được hiện thực ở bước 5 (Coding) theo thiết kế; hiện repo mới có khung dự án.

Trạng thái đơn: `0` Mới · `1` Lưu kho · `2` Giao thành công · `3` Giao thất bại · `4` Hoàn hàng.

## Kiến trúc và công nghệ

![Kiến trúc tổng thể](docs/images/2.1-architecture.png)

SPA Vue gọi REST API Spring Boot; Backend là một khối (modular monolith) gồm API, 2 batch, gửi mail và đọc/ghi Excel; dữ liệu ở PostgreSQL.

| Thành phần | Công nghệ | Phiên bản |
|---|---|---|
| Backend | Java, Spring Boot (WebMVC, Security + OAuth2 Resource Server JWT HS256, Data JPA, Flyway, Mail, Actuator) | 21, 4.2.0 |
| File | Apache POI (Excel), ZXing (Code128, QR) | 5.5.1, 3.5.4 |
| Frontend | Vue (Composition API, TypeScript), Vite, Vue Router, Pinia, Axios, Element Plus | 3.5, 8, 5, 4, 1.x, 2.14 |
| Database | PostgreSQL + Flyway | 18 |
| Mail dev | Mailpit | 1.35 |
| Test | JUnit 5, Mockito, AssertJ, Testcontainers, GreenMail, Vitest | |
| Lint/format | Spotless (google-java-format AOSP), ESLint, Oxlint, Prettier, EditorConfig | |

## Cấu trúc thư mục

```
.
├─ backend/                         Spring Boot (Maven Wrapper)
│  ├─ src/main/java/com/hhl/wms/
│  │  ├─ config/                    Security, JWT, AppProperties, kiểm tra cấu hình prod
│  │  ├─ common/                    ApiResponse, ErrorCode (SYSS), exception, sinh mã đơn, Haversine
│  │  ├─ controller/  service/      REST API và nghiệp vụ
│  │  ├─ batch/                     BATCH-01 điều phối, BATCH-02 hoàn hàng
│  │  └─ repository/ entity/ dto/
│  ├─ src/main/resources/
│  │  ├─ application.yml            cấu hình chung + application-{dev,test,prod}.yml
│  │  ├─ db/migration/              Flyway V1 schema, V2 kho + lý do, V3 tài khoản, V4 chú thích
│  │  └─ templates/                 excel/ (import, nhãn, report), mail/ (hoàn hàng)
│  ├─ src/test/java/                *Test = unit test, *IT = integration test
│  └─ Dockerfile
├─ frontend/                        Vue 3 + Vite
│  ├─ src/api/                      axios client (gắn token, xử lý 401)
│  ├─ src/stores/                   Pinia (auth)
│  ├─ src/router/                   route + guard đăng nhập
│  ├─ src/views/ src/components/    màn hình, layout
│  ├─ nginx.conf, Dockerfile
├─ docs/                            thiết kế, OpenAPI, test case, file mẫu (xem docs/README.md)
├─ scripts/                         db-smoke.sql, send-test-mail.py
├─ .github/                         CI, PR template
├─ docker-compose.yml, .env.example
└─ README.md
```

## Yêu cầu cài đặt

Môi trường chuẩn của dự án: **Windows 11, code bằng VS Code, chạy lệnh trong terminal PowerShell của VS Code**. JDK, Node, Git, Python cài trực tiếp trên Windows; chỉ Docker chạy qua WSL 2 (Docker Desktop, backend WSL 2). macOS/Linux dùng cùng lệnh, chỉ thay `.\mvnw.cmd` bằng `./mvnw`.

| Công cụ (cài trên Windows) | Phiên bản | Cách cài gợi ý | Kiểm tra trong PowerShell |
|---|---|---|---|
| JDK (Temurin) | 21 | `winget install EclipseAdoptium.Temurin.21.JDK` | `java -version` |
| Node.js LTS | 22.18+ hoặc 24.12+ | `winget install OpenJS.NodeJS.LTS` | `node -v` |
| Git for Windows | mới nhất | `winget install Git.Git` | `git --version` |
| Docker Desktop (WSL 2 backend) | mới nhất | `winget install Docker.DockerDesktop` | `docker compose version` |
| Python 3 (tùy chọn, gửi mail thử) | 3.9+ | `winget install Python.Python.3.13` | `py --version` |
| VS Code | mới nhất | `winget install Microsoft.VisualStudioCode` | mở repo, cài các extension được gợi ý |

Maven không cần cài, dùng Maven Wrapper `.\mvnw.cmd`. Sau khi cài xong mở lại VS Code để nhận PATH mới.

## Thiết lập Windows (làm 1 lần)

1. **JAVA_HOME**: `mvnw.cmd` cần biến này. Bộ cài Temurin có tùy chọn *Set JAVA_HOME*; hoặc tự đặt:
   ```powershell
   [Environment]::SetEnvironmentVariable("JAVA_HOME", "C:\Program Files\Eclipse Adoptium\jdk-21.x.x-hotspot", "User")
   ```
   (sửa đúng thư mục đã cài, rồi mở lại VS Code). Kiểm tra: `echo $env:JAVA_HOME`.
2. **Cho phép PowerShell chạy `npm`, `npx`** (nếu báo *running scripts is disabled on this system*):
   ```powershell
   Set-ExecutionPolicy -Scope CurrentUser RemoteSigned
   ```
3. **Docker Desktop**: Settings → General → bật *Use the WSL 2 based engine*. Lệnh `docker` gõ trong PowerShell sẽ dùng engine chạy trên WSL 2; cổng container (5432, 1025, 8025) tự mở trên `localhost` của Windows. Testcontainers (`.\mvnw.cmd verify`) cũng tự tìm thấy Docker Desktop, không cần cấu hình thêm.
   - Nếu dùng Docker Engine cài thẳng trong Ubuntu WSL (không có Docker Desktop): `docker compose up -d` phải gõ trong WSL, BE/FE trên Windows vẫn kết nối `localhost:5432` bình thường. Riêng IT cần Docker API từ Windows: mở daemon ở `tcp://127.0.0.1:2375` trong WSL và đặt `$env:DOCKER_HOST="tcp://localhost:2375"` trước khi chạy `verify`. Cách này phức tạp hơn nên khuyên dùng Docker Desktop.
4. **Git và line ending**: repo ép LF qua `.gitattributes`, nên đặt:
   ```powershell
   git config --global core.autocrlf false
   ```
   `.vscode/settings.json` của repo đã đặt `files.eol = \n` để file mới tạo trong VS Code cũng là LF (Spotless và Prettier báo lỗi nếu gặp CRLF).
5. **VS Code**: mở thư mục gốc repo (không mở riêng `backend/` hay `frontend/`), cài các extension VS Code gợi ý (`.vscode/extensions.json`): Java Pack, Spring Boot Pack, Vue (Volar), ESLint, Prettier, EditorConfig, Docker.
6. **Cổng 5432 bị trùng** (đã cài PostgreSQL bản Windows): đặt `DB_PORT=5433` trong `.env`, rồi trước khi chạy BE: `$env:DB_URL="jdbc:postgresql://localhost:5433/wms"`.
7. (Tùy chọn) Giới hạn RAM cho WSL 2 trong `%UserProfile%\.wslconfig`: `[wsl2]` → `memory=8GB`. Postgres + Mailpit + Testcontainers dùng không quá 2–3 GB; phần còn lại để JVM, Node và VS Code chạy trên Windows.

## Docker Desktop: script và task VS Code

`scripts\wms.ps1` gom các thao tác hay dùng với Docker Desktop, chạy được trên Windows PowerShell 5.1 và PowerShell 7:

| Lệnh | Việc làm |
|---|---|
| `.\scripts\wms.ps1 doctor` | Kiểm tra JDK 21, `JAVA_HOME`, Node, Git (`autocrlf`), Python, Docker Desktop đang ở **Linux containers**, cổng 5432/1025/8025/8080/5173 |
| `.\scripts\wms.ps1 up` | Tự mở Docker Desktop nếu chưa chạy, tạo `.env` nếu thiếu, bật `wms-db` + `mailpit`, đợi `healthy` |
| `.\scripts\wms.ps1 down` / `reset` | Dừng (giữ dữ liệu) / xóa volume DB rồi bật lại (hỏi xác nhận) |
| `.\scripts\wms.ps1 status` / `logs [service]` | Trạng thái, log container |
| `.\scripts\wms.ps1 smoke` / `capacity` / `psql` | Kiểm tra seed, đối soát sức chứa, mở psql |
| `.\scripts\wms.ps1 mail` | Gửi 2 mail mẫu và mở Mailpit |
| `.\scripts\wms.ps1 full` / `full-down` | Build + chạy / dừng đủ 4 service |

Bị chặn chạy script thì dùng `powershell -ExecutionPolicy Bypass -File .\scripts\wms.ps1 up`, hoặc đặt `Set-ExecutionPolicy -Scope CurrentUser RemoteSigned` một lần.

**Task VS Code** (`.vscode/tasks.json`, mở bằng *Terminal → Run Task…*): `WMS: Start all (Docker + BE + FE)` bật Docker, BE và FE trong 3 terminal; ngoài ra có doctor, Docker up/down, DB smoke, gửi mail thử, Backend verify, Frontend check.

Gợi ý cấu hình Docker Desktop cho dự án: *Settings → General* bật *Use the WSL 2 based engine* và *Start Docker Desktop when you sign in*; dùng **Linux containers** (mặc định). Dữ liệu DB nằm ở volume `wms_wms-db-data`, xem/xóa được trong tab *Volumes* của Docker Desktop; các container nằm trong nhóm `wms` ở tab *Containers*.

## Chạy dự án (dev)

Mọi lệnh dưới đây gõ trong **terminal PowerShell của VS Code** (Ctrl + `), tại thư mục gốc repo.

**1. Lấy mã nguồn và tạo file môi trường**

```powershell
git clone https://github.com/GiaHuyJQK1706/HHL_WarehouseManagementSystem.git
cd HHL_WarehouseManagementSystem
Copy-Item .env.example .env            # không commit .env
```

**2. Bật DB và Mailpit** (Docker Desktop phải đang chạy)

```powershell
.\scripts\wms.ps1 doctor                # lần đầu: kiểm tra môi trường
.\scripts\wms.ps1 up                    # tự mở Docker Desktop, bật DB + Mailpit, đợi healthy
```

Tương đương lệnh gốc: `docker compose up -d` rồi `docker compose ps`.

**3. Chạy Backend** (cổng 8080, Flyway tự tạo bảng và nạp dữ liệu lần đầu)

```powershell
cd backend
.\mvnw.cmd spring-boot:run             # profile mặc định: dev
```

Không muốn dùng docker compose: `.\mvnw.cmd spring-boot:test-run` tự bật Postgres tạm bằng Testcontainers.

**4. Chạy Frontend** (mở terminal thứ 2 bằng nút `+`, cổng 5173, `/api` được proxy sang 8080)

```powershell
cd frontend
npm ci
npm run dev
```

**5. Kiểm tra** (terminal thứ 3, tại thư mục gốc)

```powershell
curl.exe http://localhost:8080/actuator/health                    # {"status":"UP"} (gõ curl.exe, không gõ curl)
docker exec wms-db psql -U wms -d wms -f /scripts/db-smoke.sql     # 20 | 5950 | 5 | 4 | 30 | 3
docker exec wms-db psql -U wms -d wms -f /ops/check_capacity.sql   # 0 rows = sức chứa khớp
py scripts\send-test-mail.py                                       # 2 mail hoàn hàng mẫu
```

Thư mục `scripts/` và `docs/db/ops/` được gắn vào container `wms-db` (`/scripts`, `/ops`), nên không cần toán tử `<` (PowerShell không hỗ trợ).

| Địa chỉ | Nội dung |
|---|---|
| http://localhost:5173 | Frontend (dev) |
| http://localhost:8080/actuator/health | Backend health |
| http://localhost:8025 | Mailpit, xem mail đã gửi |
| localhost:5432 | PostgreSQL (db `wms`, user `wms`, mật khẩu `wms`) |

**Chạy cả 4 service bằng Docker** (giống môi trường IT/E2E):

```powershell
docker compose --profile full up -d --build    # FE ở http://localhost:8081
docker compose --profile full down             # dừng; thêm -v để xóa dữ liệu DB
```

**Debug trong VS Code**: mở `WmsApplication.java` → *Run | Debug* phía trên `main`, hoặc tab Spring Boot Dashboard. Biến môi trường (nếu cần) đặt trong PowerShell trước khi chạy, ví dụ `$env:JWT_SECRET="..."`.

## Cấu hình và biến môi trường

### Profile

| Profile | Dùng khi | Ghi chú |
|---|---|---|
| `dev` (mặc định) | Chạy trên máy dev | DB + Mailpit từ docker compose; ghi đè cá nhân bằng `backend/application-local.yml` (không commit) |
| `test` | Integration test (`.\mvnw.cmd verify`) | Testcontainers `postgres:18`, GreenMail, tắt 2 batch |
| `prod` | Môi trường đích | Bắt buộc đặt biến môi trường bên dưới; cấu hình sai thì BE dừng ngay khi khởi động |

Chọn profile trong PowerShell: `$env:SPRING_PROFILES_ACTIVE="prod"` rồi chạy BE, hoặc `.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=prod"`. Tham số `-D...` phải đặt trong dấu nháy kép, nếu không PowerShell tách sai ở dấu chấm.

### Biến môi trường

| Biến | Mặc định (dev) | Bắt buộc ở prod | Ý nghĩa |
|---|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/wms` | Có | JDBC URL |
| `DB_USER` / `DB_PASSWORD` | `wms` / `wms` | Có | Tài khoản DB |
| `JWT_SECRET` | khóa dev có sẵn | Có, ≥ 32 byte | Khóa ký JWT HS256. Đổi khóa = mọi phiên phải đăng nhập lại |
| `MAIL_HOST` / `MAIL_PORT` | `localhost` / `1025` | Có, khác `localhost` | SMTP |
| `MAIL_USER` / `MAIL_PASSWORD` | trống | Tùy SMTP | Tài khoản SMTP |
| `MAIL_FROM` | `WMS <no-reply@wms.local>` | Nên đặt | Người gửi mail hoàn hàng |
| `APP_PUBLIC_URL` | `http://localhost:5173` | Có, `https://`, không `localhost`, không `/` cuối | Link trên QR nhãn = `APP_PUBLIC_URL/orders/{mã đơn}` |
| `SERVER_PORT` | `8080` | Không | Cổng BE |

Biến chỉ dùng cho docker compose (`.env`): `DB_NAME`, `DB_PORT`, `FE_PORT`, `SPRING_PROFILES_ACTIVE`.

### Batch

| Batch | Lịch (giờ Việt Nam) | Cấu hình |
|---|---|---|
| BATCH-01 Điều phối | `0 */20 * * * *` (mỗi 20 phút), 100 đơn/lượt | `wms.batch.dispatch.*` |
| BATCH-02 Hoàn hàng | `0 0 10-22 * * *` (mỗi giờ 10h–22h), 100 đơn/lượt | `wms.batch.return.*` |

Tắt batch tự động: `wms.batch.dispatch.enabled=false` (nút điều phối thủ công vẫn dùng được). Hai batch dùng PostgreSQL advisory lock nên không chạy trùng.

BATCH-02 gửi mail sau khi đơn đã chuyển sang Hoàn hàng. Mail lỗi không tự gửi lại; tìm mã đơn chưa gửi được trong log BE theo từ khóa `SEND_FAIL`, `SMTP_DOWN`, `NO_EMAIL`. Kết quả từng lượt nằm ở bảng `batch_log`.

## Dữ liệu khởi tạo

Flyway nạp khi BE khởi động lần đầu: 20 kho (tổng sức chứa 5.950), 5 lý do giao thất bại LD1–LD5 và 4 tài khoản.

| Tài khoản | Mật khẩu (chỉ dev/test) | Mã kho đăng nhập được |
|---|---|---|
| `admin` | `Admin@123` | Cả 20 kho |
| `user01` | `User@123` | K-TTT, K-ND, K-LH, K-MD |
| `user02` | `User@123` | K-TD, K-LD, K-KG, K-HVT, K-YX |
| `user03` | `User@123` | K-YL |

Không sửa file migration đã chạy; đổi schema thì thêm `V5__mo_ta.sql` (số tiếp theo). Xóa sạch DB local để nạp lại: `docker compose down -v; docker compose up -d`.

## API

- Base URL `/api`, JSON `camelCase`, mọi API trừ đăng nhập cần header `Authorization: Bearer <token>`.
- Response chuẩn: `{ "code": "SYSS-xxxx", "message": "...", "data": ..., "errors": [...] }`.
- Đặc tả đầy đủ 14 endpoint: [`docs/api/openapi.yaml`](docs/api/openapi.yaml) (mở bằng Swagger Editor) hoặc [`docs/api/api-docs.html`](docs/api/api-docs.html).

| Nhóm | Endpoint |
|---|---|
| Xác thực | `POST /api/auth/login` |
| Danh mục | `GET /api/warehouses`, `GET /api/fail-reasons` |
| Đơn hàng | `GET/POST /api/orders`, `GET /api/orders/{orderCode}`, `POST /api/orders/{orderCode}/delivery` |
| Import | `GET /api/orders/import/template`, `POST /api/orders/import` |
| Điều phối, nhãn, báo cáo | `POST /api/dispatch/run`, `POST /api/labels`, `POST /api/reports/01`, `POST /api/reports/02` |
| Vận hành | `GET /actuator/health` (không cần token) |

## Build, test, lint

| Việc | Backend (`backend/`) | Frontend (`frontend/`) |
|---|---|---|
| Unit test | `.\mvnw.cmd test` | `npm run test:unit` |
| UT + IT + coverage | `.\mvnw.cmd verify` (cần Docker Desktop đang chạy) | `npm run test:coverage` |
| Kiểm tra format/lint | `.\mvnw.cmd spotless:check` | `npm run lint:check; npm run format:check` |
| Tự sửa format/lint | `.\mvnw.cmd spotless:apply` | `npm run lint; npm run format` |
| Build | `.\mvnw.cmd package` → `target/wms-backend-*.jar` | `npm run build` → `dist/` |

- Báo cáo coverage: `backend/target/site/jacoco/index.html`, `frontend/coverage/`.
- `.\mvnw.cmd verify` chạy `spotless:check` trước, code chưa format sẽ làm build lỗi: chạy `.\mvnw.cmd spotless:apply` rồi commit lại.
- Trên macOS/Linux thay `.\mvnw.cmd` bằng `./mvnw`.
- CI (GitHub Actions, `.github/workflows/ci.yml`) chạy toàn bộ các bước trên trên Ubuntu, và thêm 1 job trên **Windows** (UT BE bằng `mvnw.cmd`, lint/test/build FE) để chắc chắn lệnh chạy được trong PowerShell.

## Xử lý sự cố thường gặp

| Hiện tượng | Nguyên nhân / cách xử lý |
|---|---|
| `port is already allocated` khi `docker compose up` | Cổng 5432/1025/8025 đang bị dùng. Tắt dịch vụ đó hoặc đổi `DB_PORT` trong `.env` (và `DB_URL` khi chạy BE) |
| BE báo `Connection refused` tới 5432 | DB chưa chạy: `docker compose ps`, đợi trạng thái `healthy` |
| BE báo `app.jwt.secret must not be blank` | Đang chạy profile khác `dev` mà chưa đặt `JWT_SECRET` |
| `Validate failed: Migrations have failed validation` | File migration đã chạy bị sửa. Hoàn tác file đó, hoặc với DB local: `docker compose down -v` rồi chạy lại |
| `Docker đang ở chế độ 'windows' containers` | Chuột phải biểu tượng Docker Desktop ở khay hệ thống → *Switch to Linux containers* |
| `.\mvnw.cmd verify` lỗi `Could not find a valid Docker environment` | Docker Desktop chưa chạy hoặc chưa bật WSL 2 engine. Mở Docker Desktop, đợi biểu tượng báo *running* |
| `mvnw.cmd`: `JAVA_HOME not found in your environment` | Đặt `JAVA_HOME` (mục Thiết lập Windows, bước 1) rồi mở lại VS Code |
| `npm : File ... npm.ps1 cannot be loaded because running scripts is disabled` | `Set-ExecutionPolicy -Scope CurrentUser RemoteSigned` |
| `Unknown lifecycle phase ".run.profiles=prod"` | PowerShell tách tham số `-D`; đặt trong nháy kép: `"-Dspring-boot.run.profiles=prod"` |
| `spotless:check` hoặc `format:check` báo lỗi ở mọi dòng | File bị đổi sang CRLF. `git config --global core.autocrlf false`, rồi `git rm -r --cached . ; git reset --hard` (lưu thay đổi chưa commit trước) |
| `curl` trả về lỗi lạ trong PowerShell 5 | `curl` là alias của `Invoke-WebRequest`; dùng `curl.exe` |
| FE gọi API bị 401 và quay về `/login` | Token hết hạn (8 giờ) hoặc `JWT_SECRET` đã đổi: đăng nhập lại |
| Không thấy mail | Mở http://localhost:8025; kiểm tra BE dùng `MAIL_HOST=localhost`, `MAIL_PORT=1025` (hoặc `mailpit` khi chạy trong compose) |
| `py` không có | Cài Python từ winget/python.org và tick *Add python.exe to PATH*; hoặc dùng `python` thay `py` |

## Tài liệu

| Tài liệu | Vị trí |
|---|---|
| Thiết kế hệ thống 2.1 – 2.11 (kiến trúc, DB, màn hình, API, batch, file, phân quyền) | [`docs/02-design.md`](docs/02-design.md) |
| ERD, screen flow | [`docs/images/`](docs/images/) |
| OpenAPI | [`docs/api/openapi.yaml`](docs/api/openapi.yaml) |
| Test case, smoke SQL | [`docs/test/`](docs/test/) |
| File Excel mẫu (import đúng/lỗi, nhãn, report) | [`docs/templates/samples/`](docs/templates/samples/) |
| Câu đối soát sức chứa | [`docs/db/ops/check_capacity.sql`](docs/db/ops/check_capacity.sql) |

## Tiến độ

| Bước | Nội dung | Trạng thái |
|---|---|---|
| 1 – 3 | Phân tích yêu cầu, thiết kế, kế hoạch + Test Plan | Xong |
| 4 | Chuẩn bị môi trường (repo, skeleton, DB, mail, lint, CI) | Xong |
| 5 | Coding | Đang làm (5.1 Common, 5.2 Đăng nhập, 5.3 Danh sách đơn, 5.4 Tạo đơn, 5.5 Import đơn, 5.6 Chi tiết đơn, 5.7 Điều phối đơn, 5.8 Xác nhận giao hàng xong) |
| 6 – 7 | Unit Test, Integration Test | Chưa bắt đầu |
| 8 | Deploy và bàn giao | Chưa bắt đầu |

## Quy ước

### Branch

| Nhánh | Mục đích |
|---|---|
| `main` | Luôn build được, chỉ nhận merge qua Pull Request. Gắn tag `vX.Y.Z` khi bàn giao |
| `develop` | Nhánh tích hợp trong giai đoạn coding/test |
| `feature/<task-id>-<mo-ta>` | Chức năng mới, ví dụ `feature/5.3-create-order` |
| `fix/<bug-id>-<mo-ta>` | Sửa lỗi, ví dụ `fix/BUG-012-label-margin` |
| `chore/<mo-ta>`, `docs/<mo-ta>` | Cấu hình, tài liệu |

Tên nhánh viết thường, nối bằng `-`, không dấu. Tạo từ `develop`, merge lại vào `develop`; `develop` vào `main` khi xong một mốc.

### Commit ([Conventional Commits](https://www.conventionalcommits.org/))

```
<type>(<scope>): <mô tả ngắn, thể mệnh lệnh, ≤ 72 ký tự>

[nội dung: vì sao thay đổi]
[Refs: 5.3, FR-03]
```

- `type`: `feat`, `fix`, `refactor`, `test`, `docs`, `style`, `chore`, `build`, `ci`, `perf`
- `scope`: `be`, `fe`, `db`, `batch`, `mail`, `file`, `docs`…
- Ví dụ: `feat(be): tạo đơn hàng và sinh mã DH-yyMMdd-XXXXX`, `fix(batch): không trừ chỗ khi kho hết chỗ`
- Mỗi commit một ý, build được. Làm cặp với AI hoặc người khác thì thêm dòng `Co-Authored-By: Tên <email>` ở cuối.
- Không đưa link phiên làm việc, token, mật khẩu hay đường dẫn nội bộ vào nội dung commit/PR.

### Review (Pull Request)

1. PR nhỏ (≤ ~400 dòng thay đổi), điền đủ template, link task/FR.
2. CI xanh (lint, format, UT, IT, build) mới được review.
3. Cần ≥ 1 approve; người tạo PR tự merge bằng **Squash and merge**, xóa nhánh sau khi merge.
4. Reviewer kiểm tra: đúng thiết kế/FR, có test, xử lý lỗi theo mã SYSS, transaction/khóa đúng, không lộ bí mật.

### Coding convention (tóm tắt)

- **Java**: Google Java Style (AOSP, thụt 4 space, tối đa 100 ký tự) tự format bằng Spotless. Package theo tầng (`controller`, `service`, `repository`, `entity`, `dto`); class `PascalCase`, method/biến `camelCase`, hằng `UPPER_SNAKE`. Constructor injection, không `@Autowired` field. DTO dùng `record`. Lỗi nghiệp vụ ném `BusinessException(ErrorCode)`. Test: `*Test` (UT), `*IT` (IT).
- **Vue/TS**: `<script setup lang="ts">`, component `PascalCase.vue`, view kết thúc bằng `View`, store `useXxxStore`. Không dùng `v-html`. Gọi API qua `src/api/`, không gọi axios trực tiếp trong view. Format bằng Prettier, lint bằng ESLint + Oxlint.
- **DB**: `snake_case`, đổi schema bằng migration mới `V{n}__mo_ta.sql`, không sửa migration đã chạy.

### Bảo mật

Không commit `.env`, `application-local.yml`, file dump `*.sql`/`*.db`, khóa/chứng chỉ, dữ liệu test lớn (đã chặn trong `.gitignore`). Mật khẩu và khóa chỉ truyền qua biến môi trường.
