# Trợ lý PetCare · Đợt 1

Áp dụng cho gợi ý dịch vụ trên Web và Expo. Dữ liệu lịch, giá và kỹ năng nhân viên do Backend kiểm tra. Không cần thêm khóa mô hình hoặc thay đổi Flyway V49 cho các câu mẫu.

## Cách thử

Đăng nhập bằng tài khoản khách có thú cưng và mở [Trợ lý PetCare](http://localhost:3000/dashboard?tab=ai-chat). Dùng tên bé có trong tài khoản. Để thấy giờ trống, cửa hàng cần có ca làm và nhân viên đủ kỹ năng cho toàn bộ phương án vào ngày yêu cầu.

| Câu gửi lần lượt | Kết quả mong đợi |
|---|---|
| Chiều mai tôi muốn tắm và cắt móng cho Mimi, ngân sách 300.000 đồng, có nhân viên nào rảnh không? | Mỗi thẻ cho biết giờ sớm nhất và nhân viên hoặc ghi chưa có giờ phù hợp. |
| Đổi sang sáng mai | Tìm lại giờ buổi sáng, giữ dịch vụ và giới hạn chi phí. |
| Thay cắt móng bằng vệ sinh tai | Giữ tắm, đổi bước còn lại và tránh combo kèm cắt móng. |
| Ưu tiên nhanh nhất | Xếp hạng theo thời lượng trong lượt này. |
| Gợi ý lại | Quay về hồ sơ của bé hoặc trọng số mặc định. |
| Còn bé Bông thì sao? | Nếu tài khoản có Bông, tra lại cho Bông với các điều kiện đang chọn. |
| Đổi bé | Hiện lựa chọn thú cưng để khách chỉ định. |

## 6.3 · Ưu tiên tức thời

Khi bật `AI_RECOMMENDATION_V2_ENABLED`, một bé mới hoặc vừa đặt lại sở thích có thể ưu tiên giá thấp hay thời lượng ngắn. Dịch vụ quen thuộc cần có lịch sử dịch vụ đã hoàn tất. Nếu chưa có lịch sử đó, hệ thống thông báo và giữ cách xếp hạng phù hợp với hồ sơ hiện tại.

- `POST /api/v1/ai/recommendations` nhận `priority` là `LOW_PRICE`, `SHORT_DURATION` hoặc `FAMILIAR_SERVICE`. Kiểm tra `priorityApplied` và `rankingMode`. Khi áp dụng, chế độ là `EXPLICIT_PRIORITY`, mô hình là `adaptive-v2` và trọng số riêng của lượt đó tập trung vào một tiêu chí.
- Không cần tạo dòng hồ sơ sở thích khi xem hoặc đổi ưu tiên. Phản hồi chủ động sau khi chọn phương án vẫn là thao tác riêng. Công thức học và dữ liệu của các lượt cũ giữ nguyên.
- Nếu chưa có phản hồi và chưa chọn ưu tiên áp dụng được, hệ thống dùng `COLD_START`. V2 tắt, tạm dừng cá nhân hóa, hồ sơ lỗi hoặc gói kết hợp sản phẩm vẫn dùng quy tắc nền theo trạng thái tương ứng.

## 6.4 · Kiểm tra lịch theo phương án

Gợi ý theo ngày sử dụng cùng dịch vụ lịch với bước đặt hẹn. Hệ thống kiểm tra tối đa ba phương án do bộ xếp hạng trả về. Mỗi phương án cần có nhân viên đang làm việc, đủ kỹ năng, đủ thời gian liên tục, đáp ứng thời lượng từng bước và không trùng lịch đã có của bé. Khung giờ giới hạn thời điểm bắt đầu. Ngày được hiểu theo giờ Việt Nam và nằm trong 14 ngày tính cả hôm nay.

**Thứ hạng phản ánh điểm dịch vụ.** Giờ trống được hiển thị riêng để khách xem cả những phương án có thể chọn vào buổi khác. Hết chỗ ở ba phương án này chưa đủ để kết luận toàn cửa hàng kín lịch.

Trong `POST /api/v1/ai/booking-chat`, mỗi thẻ `PLAN` được tra lịch có thêm một trường tùy chọn. Ví dụ dưới đây dùng dữ liệu minh họa.

```json
{
  "availability": {
    "date": "2027-03-01",
    "earliest": "2027-03-01T13:15:00+07:00",
    "staffName": "An Nguyễn",
    "staffCount": 1
  }
}
```

- `staffCount` đếm số nhân viên khác nhau có khung giờ phù hợp trong khoảng đã hỏi. Tên hiển thị thuộc giờ sớm nhất. Nếu bằng 0 thì giờ và tên trống. Khi chưa tra lịch, trường `availability` vắng mặt.
- Bản xem trước không giữ chỗ và không cấp mã đặt lịch. Khách chọn phương án bằng luồng `PLAN` hiện có. Backend đọc điều kiện từ hội thoại, kiểm tra lại dịch vụ, giá và chỗ trống. Nếu cần, khách chọn giờ khác. Khi xác nhận bản nháp, hệ thống kiểm tra lại lần nữa.
- Nếu mở lại một hội thoại cũ, giờ trên thẻ phản ánh thời điểm đã hỏi. Nhắn lại ngày hoặc chọn phương án để lấy tình trạng mới.

## 6.6 · Hiểu và sửa yêu cầu tiếng Việt

Thử “goii y tamm vs, vst, ko cat mogn, 350k, toi da 1h30p”. Các mẫu nhận diện hỗ trợ viết tắt, một số lỗi gõ thường gặp, giới hạn thời lượng và câu loại trừ. Trợ lý giữ tin nhắn gốc trong hội thoại. Quy tắc chỉ suy ra dịch vụ từ danh mục đang hoạt động.

Để sửa yêu cầu, có thể dùng “Bỏ vệ sinh tai”, “Thay cắt móng bằng vệ sinh tai” hoặc “Không cắt móng nữa, không tỉa lông mặt”. Khi tên thay thế mơ hồ, trợ lý hỏi lại. Nên sửa một dịch vụ mỗi lượt. Các mẫu này không bao phủ mọi cách nói hoặc mọi lỗi chính tả.

Khi đổi bé, chỉ điều kiện tìm kiếm được dùng lại. Trọng số, lịch sử, lịch hẹn và dữ liệu phản hồi thuộc đúng từng bé. Chọn lại ưu tiên nếu muốn áp dụng vào lượt mới.

## Kiểm chứng ngày 22/12/2026

[Web có giờ lúc 08:00](recommendation-6-images/schedule-live.png) · [Expo Web khi chưa có nhân viên phù hợp](recommendation-6-images/schedule-expo-web.png) · [Android trên Expo Go](recommendation-6-images/schedule-android.png)

Các ảnh dùng tài khoản thử và ca làm giả lập. Ở kịch bản Web, tên nhân viên và thời điểm trên thẻ khớp với danh sách giờ khi chọn. Trong kịch bản khác, kỹ năng của nhân viên được gỡ sau khi hiển thị thẻ. Lúc chọn, hệ thống đã kiểm tra lại và không cho chọn giờ đã mất.

- `CatalogExpansionIT` kiểm tra phản hồi của Spring, FastAPI, dữ liệu PostgreSQL và thao tác trên Chromium. Kịch bản đổi bé kiểm tra cả tên thú cưng và các dịch vụ sau khi chỉnh sửa.
- `BookingChatLanguageTest` kiểm tra ngày ngoài hạn, ngày không tồn tại và mốc phút sai khi nhập khoảng giờ. `CatalogLanguageTest` tách cụm “mài móng” khỏi “ngày mai” và giới hạn thời lượng khỏi giờ bắt đầu.
- `DirectRecommendationIntegrationTest` kiểm tra ưu tiên khi chưa có phản hồi, dữ liệu sở thích sau lượt hỏi và các trường của hai API trong OpenAPI.
- Cả chín ca trong `CrossPlatformIT` đều đạt. Expo Go trên Android kiểm tra thử lại sau mất mạng, đặt một lịch 240.000 đồng và đồng bộ phản hồi với Web.

Có thể chạy lại các bộ tích hợp theo [hướng dẫn môi trường thử](final-acceptance/06-reproducibility.md). Tạo lại bản Expo từ mã hiện tại trước khi chạy `CrossPlatformIT`. Dùng máy ảo tạm dành riêng cho bài thử Android vì bài thử đặt lại dữ liệu Expo Go.
