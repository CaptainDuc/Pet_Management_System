# 14. Ma trận truy vết yêu cầu, mã nguồn và kiểm thử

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

Ký hiệu trong cột kết quả phân biệt nguồn bằng chứng với tiền tố tệp. Tất cả ca được dẫn đều có kết quả đạt trong phạm vi mô tả. Đánh giá mức hoàn thành của từng nhóm chức năng nằm trong [kiểm toán cuối](16-final-audit.md).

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


## 14.1. Dữ liệu và định danh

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

## 14.2. Ràng buộc, định tuyến và xếp hạng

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

## 14.3. Theo dõi, EMA, giao dịch và quyền truy cập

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

## 14.4. Hội thoại, Agent và ứng dụng khách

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

## 14.5. Thực nghiệm và khả năng tái hiện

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

## 14.6. Đối chiếu tệp kết quả thực nghiệm

| Yêu cầu | Thành phần | Tệp mã nguồn | Phương thức | Cách kiểm tra | Kết quả |
|---|---|---|---|---|---|
| Tái hiện kết quả | Đánh giá ngoại tuyến | `scripts/evaluate_recommendation.py` | `run(True)` | Tính lại trong bộ nhớ, đối chiếu SHA-256 của từng kết quả với [biên bản đối chiếu](../experiments/adaptive-v2/reproducibility.json). Chặn ghi ra đĩa trong lượt kiểm tra này | Khớp 18/18 tệp. Không ghi đè kết quả Bước 3.0 |
| Chất lượng chính | So sánh theo số phản hồi | `scripts/evaluate_recommendation.py` | `stable` | Đối chiếu [kết quả từng lượt](../experiments/adaptive-v2/raw_results.csv) với [bảng theo mốc](../experiments/adaptive-v2/metrics_by_feedback.csv) | 900 lượt chính. Ở α = 0,1 và n = 10, HR@1 tương ứng 56/90 và 86/90 |
| Đổi sở thích | Thử nghiệm chuyển tiêu chí | `scripts/evaluate_recommendation.py` | `adaptation` | Kiểm tra [bảng tổng hợp chuyển đổi](../experiments/adaptive-v2/adaptation_summary.csv) của sáu hướng tại α = 0,1 | 13/180 trường hợp chưa đạt mục tiêu mới sau tối đa 10 phản hồi chuyển đổi |
| Độ trễ | Đo tuần tự | `scripts/recommendation_benchmark.py` | `quantile` | Từ [mẫu thời gian](../experiments/adaptive-v2/performance_samples.csv), tính lại n, p50, p95, p99 theo tầng, kích thước và phiên bản, so với [bảng tổng hợp](../experiments/adaptive-v2/performance_results.csv) | Khớp 30/30 nhóm, mỗi nhóm 100 mẫu, trong sai số làm tròn sáu chữ số thập phân của đơn vị ms. Chưa đo lại tải |
| Đồng hạng | Phân tích bổ sung | `docs/adaptive-recommendation/analysis/tie_sensitivity.py` | `labels`, `verify_rankings`, `sensitivity` | Đối chiếu nhãn với ứng viên và thứ hạng tại α = 0,1 và n = 10. Xem [bảng bổ sung](analysis/tie_sensitivity.csv) | Trong 69 tình huống một đích, số lần đứng đầu đúng là 44 và 65. Trong 21 tình huống nhiều đích, kết quả là 12 và 21 |

Lệnh gốc chạy chế độ kiểm tra của `scripts/evaluate_recommendation.py` mặc định vẫn ghi tệp biên bản `reproducibility.json` khi đối chiếu thành công. Việc chặn ghi ở Bước 3.1 chỉ áp dụng cho lần kiểm tra trong bộ nhớ. Phân tích đồng hạng có thể chạy riêng theo [hướng dẫn trong chương thực nghiệm](09-experimental-evaluation.md).
