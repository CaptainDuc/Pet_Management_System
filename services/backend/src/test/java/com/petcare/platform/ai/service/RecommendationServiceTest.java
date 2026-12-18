package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.platform.ai.dto.Recommendation.*;
import com.petcare.platform.common.exception.BusinessException;
import com.petcare.platform.common.exception.ResourceNotFoundException;
import com.petcare.platform.pet.domain.Pet;
import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.pet.service.PetService;
import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RecommendationServiceTest {
    private final PetRepository pets = mock(PetRepository.class);
    private final CareServiceRepository catalog = mock(CareServiceRepository.class);
    private final PetService history = mock(PetService.class);
    private final RecommendationClient engine = mock(RecommendationClient.class);
    private final RecommendationService service = new RecommendationService(pets, catalog, history, engine);
    private final UUID user = UUID.randomUUID();
    private final Pet pet = new Pet();
    private final CareService bath = item("Tắm", 150000, 45);
    private final CareService nails = item("Móng", 50000, 15);
    private final Request request;

    RecommendationServiceTest() {
        pet.setId(UUID.randomUUID()); pet.setOwnerId(user); pet.setName("Private pet name");
        when(pets.findByIdAndActiveTrue(pet.getId())).thenReturn(Optional.of(pet));
        when(catalog.findAll()).thenReturn(List.of(bath, nails));
        when(history.careHistory(user, pet.getId())).thenReturn(List.of());
        request = new Request(pet.getId(), List.of(bath.getId(), nails.getId()), BigDecimal.valueOf(200000), 60);
        when(engine.recommend(any())).thenReturn(response(BigDecimal.valueOf(200000), List.of(bath.getId(), nails.getId())));
    }

    private CareService item(String name, int price, int minutes) {
        var s = new CareService(); s.setId(UUID.randomUUID()); s.setName(name);
        s.setBasePrice(BigDecimal.valueOf(price)); s.setDurationMinutes(minutes); return s;
    }
    private EngineResponse response(BigDecimal price, List<UUID> ids) {
        var option = new EngineOption(ids, List.of(new Item(UUID.randomUUID(), "Untrusted item", BigDecimal.ONE, 1)),
                price, 60, BigDecimal.ZERO, BigDecimal.valueOf(90), new Scores(40, 35, 15, 0),
                List.of("Đáp ứng đủ nhu cầu."), List.of(), null, null);
        return new EngineResponse("knowledge-based-v1", BigDecimal.valueOf(200000), 60, 1, List.of(option), "Gợi ý", null);
    }

    @Test void callsRemoteEngineWithOnlyCatalogueFeaturesAndKeepsCanonicalPricesAndNames() throws Exception {
        var result = service.recommend(user, request);
        var payload = ArgumentCaptor.forClass(EngineRequest.class);
        verify(engine).recommend(payload.capture());
        assertThat(payload.getValue().serviceIds()).containsExactlyInAnyOrder(bath.getId(), nails.getId());
        String json = new ObjectMapper().writeValueAsString(payload.getValue());
        assertThat(json).doesNotContain(pet.getName(), pet.getId().toString(), user.toString());
        assertThat(result.petId()).isEqualTo(pet.getId());
        assertThat(result.recommendations().getFirst().items()).extracting(Item::name).containsExactly("Tắm", "Móng");
        assertThat(result.recommendations().getFirst().totalPrice()).isEqualByComparingTo("200000");
    }

    @Test void excludesInactiveAndClinicalServicesAndSendsCompletedHistory() {
        var inactive = item("Dịch vụ cũ", 1, 15); inactive.setActive(false);
        var clinical = item("Khám tổng quát", 1, 15);
        var vet = item("Dịch vụ có bác sĩ", 1, 15); vet.setRequiresVeterinarian(true);
        when(catalog.findAll()).thenReturn(List.of(bath, nails, inactive, clinical, vet));
        when(history.careHistory(user, pet.getId())).thenReturn(List.of(new PetService.CareVisit(
                UUID.randomUUID(), UUID.randomUUID(), bath.getId(), bath.getName(), null, null, null)));
        service.recommend(user, request);
        var payload = ArgumentCaptor.forClass(EngineRequest.class);
        verify(engine).recommend(payload.capture());
        assertThat(payload.getValue().catalog()).extracting(CatalogItem::id).containsExactlyInAnyOrder(bath.getId(), nails.getId());
        assertThat(payload.getValue().historyServiceIds()).containsExactly(bath.getId());
    }

    @Test void invalidOwnershipDuplicateAndUnavailableNeedsNeverReachEngine() {
        pet.setOwnerId(UUID.randomUUID());
        assertThatThrownBy(() -> service.recommend(user, request)).isInstanceOf(ResourceNotFoundException.class);
        pet.setOwnerId(user);
        assertThatThrownBy(() -> service.recommend(user, new Request(pet.getId(), List.of(bath.getId(), bath.getId()), null, null)))
                .isInstanceOf(BusinessException.class);
        bath.setActive(false);
        assertThatThrownBy(() -> service.recommend(user, request)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(engine, history);
    }

    @Test void rejectsWrongPricesMissingNeedsUnknownServicesAndDuplicateSelections() {
        for (var invalid : List.of(response(BigDecimal.ONE, request.serviceIds()),
                response(BigDecimal.valueOf(200000), List.of(bath.getId())),
                response(BigDecimal.valueOf(200000), List.of(UUID.randomUUID())),
                response(BigDecimal.valueOf(200000), List.of(bath.getId(), bath.getId())))) {
            when(engine.recommend(any())).thenReturn(invalid);
            assertThatThrownBy(() -> service.recommend(user, request)).isInstanceOfSatisfying(ResponseStatusException.class,
                    ex -> assertThat(ex.getStatusCode().value()).isEqualTo(503));
        }
    }

    @Test void serviceFailureDoesNotRunAnyLocalRankingOrReturnFakeSuggestions() {
        when(engine.recommend(any())).thenThrow(RecommendationClient.unavailable());
        assertThatThrownBy(() -> service.recommend(user, request)).isInstanceOfSatisfying(ResponseStatusException.class,
                ex -> assertThat(ex.getStatusCode().value()).isEqualTo(503));
    }
}
