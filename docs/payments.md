# Thanh toán, hóa đơn và đối soát

Booking là nguồn trạng thái thanh toán chính. Giá đã chốt trên lịch hẹn gồm
ưu đãi thành viên/mã giảm giá; VietQR và hóa đơn không giảm giá lần thứ hai.

## Luồng thu tiền

- Trước khi nhận tiền mặt, thu ngân kiểm tra lịch qua `POST /bookings/{id}/check-cash`.
  Khi xác nhận bằng `POST /bookings/{id}/mark-paid`, backend kiểm tra lại dưới khóa
  lịch hẹn, kể cả khi chưa nhận sự kiện RabbitMQ. Nếu khách đã chuyển khoản
  hoặc có mã QR còn hiệu lực, hệ thống trả 409. Nếu không liên lạc được với
  dịch vụ thanh toán, hệ thống trả 503. Thu ngân cần dừng thu tiền và kiểm tra
  lại. Gửi lại xác nhận tiền mặt đã thành công không tạo biên nhận thứ hai.
- Mã QR lịch hẹn và hóa đơn chưa nhận tiền có hiệu lực 15 phút kể từ lúc tạo.
  Hết hạn, khách có thể tạo mã mới hoặc chọn tiền mặt sau khi thu ngân kiểm tra.
  Mã đã nhận một phần không tự hết hạn. Chuyển khoản đến muộn theo mã cũ
  vẫn được lưu để đối soát. Luôn kiểm tra tài khoản ngân hàng nếu khách báo đã chuyển.
- VietQR: chuyển thiếu giữ trạng thái `PARTIALLY_PAID`; QR tiếp theo chỉ chứa
  số còn thiếu. Chỉ trả đủ mới chuyển booking sang `PAID` và xác nhận lịch chờ.
- Callback được ghi cùng giao dịch với outbox tại payment-service. Event
  `payment.received` mang tổng tiền đã nhận theo mã đơn, kể cả chuyển thiếu,
  chuyển dư hoặc chuyển thêm sau khi đơn đã trả đủ. Core lưu giá trị lớn nhất
  nên callback lặp hoặc đến sai thứ tự không cộng tiền lần nữa.
- `payment.completed` vẫn được hỗ trợ. Event thiếu mã đơn/số tiền hợp lệ bị
  từ chối; số tiền kỳ vọng khác giá lịch không được đánh dấu trả đủ.
- QR cũ bị ẩn khi booking đã thu tiền mặt, đóng, đã hoàn hoặc cần đối soát.
  `CONFIRMING` nghĩa là ngân hàng đã ghi nhận nhưng Core chưa xác nhận lịch;
  giao diện ẩn QR và tiếp tục kiểm tra, không thông báo thành công sớm.

## Hủy lịch và hoàn tiền

Hủy lịch vẫn tuân theo quyền và thời hạn của luồng lịch hẹn. Khi hủy lịch đã
nhận tiền, Core tạo khoản chờ đối soát; không tự chuyển tiền hoặc tự đổi thành
`REFUNDED`. Tiền đến sau khi hủy, chuyển dư hoặc chuyển trùng sau thu tiền mặt
cũng được lưu, không bị bỏ qua và không thay thế khoản thu ban đầu.

Lễ tân mở **Hóa đơn → Đối soát & hoàn tiền**; chủ cơ sở có mục **Đối soát &
hoàn tiền** riêng. Sau khi kiểm tra và hoàn khoản tiền bên ngoài ứng dụng,
nhân viên chọn **Ghi nhận đã hoàn**, nhập mã giao dịch/biên nhận và ghi chú.
Server kiểm tra lại số tiền dưới khóa booking; số đã thay đổi hoặc xác nhận
lặp trả 409. Bảng `booking_payment_refunds` lưu người xác nhận, số tiền,
tham chiếu và thời gian. Hoàn phần chuyển dư không đổi khoản thanh toán hợp
lệ thành `REFUNDED`; hoàn hết khoản đã thu của lịch hủy mới đổi trạng thái đó.

Khách xem được tổng dịch vụ, ưu đãi, tổng tiền, tiền thực nhận sau hoàn,
đã hoàn, còn thiếu và thông báo chờ đối soát trên web/mobile. Không thu thêm
qua giao diện khi còn khoản chờ xử lý. Trạng thái khách không đến không tự
động hứa hoàn khoản đã thu; giao dịch mới đến cho lịch đã đóng phải đối soát.

## API và dữ liệu

- `GET /bookings/{id}` và hóa đơn có trường `payment` gồm `paidAmount`
  (tiền thực nhận sau hoàn, bao gồm khoản chưa phân bổ), `refundedAmount`,
  `remainingAmount`, `reviewRequired`, `receipts`.
- `GET /bookings/payment-reviews`: danh sách tối đa 200 khoản chờ lâu nhất,
  chỉ STAFF/OWNER/ADMIN có quyền `booking:update`.
- `POST /bookings/{id}/record-refund`: `reference`, `expectedAmount`,
  `refundReference`, `note`; cùng quyền tài chính như trên. Đây là lưu xác
  nhận hoàn ngoài hệ thống, không phải API thực hiện chuyển tiền.
- `GET /invoices/by-booking/{id}`: mở đúng hóa đơn từ lịch, giữ kiểm tra chủ
  sở hữu. Khi chưa phát hành, giao diện hướng dẫn xem lại sau khi hoàn tất.
- Migration `V32` bổ sung sổ nhận tiền và biên nhận hoàn, mở rộng trạng thái
  booking `PARTIALLY_PAID`, giữ nguyên dữ liệu thu tiền trước đó.

## Kiểm tra

Xem [kịch bản kiểm thử](kiem-thu.md) và [cách nâng cấp dữ liệu thanh toán](flyway-baseline-payment-service.md).
