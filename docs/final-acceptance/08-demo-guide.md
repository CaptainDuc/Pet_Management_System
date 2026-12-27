# 08 · Demo bốn lượt với Mimi

**Mục tiêu** là cho thấy hai phiên đăng nhập cùng đọc một hồ sơ. Giữ nguyên câu hỏi. Lần phản hồi giá đầu tiên chưa đủ để đưa Combo cơ bản về đầu.

## Điều kiện

Theo [cài đặt và lệnh test](06-reproducibility.md), chạy `CrossPlatformIT.webAndAndroidRoundTrip` với gói JS Android và AVD riêng. Luồng tự động có Web React qua Vite, Expo Go, Spring Boot, FastAPI và PostgreSQL V47 tạm cùng catalog đã seed. Dùng một CUSTOMER và Mimi mới, chưa có dịch vụ hoàn thành hay feedback. Không bật Agent trong demo này. Thao tác Android qua ADB dùng câu tiếng Việt không dấu, cùng ba ID và hai trần sau phân tích. Không gửi priority.

> Gợi ý tắm vệ sinh, vệ sinh tai và cắt và mài móng, ngân sách 400000 đồng, tối đa 120 phút

| Lượt và nơi gửi | Giá / phút / quen | Hạng nhất | Hạng nhì | Thao tác tiếp |
|---|---|---|---|---|
| 0 · Web | 0,583333 / 0,25 / 0,166667 | Cơ bản 85,00 | Fresh Care 84,17 | Chọn Fresh Care, gửi Thời gian thực hiện ngắn |
| 1 · Android | 0,525 / 0,325 / 0,15 | Fresh Care 85,75 | Cơ bản 84,50 | Chọn Fresh Care, gửi Giá phù hợp |
| 2 · Web | 0,5725 / 0,2925 / 0,135 | Fresh Care 86,18 | Cơ bản 86,05 | Chọn Fresh Care trong đề xuất mới, gửi Giá cả phù hợp |
| 3 · Web | 0,61525 / 0,26325 / 0,12150 | Cơ bản 87,45 | Fresh Care 86,56 | Dừng ở kết quả |

![Điểm hai combo theo revision](figures/ranking.svg)

Gửi lại câu hỏi sau khi nhận xác nhận đã ghi nhận. Giao diện cho thấy thứ tự, tên, giá, phút và diễn giải. Điểm và trọng số trong bảng lấy từ PostgreSQL. [Ảnh trước học](figures/00-web-cold.png) · [Lý do trên Web](figures/01-web-short.png) · [Android nhận hồ sơ](figures/android-adaptive.png) · [Lý do giá](figures/android-low-price.png) · [Web lần hai](figures/04-web-return.png) · [Web lần ba](figures/08-web-revision3.png).

## Tự đối chiếu

Kiểm tra [dấu vết Android](evidence/android-cross43.json) hoặc [phép lặp Expo Web](evidence/cross43.json). Mỗi lượt có 10 ứng viên đủ điều kiện, min giá 200.000 đ và min thời gian 60 phút. Không lịch sử nên phần quen bằng 0. V2 tính 40 + 60 × (w giá × 200000 / giá + w phút × 60 / phút). Cơ bản có giá 200.000 đ, 90 phút. Fresh Care có giá 240.000 đ, 60 phút. Chênh điểm thô Cơ bản trừ Fresh Care bằng 10 × w giá − 20 × w phút. Tại revision 2, chênh −0,125. Tại revision 3, chênh +0,8875. Điểm thô 87,445 và 86,5575 làm tròn HALF_UP cho hai kết quả cuối.

| Ngày 19/12/2026, UTC+7 | Sinh đề xuất | Chọn PLAN | Ghi phản hồi |
|---|---|---|---|
| Web 0 | 13:59:35.215729 | 13:59:35.379673 | 13:59:35.567293 |
| Android 1 | 14:00:28.891724 | 14:00:40.410019 | 14:00:47.500655 |
| Web 2 | 14:00:50.060442 | 14:00:50.179752 | 14:00:50.308175 |
| Web 3 | 14:00:50.353753 | — | — |

Ba khóa recommendation khác nhau, mỗi phản hồi gắn đúng option đã chọn, trong hạn và trước lượt sinh tiếp theo. Có 12 option ID riêng. Ở lượt Android chỉ thẻ đầu có DISPLAYED. Gửi trùng lý do cuối nhận 200, khách khác nhận 404. Pet thứ hai COLD_START. Spy tắt V2 trả knowledge-based-v1, bật lại đọc đúng revision 3. Các probe DIRECT được gọi sau khi đã đọc bốn lượt Chat. Thời gian kiểm theo thứ tự sự kiện tại server, chưa so với đồng hồ tham chiếu ngoài.

Có thể dùng truy vấn sau trên database thử còn mở. Testcontainers tự thu hồi database khi kết thúc nên JSON là bằng chứng lưu lại. Không chép dữ liệu khách hàng vào bản trình chiếu.

```sql
BEGIN READ ONLY;
SELECT r.id, r.profile_revision, r.model_version, r.min_price, r.min_duration,
       r.w_price, r.w_duration, r.w_history, r.generated_at,
       o.id AS option_id, o.generated_rank, o.offered_rank, o.score,
       o.displayed_at, o.selected_at, f.created_at, f.reasons
FROM recommendation_requests r
JOIN recommendation_options o ON o.recommendation_id = r.id
LEFT JOIN recommendation_feedback f ON f.recommendation_id = r.id AND f.option_id = o.id
WHERE r.source = 'CHAT_RULE' AND r.priority IS NULL
ORDER BY r.generated_at, o.generated_rank;
COMMIT;
```

Nếu thứ tự khác, kiểm lần lượt đúng pet, revision, lịch sử hoàn thành, ưu tiên trích từ câu, tập ứng viên và minima. Cuối cùng so điểm thô và cách làm tròn. Không điều chỉnh dữ liệu hoặc công thức để khớp ví dụ. Khi trình diễn ngoại tuyến, mở [báo cáo HTML](index.html) hoặc [bản PDF](petcare-4.4.pdf) và hai JSON đã lọc.