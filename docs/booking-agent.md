# Agent đặt lịch PetCare

Chat tại `/api/v1/ai/booking-chat` nhận câu hỏi tự do. Core trả lời trực tiếp các câu đơn giản có dữ liệu xác định. Với yêu cầu cần suy luận, Python `ai/agent/main.py` gọi mô hình để chọn công cụ và thứ tự gọi. Java kiểm tra và thực thi bằng quyền của phiên đăng nhập. Khóa API nằm ở máy chủ.

```text
Web / Mobile → Core Backend ↔ ai-agent → Groq → Gemini → OpenRouter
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
| `search_products` | Tra tối đa 10 quy cách và giá đang niêm yết. Khách có thể hỏi khi chưa có hồ sơ bé hoặc ngân sách |
| `recommend_products` | So sánh sản phẩm theo hồ sơ hiện tại và ngân sách. Khi có nhu cầu dịch vụ, trừ giá từng phương án trước khi so sánh sản phẩm |
| `find_available_slots` | Cập nhật lựa chọn và tra giờ thật khi đủ thông tin, tối đa 6 lựa chọn trong phiên |
| `prepare_booking_draft` | Kiểm tra lại slot vừa được tra và tạo nháp 10 phút; chưa giữ chỗ |
| `ask_care_knowledge` | Gọi bộ điều phối chăm sóc/RAG, giữ kiểm tra nguồn và quy tắc triệu chứng |

Không cung cấp công cụ tạo booking, SQL, hủy lịch, gửi email hay thanh toán cho LLM. Core quản lý userId/JWT/khóa, không nhận chủ sở hữu từ đối số. Từ chối trường lạ, ID ngoài phiên, dịch vụ trùng, ngày ngoài 14 ngày và các giới hạn sai. Giá/tên/thời lượng trên thẻ nháp do Core tạo từ dữ liệu thật.

Core cung cấp danh mục, hồ sơ hiện tại và tham chiếu ngắn p/s/t. Core ánh xạ từng đối số về ID rồi kiểm tra quyền. Agent chuyển sang nhà cung cấp khả dụng tiếp theo khi bước hiện tại thất bại, trả kết quả thiếu, sai cấu trúc hoặc gọi sai công cụ. Agent và RAG có thể dùng chung hạn mức Groq.

## Cách dùng

- Hỏi “Shop có bán pate cá ngừ cho mèo không?” để tra giá theo quy cách.
- Thử “Mimi hơi kén ăn, dị ứng thịt gà. Mình có 500k cho cả thức ăn và tắm vệ sinh cuối tuần. Tính giúp mình.” Sau đó hỏi “Vì sao chọn phương án này?” hoặc “Còn 400k thì sao?”. Nên ghi tiền bằng số kèm đơn vị.
- Mô hình có thể giải thích các phương án do bộ đề xuất tính. Thẻ hiển thị giá, sản phẩm và tổng tiền do Core đối chiếu. Khi mô hình báo một mức giá không khớp trong lượt tra sản phẩm, Core trả danh sách giá hoặc thông tin đề xuất. Vẫn cần xem thành phần trên bao bì, nhất là khi bé có dị ứng.
- Chọn phương án hoặc giờ trống, xem lại nháp và xác nhận nếu muốn đặt. Việc mua sản phẩm được xác nhận riêng trong cửa hàng.

## Điều phối và trạng thái

- Khi khách mở cuộc trò chuyện mới, `START` trả lời chào và danh sách `choices` rỗng. Khách có thể hỏi thông tin chung ngay cả khi chưa tạo hồ sơ thú cưng.
- Giờ mở cửa, địa chỉ và số liên hệ studio dùng thông tin công khai kèm liên kết (`STUDIO_INFO`). Tra cứu lịch sử riêng dùng `CARE_HISTORY` và chỉ đọc các lần đã hoàn tất. Khách có thể chọn bé bằng tên hoặc số thứ tự. Khi đặt lại theo lịch sử, agent vẫn có thể gọi công cụ lấy danh sách dịch vụ.
- Agent bỏ công cụ không dùng được ở lượt hiện tại. Ví dụ, chỉ cho phép chuẩn bị nháp sau khi có giờ trống. Nếu khách hỏi thông tin trong khi đang xem nháp, chat ẩn nháp và hiển thị lại để xem trước khi cho xác nhận.
- Khi bật Agent, backend trả lời các câu hỏi rõ ràng về giá hoặc thời lượng của một dịch vụ bằng dữ liệu danh mục (`SERVICE_INFO`). Trường `lastServiceInquiry` giúp tra lại dịch vụ khi khách hỏi tiếp “Giá bao nhiêu?”. Việc tra cứu không chọn dịch vụ để đặt lịch.
- Vòng điều phối giới hạn 7 bước, 12 yêu cầu công cụ và 45 giây. Mỗi bước HTTP tới Agent có tối đa 14 giây hoặc thời gian còn lại. Python chia khoảng 12 giây giữa các nhà cung cấp. RAG có thời gian chờ đọc 15 giây. Mobile chờ API chat tối đa 60 giây.
- Trong cùng cuộc trò chuyện, mỗi bé có bản tóm tắt yêu cầu tư vấn gần nhất, tối đa ba phương án, thông tin kén ăn và thành phần cần tránh nhận ra từ nhãn hàng. Dữ liệu này tách khỏi hồ sơ chính thức. Khi đổi bé, Agent lấy bản tóm tắt của bé đang chọn. Mở cuộc trò chuyện mới để bắt đầu lại.
- JSON `booking_chat_sessions.state` lưu lựa chọn, ngân sách, thời lượng, nhân viên ưu tiên và các phương án gợi ý. Trong 7 tin gần nhất (gồm cả câu hỏi mới), Core bỏ câu trả lời `care_history` chứa ghi chú tự do của nhân viên trước khi gửi ngữ cảnh cho mô hình. Ngữ cảnh gồm lựa chọn đã kiểm tra và lịch theo `Asia/Ho_Chi_Minh`. Vòng gọi công cụ chỉ tồn tại trong lượt đang xử lý.
- Sửa yêu cầu làm nháp cũ mất hiệu lực trong lượt thành công. Web/mobile ẩn nháp khi yêu cầu lỗi, để khách gửi lại kiểm tra trước khi xác nhận. Các nút chọn bé/dịch vụ/giờ và phương án `PLAN` vẫn do Core xử lý.
- Sau `prepare_booking_draft`, dừng vòng LLM và trả thẻ nháp chuẩn. Chỉ action CONFIRM cho draftId hiện tại hoặc lời xác nhận rõ ràng của khách mới tạo lịch. Giữ kiểm tra lại giá/giờ, revision/requestId, chống trùng và tranh chỗ.
- Triệu chứng và yêu cầu thuốc đi qua luật hiện có trước Agent. Câu hỏi chăm sóc chỉ có một mục đích dùng nguyên câu trả lời đã kiểm tra từ công cụ. Các quy tắc keyword không phải kiểm định lâm sàng; Agent không chẩn đoán.

## Demo với hạn mức miễn phí

Dùng tài khoản khách có một bé. Trong cùng cuộc trò chuyện, thử lần lượt “Xin chào”, “Tắm vệ sinh bao nhiêu tiền?”, “Tìm giờ tắm sáng mai” và “Thế chiều mai thì sao?”. Core trả lời trực tiếp khi xác định được bé, dịch vụ và thời gian. Giờ trống luôn lấy từ lịch hiện tại. Nếu có lựa chọn, bấm thẻ giờ hoặc nhắn “1” để xem nháp. Chỉ xác nhận nếu muốn đặt lịch thật.

Trường `tools` của phản hồi cho biết Core đã làm gì. Mỗi `agent_step` là một bước gọi Agent, có thể thử nhiều nhà cung cấp. Với câu tìm giờ cụ thể, Core thu gọn danh mục và Agent bỏ công cụ mua sắm, gợi ý khi phù hợp. Các yêu cầu như tìm lại dịch vụ lần trước rồi chọn giờ theo nhiều điều kiện vẫn cần suy luận.

Để xem lượng dùng từ lần khởi động Agent gần nhất, chạy lệnh sau ở thư mục gốc.

```powershell
docker compose exec -T ai-agent python -c "import json, urllib.request; print(json.load(urllib.request.urlopen('http://localhost:8001/health'))['usageSinceStart'])"
```

`responses` đếm phản hồi mô hình, `tokens` cộng số token nhà cung cấp báo về. `lastRemainingTokens` và `lastRemainingRequests` là số dư trong header gần nhất nếu có. Các số này phụ thuộc cửa sổ giới hạn của từng nhà cung cấp. Hãy xem bảng quản lý tài khoản để đối chiếu toàn bộ hạn mức, bao gồm lượt dùng ở RAG hay ứng dụng khác.

Khi gặp HTTP 429, Agent chuyển sang nhà cung cấp tiếp theo và tạm bỏ qua bên đang giới hạn theo số giây trong `Retry-After`, mặc định 30 giây. `cooldownSeconds` báo thời gian chờ còn lại. Nếu bước đầu không gọi được Agent, Core trả `AGENT_BUSY` và hướng dẫn khách dùng chức năng tra cứu trực tiếp.

Core dùng Redis trong 10 phút cho câu trả lời có nguồn từ danh mục chăm sóc công khai. Khóa là mã băm theo câu hỏi và loài. Lịch trống, hồ sơ, bản nháp, lỗi và nội dung tư vấn cá nhân không được lưu trong bộ nhớ đệm này. Nếu Redis lỗi, Core hỏi RAG trực tiếp.

## Cấu hình

```dotenv
AI_AGENT_ENABLED=true
AGENT_PROVIDERS=groq,gemini,openrouter
AGENT_MODEL=openai/gpt-oss-120b
AGENT_GEMINI_MODEL=gemini-3.5-flash-lite
AGENT_OPENROUTER_MODEL=openrouter/free
GROQ_API_KEY=<khóa trên server>
GEMINI_API_KEY=<khóa trên server>
OPENROUTER_API_KEY=<khóa trên server>
INTERNAL_API_KEY=<khóa nội bộ dùng chung>
```

Docker đặt `AI_AGENT_URL=http://ai-agent:8001`; `/step` yêu cầu `X-Internal-Key`. `/health` báo riêng trạng thái cấu hình và model, không trả khóa. Healthcheck Docker xác nhận tiến trình phản hồi; status `ok` chỉ xác nhận cấu hình, còn provider được kiểm tra bằng live test.

```powershell
docker compose up -d --build ai-agent ai-recommendation ai-rag backend web
```

Đặt `AGENT_PROVIDERS=groq,gemini` nếu muốn giới hạn nơi nhận dữ liệu. Agent bỏ qua nhà cung cấp thiếu khóa. Từng nhà cung cấp được gọi có thể nhận tin nhắn gần đây, thông tin bé, danh mục và kết quả công cụ của lượt đó. Python che một số mẫu số điện thoại, email và UUID trong tin nhắn khách. Đây chỉ là lọc theo mẫu. Tránh nhập thông tin riêng tư. OpenRouter dùng bộ định tuyến miễn phí có mô hình thay đổi. Xem nhà cung cấp thực sự xử lý mỗi bước bằng `docker compose logs --tail 50 ai-agent`.

Khi tất cả nhà cung cấp lỗi, Core vẫn có thể hiện giá, giờ trống và phương án đã lấy được. Biểu mẫu đặt lịch hoạt động độc lập. `AI_AGENT_ENABLED=false` chuyển về luồng cũ.

## Kiểm thử

Chạy các bài kiểm thử Python từ thư mục gốc dự án.

```powershell
foreach ($service in 'ai-agent', 'ai-rag', 'ai-recommendation') {
    docker compose run --rm --no-deps $service python -m unittest discover -s tests -v
    if ($LASTEXITCODE) { throw "Kiểm thử $service thất bại" }
}
```

Khi Docker đang chạy, kiểm tra các luồng backend từ `services/backend`.

```powershell
.\mvnw.cmd '-Dtest=BookingAgentTest,BookingChatTest,BookingChatLanguageTest,ChatRecommendationsTest,AiServiceTriageTest,ClinicFaqTest,ChatProfileUpdateTest,ChatPetProfileTest,RecommendationServiceTest,RecommendationTest,AiDemoCorpusTest,AiExpandedCareRoutingTest,AiExpandedFaqCorpusTest,AiExpandedTriageCorpusTest,TriageClassifierTest,TriageConversationStoreTest' test
```

`BookingAgentTest` dùng lựa chọn công cụ có kiểm soát, kiểm tra quyền, giới hạn vòng lặp, RAG, chọn gợi ý, nháp và xác nhận với PostgreSQL trong Testcontainers. Các test chatbot luật cũ tắt Agent rõ ràng, không đại diện chất lượng LLM.

`LiveBookingAgentTest` chạy khi có `PETCARE_TEST_AGENT_URL`, đồng thời cần `PETCARE_TEST_RECOMMENDATION_URL` và `PETCARE_TEST_RAG_URL` trỏ tới Python thật đã cấu hình provider và khóa nội bộ `petcare_agent_test_key`. Core và dữ liệu khách/lịch nằm trong Testcontainers. Test kiểm tra lịch sử, ngày thay thế, nháp, xác nhận một lần, Recommendation và RAG có nguồn; không tạo booking cho khách thật. Kết quả LLM có thể thay đổi; kiểm thử chức năng không thay thế kiểm thử tải hoặc đánh giá dài hạn.

Các bài `LiveBookingAgentTest` bắt đầu cách nhau ít nhất một phút để giảm tranh chấp hạn mức. Một bài kiểm tra yêu cầu mua thức ăn và tắm cho mèo kén ăn, cần tránh thịt gà, với tổng ngân sách 500.000 đồng. Hai bài còn lại kiểm tra gợi ý dịch vụ, nguồn chăm sóc, đặt lại theo lịch sử và ngày thay thế. Nhà cung cấp vẫn có thể giới hạn số lần gọi hay số token. Cần kiểm thử tải riêng trước khi áp dụng cho lượng khách lớn.

Khi khách nói “nếu không có giờ thì tìm sáng ngày …”, hệ thống chỉ thử ngày thay thế đọc được trong khung đặt lịch 14 ngày khi lần tìm đầu không có kết quả. Nếu mô hình chọn hai dịch vụ trùng tên trong một lần gọi, Core yêu cầu làm rõ để tránh cộng phí hai lần.
