# PetCare Studio

PetCare Studio là hệ thống đặt lịch và vận hành dịch vụ chăm sóc, vệ sinh cho chó và mèo tại một studio. Khách có thể xem bảng giá, chọn nhiều dịch vụ hoặc một combo, đặt giờ cho từng bé và xem lại ghi nhận của nhân viên sau buổi chăm sóc. Studio tiếp nhận các dịch vụ như tắm, cắt tỉa và vệ sinh. Trường hợp cần khám hoặc tiêm phòng được hướng dẫn đến cơ sở thú y.

## Tìm tài liệu

| Nhu cầu | Tài liệu |
|---|---|
| Bàn giao và kiểm thử | [Kịch bản toàn dự án và khách hàng giả lập](docs/kiem-thu.md) · [Ứng dụng di động](docs/mobile-qa.md) · [Dữ liệu đặt lịch](docs/try-booking-demo.md) |
| Phạm vi và giao diện | [Sản phẩm](PRODUCT.md) · [Quy chuẩn chung](DESIGN.md) · [Giao diện sau đăng nhập](web/DESIGN.md) |
| Thiết kế hệ thống | [Kiến trúc](docs/architecture.md) · [API](docs/api-contracts.md) · [Cơ sở dữ liệu](docs/erd.md) · [Sơ đồ trình tự](docs/sequence-diagrams.md) |
| Vận hành | [Tài khoản](docs/tai-khoan.md) · [Dịch vụ](docs/care-services.md) · [Ca làm](docs/shift-management.md) · [Lịch hẹn](docs/appointment-lifecycle.md) · [Cửa hàng](docs/pet-shop.md) · [Thanh toán](docs/payments.md) · [Thông báo](docs/notifications.md) |
| Trợ lý | [Hội thoại](docs/booking-chat.md) · [Agent](docs/booking-agent.md) · [Gợi ý](docs/recommendations.md) · [RAG](docs/ai-triage-release.md) · [Di động](docs/mobile-ai-chat.md) · [Đánh giá mô phỏng](docs/ai-chatbot-expanded-demo-evaluation.md) |
| Đồ án | [Báo cáo tiến độ tháng 10](Bao_cao_do_an_PetCare.docx) có phần đối chiếu phiên bản tháng 12. Dùng các hướng dẫn hiện hành ở trên khi cài đặt. |

## Chạy lần đầu bằng Docker

Cần Docker Desktop đang chạy và Docker Compose v2. Các lệnh PowerShell bên dưới chạy từ thư mục chứa `docker-compose.yml`. Docker tự dựng ứng dụng web và các dịch vụ phía máy chủ.

**1. Tạo cấu hình cho máy cục bộ** nếu chưa có tệp `.env`.

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
```

**2. Điền cấu hình cho chức năng muốn sử dụng.** Tệp mẫu liệt kê các biến cho PostgreSQL, RabbitMQ, Redis và khóa dùng chung giữa các dịch vụ. Đăng ký khách hàng mới cần cấu hình SMTP để nhận mã xác thực qua email. VietQR và đối soát chuyển khoản cần thông tin tài khoản nhận tiền cùng cấu hình SePay. Chat Agent dùng `GROQ_API_KEY` trên máy chủ. Đặt `AI_AGENT_ENABLED=false` nếu muốn dùng trợ lý theo quy tắc khi chưa có khóa. Biểu mẫu và các nút đặt lịch không cần khóa LLM. [Mẫu cấu hình](.env.example)

**3. Khởi động hệ thống** và xem trạng thái các container.

```powershell
docker compose up -d --build --wait
docker compose ps
```

Trên Windows, có thể chạy `.\start.ps1` từ gốc dự án. [Script PowerShell](start.ps1) kiểm tra Docker, tạo `.env` nếu thiếu và khởi động các dịch vụ. Không cần cấu hình lại WSL.

| Địa chỉ cục bộ | Công dụng |
|---|---|
| [PetCare Studio](http://localhost:3000/) | Trang chủ, danh mục, bảng giá và đăng nhập |
| [Trợ lý PetCare](http://localhost:3000/dashboard?tab=ai-chat) | Hội thoại dành cho khách hàng đã đăng nhập |
| [Danh mục dịch vụ qua API Gateway](http://localhost:8000/api/v1/services) | Kiểm tra kết nối tới backend qua một API công khai |
| [Swagger UI của Core Backend](http://localhost:8080/swagger-ui.html) | Tra cứu và thử các API nghiệp vụ |

Để xem lỗi khởi động, chạy `docker compose logs --tail=100 backend api-gateway web`. Khi dùng xong, chạy `docker compose down` để dừng hệ thống và giữ lại các volume dữ liệu.

## Thử một lượt chăm sóc

1. **Chuẩn bị tài khoản và hồ sơ.** Đăng nhập bằng tài khoản khách hàng hoặc đăng ký và xác thực email. Thêm một bé trong mục **Thú cưng của tôi**.
2. **Chọn dịch vụ hoặc combo.** Mở màn hình đặt lịch để xem giá và thời lượng. Khi chọn combo, các dịch vụ lẻ đã nằm trong gói được loại khỏi lựa chọn để tránh tính tiền hai lần.
3. **Chọn ngày và giờ.** Studio làm việc **08:00–11:30** và **13:00–16:30** theo giờ Việt Nam. Lịch được chia thành ô **15 phút**. Khi đặt nhiều dịch vụ nối tiếp, hệ thống dùng tổng thời lượng để tìm đủ ô trống liên tục cho nhân viên. Khách có thể chọn người phụ trách hoặc để studio sắp xếp. Nếu chưa thấy giờ trống trên máy mới, kiểm tra ca làm việc của nhân viên trước. [Hướng dẫn tạo dữ liệu thử cho môi trường local](docs/try-booking-demo.md)
4. **Kiểm tra và xác nhận.** Khách xem lại thú cưng, các dịch vụ, giờ hẹn và số tiền. Có thể áp mã khuyến mãi trong màn hình đặt lịch, thanh toán bằng VietQR hoặc thanh toán tại quầy.
5. **Tiếp đón và hoàn tất.** Lễ tân kiểm tra các dịch vụ đã đặt khi xác nhận khách đến. Nhân viên phụ trách bắt đầu, hoàn tất và ghi lưu ý cho từng dịch vụ. Khách có thể xem lại ghi nhận theo hồ sơ của bé.

Khách có thể đổi dịch vụ hoặc hủy lịch theo thời hạn **ít nhất 30 phút trước giờ hẹn**. Khi hủy, hệ thống nhả các ô giờ đã giữ. Khoản tiền đã nhận được đưa vào quy trình đối soát. Nếu cần hoàn, nhân viên chuyển tiền bên ngoài ứng dụng rồi ghi nhận giao dịch. [Vòng đời lịch hẹn](docs/appointment-lifecycle.md) · [Thanh toán, hóa đơn và đối soát](docs/payments.md)

## Trợ lý PetCare

Chat tự do dùng `ai/agent` để tra giá, giải thích gợi ý theo ngân sách, tìm câu trả lời có nguồn và tra giờ trống. Agent ưu tiên Groq, có thể chuyển sang Gemini rồi OpenRouter. Backend kiểm tra dữ liệu và chỉ tạo lịch sau khi khách xác nhận. [Cách dùng, cấu hình và kiểm thử Agent](docs/booking-agent.md)

Trong **Trợ lý PetCare**, khách có thể nhắn nhu cầu, ngân sách và thời gian để so sánh dịch vụ, sản phẩm hoặc cả hai. Chẳng hạn “Tắm và mua áo cho Bông với tổng 500k”. Khách chọn đặt lịch hoặc thêm sản phẩm vào giỏ ngay trong chat. [Thuật toán, API và kiểm thử gợi ý](docs/recommendations.md)

Các câu hỏi thường ngày như giữ bao bì thức ăn, bảo quản và chải lông có thể đi qua `ai/rag` để lấy nội dung có nguồn ngay khi hai cờ lâm sàng vẫn ở `false`. Các nhánh triệu chứng, điều trị và theo dõi tại nhà tiếp tục dùng quy tắc riêng. `ai/rag` cần khóa nhà cung cấp và tài liệu đã nạp; xem [cấu hình và kiểm thử RAG](docs/ai-triage-release.md).

Trên web, khách dùng **một cuộc trò chuyện** để hỏi về dịch vụ, xem ghi nhận chăm sóc và đặt lịch. Chẳng hạn, khách nhắn **“cat mong bao nhieu?”**, hỏi xen **“Studio mở cửa mấy giờ?”**, rồi nhắn **“Vậy đặt cho Bông sáng mai nhé”**. Trợ lý lấy giá từ danh mục đang hoạt động, giữ dịch vụ vừa hỏi và tra giờ còn trống. **Bản nháp chỉ trở thành lịch hẹn khi khách xác nhận.**

Khách có thể nhắn “Xem ghi nhận lần chăm sóc gần nhất của Bông” để hỏi về lần chăm sóc đã hoàn tất của bé. Đối với câu hỏi chăm sóc chung, phần hướng dẫn từ kho tài liệu có thể đính kèm nguồn để khách đọc tiếp. Hai tùy chọn `AI_CLINICAL_REVIEW_READY` và `AI_HOME_MONITORING_APPROVED` mặc định là `false`. [Cấu hình và kiểm thử phần tư vấn](docs/ai-triage-release.md)

## Năm vai trò trên web

| Vai trò | Công việc chính |
|---|---|
| Khách hàng (`CUSTOMER`) | Quản lý hồ sơ thú cưng, đặt lịch, thanh toán, tra cứu lịch sử chăm sóc và điểm thành viên. |
| Lễ tân và thu ngân (`STAFF`) | Tiếp đón khách, kiểm tra lịch và dịch vụ, thu tiền tại quầy, tra hóa đơn và đối soát. |
| Nhân viên chăm sóc (`VETERINARIAN`) | Xem lịch được giao và ghi nhận lần chăm sóc trước, bắt đầu và hoàn tất dịch vụ, cập nhật lưu ý cho lần sau. |
| Chủ studio (`OWNER`) | Quản lý dịch vụ, bảng giá, nhân sự và khuyến mãi. Theo dõi doanh thu và các khoản cần đối soát. |
| Quản trị viên (`ADMIN`) | Quản lý tài khoản, vai trò, quyền truy cập và nhật ký hệ thống. |

## Thành phần trong kho mã

| Thư mục | Trách nhiệm |
|---|---|
| [web](web/) | Giao diện React, Vite và Tailwind CSS cho khách hàng và các vai trò vận hành. |
| [mobile](mobile/) | Ứng dụng khách hàng dùng React Native và Expo, kết nối cùng API Gateway. |
| [services/api-gateway](services/api-gateway/) | Điểm vào API ở cổng `8000`, chuyển yêu cầu tới dịch vụ tương ứng. |
| [services/backend](services/backend/) | Core Backend dùng Java 21 và Spring Boot, xử lý tài khoản, thú cưng, dịch vụ, ca làm, lịch hẹn và hội thoại. |
| [services/payment-service](services/payment-service/) | Tạo yêu cầu thanh toán VietQR và tiếp nhận webhook SePay ở `/api/v1/webhooks/sepay`. |
| [services/notification-service](services/notification-service/) | Xử lý sự kiện và gửi thông báo. |
| [ai/agent](ai/agent/) | Chọn công cụ cho hội thoại nhiều bước. |
| [ai/recommendation](ai/recommendation/) | Gợi ý dịch vụ và sản phẩm theo hồ sơ và ràng buộc. |
| [ai/rag](ai/rag/) | Dịch vụ Python phục vụ truy xuất tài liệu cho các câu hỏi chăm sóc. |

Core, Payment và Notification dùng ba cơ sở dữ liệu PostgreSQL riêng. Core có pgvector để lưu vector tài liệu. RabbitMQ chuyển sự kiện giữa các dịch vụ. Redis hỗ trợ lưu trạng thái ngắn hạn. [Cấu hình Docker Compose](docker-compose.yml)

## Phát triển và kiểm thử

**Web.** Khi hệ thống Docker đang chạy, có thể mở thêm Vite ở cổng `3001` để sửa giao diện và xem thay đổi ngay.

```powershell
npm.cmd --prefix web ci
npm.cmd --prefix web run dev -- --port 3001
```

Để kiểm tra các quy tắc chọn dịch vụ, vòng đời lịch hẹn, thanh toán và dựng ứng dụng web, chạy trong một cửa sổ lệnh khác.

```powershell
node --test web/src/components/bookingSelection.test.js web/src/pages/dashboard/appointmentLifecycle.test.js web/src/pages/dashboard/bookingPayment.test.js web/src/utils/shop.test.js
npm.cmd --prefix web run build
```

**Backend.** Cần JDK 21. Bộ kiểm thử tích hợp dùng Testcontainers, vì vậy hãy bật Docker trước khi chạy Maven Wrapper.

```powershell
cd services/backend
.\mvnw.cmd test
```

### Expo Go

Cài Expo Go tương thích với SDK 58 trên điện thoại và kết nối cùng mạng Wi-Fi với máy chạy Docker. Dùng Node.js 24.14.1 hoặc phiên bản tương thích với [Expo của dự án](mobile/package.json). Từ **gốc dự án**, mở PowerShell và thay `192.168.1.10` bằng IPv4 của máy chạy Docker. Chỉ chạy `npm.cmd ci` lần đầu hoặc khi các gói phụ thuộc thay đổi.

```powershell
cd mobile
npm.cmd ci
$env:EXPO_PUBLIC_API_URL = 'http://192.168.1.10:8000/api/v1'
npm.cmd start
```

Quét mã QR bằng Expo Go trên Android hoặc Camera trên iOS. Nếu vào được ứng dụng nhưng không đăng nhập được, thử mở `http://192.168.1.10:8000/api/v1/services` trên trình duyệt điện thoại với cùng địa chỉ IPv4. Sau khi đổi `EXPO_PUBLIC_API_URL`, khởi động lại Metro.

Trên Android Emulator, dùng `npm.cmd run android` trong `mobile` để mở Expo Go. Xem [cách chuyển từ điện thoại sang giả lập và chạy kiểm thử](docs/mobile-qa.md#android-emulator).

Expo Go không cần thư mục `mobile/android` hay Android SDK trên máy khi dùng điện thoại thật. Nếu cần biên dịch ứng dụng Android riêng, cài Android SDK và chạy `npx expo run:android` trong `mobile`. Expo sẽ [tạo lại dự án Android](https://docs.expo.dev/workflow/continuous-native-generation/) từ cấu hình trong [app.json](mobile/app.json).
