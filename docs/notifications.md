# Thông báo và nhắc lịch hẹn

Khách hàng mở biểu tượng chuông trên web hoặc Android để xem cập nhật lịch hẹn.
Thông báo có trạng thái **Chưa đọc / Đã đọc**, số chưa đọc, thao tác đọc tất cả,
làm mới và tải thêm thông báo cũ. Bấm thông báo lịch hẹn sẽ đánh dấu đã đọc và
mở đúng lịch với dữ liệu mới nhất từ backend, kể cả lịch đã chuyển vào lịch sử.
Thông báo ưu đãi không có lịch liên quan chỉ được đánh dấu đã đọc.

## Các sự kiện

Hệ thống dùng luồng outbox → RabbitMQ → notification-service đã có. Các sự kiện
tạo lịch, xác nhận, phân công người phụ trách, đổi lịch, hủy lịch, bắt đầu,
hoàn thành, khách không đến, thanh toán và trao đổi với cơ sở tạo thông báo
trong ứng dụng. Thông báo đổi lịch hiển thị thời gian và tên người phụ trách
thực tế nếu đã được phân công. Trạng thái thanh toán không bị thay đổi bởi
thao tác mở hoặc đọc thông báo.

## Mốc nhắc

- **24 giờ:** lịch đã xác nhận và còn hơn một giờ, tối đa 24 giờ trước lúc bắt đầu.
  Có thông báo trong ứng dụng và giữ kênh email SMTP đã có.
- **1 giờ:** lịch đã xác nhận, còn tối đa một giờ và chưa bắt đầu. Chỉ nhắc trong
  ứng dụng. Mốc này thay cho 30 phút; bản ghi 30 phút cũ được giữ để lưu vết.
- Không nhắc lịch đang chờ xác nhận, đã tiếp đón, đã bắt đầu, hoàn thành, hủy,
  khách không đến hoặc đã quá giờ. Lịch tạo/xác nhận trong vòng một giờ chỉ
  nhận mốc một giờ, không nhận thêm nhắc 24 giờ.

Backend quét mỗi 60 giây. Mốc nhắc là cửa sổ thời gian, không cam kết gửi đúng
từng giây: nếu ứng dụng máy chủ vừa khởi động lại, chỉ nhắc khi lịch vẫn còn
trong cửa sổ phù hợp. Chuông làm mới số chưa đọc mỗi 30 giây và khi quay lại
ứng dụng; danh sách mobile và cửa sổ thông báo đang mở trên web có làm mới nền.

## Đổi/hủy lịch và chống gửi lặp

V31 bổ sung `bookings.reminder_revision` và đưa mã này vào khóa chống trùng
`booking_reminder_dispatches`. Mỗi lần đổi lịch có mã mới, kể cả đổi rồi quay
về đúng giờ cũ. Mỗi mốc chỉ được đưa vào outbox một lần trong cùng lần đặt đó.
Inbox notification-service chặn sự kiện RabbitMQ gửi lặp.

Notification-service kiểm tra trạng thái, chủ lịch, giờ bắt đầu và mã lần đặt
với API nội bộ được bảo vệ bằng khóa trước khi tạo nhắc. Trước khi gửi email
cũng kiểm tra lại. Nhắc cũ bị loại bỏ; email còn chờ bị ngừng gửi. Thông báo
nhắc không còn hiệu lực bị ẩn khỏi danh sách và bộ đếm chưa đọc. Khi sự kiện
đổi lịch đến chậm, nhắc thuộc lần đặt mới vẫn được giữ.

Nếu backend tạm không truy cập được, xử lý sự kiện được hoàn tác để có thể thử
lại. Email chờ kiểm tra lại, không tự gửi khi chưa xác minh. Việc khóa bản ghi
email và thông báo dùng cùng thứ tự để tránh xung đột giữa gửi và hủy nhắc.
Email đã gửi không thể thu hồi.

API snapshot nội bộ: `GET /api/v1/internal/bookings/{id}/reminder-state`,
yêu cầu `X-Internal-Key`. API lịch hẹn và thông báo cho khách vẫn kiểm tra
quyền sở hữu; liên kết thông báo không mở quyền xem lịch của người khác.

## Phạm vi kênh

Đã triển khai thông báo trong ứng dụng web/Android và giữ email nhắc 24 giờ
qua SMTP khi cấu hình mail hoạt động. Chưa có push hệ điều hành khi đóng app
hoặc SMS. Backend/Docker cần hoạt động để tạo nhắc; bộ nhắc không chạy trên
điện thoại. Không thêm dịch vụ gửi tin trả phí.

## Xác minh 04/12/2026

- **44 kiểm thử liên quan qua:** backend 29 (`BookingReminderPolicyTest` 1,
  `BookingReminderIntegrationTest` 2, `AppointmentLifecycleTest` 4,
  `VisitQueueTest` 3, `BookingDurationTest` 16, `StaffAssignmentTest` 3);
  notification-service 15 (`AuthEmailControllerTest` 4,
  `NotificationFlowTest` 5, `NotificationServiceReminderTest` 4,
  `BookingReminderClientTest` 2). PostgreSQL/RabbitMQ kiểm thử riêng; SMTP dùng mock.
- Kiểm tra HTTP thật cho client snapshot nội bộ, bảo vệ khóa, phản hồi 404 và
  lỗi backend. Kiểm tra hoàn tác inbox để thử lại, chặn email lỗi thời, giữ nhắc
  đúng khi sự kiện đến chậm, đọc từng thông báo/đọc tất cả và quyền sở hữu.
- Docker thật: gửi lặp sự kiện thông báo kiểm thử qua RabbitMQ vẫn chỉ tạo
  một thông báo. Sự kiện nhắc cố tình lỗi thời được kiểm tra với backend thật
  rồi loại bỏ. Thông báo thử không tạo email hoặc sửa lịch hẹn.
- Edge: bấm thông báo thật, mở đúng lịch, lưu trạng thái đã đọc, mở liên kết trực
  tiếp và chặn lịch khác chủ. Xem ở 1440/768/390 px; kiểm tra Escape và trả focus.
  Các trường hợp lỗi tải, phân trang và đọc tất cả dùng phản hồi riêng trong
  trình duyệt, không sửa trạng thái thông báo có sẵn.
- Android Pixel 10 Pro XL emulator: thông báo thật mở đúng mã lịch; quay lại
  lịch sử bằng Back; trạng thái đã đọc lưu ở server. Đọc tất cả được thử khi
  chỉ thông báo QA còn chưa đọc. Đã xem với cỡ chữ hệ thống 1.3 và chế độ tối
  hệ thống, giữ thiết kế app sáng; khôi phục cài đặt sau kiểm tra. Tài khoản
  trên điện thoại được giữ nguyên. Chưa thử trên máy vật lý/iPhone.
- `node scripts/check-mobile-appointments.mjs` vẫn qua; JSX mobile biên dịch
  được và web build thành công. Quét Impeccable không có phát hiện ở phần sửa.

Ảnh và kết quả: `.impeccable/review/notifications-web-*`,
`android-check-notifications-*`, `notification-web-results.json` và
`notification-native-results.json`.
