package com.petcare.platform.ai.service;

import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.time.LocalTime;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AiServiceTriageTest {
    private final PetRepository pets = mock(PetRepository.class);
    private final CareServiceRepository services = mock(CareServiceRepository.class);
    private final TriageConversationStore store = mock(TriageConversationStore.class);
    private final AiService existingAi = mock(AiService.class);
    private final AiChatOrchestrator ai = new AiChatOrchestrator(existingAi, pets, services, store, false, false);
    private final UUID user = UUID.randomUUID();
    private final UUID conversation = UUID.randomUUID();

    @Test void emergencyOverridesBookingIntentWithoutCreatingBookingForm() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var result = ai.respond(user, "Mèo khó thở, muốn đặt lịch khám", conversation, null);
        assertThat(result.get("urgency")).isEqualTo("emergency");
        assertThat(result).doesNotContainKey("bookingForm");
        assertThat(result.get("answer").toString()).contains("0898 520 760");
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
        var result = ai.respond(user, "PetCare có khám tại nhà vào chủ nhật không?", conversation, null);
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

    @Test void approvedVaccinationFaqUsesClinicRagSource() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        when(existingAi.askApprovedClinicFaq("Lịch tiêm phòng cho chó con?"))
                .thenReturn(java.util.Map.of("answer", "Lịch tham khảo do bác sĩ duyệt.",
                        "sources", List.of(java.util.Map.of("sourceFile", "clinic-vaccination-v1.md"))));
        var readyAi = new AiChatOrchestrator(existingAi, pets, services, store, false, true);
        var result = readyAi.respond(user, "Lịch tiêm phòng cho chó con?", conversation, null);
        assertThat(result.get("answer")).isEqualTo("Lịch tham khảo do bác sĩ duyệt.");
        assertThat(result.get("sources").toString()).contains("clinic-vaccination-v1.md");
    }

    @Test void unavailableClinicRagFallsBackWithoutInventingASource() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        when(existingAi.askApprovedClinicFaq("Lịch tiêm phòng cho chó con?"))
                .thenReturn(java.util.Map.of("status", "error", "answer", "RAG unavailable"));
        var readyAi = new AiChatOrchestrator(existingAi, pets, services, store, false, true);
        var result = readyAi.respond(user, "Lịch tiêm phòng cho chó con?", conversation, null);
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
        var result = ai.respond(user, "Tôi muốn đặt lịch khám", null, null);
        assertThat(result.get("answer").toString()).contains("thêm hồ sơ thú cưng");
        verifyNoInteractions(existingAi);
    }

    @Test void generalPetEducationWithoutApprovalDoesNotUseLegacyRag() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var result = ai.respond(user, "Chó nên ăn gì?", null, null);
        assertThat(result.get("answer").toString()).contains("Chưa có tài liệu phù hợp đã được duyệt");
        verifyNoInteractions(existingAi);
    }

    @Test void clinicalFlagDoesNotExposeUnapprovedLegacyClinicalRag() {
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var readyAi = new AiChatOrchestrator(existingAi, pets, services, store, true, true);
        var result = readyAi.respond(user, "Mèo 2 tuổi nôn 2 ngày", null, null);
        assertThat(result.get("urgency")).isEqualTo("same_day");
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

    @Test void emergencyAfterClosingRoutesToAvailableClinicWithoutWaiting() {
        String answer = AiChatOrchestrator.emergencyAnswer(LocalTime.of(22, 0));
        assertThat(answer).contains("đã đóng cửa", "cơ sở thú y đang tiếp nhận", "Không chờ");
    }

    @Test void sameDayAfterClosingExplainsNextMorningIsFallback() {
        String answer = AiChatOrchestrator.sameDayAnswer(LocalTime.of(21, 0));
        assertThat(answer).contains("ngoài giờ", "sáng mai", "ngay");
    }

    @Test void sameDayBeforeOpeningPointsToThisMorning() {
        String answer = AiChatOrchestrator.sameDayAnswer(LocalTime.of(7, 0));
        assertThat(answer).contains("sáng nay");
    }
}
