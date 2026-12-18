# 02. Cơ sở lý thuyết

## Tri thức, suy luận và quyết định

**Hệ thống thông minh.** Trong chuyên đề, một quyết định cần chỉ rõ thông tin đã quan sát, quy tắc được dùng, kết quả và cách sửa quyết định ở lượt sau. Với ví dụ dưỡng mượt, thông tin gồm danh mục và thời gian khách có thể chờ. Quy tắc loại phương án quá dài. Thứ tự giữa các phương án còn lại có thể thay đổi sau khi khách giải thích lựa chọn. Có thể kiểm tra từng bước mà không cần hỏi mô hình ngôn ngữ.

**Hệ thống gợi ý dựa trên tri thức.** Một hệ gợi ý thu hẹp tập lựa chọn và sắp thứ tự theo nhu cầu. Khi tri thức về cấu tạo gói dịch vụ có sẵn, ta có thể suy ra gói nào đáp ứng yêu cầu ngay cả với khách đầu tiên. Phương pháp này đòi hỏi danh mục đúng và được duy trì. Nếu quan hệ bao phủ bị thiếu, một phương án hợp lệ có thể vắng mặt trước khi chấm điểm. Xem [tổng quan về hệ gợi ý dựa trên tri thức, Frontiers in Big Data](https://www.frontiersin.org/journals/big-data/articles/10.3389/fdata.2024.1304439/full).

**Suy luận dựa trên luật.** Điều kiện cứng quyết định sự có mặt của một phương án. `RecommendationService.bookable` loại dịch vụ ngừng hoạt động, cần bác sĩ hoặc được nhận diện là lâm sàng. `generate_plans` xét thành phần gói, thời lượng và ngân sách. Hai bước này thể hiện tri thức nghiệp vụ bằng mệnh đề kiểm tra được. Một điểm giá cao không thể bù cho việc vượt giới hạn phút.

**Ra quyết định đa tiêu chí và mô hình tổng có trọng số.** Trên tập hợp lệ, mỗi tiêu chí có thể ưu tiên một phương án khác nhau. Mô hình cộng gán giá trị `S = Σ wᵢxᵢ`. Hai phương án cách nhau ΔP về lợi thế giá và ΔT về thời gian có thể đổi hạng khi tỷ lệ hai trọng số thay đổi. Mô hình giả định có thể bù trừ tuyến tính ở tầng xếp hạng. Tương tác kiểu “chỉ cần nhanh khi giá dưới một ngưỡng riêng” không được ba trọng số biểu diễn đầy đủ. [Hướng dẫn phân tích đa tiêu chí của Government Analysis Function](https://analysisfunction.civilservice.gov.uk/policy-store/an-introductory-guide-to-mcda/) giải thích mô hình cộng và độ nhạy theo trọng số. Các hệ số trong Pet Care kế thừa V1, chưa được hiệu chỉnh bằng khảo sát.

**Chuẩn hóa đặc trưng.** Cộng trực tiếp tiền đồng, phút và số dịch vụ quen làm kết quả phụ thuộc đơn vị đo. Tỷ số với cực tiểu chuyển hai tiêu chí chi phí về cùng chiều “lớn hơn là tốt hơn”. Tỷ phần quen thuộc tránh ưu ái tập có nhiều dịch vụ chỉ vì kích thước lớn. Đổi từ đồng sang nghìn đồng không đổi tỷ số nếu không làm tròn. Thêm phương án rẻ hơn có thể làm giảm điểm giá của mọi phương án cũ. Vì vậy chỉ nên so sánh điểm trong cùng bối cảnh. Xem `adaptive.py::_score`.

## Biểu diễn và học sở thích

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

## Tính lũy đẳng, giao dịch và quyền

Một thao tác lũy đẳng có cùng tác dụng mong muốn khi gửi lặp. [RFC 9110, mục 9.2.2](https://www.rfc-editor.org/rfc/rfc9110.html#section-9.2.2) nêu khái niệm này ở tầng HTTP. Với các POST trong chuyên đề, ứng dụng phải xác định đâu là yêu cầu tương đương. Ví dụ, lần đầu nhận 201, gửi lại nhận 200 nhưng số lần học vẫn là một. `RecommendationRequestIdentity` dùng SHA-256 để so nội dung đã chuẩn hóa. [Chuẩn băm FIPS 180-4](https://csrc.nist.gov/pubs/fips/180-4/upd1/final) mô tả thuật toán. Dấu băm không xác thực chủ sở hữu.

[Giao dịch PostgreSQL](https://www.postgresql.org/docs/16/tutorial-transactions.html) gộp thay đổi để cùng thành công hoặc cùng hủy. [Khóa hàng](https://www.postgresql.org/docs/16/explicit-locking.html) điều phối các lần sửa đồng thời. Nếu hai phản hồi khác nhau cho cùng thú cưng đều đọc hồ sơ phiên bản 5 rồi ghi phiên bản 6, một tín hiệu có thể mất. Khóa hồ sơ và điều kiện phiên bản buộc lần sau cập nhật trên kết quả đã cam kết. Đó là bài toán khác với nhận diện hai bản gửi của cùng phản hồi.

Kiểm soát quyền phải đi đến đối tượng được truy cập. Theo [OWASP API1 về phân quyền cấp đối tượng](https://owasp.org/API-Security/editions/2023/en/0xa1-broken-object-level-authorization/), chỉ biết ID chưa đủ để được sử dụng dữ liệu. Ở đây mã khách lấy từ phiên đã xác thực và truy vấn tiếp tục xét chủ của thú cưng, yêu cầu và phương án.

## Agent, gọi công cụ và truy xuất tri thức

[ReAct](https://arxiv.org/abs/2210.03629) minh họa việc xen kẽ suy luận ngôn ngữ với hành động qua công cụ. Pet Care cho phép mô hình đề nghị công cụ có cấu trúc qua `ai/agent/main.py`. Java kiểm tra đối số và thực thi. Đây là liên hệ về cách điều phối, chưa có căn cứ để đồng nhất toàn bộ hệ thống với thuật toán trong bài báo.

[RAG](https://arxiv.org/abs/2005.11401) kết hợp truy xuất nguồn ngoài với sinh câu trả lời. Trong `ai/rag/main.py`, `query_rag` có đường tra cứu danh mục chăm sóc và đường tìm kiếm sử dụng chỉ mục vector, tùy câu hỏi và cấu hình. `_build_context` tạo ngữ cảnh cho nhánh sinh. Thứ hạng dịch vụ do bộ tính điểm riêng xử lý. Điểm tương tự tài liệu, lời văn LLM và trọng số sở thích là ba loại dữ liệu có mục đích khác nhau.

Các tài liệu công khai ở chương này cung cấp nền tảng lý thuyết. Các giá trị mặc định, số đo và điều kiện áp dụng trong Pet Care được truy vết tại [chương 14](14-traceability.md).

## Tài liệu tham khảo và phạm vi sử dụng

| Nguồn học thuật | Nội dung sử dụng |
|---|---|
| Uta M. và cộng sự (2024). [Tổng quan và hướng nghiên cứu hệ gợi ý dựa trên tri thức](https://www.frontiersin.org/journals/big-data/articles/10.3389/fdata.2024.1304439/full). Frontiers in Big Data, 7, 1304439 | Biểu diễn tri thức, yêu cầu người dùng và ràng buộc |
| Yongfeng Zhang và Xu Chen. [Khảo sát hệ gợi ý có khả năng giải thích](https://arxiv.org/abs/1804.11192). arXiv 1804.11192, bản đầu năm 2018 | Vai trò của lời giải thích đối với người nhận gợi ý |
| Shunyu Yao và cộng sự. [ReAct, phối hợp suy luận và hành động trong mô hình ngôn ngữ](https://arxiv.org/abs/2210.03629). arXiv 2210.03629, bản đầu năm 2022 | Khái niệm hành động qua công cụ và vòng xử lý |
| Patrick Lewis và cộng sự. [Sinh văn bản tăng cường truy xuất cho tác vụ cần tri thức](https://arxiv.org/abs/2005.11401). arXiv 2005.11401, bản đầu năm 2020 | Phân biệt tri thức được truy xuất với thông tin từ tham số mô hình |

Tên các công trình được diễn giải bằng tiếng Việt. Liên kết dẫn tới nguyên bản. Các tài liệu kỹ thuật chính thức ở trên giải thích phép san bằng, mô hình cộng, số học thập phân, tính lũy đẳng, khóa và kiểm soát truy cập.

**Căn cứ phương pháp đánh giá.** [NIST TREC về hạng nghịch đảo](https://trec.nist.gov/presentations/TREC8/removed/tsld051.htm) giải thích cách dùng vị trí đúng đầu tiên. [Tài liệu NDCG của scikit-learn](https://scikit-learn.org/stable/modules/generated/sklearn.metrics.ndcg_score.html) mô tả việc chiết khấu theo vị trí và chia cho mức lý tưởng. [Tài liệu bootstrap của SciPy](https://docs.scipy.org/doc/scipy/reference/generated/scipy.stats.bootstrap.html) nêu cách lấy mẫu lại theo cặp và ước lượng khoảng bằng phân vị.

Trong chuyên đề, mã đánh giá tự thực hiện các phép tính theo [giao thức đã khóa](../experiments/adaptive-v2/experiment_protocol.md). Hạng bị cắt tại 3, lợi ích dùng 2 mũ nhãn trừ 1, các cặp được lấy mẫu riêng trong từng nhóm. Không dùng trực tiếp giá trị mặc định của các thư viện để thay thế các quy ước này.
