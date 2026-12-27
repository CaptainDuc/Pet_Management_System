# PetCare · Hiệu năng, giải thích trên Mobile và giám sát

Ngày 22/12/2026. Đợt 2 giữ nguyên Flyway V49, cách xếp hạng và công thức học sở thích. Các ảnh đều dùng dữ liệu thử.

## 6.7 · Hiệu năng

| Phép đo trên cùng máy Windows | Trước | Sau |
|---|---:|---:|
| JavaScript chính theo Vite | 564,76 kB | 189,91 kB |
| JavaScript chính sau gzip theo Vite | 159,89 kB | 59,28 kB |
| Câu lệnh SQL do Hibernate chuẩn bị cho lượt đổi giờ | 30 | 17 |

Web tải từng màn hình đăng nhập, khu vực theo vai trò, cửa hàng, chat và báo cáo khi cần. Dung lượng tệp chính chưa gồm các tệp tải thêm khi mở từng trang. Bài thử Chromium trên bản build kiểm tra các tệp thực sự được tải, với API mô phỏng cho năm vai trò.

Kịch bản `CatalogExpansionIT.previewsFollowTheRequestAndAreRecheckedOnSelection` gửi “Đổi sang sáng mai, ưu tiên nhanh nhất” sau khi đã có ba phương án. Phép đo bao quanh một lần gọi HTTP và không tính lệnh trực tiếp qua JdbcTemplate. Kết quả giới hạn trong ca đã đo, chưa phải kiểm thử tải.

Backend đọc dịch vụ và thành phần cùng nhau. Ba phương án dùng chung ca làm, kỹ năng, thông tin nhân viên và lịch bận của bé trong một lượt hỏi. Mỗi phương án được kiểm tra riêng theo đúng thứ tự thực hiện. Chọn phương án hoặc xác nhận lịch vẫn kiểm tra lại tình trạng hiện tại.

## 6.8 · Giải thích trên Expo

Mở Trợ lý PetCare, nhắn “Gợi ý tắm vệ sinh, vệ sinh tai và cắt và mài móng, ngân sách 400k, tối đa 120 phút”.

1. Chọn **Vì sao được gợi ý?** để xem nhu cầu, giá, thời lượng và lý do xếp hạng. Mở **Xem cách PetCare đánh giá** để xem đóng góp và trọng số nếu có dữ liệu.
2. Dùng **So sánh phương án** trên thẻ đầu để đổi cặp. Hiệu điểm được tính bằng điểm của phương án xếp cao hơn trừ điểm của phương án thấp hơn. Bấm **Chọn phương án hạng …** mới gửi lựa chọn. Khách vẫn cần chọn giờ và xác nhận lịch.
3. Sau khi gửi phản hồi được áp dụng, mở **Xem thay đổi sở thích**. Hai thanh cho mỗi tiêu chí biểu diễn tỷ lệ trước và sau. Chênh lệch tính bằng điểm phần trăm. Gửi trùng không tạo thêm lần học. Thẻ này chỉ hiện trong phiên hiện tại.

[Giải thích trên Expo Web](recommendation-6-images/phase2-why.png) · [So sánh hạng 2 và 3](recommendation-6-images/phase2-compare.png) · [Thay đổi sở thích](recommendation-6-images/phase2-learning.png)

Trên [Android, phương án hạng 1](recommendation-6-images/phase2-android-score.png) đạt 85,75 điểm trong kịch bản thử. Sau phản hồi “Giá phù hợp”, [ảnh thay đổi trên Expo Go](recommendation-6-images/phase2-android-learning.png) cho thấy mức ảnh hưởng của giá tăng từ 52,50% lên 57,25%.

Màn hình sử dụng dữ liệu tại thời điểm sinh gợi ý. Đổi cặp trong cùng màn hình dùng kết quả vừa tải. Không hiện giải thích cho gói kèm sản phẩm hoặc lựa chọn thiếu mã. Khi mạng lỗi, có thể đóng hoặc thử lại. Chỉ xem chi tiết không gửi lựa chọn, phản hồi hoặc ghi nhận thẻ bị che là vừa xem.

## 6.9 · Gợi ý AI & hệ thống

Chủ studio hoặc quản trị viên mở [Gợi ý AI & hệ thống](http://localhost:3000/dashboard?tab=ai-operations). Khoảng 7 hoặc 30 ngày tính cả hôm nay theo giờ Việt Nam. Mở **Chi tiết theo ngày có gợi ý** để xem các ngày có dữ liệu. Dùng **Làm mới** để cập nhật.

[Máy tính với dữ liệu dựng sẵn](recommendation-6-images/phase2-operations.png) · [Màn hình 360 px](recommendation-6-images/phase2-operations-360.png) · [Bốn lượt gợi ý từ ca tích hợp](recommendation-6-images/phase2-integration.png)

API `GET /api/v1/ai/operations?days=7` chỉ trả số liệu tổng hợp. Đơn vị đếm là lượt gợi ý dịch vụ đã lưu, trừ gói kèm sản phẩm. Nhiều phương án cùng lượt và sự kiện lặp không làm tăng số lượt. Số liệu tính về ngày tạo gợi ý, kể cả khi khách phản hồi sau đó.

| Tỷ lệ | Tử số | Mẫu số |
|---|---|---|
| Có phương án gửi khách | Lượt có ít nhất một phương án đã cung cấp | Tất cả lượt |
| Ghi nhận đã xem | Lượt có sự kiện hiển thị hợp lệ | Lượt có phương án gửi khách |
| Khách chọn phương án | Lượt có lựa chọn | Lượt có phương án gửi khách |
| Chọn phương án hạng 1 | Lượt từng chọn hạng 1 theo thứ tự đã cung cấp | Lượt đã chọn |
| Gửi phản hồi | Lượt đã lưu phản hồi | Lượt đã chọn |

Dấu “—” thể hiện mẫu số bằng 0. Khách có thể chọn từ bảng so sánh trước khi thẻ đủ thời gian ghi nhận đã xem. Tỷ lệ lựa chọn không đo mức hài lòng hay số lịch hoàn tất. Xem thêm [khảo sát tự nguyện](recommendation-6.1-6.5.md).

**Hoạt động máy chủ** tính từ khi phiên Spring hiện tại khởi động. Thời gian trung bình tính bằng mili giây. Bộ gợi ý ghi nhận cả gọi FastAPI lẫn kiểm tra kết quả của luồng gợi ý dịch vụ. Lỗi trước khi gọi, như lỗi đọc hồ sơ, chỉ có thể xuất hiện ở số liệu API. API Backend tổng hợp các yêu cầu HTTP do Micrometer ghi nhận, gồm số lỗi máy chủ 5xx. Các bộ đếm bắt đầu lại khi khởi động Backend, độc lập với lịch sử PostgreSQL. Chỉ số này chỉ phản ánh một tiến trình Spring.

## Kiểm tra lại

Từ thư mục gốc, sau khi thiết lập `PLAYWRIGHT_CORE` theo [hướng dẫn môi trường thử](final-acceptance/06-reproducibility.md), chạy các lệnh sau.

```powershell
Push-Location web
npm.cmd run build
node --test tests/bundle.browser.mjs
node --test tests/recommendation.browser.mjs
node --test
Pop-Location
node --test mobile/tests/recommendation.test.mjs
```

Chạy riêng `CatalogExpansionIT`, `DirectRecommendationIntegrationTest` và `CrossPlatformIT` theo hướng dẫn môi trường thử. Xuất lại Expo trước khi chạy kiểm thử liên nền tảng. Ca Android đặt lại dữ liệu Expo Go trên máy ảo thử PetCare43.
