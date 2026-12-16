# HHL Warehouse Management System (WMS)

[![CI](https://github.com/GiaHuyJQK1706/HHL_WarehouseManagementSystem/actions/workflows/ci.yml/badge.svg)](https://github.com/GiaHuyJQK1706/HHL_WarehouseManagementSystem/actions/workflows/ci.yml)

Hệ thống quản lý đa kho cơ bản xây dựng theo SRS: nhận đơn (tạo tay hoặc import Excel), tự điều phối đơn vào kho gần nhất còn chỗ, xác nhận giao hàng, tự hoàn hàng và gửi mail sau 3 lần giao thất bại, in nhãn A5 có mã vạch + QR, xuất báo cáo Excel.

## Mục lục

- [Chức năng](#chức-năng)
- [Kiến trúc và công nghệ](#kiến-trúc-và-công-nghệ)
- [Cấu trúc thư mục](#cấu-trúc-thư-mục)
- [Yêu cầu cài đặt](#yêu-cầu-cài-đặt)
- [Chạy dự án (dev)](#chạy-dự-án-dev)
- [Máy Windows 11 + WSL 2](#máy-windows-11--wsl-2)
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
│  │  ├─ db/migration/              Flyway V1 schema, V2 kho + lý do, V3 tài khoản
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

| Công cụ | Phiên bản | Kiểm tra |
|---|---|---|
| JDK | 21 | `java -version` |
| Node.js | 22.18+ hoặc 24.12+ | `node -v` |
| Docker + Docker Compose v2 | mới nhất | `docker compose version` |
| Git | bất kỳ | `git --version` |
| Python 3 (tùy chọn, gửi mail thử) | 3.9+ | `python3 --version` |

Maven không cần cài, dùng `./mvnw`.

## Chạy dự án (dev)

**1. Lấy mã nguồn và tạo file môi trường**

```bash
git clone https://github.com/GiaHuyJQK1706/HHL_WarehouseManagementSystem.git
cd HHL_WarehouseManagementSystem
cp .env.example .env            # không commit .env
```

**2. Bật DB và Mailpit**

```bash
docker compose up -d
docker compose ps               # wms-db và wms-mailpit phải "healthy"
```

**3. Chạy Backend** (cổng 8080, Flyway tự tạo bảng và nạp dữ liệu lần đầu)

```bash
cd backend
./mvnw spring-boot:run          # profile mặc định: dev
```

Không muốn dùng docker compose: `./mvnw spring-boot:test-run` tự bật Postgres tạm bằng Testcontainers.

**4. Chạy Frontend** (terminal khác, cổng 5173, `/api` được proxy sang 8080)

```bash
cd frontend
npm ci
npm run dev
```

**5. Kiểm tra**

```bash
curl localhost:8080/actuator/health                                 # {"status":"UP"}
docker exec -i wms-db psql -U wms -d wms < scripts/db-smoke.sql    # 20 | 5950 | 5 | 4 | 30 | 3
python3 scripts/send-test-mail.py                                   # 2 mail hoàn hàng mẫu
```

| Địa chỉ | Nội dung |
|---|---|
| http://localhost:5173 | Frontend (dev) |
| http://localhost:8080/actuator/health | Backend health |
| http://localhost:8025 | Mailpit, xem mail đã gửi |
| localhost:5432 | PostgreSQL (db `wms`, user `wms`, mật khẩu `wms`) |

**Chạy cả 4 service bằng Docker** (giống môi trường IT/E2E):

```bash
docker compose --profile full up -d --build    # FE ở http://localhost:8081
docker compose --profile full down             # dừng; thêm -v để xóa dữ liệu DB
```

## Máy Windows 11 + WSL 2

Chạy toàn bộ trong WSL 2 (Ubuntu), không chạy từ PowerShell/CMD:

1. **Clone vào ổ của WSL** (`~/projects/...`), không clone vào `/mnt/c/...`: ổ Windows qua WSL chậm hơn nhiều lần và Vite không nhận được thay đổi file (hot reload).
2. **Docker**: Docker Desktop bật *Settings → Resources → WSL integration* cho distro Ubuntu (hoặc Docker Engine cài thẳng trong WSL). Kiểm tra: `docker run --rm hello-world` chạy được trong terminal WSL. Testcontainers (`./mvnw verify`) dùng chung Docker này.
3. **Công cụ cài trong WSL**: JDK 21 (`sudo apt install openjdk-21-jdk`), Node 22 LTS (qua `nvm`), Python 3 có sẵn. Không dùng JDK/Node bản Windows cho repo này.
4. **IDE**: VS Code mở bằng extension *WSL* (`code .` trong WSL); IntelliJ mở project qua `\\wsl$\Ubuntu\...` và chọn JDK trong WSL.
5. **Trình duyệt Windows** mở thẳng `http://localhost:5173`, `:8080`, `:8025` (WSL 2 tự chuyển cổng localhost).
6. **Trùng cổng 5432**: nếu Windows đã cài PostgreSQL, đặt `DB_PORT=5433` trong `.env` và chạy BE với `DB_URL=jdbc:postgresql://localhost:5433/wms ./mvnw spring-boot:run`.
7. **Line ending**: `.gitattributes` đã ép LF; nên đặt thêm `git config --global core.autocrlf input` trong WSL. File CRLF sẽ làm `spotless:check` báo lỗi.
8. (Tùy chọn) Giới hạn RAM cho WSL trong `%UserProfile%\.wslconfig`: `[wsl2]` → `memory=12GB`, đủ cho Postgres, BE, FE, IDE và Testcontainers.

## Cấu hình và biến môi trường

### Profile

| Profile | Dùng khi | Ghi chú |
|---|---|---|
| `dev` (mặc định) | Chạy trên máy dev | DB + Mailpit từ docker compose; ghi đè cá nhân bằng `backend/application-local.yml` (không commit) |
| `test` | Integration test (`./mvnw verify`) | Testcontainers `postgres:18`, GreenMail, tắt 2 batch |
| `prod` | Môi trường đích | Bắt buộc đặt biến môi trường bên dưới; cấu hình sai thì BE dừng ngay khi khởi động |

Chọn profile: `SPRING_PROFILES_ACTIVE=prod` hoặc `./mvnw spring-boot:run -Dspring-boot.run.profiles=prod`.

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

## Dữ liệu khởi tạo

Flyway nạp khi BE khởi động lần đầu: 20 kho (tổng sức chứa 5.950), 5 lý do giao thất bại LD1–LD5 và 4 tài khoản.

| Tài khoản | Mật khẩu (chỉ dev/test) | Mã kho đăng nhập được |
|---|---|---|
| `admin` | `Admin@123` | Cả 20 kho |
| `user01` | `User@123` | K-TTT, K-ND, K-LH, K-MD |
| `user02` | `User@123` | K-TD, K-LD, K-KG, K-HVT, K-YX |
| `user03` | `User@123` | K-YL |

Không sửa file migration đã chạy; đổi schema thì thêm `V4__mo_ta.sql`. Xóa sạch DB local để nạp lại: `docker compose down -v && docker compose up -d`.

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
| Unit test | `./mvnw test` | `npm run test:unit` |
| UT + IT + coverage | `./mvnw verify` (cần Docker) | `npm run test:coverage` |
| Kiểm tra format/lint | `./mvnw spotless:check` | `npm run lint:check && npm run format:check` |
| Tự sửa format/lint | `./mvnw spotless:apply` | `npm run lint && npm run format` |
| Build | `./mvnw package` → `target/wms-backend-*.jar` | `npm run build` → `dist/` |

- Báo cáo coverage: `backend/target/site/jacoco/index.html`, `frontend/coverage/`.
- `./mvnw verify` chạy `spotless:check` trước, code chưa format sẽ làm build lỗi: chạy `./mvnw spotless:apply` rồi commit lại.
- CI (GitHub Actions, `.github/workflows/ci.yml`) chạy toàn bộ các bước trên cho mọi Pull Request và push vào `main`/`develop`.

## Xử lý sự cố thường gặp

| Hiện tượng | Nguyên nhân / cách xử lý |
|---|---|
| `port is already allocated` khi `docker compose up` | Cổng 5432/1025/8025 đang bị dùng. Tắt dịch vụ đó hoặc đổi `DB_PORT` trong `.env` (và `DB_URL` khi chạy BE) |
| BE báo `Connection refused` tới 5432 | DB chưa chạy: `docker compose ps`, đợi trạng thái `healthy` |
| BE báo `app.jwt.secret must not be blank` | Đang chạy profile khác `dev` mà chưa đặt `JWT_SECRET` |
| `Validate failed: Migrations have failed validation` | File migration đã chạy bị sửa. Hoàn tác file đó, hoặc với DB local: `docker compose down -v` rồi chạy lại |
| `./mvnw verify` lỗi `Could not find a valid Docker environment` | Testcontainers cần Docker đang chạy (trên WSL: bật WSL integration của Docker Desktop) |
| `spotless:check` báo lỗi | Chạy `./mvnw spotless:apply`; nếu vẫn lỗi trên Windows, kiểm tra file bị chuyển sang CRLF |
| `./mvnw: Permission denied` | `chmod +x backend/mvnw` |
| FE gọi API bị 401 và quay về `/login` | Token hết hạn (8 giờ) hoặc `JWT_SECRET` đã đổi: đăng nhập lại |
| Không thấy mail | Mở http://localhost:8025; kiểm tra BE dùng `MAIL_HOST=localhost`, `MAIL_PORT=1025` (hoặc `mailpit` khi chạy trong compose) |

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
| 5 | Coding | Chưa bắt đầu |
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
