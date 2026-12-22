# Gợi ý dịch vụ · 6.1, 6.2 và 6.5

Bản ngày 22/12/2026. Backend dùng Flyway V49. Compose bật V2 theo mặc định. Nếu chạy Spring riêng, đặt `AI_RECOMMENDATION_V2_ENABLED=true` để học từ phản hồi. Tất cả ảnh trong hướng dẫn này dùng tài khoản thử nghiệm.

## 6.1 · Chọn phạm vi dịch vụ

Mở [Trợ lý PetCare](http://localhost:3000/dashboard?tab=ai-chat) trên Web hoặc mở phần chat trên Expo. Chọn bé và thử yêu cầu sau.

> Gợi ý tắm vệ sinh và vệ sinh tai, không cắt móng, ngân sách 400000 đồng, tối đa 120 phút.

Hệ thống tách phần loại trừ trước khi xác định nhu cầu. Combo có bước bị loại hoặc bao phủ bước đó cũng bị loại. Khi yêu cầu mâu thuẫn hoặc chỉ có điều kiện loại trừ mà chưa có nhu cầu, hãy nêu rõ dịch vụ cần làm. Bộ nhận diện dùng tên dịch vụ và các mẫu câu tiếng Việt. Các cách diễn đạt khác có thể cần làm rõ.

| Thao tác | Giá trị API | Kết quả |
|---|---|---|
| Xem cả combo | `ALL` | Cho phép combo có bước làm thêm. Đây là mặc định. |
| Chỉ đúng nhu cầu | `EXACT` | Chỉ xét combo nếu tất cả bước thực hiện nằm trong danh sách yêu cầu. |
| Xem giá đặt lẻ | `SINGLES` | Chỉ ghép các dịch vụ lẻ đã yêu cầu. |

Xem [ba nút lọc trên Android](recommendation-6-images/android-plan.png). Đổi phạm vi, ưu tiên, ngân sách hoặc số phút của cùng yêu cầu vẫn giữ các dịch vụ đã loại trừ. Nêu một yêu cầu mới để bắt đầu lại. Các thao tác xem gợi ý không tự đặt lịch. Nếu giá lẻ vượt ngân sách hoặc thời lượng, hệ thống có thể không còn phương án.

API `POST /api/v1/ai/recommendations` nhận thêm trường tùy chọn `selection`. Ví dụ với một yêu cầu đã có `petId` và `serviceIds`, bổ sung `"selection":{"scope":"EXACT","excludedServiceIds":[]}`. Mảng nhận tối đa 30 UUID trong danh mục khả dụng. Khi đổi điều kiện, gửi mã yêu cầu mới. Spring lọc danh mục trước khi gọi dịch vụ xếp hạng. Các công thức V1, V2 và hệ số học vẫn giữ nguyên.

### Đo lại trên cùng danh mục

[Chương trình đo](../scripts/evaluate_service_scopes.py) chạy 40 tình huống chung × 5 hồ sơ × 3 chế độ trên [dữ liệu nghiệm thu](final-acceptance/evidence/catalog/). Mỗi lần lấy tối đa ba phương án. Chế độ mặc định đối chiếu cả thứ hạng và điểm với kết quả gốc.

| Chế độ | Có kết quả | Tổng phương án | Hạng 1 có bước thêm | Mọi phương án đều có bước thêm | Danh sách kết quả khác nhau |
|---|---:|---:|---:|---:|---:|
| ALL | 200/200 | 585 | 63 | 8 | 101 |
| EXACT | 200/200 | 275 | 0 | 0 | 47 |
| SINGLES | 200/200 | 200 | 0 | 0 | 40 |

Trong bộ mẫu này, lọc đúng nhu cầu loại được bước làm thêm ở hạng đầu của 63/200 lượt và giảm số phương án từ 585 xuống 275. Khách chủ động chọn bộ lọc. Đây là mô phỏng xếp hạng, chưa đo sự hài lòng hay tỷ lệ đặt lịch.

## 6.2 · Kiểm soát sở thích của từng bé

Ở [Thú cưng trên Web](http://localhost:3000/dashboard?tab=pets), chọn **Sở thích gợi ý**. Trên Expo, vào **Thú cưng**, mở hồ sơ của bé và chọn **Sở thích gợi ý**. Xem [ảnh Web 360 px](recommendation-6-images/preferences-360.png) và [ảnh Expo Web](recommendation-6-images/expo-web.png).

- Trọng số giá, thời lượng và độ quen thuộc được hiển thị theo phần trăm. Các giá trị được làm tròn riêng. Mở từng phản hồi để so sánh trước và sau.
- **Tạm dừng cá nhân hóa** giữ trọng số đã học. Khi V2 đang bật, các lượt gợi ý dịch vụ mới cho bé dùng mức mặc định, bỏ qua lịch sử và ngừng nhận phản hồi học. **Tiếp tục cá nhân hóa** dùng lại hồ sơ đang lưu.
- **Đặt lại sở thích** cần xác nhận. Thao tác đưa trọng số về mặc định và bắt đầu học lại từ phản hồi mới. Trạng thái tạm dừng được giữ nguyên. Lịch sử chăm sóc, lịch hẹn và nhật ký phản hồi trước đó vẫn còn. Các yêu cầu cũ không được dùng để thay đổi hồ sơ sau khi chuyển trạng thái.
- Các điều khiển áp dụng cho gợi ý dịch vụ riêng của bé. Luồng kết hợp dịch vụ với sản phẩm và gợi ý sản phẩm giữ hành vi cũ.

Khách có quyền `booking:create` dùng `GET /api/v1/ai/recommendations/preferences/{petId}`. Chỉ chủ của bé đang hoạt động đọc được dữ liệu. Mỗi trang tối đa 10 phản hồi, dùng `nextBefore` làm tham số `before` cho trang tiếp. Đọc hồ sơ mới chưa tạo dòng trong bảng sở thích.

Gửi `POST` tới cùng đường dẫn với `action` là `PAUSE`, `RESUME` hoặc `RESET`, kèm `version` và `feedbackCount` từ lần đọc gần nhất. Nếu thiết bị khác đã thay đổi hồ sơ, HTTP 409 yêu cầu tải lại. V48 giữ số thứ tự phản hồi tăng liên tục và lưu mốc đặt lại. Số phản hồi dùng để học hiện tại bằng `feedbackCount - resetRevision`.

## 6.5 · Đánh giá cách giải thích gợi ý

Khảo sát Web hoạt động độc lập với đặt lịch và học sở thích. Phần mềm đã được kiểm tra bằng dữ liệu giả lập. Tại thời điểm cập nhật chưa thu câu trả lời của người dùng thật.

### Quy trình cho 15–30 người tự nguyện

1. Sử dụng một đợt khảo sát riêng với số liệu ban đầu bằng 0, mỗi người một tài khoản khách. Không nhập phản hồi thử vào đợt này. Chốt trước khoảng thời gian và số người dự kiến, chẳng hạn 20 người. Không dừng sớm vì thấy kết quả thuận lợi.
2. Khách mở **Khảo sát** ở đầu [Trợ lý PetCare](http://localhost:3000/dashboard?tab=ai-chat), đọc cách sử dụng dữ liệu và đồng ý nếu muốn tham gia. Cho khách tự đọc và trả lời, không gợi ý đáp án. Đóng trước khi gửi sẽ bỏ phần đang làm.
3. Mỗi người xem hai tình huống, một có giải thích và một chỉ có bảng so sánh. Mỗi tình huống hỏi lựa chọn, lý do xếp hạng, độ dễ hiểu và mức hài lòng. Gửi cùng lúc cả hai câu trả lời. Có thể mở lại khảo sát và chọn **Rút câu trả lời** để xóa cả hai.
4. Chủ cơ sở mở [Tổng quan kinh doanh](http://localhost:3000/dashboard?tab=analytics) và chọn **Xem kết quả khảo sát**. Ghi nhận thời điểm, số tài khoản hoàn thành, số người ở từng thứ tự và các chỉ số dưới đây. Báo cáo tính toàn bộ phản hồi còn lưu của phiên bản 1, độc lập với tháng của báo cáo kinh doanh.

Các ảnh [tình huống có giải thích](recommendation-6-images/study-1.png) và [tình huống còn lại](recommendation-6-images/study-2.png) minh họa một thứ tự. Tránh đưa ảnh hoặc đáp án cho người tham gia trước khi hoàn tất.

### Đọc kết quả

Hai tình huống dùng hai phương án đầu từ [dữ liệu cố định](../web/src/components/studyCases.json). Chương trình đo đối chiếu lại với bộ xếp hạng cho `common-08` hồ sơ giá và `common-31` hồ sơ thời lượng. Tình huống thứ nhất trong dữ liệu có lợi thế về giá, tình huống kia có lợi thế về thời lượng. Bốn cách trình bày phân theo mã tài khoản để thay đổi tình huống mở đầu và tình huống có giải thích. Khi tải lại, tài khoản vẫn thuộc cùng nhóm. Số người ở mỗi nhóm có thể lệch nhau.

| Chỉ số theo cách trình bày | Cách tính trên N tài khoản hoàn thành |
|---|---|
| Hiểu đúng lý do | Số người chọn đúng tiêu chí quyết định chia N. “Chưa rõ” tính là chưa đúng. |
| Chọn hạng 1 | Số người chọn phương án đầu chia N |
| Không chọn | Số người từ chối cả hai chia N |
| Dễ hiểu và hài lòng | Trung bình từng câu hỏi trên thang 1–5 |

Mỗi người đóng góp một câu trả lời cho mỗi cột, nên tổng số người là N. Lấy cột có giải thích trừ cột không giải thích, dùng điểm phần trăm cho tỷ lệ và điểm trên thang 1–5 cho trung bình. Đây là so sánh mô tả trên hai tình huống. Nêu rõ nếu phân bố không đều, có thể có ảnh hưởng của thứ tự và độ khó của từng tình huống. Không suy diễn sang doanh thu, đặt lịch thực tế hay hiệu quả chung trên mọi khách hàng.

### API và dữ liệu

Khách có quyền `booking:create` gọi `GET /api/v1/ai/recommendations/study` để nhận `protocol`, `arm` và `submitted`. Gửi lại `protocol`, `arm`, `consent=true` và đủ hai trường `price`, `time` qua `POST`. Mỗi trường gồm `choice` (0, 1, 2), `reason` (PRICE, TIME, HISTORY, UNSURE), `clarity` và `satisfaction` (1–5). Gửi trùng hoặc sai nhóm trả HTTP 409. `DELETE` xóa câu trả lời của chính tài khoản đang đăng nhập.

V49 liên kết câu trả lời với tài khoản để tránh trùng và hỗ trợ rút lại. Không lưu nội dung hội thoại hoặc mã thú cưng trong bảng khảo sát. Chỉ OWNER hoặc ADMIN được gọi `GET /api/v1/ai/recommendations/study/summary`. API trả số liệu tổng hợp, gồm cả số trường hợp về giá và số người xem giải thích trước. Khi không có dữ liệu, kết quả là mảng rỗng.

## Kiểm thử lại

Từ thư mục gốc, chuẩn bị Java 21, Node, Docker Desktop, Python, Chromium, `PLAYWRIGHT_CORE` và các biến thử nghiệm theo [hướng dẫn chạy lại](final-acceptance/06-reproducibility.md). Dùng PostgreSQL tạm của Testcontainers cho kiểm thử tích hợp. Không cần nạp dữ liệu vào hệ thống đang sử dụng.

```powershell
.\.venv\Scripts\python.exe -B scripts/evaluate_service_scopes.py
Push-Location services/backend
$opts = @('-B', '-ntp', '-Dapi.version=1.44', '-Duser.timezone=Asia/Ho_Chi_Minh')
.\mvnw.cmd @opts test
.\mvnw.cmd @opts '-Dtest=CatalogExpansionIT' test
.\mvnw.cmd @opts '-Dtest=CrossPlatformIT' test
Pop-Location
Push-Location web
node --test
node --test tests/recommendation.browser.mjs
npm.cmd run build
Pop-Location
node --test mobile/tests/recommendation.test.mjs
```

`RecommendationStudyIntegrationTest` tạo 20 tài khoản mô phỏng trong PostgreSQL tạm, kiểm tra cách tính cả hai cột, gửi trùng và rút một cặp còn 19. Kiểm thử xác nhận khảo sát không tạo hồ sơ học, lượt gợi ý, phản hồi hay lịch hẹn. Các con số này chỉ kiểm tra chương trình.

### Kết quả ngày 22/12/2026

Đạt 846 ca gồm 658 ca Backend, 8 ca danh mục, 9 ca liên nền tảng, 28 ca Web và dashboard, 19 ca Chromium, 5 ca hợp đồng Mobile và 119 ca Python gồm cả công cụ. Bốn ca cần mô hình thật được bỏ qua. Không cộng các lần chạy lại. Kiểm tra riêng `scripts/check-services.py` đạt 60/60 trên Docker cục bộ sau migration.

Đã kiểm tra Android bằng Expo Go trên máy ảo PetCare43. Có thử mất mạng, gửi lại, phản hồi và xác nhận lịch trong môi trường tạm. Web và Android luân phiên gửi phản hồi, Web và Expo Web cùng đọc được trọng số sau ba lần học. iOS đã xuất gói, chưa thử trên thiết bị. Vite cảnh báo tệp JavaScript chính 563,24 kB sau minify. Phần khảo sát được tải riêng khi mở.
