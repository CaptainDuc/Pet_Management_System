# PetCare Studio

PetCare là đồ án quản lý dịch vụ chăm sóc chó mèo. Khách hàng có thể quản lý hồ sơ thú cưng, so sánh dịch vụ và combo, đặt lịch, mua sản phẩm, thanh toán và xem lại ghi nhận sau mỗi buổi chăm sóc. Studio quản lý bảng giá, kỹ năng nhân viên, ca làm, điểm thành viên và doanh thu.

## Chạy lần đầu bằng Docker

Cài Docker Desktop với Linux containers và Docker Compose v2. Sau khi clone, mở PowerShell tại thư mục chứa [docker-compose.yml](docker-compose.yml). Tạo cấu hình riêng nếu máy chưa có `.env`.

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
```

Trong `.env`, giữ tên database và user mặc định nếu dùng catalog development. Đặt mật khẩu riêng cho ba database và RabbitMQ, tạo `JWT_SECRET` từ 64 byte ngẫu nhiên mã hóa Base64 và đặt `INTERNAL_API_KEY` riêng. Chỉ dùng [.env.example](.env.example) làm mẫu. Giữ `.env` và thông tin đăng nhập ngoài Git.

Để thử gợi ý theo quy tắc, để trống các khóa LLM và dùng hai cờ dưới đây trong cùng cửa sổ PowerShell. Đăng ký qua email cần SMTP. Thanh toán VietQR và đối soát cần thông tin ngân hàng và SePay.

```powershell
$env:AI_AGENT_ENABLED = 'false'
$env:AI_RECOMMENDATION_V2_ENABLED = 'true'
docker compose config --quiet
docker compose up -d --build --wait
docker compose ps
```

Mở [Web](http://localhost:3000/), kiểm tra [API danh mục](http://localhost:8000/api/v1/services) hoặc tra [Swagger của Backend](http://localhost:8080/swagger-ui.html). Flyway chạy khi các dịch vụ khởi động. Nếu chưa có giờ trống, xem [cách tạo nhân viên và ca làm thử](docs/try-booking-demo.md). Dùng `docker compose logs --tail=100 backend api-gateway web` để xem lỗi và `docker compose down` để dừng, giữ lại dữ liệu.

### Catalog development

Trên **database thử nghiệm riêng** đã qua Flyway V47, chạy `.\scripts\apply-catalog-dev.ps1` để xem đích. Sau khi xác nhận đúng dự án Compose và database local, chạy `.\scripts\apply-catalog-dev.ps1 -Apply` để thêm tối đa 8 dịch vụ lẻ và 7 combo. Nền V47 sạch sau khi nạp có 31 mục, 30 đang hoạt động. Cần cấu hình kỹ năng và ca làm riêng. [Hướng dẫn catalog](docs/service-catalog/07-local-setup.md) · [Mô phỏng](docs/service-catalog/05-catalog-simulation.md)

## Kiến trúc và công nghệ

- **Web và Mobile** dùng React, Vite, Tailwind CSS và React Native với Expo SDK 58. Cả hai gọi API Gateway ở cổng `8000` và dùng chung một số hàm trong `web/src`.
- **Backend** dùng Java 21 và Spring Boot. Core xử lý tài khoản, đặt lịch và hội thoại. Payment và Notification phụ trách thanh toán và thông báo. Ba dịch vụ có database PostgreSQL riêng, dùng Flyway để quản lý lược đồ. RabbitMQ chuyển sự kiện và Redis lưu trạng thái ngắn hạn.
- **AI** gồm ba dịch vụ Python và FastAPI. Recommendation xếp hạng, Agent chọn công cụ hội thoại và RAG truy xuất tài liệu qua pgvector. Backend kiểm tra quyền, giá và lịch trống trước khi ghi nhận đặt lịch.

[Kiến trúc](docs/architecture.md) · [Cơ sở dữ liệu](docs/erd.md) · [API](docs/api-contracts.md) · [Luồng xử lý](docs/sequence-diagrams.md) · [Agent](docs/booking-agent.md) · [RAG](docs/ai-triage-release.md)

### Năm vai trò trên web

Khách hàng quản lý hồ sơ và lịch hẹn. Lễ tân tiếp nhận khách và thu tiền. Nhân viên chăm sóc thực hiện dịch vụ và ghi nhận kết quả. Chủ studio quản lý vận hành. Quản trị viên quản lý tài khoản và phân quyền.

[Hướng dẫn tài khoản](docs/tai-khoan.md) · [Dịch vụ](docs/care-services.md) · [Ca làm](docs/shift-management.md) · [Lịch hẹn](docs/appointment-lifecycle.md) · [Cửa hàng](docs/pet-shop.md) · [Thanh toán](docs/payments.md) · [Thông báo](docs/notifications.md)

## Adaptive Recommendation V2

V2 lọc phương án theo nhu cầu, ngân sách, thời lượng và các dịch vụ xung đột. Khi chưa có phản hồi và không chọn ưu tiên tức thời, V2 dùng thứ hạng nền của V1. Sau khi khách chọn và gửi lý do, hệ thống cập nhật trọng số **giá, thời lượng và mức độ quen thuộc** bằng trung bình trượt hàm mũ (EMA, α = 0,10). Web và Mobile dùng chung hồ sơ theo khách hàng và thú cưng.

Compose mặc định bật V2. Backend chạy độc lập mặc định tắt. Đặt `AI_RECOMMENDATION_V2_ENABLED=true` trước khi khởi động Backend để bật V2. Khi đổi cờ với Compose, chạy lại `docker compose up -d --wait backend`. Cờ `AI_AGENT_ENABLED` điều khiển Agent riêng.

Sau khi nạp catalog, đăng nhập bằng tài khoản khách có thú cưng mới và mở [Trợ lý PetCare](http://localhost:3000/dashboard?tab=ai-chat). Thử yêu cầu “Gợi ý tắm vệ sinh, vệ sinh tai và cắt và mài móng, ngân sách 400000 đồng, tối đa 120 phút”. Chọn **Combo tắm, tai và móng** (Fresh Care), phản hồi về thời gian thực hiện rồi hỏi lại cùng câu để so sánh thứ hạng. Lịch hẹn chỉ được tạo khi khách xác nhận.

[Thuật toán](docs/adaptive-recommendation/06-recommendation-algorithms.md) · [Cách học từ phản hồi](docs/adaptive-recommendation/07-adaptive-learning.md) · [Demo bốn lượt Web và Android](docs/final-acceptance/08-demo-guide.md)

### Explainable Recommendation trên Web Customer

Trong Trợ lý PetCare, XAI hiện áp dụng cho gợi ý dịch vụ có mã theo dõi. Gợi ý sản phẩm, gói kết hợp dịch vụ với sản phẩm và Mobile giữ giao diện cũ.

- **Vì sao được gợi ý?** Mở **Xem cách PetCare đánh giá** để xem nhu cầu đã đáp ứng và số điểm đóng góp của từng tiêu chí.
- **So sánh phương án** đặt hai lựa chọn cạnh nhau theo giá, thời lượng, thành phần và điểm. Mở **Chênh lệch điểm theo tiêu chí** để xem vì sao một phương án xếp trên.
- **Xem thay đổi sở thích** xuất hiện khi V2 áp dụng phản hồi mới. Biểu đồ EMA hiển thị trọng số trước và sau cho từng tiêu chí, kèm mức tăng giảm tính bằng điểm phần trăm.

`GET /api/v1/ai/recommendations/{recommendationId}/explanation` đọc dữ liệu đã lưu tại thời điểm gợi ý. Chỉ khách sở hữu lượt gợi ý và có quyền `booking:create` mới xem được các phương án đã cung cấp.

### Lọc dịch vụ, sở thích từng bé và khảo sát

- **6.1** · Trong [Trợ lý PetCare](http://localhost:3000/dashboard?tab=ai-chat), thử “Gợi ý tắm vệ sinh và vệ sinh tai, không cắt móng, tối đa 120 phút”. Chọn **Chỉ đúng nhu cầu**, **Xem giá đặt lẻ** hoặc **Xem cả combo** để đổi phạm vi gợi ý.
- **6.2** · Trong [Thú cưng](http://localhost:3000/dashboard?tab=pets), mở **Sở thích gợi ý** để xem các lần thay đổi, tạm dừng, tiếp tục hoặc đặt lại riêng cho bé. Trên Expo, mở hồ sơ của bé trước.
- **6.5** · Khách tự nguyện mở **Khảo sát** trong Trợ lý trên Web. Chủ cơ sở xem số liệu tổng hợp ở [Tổng quan kinh doanh](http://localhost:3000/dashboard?tab=analytics). Khảo sát dùng hai tình huống mẫu và không tạo lịch.

Backend tự chạy Flyway V48 và V49 khi khởi động. [Hướng dẫn, cách đo và kiểm thử 6.1–6.5](docs/recommendation-6.1-6.5.md)

### Ưu tiên ngay lần đầu, giờ trống và chỉnh yêu cầu trong chat

Trong [Trợ lý PetCare](http://localhost:3000/dashboard?tab=ai-chat), thử “Chiều mai tôi muốn tắm và cắt móng cho Mimi, ngân sách 300.000 đồng, có nhân viên nào rảnh không?”. Tên bé cần khớp với hồ sơ của khách. Thẻ phương án hiển thị giờ phù hợp sớm nhất và nhân viên có thể thực hiện. Có thể nhắn tiếp “Đổi sang sáng mai”, “Thay cắt móng bằng vệ sinh tai” hoặc “Ưu tiên nhanh nhất”. Giờ được kiểm tra lại khi chọn và khi xác nhận.

[Hướng dẫn và giới hạn của đợt 1 · 6.3, 6.4, 6.6](docs/recommendation-phase-1.md)

### Giải thích trên Mobile và theo dõi hoạt động

Khách dùng Expo có thể mở **Vì sao được gợi ý?**, so sánh từng cặp và xem thay đổi sau khi gửi phản hồi. Chủ studio và quản trị viên mở [Gợi ý AI & hệ thống](http://localhost:3000/dashboard?tab=ai-operations) để xem số liệu 7 hoặc 30 ngày và hoạt động của máy chủ hiện tại.

[Hiệu năng, cách đọc số liệu và kiểm tra lại đợt 2 · 6.7, 6.8, 6.9](docs/recommendation-phase-2.md)

## Phát triển Web và Mobile

Giữ các dịch vụ Docker đang chạy. Dùng Node.js 24.14.1 như môi trường nghiệm thu. Mở cửa sổ PowerShell riêng tại gốc dự án cho từng ứng dụng.

### Web

```powershell
npm.cmd --prefix web ci
npm.cmd --prefix web run dev -- --port 3001
```

Mở [Vite](http://localhost:3001/) để phát triển giao diện. Bản chạy bằng Docker vẫn ở cổng `3000`.

### Expo Go

Cài Expo Go tương thích SDK 58. Kết nối điện thoại cùng Wi-Fi với máy chạy Docker, thay IP ví dụ bằng IPv4 của máy rồi quét mã QR. Với Android Emulator, dùng `10.0.2.2`. [Hướng dẫn kiểm thử Mobile](docs/mobile-qa.md)

```powershell
npm.cmd --prefix mobile ci
$env:EXPO_PUBLIC_API_URL = 'http://192.168.1.10:8000/api/v1'
npm.cmd --prefix mobile start
```

## Kiểm thử và thực nghiệm

Chạy nhanh các kiểm thử chọn dịch vụ và phản hồi từ thư mục gốc.

```powershell
node --test web/src/components/bookingSelection.test.js mobile/tests/recommendation.test.mjs
```

**Nghiệm thu Bước 4.4** ghi nhận 857 kiểm thử đạt, 4 ca dùng nhà cung cấp AI thật được bỏ qua. Trong 49 tiêu chí có 47 đạt và 2 đạt một phần. Hai điểm còn thiếu là kiểm thử xuyên suốt tới LLM thật và đối chiếu từng hàng dữ liệu trước khi nạp catalog.

Trên **90 tình huống mô phỏng**, HR@1 tăng từ 62,22% ở V1 lên 95,56% ở V2 sau 10 phản hồi. Cả 2.700 phương án trả về đều thỏa các ràng buộc đã kiểm tra. Kết quả đo mức khớp với sở thích giả lập, chưa đánh giá mức hài lòng của khách thật.

[Hướng dẫn kiểm thử](docs/kiem-thu.md) · [Tái lập bằng Python 3.11, JDK 21 và Docker](docs/final-acceptance/06-reproducibility.md) · [Bộ dữ liệu gốc](docs/experiments/adaptive-v2/README.md) · [Kết quả thực nghiệm](docs/final-acceptance/04-experiment-results.md) · [Hiệu năng](docs/final-acceptance/05-performance.md) · [Ma trận nghiệm thu](docs/final-acceptance/02-acceptance-matrix.csv) · [Biên bản nghiệm thu](docs/final-acceptance/01-final-audit.md)
