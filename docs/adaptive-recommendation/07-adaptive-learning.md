# 07. Học sở thích và ví dụ tính tay

## 7.1. Từ lý do đến vector

Ba trục theo thứ tự của `RecommendationPreference.Criterion` là giá thấp (P, `LOW_PRICE`), thời gian ngắn (D, `SHORT_DURATION`) và dịch vụ quen (H, `FAMILIAR_SERVICE`). Chữ D chỉ lý do về thời lượng, tương ứng đặc trưng T trong chương 06. Với tập lý do phân biệt R khác rỗng, mỗi trục được chọn nhận 1/|R|. Số lần lặp trong một lần gửi không làm tăng ảnh hưởng của lý do.

```text
Vector(lyDo)
    từ chối tập null, phần tử null hoặc lý do ngoài miền
    R ← loại trùng và sắp theo thứ tự P, D, H
    nếu R rỗng thì từ chối
    q ← 1 / số phần tử R theo DECIMAL128
    trả về (q nếu P thuộc R, q nếu D thuộc R, q nếu H thuộc R)
    dùng 0 ở mọi vị trí không được chọn
```

Lấy W₀ = [35/60, 15/60, 10/60] và α = 0,1. Bảng ghi cả bảy đầu vào có thể có và kết quả **một lần** học từ cùng W₀. Dấu chấm trong vector là dấu thập phân.

| R | Vector F | W₁ theo thứ tự giá, phút, quen |
|---|---|---|
| P | [1, 0, 0] | [0.625, 0.225, 0.15] |
| D | [0, 1, 0] | [0.525, 0.325, 0.15] |
| H | [0, 0, 1] | [0.525, 0.225, 0.25] |
| P, D | [1/2, 1/2, 0] | [0.575, 0.275, 0.15] |
| P, H | [1/2, 0, 1/2] | [0.575, 0.225, 0.20] |
| D, H | [0, 1/2, 1/2] | [0.525, 0.275, 0.20] |
| P, D, H | [1/3, 1/3, 1/3] | ≈ [0.558333333333, 0.258333333333, 0.183333333333] |

Với hai lý do P và D, phần giữ lại là [0.525, 0.225, 0.15]. Cộng thêm [0.05, 0.05, 0] cho hàng thứ tư. Với ba lý do, cộng 0,1/3 vào từng trục. Chọn cả ba kéo hồ sơ về phân bố đều. Đây vẫn là một lần học. Bảng đối chiếu ở `logs/bao-cao-2.4.md`, mục 4 bảng D và `scripts/data/ema_java_2_4.csv`.

## 7.2. EMA, ảnh hưởng của α và hội tụ

**Wₙ₊₁ = (1 − α)Wₙ + αFₙ₊₁**, với 0 < α ≤ 1. Hệ số mặc định là 0,1 trong `PreferenceCalculator.DEFAULT_ALPHA`.

```text
CapNhat(W, lyDo, α)
    xác nhận W hợp lệ và 0 < α ≤ 1
    F ← Vector(lyDo)
    a ← 1 − α
    với từng trục i
        giu ← a × W[i]
        moi ← α × F[i]
        Wmoi[i] ← giu + moi
    kiểm tra miền và tổng của Wmoi, trả về Wmoi
```

Mỗi phép trừ, nhân và cộng ở trên dùng `BigDecimal` với `DECIMAL128`, 34 chữ số có nghĩa, làm tròn gần nhất và chọn chữ số chẵn khi ở giữa. Hai tích được làm tròn riêng trước phép cộng. `Weights` bỏ số 0 tận cùng và kiểm tra tổng chính xác trong dung sai 10⁻⁹. Kết quả ba lý do ở bảng trên đã rút gọn khi trình bày, sai số tổng trong phép tính Java ghi nhận ở bước 2.4 là 10⁻³⁴.

Vì tổng ban đầu và tổng vector mục tiêu đều bằng 1 trong số học chính xác, tổng sau cập nhật là (1 − α) × 1 + α × 1 = 1. Mỗi tọa độ là trung bình có trọng số của hai số trong [0, 1], do đó vẫn thuộc đoạn này. Khai triển n bước cho ta

```text
Wₙ = (1 − α)ⁿ W₀ + α × Σ (1 − α)^(n − i) Fᵢ, với i từ 1 đến n
Nếu mọi Fᵢ = F thì Wₙ − F = (1 − α)ⁿ (W₀ − F).
```

Với α = 0,1, sau 10 lần học còn 0,9¹⁰ = 0,3486784401 phần ảnh hưởng của điểm khởi đầu. Hệ số càng lớn càng nhanh quên, đồng thời một lần nhập sai cũng có ảnh hưởng lớn hơn. Nếu α = 1, một phản hồi thay toàn bộ vector. Với cùng hai tín hiệu P, D, kết quả khi đưa D cuối trừ kết quả khi đưa P cuối là α²(Fᴅ − Fᴘ). Thứ tự thật sự có ảnh hưởng. Kết luận hội tụ về F chỉ áp dụng khi tín hiệu cố định. Không có cơ chế tự quên theo thời gian lịch khi khách ngừng phản hồi.

## 7.3. Giao dịch phản hồi

```text
NhanPhanHoi(khachDaXacThuc, maGoiY, maPhuongAn, lyDo)
    bắt đầu giao dịch của submitFeedback
    kiểm tra ID và chuẩn hóa tập lý do
    đọc yêu cầu đúng chủ để biết thú cưng
    khóa chia sẻ thú cưng đang hoạt động, khóa cập nhật yêu cầu
    nếu đã có phản hồi thì so phương án và lý do
        giống nhau → trả bản đã lưu, khác nhau → xung đột
    kiểm tra cờ bật và chế độ cho phép học
    đọc phương án thuộc yêu cầu, bắt buộc OFFERED và SELECTED
    kiểm tra thời điểm máy chủ trong [selectedAt, selectedAt + 24 giờ)
    lấy hoặc tạo hồ sơ đúng cặp rồi khóa để cập nhật
    sau ← CapNhat(trọng số hiện tại, lý do, 0.1)
    kiểm tra lại thời hạn sau khi chờ khóa, lấy thời điểm chấp nhận
    chèn nếu chưa có, lưu trước, sau và phiên bản kế tiếp
    nếu không chèn được vì đã tồn tại thì đối chiếu như gửi lại
    cập nhật hồ sơ có điều kiện theo số lần học cũ
    đối chiếu bản ghi, cặp khóa, trọng số và phiên bản
    thành công → cam kết cùng giao dịch, lỗi → hoàn tác
```

Phản hồi trùng được xét sau kiểm tra quyền và trước kiểm tra cờ, thời hạn dành cho lần học mới. Do đó gửi lại cùng lý do sau khi hết hạn có thể nhận xác nhận của lần cũ. Khóa phiên bản trong phản hồi là số lần học ngay sau lần đó, có thể nhỏ hơn số hiện tại. Hai yêu cầu gợi ý khác nhau có thể dùng cùng một phiên bản để xếp hạng. Khi phản hồi đến, hệ thống lấy hồ sơ hiện tại dưới khóa. Không dùng ảnh chụp cũ hay vector ưu tiên tức thời làm điểm xuất phát thay cho hồ sơ.

## 7.4. Một phản hồi đổi thứ hạng như thế nào

Dùng ca `step_2_7` trong [edge_cases.csv](../experiments/adaptive-v2/edge_cases.csv), cũng là tình huống kiểm thử HTTP DIRECT và Chat. Khách chưa có hồ sơ, không có lịch sử và không đưa ưu tiên tức thời. Hai phương án đáp ứng cùng nhu cầu với ngân sách 300.000 đồng, giới hạn 90 phút. Giá nhỏ nhất bằng 100.000 đồng, thời lượng ngắn nhất bằng 30 phút.

| Phương án | Đồng | Phút | P | T | H | Cộng điểm V1 | Hạng |
|---|---:|---:|---:|---:|---:|---|---:|
| A, dưỡng mượt | 100.000 | 60 | 100/100 = 1 | 30/60 = 1/2 | 0 | 40 + 35 + 7,50 + 0 = **82,50** | 1 |
| B, gói siêu tốc | 140.000 | 30 | 100/140 = 5/7 | 30/30 = 1 | 0 | 40 + 25 + 15 + 0 = **80,00** | 2 |

Khách chọn B. Đến đây chưa có học. Khi khách gửi `SHORT_DURATION` hợp lệ, F = [0, 1, 0]. Tính lần lượt wₚ = 0,9 × 35/60 = 0,525, wₜ = 0,9 × 15/60 + 0,1 = 0,325 và wₕ = 0,9 × 10/60 = 0,15. Hồ sơ phiên bản 1 là **[0.525, 0.325, 0.15]**.

| Phương án | Tích cho giá | Tích cho phút | Tích cho quen | S | Cộng điểm V2 | Hạng |
|---|---:|---:|---:|---:|---|---:|
| A | 0,525 | 0,1625 | 0 | 0,6875 | 40 + 31,50 + 9,75 + 0 = **81,25** | 2 |
| B | 0,525 × 5/7 = 0,375 | 0,325 | 0 | 0,7000 | 40 + 22,50 + 19,50 + 0 = **82,00** | 1 |

B còn kém A 9 điểm về giá, nhưng hơn 9,75 điểm về thời gian. Khoảng cách ròng là 0,75 điểm. Thứ tự đổi ngay cả khi trọng số giá vẫn lớn hơn trọng số thời gian. Cần gửi **mã yêu cầu mới** để quan sát hiệu ứng này.

## 7.5. Ba kiểm tra bổ sung

**Giá bằng 0.** Với W sau 10 lần chọn P, [0.854717316625, 0.087169610025, 0.05811307335], lịch sử rỗng, ba phương án lần lượt là (0 đồng, 90 phút), (100.000 đồng, 60 phút), (200.000 đồng, 30 phút). Khi pₘᵢₙ = 0, các cặp (P,T) là (1,1/3), (0,1/2), (0,1). Điểm tương ứng 93,03, 42,62 và 45,23. Hai phương án thu tiền chỉ còn phân biệt bằng phút trong ví dụ này. Xem bảng D ở `logs/bao-cao-2.6.1.md`.

**Dịch vụ quen.** Giữ W = [0.203395756725, 0.087169610025, 0.70943463325] sau 10 H. Dùng A giá 100.000 đồng trong 60 phút và B giá **200.000 đồng** trong 30 phút. Khi L rỗng, A đạt 54,82 và B đạt 51,33. Nếu L chứa đúng ID của B, H của B tăng từ 0 lên 1, S tăng từ 0,1888674883875 lên 0,8983021216375, B đạt 93,90 và vượt A. Đây là bộ giá khác mục 7.4. Xem bảng F của cùng báo cáo.

**Đổi sở thích trong 16 lượt.** Vẫn dùng cặp A và B ở ví dụ 200.000 đồng, lịch sử rỗng. Học 10 lần P rồi 6 lần D. Chênh lệch S của A trừ B bằng 0,5(wₚ − wₜ). Bảng đối chiếu [weights.csv](../experiments/adaptive-v2/weights.csv), kiểm thử `sixteenIndependentSelectionsLearnFromPriceThenDuration` và bảng C của Bước 2.6.1.

| Lần học | wₚ | wₜ | wₕ | A | B | Đầu bảng |
|---:|---:|---:|---:|---:|---:|---|
| 10 | 0,854717316625 | 0,087169610025 | 0,05811307335 | 93,90 | 70,87 | A |
| 15 | 0,50470202829389625 | 0,46098278302366225 | 0,0343151886824415 | 84,11 | 82,80 | A |
| 16 | 0,454231825464506625 | 0,514884504721296025 | 0,03088366981419735 | 82,70 | 84,52 | B |

Ở lần 16, trọng số thời lượng vượt trọng số giá. Thời điểm đổi hạng phụ thuộc cả độ chênh đặc trưng. Không suy ra quy tắc “sáu lần là đủ” cho mọi danh mục.
