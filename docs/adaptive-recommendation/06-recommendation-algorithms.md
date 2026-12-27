# 06. Sinh phương án và xếp hạng V1, V2

## 6.1. Ký hiệu và miền quyết định

Gọi U là tập nhu cầu dịch vụ lẻ, L là tập ID dịch vụ đã hoàn thành của thú cưng và C là tập phương án hợp lệ. Với phương án i, ký hiệu Aᵢ là tập ID đặt trực tiếp, pᵢ là tổng giá niêm yết, tᵢ là tổng phút. Đặt pₘᵢₙ và tₘᵢₙ là hai giá trị nhỏ nhất trên **toàn bộ C**. Hai giá trị có thể thuộc hai phương án khác nhau. Khi C rỗng, hai cực tiểu để trống, không thực hiện phép chia.

`RecommendationService.catalog` lấy dịch vụ đang hoạt động, không yêu cầu bác sĩ và không bị bộ nhận diện lâm sàng loại. `PetService.careHistory` lọc mục dịch vụ hoàn thành theo đúng chủ và thú cưng. Danh mục gửi sang Python có ID thành phần gói và các ID được bao phủ mở rộng. Bộ sinh chỉ xét phương án mua lẻ và **tối đa một gói mỗi phương án**. Không liệt kê tích Descartes của nhiều gói.

### Mã giả sinh ứng viên

```text
SinhPhuongAn(U, danhMuc)
    lập bảng tra dịch vụ theo ID
    xác nhận U có 1 đến 6 ID lẻ phân biệt và còn khả dụng
    coSo ← danh sách các dịch vụ lẻ trong U
    ghi tổng giá và phút của coSo làm mốc so sánh
    thêm coSo vào bảng phương án, khóa là bộ UUID tăng dần
    với từng gói g có thành phần trong danhMuc
        nếu có thành phần thiếu hoặc là gói lồng nhau thì bỏ qua
        baoPhu ← includedServiceIds(g) ∪ coveredServiceIds(g)
        nếu baoPhu ∩ U rỗng thì bỏ qua
        thêm [g] cùng các dịch vụ lẻ thuộc U trừ baoPhu
        dùng cùng quy tắc khóa để loại trùng
    trả về bảng phương án và mốc so sánh
```

### Mã giả lọc ràng buộc cứng

```text
Loc(bangPhuongAn, nganSach, gioiHanPhut, L)
    C ← danh sách rỗng
    với mỗi phương án đã bao phủ nhu cầu
        t ← tổng phút của các mục đặt trực tiếp
        nếu t > gioiHanPhut thì bỏ qua
        p ← tổng giá của các mục đặt trực tiếp
        nếu có nganSach và p > nganSach thì bỏ qua
        quen ← các mục đặt trực tiếp có ID trong L
        thêm (các mục, p, t, quen) vào C
    nếu C rỗng thì giải thích giới hạn từ bảng trước lọc
    trả về C
```

Trong `ai/recommendation/main.py`, cả hai đoạn thuộc `generate_plans`. `explain_limits` dùng các phương án trước lọc để gợi ý điều chỉnh. Gói tính giá và phút một lần. ID của một dịch vụ con từng dùng không tự làm cho ID của gói trở thành quen thuộc. `savings` bằng phần dương của giá mua lẻ trừ giá phương án, không cộng thêm vào điểm.

## 6.2. Ba đặc trưng

| Ký hiệu | Công thức | Ý nghĩa |
|---|---|---|
| Pᵢ | 1 nếu pᵢ = 0, còn lại pₘᵢₙ / pᵢ | Phương án rẻ nhất đạt 1. Nếu có gói miễn phí thì mọi phương án có giá dương đạt 0 về giá |
| Tᵢ | tₘᵢₙ / tᵢ | Phương án nhanh nhất đạt 1. Số phút phải dương |
| Hᵢ | số phần tử của (Aᵢ ∩ L) chia cho số phần tử của Aᵢ | Tỷ lệ ID từng dùng. L rỗng thì Hᵢ = 0 |

Các đại lượng đều nằm trong [0, 1]. Nếu H bằng 0 cho mọi ứng viên, phần lịch sử không góp điểm. Hệ thống giữ nguyên trọng số, không tự chia phần dư cho hai tiêu chí còn lại. Nếu toàn bộ dịch vụ đều quen, H bằng 1 cho mọi phương án nên đóng góp này không phân biệt thứ tự.

## 6.3. V1 và phép làm tròn

**Score₁ = 40 + round₂(35P) + round₂(15T) + round₂(10H).**

40 điểm phản ánh đã đáp ứng đủ nhu cầu. Ba hệ số còn lại là giá trị cố định của `rank_v1`. Khi tính thành phần, mã nhân hệ số với tử trước khi chia. Hàm `rounded` dùng `Decimal(str(value)).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)` rồi chuyển sang số thực. Hàm gọi lại `rounded` khi cộng bốn trường để trả về và xếp hạng. Đường tính V1 dùng ngữ cảnh thập phân thông thường, Java đối chiếu bằng 28 chữ số cho các phép chia V1.

Chẳng hạn P = 5/6, T = 30/31, H = 0 cho 40 + 29,17 + 14,52 = **83,69**. Chỉ làm tròn ở cuối sẽ ra 83,68. `v1_diagnostics` có thể trả `rawScore` theo trọng số mặc định để lưu dấu vết. Khóa xếp hạng V1 vẫn là điểm đã làm tròn. Ca kiểm tra là `test_v1_rounds_components_independently_of_diagnostics`.

## 6.4. V2 và chính sách sai số

Gọi W = (wₚ, wₜ, wₕ) là ba trọng số cho lượt hỏi. Công thức lý tưởng và phép chuyển sang thang điểm API được viết dưới đây.

```text
S          = wₚP + wₜT + wₕH
rawScore   = min(1, S)
ScoreAPI   = 40 + 60 × rawScore
score      = round₂(ScoreAPI)
components = [40, round₂(60wₚP), round₂(60wₜT), round₂(60wₕH)]
```

Nếu tổng trọng số bằng 1 thì S là tổ hợp lồi, nằm trong [0, 1]. Mỗi trọng số phải hữu hạn và thuộc [0, 1]. Hàm `_weights` cũng từ chối số dưới chuẩn (subnormal). Tổng được kiểm tra với độ chính xác đủ để phân biệt sai lệch sát biên **|Σw − 1| ≤ 10⁻⁹**. Do dung sai, S có thể hơi lớn hơn 1. `_score` chỉ chặn tích vô hướng cuối ở cận trên 1, không chia lại trọng số, không ép từng thành phần để tổng hiển thị khớp. Trọng số vượt dung sai bị từ chối.

Ví dụ W = [0.5, 0.5, 0.000000001] với P = T = H = 1 cho S = 1,000000001 và `rawScore = 1`. Nếu tổng nhỏ hơn 1 một lượng hợp lệ thì giữ nguyên. Nội bộ dùng 34 chữ số có nghĩa và `ROUND_HALF_EVEN`. Phần hiển thị dùng `ROUND_HALF_UP` đến hai chữ số thập phân, độc lập cho tổng và từng thành phần. Xem [Decimal của Python](https://docs.python.org/3.11/library/decimal.html) và [MathContext của Java](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/math/MathContext.html).

### Mã giả xếp hạng thích nghi

```text
XepHang(C, W, L)
    kiểm tra W, chuyển L thành tập ID và kiểm tra kiểu UUID
    nếu C rỗng thì trả hai cực tiểu trống và danh sách rỗng
    từ chối phương án trùng tập ID
    tính pMin, tMin trên C
    với mỗi i trong C
        P ← 1 nếu pᵢ = 0, ngược lại pMin / pᵢ
        T ← tMin / tᵢ
        H ← số ID quen trong Aᵢ / số ID trong Aᵢ
        r ← min(1, wₚP + wₜT + wₕH)
        lưu r, điểm gốc, điểm hiển thị và các thành phần
    sắp tăng theo bộ (−r, pᵢ, tᵢ, bộ UUID tăng dần)
    đánh hạng từ 1 cho toàn tập
    trả toàn bảng xếp hạng cho bên gọi lấy tối đa ba dòng
```

V1 cũng phá hòa theo giá, phút rồi dãy UUID tăng dần, sau khi so điểm hiển thị giảm dần. V2 dùng `raw_score` giảm dần. Trong ca `rounded_tie`, ba giá trị hiển thị 100,00 vẫn xếp B trước A vì 1 lớn hơn 1 − 10⁻³³. Không nên dựng lại thứ hạng từ điểm đã hiển thị.

## 6.5. Định tuyến ở Backend

```text
ChonCheDo(khach, thuCung, uuTien, coLichSu, honHop)
    nếu honHop thì trả V1 MIXED_V1
    nếu cờ tắt thì trả V1 FEATURE_DISABLED
    đọc hồ sơ theo đúng cặp khách và thú cưng
    nếu không dựng được hồ sơ vì dữ liệu sai thì trả V1 INVALID_PROFILE
    nếu thiếu hồ sơ hoặc số phản hồi = 0 thì trả V1 COLD_START
    nếu khóa cặp sai hoặc trọng số không truyền được thì trả V1 INVALID_PROFILE
    nếu có ưu tiên và (khác ưu tiên quen thuộc hoặc coLichSu)
        trả V2 EXPLICIT_PRIORITY với vector đơn vị và phiên bản đã đọc
    trả V2 ADAPTIVE với trọng số hồ sơ và phiên bản đã đọc
```

`RecommendationRouting.select` phân biệt dữ liệu hồ sơ không hợp lệ với lỗi truy cập kho dữ liệu. Không coi sự cố hạ tầng là hồ sơ mới. Các nhánh V1 lưu trọng số mặc định và phiên bản dùng để xếp là 0 khi có tracking. Trong V2, nếu chỉ yêu cầu quen thuộc nhưng thiếu lịch sử thì trả `ADAPTIVE`, `priorityApplied=false` và giải thích nguyên nhân. Ưu tiên dùng được thay trọng số của lượt hỏi. Phản hồi hợp lệ sau đó vẫn cập nhật trên hồ sơ lưu hiện tại.

## 6.6. Vì sao phải tính toàn tập trước khi lấy ba hạng đầu

Dữ liệu từ `logs/bao-cao-2.6.1.md`, `logs/bao-cao-2.6.md` và ca `outside_top3` trong [bảng ca biên](../experiments/adaptive-v2/edge_cases.csv). Không có lịch sử. Ba gói B, C, D đều chứa nhu cầu A và một dịch vụ bổ sung. Sau 10 phản hồi về thời gian, W = [0.203395756725, 0.738491169925, 0.05811307335].

| Phương án | Đồng | Phút | P | T | Điểm và hạng V1 | Điểm và hạng V2 |
|---|---:|---:|---:|---:|---|---|
| A | 100.000 | 60 | 1 | 1/2 | 82,50 · 1 | 74,36 · 2 |
| B | 110.000 | 60 | 10/11 | 1/2 | 79,32 · 2 | 73,25 · 3 |
| C | 120.000 | 60 | 5/6 | 1/2 | 76,67 · 3 | 72,32 · 4 |
| D | 200.000 | 30 | 1/2 | 1 | 72,50 · 4 | 90,41 · 1 |

Hạng tư mỗi cột được suy từ công thức và bảng toàn tập, API chỉ trả ba hạng đầu. D có S = 0,203395756725 × 0,5 + 0,738491169925 = 0,8401890482875. Cắt theo V1 trước sẽ làm mất D và thay tₘᵢₙ từ 30 thành 60. Khi đó cả tập lựa chọn lẫn thang chuẩn hóa đều sai.

## 6.7. Chi phí tính toán

Gọi N là số mục danh mục, E là tổng số liên kết thành phần và bao phủ, U₀ là số nhu cầu (tối đa 6), M là số phương án trước lọc (tối đa một cộng số gói), K là số hợp lệ, L₀ là số ID lịch sử. Xét phép toán thập phân có độ chính xác cố định và tra cứu bảng băm trung bình hằng số.

| Công đoạn | Thời gian | Bộ nhớ và lưu ý |
|---|---|---|
| Lập bảng tra, duyệt gói, sắp ID và lọc | O(N + E + M U₀ log(U₀ + 1)) | O(N + E + M U₀ + L₀) kể cả danh mục, lịch sử và danh sách trước lọc |
| Chấm và sắp V2 | O(L₀ + K U₀ log(U₀ + 1) + K log(K + 1) U₀) | O(L₀ + K U₀). Giữ toàn bộ dòng, có thể so đến U₀ ID khi hòa |
| V1 | Cùng bậc sắp xếp khi U₀ cố định, thêm chi phí dựng nội dung cho mọi ứng viên trước cắt | V1 tạo lời giải thích và danh sách mục cho cả K. V2 tạo `option` cho tối đa ba dòng |
| Lập danh sách dịch vụ thêm | Với gói có b thành phần và e liên kết phủ của các thành phần, duyệt O(b + e), thêm tối đa O(b log(b + 1)) để sắp tên | Tính riêng cho mỗi lần gọi `option`. Kích thước gói không bị đồng nhất với số nhu cầu |
| EMA | O(r) để đọc r lý do đầu vào, O(1) cho ba tọa độ sau chuẩn hóa | O(1) trạng thái tính. Bảng phản hồi tăng theo số lần học đã lưu |

Với số ID mỗi phương án bị chặn, riêng bước sắp xếp là O(K log K). Java còn sắp danh mục và dựng lại ứng viên trong `RecommendationValidator.validate`. Truy vấn dữ liệu, ghi dấu vết, truyền HTTP, phát sinh giải thích và chờ khóa không nằm trong ước lượng cho hàm xếp hạng thuần. [Kết quả đo](09-experimental-evaluation.md) tách các tầng này.
