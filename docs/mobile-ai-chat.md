# Chat AI trên mobile

Mở **Trợ lý PetCare** từ biểu tượng hội thoại trên đầu trang. Khách nhập câu hỏi
ngay sau lời chào. Tin nhắn hiện trong cuộc trò chuyện ngay khi gửi. Nếu chưa nhận
được phản hồi, khách có thể gửi lại hoặc mở cuộc trò chuyện mới.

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
thiếu khóa hoặc nhà cung cấp gặp lỗi, API trả lỗi để gửi lại hoặc dùng biểu mẫu đặt lịch.
`AI_AGENT_ENABLED=false` bật lại chatbot luật, không cần LLM cho việc đặt lịch.

Điền `GROQ_API_KEY`, `INTERNAL_API_KEY` và cấu hình embedding của RAG trong
`.env` cục bộ rồi tạo lại container để nhận cấu hình:

```powershell
docker compose up -d --build ai-agent ai-rag ai-recommendation backend
```

Khóa API phải nằm trong môi trường server, không thêm vào mobile, không gửi
qua chat hoặc commit Git. Quy trình tạo schema và nạp tài liệu nằm trong
[hướng dẫn RAG](ai-triage-release.md). Lệnh nạp embedding gọi nhà cung
cấp; cần có tài liệu trong kho trước khi thử câu hỏi RAG.


## Kiểm tra

Xem [kiểm thử trên di động](mobile-qa.md) và [kiểm thử hội thoại](booking-chat.md).
