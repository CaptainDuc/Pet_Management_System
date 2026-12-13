# Đặt lịch qua hội thoại

Trợ lý PetCare mở đầu bằng lời chào. Khách có thể hỏi “Tắm vệ sinh mất bao lâu?” rồi hỏi tiếp “Giá bao nhiêu?” mà không cần chọn chủ đề hay thú cưng. Các lựa chọn như sản phẩm, giờ trống và xác nhận đặt lịch chỉ hiện theo yêu cầu trong cuộc trò chuyện.

Web và mobile CUSTOMER dùng chung `POST /api/v1/ai/booking-chat` trong Trợ lý PetCare. Với `AI_AGENT_ENABLED=true` (mặc định), backend xử lý trực tiếp câu hỏi rõ ràng về studio, dịch vụ, lịch sử, sản phẩm và chăm sóc thường ngày. Với yêu cầu mở hoặc nhiều bước, mô hình chọn công cụ, backend kiểm tra và thực thi bằng dữ liệu thật. Các nút chọn dịch vụ/giờ và xác nhận vẫn dùng nghiệp vụ backend. API `/api/v1/ai/tips` giữ tương thích cho tư vấn riêng. Cả hai API yêu cầu đăng nhập.

Thử nhắn “Tìm patê cho Mimi”, trả lời “120k”, rồi hỏi “Nên giữ túi thức ăn thú cưng không?”. Lượt thứ hai giữ yêu cầu patê và lọc theo hồ sơ Mimi. Lượt cuối chuyển sang câu trả lời có nguồn, ẩn các thẻ mua hàng khi đã nạp tài liệu chăm sóc.

Backend giữ thông tin qua nhiều lượt; giá, nhân viên và chỗ trống luôn từ công cụ thật. `AI_AGENT_ENABLED=false` giữ bộ phân tích luật cũ cho kiểm thử hồi quy và môi trường chưa có key. Xem [Agent đặt lịch: kiến trúc, công cụ và kiểm thử](booking-agent.md).

## Tạo hồ sơ đầu tiên trong chat

Khách đã đăng nhập có thể hỏi “Bên mình có dịch vụ gì?” hoặc “Bảng giá dịch vụ” trước khi tạo hồ sơ. Nếu chưa có bé, khách nhắn “Tạo hồ sơ thú cưng” hoặc yêu cầu đặt lịch. Ví dụ, thử các lượt sau trên Web hoặc Mobile.

1. “Tôi muốn tắm cho chó, ngân sách khoảng 300k”.
2. “Bé tên Milo, Poodle, đực, 5 kg, 2 tuổi”.
3. “Dị ứng thịt gà”. Khách có thể bỏ qua bước này.
4. Chọn **Chỉnh sửa** và gửi “Nặng 5,5 kg”. Kiểm tra lại bản nháp rồi chọn **Xác nhận tạo hồ sơ** hoặc **Hủy tạo hồ sơ**.
5. Sau khi lưu, bấm yêu cầu ban đầu để tiếp tục tư vấn với bé vừa tạo. Việc xác nhận lịch là bước riêng.

Backend thu thập thông tin bằng quy tắc tiếng Việt trong phiên chat, kể cả khi tắt Agent. Tên và loài chó hoặc mèo là bắt buộc. Tuổi được lưu ở ghi chú, không suy ra ngày sinh. Giống chưa có trong danh mục cũng được lưu ở ghi chú.

Chỉ hành động `PROFILE_SAVE` kèm mã lựa chọn của bản nháp đang hiển thị và phiên bản hội thoại hiện tại mới được lưu hồ sơ. Backend lấy chủ sở hữu từ tài khoản đăng nhập, kiểm tra lại xem đã có bé chưa rồi gọi `PetService.create`. Không cần migration. Khi đã có hồ sơ, khách dùng mục Thú cưng để thêm bé tiếp theo.

## Xem và sửa hồ sơ đã có

Trên Web và Mobile, nhắn “Xem hồ sơ bé” hoặc “Bông hiện tại nặng bao nhiêu kg?” để tra cân nặng và dị ứng mới nhất. Mỗi lượt mới đọc lại hồ sơ đang hoạt động của chính khách hàng. Khi có nhiều bé, chọn tên trong danh sách nếu chưa xác định được bé. Các tin nhắn đã gửi giữ nguyên nội dung tại thời điểm gửi.

Khách có thể chọn **Cập nhật hồ sơ** hoặc nhập thẳng “Bông bây giờ còn 5 kg và hết dị ứng thịt gà rồi, cập nhật giúp tôi”. Chat hiển thị giá trị hiện tại và giá trị đề xuất. **Chỉnh sửa** cho phép sửa lại bản nháp. **Hủy cập nhật** bỏ bản nháp. Chỉ **Xác nhận cập nhật** mới lưu thay đổi.

- Nhập cân nặng hiện tại theo kg, ví dụ “Bông nặng 4,5 kg”. Nếu chỉ biết số kg tăng hoặc giảm, hãy kiểm tra lại cân nặng hiện tại.
- “Thêm dị ứng tôm” giữ các mục cũ. “Hết dị ứng gà” chỉ bỏ gà và giữ các mục khác. “Xóa tất cả dị ứng” làm trống trường này.
- “Chưa ghi nhận” nghĩa là hồ sơ hiện không ghi dị ứng. Chat không kết luận bé đã khỏi.
- Nếu một thiết bị khác đã lưu hồ sơ sau khi tạo bản nháp, backend bỏ bản nháp cũ. Khách cần xem lại dữ liệu mới rồi nhập lại thay đổi. Hồ sơ đã cập nhật được dùng từ lượt tư vấn hoặc yêu cầu gợi ý kế tiếp.
- Cập nhật trong chat chỉ thay đổi cân nặng và dị ứng. Các trường khác vẫn chỉnh trong mục Thú cưng.

Backend xử lý các câu tra cứu và hành động cập nhật ngay cả khi tắt Agent. Mỗi lần gọi Agent, trường `pets` và công cụ `get_user_pets` cung cấp `weightKg` và `allergies` mới nhất. Agent không có công cụ ghi hồ sơ. Backend kiểm tra quyền, mã bản nháp, phiên bản hội thoại và phiên bản hồ sơ trước khi gọi `PetService.update`.

## Quy trình

1. `get_user_pets` chỉ lấy thú cưng đang hoạt động của người đăng nhập. Nếu
   có một bé, hệ thống dùng hồ sơ đó làm mặc định. Nếu có nhiều bé, trợ lý chỉ
   hỏi tên khi cần biết khách đang nói đến bé nào.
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
SERVICE (chọn một dịch vụ), TOGGLE_SERVICE, EDIT_SERVICES, DONE_SERVICES, SLOT,
PLAN (chọn phương án Recommendation) và CONFIRM. Bản nháp có `items` với tên, giá, số phút từng món. Khi khách xác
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
