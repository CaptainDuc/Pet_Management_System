package com.petcare.platform.integration;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpStatus.*;

class LogoutTest extends IntegrationTestBase {
    private JsonNode session(TestUser user) {
        return json(send(POST, "/api/v1/auth/login", null,
                Map.of("email", user.email(), "password", PASSWORD))).path("data");
    }

    private String access(JsonNode pair) { return pair.path("accessToken").asText(); }
    private Map<String,String> refresh(JsonNode pair) {
        return Map.of("refreshToken", pair.path("refreshToken").asText());
    }

    @Test void logoutRevokesOnlyThisFamilyIncludingRotatedTokens() {
        var user = newUser("CUSTOMER");
        var first = session(user);
        var second = json(send(POST, "/api/v1/auth/refresh", null, refresh(first))).path("data");
        var profile = send(GET, "/api/v1/users/me", access(second), null);
        assertThat(profile.getStatusCode()).isEqualTo(OK);
        assertThat(profile.getHeaders().getCacheControl()).contains("no-store");
        assertThat(send(POST, "/api/v1/auth/logout", access(first), null).getStatusCode()).isEqualTo(OK);
        assertThat(send(GET, "/api/v1/users/me", access(first), null).getStatusCode()).isEqualTo(UNAUTHORIZED);
        assertThat(send(GET, "/api/v1/users/me", access(second), null).getStatusCode()).isEqualTo(UNAUTHORIZED);
        assertThat(send(POST, "/api/v1/auth/refresh", null, refresh(second)).getStatusCode()).isEqualTo(UNPROCESSABLE_ENTITY);
        assertThat(send(GET, "/api/v1/users/me", user.token(), null).getStatusCode()).isEqualTo(OK);
    }

    @Test void logoutAllRequiresAuthenticationAndClosesOtherDevices() {
        var user = newUser("CUSTOMER");
        var other = session(user);
        var body = Map.of("logoutAll", true);
        assertThat(send(POST, "/api/v1/auth/logout", null, body).getStatusCode()).isEqualTo(UNAUTHORIZED);
        assertThat(send(POST, "/api/v1/auth/logout", user.token(), body).getStatusCode()).isEqualTo(OK);
        assertThat(send(GET, "/api/v1/users/me", access(other), null).getStatusCode()).isEqualTo(UNAUTHORIZED);
        assertThat(send(POST, "/api/v1/auth/refresh", null, refresh(other)).getStatusCode()).isEqualTo(UNPROCESSABLE_ENTITY);
    }

    @Test void logoutByRefreshTokenCannotRaceWithRotation() throws Exception {
        var first = session(newUser("CUSTOMER"));
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var rotation = pool.submit(() -> send(POST, "/api/v1/auth/refresh", null, refresh(first)));
            assertThat(send(POST, "/api/v1/auth/logout", null, refresh(first)).getStatusCode()).isEqualTo(OK);
            var result = rotation.get();
            assertThat(result.getStatusCode()).isIn(OK, UNPROCESSABLE_ENTITY);
            if (result.getStatusCode().is2xxSuccessful()) {
                var rotated = json(result).path("data");
                assertThat(send(GET, "/api/v1/users/me", access(rotated), null).getStatusCode()).isEqualTo(UNAUTHORIZED);
                assertThat(send(POST, "/api/v1/auth/refresh", null, refresh(rotated)).getStatusCode()).isEqualTo(UNPROCESSABLE_ENTITY);
            }
        }
        assertThat(send(GET, "/api/v1/users/me", access(first), null).getStatusCode()).isEqualTo(UNAUTHORIZED);
    }
}
