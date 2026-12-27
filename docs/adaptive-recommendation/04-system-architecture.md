# 04. Kiến trúc hệ thống và luồng xử lý

## 4.1. Vị trí của phân hệ gợi ý

Khi một khách hàng hỏi cách đáp ứng nhu cầu trong ngân sách đã định, ba quyết định thuộc ba thành phần khác nhau. Backend Java xác định dữ liệu nào được phép dùng. Dịch vụ Python tính và sắp thứ tự các phương án. Khách hàng quyết định có chọn, giải thích lý do và tiếp tục đặt lịch hay không.

![Kiến trúc tổng thể Pet Care](diagrams/01-pet-care.svg)

*Hình 4.1. Các thành phần chính của Pet Care và một số tuyến trao đổi dữ liệu. [Mã Mermaid](diagrams/01-pet-care.mmd).*

Sơ đồ sử dụng các cổng dịch vụ trong `docker-compose.yml`. Hai hình trụ PostgreSQL nghiệp vụ và `pet_rag` biểu diễn hai cơ sở dữ liệu trên cùng dịch vụ `backend-postgres`. Đường nét đứt biểu diễn khả năng gọi nhà cung cấp mô hình theo cấu hình. Sơ đồ lược bỏ các cuộc gọi hỗ trợ giữa dịch vụ, chẳng hạn đối soát với backend.

| Tầng | Trách nhiệm và căn cứ trong kho mã |
|---|---|
| Ứng dụng khách | Web React qua Nginx ở `web/nginx.conf`. Mobile Expo/React Native cấu hình API trong `mobile/src/api/client.js` và dùng Booking Chat trong `mobile/app/(customer)/chat.js`. |
| Cổng API | `services/api-gateway/src/main/resources/application.yml` định tuyến thanh toán, đơn hàng, webhook và thông báo tới dịch vụ tương ứng. Các API gợi ý và hội thoại đến backend. |
| Nghiệp vụ | `services/backend` quản lý người dùng, thú cưng, danh mục, đặt lịch và dữ liệu gợi ý. Spring Security xác định khách và kiểm tra quyền. PostgreSQL lưu lựa chọn và hồ sơ. Redis hỗ trợ một số luồng hội thoại khác, ví dụ `TriageConversationStore`. |
| Xử lý thông minh | `ai/recommendation/main.py` xử lý dịch vụ và sản phẩm qua hai điểm vào riêng. `ai/agent/main.py` nhận ngữ cảnh cho một bước hội thoại. `ai/rag/main.py` truy xuất kiến thức để trả lời câu hỏi. |
| Giao dịch và thông báo | `services/payment-service` và `services/notification-service` có các cơ sở dữ liệu riêng. RabbitMQ chuyển các sự kiện, chẳng hạn kết quả thanh toán đến `PaymentCompletedListener` và sự kiện đặt lịch đến `BookingEventListener`. |

Đường đi của một lượt gợi ý dịch vụ không yêu cầu tạo lịch hay thanh toán. Trong Booking Chat, chỉ sau khi có bản nháp và thao tác xác nhận hợp lệ, `BookingChatService.confirm` mới kiểm tra lại tình trạng chỗ, giá và nội dung trước khi gọi `bookings.create`. Thao tác chọn gói có thể diễn ra sớm hơn nhiều bước.

## 4.2. Ranh giới xử lý trong Recommendation

![Các thành phần của Adaptive Recommendation](diagrams/02-adaptive.svg)

*Hình 4.2. Hai kênh yêu cầu cùng sử dụng lõi gợi ý và hồ sơ theo thú cưng. [Mã Mermaid](diagrams/02-adaptive.mmd).*

Các lớp Java của phân hệ nằm trong `services/backend/src/main/java/com/petcare/platform/ai/`. Hình 4.2 thể hiện phụ thuộc về dữ liệu. Thời điểm ghi trong mỗi kênh được mô tả riêng ở Hình 4.5 và 4.6.

- **Đầu vào.** Các bộ điều khiển lấy mã khách từ `UserPrincipal`. API gợi ý dịch vụ, tương tác và Booking Chat yêu cầu vai trò `CUSTOMER` cùng quyền `booking:create`. `RecommendationService` đối chiếu chủ của thú cưng đang hoạt động, lấy các dịch vụ đủ điều kiện và lịch sử chăm sóc của thú cưng.
- **Quyết định.** `RecommendationCore.prepare` thu thập dữ liệu và gọi `RecommendationRouting.select`. `generate` gửi dữ liệu qua `RecommendationClient` tới FastAPI. Đối với `/recommend`, Python nhận nhu cầu, danh mục, tập dịch vụ từng dùng, giới hạn, phiên bản, yêu cầu thông tin kiểm chứng và trọng số khi dùng V2. Việc xác định danh tính khách, truy cập hồ sơ và cập nhật sở thích diễn ra ở Java.
- **Đối chiếu.** `RecommendationValidator.validate` dựng lại tập hợp lệ từ đầu vào, đối chiếu giá và phút tham chiếu, số ứng viên, cực tiểu, thứ tự và nội dung từng kết quả. Nhờ vậy Java phát hiện được trường hợp Python trả ba phương án hợp lệ nhưng xếp sai, hoặc bỏ mất phương án tốt hơn.
- **Ghi nhận.** `RecommendationTrackingService` phân biệt phương án đã sinh với phương án cuối cùng được gửi. `RecommendationFeedbackService` chỉ cập nhật khi có phản hồi rõ ràng đáp ứng chính sách. Nhánh sản phẩm dùng `ProductRecommendationService` và `/recommend-products`. Yêu cầu kết hợp dùng V1 cho phần dịch vụ rồi xét sản phẩm trong ngân sách còn lại của từng phương án.

## 4.3. Tác nhân và tiến trình gợi ý

![Các trường hợp sử dụng](diagrams/03-use-cases.svg)

*Hình 4.3. Các trường hợp sử dụng chính của khách hàng. [Mã Mermaid](diagrams/03-use-cases.mmd).*

Hình dùng hình bầu dục cho hành động và đường có nhãn để biểu thị điều kiện liên quan. Khách có thể nhận kết quả trực tiếp hoặc qua hội thoại. Agent chỉ tham gia một số lượt chat. Việc giải thích lý do là tùy chọn và độc lập với việc khách có tiếp tục đặt lịch hay không.

![Quy trình kiểm tra, sinh ứng viên và xếp hạng](diagrams/04-recommendation-flow.svg)

*Hình 4.4. Quy trình cho yêu cầu mới có theo dõi. [Mã Mermaid](diagrams/04-recommendation-flow.mmd).*

`generate_plans` trong `ai/recommendation/main.py` lấy phương án gồm các dịch vụ lẻ làm mốc, sau đó lần lượt xét từng combo có thành phần hợp lệ và bao phủ ít nhất một nhu cầu. Mỗi combo chỉ đi kèm các dịch vụ lẻ còn thiếu. Có tối đa một combo trong mỗi phương án. Hệ thống loại trùng theo mã dịch vụ, lọc theo phút và ngân sách trước khi tính cực tiểu, chấm điểm trên toàn bộ ứng viên còn lại rồi lấy tối đa ba. Kết quả rỗng có thể hợp lệ. Trong trường hợp đó, số ứng viên bằng 0, hai cực tiểu đều trống và thông báo giải thích giới hạn.

## 4.4. Yêu cầu trực tiếp

![Trình tự gợi ý trực tiếp](diagrams/05-direct.svg)

*Hình 4.5. Luồng DIRECT cho yêu cầu có theo dõi, kể cả gửi lại thành công. [Mã Mermaid](diagrams/05-direct.mmd).*

`RecommendationWorkflow.recommend` dùng `Propagation.NEVER` để ngăn một giao dịch bên ngoài bao trùm cả lượt. Hai `TransactionTemplate` lần lượt đọc và ghi.

1. Trong giao dịch chỉ đọc, Java kiểm tra thú cưng, lập định danh và tra kết quả cũ. Nếu khớp, hệ thống chỉ lấy các phương án có `offeredRank` theo thứ tự đã gửi. Cùng khóa nhưng nội dung khác dẫn tới `409 REQUEST_ID_CONFLICT`.
2. Với yêu cầu mới, Java gọi Python và kiểm chứng bên ngoài giao dịch. `RecommendationClient` đặt giới hạn kết nối 3 giây, đọc 5 giây. Lỗi liên lạc hoặc kết quả sai hợp đồng dẫn tới lỗi dịch vụ 503. Java không dùng phép tính kiểm chứng làm phương án trả thay thế.
3. Trong giao dịch ghi, Java kiểm tra lại chủ và trạng thái thú cưng bằng khóa chia sẻ, vì dữ liệu có thể đổi khi Python xử lý. `recordGeneratedAndOffered` chỉ ghi các thứ hạng nếu vừa tạo yêu cầu. Nếu có hai tác vụ cùng khóa, cơ chế duy nhất trong PostgreSQL quyết định bản ghi được giữ.

Có một ngoại lệ tương thích. Khi `budget` có hơn hai chữ số thập phân có nghĩa sau khi bỏ các số 0 tận cùng, đồng thời thiếu cả `requestId` và `priority`, quy trình dùng `untrackedV1`. Kết quả này thiếu mã theo dõi để gửi sự kiện hoặc phản hồi. Nếu có một trong hai trường trên, độ chính xác vượt mức dẫn đến `400 INVALID_BUDGET_PRECISION`. Một yêu cầu thông thường thiếu `requestId` vẫn có thể được theo dõi bằng khóa mới do máy chủ sinh.

## 4.5. Booking Chat

![Hai lượt hội thoại gợi ý và chọn phương án](diagrams/06-booking-chat.svg)

*Hình 4.6. Hai giao dịch độc lập cho lượt gợi ý theo luật và lượt PLAN. [Mã Mermaid](diagrams/06-booking-chat.mmd).*

Mỗi lần gọi `BookingChatService.turn` mở một giao dịch và giữ khóa cập nhật trên dòng phiên, kể cả trong thời gian chờ dịch vụ ngoài. Cách này duy trì thứ tự xử lý của một phiên nhưng có thể làm tăng thời gian chờ cho yêu cầu đồng thời. Tại nhánh gợi ý, các mã và kết quả của từng lần gọi được `ChatRecommendationWorkflow.Turn` giữ trong bộ nhớ trước khi chốt lượt.

Khi `finish` chạy, Java kiểm tra lại thú cưng, lưu kết quả từng lần gọi, kể cả lần không có ứng viên, rồi đánh dấu những thẻ `PLAN` thực sự gửi đi. Thứ hạng đề xuất tính riêng theo từng mã gợi ý. Khi gộp các kết quả dịch vụ theo cùng thú cưng và giới hạn, `serviceChoices` duyệt lượt gọi gần nhất trước và loại trùng theo `planId`. Vì vậy số phương án đã sinh có thể lớn hơn số thẻ khách nhận.

Ở lượt sau, `ChatPlan.resolve` đối chiếu thẻ trong phản hồi cuối, phiên, phiên bản và thú cưng. Với thẻ có theo dõi, `verify` còn đối chiếu mã phương án, hạng đề xuất, giá, tên, thời lượng và thành phần đang có. `recordChatSelection` tham gia chính giao dịch chọn phương án. Nếu chọn thành công, chat có thể hỏi ngày, giờ hoặc chuẩn bị bản nháp. `PLAN` không kích hoạt EMA. Thẻ cũ hoàn toàn thiếu dữ liệu theo dõi có nhánh `selectLegacy` riêng. Một thẻ thiếu một phần dữ liệu bắt buộc sẽ bị từ chối.

## 4.6. Agent và tra cứu tri thức

![Lời gọi công cụ gợi ý từ Agent](diagrams/07-agent.svg)

*Hình 4.7. Trình tự một lượt có công cụ recommend_services. [Mã Mermaid](diagrams/07-agent.mmd).*

`AgentClient.step` gọi `/step`. Lớp Java `BookingChatService` điều phối tối đa 7 vòng, tối đa 12 lần xử lý công cụ với mốc thời gian 45 giây cho vòng lặp. Đây là các ngưỡng kiểm soát trong mã. Độ trễ toàn yêu cầu còn phụ thuộc các bước trước, sau và thời gian chờ khóa.

Đối với `recommend_services`, Java giải mã tham chiếu, kiểm tra trường cho phép, chủ thú cưng, dịch vụ lẻ, ngân sách và thời lượng. Một `priority` do mô hình đề nghị phải thuộc tập giá trị hợp lệ, nhưng ưu tiên thực sự được `ChatRecommendations.priority` xác định từ chính tin nhắn hiện tại. `serviceProjection` chỉ đưa vào bản rút gọn các mã dịch vụ, tên, tổng giá, phút và lý do. Java giữ quyền dựng thẻ từ kết quả đã kiểm chứng. Danh sách công cụ của Agent không có thao tác gửi phản hồi để học.

Khi lần gọi Agent đầu tiên gặp lỗi 503, nhánh `AGENT_BUSY` đọc lại phiên đã khóa trước khi lưu lời báo bận. Nếu lỗi xảy ra ở vòng sau và đã có một số kết quả hợp lệ, mã có thể hiển thị lại các lựa chọn đã kiểm tra. Hình 4.7 mô tả thiết kế khi có nhà cung cấp. Trong kiểm thử tích hợp ghi ở `logs/bao-cao-2.8.md`, phần suy luận của nhà cung cấp dùng dữ liệu giả lập.

Tra cứu kiến thức là một luồng khác. Trong `ai/rag/main.py`, `query_rag` có nhánh `pet_care` chọn từ tập tài liệu chăm sóc giới hạn. Nhánh truy xuất vectơ dùng `_search`, dựng ngữ cảnh và trả thông tin nguồn khi có câu trả lời. Điểm tương đồng khi tìm tài liệu không tham gia phép tính xếp hạng gói dịch vụ.

## 4.7. Phản hồi mới và phản hồi trùng

![Phản hồi mới và cập nhật trọng số](diagrams/08-feedback.svg)

*Hình 4.8. Nhánh thành công của một phản hồi mới. [Mã Mermaid](diagrams/08-feedback.mmd).*

`RecommendationInteractions.submit` chuyển yêu cầu cho `RecommendationFeedbackService.submitFeedback`. Giao dịch ở phương thức thứ hai bao gồm việc kiểm tra lựa chọn, khóa hồ sơ, tính EMA, chèn lịch sử và cập nhật hồ sơ. Thời điểm chấp nhận được lấy lại sau khi đợi khóa. Một phản hồi mới phải nằm trong khoảng từ thời điểm chọn đến **trước** thời điểm chọn cộng 24 giờ. Bản ghi mới thành công cho HTTP 201.

![Xử lý đồng thời cùng một phản hồi](diagrams/09-duplicate.svg)

*Hình 4.9. Hai giao dịch cùng gửi phản hồi, giao dịch đầu ghi thành công. [Mã Mermaid](diagrams/09-duplicate.mmd).*

Sau kiểm tra phạm vi và khóa, mã tìm phản hồi đã lưu **trước** khi xét cờ tính năng và thời hạn cho lần ghi mới. Gửi lại đúng phương án và cùng tập lý do đã chuẩn hóa trả HTTP 200 cùng phiên bản đã ghi. Đổi phương án hoặc đổi tập lý do trả HTTP 409. Nếu giao dịch đầu bị hủy trước khi ghi nhận, giao dịch sau phải trải qua kiểm tra của lần ghi mới. Hai gợi ý khác nhau cho cùng thú cưng có thể cùng nhận phản hồi, mỗi phản hồi được tính trên hồ sơ tại thời điểm lấy được khóa.

## 4.8. Quyết định phiên bản

![Thứ tự kiểm tra V1 và V2](diagrams/10-routing.svg)

*Hình 4.10. Thứ tự các nhánh trong RecommendationRouting.select. [Mã Mermaid](diagrams/10-routing.mmd).*

| Chế độ | Kết quả quyết định | Chấp nhận phản hồi mới theo chế độ |
|---|---|---|
| `MIXED_V1` | V1, dịch vụ kèm sản phẩm | Không |
| `FEATURE_DISABLED` | V1, cờ tắt | Không |
| `INVALID_PROFILE` | V1, lỗi hồ sơ thuộc các trường hợp mã xử lý | Không |
| `COLD_START` | V1, chưa có hồ sơ hoặc chưa học lần nào | Có |
| `EXPLICIT_PRIORITY` | V2, dùng duy nhất tiêu chí tức thời | Có |
| `ADAPTIVE` | V2, dùng trọng số đã học | Có |

Cột cuối chỉ thể hiện kiểm tra ở `FeedbackPolicy.rankingAllowsFeedback`. Phải thỏa thêm cờ hiện hành, chủ, thú cưng, phương án được chọn, cửa sổ thời gian và tính duy nhất. Cờ `AI_RECOMMENDATION_V2_ENABLED` mặc định `false` trong `services/backend/src/main/resources/application.yml`. Khi tắt cờ và yêu cầu dịch vụ riêng, hệ thống trả `FEATURE_DISABLED` trước khi đọc hồ sơ. Khi bật cờ nhưng chưa học, yêu cầu vẫn vào `COLD_START` ngay cả khi có ưu tiên. Trường hợp ưu tiên dịch vụ quen thuộc mà thiếu lịch sử sẽ dùng trọng số đã học nếu hồ sơ đủ điều kiện V2.

## 4.9. Cấu trúc lớp

![Các kiểu dữ liệu miền gợi ý](diagrams/12-domain.svg)

*Hình 4.11. Trích các kiểu miền từ RecommendationTracking, RecommendationPreference và RecommendationFeedback. [Mã Mermaid](diagrams/12-domain.mmd).*

`Request` lưu thông tin định danh và bối cảnh xếp hạng. `Option` mang các giá trị riêng về điểm và mức độ tương tác. Một `RecommendationFeedback` liên hệ một lựa chọn với hai bộ trọng số trước và sau. Các quan hệ bằng ID trên sơ đồ biểu diễn sự liên kết dữ liệu. Lớp miền dùng Java record, kiểm tra bất biến lúc tạo, sao chép mảng băm và các cấu trúc JSON để hạn chế sửa dữ liệu từ bên ngoài. Khóa vật lý và quan hệ dữ liệu nằm ở [thiết kế PostgreSQL](05-database-design.md).

![Quan hệ giữa dịch vụ và lớp truy cập dữ liệu](diagrams/13-services.svg)

*Hình 4.12. Một số phụ thuộc chính giữa dịch vụ và lớp truy cập dữ liệu. [Mã Mermaid](diagrams/13-services.mmd).*

Sơ đồ rút gọn chữ ký hàm và tập trung vào các phụ thuộc của kênh gợi ý, ghi tương tác và học. `Turn` là lớp trong của `ChatRecommendationWorkflow`. Các lớp trong `ai/repository` dùng `JdbcClient` với điều kiện theo khách. `PreferenceCalculator` là lớp tính toán tĩnh, tách phép cập nhật số học khỏi quản lý khóa và ghi dữ liệu.

## 4.10. Trạng thái và vòng lặp học

![Trạng thái phương án và quan hệ với phản hồi](diagrams/14-states.svg)

*Hình 4.13. Các mốc ghi nhận trên một phương án. [Mã Mermaid](diagrams/14-states.mmd).*

Các mốc là cách diễn giải các cột độc lập. `GENERATED` ứng với một dòng có `generated_rank`. `OFFERED` có thêm `offered_rank`. `DISPLAYED` và `SELECTED` có các dấu thời gian riêng. Một ứng dụng khách có thể chọn trước khi báo hiển thị hoặc bỏ qua việc báo hiển thị. Ghi nhận hiển thị muộn không thay thế thời điểm chọn. Một phản hồi đủ điều kiện được lưu ở bảng riêng, mỗi yêu cầu có tối đa một phản hồi.

![Vòng lặp học thích nghi](diagrams/15-learning-loop.svg)

*Hình 4.14. Tác động của phản hồi lên một yêu cầu mới. [Mã Mermaid](diagrams/15-learning-loop.mmd).*

Lần học thành công làm tăng số phản hồi và cập nhật hồ sơ theo cặp khách hàng và thú cưng. Muốn quan sát tác động cần gửi một yêu cầu mới. Gửi lại cùng khóa và cùng nội dung sẽ dùng kết quả cũ trong phạm vi hỗ trợ phát lại. Ở lượt mới, việc một phương án có đổi thứ hạng còn phụ thuộc vào chế độ định tuyến, độ chênh các đặc trưng và các ứng viên thỏa điều kiện.
