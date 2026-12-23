package com.petcare.platform.ai.controller;

import com.petcare.platform.ai.service.RecommendationMonitoring;
import com.petcare.platform.common.dto.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/ai/operations")
@RequiredArgsConstructor
public class RecommendationMonitoringController {
    private final RecommendationMonitoring monitoring;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER','ADMIN')")
    public ApiResponse<RecommendationMonitoring.Overview> overview(@RequestParam(defaultValue = "7") int days) {
        if (days != 7 && days != 30)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Chọn khoảng 7 hoặc 30 ngày.");
        return ApiResponse.ok(monitoring.read(days));
    }
}
