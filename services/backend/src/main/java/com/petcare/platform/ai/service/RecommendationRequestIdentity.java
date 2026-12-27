package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationTracking.Request;
import com.petcare.platform.ai.domain.RecommendationTracking.RequestHash;
import com.petcare.platform.ai.domain.RecommendationTracking.Source;
import com.petcare.platform.ai.dto.Recommendation;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Objects.requireNonNull;

final class RecommendationRequestIdentity {
    private static final int MAX_MINUTES = 210; // V1 also uses the upper limit when omitted.
    private static final BigDecimal MAX_BUDGET = BigDecimal.valueOf(1_000_000_000);
    private static final Pattern BLANK_ID = Pattern.compile("[\\p{javaWhitespace}\\p{IsWhite_Space}]*");

    enum Decision { NEW, RETRY, CONFLICT }

    record Input(UUID petId, List<UUID> serviceIds, BigDecimal budget, int maxDurationMinutes, Criterion priority,
                 Recommendation.Selection selection) {
        Input {
            requireNonNull(petId, "petId");
            requireNonNull(serviceIds, "serviceIds");
            if (serviceIds.isEmpty() || serviceIds.size() > 6)
                throw new IllegalArgumentException("Expected 1 to 6 service IDs");
            // Match the engine's lexical UUID order, including IDs with the high bit set.
            var sorted = new TreeSet<>(Comparator.comparing(UUID::toString));
            for (var id : serviceIds) {
                if (!sorted.add(requireNonNull(id, "serviceId")))
                    throw new IllegalArgumentException("Duplicate service ID");
            }
            serviceIds = List.copyOf(sorted);
            if (budget != null) {
                if (budget.signum() < 0 || budget.compareTo(MAX_BUDGET) > 0)
                    throw new IllegalArgumentException("Invalid budget");
                budget = budget.stripTrailingZeros();
                if (budget.scale() > 2) throw new IllegalArgumentException("Invalid budget precision");
            }
            if (maxDurationMinutes < 15 || maxDurationMinutes > MAX_MINUTES)
                throw new IllegalArgumentException("Invalid maxDurationMinutes");
        }

        // Field order, explicit nulls and plain decimal strings are part of format v1.
        String canonicalJson(Source source) {
            var json = JsonNodeFactory.instance.objectNode();
            json.put("v", 1);
            json.put("source", source.name());
            json.put("petId", petId.toString());
            var ids = json.putArray("serviceIds");
            serviceIds.forEach(id -> ids.add(id.toString()));
            json.put("budget", budget == null ? null : budget.toPlainString());
            json.put("maxDurationMinutes", maxDurationMinutes);
            json.put("priority", priority == null ? null : priority.name());
            if (!Recommendation.Selection.DEFAULT.equals(selection)) {
                json.put("scope", selection.scope().name());
                var excluded = json.putArray("excludedServiceIds");
                selection.excludedServiceIds().stream().map(UUID::toString).sorted().forEach(excluded::add);
            }
            return json.toString();
        }

        @Override public String toString() { return "Input[redacted]"; }
    }

    private final UUID customerId;
    private final UUID conversationId;
    private final boolean mixed;
    private final String requestKey;
    private final int callNo;
    private final Source source;
    private final Input input;
    private final RequestHash requestHash;

    private RecommendationRequestIdentity(UUID customerId, UUID conversationId, String requestKey, int callNo,
                                          Source source, Input input, boolean mixed) {
        this.customerId = requireNonNull(customerId, "customerId");
        this.conversationId = conversationId;
        this.mixed = mixed;
        this.requestKey = requestKey;
        this.callNo = callNo;
        this.source = source;
        this.input = input;
        String canonical = input.canonicalJson(source);
        if (source != Source.DIRECT)
            canonical = JsonNodeFactory.instance.arrayNode().add(canonical).add(mixed).toString();
        this.requestHash = new RequestHash(sha256(canonical));
    }

    static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** The customer comes from the authenticated principal. V1 omits both requestId and priority. */
    static RecommendationRequestIdentity direct(UUID authenticatedCustomerId, String requestId,
                                                Recommendation.Request request, Criterion priority) {
        int minutes = request.maxDurationMinutes() == null ? MAX_MINUTES : request.maxDurationMinutes();
        var input = new Input(request.petId(), request.serviceIds(), request.budget(), minutes, priority, request.selection());
        return new RecommendationRequestIdentity(authenticatedCustomerId, null, directKey(requestId), 0, Source.DIRECT, input, false);
    }

    static RecommendationRequestIdentity chat(UUID customer, UUID conversation, String turnId, Source source,
                                              int callNo, Recommendation.Request request, boolean mixed) {
        if (source != Source.CHAT_RULE && source != Source.CHAT_AGENT || callNo < 0 || callNo > Short.MAX_VALUE)
            throw new IllegalArgumentException("Invalid chat scope");
        validateId(turnId);
        // The turn key is independent of the input hash. call_no is a separate part of uq_rec_retry.
        var scope = JsonNodeFactory.instance.arrayNode().add(1).add(customer.toString())
                .add(conversation.toString()).add(turnId).add(source.name());
        var key = source.name() + ":" + HexFormat.of().formatHex(sha256(scope.toString()));
        var input = new Input(request.petId(), request.serviceIds(), request.budget(),
                request.maxDurationMinutes() == null ? MAX_MINUTES : request.maxDurationMinutes(), request.priority(), request.selection());
        return new RecommendationRequestIdentity(customer, conversation, key, callNo, source, input, mixed);
    }

    private static String directKey(String requestId) {
        if (requestId == null) return "DIRECT:server:" + UUID.randomUUID();
        validateId(requestId);
        return "DIRECT:client:" + requestId;
    }

    static void validateId(String requestId) {
        // PostgreSQL counts characters and cannot store NUL or malformed UTF-16 as UTF-8 text.
        if (requestId == null || requestId.codePointCount(0, requestId.length()) > 80 || BLANK_ID.matcher(requestId).matches()
                || requestId.indexOf('\0') >= 0 || !UTF_8.newEncoder().canEncode(requestId))
            throw new IllegalArgumentException("Invalid requestId");
    }

    UUID customerId() { return customerId; }
    UUID conversationId() { return conversationId; }
    boolean mixed() { return mixed; }
    String requestKey() { return requestKey; }
    int callNo() { return callNo; }
    Source source() { return source; }
    Input input() { return input; }
    RequestHash requestHash() { return requestHash; }

    /** Pre-check for findByKey. Only RETRY can reuse the stored request. save still resolves racing inserts. */
    Decision classify(Optional<Request> existing) {
        return existing.filter(r -> customerId.equals(r.customerId()) && requestKey.equals(r.requestKey())
                        && callNo == r.callNo())
                .map(r -> requestHash.equals(r.requestHash()) ? Decision.RETRY : Decision.CONFLICT)
                .orElse(Decision.NEW);
    }
}
