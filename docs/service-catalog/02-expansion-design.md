# 02 · Thiết kế mở rộng danh mục

**Đề xuất Bước 4.2** gồm 8 dịch vụ lẻ và 7 combo theo hai đợt. Ưu tiên thử Fresh Care và Dental Care với các ID có sẵn. Chỉ mở bán sau khi kiểm tra công việc thực hiện, nhân sự và chống trùng. Cả 15 mục là thiết kế để đo, chưa được chủ cơ sở duyệt giá hay thời gian.

[Xem danh mục gốc](01-current-catalog.md) · [22 quyết định trong CSV](catalog-proposal.csv) · [Kết quả A/B](05-catalog-simulation.md)

## Cách đọc

- S là ID cũ, L là đề xuất lẻ, C là đề xuất combo. Các mã in kiểu `PK_FRESH` dành cho thiết kế và đối chiếu. UUID mô phỏng tách riêng khỏi UUID nghiệp vụ. DB hiện chưa có service code.
- **ADD** thêm như mô tả, **MODIFY** đưa vào B theo phạm vi đã cụ thể hóa, **MERGE** dùng dịch vụ hoặc gói đích duy nhất, **REJECT** loại khỏi B. **KEEP** áp dụng cho 17 bản ghi gốc, giữ nguyên cả hai dòng tắt.
- `—` nghĩa là dịch vụ đơn không có con. Với MERGE, cột thành phần ghi đích hoặc các bước của gói đích. Mã L03, L05, L13 không phải SKU mới. Giá và phút ở dòng gộp dùng giá đích, dòng từ chối chỉ là dự toán để so sánh. Không cộng thêm giá hay thời gian cho bí danh.
- Mọi số mới là **giả định thử nghiệm**, theo đơn vị đồng và bước 15 phút. Tên tiếng Việt mô tả công việc, tên thương mại chỉ để tìm kiếm. Nhóm chi tiết trong bảng phục vụ người đọc. Khi dùng hai category cũ, mục C vào `Combo chăm sóc`, L vào `Chăm sóc cơ bản`. Chưa cần tạo nhóm hoặc cột mới.
- Các nhu cầu in hoa là từ vựng của thiết kế [03](03-service-coverage-design.md). Thử nghiệm production dùng UUID lẻ chính xác. Chỉ thêm dịch vụ lẻ sẽ không tạo phương án khác cho một ID cũ. Toàn bộ điều kiện vận hành dưới đây cần cơ sở xác nhận. Không suy chỉ định y tế từ tên dịch vụ.

## 14 dịch vụ lẻ

|Đề bài|Tên Web/Mobile · mã đề xuất|Nhóm · đồng / phút|Mục đích và phạm vi|Nhu cầu · thành phần hoặc đích gộp|Điều kiện vận hành|Dễ nhầm|Quyết định và giá trị cá nhân hóa|
|---|---|---|---|---|---|---|---|
|**L01** · Tắm nhanh | Tắm nhanh và sấy · `BATH_FAST` | Tắm · 150.000 / 45 | Làm sạch trong buổi ngắn. Tắm và sấy, không chải hoàn thiện. | BATH_SHORT · — | Chọn đúng phạm vi rút gọn. | S01 có chải | **ADD** · Mở mức giá thấp cho nhu cầu riêng, không phủ S01. |
|**L02** · Tắm khử mùi | Tắm khử mùi · `BATH_DEO` | Tắm · 240.000 / 75 | Đặt quy trình khử mùi riêng. Tắm, dùng sản phẩm khử mùi, sấy và chải. | BATH_DEO · — | Xác nhận sản phẩm và quy trình, không hứa hiệu quả điều trị. | S01 và L01 | **ADD** · Tách ý định khử mùi, hiện chỉ có baseline khi chọn riêng. |
|**L03** · Tắm dưỡng lông | Tắm và ủ dưỡng lông · `BATH_COAT` | Tắm · 280.000 / 90 | Một buổi làm sạch và ủ dưỡng. Toàn bộ S01 kèm một lần ủ L12. | BATH_FULL + COAT_MASK · S01 L12 | Cần đồng ý đủ hai bước. | S01, C05 | **MERGE** · Gộp vào C05 để không chia History cùng một quy trình. |
|**L04** · Tắm dành cho da nhạy cảm | Tắm theo sản phẩm đã xác nhận · `BATH_SENSITIVE` | Tắm · 250.000 / 75 | Yêu cầu trao đổi riêng về sản phẩm. Dự toán tắm, sấy, chải, chưa có quy trình riêng. | BATH_PRODUCT_REVIEW · — | Thiếu quy trình được duyệt, không suy từ dị ứng. | S01, L02 | **REJECT** · Không chuyển ghi chú sức khỏe thành tín hiệu xếp hạng. |
|**L05** · Cắt tỉa gọn toàn thân | Cắt tỉa gọn toàn thân · `TRIM_BODY` | Cắt tỉa · 250.000 / 60 | Yêu cầu kiểu tỉa gọn. Ghi kiểu mong muốn trong phạm vi S02. | TRIM_BODY · S02 | Xác nhận S02 nhận kiểu này. | S02, mô tả S07 | **MERGE** · Giữ History của S02, chưa có định mức khác. |
|**L06** · Tỉa lông khuôn mặt | Tỉa lông khuôn mặt · `TRIM_FACE` | Cắt tỉa · 80.000 / 15 | Làm gọn một vùng. Chỉ tỉa phần mặt, không vệ sinh quanh mắt. | TRIM_FACE · — | Xác nhận vùng tỉa, rà trùng khi có S02. | S02 | **ADD** · Nhu cầu theo vùng và lựa chọn C07. |
|**L07** · Tỉa lông đuôi | Tỉa lông đuôi · `TRIM_TAIL` | Cắt tỉa · 60.000 / 15 | Làm gọn đuôi riêng. Chỉ tỉa đuôi. | TRIM_TAIL · — | Chưa có bằng chứng cần bán riêng. | S02 | **REJECT** · Chưa có gói kết hợp, tránh phân mảnh lựa chọn. |
|**L08** · Vệ sinh vùng quanh mắt | Vệ sinh quanh mắt · `EYE_CLEAN` | Vệ sinh · 40.000 / 15 | Làm sạch phần lông quanh mắt. Làm sạch bên ngoài, không tỉa, không điều trị. | EYE_OUTER · — | Cần quy trình và nhân sự được duyệt. | S09 là tai, L06 là tỉa | **ADD** · Tách rõ khỏi tỉa mặt, so với C07. |
|**L09** · Vệ sinh bàn chân | Vệ sinh bàn chân · `PAW_WASH` | Bàn chân · 40.000 / 15 | Làm sạch bàn chân riêng. Rửa và làm khô, không cạo hoặc cắt móng. | PAW_CLEAN · — | Hỏi lại nếu khách muốn cạo. | S05, S11 | **ADD** · So sánh lẻ với C01 và C04. |
|**L10** · Dưỡng đệm chân | Dưỡng đệm chân · `PAW_BALM` | Bàn chân · 50.000 / 15 | Chăm sóc đệm chân theo yêu cầu. Thoa sản phẩm đã xác nhận, không gồm rửa. | PAW_BALM · — | Xác nhận sản phẩm và điều kiện chuẩn bị. | S11, L09 | **ADD** · Tách việc dưỡng khỏi làm sạch trong C04. |
|**L11** · Chải loại bỏ lông rụng | Chải loại bỏ lông rụng · `COAT_SHED` | Lông · 120.000 / 30 | Buổi chải thu gom lông rụng. Chải chuyên biệt, không gỡ rối hoặc tắm. | COAT_SHED · — | Xác nhận nhu cầu, không suy loại lông từ giống. | S14, phần chải S01 | **ADD** · Phân biệt với gỡ rối, có C06. |
|**L12** · Ủ dưỡng lông | Ủ dưỡng lông · `COAT_MASK` | Lông · 100.000 / 30 | Bước ủ dưỡng bán riêng. Ủ, hoàn thiện theo sản phẩm, không tính thêm một lần tắm. | COAT_MASK · — | Cơ sở xác nhận có thể bán lẻ và điều kiện chuẩn bị. | S14, S08 không có bước ủ cấu trúc | **ADD** · Có lựa chọn lẻ hoặc C05, dùng một ID cho L13. |
|**L13** · Dưỡng lông mềm mượt | Ủ dưỡng lông · `COAT_SOFT` | Lông · 100.000 / 30 | Cách gọi theo kết quả mong muốn. Cùng quy trình L12, không thêm công đoạn. | COAT_MASK · L12 | Chỉ là bí danh sau khi khách xác nhận. | S14, L12 | **MERGE** · Gom cùng lịch sử L12. |
|**L14** · Massage thư giãn | Massage thư giãn · `RELAX` | Thư giãn · 100.000 / 30 | Phiên thư giãn riêng. Dự toán thời gian nhân sự, chưa có quy trình. | RELAX · — | Chưa xác nhận kỹ năng và phạm vi. | S08 không chứng minh có massage | **REJECT** · Chưa có cơ sở bán hoặc xếp hạng. |

## 8 gói dịch vụ

|Đề bài|Tên Web/Mobile · mã đề xuất|Nhóm · đồng / phút|Mục đích và phạm vi|Nhu cầu · thành phần hoặc đích gộp|Điều kiện vận hành|Dễ nhầm|Quyết định và giá trị cá nhân hóa|
|---|---|---|---|---|---|---|---|
|**C01** · Quick Care | Combo tắm nhanh và vệ sinh chân · `PK_QUICK` | Combo tắm · 175.000 / 60 | Làm sạch ngắn với bước chân riêng. Tắm rút gọn, thêm vệ sinh chân riêng. | BATH_SHORT + PAW_CLEAN · L01 L09 | Phân định rõ bước chân bổ sung, không thay S01. | S06, C02 | **MODIFY** · Ưu đãi giá cho nhu cầu mới, không có lợi thế thời gian so với lẻ. |
|**C02** · Fresh Care | Combo tắm, tai và móng · `PK_FRESH` | Combo vệ sinh · 240.000 / 60 | Ba bước trong một buổi. Đủ S01, vệ sinh tai theo S09 và cắt mài S10, không cạo hoặc tỉa. | BATH_FULL + EAR + NAIL_FILE · S01 S09 S10 | Đo thực tế đủ ba bước trong 60 phút trước khi bán. | S06, S16 | **ADD** · Đánh đổi giá và thời gian với S06, cần kiểm chứng công suất. |
|**C03** · Dental Care | Combo vệ sinh răng và tai · `PK_DENTAL` | Combo vệ sinh · 95.000 / 30 | Gộp hai thao tác vệ sinh ngoài. Chải răng bề mặt và vệ sinh tai theo S09, không điều trị. | ORAL + EAR · S13 S09 | Khách đồng ý cả hai, giữ điều kiện S09 và S13. | S13, S15 | **MODIFY** · Thêm phương án tiết kiệm cho cặp răng và tai. |
|**C04** · Paw Care | Combo chăm sóc chân và móng · `PK_PAW` | Combo bàn chân · 115.000 / 45 | Buổi vệ sinh, dưỡng chân và làm móng. Rửa, dưỡng và cắt mài móng, không cạo lông. | PAW_CLEAN + PAW_BALM + NAIL_FILE · L09 L10 S10 | Giữ điều kiện L10, không cộng S04. | S11, S15 | **ADD** · Có lựa chọn cho móng kèm hai nhu cầu mới. |
|**C05** · Silky Coat | Combo tắm và ủ dưỡng lông · `PK_SILKY` | Combo lông · 280.000 / 90 | Làm sạch và ủ trong cùng buổi. Một lần tắm đầy đủ, một lần ủ. | BATH_FULL + COAT_MASK · S01 L12 | Theo L12, không tự đổi sang tắm nhanh. | S08, L03 | **ADD** · Một gói duy nhất cho yêu cầu dưỡng cụ thể. |
|**C06** · De-shedding | Combo tắm và chải lông rụng · `PK_SHED` | Combo lông · 290.000 / 90 | Chải chuyên biệt ngoài bước chải thông thường. Tắm đầy đủ và chải thu gom bổ sung, không gỡ rối. | BATH_FULL + COAT_SHED · S01 L11 | Xác nhận phần chải tăng thêm độc lập. | S14, S08 | **MODIFY** · So sánh giá khi đặt đủ cặp, không hứa thay S14. |
|**C07** · Beauty Care | Combo tỉa mặt và vệ sinh quanh mắt · `PK_FACE` | Combo cắt tỉa · 105.000 / 30 | Chăm sóc riêng vùng mặt. Tỉa phần mặt và làm sạch quanh mắt, không tỉa thân. | TRIM_FACE + EYE_OUTER · L06 L08 | Xác nhận không trùng phần tỉa của S02. | S02, S07 | **MODIFY** · Mở gói theo vùng, không đánh đồng với tạo kiểu. |
|**C08** · Relax Spa | Combo tắm và thư giãn · `PK_RELAX` | Combo thư giãn · 275.000 / 90 | Dự toán buổi tắm kèm massage. Tắm đầy đủ và một phiên thư giãn. | BATH_FULL + RELAX · S01 L14 | L14 chưa đủ điều kiện. | S08, C05 | **REJECT** · Không sinh phương án từ thành phần bị từ chối. |

## So sánh công việc bán rời và theo gói

|Gói được đưa vào B|Thành phần|Tổng lẻ đồng / phút|Giá gói đồng / phút|Tiết kiệm đồng / phút|
|---|---|---:|---:|---:|
|C01 · Quick Care|L01 + L09|190.000 / 60|175.000 / 60|15.000 / 0|
|C02 · Fresh Care|S01 + S09 + S10|290.000 / 90|240.000 / 60|50.000 / 30|
|C03 · Dental Care|S13 + S09|110.000 / 30|95.000 / 30|15.000 / 0|
|C04 · Paw Care|L09 + L10 + S10|130.000 / 45|115.000 / 45|15.000 / 0|
|C05 · Silky Coat|S01 + L12|300.000 / 90|280.000 / 90|20.000 / 0|
|C06 · De-shedding|S01 + L11|320.000 / 90|290.000 / 90|30.000 / 0|
|C07 · Beauty Care|L06 + L08|120.000 / 30|105.000 / 30|15.000 / 0|

Gói có giá riêng. Trên giả định này chỉ C02 rút ngắn thời lượng. Đặc biệt S01 đã dài 60 phút. Giảm 90 xuống 60 cho C02 là giả thuyết mạnh. Cần đo cả chuẩn bị, thực hiện, kết thúc và giới hạn một nhân viên theo lịch tuần tự. Nếu chỉ làm được trong 75 hoặc 90 phút thì dùng số đo thật và chạy lại mọi so sánh. Không bỏ bước S01, S09, S10 để khớp 60 phút. Sáu gói còn lại giữ nguyên tổng phút, chỉ dự kiến ưu đãi giá khi mua đúng các bước.

## Ưu tiên và điều kiện phát hành

1. **Trước khi thêm** · xác nhận S06–08 có thực hiện đủ S02 hay chỉ tỉa gọn. Tách ID thay thế S04/S05 khỏi bước làm thực nếu đã có S10/S11 tương ứng. Kiểm tra kỹ năng theo ID gói, các tổ hợp chồng lặp và cách giải thích phần thêm. Nếu cần sửa dữ liệu cũ phải đánh giá riêng để không làm mất tính so sánh với A.
2. **Đợt đầu có điều kiện** · C02 và C03. Đây là hai gói mới duy nhất lên Top 1 trong 200 cặp chung, lần lượt 9 và 3 lần. C03 giảm 15.000 đồng khi đúng cặp tai và răng. C02 cạnh tranh về thời gian nhưng chỉ đưa vào lịch khi đạt định mức. Xác minh khách thực sự cần cả hai bước C03 và mọi bước phụ đều được đồng ý.
3. **Đợt tiếp theo theo nhu cầu** · L09, L10 và C04 cho chân. L06, L08 và C07 cho vùng mặt. L11, L12, C05, C06 cho lông. Cuối cùng L01, L02 và C01 sau khi xử lý tên “tắm”, bí danh và xung đột nhiều lần tắm. L02 có một phương án khi yêu cầu riêng, lý do để giữ là quy trình khác biệt. Nếu cơ sở không chứng minh được khác biệt hoặc không thể bán lẻ L12 thì hoãn luôn mục và gói phụ thuộc.
4. **Không mở ID riêng** · L03 → C05, L05 → S02 nếu xác nhận tương thích, L13 → L12. Tạm loại L04, L07, L14, C08. Không tự gán L04 sang loại tắm khác. Đặt đích danh C05 phải giữ gói, không tự hạ cấp.

B mô phỏng cả hai đợt cùng lúc. Không quy toàn bộ mức thay đổi A/B cho đợt đầu. Trước phát hành cần đối chiếu nhu cầu khách, chi phí, biên lợi nhuận, tỷ lệ có nhân sự/slot, tỷ lệ nhận và hoàn tất lịch. Dữ liệu tổng hợp trong báo cáo không đo những chỉ tiêu này.
