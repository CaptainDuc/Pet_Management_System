# Gợi ý dịch vụ và combo

Trong **Dịch vụ chăm sóc → Tìm dịch vụ cho bé**, khách chọn thú cưng, 1–6 dịch vụ lẻ làm nhu cầu, ngân sách tùy chọn và thời lượng tối đa. Hệ thống so sánh các phương án đáp ứng **đủ** nhu cầu, giải thích kết quả và chuyển dịch vụ đã chọn sang BookingWizard. Việc xem gợi ý không tạo lịch hoặc giữ chỗ.

## Mô hình hiện thực

`ai/recommendation/main.py` thực hiện mô hình dựa trên tri thức và ràng buộc (`knowledge-based-v1`), không cần training, LLM hay khóa nhà cung cấp. Các ID dịch vụ được chọn là đặc trưng nhu cầu; quan hệ thành phần combo là tri thức về khả năng đáp ứng.

```text
Web/mobile → Core Backend (quyền sở hữu, danh mục, lịch sử hoàn tất)
           → ai-recommendation:8004/recommend (sinh ứng viên, chấm điểm, xếp hạng)
           → Core Backend (kiểm tra ID, giá, thời lượng và mức đáp ứng) → giao diện
```

Backend chỉ gửi đặc trưng dịch vụ và tập ID dịch vụ đã hoàn tất; không gửi tên thú cưng, chủ sở hữu, ghi chú hay JWT đến Python. Python không truy cập trực tiếp cơ sở dữ liệu. `RecommendationService` chỉ điều phối và kiểm tra; không còn thuật toán xếp hạng dự phòng trong Java. Khi dịch vụ Python lỗi/timeout hoặc trả phương án sai dữ liệu, API trả 503 để khách thử lại.

Các bước:

1. Xác minh thú cưng đang hoạt động và thuộc chính khách hàng đăng nhập.
2. Lấy danh mục hiện hành. Loại dịch vụ ngừng hoạt động, yêu cầu bác sĩ hoặc có tên thuộc nhóm khám/điều trị. Nhu cầu phải là dịch vụ lẻ. Không tự suy ra tính phù hợp y khoa từ loài, tuổi, cân nặng hoặc ghi chú.
3. Backend mở rộng quan hệ bao phủ bằng `CareService.expandCoverage` dùng chung với đặt lịch, gửi quan hệ đó cùng danh mục cho Python. Python sinh phương án đặt riêng các nhu cầu; với mỗi combo đáp ứng ít nhất một nhu cầu, sinh phương án gồm combo và các nhu cầu chưa được combo bao phủ. Không sao chép bảng ánh xạ ID cố định sang Python.
4. Loại combo thiếu thành phần khả dụng, tổng thời lượng vượt giới hạn (mặc định 210 phút), hoặc tổng giá niêm yết vượt ngân sách. Ngân sách `null` nghĩa là không giới hạn; `0` chỉ nhận phương án miễn phí. Không trả phương án thiếu nhu cầu để cố vừa ngân sách.
5. Xếp hạng các phương án còn lại theo công thức dưới đây. Trả tối đa ba phương án cùng các lý do và thành phần ngoài nhu cầu có trong combo.

Giá và thời lượng lấy từ dữ liệu hiện hành trên server. Giảm giá thành viên và khuyến mãi được tính ở luồng đặt lịch; gợi ý so sánh giá niêm yết để không hứa sai tổng thanh toán. Giờ trống, giá, dịch vụ và quyền sở hữu tiếp tục được kiểm tra khi đặt lịch.

## Điểm xếp hạng

Với các phương án vượt qua bước lọc:

```text
needs   = 40                         (đã đáp ứng đủ mọi nhu cầu)
price   = 35 × giá nhỏ nhất / giá phương án
duration= 15 × số phút nhỏ nhất / số phút phương án
history = 10 × số dịch vụ đã từng hoàn tất trong phương án / số dịch vụ của phương án
score   = needs + price + duration + history
```

Phương án miễn phí nhận đủ 35 điểm giá. Khi giá thấp nhất bằng 0, phương án có phí nhận 0 điểm giá. Mỗi thành phần làm tròn hai chữ số thập phân; tổng điểm bằng tổng các thành phần sau làm tròn. Lịch sử chỉ dùng các dịch vụ **đã hoàn tất** của chính thú cưng đó, không dùng lịch hủy/chờ thực hiện. Chưa có lịch sử thì điểm history bằng 0.

Điểm bằng nhau được sắp theo giá thấp hơn, thời lượng ngắn hơn rồi ID để kết quả ổn định. Điểm là heuristic do dự án thiết kế, **không phải xác suất hay độ tin cậy**; chưa được tối ưu từ phản hồi khách hàng. Giao diện hiển thị lý do và giá/thời lượng, không hiển thị phần trăm phù hợp.

## API

Hai endpoint đều yêu cầu bearer token, vai trò CUSTOMER và quyền `booking:create`:

- `GET /api/v1/ai/recommendations/options`: danh sách nhu cầu lẻ đang khả dụng (`id`, `name`, `price`, `durationMinutes`).
- `POST /api/v1/ai/recommendations`: tính gợi ý theo yêu cầu.

Ví dụ body, thay các ID bằng giá trị trả từ API:

```json
{
  "petId": "00000000-0000-0000-0000-000000000001",
  "serviceIds": ["00000000-0000-0000-0000-000000000002"],
  "budget": 200000,
  "maxDurationMinutes": 90
}
```

Response theo envelope `ApiResponse`, trong `data` có:

- `modelVersion`, `petId`, `petName`, `needs`.
- `baselinePrice` và `baselineDurationMinutes`: tổng khi đặt riêng các nhu cầu.
- `budget`, `maxDurationMinutes`, `candidateCount`: số phương án hợp lệ trước khi lấy top 3.
- `recommendations`: `serviceIds`, chi tiết `items`, `totalPrice`, `durationMinutes`, `savings`, `score`, điểm thành phần `scores`, `reasons`, `extraServices`.
- `message`: giải thích khi có kết quả hoặc hướng điều chỉnh khi không có phương án phù hợp.

Trả 401 khi chưa đăng nhập, 403 khi sai vai trò/quyền, 404 với hồ sơ không thuộc khách hoặc không hoạt động. Đầu vào sai ràng buộc, nhu cầu trùng, dịch vụ không còn khả dụng hay dùng combo làm nhu cầu bị từ chối bằng lỗi 4xx.

## Giao tiếp nội bộ và Docker

- Backend dùng `app.ai.recommendation-url` / `AI_RECOMMENDATION_URL`; Docker đặt `http://ai-recommendation:8004`.
- `POST /recommend` nhận `catalog` (ID/tên/giá/thời lượng/thành phần/quan hệ bao phủ), `serviceIds`, `historyServiceIds`, `budget`, `maxDurationMinutes`. Response chứa phiên bản mô hình, giá/thời lượng cơ sở, số ứng viên, top 3 phương án và lý do.
- Yêu cầu header `X-Internal-Key`, lấy từ `INTERNAL_API_KEY` giống Core Backend. Endpoint này không dùng JWT khách hàng. Thiếu/sai khóa trả 401; chưa cấu hình khóa trả 503; payload sai trả 422.
- `GET /health` trả trạng thái và phiên bản mô hình, không trả khóa. Docker có healthcheck và chỉ expose cổng 8004 trong mạng nội bộ; trình duyệt gọi API có xác thực của Core.
- Timeout phía Java: kết nối 3 giây, chờ phản hồi 5 giây.

Khởi động/cập nhật hai thành phần thực thi:

```powershell
docker compose up -d --build ai-recommendation ai-rag backend
```

## Giới hạn và kiểm chứng

- Bản đầu sinh phương án gồm **tối đa một combo** và các dịch vụ lẻ còn thiếu; chưa tìm mọi tổ hợp nhiều combo. Độ phức tạp sinh ứng viên O(số dịch vụ × số nhu cầu), phù hợp danh mục nhỏ hiện tại. Các câu “giá thấp nhất” và “thời lượng ngắn nhất” chỉ nói về những phương án hợp lệ đang so sánh.
- Không tự đặt chu kỳ chăm sóc, chẩn đoán hoặc khẳng định dịch vụ phù hợp sức khỏe. Không diễn giải tự động ghi chú tự do để quyết định chống chỉ định.
- Thuật toán chạy trong `ai/recommendation`; API khách hàng và việc tạo lịch vẫn thuộc Core Backend.

Kiểm tra thuật toán và API với cơ sở dữ liệu Testcontainers (PowerShell, từ `services/backend`):

```powershell
.\mvnw.cmd '-Dtest=RecommendationServiceTest,RecommendationTest,BookingChatLanguageTest' test
```

`RecommendationTest` dựng một container Python thật cùng PostgreSQL/RabbitMQ của Testcontainers. Test gửi yêu cầu qua API backend tới Python, kiểm tra khóa nội bộ, và ngắt container Python để xác minh backend trả 503. Kiểm thử Java không dùng mô hình giả để thay kết quả này.

Kiểm tra riêng thuật toán Python từ gốc repo:

```powershell
docker compose run --rm --no-deps ai-recommendation python -m unittest discover -s tests -v
```

Các kiểm thử bao gồm so sánh combo/dịch vụ lẻ, không tính trùng, quy tắc bao phủ dịch vụ cơ bản, giới hạn ngân sách/thời gian, giá 0, cá nhân hóa theo lịch sử hoàn tất, dữ liệu combo không còn khả dụng, quyền sở hữu, xác thực/phân quyền API, đầu vào sai, cập nhật giá và không tạo booking khi xem gợi ý.
