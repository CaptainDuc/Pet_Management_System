# Kiểm tra mobile

## Phân nhóm lịch hẹn — 03/12/2026

Mobile dùng ba mục giống web: **Sắp tới**, **Đang diễn ra**, **Lịch sử**, kèm số
lượng. Mỗi mục xếp theo `createdAt` giảm dần; lịch vừa đặt không bị đẩy xuống bởi
giờ hẹn gần/xa. Sau khi đặt thành công, mở Sắp tới và cuộn lên đầu dù trước đó
đang ở Lịch sử hoặc chi tiết một lịch khác.

Phân nhóm xét toàn bộ dịch vụ: bắt đầu sớm nhất và kết thúc muộn nhất. Các lịch
hoàn tất/hủy/vắng mặt và lịch đã qua giờ kết thúc thuộc Lịch sử; không sửa trạng
thái nghiệp vụ thành Hoàn tất. Danh sách đọc đủ các trang API, cập nhật đồng hồ
mỗi 10 giây khi đang mở và làm mới khi ứng dụng trở lại hoạt động. Có kéo xuống
để tải lại; lịch quá giờ không hiển thị thao tác đổi/hủy.

- `node scripts/check-mobile-appointments.mjs`: qua thứ tự mới tạo, ranh giới
  bắt đầu/kết thúc, nhiều dịch vụ, múi giờ, trạng thái kết thúc, dữ liệu thiếu
  và hạn đổi/hủy 30 phút.
- Expo web: 55 bản ghi giả lập ở hai trang, kiểm tra chuyển nhóm khi thời gian
  kết thúc trôi qua ngay lúc màn hình mở, lịch xác nhận cũ vào Lịch sử, và đặt
  thành công quay từ Lịch sử về Sắp tới với bản ghi mới đứng đầu. Request tạo
  lịch được chặn và trả dữ liệu giả lập; không ghi lịch vào database.
- Android emulator: ba mục và trạng thái chọn hoạt động, mở chi tiết trong
  Lịch sử không có thao tác đổi/hủy. Đây là dữ liệu thật đang đọc từ API;
  không tạo, hủy hoặc cập nhật lịch hẹn để kiểm tra giao diện.
- Đã chụp và kiểm tra ba tab ở cỡ chữ native 1.0/1.3; trả về cỡ chữ ban đầu.
  Export Android/web và bộ kiểm tra phiên đăng nhập vẫn qua.
- Rà soát cuối: **disposition: ship** trong phạm vi tám ảnh native/giả lập đã
  cung cấp cho thay đổi phân nhóm lịch hẹn.
- Ảnh kiểm tra giả lập ghi rõ `[TEST]`, tên `appointments-*-synthetic.png` trong
  `.impeccable/review/`; ảnh native thật có tiền tố `android-check-appointments-`.

Đây là thay đổi mobile; không đổi quy tắc sắp xếp hiện có của web hoặc dữ liệu
lịch hẹn trên backend.

## Cập nhật giao diện — 03/12/2026

Áp dụng phong cách bản tham khảo `C:/Study/HDV/untitled` cho Expo bằng thành phần
native: thẻ chào navy với CTA trắng, lịch sắp tới, hai thẻ thú cưng, ba dịch vụ thật
có giá/thời lượng, rồi ưu đãi/thành viên. Thanh điều hướng giữ vùng an toàn, chữ
12sp và nút cộng đặt lịch ở giữa. Các mục sức khỏe mở rộng, điểm sức khỏe phần trăm,
VIP giả định và lưới thống kê chi tiêu không được đưa vào trang chủ.

Kiểm tra Android: bấm dịch vụ trang chủ chọn đúng dịch vụ API trong bước đầu đặt
lịch; kiểm tra lại màn hình thú cưng, form bắt buộc, điều hướng, lịch sử, hồ sơ,
thành viên, ưu đãi, hóa đơn và thông báo. Bộ kiểm tra phiên và Chó/Mèo vẫn qua.
Expo web ở 390/320px không tràn ngang; shortcut dịch vụ chọn đúng và không có lỗi
JavaScript. Export Android/web hoàn tất. Không tạo lịch hoặc sửa hồ sơ trong lượt
kiểm tra giao diện này.

Nút đặt lịch và “Xem tất cả” dịch vụ trên trang chủ mở bước chọn dịch vụ, kể cả
khi trước đó đang xem bước chọn giờ; giờ cũ được bỏ chọn. Cỡ chữ native 1.3 đã
được kiểm tra cho Tổng quan, danh sách dịch vụ và dịch vụ chọn sẵn, rồi trả về
cỡ chữ ban đầu. Rà soát giao diện xác nhận **disposition: ship** cho các ảnh
native và Expo web được cung cấp trong lượt tinh chỉnh này.

Ảnh bổ sung: `.impeccable/review/android-check-overview-*.png` và
`.impeccable/review/mobile-style-*.png`. Lệnh kiểm tra shortcut:
`node scripts/check-mobile-overview-android.cjs`.

## Kết quả chức năng — 02/12/2026

Phạm vi: ứng dụng Expo dành cho CUSTOMER, dùng API của Docker đang chạy.
Giao diện giữ navy/sky/peach, Fira Sans/Nunito Sans, nền sáng và thẻ bo tròn;
tham khảo phong cách web, ưu tiên đặt lịch và thông tin chăm sóc cơ bản.

## Đã kiểm tra

| Chức năng | Môi trường và kết quả |
| --- | --- |
| Tổng quan, điều hướng 5 tab | Android emulator: mở được; CTA đặt lịch và lịch sắp tới nằm trước danh sách thú cưng rút gọn. |
| Thú cưng | Android: chặn tên trống; Chó/Mèo chọn loại trừ nhau; tạo, sửa và xóa hồ sơ E2E thành công. |
| Đặt lịch từ hồ sơ bé | Android: đúng bé được chọn sẵn. |
| Ba bước đặt lịch | Android: chọn dịch vụ/giá thật, giờ trống thật, tới xác nhận; Back giữ giờ đã chọn. Không gửi lịch trên tài khoản đang mở trong emulator. |
| Gửi/đổi/hủy lịch | Giao diện Expo web gửi lịch qua API thật bằng tài khoản kiểm thử; API đổi sang slot khác và hủy thành công. Chưa kiểm tra nút đổi/hủy trên Android bằng một lịch thử. |
| Lịch hẹn | Android: mở danh sách và chuyển sang Lịch sử; ảnh chụp cuối kiểm tra đúng tab đang chọn. |
| Hồ sơ | Android: giao diện chỉnh sửa/đổi mật khẩu thu gọn; Expo web kiểm tra tên trống, mật khẩu không hợp lệ và bỏ chỉnh sửa. Không đổi thông tin/mật khẩu của người dùng. |
| Ưu đãi, thành viên, hóa đơn, thông báo | Android: mở màn hình và tải dữ liệu/trạng thái trống. Chưa kiểm tra đổi điểm, PDF/chia sẻ hay push nền. |
| Ghi nhớ đăng nhập | Expo web: bật/tắt, tải lại, đăng xuất và từ chối STAFF. Android: phiên khách hàng khôi phục sau khi đóng/mở tiến trình. Kiểm tra logic riêng bao gồm iOS, web, Android, token hết hạn và phản hồi đến muộn. |
| Thanh toán | Expo web: thiếu bookingId hiển thị lỗi, không tải vô hạn; lịch đã hủy không có nút tạo VietQR. Chưa chuyển tiền hoặc kiểm tra đối soát ngân hàng. |
| Hiển thị | Android phone 1344×2992, khoảng 448 dp; chụp Tổng quan/Đặt lịch/Hồ sơ ở cỡ chữ 1.0 và 1.3, trả về 1.0. Expo web đăng nhập ở chiều rộng 320/390. |
| Build | Expo export Android và web thành công; tiến trình Android cuối không ghi lỗi ReactNativeJS/AndroidRuntime. |

Ảnh native nằm trong `.impeccable/review/android-check-*.png` (không phải ảnh
trình duyệt). Tài khoản emulator được giữ phiên; các hồ sơ E2E đã được xóa mềm,
lịch E2E của tài khoản kiểm thử đã hủy. Hồ sơ thú cưng có sẵn không bị sửa.

Emulator từng mất focus cửa sổ sau thời gian gián đoạn, khiến thao tác không tới
ứng dụng. Đã khởi động lại Android và chạy lại các kiểm tra native nêu trên.
Chưa kiểm tra trên điện thoại thật, iPhone, gửi email OTP hoặc giao dịch thật.

Rà soát giao diện cuối: **disposition: ship** trên 11 ảnh native phone đã cung cấp,
bao gồm ba bước đặt lịch và Tổng quan/Đặt lịch/Hồ sơ ở cỡ chữ 1.3. Kết luận này
không bao gồm tablet, iOS, thiết bị thật hoặc các trạng thái bàn phím chưa chụp.

## Chạy lại

Từ thư mục gốc, với Docker, Metro và emulator đã mở app bằng CUSTOMER:

```powershell
node scripts/check-mobile-android.cjs
node scripts/check-mobile-android.cjs --write-check
node scripts/check-mobile-booking-android.cjs
node scripts/check-remember-login.mjs
node scripts/check-mobile-presentation.mjs
node scripts/check-pet-species.mjs
```

Bài kiểm tra đặt lịch native dùng hồ sơ Milo, dịch vụ Cạo lông vệ sinh và slot
trống vào ngày mai; cần dữ liệu lịch làm việc tương ứng. `--write-check` chỉ sửa
hồ sơ có tên E2E do chính lượt chạy tạo. Nếu emulator gián đoạn giữa lượt ghi,
kiểm tra và dọn đúng hồ sơ E2E trước khi chạy lại. Chỉ chạy một script native
tại một thời điểm vì chúng cùng điều khiển màn hình và UIAutomator.

Lệnh cũ `node mobile/scripts/check-token-storage.cjs` gọi lại bộ kiểm tra phiên
chung, không cần cài thêm Babel plugin.
