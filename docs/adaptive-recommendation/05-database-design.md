# 05. Thiết kế cơ sở dữ liệu

## 5.1. Lược đồ và nguyên tắc toàn vẹn

Một lần gợi ý có thể tạo ba phương án, chỉ hai phương án được gửi qua hội thoại và khách có thể chọn một trong hai mà không giải thích lý do. Lược đồ tách bốn vấn đề để truy vết được trường hợp này. Yêu cầu giữ bối cảnh tính toán. Phương án giữ nội dung và các mốc tương tác. Hồ sơ giữ trạng thái sở thích hiện tại. Phản hồi lưu chuyển đổi giữa hai phiên bản hồ sơ.

![Quan hệ giữa các bảng gợi ý, người dùng, thú cưng và phiên chat](diagrams/11-erd.svg)

*Hình 5.1. Các quan hệ chính trong PostgreSQL. [Mã Mermaid](diagrams/11-erd.mmd).*

Căn cứ là các tệp trong `services/backend/src/main/resources/db/migration/` gồm `V1__init_schema.sql`, `V33__booking_chat.sql` và `V47__adaptive_recommendation.sql`. Hình chỉ trích các cột chính và các quan hệ liên quan trực tiếp tới phân hệ. V33 tạo `booking_chat_sessions`. V47 mở rộng bảng phiên, thêm khóa duy nhất trên `pets(owner_id, id)` và tạo bốn bảng gợi ý.

Trong các bảng từ điển sau, cột **Cho NULL** cho biết cột có thể để trống. PK là khóa chính, FK là khóa ngoại, U là ràng buộc duy nhất và I là chỉ mục duy nhất. Ký hiệu cùng số trong **cùng một bảng** chỉ các cột cùng tham gia một ràng buộc ghép. Dấu “—” nghĩa là không có khóa hoặc kiểm tra bổ sung ở vị trí đó. Giá trị mặc định ghi ở cột cuối.

**Quy ước kiểm tra chung**

- **Tập dịch vụ** là mảng UUID một chiều gồm 1–6 phần tử. Độ dài phải bằng độ dài kết quả `recommendation_service_set`, hàm loại NULL, loại trùng và sắp mã tăng dần. Phép kiểm tra này loại phần tử NULL và mã trùng, vẫn cho phép nhiều thứ tự đầu vào. PostgreSQL không gắn FK riêng cho từng phần tử. Backend kiểm tra hiệu lực của dịch vụ khi sinh gợi ý.
- **Bộ trọng số** có ba giá trị trong đoạn [0, 1]. Độ lệch tuyệt đối giữa tổng ba giá trị và 1 tối đa `1e-9`. Quy tắc áp dụng riêng cho `ck_rec_weights`, `ck_pref_weights`, `ck_feedback_before` và `ck_feedback_after`.
- **Tiền hợp lệ** ở các cột giá, tiết kiệm và cực tiểu có giá trị từ 0 đến dưới dương vô cùng, tuân theo miền `NUMERIC(15,2)`. Ngân sách còn có trần riêng. Đơn vị giá trong tài liệu là đồng, thời lượng là phút. `TIMESTAMPTZ` biểu diễn một thời điểm, khi đọc cần chú ý múi giờ hiển thị của phiên SQL.

## 5.2. Yêu cầu gợi ý

Mỗi dòng `recommendation_requests` tương ứng một lần tính có theo dõi. Một lượt chat có thể chứa nhiều dòng.

| Cột | Kiểu PostgreSQL | Cho NULL | Khóa | Kiểm tra và ý nghĩa |
|---|---|---|---|---|
| `id` | UUID | Không | PK, U2 | Mã gợi ý, mặc định `gen_random_uuid()` |
| `customer_id` | UUID | Không | FK1, FK2, FK3, U1, U2 | Khách đã xác thực |
| `pet_id` | UUID | Không | FK2, U2 | Thú cưng thuộc khách |
| `conversation_id` | UUID | Có | FK3 | Phiên nguồn của gợi ý chat |
| `request_key` | VARCHAR(100) | Không | U1 | Khác chuỗi rỗng sau `btrim`, định danh trong phạm vi khách |
| `call_no` | SMALLINT | Không | U1 | Từ 0, mặc định 0, số thứ tự lần gọi trong lượt |
| `request_hash` | BYTEA | Không | — | Đúng 32 byte, dấu băm nội dung chuẩn hóa |
| `source` | VARCHAR(20) | Không | — | `DIRECT`, `CHAT_RULE` hoặc `CHAT_AGENT` |
| `model_version` | VARCHAR(32) | Không | — | Phiên bản thuật toán, theo `ck_rec_mode` |
| `ranking_mode` | VARCHAR(24) | Không | — | Nhánh định tuyến, theo `ck_rec_mode` |
| `priority` | VARCHAR(24) | Có | — | Nếu có, một trong ba tiêu chí. Bắt buộc ở `EXPLICIT_PRIORITY` |
| `service_ids` | UUID[] | Không | — | Tập dịch vụ lẻ khách yêu cầu |
| `budget` | NUMERIC(15,2) | Có | — | Từ 0 đến 1.000.000.000, NULL khi chưa giới hạn giá |
| `max_duration_minutes` | SMALLINT | Không | — | Từ 15 đến 210, mặc định 210 |
| `baseline_price` | NUMERIC(15,2) | Không | — | Tiền hợp lệ, tổng giá nếu đặt riêng |
| `baseline_duration` | SMALLINT | Không | — | Lớn hơn 0, thời lượng đặt riêng |
| `candidate_count` | INTEGER | Không | — | Từ 0, số ứng viên hợp lệ trước khi lấy Top 3 |
| `min_price` | NUMERIC(15,2) | Có | — | Giá nhỏ nhất trong tập hợp lệ, theo `ck_rec_minima` |
| `min_duration` | SMALLINT | Có | — | Thời lượng nhỏ nhất trong tập hợp lệ, theo `ck_rec_minima` |
| `w_price` | NUMERIC | Không | — | Trọng số giá đã dùng, thuộc bộ `ck_rec_weights` |
| `w_duration` | NUMERIC | Không | — | Trọng số thời lượng đã dùng, cùng bộ |
| `w_history` | NUMERIC | Không | — | Trọng số lịch sử đã dùng, cùng bộ |
| `profile_revision` | BIGINT | Không | — | Từ 0, mặc định 0, phiên bản hồ sơ khi định tuyến |
| `engine_snapshot` | JSONB | Không | — | Đối tượng JSON, bản chụp kết quả đã kiểm chứng |
| `message` | TEXT | Không | — | Thông báo gửi cùng kết quả |
| `generated_at` | TIMESTAMPTZ | Không | — | Thời điểm sinh, mặc định `now()` |

| Ký hiệu | Ràng buộc |
|---|---|
| FK1 | `customer_id` tham chiếu `users(id)` |
| FK2 | `fk_rec_pet` ghép `(customer_id, pet_id)` đến `pets(owner_id, id)` |
| FK3 | `fk_rec_chat` ghép `(customer_id, conversation_id)` đến `booking_chat_sessions(customer_id, id)`. Khi dòng phiên bị xóa, chỉ `conversation_id` được đặt NULL |
| U1 | `uq_rec_retry` trên `(customer_id, request_key, call_no)` |
| U2 | `uq_rec_scope` trên `(id, customer_id, pet_id)` để phản hồi tham chiếu đúng phạm vi |

`ck_rec_mode` chỉ chấp nhận `knowledge-based-v1` với `COLD_START`, `FEATURE_DISABLED`, `MIXED_V1` hoặc `INVALID_PROFILE` và `adaptive-v2` với `ADAPTIVE` hoặc `EXPLICIT_PRIORITY`. Tập tiêu chí là `LOW_PRICE`, `SHORT_DURATION`, `FAMILIAR_SERVICE`. Có giá trị `priority` chỉ cho biết yêu cầu có ưu tiên. Cần đọc thêm `ranking_mode` để biết ưu tiên có được áp dụng hay không.

Theo `ck_rec_minima`, khi số ứng viên bằng 0, cả hai cực tiểu phải NULL. Khi có ứng viên, cả hai phải có giá trị, giá là tiền hợp lệ không vượt ngân sách nếu có và thời lượng trong khoảng từ 1 đến giới hạn yêu cầu. Hai cực tiểu có thể thuộc hai phương án khác nhau, kể cả phương án không lọt Top 3.

`idx_rec_history` hỗ trợ tra cứu theo khách, thú cưng và thời gian sinh giảm dần. `idx_rec_model` dùng phiên bản mô hình và thời gian sinh giảm dần. `idx_rec_chat` chỉ lập chỉ mục các dòng có mã phiên.

## 5.3. Phương án và các mốc tương tác

`recommendation_options` lưu tối đa ba dòng cho mỗi yêu cầu, theo thứ hạng đã sinh. Số dòng mong đợi bằng giá trị nhỏ hơn giữa 3 và `candidate_count`. Java kiểm tra điều kiện về số lượng này khi ghi.

| Cột | Kiểu PostgreSQL | Cho NULL | Khóa | Kiểm tra và ý nghĩa |
|---|---|---|---|---|
| `id` | UUID | Không | PK, U4 | Mã phương án cụ thể, mặc định `gen_random_uuid()` |
| `recommendation_id` | UUID | Không | FK1, U1–U4, I1, I2 | Mã yêu cầu chứa phương án |
| `plan_id` | UUID | Không | U3 | Mã xác định theo tập dịch vụ, dùng nhận diện thẻ PLAN |
| `service_ids` | UUID[] | Không | I1 | Tập dịch vụ của phương án, có thể gồm combo |
| `items_snapshot` | JSONB | Không | — | `ck_rec_items` yêu cầu mảng các đối tượng, số phần tử bằng độ dài `service_ids` |
| `generated_rank` | SMALLINT | Không | U1 | Hạng khi sinh từ 1 đến 3 |
| `offered_rank` | SMALLINT | Có | U2 | Hạng khi gửi từ 1 đến 3 nếu có |
| `total_price` | NUMERIC(15,2) | Không | — | Tiền hợp lệ, giá cả phương án |
| `duration_minutes` | SMALLINT | Không | — | Từ 1 đến 210, tổng thời lượng |
| `savings` | NUMERIC(15,2) | Không | — | Tiền hợp lệ, phần tiết kiệm so với mức tham chiếu |
| `feature_price` | NUMERIC | Không | — | Trong [0, 1], đặc trưng giá P |
| `feature_duration` | NUMERIC | Không | — | Trong [0, 1], đặc trưng thời lượng T |
| `feature_history` | NUMERIC | Không | — | Trong [0, 1], đặc trưng lịch sử H |
| `raw_score` | NUMERIC | Không | — | Trong [0, 1], điểm thô dùng xếp hạng V2, dùng chẩn đoán ở V1 |
| `score` | NUMERIC(6,2) | Không | — | Từ 0 đến 100, điểm hiển thị |
| `component_scores` | JSONB | Không | — | Đối tượng JSON chứa các điểm thành phần |
| `reasons` | TEXT[] | Không | — | `ck_rec_reasons` yêu cầu mảng một chiều có phần tử và không chứa NULL, giải thích từ hệ thống |
| `extra_services` | TEXT[] | Không | — | `ck_rec_extras` cho phép mảng rỗng hoặc một chiều không chứa NULL, mặc định `'{}'`, dịch vụ kèm thêm |
| `displayed_at` | TIMESTAMPTZ | Có | — | Lần đầu hệ thống ghi nhận hiển thị |
| `selected_at` | TIMESTAMPTZ | Có | I2 | Lần đầu ghi nhận chọn chính thức, mốc xét hạn phản hồi |

| Ký hiệu | Ràng buộc |
|---|---|
| FK1 | `recommendation_id` tham chiếu `recommendation_requests(id)` |
| U1 | `uq_rec_generated_rank` trên `(recommendation_id, generated_rank)` |
| U2 | `uq_rec_offered_rank` trên `(recommendation_id, offered_rank)`. Nhiều dòng chưa gửi có thể cùng để NULL |
| U3 | `uq_rec_plan` trên `(recommendation_id, plan_id)` |
| U4 | `uq_rec_option` trên `(recommendation_id, id)`, là đích tham chiếu của phản hồi |
| I1 | `uq_rec_service_set` trên `(recommendation_id, recommendation_service_set(service_ids))` loại các hoán vị trùng |
| I2 | `uq_rec_selected` trên `recommendation_id` với điều kiện `selected_at IS NOT NULL` |

`ck_rec_offered` đòi hỏi cả hai thời điểm tương tác đều NULL nếu `offered_rank` là NULL. Một phương án đã gửi có thể được chọn mà không có `displayed_at`. Chỉ mục duy nhất có điều kiện I2 cho phép nhiều phương án chưa chọn và tối đa một phương án đã chọn trong một yêu cầu. `ChatRecommendations.planId` sắp danh sách UUID theo thứ tự của Java, nối chuỗi bằng dấu phẩy rồi gọi `UUID.nameUUIDFromBytes` trên dữ liệu UTF-8. Cùng một gói ở yêu cầu khác có thể có cùng `plan_id` nhưng sẽ có `id` riêng.

`items_snapshot` giữ mã, tên, giá và thời lượng khi xếp hạng. `RecommendationTrackingService.engineSnapshot` lưu các trường đã kiểm tra như mức tham chiếu, cực tiểu, nhu cầu và phương án cùng điểm. Bản chụp này đủ để trình bày lại phần gợi ý, không lưu toàn bộ HTTP, tập danh mục đầu vào hoặc tất cả ứng viên bị loại. Khi sang bước đặt lịch, ứng dụng vẫn phải kiểm tra lại giá và tình trạng hiện tại.

## 5.4. Hồ sơ sở thích

`recommendation_preferences` có tối đa một dòng cho mỗi cặp khách hàng và thú cưng.

| Cột | Kiểu PostgreSQL | Cho NULL | Khóa | Kiểm tra và ý nghĩa |
|---|---|---|---|---|
| `customer_id` | UUID | Không | PK, FK1, FK2 | Chủ hồ sơ |
| `pet_id` | UUID | Không | PK, FK2 | Thú cưng được cá nhân hóa |
| `w_price` | NUMERIC | Không | — | Trọng số giá thuộc `ck_pref_weights`, mặc định `35::NUMERIC(36,34) / 60` |
| `w_duration` | NUMERIC | Không | — | Trọng số phút cùng bộ, mặc định `15::NUMERIC(36,34) / 60` |
| `w_history` | NUMERIC | Không | — | Trọng số lịch sử cùng bộ, mặc định `10::NUMERIC(36,34) / 60` |
| `feedback_count` | BIGINT | Không | — | Từ 0, mặc định 0, số cập nhật đã chấp nhận |
| `created_at` | TIMESTAMPTZ | Không | — | Lúc tạo hồ sơ, mặc định `now()` |
| `updated_at` | TIMESTAMPTZ | Không | — | Lúc cập nhật, mặc định `now()`, lệnh cập nhật dùng `clock_timestamp()` |

PK ghép `(customer_id, pet_id)`. FK1 tham chiếu `users(id)`. FK2 là `fk_pref_pet` tham chiếu cùng lúc `pets(owner_id, id)`. Việc đổi thú cưng đổi khóa tra cứu kể cả khi tài khoản giữ nguyên. Các cột trọng số dùng `NUMERIC` không khai báo số chữ số cố định. Phép ép kiểu `NUMERIC(36,34)` chỉ xuất hiện trong biểu thức mặc định. Khi khởi tạo bằng `getOrCreateForUpdate`, Java truyền rõ giá trị từ `Weights.defaults()`.

## 5.5. Lịch sử phản hồi

`recommendation_feedback` ghi một lần học đã chấp nhận. Các trường `before_*` lấy từ hồ sơ hiện hành dưới khóa, còn `after_*` chứa kết quả EMA tương ứng.

| Cột | Kiểu PostgreSQL | Cho NULL | Khóa | Kiểm tra và ý nghĩa |
|---|---|---|---|---|
| `recommendation_id` | UUID | Không | PK, FK1, FK2 | Một phản hồi tối đa cho mỗi yêu cầu |
| `option_id` | UUID | Không | FK2 | Phương án khách giải thích |
| `customer_id` | UUID | Không | FK1, FK3, U1 | Khách gửi phản hồi |
| `pet_id` | UUID | Không | FK1, FK3, U1 | Thú cưng của hồ sơ được cập nhật |
| `reasons` | TEXT[] | Không | — | Một trong bảy mảng chuẩn của `ck_feedback_reasons` |
| `alpha` | NUMERIC | Không | — | Lớn hơn 0 và không quá 1, mặc định 0,1 |
| `before_price` | NUMERIC | Không | — | Trọng số giá trước học, thuộc `ck_feedback_before` |
| `before_duration` | NUMERIC | Không | — | Trọng số phút trước học, cùng bộ |
| `before_history` | NUMERIC | Không | — | Trọng số lịch sử trước học, cùng bộ |
| `after_price` | NUMERIC | Không | — | Trọng số giá sau học, thuộc `ck_feedback_after` |
| `after_duration` | NUMERIC | Không | — | Trọng số phút sau học, cùng bộ |
| `after_history` | NUMERIC | Không | — | Trọng số lịch sử sau học, cùng bộ |
| `profile_revision` | BIGINT | Không | U1 | Từ 1, phiên bản mới sau lần học |
| `created_at` | TIMESTAMPTZ | Không | — | Thời điểm chấp nhận, mặc định `now()`, Java truyền thời điểm kiểm tra lần cuối |

| Ký hiệu | Ràng buộc |
|---|---|
| FK1 | `fk_feedback_request` ghép `(recommendation_id, customer_id, pet_id)` đến `recommendation_requests(id, customer_id, pet_id)` |
| FK2 | `fk_feedback_option` ghép `(recommendation_id, option_id)` đến `recommendation_options(recommendation_id, id)` |
| FK3 | `fk_feedback_profile` ghép `(customer_id, pet_id)` đến `recommendation_preferences(customer_id, pet_id)` |
| U1 | `uq_feedback_revision` trên `(customer_id, pet_id, profile_revision)` |

`idx_feedback_history` sắp theo khách, thú cưng và thời điểm tạo giảm dần. Nếu ký hiệu P là `LOW_PRICE`, D là `SHORT_DURATION` và H là `FAMILIAR_SERVICE` thì bảy mảng hợp lệ theo thứ tự chuẩn là [P], [D], [H], [P,D], [P,H], [D,H] và [P,D,H]. Đây là lý do khách nêu. Cột cùng tên ở bảng phương án lưu lời giải thích do hệ thống sinh.

**Ví dụ phân biệt phiên bản.** Hai yêu cầu cùng đọc hồ sơ ở phiên bản 4. Nếu cả hai lựa chọn nhận phản hồi hợp lệ, phản hồi nào lấy khóa hồ sơ trước có thể ghi phiên bản 5. Phản hồi còn lại sẽ tính trên hồ sơ 5 để ghi phiên bản 6. Cả hai dòng yêu cầu vẫn giữ `profile_revision = 4`. Trọng số trước học ở lần thứ hai vì vậy có thể khác trọng số dùng khi sinh gợi ý. Với ưu tiên tức thời, yêu cầu còn có thể dùng vectơ riêng hoàn toàn khác trọng số đang lưu.

## 5.6. Phiên Booking Chat

| Cột của `booking_chat_sessions` | Kiểu PostgreSQL | Cho NULL | Khóa | Kiểm tra và ý nghĩa |
|---|---|---|---|---|
| `id` | UUID | Không | PK, U1 | Mã cuộc trò chuyện do ứng dụng sinh |
| `customer_id` | UUID | Không | FK1, U1, I1 | Chủ phiên |
| `revision` | BIGINT | Không | — | Mặc định 0, tăng khi chốt lượt mới |
| `state` | TEXT | Không | — | Trạng thái tuần tự hóa dạng JSON, mặc định `'{}'` |
| `last_request_id` | VARCHAR(80) | Có | — | Mã lượt cuối đã xử lý |
| `last_response` | TEXT | Có | — | Phản hồi cuối đã tuần tự hóa |
| `confirmed_booking_id` | UUID | Có | FK2 | Mã lịch nếu đã xác nhận |
| `expires_at` | TIMESTAMPTZ | Không | — | Hạn phiên, `open` đặt bằng `now()` cộng 24 giờ |
| `updated_at` | TIMESTAMPTZ | Không | — | Mặc định `now()`, được cập nhật khi chốt lượt |
| `initial_request_id` | VARCHAR(80) | Có | I1 | V47, `ck_chat_initial_request` yêu cầu khác rỗng sau `btrim` nếu có |
| `last_request_hash` | BYTEA | Có | — | V47, `ck_chat_request_hash` yêu cầu đúng 32 byte nếu có |

FK1 tham chiếu `users(id)`. FK2 tham chiếu `bookings(id)`. U1 là `uq_chat_customer_id` trên `(customer_id, id)`. I1 là `uq_chat_initial_request` trên `(customer_id, initial_request_id)` khi mã mở phiên khác NULL. Chỉ mục `idx_booking_chat_customer` dùng `customer_id` và `expires_at`. Giữ hai cột mới có thể NULL cho phép tồn tại các phiên cũ. `revision` ở đây đếm lượt hội thoại, độc lập với số lần học. Hạn phiên tính từ khi mở, hạn gửi phản hồi tính từ thời điểm chọn.

## 5.7. Định danh, băm nội dung và gửi lại

`RecommendationRequestIdentity` tách khóa tìm kiếm khỏi dấu băm để phát hiện việc dùng lại một mã cho dữ liệu khác. `RequestHash` giữ 32 byte SHA-256 tính trên dữ liệu UTF-8, sao chép mảng khi nhận và khi đọc, so sánh theo nội dung. Dấu băm hỗ trợ đối chiếu yêu cầu. Quyền truy cập vẫn do Spring Security, phạm vi truy vấn và kiểm tra quyền sở hữu quyết định.

| Phạm vi | Khóa và quy tắc đối chiếu |
|---|---|
| DIRECT | `DIRECT:client:` nối `requestId`, `call_no = 0`. Nếu thiếu mã, máy chủ tạo `DIRECT:server:` nối UUID ngẫu nhiên. Hai lần gửi thiếu mã thường tạo hai yêu cầu độc lập. |
| CHAT_RULE hoặc CHAT_AGENT | Tên nguồn và dấu hai chấm nối biểu diễn hệ 16 của SHA-256 trên mảng JSON gồm 1, mã khách, mã phiên, mã lượt và nguồn. `call_no` bắt đầu từ 0 theo vị trí trong danh sách lần gọi đã chuẩn bị của lượt. |
| Nội dung gợi ý | JSON theo thứ tự `v` bằng 1, `source`, `petId`, `serviceIds` sắp theo chuỗi UUID, `budget` dạng chuỗi thập phân thường đã bỏ số 0 dư, `maxDurationMinutes` mặc định 210 và `priority`. Giá trị thiếu được ghi NULL ở các trường tùy chọn. Với chat, băm mảng gồm chuỗi JSON này và cờ `mixed`. |
| Phiên chat | `last_request_hash` băm kết quả `encode(request)` của toàn bộ đối tượng yêu cầu chat. `usedRequestIds` trong trạng thái lưu dấu băm mã lượt trước ở dạng Base64 URL không có ký tự đệm. |

`RecommendationTrackingService.findExisting` có thể phát lại kết quả theo khóa với nội dung khớp. Tra cứu trước khi gọi Python chưa giữ chỗ cho khóa. Tại bước ghi, `RecommendationTrackingRepository.save` dùng `ON CONFLICT ON CONSTRAINT uq_rec_retry DO NOTHING RETURNING *`. Nếu không chèn được, một câu lệnh mới đọc bản ghi thắng và so băm. Chỉ bên chèn thành công ghi các phương án. Hai lời gọi Python vẫn có thể diễn ra khi yêu cầu đồng thời, còn dữ liệu gợi ý chỉ được lưu một lần theo khóa.

`BookingChatService.open` xử lý cạnh tranh trên chỉ mục mở phiên, đọc lại mã phiên nếu đã có, rồi khóa dòng theo cả khách và mã phiên. `replay` kiểm tra hạn, mã lượt cuối và dấu băm để phát lại phản hồi sau khi làm mới trạng thái mời phản hồi. Mã cũ hơn, cùng mã nhưng nội dung khác hoặc phiên bản sai sẽ bị từ chối. Một phiên cũ thiếu dấu băm không thể xác thực lần gửi lại cuối. Khách vẫn có thể tiếp tục bằng mã mới và phiên bản hiện tại.

## 5.8. Khóa dòng và giới hạn bảo vệ

| Rủi ro | Cơ chế trong mã |
|---|---|
| Truy cập dữ liệu khách khác | Java lấy mã khách từ danh tính đã xác thực. Truy vấn yêu cầu, phương án và phiên giới hạn theo khách. `PetRepository.lockActiveOwnedPet` yêu cầu đúng chủ, thú cưng đang hoạt động và khóa `FOR SHARE`. Các khóa ngoại ghép giữ quan hệ nhất quán khi ghi. |
| Chọn hai phương án | `markSelected` khóa yêu cầu bằng `FOR UPDATE`, kiểm tra lần chọn trước và dùng `uq_rec_selected` làm ràng buộc cuối. Gửi lại đúng lựa chọn giữ mốc ban đầu. `markDisplayed` chỉ ghi khi chưa có thời điểm hiển thị. |
| Phản hồi trùng | Sau khóa chia sẻ thú cưng, `submitFeedback` khóa yêu cầu bằng `FOR UPDATE` và tra bản ghi cũ. PK trên `recommendation_id` và `insertIfAbsent` ngăn chèn hai lần. Chỉ bản ghi mới làm tăng `feedback_count`. |
| Mất cập nhật | `getOrCreateForUpdate` chèn hồ sơ nếu thiếu, sau đó đọc bằng `FOR UPDATE`. `updateWeights` yêu cầu số đếm mong đợi, phiên bản mới kế tiếp và khớp cả hai bộ trọng số với dòng phản hồi. Giao dịch thất bại nếu đối chiếu sai. |
| Học nhầm thú cưng | Hồ sơ được khóa theo cặp khách và thú cưng lấy từ yêu cầu đã lưu. FK ghép nối phản hồi với cùng yêu cầu, đúng phương án và đúng hồ sơ. |
| Ghi dở một lần học | Chèn phản hồi và cập nhật hồ sơ nằm trong cùng giao dịch Java. Nếu cập nhật hoặc đối chiếu cuối thất bại, giao dịch bị hủy. |

Các khóa ngoại không kiểm tra thay cho ứng dụng các điều kiện thời gian, cờ V2, hành vi thực sự trên màn hình, lựa chọn đúng luồng hay công thức EMA. Ví dụ FK của phản hồi chứng minh phương án thuộc yêu cầu. `RecommendationFeedbackService` còn phải đọc `offered_rank` và `selected_at` để xác định phương án đó đã được gửi và đã được chọn. Trình tự các giao dịch được minh họa trong [chương kiến trúc](04-system-architecture.md).
