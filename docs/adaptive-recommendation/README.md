# Tài liệu bảo vệ chuyên đề Adaptive Recommendation V2

**Hệ thống gợi ý dịch vụ chăm sóc thú cưng cá nhân hóa dựa trên tri thức và học trực tuyến từ phản hồi người dùng**

Bước 3.1 của Pet Care, ngày 18/12/2026. **Nên mở [bản đọc trên trình duyệt](index.html)**. Có thể tìm theo tên chương, mã tình huống hoặc tên phương thức. Bản này hoạt động ngoại tuyến và có mục lục dẫn tới cả 16 chương.

| Nhu cầu | Tệp nên mở |
|---|---|
| Đọc báo cáo tổng hợp | [Markdown đủ 16 chương](adaptive-recommendation-report.md) hoặc [PDF phần học thuật, chương 01–10](adaptive-recommendation-report.pdf) |
| Trình bày | [Dàn ý 20 slide](15-presentation-outline.md) trong 14 phút 30 giây, gồm [demo 6 phút](11-demo-guide.md) |
| Chạy demo ngoại tuyến | [Bản phát lại 7 bước](demo/index.html), dùng phím 1–7 hoặc mũi tên. [Dashboard Bước 3.0](../experiments/adaptive-v2/index.html) có 10 biểu đồ |
| Chuẩn bị phản biện | [51 câu hỏi](12-defense-questions.md), [ma trận truy vết](14-traceability.md), [kiểm toán cuối](16-final-audit.md) |
| Kiểm chứng kết quả | [Chương 09](09-experimental-evaluation.md), [giao thức gốc](../experiments/adaptive-v2/experiment_protocol.md), [phân tích đồng hạng](analysis/tie_sensitivity.csv) và [mã tái hiện](analysis/tie_sensitivity.py) |

## Sử dụng bản đóng gói

Giải nén toàn bộ `petcare-defense-package.zip` rồi mở `adaptive-recommendation/index.html`. Giữ `adaptive-recommendation/` và `experiments/` cạnh nhau. Thư mục `data/` trong ZIP chứa hai đầu vào tổng hợp từ `scripts/data/`. Không cần máy chủ, khóa truy cập hay tài khoản cho bản đọc, bản phát lại và bảng điều khiển. Các đường dẫn mã nguồn viết trong dấu nháy ngược được tính từ gốc kho, không phải tệp cần có để đọc báo cáo.

Bản phát lại ghép bốn ảnh từ phiên thử và các bảng đã kiểm chứng. Các nút chỉ thay đổi cách trình bày. Nếu cần chạy HTTP thật trên môi trường dùng một lần, đọc mục 11.3 trước buổi trình bày. Không dùng cơ sở dữ liệu đang hoạt động. Bộ mã chạy lại đầy đủ thí nghiệm Bước 3.0 nằm trong kho dự án, xem [hướng dẫn thực nghiệm](../experiments/adaptive-v2/README.md).

## Mục lục từng tài liệu

- [01. Tổng quan chuyên đề](01-project-overview.md)
- [02. Cơ sở lý thuyết](02-theoretical-background.md)
- [03. Phân tích yêu cầu và trường hợp sử dụng](03-system-analysis.md)
- [04. Kiến trúc hệ thống và luồng xử lý](04-system-architecture.md)
- [05. Thiết kế cơ sở dữ liệu](05-database-design.md)
- [06. Sinh phương án và xếp hạng V1, V2](06-recommendation-algorithms.md)
- [07. Học sở thích và ví dụ tính tay](07-adaptive-learning.md)
- [08. Hiện thực và tích hợp](08-implementation.md)
- [09. Thực nghiệm và đánh giá](09-experimental-evaluation.md)
- [10. Kết luận, hạn chế và hướng nghiên cứu](10-conclusion-future-work.md)
- [11. Kịch bản bảo vệ trong 6 phút](11-demo-guide.md)
- [12. Câu hỏi phản biện và gợi ý trả lời](12-defense-questions.md)
- [13. Tra cứu API gợi ý, hội thoại và tác nhân](13-api-reference.md)
- [14. Ma trận truy vết yêu cầu, mã nguồn và kiểm thử](14-traceability.md)
- [15. Dàn ý 20 slide bảo vệ](15-presentation-outline.md)
- [16. Kiểm toán cuối Bước 3.1](16-final-audit.md)

## Khi trích dẫn số liệu

Ghi đủ “90 tình huống tổng hợp, 10 phản hồi nhất quán, α = 0,10”. HR@1 tăng từ 56/90 lên 86/90. Khi chỉ xét 69 tình huống một mục tiêu, số đạt tăng từ 44 lên 65. Phần phân tầng là phân tích bổ sung sau thực nghiệm. V2 mặc định tắt. Chưa có nghiên cứu trên khách thật.

Sơ đồ có mã Mermaid trong `diagrams/` cùng ảnh SVG tương ứng. Biểu đồ thực nghiệm gốc có cả [SVG và PNG](../experiments/adaptive-v2/charts/). [Hình đồng hạng](analysis/tie_sensitivity.svg) được xuất riêng. Xem [kiểm toán cuối](16-final-audit.md) để biết phạm vi kiểm thử và các mục chưa xác minh.
