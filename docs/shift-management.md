# Quản lý ca làm

Vào **Nhân sự → Ca làm việc** bằng tài khoản chủ cơ sở có quyền `schedule:write`.
Chọn ngày, lọc nhân viên hoặc dùng **Ngày trước / Hôm nay / Ngày sau**.

- **Thêm ca làm:** chọn nhân viên đang hoạt động, giờ bắt đầu/kết thúc và độ dài
  khung giờ. Mỗi nhân viên có tối đa một ca trong ngày. Thời lượng phải chia hết
  cho độ dài khung giờ, không hỗ trợ ca qua nửa đêm. Múi giờ: Việt Nam.
- **Chỉnh giờ ca:** chỉ áp dụng cho ca chưa có lịch hẹn, chưa chấm công và không
  thuộc ngày đã qua. Các ô giờ được tạo lại trong cùng giao dịch. Ca đang ngừng
  nhận lịch vẫn giữ trạng thái đó sau khi sửa.
- **Ngừng nhận lịch:** xem lịch hẹn trong ca rồi xác nhận. Chặn yêu cầu đặt mới,
  giữ nguyên các lịch đã có. Dùng **Đổi lịch hẹn** để chuyển các lịch còn chờ
  sang ca khác có đủ kỹ năng và đủ thời lượng trống.
- **Mở lại ca:** cho phép nhận lịch mới trở lại; không tự thay đổi lịch đã đặt.

API `PUT /api/v1/schedules/{id}` nhận `startTime`, `endTime`,
`slotDurationMinutes`; yêu cầu `schedule:write`, trả `ScheduleResponse`.
Giờ không hợp lệ hoặc ca không được phép sửa trả 422; lỗi validation đầu vào
(ví dụ độ dài khung giờ bằng 0) trả 400. `DELETE /schedules/{id}` cũng chặn ca
có lịch sử lịch hẹn, đã chấm công hoặc thuộc ngày đã qua. Ca có lịch đã hủy
vẫn giữ lịch sử, không được xóa hoặc tạo lại ô giờ.

Ngừng nhận lịch không đồng nghĩa với hủy lịch khách hàng. Ca chuẩn bác sĩ
tiếp tục được bổ sung trong cửa sổ 14 ngày; ca nghỉ đã lưu không bị tạo lại.
Nhân viên chăm sóc cần được gán kỹ năng và tạo ca riêng.

Kiểm thử hồi quy: `ScheduleManagementTest`, `BookingDurationTest`,
`BookingTest`, `StaffAssignmentTest`, `StandardScheduleStartupTest`.

Xác minh 03/12/2026: 39 kiểm thử backend qua (3 trường hợp quản lý ca và
36 trường hợp hồi quy đặt lịch/phân công/khởi động lịch). Web và backend Docker
được build lại; backend healthy, web đang chạy. Trình duyệt Edge đã kiểm tra tạo ca,
chỉnh giờ, lọc nhân viên, hủy xác nhận ngừng nhận lịch, ngừng ca và mở lại ca
bằng API thật. Ca kiểm thử riêng ngày 23/12 được xóa sau kiểm tra; tổng số
lịch hẹn không đổi. Đã xem bố cục tại 1440, 768 và 390 px, không tràn ngang.
Đây là viewport mô phỏng trình duyệt, chưa phải thử trên điện thoại vật lý.

Ảnh kiểm tra: `.impeccable/review/shifts-1440.png`, `shifts-768.png`,
`shifts-390.png`, `shifts-mobile-form.png`. Quét Impeccable cho
`ShiftManager.jsx` không có phát hiện.
