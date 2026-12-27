package com.petcare.platform.common.internal;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class InternalApiKeyTest {
    @Test
    void requiresAnExactNonBlankKeyAndRejectsBlankConfiguration() {
        var key = new InternalApiKey("sample-key");
        key.require("sample-key");
        for (String candidate : new String[]{null, "", "  ", "sample-key ", "SAMPLE-KEY"}) {
            rejected(key, candidate);
        }
        rejected(new InternalApiKey(""), "");
        rejected(new InternalApiKey("  "), "  ");
        rejected(new InternalApiKey(""), "sample-key");
    }

    private void rejected(InternalApiKey key, String candidate) {
        assertThatExceptionOfType(ResponseStatusException.class).isThrownBy(() -> key.require(candidate))
                .satisfies(error -> assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }
}
