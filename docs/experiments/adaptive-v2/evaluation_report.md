# Bước 3.0 · Thực nghiệm hệ thống gợi ý dịch vụ PetCare V1 và V2

**Báo cáo thực nghiệm ngoại tuyến ngày 18/12/2026** · Phiên bản mã nguồn `2d41145` · Seed 20261218

Trên **90 tình huống tổng hợp**, sau 10 lần phản hồi cùng lý do, V2 đưa mục tiêu lên hạng nhất trong **86/90** tình huống, V1 đạt **56/90**. Chênh lệch là **33,33 điểm phần trăm** với khoảng tin cậy bootstrap ghép cặp 95% từ **25,56 đến 41,11 điểm phần trăm**. Hai phần ba số lần chuyển từ sai sang đúng đến từ nhóm ưu tiên dịch vụ quen. Khi thay ngẫu nhiên lý do với xác suất 30%, HR@1 trung bình của V2 còn 87,00%. Trong thử nghiệm đổi sở thích, 13/180 cặp tình huống và hướng đổi chưa đưa mục tiêu mới lên đầu sau 10 phản hồi.

Các kết quả mô tả khả năng học một tiêu chí đã biết trong mô phỏng. **Chưa có dữ liệu về tỷ lệ chấp nhận gợi ý của khách hàng thật.** [Xem bảng và hình ngoại tuyến](index.html) · [Giao thức trước thực nghiệm](experiment_protocol.md) · [Hướng dẫn tái hiện](README.md)

## 1. Mục tiêu thực nghiệm

Đo mức độ phù hợp của ba phương án dịch vụ mà hệ thống trả về khi có thêm thông tin về sở thích. Đánh giá đồng thời khả năng giữ ràng buộc nghiệp vụ, phản ứng khi tín hiệu thay đổi và chi phí chạy. Phạm vi là gợi ý dịch vụ. Gợi ý sản phẩm, lựa chọn giờ trống và giao dịch đặt lịch nằm ngoài phép đo.

## 2. Câu hỏi nghiên cứu

1. V2 có tăng tỷ lệ đưa phương án đúng tiêu chí lên hạng nhất so với V1 không?
2. Ở mốc quan sát nào bắt đầu thấy sự cải thiện?
3. Hệ số học α ảnh hưởng thế nào đến tốc độ học và độ nhạy với lý do bị nhiễu?
4. Khi đổi sở thích, thời điểm đổi thứ tự trọng số và thời điểm Top 1 đúng có trùng nhau không?
5. Hệ thống có trả về phương án vi phạm ràng buộc không?
6. Chênh lệch thời gian xử lý giữa hai phiên bản tại từng tầng là bao nhiêu?

## 3. Môi trường và phân loại bằng chứng

| Thành phần | Cấu hình đã dùng |
|---|---|
| Máy đo | Windows AMD64, Intel Core i7-12650H, RAM hệ điều hành báo 16.867.381.248 byte |
| Engine | Python 3.11.9, FastAPI 0.165.1, Pydantic 2.14.4, Uvicorn 0.55.0 |
| Tích hợp | JDK 21.0.12.1, Spring Boot, Testcontainers, pgvector/pgvector:pg16, RabbitMQ 3.13 Alpine |
| Kiểm chứng số học | Decimal 34 chữ số, 473 dòng tham chiếu Java Bước 2.4, kiểm lại các revision Bước 2.5 |
| Xuất hình | Python tạo SVG, Chromium 160.0.8195.19 xuất PNG 2.400 × 1.360 |

- **Kiểm thử chức năng** kiểm tra công thức chỉ số, tính độc lập, định tuyến, điều kiện biên và các ví dụ có đáp án xác định. Bộ đánh giá đạt 16/16 bài, bộ Python Recommendation hiện có đạt 62/62. Kết quả kiểm thử Web từ Bước 2.9 chỉ cung cấp bối cảnh tích hợp.
- **Thực nghiệm mô phỏng** dùng Engine thật với yêu cầu tổng hợp và hồ sơ được học ngoại tuyến. Chỉ phép đo Java khởi động Workflow với PostgreSQL tạm.
- **Nghiên cứu người dùng** chưa thực hiện. Không suy ra mức hài lòng, xác suất gửi phản hồi, tỷ lệ chọn hoặc tỷ lệ đặt lịch từ tài khoản thử.

## 4. Phương pháp xây dựng dữ liệu

Khóa [giao thức](experiment_protocol.md), bộ đầu vào và nhãn bằng [SHA-256](preregistration.json) trước khi chạy xếp hạng. Bộ sinh độc lập với mã chấm điểm. Mỗi đơn vị S001 đến S090 có seed con, khách, thú cưng, catalog và ID riêng. Chia đều 30 trường hợp cho mỗi nhóm P (giá thấp), D (thời gian ngắn), H (dịch vụ quen). Chuỗi 10 phản hồi nhất quán mô phỏng các yêu cầu khác của cùng cặp khách và thú cưng. Các ID huấn luyện tách biệt hoàn toàn với yêu cầu kiểm tra.

Mỗi catalog có 8–12 dịch vụ lẻ và 5–15 combo gồm 2–4 dịch vụ. Giá dịch vụ lẻ 30.000–120.000 đồng, thời lượng 10–35 phút. Hai hệ số riêng điều chỉnh giá và thời lượng combo. Số tình huống có 1, 2, 3, 4 nhu cầu lần lượt là 16, 30, 22, 22. Có 20 lịch sử trống, chia đều giữa P và D. Tất cả 30 lịch sử nhóm H phân biệt được ít nhất hai mức độ quen.

Trên 90 yêu cầu, có 1.046 phương án trước lọc, 672 sau lọc. Ràng buộc loại 374 phương án trong 84 tình huống. Mỗi tình huống giữ 4–14 ứng viên, trung bình 7,47. Có 13 tình huống giữ trên 10 ứng viên. Giới hạn ngân sách và thời lượng được chọn theo thống kê thứ tự của chi phí và phút để giữ tối thiểu bốn phương án. Cách lấy mẫu này làm HR@3 có khả năng phân biệt, đồng thời hạn chế tính đại diện cho khách có rất ít phương án.

## 5. Xác định phương án mục tiêu

Bộ sinh liệt kê các tập con gồm dịch vụ lẻ trong nhu cầu cùng tối đa một combo. Combo phải chứa dịch vụ lẻ tồn tại và có liên quan đến nhu cầu. Mỗi nhu cầu được phủ đúng một lần. Tổng chi phí và phút được kiểm tra trực tiếp với giới hạn, chấp nhận bằng giới hạn.

| Nhóm | Giá trị tối ưu trong tập hợp lệ | Số tình huống có nhiều mục tiêu | Tổng mục tiêu |
|---|---|---:|---:|
| LOW_PRICE · P | Giá nhỏ nhất | 2 | 32 |
| SHORT_DURATION · D | Thời lượng nhỏ nhất | 5 | 36 |
| FAMILIAR_SERVICE · H | Tỷ lệ ID đặt trực tiếp từng dùng lớn nhất | 14 | 55 |

Mỗi combo tính là một ID đặt trực tiếp. Tỷ lệ quen được so bằng phân số chính xác. Mọi phương án đồng hạng tối ưu đều là đáp án hợp lệ. Có 69 tình huống một mục tiêu và 21 tình huống có 2–5 mục tiêu. Theo thứ tự các **giá trị phân biệt** từ tốt đến kém, gán độ liên quan 3, 2, 1, rồi 0 cho các mức tiếp theo. Không đưa UUID, trọng số, điểm hiển thị hay thứ hạng vào quy tắc gán nhãn. [Bảng phương án](candidates.csv) cho phép tính lại nhãn từ giá, phút và tỷ lệ quen.

## 6. Kiểm soát biến và đơn vị phân tích

So sánh ghép cặp trên cùng catalog, nhu cầu, ngân sách, thời lượng và lịch sử. Không gửi ưu tiên tức thời. Trước mỗi lần xếp hạng, so toàn bộ ID phương án, giá, phút và tỷ lệ quen từ `generate_plans` với phép liệt kê độc lập. Không phát hiện sai khác. Gọi `main.rank` trực tiếp để thực thi sinh phương án, lọc và xếp hạng cho cả hai phiên bản. V2 xét toàn bộ ứng viên hợp lệ trước khi lấy ba hạng đầu.

Bộ chính gồm 90 × 5 × 2 = **900 lượt**. Đơn vị độc lập là 90 tình huống. V1 luôn dùng `knowledge-based-v1`. Trong 450 lượt yêu cầu V2, 90 lượt mốc 0 dùng `knowledge-based-v1` theo COLD_START và 360 lượt dùng `adaptive-v2`. Như vậy 540 lượt thực thi V1 và 360 lượt thực thi V2. Trường `version` trong [dữ liệu gốc](raw_results.csv) ghi phiên bản cần đánh giá, `modelVersion` ghi mô hình thực thi. Trọng số ghi ở dòng V1 là hệ số tương đương đã chuẩn hóa.

Quét α tái sử dụng các lượt chính và bổ sung 1.800 lượt V2. Đổi sở thích gồm 9.900 lượt, nhiễu 18.000 lượt, năm phép thử bổ sung gồm 450 lượt. Các ca biên, lần chạy kiểm chứng và phép đo thời gian đều tách riêng.

## 7. Thuật toán V1

Với giá C, thời lượng T và tỷ lệ quen h, đặt p = C_min/C nếu C > 0, p = 1 nếu C = 0, d = T_min/T. Các cực tiểu được tính trên tập đã qua lọc. V1 cho 40 điểm đáp ứng nhu cầu, cộng từng phần 35p, 15d, 10h đã làm tròn HALF_UP đến hai chữ số thập phân, sau đó làm tròn tổng. Sắp xếp giảm dần theo điểm, khi hòa ưu tiên lần lượt giá thấp, thời gian ngắn và dãy ID tăng dần. Hệ số cố định khiến phản hồi không đổi thứ hạng V1.

## 8. Thuật toán V2

V2 dùng cùng ba đặc trưng. Điểm thô là min(1, wₚp + wᴅd + wₕh). Điểm hiển thị là 40 + 60 lần điểm thô, làm tròn HALF_UP đến hai chữ số. Xếp hạng dùng điểm thô chưa làm tròn rồi mới xét giá, phút và ID. Sự khác biệt về làm tròn có thể ảnh hưởng thứ tự rất sát nhau. Mốc 0 đi qua V1 để khớp định tuyến thực tế.

## 9. Cập nhật trọng số bằng EMA

W₀ = (35/60, 15/60, 10/60). Gọi Fₜ là vector nhận 1/k ở mỗi tiêu chí thuộc k lý do duy nhất và 0 ở các vị trí khác.

**Wₜ = (1 − α)Wₜ₋₁ + αFₜ**, với α mặc định bằng 0,10.

Bộ mô phỏng chia đều lý do, tính từng tích rồi cộng theo DECIMAL128, HALF_EVEN. Khớp chính xác 473/473 dòng tham chiếu Java. Sau 10 lần cùng lý do, phần hệ số còn lại của W₀ là 0,9¹⁰ ≈ 34,87%. Tác động của các tiêu chí khác vẫn có thể đảo thứ tự khi lợi thế của mục tiêu nhỏ.

## 10. Chỉ số đánh giá

- Với r là hạng tốt nhất của bất kỳ mục tiêu nào trong ba hạng đầu, HR@k là trung bình của chỉ báo r ≤ k. Trượt Top 3 cho cả hai chỉ báo bằng 0.
- RR@3 nhận 1, 1/2, 1/3 hoặc 0 tương ứng hạng 1, 2, 3 hoặc trượt. MRR@3 là trung bình RR@3. Tốt hơn, bằng và kém theo cặp dựa trên chênh lệch RR@3. Hai lần cùng trượt được tính bằng nhau.
- DCG@3 = Σᵢ (2^relᵢ − 1) / log₂(i + 1), với i từ 1 đến min(3, số ứng viên). IDCG@3 dùng ba nhãn lớn nhất của toàn bộ tập hợp lệ. NDCG@3 là trung bình DCG@3/IDCG@3. Khoảng cách giữa các cấp nhãn do thiết kế quy định.
- CVR = số phương án trả về có ít nhất một vi phạm chia tổng số phương án trả về. Không có phương án thì CVR không xác định. Không có mục tiêu thì không tính HR, MRR và NDCG.
- Chênh lệch tỷ lệ tính bằng 100 × (V2 − V1) **điểm phần trăm** khi hai tỷ lệ ở thang 0–1. Chênh MRR và NDCG giữ thang điểm gốc. Làm tròn khi trình bày.

## 11. Kết quả chính

| Phản hồi | HR@1 V1 | HR@1 V2 | HR@3 V1 | HR@3 V2 | MRR@3 V1 | MRR@3 V2 | NDCG@3 V1 | NDCG@3 V2 |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 0 | 62,22% | 62,22% | 91,11% | 91,11% | 0,7537 | 0,7537 | 0,8243 | 0,8243 |
| 1 | 62,22% | 67,78% | 91,11% | 95,56% | 0,7537 | 0,8037 | 0,8243 | 0,8616 |
| 3 | 62,22% | 81,11% | 91,11% | 97,78% | 0,7537 | 0,8815 | 0,8243 | 0,9159 |
| 5 | 62,22% | 88,89% | 91,11% | 98,89% | 0,7537 | 0,9352 | 0,8243 | 0,9462 |
| 10 | 62,22% | 95,56% | 91,11% | 100,00% | 0,7537 | 0,9759 | 0,8243 | 0,9822 |

Ngay sau một phản hồi, có thêm 5 trường hợp đúng hạng nhất, tăng 5,56 điểm phần trăm. Sau 10 phản hồi, số đúng Top 3 tăng từ 82 lên 90, tức tăng 8,89 điểm phần trăm. Trong 34 trường hợp tăng RR@3, 30 chuyển lên đúng hạng nhất, 4 cải thiện trong phạm vi hạng 2–3. Không có thay đổi Top 1 nào dẫn tới đáp án sai ở năm mốc chính.

| Phản hồi | RR tăng | RR bằng | RR giảm | Đổi Top 1 thành đúng | Đổi Top 1 thành sai |
|---:|---:|---:|---:|---:|---:|
| 0 | 0 (0%) | 90 (100%) | 0 (0%) | 0 (0%) | 0 (0%) |
| 1 | 12 (13,33%) | 78 (86,67%) | 0 (0%) | 5 (5,56%) | 0 (0%) |
| 3 | 23 (25,56%) | 67 (74,44%) | 0 (0%) | 17 (18,89%) | 0 (0%) |
| 5 | 28 (31,11%) | 62 (68,89%) | 0 (0%) | 24 (26,67%) | 0 (0%) |
| 10 | 34 (37,78%) | 56 (62,22%) | 0 (0%) | 30 (33,33%) | 0 (0%) |

![Tỷ lệ đúng hạng nhất](charts/01-hr1.svg)

[Xem HR@3](charts/02-hr3.svg) · [MRR@3](charts/03-mrr3.svg) · [So sánh theo cặp](charts/10-so-cap.svg) · [Số liệu chi tiết](metrics_by_feedback.csv)

## 12. Kết quả theo nhóm sở thích

| Nhóm, mỗi nhóm 30 | HR@1 V1 | V2 sau 1 | Sau 3 | Sau 5 | Sau 10 | Δ sau 10 (điểm phần trăm) |
|---|---:|---:|---:|---:|---:|---:|
| Giá thấp | 86,67% | 86,67% | 90,00% | 90,00% | 93,33% | +6,67 |
| Thời gian ngắn | 66,67% | 70,00% | 76,67% | 80,00% | 93,33% | +26,67 |
| Dịch vụ quen | 33,33% | 46,67% | 76,67% | 96,67% | 100,00% | +66,67 |

| Nhóm ở mốc 10 | HR@3 V1 → V2 | MRR@3 V1 → V2 | NDCG@3 V1 → V2 | RR tăng / bằng / giảm |
|---|---|---|---|---|
| Giá thấp | 100% → 100% | 0,9222 → 0,9667 | 0,9300 → 0,9883 | 4 / 26 / 0 |
| Thời gian ngắn | 90% → 100% | 0,7778 → 0,9611 | 0,7968 → 0,9584 | 10 / 20 / 0 |
| Dịch vụ quen | 83,33% → 100% | 0,5611 → 1,0000 | 0,7462 → 1,0000 | 20 / 10 / 0 |

Giá đã có hệ số lớn nhất ở V1 và 26/30 trường hợp đúng ngay từ đầu. Nhóm H xuất phát từ 10/30, có nhiều dư địa cải thiện hơn. H cũng có 14/30 trường hợp nhiều mục tiêu, so với 2/30 ở P và 5/30 ở D. Tính trung bình tỷ số số mục tiêu trên số ứng viên, xác suất đúng nếu chọn đều ngẫu nhiên ở H là 24,94%, P là 17,12%, D là 17,87%. Đây là phép tính mô tả độ khó từ nhãn. Chênh lệch giữa các nhóm còn phụ thuộc catalog và số mục tiêu.

[Hình theo nhóm](charts/04-nhom.svg) · [Bảng đủ 15 tổ hợp](metrics_by_profile.csv)

## 13. Ảnh hưởng của α

| α | HR@1 sau 0 | Sau 1 | Sau 3 | Sau 5 | Sau 10 | HR@3 sau 10 | MRR@3 sau 10 | NDCG@3 sau 10 | RR giảm so với V1 sau 10 |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 0,01 | 62,22% | 62,22% | 64,44% | 65,56% | 67,78% | 95,56% | 0,8037 | 0,8616 | 0 |
| 0,05 | 62,22% | 65,56% | 70,00% | 76,67% | 88,89% | 98,89% | 0,9352 | 0,9459 | 0 |
| 0,10 | 62,22% | 67,78% | 81,11% | 88,89% | 95,56% | 100% | 0,9759 | 0,9822 | 0 |
| 0,20 | 62,22% | 75,56% | 92,22% | 96,67% | 100% | 100% | 1,0000 | 0,9994 | 0 |
| 0,50 | 62,22% | 92,22% | 100% | 100% | 100% | 100% | 1,0000 | 1,0000 | 0 |

Ở α = 0,01, 10 phản hồi cho HR@1 bằng một phản hồi ở α = 0,10. Ở α = 0,50, mốc quan sát đầu tiên đạt 90/90 là 3 phản hồi. Không có cặp giảm RR ở cả 25 tổ hợp trong điều kiện nhất quán. Tuy nhiên, ở mức nhiễu 30%, α = 0,50 có 55 lần giảm RR so với V1, α = 0,10 có 16 lần. Việc tăng tốc độ học có chi phí khi lý do thay đổi bất thường. Nghiên cứu chưa có tập kiểm chứng độc lập để chọn α. Giữ nguyên mặc định 0,10.

![HR theo alpha](charts/05-alpha.svg)

[Xem đầy đủ các chỉ số theo α](metrics_by_alpha.csv)

## 14. Thích nghi khi đổi sở thích

Dùng 30 catalog nhóm H có lịch sử phân biệt được các phương án. Mỗi hướng bắt đầu từ hồ sơ mới, học 10 lần lý do cũ rồi tối đa 10 lần lý do mới. Tại m = 0, chấm theo mục tiêu mới ngay trước phản hồi mới đầu tiên. “Trung vị” chỉ xét những trường hợp lần đầu đạt ở m = 1…10. “Giao” đếm tình huống có ít nhất một phương án cùng tối ưu cho hai tiêu chí.

| Hướng | Giao | m khi trọng số mới vượt cũ | Đã đúng ở m = 0 | Đạt sau đổi | Trung vị phản hồi | Chưa đạt | HR@1 cuối |
|---|---:|---:|---:|---:|---:|---:|---:|
| P → D | 19 | 6 | 20 | 9 | 7 | 1 | 96,67% |
| D → H | 8 | 5 | 8 | 22 | 4 | 0 | 100% |
| H → P | 8 | 4 | 8 | 17 | 6 | 5 | 83,33% |
| D → P | 19 | 5 | 19 | 10 | 5 | 1 | 96,67% |
| H → D | 8 | 5 | 8 | 16 | 7,5 | 6 | 80,00% |
| P → H | 8 | 6 | 9 | 21 | 4 | 0 | 100% |

Ở α = 0,10 có 72/180 cặp đã đúng từ đầu. Trong 108 cặp còn lại, **95/108 (87,96%)** đạt trong 10 phản hồi mới, 13/108 chưa đạt. Không có trường hợp đã đạt rồi mất mục tiêu trước m = 10. Đây là 180 phép thử dùng lại 30 catalog. Các quan sát sau m = 10 nằm ngoài cửa sổ đo. Trong 13 cặp chưa đạt, 11 xuất phát từ H. Sự khác biệt giữa 5 phản hồi để trọng số D vượt H và trung vị 7,5 phản hồi để Top 1 đúng ở hướng H → D cho thấy còn phải xét độ chênh đặc trưng giữa các phương án.

| α | Đã đạt ngay | Mới đạt | Chưa đạt sau 10 | Mất lại sau khi đạt |
|---:|---:|---:|---:|---:|
| 0,01 | 107 | 17 | 56 | 0 |
| 0,05 | 77 | 73 | 30 | 0 |
| 0,10 | 72 | 95 | 13 | 0 |
| 0,20 | 70 | 110 | 0 | 0 |
| 0,50 | 70 | 110 | 0 | 0 |

Tập đã đúng ở m = 0 khác nhau vì α cũng áp dụng cho giai đoạn học lý do cũ. Tại α nhỏ, trọng số ban đầu có thể vẫn chiếm ưu thế. Vì vậy cần xét đồng thời số đã đúng từ đầu và số mới đạt.

### Kiểm chứng hai ví dụ tích hợp

Chuỗi 10 P rồi D tái hiện đúng các mốc Bước 2.5.

| Revision | Giá | Thời gian | Quen |
|---:|---:|---:|---:|
| 10 | 0,854717316625 | 0,087169610025 | 0,05811307335 |
| 15 | 0,50470202829389625 | 0,46098278302366225 | 0,0343151886824415 |
| 16 | 0,454231825464506625 | 0,514884504721296025 | 0,03088366981419735 |

Với ví dụ Bước 2.7, A giá 100.000 đồng trong 60 phút và B giá 140.000 đồng trong 30 phút. V1 chấm A 82,50 và B 80,00. Sau một phản hồi D, V2 chấm B 82,00 và A 81,25. Hai kiểm tra này xác nhận tính đúng của thao tác tính toán, được tách khỏi 90 tình huống chính.

![Đường trọng số](charts/06-trong-so.svg)

[Hình thích nghi](charts/07-thich-nghi.svg) · [Từng đường đi Top 1](adaptation_results.csv) · [Tổng hợp](adaptation_summary.csv) · [Trọng số đầy đủ](weights.csv)

## 15. Phản hồi nhiễu và các tình huống bổ sung

Ở mỗi bước, thay lý do chính bằng một trong hai tiêu chí còn lại, mỗi tiêu chí có xác suất bằng nhau khi xảy ra thay thế. Cùng chuỗi số ngẫu nhiên giữa các α và mức nhiễu, giữ nhãn gốc. Mỗi mức có 10 lần lặp, mỗi lần 90 tình huống × 10 lý do. Bảng trình bày trung bình ± độ lệch chuẩn mẫu giữa 10 lần lặp ở α = 0,10. Độ lệch chuẩn cho HR tính bằng điểm phần trăm.

| Nhiễu dự kiến | Thực tế | HR@1 (%) | HR@3 (%) | MRR@3 | NDCG@3 | RR kém V1 / 900 |
|---:|---:|---:|---:|---:|---:|---:|
| 0% | 0% | 95,56 ± 0,00 | 100,00 ± 0,00 | 0,9759 ± 0,0000 | 0,9822 ± 0,0000 | 0 |
| 10% | 10,02% | 93,89 ± 1,59 | 99,56 ± 0,57 | 0,9644 ± 0,0073 | 0,9699 ± 0,0037 | 1 |
| 20% | 19,68% | 92,44 ± 1,37 | 99,11 ± 0,70 | 0,9530 ± 0,0092 | 0,9545 ± 0,0062 | 4 |
| 30% | 29,22% | 87,00 ± 1,96 | 97,89 ± 0,82 | 0,9191 ± 0,0139 | 0,9306 ± 0,0079 | 16 |

| α | HR@1 với nhiễu 0% | 10% | 20% | 30% | Độ lệch chuẩn HR@1 ở 30% (đpt) | RR kém V1 ở 30% / 900 |
|---:|---:|---:|---:|---:|---:|---:|
| 0,01 | 67,78% | 67,67% | 66,89% | 66,33% | 0,91 | 0 |
| 0,05 | 88,89% | 86,89% | 83,33% | 78,78% | 2,12 | 10 |
| 0,10 | 95,56% | 93,89% | 92,44% | 87,00% | 1,96 | 16 |
| 0,20 | 100% | 97,56% | 94,89% | 90,89% | 2,33 | 27 |
| 0,50 | 100% | 96,33% | 91,78% | 87,33% | 3,40 | 55 |

Giữa 0% và 30% nhiễu, HR@1 giảm 8,56 điểm phần trăm ở α mặc định, giảm 12,67 điểm ở α = 0,50. Ở α = 0,01 mức giảm chỉ 1,44 điểm nhưng HR@1 ban đầu cũng thấp. Các xác suất nhiễu là giả định thực nghiệm.

| Phép thử ở α = 0,10 | Được tính | Loại | HR@1 | HR@3 | MRR@3 | NDCG@3 |
|---|---:|---:|---:|---:|---:|---:|
| Hai lý do mỗi lần | 90 | 0 | 72,22% | 94,44% | 0,8259 | 0,8633 |
| Ba lý do mỗi lần | 90 | 0 | 63,33% | 92,22% | 0,7630 | 0,8264 |
| Xóa lịch sử | 60 | 30 | 95,00% | 100% | 0,9722 | 0,9787 |
| 200 phản hồi nhất quán | 90 | 0 | 100% | 100% | 1,0000 | 1,0000 |
| Đổi đột ngột nhu cầu | 75 | 15 | 100% | 100% | 1,0000 | 0,9957 |

Phản hồi hai lý do ghép tiêu chí chính với tiêu chí kế tiếp theo vòng P, D, H. Với ba lý do, mỗi tiêu chí nhận 1/3 nên tín hiệu không phân biệt được sở thích chính. Khi xóa lịch sử, cả 30 trường hợp H mất khả năng phân biệt. Khi đổi nhu cầu, 15 trường hợp H có cùng tỷ lệ quen trên mọi phương án. Đó là toàn bộ 45 lượt bị loại trong 450 lượt bổ sung. Trong 75 lượt đổi nhu cầu được tính, 3 chỉ có một ứng viên và 12 có hai. Tỷ lệ đúng tuyệt đối trong phép thử này phụ thuộc độ khó mới. Không so trực tiếp với mẫu chính có tối thiểu bốn ứng viên.

[Hình nhiễu](charts/08-nhieu.svg) · [Tổng hợp nhiễu](robustness_results.csv) · [Từng lần lặp](noise_runs.csv) · [Từng chuỗi](noise_raw.csv) · [Thử bổ sung](stress_results.csv)

## 16. Ràng buộc nghiệp vụ và tình huống biên

**CVR = 0/2.700 = 0%** trong bộ chính, gồm 0/1.350 ở từng phiên bản yêu cầu. Không có trường hợp chính nào bị loại. Với từng phương án, bộ kiểm tra độc lập đối chiếu ID và nội dung dịch vụ, trùng lặp trong và giữa phương án, tổng giá, tổng phút, ngân sách, thời lượng, tính hợp lệ của combo, mức phủ nhu cầu và tư cách thành viên trong tập hợp lệ. Mỗi phương án có lỗi chỉ bị đếm một lần dù vi phạm nhiều điều kiện. [Nhật ký vi phạm](constraint_violations.csv) chỉ có dòng tiêu đề.

Kiểm riêng [17 ca chức năng](edge_cases.csv), gồm 16 ca chạy hai phiên bản và một ca trọng số sai riêng V2. Số ứng viên 0, 1, 2, 3, 4 cho số trả về 0, 1, 2, 3, 3. Ca ngân sách 0 với mọi giá dương không có mục tiêu, còn dịch vụ miễn phí được giữ. Ca ngân sách trống, lịch sử rỗng và lịch sử đầy đều trả về tập hợp lệ. Combo thiếu thành phần, lồng nhau hoặc không phủ nhu cầu bị bỏ qua. Tổng trọng số sai bị từ chối với mã 422. Đồng điểm thật dùng quy tắc phụ. Khi cùng hiển thị 100,00, B có điểm thô lớn hơn A nên xếp trước. Phương án D ngoài bộ A, B, C của V1 lên đầu V2 sau 10 lần ưu tiên thời gian. Toàn bộ nhóm chức năng này tách khỏi mẫu số chất lượng.

## 17. Hiệu năng

Mỗi catalog có hai dịch vụ lẻ và các combo cùng phủ một nhu cầu. Hai phiên bản dùng cùng catalog, ngân sách 220.000 đồng, tối đa 90 phút, không có lịch sử. V2 dùng trọng số sau 10 phản hồi D. Với mỗi cỡ và mỗi phiên bản, khởi động 10 lần, sau đó đo 100 lần. Đảo thứ tự V1/V2 ở từng cặp liên tiếp. Tổng cộng 3.000 mẫu đo sau 300 lượt khởi động. Không bỏ ngoại lệ thời gian.

| Tầng | Phạm vi được bấm giờ |
|---|---|
| Python | `time.perf_counter_ns()` quanh `main.rank` với DTO đã xác thực, gồm sinh phương án, lọc, xếp hạng và tạo kết quả có chẩn đoán. Không có HTTP hay cơ sở dữ liệu |
| HTTP FastAPI | Từ lúc gửi POST qua TCP loopback giữ kết nối đến khi đọc hết phản hồi. Gồm xác thực và xử lý phía FastAPI. Mã hóa yêu cầu và giải mã JSON ở máy khách ngoài khoảng đo |
| Java Workflow | `System.nanoTime()` quanh lời gọi bean Spring qua proxy. Gồm đọc dữ liệu, định tuyến, HTTP đến Engine, kiểm tra đầu ra, giao dịch và ghi nhận trên PostgreSQL tạm. Không gồm HTTP vào Java hay xác thực trình duyệt |

Java sử dụng hai thú cưng tổng hợp của cùng một tài khoản. Một hồ sơ đi qua COLD_START, hồ sơ kia có trọng số tính bởi PreferenceCalculator. Mỗi yêu cầu có requestId mới. Các container khởi động trước khi đo. Cỡ catalog tăng dần, cùng tiến trình được tái sử dụng. Kích thước lớn hơn có thể hưởng lợi từ quá trình làm nóng JVM và bộ nhớ đệm.

Mỗi ô thời gian ghi **trung bình / P95, đơn vị ms**. Hai cột số phương án tính trước và sau kiểm tra ngân sách, thời lượng.

| Mục | Sinh | Hợp lệ | Python V1 | Python V2 | HTTP V1 | HTTP V2 | Java V1 | Java V2 |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 10 | 9 | 8 | 0,63 / 1,59 | 0,59 / 1,42 | 2,15 / 4,60 | 2,05 / 2,55 | 49,14 / 128,14 | 49,09 / 111,26 |
| 50 | 49 | 31 | 1,39 / 2,13 | 1,17 / 1,85 | 3,74 / 4,98 | 3,71 / 5,52 | 40,56 / 68,68 | 42,94 / 94,84 |
| 100 | 99 | 63 | 2,49 / 3,16 | 2,06 / 2,48 | 6,10 / 7,71 | 5,76 / 7,27 | 40,64 / 66,16 | 40,30 / 79,93 |
| 200 | 199 | 128 | 4,76 / 5,61 | 4,15 / 4,70 | 9,40 / 13,01 | 10,30 / 23,22 | 48,87 / 104,62 | 46,32 / 100,28 |
| 500 | 499 | 321 | 12,32 / 13,61 | 11,06 / 23,85 | 21,54 / 38,50 | 20,65 / 35,55 | 64,67 / 105,69 | 63,62 / 132,52 |

Ở 500 mục, trung bình V2 so với V1 thay đổi −1,26 ms ở Python, −0,89 ms ở HTTP, −1,05 ms ở Workflow. Tuy nhiên P95 Python tăng **10,25 ms**, P95 Workflow tăng **26,84 ms** và P95 HTTP giảm 2,95 ms. Ở 200 mục, trung bình HTTP lại tăng 0,90 ms. Chênh lệch tính từ số gốc trước làm tròn. Mỗi tầng là một phép đo riêng, không cộng các số hoặc lấy hiệu để suy chi phí của một thành phần. Chưa đủ bằng chứng về mức tăng hoặc giảm thời gian ổn định trên hệ thống triển khai thực tế.

[Biểu đồ thời gian](charts/09-thoi-gian.svg) · [30 cấu hình, đủ trung bình, P50, P95, P99, min, max và độ lệch chuẩn mẫu](performance_results.csv) · [3.000 mẫu nano giây](performance_samples.csv) · [Cấu hình máy](environment.json)

## 18. Khoảng tin cậy của chênh lệch

Tại mỗi mốc, lấy lại mẫu có hoàn lại 30 cặp trong từng nhóm, giữ cả hai phiên bản trong một cặp. Lặp 5.000 lần với seed 20261218. Dùng cùng chỉ số lấy mẫu cho các mốc. Phân vị 2,5% và 97,5% được nội suy tại vị trí (N − 1)p. Các khoảng dưới đây là khoảng riêng theo mốc.

| Phản hồi | Δ HR@1 (điểm phần trăm) | Khoảng 95% | Δ MRR@3 | Khoảng 95% |
|---:|---:|---:|---:|---:|
| 0 | 0,00 | [0,00 – 0,00] | 0,0000 | [0,0000 – 0,0000] |
| 1 | +5,56 | [1,11 – 10,00] | +0,0500 | [0,0241 – 0,0778] |
| 3 | +18,89 | [12,22 – 26,67] | +0,1278 | [0,0870 – 0,1704] |
| 5 | +26,67 | [18,89 – 34,44] | +0,1815 | [0,1333 – 0,2333] |
| 10 | +33,33 | [25,56 – 41,11] | +0,2222 | [0,1648 – 0,2796] |

Khoảng tại mốc 0 suy biến vì hai nhánh dùng cùng V1. Các khoảng còn lại phản ánh sự thay đổi khi lấy lại mẫu từ tập mô phỏng có phân tầng cố định. Chúng không bao gồm bất định do thiết kế bộ sinh, lựa chọn nhãn, phân bố khách hàng hoặc loại nhiễu ngoài mô hình.

## 19. Trường hợp V2 không đạt mục tiêu hoặc kém V1

Trong điều kiện lý do ổn định, không quan sát cặp giảm RR. Việc này phù hợp với cách xây dựng thí nghiệm. Với một lý do lặp lại, EMA chuyển dần từ trọng số ban đầu đến vector tập trung vào chính đặc trưng dùng gán nhãn. Khi so hai phương án, lợi thế của phương án tối ưu trên đặc trưng đó có xu hướng lấn át các tiêu chí khác. Điều này không bảo đảm mọi tình huống đều đổi được hạng, nhất là khi có chênh lệch làm tròn hoặc tín hiệu nhiễu.

Bốn trường hợp sau vẫn trượt hạng nhất ở mốc 10 dù RR đều tăng. Mỗi ô phương án ghi giá bằng đồng, phút và tỷ lệ quen.

| ID | Tiêu chí | Hạng mục tiêu V1 → V2 | Top 1 của V2 | Mục tiêu |
|---|---|---|---|---|
| S006 | Giá | 3 → 2 | 115.000 · 50 · 1/2 | 110.000 · 80 · 0 |
| S026 | Giá | 3 → 2 | 195.000 · 60 · 1 | 190.000 · 55 · 0 |
| S042 | Thời gian | Ngoài 3 → 3 | 155.000 · 70 · 1 | 370.000 · 60 · 0 |
| S052 | Thời gian | 3 → 2 | 195.000 · 50 · 0 | 340.000 · 45 · 0 |

Ở S006 và S026 lợi thế 5.000 đồng chưa bù được ảnh hưởng của thời gian hoặc lịch sử. S042 phải thêm 215.000 đồng để giảm 10 phút. S052 phải thêm 145.000 đồng để giảm 5 phút, hai điểm hiển thị chỉ cách nhau 0,11. Nhãn đánh giá ưu tiên tuyệt đối một tiêu chí trong khi V2 vẫn kết hợp ba tiêu chí.

**Phân tích bổ sung sau khi xem kết quả chính.** Đếm các lần giảm RR trên những chuỗi nhiễu đã quy định trước, giữ nguyên dữ liệu và thước đo. Tại α = 0,10 và nhiễu 30%, 16/900 cặp đo lặp (1,78%) kém V1, thuộc 10 tình huống khác nhau. Trong đó 10 lượt thuộc P và 6 lượt thuộc D. Có 12/900 lượt mất hạng nhất đúng. Ở S005 lần lặp chỉ số 1, chuỗi PPDDPPHPPH có 4 lý do sai lệch. Phương án mục tiêu đứng đầu V1 xuống hạng 2 ở V2. Lần lặp chỉ số 6 với HPPPPDHPHP đưa mục tiêu xuống hạng 3. Có thể truy ngược từng dòng trong [noise_raw.csv](noise_raw.csv).

Tập phương án, số học EMA, trường hợp hòa và kết quả chạy lặp đều qua đối chiếu. Chưa thấy bằng chứng lỗi triển khai trong phạm vi kiểm tra. Những kết quả bất lợi phù hợp với giới hạn của phép cộng có trọng số và khả năng EMA tiếp nhận cả tín hiệu sai. Cần kiểm tra trên dữ liệu độc lập trước khi đề xuất thay đổi.

## 20. Hạn chế nghiên cứu

- Phân bố nhóm được cân bằng nhân tạo. Một lịch sử phân biệt được các phương án là điều kiện chọn nhóm H. Không đại diện cho mọi hồ sơ mới.
- Nhãn độc lập với điểm và thứ hạng nhưng dùng cùng khái niệm giá, phút và quen thuộc với mô hình. Lý do huấn luyện chỉ ra đúng tiêu chí của nhóm. Không có mô hình hóa xác suất gửi phản hồi, sở thích đa mục tiêu thực, điều kiện sức khỏe hoặc chất lượng dịch vụ.
- Liệt kê giới hạn ở một combo cùng dịch vụ lẻ còn thiếu theo phạm vi Engine hiện tại. Tỷ lệ quen tính theo ID, không xét thời điểm hoặc tần suất.
- Thử nghiệm đổi sở thích dùng lại 30 catalog và chỉ quan sát 10 lượt sau khi đổi. Nhiễu thay lý do một cách độc lập, chưa mô phỏng sai lệch có hệ thống hoặc chuỗi phản hồi phụ thuộc nhau.
- Hồ sơ chất lượng cập nhật ngoại tuyến. Không đo toàn bộ chu trình giao diện, quyền truy cập, gửi phản hồi và ghi cơ sở dữ liệu trong từng lượt. Kiểm thử chức năng và đối chiếu Java là bằng chứng bổ sung.
- Thời gian đo tuần tự trên một máy. 100 mẫu cho mỗi cấu hình cho độ phân giải hạn chế ở P99. Chưa đánh giá tải đồng thời, mạng diện rộng, thiết bị người dùng hay triển khai thực tế.

## 21. Kết luận và hướng phát triển

Trong phạm vi 90 tình huống, V2 cải thiện HR@1 từ mốc một phản hồi và đạt 95,56% sau 10 lần cùng lý do. Cải thiện lớn nhất nằm ở nhóm dịch vụ quen. Các phương án trả về không vi phạm ràng buộc đã kiểm tra. Tác động giảm khi phản hồi chứa nhiễu. Các hướng rời sở thích quen thuộc còn nhiều trường hợp chưa thích nghi, và độ trễ P95 ở catalog lớn cần được theo dõi riêng.

Đề xuất cho nghiên cứu tiếp theo là xây dựng tập kiểm chứng độc lập có sở thích đa tiêu chí, thu thập dữ liệu sử dụng thực có sự đồng ý, so sánh tỷ lệ chọn trên các phương án thật sự đã hiển thị và đo độ trễ dưới tải đồng thời. Chưa chọn α mới, chưa thay đổi thuật toán hoặc cấu hình triển khai.

## 22. Tái hiện

Xem [README](README.md) để chạy từng lệnh từ gốc kho. Kiểm tra đầu vào, thử các phép tính bằng tay, chạy đánh giá lần đầu và chạy lại độc lập với `--check`. Sau đó đo ba tầng và tạo hình. Lần kiểm chứng cuối khớp SHA-256 của **18 tệp** gồm 17 CSV và một JSON. [Biên bản đối chiếu](reproducibility.json) lưu cả hai bộ hash. Dữ liệu đo thời gian phụ thuộc môi trường và được kiểm tra riêng.

| Đối tượng | SHA-256 |
|---|---|
| Đầu vào | `20746f4a470f2b4b1c0ebdf50fbb8325269dba75ae28e879cec34dde2dfc3edd` |
| Giao thức | `1cda8d6b9397bd60bfd27d55cbcff2668db7cec8e8b8a4a068fc1aeab5a094d7` |
| Mục tiêu và nhãn | `1f66bc73678acef8fd8aca5bbb235bbd794d94a74497d4fbe1e054ac8dfdcd3f` |
| Thứ tự Top 3 của 900 lượt | `891ddc3d98ef591850f32deda7b3a1a719c6da675cb38262603afbc14b1bd45c` |
