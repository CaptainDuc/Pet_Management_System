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
