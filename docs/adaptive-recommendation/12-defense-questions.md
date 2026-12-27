# 12. Câu hỏi phản biện và gợi ý trả lời

Có thể nói câu in đậm trước, sau đó mở rộng bằng lập luận và bằng chứng. Các tên lớp và phương thức tra cứu tại [ma trận truy vết](14-traceability.md). Các bảng số liệu được liên kết trong [chương thực nghiệm](09-experimental-evaluation.md).

## A. Tổng quan đề tài

### 01. Đề tài giải quyết vấn đề gì?

**Giúp khách chọn giữa các phương án cùng đáp ứng nhu cầu nhưng khác giá, thời lượng và mức quen thuộc.**

Một giới hạn 90 phút cho biết điều kiện khả thi. Nó chưa cho biết khách có muốn trả thêm để kết thúc trong 30 phút hay không. Lý do khách nêu sau lựa chọn cung cấp thông tin cho lần sau.

*Bằng chứng* · Ca `step_2_7` trong `edge_cases.csv` giữ nguyên ngân sách, thời lượng và danh mục nhưng đảo hạng A, B.

### 02. Phạm vi đóng góp nằm ở đâu trong Pet Care?

**Chuyên đề nối phản hồi tường minh với thứ hạng dịch vụ theo từng thú cưng.**

Nền tảng còn có quản lý lịch, cửa hàng và thanh toán. V2 dùng lại dữ liệu có cấu trúc, tách sự kiện theo dõi khỏi lần học và kiểm chứng thứ hạng bằng thực nghiệm ghép cặp.

*Bằng chứng* · `RecommendationCore`, `RecommendationFeedbackService`, `adaptive.py` và migration V47.

### 03. Tại sao không dùng Collaborative Filtering?

**Bài toán có tri thức danh mục và ràng buộc rõ, còn dữ liệu tương tác thực giữa nhiều khách chưa được đánh giá.**

Quan hệ thành phần gói đủ để sinh phương án cho khách mới. Lọc cộng tác sẽ cần một tập tương tác liên khách đáng tin cậy và cách kiểm soát khởi đầu lạnh. Chưa có so sánh trực tiếp để kết luận phương pháp nào tốt hơn.

*Bằng chứng* · `generate_plans` nhận nhu cầu và danh mục. Giao thức chỉ so V1 với V2.

### 04. Tại sao không dùng Deep Learning?

**Ba tiêu chí và bảy kiểu lý do cho phép tính trực tiếp, có thể giải thích bằng tay.**

Dữ liệu mô phỏng chưa đủ chứng minh lợi ích của một mạng sâu cho bài toán này. Dùng mô hình phức tạp hơn cần dữ liệu độc lập và đánh giá chi phí, chất lượng.

*Bằng chứng* · `PreferenceCalculator.update` chỉ thực hiện ba phép cập nhật vô hướng. Chương 07 trình bày đủ bảy vector.

## B. Kiến trúc hệ thống

### 05. Tại sao tách Java và Python?

**Java nắm quyền và dữ liệu nghiệp vụ, Python thực hiện tính toán xếp hạng.**

Backend lấy danh mục và lịch sử, chọn phiên bản và kiểm tra kết quả trước khi lưu. Dịch vụ tính điểm không phải giữ hồ sơ khách giữa các yêu cầu. Chi phí là thêm HTTP và kiểm thử hợp đồng.

*Bằng chứng* · `RecommendationCore.prepare`, `generate` và `ai/recommendation/main.py::rank`.

### 06. Nếu Python không hoạt động thì sao?

**Luồng DIRECT báo 503 khi không gọi được dịch vụ xếp hạng.**

Client có giới hạn kết nối và đọc. Không có đường tự tạo điểm thay thế trong DIRECT. Dữ liệu đầu ra hỏng không được lưu như kết quả hợp lệ. Cần phân biệt sự cố này với chủ động chọn V1 khi tắt cờ.

*Bằng chứng* · `RecommendationClient.call`, `unavailable` và `corruptResultOrDatabaseFailureNeverCreatesTracking`.

### 07. Làm thế nào chứng minh không ảnh hưởng Booking?

**Có bằng chứng hồi quy và kiểm tra số bản ghi trong các luồng thử cụ thể.**

Chọn PLAN cập nhật ngữ cảnh dịch vụ, còn xác nhận bản nháp mới tạo lịch. Các kịch bản học so sánh số lịch, biên nhận và hoàn tiền. Chưa kiểm tra được mọi cấu hình triển khai hay cổng tiền thật.

*Bằng chứng* · `DirectRecommendationIntegrationTest`, `ChatRecommendationIntegrationTest`, `BookingTest` và `BookingPaymentTest`.

### 08. Vì sao không giữ cùng một giao dịch cho cả DIRECT và Chat?

**Chat cần bảo vệ thứ tự thay đổi của phiên, còn DIRECT có thể tách phần chờ Python.**

DIRECT có giao dịch đọc, gọi Python, rồi giao dịch ghi kiểm tra lại thú cưng. Chat giữ khóa phiên để đảm bảo cập nhật lựa chọn và phiên cùng thành công. Thời gian chờ mô hình có thể kéo dài khóa.

*Bằng chứng* · `RecommendationWorkflow.recommend`, `BookingChatService.turn` và các hình 4.5–4.7.

### 09. Gợi ý sản phẩm có học cùng cách với dịch vụ không?

**Nhánh sản phẩm có luật lọc và hợp đồng riêng.**

Biến thể được xét theo tình trạng bán, ngân sách và hồ sơ liên quan. Yêu cầu hỗn hợp giữ dịch vụ ở MIXED_V1, tránh gán động cơ mua sản phẩm cho sở thích dịch vụ.

*Bằng chứng* · `products.py::eligible` và `mixedWithAndWithoutProductsAlwaysUsesV1AndOnlyFinalCardsAreOffered`.

## C. Hệ thống thông minh

### 10. Tính thông minh nằm ở đâu?

**Hệ thống suy ra phương án từ tri thức dịch vụ, cân nhắc nhiều tiêu chí và điều chỉnh đánh đổi theo phản hồi.**

Một gói có thể phủ nhiều nhu cầu. Bộ sinh thêm phần còn thiếu, bộ lọc kiểm tra tính khả thi, EMA điều chỉnh trọng số rồi bộ xếp hạng tính lại thứ tự.

*Bằng chứng* · `generate_plans`, `PreferenceCalculator`, `rank_adaptive` và ví dụ hạng tư lên hạng nhất ở chương 06.

### 11. Hệ thống có thực sự học không?

**Có, trạng thái ba trọng số thay đổi sau phản hồi và ảnh hưởng lần hỏi mới.**

Nếu chỉ gửi PLAN, phiên bản hồ sơ chưa tăng. Khi một phản hồi thời lượng được nhận, trọng số phút từ 0,25 lên 0,325. Không có bước huấn luyện lại LLM hay tối ưu phần thưởng tích lũy.

*Bằng chứng* · `realFeedbackReversesRankAndRetriesDoNotLearnAgain` xác nhận cả thứ tự và số lần học.

### 12. Vì sao không học từ hành vi click?

**Một lần bấm cho biết khách chọn gì nhưng không cho biết tại sao.**

Khách có thể chọn do vị trí thẻ, giá hoặc dịch vụ bổ sung. Cập nhật trực tiếp từ lượt bấm có nguy cơ củng cố thứ tự đã có. Hiện tại lý do được gửi qua API riêng.

*Bằng chứng* · `RecommendationInteractions.record` tách khỏi `submit`. Trong Chat, PLAN ghi lựa chọn trước phản hồi.

### 13. Nếu khách hàng không feedback thì sao?

**Khách tiếp tục đặt lịch và hồ sơ giữ nguyên.**

Nếu chưa từng học, yêu cầu đủ điều kiện vẫn dùng V1 khởi đầu lạnh. Nếu đã có hồ sơ thì lần tiếp theo có thể dùng trạng thái trước đó. Thời hạn phản hồi kết thúc không xóa sở thích.

*Bằng chứng* · `feedbackIsOptionalAndRestoreReturnsAtMostFivePendingChoices` và `FeedbackPolicy.windowOpen`.

### 14. Cold Start xử lý như thế nào?

**Khi cờ bật và hồ sơ chưa có hoặc số lần học bằng 0, dùng V1.**

Lịch sử dịch vụ đã hoàn thành vẫn có thể đóng góp điểm. Chỉ sau phản hồi hợp lệ đầu tiên mới có cơ sở dùng trọng số đã học. Một thú cưng khác cùng chủ có thể vẫn ở mốc 0.

*Bằng chứng* · `RecommendationRouting.select` và `chatLearnsOnceAcrossRuleRealAgentAndDirectAndOnlyForOnePet`.

## D. Thuật toán

### 15. Tại sao chọn ba tiêu chí?

**Cả ba có thể tính từ dữ liệu sẵn có và gắn với lý do khách có thể nêu.**

Giá và phút là thuộc tính phương án. Mức quen dựa trên ID đã dùng. Chưa có bằng chứng rằng ba trục đại diện đầy đủ cho lựa chọn của mọi khách.

*Bằng chứng* · `RecommendationPreference.Criterion` và các trường đặc trưng trong `RankedCandidate`.

### 16. Tại sao trọng số mặc định là 35, 15, 10?

**Ba hệ số được kế thừa từ thang điểm V1.**

Sau 40 điểm đáp ứng nhu cầu còn 60 điểm, chia từng hệ số cho 60 để được vector ban đầu. Đây là mốc so sánh và khởi tạo, chưa được chứng minh tối ưu trên khảo sát.

*Bằng chứng* · `rank_v1` và `RecommendationPreference.Weights.defaults`.

### 17. Tại sao dùng EMA?

**EMA cập nhật nhanh với ba số hiện tại và cho lý do gần đây ảnh hưởng lớn hơn.**

Cập nhật là tổ hợp lồi. Không cần quét lại lịch sử phản hồi cho mỗi lần học, nhưng cơ sở dữ liệu vẫn lưu vết trước và sau để đối chiếu. Phương pháp nhạy với thứ tự.

*Bằng chứng* · `PreferenceCalculator.ema` và phép khai triển ở mục 7.2.

### 18. Tại sao alpha bằng 0.1?

**Đây là hệ số mặc định có trước thực nghiệm, mỗi bước nhận 10% tín hiệu mới.**

Hệ số này giữ khoảng 34,87% ảnh hưởng ban đầu sau 10 lượt. α lớn hơn có thể đạt mục tiêu sạch nhanh hơn nhưng nhạy hơn với một số chuỗi nhiễu. Chưa có cơ sở chọn hệ số tối ưu cho người dùng thực.

*Bằng chứng* · `DEFAULT_ALPHA`, `metrics_by_alpha.csv` và `robustness_results.csv`.

### 19. Vì sao không xếp hạng lại Top 3 V1?

**Làm vậy có thể loại mất phương án tốt nhất của V2 và làm sai cực tiểu dùng để chuẩn hóa.**

Trong tập bốn phương án, D nhanh nhất nhưng V1 xếp thứ tư. Loại D sẽ khiến thời gian nhỏ nhất thành 60 phút thay vì 30 phút.

*Bằng chứng* · `outside_top3` trong `edge_cases.csv`, D đạt 90,41 ở V2.

### 20. Điểm số có phải xác suất phù hợp không?

**Điểm thể hiện mức ưu tiên tương đối trong tập phương án khả thi.**

40 điểm nền và phần tổng có trọng số là quy tắc thiết kế. Chưa hiệu chuẩn điểm theo tần suất khách thực sự chọn. Điểm 82 không có nghĩa 82% khách sẽ chọn.

*Bằng chứng* · `adaptive.py::_score` và cách tính hai phương án ở mục 7.4.

### 21. Hai phương án cùng điểm hiển thị thì chọn thế nào?

**V2 so điểm thô trước rồi ưu tiên giá thấp, phút ít và dãy UUID tăng dần.**

V1 so điểm đã làm tròn rồi áp dụng cùng quy tắc phá hòa. Với V2 hai điểm hiển thị 100,00 vẫn có thể khác ở chữ số thập phân thứ 33.

*Bằng chứng* · `test_raw_score_then_stable_ties` và ca `rounded_tie`.

### 22. Nếu giá nhỏ nhất bằng 0 thì sao?

**Phương án miễn phí có P bằng 1, mọi giá dương có P bằng 0.**

Quy tắc tránh phép chia cho 0 nhưng làm mất khả năng phân biệt điểm giá giữa các phương án thu tiền. Khi các điểm khác cũng hòa thì giá vẫn tham gia phá hòa.

*Bằng chứng* · `_score` và ví dụ ba mức giá ở mục 7.5.

### 23. Chọn hai hoặc ba lý do có được học nhiều lần không?

**Một phản hồi hợp lệ chỉ tăng một phiên bản.**

Hai lý do nhận mỗi trục 1/2. Ba lý do nhận 1/3 mỗi trục. Chuẩn hóa tập trước khi học ngăn lý do lặp có thêm trọng lượng.

*Bằng chứng* · `canonicalReasons`, `feedbackVector` và bảng ở mục 7.1.

## E. Cơ sở dữ liệu

### 24. Nếu hai feedback đồng thời thì sao?

**Cùng yêu cầu thì xử lý trùng hoặc xung đột. Khác yêu cầu cùng thú cưng thì tuần tự hóa cập nhật hồ sơ.**

Dịch vụ khóa yêu cầu trước khi kiểm tra phản hồi. Khóa hồ sơ và điều kiện số lần học bảo vệ trước cập nhật bị mất. Nếu hai tín hiệu khác nhau, thứ tự nhận khóa có thể làm kết quả cuối khác nhau.

*Bằng chứng* · `submitFeedback`, `getOrCreateForUpdate` và `RecommendationFeedbackServiceIntegrationTest`.

### 25. Vì sao có planId, optionId và recommendationId?

**Mỗi ID trả lời một câu hỏi về phương án, lần xuất hiện hoặc yêu cầu sinh ra nó.**

Cùng cấu hình dịch vụ có thể được đề xuất nhiều lần. Khách chọn thẻ bằng choiceId tương ứng planId, còn phản hồi phải gắn đúng optionId của recommendationId đã chọn.

*Bằng chứng* · `ChatPlan.resolve`, `ChatPlan.verify` và quan hệ khóa ở chương 05.

### 26. Vì sao cần lưu trọng số trước và sau?

**Có thể truy lại phép cập nhật đã thực hiện ngay cả khi hồ sơ tiếp tục thay đổi.**

Một lần phản hồi lưu lý do, α, hai vector và phiên bản sau học. Khi gửi lại, phiên bản trả về thuộc lần đã lưu. Ảnh chụp lúc sinh gợi ý có thể cũ hơn hồ sơ lúc học.

*Bằng chứng* · `RecommendationFeedback` và `sixteenIndependentSelectionsLearnFromPriceThenDuration`.

### 27. Nếu gửi lại cùng mã nhưng thay ngân sách thì sao?

**DIRECT có tracking trả xung đột nếu nội dung chuẩn hóa thay đổi.**

Khóa dùng để tìm yêu cầu cũ, còn dấu băm nội dung xác định tính tương đương. Để quan sát kết quả sau khi học hoặc thay nhu cầu, cần cấp mã mới.

*Bằng chứng* · `RecommendationRequestIdentity.classify` và `noCandidatesLegacyPrecisionAndRequestConflicts`.

### 28. Khách chọn trước khi Web báo hiển thị có hợp lệ không?

**Có, nếu phương án đã được đề xuất và lựa chọn hợp lệ.**

Báo hiển thị có thể đến chậm hoặc không có ở một client cũ. Việc nhận phản hồi vẫn đòi hỏi lựa chọn chính thức và các điều kiện chính sách riêng.

*Bằng chứng* · `submitFeedback` kiểm tra `offeredRank` và `selectedAt`. Sơ đồ 14 mô tả hai đường đến SELECTED.

## F. AI Agent và RAG

### 29. AI Agent có tự cập nhật trọng số được không?

**Không. Agent không được cấp công cụ học hoặc gửi phản hồi.**

Agent có thể đề nghị gọi `recommend_services`. Java kiểm tra đối số và chỉ API phản hồi của khách đi tới dịch vụ cập nhật. Hệ thống còn kiểm tra ưu tiên có căn cứ trong lời khách.

*Bằng chứng* · Danh sách công cụ ở `ai/agent/main.py` và ca `protectedArgumentsCannotEnterServiceToolOrTriggerLearning`.

### 30. RAG có quyết định thứ hạng gói chăm sóc không?

**RAG phục vụ truy xuất kiến thức cho câu hỏi chăm sóc.**

Kết quả truy xuất có thể cung cấp ngữ cảnh trả lời. Dữ liệu tính thứ hạng gồm danh mục, lịch sử dịch vụ, giới hạn và trọng số. Không có đầu vào là điểm tương đồng đoạn tài liệu.

*Bằng chứng* · `ai/rag/main.py::query_rag` và `ai/recommendation/main.py::RecommendRequest`.

### 31. Đã kiểm thử Agent thật đến đâu?

**Đã có HTTP đến dịch vụ Agent cục bộ, phần gọi mô hình bên ngoài dùng dữ liệu giả lập.**

Trong ca tích hợp, `ask_model` được thay bằng fixture, tức phản hồi định trước. Một số ca lỗi mô phỏng thêm ở AgentClient. Không thể từ đó kết luận về độ chính xác hiểu tiếng Việt của nhà cung cấp.

*Bằng chứng* · `ChatRecommendationIntegrationTest`, `LocalRecommendationEngine` và `logs/bao-cao-2.8.md`.

## G. Bảo mật

### 32. Biết UUID của khách khác có thể gửi phản hồi không?

**Luồng xử lý yêu cầu cả danh tính hợp lệ và quyền sở hữu đối tượng.**

Backend tìm gợi ý theo khách từ principal, kiểm tra thú cưng còn hoạt động, khóa yêu cầu rồi kiểm tra phương án thuộc đúng phạm vi. API không cho khách tự đặt customerId.

*Bằng chứng* · `lockOwnedRequest` và `scopeAndStrictInputAreEnforcedByAuthenticatedHttp`.

### 33. Có thể chỉnh trọng số từ trình duyệt không?

**API công khai không nhận vector do trình duyệt tự cung cấp.**

Backend chọn hồ sơ và phiên bản. Yêu cầu nội bộ V2 cần đúng ba chuỗi số thập phân hợp lệ, được kiểm tra miền và tổng. Cơ chế này vẫn cần bảo vệ khóa liên dịch vụ.

*Bằng chứng* · `RecommendationJson`, `RecommendationRouting.weights` và `test_weight_schema_range_and_size`.

### 34. Dấu băm có thay thế xác thực không?

**Không. Nó phục vụ so sánh nội dung đã chuẩn hóa.**

Một người có thể tự tính SHA-256 nên có dấu băm không chứng minh quyền. Kiểm tra người dùng, quyền nghiệp vụ và chủ thú cưng vẫn cần thực hiện trước khi phát lại dữ liệu.

*Bằng chứng* · `RecommendationRequestIdentity.sha256` và `RecommendationWorkflow.prepare`.

## H. Thực nghiệm

### 35. Vì sao dùng 90 scenario?

**Thiết kế chia đều 30 tình huống cho từng tiêu chí, thuận tiện so sánh ghép cặp và xem từng nhóm.**

Mẫu được tạo bằng seed cố định. Chưa có tính toán cỡ mẫu theo công suất thống kê dựa trên dữ liệu thực. Con số 90 không bảo đảm đại diện cho thị trường.

*Bằng chứng* · `experiment_protocol.md` và `scenarios.csv` ghi rõ thiết kế.

### 36. 900 lượt có phải 900 người dùng không?

**Không. Đó là 90 tình huống, mỗi tình huống có năm mốc và hai nhánh đánh giá.**

Các mốc dùng lại cùng đầu vào. Nhánh mang nhãn V2 ở n = 0 thực thi V1. Mỗi mốc chỉ có 90 cặp để tính chênh lệch.

*Bằng chứng* · `raw_results.csv` có 900 dòng dữ liệu và 90 mã tình huống.

### 37. Vì sao HR@3 đạt 100%?

**Sau 10 phản hồi nhất quán, cả 90 tình huống đều có ít nhất một mục tiêu trong ba hạng đầu.**

Ở V2 có 86 mục tiêu tốt nhất tại hạng 1, ba tại hạng 2 và một tại hạng 3. Một lần trúng trong ba lựa chọn là đủ. Điều này không có nghĩa cả ba lựa chọn đều tối ưu.

*Bằng chứng* · `metrics_by_feedback.csv` và các hạng của S006, S026, S042, S052 trong `raw_results.csv`.

### 38. Vì sao nhóm lịch sử đạt 100%?

**Cả 30 tình huống đều có lịch sử phân biệt được phương án và cung cấp lý do quen thuộc nhất quán.**

Sau 10 H, trọng số quen xấp xỉ 0,7094. Có 14 tình huống nhận nhiều mục tiêu. Với 16 tình huống chỉ một mục tiêu, V2 cũng đạt 16/16. Không suy rộng sang thú cưng chưa có lịch sử.

*Bằng chứng* · `metrics_by_profile.csv` và `analysis/tie_sensitivity.csv`.

### 39. Dữ liệu mô phỏng có thiên vị V2 không?

**Có yếu tố thuận lợi cho V2 vì phản hồi sạch trùng với tiêu chí định nghĩa mục tiêu.**

Dùng cùng tập khả thi và nhãn tính độc lập giúp so công bằng trên bài toán đã chọn. Việc lựa chọn bài toán vẫn ưu ái mô hình học đúng ba tiêu chí. Khi chọn cả ba lý do, HR@1 chỉ còn 63,33%.

*Bằng chứng* · `experiment_protocol.md` và `stress_results.csv`.

### 40. Có data leakage không?

**Chưa phát hiện việc dùng ID đáp án kiểm tra làm đầu vào học trong quy trình đã kiểm.**

Các ID của lượt cung cấp lý do tách khỏi yêu cầu kiểm tra, nhãn được tính riêng trước xếp hạng. Tuy vậy lý do luôn tiết lộ tiêu chí mục tiêu trong kịch bản sạch. Đây là giả định cần nêu rõ.

*Bằng chứng* · `test_seed_and_isolation` và `test_deliberate_leak_rejected` trong `scripts/tests/test_evaluate_recommendation.py`.

### 41. Đồng hạng có giải thích toàn bộ mức tăng không?

**Không. Ngay trên 69 tình huống chỉ có một mục tiêu, tỷ lệ đúng đầu bảng tăng từ 44/69 lên 65/69.**

Chênh lệch là 30,43 điểm phần trăm. Tầng 21 tình huống nhiều mục tiêu tăng từ 12/21 lên 21/21. Hai tầng có cơ cấu nhóm khác nhau nên không suy luận tác động nhân quả của đồng hạng.

*Bằng chứng* · Phân tích sau thực nghiệm trong `analysis/tie_sensitivity.py`, không phải tiêu chí đã đăng ký trước.

### 42. Vì sao dùng bootstrap ghép cặp?

**Cần giữ hai kết quả của cùng tình huống đi cùng nhau khi lấy mẫu lại.**

Mỗi lần lặp lấy có hoàn lại 30 cặp mỗi nhóm. Qua 5.000 lần, khoảng 95% cho chênh HR@1 ở n = 10 là 25,56–41,11 điểm phần trăm. Khoảng này chỉ mô tả biến thiên trong thiết kế mô phỏng.

*Bằng chứng* · `bootstrap` trong `scripts/evaluate_recommendation.py` và `metrics_by_feedback.csv`.

### 43. CVR bằng 0 có nghĩa là gì?

**Không phát hiện vi phạm ràng buộc trong 2.700 phương án được trả ở bộ chính.**

Ở đây CVR là tỷ lệ vi phạm điều kiện, không đo chuyển đổi đặt lịch. Bộ kiểm tra xét ID, giá, thời lượng, thành phần và độ phủ. Phương án trùng giữa các mốc vẫn là những lần trả kết quả riêng.

*Bằng chứng* · `check_options`, `constraint_violations.csv` và `summary.json`.

## I. Hạn chế

### 44. Hệ thống đã chứng minh hiệu quả thực tế chưa?

**Chưa. Kết quả chứng minh khả năng khớp mục tiêu mô phỏng và một số luồng tích hợp.**

Chưa đo mức hài lòng, xác suất gửi phản hồi tự nhiên hoặc tỷ lệ khách hoàn tất lịch trên môi trường thực. Dữ liệu thử được sinh có kiểm soát.

*Bằng chứng* · `summary.json` ghi nhận mô phỏng. Chương 16 khoanh phạm vi bằng chứng.

### 45. Nếu khách hàng thay đổi sở thích thì sao?

**EMA điều chỉnh dần nếu khách tiếp tục nêu lý do mới. Khách có thể dùng ưu tiên tức thời khi đủ điều kiện.**

Trong 180 cặp chuyển sở thích, 72 đã đúng ngay từ đầu. Trong 108 cặp còn lại có 95 đạt trong 10 lượt mới và 13 chưa đạt. Đây là cặp danh mục và hướng chuyển, không phải 180 khách.

*Bằng chứng* · `adaptation_results.csv` và `adaptation_summary.csv` tại α = 0,10.

### 46. Nếu feedback sai thì sao?

**Một lý do hợp lệ về cú pháp nhưng sai ý định vẫn làm thay đổi trọng số.**

Ảnh hưởng của tín hiệu đó giảm dần khi có lần học tiếp. Ở xác suất thay lý do 30%, HR@1 trung bình còn 87,00% với α = 0,10. Gửi lại cùng yêu cầu với tập lý do khác gây xung đột, không sửa bản ghi cũ.

*Bằng chứng* · `robustness_results.csv` và `RecommendationFeedbackService.retry`.

### 47. Nếu trọng số hội tụ về một tiêu chí thì sao?

**Hai tiêu chí còn lại có thể gần như mất ảnh hưởng lên thứ tự.**

Khi lặp một vector đơn vị, phần của hồ sơ ban đầu giảm theo lũy thừa. Ràng buộc cứng vẫn được giữ. Chưa có cơ chế điều chuẩn để duy trì ngưỡng tối thiểu cho mỗi trục.

*Bằng chứng* · Phép khai triển ở 7.2 và thử 200 phản hồi trong `stress_results.csv`.

### 48. Hạn chế lớn nhất của đề tài là gì?

**Chưa biết mục tiêu mô phỏng đại diện đến đâu cho quyết định thực tế của khách.**

Bộ chính giả định một tiêu chí ổn định và 10 lý do trùng khớp. Khách thật có thể đổi nhu cầu, không trả lời hoặc đánh đổi nhiều yếu tố cùng lúc. Một nghiên cứu độc lập là cần thiết trước khi suy rộng.

*Bằng chứng* · So sánh thử hai lý do 72,22% và ba lý do 63,33% với kết quả sạch 95,56%.

## J. Hướng phát triển

### 49. Sẽ kiểm chứng với người dùng như thế nào?

**Ưu tiên thử nghiệm tự nguyện với hai danh sách ẩn tên phiên bản.**

Giữ cùng nhu cầu, ngẫu nhiên hóa thứ tự trình bày, thu quyết định và mức hài lòng độc lập. Đo cả tỷ lệ bỏ qua phản hồi, tách tập kiểm định theo khách. Đây là đề xuất chưa triển khai.

*Bằng chứng* · Khoảng trống được xác định từ mục 10.2 và phạm vi mô phỏng trong giao thức.

### 50. Có nên tăng α lên 0,5 ngay không?

**Chưa đủ bằng chứng để thay đổi hệ số mặc định.**

Ở dữ liệu sạch, α = 0,50 đạt 100% HR@1 tại n = 10. Với nhiễu 30%, số lượt có RR thấp hơn V1 là 55 so với 16 ở α = 0,10. Nên kiểm định trên chuỗi độc lập trước khi chọn.

*Bằng chứng* · `metrics_by_alpha.csv` và `robustness_results.csv`. Đây là so sánh trong thí nghiệm đã có.

### 51. Cần đo gì trước khi cân nhắc triển khai?

**Cần đo tải đồng thời và thời gian chờ khóa, đồng thời đánh giá chất lượng lựa chọn thực.**

Ở 500 mục, P95 của Workflow tăng từ 105,69 lên 132,52 ms dù thời gian trung bình giảm nhẹ. Phép đo cục bộ chưa bao gồm HTTP vào Java. Nên đo nhiều phiên và theo dõi tỷ lệ lỗi trước khi ra quyết định.

*Bằng chứng* · `performance_results.csv` và `scripts/tests/WorkflowBenchmark.java`.
