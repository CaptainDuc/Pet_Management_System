# Kiểm thử ứng dụng di động

Ứng dụng Expo dành cho khách hàng. Trên điện thoại, kết nối cùng mạng Wi-Fi với máy chạy Docker, làm theo [hướng dẫn Expo Go](../README.md#expo-go) và đăng nhập bằng tài khoản thử. Thư mục `mobile/android` không cần thiết cho các bước bên dưới.

Để kiểm tra mã nguồn và xuất gói Expo cho Android, iOS và web, chạy `py -3.11 scripts/run_checks.py --group clients` từ gốc dự án. Nhóm này kiểm tra cả phiên đăng nhập qua [check-remember-login.mjs](../scripts/check-remember-login.mjs). Xem [kịch bản toàn dự án](kiem-thu.md) để biết cách đọc kết quả. Cần mở ứng dụng để kiểm tra các thao tác trên màn hình.

## Danh sách kiểm tra

| Màn hình | Kết quả cần quan sát |
|---|---|
| Đăng nhập | Kiểm tra mật khẩu sai, ẩn và hiện mật khẩu, lưu phiên, khởi động lại và đăng xuất. |
| Hồ sơ → Đổi mật khẩu | Thử bỏ trống, nhập sai mật khẩu hiện tại và nhập lại không khớp. Lỗi phải hiện ngay trên nút lưu. Dùng tài khoản thử để đổi thành công, kiểm tra thông báo khi trở về hồ sơ, phiên đăng nhập và đăng nhập lại bằng mật khẩu mới. |
| Tổng quan | Tên, ảnh, lịch sắp tới, dịch vụ và ưu đãi đúng tài khoản. Thử khi chưa có thú cưng. |
| Hồ sơ | Thêm và sửa hồ sơ chó hoặc mèo, thử quyền chọn ảnh, hủy chỉnh sửa và tải lại. |
| Đặt lịch | Mở tab Lịch hẹn ở giữa 5 tab, chọn Đặt lịch mới ngay đầu danh sách. Thử cả lối tắt từ Tổng quan, hồ sơ thú cưng và ưu đãi. Kiểm tra nhiều dịch vụ, gói trùng, ngày hết chỗ, quay lại, đổi người phụ trách, áp mã và xác nhận một lần. |
| Tiến trình đặt lịch | Kiểm tra nhãn trợ năng của từng bước, chẳng hạn “Bước 1 trên 3, Dịch vụ”. Từ bước chọn giờ, quay lại Tổng quan và chọn “Xem tất cả dịch vụ chăm sóc”. Ứng dụng phải trở lại bước 1. |
| Lịch hẹn | Đối chiếu ba nhóm với [vòng đời lịch](appointment-lifecycle.md) trước và sau khi đưa ứng dụng về nền. Thử thay đổi từng dịch vụ. |
| Thanh toán và mua hàng | Đối chiếu giá và số còn thiếu. Thử giỏ hàng riêng và kèm lịch, trạng thái nhận hàng và hóa đơn trong môi trường thử. |
| Trợ lý | Gửi tin nhắn, mở bàn phím, xem nguồn, chọn giờ, xem nháp và gửi lại sau sự cố mạng. Xem [luồng hội thoại](mobile-ai-chat.md). |
| Thông báo | Đọc một hoặc tất cả, mở đúng lịch và kiểm tra số chưa đọc sau khi tải lại. |

Thử cỡ chữ lớn, màn hình hẹp, thanh điều hướng, nút quay lại và vùng chạm. Ghi rõ nền tảng, thiết bị và bước nào dùng dữ liệu mô phỏng.

## Android Emulator

Khởi động hệ thống Docker và mở trình giả lập đã có Expo Go. Chạy các lệnh sau từ gốc dự án trong PowerShell. Lệnh đầu bỏ địa chỉ Wi-Fi đã đặt cho điện thoại trong cửa sổ hiện tại để ứng dụng dùng Gateway mặc định `http://10.0.2.2:8000/api/v1`.

```powershell
Remove-Item Env:EXPO_PUBLIC_API_URL -ErrorAction SilentlyContinue
npm.cmd --prefix mobile run android
```

### Khi đăng nhập báo không kết nối được máy chủ

Trước tiên, mở [danh sách dịch vụ](http://127.0.0.1:8000/api/v1/services) trên máy chạy Docker. Nếu Gateway trả dữ liệu nhưng Expo Go trên giả lập vẫn không kết nối được qua `10.0.2.2`, thử chuyển tiếp cổng bằng ADB. Dừng Metro bằng Ctrl+C, rồi chạy từ gốc dự án. Nếu SDK nằm ở vị trí khác, sửa `ADB_PATH`. Thay `emulator-5556` bằng mã có trạng thái `device` trong kết quả lệnh `devices`.

```powershell
$env:ADB_PATH = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $env:ADB_PATH devices
$env:ANDROID_SERIAL = 'emulator-5556'
& $env:ADB_PATH -s $env:ANDROID_SERIAL reverse tcp:8000 tcp:8000
& $env:ADB_PATH -s $env:ANDROID_SERIAL reverse tcp:8089 tcp:8089
$env:EXPO_PUBLIC_API_URL = 'http://127.0.0.1:8000/api/v1'
npm.cmd --prefix mobile start -- --localhost --port 8089
```

Mở `exp://127.0.0.1:8089` trong Expo Go trên máy giả lập. Cổng 8089 phục vụ Metro, cổng 8000 chuyển yêu cầu API về máy chạy Docker. Cần chạy lại các lệnh `reverse` sau khi khởi động lại máy giả lập. Khi chuyển sang điện thoại qua Wi-Fi, đặt lại `EXPO_PUBLIC_API_URL` theo địa chỉ LAN của máy tính và khởi động Metro bằng `npm.cmd --prefix mobile start`.

### Kiểm thử giao diện qua ADB

Đăng nhập bằng tài khoản 08 trong [bộ khách hàng mô phỏng](kiem-thu.md), mở **Tổng quan** và giữ Metro chạy. Mở PowerShell thứ hai ở gốc dự án. Các bài tự động cần Android SDK Platform-Tools để điều khiển màn hình qua ADB. Dùng đường dẫn SDK và mã máy giả lập của bạn.

```powershell
$env:ADB_PATH = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $env:ADB_PATH devices
$env:ANDROID_SERIAL = 'emulator-5556'
$env:PETCARE_TEST_PET = 'Mun'
node scripts/check-mobile-android.cjs
node scripts/check-mobile-overview-android.cjs
node scripts/check-mobile-booking-android.cjs
```

Khi không đặt `PETCARE_TEST_PET`, bài đặt lịch dùng hồ sơ Milo. Cần dịch vụ Cạo lông vệ sinh và giờ trống vào ngày mai. Bài dừng trước khi gửi xác nhận. Tùy chọn `--write-check` của `check-mobile-android.cjs` tạo, sửa và xóa mềm hồ sơ E2E riêng. Nếu bị gián đoạn, chỉ dọn đúng hồ sơ vừa tạo. Mỗi lần chỉ chạy một kịch bản vì các lệnh cùng điều khiển màn hình và UIAutomator.
