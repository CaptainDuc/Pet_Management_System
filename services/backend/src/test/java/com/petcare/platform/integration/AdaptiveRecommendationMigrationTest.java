package com.petcare.platform.integration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// No Spring context or application datasource. Both paths start with a disposable PostgreSQL database.
@Testcontainers
class AdaptiveRecommendationMigrationTest {
    @Container
    private static final PostgreSQLContainer<?> fresh = database();
    private JdbcTemplate db;
    private UUID owner, pet, other, otherPet, service;

    private static PostgreSQLContainer<?> database() {
        return new PostgreSQLContainer<>(DockerImageName.parse("pgvector/pgvector:pg16")
                .asCompatibleSubstituteFor("postgres")).withInitScript("init-test.sql");
    }

    private static JdbcTemplate jdbc(PostgreSQLContainer<?> pg) {
        return new JdbcTemplate(new DriverManagerDataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword()));
    }

    private static void migrate(PostgreSQLContainer<?> pg, String version) {
        var flyway = Flyway.configure().dataSource(pg.getJdbcUrl(), pg.getUsername(), pg.getPassword())
                .target(version).load();
        flyway.migrate();
        flyway.validate();
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo(version);
    }

    @BeforeAll
    static void migrateFreshDatabase() {
        migrate(fresh, "47");
    }

    private static UUID customer(JdbcTemplate jdbc) {
        return jdbc.queryForObject("""
                INSERT INTO users(email, password, full_name)
                VALUES (gen_random_uuid() || '@example.invalid', 'test', 'Test') RETURNING id
                """, UUID.class);
    }

    @BeforeEach
    void fixtures() {
        db = jdbc(fresh);
        owner = customer(db);
        other = customer(db);
        pet = newPet(owner);
        otherPet = newPet(other);
        service = newService("Bath");
    }

    private UUID newService(String name) {
        return db.queryForObject("""
                INSERT INTO services(name, base_price, duration_minutes)
                VALUES (?, 150000, 60) RETURNING id
                """, UUID.class, name);
    }

    private UUID newPet(UUID customer) {
        return db.queryForObject("INSERT INTO pets(owner_id, name, species) VALUES (?, 'Mimi', 'CAT') RETURNING id",
                UUID.class, customer);
    }

    private static void rejects(JdbcTemplate jdbc, String state, String constraint, String sql, Object... args) {
        assertThatThrownBy(() -> jdbc.update(sql, args)).as(sql).rootCause()
                .isInstanceOfSatisfying(PSQLException.class, error -> {
                    assertThat(error.getSQLState()).isEqualTo(state);
                    assertThat(error.getServerErrorMessage().getConstraint()).isEqualTo(constraint);
                });
    }

    @Test
    void upgradesV46PreservingOldSessionsAndScopesRetriesPerCustomer() {
        try (var pg = database()) {
            pg.start();
            migrate(pg, "46");
            var old = jdbc(pg);
            var user = customer(old);
            var session = old.queryForObject("""
                    INSERT INTO booking_chat_sessions(id, customer_id, revision, last_request_id, last_response, expires_at)
                    VALUES (gen_random_uuid(), ?, 2, 'turn-2', 'previous', now()) RETURNING id
                    """, UUID.class, user);
            migrate(pg, "47");
            assertThat(old.queryForObject("""
                    SELECT revision = 2 AND last_request_id = 'turn-2' AND last_response = 'previous'
                        AND initial_request_id IS NULL AND last_request_hash IS NULL
                    FROM booking_chat_sessions WHERE id = ?
                    """, Boolean.class, session)).isTrue();
            String insert = """
                    INSERT INTO booking_chat_sessions(id, customer_id, expires_at, initial_request_id)
                    VALUES (gen_random_uuid(), ?, now(), ?)
                    """;
            old.update(insert, user, null);
            old.update(insert, user, "first");
            old.update(insert, customer(old), "first");
            rejects(old, "23505", "uq_chat_initial_request", insert, user, "first");
            rejects(old, "23514", "ck_chat_initial_request", insert, user, "  ");
            String hash = "UPDATE booking_chat_sessions SET last_request_hash = ? WHERE id = ?";
            old.update(hash, new byte[32], session);
            rejects(old, "23514", "ck_chat_request_hash", hash, new byte[31], session);
        }
    }

    private static final String REQUEST = """
            INSERT INTO recommendation_requests(customer_id, pet_id, request_key, request_hash, source,
                model_version, ranking_mode, service_ids, baseline_price, baseline_duration, candidate_count,
                min_price, min_duration, w_price, w_duration, w_history, engine_snapshot, message)
            VALUES (?, ?, ?, ?, 'DIRECT', 'knowledge-based-v1', 'COLD_START', ARRAY[?::uuid],
                150000, 60, 1, 150000, 60, 35::numeric(36,34)/60, 0.25, 10::numeric(36,34)/60, '{}', 'test')
            """;

    private UUID request(String key) {
        return db.queryForObject(REQUEST + " RETURNING id", UUID.class, owner, pet, key, new byte[32], service);
    }

    @Test
    void enforcesRequestIdentityModelAndNonNullMinimaOnlyWhenThereAreCandidates() {
        var id = request("test");
        rejects(db, "23505", "uq_rec_retry", REQUEST, owner, pet, "test", new byte[32], service);
        rejects(db, "23514", "recommendation_requests_request_hash_check", REQUEST, owner, pet, "bad", new byte[33], service);
        rejects(db, "23503", "fk_rec_pet", REQUEST, owner, otherPet, "other", new byte[32], service);
        String update = "UPDATE recommendation_requests SET ";
        for (var change : new String[]{"min_price = NULL", "min_duration = NULL", "min_price = 'NaN'",
                "candidate_count = 0", "min_duration = 211", "budget = 100000"}) {
            rejects(db, "23514", "ck_rec_minima", update + change + " WHERE id = ?", id);
        }
        rejects(db, "23514", "ck_rec_mode", update + "model_version = 'adaptive-v2' WHERE id = ?", id);
        rejects(db, "23514", "ck_rec_mode", update + "ranking_mode = 'ADAPTIVE' WHERE id = ?", id);
        rejects(db, "23514", "ck_rec_mode", update + "model_version = 'products-v1' WHERE id = ?", id);
        for (String mode : new String[]{"FEATURE_DISABLED", "MIXED_V1", "INVALID_PROFILE"}) {
            db.update(update + "ranking_mode = ? WHERE id = ?", mode, id);
            rejects(db, "23514", "ck_rec_mode", update + "model_version = 'adaptive-v2' WHERE id = ?", id);
        }
        rejects(db, "23514", "ck_rec_weights", update + "w_duration = 'Infinity' WHERE id = ?", id);
        rejects(db, "23514", "recommendation_requests_engine_snapshot_check", update + "engine_snapshot = '[]' WHERE id = ?", id);
        db.update(update + "model_version = 'adaptive-v2', ranking_mode = 'ADAPTIVE', profile_revision = 1 WHERE id = ?", id);
        rejects(db, "23514", "ck_rec_mode", update + "ranking_mode = 'EXPLICIT_PRIORITY' WHERE id = ?", id);
        db.update(update + "ranking_mode = 'EXPLICIT_PRIORITY', priority = 'LOW_PRICE' WHERE id = ?", id);
        db.update(update + "candidate_count = 0, min_price = NULL, min_duration = NULL WHERE id = ?", id);
        assertThat(db.queryForObject("SELECT count(*) FROM recommendation_options WHERE recommendation_id = ?",
                Integer.class, id)).isZero();
    }

    @Test
    void serviceArraysRequireOneToSixDistinctNonNullUuids() {
        var id = request("services");
        for (var value : new String[]{"'{}'", "ARRAY[NULL::uuid]", "service_ids || service_ids",
                "ARRAY[service_ids]", "ARRAY[gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),"
                        + "gen_random_uuid(),gen_random_uuid(),gen_random_uuid()]"}) {
            rejects(db, "23514", "recommendation_requests_service_ids_check",
                    "UPDATE recommendation_requests SET service_ids = " + value + " WHERE id = ?", id);
        }
    }

    @Test
    void keepsHistoryWhenChatExpiresOrIsDeletedAndPetIsArchived() {
        var id = request("chat");
        var session = db.queryForObject("""
                INSERT INTO booking_chat_sessions(id, customer_id, expires_at)
                VALUES (gen_random_uuid(), ?, now() + interval '1 hour') RETURNING id
                """, UUID.class, owner);
        db.update("UPDATE recommendation_requests SET conversation_id = ?, source = 'CHAT_RULE' WHERE id = ?", session, id);
        rejects(db, "23503", "fk_rec_chat", "UPDATE booking_chat_sessions SET customer_id = ? WHERE id = ?", other, session);
        db.update("UPDATE booking_chat_sessions SET expires_at = now() - interval '1 hour' WHERE id = ?", session);
        assertThat(db.queryForObject("SELECT conversation_id FROM recommendation_requests WHERE id = ?", UUID.class, id))
                .isEqualTo(session);
        db.update("DELETE FROM booking_chat_sessions WHERE id = ?", session);
        db.update("UPDATE pets SET is_active = false WHERE id = ?", pet);
        rejects(db, "23503", "fk_rec_pet", "DELETE FROM pets WHERE id = ?", pet);
        assertThat(db.queryForObject("""
                SELECT conversation_id IS NULL AND customer_id = ? AND pet_id = ?
                FROM recommendation_requests WHERE id = ?
                """, Boolean.class, owner, pet, id)).isTrue();
    }

    private static final String OPTION = """
            INSERT INTO recommendation_options(recommendation_id, plan_id, service_ids, items_snapshot,
                generated_rank, offered_rank, total_price, duration_minutes, savings, feature_price,
                feature_duration, feature_history, raw_score, score, component_scores, reasons)
            VALUES (?, ?, ARRAY[?::uuid], '[{"name":"Bath"}]', ?, ?, 150000, 60, 0, 1, 1, 0,
                    50::numeric(36,34)/60, 90, '{"needs":40,"price":35,"duration":15,"history":0}', '{Bath}')
            """;

    private UUID option(UUID request, int rank) {
        return db.queryForObject(OPTION + " RETURNING id", UUID.class, request, UUID.randomUUID(), service, rank, rank);
    }

    @Test
    void distinctOptionsAndRanksWithAtMostOneSelectionEvenWithoutDisplay() {
        var id = request("options");
        db.update("UPDATE recommendation_requests SET candidate_count = 3 WHERE id = ?", id);
        var first = option(id, 1);
        var second = db.queryForObject(OPTION + " RETURNING id", UUID.class, id, UUID.randomUUID(),
                newService("Bath combo"), 2, 2);
        var plan = db.queryForObject("SELECT plan_id FROM recommendation_options WHERE id = ?", UUID.class, first);
        var thirdService = newService("Another combo");
        rejects(db, "23505", "uq_rec_plan", OPTION, id, plan, thirdService, 3, 3);
        rejects(db, "23505", "uq_rec_generated_rank", OPTION, id, UUID.randomUUID(), thirdService, 1, 3);
        rejects(db, "23505", "uq_rec_offered_rank", OPTION, id, UUID.randomUUID(), thirdService, 3, 1);
        rejects(db, "23505", "uq_rec_service_set", OPTION, id, UUID.randomUUID(), service, 3, 3);
        String select = "UPDATE recommendation_options SET selected_at = now() WHERE id = ?";
        db.update(select, first);
        assertThat(db.queryForObject("SELECT displayed_at IS NULL FROM recommendation_options WHERE id = ?",
                Boolean.class, first)).isTrue();
        db.update("UPDATE recommendation_options SET displayed_at = now() WHERE id = ?", first);
        rejects(db, "23505", "uq_rec_selected", select, second);
        db.update("UPDATE recommendation_options SET offered_rank = NULL WHERE id = ?", second);
        rejects(db, "23514", "ck_rec_offered", select, second);
        rejects(db, "23514", "ck_rec_offered", "UPDATE recommendation_options SET displayed_at = now() WHERE id = ?", second);
    }

    @Test
    void changingPlanIdAndReorderingServicesCannotDuplicateAnOption() {
        var id = request("service-set");
        var trim = newService("Trim");
        db.update("UPDATE recommendation_requests SET candidate_count = 2 WHERE id = ?", id);
        var first = option(id, 1);
        var second = db.queryForObject(OPTION + " RETURNING id", UUID.class, id, UUID.randomUUID(), trim, 2, 2);
        String append = """
                UPDATE recommendation_options SET service_ids = array_append(service_ids, ?::uuid),
                    items_snapshot = items_snapshot || '[{}]'::jsonb WHERE id = ?
                """;
        db.update(append, trim, first);
        rejects(db, "23505", "uq_rec_service_set", append, service, second);
    }

    @Test
    void rejectsInvalidSnapshotsScoresAndExplanationArrays() {
        var id = option(request("snapshots"), 1);
        String update = "UPDATE recommendation_options SET ";
        for (String items : new String[]{"{}", "[]", "[null]", "[{},{}]"}) {
            rejects(db, "23514", "ck_rec_items", update + "items_snapshot = ?::jsonb WHERE id = ?", items, id);
        }
        rejects(db, "23514", "recommendation_options_component_scores_check", update + "component_scores = 'null' WHERE id = ?", id);
        rejects(db, "23514", "recommendation_options_raw_score_check", update + "raw_score = 'NaN' WHERE id = ?", id);
        rejects(db, "23514", "recommendation_options_feature_price_check", update + "feature_price = 1.1 WHERE id = ?", id);
        rejects(db, "23514", "ck_rec_reasons", update + "reasons = '{}' WHERE id = ?", id);
        rejects(db, "23514", "ck_rec_reasons", update + "reasons = '{NULL}' WHERE id = ?", id);
        rejects(db, "23514", "ck_rec_extras", update + "extra_services = '{NULL}' WHERE id = ?", id);
    }

    private static final String PROFILE = "INSERT INTO recommendation_preferences(customer_id, pet_id) VALUES (?, ?)";

    @Test
    void defaultsHave34DecimalsAndAllWeightsMustBeFiniteAndNormalized() {
        db.update(PROFILE, owner, pet);
        db.update(PROFILE, owner, newPet(owner));
        rejects(db, "23503", "fk_pref_pet", PROFILE, owner, otherPet);
        rejects(db, "23505", "recommendation_preferences_pkey", PROFILE, owner, pet);
        var weights = db.queryForMap("SELECT * FROM recommendation_preferences WHERE customer_id = ? AND pet_id = ?", owner, pet);
        assertThat((BigDecimal) weights.get("w_price")).isEqualByComparingTo("0.5833333333333333333333333333333333");
        assertThat((BigDecimal) weights.get("w_duration")).isEqualByComparingTo("0.25");
        assertThat((BigDecimal) weights.get("w_history")).isEqualByComparingTo("0.1666666666666666666666666666666667");
        assertThat(weights.get("feedback_count")).isEqualTo(0L);
        String update = "UPDATE recommendation_preferences SET ";
        for (String invalid : new String[]{"w_price = -0.1, w_duration = 1.1, w_history = 0",
                "w_price = 'NaN'", "w_duration = 'Infinity'", "w_history = '-Infinity'", "w_price = w_price + 0.0000000011"}) {
            rejects(db, "23514", "ck_pref_weights", update + invalid + " WHERE pet_id = ?", pet);
        }
        db.update(update + "w_price = w_price + 0.000000001 WHERE pet_id = ?", pet);
        db.update(update + "w_price = 1, w_duration = 0, w_history = 0 WHERE pet_id = ?", pet);
        rejects(db, "23514", "recommendation_preferences_feedback_count_check", update + "feedback_count = -1 WHERE pet_id = ?", pet);
    }

    private static final String FEEDBACK = """
            INSERT INTO recommendation_feedback(recommendation_id, option_id, customer_id, pet_id, reasons,
                before_price, before_duration, before_history, after_price, after_duration, after_history, profile_revision)
            VALUES (?, ?, ?, ?, ?::text[], 0.5, 0.25, 0.25, 0.55, 0.225, 0.225, ?)
            """;

    @Test
    void feedbackBindsOptionRequestAndProfileAndCannotRepeatOrReuseRevision() {
        var a = request("a");
        var b = request("b");
        var x = option(a, 1);
        var y = option(b, 1);
        db.update("UPDATE recommendation_options SET selected_at = now() WHERE id IN (?, ?)", x, y);
        String reason = "{LOW_PRICE}";
        rejects(db, "23503", "fk_feedback_profile", FEEDBACK, a, x, owner, pet, reason, 1);
        db.update(PROFILE, owner, pet);
        db.update(PROFILE, other, otherPet);
        rejects(db, "23503", "fk_feedback_request", FEEDBACK, a, x, other, otherPet, reason, 1);
        rejects(db, "23503", "fk_feedback_option", FEEDBACK, a, y, owner, pet, reason, 1);
        db.update(FEEDBACK, a, x, owner, pet, reason, 1);
        rejects(db, "23505", "recommendation_feedback_pkey", FEEDBACK, a, x, owner, pet, reason, 2);
        rejects(db, "23505", "uq_feedback_revision", FEEDBACK, b, y, owner, pet, reason, 1);
        db.update(FEEDBACK, b, y, owner, pet, "{LOW_PRICE,SHORT_DURATION,FAMILIAR_SERVICE}", 2);
    }

    @Test
    void validatesFeedbackReasonsAlphaAndBothWeightSnapshots() {
        var id = request("feedback");
        var choice = option(id, 1);
        db.update("UPDATE recommendation_options SET selected_at = now() WHERE id = ?", choice);
        db.update(PROFILE, owner, pet);
        for (var invalid : new String[]{"{}", "{NULL}", "{LOW_PRICE,NULL}", "{LOW_PRICE,LOW_PRICE}", "{UNKNOWN}"}) {
            rejects(db, "23514", "ck_feedback_reasons", FEEDBACK, id, choice, owner, pet, invalid, 1);
        }
        db.update(FEEDBACK, id, choice, owner, pet, "{LOW_PRICE,SHORT_DURATION}", 1);
        String update = "UPDATE recommendation_feedback SET ";
        for (var alpha : new String[]{"0", "-0.1", "1.0001", "NaN", "Infinity"}) {
            rejects(db, "23514", "recommendation_feedback_alpha_check", update + "alpha = ?::numeric WHERE recommendation_id = ?", alpha, id);
        }
        rejects(db, "23514", "ck_feedback_before", update + "before_price = 'NaN' WHERE recommendation_id = ?", id);
        rejects(db, "23514", "ck_feedback_before", update + "before_price = 0.9 WHERE recommendation_id = ?", id);
        rejects(db, "23514", "ck_feedback_after", update + "after_history = -0.1 WHERE recommendation_id = ?", id);
        rejects(db, "23514", "ck_feedback_after", update + "after_duration = 0.4 WHERE recommendation_id = ?", id);
    }
}
