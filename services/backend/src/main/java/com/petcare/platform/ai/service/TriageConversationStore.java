package com.petcare.platform.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

@Component
public class TriageConversationStore {
    private static final Duration TTL = Duration.ofMinutes(30);
    private final StringRedisTemplate redis;
    private final ObjectMapper mapper;

    public record State(String text, int prompts) {}

    public TriageConversationStore(StringRedisTemplate redis, ObjectMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    public State load(UUID userId, UUID conversationId) {
        String value = redis.opsForValue().get(key(userId, conversationId));
        if (value == null) return null;
        try {
            return mapper.readValue(value, State.class);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Invalid triage state", error);
        }
    }

    public void save(UUID userId, UUID conversationId, State state) {
        try {
            redis.opsForValue().set(key(userId, conversationId), mapper.writeValueAsString(state), TTL);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot store triage state", error);
        }
    }

    public void clear(UUID userId, UUID conversationId) {
        redis.delete(key(userId, conversationId));
    }

    private String key(UUID userId, UUID conversationId) {
        return "ai:triage:" + userId + ":" + conversationId;
    }
}
