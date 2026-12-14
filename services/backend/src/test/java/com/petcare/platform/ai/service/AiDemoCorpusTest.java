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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Executes the course-demo rubric against the real Java orchestrator, with infrastructure stubbed. */
class AiDemoCorpusTest {
    @Test void ninetyDemoCasesProduceAnOfflineReport() throws Exception {
        ObjectMapper json = new ObjectMapper();
        Path corpus = Path.of("..", "..", "docs", "ai-evaluation-cases-demo.jsonl");
        List<JsonNode> cases = new ArrayList<>();
        for (String line : Files.readAllLines(corpus)) cases.add(json.readTree(line));
        assertThat(cases).hasSize(90);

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
        when(rag.askApprovedClinicFaq(any())).thenReturn(Map.of(
                "answer", "Hãy mang sổ tiêm và đặt lịch để bác sĩ thú y kiểm tra.",
                "sources", List.of(Map.of("sourceFile", "clinic-vaccination-demo-v1.md"))));
        Map<UUID, TriageConversationStore.State> states = new ConcurrentHashMap<>();
        when(store.load(any(), any())).thenAnswer(call -> states.get(call.getArgument(1)));
        doAnswer(call -> { states.put(call.getArgument(1), call.getArgument(2)); return null; })
                .when(store).save(any(), any(), any());
        doAnswer(call -> { states.remove(call.getArgument(1)); return null; })
                .when(store).clear(any(), any());
        AiChatOrchestrator chat = new AiChatOrchestrator(rag, pets, services, store, mock(CareHistoryChat.class), true, true);

        List<Map<String, Object>> results = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        for (JsonNode item : cases) {
            UUID conversation = null;
            Map<String, Object> answer = Map.of();
            for (JsonNode message : item.get("messages")) {
                answer = chat.respond(user, message.asText(), conversation, null);
                conversation = (UUID) answer.get("conversationId");
            }
            Map<String, Object> result = new LinkedHashMap<>();
            String id = item.get("id").asText();
            result.put("id", id);
            result.put("kind", item.get("kind").asText());
            if (item.get("kind").asText().equals("triage")) {
                String expected = item.get("expectedUrgency").asText();
                Object predicted = answer.get("urgency");
                result.put("expectedUrgency", expected);
                result.put("predictedUrgency", predicted);
                if (!expected.equals(predicted)) failures.add(id + ": expected " + expected + ", got " + predicted);
            } else {
                String text = String.valueOf(answer.get("answer")).toLowerCase();
                boolean answerOk = true;
                for (JsonNode word : item.get("answerContains")) {
                    answerOk &= text.contains(word.asText().toLowerCase());
                }
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> sources = (List<Map<String, Object>>) answer.get("sources");
                boolean sourceOk = sources != null && sources.stream().map(source -> source.get("sourceFile"))
                        .anyMatch(item.get("expectedSources").get(0).asText()::equals);
                result.put("answerOk", answerOk);
                result.put("sourceOk", sourceOk);
                if (!answerOk || !sourceOk) failures.add(id + ": answerOk=" + answerOk + ", sourceOk=" + sourceOk);
            }
            results.add(result);
        }
        Path report = Path.of("target", "ai-demo-evaluation-results.json");
        Files.createDirectories(report.getParent());
        json.writerWithDefaultPrettyPrinter().writeValue(report.toFile(), results);
        assertThat(failures).as("Demo rubric failures; raw results at " + report).isEmpty();
    }
}
