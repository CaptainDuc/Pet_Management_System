package com.petcare.platform.ai.repository;

import com.petcare.platform.ai.domain.RecommendationPreference;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

@Repository
public class RecommendationPreferenceRepository {
    private static final String PROFILE = """
            SELECT customer_id, pet_id, w_price, w_duration, w_history, feedback_count, created_at, updated_at, paused, reset_revision, control_version
            FROM recommendation_preferences WHERE customer_id = ? AND pet_id = ?
            """;

    private final JdbcClient db;

    public RecommendationPreferenceRepository(JdbcClient db) {
        this.db = db;
    }

    public Optional<RecommendationPreference> findByCustomerAndPet(UUID customerId, UUID petId) {
        return db.sql(PROFILE).params(customerId, petId)
                .query(RecommendationPreferenceRepository::profileRow).optional();
    }

    /** In the feedback flow the caller locks the recommendation before the profile. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<RecommendationPreference> findForUpdate(UUID customerId, UUID petId) {
        return db.sql(PROFILE + " FOR UPDATE").params(customerId, petId)
                .query(RecommendationPreferenceRepository::profileRow).optional();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public RecommendationPreference getOrCreateForUpdate(UUID customerId, UUID petId) {
        var defaults = Weights.defaults();
        db.sql("""
                INSERT INTO recommendation_preferences
                    (customer_id, pet_id, w_price, w_duration, w_history, feedback_count)
                VALUES (?, ?, ?, ?, ?, 0)
                ON CONFLICT (customer_id, pet_id) DO NOTHING
                """).params(customerId, petId, defaults.wPrice(), defaults.wDuration(), defaults.wHistory()).update();
        // At READ COMMITTED a new statement sees the winner of a concurrent first insert.
        return findForUpdate(customerId, petId)
                .orElseThrow(() -> new IllegalStateException("Missing preference after initialization"));
    }

    /** Advance only when the next feedback records the same transition as the locked profile. */
    @Transactional(propagation = Propagation.MANDATORY)
    public RecommendationPreference updateWeights(UUID customerId, UUID petId, long expectedCount, Weights weights) {
        return db.sql("""
                UPDATE recommendation_preferences p
                SET w_price = :price, w_duration = :duration, w_history = :history,
                    feedback_count = p.feedback_count + 1, updated_at = clock_timestamp()
                FROM recommendation_feedback f
                WHERE p.customer_id = :customer AND p.pet_id = :pet AND p.feedback_count = :expected
                  AND f.customer_id = p.customer_id AND f.pet_id = p.pet_id
                  AND f.profile_revision = p.feedback_count + 1
                  AND (f.before_price, f.before_duration, f.before_history) = (p.w_price, p.w_duration, p.w_history)
                  AND (f.after_price, f.after_duration, f.after_history) = (:price, :duration, :history)
                RETURNING p.*
                """).param("customer", customerId).param("pet", petId).param("expected", expectedCount)
                .param("price", weights.wPrice()).param("duration", weights.wDuration())
                .param("history", weights.wHistory()).query(RecommendationPreferenceRepository::profileRow)
                .optional().orElseThrow(() -> new OptimisticLockingFailureException(
                        "Missing or stale preference, or mismatched feedback revision or weights"));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public RecommendationPreference changeControls(RecommendationPreference locked, boolean paused, boolean reset) {
        var weights = reset ? Weights.defaults() : locked.weights();
        return db.sql("""
                UPDATE recommendation_preferences
                SET paused = ?, reset_revision = ?, w_price = ?, w_duration = ?, w_history = ?,
                    control_version = control_version + 1, updated_at = clock_timestamp()
                WHERE customer_id = ? AND pet_id = ? AND control_version = ? AND feedback_count = ?
                RETURNING *
                """).params(paused, reset ? locked.feedbackCount() : locked.resetRevision(),
                        weights.wPrice(), weights.wDuration(), weights.wHistory(), locked.customerId(), locked.petId(),
                        locked.controlVersion(), locked.feedbackCount())
                .query(RecommendationPreferenceRepository::profileRow).single();
    }

    private static RecommendationPreference profileRow(ResultSet rs, int row) throws SQLException {
        var weights = new Weights(rs.getBigDecimal("w_price"), rs.getBigDecimal("w_duration"),
                rs.getBigDecimal("w_history"));
        return new RecommendationPreference(rs.getObject("customer_id", UUID.class), rs.getObject("pet_id", UUID.class),
                weights, rs.getLong("feedback_count"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("updated_at", OffsetDateTime.class).toInstant(),
                rs.getBoolean("paused"), rs.getLong("reset_revision"), rs.getLong("control_version"));
    }
}
