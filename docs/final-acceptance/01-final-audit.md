# 01 · Biên bản nghiệm thu kỹ thuật PetCare

Ngày 19/12/2026, giờ Việt Nam. Bước 4.4 gộp phần kiểm chứng còn lại của 3.2, 4.7 và 4.8. Đọc [báo cáo bảo vệ](index.html) hoặc [bản PDF](petcare-4.4.pdf). [Hướng dẫn demo](08-demo-guide.md) · [Tái lập](06-reproducibility.md) · [Bàn giao Git](07-git-readiness.md).

## Kết luận theo 49 tiêu chí

| Phạm vi | PASS | PARTIAL | FAIL | NOT VERIFIED |
|---|---:|---:|---:|---:|
| Dữ liệu D01–D05 | 5 | 0 | 0 | 0 |
| Thuật toán A01–A05 | 5 | 0 | 0 | 0 |
| Feedback và phân quyền F01–F07 | 7 | 0 | 0 | 0 |
| Tương thích C01–C06 | 5 | 1 | 0 | 0 |
| Thực nghiệm E01–E06 | 6 | 0 | 0 | 0 |
| **Gốc** | **28** | **1** | **0** | **0** |
| **Mở rộng X01–X20** | **19** | **1** | **0** | **0** |
| **Tổng** | **47** | **2** | **0** | **0** |

[Ma trận đầy đủ](02-acceptance-matrix.csv) gắn mã, nội dung, tệp liên quan, test, kết quả, giới hạn và đường dẫn bằng chứng tương đối. PASS cần kết quả chạy hoặc đối chiếu trực tiếp đúng phạm vi. PARTIAL có bằng chứng nhưng thiếu một phần quan trọng. FAIL cần quan sát vi phạm. NOT VERIFIED là chưa có căn cứ. Hai giới hạn quan trọng còn lại như sau.

- **C01** có Web React với API thật, kiểm thử Agent FastAPI /step thật dùng fixture ở hàm gọi mô hình và kiểm tra danh sách công cụ. Chưa có lần xuyên suốt Web đến nhà cung cấp LLM. Ba ca live Agent và một ca RAG đã bỏ qua có chủ đích.
- **X04** có kiểm seed lặp, giữ dữ liệu chỉnh sửa, rollback và số lượng hiện tại. Báo cáo 4.3 ghi đã đối chiếu 17 mục cũ, 29 liên kết và các bảng nghiệp vụ trước/sau. Vòng này không có bản chụp từng hàng trước seed để tự đối chiếu độc lập. Không phục hồi hay đọc backup thật để thử.

C02 đạt phạm vi giao thức và ứng dụng cũ qua Expo Web từ Git 8c6651a. [Ảnh lịch thử](figures/legacy-confirmed.png). C05 là hồi quy Booking, giá, Loyalty và Payment trên dữ liệu thử. E06 xét test bắt buộc tại máy phát triển. Bốn live không thuộc yêu cầu bắt buộc.

## Mốc mã, cấu hình và module

Nhánh `develop` theo dõi `origin/develop`, HEAD `8c6651a005f3d926f74854f761d829b809ab0196`. Cây làm việc ban đầu có 28 tệp modified, 35 untracked khi liệt kê từng tệp. Không có thay đổi staged. Giữ nguyên toàn bộ mã nghiệp vụ đã có. Bước này thêm kiểm thử, công cụ đo và tài liệu. [Dấu băm mã](evidence/snapshot.json) · [Kiểm kê từng tệp](evidence/git-files.csv) · [Phiên bản](evidence/versions.txt).

- Java 21, Maven 3.9.9, Spring Boot 3.3.4, Surefire 3.2.5 phía Backend. Các module Java thực tế gồm Backend, API Gateway, Payment và Notification. AI gồm Recommendation, Agent và RAG. Web React và Mobile Expo có lockfile riêng, chia sẻ một số hàm chọn dịch vụ và gợi ý.
- Docker Desktop `desktop-linux`, Compose v5.7.1. PostgreSQL 16.15 của Backend ở V47. Cả hai cờ `AI_RECOMMENDATION_V2_ENABLED` và `AI_AGENT_ENABLED` đang bật trong container local. V2 mặc định false trong application.yml độc lập, true trong Compose của cây này. Không thay đổi container local. Bài demo tắt Agent trong Spring tạm.
- [Kiểm tra chỉ đọc](evidence/local.csv) sử dụng `default_transaction_read_only=on`. Lúc 13 giờ 50, DB local có 32 mục, 30 đang hoạt động, 45 liên kết, 50 booking, 38 kỹ năng, 210 ca, 0 hồ sơ và 0 feedback. Tất cả 15 mục mới đúng tên, giá, phút và thành phần. [Giờ trống](evidence/availability.csv) trong 14 ngày 19/12–01/01 có 5 nhân viên đủ quyền mặc định, 70 ca và 0 kỹ năng gán riêng cho mỗi mục mới. Lượt bắt đầu tính theo nhân viên, có thể trùng giờ. Chọn pet có thể giảm số giờ.
- Đối chiếu các báo cáo 2.7–2.9, tài liệu gốc 3.0 trong docs/experiments/adaptive-v2, 3.1 trong docs/adaptive-recommendation, thiết kế và triển khai docs/service-catalog, báo cáo 4.1–4.3. Không tìm thấy báo cáo 3.0 và 3.1 tên riêng trong logs. Không cộng tổng test của các bước cũ.

## Hồi quy trên cùng mã ứng dụng

[Theo bộ và hash kết quả](03-regression-results.csv) · [861 trường hợp](evidence/test-cases.csv) · [Lượt chạy](evidence/runs.json).

| Nhóm | PASS | FAIL | ERROR | SKIPPED |
|---|---:|---:|---:|---:|
| Backend mặc định, 62 XML | 648 | 0 | 0 | 4 |
| CatalogExpansionIT / CrossPlatformIT | 6 / 9 | 0 | 0 | 0 |
| Payment / Notification | 19 / 15 | 0 | 0 | 0 |
| Recommendation / Agent / RAG | 64 / 21 / 13 | 0 | 0 | 0 |
| scripts/tests / test_evaluate_ai_chat | 18 / 3 | 0 | 0 | 0 |
| Web đơn vị / render dashboard / Chromium fixture | 23 / 1 / 12 | 0 | 0 | 0 |
| Mobile Node | 5 | 0 | 0 | 0 |
| **Tổng** | **857** | **0** | **0** | **4** |

Kiểm tra 72 XML đúng giờ chạy, tên lớp xuất hiện trong log, trạng thái từng testcase và số tổng từng tệp khớp tổng Maven. Đọc từng báo cáo TAP và unittest, kể cả cảnh báo xen giữa tên và trạng thái. Chỉ đếm một lần theo module, bộ và tên. Hai IT chạy JVM riêng. Luồng Chromium tích hợp Bước 2.9, hai client Expo, kịch bản cũ và 450 request tải nằm trong bài Java. Không cộng test con hoặc chạy lại. Bốn SKIPPED thuộc LiveBookingAgentTest (3) và LiveCareRagTest (1).

Ngoài tổng, Gateway package, Web build, 36 tệp JS/JSX qua Babel parser, script kiểm phiên đăng nhập và Expo export Android, iOS, Web đều đạt. 4 dòng NOT RUN là các mục không có trong dự án gồm script lint của Web và Mobile, Failsafe và test JUnit Gateway. Chúng có 0 test. Không tính export là chạy ứng dụng iOS. Migration tạm áp dụng thành công đủ 47 phiên bản.

## Rà soát chức năng và an toàn

| Phạm vi | Bằng chứng quan sát |
|---|---|
| Dữ liệu vào | RecommendationContractTest và test_recommendation.py kiểm ID, tập ứng viên, biên giá, phút, độ chính xác và sai lệch phản hồi Engine. Java từ chối dữ liệu lệch. |
| Quyền và chủ sở hữu | Spring Security, PetOwnershipTest, ServiceAccessTest, VetAccessTest và CrossPlatformIT chạy với tài khoản tạm. Khách sai chủ không đọc được Chat, không gửi được feedback hoặc lấy báo giá cho bé khác. Quản trị dịch vụ cần service:write. |
| Giao dịch | RecommendationFeedbackServiceIntegrationTest kiểm hết hạn lúc chờ khóa, hai phiên gửi trùng, hai cập nhật khác nhau và rollback chèn, cập nhật, giao dịch cha. Mốc chấp nhận trước SELECTED + 24 giờ. |
| Thiết bị | tokenStorage.js dùng SecureStore nếu ghi nhớ trên native, bộ nhớ khi tạm. Expo Web dùng AsyncStorage hoặc sessionStorage. authStore.js xóa phiên và kiểm phiên bản trước ghi. check-remember-login.mjs kiểm refresh khi logout và đổi tài khoản. Chat không tự lưu hồ sơ EMA xuống máy. |
| Agent | Schema và danh sách công cụ do Agent giới hạn theo ngữ cảnh, Java thi hành theo principal. Không có quyền trực tiếp chỉnh trọng số hay chốt lịch. Có test chặn trường bảo vệ và mô phỏng lỗi provider. |
| Nhân sự | StaffRepository yêu cầu staff và user hoạt động. VETERINARIAN theo vai trò chính hoặc bổ sung nhận mọi mục đang mở. STAFF cần skill đúng ID, kể cả combo, và mục không bắt buộc bác sĩ. Booking còn kiểm ca, tài nguyên, thời lượng liên tục và lịch bận pet. |
| Log và tài liệu | Kiểm mẫu khóa, token và địa chỉ liên hệ trong log lệnh, tài liệu và gói. [Các tệp cần rà soát](evidence/privacy-review.csv) chỉ ghi tên và số mẫu. Tài liệu cũ có ví dụ cấu hình và tài khoản thử. GlobalExceptionHandler có thể ghi ID tài nguyên và chi tiết lỗi DB. Không đưa log thô, XML môi trường, .env, tệp tài khoản hay backup vào gói. Phạm vi là kiểm tra mã và test chức năng, không kiểm thử xâm nhập. |

## Lỗi, cách xử lý và tồn đọng

| Mức | Vấn đề và xử lý |
|---|---|
| Trung bình, môi trường | JAVA_HOME trỏ tới JDK 24 không tồn tại, Maven thiếu trong PATH. Dùng JDK 21 theo tiến trình và Maven có trong cache wrapper. Python gọi từ .venv. Lần đầu gọi test AI từ root thiếu đường dẫn import. Chạy từ scripts, cả ba đạt. |
| Trung bình, hạ tầng test | Lượt Backend đầu đã hoàn tất 652 trường hợp nhưng Surefire dừng JVM sau 30 giây khi Spring đóng context và listener kết nối lại container đã dừng. Có cảnh báo khóa JWT test chưa ở Base64. Lượt cuối dùng khóa tạm Base64, cho phép chờ 120 giây, Maven trả 0, không lặp lại hai cảnh báo. Đây là biện pháp cho tiến trình kiểm thử. Chưa chứng minh thứ tự tắt ổn định ở mặc định. |
| Thấp, công cụ | Tách ảnh khỏi 2.9, 4.2 và 4.3. Bổ sung test bốn lượt, đối chiếu timestamp, tải có giới hạn, client cũ và bài Web với Backend. Tách benchmark để không ghi đè dữ liệu ban đầu. Không phát hiện lỗi nghiệp vụ cần sửa trong 4.4. |
| Thấp, Web | JS sau minify 539,70 kB, gzip 151,81 kB, vượt mặc định 500 kB. Chưa tách bundle. Không ghi nhận lỗi hay cảnh báo React trong các ca Chromium có bắt console. Dashboard SSR đạt. |
| Thấp, hệ sinh thái | Starlette cảnh báo TestClient dùng httpx. Node cảnh báo kiểu module của helper Expo. Export --no-bytecode cảnh báo khởi động chậm, chỉ dùng cho AVD. Bản cũ báo NO_COLOR. Không nâng dependency hàng loạt. |
| Theo dõi | Có cảnh báo nạp Java agent động, dialect, open-in-view và giới hạn nhãn URI Micrometer khi thử nhiều ID. Phép đo HTTP dùng thời gian phía client độc lập. Cần xem lại nhãn metric, mức ghi log, ẩn chi tiết lỗi và chính sách lưu trước production. |

**Sẵn sàng bảo vệ và phát triển trong môi trường đã mô tả.** Chưa đủ điều kiện production. [Thực nghiệm](04-experiment-results.md) và [hiệu năng](05-performance.md) giới hạn trong dữ liệu mô phỏng, Testcontainers và máy phát triển. Còn thiếu mô hình ngoài, điện thoại vật lý, iOS runtime, kiểm chứng mạng thật, xác nhận quy trình tại cơ sở và tải dài hạn.
