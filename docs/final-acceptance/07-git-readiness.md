# 07 · Phạm vi cần bàn giao qua Git

**Kiểm kê tại Bước 4.4.** Riêng commit dưới đây chưa đủ để chạy bản nghiệm thu. Nhánh develop, HEAD `8c6651a005f3d926f74854f761d829b809ab0196`. Không stage, commit, push, reset, stash hay thay thế tệp làm việc bằng phiên bản Git. `git archive` chỉ đọc phiên bản cũ vào vùng thử mới trong logs. Không thay đổi schema và mã ứng dụng trong Bước 4.4.

| Mốc | Đã theo dõi | Trong đó modified | Untracked |
|---|---:|---:|---:|
| Trước khi làm | 807 | 28 | 35 |
| Sau khi bổ sung harness, ngoài bộ tài liệu 4.4 | 807 | 29 | 37 |

[Danh sách theo từng tệp](evidence/git-files.csv) dùng state_before, state_now và review. Tệp mới có trạng thái đầu absent. Trạng thái ban đầu của tệp đã có được đối chiếu với danh sách Git đầu phiên, SHA-256 là của nội dung cuối cho các thư mục mã và thực nghiệm. Kiểm kê này loại chính thư mục final-acceptance và hai tệp gói cuối. Xem danh sách riêng của gói trong `manifest.sha256` ở gốc ZIP. [Tệp bị ignore quan trọng](evidence/ignored.csv) · [Các báo cáo và bằng chứng lịch sử chỉ ở logs](evidence/logs-only.csv).

## Danh sách cần xem xét đưa vào Git

1. Giữ đủ 28 tệp sửa trước Bước 4.4 trong ai, services/backend, web và mobile. Có thay đổi DTO, Validator, Booking, Loyalty, catalog, giao diện và test. Xem tất cả dòng modified của [CSV](evidence/git-files.csv). Tệp đã theo dõi thay đổi thêm trong 4.4 là `web/tests/recommendation.browser.mjs` để tách đầu ra ảnh.
2. Đưa cùng nhau seed `infrastructure/postgres/seed_catalog_dev.sql`, `scripts/apply-catalog-dev.ps1`, `scripts/compare-catalog42.py` và 20 tệp trong `docs/service-catalog`. Đặc biệt cần các CSV đầu vào, SQL, `CatalogAudit.java`, `simulate.py` và bộ xác minh. Các bảng mô phỏng cũ giữ nguyên.
3. Không bỏ sót `mobile/src/RecommendationFeedback.js`, `mobile/src/recommendationTracking.js`, `mobile/tests/recommendation.test.mjs`, `mobile/tests/expo_go.py`, `web/tests/catalog.browser.mjs` và `web/tests/cross-platform.browser.mjs`.
4. Trong `services/backend/src/test/java/com/petcare/platform/ai/service` cần `CatalogLanguageTest.java`, `CatalogExpansionIT.java` và `CrossPlatformIT.java`. Hai IT chạy riêng qua Surefire. Tệp CrossPlatformIT và hai script trình duyệt, Expo Go đã được cập nhật cho lần đo này.
5. Hai công cụ mới `scripts/replay-acceptance.py` và `scripts/acceptance-catalog.py` đi cùng các tệp benchmark 3.0, bộ phân tích đồng hạng, đầu vào và lớp WorkflowBenchmark hiện đã theo dõi.
6. Lưu bộ nguồn báo cáo Markdown, ma trận, kết quả, bằng chứng đã lọc, hình và Mermaid ở `docs/final-acceptance`. HTML và PDF là bản đọc ngoại tuyến. Dùng ZIP kèm SHA-256 như tài sản bàn giao nếu kho không lưu tệp phát hành. Ba ZIP cũ untracked được giữ nguyên ngoài gói. Bản `logs/bao-cao-4.4.md` bị ignore, có trong ZIP. Nội dung nghiệm thu chính cũng có tại [01-final-audit.md](01-final-audit.md).

**Cập nhật Bước 5.0.** Các con số và đường dẫn trong kiểm kê trên phản ánh thời điểm nghiệm thu. Git giữ báo cáo, hình được dẫn chiếu và kết quả riêng của lần chạy 4.4. Mã Mermaid nằm trong [báo cáo nguồn](petcare-4.4.md), hình kết xuất nằm trong [HTML](index.html). Các bản trùng dùng chung [dữ liệu thực nghiệm gốc](06-reproducibility.md). ZIP bàn giao mới và log chỉ lưu cục bộ.

## Những gì tạo lại tại máy nhận

- Sao chép cấu trúc `.env.example` trên bản cài riêng rồi đặt giá trị mới. Không chia sẻ `.env`, thông tin đăng nhập local, khóa riêng, thư mục backup hay volume. Các biến thử JWT và khóa nội bộ được tạo riêng theo tiến trình.
- Khôi phục Python từ requirements, Java từ POM và Maven, Web và Expo từ package-lock. `.venv`, node_modules, target, dist và bản xuất Expo chỉ phục vụ chạy. Ba JAR trong `.mvn/wrapper/` đã được loại khỏi quy tắc bỏ qua `*.jar`. Playwright Core và Chromium cần cài riêng. Không có workflow GitHub được theo dõi trong cây này. Không coi cấu hình IDE hay file local là căn cứ đã chạy CI.
- Không cần sao chép logs cũ để chạy. Tệp XML Surefire cung cấp classpath cho phép đo và catalog42.json là đầu ra của CatalogExpansionIT. Phải sinh chúng trước khi chạy script theo [thứ tự tái lập](06-reproducibility.md). Chỉ giữ bản đã lọc khi chia sẻ.
- Đã chạy lại chất lượng từ thư mục tạm, không có .env, DB thật hay cấu hình cá nhân. Phần Java tái sử dụng classpath vừa biên dịch. Bản cũ từ Git dùng npm ci offline và export Expo Web riêng. Chưa thử cài toàn hệ thống trên máy hoàn toàn mới không có cache.