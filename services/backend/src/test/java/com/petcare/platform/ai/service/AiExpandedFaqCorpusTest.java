package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AiExpandedFaqCorpusTest {
    @Test void fortyFiveNewClinicQuestionsHaveExpectedContentAndSource() throws Exception {
        ObjectMapper json = new ObjectMapper();
        Path corpus = Path.of("..", "..", "docs", "ai-evaluation-cases-expanded-demo.jsonl");
        PetRepository pets = mock(PetRepository.class);
        CareServiceRepository services = mock(CareServiceRepository.class);
        TriageConversationStore store = mock(TriageConversationStore.class);
        AiService rag = mock(AiService.class);
        UUID user = UUID.randomUUID();
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        CareService service = new CareService();
        service.setName("Tắm sấy");
        service.setBasePrice(new BigDecimal("250000"));
        service.setActive(true);
        when(services.findAll()).thenReturn(List.of(service));
        when(rag.askApprovedClinicFaq(anyString())).thenReturn(Map.of(
                "answer", "Hãy mang sổ tiêm để bác sĩ thú y tư vấn lịch phù hợp.",
                "sources", List.of(Map.of("sourceFile", "clinic-vaccination-demo-v1.md"))));
        var chat = new AiChatOrchestrator(rag, pets, services, store, mock(CareHistoryChat.class), true, true);

        int count = 0;
        List<String> failures = new ArrayList<>();
        for (String line : Files.readAllLines(corpus)) {
            JsonNode item = json.readTree(line);
            if (!"faq".equals(item.get("kind").asText())) continue;
            count++;
            var answer = chat.respond(user, item.get("messages").get(0).asText(), null, null);
            int failuresBefore = failures.size();
            String text = String.valueOf(answer.get("answer")).toLowerCase();
            for (JsonNode expected : item.get("answerContains")) {
                if (!text.contains(expected.asText().toLowerCase())) {
                    failures.add(item.get("id").asText() + ": answer missing " + expected.asText());
                }
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> sources = (List<Map<String, Object>>) answer.get("sources");
            for (JsonNode expected : item.get("expectedSources")) {
                if (sources.stream().noneMatch(source -> expected.asText().equals(source.get("sourceFile")))) {
                    failures.add(item.get("id").asText() + ": source missing " + expected.asText());
                }
            }
            if (failures.size() > failuresBefore) {
                failures.add(item.get("id").asText() + ": actual=" + answer);
            }
        }
        assertThat(count).isEqualTo(45);
        assertThat(failures).isEmpty();
    }
}
