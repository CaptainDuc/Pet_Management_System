package com.petcare.platform.common.internal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
final class InternalApiKey {
    private final byte[] expected;

    InternalApiKey(@Value("${app.internal.api-key:}") String configured) {
        expected = configured.isBlank() ? null : configured.getBytes(StandardCharsets.UTF_8);
    }

    void require(String provided) {
        if (expected == null || provided == null || provided.isBlank()
                || !MessageDigest.isEqual(expected, provided.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid internal API key");
        }
    }
}
