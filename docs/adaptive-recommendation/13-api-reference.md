# 13. Tra cứu API gợi ý, hội thoại và tác nhân

Các ví dụ dùng khách hàng, thú cưng và UUID tổng hợp. Khi thực hành trong môi trường thử, lấy ID từ phản hồi trước. Không dùng UUID minh họa để tra dữ liệu thật. [Kịch bản bảo vệ](11-demo-guide.md) có phương án ngoại tuyến.

## 13.1. Quy ước đọc hợp đồng

| Phạm vi | Xác thực và quyền | Quy ước |
|---|---|---|
| Java, nhóm dịch vụ | JWT hợp lệ, vai trò `CUSTOMER` và quyền `booking:create` | Áp dụng cho gợi ý trực tiếp, danh sách nhu cầu, sự kiện, phản hồi và hai API Booking Chat. Máy chủ lấy mã khách từ principal. |
| Java, nhóm khác | `CUSTOMER` cho gợi ý sản phẩm. `/tips` yêu cầu đăng nhập. | Kiểm tra quyền sở hữu thú cưng và ngữ cảnh khi sử dụng. |
| Python Recommendation và Agent | Từng lệnh POST cần header `X-Internal-Key` do dịch vụ gọi cung cấp. | Máy khách Web không gọi trực tiếp. Lỗi dùng `detail`. GET kiểm tra tình trạng không cần khóa. |
| Python RAG | `/query` không khai báo phụ thuộc kiểm tra khóa trong hàm xử lý. | Chỉ dùng trong mạng dịch vụ được kiểm soát. Không suy diễn quyền truy cập từ hợp đồng của Agent. |

Mọi POST minh họa đều dùng `application/json`. API Java trả `ApiResponse`, bỏ trường null ở lớp bao. Các ví dụ phản hồi Java phía dưới chỉ ghi phần `data`, đôi khi trích các trường liên quan. Ví dụ đầy đủ khi không có nhu cầu khả dụng và khi từ chối phản hồi trước lúc chọn lần lượt là

```json
{"status":200,"success":true,"message":"Success","data":[],"timestamp":"2026-12-18T08:00:00Z"}
```

```json
{"status":409,"success":false,"message":"OPTION_NOT_SELECTED","timestamp":"2026-12-18T08:01:00Z"}
```

* Với Java, mã nghiệp vụ có thể nằm trong `message`. Không có trường `errorCode` dùng chung. Lỗi chung gồm 400 `Validation failed` kèm lỗi theo trường hoặc `Malformed request body`, 401 `Authentication required`, 403 `Access denied`, 404 kèm thông báo thiếu tài nguyên và 422 kèm thông báo vi phạm nghiệp vụ. Kiểu UUID sai ở đường dẫn thường trả 400. Riêng hai API tương tác có mã lỗi cụ thể ở dưới.
* Chỉ ba thân yêu cầu `Recommendation.Request`, `EventRequest` và `FeedbackRequest` đi qua bộ đọc `ClosedRequest`. Máy chủ từ chối trường lạ, tên trường trùng, dữ liệu thừa sau JSON, số thay enum và số thực thay số nguyên. Không gửi `customerId`, `weights`, `alpha`, `modelVersion` hay điểm vào ba API này.
* POST nội bộ của Recommendation và Agent trả 401 `Internal authentication required` nếu thiếu hoặc sai khóa, 503 khi máy chủ chưa cấu hình khóa, 422 nếu sai cấu trúc. `detail` có thể là chuỗi hoặc danh sách lỗi. Không có cơ chế cấp mã yêu cầu bền vững ở các dịch vụ Python này.
* `LOW_PRICE`, `SHORT_DURATION` và `FAMILIAR_SERVICE` là ba giá trị phân biệt hoa thường, tương ứng với giá thấp, thời lượng ngắn và dịch vụ quen thuộc.

Nguồn quy ước trong `services/backend/src/main/java/com/petcare/platform/` gồm `common/config/SecurityConfig.java`, `common/dto/ApiResponse.java`, `common/exception/GlobalExceptionHandler.java`, `common/security/RestAuthenticationEntryPoint.java` và `ai/controller/RecommendationJson.java`. Các tên lớp Java bên dưới thuộc `ai/controller`, `ai/dto` và `ai/service` nếu không ghi riêng.

## 13.2. GET `/api/v1/ai/recommendations/options`

Khách có quyền đặt lịch tra nhu cầu có thể chọn. Không cần thân hay tham số. `RecommendationController.options` gọi `RecommendationService.needs`, lấy dịch vụ lẻ đang hoạt động, không yêu cầu bác sĩ và không thuộc nhóm lâm sàng đã nhận diện. HTTP 200 trả danh sách theo tên rồi ID. Ví dụ một phần tử trong `data`

```json
[{"id":"20000000-0000-4000-8000-000000000001","name":"Dưỡng mượt","price":100000,"durationMinutes":60}]
```

GET không ghi trạng thái, danh mục hiện tại có thể thay đổi. Danh sách rỗng vẫn là 200. Lỗi quyền 401, 403 dùng quy ước chung.

## 13.3. POST `/api/v1/ai/recommendations`

Khách có quyền đặt lịch yêu cầu gợi ý dịch vụ trực tiếp (DIRECT). Ví dụ yêu cầu đầu tiên khi cờ thử nghiệm bật và Mimi chưa có hồ sơ sở thích

```json
{
  "requestId": "demo-mimi-01",
  "petId": "10000000-0000-4000-8000-000000000001",
  "serviceIds": ["20000000-0000-4000-8000-000000000001"],
  "budget": 300000,
  "maxDurationMinutes": 90
}
```

| Trường | Điều kiện |
|---|---|
| `petId` | UUID bắt buộc của thú cưng đang hoạt động và thuộc khách. |
| `serviceIds` | 1–6 UUID khác nhau, không null, là các nhu cầu lẻ còn khả dụng. |
| `budget` | Có thể bỏ. Từ 0 đến 1.000.000.000 đồng, tối đa hai chữ số thập phân có nghĩa sau dấu phẩy cho luồng ghi nhận. |
| `maxDurationMinutes` | Số nguyên từ 15 đến 210, mặc định 210. |
| `requestId` | Chuỗi tùy chọn, tối đa 80 điểm mã Unicode, không chỉ gồm khoảng trắng, không chứa NUL, mã hóa được bằng UTF-8. Bỏ qua trường này thì máy chủ sinh khóa mới mỗi lần. |
| `priority` | Tùy chọn, một trong ba tiêu chí. Chỉ áp dụng khi vào V2 và có thể sử dụng tiêu chí đó. |

HTTP 200. Cả V1 và V2 ở Java đều trả `recommendations`, tối đa 3 phương án. `candidateCount` là số hợp lệ trước khi cắt. Không có phương án thì trả mảng rỗng và thông báo điều chỉnh. Ví dụ rút gọn với hai phương án

```json
{
  "modelVersion": "knowledge-based-v1",
  "rankingMode": "COLD_START",
  "priorityApplied": false,
  "recommendationId": "40000000-0000-4000-8000-000000000001",
  "generatedAt": "2026-12-18T08:00:00Z",
  "petId": "10000000-0000-4000-8000-000000000001",
  "petName": "Mimi",
  "baselinePrice": 100000,
  "baselineDurationMinutes": 60,
  "budget": 300000,
  "maxDurationMinutes": 90,
  "candidateCount": 2,
  "recommendations": [
    {
      "optionId": "30000000-0000-4000-8000-000000000001",
      "serviceIds": ["20000000-0000-4000-8000-000000000001"],
      "totalPrice": 100000, "durationMinutes": 60, "savings": 0, "score": 82.50,
      "scores": {"needs":40,"price":35,"duration":7.50,"history":0}
    },
    {
      "optionId": "30000000-0000-4000-8000-000000000002",
      "serviceIds": ["20000000-0000-4000-8000-000000000002"],
      "totalPrice": 140000, "durationMinutes": 30, "savings": 0, "score": 80.00,
      "scores": {"needs":40,"price":25,"duration":15,"history":0}
    }
  ]
}
```

DTO đầy đủ có thêm `needs` và `message`. Mỗi phương án còn có `items` theo cấu trúc nhu cầu ở mục 13.2, `reasons` giải thích bằng văn bản và `extraServices`. `reasons` ở đây khác tập mã phản hồi do khách chọn.

`RecommendationWorkflow.recommend` kiểm tra quyền trước khi đọc lại kết quả. Cùng khách, cùng `requestId` và nội dung chuẩn hóa tương đương sẽ dùng lại phương án đã lưu kể cả sau khi học. Thứ tự UUID, số 0 thập phân thừa và việc bỏ giới hạn mặc định 210 không tạo khác biệt. Tên thú cưng lấy theo lần kiểm tra hiện tại. Muốn đánh giá ảnh hưởng của phản hồi phải dùng mã yêu cầu mới.

| HTTP | Điều kiện và thông báo |
|---|---|
| 400 | Lỗi thân yêu cầu, `INVALID_RECOMMENDATION` cho định danh hoặc đầu vào không hợp lệ, `INVALID_BUDGET_PRECISION` nếu ngân sách có phần lẻ vượt hai chữ số sau khi bỏ số 0 cuối mà kèm `requestId` hoặc `priority`. Nếu cả hai đều vắng, ngân sách kiểu cũ này đi V1 không ghi nhận, không có ID tương tác. |
| 401, 403, 404, 422 | Chưa xác thực, thiếu quyền, thú cưng không khả dụng hoặc không thuộc khách, nhu cầu không còn hợp lệ. |
| 409 | `REQUEST_ID_CONFLICT` nếu tái sử dụng khóa với nội dung khác. |
| 503 | `RECOMMENDATION_UNAVAILABLE` cho lỗi truy cập dữ liệu hoặc giao dịch trong workflow. `RecommendationClient.unavailable` trả thông báo tiếng Việt khi Python không đáp ứng hoặc kết quả không vượt qua kiểm tra. |

Các giá trị `rankingMode` của DIRECT gồm `FEATURE_DISABLED`, `COLD_START`, `INVALID_PROFILE`, `EXPLICIT_PRIORITY` và `ADAPTIVE`. Chat có thêm `MIXED_V1`. Chỉ `EXPLICIT_PRIORITY` trả `priorityApplied=true`. Ưu tiên dịch vụ quen thuộc khi chưa có lịch sử và đã có hồ sơ hợp lệ sẽ giữ `ADAPTIVE`.

## 13.4. POST `/api/v1/ai/recommendations/{recommendationId}/events`

Nhóm quyền dịch vụ. UUID trên đường dẫn là mã gợi ý đã nhận. Dùng `DISPLAYED` khi đã thấy thẻ của DIRECT hoặc Chat. `SELECTED` ở đây chỉ dành cho DIRECT. Chat chọn bằng `PLAN`. Ví dụ hai yêu cầu riêng cho B

```json
{"eventType":"DISPLAYED","optionId":"30000000-0000-4000-8000-000000000002"}
```

```json
{"eventType":"SELECTED","optionId":"30000000-0000-4000-8000-000000000002"}
```

Cả hai trường bắt buộc. Cần phương án đã được đưa ra (`OFFERED`), có thể chọn ngay khi chưa có `DISPLAYED`. HTTP 200 bao gồm hai ID, loại sự kiện, thời điểm ghi lần đầu và cờ trùng. Chỉ sự kiện chọn có thêm hạn và khả năng nhận phản hồi tại thời điểm kiểm tra

```json
{
  "recommendationId":"40000000-0000-4000-8000-000000000001",
  "optionId":"30000000-0000-4000-8000-000000000002",
  "eventType":"SELECTED","recordedAt":"2026-12-18T08:01:00Z",
  "duplicate":false,"feedbackDeadline":"2026-12-19T08:01:00Z","feedbackEligible":true
}
```

Lặp cùng sự kiện trên cùng phương án trả 200, `duplicate=true`, giữ thời điểm đầu. `feedbackEligible` có thể thay đổi sau khi phản hồi. Không có lần học nào từ API này.

| HTTP | `message` |
|---|---|
| 400, 401, 403 | `INVALID_EVENT`, `UNAUTHORIZED`, `ACCESS_DENIED` |
| 404 | `RECOMMENDATION_NOT_FOUND` gộp sai phạm vi, thú cưng không khả dụng hoặc sai phương án |
| 409 | `WRONG_SELECTION_FLOW` khi dùng SELECTED của Chat, `CONFLICT` khi đã chọn phương án khác |
| 422, 503 | `NOT_OFFERED`, `EVENT_UNAVAILABLE` |

## 13.5. POST `/api/v1/ai/recommendations/{recommendationId}/feedback`

Nhóm quyền dịch vụ. Đây là yêu cầu riêng, tùy chọn, dành cho DIRECT và Chat sau khi chọn. `optionId` là UUID phương án đã chọn, `reasons` là danh sách không rỗng các mã tiêu chí, không có null. `PreferenceCalculator.canonicalReasons` khử lặp và xếp theo thứ tự enum nên còn 1–3 lý do khác nhau.

```json
{"optionId":"30000000-0000-4000-8000-000000000002","reasons":["SHORT_DURATION"]}
```

Khi ghi mới cần cờ thích nghi bật, chế độ `COLD_START`, `ADAPTIVE` hoặc `EXPLICIT_PRIORITY`, phương án đã cung cấp và chọn, thời gian máy chủ trong khoảng từ lúc chọn đến **trước** 24 giờ sau đó. Thời hạn được kiểm tra lại sau khi lấy khóa hồ sơ. Lần đầu trả HTTP 201, `message` ở lớp bao là `Created`

```json
{
  "recommendationId":"40000000-0000-4000-8000-000000000001",
  "optionId":"30000000-0000-4000-8000-000000000002",
  "reasons":["SHORT_DURATION"],"feedbackCount":1,
  "preferenceUpdated":true,"duplicate":false
}
```

Cùng gợi ý, cùng lựa chọn và cùng tập lý do trả 200, `preferenceUpdated=false`, `duplicate=true`. `feedbackCount` bằng phiên bản tại lần học đã lưu, có thể thấp hơn số hiện tại. `RecommendationFeedbackService.submitFeedback` kiểm tra bản ghi cũ sau xác minh chủ và khóa yêu cầu, trước điều kiện học mới. Việc tắt cờ hay hết hạn không ngăn đọc lại một phản hồi trùng hợp lệ.

| HTTP | `message` và cách xử lý |
|---|---|
| 400, 401, 403 | `INVALID_FEEDBACK`, `UNAUTHORIZED`, `ACCESS_DENIED`. Kiểm tra nội dung và quyền. |
| 404 | `RECOMMENDATION_NOT_FOUND`. Không suy ra gợi ý có thuộc khách khác hay không. |
| 409 | `FEEDBACK_CONFLICT` khi đã ghi nội dung khác, `OPTION_NOT_SELECTED` khi chưa chọn đúng thẻ, `ADAPTIVE_DISABLED` khi tắt cờ. |
| 410, 422 | `FEEDBACK_EXPIRED` khi hết hạn. `FEEDBACK_NOT_ELIGIBLE` khi sai chế độ hoặc đồng hồ còn trước thời điểm chọn. |
| 503 | `FEEDBACK_UNAVAILABLE` khi giao dịch học không thành công. Giữ nội dung để gửi lại. |

Ánh xạ phản hồi và lỗi tương tác căn cứ vào `RecommendationInteractionController`, `RecommendationInteractions.record`, `RecommendationInteractions.submit` và `FeedbackPolicy`.

## 13.6. POST `/api/v1/ai/booking-chat`

Nhóm quyền dịch vụ. Mỗi POST tương ứng một lượt hội thoại. Ví dụ riêng, bắt đầu từ một tài khoản thử có một thú cưng và chưa có hồ sơ sở thích

```json
{"requestId":"chat-demo-01","action":"MESSAGE","message":"Gợi ý dưỡng mượt, 300k, 90 phút"}
```

* Bắt buộc có `requestId` không trống, tối đa 80 theo ràng buộc DTO, qua cả `validateId`, và `action` theo danh sách dưới đây. Khởi tạo bằng `START`, `MESSAGE` hoặc `FROM_CARE`. `FROM_CARE` mở cuộc trò chuyện riêng. `MESSAGE` và `FROM_CARE` yêu cầu `message` không trắng. `message` và `previousQuestion` tối đa 2.000 ký tự mỗi trường.
* Tiếp tục bằng `conversationId` (UUID) và `revision` mới nhất. Tùy hành động có `choiceId`, `draftId`, `recommendationId`, `optionId` dạng UUID và `serviceIds` tối đa 100 UUID không null. `priority` không nằm trong DTO Chat. Ưu tiên đến từ lời nhắn của khách ở chính lượt đó.
* Ngoài ba hành động mở phiên, DTO nhận `PET`, `SERVICE`, `EDIT_SERVICES`, `TOGGLE_SERVICE`, `DONE_SERVICES`, `SLOT`, `PLAN`, `CONFIRM` cùng `PROFILE_BEGIN`, `PROFILE_PICK`, `PROFILE_CHANGE`, `PROFILE_SAVE`, `PROFILE_CANCEL`, `PROFILE_EDIT` và `PROFILE_SKIP`. Trạng thái hội thoại quyết định hành động nào khả dụng. Không xác nhận bản nháp khi diễn tập.

HTTP 200 trả `conversationId`, `revision`, `currentDatetime`, `stage`, `answer`, `choices`, `slots`, `draft`, `booking`, `messages`, `tools` và `petId`. Các trường `feedbackPrompt`, `pendingFeedback` xuất hiện tùy trạng thái. Dưới đây trích riêng thẻ hạng 2 trong `choices` của lượt đầu

```json
{
  "id":"7408274f-db65-3280-b4ee-44ce1d9ea84f","action":"PLAN","label":"Gói siêu tốc",
  "detail":"140.000 ₫ · 30 phút\nĐáp ứng đủ 1 nhu cầu đã chọn. Thời lượng ngắn nhất trong các phương án đang so sánh.",
  "recommendationId":"40000000-0000-4000-8000-000000000002",
  "optionId":"30000000-0000-4000-8000-000000000003",
  "rank":2,"modelVersion":"knowledge-based-v1","feedbackEligible":false
}
```

Giữ thứ tự thẻ trả về. `rank` tính trong từng gợi ý sau khi lọc, bắt đầu từ 1. Thẻ V2 có thể có `personalizationReason`. Để chọn, dùng `choiceId=choices[i].id` của thẻ trong phản hồi gần nhất, đúng phiên và phiên bản hiện tại. Hai ID ghi nhận có thể bỏ để tương thích máy khách cũ, nếu gửi phải khớp thẻ. Ví dụ lượt tiếp theo

```json
{
  "conversationId":"50000000-0000-4000-8000-000000000001","revision":1,
  "requestId":"chat-demo-02","action":"PLAN",
  "choiceId":"7408274f-db65-3280-b4ee-44ce1d9ea84f",
  "recommendationId":"40000000-0000-4000-8000-000000000002",
  "optionId":"30000000-0000-4000-8000-000000000003"
}
```

`ChatPlan` đối chiếu thẻ cuối, thú cưng, nguồn và dữ liệu dịch vụ. Với thẻ có ghi nhận, `PLAN` hợp lệ lưu `SELECTED` trong giao dịch của lượt Chat. Không tự học. Trong ví dụ, Chat hỏi ngày và có thể mời phản hồi. Dùng đúng hai mã của lời mời khi gửi theo mục 13.5. Máy khách cũ có phiên hoàn toàn thiếu dữ liệu ghi nhận có thể đi nhánh `selectLegacy`.

| Tình huống | Hợp đồng |
|---|---|
| Thử lại | Cùng khách và mã lượt mở sẽ tìm lại phiên. Chỉ phát lại nếu khớp lượt cuối và hàm băm DTO. Giữ nguyên cả thân yêu cầu khi mất kết nối. Lời mời có thể được đánh giá lại. |
| 400, 401, 403, 404, 422 | Lỗi nhập liệu, xác thực, quyền, phiên hoặc thú cưng không tìm thấy, hành động không hợp lệ. Các lỗi nghiệp vụ có thể là thông báo tiếng Việt. |
| 409 | `CHAT_CHANGED` khi phiên, nội dung, định danh đã dùng hoặc lựa chọn không còn khớp. `CHAT_EXPIRED` khi phiên hết hạn. `DRAFT_CHANGED` khi xác nhận sai bản nháp. Các mã này là tiền tố trong thông báo. |
| Không gọi được dịch vụ phụ trợ | Có thể trả 503. Riêng lỗi Agent 503 ngay lần gọi đầu có nhánh trả 200 với `stage=AGENT_BUSY`. Khi đã có kết quả công cụ hợp lệ, Chat có thể giữ các lựa chọn dù bước giải thích thất bại. |

## 13.7. GET `/api/v1/ai/booking-chat/{conversationId}`

Nhóm quyền dịch vụ. Không gửi thân. Ví dụ `GET /api/v1/ai/booking-chat/50000000-0000-4000-8000-000000000001` sau khi chọn, trước khi phản hồi

```json
{
  "conversationId":"50000000-0000-4000-8000-000000000001","revision":2,
  "stage":"DATE","choices":[],"slots":[],
  "feedbackPrompt":{
    "recommendationId":"40000000-0000-4000-8000-000000000002",
    "optionId":"30000000-0000-4000-8000-000000000003",
    "feedbackDeadline":"2026-12-19T08:01:00Z","feedbackEligible":true
  }
}
```

HTTP 200 trả cùng cấu trúc như POST. `BookingChatService.get` đọc phản hồi cuối theo chủ và phiên còn hạn. `ChatFeedback.refresh` cập nhật khả năng phản hồi. `START` và GET xét tối đa 5 lời mời Chat còn đủ điều kiện của khách, GET loại lời mời đang hiện khỏi danh sách chờ. Lặp GET không thêm lượt, không gia hạn phiên 24 giờ từ lúc mở. UUID sai dạng trả 400. Thiếu xác thực hoặc quyền trả 401, 403. Sai chủ, thiếu phản hồi đã lưu hoặc hết hạn trả 404. Sau 409 do thay đổi phiên, tải lại trước khi yêu cầu khách chọn lại.

## 13.8. POST `/api/v1/ai/recommendations/products`

`RecommendationController.products` yêu cầu vai trò `CUSTOMER` ở phương thức. `ProductRecommendationService.Request` nhận `petId` bắt buộc, `budget` nguyên dương không quá 1.000.000.000, có thể kèm tối đa 3 UUID danh mục trong `categoryIds` và một `bookingId`. Ví dụ

```json
{"petId":"10000000-0000-4000-8000-000000000001","budget":150000,"categoryIds":["80000000-0000-4000-8000-000000000001"]}
```

HTTP 200 có `data` theo đúng dạng `products-v1` minh họa ở mục 13.10. Java đối chiếu thú cưng, đơn, giá, thành phần và điều kiện phù hợp của sản phẩm. Lỗi chung 400, 401, 403. `ShopOrders.checkContext` có thể trả 404 khi thú cưng hoặc lịch không khả dụng, 422 khi sai liên kết. Các vấn đề hồ sơ như thiếu loài hợp lệ cũng có thể trả 422. Python lỗi hay kết quả bất hợp lệ trả 503. Đây là truy vấn trên dữ liệu hiện tại, không có khóa phát lại, không tạo đơn và không cập nhật EMA.

## 13.9. POST `/recommend` của Python Recommendation

Chỉ dùng nội bộ với khóa dịch vụ, xử lý tại `ai/recommendation/main.py`. Java cung cấp danh mục và lịch sử, Python không tự tra danh tính khách. Ví dụ V2 sau một lần học

```json
{
  "modelVersion":"adaptive-v2","includeDiagnostics":true,
  "serviceIds":["20000000-0000-4000-8000-000000000001"],
  "historyServiceIds":[],"budget":300000,"maxDurationMinutes":90,
  "weights":{"price":"0.525","duration":"0.325","history":"0.15"},
  "catalog":[
    {"id":"20000000-0000-4000-8000-000000000001","name":"Dưỡng mượt","price":100000,"durationMinutes":60},
    {"id":"20000000-0000-4000-8000-000000000002","name":"Gói siêu tốc","price":140000,"durationMinutes":30,
     "includedServiceIds":["20000000-0000-4000-8000-000000000001","20000000-0000-4000-8000-000000000003"]},
    {"id":"20000000-0000-4000-8000-000000000003","name":"Ủ mềm","price":50000,"durationMinutes":15}
  ]
}
```

| Thành phần | Kiểm tra và mặc định |
|---|---|
| Nhu cầu | `serviceIds` gồm 1–6 UUID khác nhau, có trong `catalog`, không phải gói. Danh mục không trùng ID. `historyServiceIds` mặc định rỗng. |
| Dịch vụ | Có ID, tên dài ít nhất một ký tự, giá hữu hạn không âm, thời lượng 1–210 phút. `includedServiceIds` và `coveredServiceIds` mặc định rỗng. |
| Giới hạn | Ngân sách tùy chọn từ 0 đến 1.000.000.000. Giới hạn 15–210 phút, mặc định 210. V2 yêu cầu số phút kiểu nguyên thực sự. Tiền V2 tối đa `9999999999999.99` và biểu diễn được theo đơn vị 0,01. |
| V1 | `knowledge-based-v1` là mặc định. Phải bỏ hẳn `weights`, kể cả khi định gửi null. |
| V2 | `adaptive-v2` cần đúng ba trọng số dạng chuỗi thập phân, mỗi chuỗi tối đa 128 ký tự, phần mũ nếu có tối đa ba chữ số. Mỗi giá trị trong [0,1], độ lệch tổng so với 1 không quá `1e-9`. |
| Chẩn đoán | `includeDiagnostics` là boolean, mặc định false. Bật để nhận `diagnostics` và chuỗi `rawScore`, `features.price`, `features.duration`, `features.history` trên từng phương án. |

HTTP 200 gồm `modelVersion`, `baselinePrice`, `baselineDurationMinutes`, `candidateCount`, `message` và tối đa 3 phương án trong `recommendations` của V1 hoặc `options` của V2. Trích các điểm và cực tiểu trong phản hồi trên

```json
{
  "modelVersion":"adaptive-v2","candidateCount":2,
  "diagnostics":{"minPrice":100000,"minDurationMinutes":30},
  "options":[
    {"serviceIds":["20000000-0000-4000-8000-000000000002"],"score":82.00,
     "rawScore":"0.7000000000000000000000000000000000",
     "features":{"price":"0.7142857142857142857142857142857143","duration":"1","history":"0"}},
    {"serviceIds":["20000000-0000-4000-8000-000000000001"],"score":81.25,
     "rawScore":"0.6875","features":{"price":"1","duration":"0.5","history":"0"}}
  ]
}
```

Mỗi phương án đầy đủ còn có `items`, `totalPrice`, `durationMinutes`, `savings`, `scores`, `reasons` và `extraServices`. ID ghi nhận do Java cấp. Nếu không còn ứng viên thì cực tiểu trong chẩn đoán là null. Lỗi 401, 503 theo quy ước nội bộ, 422 gồm các lỗi xác thực dữ liệu và lỗi chấm điểm như `Weights must sum to one`. Tính lại trên cùng đầu vào không ghi dữ liệu, không truy hồi bản chụp.

## 13.10. POST `/recommend-products` của Python Recommendation

Cùng khóa nội bộ, dùng `ProductRequest` và `rank_products` ở `ai/recommendation/products.py`. Độc lập với xếp hạng dịch vụ.

```json
{
  "pet":{"species":"CAT","weight":4,"allergies":[]},"budget":150000,
  "categoryIds":[],"bookingServiceIds":[],"serviceNames":{},
  "catalog":[{
    "variantId":"70000000-0000-4000-8000-000000000001",
    "categoryId":"80000000-0000-4000-8000-000000000001",
    "category":"CARE","species":"CAT","label":"Lược chải","price":90000,"available":true
  }]
}
```

`pet.species` là `DOG` hoặc `CAT`. Ngân sách nguyên dương tối đa 1.000.000.000. `catalog` bắt buộc, không trùng `variantId`. Mỗi biến thể có mã danh mục, nhóm `FOOD`, `CLOTHING` hoặc `CARE`, loài (có thể là `BOTH`), nhãn, giá nguyên dương và trạng thái khả dụng. `minWeightKg`, `maxWeightKg` và `allergenTags` phục vụ lọc. Ba trường ngữ cảnh `categoryIds`, `bookingServiceIds` và `serviceNames` có thể bỏ. HTTP 200 ví dụ

```json
{
  "modelVersion":"products-v1",
  "recommendations":[{
    "variantIds":["70000000-0000-4000-8000-000000000001"],
    "totalPrice":90000,"score":41.6,
    "reasons":["Sản phẩm vệ sinh dành cho loài của bé.","Còn dư 60.000 ₫ trong ngân sách."]
  }],
  "message":"Các lựa chọn trong ngân sách 150.000 ₫."
}
```

Không có phương án trả 200 với mảng rỗng. Lỗi 401, 503 như mục 13.1, 422 khi sai kiểu, miền giá trị hoặc `Duplicate variant IDs`. Không lưu trạng thái và không có mã phát lại.

## 13.11. POST `/step` của Python Agent và công cụ `recommend_services`

Chỉ Java gọi bằng khóa nội bộ. Đây là **một bước** tạo câu trả lời hoặc yêu cầu công cụ, có thể gọi nhà cung cấp bên ngoài nếu đã cấu hình. Không chạy ví dụ này với nhà cung cấp thật khi bảo vệ. `ai/agent/main.py` khai báo `StepRequest`, `available_tools` và `parse_assistant`.

```json
{
  "messages":[{"role":"user","content":"So sánh dưỡng mượt, 300k, 90 phút"}],
  "context":{
    "pets":[{"id":"p1","name":"Mimi"}],
    "catalogColumns":["id","name","price","durationMinutes","components"],
    "catalog":[["s2","Dưỡng mượt",100000,60,[]]],
    "selection":{"petId":"p1","bookingAlreadyCreated":false},"offeredSlots":[]
  }
}
```

* `messages` có 1–40 phần tử. Vai trò được phép là `user`, `assistant`, `tool`. Nội dung là chuỗi, riêng `assistant` có gọi công cụ có thể để null. Tổng độ dài sau tuần tự hóa theo `validate_messages` không quá 100.000 ký tự.
* `context` là đối tượng, `selection` nếu có phải là đối tượng. `pets`, `catalog` và `offeredSlots` nếu có là danh sách, mỗi thú cưng là đối tượng. Danh sách trống có thể làm ẩn công cụ. Ví dụ không cung cấp công cụ gợi ý dịch vụ khi `pets` hoặc `catalog` là danh sách rỗng, khi đang tra giờ theo `slotSearch` hoặc khi đã tạo lịch.
* HTTP 200 có `assistant`, `provider`, `model`, `usage` và `latencyMs`. Trích trường `assistant` từ một phản hồi minh họa dùng tham chiếu ngắn như kiểm thử HTTP của Chat. `function.arguments` là **chuỗi JSON**.

```json
{
  "assistant":{
    "role":"assistant","content":null,
    "tool_calls":[{
      "id":"suggest","type":"function",
      "function":{"name":"recommend_services","arguments":"{\"serviceIds\":[\"s2\"],\"budget\":300000,\"maxDurationMinutes\":90}"}
    }]
  }
}
```

`recommend_services` là tên công cụ, không có đường dẫn HTTP riêng. `RecommendArguments` mô tả 1–6 ID dịch vụ, mã thú cưng tùy chọn, ngân sách 0–1.000.000.000, giới hạn 15–210 phút và `priority` tùy chọn. Trong trao đổi, `BookingChatService.agentReferences` dùng mã ngắn cho thú cưng, dịch vụ và khung giờ. `resolveAgentReferences` đổi mã về UUID trước khi Java kiểm tra quyền sở hữu, dịch vụ lẻ, giới hạn và trường được phép. `parse_assistant` kiểm tra các khóa cùng giá trị ưu tiên của công cụ dịch vụ, Java kiểm tra lại dữ liệu thực tế. `ChatRecommendationWorkflow.Turn.recommend` xác định ưu tiên từ câu của khách ở lượt `MESSAGE`.

Kết quả công cụ gửi lại qua tin `tool` gắn `tool_call_id`. Phần gợi ý dịch vụ gồm `message` và `recommendations` với `serviceIds`, `names`, `totalPrice`, `durationMinutes`, `reasons`. Không chuyển trọng số, điểm nội bộ hoặc ID phản hồi cho mô hình. Các công cụ còn lại là `get_user_pets`, `get_services`, `search_products`, `get_pet_care_history`, `recommend_products`, `find_available_slots`, `prepare_booking_draft` và `ask_care_knowledge`. Không có công cụ gửi phản hồi hay xác nhận lịch.

Giới hạn mỗi phản hồi là 3 lời gọi công cụ. Java giới hạn vòng lặp ở 7 vòng, tối đa 12 lần thực thi công cụ và dùng hạn chung 45 giây. Lỗi 401, 422 theo quy ước. Trường hợp 503 có thể do thiếu khóa nội bộ, `Agent model not configured`, `Agent providers temporarily rate limited` hoặc `Agent model temporarily unavailable`. Không có cam kết kết quả giống nhau hay khử trùng lặp tại `/step`. Máy khách thử lại theo mã lượt của Booking Chat.

## 13.12. API tư vấn liên quan tới `ask_care_knowledge`

### POST `/api/v1/ai/tips` của Java

`AiController.getTip` nhận yêu cầu đã xác thực, chuyển đến `AiChatOrchestrator.respond`. Đây cũng là bộ điều phối được gọi trong Java khi thực thi công cụ kiến thức. `question` bắt buộc, không trắng, tối đa 2.000 ký tự. `conversationId` và `petId` là UUID tùy chọn. Ví dụ yêu cầu và trích `data` khi chào hỏi

```json
{"question":"Xin chào","petId":"10000000-0000-4000-8000-000000000001"}
```

```json
{"mode":"faq","answer":"Chào bạn! Hôm nay mình có thể giúp gì cho bạn?","status":"success","conversationId":"60000000-0000-4000-8000-000000000001","sources":[]}
```

HTTP 200 có thể kèm `urgency`, `followUpQuestions`, `disclaimer` và nguồn tùy chế độ. Lỗi 400 nội dung sai, 401 chưa đăng nhập, 403 `Pet does not belong to user` khi không xác minh được thú cưng. Không có khóa khử trùng lặp. `conversationId` giúp nối ngữ cảnh tư vấn, không thay thế `requestId` của Booking Chat.

### POST `/query` của RAG

`AiService.askPublicCare` có thể dùng bộ nhớ đệm hoặc gọi `/query` qua `callRag`. `ai/rag/main.py` định nghĩa `QueryRequest` với `question` dài 1–2.000 ký tự cùng các trường tùy chọn `species`, `category`, `topK` (1–12), `role`, `pets`. Ví dụ đầu vào tổng hợp và dạng kết quả 200 **nếu không khớp** tài liệu

```json
{"question":"Chăm sóc bộ lông của mèo thế nào?","category":"pet_care","species":"CAT"}
```

```json
{"answer":"Chưa có tài liệu phù hợp trong cơ sở tri thức. Với vấn đề sức khỏe, hãy liên hệ bác sĩ thú y.","sources":[],"confidence":0.0,"provider":"none","model":null,"embeddingModel":null,"latencyMs":2}
```

`category=pet_care` chọn từ danh mục chăm sóc. Các nhánh khác có thể dùng tìm kiếm và sinh câu trả lời. Khi có kết quả, `sources` mô tả nguồn tương ứng. HTTP 400 nếu sau cắt khoảng trắng không còn nội dung, 422 khi sai hợp đồng, 502 kèm `detail` tiếng Việt khi tra cứu hoặc sinh câu trả lời thất bại. Không có khóa chống gửi lặp. Không bảo đảm cùng câu trả lời ở các lần chạy. Việc gọi thật có thể sử dụng dịch vụ mô hình bên ngoài.

## 13.13. Kiểm tra tình trạng hai dịch vụ nội bộ

Hai dịch vụ có đường dẫn GET trùng tên trên hai máy chủ riêng. Không có thân yêu cầu, tham số hay khóa cho các GET này. Đây là truy vấn đọc có thể lặp lại. HTTP 200 với `degraded` vẫn cho biết cấu hình chưa đủ. Không có mã lỗi nghiệp vụ riêng cho các lệnh này.

| Dịch vụ | GET | Ví dụ JSON trả về (Agent trích một phần) |
|---|---|---|
| Recommendation | `/` | `{"service":"PetCare AI Recommendation","modelVersion":"knowledge-based-v1"}` |
| Recommendation | `/health` | `{"status":"ok","modelVersion":"knowledge-based-v1"}` |
| Agent | `/` | `{"service":"PetCare Booking Agent","provider":null,"model":null}` |
| Agent | `/health` | `{"status":"degraded","configured":{"internalKey":true,"llmKey":false}}` |

Phiên bản ở `/health` của Recommendation là hằng mặc định V1. Kiểm tra V2 bằng phản hồi gợi ý cụ thể. Dữ liệu tình trạng Agent phản ánh cấu hình và thống kê tiến trình, không chứng minh đã gọi nhà cung cấp thành công.

Đối chiếu kiểm thử tại `services/backend/src/test/java/com/petcare/platform/ai/service/DirectRecommendationIntegrationTest.java`, `services/backend/src/test/java/com/petcare/platform/ai/service/ChatRecommendationIntegrationTest.java`, `ai/recommendation/tests/test_recommend_api.py`, `ai/recommendation/tests/test_products.py` và `ai/agent/tests/test_agent.py`. Ví dụ JSON diễn giải hợp đồng, không phải bản ghi lưu lượng từ khách thật.
