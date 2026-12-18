# 09. Thực nghiệm và đánh giá

**Câu hỏi chính.** Khi một khách hàng liên tục cho biết cùng một lý do lựa chọn, hệ thống có đưa phương án tối ưu theo lý do đó lên đầu danh sách thường xuyên hơn không?

Trong 90 tình huống tổng hợp, sau 10 phản hồi nhất quán với α = 0,10, số tình huống đạt mục tiêu ở hạng nhất tăng từ **56 lên 86**, tương ứng **+33,33 điểm phần trăm**. Trong 69 tình huống chỉ có một đáp án tối ưu, số đạt tăng từ **44 lên 65**. Phân tích thứ hai được bổ sung sau thực nghiệm. Cả hai kết quả đo mức khớp với tiêu chí mô phỏng. Cần nghiên cứu người dùng để biết khách có chấp nhận phương án đó hay không.

[Thiết kế Bước 3.0](../experiments/adaptive-v2/experiment_protocol.md) · [Báo cáo thực nghiệm gốc](../experiments/adaptive-v2/evaluation_report.md) · [Bảng điều khiển ngoại tuyến](../experiments/adaptive-v2/index.html) · [Tổng hợp máy đọc được](../experiments/adaptive-v2/summary.json)

## 9.1. Thiết kế so sánh ghép cặp

**Đơn vị phân tích.** Mỗi mã S001–S090 đại diện cho một khách hàng, một thú cưng và một danh mục dịch vụ tổng hợp riêng. Bộ sinh `scripts/recommendation_data.py` dùng seed gốc 20261218, seed con bằng seed gốc cộng số thứ tự từ 1 đến 90. [Biên bản khóa dữ liệu](../experiments/adaptive-v2/preregistration.json) ghi SHA-256 của giao thức, đầu vào và nhãn. Đây là quy ước tiền định lưu tại kho dự án, chưa có đăng ký độc lập bên ngoài.

| Nhóm sở thích | Số tình huống | Mục tiêu chuẩn dùng để chấm | Lịch sử trống |
|---|---:|---|---:|
| P · `LOW_PRICE` | 30 | Tổng giá thấp nhất | 10 |
| D · `SHORT_DURATION` | 30 | Tổng số phút nhỏ nhất | 10 |
| H · `FAMILIAR_SERVICE` | 30 | Tỷ lệ ID dịch vụ đặt trực tiếp từng sử dụng cao nhất | 0 |

Ký hiệu P, D, H ở chương này chỉ nhóm phản hồi. Đại lượng chuẩn hóa thời lượng trong công thức xếp hạng vẫn ký hiệu T.

**Tạo tập ứng viên.** Mỗi danh mục có 8–12 dịch vụ lẻ và 5–15 gói gồm 2–4 dịch vụ. Số tình huống có 1, 2, 3, 4 nhu cầu lần lượt là 16, 30, 22, 22. Hàm `universe` liệt kê độc lập các tập con của nhu cầu kèm tối đa một gói liên quan, kiểm tra thành phần hợp lệ, phủ từng nhu cầu đúng một lần và áp dụng trần giá, thời lượng. Các trần được chọn theo thứ tự giá và thời lượng để còn ít nhất bốn ứng viên. Hệ quả là HR@3 có thể phân biệt hai bộ xếp hạng, nhưng mẫu ít đại diện cho khách chỉ có một vài lựa chọn.

| Số phương án trước lọc | Số phương án bị loại | Số hợp lệ | Khoảng số hợp lệ mỗi tình huống | Số tình huống có phương án bị loại |
|---:|---:|---:|---:|---:|
| 1.046 | 374 | 672 | 4–14 | 84/90 |

**Nhãn chuẩn.** Hàm `label` phân mức theo các giá trị **phân biệt** của tiêu chí chính trong tập hợp lệ. Từ tốt đến kém, các mức nhận nhãn 3, 2, 1 và 0 cho mọi mức còn lại. Mọi phương án nhãn 3 đều là mục tiêu. Với H, mỗi gói tính một ID và phép so sánh dùng phân số chính xác. Cả 30 tình huống H đều có lịch sử giúp phân biệt các phương án. Có thể dựng lại nhãn bằng cách nối [tình huống](../experiments/adaptive-v2/scenarios.csv) với [ứng viên](../experiments/adaptive-v2/candidates.csv) theo `scenarioId`. Định danh phương án `plan` là các UUID đã sắp xếp, nối bằng dấu cộng.

**Kiểm soát biến.** Hai phiên bản nhận cùng danh mục, nhu cầu, ngân sách, trần phút, lịch sử và không có ưu tiên tức thời. Các sự kiện học có ID yêu cầu, đề xuất, lựa chọn và dịch vụ tách khỏi lượt kiểm tra. Chúng cung cấp lý do giả định, không đưa ID mục tiêu vào hồ sơ để học. Lịch sử không được suy ra từ chuỗi lý do này. Việc tách ID và sinh nhãn trước xếp hạng giảm nguy cơ dùng lại đáp án kiểm tra. Tuy nhiên lý do huấn luyện trong bộ chính luôn chỉ đúng tiêu chí gán nhãn. Thiết kế thuận lợi cho mô hình học ba trọng số và chưa phản ánh đánh đổi đa chiều của khách hàng thực.

**Thực thi.** Trong `scripts/evaluate_recommendation.py`, hàm `rank` đối chiếu tập phương án, giá, phút và độ quen từ `generate_plans` với phép liệt kê độc lập, sau đó gọi `main.rank` của Python Recommendation. Hồ sơ được tính ngoại tuyến. Bước 3.0 ghi nhận 473 vector tham chiếu Java qua `verify_ema`. Quy trình này không lặp lại toàn bộ thao tác giao diện, xác thực, chọn và ghi phản hồi vào PostgreSQL cho mỗi lượt đo.

| Nhánh ghi trong `version` | Mốc phản hồi n | Mô hình thực thi trong `modelVersion` | Số lượt |
|---|---|---|---:|
| V1 | 0, 1, 3, 5, 10 | `knowledge-based-v1` | 450 |
| V2 | 0 | `knowledge-based-v1` do `COLD_START` | 90 |
| V2 | 1, 3, 5, 10 | `adaptive-v2` | 360 |

Tổng cộng **90 × 5 × 2 = 900 lượt đánh giá chính**. Mỗi mốc có 90 cặp V1–V2. Cả năm mốc dùng lại cùng 90 đơn vị độc lập. Các phép đo α, chuyển sở thích, nhiễu và thời gian được tách riêng.

## 9.2. Chỉ số và quy ước tính

Gọi N là số tình huống được chấm ở một mốc, rⱼ là hạng cao nhất của một mục tiêu trong ba kết quả đầu của tình huống j. Nếu không tìm thấy, quy ước rⱼ = ∞ và 1/rⱼ = 0. Hàm chỉ báo I nhận giá trị 1 khi điều kiện đúng và 0 khi điều kiện sai.

```text
HR@k  = (1/N) × Σⱼ I(rⱼ ≤ k)      với k = 1 hoặc 3
MRR@3 = (1/N) × Σⱼ (1/rⱼ)         với j chạy từ 1 đến N
```

HR@1 phản ánh phương án đầu tiên. HR@3 cho biết có ít nhất một mục tiêu trong danh sách trả về. MRR@3 phân biệt hạng 1, 2, 3 bằng đóng góp tương ứng 1, 1/2, 1/3. Để xét cả thứ tự của những phương án gần tối ưu, dùng nhãn gⱼᵢ tại hạng i.

```text
DCGⱼ@3 = Σᵢ [(2^gⱼᵢ − 1) / log₂(i + 1)]   với i từ 1 đến min(3, |Cⱼ|)
NDCG@3 = (1/N) × Σⱼ (DCGⱼ@3 / IDCGⱼ@3)
```

Cⱼ là toàn bộ tập hợp lệ. IDCG dùng các nhãn cao nhất trong Cⱼ theo thứ tự giảm dần. Các mức lợi ích 7, 3, 1, 0 do quy tắc chấm quy định. Trường hợp không có mục tiêu được tách khỏi mẫu số chất lượng. Bộ chính không có lượt bị loại.

**CVR** trong thực nghiệm là tỷ lệ vi phạm ràng buộc. Tử số đếm phương án trả về có ít nhất một lỗi, mẫu số đếm tất cả phương án trả về. Nếu không có đầu ra thì tỷ lệ không xác định. Chỉ số này không đo tỷ lệ đặt lịch.

## 9.3. Kết quả chính tại α = 0,10

V1 giữ nguyên HR@1 = 56/90 (62,22%), HR@3 = 82/90 (91,11%), MRR@3 = 0,7537 và NDCG@3 = 0,8243. Bảng sau ghi các kết quả V2 so với nền cố định đó. Tỷ lệ được trình bày đến hai chữ số thập phân, MRR và NDCG đến bốn chữ số. Chênh lệch tính từ số gốc trước khi làm tròn.

| n | HR@1 V2 | HR@3 V2 | MRR@3 V2 | NDCG@3 V2 | Chênh HR@1 (điểm phần trăm) |
|---:|---:|---:|---:|---:|---:|
| 0 | 62,22% | 91,11% | 0,7537 | 0,8243 | 0,00 |
| 1 | 67,78% | 95,56% | 0,8037 | 0,8616 | +5,56 |
| 3 | 81,11% | 97,78% | 0,8815 | 0,9159 | +18,89 |
| 5 | 88,89% | 98,89% | 0,9352 | 0,9462 | +26,67 |
| 10 | **95,56%** | **100,00%** | **0,9759** | **0,9822** | **+33,33** |

### Hình 9.1. Tỷ lệ đúng ở hạng nhất

![HR@1 qua năm mốc phản hồi](../experiments/adaptive-v2/charts/01-hr1.svg)

Nguồn nội bộ [metrics_by_feedback.csv](../experiments/adaptive-v2/metrics_by_feedback.csv). Sau một phản hồi đã có thêm 5 tình huống đúng, sau 10 phản hồi thêm 30. EMA tăng dần trọng số của chính tiêu chí gán nhãn. Chỉ có năm mốc quan sát, không thể kết luận mọi phản hồi trung gian đều làm tăng HR@1.

### Hình 9.2. Khả năng tìm thấy mục tiêu trong ba hạng đầu

![HR@3 của V1 và V2](../experiments/adaptive-v2/charts/02-hr3.svg)

Nguồn nội bộ [metrics_by_feedback.csv](../experiments/adaptive-v2/metrics_by_feedback.csv) và [raw_results.csv](../experiments/adaptive-v2/raw_results.csv). Tại n = 10, cả tám tình huống V1 trượt Top 3 đều tìm được mục tiêu với V2. V2 xét toàn bộ ứng viên hợp lệ trước khi cắt danh sách. HR@3 đạt 90/90 vẫn cho phép bốn tình huống có hạng nhất sai, vì chỉ cần một trong ba kết quả phù hợp.

### Hình 9.3. Thứ hạng nghịch đảo trung bình

![MRR@3 qua năm mốc](../experiments/adaptive-v2/charts/03-mrr3.svg)

Nguồn nội bộ [metrics_by_feedback.csv](../experiments/adaptive-v2/metrics_by_feedback.csv). Tại n = 10, số tình huống có hạng mục tiêu lần lượt là 1, 2, 3 và ngoài Top 3 bằng (56, 19, 7, 8) với V1 và (86, 3, 1, 0) với V2. Có thể kiểm tra trực tiếp MRR@3 V2 bằng (86 + 3/2 + 1/3) / 90 ≈ 0,9759. MRR chỉ xét mục tiêu đầu tiên. NDCG còn phản ánh chất lượng phần còn lại của danh sách.

### Hình 9.4. Chênh lệch giữa ba nhóm sở thích

![HR@1 theo nhóm sau 10 phản hồi](../experiments/adaptive-v2/charts/04-nhom.svg)

Nguồn nội bộ [metrics_by_profile.csv](../experiments/adaptive-v2/metrics_by_profile.csv). Mỗi hàng có 30 tình huống, n = 10.

| Nhóm | Đúng hạng nhất V1 → V2 | HR@1 V1 → V2 | Chênh (điểm phần trăm) | HR@3 V1 → V2 |
|---|---|---|---:|---|
| Giá | 26 → 28 | 86,67% → 93,33% | +6,67 | 100,00% → 100,00% |
| Thời gian | 20 → 28 | 66,67% → 93,33% | +26,67 | 90,00% → 100,00% |
| Quen thuộc | 10 → 30 | 33,33% → 100,00% | +66,67 | 83,33% → 100,00% |

V1 dành hệ số lớn nhất cho giá nên dư địa tăng của nhóm P chỉ còn 4 trường hợp. Nhóm H đóng góp 20/30 trường hợp mới đúng. Nhóm này có lịch sử phân biệt được phương án và 14 tình huống có nhiều đáp án. Mục 9.9 tách riêng ảnh hưởng của cách chấp nhận đồng hạng.

## 9.4. Hệ số học và chuyển sở thích

### Hình 9.5. Tác động của α đến tốc độ cải thiện HR@1

![HR@1 của V2 với năm hệ số học](../experiments/adaptive-v2/charts/05-alpha.svg)

Nguồn nội bộ [metrics_by_alpha.csv](../experiments/adaptive-v2/metrics_by_alpha.csv). Phép quét dùng lại các lượt chính, bổ sung [1.800 lượt V2](../experiments/adaptive-v2/alpha_raw.csv) cho bốn giá trị α còn lại.

| α | HR@1 sau 1 | Sau 3 | Sau 5 | Sau 10 | NDCG@3 sau 10 |
|---:|---:|---:|---:|---:|---:|
| 0,01 | 62,22% | 64,44% | 65,56% | 67,78% | 0,8616 |
| 0,05 | 65,56% | 70,00% | 76,67% | 88,89% | 0,9459 |
| 0,10 | 67,78% | 81,11% | 88,89% | 95,56% | 0,9822 |
| 0,20 | 75,56% | 92,22% | 96,67% | 100,00% | 0,9994 |
| 0,50 | 92,22% | 100,00% | 100,00% | 100,00% | 1,0000 |

Khi lý do ổn định, α lớn làm phần đóng góp của hồ sơ ban đầu (1 − α)ⁿ suy giảm nhanh hơn. Với α = 0,50, mốc đo đầu tiên đạt 90/90 là n = 3. Chưa có tập kiểm định độc lập để chọn α tối ưu. α = 0,10 vẫn là cấu hình được đánh giá chính.

### Hình 9.6. Trọng số khi chuyển từ ưu tiên giá sang thời lượng

![Chuỗi 10 phản hồi về giá rồi 10 phản hồi về thời lượng](../experiments/adaptive-v2/charts/06-trong-so.svg)

Nguồn nội bộ [weights.csv](../experiments/adaptive-v2/weights.csv), lọc `alpha=0.10`, `old=LOW_PRICE` và `new=SHORT_DURATION`. Tại lần cập nhật 15, trọng số giá 0,504702 vẫn lớn hơn trọng số thời lượng 0,460983. Tại lần 16, hai trọng số lần lượt là 0,454232 và 0,514885. Sáu phản hồi mới đủ đảo tương quan hai trọng số, nhưng mức chênh giá và phút giữa phương án vẫn quyết định khi nào Top 1 đổi.

### Hình 9.7. Kết quả theo sáu hướng chuyển sở thích

![Trạng thái đạt mục tiêu mới theo hướng chuyển](../experiments/adaptive-v2/charts/07-thich-nghi.svg)

Nguồn nội bộ [adaptation_results.csv](../experiments/adaptive-v2/adaptation_results.csv) và [adaptation_summary.csv](../experiments/adaptive-v2/adaptation_summary.csv). Mỗi hướng dùng lại 30 danh mục H để có lịch sử phân biệt, khởi tạo hồ sơ mới, học 10 lần lý do cũ rồi 10 lần lý do mới. Chấm theo mục tiêu mới ở m = 0 ngay trước khi đổi và m = 1…10 sau khi đổi. Toàn phép đo có 5 hệ số × 6 hướng × 30 tình huống × 11 mốc = 9.900 lượt.

| Hướng, α = 0,10 | Đúng ở m = 0 | Mới đạt | Trung vị m lần đầu đạt trong nhóm mới đạt | Chưa đạt tại m = 10 | Mã tình huống chưa đạt |
|---|---:|---:|---:|---:|---|
| P → D | 20 | 9 | 7 | 1 | S065 |
| P → H | 9 | 21 | 4 | 0 | — |
| D → P | 19 | 10 | 5 | 1 | S088 |
| D → H | 8 | 22 | 4 | 0 | — |
| H → P | 8 | 17 | 6 | 5 | S062, S064, S082, S084, S088 |
| H → D | 8 | 16 | 7,5 | 6 | S061, S062, S076, S078, S082, S089 |
| **Tổng** | **72** | **95** | — | **13** | **10 mã khác nhau** |

Một số phương án cùng tối ưu cho cả hai tiêu chí, ví dụ 19/30 danh mục ở hướng P → D có giao giữa hai tập mục tiêu. Vì vậy cần tách 72 cặp đã đúng lúc bắt đầu. Trong 108 cặp còn lại, **95/108 (87,96%)** đạt trong cửa sổ đo. Không ghi nhận mất lại mục tiêu sau khi đạt. Có 11/13 cặp chưa đạt xuất phát từ H. Riêng hướng H → D, trọng số mới vượt cũ ở m = 5 trong khi trung vị thời điểm lên hạng nhất là 7,5. Các cặp dùng lại cùng danh mục và thời gian theo dõi dừng ở m = 10.

## 9.5. Phản hồi nhiễu và tín hiệu đa tiêu chí

### Hình 9.8. HR@1 khi thay ngẫu nhiên lý do phản hồi

![Độ nhạy theo α và xác suất thay lý do](../experiments/adaptive-v2/charts/08-nhieu.svg)

Nguồn nội bộ [robustness_results.csv](../experiments/adaptive-v2/robustness_results.csv), [noise_runs.csv](../experiments/adaptive-v2/noise_runs.csv) và [noise_raw.csv](../experiments/adaptive-v2/noise_raw.csv). Mỗi bước có xác suất thay lý do bằng một trong hai lý do khác, đồng xác suất. Nhãn gốc được giữ nguyên. Lặp j = 0…9 dùng seed con cộng 100.000 × (j + 1) và cùng các lần rút ngẫu nhiên giữa các α và mức nhiễu. Tổng cộng 5 × 4 × 10 × 90 = 18.000 lượt đánh giá sau 10 phản hồi.

| Xác suất nhiễu | Tỷ lệ thực thay | HR@1 trung bình, α = 0,10 | Độ lệch chuẩn mẫu HR@1 (điểm phần trăm) | HR@3 | MRR@3 | NDCG@3 |
|---:|---:|---:|---:|---:|---:|---:|
| 0% | 0,00% | 95,56% | 0,00 | 100,00% | 0,9759 | 0,9822 |
| 10% | 10,02% | 93,89% | 1,59 | 99,56% | 0,9644 | 0,9699 |
| 20% | 19,68% | 92,44% | 1,37 | 99,11% | 0,9530 | 0,9545 |
| 30% | 29,22% | 87,00% | 1,96 | 97,89% | 0,9191 | 0,9306 |

Độ lệch chuẩn lấy trên 10 giá trị trung bình của 90 tình huống. Khi xác suất nhiễu đạt 30%, HR@1 giảm 8,56 điểm phần trăm so với chuỗi sạch ở α = 0,10. Đếm bổ sung trên 900 lượt lặp ở cấu hình này cho thấy 16 lượt giảm RR so với V1 và 12 lượt mất hạng nhất đúng. Với α = 0,50 có 55 lượt giảm RR. Phản hồi sai gần cuối chuỗi được EMA đặt trọng số cao hơn phản hồi cũ. Phép thử chỉ thay lý do ngẫu nhiên, chưa bao quát sai lệch có hệ thống.

**Minh họa thứ tự phản hồi.** S005 ở mức nhiễu 30%, α = 0,10, có cùng 7 lý do P, 1 D và 2 H trong hai lần lặp. Chuỗi `PHPPPDPPPH` ở lần lặp chỉ số 7 giữ mục tiêu hạng 1, chuỗi `PPPDPHPPPH` ở chỉ số 9 đưa mục tiêu xuống hạng 3. Hai chuỗi có cùng tần số lý do nhưng khác thứ tự.

**Các phép thử bổ sung.** Theo [stress_results.csv](../experiments/adaptive-v2/stress_results.csv) và [stress_raw.csv](../experiments/adaptive-v2/stress_raw.csv), bộ 450 lượt cho các kết quả sau.

| Thay đổi điều kiện | Số lượt được chấm | HR@1 | Giới hạn diễn giải |
|---|---:|---:|---|
| 10 lần chọn hai lý do | 90/90 | 72,22% | Thêm lý do kế tiếp theo vòng P, D, H nhưng vẫn chấm theo tiêu chí chính |
| 10 lần chọn cả ba lý do | 90/90 | 63,33% | Vector chia đều làm tín hiệu về tiêu chí chính kém rõ ràng |
| Xóa lịch sử | 60/90 | 95,00% | Loại 30 trường hợp H có cùng độ quen ở mọi phương án |
| 200 lần cùng lý do | 90/90 | 100,00% | Trọng số gần tập trung vào một chiều, chưa đo sự hài lòng dài hạn |
| Đổi nhu cầu | 75/90 | 100,00% | Loại 15 trường hợp H không phân biệt được, 15/75 lượt được chấm chỉ có một hoặc hai lựa chọn |

## 9.6. Hiệu năng cục bộ

### Hình 9.9. Thời gian trung bình theo kích thước danh mục

![Ba phép đo Python, HTTP và Java Workflow](../experiments/adaptive-v2/charts/09-thoi-gian.svg)

Nguồn nội bộ [performance_results.csv](../experiments/adaptive-v2/performance_results.csv), [performance_samples.csv](../experiments/adaptive-v2/performance_samples.csv) và [environment.json](../experiments/adaptive-v2/environment.json).

Môi trường ghi nhận Windows AMD64, Intel Core i7-12650H, Python 3.11.9, Uvicorn 0.55.0 và Java 21.0.12.1. Mỗi danh mục gồm hai dịch vụ lẻ và các gói cùng phủ một nhu cầu. Ngân sách 220.000 đồng, tối đa 90 phút, lịch sử trống. V2 dùng hồ sơ sau 10 phản hồi D. Mỗi tổ hợp tầng, cỡ và phiên bản có 10 lượt làm nóng, 100 lượt đo, luân phiên thứ tự V1/V2. Tổng cộng 300 lượt làm nóng và 3.000 mẫu thời gian.

- Phép đo Python bao quanh `main.rank` sau khi xác thực đối tượng yêu cầu.
- HTTP FastAPI dùng kết nối TCP cục bộ giữ mở, từ gửi POST đến đọc hết phản hồi.
- Java đo lời gọi `RecommendationWorkflow.recommend` qua đối tượng đại diện của Spring, gồm đọc dữ liệu, HTTP đến Python, kiểm tra đầu ra và ghi nhận trên PostgreSQL tạm. Phép đo loại phần HTTP vào Java và trình duyệt. Mã đo ở `scripts/recommendation_benchmark.py` và `scripts/tests/WorkflowBenchmark.java`.

Bảng ghi **trung bình / P95**, đơn vị mili giây. P95 là phân vị 95% nội suy trên các mẫu đã sắp tăng.

| Cỡ | Hợp lệ | Python V1 | Python V2 | HTTP V1 | HTTP V2 | Java V1 | Java V2 |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 10 | 8 | 0,63 / 1,59 | 0,59 / 1,42 | 2,15 / 4,60 | 2,05 / 2,55 | 49,14 / 128,14 | 49,09 / 111,26 |
| 50 | 31 | 1,39 / 2,13 | 1,17 / 1,85 | 3,74 / 4,98 | 3,71 / 5,52 | 40,56 / 68,68 | 42,94 / 94,84 |
| 100 | 63 | 2,49 / 3,16 | 2,06 / 2,48 | 6,10 / 7,71 | 5,76 / 7,27 | 40,64 / 66,16 | 40,30 / 79,93 |
| 200 | 128 | 4,76 / 5,61 | 4,15 / 4,70 | 9,40 / 13,01 | 10,30 / 23,22 | 48,87 / 104,62 | 46,32 / 100,28 |
| 500 | 321 | 12,32 / 13,61 | 11,06 / 23,85 | 21,54 / 38,50 | 20,65 / 35,55 | 64,67 / 105,69 | 63,62 / 132,52 |

Ở 500 mục, thời gian Java trung bình của V2 so với V1 giảm 1,05 ms nhưng P95 tăng 26,84 ms. Số ứng viên hợp lệ tăng từ 8 lên 321 khi cỡ danh mục tăng, kéo theo nhiều công việc sinh và xếp hạng hơn. JVM và bộ nhớ đệm có thể ảnh hưởng các lượt sau. Ba phép đo có phạm vi chồng lấn, không cộng thời gian từng tầng. Kết quả tuần tự trên một máy chưa cho biết độ trễ khi có nhiều yêu cầu đồng thời hoặc tải triển khai thực tế.

## 9.7. So sánh theo cặp và độ bất định

### Hình 9.10. Số tình huống có RR@3 tốt hơn, bằng hoặc kém V1

![So sánh RR@3 trong từng cặp cùng tình huống](../experiments/adaptive-v2/charts/10-so-cap.svg)

Nguồn nội bộ [metrics_by_feedback.csv](../experiments/adaptive-v2/metrics_by_feedback.csv). Ở mốc 10, RR@3 tăng ở 34 cặp, bằng ở 56 cặp và giảm ở 0 cặp. Trong 34 cặp tiến bộ, 30 chuyển lên hạng nhất đúng, bốn cặp còn lại cải thiện ở hạng 2 hoặc 3. Lý do lặp lại cùng hướng với tiêu chí chấm giải thích xu hướng này. Khi có nhiễu vẫn có cặp giảm RR như ở mục 9.5.

**Bootstrap ghép cặp phân tầng.** Hàm `bootstrap` lấy có hoàn lại 30 cặp theo từng nhóm P, D, H. Mỗi lần lấy mẫu giữ nguyên hai phiên bản của cùng tình huống. Tính chênh lệch trung bình V2 trừ V1, lặp 5.000 lần với seed 20261218, dùng cùng chỉ số lấy mẫu ở các mốc. Hai đầu khoảng tin cậy 95% là phân vị 2,5% và 97,5% nội suy tuyến tính tại vị trí (5.000 − 1) × p tính từ 0.

| n | Chênh HR@1 (điểm phần trăm) | Khoảng 95% | Chênh MRR@3 | Khoảng 95% |
|---:|---:|---|---:|---|
| 0 | 0,00 | 0,00 đến 0,00 | 0,0000 | 0,0000 đến 0,0000 |
| 1 | +5,56 | 1,11 đến 10,00 | +0,0500 | 0,0241 đến 0,0778 |
| 3 | +18,89 | 12,22 đến 26,67 | +0,1278 | 0,0870 đến 0,1704 |
| 5 | +26,67 | 18,89 đến 34,44 | +0,1815 | 0,1333 đến 0,2333 |
| 10 | **+33,33** | **25,56 đến 41,11** | **+0,2222** | **0,1648 đến 0,2796** |

Hai nhánh cùng chạy V1 khi chưa có phản hồi, nên khoảng tại mốc 0 thu về một điểm. Các khoảng được tính riêng cho từng mốc, phản ánh biến thiên khi lấy lại mẫu từ chính ba nhóm mô phỏng. Chúng chưa bao hàm sai lệch do cách sinh dữ liệu hoặc khác biệt giữa khách hàng thực và giả định.

## 9.8. Kiểm tra ràng buộc và bốn trường hợp trượt hạng nhất

**CVR = 0/2.700 = 0%** ở 900 lượt chính, mỗi nhánh yêu cầu có 1.350 phương án trả về. Đây là số lần phương án xuất hiện trong kết quả qua các mốc. Có 672 ứng viên hợp lệ riêng theo tình huống. Hàm `check_options` kiểm tra ID, dữ liệu từng dịch vụ, trùng lặp, giá, phút, giới hạn, tính hợp lệ của gói, độ phủ nhu cầu và tư cách thành viên tập hợp lệ. [Nhật ký lỗi](../experiments/adaptive-v2/constraint_violations.csv) chỉ có tiêu đề. Kết quả này giới hạn ở các điều kiện đã kiểm tra và không bảo đảm khung giờ còn trống khi đặt lịch.

[17 ca biên chức năng](../experiments/adaptive-v2/edge_cases.csv) được tách khỏi mẫu chính. Ca `free_zero_budget` giữ một dịch vụ miễn phí khi ngân sách bằng 0. Nếu giá nhỏ nhất bằng 0, thành phần giá của mọi phương án có giá dương bằng 0, nên mất khả năng phân biệt giá trong nhóm trả phí. Ca `outside_top3` cho thấy phương án D từ ngoài ba hạng đầu V1 lên hạng 1 V2. Ca `rounded_tie` cho ba điểm hiển thị 100,00, thứ tự vẫn phụ thuộc điểm thô.

Bốn tình huống sau đạt Top 3 nhưng chưa đạt hạng nhất ở n = 10. Số liệu nối từ [raw_results.csv](../experiments/adaptive-v2/raw_results.csv) và [candidates.csv](../experiments/adaptive-v2/candidates.csv). Mỗi ô phương án ghi giá bằng đồng, số phút và tỷ lệ quen.

| Mã | Nhóm | Hạng mục tiêu V1 → V2 | Hạng 1 V2 | Mục tiêu | Điểm V2 hạng 1 / mục tiêu |
|---|---|---|---|---|---|
| S006 | P | 3 → 2 | 115.000 · 50 · 1/2 | 110.000 · 80 · 0 | 96,03 / 94,55 |
| S026 | P | 3 → 2 | 195.000 · 60 · 1 | 190.000 · 55 · 0 | 98,25 / 96,51 |
| S042 | D | Ngoài 3 → 3 | 155.000 · 70 · 1 | 370.000 · 60 · 0 | 93,67 / 89,42 |
| S052 | D | 3 → 2 | 195.000 · 50 · 0 | 340.000 · 45 · 0 | 90,52 / 90,41 |

S006 tiết kiệm 5.000 đồng nhưng mất thêm 30 phút và giảm độ quen. Ở S026, dịch vụ quen hoàn toàn thắng phương án rẻ hơn 5.000 đồng và nhanh hơn 5 phút. Với S042 và S052, rút ngắn 10 và 5 phút đòi hỏi tăng giá lần lượt 215.000 và 145.000 đồng. V2 vẫn giữ ảnh hưởng của hai tiêu chí phụ trong khi nhãn chấm ưu tiên tuyệt đối một tiêu chí. Độ chênh ở S052 chỉ 0,11 điểm hiển thị.

## 9.9. Phân tích độ nhạy bổ sung sau thực nghiệm về đồng hạng

**Phân tích này được đặt ra sau khi xem kết quả Bước 3.0.** Giao thức ban đầu chấp nhận mọi phương án đồng hạng tối ưu. Câu hỏi bổ sung là mức cải thiện còn bao nhiêu khi chỉ xét các tình huống có đúng một đáp án. Phân tầng theo số phương án đạt **nhãn 3** trong toàn bộ tập hợp lệ, độc lập với việc hai phương án có cùng điểm hiển thị hay không. Giữ nguyên nhãn, thứ hạng, α = 0,10 và n = 10 của 90 tình huống.

| Tập phân tích | Số tình huống | HR@1 V1 | HR@1 V2 | Chênh (điểm phần trăm) |
|---|---:|---:|---:|---:|
| Đúng một mục tiêu | 69 | 44/69 = 63,77% | 65/69 = 94,20% | **+30,43** |
| Nhiều mục tiêu đồng hạng | 21 | 12/21 = 57,14% | 21/21 = 100,00% | **+42,86** |
| Toàn mẫu ban đầu | 90 | 56/90 = 62,22% | 86/90 = 95,56% | **+33,33** |

### Hình 9.11. HR@1 theo số mục tiêu

![Số đạt và tỷ lệ theo hai tầng, đối chiếu toàn mẫu](analysis/tie_sensitivity.svg)

Nguồn nội bộ [bảng phân tích bổ sung](analysis/tie_sensitivity.csv), tính từ [scenarios.csv](../experiments/adaptive-v2/scenarios.csv), [candidates.csv](../experiments/adaptive-v2/candidates.csv) và [raw_results.csv](../experiments/adaptive-v2/raw_results.csv). Trong 21 tình huống đồng hạng, lần lượt có 13, 5, 2 và 1 tình huống với 2, 3, 4 và 5 mục tiêu.

| Nhóm | Tình huống đồng hạng | Đúng hạng 1 ở tầng một mục tiêu, V1 → V2 | Đúng hạng 1 ở tầng đồng hạng, V1 → V2 |
|---|---:|---|---|
| `LOW_PRICE` | 2/30 | 24/28 → 26/28 | 2/2 → 2/2 |
| `SHORT_DURATION` | 5/30 | 16/25 → 23/25 | 4/5 → 5/5 |
| `FAMILIAR_SERVICE` | 14/30 | 4/16 → 16/16 | 6/14 → 14/14 |

**Diễn giải.** Ở tầng một mục tiêu, chênh lệch chính xác là 100 × (65 − 44) / 69 ≈ 30,43 điểm phần trăm. Riêng nhóm H, cả 16 tình huống có đáp án duy nhất đều đạt hạng nhất với V2. Như vậy, ngay cả khi loại ảnh hưởng trực tiếp của việc chấp nhận nhiều đáp án, vẫn quan sát được mức tăng. Hai tầng có tỷ trọng H khác nhau (16/69 và 14/21), đồng thời khác danh mục và độ khó. Không thể quy phần chênh lệch giữa hai mức tăng cho riêng số mục tiêu. Bốn trường hợp trượt hạng nhất đều thuộc tầng một mục tiêu. Kết quả chính vẫn dùng đủ 90 tình huống.

## 9.10. Đối chiếu và tái hiện ngoại tuyến

Bước 3.1 kiểm tra kết quả theo hai cách độc lập.

1. **Đối chiếu dữ liệu đã lưu.** Các nhãn dựng lại từ ứng viên và thứ tự Top 3 lưu trong 900 lượt chính khớp SHA-256 đã ghi. Việc tính lại bốn chỉ số từ Top 3 khớp các bảng theo mốc, nhóm, α và `summary.json`. Kiểm tra riêng các khoảng bootstrap ở năm mốc, 900 chuỗi chuyển sở thích, các bảng nhiễu, thử bổ sung và 3.000 mẫu thời gian cho kết quả nhất quán với số liệu đã xuất.
2. **Chạy lại phần chất lượng.** Gọi `evaluate_recommendation.run(True)` với thao tác ghi biên bản được chuyển vào bộ nhớ để giữ nguyên bằng chứng Bước 3.0. Kết quả tái lập khớp SHA-256 của 18 tệp chất lượng gồm 17 CSV và một JSON. Biên bản tạo trong bộ nhớ khớp từng byte với [biên bản hai lần chạy](../experiments/adaptive-v2/reproducibility.json). Bước 3.1 không đo lại hiệu năng.

Để tái hiện phần đồng hạng, dùng Python 3.11 với thư viện chuẩn. [Mã phân tích](analysis/tie_sensitivity.py) kiểm tra dấu vết tệp chất lượng, dựng lại nhãn, đối chiếu Top 3, các chỉ số chính và phép quét α rồi in 12 dòng kết quả. Mặc định chương trình so sánh hai tệp bổ sung ở chế độ chỉ đọc. Với môi trường Python của dự án, chạy từ gốc kho bằng PowerShell.

```powershell
.\.venv\Scripts\python.exe -B -X utf8 docs\adaptive-recommendation\analysis\tie_sensitivity.py
```

Nếu dùng bản giải nén, giữ nguyên cấu trúc thư mục, mở PowerShell **trong thư mục chứa chương này** trên máy có lệnh `python` trỏ tới Python 3.11.

```powershell
python -B -X utf8 .\analysis\tie_sensitivity.py
```

Thêm `--write` để xuất lại riêng `analysis/tie_sensitivity.csv` và `analysis/tie_sensitivity.svg`. Chương trình không sửa dữ liệu Bước 3.0, không gọi mạng và không cần cơ sở dữ liệu.

Việc tái lập đầy đủ thí nghiệm Bước 3.0 cần mã nguồn và môi trường tương ứng trong [hướng dẫn gốc](../experiments/adaptive-v2/README.md). Các phép đo thời gian phụ thuộc máy và tách khỏi kiểm tra SHA-256 của bộ chất lượng.
