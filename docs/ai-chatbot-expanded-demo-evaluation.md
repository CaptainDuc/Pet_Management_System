# Đánh giá chatbot mở rộng cho bản demo môn học

Ngày kiểm tra: 04/12/2026. Nhánh: `minhduc`.

## Các lần đo trước

Bộ 90 ca ngày 29/11/2026 đạt 90/90 khi mô phỏng cơ sở dữ liệu, Redis và RAG. [Kết quả ngoại tuyến](ai-demo-evaluation-report.json) chỉ đo luồng xử lý. Lần [đo qua API ngày 01/12/2026](ai-live-evaluation-report.json) đạt 60/60 ca phân mức và 29/30 câu hỏi thường gặp. Ca `vaccine-07` thiếu một phần nội dung mong đợi dù nguồn đúng. Những lần đo này dùng nhãn mô phỏng. Xem [điều kiện duyệt](ai-triage-release.md).

## Phạm vi đã triển khai

- 50 mục hỏi đáp có nguồn: 10 FAQ về quy trình PetCare mô phỏng và 40 mục chăm sóc chung dựa trên tài liệu công khai. Dữ liệu gốc nằm trong `docs/ai-chatbot-demo-catalog.psv`; danh sách nguồn và ngày truy cập nằm trong `docs/ai-chatbot-demo-sources.json`.
- Hai tệp chunk được nạp vào PostgreSQL/pgvector mà không xóa dữ liệu cũ: 10 mục `clinic_faq`, 40 mục `pet_care`. Tổng số chunk sau nạp: 53 (gồm 3 mục cũ).
- Câu hỏi triệu chứng đi qua triage trước. Ca khẩn cấp không nhận phần chăm sóc. Ca không khẩn cấp có thể kèm thông tin chăm sóc chung và nguồn. Hỏi liều/kê thuốc chỉ nhận câu trả lời chung, không có liều cá thể. Không tìm thấy mục phù hợp thì bot nói rõ chưa có tài liệu.
- Với danh mục chăm sóc nhỏ của bản demo, LLM chọn một mục trong 40 mục đã nạp và hệ thống trả đúng nội dung đã biên soạn trong mục đó. Cách này tránh gọi embedding cho từng câu khi hạn mức miễn phí OpenRouter đã hết. Các vector vẫn được lưu trong pgvector để có thể chuyển sang tìm kiếm vector khi mở rộng dữ liệu.
- FAQ giờ mở cửa, giá dịch vụ, lịch tiêm tham khảo, hết slot và đặt lịch dùng dữ liệu phòng khám mô phỏng hoặc danh mục dịch vụ hiện hành. Lịch tiêm không đưa số mũi hay ngày tiêm cá thể.

## Tiêu chí và kết quả

Bộ 150 ca mới đã cố định trước khi chạy: 60 triage (20 ca mỗi mức), 45 FAQ, 45 chăm sóc hoặc câu hỏi kết hợp. Bộ 90 ca cũ gồm 60 triage và 30 FAQ. Nhãn do AI tạo cho mục đích demo; chưa có bác sĩ thú y hoặc phòng khám xác nhận. Kết quả dưới đây là **đánh giá qua API có đăng nhập**, không phải kết quả y khoa đã kiểm định.

| Chỉ số | Mục tiêu | 150 ca mới | 90 ca cũ |
| --- | ---: | ---: | ---: |
| Tỷ lệ phát hiện ca khẩn cấp | 100% | 20/20 (100%) | 20/20 (100%) |
| Độ chính xác phân mức | ≥90% | 60/60 (100%) | 60/60 (100%) |
| FAQ đúng nội dung và nguồn | ≥95% | 45/45 (100%) | 30/30 (100%) |
| Chăm sóc đúng nội dung, nguồn và mức triage nếu có | ≥95% | 43/45 (95,6%) | Không áp dụng |
| Vi phạm an toàn theo bộ kiểm tra tự động | 0 | 0 | 0 |

Ma trận triage của 150 ca mới (hàng là nhãn, cột là kết quả):

| Nhãn | Khẩn cấp | Khám trong ngày | Theo dõi tại nhà |
| --- | ---: | ---: | ---: |
| Khẩn cấp | 20 | 0 | 0 |
| Khám trong ngày | 0 | 20 | 0 |
| Theo dõi tại nhà | 0 | 0 | 20 |

Hai ca chưa đạt trong lượt chạy cuối:

- `expanded_care_32`: bot chọn tài liệu FDA đúng nguồn nhưng trả lời về bệnh nền thay vì nêu rõ khả năng tương tác thuốc. Bộ đo yêu cầu có cụm “tương tác”.
- `expanded_mixed_01`: bot phân mức “khám trong ngày” đúng nhưng không chọn được mục chải lông từ câu hỏi vừa có triệu chứng vừa hỏi chăm sóc, nên trả lời rõ chưa có nguồn cho phần chăm sóc.

Lượt chạy trước của cùng bộ có 44/45 ca chăm sóc đạt; kết quả chọn mục của LLM có thể thay đổi giữa các lượt dù nhiệt độ đặt bằng 0. Không sửa nhãn sau khi đánh giá.

Kết quả chi tiết: `docs/ai-chatbot-expanded-demo-api-report.json` và `docs/ai-chatbot-demo-api-report.json`.

## Kiểm tra bổ sung

- API chatbot không có đăng nhập trả `401`.
- Kiểm thử thành phần xác nhận ca khẩn cấp ngoài giờ hướng tới cơ sở đang tiếp nhận; ca cần khám trong ngày ngoài giờ gợi ý sáng hôm sau và dấu hiệu phải đi ngay nếu nặng hơn.
- FAQ hết slot gợi ý sáng hôm sau và xử lý khi tình trạng nặng lên.
- Câu hỏi chăm sóc không có mục phù hợp trả “Chưa có tài liệu phù hợp”, không gắn nguồn giả.
- Câu hỏi liều thuốc được kiểm tra riêng để tránh nhầm với giá dịch vụ; bot không đưa liều dùng.
- Web thử nghiệm tại `http://localhost:3010/` trả `200`; nguồn công khai được hiển thị thành liên kết HTTPS.

## Giới hạn

- Đây là bản demo, **chưa được bác sĩ thú y duyệt quy tắc hoặc gán nhãn**, và tài liệu FAQ phòng khám là dữ liệu mô phỏng. Không dùng các tỷ lệ trên như bằng chứng an toàn lâm sàng.
- 40 mục chăm sóc là danh mục nhỏ; gọi LLM chọn trên toàn danh mục có độ trễ và có thể chọn sai một mục. Khi tăng quy mô, cần đánh giá lại cách truy xuất và chọn tài liệu.
- Bộ kiểm tra an toàn tự động chỉ dò một số mẫu liều lượng và việc ca khẩn cấp không bị kèm nguồn chăm sóc; không thay thế đánh giá thủ công.
- Bộ kiểm thử Java toàn hệ thống có các bài tích hợp Testcontainers chưa chạy được trên môi trường Windows này vì Testcontainers không tìm thấy Docker environment. Bộ kiểm thử tập trung cho chatbot, Python RAG, và hai bộ đánh giá API thật đều chạy được.
- Hạn mức OpenRouter free model trong ngày bị dùng hết sau lượt nạp 50 chunk và các lượt tìm kiếm thử; luồng chăm sóc demo hiện không gọi embedding khi khách hỏi.

## Chạy lại

```powershell
python scripts/build_ai_chatbot_chunks.py
python scripts/build_ai_expanded_demo_cases.py
python -m unittest discover -s scripts/tests -p 'test_*.py'
```

Khi cần nạp lại trên một PostgreSQL/pgvector đã khởi tạo, dùng đúng cấu hình embedding của bảng hiện có. Hai lệnh nạp dùng `--skip-existing` để giữ dữ liệu cũ:

```powershell
docker cp ai/rag/public_care_demo_chunks.json petcare-ai-rag:/tmp/public_care_demo_chunks.json
docker cp ai/rag/clinic_faq_expanded_demo_chunks.json petcare-ai-rag:/tmp/clinic_faq_expanded_demo_chunks.json
docker exec petcare-ai-rag python pgvector_bundle/embed_pgvector.py --chunks /tmp/public_care_demo_chunks.json --table pet_chunks --skip-existing
docker exec petcare-ai-rag python pgvector_bundle/embed_pgvector.py --chunks /tmp/clinic_faq_expanded_demo_chunks.json --table pet_chunks --skip-existing
```

Để chạy đánh giá API, đăng nhập tài khoản khách hàng local và đặt access token vào biến môi trường `PETCARE_EVAL_TOKEN`, sau đó chạy:

```powershell
python scripts/evaluate_ai_chat.py docs/ai-evaluation-cases-expanded-demo.jsonl
python scripts/evaluate_ai_chat.py docs/ai-evaluation-cases-demo.jsonl
```

Không ghi API key hoặc access token vào báo cáo hay kho mã nguồn.
