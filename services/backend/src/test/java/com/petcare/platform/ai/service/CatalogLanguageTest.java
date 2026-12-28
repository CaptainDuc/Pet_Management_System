package com.petcare.platform.ai.service;

import com.petcare.platform.servicecatalog.domain.CareService;
import org.junit.jupiter.api.Test;
import java.util.*;
import static com.petcare.platform.servicecatalog.domain.CareService.catalogId;
import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.*;
import static org.assertj.core.api.Assertions.assertThat;

class CatalogLanguageTest {
    private static CareService item(int id, String name, int... children) {
        var service = new CareService();
        service.setId(catalogId(id));
        service.setName(name);
        for (var child : children) service.getIncludedServiceIds().add(catalogId(child));
        return service;
    }
    private static final List<CareService> CATALOG = List.of(
            item(1,"Tắm vệ sinh"),item(4,"Cắt móng"),item(9,"Vệ sinh & nhổ lông tai"),
            item(10,"Cắt & mài dũa móng"),item(17,"Tắm nhanh và sấy"),item(18,"Tắm khử mùi"),
            item(19,"Tỉa lông khuôn mặt"),item(20,"Vệ sinh quanh mắt"),item(21,"Vệ sinh bàn chân"),
            item(22,"Dưỡng đệm chân"),item(23,"Chải loại bỏ lông rụng"),item(24,"Ủ dưỡng lông"),
            item(25,"Combo tắm nhanh và vệ sinh chân",17,21),item(26,"Combo tắm, tai và móng",1,9,10),
            item(27,"Combo vệ sinh răng và tai",13,9),item(28,"Combo chăm sóc chân và móng",21,22,10),
            item(29,"Combo tắm và ủ dưỡng lông",1,24),item(30,"Combo tắm và chải lông rụng",1,23),
            item(31,"Combo tỉa mặt và vệ sinh quanh mắt",19,20));

    @Test void exactNamesAndAliasesUseOneActiveId() {
        Map.ofEntries(Map.entry("Tôi muốn tắm nhanh cho bé",17),Map.entry("Toi muon tam khu mui",18),
                Map.entry("Tỉa lông mặt",19), Map.entry("dưỡng đệm chân",22), Map.entry("u duong long",24),
                Map.entry("Chải bớt lông rụng",23), Map.entry("Tắm dưỡng lông",29),
                Map.entry("Quick Care",25),Map.entry("Fresh Care",26),Map.entry("Dental Care",27),
                Map.entry("Paw Care",28),Map.entry("Silky Coat",29),Map.entry("De-shedding",30),
                Map.entry("Beauty Care",31)).forEach((q,n) -> {
            var match=BookingChatSelection.mentions(q,CATALOG);
            assertThat(match.services()).as(q).extracting(CareService::getId).containsExactly(catalogId(n));
            assertThat(match.clarify()).as(q).isFalse();
        });
        for (var item : CATALOG)
            assertThat(BookingChatSelection.mentions(item.getName(),CATALOG).services()).containsExactly(item);
        assertThat(BookingChatSelection.mentions("Fresh Care", List.of()).services()).isEmpty();
    }

    @Test void ambiguousAndNegativeRequestsNeedConfirmation() {
        for (String q : List.of("Tắm và sấy cho chó","Tôi muốn chăm sóc bàn chân",
                "Gợi ý tắm, vệ sinh tai và cắt móng", "khong tam nhanh", "không muốn tắm khử mùi",
                "Tắm vệ sinh, không cắt móng"))
            assertThat(BookingChatSelection.clarification(q,CATALOG)).as(q).isNotBlank();
        assertThat(ChatRecommendations.priority("Tôi muốn tắm nhanh cho bé")).isNull();
        assertThat(ChatRecommendations.priority("Có gói nào tiết kiệm hơn không?")).isEqualTo(LOW_PRICE);
        assertThat(ChatRecommendations.priority("Có gói nào nhanh hơn không?")).isEqualTo(SHORT_DURATION);
    }

    @Test void agentCannotSubstituteOrAddUnrequestedWorkWhenLookingUpSlots() {
        String text="Tôi muốn tắm nhanh cho bé";
        var quick = List.of(catalogId(17));
        BookingChatSelection.checkSlotSelection(text,CATALOG,List.of(),quick);
        for (var proposal : List.of(List.of(catalogId(1)),List.of(catalogId(17),catalogId(9))))
            org.assertj.core.api.Assertions.assertThatIllegalArgumentException().isThrownBy(() ->
                    BookingChatSelection.checkSlotSelection(text,CATALOG,List.of(),proposal));
        BookingChatSelection.checkSlotSelection("Thêm vệ sinh tai",CATALOG,quick,List.of(catalogId(17),catalogId(9)));
    }

    @Test void nailExclusionsSurviveVerbPhrasesAndCoverage() {
        for (String phrase : List.of("không cắt móng", "bỏ cắt móng", "không làm móng",
                "không muốn sử dụng dịch vụ cắt móng", "không sử dụng dịch vụ cắt móng", "không dùng cắt móng")) {
            var message = "Tắm và vệ sinh tai, " + phrase + ", tối đa 120 phút";
            var scope = ServiceConstraints.read(ServiceLanguage.normalize(message), null, CATALOG);
            assertThat(scope).as(phrase).isNotNull();
            assertThat(scope.clarification()).as(phrase).isNull();
            var advice = scope.apply(ChatRecommendations.parse(scope.text(), null, () -> CATALOG));
            assertThat(advice.needs()).as(phrase).containsExactlyInAnyOrder(catalogId(1), catalogId(9));
            assertThat(advice.selection().excludedServiceIds()).as(phrase).containsExactly(catalogId(4));
            assertThat(advice.minutes()).isEqualTo(120);
        }
        assertThat(ServiceConstraints.applies("Tôi muốn sử dụng dịch vụ cắt móng")).isFalse();
        assertThat(CareService.expandCoverage(Set.of(catalogId(10)))).contains(catalogId(4));
        assertThat(ServiceConstraints.read("Không muốn sử dụng dịch vụ cắt móng", null, CATALOG)
                .clarification()).isNotBlank();
    }

    @Test void separateExclusionsAndKeepThemForFollowUps() {
        assertThat(ServiceConstraints.applies("Mình muốn dùng combo cơ bản")).isFalse();
        assertThat(ServiceConstraints.applies("Đặt đúng tắm vệ sinh")).isFalse();
        assertThat(ServiceConstraints.applies("Đừng tắm nhanh")).isTrue();
        assertThat(ServiceConstraints.applies("Chỉ đúng nhu cầu")).isTrue();
        var scoped = ServiceConstraints.read("Gợi ý tắm vệ sinh, không cắt móng, 400k, 120 phút", null, CATALOG);
        var initial = scoped.apply(ChatRecommendations.parse(scoped.text(), null, () -> CATALOG));
        assertThat(initial.needs()).containsExactly(catalogId(1));
        assertThat(initial.selection().excludedServiceIds()).containsExactly(catalogId(4));
        var next = ChatRecommendations.parse("Gợi ý lại, ưu tiên giá thấp",initial,()->CATALOG);
        assertThat(next.selection()).isEqualTo(initial.selection());
        assertThat(next.minutes()).isEqualTo(120);
        assertThat(next.budget()).isEqualTo(400000L);
        var changed = ChatRecommendations.parse("Gợi ý cắt móng", next, () -> CATALOG);
        assertThat(changed.selection().excludedServiceIds()).isEmpty();
        assertThat(ServiceConstraints.read("Tôi không muốn tắm nhanh", null, CATALOG).clarification()).isNotBlank();
    }

    @Test void typosShorthandAndTimeLimits() {
        var text = ServiceLanguage.normalize("goii y tamm vs, vst, ko cat mogn, 350k, toi da 1h30p");
        var constraints = ServiceConstraints.read(text, null, CATALOG);
        var request = constraints.apply(ChatRecommendations.parse(constraints.text(),null,()->CATALOG));
        assertThat(request.needs()).containsExactlyInAnyOrder(catalogId(1),catalogId(9));
        assertThat(request.selection().excludedServiceIds()).contains(catalogId(4));
        assertThat(request.minutes()).isEqualTo(90);
        assertThat(request.budget()).isEqualTo(350000L);
        assertThat(ChatRecommendations.parse(ServiceLanguage.normalize("Gợi ý tắm vệ sinh, ba trăm nghìn, tối đa 1 tiếng rưỡi"),
                null,()->CATALOG).budget()).isEqualTo(300000L);
        assertThat(ChatRecommendations.priority(ServiceLanguage.normalize("Ưu tiên giá tốt nhất"))).isEqualTo(LOW_PRICE);
        assertThat(ChatRecommendations.priority(ServiceLanguage.normalize("Ko ưu tiên nhanh nhất"))).isNull();
    }

    @Test void editsMustKeepOtherNeedsAndDoNotAddNegatedWork() {
        var original = ChatRecommendations.parse("Gợi ý tắm vệ sinh và cắt móng, 400k, 120 phút", null,()->CATALOG);
        var replacement = ServiceLanguage.change("Thay cắt móng bằng vệ sinh tai", original, CATALOG).advice();
        assertThat(replacement.needs()).containsExactly(catalogId(1),catalogId(9));
        assertThat(replacement.budget()).isEqualTo(400000L);
        assertThat(replacement.minutes()).isEqualTo(120);
        assertThat(replacement.selection().excludedServiceIds()).contains(catalogId(4));
        assertThat(ServiceLanguage.change("Bỏ vệ sinh tai", replacement, CATALOG).advice().needs()).containsExactly(catalogId(1));
        assertThat(ServiceLanguage.change("Thay cắt móng bằng abc", original, CATALOG).question()).isNotBlank();
        var c = ServiceConstraints.read("Không cắt móng nữa, không tỉa lông mặt", original, CATALOG);
        var revised = c.apply(ChatRecommendations.parse(c.text(),original,()->CATALOG));
        assertThat(revised.needs()).containsExactly(catalogId(1));
        assertThat(revised.selection().excludedServiceIds()).contains(catalogId(4),catalogId(19));
    }

    @Test void appointmentPeriodsAreNotDurationsOrNailWork() {
        var today = java.time.LocalDate.of(2026,12,22);
        assertThat(PlanTiming.parseTime("Đổi sang sáng mai, ưu tiên nhanh nhất", today).period()).isEqualTo("MORNING");
        assertThat(PlanTiming.parseTime("Chiều mai, tối đa 1 giờ", today).period()).isEqualTo("AFTERNOON");
        assertThat(PlanTiming.parseTime("Cắt và mài móng, 90 phút", today).dateMentioned()).isFalse();
        String scheduled = "Gợi ý tắm vệ sinh ngày mai lúc 14h, tối đa 90 phút";
        assertThat(ChatRecommendations.parse(scheduled,null,()->CATALOG).minutes()).isEqualTo(90);
        assertThat(PlanTiming.parseTime(scheduled,today).minute()).isEqualTo(14*60);
        assertThat(PlanTiming.parseTime("Cho bé Mai, sáng ngày mốt", today).date()).isEqualTo(today.plusDays(2));
    }

    @Test void preservesExplicitNeedsWhenOnlyBudgetChanges() {
        var first=ChatRecommendations.parse("Gợi ý tắm vệ sinh, vệ sinh tai và cắt và mài móng", null, () -> CATALOG);
        var next=ChatRecommendations.parse("Tôi có 300 nghìn và khoảng 90 phút.",first,()->CATALOG);
        assertThat(next.needs()).containsExactlyInAnyOrder(catalogId(1),catalogId(9),catalogId(10));
        assertThat(next.budget()).isEqualTo(300000L);
        assertThat(next.minutes()).isEqualTo(90);
    }
}
