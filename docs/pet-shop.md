# Pet Shop và nhận hàng tại phòng khám

Pet Shop chạy trong Core Backend. Sản phẩm không chiếm khung giờ. Đơn mua riêng có thể để trống cả bé và lịch hẹn. Đơn mua kèm tham chiếu một lịch của chính khách đang ở trạng thái PENDING, CONFIRMED hoặc IN_PROGRESS. Nếu chọn lịch, hệ thống lấy bé từ lịch và từ chối hồ sơ không khớp. Hủy lịch hoặc hoàn tất dịch vụ không thay đổi trạng thái đơn sản phẩm.

## Cập nhật bản chạy Docker Compose

Flyway của Core áp dụng V44 cho năm bảng mới và trường `pets.allergies`, sau đó V45 nạp 40 sản phẩm và 126 biến thể mẫu. V46 mở lại các lựa chọn từng bị đánh dấu hết hàng trên sản phẩm đang kinh doanh. Payment V5 thêm `orders.product_order_id` và bảo đảm chỉ có một yêu cầu thanh toán đang mở hoặc đã trả cho mỗi đơn sản phẩm. Không sửa migration đã áp dụng và không cần xóa volume.

Cửa hàng không quản lý tồn kho. Khách có thể mua mọi quy cách đang bán. Cả sản phẩm và biến thể phải bật **Đang kinh doanh** để xuất hiện trong cửa hàng, giỏ hàng hợp lệ và gợi ý của trợ lý. API vẫn trả `available` cho ứng dụng cũ, tính theo trạng thái kinh doanh. Khi lưu biến thể, hệ thống bỏ qua giá trị `available` do ứng dụng gửi.

Với các dịch vụ nền đã chạy, từ thư mục gốc có thể cập nhật bốn thành phần bằng lệnh sau. Lệnh sẽ thay thế các container tương ứng và chạy migration trên database được cấu hình.

```powershell
docker compose up -d --build --no-deps backend payment-service ai-recommendation ai-agent web
```

Giá và nhãn thành phần trong dữ liệu demo chỉ dùng để kiểm thử. Trước khi mở bán thực tế, OWNER cần kiểm tra từng sản phẩm, thành phần và bảng size. Đường dẫn ảnh là tùy chọn. Danh mục gồm Đồ ăn, Quần áo và Vệ sinh & chăm sóc.

## Kịch bản kiểm thử thủ công

1. OWNER mở **Cửa hàng & nhận hàng**. Thử thêm sản phẩm và ít nhất một biến thể có SKU riêng và giá bán. Với quần áo cần giới hạn cân nặng. Bỏ chọn **Đang kinh doanh** để ngừng bán một biến thể hoặc cả sản phẩm.
2. CUSTOMER vào **Cửa hàng** từ menu hoặc `/dashboard?tab=shop`. Chọn **Mua riêng**, không chọn bé, thêm món vào giỏ và đặt hàng. Đơn chuyển sang PENDING. Kiểm tra chưa có nút VietQR.
3. STAFF mở **Đơn hàng tại quầy**, tra mã nhận và kiểm tra thông tin đơn. **Xác nhận đơn** chuyển đơn sang CONFIRMED. Có thể hủy khi chưa nhận tiền. Hệ thống không tự hết hạn đơn.
4. CUSTOMER mở **Đơn của tôi**, chọn **Thanh toán VietQR**. Trang tự cập nhật sau khoảng 15 giây hoặc khi bấm **Cập nhật**. Sử dụng môi trường thanh toán thử khi demo. Chuyển thiếu chỉ hiển thị số tiền còn lại. Khi nhận đủ, đơn chuyển sang READY_FOR_PICKUP và tích một điểm cho mỗi 10.000 đồng tròn của đơn.
5. STAFF so mã nhận và hàng đã chuẩn bị, giao hàng rồi bấm **Xác nhận đã giao**. Đơn chuyển sang COMPLETED. Thao tác lặp bị từ chối.
6. Thử mua kèm qua **Lịch hẹn → Mua kèm**. Giỏ hàng cho phép chọn lịch theo mã và giờ hẹn. Khi nhận hàng, nhân viên tra tên, số điện thoại hoặc mã nhận của khách. STAFF có thể mở các đơn liên kết từ bảng lịch hẹn. Tiền dịch vụ và sản phẩm dùng hai giao dịch riêng.

## Ứng dụng Expo cho khách hàng

- Vào **Cửa hàng** để mua riêng hoặc chọn **Mua kèm** khi xem một lịch hẹn. Để so sánh nhiều phương án trước khi đặt, nhắn tổng ngân sách và nhu cầu trong **Trợ lý PetCare**.
- Bấm vào sản phẩm để mở mô tả và chọn biến thể. Giỏ hàng lưu trên thiết bị theo tài khoản. Web và mobile dùng chung danh mục, hồ sơ bé và đơn đã đặt. Giỏ chưa đặt không đồng bộ giữa thiết bị.
- Mở **Đơn của tôi** để kiểm tra mã nhận, hủy đơn chưa trả tiền hoặc mở VietQR cho đơn đã xác nhận. Khi đang xem mã, ứng dụng kiểm tra lại sau mỗi 5 giây và khi quay lại từ ứng dụng ngân hàng.
- Nhập các thành phần dị ứng riêng trong **Thú cưng → Chỉnh sửa hồ sơ**. Quần áo ngoài khoảng cân nặng bị loại khỏi gợi ý. Khi tự mua, khách chọn size theo khoảng cân nặng ghi trên biến thể.
- Thiết bị thật cần `EXPO_PUBLIC_API_URL` trỏ tới API Gateway có thể truy cập từ điện thoại, bao gồm đường dẫn `/api/v1`. Máy ảo Android mặc định dùng `10.0.2.2:8000`. Cả hai cần backend, payment-service và ai-recommendation đã cập nhật.

## Gợi ý

Ví dụ với dữ liệu mẫu, tạo hồ sơ mèo 4 kg, khai báo dị ứng `cá, bò`, ngân sách 128.000 đồng. Trong **Trợ lý PetCare**, nhắn “Tìm quần áo với 128k” để kiểm tra size M. Nhắn “Gợi ý thức ăn với 128k” để kiểm tra các món có nhãn cá hoặc bò bị loại.

Core chỉ gửi loài, cân nặng, nhãn dị ứng, ngân sách, danh mục, ngữ cảnh dịch vụ và các biến thể đang bán vừa ngân sách tới FastAPI. Nếu ghi chú cũ nhắc đến dị ứng, cập nhật trường riêng trong hồ sơ. Thuật toán đối chiếu từ và cụm từ đã chuẩn hóa dấu, không suy diễn mọi tên đồng nghĩa. Khách cần đối chiếu nhãn trên bao bì. Mua thủ công không bị giới hạn theo hồ sơ.

Chat gọi bộ gợi ý qua backend. API độc lập vẫn hỗ trợ `POST /api/v1/ai/recommendations/products`. Đầu vào gồm `petId`, `budget`, tùy chọn `categoryIds` và `bookingId`. FastAPI xử lý ở `/recommend-products` với phiên bản `products-v1`. Luồng dịch vụ vẫn dùng `/recommend` và `knowledge-based-v1`.

Nếu hồ sơ ghi dị ứng, Python và Core cùng kiểm tra nhãn. Thức ăn thiếu nhãn hoặc trùng thành phần đã khai báo bị loại. Câu giải thích không nhắc lại danh sách dị ứng của bé. Thiếu cân nặng thì bỏ qua quần áo.

Khi khách chọn nhiều nhóm, hệ thống ưu tiên các phương án đáp ứng nhiều nhóm nhất trong ngân sách và báo rõ nếu thiếu nhóm. Các phương án được xếp theo mức sử dụng ngân sách, loài và ngữ cảnh chăm sóc. Trong tối đa ba phương án, hệ thống giữ một lựa chọn tiết kiệm có cùng mức bao phủ. Kiểm thử đối chiếu với cách thử toàn bộ tổ hợp nằm trong `ai/recommendation/tests/test_products.py`.

## Thanh toán và ngoại lệ

- Các API cửa hàng nằm dưới `/api/v1/shop`. Core chốt giá theo biến thể và lưu tên, quy cách, giá tại thời điểm đặt.
- `POST /api/v1/payments/create` chỉ nhận một trong ba đích `orderId`, `bookingId`, `invoiceId`. Đơn mua kèm cũng chỉ gửi `orderId`. Payment kiểm tra quyền người gọi, lấy số tiền qua `/api/v1/internal/orders/{id}/payable`.
- Core khóa dòng đơn khi nhận sự kiện RabbitMQ. Hai sự kiện `payment.received` và `payment.completed` mang số tiền lũy kế, nên bản tin trùng hoặc đến muộn không cộng điểm thêm.
- Nếu đã hủy mà vẫn nhận tiền, đơn giữ trạng thái CANCELLED và gắn REFUND_REVIEW. Nếu chuyển thừa, trang đơn hàng hiển thị số thực nhận và cảnh báo đối soát. Phòng khám xử lý hoàn tiền bên ngoài hệ thống. Báo cáo dịch vụ và hóa đơn lịch hẹn vẫn tách riêng.
