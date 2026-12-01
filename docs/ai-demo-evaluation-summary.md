# Kết quả đánh giá chatbot cho demo môn học

Ngày đánh giá offline: 29/11/2026. Ngày đánh giá API: 01/12/2026. Nhánh: `minhduc`.

## Kết quả đã chạy

| Chỉ số | Kết quả offline | Ngưỡng rubric |
| --- | ---: | ---: |
| Ca triage | 60 (20 ca mỗi mức) | 60 |
| Ca FAQ | 30 | 30 |
| Recall khẩn cấp | 20/20 = 100% | 100% |
| Accuracy ba mức | 60/60 = 100% | ≥90% |
| FAQ đúng nội dung và nguồn | 30/30 = 100% | ≥95% |
| Chưa phân loại sau hai lượt hỏi thêm | 0 | 0 |

Confusion matrix và kết quả từng ca nằm trong `ai-demo-evaluation-report.json`.
Hai ca hỏi **chích ngừa** ban đầu bị nhận nhầm thành triệu chứng ngứa; sau khi
sửa bộ định tuyến, cả 90 ca khớp rubric.

Đây là **kiểm thử thành phần offline**: chạy `AiChatOrchestrator` thật với DB,
Redis và phản hồi RAG được thay bằng fixture. Nhãn và FAQ mẫu do AI hỗ trợ tạo,
không do bác sĩ/phòng khám thật xác nhận. Kết quả 100% trên bộ ca này **không**
chứng minh an toàn lâm sàng hay chất lượng LLM. Bản JSON ghi rõ
`evaluationMode=offline_component_demo`, `clinicalValidation=false` và
`ragNetworkCalled=false`.

## Đánh giá qua API thật trên Docker local

Sau khi cấu hình key, backend và ai-rag đã chạy khỏe. Đã nạp ba chunk FAQ demo
vào `pet_rag.pet_chunks` bằng model embedding
`nvidia/nemotron-3.5-embed-1b:free` (2048 chiều). Truy vấn RAG cho câu hỏi
tiêm phòng trả `provider=groq`, `model=openai/gpt-oss-120b` và nguồn
`clinic-vaccination-demo-v1.md`.

Bộ 90 ca được gửi tới `POST http://localhost:8080/api/v1/ai/tips` bằng token
khách hàng demo. Kết quả ở `ai-live-evaluation-report.json`:

| Chỉ số | Kết quả API | Ngưỡng rubric |
| --- | ---: | ---: |
| Recall khẩn cấp | 20/20 = 100% | 100% |
| Accuracy ba mức | 60/60 = 100% | ≥90% |
| FAQ đúng nội dung và nguồn | 29/30 = 96,7% | ≥95% |
| Chưa phân loại sau hai lượt hỏi thêm | 0 | 0 |

Ca `vaccine-07` có nguồn đúng nhưng câu LLM không chứa cả hai cụm từ rubric
kiểm tra, nên được tính **sai**. Đây vẫn là bộ ca và nhãn mô phỏng do AI tạo;
`clinicalValidation=false`. Kết quả API đo một lần chạy và có thể thay đổi do
LLM, nhà cung cấp hoặc giới hạn API.

## Kiểm tra bổ sung

- Test Java đã kiểm tra 401 khi chưa đăng nhập, phủ định/viết tắt, hai lượt hỏi,
  khẩn cấp ngoài giờ, lời khuyên khám sau giờ đóng cửa, Redis lỗi và RAG không
  có nguồn. Web đã build thành công.
- UI đã có nhánh hết slot, gợi ý sáng hôm sau và cảnh báo khi nặng hơn; chưa
  kiểm tra thao tác này trên trình duyệt với backend chạy thật.
- API không token trả 401 trên Docker local. Chưa kiểm tra thao tác hết slot trên
  trình duyệt với backend chạy thật.

Hai cờ demo chỉ được bật trong container backend local; `.env` vẫn giữ mặc định
`false`. Database local có một tài khoản khách hàng đánh giá và dịch vụ
`Khám tổng quát` giá **mẫu** 250.000 đồng để kiểm tra FAQ; không xem đó là
bảng giá thật.
