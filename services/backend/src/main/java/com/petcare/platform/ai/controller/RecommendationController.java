package com.petcare.platform.ai.controller;

import com.petcare.platform.ai.dto.Recommendation.*;
import com.petcare.platform.ai.service.RecommendationService;
import com.petcare.platform.ai.service.RecommendationWorkflow;
import com.petcare.platform.ai.service.ProductRecommendationService;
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
    private final RecommendationWorkflow workflow;

    private final ProductRecommendationService products;

    @PostMapping("/products")
    @PreAuthorize("hasRole('CUSTOMER')")
    public ApiResponse<ProductRecommendationService.Result> products(@AuthenticationPrincipal UserPrincipal user,
            @Valid @RequestBody ProductRecommendationService.Request request) {
        return ApiResponse.ok(products.recommend(user.getId(),request));
    }

    @GetMapping("/options")
    public ApiResponse<List<Item>> options() { return ApiResponse.ok(recommendations.needs()); }

    @PostMapping
    public ApiResponse<Response> recommend(@AuthenticationPrincipal UserPrincipal user,
                                           @Valid @RequestBody Request request) {
        return ApiResponse.ok(workflow.recommend(user.getId(), request));
    }
}
