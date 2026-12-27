package com.petcare.platform.ai.repository;

import com.petcare.platform.ai.domain.RecommendationFeedback;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class RecommendationFeedbackRepository {
    private final JdbcClient db;

    public RecommendationFeedbackRepository(JdbcClient db) {
        this.db = db;
    }

    public record InsertResult(RecommendationFeedback feedback, boolean inserted) {}

    public Optional<RecommendationFeedback> findByRecommendationId(UUID customerId, UUID recommendationId) {
        return db.sql("""
                SELECT * FROM recommendation_feedback WHERE customer_id = ? AND recommendation_id = ?
                """).params(customerId, recommendationId).query(RecommendationFeedbackRepository::feedbackRow).optional();
    }

    public List<RecommendationFeedback> history(UUID customer, UUID pet, long beforeRevision, int limit) {
        return db.sql("""
                SELECT * FROM recommendation_feedback
                WHERE customer_id = ? AND pet_id = ? AND profile_revision < ?
                ORDER BY profile_revision DESC LIMIT ?
                """).params(customer, pet, beforeRevision, limit)
                .query(RecommendationFeedbackRepository::feedbackRow).list();
    }

    /** The caller advances the locked profile only for a new row, in this same transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public InsertResult insertIfAbsent(RecommendationFeedback feedback) {
        var before = feedback.beforeWeights();
        var after = feedback.afterWeights();
        var reasons = new SqlArrayValue("text", feedback.reasons().stream().map(Criterion::name).toArray());
        var inserted = db.sql("""
                INSERT INTO recommendation_feedback (
                    recommendation_id, option_id, customer_id, pet_id, reasons, alpha,
                    before_price, before_duration, before_history, after_price, after_duration, after_history,
                    profile_revision, created_at
                ) VALUES (
                    :request, :option, :customer, :pet, :reasons, :alpha,
                    :beforePrice, :beforeDuration, :beforeHistory, :afterPrice, :afterDuration, :afterHistory,
                    :revision, :created
                ) ON CONFLICT (recommendation_id) DO NOTHING RETURNING *
                """).param("request", feedback.recommendationId()).param("option", feedback.optionId())
                .param("customer", feedback.customerId()).param("pet", feedback.petId())
                .param("reasons", reasons).param("alpha", feedback.alpha())
                .param("beforePrice", before.wPrice()).param("beforeDuration", before.wDuration())
                .param("beforeHistory", before.wHistory()).param("afterPrice", after.wPrice())
                .param("afterDuration", after.wDuration()).param("afterHistory", after.wHistory())
                .param("revision", feedback.profileRevision())
                .param("created", feedback.createdAt().truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC))
                .query(RecommendationFeedbackRepository::feedbackRow).optional();
        if (inserted.isPresent()) return new InsertResult(inserted.get(), true);

        // A primary-key conflict can skip FK checks. Never return another customer's or pet's history.
        var existing = findByRecommendationId(feedback.customerId(), feedback.recommendationId())
                .filter(row -> row.petId().equals(feedback.petId()))
                .orElseThrow(() -> new DataIntegrityViolationException("No matching feedback in customer and pet scope"));
        return new InsertResult(existing, false);
    }

    private static RecommendationFeedback feedbackRow(ResultSet rs, int row) throws SQLException {
        var before = new Weights(rs.getBigDecimal("before_price"), rs.getBigDecimal("before_duration"),
                rs.getBigDecimal("before_history"));
        var after = new Weights(rs.getBigDecimal("after_price"), rs.getBigDecimal("after_duration"),
                rs.getBigDecimal("after_history"));
        return new RecommendationFeedback(rs.getObject("recommendation_id", UUID.class),
                rs.getObject("option_id", UUID.class), rs.getObject("customer_id", UUID.class),
                rs.getObject("pet_id", UUID.class), reasons(rs), rs.getBigDecimal("alpha"), before, after,
                rs.getLong("profile_revision"), rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }

    private static List<Criterion> reasons(ResultSet rs) throws SQLException {
        var array = rs.getArray("reasons");
        try {
            return Arrays.stream((String[]) array.getArray()).map(Criterion::valueOf).toList();
        } finally {
            array.free();
        }
    }
}
