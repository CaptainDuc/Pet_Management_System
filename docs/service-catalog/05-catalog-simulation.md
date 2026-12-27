# 05 · Mô phỏng A/B và trường hợp Fresh Care

**Kết luận** · B tạo thêm lựa chọn cho 33/40 yêu cầu chung. Chỉ 9/40 có thay đổi ở các cặp giá–phút không bị phương án khác vượt trội. Trong 200 cặp yêu cầu × profile có **12 lần đổi Top 1**, trong đó 8 lần đến từ profile thời gian. Độ đa dạng Top 3 theo ID giảm. Không có đánh giá hài lòng hay chuyển đổi của khách thật.

[CSV từng lượt](comparison-results.csv) · [Dữ liệu A](experiment/catalog-a.json) · [Đề xuất B](catalog-proposal.csv) · [Chương trình chạy](experiment/simulate.py) · [Kiểm tra độc lập](experiment/verify.py)

## Thiết kế và biên kiểm thử

- **A** lấy catalog thật từ môi trường development ngày 19/12/2026. JSON giữ đủ 17 dòng. `RecommendationService.bookable` trong Java nhận 15 mục gồm 10 lẻ và 5 gói.
- **B** giữ nguyên A, cộng 8 lẻ và 7 gói ADD/MODIFY từ [02](02-expansion-design.md). Có 18 lẻ và 12 gói đủ điều kiện kỹ thuật. ID mới là UUIDv5 cố định từ mã đề xuất, chỉ tồn tại trong thử nghiệm. Không sửa S06–08 hoặc thêm luật mới. Mỗi gói có con lẻ trong catalog.
- **I** là đối chứng bốn phương án theo yêu cầu riêng. Có đủ các dịch vụ lẻ của B để xác thực mọi cạnh và chỉ bật ba gói S06, C02, S16. B chạy độc lập với toàn bộ gói.
- Dùng hàm production `RecommendRequest`, `generate_plans`, `rank`, `rank_v1` hoặc `rank_v2 → rank_adaptive` tại commit `8c6651a`. `CatalogAudit.java` biên dịch lại các lớp cần đối chiếu trong thư mục tạm. Dùng bộ lọc Java và `CareService.expandCoverage` theo cách đóng gói của `RecommendationService.catalog`. Java gọi `PreferenceCalculator.update` thật và đọc kết quả Python qua `RecommendationClient.decode` → `RecommendationValidator.validate`.
- Dữ liệu đầu vào chỉ có catalog, ID, giá, phút và lịch sử giả lập. Không đọc lịch sử từng khách, không gọi API ghi tracking, không chạy workflow có DB, lịch thật, thanh toán hay LLM. Tất cả xử lý cục bộ. Nhóm risk kiểm tra bất cập riêng. Chưa đo chất lượng hiểu câu tự nhiên end-to-end.
- **551 phản hồi** và **2.344 lượt ứng viên** trong CSV, Java chấp nhận 551/551. Đo độ nhạy thêm 6 lần ở cuối tài liệu, không gộp vào CSV chính. 21 lần lặp đo thời gian cho mỗi dòng cũng không làm tăng mẫu thống kê nghiệp vụ.

|Nhóm CSV|Kịch bản|Catalog và profile|Dòng|Dùng để|
|---|---:|---|---:|---|
|common|40 tập ID khác nhau|A, B × 5|400|So sánh chính. Tất cả có ít nhất một phương án ở cả hai bên.|
|limits|6 ca biên|A, B × 5|60|Kiểm tra ngưỡng, không trộn vào common.|
|new|16 yêu cầu chứa ID mới|B × 5|80|Tách riêng vì A sẽ từ chối ID lạ trước xếp hạng.|
|risk|5 tình huống có thể trùng việc|B × cold|5|Tìm điểm mù giữa hợp lệ theo ID và theo công việc.|
|fresh|1 yêu cầu cố định|I, A, B × 2|6|Trước và sau một feedback, tách khỏi thống kê chung.|

Kịch bản khai báo trong `COMMON`, `LIMITS`, `EXCLUSIVE` và `RISK`. Không chọn ca theo kết quả thắng của B. S01 = tắm vệ sinh, S09 = vệ sinh tai đang bán, S04 = cắt móng, S10 = cắt và mài, S14 = chải/gỡ rối, S11 hoặc S05 = cạo có phần bàn chân, S02 = tạo kiểu. **Chăm sóc chân trong A chỉ đại diện cho cạo vệ sinh**, rửa và dưỡng chân được đo riêng ở B. Đây là phép thử theo ý định đã phân giải, không diễn giải “tắm” thành mọi kiểu tắm.

### Trọng số và tính ghép cặp

Trong mỗi case, giá trần, phút trần, tập History và yêu cầu như nhau cho mọi profile, riêng trọng số và model thay đổi giữa profile. Mọi đầu vào ngoài catalog giống nhau trong mỗi cặp A/B. Không gửi priority ghi đè. Cold là chưa có feedback, vẫn có thể có lịch sử đặt. Ngoài cold, mô phỏng 12 bước EMA liên tiếp từ mặc định với cùng lý do mỗi bước. Balanced chọn cả ba lý do ở mỗi bước, chưa hội tụ về 1/3. Không giả lập tương tác của khách thật.

|Profile|Mô hình|Lý do|Giá|Phút|Quen thuộc|
|---|---|---|---:|---:|---:|
|cold|V1|Không feedback|0,583333|0,250000|0,166667|
|price|V2|LOW_PRICE|0,882321|0,070607|0,047072|
|time|V2|SHORT_DURATION|0,164751|0,788178|0,047072|
|familiar|V2|FAMILIAR_SERVICE|0,164751|0,070607|0,764642|
|balanced|V2|Cả ba|0,403941|0,309798|0,286262|

Bảng làm tròn 6 chữ số. CSV giữ giá trị thực. V1 dùng công thức 40/35/15/10, ba trọng số ở dòng cold chỉ để đối chiếu. `one_short` chỉ thuộc Fresh Care.

### Chỉ số và mẫu số

|Chỉ số|Phép tính|
|---|---|
|Số ứng viên|n là số tập ID hợp lệ sau lọc, trước cắt Top 3. Trung bình Σn/N, trung vị của dãy n gồm cả 0. Tỷ lệ ≥3, đúng 1, bằng 0 là số dòng thỏa / N. N theo từng nhóm và dataset. n không phụ thuộc profile nên common cũng báo trên 40 case.|
|Top-1 Change Rate giữa profile|Trong từng case và dataset, lấy mọi cặp profile không thứ tự có kết quả ở cả hai. Số cặp khác tập ID đầu / số cặp so được, tối đa 10 mỗi case. Gồm cả khác biệt V1/V2 khi so với cold. Không so thứ tự nội bộ ID.|
|Đổi Top 1 khi đổi catalog|Giữ case và profile, đếm Top 1 A khác B / số cặp A/B cùng có kết quả. Tách khỏi chỉ số trên.|
|Đa dạng Top 3|Với k = min(n,3) ≥ 2, lấy trung bình 1 − số ID chung / số ID hợp của mỗi cặp trong k mục. Sau đó trung bình đều các dòng đủ điều kiện. Loại k < 2, ghi rõ số dòng. Đây là đa dạng ID bán, không đo khác biệt thao tác.|
|Tiết kiệm|Trên các dòng có Top 1, trung bình max(0, P_lẻ − P₁) như API. Đồng thời báo Δđ = P_lẻ − P₁ và Δphút = T_lẻ − T₁ có dấu. Âm là tốn hơn. Baseline có thể vượt giới hạn.|
|Vi phạm kỹ thuật|Số lượt ứng viên sai / Σn. Kiểm tra 1–6 ID, duy nhất, con tồn tại và phẳng, ≤1 gói, không giao coverage giữa mục bán theo hợp đồng booking hiện tại, đủ nhu cầu, tổng đúng và trong hai trần. Kiểm tra lại số lượng và thứ tự qua Java. Assertion lỗi sẽ dừng trước khi xuất file. Cột `semantic_review` là cảnh báo nghiệp vụ riêng.|
|Độ trễ|Một lượt làm nóng theo dòng, sau đó 21 mẫu `perf_counter_ns` của dựng Pydantic + `rank`, đổi thứ tự A/B luân phiên. Sắp toàn bộ 21N mẫu theo nhóm, lấy vị trí ceil(q·21N) đếm từ 1, đổi sang ms. Loại thời gian dựng fixture, khởi động, mạng, JSON, JVM và DB. Không phải SLA.|
|Biên giá–phút|Trong một case, bỏ cặp (giá, phút) nếu có cặp khác không lớn hơn ở cả hai và nhỏ hơn ít nhất một. So sánh hai tập còn lại giữa A và B. Bỏ qua History và extras, chỉ là kiểm tra độc lập hai mục tiêu.|

## Kết quả 40 yêu cầu chung

|Thước đo|A|B|
|---|---:|---:|
|Ứng viên trung bình / trung vị|4,050 / 4|6,175 / 6,5|
|Ít nhất 3 phương án|36/40 · 90%|37/40 · 92,5%|
|Một phương án|2/40 · 5%|0/40 · 0%|
|Không có phương án|0/40|0/40|
|Đổi Top 1 giữa profile|113/400 · 28,25%|129/400 · 32,25%|
|Đa dạng Top 3|0,9038 trên 190 dòng|0,8891 trên 200 dòng|
|Tiết kiệm hiển thị trung bình|43.250 đ|43.575 đ|
|Δđ trung bình có dấu|37.200 đ|37.825 đ|
|Δphút trung bình có dấu|3,975|4,725|
|Vi phạm kỹ thuật|0/810|0/1.235|
|P50 / P95 trên 4.200 mẫu mỗi bên|0,3157 / 0,4355 ms|0,4701 / 0,6726 ms|

Số ứng viên trên 40 case trước nhân profile là 162 → 247, tối đa 6 → 11. A có 2 ca đơn phương án là S13 và S09+S13. B có thêm C03 nhưng cả hai còn dừng ở hai phương án. S14 vẫn có hai. S10+S13 tăng 2 → 4, tạo ra chênh lệch ở chỉ tiêu ≥3. Trên cùng 180 dòng đủ ba phương án cả hai bên, đa dạng vẫn giảm 0,9077 → 0,8830.

|Nhu cầu đại diện|Ca|n A → B|
|---|---|---:|
|Tắm, tai, cắt móng, cắt mài (từng nhu cầu riêng)|01–04|4→7, 3→4, 3→4, 3→4|
|Tắm và cắt, tắm và cắt mài, tắm và tai|05–07|5→9 mỗi ca|
|Tắm, cắt mài và tai|08|5→10|
|Chải gỡ, cạo gồm chân, tạo kiểu|10, 11, 13|2→2, 4→4, 4→4|
|Tắm, tạo kiểu, tai, móng và chải gỡ|37|6→11|
|Sáu nhu cầu gồm cả cạo chi tiết|39|6→8|

### Khác biệt theo profile

|40 case mỗi dòng|Δđ A → B|Δphút A → B|Đổi Top 1 A/B|
|---|---:|---:|---:|
|cold|49.000 → 49.000|6 → 6|0|
|price|57.500 → 57.875|4,5 → 4,5|1|
|time|38.750 → 44.000|9,375 → 12,375|8|
|familiar|12.250 → 12.625|−2,25 → −2,25|1|
|balanced|28.500 → 25.625|2,25 → 3|2|

Mỗi ô sau đếm số lần hai profile có Top 1 khác nhau trong 40 ca, theo dạng A → B.

|Profile|price|time|familiar|balanced|
|---|---:|---:|---:|---:|
|cold|6→7|8→11|12→12|8→10|
|price|—|12→13|18→19|14→17|
|time|—|—|17→20|14→16|
|familiar|—|—|—|4→4|

**12/200 = 6%** lượt đổi Top 1 khi đổi danh mục. Trong 12 lượt đó, 10 lượt tốt hơn ít nhất một chiều giá/phút mà không kém chiều kia, 1 lượt đắt hơn để nhanh hơn, 1 lượt đắt hơn cùng thời gian. Ở common-38 balanced, từ S06+S13+S14 giá 350.000 lên C03+S01+S10+S14 giá 425.000 cùng 135 phút. History khớp từ 1/3 lên 3/4. Không có đánh giá của khách để khẳng định phần quen thuộc đáng thêm 75.000 đồng.

C02 đứng đầu 9 lần, C03 đứng đầu 3 lần trên common. 29/40 case ở mỗi bên chỉ có một cặp giá–phút không bị trội. Profile price luôn chọn giá thấp nhất và time luôn chọn thời lượng thấp nhất ở cả hai tập (40/40 mỗi chỉ tiêu). Vì thế nhiều ứng viên hơn và tỷ lệ đổi hạng cao hơn chưa chứng minh cải thiện mức hài lòng. Kiểm chứng tiếp bằng tỷ lệ chọn, hoàn tất, đổi hoặc hủy vì bước dư và chi phí thực.

## Nhu cầu mới, ca biên và rủi ro

|Nhóm|N|n TB / trung vị|≥3 / =1 / =0|Đổi giữa profile|Đa dạng|Δđ / Δphút|Vi phạm|P50 / P95 ms|
|---|---:|---:|---|---|---|---:|---|---:|
|new B|80|2,625 / 2|31,25% / 6,25% / 0%|18/160 · 11,25%|0,9352 (75)|5.250 / 0,75|0/210|0,2955 / 0,5289|
|limits A|30|0,167 / 0|0% / 16,67% / 83,33%|0/10|Không đủ cặp|0 / 0 (5)|0/5|0,1878 / 0,2479|
|limits B|30|0,5 / 0,5|0% / 50% / 50%|0/30|Không đủ cặp|21.666,67 / 10 (15)|0/15|0,3056 / 0,3741|

Tiết kiệm hiển thị trùng Δđ ở các nhóm phụ vì không có dòng kết quả đắt hơn lẻ. Mẫu thời gian lần lượt 1.680, 630, 630. Không dùng chênh lệch hai trung bình limits để kết luận vì mẫu có kết quả khác nhau.

- **new** · L01, L06, L08, L10, L11 và L12 khi yêu cầu riêng có hai lựa chọn mỗi loại, L09 có ba, L02 có một. Trong 80 lượt có 5 lần C01 lên đầu, 7 lần C04, mỗi C05 và C06 một lần, C07 có 10. Như vậy các gói theo vùng có ích cho mục tiêu riêng ngay cả khi không thắng trong common. S01+L11 và S01+L12 có 6 ứng viên mỗi ca. Profile price chọn gói đúng cặp, cold có S01 quen nên chọn lẻ.
- **limits** · Ngưỡng 240.000/60 cho tắm–tai–móng và 95.000/30 cho tai–răng chỉ B giải được bằng C02, C03. S02+S14 ở 340.000/90 có baseline ở cả hai. Ba ca còn lại đều rỗng cho cả A và B (tắm–tai–móng 199.000/120, 400.000/45 và S01 ngân sách 0).
- **risk** · 0/31 vi phạm theo hợp đồng kỹ thuật, nhưng 9/31 ứng viên cần rà thủ công trong 5 ca cố ý tìm xung đột. Cảnh báo này chỉ xét hai lẻ cơ bản/chi tiết cùng bán và nhiều kiểu tắm sau khi bung con. Không đo mọi khả năng lặp việc. Không suy tỷ lệ ngoài thực tế.

|Nhu cầu|Số ứng viên|Phương án cần rà soát|
|---|---:|---|
|S04 + S10|5|Chính baseline đứng đầu có hai lần làm móng.|
|S05 + S11|4|Baseline hạng 2 có hai lần cạo trùng vùng.|
|S01 + L09|9|C01 + S01 chứa tắm nhanh và tắm vệ sinh.|
|L02 + S10|6|L02 ghép từng gói C02, S06, S16 đều có thêm S01.|
|L01 + S09|7|L01 ghép từng gói C02, S06, S16 đều có thêm S01.|

Ngoài ra, cạnh bên trong S06–08 đã có cặp việc gần trùng theo [01](01-current-catalog.md). Có 325 lượt ứng viên chứa một trong ba gói ở mỗi bên common. Một gói chỉ tính một giá, nhưng danh sách bước có thể gây hiểu nhầm. Không loại chúng để cải thiện chỉ số.

## Kiểm chứng Fresh Care

**Đầu vào** · S01 Tắm vệ sinh + S10 Cắt & mài dũa móng + S09 Vệ sinh & nhổ lông tai (theo điều kiện mô tả hiện hành). S03 đã tắt. Trần 400.000 đồng, 120 phút, History rỗng, không priority. Baseline 200.000 + 40.000 + 50.000 = 290.000 đồng, 60 + 15 + 15 = 90 phút. C02 gồm đúng ba ID lẻ trên. S06 có thêm S02, S04. S16 thêm S11, S12. Cả ba hợp lệ cấu trúc, chưa chứng minh quy trình 60 phút khả thi.

**Một bước EMA Java** · Lý do SHORT_DURATION cho vector (0,1,0). Với α = 0,1, từ (35/60,15/60,10/60) thu được chính xác **(0,525, 0,325, 0,15)**. Đây là mô phỏng phép tính sau một lần feedback hợp lệ. Không submit vào DB. Điểm lịch sử bằng 0 ở mọi phương án. Ở I và B, minP = 200.000, minT = 60. S06 đạt raw V2 = 0,525 + 0,325 × 60/90. C02 đạt 0,525 × 200/240 + 0,325. S06 rẻ hơn 40.000 còn C02 nhanh hơn 30 phút.

|Cấu hình|n|Top 3 V1 theo điểm|Top 3 sau feedback V2|
|---|---:|---|---|
|I · bốn phương án|4|S06 85,00 → C02 84,17 → S16 77,00|C02 85,75 → S06 84,50 → S16 78,10|
|A · hiện tại|5|S06 87,50 → S16 80,00 → lẻ 76,64|S06 87,75 → S16 82,00 → lẻ 77,97|
|B · mở rộng đầy đủ|10|S06 85,00 → C02 84,17 → S16 77,00|C02 85,75 → S06 84,50 → S16 78,10|

**Toàn bộ ứng viên B** · Cột I chỉ bốn mục của ca cô lập, điểm tương ứng giống B. V1 chỉ trả Top 3. Các điểm V1 từ hạng 4 trở đi được tính lại từ pool thật, minima chung và hàm làm tròn production. Chương trình kiểm tra phép dựng này tái hiện đúng Top 3. V2 đọc danh sách đầy đủ từ `rank_adaptive.ranked`. Không gọi điểm ngoài Top 3 là option đã trả cho khách.

|I|ID bán|Đồng|Phút|Hạng V1 · điểm|Hạng V2 · điểm|
|---|---|---:|---:|---|---|
|Có|S06|200.000|90|1 · 85,00|2 · 84,50|
|Có|C02|240.000|60|2 · 84,17|1 · 85,75|
|Có|S16|280.000|75|3 · 77,00|3 · 78,10|
|Có|S01 + S09 + S10|290.000|90|4 · 74,14|4 · 74,72|
|—|S07|300.000|120|5 · 70,83|5 · 70,75|
|—|C03 + S01 + S10|335.000|105|6 · 69,47|6 · 69,95|
|—|S15 + S01|350.000|105|7 · 68,57|7 · 69,14|
|—|C04 + S01 + S09|365.000|120|8 · 66,68|8 · 67,01|
|—|C05 + S09 + S10|370.000|120|9 · 66,42|9 · 66,78|
|—|C06 + S09 + S10|380.000|120|10 · 65,92|10 · 66,33|

A còn S07 và S01+S15 ở hạng 4 và 5. S08 vượt cả ngân sách lẫn phút. C01 và C07 không phủ ID yêu cầu. Không gói nào bị bỏ vì điểm hoặc vì cạnh tranh với Fresh Care. Có 0/38 vi phạm kỹ thuật trên 6 lần chạy nhóm fresh.

**Thử độ nhạy riêng** · Giữ nguyên B và thay đúng số phút C02 trong RAM. Mỗi cấu hình vẫn có 10 ứng viên. Đây là kết quả bổ sung của `experiment/verify.py`, 6/6 lượt qua validator.

|Phút C02|Điểm V1 S06 / C02|Điểm V2 S06 / C02|Top 1 V1 → V2|
|---:|---:|---:|---|
|60|85,00 / 84,17|84,50 / 85,75|S06 → C02|
|75|87,50 / 84,17|87,75 / 85,75|S06 → S06|
|90|87,50 / 81,67|87,75 / 82,50|S06 → S06|

Chỉ mốc 60 phút trong ba mốc thử cho đảo hạng sau một feedback. Cần chọn thời lượng theo năng lực thực hiện đủ công việc. Kết quả đổi hạng không phải lý do để ấn định 60 phút.

## Tái lập trong checkout

Môi trường chạy Windows, CPython 3.11.9, FastAPI 0.165.1, Pydantic 2.14.4, JDK 21.0.12.1. Không dùng Docker cho mô phỏng. Cần checkout tại commit đã nêu, backend đã biên dịch và classpath sẵn có của Surefire `TEST-*RecommendationContractTest.xml` hoặc biến `PETCARE_AUDIT_CP` chứa classes backend và các JAR tương ứng gồm Lombok. Đặt các file trong cấu trúc giống ZIP ở gốc repo. Không cần chạy fixture của benchmark 3.0.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21.0.12.1'
$env:PYTHONIOENCODING = 'utf-8'
.\.venv\Scripts\python.exe -B docs/service-catalog/experiment/verify.py
.\.venv\Scripts\python.exe -B docs/service-catalog/experiment/simulate.py
```

Lệnh đầu kiểm CSV lưu và chạy độ nhạy. Lệnh sau tạo lại CSV 4.1, thời gian sẽ thay đổi. Không dùng `-O` vì có assertion. Hai script không kết nối DB. Tệp SELECT chỉ dùng riêng cho kiểm toán khi đã xác nhận local. Không chạy migration.

CSV dùng UTF-8 BOM. Ghép cặp bằng `group, case, profile`. `+` nối ID trong một phương án theo ký hiệu báo cáo, `|` phân cách phương án, điểm hoặc mẫu thời gian. `plans` không sắp theo điểm, `top3` và `scores` cùng thứ tự xếp hạng. `fresh_all` lưu ID/đồng/phút/điểm theo hạng, `samples_ns` lưu đủ 21 mẫu, ô trống là không áp dụng. Không gộp các nhóm phụ, trường hợp rỗng hoặc các lần lặp vào mẫu số chính.
