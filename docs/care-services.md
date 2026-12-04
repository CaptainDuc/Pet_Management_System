# Danh mục dịch vụ kiểm thử hiện có

Danh sách dưới đây là dữ liệu demo hiện tại, chủ yếu gồm dịch vụ vệ sinh/grooming;
không phải danh mục dịch vụ thú y đã được xác nhận. Định hướng sản phẩm là đặt lịch dịch vụ chăm sóc tại cơ sở; phần khám chỉ lưu
kết luận ngắn và tiêm chủng do bác sĩ ghi nhận.
Danh mục dịch vụ y tế, tên gọi và giá cần do từng cơ sở cung cấp và xác nhận.

| Dịch vụ | Phút | Giá mẫu (đồng) |
|---|---:|---:|
| Tắm vệ sinh | 60 | 200.000 |
| Cắt tỉa tạo kiểu | 60 | 250.000 |
| Vệ sinh tai | 30 | 50.000 |
| Cắt móng | 30 | 50.000 |
| Cạo lông vệ sinh | 30 | 100.000 |
| Combo cơ bản | 90 | 200.000 |
| Combo đầy đủ | 120 | 300.000 |
| Combo cao cấp | 150 | 450.000 |

Đây là giá cố định để kiểm thử, chưa tính giá theo cân nặng/giống/độ dài lông.
Hai nhóm mới là **Chăm sóc cơ bản** và **Combo chăm sóc**. Dịch vụ DEMO khám thú cưng 30 phút đã được ngừng hiển thị. V14 thêm danh mục với ID cố định và không ghi đè danh mục đã có.

## Dùng ngay trên máy hiện tại

Đăng nhập khách hàng ở `http://localhost:3000/login`, thêm/chọn thú cưng rồi chọn
**Đặt lịch**. Chọn một trong tám dịch vụ và ngày từ **ngày mai** để thấy giờ trống.

Từ cập nhật 03/12/2026, backend bổ sung ca chuẩn **08:00–16:30** cho nhân viên
có vai trò `VETERINARIAN` đang hoạt động vào lúc khởi động và hàng ngày lúc
**00:05, giờ Việt Nam**. Cửa sổ gồm hôm nay và 13 ngày tiếp theo, khớp bộ chọn
14 ngày trên mobile. Nhờ chạy lúc khởi động, tắt Docker qua đêm không làm mất
các ca tương lai. Chỉ thêm ngày chưa có ca; giữ nguyên ca nghỉ, giờ làm đã sửa
và các ô đã đặt. Ngày xa hơn cần được cơ sở tạo lịch hoặc chờ cửa sổ này dịch tới.

Kiểm tra hồi quy: `StandardScheduleStartupTest` phát sự kiện ứng dụng sẵn sàng,
xác minh đủ 14 ngày, giữ ca tự chỉnh/ca nghỉ/ô đã đặt và không tạo trùng khi chạy lại.

### Dữ liệu lịch bổ sung cho tài khoản STAFF kiểm thử

Script bên dưới gán đủ tám kỹ năng và bổ sung ca 08:00–17:00 trong 14 ngày
tiếp theo cho nhân viên kiểm thử `staff.test@petcare.invalid`. Các ca đã có
được giữ nguyên. Tài khoản chỉ có những dữ liệu này sau khi chạy script.

Để bổ sung riêng lịch cho tài khoản STAFF này, hoặc trên máy local khác có cùng
bộ tài khoản kiểm thử, có thể chạy lại:

```powershell
Get-Content -Raw infrastructure/postgres/seed_care_test_schedule.sql | docker exec -i petcare-backend-postgres psql -U petcare -d petcare -v ON_ERROR_STOP=1
```

Lệnh chỉ bổ sung kỹ năng còn thiếu và ngày chưa có ca cho tài khoản STAFF kiểm
thử này. Không đổi quyền, mật khẩu, giá, lịch cũ hoặc mức kỹ năng đã gán. Với
nhân viên khác, dùng API quản lý nhân viên/lịch để gán dịch vụ và tạo ca tương ứng.

## Nhân viên chăm sóc nhận lịch theo kỹ năng

Nhân viên có hồ sơ hoạt động và tài khoản `ACTIVE` được nhận những dịch vụ đã
được quản trị viên gán trong kỹ năng. Quy tắc này áp dụng cho giờ khả dụng,
đặt lịch, phân công tự động và đổi người phụ trách khi đổi lịch. Gỡ kỹ năng
sẽ ngăn các yêu cầu nhận dịch vụ tiếp theo, không hủy các lịch đã có.

Quyền nhận dịch vụ hiện có của `VETERINARIAN` được giữ nguyên để tương thích.
Nhân viên chăm sóc vẫn cần ca làm được tạo riêng, ca đang mở và đủ các ô trống
liên tiếp cho toàn bộ thời lượng dịch vụ; gán kỹ năng không tự sinh ca làm.
Các API gán/gỡ kỹ năng yêu cầu quyền `staff:write`.

## Giữ đủ thời lượng khi đặt lịch

Client vẫn gửi `timeSlotId` đầu tiên cho mỗi dịch vụ. Backend chọn đủ các ô liên
tiếp trong cùng ca, cùng tài nguyên, khớp chính xác thời lượng. Ví dụ combo 150
phút bắt đầu lúc 08:00 giữ 5 ô 30 phút đến 10:30. Giờ trả về cho trình duyệt là
toàn bộ buổi hẹn, không phải chỉ ô đầu tiên.

Mọi ô được giữ nguyên tử theo cùng thứ tự khóa. Nếu một ô đã bị giữ, toàn bộ
giao dịch đặt lịch bị hoàn tác. Các mục dịch vụ chồng giờ trong cùng yêu cầu cũng
bị từ chối. Giá được tính một lần mỗi dịch vụ và chụp lại tại thời điểm đặt.

V13 lưu liên kết ô giờ trong `booking_item_slots`, bổ sung liên kết cho lịch
một ô đã có. Hủy lịch trả lại tất cả ô đã giữ. Thay thời lượng/giá danh mục sau
đó không thay khoảng giờ hoặc giá đã lưu trên lịch hẹn.

AI ưu tiên tên dịch vụ được nhắc trực tiếp trước các từ khóa chung: yêu cầu đặt
`Combo cao cấp` trả đúng dịch vụ 150 phút/450.000 đồng. Đây chỉ là đề xuất, người
dùng vẫn xác nhận trong quy trình đặt lịch. AI tư vấn từ mô hình vẫn cần key và
dữ liệu RAG như hướng dẫn trước.

## Xác minh

### Cập nhật lịch 03/12/2026

- `StandardScheduleStartupTest`: 1 kiểm thử qua, phát sự kiện khởi động thật của
  Spring context, xác minh 14 ngày, giữ ca chỉnh tay/ca nghỉ/ô đã đặt và chạy lại
  không sinh trùng.
- API Docker thật: cả 8 dịch vụ có giờ còn trống trong từng ngày **04–16/12**;
  phản hồi qua cổng mobile `8000` và web `3000` giống nhau. Bảy ca đã có được giữ
  nguyên; ca nghỉ 04/12 vẫn không trả giờ cho đúng nhân viên đó. Tổng 17 lịch hẹn
  và 8 ô đã đặt không thay đổi.
- Trình duyệt web hiển thị 17 giờ bắt đầu cho dịch vụ 30 phút ở 04/12, 05/12 và
  16/12. Android chọn được giờ thật ngày mai 04/12, đi tới bước xác nhận và Back
  giữ lựa chọn. Không gửi lịch mới trên database đang dùng.
- Giới hạn kiểm thử: `BookingDurationTest` cũ có 2/16 trường hợp qua, 14 trường
  hợp thất bại ngay khi tạo fixture `STAFF` vì API hiện chỉ nhận người cung cấp
  có vai trò `VETERINARIAN`. Một trường hợp thất bại đã được chạy lại trong bản
  sao không có listener khởi động và chỉ tạo 7 ngày, vẫn tái hiện cùng lỗi 0/4
  slot. Cần cập nhật bộ fixture/quy tắc cung cấp dịch vụ trong một thay đổi riêng;
  không coi bộ kiểm thử này là đã qua trong lượt sửa lịch.

### Cập nhật nhận lịch theo kỹ năng 03/12/2026

Sau khi mở điều kiện cung cấp dịch vụ cho nhân viên có kỹ năng được gán,
chạy lại bằng PostgreSQL/RabbitMQ Testcontainers riêng: **36/36 kiểm thử qua**,
gồm `BookingDurationTest` 16, `BookingTest` 16, `StaffAssignmentTest` 3 và
`StandardScheduleStartupTest` 1. Lỗi fixture STAFF 0/4 slot ghi ở đợt sửa lịch
phía trên đã được khắc phục; `BookingDurationTest` hiện qua đủ 16/16.
Kiểm thử mới xác nhận khách hàng không được gỡ kỹ năng, nhân viên mất kỹ năng
hoặc ngừng hoạt động không còn giờ khả dụng và không thể nhận lịch mới.
Backend Docker đã được build lại và đạt trạng thái healthy. Kiểm tra API thật
qua cả web `3000` và mobile `8000`: tám dịch vụ vẫn có giờ khả dụng ngày
04/12/2026 và trả cùng kết quả. Không tạo lịch hẹn trong database đang dùng.

### Kết quả ghi nhận ở các đợt trước

- 50 kiểm thử backend qua: mọi thời lượng 30/60/90/120/150 phút; giá một lần;
  giữ và trả đủ ô; khoảng trống; ô giữa đã đặt; hai yêu cầu đồng thời với giờ bắt
  đầu khác nhau nhưng chồng nhau; nhiều mục chồng giờ; đọc/hủy lịch cũ; danh mục;
  đề xuất AI đúng combo; chạy lại dữ liệu lịch không ghi đè ca cũ.
- 42/42 kiểm tra kết nối service/gateway/CORS qua sau cập nhật Docker.
- Trình duyệt kiểm tra danh mục thật, giờ trống thật 150 phút và tổng tạm tính
  450.000 đồng trên desktop/mobile. Không dùng phản hồi service/slot giả lập và
  không bấm xác nhận tạo lịch trong database đang dùng. Luồng tạo/hủy đã được
  kiểm tra bằng HTTP thật trong PostgreSQL Testcontainers riêng.

Chạy lại kiểm tra trình duyệt với Edge kiểm thử ở cổng 9222:

```powershell
node scripts/check-web-login.mjs http://localhost:3000 --register --customer-flow --care-services
```

Lệnh tạo tài khoản/hồ sơ tạm và in email để dọn sau. Bằng chứng nằm trong
`.impeccable/review/care-*.png`; không có thay đổi phong cách giao diện.
