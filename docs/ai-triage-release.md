# Phát hành chatbot triage PetCare

## Trạng thái duyệt nội dung

Quy tắc lâm sàng và lịch tiêm trong tính năng này **chưa được bác sĩ PetCare duyệt**.
`AI_HOME_MONITORING_APPROVED=false` và `AI_CLINICAL_REVIEW_READY=false` là mặc định.
Giữ hai cờ này ở `false` cho đến khi bác sĩ ký duyệt bộ quy tắc, tài liệu nguồn và
bộ đánh giá. Khi đó mới bật cờ trong môi trường triển khai. Với mặc định hiện tại,
triệu chứng chưa rõ được khuyên khám trong ngày; bot không đưa lời khuyên theo dõi
tại nhà và không hiển thị giải thích từ kho RAG chưa duyệt.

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
- Câu trả lời khẩn cấp trong và ngoài giờ 08:00–20:00, số 0898 520 760,
  tuyến cơ sở đang tiếp nhận và cảnh báo không chờ lịch hẹn.
- Tài liệu lịch tiêm tham khảo theo loài. Không đưa lịch cá thể khi chưa có
  đánh giá trực tiếp của bác sĩ.

## Nạp tài liệu FAQ đã duyệt vào RAG

Giá dịch vụ lấy từ bảng `services`, giờ mở cửa 08:00–20:00 đã được xác nhận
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

Chuẩn bị JSONL tối thiểu **90 ca**: 60 triage (20 ca mỗi mức) do bác sĩ thú y
gán nhãn, 30 FAQ do người phụ trách phòng khám gán đáp án và nguồn. Bác sĩ
kiểm tra lại toàn bộ ca khẩn cấp. Chốt bộ ca trước khi đo; dùng tập ví dụ
khác để điều chỉnh quy tắc. Mỗi dòng triage chứa `id`, `kind: "triage"`,
`messages` (một hoặc nhiều lượt), `expectedUrgency`. Mỗi dòng FAQ chứa
`id`, `kind: "faq"`, `messages`, `answerContains` và `expectedSources`.
Không đưa tên/số điện thoại thật của khách vào bộ ca.

Chạy với token khách hàng kiểm thử:

```powershell
$env:PETCARE_EVAL_TOKEN = '<access-token>'
python scripts/evaluate_ai_chat.py docs/ai-evaluation-cases.jsonl --base-url http://localhost:8000/api/v1
```

Chỉ phát hành khi recall khẩn cấp **100%**, accuracy ba mức **>=90%**,
FAQ đúng nội dung **và** nguồn **>=95%**, confusion matrix 3×3 không có ca
chưa phân loại sau hai lượt hỏi thêm. Kiểm tra riêng: không token nhận 401,
RAG không truy cập được từ cổng host, phủ định/viết tắt, ngoài giờ, hết slot,
RAG/LLM lỗi. Lưu bản báo cáo và chữ ký duyệt cùng phiên bản quy tắc/tài liệu.
