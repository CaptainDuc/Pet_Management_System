package com.petcare.platform.ai.controller;

import com.petcare.platform.ai.dto.Recommendation.*;
import com.petcare.platform.ai.service.RecommendationInteractions;
import com.petcare.platform.ai.service.RecommendationExplanationService;
import com.petcare.platform.common.dto.ApiResponse;
import com.petcare.platform.common.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ai/recommendations/{recommendationId}")
@RequiredArgsConstructor
public class RecommendationInteractionController {
    private static final String CUSTOMER = "hasRole('CUSTOMER') and hasAuthority('booking:create')";
    private final RecommendationInteractions interactions;
    private final RecommendationExplanationService explanations;

    @GetMapping("/explanation")
    @PreAuthorize(CUSTOMER)
    public ApiResponse<RecommendationExplanationService.Explanation> explanation(
            @AuthenticationPrincipal UserPrincipal user, @PathVariable UUID recommendationId) {
        return ApiResponse.ok(explanations.explain(user.getId(), recommendationId));
    }

    @PostMapping("/events")
    @PreAuthorize(CUSTOMER)
    public ApiResponse<EventResponse> events(@AuthenticationPrincipal UserPrincipal user,
            @PathVariable UUID recommendationId, @Valid @RequestBody EventRequest body) {
        return ApiResponse.ok(interactions.record(user.getId(), recommendationId, body));
    }

    @PostMapping("/feedback")
    @PreAuthorize(CUSTOMER)
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", useReturnTypeSchema = true,
            description = "Phản hồi mới đã cập nhật sở thích và có learningSummary.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", useReturnTypeSchema = true,
            description = "Phản hồi đã ghi nhận trước đó, không trả lại learningSummary.")
    public ResponseEntity<ApiResponse<FeedbackResponse>> feedback(@AuthenticationPrincipal UserPrincipal user,
            @PathVariable UUID recommendationId, @Valid @RequestBody FeedbackRequest body) {
        var result = interactions.submit(user.getId(), recommendationId, body);
        return result.duplicate() ? ResponseEntity.ok(ApiResponse.ok(result))
                : ResponseEntity.status(201).body(ApiResponse.created(result));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class,
            MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiResponse<Void>> invalid(HandlerMethod handler) {
        String code = switch (handler.getMethod().getName()) {
            case "feedback" -> "INVALID_FEEDBACK";
            case "explanation" -> "INVALID_RECOMMENDATION";
            default -> "INVALID_EVENT";
        };
        return ResponseEntity.badRequest().body(ApiResponse.error(400, code));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> denied() {
        return ResponseEntity.status(403).body(ApiResponse.error(403, "ACCESS_DENIED"));
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    public ResponseEntity<ApiResponse<Void>> unavailable() {
        return ResponseEntity.status(503).body(ApiResponse.error(503, "EVENT_UNAVAILABLE"));
    }
}
