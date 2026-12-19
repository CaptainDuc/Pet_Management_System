# 4.2 · Dùng catalog trên máy phát triển

## Cài đặt có chủ đích

Các lệnh dưới đây chạy trong PowerShell tại thư mục gốc của dự án đã cập nhật mã 4.2. Cần Docker Desktop, đúng dự án Compose local và cơ sở dữ liệu development PetCare đã qua Flyway V47. Tệp ZIP chỉ chứa tài liệu, công cụ và bằng chứng. Không chạy seed lên môi trường thật.

1. Kiểm tra đích. Lệnh mặc định chỉ đọc thông tin container. Kiểm tra đường dẫn, tên dịch vụ và database trước khi quyết định áp dụng.

```powershell
docker compose ps
.\scripts\apply-catalog-dev.ps1
```

2. Sau khi xác nhận đúng môi trường thử, dựng lại các dịch vụ đã thay đổi. Để thử chế độ luật mà không dùng LLM, có thể đặt hai biến dưới đây riêng trong cửa sổ PowerShell development trước lệnh Compose. Chúng chỉ phục vụ lần dựng local này. Backend trong container giữ cấu hình đó đến lần tạo lại tiếp theo.

```powershell
$env:AI_AGENT_ENABLED = 'false'
$env:AI_RECOMMENDATION_V2_ENABLED = 'true'
docker compose up -d --build --wait ai-recommendation ai-agent backend web
```

3. Chỉ khi đã đồng ý cài dữ liệu mẫu, chạy lệnh có `-Apply`. Không cần reset hay xóa volume. Kiểm tra lại [API danh mục](http://localhost:8000/api/v1/services).

```powershell
.\scripts\apply-catalog-dev.ps1 -Apply
```

Seed bổ sung tối đa 15 mục và 16 liên kết. Trên nền V47 sạch có 31 dịch vụ, 30 đang mở. Số thực tế phụ thuộc những thay đổi quản trị đã có. Chạy lại giữ nguyên giá, mô tả và thời gian đã sửa. Nếu có mục bị ẩn, sai tên, sai nhóm, trùng gói hoặc sai thành phần, toàn bộ lần chạy bị hủy. Đọc lỗi và đối chiếu với [bảng ID](06-implementation.md) trước khi xử lý thủ công. Không xóa dịch vụ có lịch sử. Có thể tắt bán trên trang quản lý.

## Trải nghiệm trên Website

- Đăng nhập [PetCare Studio](http://localhost:3000/) bằng tài khoản ADMIN hoặc OWNER có quyền quản lý dịch vụ. Chọn **Dịch vụ & bảng giá**, tìm `Fresh Care`, lọc nhóm combo, kiểm tra trạng thái, giá và ba thành phần. Thử thêm Tắm nhanh và sấy vào Fresh Care để xem cảnh báo, sau đó hủy chỉnh sửa.
- Kiểm tra **Dịch vụ phụ trách** và lịch làm. Với nhân viên cần phân quyền theo dịch vụ, chỉ gán đúng ID combo sau khi xác nhận năng lực. Cần tài khoản đang hoạt động và khoảng trống liên tục đủ thời lượng. Seed không gán kỹ năng, không tạo ca và không đảm bảo có giờ trống.
- Đăng nhập bằng tài khoản CUSTOMER thử nghiệm, tạo một thú cưng chưa đặt dịch vụ hoặc gửi phản hồi. Mở [Dịch vụ](http://localhost:3000/dashboard?tab=services), chuyển sang combo, chọn gói tắm, tai và móng. Chọn thêm Tắm khử mùi để kiểm tra cảnh báo trùng.
- Mở [Trợ lý](http://localhost:3000/dashboard?tab=ai-chat) trong hội thoại mới, dùng cùng một thú cưng. Gửi nguyên câu dưới đây hai lần, lần thứ hai sau khi chọn Fresh Care ở lần đầu và gửi duy nhất lý do **Thời gian thực hiện ngắn**.

> Gợi ý tắm vệ sinh, vệ sinh tai và cắt và mài móng, ngân sách 400000 đồng, tối đa 120 phút

Với giá và thời lượng development chuẩn, Combo cơ bản đứng đầu lần một và Fresh Care đứng đầu lần hai. Chọn Fresh Care rồi nhắn “Ngày mai buổi sáng” để xem giờ. Dừng trước xác nhận nếu chỉ xem thử. Kết quả có thể đổi theo catalog, hồ sơ, lịch sử và cấu hình local. **240.000 đ và 60 phút là giả định development.**

## Chạy lại kiểm chứng độc lập

Dùng JDK 21, Docker, Python trong `.venv` có phụ thuộc của Recommendation và Agent, Node cùng các gói của `web`, Playwright Core và đúng Chromium tương ứng. Đặt `PLAYWRIGHT_CORE` trỏ đến thư mục gói nếu cài ngoài web. Test tự tạo PostgreSQL, RabbitMQ, tài khoản, kỹ năng và lịch tạm. Chạy lớp IT riêng vì bộ integration cũ dùng chung catalog trong mỗi JVM.

```powershell
Push-Location services/backend
.\mvnw.cmd -B test
.\mvnw.cmd -B "-Dtest=CatalogExpansionIT,CatalogLanguageTest" test
Pop-Location
.\.venv\Scripts\python.exe -B scripts/compare-catalog42.py
Push-Location web
node --test
node --test tests/recommendation.browser.mjs
npm.cmd run build
Pop-Location
```

Chạy `python -B -m unittest discover -s tests` với cùng môi trường Python trong từng thư mục `ai/recommendation`, `ai/agent` và `ai/rag` với phụ thuộc tương ứng. Script so sánh cần giữ nguyên thư mục `docs/service-catalog/experiment`, CSV 4.1 và kết quả Maven ở `services/backend/target`. Ảnh Chromium được lưu dưới `logs/screenshots-4.2`. Không dùng khóa nhà cung cấp LLM khi chạy kiểm chứng.
