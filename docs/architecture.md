# Kiến trúc PetCare Studio

Khách hàng dùng web hoặc ứng dụng Expo. Nhân viên, chủ cơ sở và quản trị viên dùng web. Hệ thống vận hành tại một cơ sở. Core quản lý nghiệp vụ, hai dịch vụ độc lập phụ trách thanh toán và thông báo. [Docker Compose](../docker-compose.yml) khai báo 14 thành phần.

```mermaid
flowchart LR
    W[Web React qua Nginx] --> G[API Gateway]
    M[Ứng dụng Expo] --> G
    G --> C[Core]
    G --> P[Thanh toán]
    G --> N[Thông báo]
    C --> DB[(PostgreSQL Core)]
    C --> R[(Redis)]
    C --> A[Agent]
    C --> K[RAG]
    K --> D[(pet_rag)]
    C --> S[Gợi ý]
    C -->|Mã xác nhận| N
    P -->|Tra số tiền| C
    P --> DP[(PostgreSQL thanh toán)]
    N --> DN[(PostgreSQL thông báo)]
    N -->|Thư xác thực và nhắc lịch| E[SMTP]
    C --> Q[RabbitMQ]
    P --> Q
    Q --> C
    Q --> N
```

## Thành phần và cổng mặc định

| Thành phần | Cổng | Trách nhiệm |
|---|---|---|
| `web` | 80, 3000 | Nginx phục vụ bản dựng React/Vite và chuyển tiếp `/api/v1`. Ứng dụng di động khởi động riêng. |
| `api-gateway` | 8000 | Spring Cloud Gateway phân tuyến theo [cấu hình](../services/api-gateway/src/main/resources/application.yml). |
| `backend` | 8080 | Java 21, Spring Boot, xác thực, hồ sơ, ca làm, lịch, hóa đơn, cửa hàng, điểm, báo cáo và điều phối hội thoại. |
| `payment-service` | 8082 | Tạo yêu cầu VietQR, nhận thông báo SePay, đối chiếu giao dịch và phát sự kiện. |
| `notification-service` | 8083 | Nhận sự kiện, lưu thông báo và gửi thư qua SMTP. |
| `backend-postgres` | 5432 | Cơ sở dữ liệu `petcare` và kho riêng `pet_rag` dùng pgvector. |
| `payment-postgres`, `notification-postgres` | 5433, 5434 | Lưu `petcare_payment` và `petcare_notification`. Ba máy chủ PostgreSQL đều dùng cổng nội bộ 5432. |
| `redis` | 6379 | Trạng thái tạm của hội thoại. |
| `rabbitmq` | 5672, 15672 | Chuyển sự kiện và cung cấp giao diện quản trị. |
| `ai-agent` | 8001 nội bộ | Mô hình chọn công cụ, Core kiểm tra quyền và thực thi. |
| `ai-rag` | 8002 nội bộ | Chọn tài liệu có nguồn từ danh mục hoặc chỉ mục vector. |
| `ai-vision` | 8003 | Chưa có mô hình ảnh. `GET /health` trả `disabled`, `POST /analyze` trả 503. |
| `ai-recommendation` | 8004 nội bộ | Xếp hạng dịch vụ theo ràng buộc và lịch sử, lọc sản phẩm theo hồ sơ. |

## Quyền và dữ liệu

Core xác thực JWT, phân biệt mã truy cập và mã làm mới. Quyền đi từ `users` qua `user_roles`, `roles`, `role_permissions` tới `permissions`. Các phương thức có thể kiểm tra thêm người sở hữu hồ sơ hoặc người được phân công. Các API nội bộ có cơ chế xác thực riêng. Khóa cấu hình chỉ nằm phía máy chủ.

Mỗi dịch vụ Java có dữ liệu riêng và quản lý thay đổi bằng Flyway. Định danh dùng giữa các dịch vụ là tham chiếu logic. Khi thay đổi cấu trúc, thêm phiên bản mới và giữ nguyên phiên bản đã áp dụng. Xem [sơ đồ dữ liệu](erd.md) và [hướng dẫn nâng cấp dịch vụ thanh toán](flyway-baseline-payment-service.md).

## Tính nhất quán

Core giữ các ô 15 phút đủ thời lượng khi đặt. Việc nhả ô do hủy lịch độc lập với đối soát tiền. Dịch vụ phát sự kiện lưu nội dung cần gửi cùng giao dịch nghiệp vụ rồi chuyển qua RabbitMQ. Bên nhận xử lý được sự kiện gửi lặp. [Thanh toán](payments.md) đối chiếu tổng tiền nhận theo mã đơn. [Thông báo](notifications.md) kiểm tra lại phiên bản lịch trước khi gửi nhắc.

`LoyaltyService` tính điểm từ lịch đã hoàn tất và trả đủ cùng đơn sản phẩm đã trả đủ. Xem mức hiện hành qua `GET /api/v1/loyalty/tiers`. Các ngưỡng Đồng, Bạc, Vàng, Bạch kim và Kim cương lần lượt là 50, 100, 200, 300 và 500 điểm.

Xem [danh mục API](api-contracts.md), [sơ đồ trình tự](sequence-diagrams.md) và [cách kiểm thử](kiem-thu.md).
