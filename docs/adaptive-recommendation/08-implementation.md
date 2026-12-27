# 08. Hiện thực và tích hợp

## 8.1. Đường đi của một lượt DIRECT

Backend dùng Java 21 và Spring Boot 3.3.4 theo `services/backend/pom.xml`. Các lớp dưới đây thuộc `services/backend/src/main/java/com/petcare/platform/ai/`. Xét một lần hỏi có mã do khách cấp và ngân sách biểu diễn được với hai chữ số thập phân.

| Điểm xử lý | Dữ liệu được giữ hoặc kiểm tra | Điều cần tránh khi kiểm thử |
|---|---|---|
| `RecommendationController`, `RecommendationJson` | Đọc hợp đồng công khai, dùng danh tính đã xác thực | Không dùng quyền truy cập nội bộ thay tài khoản khách |
| `RecommendationWorkflow.recommend` | Kiểm tra thú cưng, phân biệt khóa cũ với yêu cầu mới. Tách giao dịch đọc và ghi | Phát lại khóa cũ sau khi học sẽ vẫn cho kết quả cũ |
| `RecommendationCore.prepare` | Dựng danh mục, lịch sử và chọn chế độ từ hồ sơ | Ưu tiên tức thời không vượt qua nhánh tắt cờ hoặc khởi đầu lạnh |
| `RecommendationCore.generate` | Gửi `includeDiagnostics=true`, phiên bản và trọng số cho V2 | Giữ đúng chuỗi thập phân ở giao diện Java–Python |
| `RecommendationClient.decode` | Kiểm tra phiên bản, trường danh sách, kiểu dữ liệu và chuỗi thập phân chẩn đoán | V1 nội bộ dùng `recommendations`, V2 nội bộ dùng `options` |
| `RecommendationValidator.validate` | Dựng lại tập khả thi, kiểm tra cực tiểu, số ứng viên, giá, phút, thành phần, thứ tự và giải thích | Không chỉ kiểm tra ba dòng đã nhận riêng lẻ |
| `recordGeneratedAndOffered` và `RecommendationCore.response` | Kiểm tra quyền lần hai dưới khóa, ghi và trả kết quả đã lưu theo hạng đề xuất | API công khai dùng `data.recommendations` cho cả hai phiên bản |

Lớp `RecommendationClient` giới hạn 3 giây cho kết nối và 5 giây cho đọc. Nếu gọi thất bại hoặc hợp đồng kết quả không đúng, DIRECT báo dịch vụ không khả dụng. Dữ liệu sai không được dùng để tạo lịch sử học. Vì Java kiểm tra cả nội dung giải thích, thay đổi câu chữ ở Python cũng cần được đánh giá qua kiểm thử hợp đồng.

**Ngoại lệ tương thích.** Khi ngân sách có hơn hai chữ số thập phân có nghĩa và không kèm `requestId` hay `priority`, `untrackedV1` gửi ngân sách dưới dạng chuỗi chính xác tới Python. Không cấp ID theo dõi, không nhận sự kiện học. Có trường mới trong trường hợp này sẽ gặp `INVALID_BUDGET_PRECISION`. Đây là lý do không thể giả định mọi phản hồi thành công của V1 đều có ID.

## 8.2. Phiên Booking Chat và Agent

`BookingChatService.turn` giữ giao dịch phiên. Với yêu cầu mở phiên đồng thời, `initial_request_id` giúp tìm lại phiên đã thắng. Một lượt gửi lại phải khớp mã và dấu băm nội dung gần nhất. Khách dùng mã mới để tiếp tục với phiên bản phiên phù hợp. Trả lại lượt cũ đã bị thay thế có thể gây chọn nhầm gói, vì thế ứng dụng tải phiên khi gặp xung đột.

`ChatRecommendationWorkflow.Turn.recommend` tính ưu tiên từ câu MESSAGE hiện tại, gán nguồn `CHAT_RULE` hoặc `CHAT_AGENT` và lấy số thứ tự từ danh sách lần gọi. Kết quả được giữ tạm cho đến khi biết thẻ nào sẽ xuất hiện. `serviceChoices` duyệt từ lần gần nhất, gộp theo ID phương án trong cùng ngữ cảnh thú cưng, ngân sách và thời lượng. `finish` ghi các lần sinh thành công, rồi đánh hạng đề xuất theo từng yêu cầu gợi ý. Một lần gọi trả tối đa ba kết quả, còn một lượt Agent có thể có nhiều lần gọi.

Công cụ `recommend_services` trong `ai/agent/main.py` đề nghị đối số. `BookingChatService.executeAgentTool` kiểm tra thú cưng, nhu cầu lẻ và giới hạn. `serviceProjection` giới hạn dữ liệu gửi lại cho mô hình. Agent không có công cụ phản hồi. Với câu hỏi kiến thức, `ask_care_knowledge` đi theo nhánh tư vấn. `ai/rag/main.py` có thể đối chiếu câu hỏi với danh mục hoặc dùng `_search`, `_build_context` và `_ask_groq`. Các phép đo thứ hạng ở Bước 3.0 không gọi các mô hình này.

**Giải thích.** `ChatRecommendationWorkflow.explanation` chỉ chạy cho hai chế độ V2. Hàm xét lần lượt đóng góp dương của dịch vụ quen, thời lượng ngắn nhất rồi giá thấp nhất. Một thẻ có thể không có lời giải thích cá nhân hóa. Thứ tự kiểm tra câu giải thích không cho biết tiêu chí nào có trọng số lớn nhất.

## 8.3. Chọn thẻ, tiếp tục đặt lịch và gửi phản hồi

`ChatPlan.resolve` đối chiếu lựa chọn với câu trả lời cuối. `ChatPlan.verify` kiểm tra dữ liệu đã lưu và danh mục hiện tại. Với thẻ có tracking, áp dụng dịch vụ và ghi `SELECTED` cùng giao dịch. Thao tác này đưa khách sang các bước tiếp theo của Booking. Tạo lịch đòi hỏi quy trình xác nhận bản nháp riêng. Các thao tác phản hồi không gọi dịch vụ thanh toán.

![Thẻ V1 trong Booking Chat trước khi học](screenshots/01-truoc-phan-hoi.png)

*Hình 8.1. Khách thử nghiệm hỏi dưỡng mượt. Dịch vụ riêng đứng trước gói nhanh. Nguồn gồm ảnh Chromium Bước 2.9 và kịch bản `web/tests/recommendation.browser.mjs`.*

![Lý do thời gian ngắn sau khi khách chọn gói](screenshots/02-phan-hoi.png)

*Hình 8.2. Lời mời nêu lý do cùng xuất hiện với câu hỏi chọn ngày. Khách có thể bỏ qua mà vẫn tiếp tục đặt lịch. Nguồn ảnh thử nghiệm Web Bước 2.9.*

`RecommendationInteractions.record` xử lý sự kiện hiển thị và chọn DIRECT. Web dùng PLAN cho Chat, không gửi thêm `SELECTED` qua endpoint sự kiện. `RecommendationInteractions.submit` chuyển riêng phản hồi tới dịch vụ học. [Xác nhận trên giao diện](screenshots/03-da-ghi-nhan.png) là bằng chứng về thông báo cho khách. Kiểm tra số lần học cần đối chiếu kết quả API hoặc truy vấn hồ sơ thử.

![Thứ tự V2 sau phản hồi về thời lượng](screenshots/04-ca-nhan-hoa.png)

*Hình 8.3. Cùng giới hạn nhưng Gói siêu tốc lên đầu trong lượt mới. Lời giải thích được dựng từ giá và phút đã kiểm chứng. Nguồn ảnh thử nghiệm Web Bước 2.9.*

## 8.4. Khác biệt giữa các kênh

| Kênh | Cơ chế đã có | Giới hạn |
|---|---|---|
| Web React, Vite | `BookingChat.jsx` áp dụng phiên. `RecommendationCard.jsx` giữ nguyên thứ tự. `recommendation.js` kiểm tra bộ ID và ánh xạ bốn thao tác ưu tiên thành MESSAGE | Có hàm `clinicApi.recommendServices`, chưa có màn hình DIRECT riêng. Nút ưu tiên cần một nhóm thẻ dịch vụ nhất quán ở ADVICE |
| Web, theo dõi | `useRecommendationExposure.js` dùng IntersectionObserver, kiểm tra vùng cuộn, trạng thái tab, diện tích và điểm giữa phần nhìn thấy | Mốc 50% có xét chiều cao khả dụng cho thẻ dài. Tối đa ba lần gửi cho một khóa trong phạm vi bộ đếm, lưu 12 xác nhận gần nhất theo tài khoản |
| Web, phản hồi | `useRecommendationFeedback.js` và `RecommendationFeedback.jsx` quản lý gửi, thử lại, bỏ qua. `mergePrompts` ghép nhắc hiện tại với lời mời còn hạn | Lý do chưa gửi ở bộ nhớ. Máy chủ quyết định thời hạn. Lỗi tạm thời cho thử lại độc lập với đặt lịch |
| Mobile Expo, React Native | `mobile/app/(customer)/chat.js` gửi PLAN bằng `choiceId`, có lấy lại phiên sau xung đột | Tương thích luồng chọn cũ. Chưa cung cấp giao diện học tương đương Web hoặc bằng chứng thao tác V2 trên thiết bị thật |
| Sản phẩm | `ProductRecommendationService` và `ai/recommendation/products.py` lọc tình trạng bán, loài, giá, danh mục, nhãn và khoảng cân nặng khi cần | Có hợp đồng và xếp hạng riêng. Sản phẩm không tham gia vector EMA dịch vụ |

## 8.5. Cách đọc bằng chứng tích hợp

Trong Bước 2.7, kiểm thử dùng HTTP đến Java và FastAPI trên máy cục bộ với PostgreSQL thử. Bước 2.8 bổ sung HTTP đến Agent nhưng thay hàm gọi nhà cung cấp bằng phản hồi dựng sẵn. Bước 2.9 bổ sung Chromium chạy Web thật với một kịch bản tích hợp. Các ca tạo lỗi ở trình duyệt bổ sung phạm vi cho thử lại và phục hồi. Bước 3.0 so sánh thuật toán bằng dữ liệu tổng hợp. Không thể lấy số lượt xếp hạng làm số lượt đặt lịch kiểm thử.

Bản đồ phương thức và kiểm thử có tại [ma trận truy vết](14-traceability.md). Chi tiết thao tác có tại [hướng dẫn demo](11-demo-guide.md) và [tài liệu API](13-api-reference.md).
