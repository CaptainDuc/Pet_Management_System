# 01. Tổng quan chuyên đề

**Hệ thống gợi ý dịch vụ chăm sóc thú cưng cá nhân hóa dựa trên tri thức và học trực tuyến từ phản hồi người dùng**

Tên tiếng Anh tham khảo là *Knowledge-Based Personalized Pet Care Service Recommendation with Online Preference Learning*. Đây là tên chuyên đề thuộc hệ thống quản lý chăm sóc thú cưng Pet Care. Tên sản phẩm trên giao diện vẫn là PetCare Studio.

## Bài toán từ một lượt đặt dịch vụ

Một khách hàng muốn dưỡng mượt cho thú cưng, có 300.000 đồng và tối đa 90 phút. Dịch vụ riêng giá 100.000 đồng kéo dài 60 phút. Một gói bao gồm nhu cầu đó giá 140.000 đồng, thực hiện trong 30 phút. Cả hai đều khả thi. Nếu sẵn sàng trả thêm 40.000 đồng để tiết kiệm nửa giờ, khách có thể muốn xem gói thứ hai trước. Nếu lần sau khách vẫn đưa cùng giới hạn, hệ thống cần căn cứ nào để thay đổi thứ tự?

V1 áp dụng tri thức về dịch vụ và quan hệ bao phủ của gói, xét lịch sử của từng thú cưng nhưng dùng cùng hệ số đánh đổi cho mọi hồ sơ. Việc thấy khách chọn gói đắt hơn chưa giải thích được động cơ. V2 cho phép khách nêu lý do sau khi chọn. Backend cập nhật ba trọng số theo từng cặp khách hàng và thú cưng. Một yêu cầu mới có thể dùng trọng số đó để sắp xếp lại toàn bộ phương án khả thi.

## Phân định hệ thống

| Phạm vi | Đầu vào và trách nhiệm | Kết quả có thể kiểm tra |
|---|---|---|
| Pet Care tổng thể | Quản lý tài khoản, thú cưng, danh mục, ca làm, lịch, cửa hàng, hóa đơn, thanh toán và thông báo | Web React, ứng dụng Expo, Gateway, các dịch vụ Java và kho PostgreSQL |
| Phân hệ Recommendation | Đổi nhu cầu thành phương án dịch vụ. Nhánh sản phẩm xét biến thể, loài, ngân sách, kích cỡ và nhãn dị ứng | `/recommend` và `/recommend-products` có hợp đồng riêng |
| Booking Chat, Agent và RAG | Nhận hội thoại, điều phối công cụ, tìm thông tin chăm sóc có nguồn khi phù hợp | Thẻ lựa chọn do Java dựng, câu trả lời hoặc bước tiếp theo của phiên |
| Adaptive Recommendation V2 | Dùng phản hồi tường minh để điều chỉnh trọng số giá, thời lượng, mức quen thuộc | Thứ hạng, lý do, phiên bản hồ sơ và dấu vết cập nhật. Chỉ áp dụng cho gợi ý dịch vụ đủ điều kiện |

Đối chiếu cấu trúc tại `docker-compose.yml`, `services/backend/src/main/java/com/petcare/platform/`, `web/src/`, `mobile/app/` và ba thư mục `ai/recommendation/`, `ai/agent/`, `ai/rag/`. Tài liệu `docs/recommendations.md` giới thiệu luồng V1. Các nhánh V2 dưới đây căn cứ vào `RecommendationRouting.select` và hai workflow hiện hành.

## Mục tiêu và câu hỏi nghiên cứu

1. Bảo toàn điều kiện bao phủ, ngân sách và thời lượng khi cá nhân hóa. Kiểm tra từng phương án trả về bằng phép liệt kê độc lập.
2. So sánh khả năng đưa phương án phù hợp lên đầu và vào ba hạng đầu khi số phản hồi nhất quán tăng. Đo theo từng tình huống ghép cặp để giữ nguyên danh mục và nhu cầu.
3. Xác định độ trễ thích nghi khi đổi lý do, mức suy giảm khi lý do bị nhiễu và chi phí xử lý trên cấu hình thử.
4. Xác minh phản hồi chỉ cập nhật đúng một hồ sơ, có thể gửi lại an toàn, không cản khách tiếp tục quy trình đặt lịch.

## Phạm vi bằng chứng

Đối tượng nghiên cứu là **thứ tự các phương án dịch vụ** và cách cập nhật sở thích. Đơn vị đánh giá là một tình huống tổng hợp. Sau 10 phản hồi cùng lý do với α = 0,10, HR@1 tăng từ 56/90 lên 86/90. Chưa có quan sát về sự hài lòng, doanh thu, tỷ lệ đặt lịch hoặc hiệu quả tư vấn trên người dùng thực. V2 mặc định tắt trong cấu hình ứng dụng.

[Phần thực nghiệm](09-experimental-evaluation.md) trình bày các mẫu số và ngoại lệ. [Phần kiểm toán](16-final-audit.md) tách kết quả đã đo khỏi phạm vi chưa kiểm chứng.
