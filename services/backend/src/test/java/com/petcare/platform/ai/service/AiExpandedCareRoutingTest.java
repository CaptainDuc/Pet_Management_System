package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.*;

class AiExpandedCareRoutingTest {
    @Test void fortyFiveNewCareQuestionsReachOnlyTheCuratedCareRoute() throws Exception {
        ObjectMapper json = new ObjectMapper();
        Path corpus = Path.of("..", "..", "docs", "ai-evaluation-cases-expanded-demo.jsonl");
        PetRepository pets = mock(PetRepository.class);
        CareServiceRepository services = mock(CareServiceRepository.class);
        TriageConversationStore store = mock(TriageConversationStore.class);
        AiService rag = mock(AiService.class);
        UUID user = UUID.randomUUID();
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        when(services.findAll()).thenReturn(List.of());
        when(rag.askPublicCare(anyString(), nullable(String.class))).thenReturn(Map.of(
                "answer", "Thông tin chăm sóc chung.",
                "sources", List.of(Map.of("sourceFile", "https://example.org/source"))));
        var chat = new AiChatOrchestrator(rag, pets, services, store, mock(CareHistoryChat.class), true, true);

        int count = 0;
        List<String> failures = new ArrayList<>();
        for (String line : Files.readAllLines(corpus)) {
            JsonNode item = json.readTree(line);
            if (!"care".equals(item.get("kind").asText())) continue;
            count++;
            var result = chat.respond(user, item.get("messages").get(0).asText(), null, null);
            if (!result.get("sources").toString().contains("https://example.org/source")) {
                failures.add(item.get("id").asText() + ": no care source; result=" + result);
            }
            if (item.has("expectedUrgency")
                    && !item.get("expectedUrgency").asText().equals(result.get("urgency"))) {
                failures.add(item.get("id").asText() + ": wrong urgency " + result.get("urgency"));
            }
        }
        assertThat(count).isEqualTo(45);
        assertThat(failures).isEmpty();
    }
}
