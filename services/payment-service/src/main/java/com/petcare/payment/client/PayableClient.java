package com.petcare.payment.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

/**
 * Fetches the authoritative payable amount from the core service. The browser
 * cannot influence the amount for booking/invoice payments.
 */
@Component
public class PayableClient {

    private final RestClient client;

    public PayableClient(
            @Value("${app.core.base-url:http://localhost:8080}") String baseUrl,
            @Value("${app.internal.api-key:petcare_internal_dev_key}") String internalApiKey) {
        this.client = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("X-Internal-Key", internalApiKey)
                .build();
    }

    public String requireAccess(UUID booking, UUID invoice, String authorization) {
        return accessData(booking, invoice, authorization).path("status").asText();
    }

    public com.fasterxml.jackson.databind.JsonNode accessData(UUID booking, UUID invoice, String authorization) {
        if (invoice == null && booking == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Booking or invoice required");
        }
        return access(invoice == null ? "/api/v1/bookings/{id}" : "/api/v1/invoices/{id}",
                invoice == null ? booking : invoice, authorization);
    }

    public com.fasterxml.jackson.databind.JsonNode productAccess(UUID id, String authorization) {
        return access("/api/v1/shop/orders/{id}", id, authorization);
    }

    private com.fasterxml.jackson.databind.JsonNode access(String path, UUID id, String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Login required");
        }
        try {
            var response = client.get().uri(path, id)
                    .header("Authorization", authorization).retrieve().body(com.fasterxml.jackson.databind.JsonNode.class);
            if (response == null || !response.path("success").asBoolean()) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Core unavailable");
            }
            return response.path("data");
        } catch (RestClientResponseException ex) {
            throw new ResponseStatusException(ex.getStatusCode().is4xxClientError()
                    ? ex.getStatusCode() : HttpStatus.SERVICE_UNAVAILABLE, "Payment access unavailable");
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Core unavailable");
        }
    }

    public PayableInfo productOrder(UUID id) {
        return fetch("/api/v1/internal/orders/{id}/payable", id);
    }

    public PayableInfo booking(UUID bookingId) {
        return fetch("/api/v1/internal/bookings/{id}/payable", bookingId);
    }

    public PayableInfo invoice(UUID invoiceId) {
        return fetch("/api/v1/internal/invoices/{id}/payable", invoiceId);
    }

    private PayableInfo fetch(String path, UUID id) {
        try {
            PayableInfo info = client.get().uri(path, id).retrieve().body(PayableInfo.class);
            if (info == null) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                        "Core service returned an empty payable response");
            }
            return info;
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 409) throw new ResponseStatusException(HttpStatus.CONFLICT, "Payment unavailable");
            if (ex.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payable not found");
            }
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Core payable lookup failed");
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Core service is unavailable");
        }
    }
}
