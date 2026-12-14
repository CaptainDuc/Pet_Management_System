# Dịch vụ chăm sóc tại cơ sở

Các bảng dưới là giá và thời lượng mẫu. Danh mục đang mở bán lấy từ `GET /api/v1/services`. Chủ cơ sở cập nhật giá, thời lượng và thành phần combo trong **Dịch vụ & bảng giá**.

| Chăm sóc cơ bản | Phút | Giá (đồng) |
|---|---:|---:|
| Tắm vệ sinh | 60 | 200.000 |
| Cắt tỉa tạo kiểu | 60 | 250.000 |
| Cắt móng | 30 | 50.000 |
| Cạo lông vệ sinh | 30 | 100.000 |
| Vệ sinh & nhổ lông tai | 15 | 50.000 |
| Cắt & mài dũa móng | 15 | 40.000 |
| Cạo vệ sinh bàn chân, bụng & hậu môn | 15 | 60.000 |
| Vắt tuyến hôi chuyên sâu | 15 | 50.000 |
| Vệ sinh răng miệng | 15 | 60.000 |
| Chải lông & gỡ rối | 30 | 90.000 |

| Chăm sóc combo | Phút | Giá (đồng) |
|---|---:|---:|
| Combo cơ bản | 90 | 200.000 |
| Combo đầy đủ | 120 | 300.000 |
| Combo cao cấp | 150 | 450.000 |
| Combo vệ sinh toàn diện | 45 | 150.000 |
| Combo tắm & vệ sinh trọn gói | 75 | 280.000 |

Combo vệ sinh toàn diện gồm vệ sinh & nhổ lông tai, cắt & mài dũa móng, cạo vệ sinh bàn chân, bụng & hậu môn và vắt tuyến hôi chuyên sâu. Combo tắm & vệ sinh trọn gói thêm bước **Tắm vệ sinh**. Khi chọn một trong hai combo, hệ thống cũng chặn chọn thêm **Cắt móng** và **Cạo lông vệ sinh** vì đã có bước tương ứng.

API dịch vụ trả về `includedServiceIds` để hiển thị và chỉnh sửa thành phần combo. Trường `coveredServiceIds` dùng khi đặt lịch, bao gồm cả các dịch vụ lẻ tương đương đã được combo thực hiện.

## Giờ phục vụ và đặt lịch

Cơ sở tiếp nhận dịch vụ từ **08:00 đến 11:30** và **13:00 đến 16:30**, theo giờ Việt Nam. Khung đặt lịch mới dài 15 phút. Mỗi lượt liên tiếp phải hoàn thành trong cùng một buổi. Ví dụ, combo 45 phút có thể bắt đầu lúc 10:45 hoặc 15:45, kết thúc đúng giờ nghỉ.

Trên web, app hoặc tại quầy, chọn một hay nhiều dịch vụ cho cùng một thú cưng. Hệ thống tìm một nhân viên đủ kỹ năng, có ca mở và có đủ thời gian liên tiếp cho cả lượt. Khi chọn combo, các món đã bao gồm được bỏ khỏi lựa chọn lẻ. Đặt lịch giữ giá và khoảng thời gian từng món; hủy lịch nhả các ô đã giữ.

## Nhân sự và ca làm việc

Trong mục **Nhân sự**, mở **Dịch vụ phụ trách** để gán hoặc gỡ dịch vụ cho nhân viên chăm sóc. Nhân viên có vai trò `VETERINARIAN` được nhận mọi dịch vụ trong ca của mình. Tạo ca sáng, chiều hoặc cả ngày ở **Ca làm việc**. Ca cả ngày tự bỏ khoảng nghỉ trưa. Lịch đã đặt được giữ để tra cứu, tiếp đón hoặc đổi sang giờ phù hợp.

Từ cập nhật 03/12/2026, backend bổ sung ca chuẩn **08:00–16:30** cho nhân viên
có vai trò `VETERINARIAN` đang hoạt động vào lúc khởi động và hàng ngày lúc
**00:05, giờ Việt Nam**. Cửa sổ gồm hôm nay và 13 ngày tiếp theo, khớp bộ chọn
14 ngày trên mobile. Nhờ chạy lúc khởi động, tắt Docker qua đêm không làm mất
các ca tương lai. Chỉ thêm ngày chưa có ca; giữ nguyên ca nghỉ, giờ làm đã sửa
và các ô đã đặt. Ngày xa hơn cần được cơ sở tạo lịch hoặc chờ cửa sổ này dịch tới.

Kiểm tra hồi quy: `StandardScheduleStartupTest` phát sự kiện ứng dụng sẵn sàng,
xác minh đủ 14 ngày, giữ ca tự chỉnh/ca nghỉ/ô đã đặt và không tạo trùng khi chạy lại.

### Dữ liệu lịch bổ sung cho tài khoản STAFF kiểm thử

Script bên dưới gán các kỹ năng chăm sóc đang mở và bổ sung ca 08:00–16:30 trong 14 ngày
tiếp theo cho nhân viên kiểm thử `staff.test@petcare.invalid`. Các ca đã có
được giữ nguyên. Tài khoản chỉ có những dữ liệu này sau khi chạy script.

Để bổ sung riêng lịch cho tài khoản STAFF này, hoặc trên máy local khác có cùng
bộ tài khoản kiểm thử, có thể chạy lại:

```powershell
Get-Content -Raw infrastructure/postgres/seed_care_test_schedule.sql | docker exec -i petcare-backend-postgres psql -U petcare -d petcare -v ON_ERROR_STOP=1
```

Lệnh chỉ bổ sung kỹ năng còn thiếu và ngày chưa có ca cho tài khoản STAFF kiểm
thử này. Không đổi quyền, mật khẩu, giá, lịch cũ hoặc mức kỹ năng đã gán. Với
nhân viên khác, dùng màn Nhân sự và Ca làm việc để gán dịch vụ và tạo ca tương ứng.
