# Kịch bản kiểm thử trước khi bàn giao

Bộ chạy [run_checks.py](../scripts/run_checks.py) kiểm tra hệ thống Docker trên máy cục bộ, mã nguồn và năm vai trò. Các bài ghi dữ liệu nghiệp vụ Java chạy trong Testcontainers. Kịch bản trình duyệt dùng tài khoản kiểm thử trên Docker, có đăng nhập, đăng xuất và tải dữ liệu. Các thao tác đặt nhiều dịch vụ trong trình duyệt dùng phản hồi mô phỏng.

## Kết quả chạy cục bộ ngày 14/12/2026

| Hạng mục | Kết quả |
|---|---|
| Hạ tầng và API | Đạt 54/54 phép kiểm tra trên 13 thành phần Docker sau khi dựng lại web, Core và thanh toán. Kho RAG có dữ liệu và cấu hình tạo véc-tơ khớp với chỉ mục. |
| Java | Đạt 323 ca gồm 289 ca Core, 19 ca thanh toán và 15 ca thông báo. Gateway dựng thành công và được kiểm tra qua HTTP. |
| AI trực tiếp | Bỏ qua 4 ca gọi nhà cung cấp bên ngoài trong lần chạy mặc định. Các ca này không tính vào số ca Java đạt. |
| Python | Đạt 19 ca Agent, 13 ca RAG, 19 ca gợi ý và 5 ca công cụ. |
| Web | Đạt 16 ca tự động. Dựng Vite thành công, có cảnh báo một gói JavaScript 522,69 kB sau rút gọn. Kiểm tra trên trình duyệt đạt với đăng nhập, trang chủ, đặt nhiều dịch vụ và 35 mục của 5 vai trò ở hai độ rộng. |
| Di động | Xuất thành công gói Expo cho Android, iOS và web khi không có thư mục `mobile/android`. Đạt kiểm tra phân nhóm lịch, hiển thị hồ sơ, phiên đăng nhập và loài thú cưng. |
| Expo Go trên Android | Đạt 3 kịch bản với tài khoản mẫu 08 và hồ sơ Mun. Kiểm tra hồ sơ, thông báo, lối tắt chọn dịch vụ và nhãn trợ năng bước 1. Quay lại từ xác nhận vẫn giữ đúng giờ. Bài thử dừng trước khi tạo lịch. |
| Dữ liệu mô phỏng | Cả 8 khách đăng nhập được và có đúng một vai trò. Hai hồ sơ chưa từng sử dụng dịch vụ có điểm lịch sử 0. Sáu hồ sơ còn lại có 10 điểm cho dịch vụ gần nhất. Mỗi hồ sơ nhận 3 phương án sản phẩm trong mức 300.000 đồng. |

Máy giả lập `PetCare_Booking_QA` chạy Expo Go với SDK 58. Đăng nhập qua `10.0.2.2:8000` hết thời gian chờ. Cả ba kịch bản đã dùng [chuyển tiếp cổng qua ADB](mobile-qa.md#android-emulator). Chưa kiểm tra trên điện thoại thật hoặc trình giả lập iOS.

Thư và sự kiện thanh toán dùng dữ liệu mô phỏng. Lần kiểm tra riêng ngày 13/12/2026 ghi nhận 4 ca AI trực tiếp đều đạt.

## Chuẩn bị trên Windows

1. Bật Docker Desktop và dùng [hướng dẫn khởi động](../README.md). Khi kiểm tra bản mới, chạy `docker compose up -d --build --wait`. Kiểm tra `docker compose ps`. Để kiểm tra RAG thực tế, cần [kho tài liệu đã nạp](ai-triage-release.md) và cấu hình AI hợp lệ.
2. Dùng Python 3.11, JDK 21, Node.js có sẵn WebSocket (đã thử với Node.js 24), npm và Edge hoặc Chromium. Đặt `JAVA_HOME` trỏ đúng thư mục JDK. Nếu đường dẫn không tồn tại trên Windows, bộ chạy thử tìm JDK từ lệnh `java` trong PATH. Có thể đặt `PETCARE_BROWSER` trỏ tới tệp thực thi trình duyệt. Để trống cổng 3002 cho Vite.
3. Cài gói bằng `npm.cmd --prefix web ci` và `npm.cmd --prefix mobile ci` nếu chưa có `node_modules`.
4. Dùng tệp cục bộ `TAI_KHOAN_KIEM_THU.local.txt` ở gốc dự án. Mỗi khối cách nhau một dòng trống, có mã vai trò trong ngoặc, dòng `Email:` và `Mat khau:`. Bộ kiểm tra dùng tài khoản đầu tiên thuộc miền `@petcare.invalid` của mỗi vai trò. Cần có `customer.test@petcare.invalid`, `owner.test@petcare.invalid`, `staff.test@petcare.invalid` và một tài khoản mỗi vai trò còn lại. Không đưa tệp vào Git. Tài khoản mẫu cho AI ở tệp khác và chỉ có quyền khách hàng.

## Chạy và đọc kết quả

Trong PowerShell ở gốc dự án, chạy lệnh sau. Nếu máy dùng môi trường ảo, thay `py -3.11` bằng `.\.venv\Scripts\python.exe`.

```powershell
$env:PYTHONUTF8 = '1'
py -3.11 scripts/run_checks.py
```

Mỗi nhóm ghi nhật ký vào `logs/kiem-thu/`, lần chạy mới thay nhật ký cùng tên. Mã thoát khác 0 nếu có nhóm lỗi. Chạy lại một nhóm bằng `--group services`, `--group clients`, `--group browser` hoặc `--group java`. Có thể dọn `web/dist/`, `mobile/.expo-export/` và `target/` của từng dịch vụ sau khi đọc kết quả. Lần dựng tiếp theo sẽ tạo lại các thư mục này.

Để chạy thêm bốn ca gọi nhà cung cấp mô hình bên ngoài, dùng `py -3.11 scripts/run_checks.py --group java --live-ai`. Chế độ này mở cổng tạm trên 127.0.0.1, gửi tình huống giả lập qua nhà cung cấp đã cấu hình, dùng hạn mức API và dừng các container tạm sau khi chạy. Xem [kiểm thử Agent](booking-agent.md).

| Nhóm | Phạm vi và tiêu chí đạt |
|---|---|
| `services` | Kiểm tra 13 thành phần Docker, trạng thái Spring, đường dẫn Gateway, OpenAPI, CORS, quyền truy cập ẩn danh, cấu hình AI và chỉ mục RAG. Chạy kiểm thử Python của Agent, RAG, gợi ý và các công cụ đánh giá. Nếu có tệp tài khoản AI, kiểm tra thêm tám hồ sơ mô phỏng. |
| `clients` | Chạy các tệp `*.test.js` của web, kiểm tra phân nhóm lịch, hồ sơ, phiên đăng nhập, loài và dựng web. Expo xuất gói JavaScript cho Android, iOS và web. Việc xuất gói chưa xác nhận ứng dụng chạy trên thiết bị. |
| `browser` | Kiểm tra khách mở trợ lý được chuyển tới `/login?next=ai-chat`, thông báo sai mật khẩu và trang chủ trên web Docker. Kiểm tra đăng nhập, điều hướng, quyền và đăng xuất ở 1440 và 390 px. Luồng đặt nhiều dịch vụ dùng Vite ở cổng 3002 với dữ liệu mô phỏng. |
| `java` | Chạy Maven cho Core, thanh toán, thông báo và Gateway. Kiểm tra đăng ký, mã xác nhận, phân quyền, ca làm, đặt đồng thời, thu tiền, cửa hàng, điểm, đánh giá, nhắc lịch và hội thoại. Gateway được kiểm tra qua các yêu cầu HTTP trong nhóm `services`. |

Nếu Docker mới từ chối phiên bản API của Testcontainers, có thể đặt `$env:JAVA_TOOL_OPTIONS='-Dapi.version=1.44 -Dfile.encoding=UTF-8'` trong phiên PowerShell đang chạy. Đọc nguyên nhân đầu tiên trong nhật ký. Không xóa vùng lưu dữ liệu để xử lý lỗi kiểm thử.

## Kịch bản theo vai trò

Sau khi đăng nhập, kiểm tra vai trò trả về từ `GET /users/me` và số thông báo chưa đọc. Các đường dẫn trong bảng dùng tiền tố `/api/v1`. Mỗi hàng cần có cả kết quả cho phép và từ chối.

| Vai trò | Thao tác nghiệp vụ | GET trả 200 | GET trả 403 |
|---|---|---|---|
| Khách hàng (`CUSTOMER`) | Xem hồ sơ, giỏ hàng, lịch sử và gợi ý | `/pets` | `/analytics/dashboard` |
| Lễ tân (`STAFF`) | Xem hàng đợi và mở biểu mẫu tiếp đón | `/bookings/queue?date=…` | `/analytics/dashboard` |
| Nhân viên chăm sóc (`VETERINARIAN`) | Tra lịch được giao và lịch sử khám cá nhân | `/bookings/queue/mine?date=…`, `/bookings/queue/mine/history` | `/bookings/queue?date=…` |
| Chủ studio (`OWNER`) | Xem doanh thu, dịch vụ và nhân sự | `/analytics/dashboard` | `/rbac/roles` |
| Quản trị viên (`ADMIN`) | Tra tài khoản và quyền | `/rbac/roles` | `/ai/recommendations/options` |

## Đối chiếu liên dịch vụ

1. Tạo hai hồ sơ khách trong dữ liệu tạm. Khách thứ hai không đọc được lịch sử hay gợi ý của khách thứ nhất. Kiểm tra bằng `PetOwnershipTest` và `RecommendationTest`.
2. Tạo ca và thử hai yêu cầu đặt cùng giờ. Kiểm tra giá, thời lượng, nhả toàn bộ ô khi hủy và chống đặt trùng qua `BookingDurationTest` và `MultiServiceBookingTest`.
3. Xác nhận, tiếp đón từng dịch vụ, bắt đầu bằng đúng nhân viên, hoàn tất và xem lại kết quả. Kiểm tra thêm trường hợp khách không đến. Xem `AppointmentLifecycleTest` và `VisitQueueTest`.
4. Thử thu tại quầy, chuyển khoản thiếu, đủ, lặp, hủy sau khi thu và ghi nhận hoàn. Kiểm tra hóa đơn, điểm và thống kê qua `BookingPaymentTest`, `OrderStatusTest`, `InvoiceTest` và `OwnerReportTest`. Đơn sản phẩm dùng `ShopTest` và `ProductPaymentTest`.
5. Kiểm tra nhắc lịch đã đổi hoặc hủy qua `BookingReminderIntegrationTest` và `NotificationFlowTest`. Thử hỏi lại lịch sử, chọn dịch vụ, xem nháp và gửi xác nhận lặp qua `BookingAgentTest` và `BookingChatTest`.

Các luồng ghi dữ liệu được kiểm tra theo từng lớp và nhóm tích hợp. Thư SMTP và sự kiện ngân hàng được mô phỏng. [Thử trên Android](mobile-qa.md) cần trình giả lập hoặc thiết bị riêng.

## Khách hàng giả lập cho trợ lý

[seed_ai_customers.py](../scripts/seed_ai_customers.py) dùng PostgreSQL của `backend-postgres` qua Docker Compose trên máy cục bộ. Chỉ chạy ở môi trường phát triển. Thử trước khi ghi bằng lệnh đầu, dùng lệnh thứ hai một lần trên cơ sở dữ liệu chưa có bộ mẫu. Nếu đã tạo, chỉ chạy lệnh cuối.

```powershell
py -3.11 scripts/seed_ai_customers.py
py -3.11 scripts/seed_ai_customers.py --apply
py -3.11 scripts/seed_ai_customers.py --verify
```

Tám tài khoản có địa chỉ từ `ai.demo.01@petcare.invalid` đến `ai.demo.08@petcare.invalid`. Mật khẩu ngẫu nhiên lưu trong `TAI_KHOAN_KIEM_THU_AI.local.txt` ngoài Git. Công cụ dùng `pgcrypto` để băm mật khẩu, gán duy nhất quyền `CUSTOMER` và không gửi email. Trùng email hoặc thiếu dữ liệu bắt buộc làm hủy giao dịch. Công cụ từ chối ghi đè tệp đăng nhập hiện có.

| Tài khoản | Hồ sơ | Số lượt mỗi bé | Thử hỏi |
|---|---|---:|---|
| 01, 02 | Bắp (chó), Mít (mèo) | 0 | Xem ghi nhận lần chăm sóc gần nhất |
| 03, 04 | Nâu (chó), Bơ (mèo) | 1 | Lần trước bé dùng dịch vụ gì? |
| 05, 06 | Bông (chó), Mây (mèo) | 2 | Xem lịch sử chăm sóc |
| 07, 08 | Sữa (chó), Mun (mèo) | 3 | Gợi ý sản phẩm trong 300.000 đồng |

Mười hai lượt hoàn tất mang nhãn `[DEMO AI]`, có ngày trước tháng hiện tại, giảm trọn giá trị, không giữ ô giờ, không tạo hóa đơn hay trả tiền. Hồ sơ và các lượt này vẫn xuất hiện trong danh sách dữ liệu cục bộ, làm tăng số thú cưng đang hoạt động. Lệnh kiểm tra đăng nhập từng tài khoản, đối chiếu lịch sử, câu trả lời của trợ lý, điểm lịch sử và ngân sách sản phẩm rồi đăng xuất. Khi tự thêm lịch sử hoặc đổi thông tin mẫu, kết quả có thể khác kỳ vọng ban đầu.

[Thuật toán gợi ý](recommendations.md) đọc các dịch vụ đã hoàn tất của từng bé khi nhận yêu cầu. V2 cập nhật trọng số riêng của bé theo phản hồi chủ động. Khảo sát tách biệt với phản hồi học sở thích và kho RAG. Xem [kiểm thử 6.1–6.5](recommendation-6.1-6.5.md).
