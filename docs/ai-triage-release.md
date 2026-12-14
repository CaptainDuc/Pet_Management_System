# Trợ lý PetCare và điều kiện phát hành phần tư vấn

## RAG trong luồng chăm sóc thường ngày

Tệp `ai/rag/routine_care.json` bổ sung bảy câu hỏi kèm nguồn từ [Cats Protection](https://www.cats.org.uk/help-and-advice/cat-behaviour/scratching) về trụ cào và [Blue Cross](https://www.bluecross.org.uk/advice/dog/how-to-play-with-your-dog) về trò chơi cho chó. Dịch vụ đọc tệp khi khởi động và ghép với danh mục PostgreSQL khi truy vấn. Không cần lập lại chỉ mục. Với cách diễn đạt tương đương đã định nghĩa, `provider=catalog_alias` dùng lại đáp án và nguồn của mục gốc. Các trường `model`, `score` và `confidence` để trống.

Backend gọi dịch vụ `ai/rag` cho các câu hỏi thường ngày về bảo quản thức ăn, giữ bao bì gốc, bát/khay và chải lông hoặc vệ sinh cơ bản. Bộ định tuyến chỉ mở nhóm câu hỏi thường ngày không có từ ngữ về bệnh, thuốc, triệu chứng hoặc vết thương; không yêu cầu bật `AI_CLINICAL_REVIEW_READY`. Nội dung vẫn phải có nguồn HTTPS và qua kiểm tra câu trả lời của backend. Các câu hỏi dinh dưỡng/điều trị rộng hơn, nhánh triệu chứng và theo dõi tại nhà tiếp tục chịu các cờ/quy tắc lâm sàng bên dưới.

Luồng gọi: web/mobile → `/api/v1/ai/booking-chat` hoặc `/api/v1/ai/tips` → `AiChatOrchestrator` → `AiService` → `ai-rag:8002/query` → nội dung và nguồn. Docker healthcheck xác nhận tiến trình RAG phản hồi; `/health` báo riêng trạng thái cấu hình, database và chỉ mục. Khi chưa có khóa/dữ liệu, RAG báo `degraded`; các luồng đặt lịch vẫn có thể chạy. Việc thêm kết nối này không huấn luyện lại mô hình.

Với nhóm `pet_care`, RAG lọc theo loài và nguồn HTTPS rồi đối chiếu câu hỏi sau khi chuẩn hóa dấu, chữ hoa và dấu câu. Khi khớp duy nhất, dịch vụ lấy câu trả lời và nguồn gốc từ danh mục ngay cả khi thiếu khóa mô hình. `provider=catalog_exact` và `score=1` biểu thị khớp văn bản. Con số này không đánh giá độ chính xác y khoa.

Nếu cần so sánh ngữ nghĩa, Groq nhận câu hỏi của khách cùng mã, loài và câu hỏi mẫu của các mục phù hợp. RAG chỉ nhận mã có trong danh sách rồi đọc nguyên câu trả lời đã lưu. Với `provider=groq_catalog_rerank`, `score` và `confidence` là `null`. Nếu không tìm được căn cứ, kết quả không có nguồn. Đối với truy vấn vector, chỉ những đoạn thực sự đưa vào ngữ cảnh mới được liệt kê trong nguồn.

## Khởi tạo kho tài liệu

1. Điền `GEMINI_API_KEY` và `GROQ_API_KEY` trong `.env` cục bộ. Cấu hình mặc định dùng
   `EMBED_PROVIDER=gemini`, `EMBED_MODEL=gemini-embedding-001` và `EMBED_DIM=768`. Không gửi key
   qua chat, không commit `.env`.
2. Với volume PostgreSQL đã tồn tại, `init.sql` không tự chạy lại. Các lệnh dưới
   dùng tài khoản PostgreSQL mặc định; thay `petcare` nếu máy bạn dùng tên khác.

```powershell
Get-Content -Raw infrastructure/postgres/init.sql | docker exec -i petcare-backend-postgres psql -U petcare -d petcare -v ON_ERROR_STOP=1
Get-Content -Raw ai/rag/pgvector_bundle/pgvector_schema.sql | docker exec -i petcare-backend-postgres psql -U petcare -d pet_rag -v dim=768 -v ON_ERROR_STOP=1
docker compose up -d --build --force-recreate ai-rag
```

3. Nạp tài liệu bằng cấu hình embedding cùng mô hình và số chiều của dịch vụ RAG.
   Bước này gọi nhà cung cấp embedding, dùng hạn mức API; chỉ chạy sau khi đã cấu
   hình key và thống nhất nguồn dữ liệu. Hoặc chuyển bản sao database `pet_rag`
   đã ingest từ môi trường khác, kèm cấu hình model tương ứng.

```powershell
docker cp ai/rag/processed_pet_chunks.json petcare-ai-rag:/tmp/processed_pet_chunks.json
docker compose exec -T ai-rag python pgvector_bundle/embed_pgvector.py --chunks /tmp/processed_pet_chunks.json --skip-existing
docker compose exec -T ai-rag python pgvector_bundle/embed_pgvector.py --chunks public_care_demo_chunks.json --skip-existing
```

Kiểm tra nội bộ bằng `docker compose exec -T ai-rag python -c "import urllib.request; print(urllib.request.urlopen('http://localhost:8002/health').read().decode())"`: `database=ok`, `docs>0`, hai giá trị
`configured` đều `true`, `embeddingMatchesIndex=true`, `status=ok`. Đây là kiểm tra cấu hình/dữ liệu; vẫn cần
hỏi thử một câu để kiểm chứng nhà cung cấp AI hoạt động. Container đang chạy
không có nghĩa là mô hình AI đã sẵn sàng.

## Chế độ mô phỏng cho môn học

Nhóm chưa có bác sĩ thú y hoặc đại diện phòng khám xác nhận. Xem
`clinic-vaccination-demo-v1.md` và
`ai-evaluation-cases-demo.jsonl` là **tài liệu mô phỏng do AI hỗ trợ tạo**;
không gọi chúng là phê duyệt lâm sàng. Thông báo giới hạn trong API nói rõ đây là demo.
Trên môi trường demo cô lập, có thể đặt `AI_HOME_MONITORING_APPROVED=true` và
`AI_CLINICAL_REVIEW_READY=true` để trình bày đủ ba mức và FAQ qua RAG. Không
dùng hai cờ này để phục vụ khách thật khi chưa có người chuyên môn duyệt.

Đoạn hỏi đáp mẫu đã chuẩn bị tại `ai/rag/clinic_faq_demo_chunks.json`. Để nạp
vào pgvector, cần Docker/PostgreSQL chạy và `GEMINI_API_KEY` hợp lệ với
cùng model embedding mà dịch vụ RAG dùng. Sau khi khởi tạo database/schema
theo phần khởi tạo kho tài liệu ở trên, chạy từ gốc repo; container dùng đúng cấu
hình embedding của dịch vụ RAG:

```powershell
docker compose up -d --build ai-rag
docker cp ai/rag/clinic_faq_demo_chunks.json petcare-ai-rag:/tmp/clinic_faq_demo_chunks.json
docker compose exec -T ai-rag python pgvector_bundle/embed_pgvector.py --chunks /tmp/clinic_faq_demo_chunks.json --table pet_chunks --skip-existing
```

Không dùng `--recreate`. Kiểm tra DB có `chunk_id=clinic_faq_demo_v1_vaccination`
và category `clinic_faq`, rồi gọi `/query` bằng câu hỏi tiêm phòng, xác nhận
`sources[].sourceFile` là `clinic-vaccination-demo-v1.md`.

Đánh giá offline theo rubric demo (chạy từ gốc repo):

```powershell
cd services/backend
./mvnw.cmd '-Dtest=AiDemoCorpusTest' test
cd ../..
python scripts/evaluate_ai_chat.py docs/ai-evaluation-cases-demo.jsonl --results services/backend/target/ai-demo-evaluation-results.json
```

Đánh giá này dùng mock cho DB, Redis và câu trả lời RAG; nó kiểm tra luồng Java,
không đo chất lượng mô hình hay kết nối API. Khi có Docker, hai API key và token
khách hàng demo, chạy lại chính bộ ca qua API bằng lệnh ở cuối tài liệu. Kết quả
API phải được báo cáo riêng, không lấy kết quả offline thay thế.

### Kiểm thử API chat với RAG thật

Khi PostgreSQL đã nạp danh mục demo và container RAG đang chạy, lệnh sau đối chiếu 40 câu hỏi gốc và 40 câu không dấu với nội dung, mã tài liệu và đường dẫn trong tệp mẫu. Bài kiểm thử vô hiệu hóa truy vấn ra ngoài trong lúc đối chiếu.

```powershell
docker compose exec -T -e PETCARE_TEST_RAG_CATALOG=1 ai-rag python -m unittest discover -s tests -p test_query.py -v
```

Sau khi nạp `public_care_demo_chunks.json` theo phần khởi tạo kho tài liệu ở trên, chạy từ gốc repo:

```powershell
docker compose run --rm -d --no-deps --name petcare-rag-local-smoke -p '127.0.0.1::8002' ai-rag
if ($LASTEXITCODE -ne 0) { throw 'Không thể mở RAG cho kiểm thử' }
try {
    $env:PETCARE_TEST_RAG_URL = 'http://' + (docker port petcare-rag-local-smoke 8002/tcp).Trim()
    Push-Location services/backend
    try { ./mvnw.cmd '-Dtest=LiveCareRagTest' test } finally { Pop-Location }
} finally {
    Remove-Item Env:PETCARE_TEST_RAG_URL
    docker stop petcare-rag-local-smoke
}
```

Test đăng nhập bằng khách thử trong PostgreSQL của Testcontainers, hỏi có nên giữ túi thức ăn
và kiểm tra câu trả lời cùng đường dẫn FDA qua `POST /api/v1/ai/tips`, với cả hai cờ lâm sàng ở `false`. Câu hỏi trùng với danh mục nên bài kiểm thử này không cần gọi Groq. Truy vấn vector trên kho gốc dùng Gemini để tìm đoạn liên quan.

## Trạng thái duyệt nội dung

Quy tắc lâm sàng và lịch tiêm trong tính năng này **chưa được bác sĩ PetCare duyệt**.
`AI_HOME_MONITORING_APPROVED=false` và `AI_CLINICAL_REVIEW_READY=false` là mặc định.
Giữ hai cờ này ở `false` cho đến khi bác sĩ ký duyệt bộ quy tắc, tài liệu nguồn và
bộ đánh giá. Khi đó mới bật cờ trong môi trường triển khai. Với mặc định hiện tại,
triệu chứng chưa rõ được khuyên khám trong ngày; bot không đưa lời khuyên theo dõi
tại nhà và không bổ sung giải thích RAG vào kết luận triệu chứng chưa duyệt. Nhóm chăm sóc thường ngày ở đầu tài liệu hoạt động riêng với các cờ này.

Người duyệt lâm sàng: **chưa xác nhận**. Ngày duyệt: **chưa xác nhận**.
Người duyệt thông tin phòng khám: **chưa xác nhận**. Ngày duyệt: **chưa xác nhận**.

## Nội dung cần bác sĩ kiểm tra

- Dấu hiệu cần đi khám ngay trong `TriageClassifier`: khó thở/không thở,
  co giật, bất tỉnh/ngất, nghi ngộ độc, ra máu, tai nạn.
- Quy tắc phủ định và cách viết tắt `ko/k/không`, câu không chắc chắn;
  ca mơ hồ được xếp theo mức thận trọng hơn.
- Điều kiện dự kiến cho mức theo dõi tại nhà: chỉ ngứa nhẹ hoặc ho nhẹ mới
  bắt đầu hay kéo dài tối đa sáu giờ, đủ loài/tuổi/thời gian và không có
  dấu hiệu khác. Bác sĩ có thể sửa hoặc loại bỏ toàn bộ quy tắc này.
- Câu trả lời khẩn cấp trong và ngoài giờ 08:00–11:30 và 13:00–16:30, số 0898 520 760,
  tuyến cơ sở đang tiếp nhận và cảnh báo không chờ lịch hẹn.
- Tài liệu lịch tiêm tham khảo theo loài. Không đưa lịch cá thể khi chưa có
  đánh giá trực tiếp của bác sĩ.

## Nạp tài liệu FAQ đã duyệt vào RAG

Giá dịch vụ lấy từ bảng `services`, giờ mở cửa 08:00–11:30 và 13:00–16:30 đã được xác nhận
trong yêu cầu tính năng. Lịch tiêm hiện trả lời rằng chưa có tài liệu duyệt.
Sau khi bác sĩ duyệt, tạo JSON chunk theo cùng cấu trúc với
`ai/rag/processed_pet_chunks.json`, đặt `metadata.category` là `clinic_faq`,
`metadata.source_file` là tên tài liệu có phiên bản, và dùng ID ổn định.
Chạy `embed_pgvector.py` với cấu hình embedding **giống** dịch vụ RAG đang chạy;
không dùng `--recreate` với bảng `pet_chunks` đang phục vụ. Kiểm tra `/health`
trong container: DB kết nối, model/số chiều khớp và số tài liệu tăng.
RAG chỉ trả lời lịch tiêm từ category `clinic_faq` khi cờ duyệt được bật.

## Bộ đánh giá và cổng phát hành

API khách hàng là `POST /api/v1/ai/tips` với bearer token. Body gồm
`question` (tối đa 2000 ký tự), `conversationId` (UUID trả từ lượt hỏi thêm
trước đó, nếu có) và `petId` (UUID thú cưng của chính khách hàng, nếu chọn).
Response giữ `answer`/`bookingForm` cũ và thêm `mode`, `urgency`,
`followUpQuestions`, `sources`, `disclaimer`, `conversationId`. Khi kết quả
`urgency` vẫn `null`, client gửi lại `conversationId`; sau kết luận thì mở
cuộc hội thoại mới. Khách chưa đăng nhập nhận 401.

Để phát hành cho khách thật, chuẩn bị JSONL tối thiểu **90 ca**: 60 triage
(20 ca mỗi mức) do bác sĩ thú y gán nhãn, 30 FAQ do người phụ trách phòng khám
gán đáp án và nguồn. Bác sĩ
kiểm tra lại toàn bộ ca khẩn cấp. Chốt bộ ca trước khi đo; dùng tập ví dụ
khác để điều chỉnh quy tắc. Mỗi dòng triage chứa `id`, `kind: "triage"`,
`messages` (một hoặc nhiều lượt), `expectedUrgency`. Mỗi dòng FAQ chứa
`id`, `kind: "faq"`, `messages`, `answerContains` và `expectedSources`.
Không đưa tên/số điện thoại thật của khách vào bộ ca.

Tệp `docs/ai-evaluation-cases.jsonl` phải do nhóm duyệt cung cấp trước khi chạy. Với dữ liệu mô phỏng có sẵn, xem [hai bộ ca đánh giá](ai-chatbot-expanded-demo-evaluation.md). Chạy với mã truy cập của khách hàng kiểm thử.

```powershell
$env:PETCARE_EVAL_TOKEN = '<access-token>'
python scripts/evaluate_ai_chat.py docs/ai-evaluation-cases.jsonl --base-url http://localhost:8000/api/v1
```

Chỉ phát hành khi recall khẩn cấp **100%**, accuracy ba mức **>=90%**,
FAQ đúng nội dung **và** nguồn **>=95%**, confusion matrix 3×3 không có ca
chưa phân loại sau hai lượt hỏi thêm. Kiểm tra riêng: không token nhận 401,
RAG không truy cập được từ cổng host, phủ định/viết tắt, ngoài giờ, hết slot,
RAG/LLM lỗi. Lưu bản báo cáo và chữ ký duyệt cùng phiên bản quy tắc/tài liệu.
