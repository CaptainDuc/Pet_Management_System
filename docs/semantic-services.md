# Tìm dịch vụ theo nhu cầu

Trong **Dịch vụ & bảng giá**, nhập “Lông bé bị vón cục, chải không được” vào ô **Thử tìm dịch vụ theo nhu cầu**. Nút **Tìm bằng AI** gửi một truy vấn và hiển thị tối đa năm dịch vụ. Ô **Tìm dịch vụ** bên dưới vẫn lọc theo chữ. Chỉ tài khoản có quyền `service:write` mới xem được trạng thái chỉ mục và chạy truy vấn thử.

## Dữ liệu và đồng bộ

- Khi tạo, sửa hoặc ngừng cung cấp, backend ghi sự kiện vào `outbox_events` trong cùng giao dịch với dịch vụ. RabbitMQ chuyển sự kiện từ exchange `petcare.catalog` sang queue `petcare.catalog.index`.
- Backend đọc lại danh mục đủ điều kiện, gửi toàn bộ danh mục đó đến RAG qua `POST /internal/services/sync`. Không áp dụng bản sao nội dung từ sự kiện cũ. Mỗi lần khởi động và định kỳ 60 giây, backend đối chiếu lại để bù sự kiện bị mất hoặc lỗi nhà cung cấp. Mỗi database nghiệp vụ cần một chỉ mục RAG riêng.
- Tên, mô tả và tên các dịch vụ thành phần tạo thành văn bản tìm kiếm. Nên mô tả nhu cầu và lợi ích cụ thể. Khi văn bản hoặc cấu hình model thay đổi, RAG tạo lại vector. Giá và thời lượng được đọc từ danh mục hiện hành.
- Bảng `pet_rag.public.service_embeddings` lưu ID, SHA-256 nội dung, model, vector và thời điểm cập nhật. Truy vấn dùng khoảng cách cosine của pgvector. Backend kiểm tra lại ID, trạng thái và SHA-256 trước khi sử dụng. Dịch vụ ngừng cung cấp, yêu cầu bác sĩ hoặc thuộc nhóm khám chữa bị loại.
- Khi nhà cung cấp embedding gặp lỗi, thao tác lưu danh mục vẫn thành công. Mục đang chờ sẽ được thử lại. Trạng thái đã đồng bộ cho biết nội dung đã có vector khớp, không bảo đảm API embedding nhận được truy vấn tại mọi thời điểm.

## Luồng chatbot

Ưu tiên dịch vụ khách đã chỉ định và các ràng buộc hiện hành. Với nhu cầu chưa có tên dịch vụ, chatbot có thể dùng kết quả ngữ nghĩa làm căn cứ tư vấn hoặc chuyển một nhu cầu đủ rõ vào bộ đề xuất. Combo được chuyển thành ID các bước thành phần. Agent có công cụ `search_services_semantic` khi cần tra cứu thêm. Kết quả tìm kiếm không xác nhận lịch. Nhánh chăm sóc thường ngày và chuyển hướng thú y giữ nguyên.

Ngưỡng lọc mặc định là 0,60, cấu hình bằng thuộc tính Spring `app.ai.service-min-score`. Điểm cosine không phải xác suất. Khi đổi model nên đánh giá lại bằng câu hỏi thực tế. Công cụ tự động gửi văn bản dịch vụ và câu tìm kiếm tới nhà cung cấp embedding được cấu hình trong RAG. Không đưa dữ liệu riêng tư vào mô tả dịch vụ.

## Chạy và kiểm tra

Cấu hình `EMBED_PROVIDER`, `EMBED_MODEL`, `EMBED_DIM` và khóa nhà cung cấp tương ứng. Dùng cùng một `INTERNAL_API_KEY` riêng cho backend và các dịch vụ AI. Với Docker Compose, chạy từ thư mục gốc.

```powershell
docker compose up -d --build backend ai-rag ai-agent ai-recommendation api-gateway web
docker compose exec -e TEST_PGVECTOR=1 ai-rag python -m unittest discover -s tests
docker compose exec ai-agent python -m unittest discover -s tests
Set-Location services/backend
./mvnw.cmd "-Dtest=ServiceSearchTest,ServiceIndexTest" test
```

Bài kiểm thử Python dùng bảng tạm trong phiên PostgreSQL. Bài Java dùng Testcontainers cho PostgreSQL và RabbitMQ, giả lập phản hồi RAG, Agent và Recommendation để kiểm tra dữ liệu trao đổi mà không cần khóa bên ngoài.
