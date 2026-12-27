package com.petcare.platform.ai.controller;

import com.petcare.platform.ai.dto.Recommendation.PreferenceUpdate;
import com.petcare.platform.ai.service.PetPreferences;
import com.petcare.platform.ai.service.PetPreferences.Profile;
import com.petcare.platform.common.dto.ApiResponse;
import com.petcare.platform.common.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/ai/recommendations/preferences/{petId}")
@PreAuthorize("hasRole('CUSTOMER') and hasAuthority('booking:create')")
public class PetPreferencesController {
    private final PetPreferences preferences;

    @GetMapping
    public ApiResponse<Profile> read(@AuthenticationPrincipal UserPrincipal user, @PathVariable UUID petId,
                                     @RequestParam(required = false) Long before) {
        return ApiResponse.ok(preferences.read(user.getId(), petId, before));
    }

    @PostMapping
    public ApiResponse<Profile> update(@AuthenticationPrincipal UserPrincipal user, @PathVariable UUID petId,
                                       @Valid @RequestBody PreferenceUpdate body) {
        return ApiResponse.ok(preferences.update(user.getId(), petId, body));
    }
}
