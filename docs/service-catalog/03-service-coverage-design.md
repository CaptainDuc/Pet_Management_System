# 03 · Từ nhu cầu tới dịch vụ và điều kiện theo thú cưng

## Hành vi đã kiểm tra trong source

Trong chương này, đường dẫn Java bắt đầu tại `services/backend/src/main/java/com/petcare/platform/`. Phần Python nằm ở `ai/recommendation/`. [05](05-catalog-simulation.md) kiểm tra đầu ra của các hàm thực tế.

|Bước|Python|Java và giới hạn|
|---|---|---|
|Xác định nhu cầu|`main.py / RecommendRequest.valid_needs` loại ID trùng trong catalog và request, từ chối ID không tồn tại hoặc có con.|`ai/service/RecommendationService.needs, catalog, bookable` lấy active, bỏ requiresVeterinarian và tên lâm sàng theo `ClinicFaq.isClinicalService`. Chỉ ID không có con được chọn làm nhu cầu. `Recommendation.Request`, `RecommendationRequestIdentity.Input` giới hạn 1–6 UUID khác nhau, 15–210 phút (mặc định 210), ngân sách tùy chọn 0–1 tỷ. Luồng tracked kiểm tra độ chính xác tiền và quyền sở hữu pet.|
|Tạo baseline|`generate_plans` lấy đúng các ID lẻ đã chọn, tính tổng giá và phút kể cả khi vượt giới hạn.|`RecommendationValidator.validate` dựng lại qua `candidate`, đối chiếu cả hai tổng. Baseline vẫn dùng để báo tiết kiệm khi bản thân bị lọc.|
|Xét gói|Duyệt từng mục có `includedServiceIds`. Bỏ gói có con vắng khỏi catalog hoặc con lại là gói. Tập phủ bằng hợp của included và covered. Bắt buộc giao với nhu cầu khác rỗng.|`CareService.coveredServiceIds` mở rộng tập con. `RecommendationService.catalog` bổ sung ánh xạ của chính ID rồi bỏ ID của nó. Validator xét riêng từng gói, bỏ qua gói không thay được nhu cầu nào.|
|Bù và khử trùng|Mỗi gói được ghép với đúng các ID lẻ chưa phủ. Sắp theo chuỗi UUID và dùng tuple làm khóa của dict. Không ghép thêm mục tùy chọn. Không gộp hai gói chỉ vì cùng công việc.|`RecommendationValidator` dựng danh sách theo cùng quy tắc. Mỗi gói có ID riêng nên mỗi tập tạo ra duy nhất với catalog sạch. `rank_adaptive` từ chối trùng tập. V47 có chỉ mục theo tập service_ids trong cùng request. Những cơ chế này không phát hiện hai ID làm cùng việc.|
|Chi phí, thời gian|`price` cộng giá mục bán và `duration` cộng phút mục bán, không bung con. Lọc thời gian rồi ngân sách bằng ≤. Không có ứng viên thì `explain_limits` gợi ý nới giới hạn, không trả gói vi phạm.|`candidate/add` dùng BigDecimal và tổng phút, kiểm tra cả hai. Chưa áp ưu đãi, không tìm slot, không xét lịch nhân viên. `CatalogService.apply` đòi bội 15 và tối đa 210 cho một dịch vụ. Giới hạn tối đa từ khách có thể không tròn 15.|
|Lịch sử|`generate_plans` và `adaptive._score` chỉ so với `historyServiceIds`.|`pet/service/PetService.careHistory` lấy dòng COMPLETED của đúng chủ và pet, `RecommendationService.catalog` gom tập ID. ID gói không lan sang con hay ngược lại. Không tính tần suất, gần đây, lượt xem hay lựa chọn chưa hoàn tất.|
|Kiểm tra kết quả|`rank` trả `recommendations` ở V1 và `options` ở V2. `option` nêu tiết kiệm và bước thêm. Một con là thêm nếu cả ID con và tập covered của nó không giao nhu cầu.|`RecommendationClient.decode` đọc trường đúng phiên bản và chuỗi thập phân chẩn đoán. `RecommendationValidator.validate/evaluate/check` so toàn pool, số ứng viên, min, Top 3, items, tổng, savings, features, raw, điểm thành phần, lý do và extras. Lệch thì báo unavailable 503, không tự dùng thứ tự khác.|

`RecommendationWorkflow` là đường DIRECT qua controller. Ngân sách lẻ hơn hai chữ số sau dấu thập phân của client cũ chỉ đi `untrackedV1` khi thiếu requestId và priority. `RecommendationService.recommend` là hàm legacy V1 riêng với kiểm tra tập giao và tổng cơ bản, không phải đường `RecommendationCore.generate` của V2.

```mermaid
flowchart TD
  A["ID lẻ đã xác nhận và giới hạn"] --> B["Catalog đủ điều kiện và History"]
  B --> C["Baseline và tổng gốc"]
  B --> D["Duyệt từng combo phẳng"]
  D --> E{"Con hợp lệ và phủ ít nhất một ID?"}
  E -->|Có| F["Một combo + các ID lẻ thiếu"]
  E -->|Không| G["Bỏ combo đó"]
  C --> H["Khử trùng theo tập UUID"]
  F --> H
  H --> I["Lọc phút và ngân sách"]
  I --> J{"Còn ứng viên?"}
  J -->|Không| K["Trả danh sách rỗng và gợi ý giới hạn"]
  J -->|Có| L["Tính minima trên toàn bộ tập hợp lệ"]
  L --> M["Xếp hạng V1 hoặc V2 rồi lấy tối đa 3"]
  M --> N["Java tái dựng và xác minh"]
  K --> N
```

### Xếp hạng và học

Với P là giá, T là phút, p = minP/P (bằng 1 nếu P = 0), t = minT/T và h = số ID bán trùng lịch sử / số ID bán trong phương án. Minima độc lập, lấy sau lọc. Giá tiết kiệm hiển thị là max(0, giá baseline − P).

- **V1** · `rank_v1` cộng 40 + round₂(35p) + round₂(15t) + round₂(10h), làm tròn HALF_UP rồi sắp giảm theo điểm hiển thị. Phép chia thành phần theo precision 28, Java MathContext(28, HALF_EVEN). `v1_diagnostics` tính raw theo trọng số mặc định với DECIMAL128, chỉ dùng đối chiếu.
- **V2** · `rank_v2 → adaptive.rank_adaptive → _score` kiểm tra trọng số trong [0,1], tổng sai lệch tối đa 10⁻⁹. raw = min(1, wp·p + wt·t + wh·h). Dùng DECIMAL128 (34 chữ số, HALF_EVEN), sắp theo raw giảm dần trước khi làm tròn. Điểm hiển thị round₂(40 + 60·raw) HALF_UP, có thể chênh tổng phần đã làm tròn. Cả hai phá hòa theo giá tăng, phút tăng, danh sách chuỗi UUID tăng. Không chỉ xếp lại Top 3 của V1.
- **Định tuyến** · `RecommendationRouting.select` xét mixed trước, sau đó cờ tắt, hồ sơ lỗi, thiếu hồ sơ hoặc feedbackCount bằng 0. Các nhánh này lần lượt dùng MIXED_V1, FEATURE_DISABLED, INVALID_PROFILE, COLD_START. Hồ sơ học hợp lệ mới dùng ADAPTIVE. Priority rõ ràng áp vector một tiêu chí EXPLICIT_PRIORITY cho lượt hiện tại, riêng FAMILIAR_SERVICE thiếu lịch sử quay về trọng số học. Profile không hợp lệ hoặc không truyền được cũng dùng INVALID_PROFILE.
- **EMA** · `RecommendationPreference.Weights.defaults` = (35,15,10)/60. `PreferenceCalculator.feedbackVector` chuẩn hóa lý do khác nhau và chia đều phần 1 cho lý do được chọn. `update` tính w′ = 0,9w + 0,1v với từng phép nhân và cộng DECIMAL128. `RecommendationFeedbackService` kiểm tra quyền, cờ, mode, phương án đã offered và selected, trong [selectedAt, selectedAt+24h), xử lý retry và khóa hồ sơ. COLD_START, ADAPTIVE, EXPLICIT_PRIORITY có thể học. Một recommendation chỉ có một feedback, hồ sơ theo cặp chủ–pet. DISPLAYED, SELECTED và đặt lịch riêng không tự cập nhật EMA.

### Ma trận khả năng hiện tại

|Trường hợp|Kết luận và ví dụ|
|---|---|
|Một hoặc nhiều dịch vụ lẻ|Có baseline 1–6 ID. S04 + S10 vẫn có thể vào baseline vì hai ID khác nhau.|
|Một combo|Có ở đầu ra, ví dụ S06. Không đưa ID gói vào request nhu cầu. Booking thuần túy có thể đặt trực tiếp gói.|
|Combo và lẻ|Có, ví dụ S15 + S01 khi cần tắm, tai, móng. Chấp nhận bước ngoài nhu cầu và hiện extras.|
|Hai combo|Engine và validator không sinh. `CatalogService.selection` có thể nhận hai gói không giao nhau cho booking thủ công nếu thỏa lịch và nhân sự.|
|Tương đương / nâng cấp|Không có thay thế lẻ tổng quát. `CareService.expandCoverage` mã hóa **hai ánh xạ một chiều** S10→S04 và S11→S05. S15 có S10 nên phủ S04. Chọn S04 không tự sinh S10 bán lẻ. S04 không phủ S10. S03 đã tắt, không có ánh xạ tự động S03→S09 trong engine.|
|Theo thú cưng|Kiểm tra quyền, active và History của pet. Request engine dịch vụ không có species, giống, cân nặng, tuổi hay loại lông. Sản phẩm có quy tắc riêng.|
|Chat nêu tên gói|`ChatRecommendations.parse` có thể bung thành ID lẻ để so sánh, làm mất ý định đặt chính xác. S07 có 7 và S08 có 8 con, vượt trần 6. Cần tách luồng đặt gói chính xác khỏi luồng tư vấn.|

`CatalogService.selection` lấy tập con mở rộng rồi thêm ID bán. Với lẻ không có con, tập ấy chỉ còn chính ID. Vì thế hai ID lẻ tương đương có thể lọt. API dịch vụ trả covered theo con, còn payload AI có cả quan hệ từ chính ID. Đây là chỗ cần thống nhất trước mở rộng.

## Đề xuất quan hệ nghiệp vụ

|Khái niệm|Quyết định thiết kế|
|---|---|
|Service Need|Mục tiêu trung lập, có phạm vi tối thiểu và mã ổn định. Ví dụ BATH_FULL cần tắm, sấy và chải. Ghi thêm danh sách việc khách loại trừ.|
|Service|Đơn vị bán có UUID, tên và giá/giờ hiệu lực. Tên, alias và nhóm giao diện không chứng minh tương đương.|
|Service Combo|Một service bán theo gói, con là ID lẻ khác nhau, kỹ năng và giá của gói độc lập. Không đặt gói chứa gói.|
|Service Coverage|Quan hệ được duyệt giữa dịch vụ và nhu cầu. Phân biệt đủ phạm vi, nâng cấp và bổ sung. Công việc thực dùng để chống trùng phải tách khỏi danh sách ID thay thế.|
|Service Eligibility|Điều kiện có nguồn duyệt, phiên bản, phạm vi, cách xử lý thiếu dữ liệu. Áp trên gói và mọi con. Không dùng EMA để vượt điều kiện.|
|Lựa chọn của khách|Mỗi dòng có loại GENERAL hoặc EXACT, mã need hoặc UUID, quyết định đồng ý bước thêm và giới hạn. Ghi cách giải quyết vào snapshot nếu mở rộng hợp đồng.|

```mermaid
erDiagram
  SERVICE_NEED ||--o{ SERVICE_COVERAGE : "phạm vi"
  SERVICE ||--o{ SERVICE_COVERAGE : "đáp ứng"
  SERVICE ||--o{ SERVICE_COMBO : "gói bán"
  SERVICE ||--o{ SERVICE_COMBO : "bước lẻ"
  SERVICE ||--o{ SERVICE_ELIGIBILITY : "điều kiện"
  SERVICE_NEED o|--o{ REQUEST_LINE : "GENERAL"
  SERVICE o|--o{ REQUEST_LINE : "EXACT"
  SERVICE ||--o{ SERVICE_RELATION : "nguồn"
  SERVICE ||--o{ SERVICE_RELATION : "đích"
```

Đây là mô hình logic. REQUEST_LINE chỉ có một trong hai đích. Hai cạnh SERVICE_COMBO biểu diễn vai trò của hai khóa. SERVICE_RELATION là phần tùy chọn của hướng C.

**Quy tắc phân giải đề xuất**

1. Nhu cầu chung “tắm” cần làm rõ phạm vi rút gọn hay đầy đủ. Với BATH_FULL, S01 đáp ứng. Có thể xét L02 nếu quy trình đủ ba bước được duyệt và khách đồng ý phần khử mùi. L01 thiếu chải nên chỉ đáp ứng BATH_SHORT. Phiên bản đầu cho khách xác nhận một ID trước khi gọi engine.
2. Chọn đúng ID lẻ thì giữ ID đó, chỉ cho phép gói có đúng bước và được đồng ý nếu khách cho phép so gói. Khi khách yêu cầu “chỉ dịch vụ này” hoặc đặt đích danh một gói, dùng booking trực tiếp. Không dùng coverage thay ID bắt buộc. “Tắm dưỡng lông” xác nhận C05 hoặc S01 + L12 có đủ hai bước, tuyệt đối không thay bằng tắm nhanh.
3. Tương đương cần chứng minh đủ phạm vi cho need cụ thể và điều kiện phù hợp. Nâng cấp có hướng, chỉ đề xuất khi khách cho phép và trong giới hạn. S10 đáp ứng thao tác cắt nhưng không thay cho “chỉ cắt, không mài”. Bổ sung như L10 không đáp ứng L09. Không suy bắc cầu, không suy quan hệ từ chuỗi con của tên.
4. Từ chối hoặc hỏi lại khi thao tác bị cấm, điều kiện bắt buộc chưa rõ, hai lần tắm trong một lịch, gói chứa bước khách loại trừ hoặc ID đã tắt. Tính hợp lệ trên tập thao tác trước xếp hạng. Không âm thầm bỏ bước hoặc đổi tên lịch sử.
5. Nếu sau này hỗ trợ nhiều lựa chọn cho một need, neo baseline vào ID lẻ chuẩn đã hiển thị và xác nhận, lưu phiên bản giá và phút. Khi thiếu mốc so sánh phải hỏi lại hoặc không hiển thị tiết kiệm. Không tự chọn mốc đắt nhất. Mỗi phương án tính tiền một lần theo ID bán. Mỗi nhóm thao tác loại trừ lẫn nhau xuất hiện tối đa một lần.

## Ba hướng triển khai

|Tiêu chí|A · Giữ schema, combo phẳng|B · Need và coverage|C · Quan hệ dịch vụ và điều kiện|
|---|---|---|---|
|Phức tạp|Thấp. ID lẻ và cạnh hiện hữu|Vừa–cao. Mô hình need, map và hợp đồng mới|Cao. Quan hệ có hướng, xung đột, quy tắc và phiên bản|
|Mở rộng|Tốt cho gói, yếu cho thay thế lẻ|Một need dùng được nhiều dịch vụ, tái dùng theo kênh|Linh hoạt theo từng cặp và bối cảnh, số cạnh có thể bậc hai|
|Đúng nghiệp vụ|Đúng khi ID rõ và không trùng việc. Cần chặn xung đột riêng|Tách được chung và chính xác khi giữ khóa lựa chọn|Chi tiết nhất nếu kiểm soát bất đối xứng, vòng và nguồn quy tắc|
|V1/V2|Dùng nguyên rank và hợp đồng. Nếu lọc xung đột theo phương án phải đồng bộ hai phía|Có thể giữ công thức, thay sinh và kiểm tra pool, hỗ trợ request cũ|Cần chung phiên bản luật, snapshot và hành vi fallback cho cả hai|
|Dữ liệu cũ|Giữ UUID, giá đã đặt và History|Ánh xạ có duyệt, cho phép các ID cũ chưa map tiếp tục đi đường cũ|Cần lịch sử hiệu lực và kiểm toán quan hệ, không diễn giải lại đơn cũ|
|Hiệu năng|Tối đa 1 + số gói trước lọc, quét catalog|Tra chỉ mục theo need, tổ hợp thay thế có thể nhân lên|Duyệt cạnh và điều kiện, cần giới hạn độ sâu và đo tải|
|Giải thích|Nêu ID, thành phần và bước thêm|Nêu need được phủ và bước còn thiếu|Giải thích được vì sao nâng cấp, cấm hoặc cần xác nhận nếu lưu nguồn|
|Khối lượng|Danh mục, kiểm tra xung đột, alias, UI và kiểm thử|Thêm DB, quản trị, DTO, danh tính request, tracking, hai engine và backfill|Thêm toàn bộ vòng đời luật và kiểm thử tương tác nhiều điều kiện|

**Chọn A cho 4.2 với giới hạn rõ**. Đo được giá trị từ các gói phẳng, chưa có dữ liệu xác thực cho ma trận tương đương hay phân loại lông. Giữ đúng thuật toán EMA và xếp hạng. Cần giải quyết xung đột giữa các ID ngay ở lựa chọn, tạo pool, validator và booking. Với cặp mục xung đột chỉ xuất hiện khi ghép gói, kiểm tra riêng từng phương án trước minima, lọc từng dịch vụ một là chưa đủ. Không phát hành gói tạo xung đột nếu chưa có chặn tương ứng.

Chuyển sang **B** khi cần so nhiều dịch vụ lẻ từ một yêu cầu chung mà không yêu cầu khách chốt ID trước. Ưu tiên bảng `service_needs`, `service_coverage` với khóa (service_id, need_id), chỉ mục ngược, loại phủ và nguồn phê duyệt. Đọc tương thích UUID cũ. Thử đối chiếu song song trên fixture trước bật theo phiên bản. **C** chỉ đáng đầu tư khi có nhiều loại nâng cấp, cấm kết hợp hoặc điều kiện được xác nhận mà B không biểu đạt được. Chưa đề nghị thêm bảng ở bước hiện tại.

## Điều kiện theo thú cưng

`pet/domain/Pet.java`, `pet/dto/CreatePetRequest.java`, V1, V30 và V44 cho biết các trường sau. SELECT tổng hợp trên 12 pet active local cho biết mức điền, không dùng hồ sơ thật trong phép đo.

|Dữ liệu|Hiện trạng|Cách dùng được đề xuất|
|---|---|---|
|Loài|species bắt buộc, DOG/CAT cho ghi mới, V30 dùng NOT VALID cho dữ liệu cũ|Chỉ lọc nếu có danh sách loài phục vụ đã xác nhận. Giá trị cũ không rõ cần chủ xác nhận.|
|Giống|breed_id tùy chọn, breeds có tên, loài, mô tả. 0/12 có ID|Không suy loại lông hay kỹ thuật từ tên giống. Không chặn mặc định.|
|Cân nặng|weight kg tùy chọn, 10/12 có giá trị|Chỉ dùng cho ngưỡng vận hành do cơ sở duyệt và còn hiệu lực. Chưa đặt ngưỡng.|
|Tuổi|Không có tuổi lưu riêng. 3/12 có date_of_birth|Tính tuổi tại ngày hẹn nếu có ngày hợp lệ. Thiếu hoặc ngày tương lai là chưa rõ.|
|Loại lông|Không có trường coat type chuẩn trên Pet hay breeds|Hỏi trực tiếp nhu cầu chải, không phỏng đoán. Nếu sau này cần lưu thì cho phép unknown.|
|Khác|ownerId, active, gender, name, photoUrl, notes, allergies (5/12 có giá trị khác null)|Chủ và trạng thái bắt buộc. Ghi chú và dị ứng là dữ liệu tự do, không gửi sang engine để tự suy chẩn đoán. Chuyển xác nhận thủ công khi liên quan sản phẩm theo quy trình đã duyệt.|

```mermaid
flowchart TD
  A["Xác minh chủ và pet active"] --> B{"Được truy cập?"}
  B -->|Không| X["Dừng"]
  B -->|Có| C["Chọn đúng phạm vi, loại mục tắt và ngoài nghiệp vụ"]
  C --> D["Xét điều kiện đã duyệt của mục và toàn bộ con"]
  D -->|Thiếu dữ liệu bắt buộc| E["Hỏi lại hoặc giữ để nhân viên xác nhận"]
  D -->|Không đạt| F["Loại mục và gói phụ thuộc"]
  D -->|Đạt hoặc không có luật| G["Sinh phương án và kiểm tra xung đột thao tác"]
  G --> H["Lọc ngân sách và phút"]
  H --> I["Xếp hạng theo giá, phút và History"]
  I --> J["Xác nhận bước thêm, kiểm tra lại khi đặt và tìm nhân viên có slot"]
```

**Ràng buộc cứng** gồm quyền, active, phạm vi đã chốt, điều khách cấm, dữ liệu bắt buộc theo quy tắc có căn cứ, hạn mức tiền và phút. Nếu mất ID bắt buộc, trả lý do hoặc hỏi lại. **Ưu tiên mềm** gồm thích nhanh, giá thấp, quen thuộc. Thiếu thuộc tính tùy chọn thì giữ trung tính, thiếu History thì h = 0, không tái chuẩn hóa trọng số. Không có ngưỡng chăm sóc mới nào được sử dụng trong mô phỏng.
