# PetCare Studio

<!-- impeccable:product-schema 1 -->

## Mục tiêu

PetCare Studio phục vụ khách nuôi chó, mèo tại một cơ sở chăm sóc. Khách xem giá và thời lượng trước khi chọn dịch vụ, đặt giờ, mua sản phẩm nhận tại quầy và xem lại lưu ý của nhân viên. Studio tập trung vào vệ sinh và làm đẹp. Câu hỏi về khám, kê đơn và tiêm phòng được tách khỏi luồng đặt dịch vụ.

## Người dùng

Web phục vụ [năm vai trò](README.md#năm-vai-trò-trên-web). Ứng dụng Expo dành cho khách hàng. Lễ tân tiếp đón và thu tiền, người chăm sóc xử lý dịch vụ được giao, chủ cơ sở quản lý hoạt động và quản trị viên quản lý quyền. Mã vai trò `VETERINARIAN` được giữ để tương thích với hệ thống phân quyền.

## Quy tắc sản phẩm

- Hiển thị giá niêm yết, thời lượng và thành phần gói. Loại dịch vụ trùng với gói. Tính lại khuyến mãi khi thay đổi lựa chọn.
- Đặt nhiều dịch vụ liên tiếp trong một buổi cho cùng một bé. Chỉ xác nhận sau khi xem lại. Khi hết chỗ, cho phép chọn giờ khác.
- Tách trạng thái xử lý dịch vụ khỏi trạng thái thu tiền. Khi cần hoàn tiền, nhân viên kiểm tra và lưu biên nhận sau khi hoàn bên ngoài hệ thống.
- Tách đơn hàng khỏi lịch hẹn. Khách mua riêng không cần hồ sơ thú cưng. Chỉ hiển thị điểm, lịch sử và nhận xét đã ghi nhận.
- Trợ lý dùng danh mục, lịch trống và hồ sơ của người đăng nhập. Gợi ý là bước tham khảo. Khách quyết định việc tạo lịch và thêm sản phẩm vào giỏ.
- Viết tiếng Việt ngắn gọn, gọi rõ tên hành động và nguyên nhân khi không thể tiếp tục. Giữ nhãn cho trường nhập, tiêu điểm bàn phím và mô tả bằng chữ cho mọi trạng thái.

Xem [quy chuẩn giao diện](DESIGN.md), [kiến trúc](docs/architecture.md) và [kịch bản kiểm thử](docs/kiem-thu.md).
