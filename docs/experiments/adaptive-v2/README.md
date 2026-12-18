# PetCare · Bước 3.0

**Thực nghiệm ngoại tuyến trên dữ liệu mô phỏng.** Mở [index.html](index.html) bằng trình duyệt để xem bảng và chọn một trong mười biểu đồ. HTML tự chứa, dùng được khi không có mạng. In trang sẽ hiện tất cả hình. Đọc [báo cáo học thuật](evaluation_report.md) để xem phương pháp và giới hạn. Trong [charts/](charts/) có SVG và PNG 2.400 × 1.360 cho Word hoặc PowerPoint.

Bản ngày 18/12/2026 dùng mã nguồn ở `2d41145`, nhánh develop. Khi tái hiện cần cả mã nguồn dự án và các script đánh giá Bước 3.0 trong thư mục làm việc. ZIP chỉ chứa tài liệu, dữ liệu và hình. Hai tệp trong `data/` của ZIP là bản sao từ `scripts/data/` trong kho.

## Điều kiện chạy

- Chạy tại gốc dự án bằng PowerShell. Dùng Python 3.11.9 trong môi trường đã cài các thư viện của ai/recommendation cùng bộ kiểm thử hiện có. Phiên bản thực đo ghi trong mục 3 của [báo cáo](evaluation_report.md). Để các câu lệnh assert hoạt động, chạy Python ở chế độ thông thường.
- Tầng Java dùng JDK 21, Docker và thư viện kiểm thử đã có của Backend. Cần các ảnh Testcontainers, PostgreSQL pgvector/pgvector:pg16 và rabbitmq:3.13-alpine sẵn trên máy để chạy ngoại tuyến. Không cần khởi động hệ thống PetCare có sẵn. Trình đo tự tạo khóa tạm, FastAPI loopback, PostgreSQL và RabbitMQ thử nghiệm, bật V2 trong tiến trình đo. Không cung cấp thông tin kết nối cơ sở dữ liệu thật.
- SVG và HTML dùng Python chuẩn. PNG dùng Node, Playwright Core và Chromium đã có trên máy. Script tìm Playwright Core qua thư mục .links của ms-playwright trên Windows hoặc module ở đường dẫn Node. Có thể gán biến PLAYWRIGHT_CORE trỏ tới thư mục playwright-core cục bộ trước khi chạy.
- Giữ nguyên byte của giao thức, bộ đầu vào và bảng Java. Hai tệp .gitattributes chỉ quy định cách Git giữ xuống dòng trong thư mục kết quả và dữ liệu. Không lưu lại bằng Excel trước khi đối chiếu hash.

## Chạy từ gốc dự án

Các lệnh ghi lại bảng, hình, ZIP tại vị trí tương ứng. Thời gian thay đổi theo máy. Báo cáo Markdown ghi nhận lần chạy ngày 18/12/2026, là bản tĩnh. Để giữ nguyên bằng chứng lần đo này khi đo lại, chạy trên một bản sao của thư mục làm việc hoặc lưu lại ZIP trước.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12.1'
$py = (Resolve-Path '.venv\Scripts\python.exe').Path
& $py -B scripts/recommendation_data.py
& $py -B -m unittest discover -s scripts/tests -p 'test_evaluate_recommendation.py'
Push-Location ai/recommendation
& $py -B -m unittest discover -s tests
Pop-Location
& $py -B scripts/evaluate_recommendation.py
& $py -B scripts/evaluate_recommendation.py --check
& $py -B scripts/recommendation_benchmark.py --java
& $py -B scripts/recommendation_charts.py --png --zip
```

Nếu dùng vị trí JDK khác, thay đường dẫn JAVA_HOME. Chỉ tiếp tục khi lệnh trước thành công. Trình đo Java biên dịch `scripts/tests/WorkflowBenchmark.java` trong thư mục tạm dựa vào classpath từ kết quả Surefire tại `services/backend/target/surefire-reports/TEST-*.DirectRecommendationIntegrationTest.xml`. Nếu thiếu tệp hoặc lớp đã biên dịch không còn khớp mã nguồn trong kho hiện tại, tạo lại bằng lệnh sau **trước** bước benchmark. Máy đã có Maven Wrapper và bộ nhớ đệm dependency có thể chạy ngoại tuyến.

```powershell
Push-Location services/backend
.\mvnw.cmd -o -B -ntp '-Dapi.version=1.44' '-Duser.timezone=Asia/Ho_Chi_Minh' '-Dtest=DirectRecommendationIntegrationTest' test
Pop-Location
```

Để chỉ đối chiếu bộ kết quả đang có, chạy `scripts/recommendation_data.py` và `scripts/evaluate_recommendation.py --check` bằng Python như trên. Tham số `--check` chạy lại toàn bộ phần chất lượng trong tiến trình riêng và so SHA-256 với tệp đã lưu. Không cần Java hay trình duyệt cho bước đối chiếu. Có thể bỏ `--java` khi chỉ đo Python và HTTP, khi đó các bảng thời gian mới chỉ gồm hai tầng. Chạy `scripts/recommendation_charts.py` không có tham số để tạo riêng SVG và HTML. Khi đóng ZIP cần tạo đủ PNG của cùng lần đo.

## Tệp đầu vào và bằng chứng

| Đường dẫn | Nội dung |
|---|---|
| experiment_protocol.md, preregistration.json | Thiết kế tiền định cục bộ, seed và hash giao thức, dữ liệu, nhãn |
| scripts/data/recommendation_scenarios.json | Seed, 90 tình huống gồm ID tổng hợp, request, 10 phản hồi, mục tiêu, nhãn và năm catalog đo thời gian |
| scripts/data/ema_java_2_4.csv | 473 dòng tham chiếu nguyên bản từ services/backend/target/step-2.4/ema.csv của lần kiểm chứng Java Bước 2.4 |
| summary.json | Chỉ số chất lượng tổng hợp, số lượt, CVR và hash ba tệp Engine sau khi chuẩn hóa LF |
| reproducibility.json | SHA-256 của đầu vào, nhãn, thứ hạng và kết quả hai lần chạy, loại phần thời gian |
| scenarios.csv, candidates.csv | Yêu cầu tóm tắt và toàn bộ phương án hợp lệ cùng nhãn nghiệp vụ |
| raw_results.csv, constraint_violations.csv | 900 lượt chính và nhật ký lỗi của đánh giá chính cùng quét α. Lọc alpha = 0.10 để xét bộ chính |
| metrics_by_feedback.csv, metrics_by_profile.csv | So sánh ghép cặp theo mốc và từng nhóm, khoảng tin cậy ở bảng theo mốc |
| metrics_by_alpha.csv, alpha_raw.csv | 25 tổ hợp α và mốc, 1.800 dòng V2 ngoài α mặc định |
| weights.csv, adaptation_results.csv, adaptation_summary.csv | Trọng số revision 0–20, chuỗi Top 1 sau đổi và bảng tổng hợp |
| noise_raw.csv, noise_runs.csv, robustness_results.csv | Chuỗi lý do và kết quả từng trường hợp, trung bình mỗi lần lặp và độ phân tán giữa các lần |
| stress_raw.csv, stress_results.csv | Năm phép thử bổ sung và lý do loại khỏi mẫu số |
| edge_cases.csv | Kết quả ca biên và ví dụ Bước 2.7 |
| environment.json, performance_samples.csv, performance_results.csv | Máy đo, mẫu nano giây từng cặp và thống kê mili giây theo tầng |

## Quy ước đọc dữ liệu

- CSV mã hóa UTF-8, phân cách bằng dấu phẩy, dấu thập phân là dấu chấm. Cột danh sách dùng JSON. Dùng `scenarioId` và `plan` để nối với candidates.csv. Một phương án là chuỗi các UUID đã sắp tăng và nối bằng dấu cộng. Xem `names` để đọc tên dịch vụ. `targetRank` trống trong bộ chính nghĩa là trượt Top 3.
- HR, MRR, NDCG ở thang 0–1. Cột kết thúc bằng `_pct` ở thang 0–100. Cột `_pp` là điểm phần trăm. `better/equal/worse` so RR@3. `gained/lost` đếm đổi sai thành đúng và ngược lại. `changed_correct/changed_wrong` xét bất kỳ thay đổi ID hạng nhất nào, phân loại theo nhãn mới.
- P = LOW_PRICE, D = SHORT_DURATION, H = FAMILIAR_SERVICE. Trong weights.csv, afterSwitch âm là giai đoạn học lý do cũ. Trong adaptation_results.csv, hitPath là chuỗi 11 ký tự từ m = 0 đến m = 10, giữ số 0 đầu khi nhập bảng tính. Ô trống ở firstHit, sustainedFrom hoặc weightsCross nghĩa là chưa xảy ra trong cửa sổ đo.
- `noise_pct` là xác suất thay lý do tính theo phần trăm. Cột `worse` và `lost` ở bảng nhiễu là phép đếm bổ sung sau khi hoàn thành so sánh chính. So từng lượt với V1 của cùng tình huống. Một tình huống xuất hiện trong 10 lần lặp. Không diễn giải tổng số lượt là số người dùng.
- `performance_samples.csv` có cột pair đánh số 0–99, order là lượt chạy thứ 1 hoặc 2 trong cặp. Các phân vị dùng nội suy tuyến tính tại (n − 1)p. Độ lệch chuẩn mẫu chia cho n − 1.

## Mã thực nghiệm

`scripts/recommendation_data.py` sinh và kiểm chứng dữ liệu mà không nhập Engine. `scripts/evaluate_recommendation.py` tính EMA, gọi xếp hạng thực, kiểm ràng buộc và xuất kết quả. `scripts/tests/test_evaluate_recommendation.py` kiểm tra các phép tính và điều kiện độc lập. `scripts/recommendation_benchmark.py` cùng `scripts/tests/WorkflowBenchmark.java` đo riêng ba tầng. `scripts/recommendation_charts.py` đọc các bảng để tạo hình, HTML và ZIP theo danh sách tệp cho phép.
