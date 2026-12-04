# Chat AI trên mobile

Mở **Trò chuyện với AI** từ biểu tượng hội thoại trên header, thẻ ở Tổng quan
hoặc liên kết trong Hồ sơ. Chat giữ phong cách navy/sky và font đang dùng của
ứng dụng; có ô nhập nhiều dòng, nút gửi, câu hỏi gợi ý, trạng thái đang trả lời,
gửi lại và tạo cuộc trò chuyện mới. Thanh điều hướng vẫn giữ 5 mục.

Ứng dụng gọi `POST /api/v1/ai/tips` qua API client hiện có để giữ xác thực và
khôi phục phiên. Tin nhắn tối đa 1.000 ký tự; không gửi nội dung trắng hoặc gửi
đồng thời. Thời gian chờ riêng 125 giây phù hợp giới hạn AI backend 120 giây.
Gửi lại không thêm lần nữa bong bóng câu hỏi. Ô nhập giữ bản nháp khi gửi lại;
hội thoại được giữ khi đổi tab, không lưu xuống thiết bị hay giữ sau đăng xuất.
Endpoint hiện nhận từng câu hỏi; chưa truyền lịch sử hội thoại cho mô hình.

Nếu trả về `bookingForm`, nút **Kiểm tra lịch được gợi ý** mở wizard với thú
cưng, dịch vụ và ngày đề xuất trong khoảng 14 ngày. Khách tự chọn khung giờ,
người phụ trách và xác nhận cuối cùng. Chat không tự tạo hay hủy lịch.

## Cấu hình cần có để trả lời tự do

Backend dùng `ai-rag`, không dùng AI Agent stub. Khi kiểm tra ngày 04/12/2026,
`GET http://localhost:8002/health` trả `degraded`: `docs=0`, `embeddingKey=false`,
`llmKey=false`. Đề xuất lịch từ Core hoạt động, còn trả lời tự do chưa sẵn sàng.
Mobile hiển thị trạng thái thất bại và cho gửi lại, không bịa câu trả lời.

Điền `OPENROUTER_API_KEY`, `GROQ_API_KEY` trong `.env` cục bộ rồi tạo lại
container để nhận cấu hình:

```powershell
docker compose up -d --no-deps --force-recreate ai-rag
```

Khóa API phải nằm trong môi trường server, không thêm vào mobile, không gửi
qua chat hoặc commit Git. Quy trình tạo schema và nạp tài liệu nằm trong
[merge-ai-payment.md](merge-ai-payment.md). Lệnh nạp embedding gọi nhà cung
cấp, vì vậy chưa chạy khi thiếu khóa và chưa thống nhất tài liệu.

## Kiểm tra

Đã mở chat và gọi API thật trên Android emulator `emulator-5554`; câu hỏi đặt
lịch trả về dịch vụ và thú cưng trong tài khoản hiện tại, mở wizard mà không
gửi đặt lịch. Câu hỏi tư vấn tự do kiểm tra đúng tình huống dịch vụ chưa sẵn
sàng. Đã kiểm tra gửi khi bàn phím mở, chặn gửi rỗng, gửi lại không lặp bong
bóng, giữ hội thoại khi đổi màn hình, chữ hệ thống 1.3 và chế độ tối của hệ
điều hành (ứng dụng vẫn giữ Light mode theo thiết kế). Đã khôi phục cài đặt máy.
Ảnh và kết quả kiểm tra giao diện nằm ở `.impeccable/review/ai-chat-*`
và `android-check-ai-chat-*.png`. Không tạo lịch hoặc gửi giao dịch tài chính.

Chưa xác nhận câu trả lời từ mô hình thật vì thiếu cấu hình phía server; chưa
kiểm tra iPhone thật.
