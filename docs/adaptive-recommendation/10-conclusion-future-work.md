# 10. Kết luận, hạn chế và hướng nghiên cứu

## 10.1. Kết luận theo câu hỏi nghiên cứu

Trong mô hình khảo sát, tri thức về dịch vụ quyết định phương án nào được so sánh. Phản hồi của khách quyết định cách thay đổi tầm quan trọng tương đối của ba tiêu chí. Cách tách hai bước cho phép giải thích trường hợp đổi hạng và kiểm tra lại nguyên nhân bằng dữ liệu đã lưu.

| Câu hỏi | Kết quả quan sát | Giới hạn kết luận |
|---|---|---|
| Giữ được ràng buộc hay không? | Không phát hiện vi phạm trong 2.700 phương án trả về ở 900 lượt chính | Chỉ xét các điều kiện được kiểm tra trên dữ liệu sinh, có lặp phương án giữa các mốc |
| Học có cải thiện thứ hạng? | Với 10 phản hồi nhất quán, α = 0,10, HR@1 tăng 33,33 điểm phần trăm, MRR@3 từ 0,7537 lên 0,9759 | Mục tiêu mô phỏng được xác định theo đúng một tiêu chí |
| Có thích nghi khi sở thích đổi? | Trong 108 cặp chưa đúng ngay khi đổi, 95 cặp đạt hạng nhất trong 10 tín hiệu mới | 13 cặp chưa đạt. Quan sát dừng ở mốc 10 |
| Tích hợp có giữ được ranh giới nghiệp vụ? | Kiểm thử riêng quyền sở hữu, trùng phản hồi, hoàn tác, chọn PLAN và tiếp tục đặt lịch | Chưa có kiểm chứng tải thực, thiết bị thật hoặc nhà cung cấp LLM trực tuyến cho luồng V2 |

Bằng chứng định lượng và các tệp số liệu đi kèm ở [chương 09](09-experimental-evaluation.md). Bằng chứng kỹ thuật có phạm vi riêng ở [chương 16](16-final-audit.md).

## 10.2. Những kết quả cần phản biện

**Mức tăng phụ thuộc vào cơ cấu mẫu.** Ba nhóm có cùng kích thước do thiết kế. Trong 30 tình huống chuyển từ sai sang đúng ở hạng nhất, nhóm dịch vụ quen đóng góp 20. Nhóm này có lịch sử phân biệt được các phương án và 14/30 tình huống có nhiều mục tiêu. Tỷ lệ các nhóm trong thực tế chưa biết. Tách 69 trường hợp chỉ có một mục tiêu vẫn cho mức tăng 30,43 điểm phần trăm. Đây là kiểm tra độ nhạy sau thực nghiệm, không loại trừ ảnh hưởng của cách sinh nhãn và lịch sử.

**Bốn lần trượt hạng nhất làm rõ sự khác biệt giữa điểm và nhãn.** Trong S006 và S026, phương án đích rẻ hơn 5.000 đồng nhưng phương án được xếp đầu có lợi thế về thời lượng hoặc mức quen. S042 cần trả thêm 215.000 đồng để giảm 10 phút. S052 cần thêm 145.000 đồng để giảm 5 phút. Cả bốn mục tiêu vẫn xuất hiện trong Top 3. Không có căn cứ cho rằng khách thật nhất định chọn phương án mà nhãn coi là tốt nhất.

**Thay đổi sở thích khó hơn lặp lý do.** Trong 180 cặp gồm 30 danh mục và 6 hướng đổi, 72 đã đạt mục tiêu mới trước khi nhận lý do mới. Đưa các ca này vào số trường hợp học thành công sẽ làm sai diễn giải. Trong 13 cặp chưa đạt sau 10 lượt có 11 cặp xuất phát từ ưu tiên quen thuộc. Trọng số mới vượt trọng số cũ cũng chưa đủ nếu chênh lệch đặc trưng bất lợi.

**Tín hiệu rõ ràng là một giả định mạnh.** Không có nghiên cứu khách hàng cho biết bao nhiêu người sẽ giải thích lựa chọn, mức trung thực, tần suất quay lại hay số lần cần thiết để thu được 10 phản hồi. Khách im lặng không tạo tín hiệu mới. Hành vi bỏ qua câu hỏi có thể khác nhau theo mức độ hài lòng, gây sai lệch mẫu nếu chỉ phân tích người chịu phản hồi.

**EMA có trí nhớ hữu hạn theo số lượt.** Hệ số α cố định áp dụng cho cả người nhất quán lẫn người thường đổi ý. Lý do gần nhất có ảnh hưởng lớn hơn lý do cũ. Khi thay ngẫu nhiên lý do với xác suất 30%, HR@1 trung bình còn 87,00%. Nếu một lý do lặp lại quá lâu, trọng số có thể gần tập trung hết vào một trục. Tín hiệu nhiều lý do chia đều chưa biểu diễn được mức quan trọng khác nhau trong cùng một lựa chọn.

**Biên đặc trưng và giới hạn sinh ứng viên.** Khi có dịch vụ miễn phí, P của mọi dịch vụ thu tiền bằng 0. Khi lịch sử rỗng, H không phân biệt được phương án. Một gói mới có thể thay đổi cực tiểu và điểm của các gói cũ. Một tổ hợp cần hai gói đồng thời nằm ngoài không gian tìm kiếm hiện tại. Các kết quả xếp hạng chỉ có ý nghĩa trong tập đã sinh.

**Khả năng triển khai.** Thời gian đo cục bộ chưa đại diện cho nhiều phiên đồng thời, mạng diện rộng hay thời gian chờ khóa. Chưa có đánh giá thực địa với khách hàng, kiểm thử V2 trên điện thoại vật lý hoặc kiểm thử đầy đủ qua nhà cung cấp LLM bên ngoài. Cờ `AI_RECOMMENDATION_V2_ENABLED` mặc định `false`. Kết quả không phải căn cứ duy nhất để quyết định mở cờ cho người dùng.

## 10.3. Hướng nghiên cứu tiếp theo

| Ưu tiên nghiên cứu | Thiết kế đề xuất | Tiêu chí đánh giá |
|---|---|---|
| Kiểm chứng trên người dùng tự nguyện | Cho người tham gia so sánh hai danh sách đã hoán đổi thứ tự trình bày, thu mức hài lòng và lý do độc lập | Tỷ lệ thích mỗi danh sách, thời gian chọn, tỷ lệ bỏ phản hồi, độ hiểu lời giải thích |
| Sở thích đa chiều | Thu đánh đổi giữa tiền và thời gian, tách tập xây dựng và tập kiểm định theo khách | Xếp hạng theo đánh giá độc lập, phân tích từng nhóm nhu cầu và ca có đồng hạng |
| α thích nghi | So mức học phụ thuộc độ ổn định với α cố định trên chuỗi có đổi sở thích | Số lượt đạt và giữ đúng, số lượt giảm hạng khi có nhiễu |
| Điều chuẩn trọng số | Nghiên cứu cách hạn chế một tọa độ chiếm gần toàn bộ ảnh hưởng | Độ tập trung trọng số, chất lượng khi sở thích đổi đột ngột |
| Phản hồi ngầm có kiểm soát | Tách hiển thị, chọn và xác nhận, xem xét thiên lệch vị trí và quyền từ chối | So với lý do khách tự khai, theo dõi mức học sai |
| Hiệu năng và theo dõi dài hạn | Đo nhiều phiên đồng thời, theo dõi riêng thời gian nắm khóa và thay đổi danh mục | P95, P99, tỷ lệ lỗi, khả năng phục hồi và độ ổn định qua thời gian |

Đây là đề xuất cho nghiên cứu sau. Bước 3.1 giữ nguyên thuật toán, hệ số, giao thức và dữ liệu gốc.
