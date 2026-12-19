# 04 · Hai thực nghiệm về gợi ý dịch vụ

## Độ chính xác trên bộ chuẩn Bước 3.0

Thực nghiệm đo mức khớp với một sở thích được định nghĩa trước. Một người và một thú cưng tổng hợp tạo thành một đơn vị độc lập. Mỗi nhóm có 30 đơn vị. Nhãn lấy tất cả phương án đồng hạng rẻ nhất, ngắn nhất hoặc có tỷ lệ ID từng dùng cao nhất, tính bằng bộ liệt kê riêng trước khi gọi Engine. Dữ liệu dạy và kiểm tra tách ID. Mẫu cố ý có 4–14 ứng viên hợp lệ, không đại diện cho tần suất nhu cầu thực tế. [Giao thức và cách chọn mẫu](../experiments/adaptive-v2/experiment_protocol.md) · [Khóa dữ liệu](../experiments/adaptive-v2/preregistration.json).

Hai phiên bản chạy trên cùng 90 tình huống tại năm mốc. Có 900 lượt, mỗi lượt trả ba phương án. Không loại tình huống nào. Cột HR ghi tỷ lệ có ít nhất một mục tiêu trong k vị trí đầu. MRR lấy nghịch đảo thứ hạng mục tiêu đầu tiên, trượt tính 0. NDCG so độ liên quan có chiết khấu theo vị trí với thứ tự lý tưởng, dùng bốn mức 3, 2, 1, 0.

| Phiên bản | Phản hồi | HR@1 | HR@3 | MRR@3 | NDCG@3 | Δ HR@1 và khoảng 95% (điểm %) |
|---|---:|---:|---:|---:|---:|---:|
| V1 | mọi mốc | 62,22% | 91,11% | 0,7537 | 0,8243 | Mốc so sánh |
| V2 Cold Start | 0 | 62,22% | 91,11% | 0,7537 | 0,8243 | 0 [0, 0] |
| V2 | 1 | 67,78% | 95,56% | 0,8037 | 0,8616 | 5,56 [1,11, 10] |
| V2 | 3 | 81,11% | 97,78% | 0,8815 | 0,9159 | 18,89 [12,22, 26,67] |
| V2 | 5 | 88,89% | 98,89% | 0,9352 | 0,9462 | 26,67 [18,89, 34,44] |
| V2 | 10 | 95,56% | 100% | 0,9759 | 0,9822 | 33,33 [25,56, 41,11] |

![HR theo số phản hồi](figures/quality.svg)

Bootstrap ghép cặp 5.000 lần, lấy lại 30 cặp có hoàn lại trong mỗi nhóm. Sau 10 phản hồi, 86/90 trúng ở vị trí đầu so với 56/90 của V1. Δ MRR là 0,2222, khoảng 95% từ 0,1648 đến 0,2796. **CVR bằng 0/2.700** trên các phương án trả về, qua kiểm độc lập tập hợp lệ, ID, phạm vi, trùng, tổng, ngân sách và thời lượng. [Bảng theo mốc](../experiments/adaptive-v2/metrics_by_feedback.csv) · [900 lượt](../experiments/adaptive-v2/raw_results.csv) · [Vi phạm](../experiments/adaptive-v2/constraint_violations.csv).

## Độ nhạy và khả năng thích nghi

- [Đồng hạng](../adaptive-recommendation/analysis/tie_sensitivity.csv) có ảnh hưởng. Trong 69 ca chỉ có một mục tiêu, HR@1 tăng từ 44/69 lên 65/69. Trong 21 ca nhiều mục tiêu, số trúng tăng từ 12 lên 21. Kết quả vẫn cải thiện khi tách riêng nhóm một mục tiêu.
- [Nhiễu](../experiments/adaptive-v2/robustness_results.csv) thay ngẫu nhiên lý do với xác suất 0%, 10%, 20%, 30%. Tại α = 0,10 và 10 phản hồi, HR@1 trung bình qua 10 lần lặp tương ứng là 95,56%, 93,89%, 92,44%, 87,00%. Ở 30% nhiễu có 12 lượt từ đúng sang sai so với V1 trên 900 lượt lặp.
- [Đổi sở thích](../experiments/adaptive-v2/adaptation_summary.csv) dùng lại 30 catalog nhóm quen thuộc, sáu hướng chuyển, 10 phản hồi cũ rồi 10 mới. Tại α = 0,10 có 72/180 lượt đã đúng từ lúc chuyển, 95 lượt đạt sau đó, 13 chưa đạt. Hai hướng từ quen thuộc sang giá và thời gian còn 5 và 6 lượt chưa đạt. Trung vị trong nhóm đạt muộn từ 4 đến 7,5 phản hồi tùy hướng.
- [Độ nhạy α](../experiments/adaptive-v2/metrics_by_alpha.csv) tại mốc 10 cho HR@1 lần lượt 67,78%, 88,89%, 95,56%, 100%, 100% ở 0,01, 0,05, 0,10, 0,20, 0,50. Chuỗi ổn định thiên về học nhanh. Chưa đủ căn cứ đổi α. Lượt quét, nhiễu và đổi hướng đứng ngoài 900 lượt chính.

## Đối chiếu bản gốc

Bộ gốc ngày 18/12/2026 dùng `2d41145`. Lượt 19/12 dùng cây làm việc `8c6651a` có thay đổi chưa commit, seed 20261218. Thư mục tạm mới chỉ nhận mã Python, Java đo workflow và bộ đầu vào cần thiết. Hai tiến trình đánh giá khớp 18 tệp. Đối chiếu bản gốc khớp cả 17 CSV chất lượng, thứ hạng và bảng đồng hạng. Hash `main.py` thay đổi do kiểm soát xung đột công việc. Bộ gốc không khai báo các cặp xung đột mới. `adaptive.py` và `products.py` khớp. Hai tệp JSON chứa hoặc dẫn tới hash mới nên thay đổi. Thời gian thực thi được đo lại độc lập. [So từng tệp](evidence/benchmark/comparison.csv) · [Hai lần chạy](evidence/benchmark/reproducibility.json).

## Catalog development Bước 4.3

Dùng 30 mục hoạt động do Java xuất từ V47 đã seed trên PostgreSQL tạm. Đối chiếu 15 ID mới với bảng đề xuất và [SELECT local chỉ đọc](evidence/availability.csv). Tái sử dụng nguyên tập B của 4.1, đổi UUID giả lập sang ID seed. Các nhóm chính, mới và biên đều chạy năm profile gồm cold, giá, thời gian, quen thuộc và cân bằng. Bốn profile sau dùng 12 lần EMA Java. Giữ nhu cầu, lịch sử, hai trần và bỏ ưu tiên tức thời trong từng cặp. Nhóm rủi ro chỉ chạy cold.

| Nhóm | Yêu cầu × profile hợp lệ | Tổng ứng viên | Trung bình | ≥3 / đúng 1 / rỗng | Đa dạng | Đổi hạng đầu | P50 / P95 ms |
|---|---:|---:|---:|---:|---:|---:|---:|
| Chung | 40 × 5 | 1.235 | 6,175 | 185 / 0 / 0 | 0,8891 | 129/400 | 0,539 / 1,104 |
| Có ID mới | 16 × 5 | 210 | 2,625 | 25 / 5 / 0 | 0,9352 | 18/160 | 0,318 / 0,693 |
| Biên | 6 × 5 | 15 | 0,500 | 0 / 15 / 15 | Không đủ cặp | 0/30 | 0,357 / 0,706 |
| Rủi ro qua kiểm đầu vào | 3 × 1 | 15 | 5,000 | 3 / 0 / 0 | 0,7037 | Không có cặp | 0,302 / 0,419 |

- Coverage nhóm chung đạt 200/200 lượt có phương án, 185/200 đủ ba lựa chọn (92,5%), 20/30 ID trực tiếp xuất hiện trong Top 3. Có 2–11 ứng viên mỗi lượt. Tỷ lệ duy nhất và rỗng đều 0%. Nhóm có ID mới có 6,25% chỉ một phương án. Nhóm biên có 50% rỗng và 50% chỉ một phương án.
- Đa dạng là trung bình khoảng cách Jaccard trên các cặp tập ID đặt trực tiếp trong Top 3, bỏ lượt dưới hai thẻ. Mẫu số lần lượt 200, 75, 0, 3. Các gói khác ID vẫn có thể giống nội dung.
- Tỷ lệ đổi Top 1 so từng cặp profile có kết quả cho cùng yêu cầu. Nhóm chung có 40 × 10 cặp, 32,25% đổi. Đây là độ nhạy của thứ hạng. Không có nhãn độc lập cho catalog này nên không ước lượng accuracy hay sự hài lòng.
- Hai đầu vào rủi ro S04 + S10 và S05 + S11 bị chặn trước xếp hạng. Java xác thực 313/313 phản hồi còn lại. Trong 1.475 lượt ứng viên, có 0 xung đột, 0 vượt ngân sách, 0 quá phút. Mỗi lượt đo 21 lần dựng DTO và xếp hạng Python, dùng phân vị hạng gần nhất. Thời gian không gồm Java và mạng.

[Bảng từng lượt](evidence/catalog/catalog-results.csv) · [Tổng hợp và ca bị chặn](evidence/catalog/summary.json) · [Catalog](evidence/catalog/catalog.json) · [Hiệu năng](05-performance.md)