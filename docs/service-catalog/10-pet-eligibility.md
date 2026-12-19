# Điều kiện phục vụ theo thú cưng

## Những gì hệ thống có thể quyết định

`Pet` lưu chủ sở hữu, trạng thái hoạt động, loài, giống, giới tính, ngày sinh, cân nặng, dị ứng và ghi chú. Tuổi có thể xác định từ ngày sinh nếu có. Chưa có trường loại lông. Trên V47, `services` và `service_components` không định nghĩa ngưỡng tuổi, cân nặng, loại lông hoặc danh sách giống, loài được nhận cho từng dịch vụ. Không có căn cứ loại Mimi khỏi một combo vì thiếu số đo. Hệ thống không suy ra loại lông từ tên giống, không đưa ra chẩn đoán.

| Điểm quyết định | Kiểm tra bắt buộc |
|---|---|
| Danh mục khách | Web và Expo đọc mục đang mở, chỉ cho chọn hồ sơ của phiên đăng nhập. Danh mục công khai dùng chung. Khi chọn bé và dịch vụ, giờ trống được truy vấn theo cả hai. Expo kiểm tra thêm chủ và trạng thái qua báo giá. |
| Đề xuất | `RecommendationService` kiểm tra chủ, pet còn hoạt động, nhu cầu lẻ hợp lệ và xung đột. Chỉ đưa dịch vụ chăm sóc được phép vào tập ứng viên. Không gợi ý dịch vụ lâm sàng hoặc bắt buộc bác sĩ. |
| Chat và Agent | Dùng danh sách pet của khách, kiểm tra lại khi chuyển lượt. Công cụ gọi chung workflow. PLAN so sánh phiên, revision, pet, lựa chọn, giá, thời lượng và thành phần với snapshot trước khi chấp nhận. |
| Đặt lịch | `CatalogService.selection` kiểm tra hoạt động và trùng việc. `ScheduleService` kiểm tra quyền đọc hồ sơ, ca, nhân sự và trùng giờ của pet. `BookingService` khóa hồ sơ khi tạo, kiểm tra chủ, giá, thời lượng và giữ chỗ nguyên tử. Quyền nhận dịch vụ bắt buộc bác sĩ thuộc nghiệp vụ nhân viên. |
| Sản phẩm | Luật loài và kích cỡ của sản phẩm giữ nguyên. Chat có thể hỏi lại loài hoặc cân nặng khi cần chọn size. Không áp các điều kiện này cho dịch vụ chăm sóc. |

Khi đã có tập ứng viên hợp lệ, EMA chỉ điều chỉnh điểm theo giá, thời gian và lịch sử của cặp khách hàng – thú cưng. Ưu tiên trong một tin nhắn chỉ tác động tới lượt đó. Không dùng feedback để cấp quyền, phục hồi mục bị tắt hay bỏ qua xung đột.

## Kiểm chứng

`CrossPlatformIT` dùng Mimi chưa có cân nặng, giống và ngày sinh. Gợi ý và đặt lịch thử vẫn hoạt động. Pet thứ hai nhận Cold Start. Khách khác không đọc được hội thoại, gửi phản hồi hoặc lấy báo giá cho Mimi. Báo giá từ chối pet đã tắt và lựa chọn trùng việc. Thử riêng từng mục mới với nhân viên STAFF trên ca 15 phút, kiểm tra trước và sau gán đúng ID. Xem [số liệu local](service-availability.csv) và [ma trận nghiệm thu đa nền tảng](../final-acceptance/02-acceptance-matrix.csv). Báo cáo gốc 4.3 nằm ở `logs/bao-cao-4.3.md` trên máy nghiệm thu.

Nếu cơ sở duyệt thêm điều kiện theo loài hoặc thể trạng, cần xác định phạm vi cho từng dịch vụ và thành phần, nguồn dữ liệu và cách xử lý khi thiếu thông tin trước khi bổ sung bộ lọc. Bước này không thay đổi schema.
