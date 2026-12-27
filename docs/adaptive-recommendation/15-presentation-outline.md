# 15. Dàn ý 20 slide bảo vệ

Tổng thời lượng dự kiến **14 phút 30 giây**, đã gồm 6 phút demo. Phần hỏi đáp tính riêng. Mỗi hàng tương ứng một slide. Chỉ đưa thông điệp ngắn và hình minh họa lên màn chiếu. Lời nói để trong ghi chú của người trình bày.

## Đặt vấn đề và kiến trúc

| Slide | Nội dung trên màn hình | Hình hoặc bảng gợi ý | Lời thuyết trình | Phút, giây |
|---|---|---|---|---:|
| **1. Tên chuyên đề** | Hệ thống gợi ý dịch vụ chăm sóc thú cưng cá nhân hóa dựa trên tri thức và học trực tuyến từ phản hồi người dùng | [Hai phương án trong Pet Care](screenshots/01-truoc-phan-hoi.png), chỉ dùng phần thẻ | Tôi trình bày chuyên đề thông minh thuộc Pet Care qua một quyết định cụ thể. Khách muốn tiết kiệm tiền hay tiết kiệm thời gian? | 0:20 |
| **2. Bối cảnh sử dụng** | Một nhu cầu, 300.000 đồng, 90 phút | [Hai thẻ dịch vụ](screenshots/01-truoc-phan-hoi.png) | Dịch vụ riêng tốn 100.000 đồng trong 60 phút. Gói nhanh tốn hơn 40.000 đồng nhưng giảm nửa giờ. Cả hai đều nằm trong giới hạn. | 0:20 |
| **3. Vấn đề cần giải quyết** | Cùng điều kiện, khác cách đánh đổi | [So sánh trước và sau](07-adaptive-learning.md), mục 7.4 | Nếu hệ thống chỉ thấy một lần chọn thì chưa biết động cơ. Khách có thể thích tốc độ, thành phần gói hoặc một dịch vụ đã quen. | 0:20 |
| **4. Mục tiêu và phạm vi** | Giữ ràng buộc, học theo thú cưng, kiểm tra thứ hạng | [Quy trình gợi ý](diagrams/04-recommendation-flow.svg), lấy ba bước chính | Tôi kiểm tra liệu phản hồi rõ ràng có đưa phương án khớp tiêu chí lên cao hơn trong khi vẫn tuân thủ ngân sách và thời lượng. | 0:20 |
| **5. Kiến trúc tổng thể** | Web và Mobile, Java, PostgreSQL, Python | [Kiến trúc Pet Care](diagrams/01-pet-care.svg) | Java kiểm tra quyền và quản lý dữ liệu. Python xếp hạng rồi Java đối chiếu kết quả. Agent và RAG hỗ trợ những yêu cầu hội thoại tương ứng. | 0:30 |

## Từ V1 đến hồ sơ sở thích

| Slide | Nội dung trên màn hình | Hình hoặc bảng gợi ý | Lời thuyết trình | Phút, giây |
|---|---|---|---|---:|
| **6. Cách V1 xếp hạng** | 40 điểm nhu cầu, 35 giá, 15 phút, 10 quen | [Bảng điểm V1](07-adaptive-learning.md), dòng A và B | V1 so dịch vụ lẻ với từng gói kèm phần còn thiếu. Sau khi lọc, điểm từng tiêu chí được làm tròn riêng. A dẫn B 2,50 điểm. | 0:25 |
| **7. Giới hạn của V1** | Một bộ hệ số cho mọi hồ sơ | [Trường hợp D đứng thứ tư](06-recommendation-algorithms.md), mục 6.6 | Lịch sử của từng bé có thể khác, song hệ số của V1 cố định. Nếu chỉ lấy lại ba phương án đầu, gói nhanh nhất có thể đã bị loại. | 0:20 |
| **8. Cách V2 sử dụng phản hồi** | Hỏi lý do sau lựa chọn, tính lại khi có yêu cầu mới | [Vòng học](diagrams/15-learning-loop.svg) | Việc chọn chỉ mở khả năng phản hồi. Khi có lý do hợp lệ, một lần cập nhật được ghi. Khách dùng mã mới để nhận kết quả mới. | 0:25 |
| **9. Hồ sơ sở thích** | Một cặp khách và thú cưng, ba trọng số, một phiên bản | [Trích quan hệ hồ sơ và phản hồi](diagrams/11-erd.svg) | Hai thú cưng cùng chủ có thể có hồ sơ khác nhau. Phiên bản giúp phân biệt trọng số đã dùng để xếp và trọng số hiện tại lúc phản hồi. | 0:25 |
| **10. Cập nhật EMA** | W mới = 0,9 W cũ + 0,1 F | [Lý do thời lượng](screenshots/02-phan-hoi.png) | Chọn thời gian ngắn cho vector 0, 1, 0. Trọng số phút tăng từ 0,25 lên 0,325. Trọng số giá còn 0,525 và lịch sử còn 0,15. | 0:35 |

## Tính điểm, tích hợp và trình diễn

| Slide | Nội dung trên màn hình | Hình hoặc bảng gợi ý | Lời thuyết trình | Phút, giây |
|---|---|---|---|---:|
| **11. Xếp hạng thích nghi** | S = wₚP + wₜT + wₕH, lấy ba hạng đầu sau khi chấm | [Kết quả sau một phản hồi](screenshots/04-ca-nhan-hoa.png) | Hai cực tiểu lấy trên toàn tập. B đạt 82 điểm, A đạt 81,25. Chênh lệch 0,75 đủ đổi hạng dù trọng số giá vẫn cao hơn trọng số thời gian. | 0:30 |
| **12. Học đúng một lần** | OFFERED → SELECTED, phản hồi riêng và tùy chọn | [Trạng thái phương án](diagrams/14-states.svg) | Không cần chờ trình duyệt báo đã hiển thị. Khi nhận lại cùng phản hồi, máy chủ trả bản đã lưu. Phản hồi và hồ sơ được ghi trong cùng giao dịch. | 0:25 |
| **13. Booking Chat và AI Agent** | Luật và công cụ cùng dùng lõi gợi ý | [Trình tự Agent](diagrams/07-agent.svg), nhấn mạnh ranh giới Java | Mô hình có thể đề nghị công cụ. Java kiểm tra tham số và dựng thẻ. Agent không có công cụ học. Thử nghiệm dùng phản hồi mô hình định trước. | 0:25 |
| **14. Trình diễn bảy bước** | Trước học, sau học, đổi thú cưng, ưu tiên, gửi lại, bảng kết quả | [Bản phát lại ngoại tuyến](demo/index.html) và [lời thoại](11-demo-guide.md) | Đây là bản phát lại từ ảnh Web và kết quả kiểm thử. Tôi giữ nguyên nhu cầu, thay đổi một tín hiệu và chỉ ra cách kiểm tra trạng thái sau từng bước. | 6:00 |
| **15. Thiết kế thực nghiệm** | 90 tình huống × 5 mốc × 2 nhánh | [Bảng thiết kế và nhãn](09-experimental-evaluation.md), mục 9.1 | Mỗi nhóm có 30 tình huống. Hai nhánh dùng cùng danh mục và nhãn tính độc lập. Có 900 lượt đánh giá, đơn vị độc lập vẫn là 90 tình huống. | 0:35 |

## Kết quả và kết luận

| Slide | Nội dung trên màn hình | Hình hoặc bảng gợi ý | Lời thuyết trình | Phút, giây |
|---|---|---|---|---:|
| **16. Kết quả chính và đồng hạng** | HR@1 từ 56/90 lên 86/90, không phát hiện vi phạm | [HR@1](../experiments/adaptive-v2/charts/01-hr1.svg) và [phân tích bổ sung](analysis/tie_sensitivity.svg) | Tại mốc 10 với α bằng 0,1, mức tăng là 33,33 điểm phần trăm. Khoảng bootstrap 95% là 25,56–41,11 điểm phần trăm. Phân tích sau thực nghiệm trên 69 tình huống một mục tiêu vẫn tăng 30,43 điểm phần trăm. | 0:45 |
| **17. Thích nghi khi thay đổi** | 95/108 cặp đạt sau đổi, 13 cặp chưa đạt | [Sáu hướng đổi](../experiments/adaptive-v2/charts/07-thich-nghi.svg) | Trong 180 cặp có 72 đã đúng ngay từ đầu. 13 cặp còn trượt sau 10 phản hồi, trong đó 11 xuất phát từ ưu tiên dịch vụ quen. | 0:35 |
| **18. Giới hạn của kết quả** | Mô phỏng, lý do nhiễu, chưa đo khách thật | [Độ nhạy với nhiễu](../experiments/adaptive-v2/charts/08-nhieu.svg) | Với xác suất nhiễu 30%, HR@1 trung bình còn 87%. Mục tiêu của bộ chính chỉ phụ thuộc một tiêu chí. Chưa đo mức hài lòng và tải thực tế. | 0:35 |
| **19. Hướng phát triển** | Nghiên cứu người dùng, nhiều tiêu chí, tải đồng thời | [Bảng đề xuất nghiên cứu](10-conclusion-future-work.md), mục 10.3 | Tôi ưu tiên kiểm tra khách có thật sự thích danh sách đã cá nhân hóa hay không, sau đó mới so các cách điều chỉnh hệ số học. | 0:20 |
| **20. Kết luận** | Đổi hạng có thể giải thích và truy vết | [Hai thẻ sau khi học](screenshots/04-ca-nhan-hoa.png) | Một lý do đã làm đổi vị trí hai gói trong ví dụ. Trên dữ liệu mô phỏng, hiệu quả tăng rõ ở hạng đầu. Giá trị sử dụng thực tế vẫn cần được kiểm chứng. | 0:20 |

## Chuẩn bị phần hỏi đáp

Mở sẵn [ma trận truy vết](14-traceability.md) để tìm tên kiểm thử, [biểu đồ theo cặp](../experiments/adaptive-v2/charts/10-so-cap.svg) để giải thích MRR và [bảng thời gian](../experiments/adaptive-v2/performance_results.csv) để đối chiếu P95. Khi thời gian ngắn, giữ ví dụ đổi hạng, mẫu số 90 và giới hạn mô phỏng. Có thể rút phần kiến trúc hoặc để sơ đồ giao dịch chi tiết cho phần hỏi đáp.
