# 16. Kiểm toán cuối Bước 3.1

**Kết quả theo 15 nhóm chức năng và bằng chứng được yêu cầu ở Bước 3.1** gồm 12 PASS, 3 PARTIAL, 0 FAIL và 0 NOT VERIFIED ở cấp nhóm. Ba nhóm PARTIAL là Agent, tương thích Mobile và phạm vi kiểm thử Booking cùng Payment. Các điều kiện chưa xác minh được ghi riêng bên dưới. Không dùng tổng này để chứng nhận phát hành.

## 16.1. Phạm vi đối chiếu Bước 1.3

Kho làm việc ở nhánh `develop`, mã nguồn tại `2d41145`, kèm bộ thực nghiệm và các script Bước 3.0 chưa được Git theo dõi tại thời điểm kiểm tra. Không có bản đầy đủ của **Definition of Done riêng cho Adaptive Recommendation ở Bước 1.3** trong cây tài liệu tìm được. `logs/bao-cao-2.3.1.md` cũng ghi nhận giới hạn đó. Phần sau đối chiếu các quyết định còn truy được với V47, mã, kiểm thử, báo cáo 2.4–2.9 và giao thức 3.0. **Tính đầy đủ so với văn bản 1.3 nguyên bản là NOT VERIFIED.**

| Quyết định 1.3 còn được dẫn lại | Đối chiếu hiện tại |
|---|---|
| Tách ID gợi ý, phương án xuất hiện và định danh kế hoạch | V47, `RecommendationTracking` và `ChatPlan` giữ ba vai trò riêng. PLAN dùng choiceId của kế hoạch |
| Backend xác định khách hàng | Controller lấy principal, dịch vụ kiểm tra chủ thú cưng và phạm vi yêu cầu |
| Ưu tiên có cấu trúc | DIRECT nhận `Criterion`. Chat trích từ câu hiện tại trước khi định tuyến |
| Phân biệt yêu cầu mới, gửi lại, xung đột | `RecommendationRequestIdentity.classify` và xử lý tranh chấp tại repository |
| Bảo vệ ghi đồng thời | Khóa theo phạm vi, ràng buộc duy nhất, điều kiện phiên bản và giao dịch phản hồi |
| Bảo toàn V1 | Duy trì hợp đồng V1 và làm tròn từng thành phần. V2 mặc định tắt. Có kiểm tra tương thích cho ngân sách lẻ của client cũ |

Tệp `Bao_cao_do_an_PetCare.docx` ở gốc có định nghĩa hoàn thành **chung cho thẻ công việc**. Tách riêng tiêu chí quản trị này để không coi tài liệu kỹ thuật là xác nhận nghiệm thu của nhóm.

| Tiêu chí chung của thẻ công việc | Trạng thái và lý do |
|---|---|
| Hợp nhất qua yêu cầu kéo đã được rà soát | NOT VERIFIED. Bước này không đưa tài liệu vào Git hoặc tạo yêu cầu hợp nhất |
| Kiểm thử đạt và có bằng chứng đính kèm thẻ | PARTIAL. Có báo cáo, XML và ảnh trong môi trường làm việc, chưa đối chiếu thẻ công việc |
| Không còn lỗi nghiêm trọng hoặc cao đang mở | NOT VERIFIED. Không có danh sách lỗi đã được xác nhận trong phạm vi kiểm toán |
| Cập nhật tài liệu | PARTIAL. Đã có README và đối chiếu API chuyên đề, chưa xác nhận trạng thái đặc tả OpenAPI toàn dự án |
| Trình diễn hoặc xác minh bởi thành viên khác | NOT VERIFIED. Có kịch bản phát lại nhưng chưa có biên bản xác nhận của thành viên |

## 16.2. Thang đánh giá và ma trận kết quả

PASS yêu cầu bằng chứng đạt đúng phạm vi ghi trong dòng. PARTIAL có bằng chứng cho một phần, còn thiếu một phần quan trọng. FAIL dùng khi quan sát được vi phạm tiêu chí. NOT VERIFIED dùng khi thiếu bằng chứng để kết luận. Một kiểm thử thành công không thay thế kiểm định production.

| STT | Nhóm | Trạng thái | Đã kiểm chứng | Biên của kết luận |
|---:|---|---|---|---|
| 1 | Cơ sở dữ liệu | PASS | V33, V47, 79 cột trong 5 bảng, ràng buộc và kiểm thử migration trên PostgreSQL tạm | Không kiểm tra trạng thái dữ liệu thật |
| 2 | Mô hình miền | PASS | Kiểu bất biến, thứ tự lý do, trọng số, điểm, ID và điều kiện trạng thái ở hai bộ kiểm thử miền | Áp dụng cho kiểu và dữ liệu được kiểm |
| 3 | Repository | PASS | Thêm khi chưa có, đọc theo chủ, khóa và ghi theo phiên bản, có kiểm thử tích hợp | Chưa kiểm tải tranh chấp lớn |
| 4 | Ghi nhận tương tác | PASS | Phân biệt GENERATED, OFFERED, DISPLAYED và SELECTED. Chọn được trước khi báo hiển thị, chặn chọn khác | Việc đề xuất chưa chứng minh khách đã nhìn thấy |
| 5 | EMA | PASS | Đủ bảy tập lý do, số học DECIMAL128, chuỗi 16 lần và 473 giá trị tham chiếu Java | Chưa xác định α tốt nhất cho người thật |
| 6 | Phản hồi | PASS | Quyền, cửa sổ 24 giờ, bản trùng, xung đột, hoàn tác và cạnh tranh trên cùng hồ sơ | Chỉ học từ phản hồi rõ ràng đủ điều kiện |
| 7 | Xếp hạng | PASS | Tính trên toàn tập trước Top 3, kiểm tra biên số, giá 0, phá hòa và ví dụ hạng tư lên đầu | Không giải bài toán ghép nhiều gói |
| 8 | API | PASS | Kiểm thử HTTP DIRECT, sự kiện, phản hồi, quyền và đối chiếu kết quả Python. Kiểm thử hợp đồng V1/V2 và sản phẩm | Không chứng nhận mọi cấu hình Gateway |
| 9 | Booking Chat | PASS | Luồng Java theo luật, khóa và phát lại phiên, PLAN chọn đúng phạm vi, khôi phục nhắc, ưu tiên tức thời, hỗn hợp V1 | Chỉ phát lại được lượt phù hợp gần nhất |
| 10 | AI Agent | PARTIAL | HTTP tới `/step` cục bộ, kiểm tra đối số và nhiều lần gọi dịch vụ, không có công cụ học | Phản hồi mô hình do fixture cung cấp. Nhà cung cấp bên ngoài chưa kiểm chứng |
| 11 | Web | PASS | Luồng Booking Chat trong Chromium, hiển thị thẻ, gửi lý do, đổi thứ tự, khôi phục và xử lý lỗi | Chỉ đánh giá Web Chat. Chưa có trang DIRECT riêng, chưa kiểm Safari hay bàn phím ảo thật |
| 12 | Tương thích Mobile | PARTIAL | Đọc mã ứng dụng Expo và kiểm tra phía Java cho lựa chọn cũ bằng choiceId | Chưa chạy luồng V2 trên thiết bị. Chưa có giao diện phản hồi tương đương Web |
| 13 | Booking và Payment | PARTIAL | Hồi quy Backend và kiểm tra không tăng lịch, biên nhận hay hoàn tiền trong ca gợi ý | Chưa xác minh toàn tuyến tới dịch vụ và nhà cung cấp thanh toán bên ngoài |
| 14 | Thực nghiệm | PASS | Khớp nhãn, số lượt, bảng kết quả, 10 nhóm hình, phân tích phụ tách khỏi thiết kế chính | Dữ liệu tổng hợp. Chưa đo mức hài lòng hay tỷ lệ đặt thực |
| 15 | Khả năng tái hiện | PASS | Chạy lại chất lượng trong bộ nhớ, khớp cả 18 tệp, kiểm tra bảng thời gian từ mẫu gốc và script đồng hạng độc lập | Cần mã nguồn và môi trường để chạy toàn Bước 3.0. Không yêu cầu thời gian chạy giống từng byte |

[Ma trận truy vết](14-traceability.md) dẫn tới 70 dòng kiểm thử tiêu biểu và 5 phép đối chiếu dữ liệu. Mỗi dòng là một liên hệ giữa yêu cầu và bằng chứng. Không đếm chúng như các bài kiểm thử độc lập.

## 16.3. Phân loại bằng chứng kiểm thử

| Loại | Bằng chứng | Phạm vi thực |
|---|---|---|
| Bước 2.4–2.5 | `logs/bao-cao-2.4.md`, `logs/bao-cao-2.5.md` và kiểm thử Java | EMA thuần, ghi phản hồi dưới khóa và đọc lại 16 phiên bản từ PostgreSQL thử. Dữ liệu đầu vào của luồng này được dựng cho kiểm thử |
| Bước 2.6 | `logs/bao-cao-2.6.1.md`, `logs/bao-cao-2.6.md` | Python thuần và FastAPI TestClient chạy trong tiến trình. Phân biệt với HTTP qua máy chủ |
| Bước 2.7 | `DirectRecommendationIntegrationTest` | HTTP tới Spring Boot, Spring Security và FastAPI trên loopback, PostgreSQL Testcontainers, giao dịch thật. Một số ca cố ý gây lỗi bằng spy |
| Bước 2.8 | `ChatRecommendationIntegrationTest` | HTTP Chat, Recommendation và Agent cục bộ. Thay `ask_model`, chặn nhà cung cấp. Một số lỗi công cụ dùng phản hồi giả lập của AgentClient |
| Bước 2.9 | `web/tests/recommendation.browser.mjs`, `logs/bao-cao-2.9.md` | 13 ca Chromium gồm 1 luồng tích hợp và 12 ca fixture. Luồng tích hợp dùng Chat, DISPLAYED, phản hồi lần đầu, ưu tiên và GET thật. Thông báo chưa đọc và lỗi 503 lần sau được mô phỏng |
| Bước 3.0 | [Báo cáo gốc](../experiments/adaptive-v2/evaluation_report.md) | Chất lượng chạy hàm xếp hạng hiện hành. Đo hiệu năng riêng Python, HTTP loopback và Workflow Java với kho tạm. Không có tải production |
| Bước 3.1 | Đối chiếu ngoại tuyến và trình đọc tài liệu | 16/16 bài đánh giá, 62/62 bài Recommendation Python gồm sản phẩm, 6/6 bài Node về gợi ý. Đọc XML Java đã lưu. Kiểm tra bản phát lại trong Chromium, không chạy lại hệ thống |

Báo cáo 2.8 ghi 494 lượt Java thuộc 27 lớp, không lỗi, không bỏ qua. Các lớp có thể xuất hiện ở nhiều bước. Số 62 bài Python đã có ở các bước trước, 6 bài Web cũng nằm trong bộ Node rộng hơn của 2.9. Không cộng các con số giữa các giai đoạn. FastAPI TestClient vẫn có cảnh báo thư viện về sử dụng httpx. Ở Bước 3.1 không đổi phụ thuộc.

Các tình huống chờ gửi lúc chọn giờ, gửi trùng 200 trên giao diện, xung đột, hết hạn và đổi tài khoản có kiểm thử trình duyệt với fixture. Phía Java có kiểm thử HTTP riêng cho gửi trùng. Việc mở HTML phát lại trong Chromium không thay cho lần chạy ứng dụng Web tích hợp.

## 16.4. Kiểm tra tài liệu và tính nhất quán

- Đối chiếu V33, V47 và kiểm tra bố cục từ điển theo từng cột. Xác minh đường dẫn, tên phương thức và ca kiểm thử trong ma trận, kể cả đối chiếu XML của các dòng Java.
- Phân tích cú pháp và kết xuất 15 nguồn Mermaid bằng Mermaid 11.12.0 cùng Chromium cục bộ. Kiểm tra XML của SVG, hình minh họa, liên kết tương đối, mục lục và đường dẫn trong gói. Bốn ảnh Web lấy từ kịch bản có tài khoản tổng hợp Bước 2.9, đã xem trước khi đóng gói.
- Kiểm tra cú pháp 25 khối JSON trong tài liệu API và ba khối PowerShell trong hướng dẫn. Các ví dụ tính điểm và cấu trúc công cụ dùng dữ liệu tổng hợp. Ba truy vấn SQL chỉ đọc được đối chiếu tên cột, chưa chạy trên máy chủ trong bước này.
- Chạy lại `evaluate_recommendation.run(True)` với thao tác ghi biên bản được thay bằng kiểm tra dữ liệu trong bộ nhớ. Cả 17 CSV và `summary.json` khớp dấu băm. Biên bản tạo lại khớp từng byte. Không ghi lại bất kỳ tệp nào của Bước 3.0.
- Xác nhận 900 lượt, 2.700 phương án, 0 vi phạm. Với 10 phản hồi nhất quán, α = 0,10, HR@1 là 62,22% và 95,56%, HR@3 là 91,11% và 100%, MRR@3 là 0,7537 và 0,9759, NDCG@3 là 0,8243 và 0,9822. Trong 69 tình huống một mục tiêu, số đạt là 44 và 65. Trong 21 tình huống đồng hạng, số đạt là 12 và 21.
- Phân tích đồng hạng thuộc Bước 3.1, được ghi tách trong [chương 09](09-experimental-evaluation.md). Không đưa biểu đồ thứ 11 vào dashboard gốc hoặc sửa giao thức.

## 16.5. Việc còn mở và rủi ro trước bảo vệ

| Trạng thái | Điểm cần nói rõ | Cách kiểm soát khi bảo vệ |
|---|---|---|
| NOT VERIFIED | Đối chiếu từng dòng bản 1.3 gốc và trạng thái nghiệm thu thẻ | Dùng ma trận có bằng chứng, không tuyên bố toàn bộ tiêu chí gốc đã đạt |
| NOT VERIFIED | Hiệu quả trên khách thật, tải đồng thời production, thiết bị vật lý, nhà cung cấp LLM và thanh toán thật | Dẫn đúng môi trường thử và mẫu số. Không chuyển sang hệ thống đang vận hành khi demo |
| PARTIAL | Môi trường thử cần đúng phiên bản và dữ liệu khởi đầu | Dùng [bản phát lại](demo/index.html) nếu thiếu phụ thuộc. Cờ mặc định tắt, cần phân biệt FEATURE_DISABLED với COLD_START |
| PARTIAL | Tái chạy từ một bản Git mới có thể thiếu tệp chưa được theo dõi và bằng chứng cục bộ | Giữ nguyên bộ kết quả, dữ liệu và script Bước 3.0 trong kho làm việc. Gói tài liệu hỗ trợ phân tích đồng hạng độc lập |
| PASS trong phạm vi trình diễn | Bản phát lại gồm bảy bước và dashboard ngoại tuyến | Giải nén toàn bộ, kiểm tra đường dẫn, dùng mã mới khi yêu cầu xếp lại và giữ nguyên mã khi minh họa gửi lại |

Bước 3.1 dừng ở tài liệu, minh họa, phân tích phụ và đóng gói. Không thay đổi thuật toán, schema, cờ mặc định, Booking, Payment hay Docker Compose. Không chạy giao dịch thật, truy cập cơ sở dữ liệu production hoặc gọi LLM bên ngoài.
