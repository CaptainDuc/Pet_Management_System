# Nâng cấp cơ sở dữ liệu thanh toán

Flyway kiểm tra lịch sử khi khởi động `payment-service`. Giữ nguyên các bản đã áp dụng. V1 tạo cấu trúc ban đầu, V2 bổ sung SePay, V3 thêm sự kiện thanh toán lịch hẹn. `V4__retired_baseline_marker.sql` chỉ chạy `SELECT 1`. V5 bổ sung thanh toán đơn sản phẩm. Bản V4 cũ nằm trong [thư mục đối chiếu](../infrastructure/postgres/payment-history/) ngoài đường dẫn chạy Flyway.

| Lịch sử hiện có | Cách xử lý |
|---|---|
| Trống hoặc chuỗi hợp lệ bắt đầu từ V1 | Khởi động dịch vụ để chạy các phiên bản còn thiếu theo thứ tự. |
| V1 và V4 cũ đã biết | Kiểm tra, sao lưu và chuẩn hóa trước khi nâng cấp. |
| Phiên bản, mã kiểm tra hoặc cấu trúc khác | Dừng nâng cấp và đối chiếu với bản sao lưu. Không xóa vùng lưu dữ liệu hoặc tự động bỏ qua sai lệch. |

## Trường hợp V1 và V4 cũ

Dừng ứng dụng thanh toán trong thời gian chuẩn hóa, giữ PostgreSQL hoạt động. Chạy từ gốc dự án. Lệnh đầu chỉ đọc thông tin phiên bản và mã kiểm tra.

```powershell
python scripts/normalize-payment-history.py
```

Đối chiếu V1 `83097785`, V2 `-1182131905`, V3 `1911053231`, V4 cũ `995927507`. Chỉ với trường hợp V1 và V4 cũ được công cụ nhận diện mới dùng lệnh ghi.

```powershell
python scripts/normalize-payment-history.py --apply
```

Khi dùng `--apply` với lịch sử V1 và V4 cũ đã biết, công cụ tự tạo `.local-backups/` nếu thiếu và chạy `pg_dump` trước khi sửa. Nếu sao lưu thất bại, lịch sử giữ nguyên. PostgreSQL lưu dữ liệu đang dùng trong volume Docker riêng. Các bản sao cục bộ nằm ngoài Git, nên giữ chúng đến khi xác minh xong.

Công cụ khóa bảng lịch sử, đối chiếu cấu trúc, ghi lại V2 và V3 đã hiện diện, khôi phục khả năng để trống `payment_id` và giá trị mặc định của `transaction_type`, `provider`, `idempotency_key`. Kiểm tra số dòng nghiệp vụ trước và sau.

Khởi động lại dịch vụ để Flyway xác thực và chạy các phiên bản còn thiếu. `repair` không đánh dấu các phiên bản chưa chạy là đã thực hiện.

## Kiểm thử

`PaymentMigrationTest` sử dụng PostgreSQL tạm để kiểm tra cài mới, nâng cấp giữ dữ liệu, chạy lại và từ chối lịch sử hoặc cấu trúc lạ.

```powershell
cd services/backend
.\mvnw.cmd -f ../payment-service/pom.xml -Dtest=PaymentMigrationTest test -B
```
