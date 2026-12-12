# Chat AI trên mobile

Mở **Trò chuyện với AI** từ biểu tượng hội thoại trên header, thẻ ở Tổng quan
hoặc liên kết trong Hồ sơ. Chat giữ phong cách navy/sky và font đang dùng của
ứng dụng; có ô nhập nhiều dòng, nút gửi, câu hỏi gợi ý, trạng thái đang trả lời,
gửi lại và tạo cuộc trò chuyện mới. Thanh điều hướng vẫn giữ 5 mục.

Luồng đặt lịch gọi `POST /api/v1/ai/booking-chat` qua API client hiện có để giữ
xác thực và khôi phục phiên. Tin nhắn tối đa 1.000 ký tự; không gửi nội dung
trắng hoặc gửi đồng thời. Thời gian chờ 60 giây. Gửi lại dùng cùng requestId để
tránh tạo lịch trùng; hội thoại được giữ ở backend qua nhiều lượt và giữ trên
màn hình khi đổi tab, không lưu ID xuống thiết bị sau đăng xuất/khởi động lại.

Chat thu thập bé, dịch vụ, ngày và buổi/giờ trước khi tra lịch thật. Khách chọn
giờ còn trống, xem bản nháp với giá và lưu ý, rồi bấm **Xác nhận đặt lịch** hoặc
nhắn xác nhận rõ ràng. Backend kiểm tra lại giờ và giá, trả mã lịch thật; khi
thành công có nút xem lịch và thanh toán. Xem [booking-chat.md](booking-chat.md)
về các quy tắc chống trùng và [booking-agent.md](booking-agent.md) về Agent chọn công cụ.

## Cấu hình cần có để trả lời tự do

Tin nhắn tự do dùng `ai-agent` với `AI_AGENT_ENABLED=true` mặc định. LLM chọn
công cụ tra lịch sử, Recommendation, lịch trống hoặc RAG; backend thực thi
bằng quyền khách hiện tại. Nút chọn và xác nhận vẫn do backend xử lý. Khi
thiếu key hoặc provider lỗi, API trả lỗi để gửi lại hoặc dùng biểu mẫu đặt lịch.
`AI_AGENT_ENABLED=false` bật lại chatbot luật, không cần LLM cho việc đặt lịch.

Điền `GROQ_API_KEY`, `INTERNAL_API_KEY` và cấu hình embedding của RAG trong
`.env` cục bộ rồi tạo lại container để nhận cấu hình:

```powershell
docker compose up -d --build ai-agent ai-rag ai-recommendation backend
```

Khóa API phải nằm trong môi trường server, không thêm vào mobile, không gửi
qua chat hoặc commit Git. Quy trình tạo schema và nạp tài liệu nằm trong
[merge-ai-payment.md](merge-ai-payment.md). Lệnh nạp embedding gọi nhà cung
cấp; cần có tài liệu trong kho trước khi thử câu hỏi RAG.

## Kiểm tra

Luồng mới tạo bản nháp ngay trong chat, thay cho cách chỉ mở wizard ở phiên
bản trước. Backend đã kiểm tra quyền sở hữu, đủ thông tin trước khi tra giờ,
giá thật, xác nhận trùng/đồng thời, nháp cũ, tranh chỗ và lưu ý chăm sóc bằng
Testcontainers. Web đã kiểm tra dữ liệu thật ở khung 1440px và 390px; riêng
phản hồi xác nhận được kiểm soát trong bài kiểm tra để tránh tạo lịch thật.
Kết quả nằm ở `.impeccable/review/booking-chat-web-results.json`.

Ngày 05/12/2026, Android `emulator-5556` dùng tài khoản kiểm thử riêng đã kiểm
tra thành công: tự chọn bé duy nhất, chọn dịch vụ thật, chặn gửi rỗng, nhập
tin nhắn khi bàn phím mở, nhận giờ trống thật, chọn giờ và xem bản nháp có giá,
nhân viên, thời hạn và nút xác nhận. Đã sửa cuộn tới nội dung mới bằng ScrollView
cho hội thoại giới hạn 40 tin. Kết quả nằm ở
`.impeccable/review/booking-chat-native-results.json`; ảnh bản nháp là
`android-check-booking-chat-draft.png`. Các ảnh có tên `failure` là bằng chứng
lỗi trong quá trình kiểm tra. Không bấm xác nhận lịch hoặc gửi giao dịch tài
chính trên dữ liệu đang dùng; chưa kiểm tra toàn bộ bước thanh toán trên Android.

Các kết quả Android nêu trên là kiểm thử giao diện chatbot trước khi nâng cấp
Agent. Agent đã được kiểm thử bằng LLM thật qua API với Core trong
Testcontainers. Bản nâng cấp hiển thị liên kết nguồn từ RAG; Expo web preview
đã kiểm tra nguồn FDA, vai trò link, vùng chạm tối thiểu 48 px và mở đúng URL.
Chưa kiểm tra bản nâng cấp trên thiết bị Android/iPhone thật.
