# Đặt lịch qua hội thoại

Web và mobile CUSTOMER dùng chung `POST /api/v1/ai/booking-chat`. Trên web,
khách đã đăng nhập chọn **Tư vấn sức khỏe** (triage, FAQ, chăm sóc có nguồn)
hoặc **Đặt lịch qua chat** trong mục Trợ lý AI. Luồng tư vấn gọi
`POST /api/v1/ai/tips`; cả hai API đều yêu cầu đăng nhập. Mobile hiện có luồng
đặt lịch qua chat, còn màn tư vấn sức khỏe trên mobile chưa được triển khai.
Nếu khách hỏi đặt lịch trong mục tư vấn, web hiện nút chuyển sang luồng đặt lịch;
phần tư vấn không tự chọn dịch vụ hoặc tạo nháp lịch thay khách.
Backend giữ
thông tin qua nhiều lượt, không phụ thuộc RAG hay yêu cầu AI tự suy đoán giá,
nhân viên hoặc chỗ trống. Bộ phân tích hiện xử lý các mẫu tiếng Việt thường
gặp; câu chưa rõ cần hỏi lại hoặc chọn bằng nút. Chưa tích hợp LLM function
calling cho việc trích xuất ý định tự do.

## Quy trình

1. `get_user_pets`: chỉ lấy thú cưng đang hoạt động của người đăng nhập. Nếu
   có một bé, chọn và nhắc tên ngay lượt đầu. Nếu nhiều bé, hỏi khách chọn.
2. `get_services`: lấy dịch vụ đang hoạt động, giá và thời lượng thực tế.
   Khách nhắn tên nhiều dịch vụ hoặc chọn từng món rồi bấm **Tiếp tục**. Khi
   chọn combo, các món lẻ đã gồm trong combo được gỡ khỏi lượt đặt. Nút
   **Chỉnh dịch vụ** mở lại danh sách và giữ ngày, buổi đã chọn.
3. Thu thập ngày và buổi/giờ. Giờ Việt Nam `Asia/Ho_Chi_Minh`, khoảng đặt lịch
   từ hôm nay đến 13 ngày tiếp theo. Chấp nhận ngày ISO, DD/MM[/YYYY], hôm nay,
   ngày mai, ngày mốt, thứ trong tuần, sáng/trưa/chiều/tối và giờ nào cũng được.
4. `find_available_slots`: chỉ chạy sau khi đủ bé, dịch vụ, ngày, buổi/giờ.
   Dùng ScheduleService để kiểm tra kỹ năng nhân viên và đủ các slot liên tiếp
   cho toàn bộ dịch vụ. Chỉ trả giờ chưa qua. Khi hết giờ mong muốn, trả tối đa
   ba lựa chọn gần nhất thật trong cùng ngày; nếu không còn giờ thì hỏi ngày khác.
5. `prepare_booking_draft`: tạo nháp 10 phút, có bé, dịch vụ, thời gian, nhân
   viên ưu tiên, giá dịch vụ, giảm giá thành viên và tổng thanh toán. Các lưu ý
   thực sự có trong hồ sơ được hiển thị và chuyển sang ghi chú lịch/dịch vụ.
   Nháp chưa giữ chỗ.
6. `confirm_booking`: chỉ chạy khi bấm xác nhận đúng draftId hoặc nhắn rõ
   “đồng ý”, “chốt lịch”, “xác nhận” trong lúc chờ xác nhận nháp mới nhất.
   Kiểm tra lại quyền sở hữu, trạng thái dịch vụ, giờ, thời lượng, lưu ý và giá.
   Nếu thay đổi thì hiển thị nháp mới/giờ thay thế, không tự xác nhận lại.

Mỗi hội thoại đặt một hoặc nhiều dịch vụ cho cùng một bé. Thanh toán là bước riêng sau khi
backend trả mã lịch thật. Khách có thể nhắn thay đổi trước khi xác nhận;
“không đặt nữa” bỏ nháp, không hủy một lịch đã tạo. Mã giảm giá chưa được nhập
qua chat; nếu cần dùng mã, khách dùng biểu mẫu đặt lịch thông thường.

## API và chống tạo trùng

Request gồm `conversationId` (bỏ trống để bắt đầu), `revision`, `requestId`,
`action`, `message`, `choiceId`, `draftId`. Các action gồm START, MESSAGE, PET,
SERVICE (chọn một dịch vụ), TOGGLE_SERVICE, EDIT_SERVICES, DONE_SERVICES, SLOT
và CONFIRM. Bản nháp có `items` với tên, giá, số phút từng món. Khi khách xác
nhận, backend tạo một lịch liên tiếp cho toàn bộ danh sách. ID lựa chọn được kiểm tra lại phía server, không tin giá hoặc
chủ sở hữu từ client.

Response gồm `conversationId`, `revision`, `currentDatetime`, `stage`,
`answer`, `choices`, `slots`, `draft`, `booking`, `messages`, `tools`.
`tools` phản ánh các thao tác backend đã thực hiện, không phải kết quả giả lập
của mô hình. `GET /ai/booking-chat/{id}` đọc lại phản hồi của chính chủ hội thoại.

Migration V33 thêm `booking_chat_sessions`, khóa theo dòng hội thoại. Tạo
booking và lưu mã booking cùng transaction; nếu tranh chỗ gây lỗi thì rollback
toàn bộ trước khi tìm lại lựa chọn. Xác nhận lặp trả lịch đã tạo. Client giữ
nguyên requestId khi gửi lại sau lỗi mạng. Revision cũ trả 409; client tải lại
hội thoại và yêu cầu khách kiểm tra, không tự gửi lại xác nhận cũ.

Hội thoại hết hạn sau 24 giờ; lưu tối đa 40 tin gần nhất. Web giữ ID trong
sessionStorage theo userId để mở lại khi đổi tab/tải lại trang. Mobile giữ
trong phiên màn hình; chưa có danh sách lịch sử hội thoại sau khi khởi động
lại ứng dụng. Dữ liệu hết hạn bị chặn truy cập; chưa có tác vụ dọn các dòng cũ
khỏi database.

## Kiểm thử

`BookingChatLanguageTest`: diễn giải ngày/giờ, từ ngữ dễ nhầm, ngày không hợp
lệ, xác nhận có phủ định và tên bé trùng một phần.

`BookingChatTest`: thu thập đủ thông tin trước khi tra lịch; chỉ dùng thú cưng
và hội thoại của chủ; xác nhận đồng thời/lặp; nháp/revision cũ; giờ bị đặt mất;
giá đổi; chuyển lưu ý cho nhân viên; bé không có trong hồ sơ; dịch vụ dài và
nháp hết hạn. Dùng PostgreSQL/RabbitMQ Testcontainers và email giả lập.

Kiểm tra giao diện trên dữ liệu đang chạy chỉ tạo hội thoại/bản nháp; không
xác nhận thêm lịch thật hoặc chuyển tiền chỉ để kiểm thử.

Đợt kiểm tra 05/12/2026: 37 bài backend đạt (5 ngôn ngữ, 9 hội thoại, 16 thời
lượng, 7 đặt lịch/thanh toán); 2 bài kiểm tra hiển thị thanh toán web đạt.
Web ở 1440px và 390px đã dùng thú cưng, dịch vụ, giờ trống và giá nháp thật.
Bước xác nhận trong kiểm tra web dùng phản hồi kiểm soát; bấm hai lần chỉ gửi
một yêu cầu. Việc tạo booking thật được kiểm tra trong Testcontainers.
Android emulator đã kiểm tra thành công tới bản nháp với dữ liệu thật và
bàn phím mở; nút xác nhận hiện rõ nhưng không được bấm trong kiểm tra trực tiếp.
