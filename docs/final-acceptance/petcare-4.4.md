# PetCare · Gợi ý dịch vụ theo từng thú cưng

**Báo cáo bảo vệ đồ án · Bước 4.4 · 19/12/2026**

Một lần ưu tiên thời gian đưa Fresh Care lên đầu. Sau hai phản hồi liên tiếp về giá, Combo cơ bản giành lại vị trí thứ nhất. Web và Android dùng cùng dữ liệu của Mimi.

![Hai phương án đổi vị trí hai lần](figures/ranking.svg)

| Nghiệm thu | Hồi quy | Mô phỏng |
|---|---|---|
| 47/49 đạt, 2 một phần | 857 đạt, 4 live bỏ qua | 90 tình huống, 900 lượt |
| 29 tiêu chí gốc và 20 mở rộng | 0 thất bại, 0 lỗi test | 0/2.700 phương án vi phạm |

**Phạm vi kết luận.** Có thể trình diễn và tiếp tục phát triển trong môi trường cô lập. Chưa đủ bằng chứng phát hành production. Hai khoảng trống chính là hành vi mô hình ngoài và khả năng đối chiếu độc lập toàn bộ dữ liệu local trước seed.

Bản này kế thừa 3.1, cập nhật 3.2, 4.7 và 4.8 trong một lần nghiệm thu. Bản 3.1 và dữ liệu gốc 3.0 vẫn ở vị trí ban đầu. Mã nguồn đo là cây làm việc develop tại `8c6651a` có thay đổi chưa commit.

---

## 01 · Hệ thống và ranh giới trách nhiệm

Khách hàng cần một phương án đủ công việc, vừa ngân sách và vừa thời gian. Mỗi bé có lịch sử sử dụng riêng. Chủ nuôi có thể bắt đầu từ máy tính, đổi sang điện thoại rồi quay lại Web mà vẫn dùng một hồ sơ.

```mermaid
flowchart LR
    W[Web React] --> G[Gateway]
    M[Mobile Expo] --> G
    G --> B["Spring Boot<br/>xác thực và điều phối"]
    B --> P[("PostgreSQL V47<br/>khách + pet")]
    B --> R["FastAPI<br/>xếp hạng"]
    B --> T["Agent và RAG<br/>công cụ giới hạn"]
    B --> S["Booking<br/>lịch và nhân viên"]
```

- **Spring Boot** lấy danh tính từ phiên, kiểm chủ pet và trạng thái, lập tập dịch vụ, đọc hồ sơ, gọi Engine rồi xác thực kết quả. Java quyết định có được ghi nhận và học hay không.
- **Recommendation** là dịch vụ FastAPI nhận dữ liệu đã chuẩn bị. Nó sinh ứng viên, lọc và xếp hạng. Hồ sơ lâu dài ở PostgreSQL. Thiết bị không đồng bộ trọng số trực tiếp.
- **Agent** chọn công cụ theo ngữ cảnh. Java thi hành trong phiên đã xác thực. RAG phục vụ câu hỏi kiến thức. Booking cần hành động xác nhận của khách.
- **Payment và Notification** là các dịch vụ riêng có cơ sở dữ liệu riêng. Docker Compose còn có Redis, RabbitMQ và ba PostgreSQL. Gateway đóng gói thành công. Trong demo, Vite và ADB chuyển HTTP thẳng tới cổng Spring ngẫu nhiên để cô lập dữ liệu.

Sơ đồ là luồng triển khai chung. Kiểm thử tách môi trường demo khỏi máy chủ development đang chạy. Chưa xác minh toàn tuyến Gateway đến nhà cung cấp ngoài.

---

## 02 · Dữ liệu và ý nghĩa một lần tương tác

Migration V47 nối bốn bảng gợi ý với chủ sở hữu, pet và hội thoại. Cặp khóa khách hàng và pet giữ ranh giới học ngay khi cùng một người nuôi nhiều bé. Hệ thống vẫn dùng các bảng dịch vụ, thành phần, kỹ năng, ca và booking sẵn có.

| Bảng | Vai trò và khóa kiểm soát |
|---|---|
| `recommendation_requests` | Một lần sinh. Khóa theo khách, request key và số lần gọi. Lưu model, revision dùng để xếp, trọng số, hai minima và snapshot. |
| `recommendation_options` | Một ID cho mỗi lần phương án xuất hiện. Hạng sinh, hạng chào, thời điểm thấy và chọn. Tối đa một lựa chọn chính thức trên mỗi đề xuất. |
| `recommendation_preferences` | Một hàng trên mỗi cặp khách và pet. feedback_count là revision hiện tại. |
| `recommendation_feedback` | Một bản ghi trên mỗi recommendation. Khóa ngoại giữ option cùng phạm vi. Lưu lý do, α, trọng số hai phía, revision sau học và thời gian. |

### Bốn trạng thái cần phân biệt

1. GENERATED cho biết Engine đã sinh thẻ trong Top 3.
2. OFFERED đánh dấu thẻ thật sự được gửi đến khách sau khi Chat hoàn tất.
3. DISPLAYED ghi nhận khi client báo thẻ đủ điều kiện nhìn thấy.
4. SELECTED là lựa chọn được máy chủ chấp thuận. Báo xem có thể đến muộn nên chọn không bắt buộc đã báo xem trước đó.

`requestId` chống lặp thao tác. `recommendationId` xác định lần gợi ý và `optionId` xác định thẻ của lần đó. `choiceId` dùng cho PLAN của Chat. Khi phát lại cùng thao tác, server kiểm cả ngữ cảnh và nội dung. Chỉ phản hồi hợp lệ trên lựa chọn đã chốt mới cập nhật hồ sơ.

---

## 03 · Từ nhu cầu đến Top 3

Đầu vào là 1–6 nhu cầu lẻ, thời gian tối đa 15–210 phút và ngân sách tùy chọn. Nếu thiếu giới hạn thời gian, hệ thống dùng 210 phút. Chỉ xét mục hoạt động, phù hợp chăm sóc và không bắt buộc bác sĩ. Lịch sử lấy ID đặt trực tiếp đã hoàn thành của đúng bé.

```mermaid
flowchart TD
    A["Kiểm chủ pet, nhu cầu và catalog"] --> B["Tập mua lẻ"]
    A --> C["Từng combo phù hợp + phần lẻ còn thiếu"]
    B --> D["Khử trùng, kiểm công việc, giá và phút"]
    C --> D
    D --> E{"Còn ứng viên?"}
    E -- Không --> F["Giải thích giới hạn"]
    E -- Có --> G["Tính minima và xếp toàn tập"]
    G --> H["Lấy Top 3, Java kiểm lại rồi lưu"]
```

Tối đa một combo mỗi phương án. Không bung giá thành phần rồi cộng lại vào giá gói. Giá và thời gian nhỏ nhất lấy trên toàn tập đủ điều kiện, có thể thuộc hai phương án khác nhau. Tập rỗng không thực hiện phép chia. Khi giá tối thiểu bằng 0, mục miễn phí nhận đặc trưng giá 1 và mục giá dương nhận 0.

**V1** cộng 40 với ba phần giá, thời gian và lịch sử theo hệ số 35, 15 và 10, làm tròn thành phần. **V2** dùng 40 + 60 × (wP × P + wD × D + wH × H). P và D là tỷ lệ cực tiểu trên giá và phút của phương án. H là tỷ lệ ID trực tiếp từng dùng. Xếp theo điểm thô, sau đó giá, phút và UUID khi hòa. Java đối chiếu lại toàn tập trước khi phục vụ.

---

## 04 · Catalog và kiểm soát trùng công việc

Local có 32 mục, 30 hoạt động, 45 liên kết. Tập được mở bán thử có 18 dịch vụ lẻ và 12 combo. Seed thêm tám dịch vụ lẻ về tắm, mặt, mắt, chân và lông. Bảy combo mới gồm Quick Care, Fresh Care, Dental Care, Paw Care, Silky Coat, De-shedding và Beauty Care. Chúng thêm 16 liên kết.

```mermaid
flowchart TD
    A["Chọn mục bán"] --> B["Xác định bước thực hiện và tập bao phủ"]
    B --> C{"Giao công việc hoặc có cặp loại trừ?"}
    C -- Có --> D["UI báo trùng, Backend từ chối tổ hợp"]
    C -- Không --> E["Tính một lần giá và phút từng mục bán"]
    E --> F["Kiểm lại tại PLAN, báo giá và Booking"]
```

**Bao phủ có hướng.** Cắt và mài móng 10 đã bao gồm cắt móng 04. Chiều ngược lại không đủ. Tương tự, 11 bao phủ 05. Fresh Care thực hiện 01, 09, 10 và bao phủ cả 04. Ba gói cũ 06–08 vẫn giữ liên kết lịch sử, bước cơ bản đã được bước chi tiết thực hiện được loại khi tính công việc.

**Loại trừ đối xứng.** Các phương án tắm 01, 17, 18 loại trừ nhau. Một bước tắm nhanh không thay thế mọi yêu cầu tắm vệ sinh. Java cung cấp ID xung đột. Web và Expo dùng chung logic chọn. Python loại tổ hợp trùng trước khi tìm minima. Java dựng lại và kiểm kết quả.

Giá Fresh Care 240.000 đ và 60 phút là thông số development. Cần xác nhận tại cơ sở trước khi dùng để bán hoặc lập lịch thực tế.

---

## 05 · Vòng học và quyền phản hồi

Ba lý do là LOW_PRICE, SHORT_DURATION và FAMILIAR_SERVICE. Mỗi trục được chọn nhận 1/k với k lý do phân biệt. Trục còn lại nhận 0. Java dùng DECIMAL128 để nhân từng phần rồi cộng.

**W mới = 0,9 × W hiện tại + 0,1 × F**. W ban đầu là (35, 15, 10) / 60. Trọng số trong sơ đồ theo thứ tự giá, thời gian và quen thuộc.

```mermaid
flowchart TD
    A["Revision 0 · 0,583333 / 0,25 / 0,166667"] -->|Web · SHORT_DURATION| B["Revision 1 · 0,525 / 0,325 / 0,150"]
    B -->|Android · LOW_PRICE| C["Revision 2 · 0,5725 / 0,2925 / 0,135"]
    C -->|Web · LOW_PRICE| D["Revision 3 · 0,61525 / 0,26325 / 0,12150"]
```

Khách có thể bỏ qua, thu gọn hoặc tiếp tục đặt lịch. Hạn phản hồi mới là khoảng từ SELECTED đến trước SELECTED + 24 giờ, tính theo đồng hồ máy chủ. Sau khi chờ khóa, hệ thống kiểm tra lại thời gian chấp nhận.

Một giao dịch khóa phạm vi sở hữu, kiểm option và lý do, lấy hồ sơ hiện tại, chèn feedback và cập nhật trọng số theo phiên bản. Nếu ghi thất bại, cả hai thay đổi hoàn tác. Gửi trùng đúng nội dung trả 200. Gửi mới trả 201. Nội dung khác trên cùng lựa chọn có thể gây xung đột.

Cờ V2 tắt đưa yêu cầu về V1 và giữ hồ sơ. Khi đã có hồ sơ, ưu tiên rõ ràng trong câu hiện tại có thể thay trọng số dùng cho lượt đó. Ưu tiên quen thuộc cần có lịch sử. Mixed giữ V1, sản phẩm giữ products-v1.

---

## 06 · Booking Chat, Agent và học xuyên nền tảng

```mermaid
sequenceDiagram
    participant W as Web
    participant B as Spring Boot
    participant P as PostgreSQL
    participant A as Expo Go
    W->>B: MESSAGE rồi PLAN Fresh Care
    W->>B: SHORT_DURATION
    B->>P: Feedback và EMA 1
    A->>B: Cùng khách, cùng Mimi
    B->>P: Đọc revision 1
    B-->>A: Fresh Care hạng 1
    A->>B: PLAN và LOW_PRICE
    B->>P: Ghi revision 2
    W->>B: MESSAGE và PLAN mới, LOW_PRICE
    B->>P: Ghi revision 3
    W->>B: Lặp nhu cầu ban đầu
    B-->>W: Combo cơ bản hạng 1
```

Booking Chat dùng revision hội thoại để chống thao tác cũ. Revision hồ sơ học chỉ tăng khi ghi feedback mới. Khi chọn PLAN, server kiểm lại lựa chọn thuộc phiên, chủ, pet, catalog, giá, thời lượng và thành phần. Các bước tiếp theo chọn ngày, giờ, xem nháp rồi xác nhận.

Agent có chín công cụ để đọc hồ sơ, danh mục, lịch sử, sản phẩm, gợi ý, tra lịch, soạn nháp và hỏi kiến thức. Không có công cụ ghi EMA hay chốt booking. Kiểm thử tích hợp chạy HTTP tới Agent cục bộ với đầu ra mô hình được mô phỏng. Bốn ca live chưa chạy. Khi demo theo luật, Agent tắt.

---

## 07 · Minh họa trên Android

![Danh mục Android](figures/android-catalog.png)
![PLAN nhận revision 1](figures/android-adaptive.png)
![Chọn lý do giá](figures/android-low-price.png)

Ba ảnh trên AVD API 37 cho thấy lựa chọn trong danh mục, thẻ Fresh Care và phản hồi về giá. Expo Go SDK 58 nhận gói JS qua ADB loopback. Trong lượt cá nhân hóa, chỉ thẻ đầu được ghi DISPLAYED. Hai thẻ phía dưới chưa đủ điều kiện.

**Tracking.** Expo kiểm màn hình có focus, ứng dụng ở tiền cảnh và ít nhất nửa thẻ nằm trong vùng nhìn trong 350 ms. Nếu thẻ cao hơn cửa sổ, ngưỡng dựa trên chiều cao vùng cuộn. Chuyển nền chặn gửi. Lỗi tạm cho phép thử lại có giới hạn.

**Khôi phục.** Trên Expo Web, tải lại nhận đúng lời mời chưa trả lời. Khi chuyển tài khoản, danh sách nhắc cũ không xuất hiện. Client cũ ở 8c6651a vẫn gửi PLAN bằng choiceId và xác nhận booking thử mà không học.

**Pet và nhân viên.** Hệ thống kiểm chủ, trạng thái, dịch vụ và lịch bận của bé. Chưa có ngưỡng được phê duyệt theo loài, giống, tuổi, cân nặng hoặc loại lông cho từng dịch vụ. STAFF cần đúng kỹ năng và không nhận mục bắt buộc bác sĩ. VETERINARIAN có quyền theo vai trò cho mọi dịch vụ trong ca phù hợp. Tài khoản và nhân viên phải còn hoạt động.

---

## 08 · Trình diễn kết quả trên Web

![Web sau lần phản hồi thứ ba](figures/08-web-revision3.png)

Gửi cùng một câu về tắm vệ sinh, vệ sinh tai, cắt và mài móng. Giữ ngân sách 400.000 đ, trần 120 phút, không lịch sử và không ưu tiên tức thời.

| Lượt | Kênh | Cơ bản | Fresh Care | Lý do gửi sau khi chọn Fresh Care |
|---|---|---:|---:|---|
| 0 | Web | **85,00** | 84,17 | Thời gian ngắn |
| 1 | Android | 84,50 | **85,75** | Giá phù hợp |
| 2 | Web | 86,05 | **86,18** | Giá phù hợp |
| 3 | Web | **87,45** | 86,56 | Dừng |

Cả bốn lượt đều có 10 ứng viên. Cơ bản 200.000 đ và 90 phút, Fresh Care 240.000 đ và 60 phút. Chênh điểm thô ở V2 bằng 10wP − 20wD. Revision 2 có wP < 2wD, lần học giá tiếp theo đảo bất đẳng thức. PostgreSQL lưu đủ bốn recommendation, 12 option, ba feedback và các mốc thời gian tương ứng.

---

## 09 · Chất lượng xếp hạng

![Tỷ lệ trúng ở vị trí đầu](figures/quality.svg)

90 hồ sơ độc lập chia đều theo giá, thời lượng và quen thuộc. Mỗi hồ sơ có mục tiêu riêng do bộ liệt kê tính trước khi xếp hạng. Tất cả phương án tốt nhất đồng hạng đều hợp lệ. Dạy bằng phản hồi ở các lượt khác. Mỗi mốc có 90 cặp kết quả.

| Phiên bản | HR@1 | HR@3 | MRR@3 | NDCG@3 |
|---|---:|---:|---:|---:|
| V1 và Cold Start | 62,22% | 91,11% | 0,7537 | 0,8243 |
| V2 sau 1 | 67,78% | 95,56% | 0,8037 | 0,8616 |
| V2 sau 3 | 81,11% | 97,78% | 0,8815 | 0,9159 |
| V2 sau 5 | 88,89% | 98,89% | 0,9352 | 0,9462 |
| V2 sau 10 | 95,56% | 100% | 0,9759 | 0,9822 |

HR@1 tăng 33,33 điểm phần trăm tại mốc 10. Khoảng bootstrap ghép cặp 95% là 25,56–41,11 điểm với 5.000 lần lấy lại mẫu. Nhóm 69 trường hợp chỉ có một mục tiêu vẫn tăng từ 44 lên 65 lần trúng. CVR là 0 trên 2.700 phương án. Không dùng kết quả này để ước lượng hài lòng thật.

---

## 10 · Độ nhạy và catalog mở rộng

### Mô hình phản ứng thế nào khi lý do thay đổi?

Sau 10 phản hồi, thay ngẫu nhiên 30% lý do theo xác suất làm HR@1 trung bình giảm từ 95,56% còn 87,00%. Trong 180 lượt chuyển hướng trên 30 catalog, 13 lượt chưa chạm mục tiêu mới trong cửa sổ theo dõi. Khi người dùng thường xuyên đổi ý, hồ sơ có thể chậm thích ứng.

Thử α từ 0,01 đến 0,50 cho thấy α lớn có lợi trên chuỗi ổn định đã mô phỏng. Không chọn lại tham số theo kết quả này. Thuật toán giữ nguyên α = 0,10.

### Catalog thử nghiệm có tạo đủ lựa chọn?

| Chỉ số | 40 yêu cầu chung × 5 | 16 yêu cầu mới × 5 |
|---|---:|---:|
| Ứng viên trung bình | 6,175 | 2,625 |
| Có ít nhất 3 lựa chọn | 185/200 | 25/80 |
| Chỉ một lựa chọn | 0/200 | 5/80 |
| Không có lựa chọn | 0/200 | 0/80 |
| Đa dạng Top 3 theo Jaccard | 0,8891 | 0,9352 |
| Đổi Top 1 giữa các cặp hồ sơ | 129/400 | 18/160 |

Có đủ một phương án cho toàn bộ yêu cầu chung. Với các dịch vụ mới, chỉ 31,25% lượt có đủ ba lựa chọn. Nên xem lại những nhu cầu chỉ có một tổ hợp trước khi đề xuất mở rộng thêm.

Tính cả nhóm biên và rủi ro, hai đầu vào trùng bị chặn. Java xác thực 313 phản hồi còn lại. Có 0/1.475 lượt ứng viên vượt trần ngân sách, vượt thời lượng hoặc trùng công việc. Tỷ lệ đổi Top 1 chỉ cho biết mức nhạy với hồ sơ. Catalog này chưa có nhãn độc lập để đo độ chính xác.

---

## 11 · Kiểm thử và hiệu năng

| Nhóm đã chạy | Đạt | Bỏ qua |
|---|---:|---:|
| Backend Surefire mặc định | 648 | 4 |
| CatalogExpansionIT và CrossPlatformIT | 15 | 0 |
| Payment và Notification | 34 | 0 |
| Recommendation, Agent, RAG | 98 | 0 |
| Script đánh giá | 21 | 0 |
| Web Node, dashboard và Chromium fixture | 36 | 0 |
| Mobile Node | 5 | 0 |
| **Tổng** | **857** | **4** |

Gateway đóng gói, Web build, kiểm phiên và Expo export Android, iOS, Web được tính riêng ngoài tổng. Test trình duyệt do IT gọi nằm trong chính bài Java. Có 72 XML Surefire. Không cộng lại kết quả của vòng chạy trước.

### 450 yêu cầu API cục bộ

| P95 theo ms | 1 đồng thời | 5 đồng thời | 10 đồng thời |
|---|---:|---:|---:|
| Danh mục | 11,80 | 13,35 | 15,21 |
| Gợi ý DIRECT | 49,04 | 70,55 | 117,52 |
| Phản hồi mới | 18,29 | 40,21 | 73,61 |
| Từ chối sai chủ | 10,79 | 13,40 | 25,07 |
| Gửi lại | 12,96 | 16,49 | 32,19 |

Mỗi ô có 30 mẫu. Đúng 450/450 trạng thái, gồm 90 lần từ chối đúng quyền. Không thấy timeout, deadlock, ghi trùng hay mất EMA. 90 lần gửi mới cho cùng pet tạo đúng revision 90. Ở phép đo riêng với 500 mục, P95 workflow V2 là 117,60 ms trên 100 mẫu. Môi trường chia sẻ tài nguyên nên chưa thể cam kết năng lực production.

---

## 12 · Kết luận và giới hạn

**Đồ án.** Sẵn sàng bảo vệ trong phạm vi đã đo. Điểm có thể chứng minh trực tiếp là sự thay đổi thứ tự qua hai thiết bị khách và khả năng giải thích bằng dữ liệu, trọng số, thời gian và ràng buộc.

**Development.** Có thể tiếp tục trên môi trường cô lập. Cần chuyển đủ các tệp đang ở ngoài Git khi bàn giao. Bản clone của HEAD chưa đủ. Các lần chạy cần cấu hình và khóa tạm riêng.

**Production.** Chưa sẵn sàng. Chưa có xác nhận giá, phút, năng lực vận hành hay SLA. Bốn ca Agent và RAG live bị bỏ qua. Chưa chạy trên điện thoại vật lý, iOS runtime, mạng LAN thực địa, mất sóng thật hoặc cổng thanh toán thật. Bản 3.1 được giữ nguyên để đối chiếu.

### Các việc cần xác minh tiếp

1. Duyệt quy trình, thời lượng từng gói, phạm vi vai trò và tiêu chí theo pet với cơ sở. Đánh giá NLP trên tập câu tự nhiên độc lập.
2. Lập mốc so sánh trước mỗi lần cài dữ liệu development, lưu dấu băm đã lọc để kiểm tra khả năng bảo toàn sau seed.
3. Kiểm tra Android vật lý, iOS, mạng chập chờn và phiên đăng nhập dài. Xác minh nhà cung cấp bằng môi trường được phê duyệt.
4. Đo tải dài qua Gateway, xem lại chính sách log, cảnh báo đóng tài nguyên, kích thước Web và theo dõi đồng thời nhiều replica.
5. Định nghĩa thước đo chất lượng thực tế, cơ chế đồng ý và ẩn danh trước khi nghiên cứu phản hồi người dùng.

Các mức PASS chỉ xác nhận phạm vi bằng chứng trong từng dòng của ma trận. C01 và X04 là PARTIAL. Không suy rộng kết quả trên mẫu tổng hợp thành nghiệm thu vận hành.

---

## 13 · Câu hỏi phản biện

**Vì sao một phản hồi về giá chưa làm đảo hạng?** Ở revision 2, trọng số giá 0,5725 còn nhỏ hơn hai lần trọng số thời gian 0,2925. Chênh lệch vẫn nghiêng về Fresh Care 0,125 điểm thô.

**Vì sao không học từ thao tác chọn?** Chọn có thể xuất phát từ lịch trống hoặc nhu cầu tức thời. Khách cần tự nêu lý do. Bản Mobile cũ đặt lịch được mà không phát sinh EMA.

**Nếu hai máy cùng gửi thì sao?** Cùng nội dung trên cùng đề xuất chỉ học một lần. Hai lựa chọn ở hai đề xuất khác nhau lấy khóa hồ sơ và cập nhật theo thứ tự commit. Hai lý do khác nhau tranh cùng đề xuất không thể cùng thắng.

**Tại sao không lấy ba phương án đầu của V1 để xếp lại?** Ứng viên hạng tư có thể lên đầu sau cá nhân hóa. Hai cực tiểu cũng có thể nằm ngoài Top 3.

**Điểm cao có đảm bảo còn giờ?** Không. Engine lọc theo giá, phút và công việc. Lịch còn phụ thuộc ca, kỹ năng, giờ trống liên tục, tài nguyên và lịch riêng của pet.

**95,56% có phải tỷ lệ khách thích gợi ý?** Đây là 86/90 trường hợp khớp nhãn tối ưu tổng hợp tại mốc 10. Nhóm có tiêu chí quen thuộc tăng mạnh, từ 10/30 lên 30/30. Chưa có khảo sát người dùng thật.

**Agent có thể gọi thẳng giao dịch học hay thanh toán?** Danh sách công cụ không có hai thao tác đó. Java kiểm quyền và trạng thái. Chưa thử mô hình ngoài trong vòng này.

**Điều gì còn thiếu để tuyên bố kết quả trên catalog mới?** Cần nhãn độc lập và quy trình đánh giá trước khi xếp hạng. Việc đổi lựa chọn đầu giữa hai profile chưa cho biết lựa chọn nào đúng hơn.

---

## 14 · Dàn ý trình chiếu và phương án dự phòng

| Slide | Trọng tâm | Minh chứng cần chiếu |
|---|---|---|
| 1 | Bài toán và mục tiêu | Mimi, 400.000 đ, 120 phút |
| 2 | Kiến trúc dùng chung | Sơ đồ Web và Expo đến Spring |
| 3 | Dữ liệu V47 | Phân biệt request, recommendation, option và revision |
| 4 | Catalog và xung đột | Fresh Care với tắm khử mùi |
| 5 | Sinh ứng viên | Toàn tập rồi mới Top 3 |
| 6 | EMA | Ba vector sau phản hồi và điều kiện đảo hạng |
| 7 | Demo hai nền tảng | Ảnh Web 0, Android 1, Web 2 và Web 3 |
| 8 | Thí nghiệm chính | Biểu đồ HR@1 và khoảng tin cậy |
| 9 | Độ nhạy | Nhiễu, chuyển hướng và lựa chọn α |
| 10 | Catalog đã seed | 40 yêu cầu chung, tỷ lệ đủ ba phương án |
| 11 | Kiểm chứng kỹ thuật | 857 đạt, 4 bỏ qua, tải 1/5/10 |
| 12 | Kết luận | Ngưỡng bằng chứng cho đồ án và production |

### Khi không có mạng hoặc máy ảo

Dùng báo cáo ngoại tuyến và hai tệp JSON đi kèm. Đọc `options` theo `profile_revision`, lọc ID kết thúc 06 và 26. Đối chiếu `feedback` theo ID và `after_price` của từng lần gửi. Cho thấy chỉ có một thẻ được ghi nhận đã xem trên Android ở lượt 1. Đây là phát lại bằng chứng đã đo.

Hướng dẫn chi tiết ở `08-demo-guide.md`. Ma trận và kết quả từng bộ nằm trong `02-acceptance-matrix.csv` và `03-regression-results.csv`. Thư mục evidence chứa số liệu, không chứa hồ sơ khách thật.