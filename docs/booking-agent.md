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

Core cung cấp danh mục, hồ sơ hiện tại và tham chiếu ngắn p/s/t. Core ánh xạ từng đối số về ID rồi kiểm tra quyền. Agent chỉ gọi nhà cung cấp tiếp theo khi bước hiện tại thất bại hoặc nhận kết quả thiếu, sai cấu trúc hay gọi sai công cụ. Nhà cung cấp cuối có thể thử lại một lần khi gặp HTTP 429 và còn thời gian. Agent và RAG có thể dùng chung hạn mức Groq.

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
- JSON `booking_chat_sessions.state` lưu lựa chọn, ngân sách, thời lượng, nhân viên ưu tiên và các phương án gợi ý. Trong 12 tin gần nhất, Core bỏ câu trả lời `care_history` chứa ghi chú tự do của nhân viên trước khi gửi ngữ cảnh cho mô hình. Ngữ cảnh gồm lựa chọn đã kiểm tra và lịch theo `Asia/Ho_Chi_Minh`. Vòng gọi công cụ chỉ tồn tại trong lượt đang xử lý.
- Sửa yêu cầu làm nháp cũ mất hiệu lực trong lượt thành công. Web/mobile ẩn nháp khi yêu cầu lỗi, để khách gửi lại kiểm tra trước khi xác nhận. Các nút chọn bé/dịch vụ/giờ và phương án `PLAN` vẫn do Core xử lý.
- Sau `prepare_booking_draft`, dừng vòng LLM và trả thẻ nháp chuẩn. Chỉ action CONFIRM cho draftId hiện tại hoặc lời xác nhận rõ ràng của khách mới tạo lịch. Giữ kiểm tra lại giá/giờ, revision/requestId, chống trùng và tranh chỗ.
- Triệu chứng và yêu cầu thuốc đi qua luật hiện có trước Agent. Câu hỏi chăm sóc chỉ có một mục đích dùng nguyên câu trả lời đã kiểm tra từ công cụ. Các quy tắc keyword không phải kiểm định lâm sàng; Agent không chẩn đoán.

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

Khi tất cả nhà cung cấp lỗi, Core vẫn có thể hiện giá, giờ trống và phương án đã lấy được. Nếu chưa có kết quả, API báo lỗi để khách thử lại. Biểu mẫu đặt lịch hoạt động độc lập. `AI_AGENT_ENABLED=false` chuyển về luồng cũ.

## Kiểm thử

Chạy các bài kiểm thử Python từ thư mục gốc dự án.

```powershell
foreach ($service in 'ai-agent', 'ai-rag', 'ai-recommendation', 'ai-vision') {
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

## Kết quả kiểm tra local ngày 13/12/2026

Sau khi nâng cấp Agent, 157 bài backend, 49 bài Python cho Agent, RAG và Recommendation cùng 4 bài tích hợp trực tiếp đã đạt. Dữ liệu lịch và hồ sơ của các bài tích hợp nằm trong Testcontainers. Đợt kiểm tra đã ghi nhận Gemini trả lời tiếp khi Groq báo HTTP 429. Cả ba nhà cung cấp đều qua bài gọi công cụ tra giá với dữ liệu giả lập. Trên web, kiểm tra thêm câu hỏi về mèo cào sofa và bảo quản pate đã mở, kèm đường dẫn nguồn.

### Lần kiểm tra trước khi nâng cấp Agent

- 149 bài backend, 46 bài Python của bốn dịch vụ AI và 15 bài web đều đạt. Các ca mô phỏng lỗi gồm phản hồi bị ngắt giữa chừng, gọi lặp công cụ, dịch vụ gợi ý không phản hồi và dữ liệu sản phẩm không hợp lệ.
- Đối chiếu PostgreSQL với 40 câu mẫu có dấu và 40 câu không dấu cho kết quả đúng cả mã tài liệu, nội dung lẫn nguồn. Bài kiểm tra chạy với khóa mô hình bị vô hiệu hóa. Xem [cách kiểm tra danh mục](ai-triage-release.md).
- Các bài kết nối Groq và RAG đã kiểm tra so sánh phương án, trả lời có nguồn FDA, đặt lại theo lịch sử và xác nhận không trùng trong Testcontainers.
- Trình duyệt ở 320, 390 và 1440 px hiển thị khung nhập và lời chào. Luồng hỏi thời lượng rồi hỏi giá, tìm patê, xác nhận loài cho hồ sơ cũ, hỏi về bao bì và tra liên hệ đã chạy trên web. Expo Web đã kiểm tra mở chat và gửi câu hỏi. Chưa kiểm thử thiết bị Android hoặc iOS thật trong đợt này.
- Kiểm thử chỉ xác nhận luồng xử lý và tính nhất quán với dữ liệu mẫu. Đợt này chưa đánh giá tải đồng thời hoặc xác nhận nội dung lâm sàng.

## Kết quả kiểm tra local ngày 12/12/2026

- 10 bài Python và 58 bài backend cho Agent, chatbot cũ, Recommendation và triage đều qua. Sau chỉnh câu trả lời hiển thị, 7 bài Agent được chạy lại và đều qua.
- 2 bài `LiveBookingAgentTest` cùng chạy qua với Groq và các dịch vụ Python thật: Recommendation/RAG có nguồn FDA; tra lịch sử, thử ngày thay thế, chuẩn bị nháp và xác nhận đúng một booking. Dữ liệu nghiệp vụ của các bài này nằm riêng trong Testcontainers.
- Web gọi Agent thật, hiển thị phương án có giá/thời lượng, chọn PLAN và tiếp tục hỏi ngày; kiểm tra ở 1440/390/320 px. Hỏi RAG sau khi chọn phương án vẫn giữ nguồn; giả lập một lỗi 503 rồi gửi lại thành công. Số booking của tài khoản kiểm thử trên local giữ nguyên trước/sau.
- Mobile export web bằng Expo thành công; web preview hiển thị nguồn từ phản hồi RAG thật và mở đúng liên kết FDA, vùng chạm tối thiểu 48 px. Chưa kiểm tra bản nâng cấp trên Android/iPhone thật. Không đánh giá tải đồng thời hoặc chất lượng toàn bộ câu hỏi tiếng Việt trong lần kiểm tra này.
