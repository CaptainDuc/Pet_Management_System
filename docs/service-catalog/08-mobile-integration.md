# Adaptive V2 trong ứng dụng Expo

## Luồng khách hàng

Từ **Tổng quan → Đặt lịch cho bé**, chọn hồ sơ và tìm theo tên hoặc mô tả, có thể gõ không dấu. Danh mục lấy hết các trang `/services` đang hoạt động. Lọc Tất cả, Dịch vụ lẻ hoặc Combo. `includedServiceIds` dùng để hiện thành phần thực hiện, `coveredServiceIds` xác định phần đã có. `conflictingServiceIds` cùng các hàm chọn dịch vụ dùng chung với Web giúp chặn thao tác trùng. Khách thấy mục bị thay thế và có thể bỏ lựa chọn kể cả khi bộ lọc đang ẩn mục đó.

Báo giá `POST /api/v1/bookings/quote` nhận `petId`, `serviceIds` và `promotionCode` tùy chọn. Người gọi cần quyền tạo Booking và sở hữu pet đang hoạt động. Backend dùng giá từng mục đã chọn, tính một lần cho mỗi gói, kiểm tra mã và tính quyền lợi thành viên mà không ghi dữ liệu. Kết quả gồm `subtotal`, `total`, `durationMinutes`, `memberPercent`. Expo đối chiếu lại ngay trước khi gửi Booking, yêu cầu chọn lại nếu giá hoặc thời gian thay đổi. Báo giá không giữ chỗ. Quyết định cuối ở Booking, không thay đổi Payment.

## Trợ lý

- Expo Router, React Native, Zustand, Axios và SecureStore giữ nguyên. Màn hình nằm trong cây điều hướng gắn với ID khách. Không lưu thẻ, phản hồi hoặc hồ sơ EMA xuống máy.
- Thẻ theo đúng thứ tự `choices`. Backend đưa thành phần gói vào `detail` từ catalog tại lượt gợi ý. Expo dùng `modelVersion`, `rank` và cặp ID để kiểm tra metadata, chỉ hiện `personalizationReason` do Backend cung cấp. PLAN cũ hoàn toàn thiếu metadata vẫn dùng được. Thẻ thiếu một phần cần tải lại. Mixed vẫn tách giỏ hàng. PRODUCT không gửi tracking dịch vụ.
- Tự động, Giá tốt nhất, Nhanh nhất và Dịch vụ quen thuộc gửi đúng lời nhắn Web trong lượt `MESSAGE` khi có thể tinh chỉnh. Không có trường priority riêng trên Chat.
- `ScrollView` đo vị trí thẻ. Chỉ gửi `DISPLAYED` tới `/ai/recommendations/{id}/events` khi màn hình có focus và ứng dụng ở tiền cảnh. Trong 350 ms liên tục, khách phải thấy ít nhất nửa thẻ. Với thẻ cao hơn vùng cuộn, ngưỡng là nửa chiều cao vùng cuộn. Khóa là cặp recommendationId và optionId. Sau lỗi tạm, thử lại tối đa hai lần lúc còn thấy. Dừng khi 4xx, rời màn hình hoặc chuyển nền. Dọn timer, listener và hủy yêu cầu khi tháo màn hình.
- Chọn PLAN gửi conversationId, revision, requestId, choiceId, message và cặp ID nếu có. Gửi lại dùng nguyên payload. Chat tự ghi SELECTED. Khi có 409 do thay đổi, GET lại hội thoại. Phiên hết hạn cần mở lượt mới.
- Câu hỏi tự nguyện dùng `feedbackPrompt`, `pendingFeedback`, `feedbackEligible` và `feedbackDeadline` từ START hoặc GET, tối đa 5. Chọn một hoặc nhiều lý do, thu gọn, bỏ qua hoặc tiếp tục đặt lịch. Chỉ nút gửi mới POST `{optionId,reasons}` đến `/ai/recommendations/{id}/feedback`. Gửi mới 201, trùng 200. Có thể sửa lý do khi 400, mất quyền 401/403 xử lý qua client và xóa hàng đợi khi cần. Đóng mục không còn hợp lệ 404/409/410/422. Lỗi 503 hoặc mất mạng giữ lựa chọn để thử lại. Bỏ qua chỉ có hiệu lực trong bộ nhớ của màn hình.
- Thông tin học gắn với cặp khách và thú cưng trong PostgreSQL. Không gửi trọng số lên UI. [Điều kiện theo bé](10-pet-eligibility.md) và [hướng dẫn chạy](09-local-experience.md).

## Tái lập bằng dữ liệu giả

Tại gốc dự án, cần JDK 21, Testcontainers, Python trong `.venv`, thư viện Web và Mobile, Playwright Core và Chromium tương ứng. Đặt `PLAYWRIGHT_CORE` nếu thư viện nằm ngoài Web. Không đặt biến test live. Lệnh sau xuất riêng gói kiểm thử với địa chỉ loopback dành cho fixture.

```powershell
node --test mobile/tests/recommendation.test.mjs
node scripts/check-remember-login.mjs
$env:EXPO_PUBLIC_API_URL = 'http://127.0.0.1:18430/api/v1'
Push-Location mobile
node node_modules/expo/bin/cli export --platform all --no-bytecode --output-dir ../logs/catalog-4.3/export --max-workers 2
Pop-Location
Remove-Item Env:EXPO_PUBLIC_API_URL
Push-Location services/backend
.\mvnw.cmd -B "-Dtest=CrossPlatformIT" test
Pop-Location
```

`CrossPlatformIT` tạo database, RabbitMQ và Spring Boot tạm, chạy FastAPI thật tại loopback, tắt Agent. Chromium chạy Web và Expo Web với hai phiên đăng nhập và chặn gửi ra ngoài. Hai tệp `target/cross43.json` và `target/android-cross43.json` chỉ ghi số liệu và ID dịch vụ seed.

Trên Windows, hai bài Expo Go kiểm tra đặt lịch và học hai chiều với Web. Chúng chỉ chạy khi đặt `$env:PETCARE_EMULATOR = 'emulator-5572'` trước lệnh Maven, có AVD thử dùng một lần `PetCare43` trong thư mục `petcare43-avd`, màn hình 720 × 1600 và Expo Go SDK 58. Các bài này khởi tạo lại dữ liệu Expo Go trong AVD tạm và dùng cổng 18430 qua ADB, không dùng trên thiết bị cá nhân. Không tính lại các bước bên trong một bài tích hợp như test độc lập.
