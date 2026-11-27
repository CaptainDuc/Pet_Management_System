package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class TriageConversationStoreTest {
    @SuppressWarnings("unchecked")
    @Test void savesAndRestoresPromptCountForOneAccountAndConversation() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        var stored = new ConcurrentHashMap<String, String>();
        doAnswer(call -> { stored.put(call.getArgument(0), call.getArgument(1)); return null; })
                .when(values).set(any(), any(), eq(Duration.ofMinutes(30)));
        when(values.get(any())).thenAnswer(call -> stored.get(call.getArgument(0)));
        var store = new TriageConversationStore(redis, new ObjectMapper());
        UUID user = UUID.randomUUID();
        UUID conversation = UUID.randomUUID();

        store.save(user, conversation, new TriageConversationStore.State("Mèo bị nôn", 2));

        assertThat(store.load(user, conversation)).isEqualTo(new TriageConversationStore.State("Mèo bị nôn", 2));
        assertThat(store.load(UUID.randomUUID(), conversation)).isNull();
    }
}
