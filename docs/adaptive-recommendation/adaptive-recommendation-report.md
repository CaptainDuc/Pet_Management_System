# Hệ thống gợi ý dịch vụ chăm sóc thú cưng cá nhân hóa dựa trên tri thức và học trực tuyến từ phản hồi người dùng

*Knowledge-Based Personalized Pet Care Service Recommendation with Online Preference Learning*

Pet Care · Báo cáo chuyên đề và phụ lục bảo vệ · 18/12/2026

## Tóm tắt

Một phương án đáp ứng ngân sách và thời gian chưa chắc là phương án khách muốn thấy trước tiên. Chuyên đề nghiên cứu cách giữ nguyên luật sinh gói dịch vụ và học tầm quan trọng của giá, thời lượng và mức quen thuộc cho từng cặp khách hàng và thú cưng. Sau khi chọn, khách có thể nêu lý do. Backend cập nhật hồ sơ bằng trung bình trượt hàm mũ. Dịch vụ Python xếp lại toàn bộ phương án khả thi ở lượt hỏi mới.

Trên 90 tình huống tổng hợp, với α = 0,10 và 10 phản hồi nhất quán, HR@1 tăng từ 62,22% lên 95,56%. Trong 2.700 phương án trả về ở 900 lượt chính, không phát hiện vi phạm ràng buộc. Phân tích bổ sung trên 69 tình huống có một mục tiêu cho thấy HR@1 tăng 30,43 điểm phần trăm. Khi đổi sở thích, 13/180 cặp tình huống và hướng đổi chưa đạt mục tiêu mới sau 10 phản hồi. Các kết quả này chưa đo sự hài lòng hoặc hành vi đặt lịch của khách hàng thực.

**Từ khóa** · gợi ý dựa trên tri thức, học trực tuyến, sở thích, phản hồi tường minh, EMA, xếp hạng đa tiêu chí.

<a id="muc-luc"></a>

## Mục lục

- [01. Tổng quan chuyên đề](#chuong-01)
- [02. Cơ sở lý thuyết](#chuong-02)
- [03. Phân tích yêu cầu và trường hợp sử dụng](#chuong-03)
- [04. Kiến trúc hệ thống và luồng xử lý](#chuong-04)
- [05. Thiết kế cơ sở dữ liệu](#chuong-05)
- [06. Sinh phương án và xếp hạng V1, V2](#chuong-06)
- [07. Học sở thích và ví dụ tính tay](#chuong-07)
- [08. Hiện thực và tích hợp](#chuong-08)
- [09. Thực nghiệm và đánh giá](#chuong-09)
- [10. Kết luận, hạn chế và hướng nghiên cứu](#chuong-10)
- [11. Kịch bản bảo vệ trong 6 phút](#chuong-11)
- [12. Câu hỏi phản biện và gợi ý trả lời](#chuong-12)
- [13. Tra cứu API gợi ý, hội thoại và tác nhân](#chuong-13)
- [14. Ma trận truy vết yêu cầu, mã nguồn và kiểm thử](#chuong-14)
- [15. Dàn ý 20 slide bảo vệ](#chuong-15)
- [16. Kiểm toán cuối Bước 3.1](#chuong-16)

[Bảng điều khiển thực nghiệm](../experiments/adaptive-v2/index.html) · [Bản phát lại demo](demo/index.html) · [Tài liệu tách chương](README.md)

---

<a id="chuong-01"></a>

## 01. Tổng quan chuyên đề

**Hệ thống gợi ý dịch vụ chăm sóc thú cưng cá nhân hóa dựa trên tri thức và học trực tuyến từ phản hồi người dùng**

Tên tiếng Anh tham khảo là *Knowledge-Based Personalized Pet Care Service Recommendation with Online Preference Learning*. Đây là tên chuyên đề thuộc hệ thống quản lý chăm sóc thú cưng Pet Care. Tên sản phẩm trên giao diện vẫn là PetCare Studio.

### Bài toán từ một lượt đặt dịch vụ

Một khách hàng muốn dưỡng mượt cho thú cưng, có 300.000 đồng và tối đa 90 phút. Dịch vụ riêng giá 100.000 đồng kéo dài 60 phút. Một gói bao gồm nhu cầu đó giá 140.000 đồng, thực hiện trong 30 phút. Cả hai đều khả thi. Nếu sẵn sàng trả thêm 40.000 đồng để tiết kiệm nửa giờ, khách có thể muốn xem gói thứ hai trước. Nếu lần sau khách vẫn đưa cùng giới hạn, hệ thống cần căn cứ nào để thay đổi thứ tự?

V1 áp dụng tri thức về dịch vụ và quan hệ bao phủ của gói, xét lịch sử của từng thú cưng nhưng dùng cùng hệ số đánh đổi cho mọi hồ sơ. Việc thấy khách chọn gói đắt hơn chưa giải thích được động cơ. V2 cho phép khách nêu lý do sau khi chọn. Backend cập nhật ba trọng số theo từng cặp khách hàng và thú cưng. Một yêu cầu mới có thể dùng trọng số đó để sắp xếp lại toàn bộ phương án khả thi.

### Phân định hệ thống

| Phạm vi | Đầu vào và trách nhiệm | Kết quả có thể kiểm tra |
|---|---|---|
| Pet Care tổng thể | Quản lý tài khoản, thú cưng, danh mục, ca làm, lịch, cửa hàng, hóa đơn, thanh toán và thông báo | Web React, ứng dụng Expo, Gateway, các dịch vụ Java và kho PostgreSQL |
| Phân hệ Recommendation | Đổi nhu cầu thành phương án dịch vụ. Nhánh sản phẩm xét biến thể, loài, ngân sách, kích cỡ và nhãn dị ứng | `/recommend` và `/recommend-products` có hợp đồng riêng |
| Booking Chat, Agent và RAG | Nhận hội thoại, điều phối công cụ, tìm thông tin chăm sóc có nguồn khi phù hợp | Thẻ lựa chọn do Java dựng, câu trả lời hoặc bước tiếp theo của phiên |
| Adaptive Recommendation V2 | Dùng phản hồi tường minh để điều chỉnh trọng số giá, thời lượng, mức quen thuộc | Thứ hạng, lý do, phiên bản hồ sơ và dấu vết cập nhật. Chỉ áp dụng cho gợi ý dịch vụ đủ điều kiện |

Đối chiếu cấu trúc tại `docker-compose.yml`, `services/backend/src/main/java/com/petcare/platform/`, `web/src/`, `mobile/app/` và ba thư mục `ai/recommendation/`, `ai/agent/`, `ai/rag/`. Tài liệu `docs/recommendations.md` giới thiệu luồng V1. Các nhánh V2 dưới đây căn cứ vào `RecommendationRouting.select` và hai workflow hiện hành.

### Mục tiêu và câu hỏi nghiên cứu

1. Bảo toàn điều kiện bao phủ, ngân sách và thời lượng khi cá nhân hóa. Kiểm tra từng phương án trả về bằng phép liệt kê độc lập.
2. So sánh khả năng đưa phương án phù hợp lên đầu và vào ba hạng đầu khi số phản hồi nhất quán tăng. Đo theo từng tình huống ghép cặp để giữ nguyên danh mục và nhu cầu.
3. Xác định độ trễ thích nghi khi đổi lý do, mức suy giảm khi lý do bị nhiễu và chi phí xử lý trên cấu hình thử.
4. Xác minh phản hồi chỉ cập nhật đúng một hồ sơ, có thể gửi lại an toàn, không cản khách tiếp tục quy trình đặt lịch.

### Phạm vi bằng chứng

Đối tượng nghiên cứu là **thứ tự các phương án dịch vụ** và cách cập nhật sở thích. Đơn vị đánh giá là một tình huống tổng hợp. Sau 10 phản hồi cùng lý do với α = 0,10, HR@1 tăng từ 56/90 lên 86/90. Chưa có quan sát về sự hài lòng, doanh thu, tỷ lệ đặt lịch hoặc hiệu quả tư vấn trên người dùng thực. V2 mặc định tắt trong cấu hình ứng dụng.

[Phần thực nghiệm](#chuong-09) trình bày các mẫu số và ngoại lệ. [Phần kiểm toán](#chuong-16) tách kết quả đã đo khỏi phạm vi chưa kiểm chứng.

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-02"></a>

## 02. Cơ sở lý thuyết

### Tri thức, suy luận và quyết định

**Hệ thống thông minh.** Trong chuyên đề, một quyết định cần chỉ rõ thông tin đã quan sát, quy tắc được dùng, kết quả và cách sửa quyết định ở lượt sau. Với ví dụ dưỡng mượt, thông tin gồm danh mục và thời gian khách có thể chờ. Quy tắc loại phương án quá dài. Thứ tự giữa các phương án còn lại có thể thay đổi sau khi khách giải thích lựa chọn. Có thể kiểm tra từng bước mà không cần hỏi mô hình ngôn ngữ.

**Hệ thống gợi ý dựa trên tri thức.** Một hệ gợi ý thu hẹp tập lựa chọn và sắp thứ tự theo nhu cầu. Khi tri thức về cấu tạo gói dịch vụ có sẵn, ta có thể suy ra gói nào đáp ứng yêu cầu ngay cả với khách đầu tiên. Phương pháp này đòi hỏi danh mục đúng và được duy trì. Nếu quan hệ bao phủ bị thiếu, một phương án hợp lệ có thể vắng mặt trước khi chấm điểm. Xem [tổng quan về hệ gợi ý dựa trên tri thức, Frontiers in Big Data](https://www.frontiersin.org/journals/big-data/articles/10.3389/fdata.2024.1304439/full).

**Suy luận dựa trên luật.** Điều kiện cứng quyết định sự có mặt của một phương án. `RecommendationService.bookable` loại dịch vụ ngừng hoạt động, cần bác sĩ hoặc được nhận diện là lâm sàng. `generate_plans` xét thành phần gói, thời lượng và ngân sách. Hai bước này thể hiện tri thức nghiệp vụ bằng mệnh đề kiểm tra được. Một điểm giá cao không thể bù cho việc vượt giới hạn phút.

**Ra quyết định đa tiêu chí và mô hình tổng có trọng số.** Trên tập hợp lệ, mỗi tiêu chí có thể ưu tiên một phương án khác nhau. Mô hình cộng gán giá trị `S = Σ wᵢxᵢ`. Hai phương án cách nhau ΔP về lợi thế giá và ΔT về thời gian có thể đổi hạng khi tỷ lệ hai trọng số thay đổi. Mô hình giả định có thể bù trừ tuyến tính ở tầng xếp hạng. Tương tác kiểu “chỉ cần nhanh khi giá dưới một ngưỡng riêng” không được ba trọng số biểu diễn đầy đủ. [Hướng dẫn phân tích đa tiêu chí của Government Analysis Function](https://analysisfunction.civilservice.gov.uk/policy-store/an-introductory-guide-to-mcda/) giải thích mô hình cộng và độ nhạy theo trọng số. Các hệ số trong Pet Care kế thừa V1, chưa được hiệu chỉnh bằng khảo sát.

**Chuẩn hóa đặc trưng.** Cộng trực tiếp tiền đồng, phút và số dịch vụ quen làm kết quả phụ thuộc đơn vị đo. Tỷ số với cực tiểu chuyển hai tiêu chí chi phí về cùng chiều “lớn hơn là tốt hơn”. Tỷ phần quen thuộc tránh ưu ái tập có nhiều dịch vụ chỉ vì kích thước lớn. Đổi từ đồng sang nghìn đồng không đổi tỷ số nếu không làm tròn. Thêm phương án rẻ hơn có thể làm giảm điểm giá của mọi phương án cũ. Vì vậy chỉ nên so sánh điểm trong cùng bối cảnh. Xem `adaptive.py::_score`.

### Biểu diễn và học sở thích

| Khái niệm | Ý nghĩa trong mô hình | Dấu vết triển khai |
|---|---|---|
| Mô hình sở thích | Một vector không âm cho từng cặp khách và thú cưng. Lịch sử dịch vụ là dữ liệu đầu vào riêng | `RecommendationPreference.Weights` và `PetService.careHistory` |
| Phản hồi tường minh | Người dùng nêu một hoặc nhiều lý do cho lựa chọn đã xác nhận. Xem thẻ chưa nói lên động cơ | `RecommendationFeedbackService.submitFeedback` |
| Học trực tuyến | Sau mỗi phản hồi mới hợp lệ, cập nhật trạng thái hiện tại, lưu phiên bản mới, không cần đọc lại toàn bộ lịch sử | `PreferenceCalculator.update`, `RecommendationPreferenceRepository.updateWeights` |
| Trung bình trượt hàm mũ (EMA) | Giữ tỷ lệ 1 − α của hồ sơ cũ, đưa vào tỷ lệ α của tín hiệu mới. Sau k lượt, đóng góp cũ còn nhân với (1 − α)ᵏ | `PreferenceCalculator.ema`, α mặc định 0,1 |
| Xếp hạng thích nghi | Đưa trọng số của phiên bản đã đọc vào hàm điểm trên toàn bộ ứng viên đủ điều kiện | `RecommendationRouting.select`, `rank_adaptive` |
| Khởi đầu lạnh | Chưa có lần học thì V1 vẫn dùng tri thức, giới hạn và lịch sử nếu có. Có thể tiếp nhận phản hồi đầu tiên khi cờ bật | `COLD_START` trong `RecommendationRouting` và `FeedbackPolicy` |
| Khả năng giải thích | Hiển thị căn cứ như giá thấp nhất hoặc thời lượng ngắn nhất, phân biệt với lý do cá nhân hóa có đóng góp dương | `main.py::option`, `ChatRecommendationWorkflow.explanation`, `RecommendationCard.jsx` |

[NIST trình bày phép san bằng mũ đơn](https://www.itl.nist.gov/div898/handbook/pmc/section4/pmc431.htm). Ở đây áp dụng phép truy hồi cho từng tọa độ của vector lý do, không dự báo chuỗi giá dịch vụ. Phần giải thích giúp khách kiểm tra một nhận định cụ thể, nhưng chưa có nghiên cứu xem người dùng có hiểu đúng hay tin tưởng hơn. Xem [khảo sát về giải thích trong hệ gợi ý](https://arxiv.org/abs/1804.11192).

Phần học chỉ cập nhật ba hệ số. EMA ở đây không thuộc học sâu (Deep Learning) hoặc học tăng cường (Reinforcement Learning). Không có mạng nơ-ron được huấn luyện cho bài toán này, hàm thưởng tích lũy, cơ chế thăm dò hành động hay quá trình cập nhật tham số LLM. Gọi phương pháp là học sở thích trực tuyến bằng EMA phản ánh đúng phép biến đổi đã cài đặt.

### Tính lũy đẳng, giao dịch và quyền

Một thao tác lũy đẳng có cùng tác dụng mong muốn khi gửi lặp. [RFC 9110, mục 9.2.2](https://www.rfc-editor.org/rfc/rfc9110.html#section-9.2.2) nêu khái niệm này ở tầng HTTP. Với các POST trong chuyên đề, ứng dụng phải xác định đâu là yêu cầu tương đương. Ví dụ, lần đầu nhận 201, gửi lại nhận 200 nhưng số lần học vẫn là một. `RecommendationRequestIdentity` dùng SHA-256 để so nội dung đã chuẩn hóa. [Chuẩn băm FIPS 180-4](https://csrc.nist.gov/pubs/fips/180-4/upd1/final) mô tả thuật toán. Dấu băm không xác thực chủ sở hữu.

[Giao dịch PostgreSQL](https://www.postgresql.org/docs/16/tutorial-transactions.html) gộp thay đổi để cùng thành công hoặc cùng hủy. [Khóa hàng](https://www.postgresql.org/docs/16/explicit-locking.html) điều phối các lần sửa đồng thời. Nếu hai phản hồi khác nhau cho cùng thú cưng đều đọc hồ sơ phiên bản 5 rồi ghi phiên bản 6, một tín hiệu có thể mất. Khóa hồ sơ và điều kiện phiên bản buộc lần sau cập nhật trên kết quả đã cam kết. Đó là bài toán khác với nhận diện hai bản gửi của cùng phản hồi.

Kiểm soát quyền phải đi đến đối tượng được truy cập. Theo [OWASP API1 về phân quyền cấp đối tượng](https://owasp.org/API-Security/editions/2023/en/0xa1-broken-object-level-authorization/), chỉ biết ID chưa đủ để được sử dụng dữ liệu. Ở đây mã khách lấy từ phiên đã xác thực và truy vấn tiếp tục xét chủ của thú cưng, yêu cầu và phương án.

### Agent, gọi công cụ và truy xuất tri thức

[ReAct](https://arxiv.org/abs/2210.03629) minh họa việc xen kẽ suy luận ngôn ngữ với hành động qua công cụ. Pet Care cho phép mô hình đề nghị công cụ có cấu trúc qua `ai/agent/main.py`. Java kiểm tra đối số và thực thi. Đây là liên hệ về cách điều phối, chưa có căn cứ để đồng nhất toàn bộ hệ thống với thuật toán trong bài báo.

[RAG](https://arxiv.org/abs/2005.11401) kết hợp truy xuất nguồn ngoài với sinh câu trả lời. Trong `ai/rag/main.py`, `query_rag` có đường tra cứu danh mục chăm sóc và đường tìm kiếm sử dụng chỉ mục vector, tùy câu hỏi và cấu hình. `_build_context` tạo ngữ cảnh cho nhánh sinh. Thứ hạng dịch vụ do bộ tính điểm riêng xử lý. Điểm tương tự tài liệu, lời văn LLM và trọng số sở thích là ba loại dữ liệu có mục đích khác nhau.

Các tài liệu công khai ở chương này cung cấp nền tảng lý thuyết. Các giá trị mặc định, số đo và điều kiện áp dụng trong Pet Care được truy vết tại [chương 14](#chuong-14).

### Tài liệu tham khảo và phạm vi sử dụng

| Nguồn học thuật | Nội dung sử dụng |
|---|---|
| Uta M. và cộng sự (2024). [Tổng quan và hướng nghiên cứu hệ gợi ý dựa trên tri thức](https://www.frontiersin.org/journals/big-data/articles/10.3389/fdata.2024.1304439/full). Frontiers in Big Data, 7, 1304439 | Biểu diễn tri thức, yêu cầu người dùng và ràng buộc |
| Yongfeng Zhang và Xu Chen. [Khảo sát hệ gợi ý có khả năng giải thích](https://arxiv.org/abs/1804.11192). arXiv 1804.11192, bản đầu năm 2018 | Vai trò của lời giải thích đối với người nhận gợi ý |
| Shunyu Yao và cộng sự. [ReAct, phối hợp suy luận và hành động trong mô hình ngôn ngữ](https://arxiv.org/abs/2210.03629). arXiv 2210.03629, bản đầu năm 2022 | Khái niệm hành động qua công cụ và vòng xử lý |
| Patrick Lewis và cộng sự. [Sinh văn bản tăng cường truy xuất cho tác vụ cần tri thức](https://arxiv.org/abs/2005.11401). arXiv 2005.11401, bản đầu năm 2020 | Phân biệt tri thức được truy xuất với thông tin từ tham số mô hình |

Tên các công trình được diễn giải bằng tiếng Việt. Liên kết dẫn tới nguyên bản. Các tài liệu kỹ thuật chính thức ở trên giải thích phép san bằng, mô hình cộng, số học thập phân, tính lũy đẳng, khóa và kiểm soát truy cập.

**Căn cứ phương pháp đánh giá.** [NIST TREC về hạng nghịch đảo](https://trec.nist.gov/presentations/TREC8/removed/tsld051.htm) giải thích cách dùng vị trí đúng đầu tiên. [Tài liệu NDCG của scikit-learn](https://scikit-learn.org/stable/modules/generated/sklearn.metrics.ndcg_score.html) mô tả việc chiết khấu theo vị trí và chia cho mức lý tưởng. [Tài liệu bootstrap của SciPy](https://docs.scipy.org/doc/scipy/reference/generated/scipy.stats.bootstrap.html) nêu cách lấy mẫu lại theo cặp và ước lượng khoảng bằng phân vị.

Trong chuyên đề, mã đánh giá tự thực hiện các phép tính theo [giao thức đã khóa](../experiments/adaptive-v2/experiment_protocol.md). Hạng bị cắt tại 3, lợi ích dùng 2 mũ nhãn trừ 1, các cặp được lấy mẫu riêng trong từng nhóm. Không dùng trực tiếp giá trị mặc định của các thư viện để thay thế các quy ước này.

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-03"></a>

## 03. Phân tích yêu cầu và trường hợp sử dụng

### Bối cảnh và chủ thể

Khách đã biết nhu cầu nhưng có thể không biết một gói đã bao gồm những dịch vụ nào. Việc tự cộng giá và thời lượng dễ dẫn đến tính trùng dịch vụ con. Một số khách muốn tiết kiệm tiền, một số cần xong sớm, số khác muốn dùng lại dịch vụ quen. Cùng tài khoản có thể quản lý nhiều thú cưng với lịch sử khác nhau. Vì thế hệ thống tách **điều kiện bắt buộc của lượt hỏi**, **ưu tiên tức thời** và **sở thích tích lũy theo thú cưng**.

Chủ thể chính là khách hàng đã xác thực. Ứng dụng Web, Mobile và API trực tiếp là các kênh tương tác. Danh mục, lịch sử, bộ xếp hạng và dịch vụ lịch hẹn cung cấp dữ liệu hoặc xử lý phía máy chủ. Không có vai trò nhân viên chấm điểm thay khách trong luồng học này.

### Yêu cầu chức năng và điều kiện nghiệm thu

| Mã | Hành vi cần có | Quan sát để nghiệm thu |
|---|---|---|
| CN01 | Kiểm tra danh tính, quyền và thú cưng | Thay UUID bằng dữ liệu khác chủ không nhận được phương án hoặc phản hồi của chủ kia |
| CN02 | Nhận dịch vụ lẻ, ngân sách tùy chọn, giới hạn phút | Từ chối nhu cầu trùng, không khả dụng hoặc là gói |
| CN03 | So sánh mua lẻ và từng gói kèm phần còn thiếu | Gói tính một lần, phương án không vượt giới hạn. Tập rỗng có thông báo |
| CN04 | Chọn V1/V2, chấm toàn tập, lấy tối đa ba phương án mỗi lần gọi | Kiểm tra thứ tự ổn định, điểm thành phần, số ứng viên và hai cực tiểu |
| CN05 | Ghi nhận kết quả sinh, đề xuất, hiển thị và lựa chọn | Có thể chọn phương án đã đề xuất dù chưa có báo hiển thị. Một yêu cầu chỉ có một lựa chọn chính thức |
| CN06 | Hỏi lý do tùy chọn sau lựa chọn đủ điều kiện | Bỏ qua hoặc chọn PLAN không tăng số lần học. Gửi lại tương đương không học lần hai |
| CN07 | Cá nhân hóa lần hỏi mới và hỗ trợ ưu tiên tức thời | Hồ sơ đúng cặp được đọc. Ưu tiên chỉ thay vector dùng cho lượt hỏi đủ điều kiện |
| CN08 | Dùng chung logic trong Chat theo luật và qua Agent | Backend dựng thẻ từ kết quả đã kiểm chứng và từ chối thẻ cũ sai ngữ cảnh |
| CN09 | Tiếp tục chọn ngày, giờ và xác nhận qua luồng Booking | Thao tác xem, chọn phương án hoặc gửi phản hồi riêng không tự tạo giao dịch đặt lịch |
| CN10 | Phục hồi khi mất phản hồi HTTP | Khóa trùng phải phân biệt nội dung trùng với nội dung xung đột. Chat cho phép lấy lại trạng thái phiên |

### Ràng buộc và yêu cầu phi chức năng

- **Khả thi.** Đầu vào dịch vụ gồm 1–6 ID lẻ phân biệt. Ngân sách nếu có từ 0 đến 1.000.000.000 đồng. Giới hạn 15–210 phút, mặc định 210. Giá đưa vào so sánh là giá niêm yết. Việc tìm giờ trống diễn ra ở bước đặt lịch.
- **Tin cậy.** Java đối chiếu đầu ra Python với danh mục và luật tính điểm. Khi kết quả sai hợp đồng, không hiển thị phương án vừa nhận như một kết quả đã xác thực. Số tiền và điểm cần quy tắc làm tròn rõ ràng.
- **Nhất quán.** Ảnh chụp giữ căn cứ tại thời điểm gợi ý. Khi khách chọn thẻ Chat, kiểm tra lại danh mục có thể phát hiện thay đổi. Cập nhật hồ sơ và ghi phản hồi thuộc cùng giao dịch.
- **Bảo mật.** API công khai dùng danh tính đã chứng thực và kiểm tra quyền. Client không được tự gán khách hàng, trọng số hay phiên bản mô hình. Kênh nội bộ tới Recommendation và Agent kiểm tra khóa riêng. Luồng Agent chỉ nhận bản rút gọn cần cho hội thoại.
- **Tương thích và khả dụng.** Khách có thể tiếp tục đặt lịch khi không gửi lý do. Client cũ dùng `choiceId`. Client có đủ metadata mới kiểm tra cặp ID. Trường hợp dữ liệu không nhất quán cần lấy lại phiên. Hỗ trợ hợp đồng cũ chưa chứng minh tương thích trên mọi thiết bị.
- **Khả năng đo.** Đếm vi phạm từng phương án, so sánh ghép cặp, đo phân vị thời gian riêng từng tầng. Chưa có ngưỡng cam kết thời gian đáp ứng production.

### Các luồng sử dụng chính

| Ca | Tiền điều kiện và thao tác | Kết quả thành công | Nhánh thay thế |
|---|---|---|---|
| UC01. Gợi ý trực tiếp | Khách sở hữu thú cưng đang hoạt động, gửi yêu cầu dịch vụ mới | Backend dựng danh mục, Python sinh và lọc, Java xác nhận thứ hạng và lưu các phương án đề xuất | Không có phương án thì trả danh sách rỗng và lý do. Trùng khóa khác nội dung trả 409 |
| UC02. Chọn trực tiếp | Có `recommendationId` và `optionId` đã đề xuất | Gửi `SELECTED`, nhận thời điểm chọn và điều kiện phản hồi | Chọn khác sau khi đã chọn bị từ chối. `DISPLAYED` đến muộn không mở lại thời hạn |
| UC03. Học | Đã chọn, đúng chủ, chế độ cho học, cờ bật và còn hạn | Chọn lý do, lưu trước/sau và tăng phiên bản đúng một lần | Bỏ qua giữ nguyên hồ sơ. Hết hạn từ chối phản hồi mới. Gửi trùng trả lại lần đã lưu |
| UC04. Hỏi lại | Gửi mã mới, cùng thú cưng và nhu cầu | Dùng hồ sơ hiện tại nếu đủ điều kiện, có thể đổi hạng | Mã cũ tương đương phát lại kết quả cũ. Thú cưng khác có hồ sơ riêng |
| UC05. Ưu tiên một lượt | Có hồ sơ dùng được, khách nêu rõ muốn rẻ hoặc nhanh | Chế độ `EXPLICIT_PRIORITY` dùng một tiêu chí, không ghi hồ sơ | Muốn dịch vụ quen nhưng thiếu lịch sử thì giữ hồ sơ và thông báo |
| UC06. Booking Chat | Khách nêu nhu cầu, có thể phải chọn thú cưng hoặc bổ sung thông tin | Luật hoặc Agent dẫn tới gợi ý. Khách chọn PLAN, tiếp tục bước ngày/giờ và bản nháp theo trạng thái phiên | Nếu phiên cũ hoặc dữ liệu thay đổi, tải lại. Đề nghị phản hồi có thể bỏ qua |
| UC07. Hỏi kèm sản phẩm | Cần dịch vụ và sản phẩm cùng ngân sách | Nhánh dịch vụ dùng `MIXED_V1`, nhánh sản phẩm xét ngân sách còn lại | Không dùng kết quả hỗn hợp làm phản hồi học V2 kể cả khi không tìm được sản phẩm phù hợp |

[Sơ đồ sử dụng và hoạt động](#chuong-04) minh họa các luồng trên. [Hợp đồng API](#chuong-13) chỉ rõ trường nào do từng phía chịu trách nhiệm.

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-04"></a>

## 04. Kiến trúc hệ thống và luồng xử lý

### 4.1. Vị trí của phân hệ gợi ý

Khi một khách hàng hỏi cách đáp ứng nhu cầu trong ngân sách đã định, ba quyết định thuộc ba thành phần khác nhau. Backend Java xác định dữ liệu nào được phép dùng. Dịch vụ Python tính và sắp thứ tự các phương án. Khách hàng quyết định có chọn, giải thích lý do và tiếp tục đặt lịch hay không.

![Kiến trúc tổng thể Pet Care](diagrams/01-pet-care.svg)

*Hình 4.1. Các thành phần chính của Pet Care và một số tuyến trao đổi dữ liệu. [Mã Mermaid](diagrams/01-pet-care.mmd).*

Sơ đồ sử dụng các cổng dịch vụ trong `docker-compose.yml`. Hai hình trụ PostgreSQL nghiệp vụ và `pet_rag` biểu diễn hai cơ sở dữ liệu trên cùng dịch vụ `backend-postgres`. Đường nét đứt biểu diễn khả năng gọi nhà cung cấp mô hình theo cấu hình. Sơ đồ lược bỏ các cuộc gọi hỗ trợ giữa dịch vụ, chẳng hạn đối soát với backend.

| Tầng | Trách nhiệm và căn cứ trong kho mã |
|---|---|
| Ứng dụng khách | Web React qua Nginx ở `web/nginx.conf`. Mobile Expo/React Native cấu hình API trong `mobile/src/api/client.js` và dùng Booking Chat trong `mobile/app/(customer)/chat.js`. |
| Cổng API | `services/api-gateway/src/main/resources/application.yml` định tuyến thanh toán, đơn hàng, webhook và thông báo tới dịch vụ tương ứng. Các API gợi ý và hội thoại đến backend. |
| Nghiệp vụ | `services/backend` quản lý người dùng, thú cưng, danh mục, đặt lịch và dữ liệu gợi ý. Spring Security xác định khách và kiểm tra quyền. PostgreSQL lưu lựa chọn và hồ sơ. Redis hỗ trợ một số luồng hội thoại khác, ví dụ `TriageConversationStore`. |
| Xử lý thông minh | `ai/recommendation/main.py` xử lý dịch vụ và sản phẩm qua hai điểm vào riêng. `ai/agent/main.py` nhận ngữ cảnh cho một bước hội thoại. `ai/rag/main.py` truy xuất kiến thức để trả lời câu hỏi. |
| Giao dịch và thông báo | `services/payment-service` và `services/notification-service` có các cơ sở dữ liệu riêng. RabbitMQ chuyển các sự kiện, chẳng hạn kết quả thanh toán đến `PaymentCompletedListener` và sự kiện đặt lịch đến `BookingEventListener`. |

Đường đi của một lượt gợi ý dịch vụ không yêu cầu tạo lịch hay thanh toán. Trong Booking Chat, chỉ sau khi có bản nháp và thao tác xác nhận hợp lệ, `BookingChatService.confirm` mới kiểm tra lại tình trạng chỗ, giá và nội dung trước khi gọi `bookings.create`. Thao tác chọn gói có thể diễn ra sớm hơn nhiều bước.

### 4.2. Ranh giới xử lý trong Recommendation

![Các thành phần của Adaptive Recommendation](diagrams/02-adaptive.svg)

*Hình 4.2. Hai kênh yêu cầu cùng sử dụng lõi gợi ý và hồ sơ theo thú cưng. [Mã Mermaid](diagrams/02-adaptive.mmd).*

Các lớp Java của phân hệ nằm trong `services/backend/src/main/java/com/petcare/platform/ai/`. Hình 4.2 thể hiện phụ thuộc về dữ liệu. Thời điểm ghi trong mỗi kênh được mô tả riêng ở Hình 4.5 và 4.6.

- **Đầu vào.** Các bộ điều khiển lấy mã khách từ `UserPrincipal`. API gợi ý dịch vụ, tương tác và Booking Chat yêu cầu vai trò `CUSTOMER` cùng quyền `booking:create`. `RecommendationService` đối chiếu chủ của thú cưng đang hoạt động, lấy các dịch vụ đủ điều kiện và lịch sử chăm sóc của thú cưng.
- **Quyết định.** `RecommendationCore.prepare` thu thập dữ liệu và gọi `RecommendationRouting.select`. `generate` gửi dữ liệu qua `RecommendationClient` tới FastAPI. Đối với `/recommend`, Python nhận nhu cầu, danh mục, tập dịch vụ từng dùng, giới hạn, phiên bản, yêu cầu thông tin kiểm chứng và trọng số khi dùng V2. Việc xác định danh tính khách, truy cập hồ sơ và cập nhật sở thích diễn ra ở Java.
- **Đối chiếu.** `RecommendationValidator.validate` dựng lại tập hợp lệ từ đầu vào, đối chiếu giá và phút tham chiếu, số ứng viên, cực tiểu, thứ tự và nội dung từng kết quả. Nhờ vậy Java phát hiện được trường hợp Python trả ba phương án hợp lệ nhưng xếp sai, hoặc bỏ mất phương án tốt hơn.
- **Ghi nhận.** `RecommendationTrackingService` phân biệt phương án đã sinh với phương án cuối cùng được gửi. `RecommendationFeedbackService` chỉ cập nhật khi có phản hồi rõ ràng đáp ứng chính sách. Nhánh sản phẩm dùng `ProductRecommendationService` và `/recommend-products`. Yêu cầu kết hợp dùng V1 cho phần dịch vụ rồi xét sản phẩm trong ngân sách còn lại của từng phương án.

### 4.3. Tác nhân và tiến trình gợi ý

![Các trường hợp sử dụng](diagrams/03-use-cases.svg)

*Hình 4.3. Các trường hợp sử dụng chính của khách hàng. [Mã Mermaid](diagrams/03-use-cases.mmd).*

Hình dùng hình bầu dục cho hành động và đường có nhãn để biểu thị điều kiện liên quan. Khách có thể nhận kết quả trực tiếp hoặc qua hội thoại. Agent chỉ tham gia một số lượt chat. Việc giải thích lý do là tùy chọn và độc lập với việc khách có tiếp tục đặt lịch hay không.

![Quy trình kiểm tra, sinh ứng viên và xếp hạng](diagrams/04-recommendation-flow.svg)

*Hình 4.4. Quy trình cho yêu cầu mới có theo dõi. [Mã Mermaid](diagrams/04-recommendation-flow.mmd).*

`generate_plans` trong `ai/recommendation/main.py` lấy phương án gồm các dịch vụ lẻ làm mốc, sau đó lần lượt xét từng combo có thành phần hợp lệ và bao phủ ít nhất một nhu cầu. Mỗi combo chỉ đi kèm các dịch vụ lẻ còn thiếu. Có tối đa một combo trong mỗi phương án. Hệ thống loại trùng theo mã dịch vụ, lọc theo phút và ngân sách trước khi tính cực tiểu, chấm điểm trên toàn bộ ứng viên còn lại rồi lấy tối đa ba. Kết quả rỗng có thể hợp lệ. Trong trường hợp đó, số ứng viên bằng 0, hai cực tiểu đều trống và thông báo giải thích giới hạn.

### 4.4. Yêu cầu trực tiếp

![Trình tự gợi ý trực tiếp](diagrams/05-direct.svg)

*Hình 4.5. Luồng DIRECT cho yêu cầu có theo dõi, kể cả gửi lại thành công. [Mã Mermaid](diagrams/05-direct.mmd).*

`RecommendationWorkflow.recommend` dùng `Propagation.NEVER` để ngăn một giao dịch bên ngoài bao trùm cả lượt. Hai `TransactionTemplate` lần lượt đọc và ghi.

1. Trong giao dịch chỉ đọc, Java kiểm tra thú cưng, lập định danh và tra kết quả cũ. Nếu khớp, hệ thống chỉ lấy các phương án có `offeredRank` theo thứ tự đã gửi. Cùng khóa nhưng nội dung khác dẫn tới `409 REQUEST_ID_CONFLICT`.
2. Với yêu cầu mới, Java gọi Python và kiểm chứng bên ngoài giao dịch. `RecommendationClient` đặt giới hạn kết nối 3 giây, đọc 5 giây. Lỗi liên lạc hoặc kết quả sai hợp đồng dẫn tới lỗi dịch vụ 503. Java không dùng phép tính kiểm chứng làm phương án trả thay thế.
3. Trong giao dịch ghi, Java kiểm tra lại chủ và trạng thái thú cưng bằng khóa chia sẻ, vì dữ liệu có thể đổi khi Python xử lý. `recordGeneratedAndOffered` chỉ ghi các thứ hạng nếu vừa tạo yêu cầu. Nếu có hai tác vụ cùng khóa, cơ chế duy nhất trong PostgreSQL quyết định bản ghi được giữ.

Có một ngoại lệ tương thích. Khi `budget` có hơn hai chữ số thập phân có nghĩa sau khi bỏ các số 0 tận cùng, đồng thời thiếu cả `requestId` và `priority`, quy trình dùng `untrackedV1`. Kết quả này thiếu mã theo dõi để gửi sự kiện hoặc phản hồi. Nếu có một trong hai trường trên, độ chính xác vượt mức dẫn đến `400 INVALID_BUDGET_PRECISION`. Một yêu cầu thông thường thiếu `requestId` vẫn có thể được theo dõi bằng khóa mới do máy chủ sinh.

### 4.5. Booking Chat

![Hai lượt hội thoại gợi ý và chọn phương án](diagrams/06-booking-chat.svg)

*Hình 4.6. Hai giao dịch độc lập cho lượt gợi ý theo luật và lượt PLAN. [Mã Mermaid](diagrams/06-booking-chat.mmd).*

Mỗi lần gọi `BookingChatService.turn` mở một giao dịch và giữ khóa cập nhật trên dòng phiên, kể cả trong thời gian chờ dịch vụ ngoài. Cách này duy trì thứ tự xử lý của một phiên nhưng có thể làm tăng thời gian chờ cho yêu cầu đồng thời. Tại nhánh gợi ý, các mã và kết quả của từng lần gọi được `ChatRecommendationWorkflow.Turn` giữ trong bộ nhớ trước khi chốt lượt.

Khi `finish` chạy, Java kiểm tra lại thú cưng, lưu kết quả từng lần gọi, kể cả lần không có ứng viên, rồi đánh dấu những thẻ `PLAN` thực sự gửi đi. Thứ hạng đề xuất tính riêng theo từng mã gợi ý. Khi gộp các kết quả dịch vụ theo cùng thú cưng và giới hạn, `serviceChoices` duyệt lượt gọi gần nhất trước và loại trùng theo `planId`. Vì vậy số phương án đã sinh có thể lớn hơn số thẻ khách nhận.

Ở lượt sau, `ChatPlan.resolve` đối chiếu thẻ trong phản hồi cuối, phiên, phiên bản và thú cưng. Với thẻ có theo dõi, `verify` còn đối chiếu mã phương án, hạng đề xuất, giá, tên, thời lượng và thành phần đang có. `recordChatSelection` tham gia chính giao dịch chọn phương án. Nếu chọn thành công, chat có thể hỏi ngày, giờ hoặc chuẩn bị bản nháp. `PLAN` không kích hoạt EMA. Thẻ cũ hoàn toàn thiếu dữ liệu theo dõi có nhánh `selectLegacy` riêng. Một thẻ thiếu một phần dữ liệu bắt buộc sẽ bị từ chối.

### 4.6. Agent và tra cứu tri thức

![Lời gọi công cụ gợi ý từ Agent](diagrams/07-agent.svg)

*Hình 4.7. Trình tự một lượt có công cụ recommend_services. [Mã Mermaid](diagrams/07-agent.mmd).*

`AgentClient.step` gọi `/step`. Lớp Java `BookingChatService` điều phối tối đa 7 vòng, tối đa 12 lần xử lý công cụ với mốc thời gian 45 giây cho vòng lặp. Đây là các ngưỡng kiểm soát trong mã. Độ trễ toàn yêu cầu còn phụ thuộc các bước trước, sau và thời gian chờ khóa.

Đối với `recommend_services`, Java giải mã tham chiếu, kiểm tra trường cho phép, chủ thú cưng, dịch vụ lẻ, ngân sách và thời lượng. Một `priority` do mô hình đề nghị phải thuộc tập giá trị hợp lệ, nhưng ưu tiên thực sự được `ChatRecommendations.priority` xác định từ chính tin nhắn hiện tại. `serviceProjection` chỉ đưa vào bản rút gọn các mã dịch vụ, tên, tổng giá, phút và lý do. Java giữ quyền dựng thẻ từ kết quả đã kiểm chứng. Danh sách công cụ của Agent không có thao tác gửi phản hồi để học.

Khi lần gọi Agent đầu tiên gặp lỗi 503, nhánh `AGENT_BUSY` đọc lại phiên đã khóa trước khi lưu lời báo bận. Nếu lỗi xảy ra ở vòng sau và đã có một số kết quả hợp lệ, mã có thể hiển thị lại các lựa chọn đã kiểm tra. Hình 4.7 mô tả thiết kế khi có nhà cung cấp. Trong kiểm thử tích hợp ghi ở `logs/bao-cao-2.8.md`, phần suy luận của nhà cung cấp dùng dữ liệu giả lập.

Tra cứu kiến thức là một luồng khác. Trong `ai/rag/main.py`, `query_rag` có nhánh `pet_care` chọn từ tập tài liệu chăm sóc giới hạn. Nhánh truy xuất vectơ dùng `_search`, dựng ngữ cảnh và trả thông tin nguồn khi có câu trả lời. Điểm tương đồng khi tìm tài liệu không tham gia phép tính xếp hạng gói dịch vụ.

### 4.7. Phản hồi mới và phản hồi trùng

![Phản hồi mới và cập nhật trọng số](diagrams/08-feedback.svg)

*Hình 4.8. Nhánh thành công của một phản hồi mới. [Mã Mermaid](diagrams/08-feedback.mmd).*

`RecommendationInteractions.submit` chuyển yêu cầu cho `RecommendationFeedbackService.submitFeedback`. Giao dịch ở phương thức thứ hai bao gồm việc kiểm tra lựa chọn, khóa hồ sơ, tính EMA, chèn lịch sử và cập nhật hồ sơ. Thời điểm chấp nhận được lấy lại sau khi đợi khóa. Một phản hồi mới phải nằm trong khoảng từ thời điểm chọn đến **trước** thời điểm chọn cộng 24 giờ. Bản ghi mới thành công cho HTTP 201.

![Xử lý đồng thời cùng một phản hồi](diagrams/09-duplicate.svg)

*Hình 4.9. Hai giao dịch cùng gửi phản hồi, giao dịch đầu ghi thành công. [Mã Mermaid](diagrams/09-duplicate.mmd).*

Sau kiểm tra phạm vi và khóa, mã tìm phản hồi đã lưu **trước** khi xét cờ tính năng và thời hạn cho lần ghi mới. Gửi lại đúng phương án và cùng tập lý do đã chuẩn hóa trả HTTP 200 cùng phiên bản đã ghi. Đổi phương án hoặc đổi tập lý do trả HTTP 409. Nếu giao dịch đầu bị hủy trước khi ghi nhận, giao dịch sau phải trải qua kiểm tra của lần ghi mới. Hai gợi ý khác nhau cho cùng thú cưng có thể cùng nhận phản hồi, mỗi phản hồi được tính trên hồ sơ tại thời điểm lấy được khóa.

### 4.8. Quyết định phiên bản

![Thứ tự kiểm tra V1 và V2](diagrams/10-routing.svg)

*Hình 4.10. Thứ tự các nhánh trong RecommendationRouting.select. [Mã Mermaid](diagrams/10-routing.mmd).*

| Chế độ | Kết quả quyết định | Chấp nhận phản hồi mới theo chế độ |
|---|---|---|
| `MIXED_V1` | V1, dịch vụ kèm sản phẩm | Không |
| `FEATURE_DISABLED` | V1, cờ tắt | Không |
| `INVALID_PROFILE` | V1, lỗi hồ sơ thuộc các trường hợp mã xử lý | Không |
| `COLD_START` | V1, chưa có hồ sơ hoặc chưa học lần nào | Có |
| `EXPLICIT_PRIORITY` | V2, dùng duy nhất tiêu chí tức thời | Có |
| `ADAPTIVE` | V2, dùng trọng số đã học | Có |

Cột cuối chỉ thể hiện kiểm tra ở `FeedbackPolicy.rankingAllowsFeedback`. Phải thỏa thêm cờ hiện hành, chủ, thú cưng, phương án được chọn, cửa sổ thời gian và tính duy nhất. Cờ `AI_RECOMMENDATION_V2_ENABLED` mặc định `false` trong `services/backend/src/main/resources/application.yml`. Khi tắt cờ và yêu cầu dịch vụ riêng, hệ thống trả `FEATURE_DISABLED` trước khi đọc hồ sơ. Khi bật cờ nhưng chưa học, yêu cầu vẫn vào `COLD_START` ngay cả khi có ưu tiên. Trường hợp ưu tiên dịch vụ quen thuộc mà thiếu lịch sử sẽ dùng trọng số đã học nếu hồ sơ đủ điều kiện V2.

### 4.9. Cấu trúc lớp

![Các kiểu dữ liệu miền gợi ý](diagrams/12-domain.svg)

*Hình 4.11. Trích các kiểu miền từ RecommendationTracking, RecommendationPreference và RecommendationFeedback. [Mã Mermaid](diagrams/12-domain.mmd).*

`Request` lưu thông tin định danh và bối cảnh xếp hạng. `Option` mang các giá trị riêng về điểm và mức độ tương tác. Một `RecommendationFeedback` liên hệ một lựa chọn với hai bộ trọng số trước và sau. Các quan hệ bằng ID trên sơ đồ biểu diễn sự liên kết dữ liệu. Lớp miền dùng Java record, kiểm tra bất biến lúc tạo, sao chép mảng băm và các cấu trúc JSON để hạn chế sửa dữ liệu từ bên ngoài. Khóa vật lý và quan hệ dữ liệu nằm ở [thiết kế PostgreSQL](#chuong-05).

![Quan hệ giữa dịch vụ và lớp truy cập dữ liệu](diagrams/13-services.svg)

*Hình 4.12. Một số phụ thuộc chính giữa dịch vụ và lớp truy cập dữ liệu. [Mã Mermaid](diagrams/13-services.mmd).*

Sơ đồ rút gọn chữ ký hàm và tập trung vào các phụ thuộc của kênh gợi ý, ghi tương tác và học. `Turn` là lớp trong của `ChatRecommendationWorkflow`. Các lớp trong `ai/repository` dùng `JdbcClient` với điều kiện theo khách. `PreferenceCalculator` là lớp tính toán tĩnh, tách phép cập nhật số học khỏi quản lý khóa và ghi dữ liệu.

### 4.10. Trạng thái và vòng lặp học

![Trạng thái phương án và quan hệ với phản hồi](diagrams/14-states.svg)

*Hình 4.13. Các mốc ghi nhận trên một phương án. [Mã Mermaid](diagrams/14-states.mmd).*

Các mốc là cách diễn giải các cột độc lập. `GENERATED` ứng với một dòng có `generated_rank`. `OFFERED` có thêm `offered_rank`. `DISPLAYED` và `SELECTED` có các dấu thời gian riêng. Một ứng dụng khách có thể chọn trước khi báo hiển thị hoặc bỏ qua việc báo hiển thị. Ghi nhận hiển thị muộn không thay thế thời điểm chọn. Một phản hồi đủ điều kiện được lưu ở bảng riêng, mỗi yêu cầu có tối đa một phản hồi.

![Vòng lặp học thích nghi](diagrams/15-learning-loop.svg)

*Hình 4.14. Tác động của phản hồi lên một yêu cầu mới. [Mã Mermaid](diagrams/15-learning-loop.mmd).*

Lần học thành công làm tăng số phản hồi và cập nhật hồ sơ theo cặp khách hàng và thú cưng. Muốn quan sát tác động cần gửi một yêu cầu mới. Gửi lại cùng khóa và cùng nội dung sẽ dùng kết quả cũ trong phạm vi hỗ trợ phát lại. Ở lượt mới, việc một phương án có đổi thứ hạng còn phụ thuộc vào chế độ định tuyến, độ chênh các đặc trưng và các ứng viên thỏa điều kiện.

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-05"></a>

## 05. Thiết kế cơ sở dữ liệu

### 5.1. Lược đồ và nguyên tắc toàn vẹn

Một lần gợi ý có thể tạo ba phương án, chỉ hai phương án được gửi qua hội thoại và khách có thể chọn một trong hai mà không giải thích lý do. Lược đồ tách bốn vấn đề để truy vết được trường hợp này. Yêu cầu giữ bối cảnh tính toán. Phương án giữ nội dung và các mốc tương tác. Hồ sơ giữ trạng thái sở thích hiện tại. Phản hồi lưu chuyển đổi giữa hai phiên bản hồ sơ.

![Quan hệ giữa các bảng gợi ý, người dùng, thú cưng và phiên chat](diagrams/11-erd.svg)

*Hình 5.1. Các quan hệ chính trong PostgreSQL. [Mã Mermaid](diagrams/11-erd.mmd).*

Căn cứ là các tệp trong `services/backend/src/main/resources/db/migration/` gồm `V1__init_schema.sql`, `V33__booking_chat.sql` và `V47__adaptive_recommendation.sql`. Hình chỉ trích các cột chính và các quan hệ liên quan trực tiếp tới phân hệ. V33 tạo `booking_chat_sessions`. V47 mở rộng bảng phiên, thêm khóa duy nhất trên `pets(owner_id, id)` và tạo bốn bảng gợi ý.

Trong các bảng từ điển sau, cột **Cho NULL** cho biết cột có thể để trống. PK là khóa chính, FK là khóa ngoại, U là ràng buộc duy nhất và I là chỉ mục duy nhất. Ký hiệu cùng số trong **cùng một bảng** chỉ các cột cùng tham gia một ràng buộc ghép. Dấu “—” nghĩa là không có khóa hoặc kiểm tra bổ sung ở vị trí đó. Giá trị mặc định ghi ở cột cuối.

**Quy ước kiểm tra chung**

- **Tập dịch vụ** là mảng UUID một chiều gồm 1–6 phần tử. Độ dài phải bằng độ dài kết quả `recommendation_service_set`, hàm loại NULL, loại trùng và sắp mã tăng dần. Phép kiểm tra này loại phần tử NULL và mã trùng, vẫn cho phép nhiều thứ tự đầu vào. PostgreSQL không gắn FK riêng cho từng phần tử. Backend kiểm tra hiệu lực của dịch vụ khi sinh gợi ý.
- **Bộ trọng số** có ba giá trị trong đoạn [0, 1]. Độ lệch tuyệt đối giữa tổng ba giá trị và 1 tối đa `1e-9`. Quy tắc áp dụng riêng cho `ck_rec_weights`, `ck_pref_weights`, `ck_feedback_before` và `ck_feedback_after`.
- **Tiền hợp lệ** ở các cột giá, tiết kiệm và cực tiểu có giá trị từ 0 đến dưới dương vô cùng, tuân theo miền `NUMERIC(15,2)`. Ngân sách còn có trần riêng. Đơn vị giá trong tài liệu là đồng, thời lượng là phút. `TIMESTAMPTZ` biểu diễn một thời điểm, khi đọc cần chú ý múi giờ hiển thị của phiên SQL.

### 5.2. Yêu cầu gợi ý

Mỗi dòng `recommendation_requests` tương ứng một lần tính có theo dõi. Một lượt chat có thể chứa nhiều dòng.

| Cột | Kiểu PostgreSQL | Cho NULL | Khóa | Kiểm tra và ý nghĩa |
|---|---|---|---|---|
| `id` | UUID | Không | PK, U2 | Mã gợi ý, mặc định `gen_random_uuid()` |
| `customer_id` | UUID | Không | FK1, FK2, FK3, U1, U2 | Khách đã xác thực |
| `pet_id` | UUID | Không | FK2, U2 | Thú cưng thuộc khách |
| `conversation_id` | UUID | Có | FK3 | Phiên nguồn của gợi ý chat |
| `request_key` | VARCHAR(100) | Không | U1 | Khác chuỗi rỗng sau `btrim`, định danh trong phạm vi khách |
| `call_no` | SMALLINT | Không | U1 | Từ 0, mặc định 0, số thứ tự lần gọi trong lượt |
| `request_hash` | BYTEA | Không | — | Đúng 32 byte, dấu băm nội dung chuẩn hóa |
| `source` | VARCHAR(20) | Không | — | `DIRECT`, `CHAT_RULE` hoặc `CHAT_AGENT` |
| `model_version` | VARCHAR(32) | Không | — | Phiên bản thuật toán, theo `ck_rec_mode` |
| `ranking_mode` | VARCHAR(24) | Không | — | Nhánh định tuyến, theo `ck_rec_mode` |
| `priority` | VARCHAR(24) | Có | — | Nếu có, một trong ba tiêu chí. Bắt buộc ở `EXPLICIT_PRIORITY` |
| `service_ids` | UUID[] | Không | — | Tập dịch vụ lẻ khách yêu cầu |
| `budget` | NUMERIC(15,2) | Có | — | Từ 0 đến 1.000.000.000, NULL khi chưa giới hạn giá |
| `max_duration_minutes` | SMALLINT | Không | — | Từ 15 đến 210, mặc định 210 |
| `baseline_price` | NUMERIC(15,2) | Không | — | Tiền hợp lệ, tổng giá nếu đặt riêng |
| `baseline_duration` | SMALLINT | Không | — | Lớn hơn 0, thời lượng đặt riêng |
| `candidate_count` | INTEGER | Không | — | Từ 0, số ứng viên hợp lệ trước khi lấy Top 3 |
| `min_price` | NUMERIC(15,2) | Có | — | Giá nhỏ nhất trong tập hợp lệ, theo `ck_rec_minima` |
| `min_duration` | SMALLINT | Có | — | Thời lượng nhỏ nhất trong tập hợp lệ, theo `ck_rec_minima` |
| `w_price` | NUMERIC | Không | — | Trọng số giá đã dùng, thuộc bộ `ck_rec_weights` |
| `w_duration` | NUMERIC | Không | — | Trọng số thời lượng đã dùng, cùng bộ |
| `w_history` | NUMERIC | Không | — | Trọng số lịch sử đã dùng, cùng bộ |
| `profile_revision` | BIGINT | Không | — | Từ 0, mặc định 0, phiên bản hồ sơ khi định tuyến |
| `engine_snapshot` | JSONB | Không | — | Đối tượng JSON, bản chụp kết quả đã kiểm chứng |
| `message` | TEXT | Không | — | Thông báo gửi cùng kết quả |
| `generated_at` | TIMESTAMPTZ | Không | — | Thời điểm sinh, mặc định `now()` |

| Ký hiệu | Ràng buộc |
|---|---|
| FK1 | `customer_id` tham chiếu `users(id)` |
| FK2 | `fk_rec_pet` ghép `(customer_id, pet_id)` đến `pets(owner_id, id)` |
| FK3 | `fk_rec_chat` ghép `(customer_id, conversation_id)` đến `booking_chat_sessions(customer_id, id)`. Khi dòng phiên bị xóa, chỉ `conversation_id` được đặt NULL |
| U1 | `uq_rec_retry` trên `(customer_id, request_key, call_no)` |
| U2 | `uq_rec_scope` trên `(id, customer_id, pet_id)` để phản hồi tham chiếu đúng phạm vi |

`ck_rec_mode` chỉ chấp nhận `knowledge-based-v1` với `COLD_START`, `FEATURE_DISABLED`, `MIXED_V1` hoặc `INVALID_PROFILE` và `adaptive-v2` với `ADAPTIVE` hoặc `EXPLICIT_PRIORITY`. Tập tiêu chí là `LOW_PRICE`, `SHORT_DURATION`, `FAMILIAR_SERVICE`. Có giá trị `priority` chỉ cho biết yêu cầu có ưu tiên. Cần đọc thêm `ranking_mode` để biết ưu tiên có được áp dụng hay không.

Theo `ck_rec_minima`, khi số ứng viên bằng 0, cả hai cực tiểu phải NULL. Khi có ứng viên, cả hai phải có giá trị, giá là tiền hợp lệ không vượt ngân sách nếu có và thời lượng trong khoảng từ 1 đến giới hạn yêu cầu. Hai cực tiểu có thể thuộc hai phương án khác nhau, kể cả phương án không lọt Top 3.

`idx_rec_history` hỗ trợ tra cứu theo khách, thú cưng và thời gian sinh giảm dần. `idx_rec_model` dùng phiên bản mô hình và thời gian sinh giảm dần. `idx_rec_chat` chỉ lập chỉ mục các dòng có mã phiên.

### 5.3. Phương án và các mốc tương tác

`recommendation_options` lưu tối đa ba dòng cho mỗi yêu cầu, theo thứ hạng đã sinh. Số dòng mong đợi bằng giá trị nhỏ hơn giữa 3 và `candidate_count`. Java kiểm tra điều kiện về số lượng này khi ghi.

| Cột | Kiểu PostgreSQL | Cho NULL | Khóa | Kiểm tra và ý nghĩa |
|---|---|---|---|---|
| `id` | UUID | Không | PK, U4 | Mã phương án cụ thể, mặc định `gen_random_uuid()` |
| `recommendation_id` | UUID | Không | FK1, U1–U4, I1, I2 | Mã yêu cầu chứa phương án |
| `plan_id` | UUID | Không | U3 | Mã xác định theo tập dịch vụ, dùng nhận diện thẻ PLAN |
| `service_ids` | UUID[] | Không | I1 | Tập dịch vụ của phương án, có thể gồm combo |
| `items_snapshot` | JSONB | Không | — | `ck_rec_items` yêu cầu mảng các đối tượng, số phần tử bằng độ dài `service_ids` |
| `generated_rank` | SMALLINT | Không | U1 | Hạng khi sinh từ 1 đến 3 |
| `offered_rank` | SMALLINT | Có | U2 | Hạng khi gửi từ 1 đến 3 nếu có |
| `total_price` | NUMERIC(15,2) | Không | — | Tiền hợp lệ, giá cả phương án |
| `duration_minutes` | SMALLINT | Không | — | Từ 1 đến 210, tổng thời lượng |
| `savings` | NUMERIC(15,2) | Không | — | Tiền hợp lệ, phần tiết kiệm so với mức tham chiếu |
| `feature_price` | NUMERIC | Không | — | Trong [0, 1], đặc trưng giá P |
| `feature_duration` | NUMERIC | Không | — | Trong [0, 1], đặc trưng thời lượng T |
| `feature_history` | NUMERIC | Không | — | Trong [0, 1], đặc trưng lịch sử H |
| `raw_score` | NUMERIC | Không | — | Trong [0, 1], điểm thô dùng xếp hạng V2, dùng chẩn đoán ở V1 |
| `score` | NUMERIC(6,2) | Không | — | Từ 0 đến 100, điểm hiển thị |
| `component_scores` | JSONB | Không | — | Đối tượng JSON chứa các điểm thành phần |
| `reasons` | TEXT[] | Không | — | `ck_rec_reasons` yêu cầu mảng một chiều có phần tử và không chứa NULL, giải thích từ hệ thống |
| `extra_services` | TEXT[] | Không | — | `ck_rec_extras` cho phép mảng rỗng hoặc một chiều không chứa NULL, mặc định `'{}'`, dịch vụ kèm thêm |
| `displayed_at` | TIMESTAMPTZ | Có | — | Lần đầu hệ thống ghi nhận hiển thị |
| `selected_at` | TIMESTAMPTZ | Có | I2 | Lần đầu ghi nhận chọn chính thức, mốc xét hạn phản hồi |

| Ký hiệu | Ràng buộc |
|---|---|
| FK1 | `recommendation_id` tham chiếu `recommendation_requests(id)` |
| U1 | `uq_rec_generated_rank` trên `(recommendation_id, generated_rank)` |
| U2 | `uq_rec_offered_rank` trên `(recommendation_id, offered_rank)`. Nhiều dòng chưa gửi có thể cùng để NULL |
| U3 | `uq_rec_plan` trên `(recommendation_id, plan_id)` |
| U4 | `uq_rec_option` trên `(recommendation_id, id)`, là đích tham chiếu của phản hồi |
| I1 | `uq_rec_service_set` trên `(recommendation_id, recommendation_service_set(service_ids))` loại các hoán vị trùng |
| I2 | `uq_rec_selected` trên `recommendation_id` với điều kiện `selected_at IS NOT NULL` |

`ck_rec_offered` đòi hỏi cả hai thời điểm tương tác đều NULL nếu `offered_rank` là NULL. Một phương án đã gửi có thể được chọn mà không có `displayed_at`. Chỉ mục duy nhất có điều kiện I2 cho phép nhiều phương án chưa chọn và tối đa một phương án đã chọn trong một yêu cầu. `ChatRecommendations.planId` sắp danh sách UUID theo thứ tự của Java, nối chuỗi bằng dấu phẩy rồi gọi `UUID.nameUUIDFromBytes` trên dữ liệu UTF-8. Cùng một gói ở yêu cầu khác có thể có cùng `plan_id` nhưng sẽ có `id` riêng.

`items_snapshot` giữ mã, tên, giá và thời lượng khi xếp hạng. `RecommendationTrackingService.engineSnapshot` lưu các trường đã kiểm tra như mức tham chiếu, cực tiểu, nhu cầu và phương án cùng điểm. Bản chụp này đủ để trình bày lại phần gợi ý, không lưu toàn bộ HTTP, tập danh mục đầu vào hoặc tất cả ứng viên bị loại. Khi sang bước đặt lịch, ứng dụng vẫn phải kiểm tra lại giá và tình trạng hiện tại.

### 5.4. Hồ sơ sở thích

`recommendation_preferences` có tối đa một dòng cho mỗi cặp khách hàng và thú cưng.

| Cột | Kiểu PostgreSQL | Cho NULL | Khóa | Kiểm tra và ý nghĩa |
|---|---|---|---|---|
| `customer_id` | UUID | Không | PK, FK1, FK2 | Chủ hồ sơ |
| `pet_id` | UUID | Không | PK, FK2 | Thú cưng được cá nhân hóa |
| `w_price` | NUMERIC | Không | — | Trọng số giá thuộc `ck_pref_weights`, mặc định `35::NUMERIC(36,34) / 60` |
| `w_duration` | NUMERIC | Không | — | Trọng số phút cùng bộ, mặc định `15::NUMERIC(36,34) / 60` |
| `w_history` | NUMERIC | Không | — | Trọng số lịch sử cùng bộ, mặc định `10::NUMERIC(36,34) / 60` |
| `feedback_count` | BIGINT | Không | — | Từ 0, mặc định 0, số cập nhật đã chấp nhận |
| `created_at` | TIMESTAMPTZ | Không | — | Lúc tạo hồ sơ, mặc định `now()` |
| `updated_at` | TIMESTAMPTZ | Không | — | Lúc cập nhật, mặc định `now()`, lệnh cập nhật dùng `clock_timestamp()` |

PK ghép `(customer_id, pet_id)`. FK1 tham chiếu `users(id)`. FK2 là `fk_pref_pet` tham chiếu cùng lúc `pets(owner_id, id)`. Việc đổi thú cưng đổi khóa tra cứu kể cả khi tài khoản giữ nguyên. Các cột trọng số dùng `NUMERIC` không khai báo số chữ số cố định. Phép ép kiểu `NUMERIC(36,34)` chỉ xuất hiện trong biểu thức mặc định. Khi khởi tạo bằng `getOrCreateForUpdate`, Java truyền rõ giá trị từ `Weights.defaults()`.

### 5.5. Lịch sử phản hồi

`recommendation_feedback` ghi một lần học đã chấp nhận. Các trường `before_*` lấy từ hồ sơ hiện hành dưới khóa, còn `after_*` chứa kết quả EMA tương ứng.

| Cột | Kiểu PostgreSQL | Cho NULL | Khóa | Kiểm tra và ý nghĩa |
|---|---|---|---|---|
| `recommendation_id` | UUID | Không | PK, FK1, FK2 | Một phản hồi tối đa cho mỗi yêu cầu |
| `option_id` | UUID | Không | FK2 | Phương án khách giải thích |
| `customer_id` | UUID | Không | FK1, FK3, U1 | Khách gửi phản hồi |
| `pet_id` | UUID | Không | FK1, FK3, U1 | Thú cưng của hồ sơ được cập nhật |
| `reasons` | TEXT[] | Không | — | Một trong bảy mảng chuẩn của `ck_feedback_reasons` |
| `alpha` | NUMERIC | Không | — | Lớn hơn 0 và không quá 1, mặc định 0,1 |
| `before_price` | NUMERIC | Không | — | Trọng số giá trước học, thuộc `ck_feedback_before` |
| `before_duration` | NUMERIC | Không | — | Trọng số phút trước học, cùng bộ |
| `before_history` | NUMERIC | Không | — | Trọng số lịch sử trước học, cùng bộ |
| `after_price` | NUMERIC | Không | — | Trọng số giá sau học, thuộc `ck_feedback_after` |
| `after_duration` | NUMERIC | Không | — | Trọng số phút sau học, cùng bộ |
| `after_history` | NUMERIC | Không | — | Trọng số lịch sử sau học, cùng bộ |
| `profile_revision` | BIGINT | Không | U1 | Từ 1, phiên bản mới sau lần học |
| `created_at` | TIMESTAMPTZ | Không | — | Thời điểm chấp nhận, mặc định `now()`, Java truyền thời điểm kiểm tra lần cuối |

| Ký hiệu | Ràng buộc |
|---|---|
| FK1 | `fk_feedback_request` ghép `(recommendation_id, customer_id, pet_id)` đến `recommendation_requests(id, customer_id, pet_id)` |
| FK2 | `fk_feedback_option` ghép `(recommendation_id, option_id)` đến `recommendation_options(recommendation_id, id)` |
| FK3 | `fk_feedback_profile` ghép `(customer_id, pet_id)` đến `recommendation_preferences(customer_id, pet_id)` |
| U1 | `uq_feedback_revision` trên `(customer_id, pet_id, profile_revision)` |

`idx_feedback_history` sắp theo khách, thú cưng và thời điểm tạo giảm dần. Nếu ký hiệu P là `LOW_PRICE`, D là `SHORT_DURATION` và H là `FAMILIAR_SERVICE` thì bảy mảng hợp lệ theo thứ tự chuẩn là [P], [D], [H], [P,D], [P,H], [D,H] và [P,D,H]. Đây là lý do khách nêu. Cột cùng tên ở bảng phương án lưu lời giải thích do hệ thống sinh.

**Ví dụ phân biệt phiên bản.** Hai yêu cầu cùng đọc hồ sơ ở phiên bản 4. Nếu cả hai lựa chọn nhận phản hồi hợp lệ, phản hồi nào lấy khóa hồ sơ trước có thể ghi phiên bản 5. Phản hồi còn lại sẽ tính trên hồ sơ 5 để ghi phiên bản 6. Cả hai dòng yêu cầu vẫn giữ `profile_revision = 4`. Trọng số trước học ở lần thứ hai vì vậy có thể khác trọng số dùng khi sinh gợi ý. Với ưu tiên tức thời, yêu cầu còn có thể dùng vectơ riêng hoàn toàn khác trọng số đang lưu.

### 5.6. Phiên Booking Chat

| Cột của `booking_chat_sessions` | Kiểu PostgreSQL | Cho NULL | Khóa | Kiểm tra và ý nghĩa |
|---|---|---|---|---|
| `id` | UUID | Không | PK, U1 | Mã cuộc trò chuyện do ứng dụng sinh |
| `customer_id` | UUID | Không | FK1, U1, I1 | Chủ phiên |
| `revision` | BIGINT | Không | — | Mặc định 0, tăng khi chốt lượt mới |
| `state` | TEXT | Không | — | Trạng thái tuần tự hóa dạng JSON, mặc định `'{}'` |
| `last_request_id` | VARCHAR(80) | Có | — | Mã lượt cuối đã xử lý |
| `last_response` | TEXT | Có | — | Phản hồi cuối đã tuần tự hóa |
| `confirmed_booking_id` | UUID | Có | FK2 | Mã lịch nếu đã xác nhận |
| `expires_at` | TIMESTAMPTZ | Không | — | Hạn phiên, `open` đặt bằng `now()` cộng 24 giờ |
| `updated_at` | TIMESTAMPTZ | Không | — | Mặc định `now()`, được cập nhật khi chốt lượt |
| `initial_request_id` | VARCHAR(80) | Có | I1 | V47, `ck_chat_initial_request` yêu cầu khác rỗng sau `btrim` nếu có |
| `last_request_hash` | BYTEA | Có | — | V47, `ck_chat_request_hash` yêu cầu đúng 32 byte nếu có |

FK1 tham chiếu `users(id)`. FK2 tham chiếu `bookings(id)`. U1 là `uq_chat_customer_id` trên `(customer_id, id)`. I1 là `uq_chat_initial_request` trên `(customer_id, initial_request_id)` khi mã mở phiên khác NULL. Chỉ mục `idx_booking_chat_customer` dùng `customer_id` và `expires_at`. Giữ hai cột mới có thể NULL cho phép tồn tại các phiên cũ. `revision` ở đây đếm lượt hội thoại, độc lập với số lần học. Hạn phiên tính từ khi mở, hạn gửi phản hồi tính từ thời điểm chọn.

### 5.7. Định danh, băm nội dung và gửi lại

`RecommendationRequestIdentity` tách khóa tìm kiếm khỏi dấu băm để phát hiện việc dùng lại một mã cho dữ liệu khác. `RequestHash` giữ 32 byte SHA-256 tính trên dữ liệu UTF-8, sao chép mảng khi nhận và khi đọc, so sánh theo nội dung. Dấu băm hỗ trợ đối chiếu yêu cầu. Quyền truy cập vẫn do Spring Security, phạm vi truy vấn và kiểm tra quyền sở hữu quyết định.

| Phạm vi | Khóa và quy tắc đối chiếu |
|---|---|
| DIRECT | `DIRECT:client:` nối `requestId`, `call_no = 0`. Nếu thiếu mã, máy chủ tạo `DIRECT:server:` nối UUID ngẫu nhiên. Hai lần gửi thiếu mã thường tạo hai yêu cầu độc lập. |
| CHAT_RULE hoặc CHAT_AGENT | Tên nguồn và dấu hai chấm nối biểu diễn hệ 16 của SHA-256 trên mảng JSON gồm 1, mã khách, mã phiên, mã lượt và nguồn. `call_no` bắt đầu từ 0 theo vị trí trong danh sách lần gọi đã chuẩn bị của lượt. |
| Nội dung gợi ý | JSON theo thứ tự `v` bằng 1, `source`, `petId`, `serviceIds` sắp theo chuỗi UUID, `budget` dạng chuỗi thập phân thường đã bỏ số 0 dư, `maxDurationMinutes` mặc định 210 và `priority`. Giá trị thiếu được ghi NULL ở các trường tùy chọn. Với chat, băm mảng gồm chuỗi JSON này và cờ `mixed`. |
| Phiên chat | `last_request_hash` băm kết quả `encode(request)` của toàn bộ đối tượng yêu cầu chat. `usedRequestIds` trong trạng thái lưu dấu băm mã lượt trước ở dạng Base64 URL không có ký tự đệm. |

`RecommendationTrackingService.findExisting` có thể phát lại kết quả theo khóa với nội dung khớp. Tra cứu trước khi gọi Python chưa giữ chỗ cho khóa. Tại bước ghi, `RecommendationTrackingRepository.save` dùng `ON CONFLICT ON CONSTRAINT uq_rec_retry DO NOTHING RETURNING *`. Nếu không chèn được, một câu lệnh mới đọc bản ghi thắng và so băm. Chỉ bên chèn thành công ghi các phương án. Hai lời gọi Python vẫn có thể diễn ra khi yêu cầu đồng thời, còn dữ liệu gợi ý chỉ được lưu một lần theo khóa.

`BookingChatService.open` xử lý cạnh tranh trên chỉ mục mở phiên, đọc lại mã phiên nếu đã có, rồi khóa dòng theo cả khách và mã phiên. `replay` kiểm tra hạn, mã lượt cuối và dấu băm để phát lại phản hồi sau khi làm mới trạng thái mời phản hồi. Mã cũ hơn, cùng mã nhưng nội dung khác hoặc phiên bản sai sẽ bị từ chối. Một phiên cũ thiếu dấu băm không thể xác thực lần gửi lại cuối. Khách vẫn có thể tiếp tục bằng mã mới và phiên bản hiện tại.

### 5.8. Khóa dòng và giới hạn bảo vệ

| Rủi ro | Cơ chế trong mã |
|---|---|
| Truy cập dữ liệu khách khác | Java lấy mã khách từ danh tính đã xác thực. Truy vấn yêu cầu, phương án và phiên giới hạn theo khách. `PetRepository.lockActiveOwnedPet` yêu cầu đúng chủ, thú cưng đang hoạt động và khóa `FOR SHARE`. Các khóa ngoại ghép giữ quan hệ nhất quán khi ghi. |
| Chọn hai phương án | `markSelected` khóa yêu cầu bằng `FOR UPDATE`, kiểm tra lần chọn trước và dùng `uq_rec_selected` làm ràng buộc cuối. Gửi lại đúng lựa chọn giữ mốc ban đầu. `markDisplayed` chỉ ghi khi chưa có thời điểm hiển thị. |
| Phản hồi trùng | Sau khóa chia sẻ thú cưng, `submitFeedback` khóa yêu cầu bằng `FOR UPDATE` và tra bản ghi cũ. PK trên `recommendation_id` và `insertIfAbsent` ngăn chèn hai lần. Chỉ bản ghi mới làm tăng `feedback_count`. |
| Mất cập nhật | `getOrCreateForUpdate` chèn hồ sơ nếu thiếu, sau đó đọc bằng `FOR UPDATE`. `updateWeights` yêu cầu số đếm mong đợi, phiên bản mới kế tiếp và khớp cả hai bộ trọng số với dòng phản hồi. Giao dịch thất bại nếu đối chiếu sai. |
| Học nhầm thú cưng | Hồ sơ được khóa theo cặp khách và thú cưng lấy từ yêu cầu đã lưu. FK ghép nối phản hồi với cùng yêu cầu, đúng phương án và đúng hồ sơ. |
| Ghi dở một lần học | Chèn phản hồi và cập nhật hồ sơ nằm trong cùng giao dịch Java. Nếu cập nhật hoặc đối chiếu cuối thất bại, giao dịch bị hủy. |

Các khóa ngoại không kiểm tra thay cho ứng dụng các điều kiện thời gian, cờ V2, hành vi thực sự trên màn hình, lựa chọn đúng luồng hay công thức EMA. Ví dụ FK của phản hồi chứng minh phương án thuộc yêu cầu. `RecommendationFeedbackService` còn phải đọc `offered_rank` và `selected_at` để xác định phương án đó đã được gửi và đã được chọn. Trình tự các giao dịch được minh họa trong [chương kiến trúc](#chuong-04).

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-06"></a>

## 06. Sinh phương án và xếp hạng V1, V2

### 6.1. Ký hiệu và miền quyết định

Gọi U là tập nhu cầu dịch vụ lẻ, L là tập ID dịch vụ đã hoàn thành của thú cưng và C là tập phương án hợp lệ. Với phương án i, ký hiệu Aᵢ là tập ID đặt trực tiếp, pᵢ là tổng giá niêm yết, tᵢ là tổng phút. Đặt pₘᵢₙ và tₘᵢₙ là hai giá trị nhỏ nhất trên **toàn bộ C**. Hai giá trị có thể thuộc hai phương án khác nhau. Khi C rỗng, hai cực tiểu để trống, không thực hiện phép chia.

`RecommendationService.catalog` lấy dịch vụ đang hoạt động, không yêu cầu bác sĩ và không bị bộ nhận diện lâm sàng loại. `PetService.careHistory` lọc mục dịch vụ hoàn thành theo đúng chủ và thú cưng. Danh mục gửi sang Python có ID thành phần gói và các ID được bao phủ mở rộng. Bộ sinh chỉ xét phương án mua lẻ và **tối đa một gói mỗi phương án**. Không liệt kê tích Descartes của nhiều gói.

#### Mã giả sinh ứng viên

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

#### Mã giả lọc ràng buộc cứng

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

### 6.2. Ba đặc trưng

| Ký hiệu | Công thức | Ý nghĩa |
|---|---|---|
| Pᵢ | 1 nếu pᵢ = 0, còn lại pₘᵢₙ / pᵢ | Phương án rẻ nhất đạt 1. Nếu có gói miễn phí thì mọi phương án có giá dương đạt 0 về giá |
| Tᵢ | tₘᵢₙ / tᵢ | Phương án nhanh nhất đạt 1. Số phút phải dương |
| Hᵢ | số phần tử của (Aᵢ ∩ L) chia cho số phần tử của Aᵢ | Tỷ lệ ID từng dùng. L rỗng thì Hᵢ = 0 |

Các đại lượng đều nằm trong [0, 1]. Nếu H bằng 0 cho mọi ứng viên, phần lịch sử không góp điểm. Hệ thống giữ nguyên trọng số, không tự chia phần dư cho hai tiêu chí còn lại. Nếu toàn bộ dịch vụ đều quen, H bằng 1 cho mọi phương án nên đóng góp này không phân biệt thứ tự.

### 6.3. V1 và phép làm tròn

**Score₁ = 40 + round₂(35P) + round₂(15T) + round₂(10H).**

40 điểm phản ánh đã đáp ứng đủ nhu cầu. Ba hệ số còn lại là giá trị cố định của `rank_v1`. Khi tính thành phần, mã nhân hệ số với tử trước khi chia. Hàm `rounded` dùng `Decimal(str(value)).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)` rồi chuyển sang số thực. Hàm gọi lại `rounded` khi cộng bốn trường để trả về và xếp hạng. Đường tính V1 dùng ngữ cảnh thập phân thông thường, Java đối chiếu bằng 28 chữ số cho các phép chia V1.

Chẳng hạn P = 5/6, T = 30/31, H = 0 cho 40 + 29,17 + 14,52 = **83,69**. Chỉ làm tròn ở cuối sẽ ra 83,68. `v1_diagnostics` có thể trả `rawScore` theo trọng số mặc định để lưu dấu vết. Khóa xếp hạng V1 vẫn là điểm đã làm tròn. Ca kiểm tra là `test_v1_rounds_components_independently_of_diagnostics`.

### 6.4. V2 và chính sách sai số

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

#### Mã giả xếp hạng thích nghi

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

### 6.5. Định tuyến ở Backend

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

### 6.6. Vì sao phải tính toàn tập trước khi lấy ba hạng đầu

Dữ liệu từ `logs/bao-cao-2.6.1.md`, `logs/bao-cao-2.6.md` và ca `outside_top3` trong [bảng ca biên](../experiments/adaptive-v2/edge_cases.csv). Không có lịch sử. Ba gói B, C, D đều chứa nhu cầu A và một dịch vụ bổ sung. Sau 10 phản hồi về thời gian, W = [0.203395756725, 0.738491169925, 0.05811307335].

| Phương án | Đồng | Phút | P | T | Điểm và hạng V1 | Điểm và hạng V2 |
|---|---:|---:|---:|---:|---|---|
| A | 100.000 | 60 | 1 | 1/2 | 82,50 · 1 | 74,36 · 2 |
| B | 110.000 | 60 | 10/11 | 1/2 | 79,32 · 2 | 73,25 · 3 |
| C | 120.000 | 60 | 5/6 | 1/2 | 76,67 · 3 | 72,32 · 4 |
| D | 200.000 | 30 | 1/2 | 1 | 72,50 · 4 | 90,41 · 1 |

Hạng tư mỗi cột được suy từ công thức và bảng toàn tập, API chỉ trả ba hạng đầu. D có S = 0,203395756725 × 0,5 + 0,738491169925 = 0,8401890482875. Cắt theo V1 trước sẽ làm mất D và thay tₘᵢₙ từ 30 thành 60. Khi đó cả tập lựa chọn lẫn thang chuẩn hóa đều sai.

### 6.7. Chi phí tính toán

Gọi N là số mục danh mục, E là tổng số liên kết thành phần và bao phủ, U₀ là số nhu cầu (tối đa 6), M là số phương án trước lọc (tối đa một cộng số gói), K là số hợp lệ, L₀ là số ID lịch sử. Xét phép toán thập phân có độ chính xác cố định và tra cứu bảng băm trung bình hằng số.

| Công đoạn | Thời gian | Bộ nhớ và lưu ý |
|---|---|---|
| Lập bảng tra, duyệt gói, sắp ID và lọc | O(N + E + M U₀ log(U₀ + 1)) | O(N + E + M U₀ + L₀) kể cả danh mục, lịch sử và danh sách trước lọc |
| Chấm và sắp V2 | O(L₀ + K U₀ log(U₀ + 1) + K log(K + 1) U₀) | O(L₀ + K U₀). Giữ toàn bộ dòng, có thể so đến U₀ ID khi hòa |
| V1 | Cùng bậc sắp xếp khi U₀ cố định, thêm chi phí dựng nội dung cho mọi ứng viên trước cắt | V1 tạo lời giải thích và danh sách mục cho cả K. V2 tạo `option` cho tối đa ba dòng |
| Lập danh sách dịch vụ thêm | Với gói có b thành phần và e liên kết phủ của các thành phần, duyệt O(b + e), thêm tối đa O(b log(b + 1)) để sắp tên | Tính riêng cho mỗi lần gọi `option`. Kích thước gói không bị đồng nhất với số nhu cầu |
| EMA | O(r) để đọc r lý do đầu vào, O(1) cho ba tọa độ sau chuẩn hóa | O(1) trạng thái tính. Bảng phản hồi tăng theo số lần học đã lưu |

Với số ID mỗi phương án bị chặn, riêng bước sắp xếp là O(K log K). Java còn sắp danh mục và dựng lại ứng viên trong `RecommendationValidator.validate`. Truy vấn dữ liệu, ghi dấu vết, truyền HTTP, phát sinh giải thích và chờ khóa không nằm trong ước lượng cho hàm xếp hạng thuần. [Kết quả đo](#chuong-09) tách các tầng này.

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-07"></a>

## 07. Học sở thích và ví dụ tính tay

### 7.1. Từ lý do đến vector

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

### 7.2. EMA, ảnh hưởng của α và hội tụ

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

### 7.3. Giao dịch phản hồi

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

### 7.4. Một phản hồi đổi thứ hạng như thế nào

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

### 7.5. Ba kiểm tra bổ sung

**Giá bằng 0.** Với W sau 10 lần chọn P, [0.854717316625, 0.087169610025, 0.05811307335], lịch sử rỗng, ba phương án lần lượt là (0 đồng, 90 phút), (100.000 đồng, 60 phút), (200.000 đồng, 30 phút). Khi pₘᵢₙ = 0, các cặp (P,T) là (1,1/3), (0,1/2), (0,1). Điểm tương ứng 93,03, 42,62 và 45,23. Hai phương án thu tiền chỉ còn phân biệt bằng phút trong ví dụ này. Xem bảng D ở `logs/bao-cao-2.6.1.md`.

**Dịch vụ quen.** Giữ W = [0.203395756725, 0.087169610025, 0.70943463325] sau 10 H. Dùng A giá 100.000 đồng trong 60 phút và B giá **200.000 đồng** trong 30 phút. Khi L rỗng, A đạt 54,82 và B đạt 51,33. Nếu L chứa đúng ID của B, H của B tăng từ 0 lên 1, S tăng từ 0,1888674883875 lên 0,8983021216375, B đạt 93,90 và vượt A. Đây là bộ giá khác mục 7.4. Xem bảng F của cùng báo cáo.

**Đổi sở thích trong 16 lượt.** Vẫn dùng cặp A và B ở ví dụ 200.000 đồng, lịch sử rỗng. Học 10 lần P rồi 6 lần D. Chênh lệch S của A trừ B bằng 0,5(wₚ − wₜ). Bảng đối chiếu [weights.csv](../experiments/adaptive-v2/weights.csv), kiểm thử `sixteenIndependentSelectionsLearnFromPriceThenDuration` và bảng C của Bước 2.6.1.

| Lần học | wₚ | wₜ | wₕ | A | B | Đầu bảng |
|---:|---:|---:|---:|---:|---:|---|
| 10 | 0,854717316625 | 0,087169610025 | 0,05811307335 | 93,90 | 70,87 | A |
| 15 | 0,50470202829389625 | 0,46098278302366225 | 0,0343151886824415 | 84,11 | 82,80 | A |
| 16 | 0,454231825464506625 | 0,514884504721296025 | 0,03088366981419735 | 82,70 | 84,52 | B |

Ở lần 16, trọng số thời lượng vượt trọng số giá. Thời điểm đổi hạng phụ thuộc cả độ chênh đặc trưng. Không suy ra quy tắc “sáu lần là đủ” cho mọi danh mục.

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-08"></a>

## 08. Hiện thực và tích hợp

### 8.1. Đường đi của một lượt DIRECT

Backend dùng Java 21 và Spring Boot 3.3.4 theo `services/backend/pom.xml`. Các lớp dưới đây thuộc `services/backend/src/main/java/com/petcare/platform/ai/`. Xét một lần hỏi có mã do khách cấp và ngân sách biểu diễn được với hai chữ số thập phân.

| Điểm xử lý | Dữ liệu được giữ hoặc kiểm tra | Điều cần tránh khi kiểm thử |
|---|---|---|
| `RecommendationController`, `RecommendationJson` | Đọc hợp đồng công khai, dùng danh tính đã xác thực | Không dùng quyền truy cập nội bộ thay tài khoản khách |
| `RecommendationWorkflow.recommend` | Kiểm tra thú cưng, phân biệt khóa cũ với yêu cầu mới. Tách giao dịch đọc và ghi | Phát lại khóa cũ sau khi học sẽ vẫn cho kết quả cũ |
| `RecommendationCore.prepare` | Dựng danh mục, lịch sử và chọn chế độ từ hồ sơ | Ưu tiên tức thời không vượt qua nhánh tắt cờ hoặc khởi đầu lạnh |
| `RecommendationCore.generate` | Gửi `includeDiagnostics=true`, phiên bản và trọng số cho V2 | Giữ đúng chuỗi thập phân ở giao diện Java–Python |
| `RecommendationClient.decode` | Kiểm tra phiên bản, trường danh sách, kiểu dữ liệu và chuỗi thập phân chẩn đoán | V1 nội bộ dùng `recommendations`, V2 nội bộ dùng `options` |
| `RecommendationValidator.validate` | Dựng lại tập khả thi, kiểm tra cực tiểu, số ứng viên, giá, phút, thành phần, thứ tự và giải thích | Không chỉ kiểm tra ba dòng đã nhận riêng lẻ |
| `recordGeneratedAndOffered` và `RecommendationCore.response` | Kiểm tra quyền lần hai dưới khóa, ghi và trả kết quả đã lưu theo hạng đề xuất | API công khai dùng `data.recommendations` cho cả hai phiên bản |

Lớp `RecommendationClient` giới hạn 3 giây cho kết nối và 5 giây cho đọc. Nếu gọi thất bại hoặc hợp đồng kết quả không đúng, DIRECT báo dịch vụ không khả dụng. Dữ liệu sai không được dùng để tạo lịch sử học. Vì Java kiểm tra cả nội dung giải thích, thay đổi câu chữ ở Python cũng cần được đánh giá qua kiểm thử hợp đồng.

**Ngoại lệ tương thích.** Khi ngân sách có hơn hai chữ số thập phân có nghĩa và không kèm `requestId` hay `priority`, `untrackedV1` gửi ngân sách dưới dạng chuỗi chính xác tới Python. Không cấp ID theo dõi, không nhận sự kiện học. Có trường mới trong trường hợp này sẽ gặp `INVALID_BUDGET_PRECISION`. Đây là lý do không thể giả định mọi phản hồi thành công của V1 đều có ID.

### 8.2. Phiên Booking Chat và Agent

`BookingChatService.turn` giữ giao dịch phiên. Với yêu cầu mở phiên đồng thời, `initial_request_id` giúp tìm lại phiên đã thắng. Một lượt gửi lại phải khớp mã và dấu băm nội dung gần nhất. Khách dùng mã mới để tiếp tục với phiên bản phiên phù hợp. Trả lại lượt cũ đã bị thay thế có thể gây chọn nhầm gói, vì thế ứng dụng tải phiên khi gặp xung đột.

`ChatRecommendationWorkflow.Turn.recommend` tính ưu tiên từ câu MESSAGE hiện tại, gán nguồn `CHAT_RULE` hoặc `CHAT_AGENT` và lấy số thứ tự từ danh sách lần gọi. Kết quả được giữ tạm cho đến khi biết thẻ nào sẽ xuất hiện. `serviceChoices` duyệt từ lần gần nhất, gộp theo ID phương án trong cùng ngữ cảnh thú cưng, ngân sách và thời lượng. `finish` ghi các lần sinh thành công, rồi đánh hạng đề xuất theo từng yêu cầu gợi ý. Một lần gọi trả tối đa ba kết quả, còn một lượt Agent có thể có nhiều lần gọi.

Công cụ `recommend_services` trong `ai/agent/main.py` đề nghị đối số. `BookingChatService.executeAgentTool` kiểm tra thú cưng, nhu cầu lẻ và giới hạn. `serviceProjection` giới hạn dữ liệu gửi lại cho mô hình. Agent không có công cụ phản hồi. Với câu hỏi kiến thức, `ask_care_knowledge` đi theo nhánh tư vấn. `ai/rag/main.py` có thể đối chiếu câu hỏi với danh mục hoặc dùng `_search`, `_build_context` và `_ask_groq`. Các phép đo thứ hạng ở Bước 3.0 không gọi các mô hình này.

**Giải thích.** `ChatRecommendationWorkflow.explanation` chỉ chạy cho hai chế độ V2. Hàm xét lần lượt đóng góp dương của dịch vụ quen, thời lượng ngắn nhất rồi giá thấp nhất. Một thẻ có thể không có lời giải thích cá nhân hóa. Thứ tự kiểm tra câu giải thích không cho biết tiêu chí nào có trọng số lớn nhất.

### 8.3. Chọn thẻ, tiếp tục đặt lịch và gửi phản hồi

`ChatPlan.resolve` đối chiếu lựa chọn với câu trả lời cuối. `ChatPlan.verify` kiểm tra dữ liệu đã lưu và danh mục hiện tại. Với thẻ có tracking, áp dụng dịch vụ và ghi `SELECTED` cùng giao dịch. Thao tác này đưa khách sang các bước tiếp theo của Booking. Tạo lịch đòi hỏi quy trình xác nhận bản nháp riêng. Các thao tác phản hồi không gọi dịch vụ thanh toán.

![Thẻ V1 trong Booking Chat trước khi học](screenshots/01-truoc-phan-hoi.png)

*Hình 8.1. Khách thử nghiệm hỏi dưỡng mượt. Dịch vụ riêng đứng trước gói nhanh. Nguồn gồm ảnh Chromium Bước 2.9 và kịch bản `web/tests/recommendation.browser.mjs`.*

![Lý do thời gian ngắn sau khi khách chọn gói](screenshots/02-phan-hoi.png)

*Hình 8.2. Lời mời nêu lý do cùng xuất hiện với câu hỏi chọn ngày. Khách có thể bỏ qua mà vẫn tiếp tục đặt lịch. Nguồn ảnh thử nghiệm Web Bước 2.9.*

`RecommendationInteractions.record` xử lý sự kiện hiển thị và chọn DIRECT. Web dùng PLAN cho Chat, không gửi thêm `SELECTED` qua endpoint sự kiện. `RecommendationInteractions.submit` chuyển riêng phản hồi tới dịch vụ học. [Xác nhận trên giao diện](screenshots/03-da-ghi-nhan.png) là bằng chứng về thông báo cho khách. Kiểm tra số lần học cần đối chiếu kết quả API hoặc truy vấn hồ sơ thử.

![Thứ tự V2 sau phản hồi về thời lượng](screenshots/04-ca-nhan-hoa.png)

*Hình 8.3. Cùng giới hạn nhưng Gói siêu tốc lên đầu trong lượt mới. Lời giải thích được dựng từ giá và phút đã kiểm chứng. Nguồn ảnh thử nghiệm Web Bước 2.9.*

### 8.4. Khác biệt giữa các kênh

| Kênh | Cơ chế đã có | Giới hạn |
|---|---|---|
| Web React, Vite | `BookingChat.jsx` áp dụng phiên. `RecommendationCard.jsx` giữ nguyên thứ tự. `recommendation.js` kiểm tra bộ ID và ánh xạ bốn thao tác ưu tiên thành MESSAGE | Có hàm `clinicApi.recommendServices`, chưa có màn hình DIRECT riêng. Nút ưu tiên cần một nhóm thẻ dịch vụ nhất quán ở ADVICE |
| Web, theo dõi | `useRecommendationExposure.js` dùng IntersectionObserver, kiểm tra vùng cuộn, trạng thái tab, diện tích và điểm giữa phần nhìn thấy | Mốc 50% có xét chiều cao khả dụng cho thẻ dài. Tối đa ba lần gửi cho một khóa trong phạm vi bộ đếm, lưu 12 xác nhận gần nhất theo tài khoản |
| Web, phản hồi | `useRecommendationFeedback.js` và `RecommendationFeedback.jsx` quản lý gửi, thử lại, bỏ qua. `mergePrompts` ghép nhắc hiện tại với lời mời còn hạn | Lý do chưa gửi ở bộ nhớ. Máy chủ quyết định thời hạn. Lỗi tạm thời cho thử lại độc lập với đặt lịch |
| Mobile Expo, React Native | `mobile/app/(customer)/chat.js` gửi PLAN bằng `choiceId`, có lấy lại phiên sau xung đột | Tương thích luồng chọn cũ. Chưa cung cấp giao diện học tương đương Web hoặc bằng chứng thao tác V2 trên thiết bị thật |
| Sản phẩm | `ProductRecommendationService` và `ai/recommendation/products.py` lọc tình trạng bán, loài, giá, danh mục, nhãn và khoảng cân nặng khi cần | Có hợp đồng và xếp hạng riêng. Sản phẩm không tham gia vector EMA dịch vụ |

### 8.5. Cách đọc bằng chứng tích hợp

Trong Bước 2.7, kiểm thử dùng HTTP đến Java và FastAPI trên máy cục bộ với PostgreSQL thử. Bước 2.8 bổ sung HTTP đến Agent nhưng thay hàm gọi nhà cung cấp bằng phản hồi dựng sẵn. Bước 2.9 bổ sung Chromium chạy Web thật với một kịch bản tích hợp. Các ca tạo lỗi ở trình duyệt bổ sung phạm vi cho thử lại và phục hồi. Bước 3.0 so sánh thuật toán bằng dữ liệu tổng hợp. Không thể lấy số lượt xếp hạng làm số lượt đặt lịch kiểm thử.

Bản đồ phương thức và kiểm thử có tại [ma trận truy vết](#chuong-14). Chi tiết thao tác có tại [hướng dẫn demo](#chuong-11) và [tài liệu API](#chuong-13).

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-09"></a>

## 09. Thực nghiệm và đánh giá

**Câu hỏi chính.** Khi một khách hàng liên tục cho biết cùng một lý do lựa chọn, hệ thống có đưa phương án tối ưu theo lý do đó lên đầu danh sách thường xuyên hơn không?

Trong 90 tình huống tổng hợp, sau 10 phản hồi nhất quán với α = 0,10, số tình huống đạt mục tiêu ở hạng nhất tăng từ **56 lên 86**, tương ứng **+33,33 điểm phần trăm**. Trong 69 tình huống chỉ có một đáp án tối ưu, số đạt tăng từ **44 lên 65**. Phân tích thứ hai được bổ sung sau thực nghiệm. Cả hai kết quả đo mức khớp với tiêu chí mô phỏng. Cần nghiên cứu người dùng để biết khách có chấp nhận phương án đó hay không.

[Thiết kế Bước 3.0](../experiments/adaptive-v2/experiment_protocol.md) · [Báo cáo thực nghiệm gốc](../experiments/adaptive-v2/evaluation_report.md) · [Bảng điều khiển ngoại tuyến](../experiments/adaptive-v2/index.html) · [Tổng hợp máy đọc được](../experiments/adaptive-v2/summary.json)

### 9.1. Thiết kế so sánh ghép cặp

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

### 9.2. Chỉ số và quy ước tính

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

### 9.3. Kết quả chính tại α = 0,10

V1 giữ nguyên HR@1 = 56/90 (62,22%), HR@3 = 82/90 (91,11%), MRR@3 = 0,7537 và NDCG@3 = 0,8243. Bảng sau ghi các kết quả V2 so với nền cố định đó. Tỷ lệ được trình bày đến hai chữ số thập phân, MRR và NDCG đến bốn chữ số. Chênh lệch tính từ số gốc trước khi làm tròn.

| n | HR@1 V2 | HR@3 V2 | MRR@3 V2 | NDCG@3 V2 | Chênh HR@1 (điểm phần trăm) |
|---:|---:|---:|---:|---:|---:|
| 0 | 62,22% | 91,11% | 0,7537 | 0,8243 | 0,00 |
| 1 | 67,78% | 95,56% | 0,8037 | 0,8616 | +5,56 |
| 3 | 81,11% | 97,78% | 0,8815 | 0,9159 | +18,89 |
| 5 | 88,89% | 98,89% | 0,9352 | 0,9462 | +26,67 |
| 10 | **95,56%** | **100,00%** | **0,9759** | **0,9822** | **+33,33** |

#### Hình 9.1. Tỷ lệ đúng ở hạng nhất

![HR@1 qua năm mốc phản hồi](../experiments/adaptive-v2/charts/01-hr1.svg)

Nguồn nội bộ [metrics_by_feedback.csv](../experiments/adaptive-v2/metrics_by_feedback.csv). Sau một phản hồi đã có thêm 5 tình huống đúng, sau 10 phản hồi thêm 30. EMA tăng dần trọng số của chính tiêu chí gán nhãn. Chỉ có năm mốc quan sát, không thể kết luận mọi phản hồi trung gian đều làm tăng HR@1.

#### Hình 9.2. Khả năng tìm thấy mục tiêu trong ba hạng đầu

![HR@3 của V1 và V2](../experiments/adaptive-v2/charts/02-hr3.svg)

Nguồn nội bộ [metrics_by_feedback.csv](../experiments/adaptive-v2/metrics_by_feedback.csv) và [raw_results.csv](../experiments/adaptive-v2/raw_results.csv). Tại n = 10, cả tám tình huống V1 trượt Top 3 đều tìm được mục tiêu với V2. V2 xét toàn bộ ứng viên hợp lệ trước khi cắt danh sách. HR@3 đạt 90/90 vẫn cho phép bốn tình huống có hạng nhất sai, vì chỉ cần một trong ba kết quả phù hợp.

#### Hình 9.3. Thứ hạng nghịch đảo trung bình

![MRR@3 qua năm mốc](../experiments/adaptive-v2/charts/03-mrr3.svg)

Nguồn nội bộ [metrics_by_feedback.csv](../experiments/adaptive-v2/metrics_by_feedback.csv). Tại n = 10, số tình huống có hạng mục tiêu lần lượt là 1, 2, 3 và ngoài Top 3 bằng (56, 19, 7, 8) với V1 và (86, 3, 1, 0) với V2. Có thể kiểm tra trực tiếp MRR@3 V2 bằng (86 + 3/2 + 1/3) / 90 ≈ 0,9759. MRR chỉ xét mục tiêu đầu tiên. NDCG còn phản ánh chất lượng phần còn lại của danh sách.

#### Hình 9.4. Chênh lệch giữa ba nhóm sở thích

![HR@1 theo nhóm sau 10 phản hồi](../experiments/adaptive-v2/charts/04-nhom.svg)

Nguồn nội bộ [metrics_by_profile.csv](../experiments/adaptive-v2/metrics_by_profile.csv). Mỗi hàng có 30 tình huống, n = 10.

| Nhóm | Đúng hạng nhất V1 → V2 | HR@1 V1 → V2 | Chênh (điểm phần trăm) | HR@3 V1 → V2 |
|---|---|---|---:|---|
| Giá | 26 → 28 | 86,67% → 93,33% | +6,67 | 100,00% → 100,00% |
| Thời gian | 20 → 28 | 66,67% → 93,33% | +26,67 | 90,00% → 100,00% |
| Quen thuộc | 10 → 30 | 33,33% → 100,00% | +66,67 | 83,33% → 100,00% |

V1 dành hệ số lớn nhất cho giá nên dư địa tăng của nhóm P chỉ còn 4 trường hợp. Nhóm H đóng góp 20/30 trường hợp mới đúng. Nhóm này có lịch sử phân biệt được phương án và 14 tình huống có nhiều đáp án. Mục 9.9 tách riêng ảnh hưởng của cách chấp nhận đồng hạng.

### 9.4. Hệ số học và chuyển sở thích

#### Hình 9.5. Tác động của α đến tốc độ cải thiện HR@1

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

#### Hình 9.6. Trọng số khi chuyển từ ưu tiên giá sang thời lượng

![Chuỗi 10 phản hồi về giá rồi 10 phản hồi về thời lượng](../experiments/adaptive-v2/charts/06-trong-so.svg)

Nguồn nội bộ [weights.csv](../experiments/adaptive-v2/weights.csv), lọc `alpha=0.10`, `old=LOW_PRICE` và `new=SHORT_DURATION`. Tại lần cập nhật 15, trọng số giá 0,504702 vẫn lớn hơn trọng số thời lượng 0,460983. Tại lần 16, hai trọng số lần lượt là 0,454232 và 0,514885. Sáu phản hồi mới đủ đảo tương quan hai trọng số, nhưng mức chênh giá và phút giữa phương án vẫn quyết định khi nào Top 1 đổi.

#### Hình 9.7. Kết quả theo sáu hướng chuyển sở thích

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

### 9.5. Phản hồi nhiễu và tín hiệu đa tiêu chí

#### Hình 9.8. HR@1 khi thay ngẫu nhiên lý do phản hồi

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

### 9.6. Hiệu năng cục bộ

#### Hình 9.9. Thời gian trung bình theo kích thước danh mục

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

### 9.7. So sánh theo cặp và độ bất định

#### Hình 9.10. Số tình huống có RR@3 tốt hơn, bằng hoặc kém V1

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

### 9.8. Kiểm tra ràng buộc và bốn trường hợp trượt hạng nhất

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

### 9.9. Phân tích độ nhạy bổ sung sau thực nghiệm về đồng hạng

**Phân tích này được đặt ra sau khi xem kết quả Bước 3.0.** Giao thức ban đầu chấp nhận mọi phương án đồng hạng tối ưu. Câu hỏi bổ sung là mức cải thiện còn bao nhiêu khi chỉ xét các tình huống có đúng một đáp án. Phân tầng theo số phương án đạt **nhãn 3** trong toàn bộ tập hợp lệ, độc lập với việc hai phương án có cùng điểm hiển thị hay không. Giữ nguyên nhãn, thứ hạng, α = 0,10 và n = 10 của 90 tình huống.

| Tập phân tích | Số tình huống | HR@1 V1 | HR@1 V2 | Chênh (điểm phần trăm) |
|---|---:|---:|---:|---:|
| Đúng một mục tiêu | 69 | 44/69 = 63,77% | 65/69 = 94,20% | **+30,43** |
| Nhiều mục tiêu đồng hạng | 21 | 12/21 = 57,14% | 21/21 = 100,00% | **+42,86** |
| Toàn mẫu ban đầu | 90 | 56/90 = 62,22% | 86/90 = 95,56% | **+33,33** |

#### Hình 9.11. HR@1 theo số mục tiêu

![Số đạt và tỷ lệ theo hai tầng, đối chiếu toàn mẫu](analysis/tie_sensitivity.svg)

Nguồn nội bộ [bảng phân tích bổ sung](analysis/tie_sensitivity.csv), tính từ [scenarios.csv](../experiments/adaptive-v2/scenarios.csv), [candidates.csv](../experiments/adaptive-v2/candidates.csv) và [raw_results.csv](../experiments/adaptive-v2/raw_results.csv). Trong 21 tình huống đồng hạng, lần lượt có 13, 5, 2 và 1 tình huống với 2, 3, 4 và 5 mục tiêu.

| Nhóm | Tình huống đồng hạng | Đúng hạng 1 ở tầng một mục tiêu, V1 → V2 | Đúng hạng 1 ở tầng đồng hạng, V1 → V2 |
|---|---:|---|---|
| `LOW_PRICE` | 2/30 | 24/28 → 26/28 | 2/2 → 2/2 |
| `SHORT_DURATION` | 5/30 | 16/25 → 23/25 | 4/5 → 5/5 |
| `FAMILIAR_SERVICE` | 14/30 | 4/16 → 16/16 | 6/14 → 14/14 |

**Diễn giải.** Ở tầng một mục tiêu, chênh lệch chính xác là 100 × (65 − 44) / 69 ≈ 30,43 điểm phần trăm. Riêng nhóm H, cả 16 tình huống có đáp án duy nhất đều đạt hạng nhất với V2. Như vậy, ngay cả khi loại ảnh hưởng trực tiếp của việc chấp nhận nhiều đáp án, vẫn quan sát được mức tăng. Hai tầng có tỷ trọng H khác nhau (16/69 và 14/21), đồng thời khác danh mục và độ khó. Không thể quy phần chênh lệch giữa hai mức tăng cho riêng số mục tiêu. Bốn trường hợp trượt hạng nhất đều thuộc tầng một mục tiêu. Kết quả chính vẫn dùng đủ 90 tình huống.

### 9.10. Đối chiếu và tái hiện ngoại tuyến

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

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-10"></a>

## 10. Kết luận, hạn chế và hướng nghiên cứu

### 10.1. Kết luận theo câu hỏi nghiên cứu

Trong mô hình khảo sát, tri thức về dịch vụ quyết định phương án nào được so sánh. Phản hồi của khách quyết định cách thay đổi tầm quan trọng tương đối của ba tiêu chí. Cách tách hai bước cho phép giải thích trường hợp đổi hạng và kiểm tra lại nguyên nhân bằng dữ liệu đã lưu.

| Câu hỏi | Kết quả quan sát | Giới hạn kết luận |
|---|---|---|
| Giữ được ràng buộc hay không? | Không phát hiện vi phạm trong 2.700 phương án trả về ở 900 lượt chính | Chỉ xét các điều kiện được kiểm tra trên dữ liệu sinh, có lặp phương án giữa các mốc |
| Học có cải thiện thứ hạng? | Với 10 phản hồi nhất quán, α = 0,10, HR@1 tăng 33,33 điểm phần trăm, MRR@3 từ 0,7537 lên 0,9759 | Mục tiêu mô phỏng được xác định theo đúng một tiêu chí |
| Có thích nghi khi sở thích đổi? | Trong 108 cặp chưa đúng ngay khi đổi, 95 cặp đạt hạng nhất trong 10 tín hiệu mới | 13 cặp chưa đạt. Quan sát dừng ở mốc 10 |
| Tích hợp có giữ được ranh giới nghiệp vụ? | Kiểm thử riêng quyền sở hữu, trùng phản hồi, hoàn tác, chọn PLAN và tiếp tục đặt lịch | Chưa có kiểm chứng tải thực, thiết bị thật hoặc nhà cung cấp LLM trực tuyến cho luồng V2 |

Bằng chứng định lượng và các tệp số liệu đi kèm ở [chương 09](#chuong-09). Bằng chứng kỹ thuật có phạm vi riêng ở [chương 16](#chuong-16).

### 10.2. Những kết quả cần phản biện

**Mức tăng phụ thuộc vào cơ cấu mẫu.** Ba nhóm có cùng kích thước do thiết kế. Trong 30 tình huống chuyển từ sai sang đúng ở hạng nhất, nhóm dịch vụ quen đóng góp 20. Nhóm này có lịch sử phân biệt được các phương án và 14/30 tình huống có nhiều mục tiêu. Tỷ lệ các nhóm trong thực tế chưa biết. Tách 69 trường hợp chỉ có một mục tiêu vẫn cho mức tăng 30,43 điểm phần trăm. Đây là kiểm tra độ nhạy sau thực nghiệm, không loại trừ ảnh hưởng của cách sinh nhãn và lịch sử.

**Bốn lần trượt hạng nhất làm rõ sự khác biệt giữa điểm và nhãn.** Trong S006 và S026, phương án đích rẻ hơn 5.000 đồng nhưng phương án được xếp đầu có lợi thế về thời lượng hoặc mức quen. S042 cần trả thêm 215.000 đồng để giảm 10 phút. S052 cần thêm 145.000 đồng để giảm 5 phút. Cả bốn mục tiêu vẫn xuất hiện trong Top 3. Không có căn cứ cho rằng khách thật nhất định chọn phương án mà nhãn coi là tốt nhất.

**Thay đổi sở thích khó hơn lặp lý do.** Trong 180 cặp gồm 30 danh mục và 6 hướng đổi, 72 đã đạt mục tiêu mới trước khi nhận lý do mới. Đưa các ca này vào số trường hợp học thành công sẽ làm sai diễn giải. Trong 13 cặp chưa đạt sau 10 lượt có 11 cặp xuất phát từ ưu tiên quen thuộc. Trọng số mới vượt trọng số cũ cũng chưa đủ nếu chênh lệch đặc trưng bất lợi.

**Tín hiệu rõ ràng là một giả định mạnh.** Không có nghiên cứu khách hàng cho biết bao nhiêu người sẽ giải thích lựa chọn, mức trung thực, tần suất quay lại hay số lần cần thiết để thu được 10 phản hồi. Khách im lặng không tạo tín hiệu mới. Hành vi bỏ qua câu hỏi có thể khác nhau theo mức độ hài lòng, gây sai lệch mẫu nếu chỉ phân tích người chịu phản hồi.

**EMA có trí nhớ hữu hạn theo số lượt.** Hệ số α cố định áp dụng cho cả người nhất quán lẫn người thường đổi ý. Lý do gần nhất có ảnh hưởng lớn hơn lý do cũ. Khi thay ngẫu nhiên lý do với xác suất 30%, HR@1 trung bình còn 87,00%. Nếu một lý do lặp lại quá lâu, trọng số có thể gần tập trung hết vào một trục. Tín hiệu nhiều lý do chia đều chưa biểu diễn được mức quan trọng khác nhau trong cùng một lựa chọn.

**Biên đặc trưng và giới hạn sinh ứng viên.** Khi có dịch vụ miễn phí, P của mọi dịch vụ thu tiền bằng 0. Khi lịch sử rỗng, H không phân biệt được phương án. Một gói mới có thể thay đổi cực tiểu và điểm của các gói cũ. Một tổ hợp cần hai gói đồng thời nằm ngoài không gian tìm kiếm hiện tại. Các kết quả xếp hạng chỉ có ý nghĩa trong tập đã sinh.

**Khả năng triển khai.** Thời gian đo cục bộ chưa đại diện cho nhiều phiên đồng thời, mạng diện rộng hay thời gian chờ khóa. Chưa có đánh giá thực địa với khách hàng, kiểm thử V2 trên điện thoại vật lý hoặc kiểm thử đầy đủ qua nhà cung cấp LLM bên ngoài. Cờ `AI_RECOMMENDATION_V2_ENABLED` mặc định `false`. Kết quả không phải căn cứ duy nhất để quyết định mở cờ cho người dùng.

### 10.3. Hướng nghiên cứu tiếp theo

| Ưu tiên nghiên cứu | Thiết kế đề xuất | Tiêu chí đánh giá |
|---|---|---|
| Kiểm chứng trên người dùng tự nguyện | Cho người tham gia so sánh hai danh sách đã hoán đổi thứ tự trình bày, thu mức hài lòng và lý do độc lập | Tỷ lệ thích mỗi danh sách, thời gian chọn, tỷ lệ bỏ phản hồi, độ hiểu lời giải thích |
| Sở thích đa chiều | Thu đánh đổi giữa tiền và thời gian, tách tập xây dựng và tập kiểm định theo khách | Xếp hạng theo đánh giá độc lập, phân tích từng nhóm nhu cầu và ca có đồng hạng |
| α thích nghi | So mức học phụ thuộc độ ổn định với α cố định trên chuỗi có đổi sở thích | Số lượt đạt và giữ đúng, số lượt giảm hạng khi có nhiễu |
| Điều chuẩn trọng số | Nghiên cứu cách hạn chế một tọa độ chiếm gần toàn bộ ảnh hưởng | Độ tập trung trọng số, chất lượng khi sở thích đổi đột ngột |
| Phản hồi ngầm có kiểm soát | Tách hiển thị, chọn và xác nhận, xem xét thiên lệch vị trí và quyền từ chối | So với lý do khách tự khai, theo dõi mức học sai |
| Hiệu năng và theo dõi dài hạn | Đo nhiều phiên đồng thời, theo dõi riêng thời gian nắm khóa và thay đổi danh mục | P95, P99, tỷ lệ lỗi, khả năng phục hồi và độ ổn định qua thời gian |

Đây là đề xuất cho nghiên cứu sau. Bước 3.1 giữ nguyên thuật toán, hệ số, giao thức và dữ liệu gốc.

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-11"></a>

## 11. Kịch bản bảo vệ trong 6 phút

Kịch bản giữ nguyên nhu cầu và giới hạn để cho thấy một phản hồi có thể đổi hạng hai phương án. Ba phép kiểm tra tiếp theo xác nhận mỗi thú cưng có hồ sơ riêng, ưu tiên tức thời chỉ có hiệu lực trong một lượt và gửi lại cùng phản hồi không làm hệ thống học thêm.

Giải nén cả gói, mở [bản trình chiếu ngoại tuyến](demo/index.html) và [bảng điều khiển thực nghiệm](../experiments/adaptive-v2/index.html) trong hai thẻ trình duyệt. Dùng phím trái, phải hoặc 1–7. Các ảnh Web là ảnh của kiểm thử Bước 2.9. Bảng điểm và trạng thái lấy từ kiểm thử tích hợp Bước 2.7–2.8. Các nút trong bản trình chiếu chỉ đổi nội dung đã có. Trang không gọi API, không tính lại thứ hạng và không cần tài khoản.

Nếu có mã nguồn và môi trường kiểm thử cô lập, chạy trước các ca HTTP ở mục 11.3. Có thể chiếu dòng kết quả của ca DIRECT cùng ảnh Web. Phân biệt rõ ba loại bằng chứng khi trình bày, gồm ảnh đã ghi, kết quả chạy kiểm thử và số liệu ngoại tuyến. Không giới thiệu bản phát lại như một phiên tương tác trực tiếp với máy chủ.

### 11.1. Dữ liệu và điều kiện ban đầu

| Thành phần | Dữ liệu tổng hợp cần có |
|---|---|
| Chủ sở hữu | Một khách `CUSTOMER` có quyền `booking:create`, do bộ kiểm thử sinh. Không mở màn hình đăng nhập hoặc hiển thị thông tin xác thực khi trình chiếu. |
| Thú cưng | Mimi chưa có hồ sơ sở thích hay lịch sử dịch vụ hoàn thành. Bông cùng chủ, chưa có phản hồi. Trong ca Chat, Bông được thêm sau khi kiểm tra Mimi. |
| Nhu cầu A | Dưỡng mượt, dịch vụ lẻ 100.000 đồng, 60 phút. |
| Dịch vụ bổ sung | Ủ mềm, dịch vụ lẻ 50.000 đồng, 15 phút. |
| Phương án B | Gói siêu tốc gồm A và Ủ mềm, giá niêm yết riêng 140.000 đồng, 30 phút. |
| Điều kiện so sánh | Chọn nhu cầu A, tối đa 300.000 đồng và 90 phút, không gửi ưu tiên khi so trước và sau. Danh mục thử chỉ có hai phương án hợp lệ cho nhu cầu này. |
| Cấu hình | Bật thích nghi riêng bằng thuộc tính động của lớp kiểm thử. Mặc định trong `services/backend/src/main/resources/application.yml` vẫn là `AI_RECOMMENDATION_V2_ENABLED:false`. |

Chat và Web dùng tên dịch vụ trong bảng. Kiểm thử DIRECT đặt tên Dưỡng mượt là A, Gói siêu tốc là B và Ủ mềm là Extra. Ảnh Web có một thú cưng. Phần Bông dùng bằng chứng HTTP của Chat. Kịch bản sắp xếp các ca kiểm tra độc lập theo thứ tự thuyết trình.

### 11.2. Bảy thao tác và lời thuyết trình

#### 1. Nhận gợi ý trước khi học · 0:00–0:45

**Thao tác.** Bấm phím 1. Nếu đang diễn tập trên Web thử riêng, mở `/dashboard?tab=ai-chat` và gửi “Gợi ý dưỡng mượt, 300k, 90 phút”. Khi có nhiều thú cưng, xác định đúng Mimi. Đối chiếu [ảnh trước phản hồi](screenshots/01-truoc-phan-hoi.png).

**Nói.** “Cả hai cách chăm sóc đều đáp ứng nhu cầu. Mimi chưa có phản hồi nên hệ thống dùng trọng số mặc định. Dưỡng mượt tiết kiệm hơn, còn Gói siêu tốc nhanh hơn.”

**Đối chiếu.** V1, `COLD_START`. A đạt 82,50 điểm, B đạt 80,00. Màn hình thể hiện thứ tự, giá, phút và lý do. Điểm lấy từ DIRECT hoặc PostgreSQL. Nếu thấy `FEATURE_DISABLED`, dừng phần trực tiếp và dùng bản phát lại vì trạng thái này không cho học mới.

#### 2. Chọn B và gửi lý do · 0:45–1:45

**Thao tác.** Bấm phím 2. Trên Web thử chọn **Chọn phương án** ở Gói siêu tốc. Khi Chat hỏi ngày, đánh dấu **Thời gian thực hiện ngắn** rồi **Gửi phản hồi**. Mở [ảnh chọn lý do](screenshots/02-phan-hoi.png) và [ảnh xác nhận](screenshots/03-da-ghi-nhan.png). Dừng trước bước đặt ngày hoặc chọn giờ.

**Nói.** “Chọn gói chỉ ghi nhận quyết định của khách. Khách có thể tiếp tục đặt lịch và bỏ qua câu hỏi. Ở đây khách tự nêu lý do nên hệ thống mới điều chỉnh trọng số thời lượng.”

**Đối chiếu.** `PLAN` ghi `SELECTED` kể cả khi chưa có `DISPLAYED`. Hồ sơ chưa thay đổi. Yêu cầu phản hồi riêng với `SHORT_DURATION` trả 201. Trọng số giá, thời lượng, lịch sử lần lượt là 0,525, 0,325 và 0,15. Số phản hồi bằng 1. Nếu thiếu lời mời, kiểm tra đúng thẻ, chế độ, thời hạn và việc đã phản hồi trước đó.

#### 3. Lặp nhu cầu với mã mới · 1:45–2:35

**Thao tác.** Bấm phím 3. Trên Web thử gửi lại nguyên câu đã dùng với Mimi bằng một lượt mới. Nếu dùng DIRECT, đổi riêng `requestId`, giữ các trường nghiệp vụ. Mở [ảnh sau khi học](screenshots/04-ca-nhan-hoa.png).

**Nói.** “Nhu cầu, ngân sách và giới hạn thời gian không đổi. Lần này Gói siêu tốc đứng đầu vì thời lượng được tính với trọng số lớn hơn.”

**Đối chiếu.** `adaptive-v2`, `ADAPTIVE`. B đạt 82,00 điểm, A đạt 81,25. Thẻ đầu có giải thích về thời lượng. Nếu gửi lại mã DIRECT cũ, hệ thống trả bản ghi V1 trước đó. Dùng mã mới để yêu cầu tính gợi ý mới.

#### 4. Chuyển sang Bông · 2:35–3:15

**Thao tác.** Bấm phím 4. Đối chiếu ca Chat với câu “Gợi ý dưỡng mượt, 300k, 90 phút cho Bông”. Chỉ thực hiện thao tác này khi đã có Bông trong dữ liệu thử. Có thể thay bằng kết quả kiểm tra thú cưng thứ hai của DIRECT.

**Nói.** “Hai bé có cùng chủ nhưng hồ sơ được lưu riêng. Bông chưa phản hồi nên bắt đầu với trọng số mặc định.”

**Đối chiếu.** Đúng mã thú cưng của Bông, `COLD_START`, A đứng đầu với 82,50 điểm. Nếu giao diện chỉ có Mimi, dùng kết quả kiểm thử ở mục 11.3, không tạo hồ sơ ở hệ thống đang sử dụng.

#### 5. Ưu tiên giá cho riêng một lượt · 3:15–4:10

**Thao tác.** Bấm phím 5, chuyển giữa **Giá tốt nhất** và **Tự động**. Trên Web thử, quay về yêu cầu dịch vụ của Mimi sau một lần học rồi dùng đúng hai nút này. Không chọn gói hoặc gửi phản hồi mới.

**Nói.** “Hôm nay khách muốn tiết kiệm. Ưu tiên này đổi thứ tự cho một lần tìm. Khi bỏ ưu tiên, hệ thống lại sử dụng sở thích đã học.”

**Đối chiếu.** A lên đầu ở `EXPLICIT_PRIORITY` với `LOW_PRICE`. B trở lại đầu khi chọn Tự động. Hồ sơ giữ nguyên ba trọng số và số phản hồi. Web gửi `MESSAGE` bằng tiếng Việt. Nếu nhóm nút không hiện, kiểm tra thẻ dịch vụ có ghi nhận và ở trạng thái `ADVICE`, hoặc dùng kết quả kiểm thử ưu tiên.

#### 6. Gửi trùng phản hồi · 4:10–4:55

**Thao tác.** Bấm phím 6. Mở đoạn kiểm tra HTTP `submit(first, 1, 200, "SHORT_DURATION")` trong ca DIRECT. Ca này gửi lại chính xác mã gợi ý, ID phương án và lý do của lần 201. Không dùng ID gợi ý vừa được tạo ở bước 3. Giao diện đóng lời mời sau khi thành công nên thao tác gửi trùng được kiểm tra ở mức API.

**Nói.** “Nếu mạng gián đoạn và máy khách gửi lại cùng phản hồi, hệ thống nhận ra lần ghi trước. Khách không bị tính hai lần cho cùng một quyết định.”

**Đối chiếu.** HTTP 200, `duplicate=true`, `preferenceUpdated=false`. Một bản ghi phản hồi, `feedback_count=1`. Đổi tập lý do sau khi đã ghi sẽ gặp 409 `FEEDBACK_CONFLICT`. Nếu không có máy chủ thử, chiếu bảng đối chiếu và [hợp đồng API](#chuong-13).

#### 7. Từ ví dụ đến thực nghiệm · 4:55–6:00

**Thao tác.** Bấm phím 7, mở [bảng điều khiển](../experiments/adaptive-v2/index.html), chọn biểu đồ 01 rồi 07. Đọc dòng 10 trong [bảng chỉ số](../experiments/adaptive-v2/metrics_by_feedback.csv). Nếu không mở được trang, dùng [hình HR@1](../experiments/adaptive-v2/charts/01-hr1.png) và [hình thích nghi](../experiments/adaptive-v2/charts/07-thich-nghi.png).

**Nói.** “Ví dụ vừa rồi cho thấy một lần đổi hạng. Trong 90 tình huống tổng hợp, với 10 phản hồi nhất quán và alpha 0,1, V1 xếp đúng mục tiêu ở hạng nhất trong 56 tình huống, V2 trong 86 tình huống. Chúng tôi chưa kiểm chứng mức cải thiện này trên khách hàng thật.”

**Đối chiếu.** HR@1 tăng từ 62,22% lên 95,56%. Chênh lệch tính từ số đếm là 33,33 điểm phần trăm. 900 lượt chính gồm nhiều phép đo trên cùng 90 tình huống. Khi được hỏi về chuyển sở thích, nêu rõ ở alpha 0,1 có 13 trên 180 cặp tình huống và hướng đổi chưa đạt mục tiêu mới sau 10 phản hồi. Các phép thử này dùng lại 30 danh mục dịch vụ tổng hợp.

### 11.3. Khởi động để diễn tập có kiểm chứng

Bản trình chiếu và bảng điều khiển dùng độc lập với mã nguồn. Các lệnh sau chỉ dành cho **bản sao dùng để kiểm thử**, chạy từ gốc kho trong PowerShell mới. Không truyền cấu hình cơ sở dữ liệu, máy chủ đang dùng hay khóa nhà cung cấp. Dùng máy đã có bộ nhớ đệm Maven, thư viện Python và ảnh Docker ở dưới. Không chạy `docker compose up` cho kịch bản này.

#### Danh sách kiểm tra trước giờ bảo vệ

- [ ] Đã giải nén nguyên thư mục và thử mở đủ bốn ảnh, biểu đồ và bảng điều khiển khi không có mạng.
- [ ] Có JDK 21, Maven Wrapper của kho, Docker đang hoạt động và hai ảnh `pgvector/pgvector:pg16`, `rabbitmq:3.13-alpine`.
- [ ] PostgreSQL tạm do `IntegrationTestBase` quản lý. Cấu hình động trỏ tới Testcontainers, có kiểm tra URL trước khi dọn dữ liệu thử giữa các ca. Nếu môi trường đã sửa lớp này hoặc ghi đè kết nối, dừng diễn tập HTTP.
- [ ] Backend khởi động trên cổng ngẫu nhiên. Flyway trong hai ca kiểm tra phiên bản 47. Không khởi động thêm Backend thật.
- [ ] `LocalRecommendationEngine` dùng Python, FastAPI và Uvicorn tại địa chỉ loopback, cổng động, khóa tạm. Lớp thử chờ GET `/health` đạt 200 rồi gửi yêu cầu thật.
- [ ] DIRECT không cần AI Agent. Ca Chat khởi động `/step` cục bộ, thay `ask_model` bằng bộ trả lời cố định, chặn đường gọi nhà cung cấp. Không chạy `LiveBookingAgentTest`.
- [ ] Tài khoản, thú cưng và dịch vụ ở mục 11.1 do từng lớp tự tạo. Chỉ bật `app.ai.recommendation.adaptive-enabled` bằng `@DynamicPropertySource` của lớp thử.
- [ ] Kiểm tra riêng Web bằng Node và Chromium với dữ liệu cố định nếu có sẵn công cụ. Bản phát lại dùng ảnh đã ghi khi chạy tích hợp.
- [ ] Chỉ chiếu ảnh hoặc dòng kết quả đã kiểm tra. Không chiếu toàn bộ log, bảng người dùng, phần header mạng hay vùng lưu phiên trình duyệt.

#### Kiểm tra phụ thuộc

```powershell
java -version
docker version
docker image inspect pgvector/pgvector:pg16 rabbitmq:3.13-alpine --format '{{.Id}}'
.\.venv\Scripts\python.exe -B -c "import fastapi, pydantic, uvicorn; print(fastapi.__version__, pydantic.__version__, uvicorn.__version__)"
```

Kiểm tra `JAVA_HOME` trỏ đến JDK 21 và các lệnh vừa chạy thành công. Nếu thiếu phụ thuộc, chuyển về bản ngoại tuyến. Không cần cài công cụ trước hội đồng.

#### Hai luồng HTTP trên hạ tầng tạm

Hai lệnh Maven dưới đây chọn đúng ba phương thức theo tên. Thời gian khởi động container nằm ngoài sáu phút trình bày. Đọc kết quả từng lệnh và dừng nếu có lỗi.

```powershell
Push-Location services/backend
try {
    .\mvnw.cmd -o -B -ntp '-Dapi.version=1.44' '-Duser.timezone=Asia/Ho_Chi_Minh' '-Dtest=DirectRecommendationIntegrationTest#realFeedbackReversesRankAndRetriesDoNotLearnAgain' test
    if ($LASTEXITCODE -ne 0) { throw 'Ca DIRECT chưa đạt' }
    .\mvnw.cmd -o -B -ntp '-Dapi.version=1.44' '-Duser.timezone=Asia/Ho_Chi_Minh' '-Dtest=ChatRecommendationIntegrationTest#chatLearnsOnceAcrossRuleRealAgentAndDirectAndOnlyForOnePet+rulePriorityIsEphemeralAndHistoryMustBeCompleted' test
    if ($LASTEXITCODE -ne 0) { throw 'Ca Chat chưa đạt' }
} finally {
    Pop-Location
}
```

| Ca kiểm tra | Kết quả cần thấy |
|---|---|
| `DirectRecommendationIntegrationTest.realFeedbackReversesRankAndRetriesDoNotLearnAgain` | Dòng `DIRECT PostgreSQL count=1`, các trọng số 0,525, 0,325, 0,15 và điểm trước, sau. Kiểm tra bản ghi trùng, thú cưng thứ hai, bảng đặt lịch, biên nhận, hoàn tiền. |
| `ChatRecommendationIntegrationTest.chatLearnsOnceAcrossRuleRealAgentAndDirectAndOnlyForOnePet` | Chat theo luật, Agent cục bộ và DIRECT dùng được hồ sơ đã học. Ca này còn gửi riêng một phản hồi giá thấp ở DIRECT sau khi kiểm tra lần học đầu, nên hồ sơ Mimi cuối ca có phiên bản 2. Bông vẫn khởi đầu độc lập. |
| `ChatRecommendationIntegrationTest.rulePriorityIsEphemeralAndHistoryMustBeCompleted` | Ca độc lập chuẩn bị hồ sơ đã học một lần, kiểm tra ưu tiên giá và thời lượng, cách xử lý thiếu lịch sử, số lần học không đổi. |

Các lớp trên cùng `LocalRecommendationEngine.java` nằm ở `services/backend/src/test/java/com/petcare/platform/ai/service/`. Xem thêm `services/backend/src/test/java/com/petcare/platform/integration/IntegrationTestBase.java`. Kiểm tra Maven báo thành công, đúng phương thức trong `services/backend/target/surefire-reports/`, không có ca lỗi hoặc bỏ qua. Lệnh dành cho diễn tập, không phải tuyên bố đã chạy lại toàn bộ hệ thống ở Bước 3.1.

#### Web và trình duyệt cô lập

Nếu máy có `web/node_modules`, Node, Chromium và `playwright-core` sẵn có, chạy chế độ dữ liệu cố định của `web/tests/recommendation.browser.mjs`. Khi module nằm ngoài cây Node, biến `PLAYWRIGHT_CORE` cần trỏ tới thư mục module đã cài. Đoạn dò dưới đây dựa trên cách tìm của `scripts/recommendation_charts.py`.

```powershell
if ($env:PETCARE_TEST_BACKEND) { throw 'Chỉ chạy Web ở chế độ dữ liệu cố định' }
$links = Join-Path $env:LOCALAPPDATA 'ms-playwright\.links'
if (-not $env:PLAYWRIGHT_CORE -and (Test-Path -LiteralPath $links)) {
    $env:PLAYWRIGHT_CORE = Get-ChildItem -LiteralPath $links -File |
        ForEach-Object { (Get-Content -LiteralPath $_.FullName -Raw).Trim() } |
        Where-Object { (Split-Path $_ -Leaf) -eq 'playwright-core' -and (Test-Path -LiteralPath $_) } |
        Select-Object -First 1
}
Push-Location web
try {
    node --test tests/recommendation.browser.mjs
    if ($LASTEXITCODE -ne 0) { throw 'Cần kiểm tra môi trường Web thử' }
} finally {
    Pop-Location
}
```

Script tự khởi động Vite trên loopback và Chromium không giao diện, chặn các API để dùng dữ liệu cố định khi thiếu `PETCARE_TEST_BACKEND`. Lệnh này kiểm tra giao diện, không nối vào Testcontainers của các ca Maven đã kết thúc. Bước 2.9 có thêm ca tích hợp dùng Backend tạm riêng, thông báo chưa đọc và lỗi lần gửi sau được mô phỏng. Không đặt biến môi trường trỏ đến dịch vụ đang dùng để tái tạo ca đó.

### 11.4. Đối chiếu bằng truy vấn chỉ đọc

Chỉ dùng trên PostgreSQL thử cô lập còn hoạt động, qua kết nối chỉ đọc đã xác minh. Testcontainers tự kết thúc cùng bộ thử. Nếu không có phiên đang mở, dùng kết quả kiểm tra trong mã và dòng `DIRECT PostgreSQL`. Không thử tìm lại dữ liệu thử ở cơ sở dữ liệu đang sử dụng.

Trong các truy vấn, thay UUID tổng hợp ở điều kiện lọc bằng đúng mã khách của ca thử. Lọc theo mã gợi ý nếu có nhiều lượt. Không lấy dữ liệu xác thực, tên khách hoặc nội dung hội thoại.

```sql
SELECT r.pet_id, r.id AS recommendation_id, r.source, r.ranking_mode,
       r.profile_revision, r.priority, r.budget, r.max_duration_minutes,
       o.offered_rank, o.total_price, o.duration_minutes, o.score,
       o.displayed_at IS NOT NULL AS displayed,
       o.selected_at IS NOT NULL AS selected
FROM recommendation_requests AS r
JOIN recommendation_options AS o ON o.recommendation_id = r.id
WHERE r.customer_id = '90000000-0000-4000-8000-000000000001'::uuid
  AND o.offered_rank IS NOT NULL
ORDER BY r.generated_at, r.call_no, o.offered_rank;
```

Đọc lần lượt `COLD_START`, `ADAPTIVE` và khi phù hợp `EXPLICIT_PRIORITY`. So sánh cùng giới hạn 300.000 đồng và 90 phút. Một thẻ có thể có `selected=true` và `displayed=false`.

```sql
SELECT p.id AS pet_id, pref.feedback_count, pref.w_price,
       pref.w_duration, pref.w_history,
       (SELECT count(*) FROM recommendation_feedback AS f
        WHERE f.customer_id = p.owner_id AND f.pet_id = p.id) AS saved_feedback
FROM pets AS p
LEFT JOIN recommendation_preferences AS pref
  ON pref.customer_id = p.owner_id AND pref.pet_id = p.id
WHERE p.owner_id = '90000000-0000-4000-8000-000000000001'::uuid
ORDER BY p.id;
```

Trong ca học DIRECT, ngay sau lần 201 và cả sau lần 200 trùng, hồ sơ được học có `feedback_count=1` và `saved_feedback=1`. Với thú cưng chưa có hồ sơ, các cột `pref` là null và số bản ghi phản hồi bằng 0. Không so điều kiện này với ca khởi tạo sẵn trọng số để kiểm tra ưu tiên.

```sql
SELECT f.recommendation_id, f.option_id, f.reasons, f.alpha,
       f.before_price, f.before_duration, f.before_history,
       f.after_price, f.after_duration, f.after_history,
       f.profile_revision, f.created_at
FROM recommendation_feedback AS f
WHERE f.customer_id = '90000000-0000-4000-8000-000000000001'::uuid
  AND f.recommendation_id = '40000000-0000-4000-8000-000000000001'::uuid;
```

Thay cả hai UUID ở truy vấn cuối. Kết quả mong đợi là đúng một dòng `SHORT_DURATION` cho gợi ý đầu, phiên bản 1. Việc gửi lại giữ nguyên thời điểm ghi và bộ trọng số sau học.

### 11.5. Khi điều kiện phòng bảo vệ thay đổi

| Dấu hiệu | Cách tiếp tục |
|---|---|
| Không có mạng, Docker hoặc JDK | Dùng bản phát lại và bảng điều khiển đã giải nén. Nêu nguồn của từng kết quả. |
| Không có trình duyệt hỗ trợ JavaScript | Xem lần lượt bốn ảnh trong mục 11.2, sau đó mở biểu đồ PNG 01 và 07. |
| Thứ tự khác dự kiến | Kiểm tra đúng thú cưng, danh mục, lịch sử, ngân sách, thời lượng, mã yêu cầu mới và ưu tiên hiện tại. Không sửa dữ liệu hay trọng số để lấy kết quả mong muốn. |
| Phiên hoặc yêu cầu đang xung đột | Tải lại phiên bằng GET khi gặp `CHAT_CHANGED`. Để thử lại đúng một lượt, giữ nguyên thân và mã lượt cuối. Nếu phiên hết hạn, mở phiên mới. |
| Thời gian còn dưới hai phút | Chiếu các bước 1, 2, 3, 6, 7. Nêu rõ các giới hạn của dữ liệu tổng hợp. |

Kết thúc ở bảng điều khiển. Không chọn giờ, không gửi `CONFIRM`, không tạo lịch hoặc giao dịch thanh toán.

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-12"></a>

## 12. Câu hỏi phản biện và gợi ý trả lời

Có thể nói câu in đậm trước, sau đó mở rộng bằng lập luận và bằng chứng. Các tên lớp và phương thức tra cứu tại [ma trận truy vết](#chuong-14). Các bảng số liệu được liên kết trong [chương thực nghiệm](#chuong-09).

### A. Tổng quan đề tài

#### 01. Đề tài giải quyết vấn đề gì?

**Giúp khách chọn giữa các phương án cùng đáp ứng nhu cầu nhưng khác giá, thời lượng và mức quen thuộc.**

Một giới hạn 90 phút cho biết điều kiện khả thi. Nó chưa cho biết khách có muốn trả thêm để kết thúc trong 30 phút hay không. Lý do khách nêu sau lựa chọn cung cấp thông tin cho lần sau.

*Bằng chứng* · Ca `step_2_7` trong `edge_cases.csv` giữ nguyên ngân sách, thời lượng và danh mục nhưng đảo hạng A, B.

#### 02. Phạm vi đóng góp nằm ở đâu trong Pet Care?

**Chuyên đề nối phản hồi tường minh với thứ hạng dịch vụ theo từng thú cưng.**

Nền tảng còn có quản lý lịch, cửa hàng và thanh toán. V2 dùng lại dữ liệu có cấu trúc, tách sự kiện theo dõi khỏi lần học và kiểm chứng thứ hạng bằng thực nghiệm ghép cặp.

*Bằng chứng* · `RecommendationCore`, `RecommendationFeedbackService`, `adaptive.py` và migration V47.

#### 03. Tại sao không dùng Collaborative Filtering?

**Bài toán có tri thức danh mục và ràng buộc rõ, còn dữ liệu tương tác thực giữa nhiều khách chưa được đánh giá.**

Quan hệ thành phần gói đủ để sinh phương án cho khách mới. Lọc cộng tác sẽ cần một tập tương tác liên khách đáng tin cậy và cách kiểm soát khởi đầu lạnh. Chưa có so sánh trực tiếp để kết luận phương pháp nào tốt hơn.

*Bằng chứng* · `generate_plans` nhận nhu cầu và danh mục. Giao thức chỉ so V1 với V2.

#### 04. Tại sao không dùng Deep Learning?

**Ba tiêu chí và bảy kiểu lý do cho phép tính trực tiếp, có thể giải thích bằng tay.**

Dữ liệu mô phỏng chưa đủ chứng minh lợi ích của một mạng sâu cho bài toán này. Dùng mô hình phức tạp hơn cần dữ liệu độc lập và đánh giá chi phí, chất lượng.

*Bằng chứng* · `PreferenceCalculator.update` chỉ thực hiện ba phép cập nhật vô hướng. Chương 07 trình bày đủ bảy vector.

### B. Kiến trúc hệ thống

#### 05. Tại sao tách Java và Python?

**Java nắm quyền và dữ liệu nghiệp vụ, Python thực hiện tính toán xếp hạng.**

Backend lấy danh mục và lịch sử, chọn phiên bản và kiểm tra kết quả trước khi lưu. Dịch vụ tính điểm không phải giữ hồ sơ khách giữa các yêu cầu. Chi phí là thêm HTTP và kiểm thử hợp đồng.

*Bằng chứng* · `RecommendationCore.prepare`, `generate` và `ai/recommendation/main.py::rank`.

#### 06. Nếu Python không hoạt động thì sao?

**Luồng DIRECT báo 503 khi không gọi được dịch vụ xếp hạng.**

Client có giới hạn kết nối và đọc. Không có đường tự tạo điểm thay thế trong DIRECT. Dữ liệu đầu ra hỏng không được lưu như kết quả hợp lệ. Cần phân biệt sự cố này với chủ động chọn V1 khi tắt cờ.

*Bằng chứng* · `RecommendationClient.call`, `unavailable` và `corruptResultOrDatabaseFailureNeverCreatesTracking`.

#### 07. Làm thế nào chứng minh không ảnh hưởng Booking?

**Có bằng chứng hồi quy và kiểm tra số bản ghi trong các luồng thử cụ thể.**

Chọn PLAN cập nhật ngữ cảnh dịch vụ, còn xác nhận bản nháp mới tạo lịch. Các kịch bản học so sánh số lịch, biên nhận và hoàn tiền. Chưa kiểm tra được mọi cấu hình triển khai hay cổng tiền thật.

*Bằng chứng* · `DirectRecommendationIntegrationTest`, `ChatRecommendationIntegrationTest`, `BookingTest` và `BookingPaymentTest`.

#### 08. Vì sao không giữ cùng một giao dịch cho cả DIRECT và Chat?

**Chat cần bảo vệ thứ tự thay đổi của phiên, còn DIRECT có thể tách phần chờ Python.**

DIRECT có giao dịch đọc, gọi Python, rồi giao dịch ghi kiểm tra lại thú cưng. Chat giữ khóa phiên để đảm bảo cập nhật lựa chọn và phiên cùng thành công. Thời gian chờ mô hình có thể kéo dài khóa.

*Bằng chứng* · `RecommendationWorkflow.recommend`, `BookingChatService.turn` và các hình 4.5–4.7.

#### 09. Gợi ý sản phẩm có học cùng cách với dịch vụ không?

**Nhánh sản phẩm có luật lọc và hợp đồng riêng.**

Biến thể được xét theo tình trạng bán, ngân sách và hồ sơ liên quan. Yêu cầu hỗn hợp giữ dịch vụ ở MIXED_V1, tránh gán động cơ mua sản phẩm cho sở thích dịch vụ.

*Bằng chứng* · `products.py::eligible` và `mixedWithAndWithoutProductsAlwaysUsesV1AndOnlyFinalCardsAreOffered`.

### C. Hệ thống thông minh

#### 10. Tính thông minh nằm ở đâu?

**Hệ thống suy ra phương án từ tri thức dịch vụ, cân nhắc nhiều tiêu chí và điều chỉnh đánh đổi theo phản hồi.**

Một gói có thể phủ nhiều nhu cầu. Bộ sinh thêm phần còn thiếu, bộ lọc kiểm tra tính khả thi, EMA điều chỉnh trọng số rồi bộ xếp hạng tính lại thứ tự.

*Bằng chứng* · `generate_plans`, `PreferenceCalculator`, `rank_adaptive` và ví dụ hạng tư lên hạng nhất ở chương 06.

#### 11. Hệ thống có thực sự học không?

**Có, trạng thái ba trọng số thay đổi sau phản hồi và ảnh hưởng lần hỏi mới.**

Nếu chỉ gửi PLAN, phiên bản hồ sơ chưa tăng. Khi một phản hồi thời lượng được nhận, trọng số phút từ 0,25 lên 0,325. Không có bước huấn luyện lại LLM hay tối ưu phần thưởng tích lũy.

*Bằng chứng* · `realFeedbackReversesRankAndRetriesDoNotLearnAgain` xác nhận cả thứ tự và số lần học.

#### 12. Vì sao không học từ hành vi click?

**Một lần bấm cho biết khách chọn gì nhưng không cho biết tại sao.**

Khách có thể chọn do vị trí thẻ, giá hoặc dịch vụ bổ sung. Cập nhật trực tiếp từ lượt bấm có nguy cơ củng cố thứ tự đã có. Hiện tại lý do được gửi qua API riêng.

*Bằng chứng* · `RecommendationInteractions.record` tách khỏi `submit`. Trong Chat, PLAN ghi lựa chọn trước phản hồi.

#### 13. Nếu khách hàng không feedback thì sao?

**Khách tiếp tục đặt lịch và hồ sơ giữ nguyên.**

Nếu chưa từng học, yêu cầu đủ điều kiện vẫn dùng V1 khởi đầu lạnh. Nếu đã có hồ sơ thì lần tiếp theo có thể dùng trạng thái trước đó. Thời hạn phản hồi kết thúc không xóa sở thích.

*Bằng chứng* · `feedbackIsOptionalAndRestoreReturnsAtMostFivePendingChoices` và `FeedbackPolicy.windowOpen`.

#### 14. Cold Start xử lý như thế nào?

**Khi cờ bật và hồ sơ chưa có hoặc số lần học bằng 0, dùng V1.**

Lịch sử dịch vụ đã hoàn thành vẫn có thể đóng góp điểm. Chỉ sau phản hồi hợp lệ đầu tiên mới có cơ sở dùng trọng số đã học. Một thú cưng khác cùng chủ có thể vẫn ở mốc 0.

*Bằng chứng* · `RecommendationRouting.select` và `chatLearnsOnceAcrossRuleRealAgentAndDirectAndOnlyForOnePet`.

### D. Thuật toán

#### 15. Tại sao chọn ba tiêu chí?

**Cả ba có thể tính từ dữ liệu sẵn có và gắn với lý do khách có thể nêu.**

Giá và phút là thuộc tính phương án. Mức quen dựa trên ID đã dùng. Chưa có bằng chứng rằng ba trục đại diện đầy đủ cho lựa chọn của mọi khách.

*Bằng chứng* · `RecommendationPreference.Criterion` và các trường đặc trưng trong `RankedCandidate`.

#### 16. Tại sao trọng số mặc định là 35, 15, 10?

**Ba hệ số được kế thừa từ thang điểm V1.**

Sau 40 điểm đáp ứng nhu cầu còn 60 điểm, chia từng hệ số cho 60 để được vector ban đầu. Đây là mốc so sánh và khởi tạo, chưa được chứng minh tối ưu trên khảo sát.

*Bằng chứng* · `rank_v1` và `RecommendationPreference.Weights.defaults`.

#### 17. Tại sao dùng EMA?

**EMA cập nhật nhanh với ba số hiện tại và cho lý do gần đây ảnh hưởng lớn hơn.**

Cập nhật là tổ hợp lồi. Không cần quét lại lịch sử phản hồi cho mỗi lần học, nhưng cơ sở dữ liệu vẫn lưu vết trước và sau để đối chiếu. Phương pháp nhạy với thứ tự.

*Bằng chứng* · `PreferenceCalculator.ema` và phép khai triển ở mục 7.2.

#### 18. Tại sao alpha bằng 0.1?

**Đây là hệ số mặc định có trước thực nghiệm, mỗi bước nhận 10% tín hiệu mới.**

Hệ số này giữ khoảng 34,87% ảnh hưởng ban đầu sau 10 lượt. α lớn hơn có thể đạt mục tiêu sạch nhanh hơn nhưng nhạy hơn với một số chuỗi nhiễu. Chưa có cơ sở chọn hệ số tối ưu cho người dùng thực.

*Bằng chứng* · `DEFAULT_ALPHA`, `metrics_by_alpha.csv` và `robustness_results.csv`.

#### 19. Vì sao không xếp hạng lại Top 3 V1?

**Làm vậy có thể loại mất phương án tốt nhất của V2 và làm sai cực tiểu dùng để chuẩn hóa.**

Trong tập bốn phương án, D nhanh nhất nhưng V1 xếp thứ tư. Loại D sẽ khiến thời gian nhỏ nhất thành 60 phút thay vì 30 phút.

*Bằng chứng* · `outside_top3` trong `edge_cases.csv`, D đạt 90,41 ở V2.

#### 20. Điểm số có phải xác suất phù hợp không?

**Điểm thể hiện mức ưu tiên tương đối trong tập phương án khả thi.**

40 điểm nền và phần tổng có trọng số là quy tắc thiết kế. Chưa hiệu chuẩn điểm theo tần suất khách thực sự chọn. Điểm 82 không có nghĩa 82% khách sẽ chọn.

*Bằng chứng* · `adaptive.py::_score` và cách tính hai phương án ở mục 7.4.

#### 21. Hai phương án cùng điểm hiển thị thì chọn thế nào?

**V2 so điểm thô trước rồi ưu tiên giá thấp, phút ít và dãy UUID tăng dần.**

V1 so điểm đã làm tròn rồi áp dụng cùng quy tắc phá hòa. Với V2 hai điểm hiển thị 100,00 vẫn có thể khác ở chữ số thập phân thứ 33.

*Bằng chứng* · `test_raw_score_then_stable_ties` và ca `rounded_tie`.

#### 22. Nếu giá nhỏ nhất bằng 0 thì sao?

**Phương án miễn phí có P bằng 1, mọi giá dương có P bằng 0.**

Quy tắc tránh phép chia cho 0 nhưng làm mất khả năng phân biệt điểm giá giữa các phương án thu tiền. Khi các điểm khác cũng hòa thì giá vẫn tham gia phá hòa.

*Bằng chứng* · `_score` và ví dụ ba mức giá ở mục 7.5.

#### 23. Chọn hai hoặc ba lý do có được học nhiều lần không?

**Một phản hồi hợp lệ chỉ tăng một phiên bản.**

Hai lý do nhận mỗi trục 1/2. Ba lý do nhận 1/3 mỗi trục. Chuẩn hóa tập trước khi học ngăn lý do lặp có thêm trọng lượng.

*Bằng chứng* · `canonicalReasons`, `feedbackVector` và bảng ở mục 7.1.

### E. Cơ sở dữ liệu

#### 24. Nếu hai feedback đồng thời thì sao?

**Cùng yêu cầu thì xử lý trùng hoặc xung đột. Khác yêu cầu cùng thú cưng thì tuần tự hóa cập nhật hồ sơ.**

Dịch vụ khóa yêu cầu trước khi kiểm tra phản hồi. Khóa hồ sơ và điều kiện số lần học bảo vệ trước cập nhật bị mất. Nếu hai tín hiệu khác nhau, thứ tự nhận khóa có thể làm kết quả cuối khác nhau.

*Bằng chứng* · `submitFeedback`, `getOrCreateForUpdate` và `RecommendationFeedbackServiceIntegrationTest`.

#### 25. Vì sao có planId, optionId và recommendationId?

**Mỗi ID trả lời một câu hỏi về phương án, lần xuất hiện hoặc yêu cầu sinh ra nó.**

Cùng cấu hình dịch vụ có thể được đề xuất nhiều lần. Khách chọn thẻ bằng choiceId tương ứng planId, còn phản hồi phải gắn đúng optionId của recommendationId đã chọn.

*Bằng chứng* · `ChatPlan.resolve`, `ChatPlan.verify` và quan hệ khóa ở chương 05.

#### 26. Vì sao cần lưu trọng số trước và sau?

**Có thể truy lại phép cập nhật đã thực hiện ngay cả khi hồ sơ tiếp tục thay đổi.**

Một lần phản hồi lưu lý do, α, hai vector và phiên bản sau học. Khi gửi lại, phiên bản trả về thuộc lần đã lưu. Ảnh chụp lúc sinh gợi ý có thể cũ hơn hồ sơ lúc học.

*Bằng chứng* · `RecommendationFeedback` và `sixteenIndependentSelectionsLearnFromPriceThenDuration`.

#### 27. Nếu gửi lại cùng mã nhưng thay ngân sách thì sao?

**DIRECT có tracking trả xung đột nếu nội dung chuẩn hóa thay đổi.**

Khóa dùng để tìm yêu cầu cũ, còn dấu băm nội dung xác định tính tương đương. Để quan sát kết quả sau khi học hoặc thay nhu cầu, cần cấp mã mới.

*Bằng chứng* · `RecommendationRequestIdentity.classify` và `noCandidatesLegacyPrecisionAndRequestConflicts`.

#### 28. Khách chọn trước khi Web báo hiển thị có hợp lệ không?

**Có, nếu phương án đã được đề xuất và lựa chọn hợp lệ.**

Báo hiển thị có thể đến chậm hoặc không có ở một client cũ. Việc nhận phản hồi vẫn đòi hỏi lựa chọn chính thức và các điều kiện chính sách riêng.

*Bằng chứng* · `submitFeedback` kiểm tra `offeredRank` và `selectedAt`. Sơ đồ 14 mô tả hai đường đến SELECTED.

### F. AI Agent và RAG

#### 29. AI Agent có tự cập nhật trọng số được không?

**Không. Agent không được cấp công cụ học hoặc gửi phản hồi.**

Agent có thể đề nghị gọi `recommend_services`. Java kiểm tra đối số và chỉ API phản hồi của khách đi tới dịch vụ cập nhật. Hệ thống còn kiểm tra ưu tiên có căn cứ trong lời khách.

*Bằng chứng* · Danh sách công cụ ở `ai/agent/main.py` và ca `protectedArgumentsCannotEnterServiceToolOrTriggerLearning`.

#### 30. RAG có quyết định thứ hạng gói chăm sóc không?

**RAG phục vụ truy xuất kiến thức cho câu hỏi chăm sóc.**

Kết quả truy xuất có thể cung cấp ngữ cảnh trả lời. Dữ liệu tính thứ hạng gồm danh mục, lịch sử dịch vụ, giới hạn và trọng số. Không có đầu vào là điểm tương đồng đoạn tài liệu.

*Bằng chứng* · `ai/rag/main.py::query_rag` và `ai/recommendation/main.py::RecommendRequest`.

#### 31. Đã kiểm thử Agent thật đến đâu?

**Đã có HTTP đến dịch vụ Agent cục bộ, phần gọi mô hình bên ngoài dùng dữ liệu giả lập.**

Trong ca tích hợp, `ask_model` được thay bằng fixture, tức phản hồi định trước. Một số ca lỗi mô phỏng thêm ở AgentClient. Không thể từ đó kết luận về độ chính xác hiểu tiếng Việt của nhà cung cấp.

*Bằng chứng* · `ChatRecommendationIntegrationTest`, `LocalRecommendationEngine` và `logs/bao-cao-2.8.md`.

### G. Bảo mật

#### 32. Biết UUID của khách khác có thể gửi phản hồi không?

**Luồng xử lý yêu cầu cả danh tính hợp lệ và quyền sở hữu đối tượng.**

Backend tìm gợi ý theo khách từ principal, kiểm tra thú cưng còn hoạt động, khóa yêu cầu rồi kiểm tra phương án thuộc đúng phạm vi. API không cho khách tự đặt customerId.

*Bằng chứng* · `lockOwnedRequest` và `scopeAndStrictInputAreEnforcedByAuthenticatedHttp`.

#### 33. Có thể chỉnh trọng số từ trình duyệt không?

**API công khai không nhận vector do trình duyệt tự cung cấp.**

Backend chọn hồ sơ và phiên bản. Yêu cầu nội bộ V2 cần đúng ba chuỗi số thập phân hợp lệ, được kiểm tra miền và tổng. Cơ chế này vẫn cần bảo vệ khóa liên dịch vụ.

*Bằng chứng* · `RecommendationJson`, `RecommendationRouting.weights` và `test_weight_schema_range_and_size`.

#### 34. Dấu băm có thay thế xác thực không?

**Không. Nó phục vụ so sánh nội dung đã chuẩn hóa.**

Một người có thể tự tính SHA-256 nên có dấu băm không chứng minh quyền. Kiểm tra người dùng, quyền nghiệp vụ và chủ thú cưng vẫn cần thực hiện trước khi phát lại dữ liệu.

*Bằng chứng* · `RecommendationRequestIdentity.sha256` và `RecommendationWorkflow.prepare`.

### H. Thực nghiệm

#### 35. Vì sao dùng 90 scenario?

**Thiết kế chia đều 30 tình huống cho từng tiêu chí, thuận tiện so sánh ghép cặp và xem từng nhóm.**

Mẫu được tạo bằng seed cố định. Chưa có tính toán cỡ mẫu theo công suất thống kê dựa trên dữ liệu thực. Con số 90 không bảo đảm đại diện cho thị trường.

*Bằng chứng* · `experiment_protocol.md` và `scenarios.csv` ghi rõ thiết kế.

#### 36. 900 lượt có phải 900 người dùng không?

**Không. Đó là 90 tình huống, mỗi tình huống có năm mốc và hai nhánh đánh giá.**

Các mốc dùng lại cùng đầu vào. Nhánh mang nhãn V2 ở n = 0 thực thi V1. Mỗi mốc chỉ có 90 cặp để tính chênh lệch.

*Bằng chứng* · `raw_results.csv` có 900 dòng dữ liệu và 90 mã tình huống.

#### 37. Vì sao HR@3 đạt 100%?

**Sau 10 phản hồi nhất quán, cả 90 tình huống đều có ít nhất một mục tiêu trong ba hạng đầu.**

Ở V2 có 86 mục tiêu tốt nhất tại hạng 1, ba tại hạng 2 và một tại hạng 3. Một lần trúng trong ba lựa chọn là đủ. Điều này không có nghĩa cả ba lựa chọn đều tối ưu.

*Bằng chứng* · `metrics_by_feedback.csv` và các hạng của S006, S026, S042, S052 trong `raw_results.csv`.

#### 38. Vì sao nhóm lịch sử đạt 100%?

**Cả 30 tình huống đều có lịch sử phân biệt được phương án và cung cấp lý do quen thuộc nhất quán.**

Sau 10 H, trọng số quen xấp xỉ 0,7094. Có 14 tình huống nhận nhiều mục tiêu. Với 16 tình huống chỉ một mục tiêu, V2 cũng đạt 16/16. Không suy rộng sang thú cưng chưa có lịch sử.

*Bằng chứng* · `metrics_by_profile.csv` và `analysis/tie_sensitivity.csv`.

#### 39. Dữ liệu mô phỏng có thiên vị V2 không?

**Có yếu tố thuận lợi cho V2 vì phản hồi sạch trùng với tiêu chí định nghĩa mục tiêu.**

Dùng cùng tập khả thi và nhãn tính độc lập giúp so công bằng trên bài toán đã chọn. Việc lựa chọn bài toán vẫn ưu ái mô hình học đúng ba tiêu chí. Khi chọn cả ba lý do, HR@1 chỉ còn 63,33%.

*Bằng chứng* · `experiment_protocol.md` và `stress_results.csv`.

#### 40. Có data leakage không?

**Chưa phát hiện việc dùng ID đáp án kiểm tra làm đầu vào học trong quy trình đã kiểm.**

Các ID của lượt cung cấp lý do tách khỏi yêu cầu kiểm tra, nhãn được tính riêng trước xếp hạng. Tuy vậy lý do luôn tiết lộ tiêu chí mục tiêu trong kịch bản sạch. Đây là giả định cần nêu rõ.

*Bằng chứng* · `test_seed_and_isolation` và `test_deliberate_leak_rejected` trong `scripts/tests/test_evaluate_recommendation.py`.

#### 41. Đồng hạng có giải thích toàn bộ mức tăng không?

**Không. Ngay trên 69 tình huống chỉ có một mục tiêu, tỷ lệ đúng đầu bảng tăng từ 44/69 lên 65/69.**

Chênh lệch là 30,43 điểm phần trăm. Tầng 21 tình huống nhiều mục tiêu tăng từ 12/21 lên 21/21. Hai tầng có cơ cấu nhóm khác nhau nên không suy luận tác động nhân quả của đồng hạng.

*Bằng chứng* · Phân tích sau thực nghiệm trong `analysis/tie_sensitivity.py`, không phải tiêu chí đã đăng ký trước.

#### 42. Vì sao dùng bootstrap ghép cặp?

**Cần giữ hai kết quả của cùng tình huống đi cùng nhau khi lấy mẫu lại.**

Mỗi lần lặp lấy có hoàn lại 30 cặp mỗi nhóm. Qua 5.000 lần, khoảng 95% cho chênh HR@1 ở n = 10 là 25,56–41,11 điểm phần trăm. Khoảng này chỉ mô tả biến thiên trong thiết kế mô phỏng.

*Bằng chứng* · `bootstrap` trong `scripts/evaluate_recommendation.py` và `metrics_by_feedback.csv`.

#### 43. CVR bằng 0 có nghĩa là gì?

**Không phát hiện vi phạm ràng buộc trong 2.700 phương án được trả ở bộ chính.**

Ở đây CVR là tỷ lệ vi phạm điều kiện, không đo chuyển đổi đặt lịch. Bộ kiểm tra xét ID, giá, thời lượng, thành phần và độ phủ. Phương án trùng giữa các mốc vẫn là những lần trả kết quả riêng.

*Bằng chứng* · `check_options`, `constraint_violations.csv` và `summary.json`.

### I. Hạn chế

#### 44. Hệ thống đã chứng minh hiệu quả thực tế chưa?

**Chưa. Kết quả chứng minh khả năng khớp mục tiêu mô phỏng và một số luồng tích hợp.**

Chưa đo mức hài lòng, xác suất gửi phản hồi tự nhiên hoặc tỷ lệ khách hoàn tất lịch trên môi trường thực. Dữ liệu thử được sinh có kiểm soát.

*Bằng chứng* · `summary.json` ghi nhận mô phỏng. Chương 16 khoanh phạm vi bằng chứng.

#### 45. Nếu khách hàng thay đổi sở thích thì sao?

**EMA điều chỉnh dần nếu khách tiếp tục nêu lý do mới. Khách có thể dùng ưu tiên tức thời khi đủ điều kiện.**

Trong 180 cặp chuyển sở thích, 72 đã đúng ngay từ đầu. Trong 108 cặp còn lại có 95 đạt trong 10 lượt mới và 13 chưa đạt. Đây là cặp danh mục và hướng chuyển, không phải 180 khách.

*Bằng chứng* · `adaptation_results.csv` và `adaptation_summary.csv` tại α = 0,10.

#### 46. Nếu feedback sai thì sao?

**Một lý do hợp lệ về cú pháp nhưng sai ý định vẫn làm thay đổi trọng số.**

Ảnh hưởng của tín hiệu đó giảm dần khi có lần học tiếp. Ở xác suất thay lý do 30%, HR@1 trung bình còn 87,00% với α = 0,10. Gửi lại cùng yêu cầu với tập lý do khác gây xung đột, không sửa bản ghi cũ.

*Bằng chứng* · `robustness_results.csv` và `RecommendationFeedbackService.retry`.

#### 47. Nếu trọng số hội tụ về một tiêu chí thì sao?

**Hai tiêu chí còn lại có thể gần như mất ảnh hưởng lên thứ tự.**

Khi lặp một vector đơn vị, phần của hồ sơ ban đầu giảm theo lũy thừa. Ràng buộc cứng vẫn được giữ. Chưa có cơ chế điều chuẩn để duy trì ngưỡng tối thiểu cho mỗi trục.

*Bằng chứng* · Phép khai triển ở 7.2 và thử 200 phản hồi trong `stress_results.csv`.

#### 48. Hạn chế lớn nhất của đề tài là gì?

**Chưa biết mục tiêu mô phỏng đại diện đến đâu cho quyết định thực tế của khách.**

Bộ chính giả định một tiêu chí ổn định và 10 lý do trùng khớp. Khách thật có thể đổi nhu cầu, không trả lời hoặc đánh đổi nhiều yếu tố cùng lúc. Một nghiên cứu độc lập là cần thiết trước khi suy rộng.

*Bằng chứng* · So sánh thử hai lý do 72,22% và ba lý do 63,33% với kết quả sạch 95,56%.

### J. Hướng phát triển

#### 49. Sẽ kiểm chứng với người dùng như thế nào?

**Ưu tiên thử nghiệm tự nguyện với hai danh sách ẩn tên phiên bản.**

Giữ cùng nhu cầu, ngẫu nhiên hóa thứ tự trình bày, thu quyết định và mức hài lòng độc lập. Đo cả tỷ lệ bỏ qua phản hồi, tách tập kiểm định theo khách. Đây là đề xuất chưa triển khai.

*Bằng chứng* · Khoảng trống được xác định từ mục 10.2 và phạm vi mô phỏng trong giao thức.

#### 50. Có nên tăng α lên 0,5 ngay không?

**Chưa đủ bằng chứng để thay đổi hệ số mặc định.**

Ở dữ liệu sạch, α = 0,50 đạt 100% HR@1 tại n = 10. Với nhiễu 30%, số lượt có RR thấp hơn V1 là 55 so với 16 ở α = 0,10. Nên kiểm định trên chuỗi độc lập trước khi chọn.

*Bằng chứng* · `metrics_by_alpha.csv` và `robustness_results.csv`. Đây là so sánh trong thí nghiệm đã có.

#### 51. Cần đo gì trước khi cân nhắc triển khai?

**Cần đo tải đồng thời và thời gian chờ khóa, đồng thời đánh giá chất lượng lựa chọn thực.**

Ở 500 mục, P95 của Workflow tăng từ 105,69 lên 132,52 ms dù thời gian trung bình giảm nhẹ. Phép đo cục bộ chưa bao gồm HTTP vào Java. Nên đo nhiều phiên và theo dõi tỷ lệ lỗi trước khi ra quyết định.

*Bằng chứng* · `performance_results.csv` và `scripts/tests/WorkflowBenchmark.java`.

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-13"></a>

## 13. Tra cứu API gợi ý, hội thoại và tác nhân

Các ví dụ dùng khách hàng, thú cưng và UUID tổng hợp. Khi thực hành trong môi trường thử, lấy ID từ phản hồi trước. Không dùng UUID minh họa để tra dữ liệu thật. [Kịch bản bảo vệ](#chuong-11) có phương án ngoại tuyến.

### 13.1. Quy ước đọc hợp đồng

| Phạm vi | Xác thực và quyền | Quy ước |
|---|---|---|
| Java, nhóm dịch vụ | JWT hợp lệ, vai trò `CUSTOMER` và quyền `booking:create` | Áp dụng cho gợi ý trực tiếp, danh sách nhu cầu, sự kiện, phản hồi và hai API Booking Chat. Máy chủ lấy mã khách từ principal. |
| Java, nhóm khác | `CUSTOMER` cho gợi ý sản phẩm. `/tips` yêu cầu đăng nhập. | Kiểm tra quyền sở hữu thú cưng và ngữ cảnh khi sử dụng. |
| Python Recommendation và Agent | Từng lệnh POST cần header `X-Internal-Key` do dịch vụ gọi cung cấp. | Máy khách Web không gọi trực tiếp. Lỗi dùng `detail`. GET kiểm tra tình trạng không cần khóa. |
| Python RAG | `/query` không khai báo phụ thuộc kiểm tra khóa trong hàm xử lý. | Chỉ dùng trong mạng dịch vụ được kiểm soát. Không suy diễn quyền truy cập từ hợp đồng của Agent. |

Mọi POST minh họa đều dùng `application/json`. API Java trả `ApiResponse`, bỏ trường null ở lớp bao. Các ví dụ phản hồi Java phía dưới chỉ ghi phần `data`, đôi khi trích các trường liên quan. Ví dụ đầy đủ khi không có nhu cầu khả dụng và khi từ chối phản hồi trước lúc chọn lần lượt là

```json
{"status":200,"success":true,"message":"Success","data":[],"timestamp":"2026-12-18T08:00:00Z"}
```

```json
{"status":409,"success":false,"message":"OPTION_NOT_SELECTED","timestamp":"2026-12-18T08:01:00Z"}
```

* Với Java, mã nghiệp vụ có thể nằm trong `message`. Không có trường `errorCode` dùng chung. Lỗi chung gồm 400 `Validation failed` kèm lỗi theo trường hoặc `Malformed request body`, 401 `Authentication required`, 403 `Access denied`, 404 kèm thông báo thiếu tài nguyên và 422 kèm thông báo vi phạm nghiệp vụ. Kiểu UUID sai ở đường dẫn thường trả 400. Riêng hai API tương tác có mã lỗi cụ thể ở dưới.
* Chỉ ba thân yêu cầu `Recommendation.Request`, `EventRequest` và `FeedbackRequest` đi qua bộ đọc `ClosedRequest`. Máy chủ từ chối trường lạ, tên trường trùng, dữ liệu thừa sau JSON, số thay enum và số thực thay số nguyên. Không gửi `customerId`, `weights`, `alpha`, `modelVersion` hay điểm vào ba API này.
* POST nội bộ của Recommendation và Agent trả 401 `Internal authentication required` nếu thiếu hoặc sai khóa, 503 khi máy chủ chưa cấu hình khóa, 422 nếu sai cấu trúc. `detail` có thể là chuỗi hoặc danh sách lỗi. Không có cơ chế cấp mã yêu cầu bền vững ở các dịch vụ Python này.
* `LOW_PRICE`, `SHORT_DURATION` và `FAMILIAR_SERVICE` là ba giá trị phân biệt hoa thường, tương ứng với giá thấp, thời lượng ngắn và dịch vụ quen thuộc.

Nguồn quy ước trong `services/backend/src/main/java/com/petcare/platform/` gồm `common/config/SecurityConfig.java`, `common/dto/ApiResponse.java`, `common/exception/GlobalExceptionHandler.java`, `common/security/RestAuthenticationEntryPoint.java` và `ai/controller/RecommendationJson.java`. Các tên lớp Java bên dưới thuộc `ai/controller`, `ai/dto` và `ai/service` nếu không ghi riêng.

### 13.2. GET `/api/v1/ai/recommendations/options`

Khách có quyền đặt lịch tra nhu cầu có thể chọn. Không cần thân hay tham số. `RecommendationController.options` gọi `RecommendationService.needs`, lấy dịch vụ lẻ đang hoạt động, không yêu cầu bác sĩ và không thuộc nhóm lâm sàng đã nhận diện. HTTP 200 trả danh sách theo tên rồi ID. Ví dụ một phần tử trong `data`

```json
[{"id":"20000000-0000-4000-8000-000000000001","name":"Dưỡng mượt","price":100000,"durationMinutes":60}]
```

GET không ghi trạng thái, danh mục hiện tại có thể thay đổi. Danh sách rỗng vẫn là 200. Lỗi quyền 401, 403 dùng quy ước chung.

### 13.3. POST `/api/v1/ai/recommendations`

Khách có quyền đặt lịch yêu cầu gợi ý dịch vụ trực tiếp (DIRECT). Ví dụ yêu cầu đầu tiên khi cờ thử nghiệm bật và Mimi chưa có hồ sơ sở thích

```json
{
  "requestId": "demo-mimi-01",
  "petId": "10000000-0000-4000-8000-000000000001",
  "serviceIds": ["20000000-0000-4000-8000-000000000001"],
  "budget": 300000,
  "maxDurationMinutes": 90
}
```

| Trường | Điều kiện |
|---|---|
| `petId` | UUID bắt buộc của thú cưng đang hoạt động và thuộc khách. |
| `serviceIds` | 1–6 UUID khác nhau, không null, là các nhu cầu lẻ còn khả dụng. |
| `budget` | Có thể bỏ. Từ 0 đến 1.000.000.000 đồng, tối đa hai chữ số thập phân có nghĩa sau dấu phẩy cho luồng ghi nhận. |
| `maxDurationMinutes` | Số nguyên từ 15 đến 210, mặc định 210. |
| `requestId` | Chuỗi tùy chọn, tối đa 80 điểm mã Unicode, không chỉ gồm khoảng trắng, không chứa NUL, mã hóa được bằng UTF-8. Bỏ qua trường này thì máy chủ sinh khóa mới mỗi lần. |
| `priority` | Tùy chọn, một trong ba tiêu chí. Chỉ áp dụng khi vào V2 và có thể sử dụng tiêu chí đó. |

HTTP 200. Cả V1 và V2 ở Java đều trả `recommendations`, tối đa 3 phương án. `candidateCount` là số hợp lệ trước khi cắt. Không có phương án thì trả mảng rỗng và thông báo điều chỉnh. Ví dụ rút gọn với hai phương án

```json
{
  "modelVersion": "knowledge-based-v1",
  "rankingMode": "COLD_START",
  "priorityApplied": false,
  "recommendationId": "40000000-0000-4000-8000-000000000001",
  "generatedAt": "2026-12-18T08:00:00Z",
  "petId": "10000000-0000-4000-8000-000000000001",
  "petName": "Mimi",
  "baselinePrice": 100000,
  "baselineDurationMinutes": 60,
  "budget": 300000,
  "maxDurationMinutes": 90,
  "candidateCount": 2,
  "recommendations": [
    {
      "optionId": "30000000-0000-4000-8000-000000000001",
      "serviceIds": ["20000000-0000-4000-8000-000000000001"],
      "totalPrice": 100000, "durationMinutes": 60, "savings": 0, "score": 82.50,
      "scores": {"needs":40,"price":35,"duration":7.50,"history":0}
    },
    {
      "optionId": "30000000-0000-4000-8000-000000000002",
      "serviceIds": ["20000000-0000-4000-8000-000000000002"],
      "totalPrice": 140000, "durationMinutes": 30, "savings": 0, "score": 80.00,
      "scores": {"needs":40,"price":25,"duration":15,"history":0}
    }
  ]
}
```

DTO đầy đủ có thêm `needs` và `message`. Mỗi phương án còn có `items` theo cấu trúc nhu cầu ở mục 13.2, `reasons` giải thích bằng văn bản và `extraServices`. `reasons` ở đây khác tập mã phản hồi do khách chọn.

`RecommendationWorkflow.recommend` kiểm tra quyền trước khi đọc lại kết quả. Cùng khách, cùng `requestId` và nội dung chuẩn hóa tương đương sẽ dùng lại phương án đã lưu kể cả sau khi học. Thứ tự UUID, số 0 thập phân thừa và việc bỏ giới hạn mặc định 210 không tạo khác biệt. Tên thú cưng lấy theo lần kiểm tra hiện tại. Muốn đánh giá ảnh hưởng của phản hồi phải dùng mã yêu cầu mới.

| HTTP | Điều kiện và thông báo |
|---|---|
| 400 | Lỗi thân yêu cầu, `INVALID_RECOMMENDATION` cho định danh hoặc đầu vào không hợp lệ, `INVALID_BUDGET_PRECISION` nếu ngân sách có phần lẻ vượt hai chữ số sau khi bỏ số 0 cuối mà kèm `requestId` hoặc `priority`. Nếu cả hai đều vắng, ngân sách kiểu cũ này đi V1 không ghi nhận, không có ID tương tác. |
| 401, 403, 404, 422 | Chưa xác thực, thiếu quyền, thú cưng không khả dụng hoặc không thuộc khách, nhu cầu không còn hợp lệ. |
| 409 | `REQUEST_ID_CONFLICT` nếu tái sử dụng khóa với nội dung khác. |
| 503 | `RECOMMENDATION_UNAVAILABLE` cho lỗi truy cập dữ liệu hoặc giao dịch trong workflow. `RecommendationClient.unavailable` trả thông báo tiếng Việt khi Python không đáp ứng hoặc kết quả không vượt qua kiểm tra. |

Các giá trị `rankingMode` của DIRECT gồm `FEATURE_DISABLED`, `COLD_START`, `INVALID_PROFILE`, `EXPLICIT_PRIORITY` và `ADAPTIVE`. Chat có thêm `MIXED_V1`. Chỉ `EXPLICIT_PRIORITY` trả `priorityApplied=true`. Ưu tiên dịch vụ quen thuộc khi chưa có lịch sử và đã có hồ sơ hợp lệ sẽ giữ `ADAPTIVE`.

### 13.4. POST `/api/v1/ai/recommendations/{recommendationId}/events`

Nhóm quyền dịch vụ. UUID trên đường dẫn là mã gợi ý đã nhận. Dùng `DISPLAYED` khi đã thấy thẻ của DIRECT hoặc Chat. `SELECTED` ở đây chỉ dành cho DIRECT. Chat chọn bằng `PLAN`. Ví dụ hai yêu cầu riêng cho B

```json
{"eventType":"DISPLAYED","optionId":"30000000-0000-4000-8000-000000000002"}
```

```json
{"eventType":"SELECTED","optionId":"30000000-0000-4000-8000-000000000002"}
```

Cả hai trường bắt buộc. Cần phương án đã được đưa ra (`OFFERED`), có thể chọn ngay khi chưa có `DISPLAYED`. HTTP 200 bao gồm hai ID, loại sự kiện, thời điểm ghi lần đầu và cờ trùng. Chỉ sự kiện chọn có thêm hạn và khả năng nhận phản hồi tại thời điểm kiểm tra

```json
{
  "recommendationId":"40000000-0000-4000-8000-000000000001",
  "optionId":"30000000-0000-4000-8000-000000000002",
  "eventType":"SELECTED","recordedAt":"2026-12-18T08:01:00Z",
  "duplicate":false,"feedbackDeadline":"2026-12-19T08:01:00Z","feedbackEligible":true
}
```

Lặp cùng sự kiện trên cùng phương án trả 200, `duplicate=true`, giữ thời điểm đầu. `feedbackEligible` có thể thay đổi sau khi phản hồi. Không có lần học nào từ API này.

| HTTP | `message` |
|---|---|
| 400, 401, 403 | `INVALID_EVENT`, `UNAUTHORIZED`, `ACCESS_DENIED` |
| 404 | `RECOMMENDATION_NOT_FOUND` gộp sai phạm vi, thú cưng không khả dụng hoặc sai phương án |
| 409 | `WRONG_SELECTION_FLOW` khi dùng SELECTED của Chat, `CONFLICT` khi đã chọn phương án khác |
| 422, 503 | `NOT_OFFERED`, `EVENT_UNAVAILABLE` |

### 13.5. POST `/api/v1/ai/recommendations/{recommendationId}/feedback`

Nhóm quyền dịch vụ. Đây là yêu cầu riêng, tùy chọn, dành cho DIRECT và Chat sau khi chọn. `optionId` là UUID phương án đã chọn, `reasons` là danh sách không rỗng các mã tiêu chí, không có null. `PreferenceCalculator.canonicalReasons` khử lặp và xếp theo thứ tự enum nên còn 1–3 lý do khác nhau.

```json
{"optionId":"30000000-0000-4000-8000-000000000002","reasons":["SHORT_DURATION"]}
```

Khi ghi mới cần cờ thích nghi bật, chế độ `COLD_START`, `ADAPTIVE` hoặc `EXPLICIT_PRIORITY`, phương án đã cung cấp và chọn, thời gian máy chủ trong khoảng từ lúc chọn đến **trước** 24 giờ sau đó. Thời hạn được kiểm tra lại sau khi lấy khóa hồ sơ. Lần đầu trả HTTP 201, `message` ở lớp bao là `Created`

```json
{
  "recommendationId":"40000000-0000-4000-8000-000000000001",
  "optionId":"30000000-0000-4000-8000-000000000002",
  "reasons":["SHORT_DURATION"],"feedbackCount":1,
  "preferenceUpdated":true,"duplicate":false
}
```

Cùng gợi ý, cùng lựa chọn và cùng tập lý do trả 200, `preferenceUpdated=false`, `duplicate=true`. `feedbackCount` bằng phiên bản tại lần học đã lưu, có thể thấp hơn số hiện tại. `RecommendationFeedbackService.submitFeedback` kiểm tra bản ghi cũ sau xác minh chủ và khóa yêu cầu, trước điều kiện học mới. Việc tắt cờ hay hết hạn không ngăn đọc lại một phản hồi trùng hợp lệ.

| HTTP | `message` và cách xử lý |
|---|---|
| 400, 401, 403 | `INVALID_FEEDBACK`, `UNAUTHORIZED`, `ACCESS_DENIED`. Kiểm tra nội dung và quyền. |
| 404 | `RECOMMENDATION_NOT_FOUND`. Không suy ra gợi ý có thuộc khách khác hay không. |
| 409 | `FEEDBACK_CONFLICT` khi đã ghi nội dung khác, `OPTION_NOT_SELECTED` khi chưa chọn đúng thẻ, `ADAPTIVE_DISABLED` khi tắt cờ. |
| 410, 422 | `FEEDBACK_EXPIRED` khi hết hạn. `FEEDBACK_NOT_ELIGIBLE` khi sai chế độ hoặc đồng hồ còn trước thời điểm chọn. |
| 503 | `FEEDBACK_UNAVAILABLE` khi giao dịch học không thành công. Giữ nội dung để gửi lại. |

Ánh xạ phản hồi và lỗi tương tác căn cứ vào `RecommendationInteractionController`, `RecommendationInteractions.record`, `RecommendationInteractions.submit` và `FeedbackPolicy`.

### 13.6. POST `/api/v1/ai/booking-chat`

Nhóm quyền dịch vụ. Mỗi POST tương ứng một lượt hội thoại. Ví dụ riêng, bắt đầu từ một tài khoản thử có một thú cưng và chưa có hồ sơ sở thích

```json
{"requestId":"chat-demo-01","action":"MESSAGE","message":"Gợi ý dưỡng mượt, 300k, 90 phút"}
```

* Bắt buộc có `requestId` không trống, tối đa 80 theo ràng buộc DTO, qua cả `validateId`, và `action` theo danh sách dưới đây. Khởi tạo bằng `START`, `MESSAGE` hoặc `FROM_CARE`. `FROM_CARE` mở cuộc trò chuyện riêng. `MESSAGE` và `FROM_CARE` yêu cầu `message` không trắng. `message` và `previousQuestion` tối đa 2.000 ký tự mỗi trường.
* Tiếp tục bằng `conversationId` (UUID) và `revision` mới nhất. Tùy hành động có `choiceId`, `draftId`, `recommendationId`, `optionId` dạng UUID và `serviceIds` tối đa 100 UUID không null. `priority` không nằm trong DTO Chat. Ưu tiên đến từ lời nhắn của khách ở chính lượt đó.
* Ngoài ba hành động mở phiên, DTO nhận `PET`, `SERVICE`, `EDIT_SERVICES`, `TOGGLE_SERVICE`, `DONE_SERVICES`, `SLOT`, `PLAN`, `CONFIRM` cùng `PROFILE_BEGIN`, `PROFILE_PICK`, `PROFILE_CHANGE`, `PROFILE_SAVE`, `PROFILE_CANCEL`, `PROFILE_EDIT` và `PROFILE_SKIP`. Trạng thái hội thoại quyết định hành động nào khả dụng. Không xác nhận bản nháp khi diễn tập.

HTTP 200 trả `conversationId`, `revision`, `currentDatetime`, `stage`, `answer`, `choices`, `slots`, `draft`, `booking`, `messages`, `tools` và `petId`. Các trường `feedbackPrompt`, `pendingFeedback` xuất hiện tùy trạng thái. Dưới đây trích riêng thẻ hạng 2 trong `choices` của lượt đầu

```json
{
  "id":"7408274f-db65-3280-b4ee-44ce1d9ea84f","action":"PLAN","label":"Gói siêu tốc",
  "detail":"140.000 ₫ · 30 phút\nĐáp ứng đủ 1 nhu cầu đã chọn. Thời lượng ngắn nhất trong các phương án đang so sánh.",
  "recommendationId":"40000000-0000-4000-8000-000000000002",
  "optionId":"30000000-0000-4000-8000-000000000003",
  "rank":2,"modelVersion":"knowledge-based-v1","feedbackEligible":false
}
```

Giữ thứ tự thẻ trả về. `rank` tính trong từng gợi ý sau khi lọc, bắt đầu từ 1. Thẻ V2 có thể có `personalizationReason`. Để chọn, dùng `choiceId=choices[i].id` của thẻ trong phản hồi gần nhất, đúng phiên và phiên bản hiện tại. Hai ID ghi nhận có thể bỏ để tương thích máy khách cũ, nếu gửi phải khớp thẻ. Ví dụ lượt tiếp theo

```json
{
  "conversationId":"50000000-0000-4000-8000-000000000001","revision":1,
  "requestId":"chat-demo-02","action":"PLAN",
  "choiceId":"7408274f-db65-3280-b4ee-44ce1d9ea84f",
  "recommendationId":"40000000-0000-4000-8000-000000000002",
  "optionId":"30000000-0000-4000-8000-000000000003"
}
```

`ChatPlan` đối chiếu thẻ cuối, thú cưng, nguồn và dữ liệu dịch vụ. Với thẻ có ghi nhận, `PLAN` hợp lệ lưu `SELECTED` trong giao dịch của lượt Chat. Không tự học. Trong ví dụ, Chat hỏi ngày và có thể mời phản hồi. Dùng đúng hai mã của lời mời khi gửi theo mục 13.5. Máy khách cũ có phiên hoàn toàn thiếu dữ liệu ghi nhận có thể đi nhánh `selectLegacy`.

| Tình huống | Hợp đồng |
|---|---|
| Thử lại | Cùng khách và mã lượt mở sẽ tìm lại phiên. Chỉ phát lại nếu khớp lượt cuối và hàm băm DTO. Giữ nguyên cả thân yêu cầu khi mất kết nối. Lời mời có thể được đánh giá lại. |
| 400, 401, 403, 404, 422 | Lỗi nhập liệu, xác thực, quyền, phiên hoặc thú cưng không tìm thấy, hành động không hợp lệ. Các lỗi nghiệp vụ có thể là thông báo tiếng Việt. |
| 409 | `CHAT_CHANGED` khi phiên, nội dung, định danh đã dùng hoặc lựa chọn không còn khớp. `CHAT_EXPIRED` khi phiên hết hạn. `DRAFT_CHANGED` khi xác nhận sai bản nháp. Các mã này là tiền tố trong thông báo. |
| Không gọi được dịch vụ phụ trợ | Có thể trả 503. Riêng lỗi Agent 503 ngay lần gọi đầu có nhánh trả 200 với `stage=AGENT_BUSY`. Khi đã có kết quả công cụ hợp lệ, Chat có thể giữ các lựa chọn dù bước giải thích thất bại. |

### 13.7. GET `/api/v1/ai/booking-chat/{conversationId}`

Nhóm quyền dịch vụ. Không gửi thân. Ví dụ `GET /api/v1/ai/booking-chat/50000000-0000-4000-8000-000000000001` sau khi chọn, trước khi phản hồi

```json
{
  "conversationId":"50000000-0000-4000-8000-000000000001","revision":2,
  "stage":"DATE","choices":[],"slots":[],
  "feedbackPrompt":{
    "recommendationId":"40000000-0000-4000-8000-000000000002",
    "optionId":"30000000-0000-4000-8000-000000000003",
    "feedbackDeadline":"2026-12-19T08:01:00Z","feedbackEligible":true
  }
}
```

HTTP 200 trả cùng cấu trúc như POST. `BookingChatService.get` đọc phản hồi cuối theo chủ và phiên còn hạn. `ChatFeedback.refresh` cập nhật khả năng phản hồi. `START` và GET xét tối đa 5 lời mời Chat còn đủ điều kiện của khách, GET loại lời mời đang hiện khỏi danh sách chờ. Lặp GET không thêm lượt, không gia hạn phiên 24 giờ từ lúc mở. UUID sai dạng trả 400. Thiếu xác thực hoặc quyền trả 401, 403. Sai chủ, thiếu phản hồi đã lưu hoặc hết hạn trả 404. Sau 409 do thay đổi phiên, tải lại trước khi yêu cầu khách chọn lại.

### 13.8. POST `/api/v1/ai/recommendations/products`

`RecommendationController.products` yêu cầu vai trò `CUSTOMER` ở phương thức. `ProductRecommendationService.Request` nhận `petId` bắt buộc, `budget` nguyên dương không quá 1.000.000.000, có thể kèm tối đa 3 UUID danh mục trong `categoryIds` và một `bookingId`. Ví dụ

```json
{"petId":"10000000-0000-4000-8000-000000000001","budget":150000,"categoryIds":["80000000-0000-4000-8000-000000000001"]}
```

HTTP 200 có `data` theo đúng dạng `products-v1` minh họa ở mục 13.10. Java đối chiếu thú cưng, đơn, giá, thành phần và điều kiện phù hợp của sản phẩm. Lỗi chung 400, 401, 403. `ShopOrders.checkContext` có thể trả 404 khi thú cưng hoặc lịch không khả dụng, 422 khi sai liên kết. Các vấn đề hồ sơ như thiếu loài hợp lệ cũng có thể trả 422. Python lỗi hay kết quả bất hợp lệ trả 503. Đây là truy vấn trên dữ liệu hiện tại, không có khóa phát lại, không tạo đơn và không cập nhật EMA.

### 13.9. POST `/recommend` của Python Recommendation

Chỉ dùng nội bộ với khóa dịch vụ, xử lý tại `ai/recommendation/main.py`. Java cung cấp danh mục và lịch sử, Python không tự tra danh tính khách. Ví dụ V2 sau một lần học

```json
{
  "modelVersion":"adaptive-v2","includeDiagnostics":true,
  "serviceIds":["20000000-0000-4000-8000-000000000001"],
  "historyServiceIds":[],"budget":300000,"maxDurationMinutes":90,
  "weights":{"price":"0.525","duration":"0.325","history":"0.15"},
  "catalog":[
    {"id":"20000000-0000-4000-8000-000000000001","name":"Dưỡng mượt","price":100000,"durationMinutes":60},
    {"id":"20000000-0000-4000-8000-000000000002","name":"Gói siêu tốc","price":140000,"durationMinutes":30,
     "includedServiceIds":["20000000-0000-4000-8000-000000000001","20000000-0000-4000-8000-000000000003"]},
    {"id":"20000000-0000-4000-8000-000000000003","name":"Ủ mềm","price":50000,"durationMinutes":15}
  ]
}
```

| Thành phần | Kiểm tra và mặc định |
|---|---|
| Nhu cầu | `serviceIds` gồm 1–6 UUID khác nhau, có trong `catalog`, không phải gói. Danh mục không trùng ID. `historyServiceIds` mặc định rỗng. |
| Dịch vụ | Có ID, tên dài ít nhất một ký tự, giá hữu hạn không âm, thời lượng 1–210 phút. `includedServiceIds` và `coveredServiceIds` mặc định rỗng. |
| Giới hạn | Ngân sách tùy chọn từ 0 đến 1.000.000.000. Giới hạn 15–210 phút, mặc định 210. V2 yêu cầu số phút kiểu nguyên thực sự. Tiền V2 tối đa `9999999999999.99` và biểu diễn được theo đơn vị 0,01. |
| V1 | `knowledge-based-v1` là mặc định. Phải bỏ hẳn `weights`, kể cả khi định gửi null. |
| V2 | `adaptive-v2` cần đúng ba trọng số dạng chuỗi thập phân, mỗi chuỗi tối đa 128 ký tự, phần mũ nếu có tối đa ba chữ số. Mỗi giá trị trong [0,1], độ lệch tổng so với 1 không quá `1e-9`. |
| Chẩn đoán | `includeDiagnostics` là boolean, mặc định false. Bật để nhận `diagnostics` và chuỗi `rawScore`, `features.price`, `features.duration`, `features.history` trên từng phương án. |

HTTP 200 gồm `modelVersion`, `baselinePrice`, `baselineDurationMinutes`, `candidateCount`, `message` và tối đa 3 phương án trong `recommendations` của V1 hoặc `options` của V2. Trích các điểm và cực tiểu trong phản hồi trên

```json
{
  "modelVersion":"adaptive-v2","candidateCount":2,
  "diagnostics":{"minPrice":100000,"minDurationMinutes":30},
  "options":[
    {"serviceIds":["20000000-0000-4000-8000-000000000002"],"score":82.00,
     "rawScore":"0.7000000000000000000000000000000000",
     "features":{"price":"0.7142857142857142857142857142857143","duration":"1","history":"0"}},
    {"serviceIds":["20000000-0000-4000-8000-000000000001"],"score":81.25,
     "rawScore":"0.6875","features":{"price":"1","duration":"0.5","history":"0"}}
  ]
}
```

Mỗi phương án đầy đủ còn có `items`, `totalPrice`, `durationMinutes`, `savings`, `scores`, `reasons` và `extraServices`. ID ghi nhận do Java cấp. Nếu không còn ứng viên thì cực tiểu trong chẩn đoán là null. Lỗi 401, 503 theo quy ước nội bộ, 422 gồm các lỗi xác thực dữ liệu và lỗi chấm điểm như `Weights must sum to one`. Tính lại trên cùng đầu vào không ghi dữ liệu, không truy hồi bản chụp.

### 13.10. POST `/recommend-products` của Python Recommendation

Cùng khóa nội bộ, dùng `ProductRequest` và `rank_products` ở `ai/recommendation/products.py`. Độc lập với xếp hạng dịch vụ.

```json
{
  "pet":{"species":"CAT","weight":4,"allergies":[]},"budget":150000,
  "categoryIds":[],"bookingServiceIds":[],"serviceNames":{},
  "catalog":[{
    "variantId":"70000000-0000-4000-8000-000000000001",
    "categoryId":"80000000-0000-4000-8000-000000000001",
    "category":"CARE","species":"CAT","label":"Lược chải","price":90000,"available":true
  }]
}
```

`pet.species` là `DOG` hoặc `CAT`. Ngân sách nguyên dương tối đa 1.000.000.000. `catalog` bắt buộc, không trùng `variantId`. Mỗi biến thể có mã danh mục, nhóm `FOOD`, `CLOTHING` hoặc `CARE`, loài (có thể là `BOTH`), nhãn, giá nguyên dương và trạng thái khả dụng. `minWeightKg`, `maxWeightKg` và `allergenTags` phục vụ lọc. Ba trường ngữ cảnh `categoryIds`, `bookingServiceIds` và `serviceNames` có thể bỏ. HTTP 200 ví dụ

```json
{
  "modelVersion":"products-v1",
  "recommendations":[{
    "variantIds":["70000000-0000-4000-8000-000000000001"],
    "totalPrice":90000,"score":41.6,
    "reasons":["Sản phẩm vệ sinh dành cho loài của bé.","Còn dư 60.000 ₫ trong ngân sách."]
  }],
  "message":"Các lựa chọn trong ngân sách 150.000 ₫."
}
```

Không có phương án trả 200 với mảng rỗng. Lỗi 401, 503 như mục 13.1, 422 khi sai kiểu, miền giá trị hoặc `Duplicate variant IDs`. Không lưu trạng thái và không có mã phát lại.

### 13.11. POST `/step` của Python Agent và công cụ `recommend_services`

Chỉ Java gọi bằng khóa nội bộ. Đây là **một bước** tạo câu trả lời hoặc yêu cầu công cụ, có thể gọi nhà cung cấp bên ngoài nếu đã cấu hình. Không chạy ví dụ này với nhà cung cấp thật khi bảo vệ. `ai/agent/main.py` khai báo `StepRequest`, `available_tools` và `parse_assistant`.

```json
{
  "messages":[{"role":"user","content":"So sánh dưỡng mượt, 300k, 90 phút"}],
  "context":{
    "pets":[{"id":"p1","name":"Mimi"}],
    "catalogColumns":["id","name","price","durationMinutes","components"],
    "catalog":[["s2","Dưỡng mượt",100000,60,[]]],
    "selection":{"petId":"p1","bookingAlreadyCreated":false},"offeredSlots":[]
  }
}
```

* `messages` có 1–40 phần tử. Vai trò được phép là `user`, `assistant`, `tool`. Nội dung là chuỗi, riêng `assistant` có gọi công cụ có thể để null. Tổng độ dài sau tuần tự hóa theo `validate_messages` không quá 100.000 ký tự.
* `context` là đối tượng, `selection` nếu có phải là đối tượng. `pets`, `catalog` và `offeredSlots` nếu có là danh sách, mỗi thú cưng là đối tượng. Danh sách trống có thể làm ẩn công cụ. Ví dụ không cung cấp công cụ gợi ý dịch vụ khi `pets` hoặc `catalog` là danh sách rỗng, khi đang tra giờ theo `slotSearch` hoặc khi đã tạo lịch.
* HTTP 200 có `assistant`, `provider`, `model`, `usage` và `latencyMs`. Trích trường `assistant` từ một phản hồi minh họa dùng tham chiếu ngắn như kiểm thử HTTP của Chat. `function.arguments` là **chuỗi JSON**.

```json
{
  "assistant":{
    "role":"assistant","content":null,
    "tool_calls":[{
      "id":"suggest","type":"function",
      "function":{"name":"recommend_services","arguments":"{\"serviceIds\":[\"s2\"],\"budget\":300000,\"maxDurationMinutes\":90}"}
    }]
  }
}
```

`recommend_services` là tên công cụ, không có đường dẫn HTTP riêng. `RecommendArguments` mô tả 1–6 ID dịch vụ, mã thú cưng tùy chọn, ngân sách 0–1.000.000.000, giới hạn 15–210 phút và `priority` tùy chọn. Trong trao đổi, `BookingChatService.agentReferences` dùng mã ngắn cho thú cưng, dịch vụ và khung giờ. `resolveAgentReferences` đổi mã về UUID trước khi Java kiểm tra quyền sở hữu, dịch vụ lẻ, giới hạn và trường được phép. `parse_assistant` kiểm tra các khóa cùng giá trị ưu tiên của công cụ dịch vụ, Java kiểm tra lại dữ liệu thực tế. `ChatRecommendationWorkflow.Turn.recommend` xác định ưu tiên từ câu của khách ở lượt `MESSAGE`.

Kết quả công cụ gửi lại qua tin `tool` gắn `tool_call_id`. Phần gợi ý dịch vụ gồm `message` và `recommendations` với `serviceIds`, `names`, `totalPrice`, `durationMinutes`, `reasons`. Không chuyển trọng số, điểm nội bộ hoặc ID phản hồi cho mô hình. Các công cụ còn lại là `get_user_pets`, `get_services`, `search_products`, `get_pet_care_history`, `recommend_products`, `find_available_slots`, `prepare_booking_draft` và `ask_care_knowledge`. Không có công cụ gửi phản hồi hay xác nhận lịch.

Giới hạn mỗi phản hồi là 3 lời gọi công cụ. Java giới hạn vòng lặp ở 7 vòng, tối đa 12 lần thực thi công cụ và dùng hạn chung 45 giây. Lỗi 401, 422 theo quy ước. Trường hợp 503 có thể do thiếu khóa nội bộ, `Agent model not configured`, `Agent providers temporarily rate limited` hoặc `Agent model temporarily unavailable`. Không có cam kết kết quả giống nhau hay khử trùng lặp tại `/step`. Máy khách thử lại theo mã lượt của Booking Chat.

### 13.12. API tư vấn liên quan tới `ask_care_knowledge`

#### POST `/api/v1/ai/tips` của Java

`AiController.getTip` nhận yêu cầu đã xác thực, chuyển đến `AiChatOrchestrator.respond`. Đây cũng là bộ điều phối được gọi trong Java khi thực thi công cụ kiến thức. `question` bắt buộc, không trắng, tối đa 2.000 ký tự. `conversationId` và `petId` là UUID tùy chọn. Ví dụ yêu cầu và trích `data` khi chào hỏi

```json
{"question":"Xin chào","petId":"10000000-0000-4000-8000-000000000001"}
```

```json
{"mode":"faq","answer":"Chào bạn! Hôm nay mình có thể giúp gì cho bạn?","status":"success","conversationId":"60000000-0000-4000-8000-000000000001","sources":[]}
```

HTTP 200 có thể kèm `urgency`, `followUpQuestions`, `disclaimer` và nguồn tùy chế độ. Lỗi 400 nội dung sai, 401 chưa đăng nhập, 403 `Pet does not belong to user` khi không xác minh được thú cưng. Không có khóa khử trùng lặp. `conversationId` giúp nối ngữ cảnh tư vấn, không thay thế `requestId` của Booking Chat.

#### POST `/query` của RAG

`AiService.askPublicCare` có thể dùng bộ nhớ đệm hoặc gọi `/query` qua `callRag`. `ai/rag/main.py` định nghĩa `QueryRequest` với `question` dài 1–2.000 ký tự cùng các trường tùy chọn `species`, `category`, `topK` (1–12), `role`, `pets`. Ví dụ đầu vào tổng hợp và dạng kết quả 200 **nếu không khớp** tài liệu

```json
{"question":"Chăm sóc bộ lông của mèo thế nào?","category":"pet_care","species":"CAT"}
```

```json
{"answer":"Chưa có tài liệu phù hợp trong cơ sở tri thức. Với vấn đề sức khỏe, hãy liên hệ bác sĩ thú y.","sources":[],"confidence":0.0,"provider":"none","model":null,"embeddingModel":null,"latencyMs":2}
```

`category=pet_care` chọn từ danh mục chăm sóc. Các nhánh khác có thể dùng tìm kiếm và sinh câu trả lời. Khi có kết quả, `sources` mô tả nguồn tương ứng. HTTP 400 nếu sau cắt khoảng trắng không còn nội dung, 422 khi sai hợp đồng, 502 kèm `detail` tiếng Việt khi tra cứu hoặc sinh câu trả lời thất bại. Không có khóa chống gửi lặp. Không bảo đảm cùng câu trả lời ở các lần chạy. Việc gọi thật có thể sử dụng dịch vụ mô hình bên ngoài.

### 13.13. Kiểm tra tình trạng hai dịch vụ nội bộ

Hai dịch vụ có đường dẫn GET trùng tên trên hai máy chủ riêng. Không có thân yêu cầu, tham số hay khóa cho các GET này. Đây là truy vấn đọc có thể lặp lại. HTTP 200 với `degraded` vẫn cho biết cấu hình chưa đủ. Không có mã lỗi nghiệp vụ riêng cho các lệnh này.

| Dịch vụ | GET | Ví dụ JSON trả về (Agent trích một phần) |
|---|---|---|
| Recommendation | `/` | `{"service":"PetCare AI Recommendation","modelVersion":"knowledge-based-v1"}` |
| Recommendation | `/health` | `{"status":"ok","modelVersion":"knowledge-based-v1"}` |
| Agent | `/` | `{"service":"PetCare Booking Agent","provider":null,"model":null}` |
| Agent | `/health` | `{"status":"degraded","configured":{"internalKey":true,"llmKey":false}}` |

Phiên bản ở `/health` của Recommendation là hằng mặc định V1. Kiểm tra V2 bằng phản hồi gợi ý cụ thể. Dữ liệu tình trạng Agent phản ánh cấu hình và thống kê tiến trình, không chứng minh đã gọi nhà cung cấp thành công.

Đối chiếu kiểm thử tại `services/backend/src/test/java/com/petcare/platform/ai/service/DirectRecommendationIntegrationTest.java`, `services/backend/src/test/java/com/petcare/platform/ai/service/ChatRecommendationIntegrationTest.java`, `ai/recommendation/tests/test_recommend_api.py`, `ai/recommendation/tests/test_products.py` và `ai/agent/tests/test_agent.py`. Ví dụ JSON diễn giải hợp đồng, không phải bản ghi lưu lượng từ khách thật.

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-14"></a>

## 14. Ma trận truy vết yêu cầu, mã nguồn và kiểm thử

Ma trận giúp lần từ một phát biểu khi bảo vệ đến vị trí hiện thực và kiểm thử tương ứng. Mỗi dòng nêu một ca tiêu biểu, không dùng số dòng làm tổng số bài kiểm thử. Trong kho mã, thay tiền tố ở đầu đường dẫn bằng thư mục tương ứng bên dưới. Đường dẫn còn lại tính từ gốc kho mã. Bản ZIP tài liệu chỉ trích tên tệp và tên ca, không yêu cầu mở mã nguồn để đọc kết quả.

| Tiền tố | Thư mục từ gốc kho mã |
|---|---|
| `B/` | `services/backend/src/main/java/com/petcare/platform/` |
| `S/` | `services/backend/src/main/java/com/petcare/platform/ai/service/` |
| `C/` | `services/backend/src/main/java/com/petcare/platform/ai/controller/` |
| `R/` | `services/backend/src/main/java/com/petcare/platform/ai/repository/` |
| `D/` | `services/backend/src/main/java/com/petcare/platform/ai/domain/` |
| `M/` | `services/backend/src/main/resources/db/migration/` |
| `T/` | `services/backend/src/test/java/com/petcare/platform/ai/service/` |
| `TD/` | `services/backend/src/test/java/com/petcare/platform/ai/domain/` |
| `I/` | `services/backend/src/test/java/com/petcare/platform/integration/` |
| `P/` | `ai/recommendation/` |
| `W/` | `web/src/components/` |

Ký hiệu trong cột kết quả phân biệt nguồn bằng chứng với tiền tố tệp. Tất cả ca được dẫn đều có kết quả đạt trong phạm vi mô tả. Đánh giá mức hoàn thành của từng nhóm chức năng nằm trong [kiểm toán cuối](#chuong-16).

| Mã bằng chứng | Phạm vi và thời điểm |
|---|---|
| **J** | Ca Java đã chạy ở bước trước. Đã đối chiếu tên ca trong XML của Maven Surefire. Tên phương thức tham số hóa được ghi một lần, bỏ chỉ số bản chạy. |
| **H** | Cũng có XML Java, đồng thời có kiểm thử qua HTTP tới backend cục bộ. Xem `logs/bao-cao-2.7.md` và `logs/bao-cao-2.8.md`. Điểm cuối Agent cục bộ có thể dùng câu trả lời giả lập của mô hình. |
| **A** | Kiểm thử Python của Agent hoặc RAG ghi ở `logs/bao-cao-2.8.md`. Chưa kiểm chứng nhà cung cấp LLM bên ngoài. |
| **W** | Kiểm thử Chromium ở `logs/bao-cao-2.9.md`, gồm 1 kịch bản tích hợp backend thử nghiệm và 12 kịch bản dùng dữ liệu hoặc phản hồi giả lập. |
| **P** | Bước 3.1 chạy lại 62/62 bài Python Recommendation đạt, đã gồm kiểm thử sản phẩm. Kiểm thử hợp đồng FastAPI ở đây dùng TestClient. |
| **E** | Bước 3.1 chạy lại 16/16 bài của `scripts/tests/test_evaluate_recommendation.py` đạt. |
| **N** | Bước 3.1 chạy lại 6/6 bài Node của `web/src/components/recommendation.test.js` đạt. |

Ở Bước 3.1 chỉ ba bộ kiểm thử **P**, **E** và **N** được chạy lại. Java, HTTP qua máy chủ thật và trình duyệt là bằng chứng đã lưu từ các bước trước. Không cộng các lượt chạy trùng. Khi đối chiếu 70 dòng dưới đây, đã kiểm tra sự hiện diện của tệp, tên hàm hoặc đối tượng và tên ca trong mã. Cả 44 dòng **J** hoặc **H** đều có tên ca tương ứng trong các báo cáo XML tại `services/backend/target/surefire-reports/`. Các bộ XML được dẫn có số lỗi, thất bại và bỏ qua đều bằng 0. Đây là kết quả của các lần chạy đã lưu, việc tra cứu tên không thay cho kiểm thử lại.


### 14.1. Dữ liệu và định danh

| Yêu cầu | Thành phần | Tệp mã nguồn | Phương thức hoặc đối tượng | Tệp kiểm thử và tên ca | Kết quả |
|---|---|---|---|---|---|
| Nâng cấp lược đồ | Flyway | `M/V47__adaptive_recommendation.sql` | `uq_chat_initial_request` | `I/AdaptiveRecommendationMigrationTest.java`<br>`upgradesV46PreservingOldSessionsAndScopesRetriesPerCustomer` | **J** · Nâng từ V46 giữ phiên cũ, giới hạn mã mở phiên theo khách. |
| Cô lập yêu cầu và lựa chọn | Khóa ngoại | `M/V47__adaptive_recommendation.sql` | `fk_feedback_option` | `I/AdaptiveRecommendationMigrationTest.java`<br>`feedbackBindsOptionRequestAndProfileAndCannotRepeatOrReuseRevision` | **J** · Loại sai phương án, sai hồ sơ, lặp yêu cầu hoặc phiên bản. |
| Trọng số ban đầu | Miền sở thích | `D/RecommendationPreference.java` | `Weights.defaults` | `TD/RecommendationPreferenceTest.java`<br>`defaultWeightsMatchV47To34DecimalPlaces` | **J** · Giá trị mặc định khớp biểu thức V47. |
| Bản chụp | Miền theo dõi | `D/RecommendationTracking.java` | `Request.engineSnapshot` | `TD/RecommendationTrackingTest.java`<br>`snapshotsAreCopiedOnInputAndOutputAndOmittedFromDiagnostics` | **J** · Bản chụp được sao chép khi nhận và đọc. |
| Nhận diện yêu cầu | SHA-256 | `S/RecommendationRequestIdentity.java` | `Input.canonicalJson` | `T/RecommendationRequestIdentityTest.java`<br>`formatV1MatchesIndependentDigestAndProtectsBytes` | **J** · Đối chiếu dấu băm độc lập và bảo vệ mảng byte. |
| Gửi lại chính xác | Định danh | `S/RecommendationRequestIdentity.java` | `classify` | `T/RecommendationRequestIdentityTest.java`<br>`classifiesMissingRetryAndChangedContent` | **J** · Phân biệt mới, trùng và xung đột nội dung. |
| Ghi đồng thời | Kho theo dõi | `R/RecommendationTrackingRepository.java` | `save` | `I/RecommendationTrackingRepositoryTest.java`<br>`concurrentInsertsReturnOnePersistedGraph` | **J** · Các tác vụ đọc cùng một bộ dữ liệu đã ghi. |
| Đọc hồ sơ | Kho sở thích | `R/RecommendationPreferenceRepository.java` | `findByCustomerAndPet` | `I/RecommendationPreferenceFeedbackRepositoryTest.java`<br>`readingAbsentProfileDoesNotInitializeIt` | **J** · Tra cứu khi chưa có hồ sơ không tạo dòng. |
| Trùng phản hồi | Kho phản hồi | `R/RecommendationFeedbackRepository.java` | `insertIfAbsent` | `I/RecommendationPreferenceFeedbackRepositoryTest.java`<br>`duplicateInsertReturnsOriginalEvenForAnotherOptionReasonsOrSnapshot` | **J** · Kho trả dòng cũ. Dịch vụ chịu trách nhiệm xác định xung đột. |

### 14.2. Ràng buộc, định tuyến và xếp hạng

| Yêu cầu | Thành phần | Tệp mã nguồn | Phương thức hoặc đối tượng | Tệp kiểm thử và tên ca | Kết quả |
|---|---|---|---|---|---|
| Danh mục | Dữ liệu Java | `S/RecommendationService.java` | `catalog` | `T/RecommendationServiceTest.java`<br>`excludesInactiveAndClinicalServicesAndSendsCompletedHistory` | **J** · Loại dịch vụ ngừng hoạt động, lâm sàng và xét lịch sử hoàn thành. |
| Khởi đầu lạnh | Bộ định tuyến | `S/RecommendationRouting.java` | `select` | `T/RecommendationRoutingTest.java`<br>`absentZeroInvalidAndDatabaseFailureDiffer` | **J** · Phân biệt thiếu hồ sơ, số phản hồi bằng 0, hồ sơ lỗi và lỗi truy cập. |
| Cờ mặc định | Cấu hình | `services/backend/src/main/resources/application.yml` | `adaptive-enabled` | `T/RecommendationFeedbackServiceTest.java`<br>`applicationYamlDefaultsToDisabledAndRecognizesTheEnvironmentFlag` | **J** · V2 mặc định tắt, có thể đọc cờ môi trường. |
| Ưu tiên tức thời | Luồng trực tiếp | `S/RecommendationRouting.java` | `select` | `T/DirectRecommendationIntegrationTest.java`<br>`prioritiesAreTemporaryAndDisabledFlagPreservesProfileAndFeedbackRetry` | **H** · Ưu tiên chỉ áp dụng theo lượt. Tắt cờ giữ hồ sơ hiện có. |
| Dịch vụ quen | Định tuyến | `S/RecommendationRouting.java` | `select` | `T/RecommendationRoutingTest.java`<br>`familiarNeedsHistoryAndNeverWritesTheProfile` | **J** · Khi thiếu lịch sử, không áp dụng riêng tiêu chí quen thuộc. |
| Sinh phương án | Python | `P/main.py` | `generate_plans` | `P/tests/test_recommend_api.py`<br>`test_coverage_combo_uncovered_single_and_limits` | **P** · Ghép gói với dịch vụ lẻ còn thiếu rồi lọc giới hạn. |
| So sánh công bằng | Python | `P/main.py` | `rank` | `P/tests/test_recommend_api.py`<br>`test_same_pool_before_ranking_with_no_mutation` | **P** · Hai nhánh dùng chung tập trước xếp hạng và giữ nguyên đầu vào. |
| Điểm V1 | Python | `P/main.py` | `rank_v1` | `P/tests/test_recommend_api.py`<br>`test_v1_rounds_components_independently_of_diagnostics` | **P** · Làm tròn từng thành phần trước khi cộng. |
| Xếp hạng thích nghi | Python | `P/adaptive.py` | `rank_adaptive` | `P/tests/test_adaptive.py`<br>`test_fourth_in_v1_wins_in_v2` | **P** · Ứng viên thứ tư ở V1 có thể lên hạng nhất. |
| Giá bằng 0 | Đặc trưng | `P/adaptive.py` | `_score` | `P/tests/test_adaptive.py`<br>`test_zero_price` | **P** · Kiểm tra quy ước giá miễn phí. |
| Thứ tự khi bằng điểm | Python | `P/adaptive.py` | `rank_adaptive` | `P/tests/test_adaptive.py`<br>`test_canonical_tie_breaks_in_every_permutation` | **P** · Hoán vị đầu vào không làm đổi thứ tự đồng điểm. |
| Điểm thô | Python | `P/adaptive.py` | `_score` | `P/tests/test_adaptive.py`<br>`test_display_tie_resolved_by_full_raw_score` | **P** · V2 vẫn phân biệt khi điểm hiển thị bằng nhau. |
| Kiểm chứng kết quả | Đối chiếu Java | `S/RecommendationValidator.java` | `validate` | `T/RecommendationContractTest.java`<br>`bothMinimaCanBeOutsideTopThree` | **J** · Tính cực tiểu trên toàn tập, kể cả khi cả hai nằm ngoài Top 3. |
| Lỗi dịch vụ | HTTP nội bộ | `S/RecommendationClient.java` | `recommend` | `T/RecommendationContractTest.java`<br>`realReadTimeoutReturns503WithoutFallback` | **J** · Quá hạn đọc trả 503, không tự dựng kết quả. |
| Bảo vệ API nội bộ | FastAPI | `P/main.py` | `require_internal_key` | `P/tests/test_recommend_api.py`<br>`test_internal_auth_and_products` | **P** · Kiểm tra yêu cầu khóa ở tuyến dịch vụ và sản phẩm. |
| Phân hệ sản phẩm | Python | `P/products.py` | `rank_products` | `P/tests/test_products.py`<br>`test_hard_filters_and_combos` | **P** · Kiểm tra điều kiện loại và ghép sản phẩm bằng thuật toán riêng. |

### 14.3. Theo dõi, EMA, giao dịch và quyền truy cập

| Yêu cầu | Thành phần | Tệp mã nguồn | Phương thức hoặc đối tượng | Tệp kiểm thử và tên ca | Kết quả |
|---|---|---|---|---|---|
| Học qua DIRECT | Điều phối | `S/RecommendationWorkflow.java` | `recommend` | `T/DirectRecommendationIntegrationTest.java`<br>`realFeedbackReversesRankAndRetriesDoNotLearnAgain` | **H** · Sau một lý do thời lượng, B vượt A. Gửi lại không tăng số lần học. |
| Kiểm soát đầu vào | API trực tiếp | `C/RecommendationController.java` | `recommend` | `T/DirectRecommendationIntegrationTest.java`<br>`scopeAndStrictInputAreEnforcedByAuthenticatedHttp` | **H** · Kiểm tra danh tính, phạm vi và từ chối trường ngoài hợp đồng. |
| Thú cưng ngừng hoạt động | Giao dịch ghi | `S/RecommendationWorkflow.java` | `recommend` | `T/DirectRecommendationIntegrationTest.java`<br>`deactivationWhileWaitingForPythonPreventsSaving` | **H** · Kiểm tra lại trước ghi chặn yêu cầu mất hiệu lực. |
| Đề xuất nguyên tử | Theo dõi | `S/RecommendationTrackingService.java` | `recordGeneratedAndOffered` | `T/RecommendationTrackingServiceIntegrationTest.java`<br>`offerFailureAfterRealInsertRollsBackRequestAndOptions` | **J** · Lỗi khi ghi đề xuất hoàn tác cả yêu cầu và phương án. |
| Sự kiện | API tương tác | `C/RecommendationInteractionController.java` | `events` | `T/DirectRecommendationIntegrationTest.java`<br>`selectionAndFeedbackRespectOfferScopeSourceAndDeadline` | **H** · Kiểm tra phương án được gửi, nguồn và thời hạn. |
| Chọn trước hiển thị | Theo dõi | `S/RecommendationTrackingService.java` | `recordDirectSelection` | `T/RecommendationInteractionIntegrationTest.java`<br>`selectWithoutDisplayThenRetryAfterLateDisplayKeepsBothTimesAndSnapshots` | **J** · Chọn không bắt buộc đã báo hiển thị. Báo muộn giữ mốc chọn. |
| Hai lựa chọn đồng thời | Kho theo dõi | `R/RecommendationTrackingRepository.java` | `markSelected` | `I/RecommendationTrackingRepositoryTest.java`<br>`concurrentSelectionsKeepExactlyOneWinnerWithoutFabricatingDisplay` | **J** · Một lựa chọn được ghi, không sinh sự kiện hiển thị giả. |
| Bảy tập lý do | EMA | `S/PreferenceCalculator.java` | `feedbackVector` | `T/PreferenceCalculatorTest.java`<br>`sevenVectorsAndFirstSteps` | **J** · Đối chiếu cả bảy vectơ và bước cập nhật đầu. |
| Độ chính xác EMA | Số học | `S/PreferenceCalculator.java` | `update` | `T/PreferenceCalculatorTest.java`<br>`preservesDecimal128OperationOrderAndDoesNotRenormalize` | **J** · Giữ thứ tự phép tính DECIMAL128, không chuẩn hóa lại. |
| Hạn phản hồi | Chính sách | `S/FeedbackPolicy.java` | `windowOpen` | `T/RecommendationFeedbackServiceIntegrationTest.java`<br>`expiresWhilePostgresConfirmsLockWait` | **J** · Hết hạn trong lúc chờ khóa vẫn bị từ chối. |
| Phản hồi lặp đồng thời | Dịch vụ học | `S/RecommendationFeedbackService.java` | `submitFeedback` | `T/RecommendationFeedbackServiceIntegrationTest.java`<br>`simultaneousIdenticalSubmissionsApplyOnce` | **J** · Hai yêu cầu tương đương chỉ làm tăng phiên bản một lần. |
| Lý do xung đột | Dịch vụ học | `S/RecommendationFeedbackService.java` | `retry` | `T/RecommendationFeedbackServiceIntegrationTest.java`<br>`simultaneousDifferentReasonsKeepOnlyWinner` | **J** · Chỉ lưu tập lý do được chấp nhận trước. |
| Chống mất cập nhật | Kho hồ sơ | `R/RecommendationPreferenceRepository.java` | `getOrCreateForUpdate` | `I/RecommendationPreferenceFeedbackRepositoryTest.java`<br>`differentRecommendationsSerializeOnNewOrExistingProfile` | **J** · Các gợi ý khác nhau được tuần tự hóa trên cùng hồ sơ. |
| Giao dịch phản hồi | Kho hồ sơ | `R/RecommendationPreferenceRepository.java` | `updateWeights` | `I/RecommendationPreferenceFeedbackRepositoryTest.java`<br>`staleExpectedCountRollsBackTheAlreadyInsertedFeedback` | **J** · Phiên bản không khớp khiến lần chèn phản hồi bị hoàn tác. |
| Cô lập khách | Dịch vụ học | `S/RecommendationFeedbackService.java` | `lockOwnedRequest` | `T/RecommendationFeedbackServiceIntegrationTest.java`<br>`foreignCustomerCannotReadOrChangeAnotherHistory` | **J** · Không đọc hoặc sửa lịch sử của chủ khác. |
| Không tự đặt lịch | Phản hồi | `S/RecommendationFeedbackService.java` | `submitFeedback` | `T/RecommendationFeedbackServiceIntegrationTest.java`<br>`firstColdStartWithoutDisplayPreservesTrackingBookingAndPayment` | **J** · Lần học đầu giữ nguyên dữ liệu theo dõi, lịch và thanh toán được kiểm tra. |
| Hồi quy đặt lịch | Booking | `B/booking/service/BookingService.java` | `create` | `I/BookingTest.java`<br>`concurrentBookingsOnSameSlotAllowExactlyOne` | **J** · Hai yêu cầu cùng khung giờ trong môi trường kiểm thử chỉ có một yêu cầu thành công. |
| Hồi quy thanh toán | Booking | `B/booking/service/BookingService.java` | `receiveOnlinePayment` | `I/BookingPaymentTest.java`<br>`partialTransferCannotBeCollectedAgainAtCounterAndCallbacksAreMonotonic` | **J** · Kịch bản thanh toán một phần kiểm tra chống thu trùng và xử lý thông báo lặp. |

### 14.4. Hội thoại, Agent và ứng dụng khách

| Yêu cầu | Thành phần | Tệp mã nguồn | Phương thức hoặc đối tượng | Tệp kiểm thử và tên ca | Kết quả |
|---|---|---|---|---|---|
| Chung hồ sơ các kênh | Booking Chat | `S/ChatRecommendationWorkflow.java` | `Turn.recommend` | `T/ChatRecommendationIntegrationTest.java`<br>`chatLearnsOnceAcrossRuleRealAgentAndDirectAndOnlyForOnePet` | **H** · Luật, Agent và DIRECT cùng đọc đúng hồ sơ. Thú cưng khác độc lập. Phần suy luận dùng dữ liệu giả lập. |
| Phiên trùng | Booking Chat | `S/BookingChatService.java` | `open` | `T/ChatRecommendationIntegrationTest.java`<br>`simultaneousOpenAndPlanReplayWithoutDoubleGenerationOrExtendedSelection` | **H** · Mở và chọn lại đồng thời không sinh hai lần hoặc kéo dài mốc chọn. |
| Gửi lại lượt | Booking Chat | `S/BookingChatService.java` | `replay` | `T/ChatRecommendationIntegrationTest.java`<br>`startAndNonInitialRetryCheckContentAndRevisionBeforeRunningTools` | **H** · Kiểm tra nội dung và phiên bản trước khi chạy công cụ. |
| Chọn PLAN | Xác minh thẻ | `S/ChatPlan.java` | `verify` | `T/ChatRecommendationIntegrationTest.java`<br>`planChecksServerIdsOwnershipCatalogAndOnlyTheCurrentConversation` | **H** · Ràng buộc phiên, chủ, mã và danh mục hiện tại. |
| Hoàn tác chọn | Giao dịch Chat | `S/RecommendationTrackingService.java` | `recordChatSelection` | `T/ChatRecommendationIntegrationTest.java`<br>`rollbackAfterActualSelectionRestoresChatAndOptions` | **H** · Khôi phục phiên và phương án nếu lỗi sau khi ghi lựa chọn. |
| Phản hồi tùy chọn | Lời mời | `S/ChatFeedback.java` | `pending` | `T/ChatRecommendationIntegrationTest.java`<br>`feedbackIsOptionalAndRestoreReturnsAtMostFivePendingChoices` | **H** · Tiếp tục mà không học. Trả tối đa năm lời mời đang chờ. |
| Gợi ý hỗn hợp | Booking Chat | `S/ChatRecommendations.java` | `withProducts` | `T/ChatRecommendationIntegrationTest.java`<br>`mixedWithAndWithoutProductsAlwaysUsesV1AndOnlyFinalCardsAreOffered` | **H** · Dịch vụ dùng V1 và chỉ thẻ cuối cùng được ghi là đã gửi. |
| Nhiều lần gọi | Kết thúc lượt | `S/ChatRecommendationWorkflow.java` | `Turn.finish` | `T/ChatRecommendationIntegrationTest.java`<br>`multipleCallsPreserveGeneratedOptionsAndUseOnlyScopedOfferedIds` | **J** · Lưu các lần sinh, chỉ gửi phương án đúng phạm vi của lượt. |
| Quyền của Agent | Kiểm tra công cụ | `S/BookingChatService.java` | `agentTurn` | `T/ChatRecommendationIntegrationTest.java`<br>`protectedArgumentsCannotEnterServiceToolOrTriggerLearning` | **J** · Tham số bị bảo vệ không thể làm phát sinh cập nhật. Ca lỗi dùng dữ liệu giả lập. |
| Công cụ gợi ý | Agent Python | `ai/agent/main.py` | `tool` | `ai/agent/tests/test_agent.py`<br>`test_service_priority_is_optional_and_learning_tools_are_absent` | **A** · Ưu tiên là tùy chọn. Danh sách không có công cụ học từ phản hồi. |
| Kiến thức chăm sóc | RAG | `ai/rag/main.py` | `query_rag` | `ai/rag/tests/test_query.py`<br>`test_catalog_questions_match_without_a_model_and_keep_the_original_source` | **A** · Nhánh truy vấn danh mục trả nguồn tương ứng, tách khỏi điểm xếp hạng. |
| Thẻ cũ và mới | Web | `W/recommendation.js` | `planTracking` | `W/recommendation.test.js`<br>`Legacy, tracked V1 and V2 have distinct safe PLAN payloads` | **N** · Phân biệt thẻ cũ, thẻ đủ dữ liệu và thẻ thiếu thông tin theo dõi. |
| Nút ưu tiên | Web | `W/recommendation.js` | `canRefine` | `W/recommendation.test.js`<br>`Priority actions need an unambiguous service offer with pet and Advice context` | **N** · Hiện thao tác đúng ngữ cảnh, loại đề xuất hỗn hợp. |
| Xác nhận đã học | Web | `W/recommendation.js` | `feedbackReceived` | `W/recommendation.test.js`<br>`Only matching acknowledgements count, including canonical duplicate feedback` | **N** · Đối chiếu đúng lựa chọn và tập lý do khi nhận phản hồi trùng. |
| Đổi hạng trên giao diện | Web React | `W/BookingChat.jsx` | `BookingChat` | `web/tests/recommendation.browser.mjs`<br>`Spring + FastAPI · cold start → PLAN → feedback → adaptive → priorities → pending` | **W** · Chromium qua backend thử nghiệm, gói nhanh từ hạng hai lên một. |
| Hiển thị thực tế | Web React | `W/useRecommendationExposure.js` | `visible` | `web/tests/recommendation.browser.mjs`<br>`Real scroll root, tall cards, simulated hidden tab, StrictMode and cleanup when leaving chat` | **W** · Kiểm tra vùng cuộn và gỡ quan sát. Tab ẩn được mô phỏng. |
| Gửi lại khi lỗi | Web React | `W/useRecommendationFeedback.js` | `useRecommendationFeedback` | `web/tests/recommendation.browser.mjs`<br>`Two reasons, 503 then network then duplicate 200, booking advances during submission` | **W** · Lỗi giả lập, giữ lý do và cho tiếp tục đặt lịch. |
| Tương thích Mobile | Ứng dụng Expo | `mobile/app/(customer)/chat.js` | `submit` | `T/ChatRecommendationIntegrationTest.java`<br>`legacySessionWithNoMetadataContinuesButPartialMetadataFailsClosed` | **J** · Đối chiếu tĩnh gửi choiceId và kiểm tra phía Java cho phiên cũ. Chưa kiểm chứng ứng dụng trên thiết bị. |

### 14.5. Thực nghiệm và khả năng tái hiện

| Yêu cầu | Thành phần | Tệp mã nguồn | Phương thức hoặc đối tượng | Tệp kiểm thử và tên ca | Kết quả |
|---|---|---|---|---|---|
| Cô lập tình huống | Dữ liệu | `scripts/recommendation_data.py` | `validate` | `scripts/tests/test_evaluate_recommendation.py`<br>`test_seed_and_isolation` | **E** · 90 khách và 90 thú cưng tổng hợp, 30 tình huống mỗi nhóm, mã dịch vụ huấn luyện tách khỏi danh mục đánh giá. |
| Chặn rò rỉ ID | Dữ liệu | `scripts/recommendation_data.py` | `validate` | `scripts/tests/test_evaluate_recommendation.py`<br>`test_deliberate_leak_rejected` | **E** · Dữ liệu cố ý đưa mã đích vào phản hồi huấn luyện bị từ chối. Nhãn và thuật toán vẫn dùng cùng ba tiêu chí. |
| EMA mô phỏng | Đánh giá | `scripts/evaluate_recommendation.py` | `verify_ema` | `scripts/tests/test_evaluate_recommendation.py`<br>`test_java_vectors_and_rounding` | **E** · Đối chiếu 473 vectơ và quy tắc làm tròn. |
| Lần đầu | Đánh giá | `scripts/evaluate_recommendation.py` | `evaluate` | `scripts/tests/test_evaluate_recommendation.py`<br>`test_cold_start` | **E** · Ở mốc 0, nhánh V2 dùng V1 và cùng Top 3 trong ca kiểm tra. |
| Nhãn đồng hạng | Chỉ số | `scripts/evaluate_recommendation.py` | `metrics` | `scripts/tests/test_evaluate_recommendation.py`<br>`test_tied_labels` | **E** · Xét các đích đồng hạng trong phép tính chỉ số. |
| Ràng buộc | Đối chiếu độc lập | `scripts/evaluate_recommendation.py` | `check_options` | `scripts/tests/test_evaluate_recommendation.py`<br>`test_independent_rejection` | **E** · Phát hiện lỗi giá, phút, thành phần, giới hạn, trùng và độ bao phủ trong các mẫu cố tình làm sai. |
| Khoảng tin cậy | Thống kê | `scripts/evaluate_recommendation.py` | `bootstrap` | `scripts/tests/test_evaluate_recommendation.py`<br>`test_bootstrap_preserves_strata_and_pairs` | **E** · Giữ nhóm sở thích và cặp kết quả khi lấy mẫu lại. |
| Phản hồi nhiễu | Thực nghiệm | `scripts/evaluate_recommendation.py` | `noisy` | `scripts/tests/test_evaluate_recommendation.py`<br>`test_reset_and_noise` | **E** · Hồ sơ mới độc lập và chuỗi nhiễu tái lập được cùng hạt giống. |
| Đổi sở thích | Thực nghiệm | `scripts/evaluate_recommendation.py` | `learn` | `scripts/tests/test_evaluate_recommendation.py`<br>`test_step_2_5` | **E** · Đối chiếu các trọng số ở lần 10, 15 và 16 theo thứ tự giá rồi thời lượng. |

### 14.6. Đối chiếu tệp kết quả thực nghiệm

| Yêu cầu | Thành phần | Tệp mã nguồn | Phương thức | Cách kiểm tra | Kết quả |
|---|---|---|---|---|---|
| Tái hiện kết quả | Đánh giá ngoại tuyến | `scripts/evaluate_recommendation.py` | `run(True)` | Tính lại trong bộ nhớ, đối chiếu SHA-256 của từng kết quả với [biên bản đối chiếu](../experiments/adaptive-v2/reproducibility.json). Chặn ghi ra đĩa trong lượt kiểm tra này | Khớp 18/18 tệp. Không ghi đè kết quả Bước 3.0 |
| Chất lượng chính | So sánh theo số phản hồi | `scripts/evaluate_recommendation.py` | `stable` | Đối chiếu [kết quả từng lượt](../experiments/adaptive-v2/raw_results.csv) với [bảng theo mốc](../experiments/adaptive-v2/metrics_by_feedback.csv) | 900 lượt chính. Ở α = 0,1 và n = 10, HR@1 tương ứng 56/90 và 86/90 |
| Đổi sở thích | Thử nghiệm chuyển tiêu chí | `scripts/evaluate_recommendation.py` | `adaptation` | Kiểm tra [bảng tổng hợp chuyển đổi](../experiments/adaptive-v2/adaptation_summary.csv) của sáu hướng tại α = 0,1 | 13/180 trường hợp chưa đạt mục tiêu mới sau tối đa 10 phản hồi chuyển đổi |
| Độ trễ | Đo tuần tự | `scripts/recommendation_benchmark.py` | `quantile` | Từ [mẫu thời gian](../experiments/adaptive-v2/performance_samples.csv), tính lại n, p50, p95, p99 theo tầng, kích thước và phiên bản, so với [bảng tổng hợp](../experiments/adaptive-v2/performance_results.csv) | Khớp 30/30 nhóm, mỗi nhóm 100 mẫu, trong sai số làm tròn sáu chữ số thập phân của đơn vị ms. Chưa đo lại tải |
| Đồng hạng | Phân tích bổ sung | `docs/adaptive-recommendation/analysis/tie_sensitivity.py` | `labels`, `verify_rankings`, `sensitivity` | Đối chiếu nhãn với ứng viên và thứ hạng tại α = 0,1 và n = 10. Xem [bảng bổ sung](analysis/tie_sensitivity.csv) | Trong 69 tình huống một đích, số lần đứng đầu đúng là 44 và 65. Trong 21 tình huống nhiều đích, kết quả là 12 và 21 |

Lệnh gốc chạy chế độ kiểm tra của `scripts/evaluate_recommendation.py` mặc định vẫn ghi tệp biên bản `reproducibility.json` khi đối chiếu thành công. Việc chặn ghi ở Bước 3.1 chỉ áp dụng cho lần kiểm tra trong bộ nhớ. Phân tích đồng hạng có thể chạy riêng theo [hướng dẫn trong chương thực nghiệm](#chuong-09).

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-15"></a>

## 15. Dàn ý 20 slide bảo vệ

Tổng thời lượng dự kiến **14 phút 30 giây**, đã gồm 6 phút demo. Phần hỏi đáp tính riêng. Mỗi hàng tương ứng một slide. Chỉ đưa thông điệp ngắn và hình minh họa lên màn chiếu. Lời nói để trong ghi chú của người trình bày.

### Đặt vấn đề và kiến trúc

| Slide | Nội dung trên màn hình | Hình hoặc bảng gợi ý | Lời thuyết trình | Phút, giây |
|---|---|---|---|---:|
| **1. Tên chuyên đề** | Hệ thống gợi ý dịch vụ chăm sóc thú cưng cá nhân hóa dựa trên tri thức và học trực tuyến từ phản hồi người dùng | [Hai phương án trong Pet Care](screenshots/01-truoc-phan-hoi.png), chỉ dùng phần thẻ | Tôi trình bày chuyên đề thông minh thuộc Pet Care qua một quyết định cụ thể. Khách muốn tiết kiệm tiền hay tiết kiệm thời gian? | 0:20 |
| **2. Bối cảnh sử dụng** | Một nhu cầu, 300.000 đồng, 90 phút | [Hai thẻ dịch vụ](screenshots/01-truoc-phan-hoi.png) | Dịch vụ riêng tốn 100.000 đồng trong 60 phút. Gói nhanh tốn hơn 40.000 đồng nhưng giảm nửa giờ. Cả hai đều nằm trong giới hạn. | 0:20 |
| **3. Vấn đề cần giải quyết** | Cùng điều kiện, khác cách đánh đổi | [So sánh trước và sau](#chuong-07), mục 7.4 | Nếu hệ thống chỉ thấy một lần chọn thì chưa biết động cơ. Khách có thể thích tốc độ, thành phần gói hoặc một dịch vụ đã quen. | 0:20 |
| **4. Mục tiêu và phạm vi** | Giữ ràng buộc, học theo thú cưng, kiểm tra thứ hạng | [Quy trình gợi ý](diagrams/04-recommendation-flow.svg), lấy ba bước chính | Tôi kiểm tra liệu phản hồi rõ ràng có đưa phương án khớp tiêu chí lên cao hơn trong khi vẫn tuân thủ ngân sách và thời lượng. | 0:20 |
| **5. Kiến trúc tổng thể** | Web và Mobile, Java, PostgreSQL, Python | [Kiến trúc Pet Care](diagrams/01-pet-care.svg) | Java kiểm tra quyền và quản lý dữ liệu. Python xếp hạng rồi Java đối chiếu kết quả. Agent và RAG hỗ trợ những yêu cầu hội thoại tương ứng. | 0:30 |

### Từ V1 đến hồ sơ sở thích

| Slide | Nội dung trên màn hình | Hình hoặc bảng gợi ý | Lời thuyết trình | Phút, giây |
|---|---|---|---|---:|
| **6. Cách V1 xếp hạng** | 40 điểm nhu cầu, 35 giá, 15 phút, 10 quen | [Bảng điểm V1](#chuong-07), dòng A và B | V1 so dịch vụ lẻ với từng gói kèm phần còn thiếu. Sau khi lọc, điểm từng tiêu chí được làm tròn riêng. A dẫn B 2,50 điểm. | 0:25 |
| **7. Giới hạn của V1** | Một bộ hệ số cho mọi hồ sơ | [Trường hợp D đứng thứ tư](#chuong-06), mục 6.6 | Lịch sử của từng bé có thể khác, song hệ số của V1 cố định. Nếu chỉ lấy lại ba phương án đầu, gói nhanh nhất có thể đã bị loại. | 0:20 |
| **8. Cách V2 sử dụng phản hồi** | Hỏi lý do sau lựa chọn, tính lại khi có yêu cầu mới | [Vòng học](diagrams/15-learning-loop.svg) | Việc chọn chỉ mở khả năng phản hồi. Khi có lý do hợp lệ, một lần cập nhật được ghi. Khách dùng mã mới để nhận kết quả mới. | 0:25 |
| **9. Hồ sơ sở thích** | Một cặp khách và thú cưng, ba trọng số, một phiên bản | [Trích quan hệ hồ sơ và phản hồi](diagrams/11-erd.svg) | Hai thú cưng cùng chủ có thể có hồ sơ khác nhau. Phiên bản giúp phân biệt trọng số đã dùng để xếp và trọng số hiện tại lúc phản hồi. | 0:25 |
| **10. Cập nhật EMA** | W mới = 0,9 W cũ + 0,1 F | [Lý do thời lượng](screenshots/02-phan-hoi.png) | Chọn thời gian ngắn cho vector 0, 1, 0. Trọng số phút tăng từ 0,25 lên 0,325. Trọng số giá còn 0,525 và lịch sử còn 0,15. | 0:35 |

### Tính điểm, tích hợp và trình diễn

| Slide | Nội dung trên màn hình | Hình hoặc bảng gợi ý | Lời thuyết trình | Phút, giây |
|---|---|---|---|---:|
| **11. Xếp hạng thích nghi** | S = wₚP + wₜT + wₕH, lấy ba hạng đầu sau khi chấm | [Kết quả sau một phản hồi](screenshots/04-ca-nhan-hoa.png) | Hai cực tiểu lấy trên toàn tập. B đạt 82 điểm, A đạt 81,25. Chênh lệch 0,75 đủ đổi hạng dù trọng số giá vẫn cao hơn trọng số thời gian. | 0:30 |
| **12. Học đúng một lần** | OFFERED → SELECTED, phản hồi riêng và tùy chọn | [Trạng thái phương án](diagrams/14-states.svg) | Không cần chờ trình duyệt báo đã hiển thị. Khi nhận lại cùng phản hồi, máy chủ trả bản đã lưu. Phản hồi và hồ sơ được ghi trong cùng giao dịch. | 0:25 |
| **13. Booking Chat và AI Agent** | Luật và công cụ cùng dùng lõi gợi ý | [Trình tự Agent](diagrams/07-agent.svg), nhấn mạnh ranh giới Java | Mô hình có thể đề nghị công cụ. Java kiểm tra tham số và dựng thẻ. Agent không có công cụ học. Thử nghiệm dùng phản hồi mô hình định trước. | 0:25 |
| **14. Trình diễn bảy bước** | Trước học, sau học, đổi thú cưng, ưu tiên, gửi lại, bảng kết quả | [Bản phát lại ngoại tuyến](demo/index.html) và [lời thoại](#chuong-11) | Đây là bản phát lại từ ảnh Web và kết quả kiểm thử. Tôi giữ nguyên nhu cầu, thay đổi một tín hiệu và chỉ ra cách kiểm tra trạng thái sau từng bước. | 6:00 |
| **15. Thiết kế thực nghiệm** | 90 tình huống × 5 mốc × 2 nhánh | [Bảng thiết kế và nhãn](#chuong-09), mục 9.1 | Mỗi nhóm có 30 tình huống. Hai nhánh dùng cùng danh mục và nhãn tính độc lập. Có 900 lượt đánh giá, đơn vị độc lập vẫn là 90 tình huống. | 0:35 |

### Kết quả và kết luận

| Slide | Nội dung trên màn hình | Hình hoặc bảng gợi ý | Lời thuyết trình | Phút, giây |
|---|---|---|---|---:|
| **16. Kết quả chính và đồng hạng** | HR@1 từ 56/90 lên 86/90, không phát hiện vi phạm | [HR@1](../experiments/adaptive-v2/charts/01-hr1.svg) và [phân tích bổ sung](analysis/tie_sensitivity.svg) | Tại mốc 10 với α bằng 0,1, mức tăng là 33,33 điểm phần trăm. Khoảng bootstrap 95% là 25,56–41,11 điểm phần trăm. Phân tích sau thực nghiệm trên 69 tình huống một mục tiêu vẫn tăng 30,43 điểm phần trăm. | 0:45 |
| **17. Thích nghi khi thay đổi** | 95/108 cặp đạt sau đổi, 13 cặp chưa đạt | [Sáu hướng đổi](../experiments/adaptive-v2/charts/07-thich-nghi.svg) | Trong 180 cặp có 72 đã đúng ngay từ đầu. 13 cặp còn trượt sau 10 phản hồi, trong đó 11 xuất phát từ ưu tiên dịch vụ quen. | 0:35 |
| **18. Giới hạn của kết quả** | Mô phỏng, lý do nhiễu, chưa đo khách thật | [Độ nhạy với nhiễu](../experiments/adaptive-v2/charts/08-nhieu.svg) | Với xác suất nhiễu 30%, HR@1 trung bình còn 87%. Mục tiêu của bộ chính chỉ phụ thuộc một tiêu chí. Chưa đo mức hài lòng và tải thực tế. | 0:35 |
| **19. Hướng phát triển** | Nghiên cứu người dùng, nhiều tiêu chí, tải đồng thời | [Bảng đề xuất nghiên cứu](#chuong-10), mục 10.3 | Tôi ưu tiên kiểm tra khách có thật sự thích danh sách đã cá nhân hóa hay không, sau đó mới so các cách điều chỉnh hệ số học. | 0:20 |
| **20. Kết luận** | Đổi hạng có thể giải thích và truy vết | [Hai thẻ sau khi học](screenshots/04-ca-nhan-hoa.png) | Một lý do đã làm đổi vị trí hai gói trong ví dụ. Trên dữ liệu mô phỏng, hiệu quả tăng rõ ở hạng đầu. Giá trị sử dụng thực tế vẫn cần được kiểm chứng. | 0:20 |

### Chuẩn bị phần hỏi đáp

Mở sẵn [ma trận truy vết](#chuong-14) để tìm tên kiểm thử, [biểu đồ theo cặp](../experiments/adaptive-v2/charts/10-so-cap.svg) để giải thích MRR và [bảng thời gian](../experiments/adaptive-v2/performance_results.csv) để đối chiếu P95. Khi thời gian ngắn, giữ ví dụ đổi hạng, mẫu số 90 và giới hạn mô phỏng. Có thể rút phần kiến trúc hoặc để sơ đồ giao dịch chi tiết cho phần hỏi đáp.

[Trở lại mục lục](#muc-luc)

---

<a id="chuong-16"></a>

## 16. Kiểm toán cuối Bước 3.1

**Kết quả theo 15 nhóm chức năng và bằng chứng được yêu cầu ở Bước 3.1** gồm 12 PASS, 3 PARTIAL, 0 FAIL và 0 NOT VERIFIED ở cấp nhóm. Ba nhóm PARTIAL là Agent, tương thích Mobile và phạm vi kiểm thử Booking cùng Payment. Các điều kiện chưa xác minh được ghi riêng bên dưới. Không dùng tổng này để chứng nhận phát hành.

### 16.1. Phạm vi đối chiếu Bước 1.3

Kho làm việc ở nhánh `develop`, mã nguồn tại `2d41145`, kèm bộ thực nghiệm và các script Bước 3.0 chưa được Git theo dõi tại thời điểm kiểm tra. Không có bản đầy đủ của **Definition of Done riêng cho Adaptive Recommendation ở Bước 1.3** trong cây tài liệu tìm được. `logs/bao-cao-2.3.1.md` cũng ghi nhận giới hạn đó. Phần sau đối chiếu các quyết định còn truy được với V47, mã, kiểm thử, báo cáo 2.4–2.9 và giao thức 3.0. **Tính đầy đủ so với văn bản 1.3 nguyên bản là NOT VERIFIED.**

| Quyết định 1.3 còn được dẫn lại | Đối chiếu hiện tại |
|---|---|
| Tách ID gợi ý, phương án xuất hiện và định danh kế hoạch | V47, `RecommendationTracking` và `ChatPlan` giữ ba vai trò riêng. PLAN dùng choiceId của kế hoạch |
| Backend xác định khách hàng | Controller lấy principal, dịch vụ kiểm tra chủ thú cưng và phạm vi yêu cầu |
| Ưu tiên có cấu trúc | DIRECT nhận `Criterion`. Chat trích từ câu hiện tại trước khi định tuyến |
| Phân biệt yêu cầu mới, gửi lại, xung đột | `RecommendationRequestIdentity.classify` và xử lý tranh chấp tại repository |
| Bảo vệ ghi đồng thời | Khóa theo phạm vi, ràng buộc duy nhất, điều kiện phiên bản và giao dịch phản hồi |
| Bảo toàn V1 | Duy trì hợp đồng V1 và làm tròn từng thành phần. V2 mặc định tắt. Có kiểm tra tương thích cho ngân sách lẻ của client cũ |

Tệp `Bao_cao_do_an_PetCare.docx` ở gốc có định nghĩa hoàn thành **chung cho thẻ công việc**. Tách riêng tiêu chí quản trị này để không coi tài liệu kỹ thuật là xác nhận nghiệm thu của nhóm.

| Tiêu chí chung của thẻ công việc | Trạng thái và lý do |
|---|---|
| Hợp nhất qua yêu cầu kéo đã được rà soát | NOT VERIFIED. Bước này không đưa tài liệu vào Git hoặc tạo yêu cầu hợp nhất |
| Kiểm thử đạt và có bằng chứng đính kèm thẻ | PARTIAL. Có báo cáo, XML và ảnh trong môi trường làm việc, chưa đối chiếu thẻ công việc |
| Không còn lỗi nghiêm trọng hoặc cao đang mở | NOT VERIFIED. Không có danh sách lỗi đã được xác nhận trong phạm vi kiểm toán |
| Cập nhật tài liệu | PARTIAL. Đã có README và đối chiếu API chuyên đề, chưa xác nhận trạng thái đặc tả OpenAPI toàn dự án |
| Trình diễn hoặc xác minh bởi thành viên khác | NOT VERIFIED. Có kịch bản phát lại nhưng chưa có biên bản xác nhận của thành viên |

### 16.2. Thang đánh giá và ma trận kết quả

PASS yêu cầu bằng chứng đạt đúng phạm vi ghi trong dòng. PARTIAL có bằng chứng cho một phần, còn thiếu một phần quan trọng. FAIL dùng khi quan sát được vi phạm tiêu chí. NOT VERIFIED dùng khi thiếu bằng chứng để kết luận. Một kiểm thử thành công không thay thế kiểm định production.

| STT | Nhóm | Trạng thái | Đã kiểm chứng | Biên của kết luận |
|---:|---|---|---|---|
| 1 | Cơ sở dữ liệu | PASS | V33, V47, 79 cột trong 5 bảng, ràng buộc và kiểm thử migration trên PostgreSQL tạm | Không kiểm tra trạng thái dữ liệu thật |
| 2 | Mô hình miền | PASS | Kiểu bất biến, thứ tự lý do, trọng số, điểm, ID và điều kiện trạng thái ở hai bộ kiểm thử miền | Áp dụng cho kiểu và dữ liệu được kiểm |
| 3 | Repository | PASS | Thêm khi chưa có, đọc theo chủ, khóa và ghi theo phiên bản, có kiểm thử tích hợp | Chưa kiểm tải tranh chấp lớn |
| 4 | Ghi nhận tương tác | PASS | Phân biệt GENERATED, OFFERED, DISPLAYED và SELECTED. Chọn được trước khi báo hiển thị, chặn chọn khác | Việc đề xuất chưa chứng minh khách đã nhìn thấy |
| 5 | EMA | PASS | Đủ bảy tập lý do, số học DECIMAL128, chuỗi 16 lần và 473 giá trị tham chiếu Java | Chưa xác định α tốt nhất cho người thật |
| 6 | Phản hồi | PASS | Quyền, cửa sổ 24 giờ, bản trùng, xung đột, hoàn tác và cạnh tranh trên cùng hồ sơ | Chỉ học từ phản hồi rõ ràng đủ điều kiện |
| 7 | Xếp hạng | PASS | Tính trên toàn tập trước Top 3, kiểm tra biên số, giá 0, phá hòa và ví dụ hạng tư lên đầu | Không giải bài toán ghép nhiều gói |
| 8 | API | PASS | Kiểm thử HTTP DIRECT, sự kiện, phản hồi, quyền và đối chiếu kết quả Python. Kiểm thử hợp đồng V1/V2 và sản phẩm | Không chứng nhận mọi cấu hình Gateway |
| 9 | Booking Chat | PASS | Luồng Java theo luật, khóa và phát lại phiên, PLAN chọn đúng phạm vi, khôi phục nhắc, ưu tiên tức thời, hỗn hợp V1 | Chỉ phát lại được lượt phù hợp gần nhất |
| 10 | AI Agent | PARTIAL | HTTP tới `/step` cục bộ, kiểm tra đối số và nhiều lần gọi dịch vụ, không có công cụ học | Phản hồi mô hình do fixture cung cấp. Nhà cung cấp bên ngoài chưa kiểm chứng |
| 11 | Web | PASS | Luồng Booking Chat trong Chromium, hiển thị thẻ, gửi lý do, đổi thứ tự, khôi phục và xử lý lỗi | Chỉ đánh giá Web Chat. Chưa có trang DIRECT riêng, chưa kiểm Safari hay bàn phím ảo thật |
| 12 | Tương thích Mobile | PARTIAL | Đọc mã ứng dụng Expo và kiểm tra phía Java cho lựa chọn cũ bằng choiceId | Chưa chạy luồng V2 trên thiết bị. Chưa có giao diện phản hồi tương đương Web |
| 13 | Booking và Payment | PARTIAL | Hồi quy Backend và kiểm tra không tăng lịch, biên nhận hay hoàn tiền trong ca gợi ý | Chưa xác minh toàn tuyến tới dịch vụ và nhà cung cấp thanh toán bên ngoài |
| 14 | Thực nghiệm | PASS | Khớp nhãn, số lượt, bảng kết quả, 10 nhóm hình, phân tích phụ tách khỏi thiết kế chính | Dữ liệu tổng hợp. Chưa đo mức hài lòng hay tỷ lệ đặt thực |
| 15 | Khả năng tái hiện | PASS | Chạy lại chất lượng trong bộ nhớ, khớp cả 18 tệp, kiểm tra bảng thời gian từ mẫu gốc và script đồng hạng độc lập | Cần mã nguồn và môi trường để chạy toàn Bước 3.0. Không yêu cầu thời gian chạy giống từng byte |

[Ma trận truy vết](#chuong-14) dẫn tới 70 dòng kiểm thử tiêu biểu và 5 phép đối chiếu dữ liệu. Mỗi dòng là một liên hệ giữa yêu cầu và bằng chứng. Không đếm chúng như các bài kiểm thử độc lập.

### 16.3. Phân loại bằng chứng kiểm thử

| Loại | Bằng chứng | Phạm vi thực |
|---|---|---|
| Bước 2.4–2.5 | `logs/bao-cao-2.4.md`, `logs/bao-cao-2.5.md` và kiểm thử Java | EMA thuần, ghi phản hồi dưới khóa và đọc lại 16 phiên bản từ PostgreSQL thử. Dữ liệu đầu vào của luồng này được dựng cho kiểm thử |
| Bước 2.6 | `logs/bao-cao-2.6.1.md`, `logs/bao-cao-2.6.md` | Python thuần và FastAPI TestClient chạy trong tiến trình. Phân biệt với HTTP qua máy chủ |
| Bước 2.7 | `DirectRecommendationIntegrationTest` | HTTP tới Spring Boot, Spring Security và FastAPI trên loopback, PostgreSQL Testcontainers, giao dịch thật. Một số ca cố ý gây lỗi bằng spy |
| Bước 2.8 | `ChatRecommendationIntegrationTest` | HTTP Chat, Recommendation và Agent cục bộ. Thay `ask_model`, chặn nhà cung cấp. Một số lỗi công cụ dùng phản hồi giả lập của AgentClient |
| Bước 2.9 | `web/tests/recommendation.browser.mjs`, `logs/bao-cao-2.9.md` | 13 ca Chromium gồm 1 luồng tích hợp và 12 ca fixture. Luồng tích hợp dùng Chat, DISPLAYED, phản hồi lần đầu, ưu tiên và GET thật. Thông báo chưa đọc và lỗi 503 lần sau được mô phỏng |
| Bước 3.0 | [Báo cáo gốc](../experiments/adaptive-v2/evaluation_report.md) | Chất lượng chạy hàm xếp hạng hiện hành. Đo hiệu năng riêng Python, HTTP loopback và Workflow Java với kho tạm. Không có tải production |
| Bước 3.1 | Đối chiếu ngoại tuyến và trình đọc tài liệu | 16/16 bài đánh giá, 62/62 bài Recommendation Python gồm sản phẩm, 6/6 bài Node về gợi ý. Đọc XML Java đã lưu. Kiểm tra bản phát lại trong Chromium, không chạy lại hệ thống |

Báo cáo 2.8 ghi 494 lượt Java thuộc 27 lớp, không lỗi, không bỏ qua. Các lớp có thể xuất hiện ở nhiều bước. Số 62 bài Python đã có ở các bước trước, 6 bài Web cũng nằm trong bộ Node rộng hơn của 2.9. Không cộng các con số giữa các giai đoạn. FastAPI TestClient vẫn có cảnh báo thư viện về sử dụng httpx. Ở Bước 3.1 không đổi phụ thuộc.

Các tình huống chờ gửi lúc chọn giờ, gửi trùng 200 trên giao diện, xung đột, hết hạn và đổi tài khoản có kiểm thử trình duyệt với fixture. Phía Java có kiểm thử HTTP riêng cho gửi trùng. Việc mở HTML phát lại trong Chromium không thay cho lần chạy ứng dụng Web tích hợp.

### 16.4. Kiểm tra tài liệu và tính nhất quán

- Đối chiếu V33, V47 và kiểm tra bố cục từ điển theo từng cột. Xác minh đường dẫn, tên phương thức và ca kiểm thử trong ma trận, kể cả đối chiếu XML của các dòng Java.
- Phân tích cú pháp và kết xuất 15 nguồn Mermaid bằng Mermaid 11.12.0 cùng Chromium cục bộ. Kiểm tra XML của SVG, hình minh họa, liên kết tương đối, mục lục và đường dẫn trong gói. Bốn ảnh Web lấy từ kịch bản có tài khoản tổng hợp Bước 2.9, đã xem trước khi đóng gói.
- Kiểm tra cú pháp 25 khối JSON trong tài liệu API và ba khối PowerShell trong hướng dẫn. Các ví dụ tính điểm và cấu trúc công cụ dùng dữ liệu tổng hợp. Ba truy vấn SQL chỉ đọc được đối chiếu tên cột, chưa chạy trên máy chủ trong bước này.
- Chạy lại `evaluate_recommendation.run(True)` với thao tác ghi biên bản được thay bằng kiểm tra dữ liệu trong bộ nhớ. Cả 17 CSV và `summary.json` khớp dấu băm. Biên bản tạo lại khớp từng byte. Không ghi lại bất kỳ tệp nào của Bước 3.0.
- Xác nhận 900 lượt, 2.700 phương án, 0 vi phạm. Với 10 phản hồi nhất quán, α = 0,10, HR@1 là 62,22% và 95,56%, HR@3 là 91,11% và 100%, MRR@3 là 0,7537 và 0,9759, NDCG@3 là 0,8243 và 0,9822. Trong 69 tình huống một mục tiêu, số đạt là 44 và 65. Trong 21 tình huống đồng hạng, số đạt là 12 và 21.
- Phân tích đồng hạng thuộc Bước 3.1, được ghi tách trong [chương 09](#chuong-09). Không đưa biểu đồ thứ 11 vào dashboard gốc hoặc sửa giao thức.

### 16.5. Việc còn mở và rủi ro trước bảo vệ

| Trạng thái | Điểm cần nói rõ | Cách kiểm soát khi bảo vệ |
|---|---|---|
| NOT VERIFIED | Đối chiếu từng dòng bản 1.3 gốc và trạng thái nghiệm thu thẻ | Dùng ma trận có bằng chứng, không tuyên bố toàn bộ tiêu chí gốc đã đạt |
| NOT VERIFIED | Hiệu quả trên khách thật, tải đồng thời production, thiết bị vật lý, nhà cung cấp LLM và thanh toán thật | Dẫn đúng môi trường thử và mẫu số. Không chuyển sang hệ thống đang vận hành khi demo |
| PARTIAL | Môi trường thử cần đúng phiên bản và dữ liệu khởi đầu | Dùng [bản phát lại](demo/index.html) nếu thiếu phụ thuộc. Cờ mặc định tắt, cần phân biệt FEATURE_DISABLED với COLD_START |
| PARTIAL | Tái chạy từ một bản Git mới có thể thiếu tệp chưa được theo dõi và bằng chứng cục bộ | Giữ nguyên bộ kết quả, dữ liệu và script Bước 3.0 trong kho làm việc. Gói tài liệu hỗ trợ phân tích đồng hạng độc lập |
| PASS trong phạm vi trình diễn | Bản phát lại gồm bảy bước và dashboard ngoại tuyến | Giải nén toàn bộ, kiểm tra đường dẫn, dùng mã mới khi yêu cầu xếp lại và giữ nguyên mã khi minh họa gửi lại |

Bước 3.1 dừng ở tài liệu, minh họa, phân tích phụ và đóng gói. Không thay đổi thuật toán, schema, cờ mặc định, Booking, Payment hay Docker Compose. Không chạy giao dịch thật, truy cập cơ sở dữ liệu production hoặc gọi LLM bên ngoài.

[Trở lại mục lục](#muc-luc)
