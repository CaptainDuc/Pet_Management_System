# Vòng đời lịch hẹn dịch vụ

Trạng thái lịch hẹn và thanh toán được theo dõi riêng. Luồng thông thường:
**Chờ xác nhận → Đã xác nhận → Đang thực hiện → Đã hoàn thành**.
**Đã hủy** và **Khách không đến** là hai kết quả riêng, không đồng nghĩa với
hoàn thành hoặc được hoàn tiền.

## Khách hàng trên web và mobile

- **Sắp tới:** lịch chờ/đã xác nhận, chưa đến giờ bắt đầu.
- **Đang diễn ra:** còn trong khoảng giờ đã đặt và chưa ở trạng thái kết thúc.
- **Lịch sử:** lịch hoàn thành, đã hủy, khách không đến hoặc đã qua giờ kết thúc.
  Việc chuyển mục theo thời gian không sửa trạng thái nghiệp vụ. Ví dụ lịch
  chưa được nhân viên chốt sẽ hiện “Đã qua giờ hẹn” trong lịch sử. Mở chi tiết để xem trạng thái ghi nhận cuối cùng.
- Mỗi mục hiển thị lịch mới tạo trước. Riêng ô “Buổi hẹn sắp tới” trên trang
  tổng quan tiếp tục chọn buổi gần nhất theo giờ hẹn.
- Khoảng giờ của cả lịch lấy thời gian bắt đầu sớm nhất và kết thúc muộn nhất
  trong tất cả dịch vụ. Chi tiết hiển thị từng dịch vụ, giờ kết thúc, người
  phụ trách thực tế và người khách mong muốn ở hai dòng riêng.
- Đổi từng dịch vụ hoặc hủy cả lịch trước giờ hẹn ít nhất 30 phút. Khi đã được
  tiếp đón, khách liên hệ lễ tân. Hủy cả lịch xét giờ bắt đầu sớm nhất; đổi từng
  dịch vụ xét giờ của chính dịch vụ đó. Mobile hỗ trợ chọn từng dịch vụ, không
  chỉ dịch vụ đầu tiên, với bộ chọn 14 ngày.
- Web và mobile làm mới danh sách/trạng thái khi đang theo dõi lịch; mobile
  giữ dữ liệu đang xem trong lần làm mới nền và tải lại khi quay lại ứng dụng.

## Nhân viên chăm sóc và lễ tân

Vào **Lịch được giao** trên web bằng tài khoản STAFF để theo dõi các dịch vụ
được phân công. Lễ tân xác nhận khách đã đến, sau đó đúng nhân viên phụ trách
mới được **Bắt đầu dịch vụ** khi đến giờ và **Hoàn tất dịch vụ**. Luồng này
không mở biểu mẫu kết luận y tế. Có thể xem chi tiết giờ và thanh toán.
Các API bắt đầu/hoàn tất thông thường của STAFF cũng kiểm tra phân công và
tiếp đón, giống API hàng đợi. Quyền xử lý quản trị OWNER/ADMIN đã có được giữ.

Vào **Tiếp đón → Khách không đến** để xác nhận lịch đã xác nhận, đã đến giờ
nhưng chưa tiếp đón dịch vụ nào. Cần xác nhận trong hộp thoại trước khi cập nhật.
Backend chặn đánh dấu quá sớm, lặp lại hoặc sau khi đã tiếp đón.

Hủy lịch và đánh dấu khách không đến đều trả lại toàn bộ các ô giờ đã giữ,
kể cả dịch vụ kéo dài nhiều ô. Ưu đãi còn ở trạng thái giữ chỗ được giải phóng;
thông tin thanh toán đã ghi nhận được giữ nguyên, không tự động hoàn tiền.
Không tạo thanh toán mới cho lịch đã hủy hoặc khách không đến; API thu tại
quầy và API nội bộ cấp dữ liệu tạo VietQR cùng kiểm tra điều kiện này.

## Xác minh 03/12/2026

- **55 kiểm thử backend qua**, không có lỗi hoặc trường hợp bỏ qua:
  `AppointmentLifecycleTest` 4, `VisitQueueTest` 3, `BookingDurationTest` 16,
  `BookingTest` 16, `StaffAssignmentTest` 3, `ScheduleManagementTest` 3,
  `StandardScheduleStartupTest` 1, `BookingCancellationPolicyTest` 1,
  `BookingNoShowPolicyTest` 1, `InvoiceTest` 7.
- `node scripts/check-mobile-appointments.mjs` kiểm tra chính sách 30 phút,
  lịch nhiều dịch vụ, ranh giới giờ, giữ trạng thái đã ghi nhận và kết quả
  phân nhóm/sắp xếp giống nhau giữa web và mobile.
- Edge: mở trang thật với dữ liệu API chỉ đọc. Các trường hợp hiếm dùng
  phản hồi kiểm thử chặn riêng trong trình duyệt: đổi dịch vụ thứ hai, giữ
  thanh toán, lịch hết giờ, lịch khách không đến, nhân viên bắt đầu/hoàn tất,
  hủy và xác nhận hộp thoại khách không đến. Không ghi lịch vào database đang dùng.
  Kiểm tra bố cục 1440/768/390 px, không tràn ngang hoặc lỗi JavaScript.
- Android Pixel 10 Pro XL emulator: xem ba mục, mở lịch sử và chi tiết bằng
  dữ liệu thật; xem giờ kết thúc, người phụ trách, trạng thái và thanh toán.
  Đã kiểm tra với cỡ chữ hệ thống 1.3 và chế độ tối hệ thống, giữ giao diện
  sáng theo thiết kế rồi khôi phục cỡ chữ 1.0/chế độ sáng. Chưa thử trên máy thật;
  thao tác đổi nhiều dịch vụ trên native chưa được thử với lịch thật trên thiết bị.
- Các bài kiểm thử HTTP tạo/hủy/đổi trạng thái chạy trên PostgreSQL/RabbitMQ
  Testcontainers riêng. Quét thiết kế chỉ có một nhắc nhở font 11px đã có
  sẵn ở phần khách hàng của `StaffDashboard`, ngoài các dòng sửa trong bước này.

Ảnh và kết quả nằm trong `.impeccable/review/lifecycle-web-*`,
`lifecycle-web-results.json` và `android-check-lifecycle-*`.
