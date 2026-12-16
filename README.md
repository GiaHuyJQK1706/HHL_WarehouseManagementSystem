# HHL Warehouse Management System (WMS)

Hệ thống quản lý đa kho cơ bản theo SRS: tạo/import đơn, điều phối đơn vào kho gần nhất (batch 20 phút), xác nhận giao, hoàn hàng + gửi mail (batch 10h–22h), xuất nhãn A5 (Code128 + QR), báo cáo Excel.

| Thành phần | Công nghệ |
|---|---|
| Backend | Java 21, Spring Boot 4.2 (WebMVC, Security + OAuth2 Resource Server JWT, Data JPA, Flyway, Mail), Apache POI, ZXing |
| Frontend | Vue 3 (Composition API, TypeScript), Vite, Vue Router, Pinia, Axios, Element Plus |
| Database | PostgreSQL 18 (Docker), Flyway migration V1–V3 |
| Mail dev | Mailpit (SMTP 1025, Web 8025) |
| Test | JUnit 5, Mockito, AssertJ, Testcontainers, GreenMail, Vitest |

## Cấu trúc

```
backend/    Spring Boot (config, common, controller, service, batch, repository, entity, dto)
frontend/   Vue 3 + Vite (api, stores, router, views, components)
docs/       Thiết kế, OpenAPI, test case, file mẫu
scripts/    db-smoke.sql, send-test-mail.py
docker-compose.yml   wms-db + mailpit (+ wms-be, wms-fe với --profile full)
```

## Chạy nhanh (dev)

Yêu cầu: JDK 21, Node 22+, Docker.

```bash
cp .env.example .env                 # không commit .env
docker compose up -d                 # Postgres 18 (5432) + Mailpit (1025/8025)

cd backend && ./mvnw spring-boot:run # http://localhost:8080, Flyway tự migrate + seed
cd frontend && npm ci && npm run dev # http://localhost:5173 (proxy /api -> 8080)
```

Kiểm tra môi trường:

```bash
docker exec -i wms-db psql -U wms -d wms < scripts/db-smoke.sql   # kỳ vọng 20 | 5950 | 5 | 4 | 30 | 3
python3 scripts/send-test-mail.py                                  # xem mail ở http://localhost:8025
curl localhost:8080/actuator/health                                # {"status":"UP"}
```

Chạy đủ 4 service bằng Docker: `docker compose --profile full up -d --build` (FE ở http://localhost:8081).

Tài khoản dev (V3, chỉ dùng cho dev/test): `admin / Admin@123` (mọi kho), `user01..03 / User@123`.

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

## Profile

| Profile | Dùng khi | Ghi chú |
|---|---|---|
| `dev` (mặc định) | Chạy trên máy dev | DB + Mailpit từ docker compose; ghi đè cá nhân bằng `backend/application-local.yml` (không commit) |
| `test` | IT (`mvn verify`) | Testcontainers `postgres:18`, GreenMail, tắt 2 batch |
| `prod` | Môi trường đích | Bắt buộc biến môi trường `DB_*`, `JWT_SECRET` (≥ 32 byte), `MAIL_*`, `APP_PUBLIC_URL` (https). Sai thì BE không khởi động |

## Build, test, lint

| Việc | Backend (`backend/`) | Frontend (`frontend/`) |
|---|---|---|
| Unit test | `./mvnw test` | `npm run test:unit` |
| UT + IT + coverage | `./mvnw verify` (cần Docker) | `npm run test:coverage` |
| Kiểm tra format/lint | `./mvnw spotless:check` | `npm run lint:check && npm run format:check` |
| Tự sửa format | `./mvnw spotless:apply` | `npm run lint && npm run format` |
| Build | `./mvnw package` | `npm run build` |

CI (GitHub Actions) chạy các lệnh trên cho mọi Pull Request.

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
