## Mô tả
<!-- Làm gì, vì sao. Link task trong Schedule (ví dụ 5.3) / FR / BR liên quan -->

## Loại thay đổi
- [ ] feat  - [ ] fix  - [ ] refactor  - [ ] test  - [ ] docs  - [ ] chore/build/ci

## Checklist
- [ ] Đã chạy `.\mvnw.cmd verify` (BE) và `npm run lint:check; npm run format:check; npm run test:unit` (FE)
- [ ] Có test cho logic mới / lỗi đã sửa
- [ ] Không commit `.env`, `application-local.yml`, file dump `*.sql`/`*.db`, dữ liệu test lớn
- [ ] Đổi schema bằng migration mới `V{n}__...sql` (không sửa file đã chạy)
- [ ] Cập nhật tài liệu (`docs/`, README) nếu thay đổi API/cấu hình

## Cách kiểm tra
<!-- Các bước để reviewer tự chạy lại -->
