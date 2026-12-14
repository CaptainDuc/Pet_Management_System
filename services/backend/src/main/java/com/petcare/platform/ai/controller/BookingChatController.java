package com.petcare.platform.ai.controller;

import com.petcare.platform.ai.dto.BookingChat.*;
import com.petcare.platform.ai.service.BookingChatService;
import com.petcare.platform.common.dto.ApiResponse;
import com.petcare.platform.common.security.UserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ai/booking-chat")
@RequiredArgsConstructor
@PreAuthorize("hasRole('CUSTOMER') and hasAuthority('booking:create')")
public class BookingChatController {
    private final BookingChatService chat;
    @PostMapping
    public ApiResponse<Response> turn(@AuthenticationPrincipal UserPrincipal user,@Valid @RequestBody Request request) {
        try { return ApiResponse.ok(chat.turn(user.getId(),request)); }
        catch(BookingChatService.DraftUnavailable ex) { return ApiResponse.ok(chat.recover(user.getId(),request)); }
    }
    @GetMapping("/{id}")
    public ApiResponse<Response> get(@AuthenticationPrincipal UserPrincipal user,@PathVariable UUID id) {
        return ApiResponse.ok(chat.get(user.getId(),id));
    }
}
