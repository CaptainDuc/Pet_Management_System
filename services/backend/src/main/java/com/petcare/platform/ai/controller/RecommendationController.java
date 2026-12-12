package com.petcare.platform.ai.controller;

import com.petcare.platform.ai.dto.Recommendation.*;
import com.petcare.platform.ai.service.RecommendationService;
import com.petcare.platform.common.dto.ApiResponse;
import com.petcare.platform.common.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/v1/ai/recommendations")
@RequiredArgsConstructor
@PreAuthorize("hasRole('CUSTOMER') and hasAuthority('booking:create')")
public class RecommendationController {
    private final RecommendationService recommendations;

    @GetMapping("/options")
    public ApiResponse<List<Item>> options() { return ApiResponse.ok(recommendations.needs()); }

    @PostMapping
    public ApiResponse<Response> recommend(@AuthenticationPrincipal UserPrincipal user,
                                           @Valid @RequestBody Request request) {
        return ApiResponse.ok(recommendations.recommend(user.getId(), request));
    }
}
