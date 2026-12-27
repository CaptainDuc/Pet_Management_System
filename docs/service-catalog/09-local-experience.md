# Trải nghiệm PetCare trên máy phát triển

## Khởi động

Mở Docker Desktop và chờ Linux engine sẵn sàng. Chạy PowerShell tại thư mục có `docker-compose.yml`. Giữ tệp cấu hình local trên máy.

```powershell
docker context show
docker compose config -q
$env:AI_RECOMMENDATION_V2_ENABLED = 'true'
docker compose up -d --wait
docker compose ps
```

Compose khởi động PostgreSQL, Spring Boot, Gateway và các dịch vụ AI. Nếu vừa đổi mã, dùng `docker compose up -d --build --wait ai-recommendation ai-agent backend web`. Backend cổng 8080, Gateway cổng 8000, Web tại [localhost:3000](http://localhost:3000/). Agent giữ cấu hình local. Nếu cần demo thuần luật, đặt `$env:AI_AGENT_ENABLED = 'false'` trong PowerShell rồi chạy `docker compose up -d --no-deps --wait backend`. Khôi phục bằng cách bỏ biến trong cửa sổ này và chạy lại lệnh Backend.

Máy này đã nạp catalog. Không cần seed lại. Có thể kiểm tra bằng [API công khai](http://localhost:8000/api/v1/services?size=50). Với bản development khác, xem `docs/service-catalog/07-local-setup.md` trong repository.

## Expo Go

Dùng Node và phiên bản Expo Go hỗ trợ SDK 58. Nếu thiếu thư viện, chạy `npm.cmd --prefix mobile ci`.

Trên máy đã kiểm thử, có thể mở lại AVD tạm nếu thư mục dưới đây còn tồn tại. Chỉ dùng tài khoản thử vì bộ kiểm thử tích hợp sẽ xóa phiên Expo Go trên AVD này. Trong một cửa sổ PowerShell riêng, chạy

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:ANDROID_AVD_HOME = "$env:TEMP\petcare43-avd"
& "$env:ANDROID_HOME\emulator\emulator.exe" -avd PetCare43 -gpu swiftshader -no-snapshot -port 5572
```

Với Android Emulator đã khởi động, chạy từ gốc dự án trong cửa sổ PowerShell thứ hai

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:EXPO_PUBLIC_API_URL = 'http://10.0.2.2:8000/api/v1'
npm.cmd --prefix mobile run android
```

Với điện thoại, kết nối cùng Wi-Fi, chạy `ipconfig` để xem IPv4 của máy tính. Thay địa chỉ ví dụ bên dưới, cho phép Metro và Gateway trên mạng riêng tin cậy, mở Expo Go và quét QR. Đổi địa chỉ API cần khởi động lại Metro. Thử mở `http://192.168.1.20:8000/api/v1/services` bằng trình duyệt điện thoại nếu chưa kết nối được. Không dùng localhost của điện thoại làm địa chỉ máy tính.

```powershell
$env:EXPO_PUBLIC_API_URL = 'http://192.168.1.20:8000/api/v1'
npm.cmd --prefix mobile start -- --lan
```

## Kiểm tra dịch vụ và lịch

- Web khách mở [Dịch vụ](http://localhost:3000/dashboard?tab=services). Expo mở **Tổng quan → Đặt lịch cho bé**. Chọn bé, lọc Combo, tìm `Fresh Care`. Kiểm tra **Combo tắm, tai và móng**, 240.000 đ, 60 phút và ba thành phần. Xóa từ khóa, chuyển sang Dịch vụ lẻ và thử chọn Tắm khử mùi để thấy cảnh báo.
- Bấm **Chọn ngày và giờ**, xem giờ và nhân viên phù hợp. Dừng trước nút xác nhận nếu chỉ xem thử. Giá và thời lượng Fresh Care dùng để thử, chưa xác nhận vận hành.
- ADMIN hoặc OWNER mở **Nhân sự → Đội ngũ nhân viên → Dịch vụ phụ trách**. Với nhân viên cần gán kỹ năng, đánh dấu tên gói để cấp quyền theo ID combo. Mỗi lần đánh dấu hoặc bỏ dấu có hiệu lực ngay. Nhân viên chăm sóc có vai trò kỹ thuật `VETERINARIAN` đã nhận mọi dịch vụ trong ca. Xem **Ca làm việc** cùng trang, trạng thái tài khoản và thời gian liên tục đủ dài trong 08:00–11:30 hoặc 13:00–16:30. Không cần sửa nhân sự để xem kết quả đợt này.

## Học qua hai nền tảng

Dùng một tài khoản CUSTOMER thử nghiệm và một bé Mimi chưa có lịch sử hoặc phản hồi. Mở [Trợ lý Web](http://localhost:3000/dashboard?tab=ai-chat), tạo hội thoại mới. Nếu chỉ có một bé thì Chat tự chọn. Nếu có nhiều bé, chọn Mimi khi được hỏi. Gửi đúng câu sau

> Gợi ý tắm vệ sinh, vệ sinh tai và cắt và mài móng, ngân sách 400000 đồng, tối đa 120 phút

1. Chọn Fresh Care ở hạng 2. Chỉ chọn **Thời gian thực hiện ngắn** và **Gửi phản hồi**. Kiểm tra revision 1 bằng SQL.
2. Đăng nhập Expo cùng tài khoản, vào **Trợ lý PetCare**, chọn cùng bé và gửi lại câu trên, không kèm ưu tiên. Dữ liệu thử chuẩn đưa Fresh Care lên đầu. Chọn gói và gửi **Giá phù hợp**.
3. Trở lại Web và gửi lại câu trên. Kiểm tra yêu cầu dùng revision 2. Kết quả chuẩn vẫn là Fresh Care đứng đầu. Thử **Gợi ý lại** với ưu tiên khác và kiểm tra số lần học không tăng. Với hồ sơ đã học, lịch sử, giá hoặc thời lượng khác, thứ tự có thể khác.
4. Muốn thử khôi phục, chọn một PLAN đủ điều kiện và để nguyên câu hỏi, mở lại Chat cùng tài khoản. Hạn phản hồi do máy chủ trả. Chọn **Bỏ qua** chỉ ẩn trên phiên đang mở.

## SQL chỉ đọc

Chạy `docker compose exec backend-postgres psql -X -U petcare -d petcare`. Các truy vấn sau dùng database local. Đối chiếu theo UUID của dữ liệu thử. Không chia sẻ kết quả có thông tin tài khoản. Dùng `\q` để thoát.

```sql
BEGIN READ ONLY;
SELECT id,name,base_price,duration_minutes,is_active,requires_veterinarian
FROM services ORDER BY id;

SELECT s.name AS combo, p.name AS component
FROM service_components c JOIN services s ON s.id=c.combo_service_id
JOIN services p ON p.id=c.component_service_id ORDER BY s.id,p.id;

SELECT id,pet_id,source,model_version,ranking_mode,priority,profile_revision,
       candidate_count,min_price,min_duration,generated_at
FROM recommendation_requests ORDER BY generated_at DESC LIMIT 20;

SELECT o.recommendation_id,o.id AS option_id,o.generated_rank,o.offered_rank,
       o.service_ids,o.total_price,o.duration_minutes,o.score,o.displayed_at,o.selected_at
FROM recommendation_options o JOIN recommendation_requests r ON r.id=o.recommendation_id
ORDER BY r.generated_at DESC,o.generated_rank LIMIT 30;

SELECT recommendation_id,option_id,pet_id,reasons,alpha,profile_revision,
       after_price,after_duration,after_history,created_at
FROM recommendation_feedback ORDER BY created_at DESC LIMIT 20;

SELECT pet_id,feedback_count,feedback_count AS profile_revision,
       w_price,w_duration,w_history,updated_at
FROM recommendation_preferences ORDER BY updated_at DESC LIMIT 20;
COMMIT;
```

V47 dùng `feedback_count` làm revision hiện tại. Bảng feedback lưu revision sau mỗi lần cập nhật. Bảng request lưu revision dùng khi xếp hạng.

## Đọc kết quả lịch trống

[Truy vấn giờ trống](availability.sql) dùng giờ Việt Nam cho 14 ngày kể từ hôm nay. [CSV](service-availability.csv) bổ sung trạng thái hiển thị, dịch vụ được bao phủ và xung đột từ API tại lúc đo. Mỗi giờ bắt đầu tính riêng cho từng nhân viên. Các khoảng có thể chồng nhau. Khi chọn bé, Booking còn kiểm tra lịch riêng của bé.

| Trạng thái | Ý nghĩa khi kiểm tra từng mục |
|---|---|
| INACTIVE | Mục đã tắt. |
| CONFIGURATION_ERROR | Giá âm hoặc thời lượng không dương. Cần kiểm tra riêng thành phần và coverage với API. |
| NO_QUALIFIED_STAFF | Không có nhân viên đang hoạt động có quyền nhận dịch vụ. |
| NO_SCHEDULE | Đã có người đủ quyền nhưng chưa có ca mở trong khoảng kiểm tra. |
| NO_AVAILABLE_SLOT | Có ca nhưng không còn dãy giờ trống liên tục đủ dài trên cùng tài nguyên trong giờ làm việc. |
| AVAILABLE | Còn ít nhất một giờ bắt đầu hợp lệ khi chưa chọn bé. |
