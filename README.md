# PetCare — nền tảng đặt lịch chăm sóc thú cưng

PetCare hướng tới kết nối chủ nuôi với cơ sở cung cấp dịch vụ cho thú cưng. Khách chọn thú cưng, dịch vụ, cơ sở và khung giờ; cơ sở tiếp nhận lịch và trực tiếp thực hiện dịch vụ. Trong phạm vi mục tiêu, bác sĩ ghi nhận kết luận khám ngắn và thông tin tiêm chủng để khách xem lại. PetCare không hướng tới thay thế bệnh án lâm sàng hay quản lý phác đồ điều trị.

## Phạm vi sản phẩm

- **Cốt lõi:** danh mục dịch vụ/cơ sở, khả năng đặt lịch, xác nhận/đổi/hủy lịch và thông báo.
- **Hồ sơ khách hàng:** thông tin cơ bản của thú cưng cần cho việc đặt lịch.
- **Ghi nhận sau khám ở mức tối thiểu:** bác sĩ liên kết kết luận ngắn với lịch hẹn; nếu có tiêm, ghi tên vắc-xin, ngày tiêm và ngày nhắc lại. Khách xem trong mục **Lịch sử khám & tiêm chủng**.
- **Ngoài phạm vi:** đơn thuốc/liều dùng, phác đồ điều trị, xét nghiệm, theo dõi diễn biến và hồ sơ y tế chuyên sâu. AI chỉ hỗ trợ tìm dịch vụ/đặt lịch, không chẩn đoán hay tư vấn điều trị.

Phạm vi sản phẩm là định hướng; trạng thái API và dữ liệu đã triển khai được mô tả riêng trong [hợp đồng API](docs/api-contracts.md). Một số dữ liệu kiểm thử/dịch vụ hiện có vẫn có thể khác định hướng này.

## Cấu trúc dự án

| Thư mục | Nội dung |
| --- | --- |
| `web/` | React + Vite; giao diện khách hàng và các vai trò vận hành |
| `mobile/` | Ứng dụng Expo/React Native; chạy riêng, không nằm trong Docker Compose |
| `services/backend/` | Spring Boot core: tài khoản, thú cưng, lịch, y tế, hóa đơn, ưu đãi |
| `services/payment-service/` | Thanh toán VietQR và webhook SePay |
| `services/notification-service/` | Thông báo trong ứng dụng và email |
| `services/api-gateway/` | Cổng API cho web |
| `ai/` | RAG và các dịch vụ AI đang phát triển |
| `infrastructure/`, `scripts/` | Cấu hình cơ sở dữ liệu, dữ liệu kiểm thử và công cụ hỗ trợ |
| `docs/` | Kiến trúc, hợp đồng API và hướng dẫn kiểm thử chi tiết |

PostgreSQL của core, payment và notification dùng ba volume Docker riêng. Backend dùng Flyway để cập nhật schema. RabbitMQ chuyển sự kiện giữa các service; Redis phục vụ backend.

## Chạy local bằng Docker Desktop

Yêu cầu: Docker Desktop với Docker Compose. Mở terminal tại thư mục gốc dự án:

```powershell
Copy-Item .env.example .env
```

Sửa `.env` trước khi chạy: đặt mật khẩu database/RabbitMQ, `JWT_SECRET` và `INTERNAL_API_KEY` riêng. Để gửi mã đăng ký/quên mật khẩu bằng Gmail, điền `MAIL_USERNAME` và **Mật khẩu ứng dụng Google** vào `MAIL_PASSWORD`. Để thanh toán VietQR, điền tài khoản nhận tiền và `SEPAY_API_KEY`; webhook SePay cần URL công khai trỏ tới `/api/v1/webhooks/sepay` trên payment service. Không commit `.env` hay mật khẩu tài khoản kiểm thử.

```powershell
docker compose up -d --build --wait
```

| Địa chỉ local | Mục đích |
| --- | --- |
| `http://localhost:3000` | Web (cũng có tại cổng 80) |
| `http://localhost:8000` | API Gateway |
| `http://localhost:8080/swagger-ui.html` | Tài liệu API core |
| `http://localhost:15672` | RabbitMQ Management |
| `localhost:5432`, `5433`, `5434` | PostgreSQL core, payment, notification |

Các cổng 8080, 8082 và 8083 lần lượt là core, payment và notification. Có thể xem trạng thái bằng `docker compose ps` hoặc chạy kiểm tra chỉ đọc:

```powershell
python scripts/check-services.py
```

`start.ps1` hoặc `start.bat` cũng có thể dùng trên Windows; cả hai gọi Docker Compose. Dữ liệu nằm trong volume Docker, nên `docker compose down` không xóa database. Không dùng `down -v` nếu muốn giữ dữ liệu.

## Tài khoản và kiểm thử

- Khách hàng có thể đăng ký trên web; tài khoản chỉ được tạo sau khi nhập mã gửi qua email.
- Các vai trò là `CUSTOMER`, `STAFF`, `VETERINARIAN`, `OWNER`, `ADMIN`. Tài khoản vận hành không được tạo từ form đăng ký công khai; Admin gán vai trò trong bảng điều khiển.
- Nếu cần khởi tạo dữ liệu demo trên máy local, xem [hướng dẫn đặt lịch thử](docs/try-booking-demo.md). Script bootstrap trong tài liệu có thể tạo Admin demo sau khi cấu hình SMTP.
- `TAI_KHOAN_KIEM_THU.local.txt` và `.env` bị Git bỏ qua. Mỗi máy cần tự chuẩn bị tài khoản kiểm thử; repo không chứa mật khẩu thật.

Build mã nguồn mà không cần khởi chạy lại Docker:

```powershell
npm.cmd --prefix web ci
npm.cmd --prefix web run build
cd services/backend
.\mvnw.cmd -DskipTests test-compile
```

Web cần Node.js 20; backend cần Java 21. Khi muốn chạy test tích hợp, vào `services/backend/` và chạy `.\mvnw.cmd test`; Testcontainers sẽ tạo container tạm nên Docker Desktop phải đang hoạt động. Kiểm thử web bổ sung: chạy `node test-dash.mjs` từ thư mục `web/`; `node scripts/check-web-login.mjs` chạy từ thư mục gốc và cần môi trường web/backend phù hợp.

## Chỉnh giao diện web khi Docker đang chạy

Giao diện khách hàng được điều chỉnh theo mẫu `C:\Study\HDV\untitled`, tinh gọn phần thống kê và thông tin trùng. Quy chuẩn riêng nằm tại [web/DESIGN.md](web/DESIGN.md); dữ liệu vẫn lấy từ API.

Docker dùng cổng `3000`. Mở Vite tại cổng `3001` để sửa và xem thay đổi ngay, tránh tranh chấp cổng:

```powershell
npm.cmd --prefix web run dev -- --port 3001
```

Xem tại `http://localhost:3001`. Khi muốn cập nhật bản web trong Docker tại `http://localhost:3000`, chạy từ thư mục gốc:

```powershell
docker compose up -d --build --no-deps web
```

Kiểm tra giao diện bằng `node scripts/check-customer-workspace.mjs http://localhost:3001`: cần trình duyệt kiểm thử riêng mở cổng CDP `9223` và tài khoản khách hàng kiểm thử có thú cưng trong file local. Script kiểm tra bố cục 320–1440px, tìm kiếm, bàn phím, form chó/mèo và các bước đặt lịch; các tình huống dữ liệu giả chỉ tồn tại trong tab kiểm thử, không lưu hồ sơ hay lịch hẹn vào server.

## Chạy ứng dụng mobile cho khách hàng

Ứng dụng Expo nằm trong `mobile/`, chỉ cho tài khoản `CUSTOMER` đăng nhập. Trước khi mở ứng dụng, các API trong Docker cần đang hoạt động; không cần khởi động Docker lần nữa nếu bạn đã chạy sẵn.

Form đăng nhập web và mobile có ô **Ghi nhớ đăng nhập**, mặc định được chọn. Khi chọn, web giữ phiên trong localStorage, mobile native giữ token trong SecureStore. Khi bỏ chọn, web dùng sessionStorage; mobile native chỉ giữ phiên trong bộ nhớ đến khi tiến trình ứng dụng kết thúc (bản Expo web dùng sessionStorage). Mật khẩu không được lưu. Đăng xuất xóa phiên ở cả vùng lưu tạm và lâu dài; phiên vẫn tuân theo thời hạn và việc thu hồi token của backend. Mất kết nối tạm thời không tự xóa phiên khách hàng đã lưu. Kiểm tra logic lưu phiên bằng `node scripts/check-remember-login.mjs`.

Hồ sơ thú cưng trên web/mobile chỉ chọn **Chó** hoặc **Mèo**; API lưu mã `DOG`/`CAT` và từ chối loài khác khi tạo hoặc sửa. Migration `V30` chuẩn hóa tên loài cũ nhận diện được; dữ liệu lịch sử bị lỗi ký tự được giữ lại và cần chủ nuôi chọn lại loài khi sửa hồ sơ. Kiểm tra các lựa chọn và nhãn hiển thị bằng `node scripts/check-pet-species.mjs` từ thư mục gốc.

```powershell
cd mobile
npm.cmd ci
npm.cmd run android
```

Android Emulator gọi API Gateway trên máy tính qua `http://10.0.2.2:8000/api/v1` theo mặc định. Với điện thoại thật, máy tính và điện thoại phải cùng mạng; đặt biến `EXPO_PUBLIC_API_URL` thành `http://<IP-máy-tính>:8000/api/v1` trước khi chạy Expo. Android hiện cho phép HTTP để thử local; khi phát hành ứng dụng cần dùng HTTPS. Mobile có đăng ký email, hồ sơ thú cưng, đặt/đổi/hủy lịch, VietQR, hóa đơn PDF, thông báo, ưu đãi và hồ sơ cá nhân; dữ liệu lấy từ API chung với web.

### Mở mobile trên trình duyệt

Từ thư mục `mobile/`, chạy `npm.cmd run web -- --clear`. Khi ghi nhớ đăng nhập, Expo web lưu token bằng AsyncStorage (localStorage), Android/iOS dùng SecureStore; khi bỏ chọn, ứng dụng dùng vùng lưu phiên tạm như mô tả ở trên. Không gọi trực tiếp SecureStore trong các luồng đăng nhập/API vì thư viện không hỗ trợ web. Kiểm tra hồi quy: `node scripts/check-token-storage.cjs`.

Khi emulator đã mở ứng dụng với tài khoản khách hàng, chạy `node scripts/check-mobile-android.cjs` từ thư mục gốc để kiểm tra giao diện native. Tùy chọn `--write-check` kiểm tra thêm việc tạo/sửa/xóa một hồ sơ có tên E2E riêng. Phạm vi và giới hạn kiểm thử được ghi trong [docs/mobile-qa.md](docs/mobile-qa.md).

### Mở trên iPhone bằng Safari

Máy tính và iPhone cần cùng Wi-Fi. Dùng `ipconfig` để lấy IPv4 của card Wi-Fi trên máy tính, rồi chạy trong `mobile/` (thay IP ví dụ bằng IP của bạn):

```powershell
$env:EXPO_PUBLIC_API_URL="http://192.168.100.155:8000/api/v1"
npm.cmd run web -- --host lan --port 8081 --clear
```

Trong `.env` ở **thư mục gốc**, thêm origin của Expo vào danh sách CORS hiện có, ví dụ thêm `,http://192.168.100.155:8081` vào cuối `CORS_ALLOWED_ORIGIN_PATTERNS`. Áp dụng cấu hình bằng cách chạy từ thư mục gốc:

```powershell
docker compose up -d --no-deps backend api-gateway
```

Mở Safari trên iPhone vào `http://192.168.100.155:8081`. Có thể kiểm tra kết nối API bằng `http://192.168.100.155:8000/actuator/health`; nếu không mở được, kiểm tra IP, Wi-Fi và quyền truy cập mạng riêng của Windows Firewall cho cổng 8000/8081. Đây là bản web của mobile; các tính năng chỉ có trên thiết bị cần chạy app native.

### Chạy app native trên iPhone

Repo đang dùng **Expo SDK 51**. Expo Go chỉ hỗ trợ SDK hiện hành, nên không thể dùng Expo Go mới để mở trực tiếp dự án SDK 51. Xem [hướng dẫn nâng SDK](https://docs.expo.dev/workflow/upgrading-expo-sdk-walkthrough/); việc nâng SDK cần cập nhật đồng bộ React Native và các thư viện Expo.

Trên Windows, có thể tạo development build iOS qua EAS cloud; cần tài khoản Expo và gói Apple Developer đang hoạt động. SDK 51 đã cũ, nên có thể cần nâng SDK để dùng được môi trường build hiện tại. Sau khi chuẩn bị phiên bản SDK tương thích, thực hiện từ `mobile/` theo [hướng dẫn development build trên iPhone](https://docs.expo.dev/develop/development-builds/create-a-build/):

```powershell
npx.cmd expo install expo-dev-client
npx.cmd eas-cli@latest login
npx.cmd eas-cli@latest build:configure
npx.cmd eas-cli@latest device:create
npx.cmd eas-cli@latest build --platform ios --profile development
```

Đăng ký iPhone theo liên kết của `device:create`, cài bản build từ liên kết EAS và bật Developer Mode trên iPhone. Khi CLI hỏi bundle identifier iOS, chọn một mã duy nhất cho app. Sau đó đặt `EXPO_PUBLIC_API_URL` theo IP LAN như trên và chạy `npx.cmd expo start --dev-client --lan`; mở bằng app development build đã cài. `npm run ios` trên Windows không chạy được iOS Simulator (cần macOS/Xcode). Expo tunnel chỉ chuyển tiếp Metro, không tự chuyển tiếp API cổng 8000.

## Trạng thái AI

Core đã có `/api/v1/ai/tips` để nhận câu hỏi và chuẩn bị gợi ý đặt lịch. Dịch vụ `ai/rag` có truy xuất pgvector và gọi mô hình, nhưng cần API key cùng dữ liệu embedding để hoạt động. `ai/agent`, `ai/vision` và `ai/recommendation` hiện là stub; kết quả mẫu của chúng không được xem là chẩn đoán hay gợi ý thật.

## Tài liệu thêm

- [Kiến trúc](docs/architecture.md) · [Hợp đồng API](docs/api-contracts.md) · [Sơ đồ dữ liệu](docs/erd.md)
- [Danh mục dịch vụ](docs/care-services.md) · [Xác nhận email](docs/email-verification.txt) · [Thanh toán và AI](docs/merge-ai-payment.md)
