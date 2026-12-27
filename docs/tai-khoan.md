# Tài khoản, xác thực và hồ sơ cá nhân

## Phiên đăng nhập và đăng xuất

Access token có thời hạn mặc định 15 phút. Mỗi lần đăng nhập tạo một phiên
riêng. Backend kiểm tra mã phiên `sid` trong JWT và trạng thái phiên trong
PostgreSQL trên từng yêu cầu. Làm mới token vẫn dùng cùng mã phiên.

- `POST /api/v1/auth/logout` thu hồi toàn bộ token của phiên hiện tại. Nếu
  access token đã hết hạn, ứng dụng có thể gửi `refreshToken` để đóng phiên đó.
- `logoutAll: true` cần access token hợp lệ và đóng các phiên trên mọi thiết bị
  của tài khoản. Đăng xuất thông thường giữ các thiết bị khác đăng nhập.
- Khi đăng xuất, trang quản trị đọc cặp token mới nhất trong bộ nhớ trình duyệt,
  kể cả khi một tab khác vừa làm mới phiên.
- Web xóa phiên, giỏ hàng, mã hội thoại và dữ liệu theo dõi gợi ý trong tab.
  Khi quay lại trang được lưu trong lịch sử, web khởi tạo lại phiên trước khi
  hiển thị dữ liệu cá nhân.
- Nếu mất kết nối lúc đăng xuất, hãy lưu ý cảnh báo trên trình duyệt. Việc
  xóa dữ liệu cục bộ vẫn hoạt động, nhưng máy chủ có thể chưa nhận yêu cầu.

## Đăng ký và quên mật khẩu

Đăng ký: nhập thông tin → Gửi mã xác nhận → nhập mã email → Xác nhận và tạo
tài khoản. Trước bước cuối, users chưa có tài khoản và chưa phát hành token.

Quên mật khẩu: nhập email → nhận mã → nhập mã và mật khẩu mới/xác nhận mật
khẩu → Xác nhận và đổi mật khẩu → đăng nhập lại. Trang không báo thành công
trước khi backend xử lý xong. Email không tồn tại nhận phản hồi chung, không
tạo tài khoản và không gửi thư tới địa chỉ đó.

Mã có 6 chữ số, hiệu lực 10 phút, chỉ dùng một lần, tối đa 5 lần nhập sai.
Gửi lại cách nhau ít nhất 60 giây, tối đa 5 lần gửi mỗi giờ cho từng email và
mục đích. Mỗi lần gửi có challengeId riêng: mã/challenge cũ không xác nhận
được một bản đăng ký đã bị thay thế. Mã đăng ký không dùng để đặt lại mật khẩu.
Mã và mật khẩu đăng ký tạm được băm BCrypt, không trả mã trong API hay log.
Bản đăng ký bỏ dở được dọn khi có yêu cầu mới sau 24 giờ.

Đặt lại mật khẩu thành công thu hồi refresh token và tăng credential_version. Core và
notification kiểm tra phiên hiện tại để từ chối access token cũ. Notification
cần core đang hoạt động để kiểm tra phiên; nếu core không liên lạc được, API
notification trả 503 thay vì chấp nhận phiên chưa xác minh.

| Yêu cầu POST dưới `/api/v1/auth` | Dữ liệu | Kết quả |
|---|---|---|
| `/register` | `fullName`, `email`, `password`, có thể thêm `phone` | 202, nhận `challengeId`, thời hạn và thời gian chờ gửi lại |
| `/register/resend` | `email` | 202, mã mới cho đăng ký đang chờ |
| `/register/verify` | `email`, `challengeId`, `code` | 201, tạo tài khoản `CUSTOMER` và cấp phiên |
| `/password/forgot` | `email` | 202, phản hồi chung |
| `/password/reset` | `email`, `challengeId`, `code`, `newPassword` | 200, đăng nhập lại với mật khẩu mới |

## Hồ sơ sau đăng nhập

Áp dụng cho khách hàng, quản trị viên, chủ cơ sở, lễ tân và nhân viên chăm sóc.
Đăng nhập, mở Bảng điều khiển > Hồ sơ cá nhân (Tài khoản trên điện thoại).

- Sửa họ tên và số điện thoại; có thể xóa số điện thoại đã lưu.
- Email đăng nhập cố định; API cũng không cho phép thay email, vai trò hoặc trạng thái qua thao tác sửa hồ sơ.
- Kéo thả ảnh hoặc nhấn chọn ảnh JPG/PNG/WebP tối đa 5 MB. Ảnh đại diện được thu nhỏ thành JPEG tối đa 256 px và lưu vào PostgreSQL cùng hồ sơ.
- Nhấn Lưu thông tin để lưu ảnh, họ tên và số điện thoại. Tên/ảnh trên thanh điều hướng cập nhật ngay.
- Đổi mật khẩu yêu cầu mật khẩu hiện tại đúng, mật khẩu mới từ 6 ký tự và xác nhận trùng khớp. Backend giới hạn mật khẩu mới tối đa 72 byte UTF-8 theo BCrypt.
- Sau khi đổi mật khẩu, trình duyệt hiện tại tiếp tục đăng nhập; phiên đăng nhập cũ mất hiệu lực.
- Quên mật khẩu hiện tại: dùng Quên mật khẩu tại trang đăng nhập và mã xác nhận gửi qua email.

### API đã xác thực

- PUT /api/v1/users/me: fullName, phone, avatarUrl.
- POST /api/v1/users/me/password: currentPassword, newPassword, confirmPassword.

## Cấu hình gửi thư

Core gọi `POST /internal/auth-email` của dịch vụ thông báo với `X-Internal-Key`. Lỗi gửi thư trả 503, vượt hạn mức trả 429. Cấu hình SMTP ở `.env`. Khi dùng Gmail, đặt `MAIL_HOST=smtp.gmail.com`, `MAIL_PORT=587`, `MAIL_SMTP_AUTH=true`, `MAIL_STARTTLS_ENABLE=true` và `MAIL_SSL_ENABLE=false`. Đặt `MAIL_USERNAME` và `MAIL_PASSWORD` cục bộ theo [hướng dẫn mật khẩu ứng dụng](https://support.google.com/accounts/answer/185833?hl=vi). Nếu khai báo `MAIL_FROM`, dùng địa chỉ gửi hợp lệ.

Sau khi chỉ thay cấu hình thư, chạy `docker compose up -d --no-deps --wait notification-service`. Không đưa mật khẩu, mã xác nhận hay mã đăng nhập vào Git hoặc nhật ký.

## Kiểm thử

`EmailVerificationTest`, `AuthEmailControllerTest` và `UserProfileTest` kiểm tra mã hết hạn, gửi lại, lỗi SMTP, đổi mật khẩu, thu hồi phiên và giới hạn chỉnh sửa hồ sơ bằng dữ liệu tạm. Phần gửi thư được mô phỏng.

Từ gốc dự án, chạy `py -3.11 scripts/run_checks.py --group browser` để kiểm tra chuyển hướng khách mở trợ lý tới trang đăng nhập, thông báo sai mật khẩu và đăng nhập theo vai trò. Bộ chạy tự mở trình duyệt tạm và không gửi thư. Xem [điều kiện kiểm thử](kiem-thu.md).

Nếu cần kiểm tra thủ công bằng hộp thư thử có thể truy cập, mở trình duyệt riêng hỗ trợ CDP ở cổng 9222, đặt biến `PETCARE_TEST_EMAIL` rồi chạy `node scripts/check-web-login.mjs --register --reset-password`. Lệnh này tạo tài khoản và gửi thư thật.
