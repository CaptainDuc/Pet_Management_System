# 05 · Hiệu năng và tính toàn vẹn giao dịch

Windows 11, i7-12650H, khoảng 16 GB RAM, Docker Desktop Linux. Các phép đo chỉ dùng tiến trình cục bộ, PostgreSQL và RabbitMQ tạm. Không gọi dịch vụ trả phí, không tạo tải lên database đang sử dụng. Tài nguyên được chia sẻ với các tiến trình development và kiểm thử. Không suy ra dung lượng production hay SLA.

## Ba tầng đo theo giao thức 3.0

Chạy 10 lần làm nóng rồi 100 mẫu mỗi ô, V1 và V2 xen kẽ. Có 3 tầng × 5 cỡ × 2 phiên bản × 100 = 3.000 mẫu. Kiểm lại P50, P95 và P99 bằng nội suy tại (n−1)p từ dữ liệu thô. Bảng trích V2 với 10 phản hồi thời lượng. Đơn vị ms.

| Tầng | Số mục | Hợp lệ | P50 | P95 | P99 |
|---|---:|---:|---:|---:|---:|
| python | 10 | 8 | 0,36 | 0,42 | 0,49 |
| python | 100 | 63 | 2,32 | 3,85 | 4,68 |
| python | 500 | 321 | 11,25 | 16,34 | 18,15 |
| http | 10 | 8 | 2,22 | 3,42 | 5,61 |
| http | 100 | 63 | 6,38 | 17,41 | 28,51 |
| http | 500 | 321 | 23,30 | 42,76 | 50,40 |
| workflow | 10 | 8 | 40,84 | 65,22 | 131,60 |
| workflow | 100 | 63 | 34,05 | 51,13 | 63,27 |
| workflow | 500 | 321 | 72,29 | 117,60 | 174,47 |

Python đo rank sau xác thực. HTTP đo POST FastAPI loopback trên kết nối giữ mở. Workflow đo bean Java qua proxy, gọi Engine, xác thực và ghi PostgreSQL, chưa tính HTTP vào Java. Mỗi tầng đo riêng. Chênh lệch giữa các hàng không ước lượng trực tiếp thời gian của một lớp. Lượt này có hồi quy Maven chạy đồng thời. Tại 500 mục, P95 workflow V2 lần gốc là 132,52 ms, lần này 117,60 ms. Chưa có thiết kế đủ kiểm soát để kết luận nhanh hơn. [30 ô](evidence/benchmark/performance_results.csv) · [Mẫu thô](evidence/benchmark/performance_samples.csv) · [Môi trường](../experiments/adaptive-v2/environment.json).

## 450 yêu cầu HTTP trên catalog đã seed

Mỗi ô có 30 yêu cầu, theo đợt đồng bộ bằng CyclicBarrier ở mức 1, 5 và 10. Mỗi đợt chờ đợt trước kết thúc. Dừng nếu trạng thái lệch hoặc chờ kết quả quá 20 giây. Giới hạn ở 10 vì AVD và Docker cùng dùng RAM. Thời gian từ client kiểm thử Java gồm gọi Spring HTTP, trả lời và phần kiểm tra response trong helper DIRECT. Không đo lúc tạo người dùng hoặc chọn PLAN chuẩn bị. Mỗi ô hiển thị P50 / P95 theo ms. Không báo P99 với 30 mẫu.

| Thao tác | HTTP mong đợi | 1 | 5 | 10 |
|---|---:|---:|---:|---:|
| Danh mục | 200 | 8,56 / 11,80 | 9,18 / 13,35 | 9,77 / 15,21 |
| Gợi ý DIRECT | 200 | 45,54 / 49,04 | 60,88 / 70,55 | 106,38 / 117,52 |
| Ghi phản hồi | 201 | 14,39 / 18,29 | 30,64 / 40,21 | 50,06 / 73,61 |
| Từ chối sai chủ | 404 | 8,81 / 10,79 | 12,98 / 13,40 | 19,38 / 25,07 |
| Gửi trùng | 200 | 10,81 / 12,96 | 15,89 / 16,49 | 25,92 / 32,19 |

Đạt 450/450 trạng thái mong đợi (100%). Có 360 phản hồi 2xx và 90 lần 404 đúng quyền. Không timeout, chênh bộ đếm deadlock PostgreSQL bằng 0. Với mỗi mức, tạo trước 30 yêu cầu gợi ý khác nhau cho cùng một pet, chọn một option mỗi yêu cầu. Chỉ chọn không tăng revision. Khách khác gửi trước bị chặn. 90 phản hồi mới, 90 lần gửi lại, đúng 90 bản ghi và revision 90. Sau mỗi đợt, đối chiếu trọng số thời gian với 0,25 × 0,9^n sai số dưới 10⁻¹⁰. Không thấy học trùng hoặc mất cập nhật. Mức 1 đo workflow lúc chưa học, hai mức sau đã có EMA nên không thể quy toàn bộ chênh lệch cho cạnh tranh.

[Chi tiết từng ô](evidence/http.csv) · [450 mẫu và kết quả PostgreSQL](evidence/waves.json). Kiểm thử đo độ trễ ngắn trên cùng máy, chưa đo tải kéo dài, nhiều replica, qua Gateway hoặc lỗi mạng thực.
