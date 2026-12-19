# docs/

| Thư mục / file | Nội dung |
|---|---|
| `02-design.md`, `images/` | Thiết kế hệ thống 2.1 – 2.11 (review 15/12/2026, cập nhật 19/12/2026). Ảnh nằm trong `images/`, mã nguồn sơ đồ (`.mmd`, `.html`) trong các thư mục `src/` |
| `api/openapi.yaml`, `api/api-docs.html` | Đặc tả API (OpenAPI 3.1, 14 endpoint) |
| `db/ops/check_capacity.sql` | Câu đối soát sức chứa (chỉ đọc, kết quả rỗng = khớp) |
| `templates/samples/` | File Excel mẫu (import đúng/lỗi, nhãn, report) dùng khi test |
| `test/` | Test case từ thiết kế, smoke SQL |

Nguồn duy nhất (single source of truth) của file chạy thật nằm trong backend, không sao chép ra đây:

- Migration Flyway: `backend/src/main/resources/db/migration/`
- Template Excel: `backend/src/main/resources/templates/excel/`
- Template mail: `backend/src/main/resources/templates/mail/`
