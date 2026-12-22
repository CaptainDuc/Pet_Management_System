package com.petcare.platform.ai.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.cfg.JsonNodeFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Repository
public class RecommendationTrackingRepository {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES).build();
    private static final String REQUEST = "SELECT * FROM recommendation_requests WHERE customer_id = ? AND id = ?";
    private static final String OPTIONS = """
            SELECT o.* FROM recommendation_options o
            JOIN recommendation_requests r ON r.id = o.recommendation_id
            WHERE r.customer_id = ? AND r.id = ?
            """;
    private static final String SCOPE = """
            FROM recommendation_requests r
            WHERE r.customer_id = ? AND r.id = ? AND o.recommendation_id = r.id AND o.id = ?
            """;

    private final JdbcClient db;

    public RecommendationTrackingRepository(JdbcClient db) {
        this.db = db;
    }

    public record Saved(Request request, List<Option> options, boolean created) {
        public Saved { options = List.copyOf(options); }
    }

    public static final class RequestConflictException extends IllegalStateException {
        public RequestConflictException() { super("Request key already used with a different payload"); }
    }

    public enum Change { APPLIED, RETRY, CONFLICT, NOT_FOUND, NOT_OFFERED }

    /** The caller supplies generated IDs and time. Only the winning insert writes options. */
    @Transactional
    public Saved save(Request request, List<Option> generated) {
        var options = List.copyOf(generated);
        if (options.stream().anyMatch(o -> !request.recommendationId().equals(o.recommendationId())))
            throw new IllegalArgumentException("Option belongs to another recommendation");

        var inserted = insertRequest(request);
        // A separate statement sees the winning transaction after ON CONFLICT waits at READ COMMITTED.
        var stored = inserted.orElseGet(() -> findByKey(request.customerId(), request.requestKey(), request.callNo())
                .orElseThrow(() -> new IllegalStateException("Missing persisted recommendation")));
        if (!stored.requestHash().equals(request.requestHash())) throw new RequestConflictException();

        if (inserted.isPresent()) {
            if (options.size() != Math.min(3, request.candidates().candidateCount()))
                throw new IllegalArgumentException("Unexpected generated option count");
            for (var option : options) {
                if (option.exposure().generatedRank() > options.size() || option.exposure().offeredRank() != null)
                    throw new IllegalArgumentException("Expected consecutive generated ranks without offers");
                insertOption(option);
            }
        }
        return new Saved(stored, findOptions(stored.customerId(), stored.recommendationId()), inserted.isPresent());
    }

    private Optional<Request> insertRequest(Request request) {
        var ranking = request.ranking();
        var weights = ranking.weights();
        var c = request.candidates();
        return db.sql("""
                INSERT INTO recommendation_requests (
                    id, customer_id, pet_id, conversation_id, request_key, call_no, request_hash, source,
                    model_version, ranking_mode, priority, service_ids, budget, max_duration_minutes,
                    baseline_price, baseline_duration, candidate_count, min_price, min_duration,
                    w_price, w_duration, w_history, profile_revision, engine_snapshot, message, generated_at
                ) VALUES (
                    :id, :customer, :pet, :conversation, :key, :call, :hash, :source,
                    :model, :mode, :priority, :services, :budget, :maxMinutes,
                    :baseline, :baselineMinutes, :count, :minPrice, :minMinutes,
                    :price, :duration, :history, :revision, CAST(:snapshot AS jsonb), :message, :generated
                ) ON CONFLICT ON CONSTRAINT uq_rec_retry DO NOTHING RETURNING *
                """)
                .param("id", request.recommendationId()).param("customer", request.customerId())
                .param("pet", request.petId()).param("conversation", request.conversationId())
                .param("key", request.requestKey()).param("call", request.callNo())
                .param("hash", request.requestHash().bytes()).param("source", request.source().name())
                .param("model", ranking.modelVersion().dbValue()).param("mode", ranking.rankingMode().name())
                .param("priority", ranking.priority() == null ? null : ranking.priority().name())
                .param("services", new SqlArrayValue("uuid", c.serviceIds().toArray()))
                .param("budget", c.budget()).param("maxMinutes", c.maxDurationMinutes())
                .param("baseline", c.baselinePrice()).param("baselineMinutes", c.baselineDuration())
                .param("count", c.candidateCount()).param("minPrice", c.minPrice()).param("minMinutes", c.minDuration())
                .param("price", weights.wPrice()).param("duration", weights.wDuration()).param("history", weights.wHistory())
                .param("revision", ranking.profileRevision()).param("snapshot", request.engineSnapshot().toString())
                .param("message", request.message())
                .param("generated", request.generatedAt().truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC))
                .query(RecommendationTrackingRepository::requestRow).optional();
    }

    private void insertOption(Option option) {
        var scores = option.scores();
        db.sql("""
                INSERT INTO recommendation_options (
                    id, recommendation_id, plan_id, service_ids, items_snapshot, generated_rank,
                    total_price, duration_minutes, savings, feature_price, feature_duration, feature_history,
                    raw_score, score, component_scores, reasons, extra_services
                ) VALUES (
                    :id, :request, :plan, :services, CAST(:items AS jsonb), :rank,
                    :total, :minutes, :savings, :price, :duration, :history,
                    :raw, :score, CAST(:components AS jsonb), :reasons, :extras
                )
                """)
                .param("id", option.optionId()).param("request", option.recommendationId()).param("plan", option.planId())
                .param("services", new SqlArrayValue("uuid", option.serviceIds().toArray()))
                .param("items", option.itemsSnapshot().toString()).param("rank", option.exposure().generatedRank())
                .param("total", option.totalPrice()).param("minutes", option.durationMinutes()).param("savings", option.savings())
                .param("price", scores.featurePrice()).param("duration", scores.featureDuration())
                .param("history", scores.featureHistory()).param("raw", scores.rawScore()).param("score", scores.score())
                .param("components", scores.componentScores().toString())
                .param("reasons", new SqlArrayValue("text", option.reasons().toArray()))
                .param("extras", new SqlArrayValue("text", option.extraServices().toArray())).update();
    }

    public Optional<Request> findById(UUID customerId, UUID recommendationId) {
        return db.sql(REQUEST).params(customerId, recommendationId)
                .query(RecommendationTrackingRepository::requestRow).optional();
    }

    /** The caller must hold a write transaction for the entire operation protected by this lock. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Request> findForUpdate(UUID customerId, UUID recommendationId) {
        return db.sql(REQUEST + " FOR UPDATE").params(customerId, recommendationId)
                .query(RecommendationTrackingRepository::requestRow).optional();
    }

    public Optional<Request> findByKey(UUID customerId, String requestKey, int callNo) {
        return db.sql("""
                SELECT * FROM recommendation_requests WHERE customer_id = ? AND request_key = ? AND call_no = ?
                """).params(customerId, requestKey, callNo).query(RecommendationTrackingRepository::requestRow).optional();
    }

    public List<Option> findOptions(UUID customerId, UUID recommendationId) {
        return db.sql(OPTIONS + " ORDER BY o.generated_rank").params(customerId, recommendationId)
                .query(RecommendationTrackingRepository::optionRow).list();
    }

    public Optional<Option> findOption(UUID customerId, UUID recommendationId, UUID optionId) {
        return db.sql(OPTIONS + " AND o.id = ?").params(customerId, recommendationId, optionId)
                .query(RecommendationTrackingRepository::optionRow).optional();
    }

    public List<Option> findOffered(UUID customerId, UUID recommendationId) {
        return db.sql(OPTIONS + " AND o.offered_rank IS NOT NULL ORDER BY o.offered_rank")
                .params(customerId, recommendationId).query(RecommendationTrackingRepository::optionRow).list();
    }

    public Optional<Option> findSelected(UUID customerId, UUID recommendationId) {
        return db.sql(OPTIONS + " AND o.selected_at IS NOT NULL").params(customerId, recommendationId)
                .query(RecommendationTrackingRepository::optionRow).optional();
    }

    public record Pending(UUID recommendationId, UUID optionId, UUID conversationId, Instant selectedAt) {}

    public List<Pending> pendingChat(UUID customer, Instant after, Instant now, List<String> modes, UUID recommendation) {
        return db.sql("""
                SELECT r.id, o.id, r.conversation_id, o.selected_at
                FROM recommendation_requests r
                JOIN recommendation_options o ON o.recommendation_id = r.id
                JOIN pets p ON p.id = r.pet_id AND p.owner_id = r.customer_id AND p.is_active
                WHERE r.customer_id = :customer AND r.source IN ('CHAT_RULE','CHAT_AGENT')
                  AND r.ranking_mode IN (:modes)
                  AND NOT EXISTS (SELECT 1 FROM recommendation_preferences pref
                      WHERE pref.customer_id = r.customer_id AND pref.pet_id = r.pet_id
                        AND (pref.paused OR pref.control_version <> coalesce((r.engine_snapshot->>'controlVersion')::bigint, 0)))
                  AND o.offered_rank IS NOT NULL AND o.selected_at > :after AND o.selected_at <= :now
                  AND NOT EXISTS (SELECT 1 FROM recommendation_feedback f WHERE f.recommendation_id = r.id)
                """ + (recommendation == null ? "" : " AND r.id = :id ")
                + " ORDER BY o.selected_at DESC, r.id LIMIT 5")
                .param("customer", customer).param("modes", modes).param("id", recommendation)
                .param("after", after.atOffset(ZoneOffset.UTC)).param("now", now.atOffset(ZoneOffset.UTC))
                .query((rs, row) -> new Pending(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), instant(rs, "selected_at"))).list();
    }

    public boolean controlsMatch(UUID customer, UUID recommendation) {
        return db.sql("""
                SELECT NOT coalesce(p.paused, false)
                    AND coalesce(p.control_version, 0) = coalesce((r.engine_snapshot->>'controlVersion')::bigint, 0)
                FROM recommendation_requests r LEFT JOIN recommendation_preferences p
                  ON p.customer_id = r.customer_id AND p.pet_id = r.pet_id
                WHERE r.customer_id = ? AND r.id = ?
                """).params(customer, recommendation).query(Boolean.class).single();
    }

    // Serialize offer and selection decisions without fetching the engine or item snapshots.
    private boolean lockRequest(UUID customerId, UUID recommendationId) {
        return db.sql("SELECT id FROM recommendation_requests WHERE customer_id = ? AND id = ? FOR UPDATE")
                .params(customerId, recommendationId).query(UUID.class).optional().isPresent();
    }

    private Map<UUID, Exposure> exposures(UUID customerId, UUID recommendationId) {
        return db.sql("""
                SELECT o.id, o.generated_rank, o.offered_rank, o.displayed_at, o.selected_at
                FROM recommendation_options o JOIN recommendation_requests r ON r.id = o.recommendation_id
                WHERE r.customer_id = ? AND r.id = ?
                """).params(customerId, recommendationId).query(rs -> {
            Map<UUID, Exposure> result = new HashMap<>();
            while (rs.next()) result.put(rs.getObject("id", UUID.class), exposure(rs));
            return result;
        });
    }

    /** The ordered list is the complete offer. Once recorded, only an identical retry is accepted. */
    @Transactional
    public Change markOffered(UUID customerId, UUID recommendationId, List<UUID> optionIds) {
        var ids = List.copyOf(optionIds);
        if (ids.size() > 3 || new HashSet<>(ids).size() != ids.size())
            throw new IllegalArgumentException("Expected at most three distinct option IDs");
        if (!lockRequest(customerId, recommendationId)) return Change.NOT_FOUND;
        var current = exposures(customerId, recommendationId);
        if (!current.keySet().containsAll(ids)) return Change.NOT_FOUND;
        long offered = current.values().stream().filter(e -> e.offeredRank() != null).count();
        if (offered > 0) {
            if (offered != ids.size()) return Change.CONFLICT;
            for (int i = 0; i < ids.size(); i++) {
                if (!Objects.equals(current.get(ids.get(i)).offeredRank(), i + 1)) return Change.CONFLICT;
            }
            return Change.RETRY;
        }
        if (ids.isEmpty()) return Change.RETRY;
        int changed = db.sql("""
                UPDATE recommendation_options o SET offered_rank = offer.position::smallint
                FROM recommendation_requests r, unnest(?::uuid[]) WITH ORDINALITY AS offer(id, position)
                WHERE r.customer_id = ? AND r.id = ? AND o.recommendation_id = r.id
                    AND o.id = offer.id AND o.offered_rank IS NULL
                """).params(new SqlArrayValue("uuid", ids.toArray()), customerId, recommendationId).update();
        if (changed != ids.size()) throw new IllegalStateException("Offer changed during update");
        return Change.APPLIED;
    }

    @Transactional
    public Change markDisplayed(UUID customerId, UUID recommendationId, UUID optionId) {
        int changed = db.sql("UPDATE recommendation_options o SET displayed_at = clock_timestamp() " + SCOPE
                + " AND o.offered_rank IS NOT NULL AND o.displayed_at IS NULL")
                .params(customerId, recommendationId, optionId).update();
        if (changed == 1) return Change.APPLIED;
        return db.sql("""
                SELECT o.displayed_at IS NOT NULL FROM recommendation_options o
                JOIN recommendation_requests r ON r.id = o.recommendation_id
                WHERE r.customer_id = ? AND r.id = ? AND o.id = ?
                """).params(customerId, recommendationId, optionId).query(Boolean.class)
                .optional().map(displayed -> displayed ? Change.RETRY : Change.NOT_OFFERED).orElse(Change.NOT_FOUND);
    }

    @Transactional
    public Change markSelected(UUID customerId, UUID recommendationId, UUID optionId) {
        if (!lockRequest(customerId, recommendationId)) return Change.NOT_FOUND;
        var current = exposures(customerId, recommendationId);
        var target = current.get(optionId);
        if (target == null) return Change.NOT_FOUND;
        if (target.offeredRank() == null) return Change.NOT_OFFERED;
        if (target.selectedAt() != null) return Change.RETRY;
        if (current.values().stream().anyMatch(e -> e.selectedAt() != null)) return Change.CONFLICT;
        int changed = db.sql("UPDATE recommendation_options o SET selected_at = clock_timestamp() " + SCOPE
                + " AND o.offered_rank IS NOT NULL AND o.selected_at IS NULL")
                .params(customerId, recommendationId, optionId).update();
        if (changed != 1) throw new IllegalStateException("Selection changed during update");
        return Change.APPLIED;
    }

    private static Request requestRow(ResultSet rs, int row) throws SQLException {
        var snapshot = json(rs, "engine_snapshot");
        var priority = rs.getString("priority");
        var weights = new Weights(rs.getBigDecimal("w_price"), rs.getBigDecimal("w_duration"), rs.getBigDecimal("w_history"));
        var ranking = new Ranking(ModelVersion.fromDbValue(rs.getString("model_version")),
                RankingMode.valueOf(rs.getString("ranking_mode")), priority == null ? null : Criterion.valueOf(priority),
                weights, rs.getLong("profile_revision"), snapshot.path("controlVersion").asLong(0));
        var candidates = new CandidateSummary(array(rs, "service_ids", UUID[].class), rs.getBigDecimal("budget"),
                rs.getInt("max_duration_minutes"), rs.getBigDecimal("baseline_price"), rs.getInt("baseline_duration"),
                rs.getInt("candidate_count"), rs.getBigDecimal("min_price"), rs.getObject("min_duration", Integer.class));
        return new Request(rs.getObject("id", UUID.class), rs.getObject("customer_id", UUID.class),
                rs.getObject("pet_id", UUID.class), rs.getObject("conversation_id", UUID.class),
                rs.getString("request_key"), rs.getInt("call_no"), new RequestHash(rs.getBytes("request_hash")),
                Source.valueOf(rs.getString("source")), ranking, candidates, snapshot,
                rs.getString("message"), instant(rs, "generated_at"));
    }

    private static Option optionRow(ResultSet rs, int row) throws SQLException {
        var scores = new Scores(rs.getBigDecimal("feature_price"), rs.getBigDecimal("feature_duration"),
                rs.getBigDecimal("feature_history"), rs.getBigDecimal("raw_score"), rs.getBigDecimal("score"),
                json(rs, "component_scores"));
        return new Option(rs.getObject("id", UUID.class), rs.getObject("recommendation_id", UUID.class),
                rs.getObject("plan_id", UUID.class), array(rs, "service_ids", UUID[].class), json(rs, "items_snapshot"),
                exposure(rs), rs.getBigDecimal("total_price"), rs.getInt("duration_minutes"), rs.getBigDecimal("savings"),
                scores, array(rs, "reasons", String[].class), array(rs, "extra_services", String[].class));
    }

    private static Exposure exposure(ResultSet rs) throws SQLException {
        return new Exposure(rs.getInt("generated_rank"), rs.getObject("offered_rank", Integer.class),
                instant(rs, "displayed_at"), instant(rs, "selected_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static <T> List<T> array(ResultSet rs, String column, Class<T[]> type) throws SQLException {
        var array = rs.getArray(column);
        try {
            return List.of(type.cast(array.getArray()));
        } finally {
            array.free();
        }
    }

    private static JsonNode json(ResultSet rs, String column) throws SQLException {
        try {
            return JSON.readTree(rs.getString(column));
        } catch (JsonProcessingException e) {
            throw new SQLException("Invalid JSON in " + column, e);
        }
    }
}
