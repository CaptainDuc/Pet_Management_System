# 11. Kịch bản bảo vệ trong 6 phút

Kịch bản giữ nguyên nhu cầu và giới hạn để cho thấy một phản hồi có thể đổi hạng hai phương án. Ba phép kiểm tra tiếp theo xác nhận mỗi thú cưng có hồ sơ riêng, ưu tiên tức thời chỉ có hiệu lực trong một lượt và gửi lại cùng phản hồi không làm hệ thống học thêm.

Giải nén cả gói, mở [bản trình chiếu ngoại tuyến](demo/index.html) và [bảng điều khiển thực nghiệm](../experiments/adaptive-v2/index.html) trong hai thẻ trình duyệt. Dùng phím trái, phải hoặc 1–7. Các ảnh Web là ảnh của kiểm thử Bước 2.9. Bảng điểm và trạng thái lấy từ kiểm thử tích hợp Bước 2.7–2.8. Các nút trong bản trình chiếu chỉ đổi nội dung đã có. Trang không gọi API, không tính lại thứ hạng và không cần tài khoản.

Nếu có mã nguồn và môi trường kiểm thử cô lập, chạy trước các ca HTTP ở mục 11.3. Có thể chiếu dòng kết quả của ca DIRECT cùng ảnh Web. Phân biệt rõ ba loại bằng chứng khi trình bày, gồm ảnh đã ghi, kết quả chạy kiểm thử và số liệu ngoại tuyến. Không giới thiệu bản phát lại như một phiên tương tác trực tiếp với máy chủ.

## 11.1. Dữ liệu và điều kiện ban đầu

| Thành phần | Dữ liệu tổng hợp cần có |
|---|---|
| Chủ sở hữu | Một khách `CUSTOMER` có quyền `booking:create`, do bộ kiểm thử sinh. Không mở màn hình đăng nhập hoặc hiển thị thông tin xác thực khi trình chiếu. |
| Thú cưng | Mimi chưa có hồ sơ sở thích hay lịch sử dịch vụ hoàn thành. Bông cùng chủ, chưa có phản hồi. Trong ca Chat, Bông được thêm sau khi kiểm tra Mimi. |
| Nhu cầu A | Dưỡng mượt, dịch vụ lẻ 100.000 đồng, 60 phút. |
| Dịch vụ bổ sung | Ủ mềm, dịch vụ lẻ 50.000 đồng, 15 phút. |
| Phương án B | Gói siêu tốc gồm A và Ủ mềm, giá niêm yết riêng 140.000 đồng, 30 phút. |
| Điều kiện so sánh | Chọn nhu cầu A, tối đa 300.000 đồng và 90 phút, không gửi ưu tiên khi so trước và sau. Danh mục thử chỉ có hai phương án hợp lệ cho nhu cầu này. |
| Cấu hình | Bật thích nghi riêng bằng thuộc tính động của lớp kiểm thử. Mặc định trong `services/backend/src/main/resources/application.yml` vẫn là `AI_RECOMMENDATION_V2_ENABLED:false`. |

Chat và Web dùng tên dịch vụ trong bảng. Kiểm thử DIRECT đặt tên Dưỡng mượt là A, Gói siêu tốc là B và Ủ mềm là Extra. Ảnh Web có một thú cưng. Phần Bông dùng bằng chứng HTTP của Chat. Kịch bản sắp xếp các ca kiểm tra độc lập theo thứ tự thuyết trình.

## 11.2. Bảy thao tác và lời thuyết trình

### 1. Nhận gợi ý trước khi học · 0:00–0:45

**Thao tác.** Bấm phím 1. Nếu đang diễn tập trên Web thử riêng, mở `/dashboard?tab=ai-chat` và gửi “Gợi ý dưỡng mượt, 300k, 90 phút”. Khi có nhiều thú cưng, xác định đúng Mimi. Đối chiếu [ảnh trước phản hồi](screenshots/01-truoc-phan-hoi.png).

**Nói.** “Cả hai cách chăm sóc đều đáp ứng nhu cầu. Mimi chưa có phản hồi nên hệ thống dùng trọng số mặc định. Dưỡng mượt tiết kiệm hơn, còn Gói siêu tốc nhanh hơn.”

**Đối chiếu.** V1, `COLD_START`. A đạt 82,50 điểm, B đạt 80,00. Màn hình thể hiện thứ tự, giá, phút và lý do. Điểm lấy từ DIRECT hoặc PostgreSQL. Nếu thấy `FEATURE_DISABLED`, dừng phần trực tiếp và dùng bản phát lại vì trạng thái này không cho học mới.

### 2. Chọn B và gửi lý do · 0:45–1:45

**Thao tác.** Bấm phím 2. Trên Web thử chọn **Chọn phương án** ở Gói siêu tốc. Khi Chat hỏi ngày, đánh dấu **Thời gian thực hiện ngắn** rồi **Gửi phản hồi**. Mở [ảnh chọn lý do](screenshots/02-phan-hoi.png) và [ảnh xác nhận](screenshots/03-da-ghi-nhan.png). Dừng trước bước đặt ngày hoặc chọn giờ.

**Nói.** “Chọn gói chỉ ghi nhận quyết định của khách. Khách có thể tiếp tục đặt lịch và bỏ qua câu hỏi. Ở đây khách tự nêu lý do nên hệ thống mới điều chỉnh trọng số thời lượng.”

**Đối chiếu.** `PLAN` ghi `SELECTED` kể cả khi chưa có `DISPLAYED`. Hồ sơ chưa thay đổi. Yêu cầu phản hồi riêng với `SHORT_DURATION` trả 201. Trọng số giá, thời lượng, lịch sử lần lượt là 0,525, 0,325 và 0,15. Số phản hồi bằng 1. Nếu thiếu lời mời, kiểm tra đúng thẻ, chế độ, thời hạn và việc đã phản hồi trước đó.

### 3. Lặp nhu cầu với mã mới · 1:45–2:35

**Thao tác.** Bấm phím 3. Trên Web thử gửi lại nguyên câu đã dùng với Mimi bằng một lượt mới. Nếu dùng DIRECT, đổi riêng `requestId`, giữ các trường nghiệp vụ. Mở [ảnh sau khi học](screenshots/04-ca-nhan-hoa.png).

**Nói.** “Nhu cầu, ngân sách và giới hạn thời gian không đổi. Lần này Gói siêu tốc đứng đầu vì thời lượng được tính với trọng số lớn hơn.”

**Đối chiếu.** `adaptive-v2`, `ADAPTIVE`. B đạt 82,00 điểm, A đạt 81,25. Thẻ đầu có giải thích về thời lượng. Nếu gửi lại mã DIRECT cũ, hệ thống trả bản ghi V1 trước đó. Dùng mã mới để yêu cầu tính gợi ý mới.

### 4. Chuyển sang Bông · 2:35–3:15

**Thao tác.** Bấm phím 4. Đối chiếu ca Chat với câu “Gợi ý dưỡng mượt, 300k, 90 phút cho Bông”. Chỉ thực hiện thao tác này khi đã có Bông trong dữ liệu thử. Có thể thay bằng kết quả kiểm tra thú cưng thứ hai của DIRECT.

**Nói.** “Hai bé có cùng chủ nhưng hồ sơ được lưu riêng. Bông chưa phản hồi nên bắt đầu với trọng số mặc định.”

**Đối chiếu.** Đúng mã thú cưng của Bông, `COLD_START`, A đứng đầu với 82,50 điểm. Nếu giao diện chỉ có Mimi, dùng kết quả kiểm thử ở mục 11.3, không tạo hồ sơ ở hệ thống đang sử dụng.

### 5. Ưu tiên giá cho riêng một lượt · 3:15–4:10

**Thao tác.** Bấm phím 5, chuyển giữa **Giá tốt nhất** và **Tự động**. Trên Web thử, quay về yêu cầu dịch vụ của Mimi sau một lần học rồi dùng đúng hai nút này. Không chọn gói hoặc gửi phản hồi mới.

**Nói.** “Hôm nay khách muốn tiết kiệm. Ưu tiên này đổi thứ tự cho một lần tìm. Khi bỏ ưu tiên, hệ thống lại sử dụng sở thích đã học.”

**Đối chiếu.** A lên đầu ở `EXPLICIT_PRIORITY` với `LOW_PRICE`. B trở lại đầu khi chọn Tự động. Hồ sơ giữ nguyên ba trọng số và số phản hồi. Web gửi `MESSAGE` bằng tiếng Việt. Nếu nhóm nút không hiện, kiểm tra thẻ dịch vụ có ghi nhận và ở trạng thái `ADVICE`, hoặc dùng kết quả kiểm thử ưu tiên.

### 6. Gửi trùng phản hồi · 4:10–4:55

**Thao tác.** Bấm phím 6. Mở đoạn kiểm tra HTTP `submit(first, 1, 200, "SHORT_DURATION")` trong ca DIRECT. Ca này gửi lại chính xác mã gợi ý, ID phương án và lý do của lần 201. Không dùng ID gợi ý vừa được tạo ở bước 3. Giao diện đóng lời mời sau khi thành công nên thao tác gửi trùng được kiểm tra ở mức API.

**Nói.** “Nếu mạng gián đoạn và máy khách gửi lại cùng phản hồi, hệ thống nhận ra lần ghi trước. Khách không bị tính hai lần cho cùng một quyết định.”

**Đối chiếu.** HTTP 200, `duplicate=true`, `preferenceUpdated=false`. Một bản ghi phản hồi, `feedback_count=1`. Đổi tập lý do sau khi đã ghi sẽ gặp 409 `FEEDBACK_CONFLICT`. Nếu không có máy chủ thử, chiếu bảng đối chiếu và [hợp đồng API](13-api-reference.md).

### 7. Từ ví dụ đến thực nghiệm · 4:55–6:00

**Thao tác.** Bấm phím 7, mở [bảng điều khiển](../experiments/adaptive-v2/index.html), chọn biểu đồ 01 rồi 07. Đọc dòng 10 trong [bảng chỉ số](../experiments/adaptive-v2/metrics_by_feedback.csv). Nếu không mở được trang, dùng [hình HR@1](../experiments/adaptive-v2/charts/01-hr1.png) và [hình thích nghi](../experiments/adaptive-v2/charts/07-thich-nghi.png).

**Nói.** “Ví dụ vừa rồi cho thấy một lần đổi hạng. Trong 90 tình huống tổng hợp, với 10 phản hồi nhất quán và alpha 0,1, V1 xếp đúng mục tiêu ở hạng nhất trong 56 tình huống, V2 trong 86 tình huống. Chúng tôi chưa kiểm chứng mức cải thiện này trên khách hàng thật.”

**Đối chiếu.** HR@1 tăng từ 62,22% lên 95,56%. Chênh lệch tính từ số đếm là 33,33 điểm phần trăm. 900 lượt chính gồm nhiều phép đo trên cùng 90 tình huống. Khi được hỏi về chuyển sở thích, nêu rõ ở alpha 0,1 có 13 trên 180 cặp tình huống và hướng đổi chưa đạt mục tiêu mới sau 10 phản hồi. Các phép thử này dùng lại 30 danh mục dịch vụ tổng hợp.

## 11.3. Khởi động để diễn tập có kiểm chứng

Bản trình chiếu và bảng điều khiển dùng độc lập với mã nguồn. Các lệnh sau chỉ dành cho **bản sao dùng để kiểm thử**, chạy từ gốc kho trong PowerShell mới. Không truyền cấu hình cơ sở dữ liệu, máy chủ đang dùng hay khóa nhà cung cấp. Dùng máy đã có bộ nhớ đệm Maven, thư viện Python và ảnh Docker ở dưới. Không chạy `docker compose up` cho kịch bản này.

### Danh sách kiểm tra trước giờ bảo vệ

- [ ] Đã giải nén nguyên thư mục và thử mở đủ bốn ảnh, biểu đồ và bảng điều khiển khi không có mạng.
- [ ] Có JDK 21, Maven Wrapper của kho, Docker đang hoạt động và hai ảnh `pgvector/pgvector:pg16`, `rabbitmq:3.13-alpine`.
- [ ] PostgreSQL tạm do `IntegrationTestBase` quản lý. Cấu hình động trỏ tới Testcontainers, có kiểm tra URL trước khi dọn dữ liệu thử giữa các ca. Nếu môi trường đã sửa lớp này hoặc ghi đè kết nối, dừng diễn tập HTTP.
- [ ] Backend khởi động trên cổng ngẫu nhiên. Flyway trong hai ca kiểm tra phiên bản 47. Không khởi động thêm Backend thật.
- [ ] `LocalRecommendationEngine` dùng Python, FastAPI và Uvicorn tại địa chỉ loopback, cổng động, khóa tạm. Lớp thử chờ GET `/health` đạt 200 rồi gửi yêu cầu thật.
- [ ] DIRECT không cần AI Agent. Ca Chat khởi động `/step` cục bộ, thay `ask_model` bằng bộ trả lời cố định, chặn đường gọi nhà cung cấp. Không chạy `LiveBookingAgentTest`.
- [ ] Tài khoản, thú cưng và dịch vụ ở mục 11.1 do từng lớp tự tạo. Chỉ bật `app.ai.recommendation.adaptive-enabled` bằng `@DynamicPropertySource` của lớp thử.
- [ ] Kiểm tra riêng Web bằng Node và Chromium với dữ liệu cố định nếu có sẵn công cụ. Bản phát lại dùng ảnh đã ghi khi chạy tích hợp.
- [ ] Chỉ chiếu ảnh hoặc dòng kết quả đã kiểm tra. Không chiếu toàn bộ log, bảng người dùng, phần header mạng hay vùng lưu phiên trình duyệt.

### Kiểm tra phụ thuộc

```powershell
java -version
docker version
docker image inspect pgvector/pgvector:pg16 rabbitmq:3.13-alpine --format '{{.Id}}'
.\.venv\Scripts\python.exe -B -c "import fastapi, pydantic, uvicorn; print(fastapi.__version__, pydantic.__version__, uvicorn.__version__)"
```

Kiểm tra `JAVA_HOME` trỏ đến JDK 21 và các lệnh vừa chạy thành công. Nếu thiếu phụ thuộc, chuyển về bản ngoại tuyến. Không cần cài công cụ trước hội đồng.

### Hai luồng HTTP trên hạ tầng tạm

Hai lệnh Maven dưới đây chọn đúng ba phương thức theo tên. Thời gian khởi động container nằm ngoài sáu phút trình bày. Đọc kết quả từng lệnh và dừng nếu có lỗi.

```powershell
Push-Location services/backend
try {
    .\mvnw.cmd -o -B -ntp '-Dapi.version=1.44' '-Duser.timezone=Asia/Ho_Chi_Minh' '-Dtest=DirectRecommendationIntegrationTest#realFeedbackReversesRankAndRetriesDoNotLearnAgain' test
    if ($LASTEXITCODE -ne 0) { throw 'Ca DIRECT chưa đạt' }
    .\mvnw.cmd -o -B -ntp '-Dapi.version=1.44' '-Duser.timezone=Asia/Ho_Chi_Minh' '-Dtest=ChatRecommendationIntegrationTest#chatLearnsOnceAcrossRuleRealAgentAndDirectAndOnlyForOnePet+rulePriorityIsEphemeralAndHistoryMustBeCompleted' test
    if ($LASTEXITCODE -ne 0) { throw 'Ca Chat chưa đạt' }
} finally {
    Pop-Location
}
```

| Ca kiểm tra | Kết quả cần thấy |
|---|---|
| `DirectRecommendationIntegrationTest.realFeedbackReversesRankAndRetriesDoNotLearnAgain` | Dòng `DIRECT PostgreSQL count=1`, các trọng số 0,525, 0,325, 0,15 và điểm trước, sau. Kiểm tra bản ghi trùng, thú cưng thứ hai, bảng đặt lịch, biên nhận, hoàn tiền. |
| `ChatRecommendationIntegrationTest.chatLearnsOnceAcrossRuleRealAgentAndDirectAndOnlyForOnePet` | Chat theo luật, Agent cục bộ và DIRECT dùng được hồ sơ đã học. Ca này còn gửi riêng một phản hồi giá thấp ở DIRECT sau khi kiểm tra lần học đầu, nên hồ sơ Mimi cuối ca có phiên bản 2. Bông vẫn khởi đầu độc lập. |
| `ChatRecommendationIntegrationTest.rulePriorityIsEphemeralAndHistoryMustBeCompleted` | Ca độc lập chuẩn bị hồ sơ đã học một lần, kiểm tra ưu tiên giá và thời lượng, cách xử lý thiếu lịch sử, số lần học không đổi. |

Các lớp trên cùng `LocalRecommendationEngine.java` nằm ở `services/backend/src/test/java/com/petcare/platform/ai/service/`. Xem thêm `services/backend/src/test/java/com/petcare/platform/integration/IntegrationTestBase.java`. Kiểm tra Maven báo thành công, đúng phương thức trong `services/backend/target/surefire-reports/`, không có ca lỗi hoặc bỏ qua. Lệnh dành cho diễn tập, không phải tuyên bố đã chạy lại toàn bộ hệ thống ở Bước 3.1.

### Web và trình duyệt cô lập

Nếu máy có `web/node_modules`, Node, Chromium và `playwright-core` sẵn có, chạy chế độ dữ liệu cố định của `web/tests/recommendation.browser.mjs`. Khi module nằm ngoài cây Node, biến `PLAYWRIGHT_CORE` cần trỏ tới thư mục module đã cài. Đoạn dò dưới đây dựa trên cách tìm của `scripts/recommendation_charts.py`.

```powershell
if ($env:PETCARE_TEST_BACKEND) { throw 'Chỉ chạy Web ở chế độ dữ liệu cố định' }
$links = Join-Path $env:LOCALAPPDATA 'ms-playwright\.links'
if (-not $env:PLAYWRIGHT_CORE -and (Test-Path -LiteralPath $links)) {
    $env:PLAYWRIGHT_CORE = Get-ChildItem -LiteralPath $links -File |
        ForEach-Object { (Get-Content -LiteralPath $_.FullName -Raw).Trim() } |
        Where-Object { (Split-Path $_ -Leaf) -eq 'playwright-core' -and (Test-Path -LiteralPath $_) } |
        Select-Object -First 1
}
Push-Location web
try {
    node --test tests/recommendation.browser.mjs
    if ($LASTEXITCODE -ne 0) { throw 'Cần kiểm tra môi trường Web thử' }
} finally {
    Pop-Location
}
```

Script tự khởi động Vite trên loopback và Chromium không giao diện, chặn các API để dùng dữ liệu cố định khi thiếu `PETCARE_TEST_BACKEND`. Lệnh này kiểm tra giao diện, không nối vào Testcontainers của các ca Maven đã kết thúc. Bước 2.9 có thêm ca tích hợp dùng Backend tạm riêng, thông báo chưa đọc và lỗi lần gửi sau được mô phỏng. Không đặt biến môi trường trỏ đến dịch vụ đang dùng để tái tạo ca đó.

## 11.4. Đối chiếu bằng truy vấn chỉ đọc

Chỉ dùng trên PostgreSQL thử cô lập còn hoạt động, qua kết nối chỉ đọc đã xác minh. Testcontainers tự kết thúc cùng bộ thử. Nếu không có phiên đang mở, dùng kết quả kiểm tra trong mã và dòng `DIRECT PostgreSQL`. Không thử tìm lại dữ liệu thử ở cơ sở dữ liệu đang sử dụng.

Trong các truy vấn, thay UUID tổng hợp ở điều kiện lọc bằng đúng mã khách của ca thử. Lọc theo mã gợi ý nếu có nhiều lượt. Không lấy dữ liệu xác thực, tên khách hoặc nội dung hội thoại.

```sql
SELECT r.pet_id, r.id AS recommendation_id, r.source, r.ranking_mode,
       r.profile_revision, r.priority, r.budget, r.max_duration_minutes,
       o.offered_rank, o.total_price, o.duration_minutes, o.score,
       o.displayed_at IS NOT NULL AS displayed,
       o.selected_at IS NOT NULL AS selected
FROM recommendation_requests AS r
JOIN recommendation_options AS o ON o.recommendation_id = r.id
WHERE r.customer_id = '90000000-0000-4000-8000-000000000001'::uuid
  AND o.offered_rank IS NOT NULL
ORDER BY r.generated_at, r.call_no, o.offered_rank;
```

Đọc lần lượt `COLD_START`, `ADAPTIVE` và khi phù hợp `EXPLICIT_PRIORITY`. So sánh cùng giới hạn 300.000 đồng và 90 phút. Một thẻ có thể có `selected=true` và `displayed=false`.

```sql
SELECT p.id AS pet_id, pref.feedback_count, pref.w_price,
       pref.w_duration, pref.w_history,
       (SELECT count(*) FROM recommendation_feedback AS f
        WHERE f.customer_id = p.owner_id AND f.pet_id = p.id) AS saved_feedback
FROM pets AS p
LEFT JOIN recommendation_preferences AS pref
  ON pref.customer_id = p.owner_id AND pref.pet_id = p.id
WHERE p.owner_id = '90000000-0000-4000-8000-000000000001'::uuid
ORDER BY p.id;
```

Trong ca học DIRECT, ngay sau lần 201 và cả sau lần 200 trùng, hồ sơ được học có `feedback_count=1` và `saved_feedback=1`. Với thú cưng chưa có hồ sơ, các cột `pref` là null và số bản ghi phản hồi bằng 0. Không so điều kiện này với ca khởi tạo sẵn trọng số để kiểm tra ưu tiên.

```sql
SELECT f.recommendation_id, f.option_id, f.reasons, f.alpha,
       f.before_price, f.before_duration, f.before_history,
       f.after_price, f.after_duration, f.after_history,
       f.profile_revision, f.created_at
FROM recommendation_feedback AS f
WHERE f.customer_id = '90000000-0000-4000-8000-000000000001'::uuid
  AND f.recommendation_id = '40000000-0000-4000-8000-000000000001'::uuid;
```

Thay cả hai UUID ở truy vấn cuối. Kết quả mong đợi là đúng một dòng `SHORT_DURATION` cho gợi ý đầu, phiên bản 1. Việc gửi lại giữ nguyên thời điểm ghi và bộ trọng số sau học.

## 11.5. Khi điều kiện phòng bảo vệ thay đổi

| Dấu hiệu | Cách tiếp tục |
|---|---|
| Không có mạng, Docker hoặc JDK | Dùng bản phát lại và bảng điều khiển đã giải nén. Nêu nguồn của từng kết quả. |
| Không có trình duyệt hỗ trợ JavaScript | Xem lần lượt bốn ảnh trong mục 11.2, sau đó mở biểu đồ PNG 01 và 07. |
| Thứ tự khác dự kiến | Kiểm tra đúng thú cưng, danh mục, lịch sử, ngân sách, thời lượng, mã yêu cầu mới và ưu tiên hiện tại. Không sửa dữ liệu hay trọng số để lấy kết quả mong muốn. |
| Phiên hoặc yêu cầu đang xung đột | Tải lại phiên bằng GET khi gặp `CHAT_CHANGED`. Để thử lại đúng một lượt, giữ nguyên thân và mã lượt cuối. Nếu phiên hết hạn, mở phiên mới. |
| Thời gian còn dưới hai phút | Chiếu các bước 1, 2, 3, 6, 7. Nêu rõ các giới hạn của dữ liệu tổng hợp. |

Kết thúc ở bảng điều khiển. Không chọn giờ, không gửi `CONFIRM`, không tạo lịch hoặc giao dịch thanh toán.
