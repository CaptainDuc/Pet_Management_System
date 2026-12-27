package com.petcare.payment.controller;

import com.petcare.payment.service.OrderService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

@RestController
@RequestMapping("/internal/bookings")
public class InternalPaymentController {
    private final OrderService orders;
    private final String internalKey;

    public InternalPaymentController(OrderService orders, @Value("${app.internal.api-key}") String internalKey) {
        this.orders = orders;
        this.internalKey = internalKey;
    }

    public record CashCheck(OrderService.CashEligibility status) {}

    @PostMapping("/{id}/check-cash")
    public CashCheck checkCash(@PathVariable UUID id, @RequestParam(required = false) UUID invoiceId,
            @RequestHeader(value = "X-Internal-Key", required = false) String key) {
        if (internalKey.isBlank() || key == null || !MessageDigest.isEqual(
                internalKey.getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return new CashCheck(orders.checkCash(id, invoiceId));
    }
}
