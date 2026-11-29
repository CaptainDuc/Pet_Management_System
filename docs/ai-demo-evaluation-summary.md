# Kết quả đánh giá chatbot cho demo môn học

Ngày thực hiện: 29/11/2026. Nhánh: `minhduc`.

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

## Kiểm tra bổ sung

- Test Java đã kiểm tra 401 khi chưa đăng nhập, phủ định/viết tắt, hai lượt hỏi,
  khẩn cấp ngoài giờ, lời khuyên khám sau giờ đóng cửa, Redis lỗi và RAG không
  có nguồn. Web đã build thành công.
- UI đã có nhánh hết slot, gợi ý sáng hôm sau và cảnh báo khi nặng hơn; chưa
  kiểm tra thao tác này trên trình duyệt với backend chạy thật.
- **Chưa nạp** `clinic_faq_demo_chunks.json` vào pgvector; **chưa chạy** 90 ca
  qua API thật hoặc xác minh LLM, vì máy chưa chạy Docker daemon và chưa có
  `OPENROUTER_API_KEY`, `GROQ_API_KEY`, `PETCARE_EVAL_TOKEN`.

Sau khi các điều kiện trên sẵn sàng, làm theo `ai-triage-release.md` để nạp
chunk và chạy lại evaluator qua API. Lưu kết quả API thành báo cáo riêng.
