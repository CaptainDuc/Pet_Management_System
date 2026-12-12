# Agent đặt lịch PetCare

Chat tại `/api/v1/ai/booking-chat` dùng Agent mặc định cho tin nhắn tự do. Python `ai/agent/main.py` gọi Groq bằng tool calling: LLM lựa chọn công cụ và thứ tự gọi, Java thực thi bằng quyền của phiên đăng nhập. Web/mobile không gọi trực tiếp Groq hay Python.

```text
Web / Mobile → Core Backend ↔ ai-agent → Groq tool calling
                 ↓ thực thi công cụ
                 ├── hồ sơ, lịch sử, danh mục, giờ trống
                 ├── ai-recommendation → gợi ý và điểm xếp hạng
                 ├── ai-rag → thông tin có nguồn
                 └── nháp → khách xác nhận → Core tạo booking
```

## Công cụ và quyền

| Công cụ | Tác dụng |
|---|---|
| `get_user_pets` | ID/tên/loài các bé đang hoạt động thuộc khách hiện tại |
| `get_services` | Danh mục khả dụng với ID, giá, thời lượng, thành phần combo |
| `get_pet_care_history` | Tối đa 12 ghi nhận đã hoàn tất và các ID dịch vụ lần gần nhất; không gửi ghi chú tự do |
| `recommend_services` | Gọi mô hình Python gợi ý theo nhu cầu dịch vụ lẻ |
| `find_available_slots` | Cập nhật lựa chọn và tra giờ thật khi đủ thông tin, tối đa 6 lựa chọn trong phiên |
| `prepare_booking_draft` | Kiểm tra lại slot vừa được tra và tạo nháp 10 phút; chưa giữ chỗ |
| `ask_care_knowledge` | Gọi bộ điều phối chăm sóc/RAG, giữ kiểm tra nguồn và quy tắc triệu chứng |

Không cung cấp công cụ tạo booking, SQL, hủy lịch, gửi email hay thanh toán cho LLM. Core quản lý userId/JWT/khóa, không nhận chủ sở hữu từ đối số. Từ chối trường lạ, ID ngoài phiên, dịch vụ trùng, ngày ngoài 14 ngày và các giới hạn sai. Giá/tên/thời lượng trên thẻ nháp do Core tạo từ dữ liệu thật.

Core cung cấp sẵn danh mục/hồ sơ hiện tại và dùng tham chiếu ngắn p/s/t thay UUID dài trong ngữ cảnh LLM; mỗi đối số được ánh xạ ngược rồi kiểm tra quyền. Chỉ quảng bá công cụ refresh khi thiếu dữ liệu. Agent dùng model riêng với RAG để tách hạn mức; một lần retry 429 chỉ xảy ra nếu Retry-After còn nằm trong timeout. Không tự nâng gói hoặc bỏ qua hạn mức nhà cung cấp.

## Điều phối và trạng thái

- Tối đa 7 bước LLM, 12 yêu cầu công cụ và deadline 45 giây cho vòng điều phối. Mỗi bước HTTP tới Agent tối đa 14 giây hoặc thời gian còn lại; Python chờ Groq tối đa 12 giây. Không bắt đầu công cụ chậm nếu lượt còn quá ít thời gian. RAG có timeout đọc 15 giây. Mobile chờ API chat tối đa 60 giây.
- Lưu lựa chọn, ngân sách, giới hạn thời lượng, nhân viên ưu tiên và phương án Recommendation trong JSON `booking_chat_sessions.state`; không cần migration. Gửi 12 tin gần nhất cùng lựa chọn đã kiểm tra và lịch ngày theo `Asia/Ho_Chi_Minh` cho mô hình. Vòng gọi công cụ chỉ tồn tại trong lượt đang xử lý.
- Sửa yêu cầu làm nháp cũ mất hiệu lực trong lượt thành công. Web/mobile ẩn nháp khi yêu cầu lỗi, để khách gửi lại kiểm tra trước khi xác nhận. Các nút chọn bé/dịch vụ/giờ và phương án `PLAN` vẫn do Core xử lý.
- Sau `prepare_booking_draft`, dừng vòng LLM và trả thẻ nháp chuẩn. Chỉ action CONFIRM cho draftId hiện tại hoặc lời xác nhận rõ ràng của khách mới tạo lịch. Giữ kiểm tra lại giá/giờ, revision/requestId, chống trùng và tranh chỗ.
- Triệu chứng và yêu cầu thuốc đi qua luật hiện có trước Agent. Câu hỏi chăm sóc chỉ có một mục đích dùng nguyên câu trả lời đã kiểm tra từ công cụ. Các quy tắc keyword không phải kiểm định lâm sàng; Agent không chẩn đoán.

## Cấu hình

```dotenv
AI_AGENT_ENABLED=true
AGENT_MODEL=openai/gpt-oss-20b
GROQ_API_KEY=<khóa trên server>
INTERNAL_API_KEY=<khóa nội bộ dùng chung>
```

Docker đặt `AI_AGENT_URL=http://ai-agent:8001`; `/step` yêu cầu `X-Internal-Key`. `/health` báo riêng trạng thái cấu hình và model, không trả khóa. Healthcheck Docker xác nhận tiến trình phản hồi; status `ok` chỉ xác nhận cấu hình, còn provider được kiểm tra bằng live test.

```powershell
docker compose up -d --build ai-agent ai-recommendation ai-rag backend web
```

`AI_AGENT_ENABLED=false` giữ chatbot luật cũ cho kiểm thử hồi quy hoặc môi trường chưa có key. Khi Agent bật mà provider lỗi, API báo lỗi; không âm thầm chạy luật và gọi đó là Agent. Biểu mẫu đặt lịch và các nút nghiệp vụ không cần LLM.

## Kiểm thử

Từ gốc repo:

```powershell
docker compose run --rm --no-deps ai-agent python -m unittest discover -s tests -v
```

Từ `services/backend`, bật Docker:

```powershell
.\mvnw.cmd '-Dtest=BookingAgentTest,BookingChatTest,BookingChatLanguageTest,RecommendationServiceTest,AiServiceTriageTest' test
```

`BookingAgentTest` dùng lựa chọn công cụ có kiểm soát, kiểm tra quyền, giới hạn vòng lặp, RAG, chọn gợi ý, nháp và xác nhận với PostgreSQL trong Testcontainers. Các test chatbot luật cũ tắt Agent rõ ràng, không đại diện chất lượng LLM.

`LiveBookingAgentTest` chạy khi có `PETCARE_TEST_AGENT_URL`, đồng thời cần `PETCARE_TEST_RECOMMENDATION_URL` và `PETCARE_TEST_RAG_URL` trỏ tới Python thật đã cấu hình provider và khóa nội bộ `petcare_agent_test_key`. Core và dữ liệu khách/lịch nằm trong Testcontainers. Test kiểm tra lịch sử, ngày thay thế, nháp, xác nhận một lần, Recommendation và RAG có nguồn; không tạo booking cho khách thật. Kết quả LLM có thể thay đổi; kiểm thử chức năng không thay thế kiểm thử tải hoặc đánh giá dài hạn.

Hai bài live cách nhau tối thiểu một phút để không tranh hạn mức của cùng tài khoản provider. Khi kiểm tra ngày 12/12/2026, tài khoản Groq có hạn mức 8.000 token/phút cho model Agent. Nhiều yêu cầu liên tiếp hoặc đồng thời vẫn có thể nhận 503 khi hết hạn mức; retry có giới hạn không bảo đảm xử lý được tải cao.

## Kết quả kiểm tra local ngày 12/12/2026

- 10 bài Python và 58 bài backend cho Agent, chatbot cũ, Recommendation và triage đều qua. Sau chỉnh câu trả lời hiển thị, 7 bài Agent được chạy lại và đều qua.
- 2 bài `LiveBookingAgentTest` cùng chạy qua với Groq và các dịch vụ Python thật: Recommendation/RAG có nguồn FDA; tra lịch sử, thử ngày thay thế, chuẩn bị nháp và xác nhận đúng một booking. Dữ liệu nghiệp vụ của các bài này nằm riêng trong Testcontainers.
- Web gọi Agent thật, hiển thị phương án có giá/thời lượng, chọn PLAN và tiếp tục hỏi ngày; kiểm tra ở 1440/390/320 px. Hỏi RAG sau khi chọn phương án vẫn giữ nguồn; giả lập một lỗi 503 rồi gửi lại thành công. Số booking của tài khoản kiểm thử trên local giữ nguyên trước/sau.
- Mobile export web bằng Expo thành công; web preview hiển thị nguồn từ phản hồi RAG thật và mở đúng liên kết FDA, vùng chạm tối thiểu 48 px. Chưa kiểm tra bản nâng cấp trên Android/iPhone thật. Không đánh giá tải đồng thời hoặc chất lượng toàn bộ câu hỏi tiếng Việt trong lần kiểm tra này.
