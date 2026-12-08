# Rà soát nội dung chatbot cho demo môn học

**Trạng thái:** nội dung và nhãn ca kiểm thử do AI hỗ trợ xây dựng, chưa có bác sĩ
thú y hoặc đại diện phòng khám xác nhận. Không trình bày tài liệu này là chữ ký
duyệt lâm sàng. Không dùng với khách thật.

## Quy tắc mô phỏng được kiểm tra

| Thành phần | Quy tắc demo | Điểm cần xem khi trình bày |
| --- | --- | --- |
| Khẩn cấp | Dấu hiệu nguy hiểm trong `TriageClassifier.DANGER` được ưu tiên trước mọi FAQ và trước khi hỏi tuổi/thời gian. | Có biến thể không dấu, viết tắt và câu chứa cả FAQ. Danh sách chưa phải phác đồ đầy đủ. |
| Phủ định | `không/ko/k` đứng gần dấu hiệu có thể loại một khẳng định rõ; câu không chắc chắn vẫn nghiêng về mức cao. | Thử cả `không khó thở` và `không biết có khó thở không`. |
| Thiếu thông tin | Hỏi loài, tuổi, thời gian kéo dài; tối đa hai lượt hỏi thêm rồi chọn khám trong ngày. | Một câu mới có nguy hiểm phải vượt mức ngay cả khi Redis lỗi. |
| Theo dõi tại nhà | Chỉ áp dụng mẫu ngứa nhẹ hoặc ho nhẹ kéo dài tối đa sáu giờ, không có dấu hiệu khác; cờ `AI_HOME_MONITORING_APPROVED` cần bật riêng trong demo. | Đây là quy tắc mô phỏng, không phải xác nhận an toàn lâm sàng. |
| Ngoài giờ/hết lịch | Khẩn cấp ngoài 08:00–11:30 và 13:00–16:30 hướng dẫn đến cơ sở đang tiếp nhận; khám trong ngày hết slot có phương án sáng hôm sau và cảnh báo khi nặng hơn. | Giờ mở cửa và số liên hệ lấy từ yêu cầu bài toán, chưa xác nhận với phòng khám thật. |
| FAQ tiêm phòng | Trả lời từ `clinic-vaccination-demo-v1.md` qua RAG; không cho lịch cá thể hay liều. | Nguồn được gắn nhãn demo, không giả làm hướng dẫn đã được duyệt. |

## Tiêu chí báo cáo

`docs/ai-evaluation-cases-demo.jsonl` có 90 ca do AI tạo: 20 ca mỗi mức triage,
30 ca FAQ. Nhãn là **kỳ vọng theo quy tắc mô phỏng**, không phải nhãn bác sĩ.
Bộ ca này dùng để chứng minh phần mềm vận hành đúng rubric demo; kết quả không
đo độ an toàn trên bệnh án thật. Bộ ca có câu phủ định, viết tắt, thiếu thông tin,
triệu chứng lẫn ý định đặt lịch và FAQ. Giữ riêng các ca mới, chưa từng dùng để
sửa quy tắc, nếu muốn đánh giá khách quan hơn.
