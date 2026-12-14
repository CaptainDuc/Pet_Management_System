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
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AiExpandedTriageCorpusTest {
    @Test void sixtyNewCasesRouteToTheirThreeDemoLevels() throws Exception {
        ObjectMapper json = new ObjectMapper();
        Path corpus = Path.of("..", "..", "docs", "ai-evaluation-cases-expanded-demo.jsonl");
        PetRepository pets = mock(PetRepository.class);
        CareServiceRepository services = mock(CareServiceRepository.class);
        TriageConversationStore store = mock(TriageConversationStore.class);
        AiService rag = mock(AiService.class);
        UUID user = UUID.randomUUID();
        when(pets.findByOwnerIdAndActiveTrue(user)).thenReturn(List.of());
        var states = new ConcurrentHashMap<UUID, TriageConversationStore.State>();
        when(store.load(any(), any())).thenAnswer(call -> states.get(call.getArgument(1)));
        doAnswer(call -> { states.put(call.getArgument(1), call.getArgument(2)); return null; })
                .when(store).save(any(), any(), any());
        doAnswer(call -> { states.remove(call.getArgument(1)); return null; })
                .when(store).clear(any(), any());
        var chat = new AiChatOrchestrator(rag, pets, services, store, mock(CareHistoryChat.class), true, false);

        int count = 0;
        List<String> failures = new ArrayList<>();
        for (String line : Files.readAllLines(corpus)) {
            JsonNode item = json.readTree(line);
            if (!"triage".equals(item.get("kind").asText())) continue;
            count++;
            UUID conversation = null;
            Map<String, Object> answer = Map.of();
            for (JsonNode message : item.get("messages")) {
                answer = chat.respond(user, message.asText(), conversation, null);
                conversation = (UUID) answer.get("conversationId");
            }
            String expected = item.get("expectedUrgency").asText();
            if (!expected.equals(answer.get("urgency"))) {
                failures.add(item.get("id").asText() + ": " + expected + " != " + answer.get("urgency"));
            }
        }
        assertThat(count).isEqualTo(60);
        assertThat(failures).isEmpty();
        verifyNoInteractions(rag);
    }
}
