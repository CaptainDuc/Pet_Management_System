package com.petcare.platform.ai.controller;

import com.petcare.platform.common.dto.ApiResponse;
import com.petcare.platform.ai.service.AiChatOrchestrator;
import com.petcare.platform.common.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ai")
@RequiredArgsConstructor
public class AiController {

    private final AiChatOrchestrator aiChat;
    public record ChatRequest(@NotBlank @Size(max = 2000) String question, UUID conversationId, UUID petId) {}

    @PostMapping("/tips")
    public ApiResponse<Map<String, Object>> getTip(
            @AuthenticationPrincipal UserPrincipal principal,
            @Valid @RequestBody ChatRequest request) {
        UUID userId = principal != null ? principal.getId() : null;
        return ApiResponse.ok(aiChat.respond(userId, request.question(), request.conversationId(), request.petId()));
    }
}
