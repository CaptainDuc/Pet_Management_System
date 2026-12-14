# Kiểm thử ứng dụng di động

Ứng dụng Expo dành cho khách hàng. Dùng tài khoản giả lập, kiểm tra URL của Gateway theo [hướng dẫn khởi động](../README.md). Kiểm tra bản dựng và các quy tắc dùng chung bằng [kịch bản toàn dự án](kiem-thu.md). Kiểm tra trên trình giả lập tách riêng khỏi thử nghiệm phần cứng.

## Danh sách kiểm tra

| Màn hình | Kết quả cần quan sát |
|---|---|
| Đăng nhập | Kiểm tra mật khẩu sai, ẩn và hiện mật khẩu, lưu phiên, khởi động lại và đăng xuất. |
| Hồ sơ → Đổi mật khẩu | Thử bỏ trống, nhập sai mật khẩu hiện tại và nhập lại không khớp. Lỗi phải hiện ngay trên nút lưu. Dùng tài khoản thử để đổi thành công, kiểm tra thông báo khi trở về hồ sơ, phiên đăng nhập và đăng nhập lại bằng mật khẩu mới. |
| Tổng quan | Tên, ảnh, lịch sắp tới, dịch vụ và ưu đãi đúng tài khoản. Thử khi chưa có thú cưng. |
| Hồ sơ | Thêm và sửa hồ sơ chó hoặc mèo, thử quyền chọn ảnh, hủy chỉnh sửa và tải lại. |
| Đặt lịch | Mở tab Lịch hẹn ở giữa 5 tab, chọn Đặt lịch mới ngay đầu danh sách. Thử cả lối tắt từ Tổng quan, hồ sơ thú cưng và ưu đãi. Kiểm tra nhiều dịch vụ, gói trùng, ngày hết chỗ, quay lại, đổi người phụ trách, áp mã và xác nhận một lần. |
| Lịch hẹn | Đối chiếu ba nhóm với [vòng đời lịch](appointment-lifecycle.md) trước và sau khi đưa ứng dụng về nền. Thử thay đổi từng dịch vụ. |
| Thanh toán và mua hàng | Đối chiếu giá và số còn thiếu. Thử giỏ hàng riêng và kèm lịch, trạng thái nhận hàng và hóa đơn trong môi trường thử. |
| Trợ lý | Gửi tin nhắn, mở bàn phím, xem nguồn, chọn giờ, xem nháp và gửi lại sau sự cố mạng. Xem [luồng hội thoại](mobile-ai-chat.md). |
| Thông báo | Đọc một hoặc tất cả, mở đúng lịch và kiểm tra số chưa đọc sau khi tải lại. |

Thử cỡ chữ lớn, màn hình hẹp, thanh điều hướng, nút quay lại và vùng chạm. Ghi rõ nền tảng, thiết bị và bước nào dùng dữ liệu mô phỏng.

## Chạy trên Android

Khởi động Docker, Metro và trình giả lập, mở ứng dụng và đăng nhập bằng tài khoản khách hàng. Chạy lần lượt từ gốc dự án. Ví dụ dùng tài khoản 08 trong [bộ khách hàng mô phỏng](kiem-thu.md). Đặt `ANDROID_SERIAL` theo kết quả `adb devices`.

```powershell
$env:ANDROID_SERIAL = 'emulator-5556'
$env:PETCARE_TEST_PET = 'Mun'
node scripts/check-mobile-android.cjs
node scripts/check-mobile-overview-android.cjs
node scripts/check-mobile-booking-android.cjs
```

Khi không đặt `PETCARE_TEST_PET`, bài đặt lịch dùng hồ sơ Milo. Cần dịch vụ Cạo lông vệ sinh và giờ trống vào ngày mai. Bài dừng trước khi gửi xác nhận. Tùy chọn `--write-check` của `check-mobile-android.cjs` tạo, sửa và xóa mềm hồ sơ E2E riêng. Nếu bị gián đoạn, chỉ dọn đúng hồ sơ vừa tạo. Mỗi lần chỉ chạy một kịch bản vì các lệnh cùng điều khiển màn hình và UIAutomator.
