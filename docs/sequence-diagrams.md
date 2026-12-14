# Trình tự xử lý nghiệp vụ

Các đường dẫn gọi từ web và ứng dụng đi qua [Gateway](api-contracts.md) với tiền tố `/api/v1`. Sơ đồ lược bớt bước chuyển tiếp này để tập trung vào những thay đổi được lưu.

## Đăng nhập và làm mới phiên

```mermaid
sequenceDiagram
    actor U as Người dùng
    participant C as Core
    participant D as PostgreSQL
    U->>C: POST /auth/login
    C->>D: Đối chiếu tài khoản và lưu bản băm mã làm mới
    C-->>U: accessToken và refreshToken
    U->>C: POST /auth/refresh
    C->>D: Khóa bản ghi theo bản băm
    alt Mã còn hiệu lực
        C->>D: Thu hồi mã cũ và lưu mã mới
        C-->>U: Cặp mã mới
    else Phát hiện dùng lại mã đã thu hồi
        C->>D: Thu hồi nhóm mã liên quan
        C-->>U: Từ chối yêu cầu
    end
```

## Ca làm, đặt lịch và khuyến mãi

```mermaid
sequenceDiagram
    actor M as Chủ cơ sở
    actor U as Khách hàng
    participant C as Core
    participant D as PostgreSQL
    M->>C: POST /schedules
    C->>D: Tạo ca và các ô giờ trong giờ làm
    U->>C: GET /schedules/slots/available
    C-->>U: Giờ còn đủ thời lượng và nhân sự
    opt Có mã khuyến mãi
        U->>C: POST /promotions/validate
        C-->>U: Kết quả tạm tính
    end
    U->>C: POST /bookings
    C->>D: Kiểm tra chủ hồ sơ, dịch vụ, giá, ưu đãi và khóa ô giờ
    alt Đủ chỗ
        C->>D: Lưu lịch, dịch vụ, các ô đã giữ, ưu đãi và sự kiện
        C-->>U: Mã lịch và tổng tiền
    else Giờ vừa được đặt
        C-->>U: Yêu cầu chọn lại giờ
    end
```

## Tiếp đón và ghi nhận chăm sóc

```mermaid
sequenceDiagram
    actor T as Lễ tân
    actor V as Người phụ trách
    participant C as Core
    actor U as Khách hàng
    T->>C: Xác nhận lịch và tiếp đón từng dịch vụ
    V->>C: Xem lịch được giao và lần chăm sóc trước
    V->>C: Bắt đầu khi đến giờ
    C->>C: Kiểm tra phân công và tiếp đón
    V->>C: Hoàn tất và ghi lưu ý
    C->>C: Cập nhật trạng thái chung theo từng dịch vụ
    U->>C: GET /pets/{id}/care-history
    C-->>U: Lịch sử đã hoàn tất của bé
```

## Chuyển khoản và thông báo

```mermaid
sequenceDiagram
    actor U as Khách hàng
    participant P as Thanh toán
    participant C as Core
    participant S as SePay
    participant Q as RabbitMQ
    participant N as Thông báo
    U->>P: POST /payments/create
    P->>C: Tra khoản phải thu và chủ sở hữu
    P-->>U: Mã đơn và thông tin VietQR
    S->>P: POST /webhooks/sepay
    P->>P: Xác thực và đối chiếu mã giao dịch
    opt Có khoản thu mới hợp lệ
        P->>Q: Phát sự kiện từ bảng chờ gửi
        Q->>C: Cập nhật tổng đã nhận
        C->>Q: Phát sự kiện nghiệp vụ
        Q->>N: Lưu thông báo
    end
    U->>P: GET /orders/{orderCode}/status
    P-->>U: Trạng thái đơn thanh toán
```

Trường hợp chuyển thiếu, chuyển dư, hủy sau khi trả và hoàn tiền được mô tả trong [hướng dẫn đối soát](payments.md). [Đơn sản phẩm](pet-shop.md) có trạng thái riêng.

## Hội thoại đặt lịch

```mermaid
sequenceDiagram
    actor U as Khách hàng
    participant C as Core
    participant A as Agent
    participant R as Dịch vụ gợi ý hoặc RAG
    U->>C: POST /ai/booking-chat
    opt Cần mô hình chọn công cụ
        C->>A: POST /step
        A-->>C: Đề nghị gọi công cụ
    end
    opt Cần xếp hạng hoặc tài liệu
        C->>R: Gửi đặc trưng hoặc câu hỏi
        R-->>C: Phương án hoặc câu trả lời có nguồn
    end
    C->>C: Kiểm tra hồ sơ, danh mục và giờ trống
    C-->>U: Hiển thị bản nháp khi đủ thông tin
    U->>C: Xác nhận bản nháp
    C->>C: Kiểm tra phiên bản, giá, giờ và chống tạo trùng
    C-->>U: Trả mã lịch hoặc yêu cầu chọn lại
```
