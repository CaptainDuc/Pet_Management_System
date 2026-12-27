# 04 · Ảnh hưởng toàn hệ thống và phạm vi Bước 4.2

**Kết luận triển khai** · Dữ liệu cho gói phẳng tương thích với schema hiện hành. Trước khi bán cần giải quyết trùng thao tác và nhận diện ý định. Không có nhu cầu thay trọng số, công thức điểm hoặc thuật toán EMA. Đây là danh sách thay đổi dự kiến, chưa sửa bất cứ tệp sản phẩm nào.

Quy ước đường dẫn bên dưới để tra tệp chính xác

|Tiền tố|Thư mục|
|---|---|
|J/|`services/backend/src/main/java/com/petcare/platform/`|
|A/|`services/backend/src/main/java/com/petcare/platform/ai/service/`|
|T/|`services/backend/src/test/java/com/petcare/platform/`|
|M/|`services/backend/src/main/resources/db/migration/`|
|W/|`web/src/`|
|P/|`services/payment-service/src/main/java/com/petcare/payment/`|

## Phạm vi sửa dự kiến nếu triển khai phương án A

|Phần việc|Tệp dự kiến thay đổi|Lý do và cách nghiệm thu|
|---|---|---|
|Danh mục và Flyway|Nếu seed có phiên bản, đề xuất tệp mới `M/V48__expand_care_service_catalog.sql` **chỉ khi 48 còn trống**. Có thể dùng CRUD Owner khi chỉ cấu hình một cơ sở.|Chọn một nguồn, không seed lại mục đã tạo qua Admin. So tên chuẩn hóa, ID, giá, nhóm, tập con và bản ghi chủ đã sửa. Không sửa V14–V47, không dùng ID mô phỏng như ID production. Không tạo file SQL migration trong 4.1.|
|Bảo vệ dữ liệu|`J/servicecatalog/domain/CareService.java`, `J/servicecatalog/service/CatalogService.java`, `J/servicecatalog/repository/CareServiceRepository.java`|Tập trung ánh xạ thay thế có hướng và xung đột hai chiều. Kiểm tra tạo/sửa gói, thứ tự chọn, hai lẻ trùng việc, cấm gói lồng, con tắt, tự chứa và gói trùng thành phần. Dùng khóa nhất quán khi sửa đồng thời.|
|Hợp đồng chống trùng|`J/servicecatalog/dto/ServiceResponse.java`, `J/ai/dto/Recommendation.java`, `A/RecommendationService.java`|Nếu cần truyền tập ID xung đột, thêm trường tương thích với client cũ, cập nhật cả hai ánh xạ. Tránh dùng trường covered thay cho “cấm làm cùng”, vì như vậy dễ cho phép thay sai dịch vụ. Không suy phạm vi từ tên.|
|Sinh phương án và xác minh|`ai/recommendation/main.py`, `A/RecommendationValidator.java`|Với ID tách biệt hoàn toàn không cần sửa để tăng số gói. Khi cho phép các biến thể tắm, phải kiểm tra tương thích của cả gói và lẻ bù trước minima ở cả hai phía. Từ chối baseline mâu thuẫn để khách chọn lại. Gửi cùng tập xung đột do Java dựng. Giữ score/tie-break.|
|Chat, báo giá, Agent|`A/BookingChatSelection.java`, `A/ChatRecommendations.java`, `A/BookingChatService.java`, `A/ClinicFaq.java`, `ai/agent/main.py`|Ưu tiên tên đủ và bí danh được duyệt, tách đích danh khỏi so gói, giữ những nhu cầu còn mơ hồ. Agent dùng ID trả bởi catalog, không đổi thứ tự. Khi alias chỉ do Java xử lý và Agent không cần payload mới, giữ prompt tương thích.|
|Admin/Owner và Web|`W/pages/dashboard/OwnerDashboard.jsx`, `W/components/bookingSelection.js`, `W/components/BookingWizard.jsx`, `W/App.jsx`|Cảnh báo tên và bước trùng, phân biệt bước thực với dịch vụ đã được phủ, cho thấy phần bổ sung và giá gói. Kiểm tra thông báo khi đổi dịch vụ, không tự bỏ lựa chọn chính xác.|
|Mobile|`mobile/app/(customer)/booking.js`, `mobile/app/(customer)/chat.js`|Dùng chung helper chọn dịch vụ, hiện lý do không thể kết hợp và yêu cầu xác nhận. Chat cần sửa nếu thêm loại câu hỏi/thẻ không biểu diễn được bằng choices cũ. Không bắt buộc thêm UI feedback để hiển thị dịch vụ mới.|
|Tài liệu vận hành|`docs/care-services.md`, `docs/recommendations.md`, `docs/booking-chat.md`, `docs/booking-agent.md`, `docs/api-contracts.md`|Chỉ cập nhật theo phạm vi, thời gian và giá đã duyệt. Nêu rõ nghĩa included/covered và quy tắc xử lý phiên cũ.|

Nếu chỉ thêm qua Owner với những mục không xung đột, thao tác dữ liệu có thể không cần sửa code. B đầy đủ có xung đột đã tái hiện trong [05](05-catalog-simulation.md). Không coi CRUD thành công là nghiệm thu đủ. Hướng B sau này còn phải xét `J/servicecatalog/dto/CreateServiceRequest.java`, `J/servicecatalog/controller/ServiceCatalogController.java`, `A/RecommendationRequestIdentity.java`, `A/RecommendationTrackingService.java` và DTO/phiên bản API để khóa ý định vào request và snapshot.

## Các đường tích hợp phải kiểm thử hồi quy

Các tệp dưới đây là điểm kiểm tra, chỉ sửa khi thay đổi hợp đồng hoặc kiểm thử phát hiện sai lệch.

|Phân hệ và tệp|Hành vi, ảnh hưởng và yêu cầu|
|---|---|
|Admin API · `J/servicecatalog/controller/ServiceCatalogController.java`, `J/servicecatalog/dto/CreateServiceRequest.java`, `J/servicecatalog/repository/ServiceCategoryRepository.java`|GET `/api/v1/services` active, tìm theo tên, mặc định 20 và tối đa 50 mỗi trang. Ghi cần `service:write`. DTO giá ≥0, phút ≥5, service siết bội 15 tới 210. Nhận diện nhóm qua tên chứa “combo”, gói phải có con active khác nhau, yêu cầu bác sĩ tương thích. Không thể tắt con đang ở gói active. Không có trường code, alias hay điều kiện pet.|
|Booking · `J/booking/service/BookingService.java`, `J/schedule/service/ScheduleService.java`, `J/schedule/service/SlotWindow.java`, `J/staff/repository/StaffRepository.java`, `J/staff/service/StaffService.java`|Tìm lịch và tạo booking gọi selection. Tổng dùng getBasePrice và getDurationMinutes theo ID bán. SEQUENTIAL chia cửa sổ liên tiếp, xem nhân sự đủ kỹ năng cho từng mục hoặc bác sĩ theo role. PER_ITEM dùng các mốc riêng. Kiểm tra gói có kỹ năng cho chính ID gói, đủ số slot 15 phút và không đè lịch pet. Có ứng viên chưa bảo đảm có lịch.|
|Hóa đơn, thanh toán · `J/invoice/service/InvoiceService.java`, `J/booking/service/BookingPaymentLedger.java`, `J/common/internal/InternalPayableController.java`, `P/controller/PaymentController.java`, `P/service/OrderService.java`|Giữ unit_price của booking item và tổng sau ưu đãi. Invoice dùng các dòng đã đặt. Payment lấy payable từ backend, đối chiếu số tiền của order mở. Không tính lại từ giá đang bán, không tạo khoản thu cho con. Kiểm thử đổi giá sau đặt, trả một phần, retry và mã giảm giá.|
|Lịch sử và pet · `J/pet/service/PetService.java`, `J/pet/domain/Pet.java`, `J/pet/dto/CreatePetRequest.java`|careHistory nối services lấy tên hiện hành theo UUID. Đổi tên có thể đổi nhãn khi đọc lịch sử. Không đổi nghĩa UUID cũ. Chỉ COMPLETED thành History. Giữ dòng tắt để tra đơn, đặt lại phải xác nhận mục thay thế. Không cộng lịch sử gói cho con.|
|Luồng AI · `J/ai/controller/RecommendationController.java`, `A/RecommendationWorkflow.java`, `A/RecommendationRouting.java`, `A/RecommendationCore.java`, `A/RecommendationClient.java`, `ai/recommendation/adaptive.py`|DIRECT gọi workflow, `/options` chỉ có lẻ. Java gửi catalog mỗi lần, V2 mới gửi weights. Nhiều đối tượng, truy cập lazy con và prompt dài hơn. Đo truy vấn, byte payload, latency và timeout trước khi tối ưu. Không cắt bớt pool trước minima.|
|Chat · `A/ChatRecommendationWorkflow.java`, `A/ChatPlan.java`, `A/BookingChatLanguage.java`|Các lần gọi trong một lượt chat có thể gộp lựa chọn bằng planId theo pet và giới hạn tương ứng. generated_rank có thể khác offered_rank. Khi chọn, kiểm lại ID, tên, giá, thời lượng, con và phiên. Đổi thành phần phải báo CHAT_CHANGED và gợi ý lại.|
|RAG · `A/AiService.java`, `ai/rag/main.py`, `ai/rag/routine_care.json`|Catalog trong RAG là nội dung chăm sóc demo, FAQ và truy hồi nguồn, không thấy đồng bộ bảng services để làm bảng giá. `ClinicFaq.serviceDetail/priceQuote` dùng dịch vụ hiện hành. Không nhúng giá thử vào kho tri thức. Kiểm thử câu hỏi chăm sóc, giá và “spa” để tránh chuyển sai sang sản phẩm.|
|Web · `W/api/clinic.js`, `W/components/BookingChat.jsx`, `W/components/useRecommendationExposure.js`, `W/components/useRecommendationFeedback.js`, `W/components/RecommendationFeedback.jsx`|Trang chủ và Owner lấy listAllServices. Web có hàm API trực tiếp nhưng nơi dùng feedback quan sát được là Chat, nhận thẻ, gửi DISPLAYED, PLAN có định danh và lý do. Kiểm tra thẻ dài, thứ tự, mất kết nối, double click và hiển thị đủ 30 mục qua hai trang.|
|Mobile · `mobile/app/(customer)/dashboard.js`, `mobile/app/(customer)/booking.js`, `mobile/app/(customer)/chat.js`|Dashboard lấy size=50, booking dùng loadAll và nhập helper Web. Chat gửi choiceId, chưa thấy luồng feedback V2 riêng. Thử tên dài, lựa chọn cũ, mở lại chat. Không kết luận kiểm thử thiết bị từ phân tích mã.|
|Tracking · `A/RecommendationTrackingService.java`, `J/ai/repository/RecommendationTrackingRepository.java`, `J/ai/domain/RecommendationTracking.java`|V47 giữ model, mode, trọng số, mốc so sánh, số ứng viên và snapshot của phương án, tối đa 3 mỗi request. Không lưu toàn bộ pool hoặc phiên bản luật. Retry cũ phải trả snapshot. Nếu cần tái dựng quyết định theo luật mới thì phiên bản hóa đầu vào, không ghi đè snapshot cũ.|
|Feedback và preference · `A/RecommendationInteractions.java`, `A/FeedbackPolicy.java`, `A/RecommendationFeedbackService.java`, `A/PreferenceCalculator.java`, `J/ai/repository/RecommendationPreferenceRepository.java`|Không reset hồ sơ. Chỉ feedback hợp lệ của option đã chọn mới học. Recheck ownership, cửa sổ, retry và một revision cho một phản hồi. Nhiều lựa chọn không phải nhiều lần cập nhật.|
|Products và mixed · `A/ProductRecommendationService.java`, `A/ChatRecommendations.java`, `ai/recommendation/products.py`|Products độc lập. Mixed chạy MIXED_V1, xét từng phương án dịch vụ trả về, trừ đúng một lần rồi gợi ý sản phẩm trong phần còn lại. Chỉ xét các gói lọt Top 3 nên không đảm bảo tối ưu toàn cục. Giá dịch vụ cần nguyên đồng cho longValueExact. Python nhận diện grooming bằng từ tắm/tỉa/spa/grooming sau chuẩn hóa. Tên thương mại đơn thuần có thể mất ngữ cảnh. Thanh toán hai phần riêng.|

### Biên API cần giữ ổn định

|Điểm vào|Kiểm tra khi đổi danh mục|
|---|---|
|GET `/api/v1/services`, GET `/api/v1/ai/recommendations/options`|Đủ trang cho mọi dịch vụ đang bán. API thứ hai chỉ trả lẻ đủ điều kiện, dự kiến 10 → 18 nếu toàn bộ B được duyệt.|
|POST `/api/v1/ai/recommendations` → POST nội bộ `/recommend`|Giữ serviceIds, requestId, budget, maxDurationMinutes và priority. Không gửi ID combo vào serviceIds yêu cầu. Phản hồi công khai tiếp tục có recommendations dù kết quả nội bộ V2 là options.|
|POST `/api/v1/ai/booking-chat`|Duy trì choiceId, kiểm tra conversation, revision và liên kết lựa chọn theo phương án đã thực sự đưa ra. Bộ luật và Agent phải giải quyết cùng yêu cầu theo cùng catalog. Java lấy ưu tiên thực tế từ tin nhắn người dùng.|
|POST `/api/v1/ai/recommendations/{recommendationId}/events` và `/feedback` dưới cùng ID|Kiểm tra DISPLAYED và SELECTED theo optionId. Lý do hợp lệ chỉ gồm LOW_PRICE, SHORT_DURATION, FAMILIAR_SERVICE. Không cho gửi phản hồi giả dựa trên vị trí thẻ.|
|POST `/api/v1/ai/recommendations/products` → `/recommend-products`|Không truyền trọng số EMA dịch vụ vào hợp đồng sản phẩm. Kiểm thử tên mới có và không có từ khóa grooming.|

## Kiến trúc với EMA

```mermaid
flowchart LR
  W["Web hoặc Mobile"] --> D["DIRECT hoặc Booking Chat"]
  D --> R["Luật hoặc công cụ Agent"]
  D --> K["RecommendationCore"]
  R --> K
  C["Catalog và lịch sử COMPLETED"] --> K
  P["Preference theo chủ và pet"] --> U["Routing V1 hoặc V2"]
  U --> K
  K --> F["FastAPI sinh, lọc và xếp hạng"]
  F --> V["Java kiểm tra toàn pool và Top 3"]
  V --> T["Tracking snapshot và offered"]
  T --> O["Hiển thị và lựa chọn"]
  O --> B["Kiểm tra giá, lịch và tạo booking"]
  B -->|Hoàn tất| C
  O -->|Lý do hợp lệ| E["Feedback và EMA"]
  E --> P
  T -->|Mixed V1| M["Sản phẩm trong phần ngân sách còn lại"]
```

## Rủi ro chặn phát hành và phép thử

|Nguy cơ|Ca thử và điều kiện chấp nhận|
|---|---|
|Trùng việc hoặc tính tiền hai lần|Thử cả hai thứ tự S04/S10, S05/S11, L02+C02, S01+C01. Buộc xác nhận lựa chọn duy nhất. C02 riêng tạo một mục tính phí 240.000 với dữ liệu thử. Không thu thêm cho ba con.|
|Thời lượng sai và quá ngân sách|C02 dài 60 cần bốn slot liên tiếp, từ chối khi thiếu. Thử trần đúng bằng giá, thấp hơn một đồng và thiếu một phút. Booking phải báo lại khi giá thay đổi. Mixed tổng không vượt trần.|
|Chat sai ngữ nghĩa|Bộ `BookingChatSelection.mentions` thực tế trả 3 lựa chọn cho “tắm” trên B và chỉ nhận rõ S04 trong “tắm và cắt móng”. Không được mất nhu cầu tắm. “Fresh Care” và “chăm sóc bàn chân” chưa nhận. “Combo tắm, tai và móng” nhận đúng C02. Cần alias và hỏi lại, không để “tắm dưỡng lông” rơi về S01 hoặc L01.|
|Mất tương thích và sai History|Thử đặt lại S03 tắt, đọc đơn S04 cũ, replay trước/sau sửa gói, chat Mobile cũ, hai pet cùng chủ. Không backfill lịch sử giả, không học từ retry hay mixed.|
|Hai engine lệch hoặc quá nhiều ứng viên|So sánh count, minima, Top 3, lý do, extraServices và raw cho cả V1/V2 kể cả rỗng. Theo dõi P95 end-to-end, số truy vấn và payload. Có tối đa 13 ứng viên theo cấu trúc B, chưa cần ghép nhiều gói.|
|Mức giá hoặc dịch vụ chưa đủ điều kiện|Chưa có giá vốn, định mức C02 hoặc xác nhận kỹ năng. Kiểm chứng với cơ sở trước bật. Hoàn tác nghiệp vụ bằng ngừng bán gói trước con, giữ UUID, hóa đơn và bằng chứng cũ.|

**Tệp test nên mở rộng** · `ai/recommendation/tests/test_recommendation.py`, `ai/recommendation/tests/test_recommend_api.py`, `ai/recommendation/tests/test_products.py`, `T/ai/service/RecommendationContractTest.java`, `T/ai/service/DirectRecommendationIntegrationTest.java`, `T/ai/service/ChatRecommendationsTest.java`, `T/ai/service/ChatRecommendationIntegrationTest.java`, `T/integration/BookingChatTest.java`, `T/integration/MultiServiceBookingTest.java`, `W/components/bookingSelection.test.js` và `W/components/recommendation.test.js`. Đối chiếu thêm `scripts/check-multi-service-runtime.mjs` và `scripts/check-mobile-booking-android.cjs` trên môi trường thử. Đây là kế hoạch hồi quy 4.2, không phải các bài đã chạy ở 4.1.
