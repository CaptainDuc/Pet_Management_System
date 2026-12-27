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

Ở **Bàn tiếp đón**, các dịch vụ liên tiếp trong cùng một lịch hẹn, cùng nguyện
vọng nhân viên, hiển thị trên một dòng khi chờ phân công. Lễ tân bấm **Phân công**
và xác nhận một lần cho cả lượt. Danh sách chỉ gồm người đủ kỹ năng và còn trống
suốt lượt. Hệ thống ưu tiên người khách yêu cầu nếu có thể nhận cả lượt, sau đó
ưu tiên người đang giữ giờ. Nếu không có ai phù hợp, lễ tân trao đổi với khách
để đổi giờ. Các dịch vụ có khoảng nghỉ giữa hai giờ hẹn hoặc có yêu cầu nhân viên
khác nhau vẫn được phân công riêng.

Vào **Lịch được giao** trên web bằng tài khoản STAFF để theo dõi các dịch vụ
được phân công. Sau khi lễ tân xác nhận khách đã đến, đúng nhân viên phụ trách
có thể chọn **Bắt đầu sớm** trong ngày hẹn nếu đang trong ca, không làm dịch vụ
khác và còn đủ thời gian trống cho dịch vụ. Hệ thống giữ cả ô giờ đã đặt và các
ô cần dùng thêm, ghi nhận giờ bắt đầu thực tế và giữ nguyên giờ hẹn ban đầu.
Khi đến giờ, nhân viên chọn **Bắt đầu dịch vụ** như thường lệ. Luồng này
không mở biểu mẫu kết luận y tế. Có thể xem chi tiết giờ và thanh toán.
Các API bắt đầu/hoàn tất thông thường của STAFF cũng kiểm tra phân công và
tiếp đón, giống API hàng đợi. Quyền xử lý quản trị OWNER/ADMIN đã có được giữ.

Mỗi nhân viên chỉ thực hiện một dịch vụ tại một thời điểm, kể cả khi khách đến muộn
hoặc nhiều dịch vụ cùng đến giờ. Cần hoàn tất dịch vụ đang làm trước khi bắt đầu mục
tiếp theo. Thao tác bắt đầu theo mã lịch chọn mục đã tiếp đón có giờ hẹn sớm nhất.
Nếu hai lịch cùng bắt đầu cho một người, một yêu cầu sẽ nhận HTTP 409 với thông báo
“Nhân viên đang thực hiện dịch vụ khác. Hãy hoàn tất dịch vụ đó trước.”

Tài khoản bác sĩ (`VETERINARIAN`) mở **Lịch sử khám** để xem các buổi đã hoàn tất
theo ngày, tìm theo thú cưng, chủ nuôi, dịch vụ hoặc mã hẹn. Mở **Kết quả** để
xem ghi chú của từng dịch vụ. Với lịch cũ có nhiều người phụ trách, mỗi người
chỉ thấy phần mình thực hiện. Dữ liệu lấy từ các dịch vụ chăm sóc đã hoàn tất.

Khi xem lần chăm sóc trước của bé, nhân viên được phân công thấy tên và thời gian
của các dịch vụ, chỉ đọc được ghi chú thuộc phần mình thực hiện. Hàng đợi chung
của lễ tân không trả nội dung kết quả. Chủ nuôi vẫn xem được kết quả của bé trong hồ sơ.

Vào **Tiếp đón → Khách không đến** để xác nhận lịch đã xác nhận, đã đến giờ
nhưng chưa tiếp đón dịch vụ nào. Cần xác nhận trong hộp thoại trước khi cập nhật.
Backend chặn đánh dấu quá sớm, lặp lại hoặc sau khi đã tiếp đón.

Hủy lịch và đánh dấu khách không đến đều trả lại toàn bộ các ô giờ đã giữ,
kể cả dịch vụ kéo dài nhiều ô. Ưu đãi còn ở trạng thái giữ chỗ được giải phóng;
thông tin thanh toán đã ghi nhận được giữ nguyên, không tự động hoàn tiền.
Không tạo thanh toán mới cho lịch đã hủy hoặc khách không đến; API thu tại
quầy và API nội bộ cấp dữ liệu tạo VietQR cùng kiểm tra điều kiện này.
