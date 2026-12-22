package com.petcare.platform.ai.controller;

import com.petcare.platform.ai.dto.Recommendation.StudyResponse;
import com.petcare.platform.ai.service.RecommendationStudy;
import com.petcare.platform.ai.service.RecommendationStudy.Status;
import com.petcare.platform.common.dto.ApiResponse;
import com.petcare.platform.common.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/ai/recommendations/study")
@RequiredArgsConstructor
public class RecommendationStudyController {
    private static final String CUSTOMER = "hasRole('CUSTOMER') and hasAuthority('booking:create')";
    private final RecommendationStudy study;

    @GetMapping
    @PreAuthorize(CUSTOMER)
    public ApiResponse<Status> status(@AuthenticationPrincipal UserPrincipal user) {
        return ApiResponse.ok(study.status(user.getId()));
    }

    @PostMapping
    @PreAuthorize(CUSTOMER)
    public ApiResponse<Status> submit(@AuthenticationPrincipal UserPrincipal user, @RequestBody @Valid StudyResponse body) {
        return ApiResponse.ok(study.submit(user.getId(), body));
    }

    @DeleteMapping
    @PreAuthorize(CUSTOMER)
    public ApiResponse<Status> withdraw(@AuthenticationPrincipal UserPrincipal user) {
        return ApiResponse.ok(study.withdraw(user.getId()));
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ApiResponse<List<RecommendationStudy.Metrics>> summary() {
        return ApiResponse.ok(study.summary());
    }
}
