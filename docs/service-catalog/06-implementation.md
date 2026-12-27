# 4.2 · Triển khai danh mục dịch vụ

## Danh mục development

Giữ nguyên ID và dữ liệu [S01–S16 đã kiểm toán](01-current-catalog.md). UUID có tiền tố `ca4e1000-0000-4000-8000-` và 12 chữ số thập phân, ví dụ C02 là `ca4e1000-0000-4000-8000-000000000026`. Tên thương mại nằm trong mô tả. Mỗi combo tính một dòng theo giá và số phút của gói.

| Mã | Đuôi ID | Tên trên Web | Đồng | Phút | Phạm vi hoặc thành phần |
|---|---:|---|---:|---:|---|
| L01 | 17 | Tắm nhanh và sấy | 150.000 | 45 | Không chải hoàn thiện |
| L02 | 18 | Tắm khử mùi | 240.000 | 75 | Tắm, khử mùi, sấy, chải |
| L06 | 19 | Tỉa lông khuôn mặt | 80.000 | 15 | Không vệ sinh mắt |
| L08 | 20 | Vệ sinh quanh mắt | 40.000 | 15 | Làm sạch bên ngoài |
| L09 | 21 | Vệ sinh bàn chân | 40.000 | 15 | Rửa và làm khô |
| L10 | 22 | Dưỡng đệm chân | 50.000 | 15 | Không gồm rửa |
| L11 | 23 | Chải loại bỏ lông rụng | 120.000 | 30 | Chải chuyên biệt |
| L12 | 24 | Ủ dưỡng lông | 100.000 | 30 | Không tính thêm lần tắm |
| C01 | 25 | Combo tắm nhanh và vệ sinh chân · Quick Care | 175.000 | 60 | L01 + L09 |
| C02 | 26 | Combo tắm, tai và móng · Fresh Care | 240.000 | 60 | S01 + S09 + S10 |
| C03 | 27 | Combo vệ sinh răng và tai · Dental Care | 95.000 | 30 | S13 + S09 |
| C04 | 28 | Combo chăm sóc chân và móng · Paw Care | 115.000 | 45 | L09 + L10 + S10 |
| C05 | 29 | Combo tắm và ủ dưỡng lông · Silky Coat | 280.000 | 90 | S01 + L12 |
| C06 | 30 | Combo tắm và chải lông rụng · De-shedding | 290.000 | 90 | S01 + L11 |
| C07 | 31 | Combo tỉa mặt và vệ sinh quanh mắt · Beauty Care | 105.000 | 30 | L06 + L08 |

Các gói dùng đúng S01 Tắm vệ sinh, S09 Vệ sinh & nhổ lông tai, S10 Cắt & mài dũa móng và S13 Vệ sinh răng miệng. S03 đã tắt. Không tạo thêm mục MERGE hoặc REJECT. **Fresh Care 240.000 đ, 60 phút chỉ là giả định development.**

## Luồng xử lý

- Dùng lại bảng `services`, `service_components` và nhóm V47. Seed tự nguyện chạy trong một lệnh nguyên tử có khóa bảng. Không có migration mới. Trên V47 sạch, 16 mục thành 31, 29 liên kết thành 45. Có 18 dịch vụ lẻ và 12 gói đang mở. Bản ghi được thêm không làm phát sinh kỹ năng, ca làm hay giao dịch.
- `CareService` là nơi định nghĩa xung đột theo UUID. S01, L01 và L02 loại trừ lẫn nhau vì mỗi mục đã có một quy trình tắm. S10 bao hàm S04 và S11 bao hàm S05 theo coverage hiện có. Chiều thay thế là một chiều, xung đột là hai chiều. Không suy diễn thay thế giữa các kiểu tắm. Chưa đủ căn cứ chặn rửa chân với dưỡng chân, chải rụng với gỡ rối hay tỉa mặt với vệ sinh quanh mắt.
- `includedServiceIds` biểu diễn việc thực hiện. Với S06–S08, khi V35 lưu cả bước chi tiết và ID cơ bản được bao hàm, chỉ bung bước chi tiết. `coveredServiceIds` vẫn đủ các nhu cầu được đáp ứng. Giữ nguyên quan hệ gốc trong PostgreSQL và chấp nhận snapshot cũ khi xác thực PLAN.
- Trường bổ sung `conflictingServiceIds` truyền quy tắc từ Core đến Web và Engine, mặc định rỗng cho payload cũ. Java chặn đầu vào trùng và kiểm tra lại khi chọn PLAN, sửa gói, đặt lịch. Python bung mỗi phương án tối đa một combo, loại riêng phương án thiếu bước, lặp bước hoặc có ID xung đột trước minima. Java dựng lại tập ứng viên và xác minh số lượng, minima, giá, thời gian, phần dư, điểm và thứ tự. Giữ đường gọi Core, Workflow, Client và các cơ chế ID, retry, tracking, EMA, phản hồi, Products-v1.
- Chat đối chiếu tên đầy đủ trước bí danh, giữ ID cụ thể, hỏi lại kiểu tắm hoặc chăm sóc chân chưa rõ và câu phủ định. Giá và thành phần lấy từ catalog hiện hành. RAG chăm sóc không làm nguồn giá. Agent chỉ dùng công cụ đã xác thực. Web dùng catalog động. `GET /api/v1/services/management` yêu cầu `service:write` để tra cả dịch vụ đã ngừng.

## Đối chiếu 5 ca rủi ro

| Nhu cầu | B | C | Cảnh báo 4.1 và xử lý |
|---|---:|---:|---|
| S04 + S10 | 5 | 0 | S04 + S10 trùng cắt móng, chặn đầu vào |
| S05 + S11 | 4 | 0 | S05 + S11 trùng cạo vệ sinh, chặn đầu vào |
| L09 + S01 | 9 | 8 | C01 + S01 lặp tắm |
| L02 + S10 | 6 | 3 | L02 đi cùng C02, S06 hoặc S16 đều lặp tắm |
| L01 + S09 | 7 | 4 | L01 đi cùng C02, S06 hoặc S16 đều lặp tắm |

Xác nhận 9/9 cảnh báo theo từng cặp công việc. Trong nhóm đã cảnh báo có 0 hợp lệ, 0 chưa đủ căn cứ. Hai đầu vào lỗi trả HTTP 422 nên 7 phương án khác của hai yêu cầu này cũng không được xét. Ba yêu cầu còn lại giữ 15/22 phương án. Không quy cả 16 phương án biến mất là trùng.

## Fresh Care và bằng chứng

| Phút của C02 | V1, điểm S06 / C02 | V2 sau một SHORT_DURATION, điểm S06 / C02 | Đứng đầu |
|---:|---:|---:|---|
| 60 | 85,00 / 84,17 | 84,50 / 85,75 | S06 → C02 |
| 75 | 87,50 / 84,17 | 87,75 / 85,75 | S06 → S06 |
| 90 | 87,50 / 81,67 | 87,75 / 82,50 | S06 → S06 |

Cả ba có 10 ứng viên. Giá tối thiểu 200.000 đ. Thời gian tối thiểu lần lượt là 60, 75, 75 phút vì S16 mất 75 phút. Thay đổi thời lượng làm thay đổi lợi thế của C02. Chỉ kịch bản 60 phút chạy qua trình duyệt. Hai biến thể còn lại dùng bản sao trong bộ nhớ và cùng Engine, Validator.

[CSV so sánh](comparison-after-implementation.csv) lưu 600 lượt chung, 10 lượt rủi ro và 6 lượt Fresh Care. Cột `fresh_all` lưu chuỗi mã/giá/phút/điểm theo thứ hạng. Top 3 đến từ Engine. Với V1, điểm ngoài Top 3 được dựng lại bằng hàm làm tròn và minima gốc như thí nghiệm 4.1. V2 dùng toàn bộ kết quả xếp hạng. Script kiểm tra lại sáu dòng Top 3 ở 60 phút với [dấu vết PostgreSQL](../final-acceptance/evidence/catalog42-trace.json).

Xem [hướng dẫn local](07-local-setup.md) và [kết quả hồi quy catalog](../final-acceptance/03-regression-results.csv). Báo cáo gốc 4.2 nằm ở `logs/bao-cao-4.2.md` trên máy nghiệm thu.
