package com.petcare.platform.integration;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.petcare.platform.ai.domain.RecommendationFeedback;
import com.petcare.platform.ai.domain.RecommendationPreference;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import com.petcare.platform.ai.repository.RecommendationFeedbackRepository;
import com.petcare.platform.ai.repository.RecommendationPreferenceRepository;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.util.PSQLException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.*;
import static com.petcare.platform.ai.repository.RecommendationTrackingRepository.Change.APPLIED;
import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@Testcontainers
@Timeout(45)
class RecommendationPreferenceFeedbackRepositoryTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))
            .withInitScript("init-test.sql");

    @EnableTransactionManagement
    static class Transactions {}

    private static final Weights DEFAULTS = Weights.defaults();
    private static final Weights PRICE = new Weights(ONE, ZERO, ZERO);
    private static final Weights TIME = new Weights(ZERO, ONE, ZERO);
    private static final BigDecimal ALPHA = new BigDecimal("0.1234567890123456789012345678901234");
    private static final Instant CREATED = Instant.parse("2026-12-17T11:58:04.123456Z");
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private static AnnotationConfigApplicationContext context;
    private static JdbcTemplate db;
    private static TransactionTemplate tx;
    private static RecommendationTrackingRepository tracking;
    private static RecommendationPreferenceRepository preferences;
    private static RecommendationFeedbackRepository feedback;

    private record Key(UUID customer, UUID pet) {}
    private record Choice(Key key, UUID request, UUID option, UUID alternative) {}

    private Key key;

    @BeforeAll
    static void database() {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var flyway = Flyway.configure().dataSource(source).load();
        flyway.migrate();
        flyway.validate();
        db = new JdbcTemplate(source);
        var manager = new JdbcTransactionManager(source);
        tx = new TransactionTemplate(manager);
        tx.setTimeout(30);
        context = new AnnotationConfigApplicationContext();
        context.registerBean(JdbcTransactionManager.class, () -> manager);
        context.registerBean(JdbcClient.class, () -> JdbcClient.create(source));
        context.register(Transactions.class, RecommendationTrackingRepository.class,
                RecommendationPreferenceRepository.class, RecommendationFeedbackRepository.class);
        context.refresh();
        tracking = context.getBean(RecommendationTrackingRepository.class);
        preferences = context.getBean(RecommendationPreferenceRepository.class);
        feedback = context.getBean(RecommendationFeedbackRepository.class);
    }

    @AfterAll
    static void close() {
        if (context != null) context.close();
    }

    @BeforeEach
    void ownerAndPet() {
        key = newOwner();
    }

    private Key newOwner() {
        var owner = db.queryForObject("""
                INSERT INTO users(email, password, full_name)
                VALUES (gen_random_uuid() || '@example.invalid', 'test', 'Test') RETURNING id
                """, UUID.class);
        return newPet(owner);
    }

    private Key newPet(UUID owner) {
        var id = db.queryForObject("INSERT INTO pets(owner_id, name, species) VALUES (?, 'Mi', 'CAT') RETURNING id",
                UUID.class, owner);
        return new Key(owner, id);
    }

    private Choice selected(Key k) {
        var id = UUID.randomUUID();
        var service = UUID.randomUUID();
        var request = new Request(id, k.customer, k.pet, null, id.toString(), 0, new RequestHash(new byte[32]),
                Source.DIRECT, new Ranking(ModelVersion.KNOWLEDGE_BASED_V1, RankingMode.COLD_START, null, DEFAULTS, 0),
                new CandidateSummary(List.of(service), null, 210, ZERO, 30, 2, ZERO, 30),
                JSON.objectNode(), "test", CREATED);
        var first = option(id, service, 1);
        var second = option(id, UUID.randomUUID(), 2);
        tracking.save(request, List.of(first, second));
        assertThat(tracking.markOffered(k.customer, id, List.of(first.optionId(), second.optionId()))).isEqualTo(APPLIED);
        assertThat(tracking.markSelected(k.customer, id, first.optionId())).isEqualTo(APPLIED);
        return new Choice(k, id, first.optionId(), second.optionId());
    }

    private Option option(UUID request, UUID service, int rank) {
        return new Option(UUID.randomUUID(), request, UUID.randomUUID(), List.of(service),
                JSON.arrayNode().add(JSON.objectNode().put("id", service.toString())),
                new Exposure(rank, null, null, null), ZERO, 30, ZERO,
                new Scores(ONE, ONE, ZERO, ONE, BigDecimal.valueOf(100), JSON.objectNode()),
                List.of("test"), List.of());
    }

    private RecommendationPreference initialize(Key k) {
        return tx.execute(status -> preferences.getOrCreateForUpdate(k.customer, k.pet));
    }

    private RecommendationPreference profile(Key k) {
        return preferences.findByCustomerAndPet(k.customer, k.pet).orElseThrow();
    }

    private RecommendationFeedback stored(Choice choice) {
        return feedback.findByRecommendationId(choice.key.customer, choice.request).orElseThrow();
    }

    private RecommendationFeedback row(Choice c, Weights before, Weights after, long revision, Criterion... reasons) {
        return new RecommendationFeedback(c.request, c.option, c.key.customer, c.key.pet,
                List.of(reasons), ALPHA, before, after, revision, CREATED);
    }

    // Simulate only the caller's transaction protocol. The test supplies the final weights.
    private RecommendationFeedback submit(Choice c, Weights after, Criterion... reasons) {
        var k = c.key;
        var request = tracking.findForUpdate(k.customer, c.request).orElseThrow();
        assertThat(request.petId()).isEqualTo(k.pet);
        var prior = feedback.findByRecommendationId(k.customer, c.request);
        if (prior.isPresent()) return prior.get();

        var profile = preferences.getOrCreateForUpdate(k.customer, k.pet);
        var input = row(c, profile.weights(), after, profile.feedbackCount() + 1, reasons);
        var result = feedback.insertIfAbsent(input);
        if (result.inserted()) {
            var updated = preferences.updateWeights(k.customer, k.pet, profile.feedbackCount(), after);
            assertThat(updated.feedbackCount()).isEqualTo(result.feedback().profileRevision());
        }
        return result.feedback();
    }

    private void assertState(Key k, Weights weights, long... revisions) {
        var profile = profile(k);
        assertThat(profile.feedbackCount()).isEqualTo(revisions.length);
        assertThat(profile.weights()).isEqualTo(weights);
        var actual = db.queryForList("""
                SELECT profile_revision FROM recommendation_feedback
                WHERE customer_id = ? AND pet_id = ? ORDER BY profile_revision
                """, Long.class, k.customer, k.pet);
        assertThat(actual).containsExactlyElementsOf(Arrays.stream(revisions).boxed().toList());
    }

    @Test
    void readingAbsentProfileDoesNotInitializeIt() {
        assertThat(preferences.findByCustomerAndPet(key.customer, key.pet)).isEmpty();
        tx.executeWithoutResult(status -> assertThat(preferences.findForUpdate(key.customer, key.pet)).isEmpty());
        assertThat(db.queryForObject("""
                SELECT count(*) FROM recommendation_preferences WHERE customer_id = ? AND pet_id = ?
                """, Integer.class, key.customer, key.pet)).isZero();
    }

    @Test
    void javaInitializationMatchesPostgresDefaultsAndLeavesOtherPetIndependent() {
        var other = newPet(key.customer);
        var created = initialize(key);
        assertThat(preferences.findByCustomerAndPet(other.customer, other.pet)).isEmpty();
        db.update("INSERT INTO recommendation_preferences(customer_id, pet_id) VALUES (?, ?)", other.customer, other.pet);
        assertThat(created).isEqualTo(profile(key));
        assertThat(created.weights()).isEqualTo(DEFAULTS).isEqualTo(profile(other).weights());
        assertThat(created.weights().wPrice()).isEqualByComparingTo("0.5833333333333333333333333333333333");
        assertThat(created.weights().wDuration()).isEqualByComparingTo("0.25");
        assertThat(created.weights().wHistory()).isEqualByComparingTo("0.1666666666666666666666666666666667");
        assertThat(created.createdAt()).isEqualTo(created.updatedAt());
        assertState(key, DEFAULTS);
        assertState(other, DEFAULTS);
    }

    @Test
    void oneUpdatePreservesCreationTimeAndRetryNeverResetsTheProfile() {
        var c = selected(key);
        var original = initialize(key);
        var start = databaseTime();
        tx.executeWithoutResult(status -> submit(c, PRICE, LOW_PRICE));
        var updated = profile(key);
        assertThat(updated.customerId()).isEqualTo(key.customer);
        assertThat(updated.petId()).isEqualTo(key.pet);
        assertThat(updated.createdAt()).isEqualTo(original.createdAt());
        assertThat(updated.updatedAt()).isAfter(original.updatedAt()).isBetween(start, databaseTime());
        assertThat(initialize(key)).isEqualTo(updated);
        assertState(key, PRICE, 1);
    }

    private Instant databaseTime() {
        return db.queryForObject("SELECT clock_timestamp()", OffsetDateTime.class).toInstant();
    }

    @Test
    void roundTripsBothWeightSnapshotsAlphaAndUtcMicrosecondsWithoutScaleLoss() {
        var first = selected(key);
        var second = selected(key);
        var precise = new Weights(ALPHA, new BigDecimal("0.25000"), new BigDecimal("0.75").subtract(ALPHA));
        var result = tx.execute(status -> submit(first, precise, LOW_PRICE));
        assertThat(stored(first)).isEqualTo(result);
        assertThat(result).isEqualTo(row(first, DEFAULTS, precise, 1, LOW_PRICE));
        assertThat(result.alpha()).isEqualByComparingTo(ALPHA);
        assertThat(result.createdAt()).isEqualTo(CREATED);
        assertThat(profile(key).weights().wPrice()).isEqualByComparingTo(ALPHA);
        assertThat(profile(key).weights().wDuration()).isEqualByComparingTo("0.250000");
        tx.executeWithoutResult(status -> submit(second, TIME, SHORT_DURATION));
        assertThat(stored(second)).isEqualTo(row(second, precise, TIME, 2, SHORT_DURATION));
        assertThat(stored(first).afterWeights()).isEqualTo(stored(second).beforeWeights());
        assertState(key, TIME, 1, 2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"LOW_PRICE", "SHORT_DURATION", "FAMILIAR_SERVICE", "LOW_PRICE,SHORT_DURATION",
            "LOW_PRICE,FAMILIAR_SERVICE", "SHORT_DURATION,FAMILIAR_SERVICE", "LOW_PRICE,SHORT_DURATION,FAMILIAR_SERVICE"})
    void canonicalReasonsSurviveTextArrayRoundTrip(String expected) {
        var c = selected(key);
        var canonical = Arrays.stream(expected.split(",")).map(Criterion::valueOf).toList();
        tx.executeWithoutResult(status -> submit(c, PRICE, canonical.reversed().toArray(Criterion[]::new)));
        assertThat(stored(c).reasons()).containsExactlyElementsOf(canonical);
        assertThat(db.queryForObject("""
                SELECT array_to_string(reasons, ',') FROM recommendation_feedback WHERE recommendation_id = ?
                """, String.class, c.request)).isEqualTo(expected);
    }

    @Test
    void duplicateInsertReturnsOriginalEvenForAnotherOptionReasonsOrSnapshot() {
        var c = selected(key);
        var original = tx.execute(status -> submit(c, PRICE, LOW_PRICE));
        var alternative = new Choice(key, c.request, c.alternative, c.option);
        var changed = new RecommendationFeedback(c.request, c.option, key.customer, key.pet, List.of(LOW_PRICE),
                ONE, PRICE, TIME, 2, CREATED.plusSeconds(1));
        var current = profile(key);
        for (var attempt : List.of(original, row(alternative, DEFAULTS, PRICE, 1, LOW_PRICE),
                row(c, DEFAULTS, PRICE, 1, SHORT_DURATION), changed)) {
            tx.executeWithoutResult(status -> {
                tracking.findForUpdate(key.customer, c.request).orElseThrow();
                preferences.findForUpdate(key.customer, key.pet).orElseThrow();
                var duplicate = feedback.insertIfAbsent(attempt);
                assertThat(duplicate.inserted()).isFalse();
                assertThat(duplicate.feedback()).isEqualTo(original);
                assertThat(stored(c)).isEqualTo(original);
            });
        }
        assertThat(profile(key)).isEqualTo(current);
        assertThat(stored(c)).isEqualTo(original);
        assertState(key, PRICE, 1);
    }

    @Test
    void unrelatedRevisionCollisionIsNotTreatedAsARetry() {
        var a = selected(key);
        var b = selected(key);
        tx.executeWithoutResult(status -> submit(a, PRICE, LOW_PRICE));
        var before = profile(key);
        assertConstraint("23505", "uq_feedback_revision", () -> {
            tracking.findForUpdate(key.customer, b.request).orElseThrow();
            preferences.findForUpdate(key.customer, key.pet).orElseThrow();
            feedback.insertIfAbsent(row(b, PRICE, TIME, 1, SHORT_DURATION));
        });
        assertThat(profile(key)).isEqualTo(before);
        assertThat(feedback.findByRecommendationId(key.customer, b.request)).isEmpty();
        assertState(key, PRICE, 1);
    }

    private void assertConstraint(String state, String constraint, Runnable action) {
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> action.run()))
                .isInstanceOf(DataIntegrityViolationException.class).rootCause()
                .isInstanceOfSatisfying(PSQLException.class, e -> {
                    assertThat(e.getSQLState()).isEqualTo(state);
                    assertThat(e.getServerErrorMessage().getConstraint()).isEqualTo(constraint);
                });
    }

    @Test
    void profilesCannotBeReadCreatedOrUpdatedUnderAnotherOwner() {
        var other = newOwner();
        var original = initialize(key);
        assertThat(preferences.findByCustomerAndPet(other.customer, key.pet)).isEmpty();
        tx.executeWithoutResult(status -> assertThat(preferences.findForUpdate(other.customer, key.pet)).isEmpty());
        assertConstraint("23503", "fk_pref_pet", () -> preferences.getOrCreateForUpdate(other.customer, key.pet));
        assertThatThrownBy(() -> tx.executeWithoutResult(status ->
                preferences.updateWeights(other.customer, key.pet, 0, PRICE)))
                .isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(profile(key)).isEqualTo(original);
        assertThat(preferences.findByCustomerAndPet(other.customer, key.pet)).isEmpty();
    }

    @Test
    void anotherCustomerOrPetCannotRecoverFeedbackThroughDuplicateKey() {
        var c = selected(key);
        var original = tx.execute(status -> submit(c, PRICE, LOW_PRICE));
        var other = newOwner();
        var sibling = newPet(key.customer);
        assertThat(feedback.findByRecommendationId(other.customer, c.request)).isEmpty();
        for (var wrong : List.of(other, sibling)) {
            var forged = new Choice(wrong, c.request, c.option, c.alternative);
            assertThatThrownBy(() -> tx.executeWithoutResult(status ->
                    feedback.insertIfAbsent(row(forged, DEFAULTS, TIME, 1, SHORT_DURATION))))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
        assertThat(stored(c)).isEqualTo(original);
        assertState(key, PRICE, 1);
    }

    @Test
    void compositeForeignKeysRejectMissingProfileWrongCustomerPetAndOption() {
        var c = selected(key);
        var foreignOption = selected(key).option;
        var other = newOwner();
        var sibling = newPet(key.customer);
        assertConstraint("23503", "fk_feedback_profile", () ->
                feedback.insertIfAbsent(row(c, DEFAULTS, PRICE, 1, LOW_PRICE)));
        initialize(key);
        initialize(other);
        initialize(sibling);
        for (var wrong : List.of(other, sibling, new Key(other.customer, key.pet))) {
            var forged = new Choice(wrong, c.request, c.option, c.alternative);
            assertConstraint("23503", "fk_feedback_request", () ->
                    feedback.insertIfAbsent(row(forged, DEFAULTS, PRICE, 1, LOW_PRICE)));
        }
        var crossed = new Choice(key, c.request, foreignOption, c.alternative);
        assertConstraint("23503", "fk_feedback_option", () ->
                feedback.insertIfAbsent(row(crossed, DEFAULTS, PRICE, 1, LOW_PRICE)));
        assertState(key, DEFAULTS);
        assertState(other, DEFAULTS);
        assertState(sibling, DEFAULTS);
    }

    @Test
    void callerTransactionIsMandatoryForEveryLockAndWrite() {
        var c = selected(key);
        assertThatExceptionOfType(IllegalTransactionStateException.class)
                .isThrownBy(() -> preferences.findForUpdate(key.customer, key.pet));
        assertThatExceptionOfType(IllegalTransactionStateException.class)
                .isThrownBy(() -> preferences.getOrCreateForUpdate(key.customer, key.pet));
        assertThatExceptionOfType(IllegalTransactionStateException.class)
                .isThrownBy(() -> preferences.updateWeights(key.customer, key.pet, 0, PRICE));
        assertThatExceptionOfType(IllegalTransactionStateException.class)
                .isThrownBy(() -> feedback.insertIfAbsent(row(c, DEFAULTS, PRICE, 1, LOW_PRICE)));
        assertThat(preferences.findByCustomerAndPet(key.customer, key.pet)).isEmpty();
    }

    @Test
    void outerRollbackUndoesFeedbackAndUpdateTogether() {
        var c = selected(key);
        var before = initialize(key);
        tx.executeWithoutResult(status -> {
            submit(c, PRICE, LOW_PRICE);
            assertState(key, PRICE, 1);
            status.setRollbackOnly();
        });
        assertThat(profile(key)).isEqualTo(before);
        assertState(key, DEFAULTS);
        assertThat(feedback.findByRecommendationId(key.customer, c.request)).isEmpty();
    }

    @Test
    void failedInsertRollsBackNewProfileAsWell() {
        var c = selected(key);
        var wrong = new Choice(key, c.request, selected(key).option, c.alternative);
        assertConstraint("23503", "fk_feedback_option", () -> submit(wrong, PRICE, LOW_PRICE));
        assertThat(preferences.findByCustomerAndPet(key.customer, key.pet)).isEmpty();
        assertThat(feedback.findByRecommendationId(key.customer, c.request)).isEmpty();
    }

    @Test
    void staleExpectedCountRollsBackTheAlreadyInsertedFeedback() {
        var first = selected(key);
        var second = selected(key);
        tx.executeWithoutResult(status -> submit(first, PRICE, LOW_PRICE));
        var before = profile(key);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            tracking.findForUpdate(key.customer, second.request).orElseThrow();
            preferences.findForUpdate(key.customer, key.pet).orElseThrow();
            var inserted = feedback.insertIfAbsent(row(second, PRICE, TIME, 2, SHORT_DURATION));
            assertThat(inserted.inserted()).isTrue();
            preferences.updateWeights(key.customer, key.pet, 0, TIME);
        })).isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(feedback.findByRecommendationId(key.customer, second.request)).isEmpty();
        assertThat(profile(key)).isEqualTo(before);
        assertState(key, PRICE, 1);
    }

    @Test
    void cannotAdvanceWithoutMatchingRevisionAndBothWeightSnapshots() {
        var c = selected(key);
        var before = initialize(key);
        assertThatThrownBy(() -> tx.executeWithoutResult(status ->
                preferences.updateWeights(key.customer, key.pet, 0, TIME)))
                .isInstanceOf(OptimisticLockingFailureException.class);
        for (var invalid : List.of(row(c, DEFAULTS, TIME, 2, LOW_PRICE),
                row(c, PRICE, TIME, 1, LOW_PRICE), row(c, DEFAULTS, PRICE, 1, LOW_PRICE))) {
            assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
                tracking.findForUpdate(key.customer, c.request).orElseThrow();
                preferences.findForUpdate(key.customer, key.pet).orElseThrow();
                assertThat(feedback.insertIfAbsent(invalid).inserted()).isTrue();
                preferences.updateWeights(key.customer, key.pet, 0, TIME);
            })).isInstanceOf(OptimisticLockingFailureException.class);
        }
        assertThat(profile(key)).isEqualTo(before);
        assertState(key, DEFAULTS);
    }

    @Test
    void bigintCountersAndUtcMicrosecondsRoundTripBeyondIntRange() {
        var c = selected(key);
        long count = 4_000_000_000L;
        tx.executeWithoutResult(status -> {
            tracking.findForUpdate(key.customer, c.request).orElseThrow();
            // Seed a large counter only in this rollback-only mapping test.
            db.update("""
                    INSERT INTO recommendation_preferences(customer_id, pet_id, feedback_count)
                    VALUES (?, ?, ?)
                    """, key.customer, key.pet, count);
            var locked = preferences.findForUpdate(key.customer, key.pet).orElseThrow();
            assertThat(locked.feedbackCount()).isEqualTo(count);
            var input = new RecommendationFeedback(c.request, c.option, key.customer, key.pet,
                    List.of(LOW_PRICE), new BigDecimal("0.1000"), DEFAULTS, PRICE, count + 1, CREATED.plusNanos(999));
            var inserted = feedback.insertIfAbsent(input);
            assertThat(inserted.inserted()).isTrue();
            var updated = preferences.updateWeights(key.customer, key.pet, count, PRICE);
            var actual = stored(c);
            assertThat(actual.profileRevision()).isEqualTo(count + 1).isEqualTo(updated.feedbackCount());
            assertThat(actual.createdAt()).isEqualTo(CREATED);
            assertThat(actual.alpha()).isEqualByComparingTo("0.1");
            status.setRollbackOnly();
        });
        assertThat(preferences.findByCustomerAndPet(key.customer, key.pet)).isEmpty();
        assertThat(feedback.findByRecommendationId(key.customer, c.request)).isEmpty();
    }

    @Test
    void simultaneousFirstInitializationCreatesOneUnchangedProfile() throws Exception {
        Supplier<RecommendationPreference> create = () -> preferences.getOrCreateForUpdate(key.customer, key.pet);
        var results = race(create, create, true);
        assertThat(results).containsExactly(profile(key), profile(key));
        assertState(key, DEFAULTS);
    }

    @Test
    void simultaneousRetriesOfOneRecommendationOnlyAdvanceOnce() throws Exception {
        var c = selected(key);
        var results = race(() -> submit(c, PRICE, LOW_PRICE), () -> submit(c, TIME, LOW_PRICE), true);
        var original = row(c, DEFAULTS, PRICE, 1, LOW_PRICE);
        assertThat(results).containsExactly(original, original);
        assertThat(stored(c)).isEqualTo(original);
        assertState(key, PRICE, 1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void differentRecommendationsSerializeOnNewOrExistingProfile(boolean existing) throws Exception {
        var a = selected(key);
        var b = selected(key);
        if (existing) initialize(key);
        race(() -> submit(a, PRICE, LOW_PRICE), () -> submit(b, TIME, SHORT_DURATION), true);
        var first = stored(a);
        var second = stored(b);
        assertThat(first).isEqualTo(row(a, DEFAULTS, PRICE, 1, LOW_PRICE));
        assertThat(second).isEqualTo(row(b, PRICE, TIME, 2, SHORT_DURATION));
        assertThat(second.beforeWeights()).isEqualTo(first.afterWeights());
        assertState(key, second.afterWeights(), 1, 2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void otherPetCommitsWhileFirstProfileStaysLocked(boolean sameOwner) throws Exception {
        var other = sameOwner ? newPet(key.customer) : newOwner();
        var a = selected(key);
        var b = selected(other);
        initialize(key);
        initialize(other);
        race(() -> submit(a, PRICE, LOW_PRICE), () -> submit(b, TIME, SHORT_DURATION), false);
        assertThat(stored(a)).isEqualTo(row(a, DEFAULTS, PRICE, 1, LOW_PRICE));
        assertThat(stored(b)).isEqualTo(row(b, DEFAULTS, TIME, 1, SHORT_DURATION));
        assertState(key, PRICE, 1);
        assertState(other, TIME, 1);
    }

    // Either verify the PostgreSQL lock, or require B to commit while A still holds its locks.
    private <T> List<T> race(Supplier<T> first, Supplier<T> second, boolean shouldBlock) throws Exception {
        var holder = new CompletableFuture<Integer>();
        var waiter = new CompletableFuture<Integer>();
        var release = new CompletableFuture<Void>();
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> tx.execute(status -> {
                var result = first.get();
                holder.complete(db.queryForObject("SELECT pg_backend_pid()", Integer.class));
                release.orTimeout(20, SECONDS).join();
                return result;
            }));
            int pidA = holder.get(10, SECONDS);
            var b = pool.submit(() -> tx.execute(status -> {
                waiter.complete(db.queryForObject("SELECT pg_backend_pid()", Integer.class));
                return second.get();
            }));
            int pidB = waiter.get(5, SECONDS);
            assertThat(pidB).isNotEqualTo(pidA);
            if (shouldBlock) {
                await().atMost(10, SECONDS).until(() ->
                        db.queryForObject("SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, pidA, pidB));
            } else {
                b.get(10, SECONDS);
                assertThat(a.isDone()).isFalse();
            }
            release.complete(null);
            return List.of(a.get(10, SECONDS), b.get(10, SECONDS));
        } finally {
            release.complete(null);
            pool.shutdownNow();
        }
    }
}
