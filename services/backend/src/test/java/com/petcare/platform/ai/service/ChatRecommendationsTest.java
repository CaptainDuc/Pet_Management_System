package com.petcare.platform.ai.service;

import com.petcare.platform.servicecatalog.domain.CareService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.*;

class ChatRecommendationsTest {
    @Test void explicitPrioritiesMustBeAffirmativeUnambiguousAndSeparateFromLimits() {
        assertThat(ChatRecommendations.priority("Ưu tiên giá rẻ")).isEqualTo(LOW_PRICE);
        assertThat(ChatRecommendations.priority("Muốn làm nhanh nhất")).isEqualTo(SHORT_DURATION);
        assertThat(ChatRecommendations.priority("Ưu tiên dịch vụ đã từng sử dụng")).isEqualTo(FAMILIAR_SERVICE);
        assertThat(ChatRecommendations.priority("Không cần rẻ nhất, tôi muốn nhanh.")).isEqualTo(SHORT_DURATION);
        for (String text : List.of("Ngân sách 300k", "Tôi muốn làm trong 90 phút", "Tối đa 1 tiếng",
                "Không cần nhanh nhất", "Đừng ưu tiên giá rẻ", "Ưu tiên giá rẻ và nhanh nhất",
                "Không cần dùng dịch vụ quen", "Muốn so sánh giá", "Bé từng sử dụng dịch vụ nào?"))
            assertThat(ChatRecommendations.priority(text)).as(text).isNull();
    }
    @Test void alternativeDateRequiresPermissionAndMustBeInsideBookingWindow() {
        var today = java.time.LocalDate.of(2026,12,13);
        var other = BookingChatLanguage.alternative("Tìm chiều nay, nếu không có giờ thì tìm sáng ngày 2026-12-14.",today);
        assertThat(other.date()).isEqualTo(today.plusDays(1));
        assertThat(other.period()).isEqualTo("MORNING");
        assertThat(BookingChatLanguage.alternative("Nếu không có giờ thì tìm ngày 2027-01-01",today)).isNull();
        assertThat(BookingChatLanguage.alternative("Không được tự chọn ngày mai",today)).isNull();
    }

    @Test void mixedShoppingUsesOnlyRequestedCategoriesAndOneServiceBudget() {
        var bath = new CareService();
        bath.setId(UUID.randomUUID());
        bath.setName("Tắm vệ sinh");
        for (var spa : List.of("đi spa", "đi spa tắm vệ sinh")) {
            String text = "Mimi là mèo 4kg, hơi kén ăn, dị ứng thịt gà. Tôi có 500k, muốn mua đồ ăn và cho bé "
                    + spa + " vào cuối tuần. Bạn tính giúp tôi sao cho hợp lý.";
            var request = ChatRecommendations.shoppingRequest(text,List.of(bath));
            assertThat(request.needs()).containsExactly(bath.getId());
            assertThat(request.categories()).containsExactly("FOOD");
            assertThat(request.budget()).isEqualTo(500000L);
        }
        assertThat(ChatRecommendations.statedBudget("Giới hạn hai trăm nghìn đồng")).isEqualTo(200000L);
        assertThat(ChatProfileUpdate.asks("Mimi có dị ứng gà, tôi muốn mua hạt")).isFalse();
    }
    @Test void checksQuotedMoneyAgainstActualPricesWithoutCountingWeightsOrTimes() {
        var items = List.of(new ChatRecommendations.Listing("Pate cá ngừ", "85 g", "CAT", 25000));
        assertThat(ChatRecommendations.supportedPrices("Pate 85 g giá 25.000 VND.",items,List.of(),null)).isTrue();
        assertThat(ChatRecommendations.supportedPrices("25k cho gói 85 g",items,List.of(),null)).isTrue();
        assertThat(ChatRecommendations.supportedPrices("Pate giá 29.000đ",items,List.of(),null)).isFalse();
        assertThat(ChatRecommendations.supportedPrices("Pate 25k, tổng 75000",items,List.of(),null)).isFalse();
        assertThat(ChatRecommendations.prices("Bé 4kg, hẹn 14:30, ngân sách 500k, còn 325.000 ₫"))
                .containsExactlyInAnyOrder(500000L,325000L);
    }

    @Test void newTopicsRemainNonClinicalAndDoNotTurnStorageQuestionsIntoShopping() {
        for (var question : List.of("Mèo cứ cào ghế sofa thì làm sao?", "Chơi gì với chó ở nhà?",
                "Pate mở nắp rồi để đâu?", "Nhà có nhiều mèo cần bao nhiêu trụ cào?")) {
            assertThat(CareIntentClassifier.asksRoutineAdvice(question)).as(question).isTrue();
            assertThat(ChatRecommendations.parse(question, null, List::of)).isNull();
        }
        assertThat(CareIntentClassifier.isRoutineCareQuestion("Chó sốt, dùng thuốc gì sau khi chơi trò chơi?")).isFalse();
        assertThat(CareIntentClassifier.isRoutineCareQuestion("Mèo đau khi cào thảm thì làm sao?")).isFalse();
    }

    @Test void speciesClarificationNeverGuessesFromDamagedTextOrAmbiguousReplies() {
        assertThat(ChatPetProfile.speciesCode("Ch?")).isNull();
        assertThat(ChatPetProfile.speciesLabel("Ch?")).isEqualTo("Chưa rõ loài");
        assertThat(ChatPetProfile.speciesReply("Bé nhà mình là mèo nhé")).isEqualTo("CAT");
        assertThat(ChatPetProfile.speciesReply("Chó")).isEqualTo("DOG");
        assertThat(ChatPetProfile.speciesReply("Cả chó và mèo")).isNull();
    }

    @Test void followUpAddsClothingWithoutLosingFoodOrBudget() {
        var food = ChatRecommendations.parse("Tìm pate với 300k", null, List::of);
        var together = ChatRecommendations.parse("Gợi ý mua thêm áo len", food, List::of);
        assertThat(together.categories()).containsExactlyInAnyOrder("FOOD", "CLOTHING");
        assertThat(together.productTerms().get("FOOD")).containsExactly("pate");
        assertThat(together.productTerms().get("CLOTHING")).containsExactly("ao len");
        assertThat(together.budget()).isEqualTo(300000L);
        var changed = ChatRecommendations.parse("Đổi sang sữa tắm", together, List::of);
        assertThat(changed.categories()).containsExactly("CARE");
        assertThat(changed.productTerms()).doesNotContainKeys("FOOD", "CLOTHING");
    }

    @Test void shoppingDetailsSurviveBudgetRepliesButNotTopicChanges() {
        var food = ChatRecommendations.parse("Tìm patê cho Mimi", null, List::of);
        assertThat(food.productTerms().get("FOOD")).containsExactly("pate");
        var priced = ChatRecommendations.parse("Mình muốn chi 120 nghìn", food, List::of);
        assertThat(priced.productTerms()).isEqualTo(food.productTerms());
        assertThat(priced.budget()).isEqualTo(120000L);
        var next = ChatRecommendations.parse("Tìm áo khoác", priced, List::of);
        assertThat(next.categories()).containsExactly("CLOTHING");
        assertThat(next.productTerms()).doesNotContainKey("FOOD");
        assertThat(next.budget()).isNull();
    }

    @Test void routineQuestionsAreNotShoppingOrProfileChanges() {
        var last = ChatRecommendations.parse("Gợi ý thức ăn",null,List::of);
        for (String question : List.of("Bảo quản thức ăn cần làm gì?", "Bạn có cần giữ túi thức ăn không?",
                "Gói đựng hạt ban đầu có nên vứt đi không?", "Thức ăn ướt đã mở nên làm gì?",
                "Bạn có biết hạt đã mở để được không?", "Chải lông cho chó có ích gì?"))
            assertThat(ChatRecommendations.parse(question,last,List::of)).as(question).isNull();
        for (String question : List.of("Shop có bán hạt không?", "Bán pate cho mèo chứ?", "Shop co ban hat khong?"))
            assertThat(ChatRecommendations.parse(question,null,List::of).products()).as(question).isTrue();
        assertThat(ChatProfileUpdate.changes("Tôi muốn mua sữa tắm cho bé nặng 5 kg")).isFalse();
        assertThat(ChatRecommendations.budget("Bé nặng 12,5 kg, muốn mua áo 200k")).isEqualTo(200000);
        assertThat(ChatRecommendations.budget("Tắm ngày 2026-12-24 lúc 10 giờ")).isNull();
    }

    @Test void careProductNamesDoNotStartAGroomingPlan() {
        var bath = new CareService();
        bath.setId(UUID.randomUUID());
        bath.setName("Tắm vệ sinh");
        for (String name : List.of("sữa tắm", "khăn tắm", "lược chải lông")) {
            var request = ChatRecommendations.parse("Tìm " + name + " dưới 150k", null, () -> List.of(bath));
            assertThat(request.services()).as(name).isFalse();
            assertThat(request.categories()).containsExactly("CARE");
        }
    }

    @Test void backendChecksAllergenWordsAndMissingLabels() {
        var pet = new ProductRecommendationService.Pet("CAT", null, List.of("thịt GÀ", "cá"));
        for (var tags : List.of(List.of("gà"), List.of("ca ngu"), List.of("vịt", "gà"), List.<String>of())) {
            var food = new ProductRecommendationService.Candidate(UUID.randomUUID(), UUID.randomUUID(), "FOOD",
                    "CAT", "85 g", null, null, tags, 50000L, true);
            assertThat(ProductRecommendationService.conflicts(food, pet)).as(tags.toString()).isTrue();
        }
        var rice = new ProductRecommendationService.Candidate(UUID.randomUUID(), UUID.randomUUID(), "FOOD",
                "CAT", "85 g", null, null, List.of("gạo"), 50000L, true);
        assertThat(ProductRecommendationService.conflicts(rice, pet)).isFalse();
    }

    @Test void vietnameseBudgetsAndDuration() {
        for (String input : List.of("300000", "300.000", "300.000 đ", "300,000", "300k", "300 nghìn"))
            assertThat(ChatRecommendations.budget(input)).as(input).isEqualTo(300000L);
        assertThat(ChatRecommendations.budget("1,5 triệu")).isEqualTo(1500000L);
        assertThat(ChatRecommendations.budget("Tắm 90 phút cho bé 5 kg")).isNull();
        assertThat(ChatRecommendations.budget("-500k")).isNegative();
        var mixed = ChatRecommendations.parse("Kết hợp dịch vụ và sản phẩm",null,List::of);
        var bath = new CareService();
        bath.setId(UUID.randomUUID());
        bath.setName("Tắm vệ sinh");
        var request = ChatRecommendations.parse("Tắm và mua áo, 500k, 1 tiếng 30 phút",mixed,()->List.of(bath));
        assertThat(request.minutes()).isEqualTo(90);
        assertThat(request.budget()).isEqualTo(500000);
        assertThat(request.needs()).containsExactly(bath.getId());
        assertThat(request.categories()).containsExactly("CLOTHING");
        var food = ChatRecommendations.parse("Gợi ý hạt tầm 300k",request,()->List.of(bath));
        assertThat(food.services()).isFalse();
        assertThat(food.categories()).containsExactly("FOOD");
        assertThat(ChatRecommendations.parse("Tìm quần áo",request,()->List.of(bath)).services()).isFalse();
        assertThat(ChatRecommendations.parse("Gợi ý vệ sinh và chăm sóc",food,List::of).categories()).containsExactly("CARE");
    }
}
