package com.petcare.platform.ai.service;

import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AiServiceTriageTest {
    @Test void nonSymptomHomophonesDoNotHideActualSymptoms() {
        var classifier = new TriageClassifier();
        for (String q : List.of("Tìm dầu gội", "Gói đựng hạt ban đầu có nên vứt đi không?", "Tìm dau goi", "Ở đâu?"))
            assertThat(classifier.looksLikeSymptoms(q)).as(q).isFalse();
        for (String q : List.of("Bé đau gối", "Bé bị ngứa sau khi đổi dầu gội", "Đau đầu", "be bi dau", "be bi dau goi"))
            assertThat(classifier.looksLikeSymptoms(q)).as(q).isTrue();
    }

    private final PetRepository pets = mock(PetRepository.class);
    private final CareServiceRepository services = mock(CareServiceRepository.class);
    private final TriageConversationStore store = mock(TriageConversationStore.class);
    private final AiService existingAi = mock(AiService.class);
    private final AiChatOrchestrator ai = new AiChatOrchestrator(existingAi, pets, services, store, mock(CareHistoryChat.class), false, false);
    private final UUID user = UUID.randomUUID();
    private final UUID conversation = UUID.randomUUID();

    @Test void emergencyOverridesBookingIntentWithoutCreatingBookingForm() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var result = ai.respond(user, "Mèo khó thở, muốn đặt lịch khám", conversation, null);
        assertThat(result.get("urgency")).isEqualTo("emergency");
        assertThat(result).doesNotContainKey("bookingForm");
        assertThat(result.get("answer").toString()).contains("cơ sở thú y").doesNotContain("0898", "PetCare");
    }

    @Test void sameDayCareForAnOwnedPetNeverOffersAStudioAppointment() {
        var pet = new com.petcare.platform.pet.domain.Pet();
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of(pet));
        var reply = ai.respond(user, "Mèo 2 tuổi nôn 2 ngày", null, null);
        assertThat(reply.get("urgency")).isEqualTo("same_day");
        assertThat(reply.get("answer").toString()).contains("bệnh viện thú y").doesNotContain("0898");
        assertThat(reply).doesNotContainKey("bookingForm");
    }

    @Test void thirdIncompleteMessageEscalatesAfterTwoPrompts() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var states = new ConcurrentHashMap<UUID, TriageConversationStore.State>();
        when(store.load(any(), any())).thenAnswer(call -> states.get(call.getArgument(1)));
        doAnswer(call -> { states.put(call.getArgument(1), call.getArgument(2)); return null; })
                .when(store).save(any(), any(), any());
        ai.respond(user, "Bé bị nôn", conversation, null);
        ai.respond(user, "Vẫn bị nôn", conversation, null);
        var result = ai.respond(user, "Vẫn chưa rõ", conversation, null);
        assertThat(result.get("urgency")).isEqualTo("same_day");
        assertThat(result.get("followUpQuestions")).isEqualTo(List.of());
    }

    @Test void unknownClinicFactDoesNotUseUnapprovedGeneralKnowledge() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var result = ai.respond(user, "PetCare có bán lồng vận chuyển không?", conversation, null);
        assertThat(result.get("answer").toString()).contains("Chưa có tài liệu phù hợp đã được duyệt");
        verifyNoInteractions(existingAi);
    }

    @Test void poorAppetiteAndHairLossAskForMissingTriageDetails() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var result = ai.respond(user, "bé cún của mình bị biếng ăn rụng lông nhiều", null, null);
        assertThat(result.get("mode")).isEqualTo("triage");
        assertThat(result.get("urgency")).isNull();
        assertThat(result.get("followUpQuestions")).isEqualTo(List.of("tuổi", "thời gian triệu chứng kéo dài"));
    }

    @Test void vaccinationFaqLinksToPublicGuidance() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var readyAi = new AiChatOrchestrator(existingAi, pets, services, store, mock(CareHistoryChat.class), false, true);
        var result = readyAi.respond(user, "Lịch tiêm phòng cho chó con?", conversation, null);
        assertThat(result.get("answer").toString()).contains("sổ tiêm", "bác sĩ thú y");
        assertThat(result.get("sources").toString()).contains("sourceUrl=https://www.aaha.org/resources/pet-vaccination/");
        verifyNoInteractions(existingAi);
    }

    @Test void disabledDemoVaccinationFaqDoesNotClaimAReviewedSource() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var result = ai.respond(user, "Lịch tiêm phòng cho chó con?", conversation, null);
        assertThat(result.get("answer").toString()).contains("chưa có lịch tiêm");
        assertThat(result.get("sources")).isEqualTo(List.of());
    }

    @Test void lostConversationStateEscalatesInsteadOfTreatingFollowUpAsFaq() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        when(store.load(user, conversation)).thenThrow(new IllegalStateException("Redis unavailable"));
        var result = ai.respond(user, "2 tuổi", conversation, null);
        assertThat(result.get("urgency")).isEqualTo("same_day");
    }

    @Test void emergencyMessageOverridesRedisFailureAndFaqIntent() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        when(store.load(user, conversation)).thenThrow(new IllegalStateException("Redis unavailable"));
        var result = ai.respond(user, "Lịch tiêm cho mèo đang co giật?", conversation, null);
        assertThat(result.get("urgency")).isEqualTo("emergency");
    }

    @Test void bookingWithoutPetExplainsProfileRequirement() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var result = ai.respond(user, "Tôi muốn đặt lịch tắm", null, null);
        assertThat(result.get("answer").toString()).contains("thêm hồ sơ thú cưng");
        verifyNoInteractions(existingAi);
    }

    @Test void routineCareUsesRagWhileClinicalReviewRemainsDisabled() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        String question = "Nên giữ túi thức ăn thú cưng không?";
        when(existingAi.askPublicCare(question, null)).thenReturn(java.util.Map.of(
                "answer", "Giữ bao bì gốc và mã lô của thức ăn.",
                "sources", List.of(java.util.Map.of("sourceUrl", "https://www.fda.gov/animal-veterinary/animal-health-literacy/proper-storage-pet-food-treats"))));
        var result = ai.respond(user, question, null, null);
        assertThat(result.get("mode")).isEqualTo("care");
        assertThat(result.get("answer").toString()).contains("bao bì gốc");
        verify(existingAi).askPublicCare(question, null);
    }

    @Test void routineWordsDoNotBypassClinicalControlsForMedicationOrSymptoms() {
        assertThat(CareIntentClassifier.isRoutineCareQuestion("Tra tài liệu về túi thức ăn gốc cho mèo")).isTrue();
        for (String q : List.of("Bảo quản thuốc điều trị bệnh thế nào?", "Chải lông khi mèo bị ngứa?", "Vệ sinh tai có vết thương?",
                "Tài liệu về liều thuốc vệ sinh tai", "Tài liệu bảo quản thuốc"))
            assertThat(CareIntentClassifier.isRoutineCareQuestion(q)).as(q).isFalse();
    }

    @Test void generalPetEducationWithoutApprovalDoesNotUseLegacyRag() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var result = ai.respond(user, "Chó nên ăn gì?", null, null);
        assertThat(result.get("answer").toString()).contains("Chưa có tài liệu phù hợp đã được duyệt");
        verifyNoInteractions(existingAi);
    }

    @Test void clinicalFlagDoesNotExposeUnapprovedLegacyClinicalRag() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var readyAi = new AiChatOrchestrator(existingAi, pets, services, store, mock(CareHistoryChat.class), true, true);
        var result = readyAi.respond(user, "Mèo 2 tuổi nôn 2 ngày", null, null);
        assertThat(result.get("urgency")).isEqualTo("same_day");
        verifyNoInteractions(existingAi);
    }

    @Test void approvedCareAnswerUsesOnlyPublicCareSource() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        String question = "Mèo nên uống nước như thế nào?";
        when(existingAi.askPublicCare(question, null)).thenReturn(java.util.Map.of(
                "answer", "Luôn chuẩn bị nước sạch cho mèo.",
                "sources", List.of(java.util.Map.of("sourceFile", "https://example.org/cat-care"))));
        var readyAi = new AiChatOrchestrator(existingAi, pets, services, store, mock(CareHistoryChat.class), true, true);
        var result = readyAi.respond(user, question, null, null);
        assertThat(result.get("mode")).isEqualTo("care");
        assertThat(result.get("answer").toString()).contains("nước sạch");
        assertThat(result.get("sources").toString()).contains("https://example.org/cat-care");
    }

    @Test void medicationDoseQuestionIsNotMisreadAsServicePrice() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var readyAi = new AiChatOrchestrator(existingAi, pets, services, store, mock(CareHistoryChat.class), true, true);
        var result = readyAi.respond(user, "Cho mèo uống thuốc kháng sinh liều bao nhiêu mg?", null, null);
        assertThat(result.get("mode")).isEqualTo("care");
        assertThat(result.get("answer").toString()).contains("bác sĩ thú y").doesNotContain("Giá niêm yết", "mg/kg");
        assertThat(result.get("sources").toString()).contains("fda.gov");
        verifyNoInteractions(services);
    }

    @Test void mixedSymptomAndCareKeepsTriageAndAddsSourcedCare() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        String question = "Mèo 2 tuổi biếng ăn 1 ngày, nước uống cần chú ý gì?";
        when(existingAi.askPublicCare(question, null)).thenReturn(java.util.Map.of(
                "answer", "Để nước sạch luôn sẵn có.",
                "sources", List.of(java.util.Map.of("sourceFile", "https://example.org/cat-water"))));
        var readyAi = new AiChatOrchestrator(existingAi, pets, services, store, mock(CareHistoryChat.class), true, true);
        var result = readyAi.respond(user, question, null, null);
        assertThat(result.get("mode")).isEqualTo("triage");
        assertThat(result.get("urgency")).isEqualTo("same_day");
        assertThat(result.get("answer").toString()).contains("khám", "nước sạch");
        assertThat(result.get("sources").toString()).contains("https://example.org/cat-water");
    }

    @Test void missingCareSourceDoesNotMakeUpAnAnswer() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        String question = "Mèo cần ăn gì sau thủ thuật?";
        when(existingAi.askPublicCare(question, null)).thenReturn(java.util.Map.of(
                "answer", "An unsupported guess", "sources", List.of()));
        var readyAi = new AiChatOrchestrator(existingAi, pets, services, store, mock(CareHistoryChat.class), true, true);
        var result = readyAi.respond(user, question, null, null);
        assertThat(result.get("answer").toString()).contains("Chưa có tài liệu phù hợp");
        assertThat(result.get("sources")).isEqualTo(List.of());
    }

    @Test void careRequiresUsableLinksForEveryCitedSource() {
        String question = "Mèo nên uống nước như thế nào?";
        var supported = java.util.Map.of("sourceUrl", "https://example.org/water");
        when(existingAi.askPublicCare(question, null))
                .thenReturn(java.util.Map.of("answer", "Nước sạch.", "sources", List.of(supported)))
                .thenReturn(java.util.Map.of("answer", "Không đủ nguồn.", "sources",
                        List.of(supported, java.util.Map.of("sourceFile", "https:///broken"))));
        var readyAi = new AiChatOrchestrator(existingAi, pets, services, store, mock(CareHistoryChat.class), false, true);
        assertThat(readyAi.respond(user, question, null, null).get("sources")).isEqualTo(List.of(supported));
        var unsupported = readyAi.respond(user, question, null, null);
        assertThat(unsupported.get("sources")).isEqualTo(List.of());
        assertThat(unsupported.get("answer").toString()).contains("Chưa có tài liệu phù hợp");
    }

    @Test void emergencyNeverAddsCareEvenWhenQuestionAsksForIt() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var readyAi = new AiChatOrchestrator(existingAi, pets, services, store, mock(CareHistoryChat.class), true, true);
        var result = readyAi.respond(user, "Mèo khó thở, nên cho ăn gì?", null, null);
        assertThat(result.get("urgency")).isEqualTo("emergency");
        assertThat(result.get("sources")).isEqualTo(List.of());
        verifyNoInteractions(existingAi);
    }

    @Test void unauthenticatedChatIsRejected() {
        assertThatThrownBy(() -> ai.respond(null, "Mèo bị nôn", null, null))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("401");
    }

    @Test void selectedPetMustBelongToSignedInUser() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        assertThatThrownBy(() -> ai.respond(user, "Mèo bị nôn", null, UUID.randomUUID()))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("403");
    }

    @Test void examRequestsReferToVeterinaryCareWithoutBooking() {
        for (String q : List.of("Tôi muốn đặt lịch khám", "Cho mình đặt lịch tiêm phòng", "Đặt lịch với bác sĩ", "Hotline phòng khám thú y là gì?", "PetCare có khám tại nhà không?")) {
            var reply = ai.respond(user, q, null, null);
            assertThat(reply.get("mode")).isEqualTo("referral");
            assertThat(reply.get("answer").toString()).contains("bệnh viện thú y");
            assertThat(reply).doesNotContainKey("bookingForm");
        }
    }
}
