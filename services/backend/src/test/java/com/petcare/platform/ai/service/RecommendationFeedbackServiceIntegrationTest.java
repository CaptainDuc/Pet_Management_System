package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationFeedback;
import com.petcare.platform.ai.domain.RecommendationPreference;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import com.petcare.platform.ai.dto.Recommendation;
import com.petcare.platform.ai.repository.RecommendationFeedbackRepository;
import com.petcare.platform.ai.repository.RecommendationPreferenceRepository;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.Saved;
import com.petcare.platform.ai.service.RecommendationFeedbackService.*;
import com.petcare.platform.ai.service.RecommendationTrackingService.Generation;
import com.petcare.platform.integration.IntegrationTestBase;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.*;
import static com.petcare.platform.ai.domain.RecommendationTracking.RankingMode.*;
import static com.petcare.platform.ai.service.PreferenceCalculator.DEFAULT_ALPHA;
import static com.petcare.platform.ai.service.RecommendationFeedbackService.Failure.*;
import static com.petcare.platform.ai.service.TrackingFixtures.*;
import static java.time.temporal.ChronoUnit.MICROS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;

@TestPropertySource(properties = "AI_RECOMMENDATION_V2_ENABLED=true")
@Timeout(45)
class RecommendationFeedbackServiceIntegrationTest extends IntegrationTestBase {
    @Autowired private RecommendationTrackingService tracking;
    @Autowired private RecommendationTrackingRepository requests;
    @Autowired private RecommendationFeedbackService service;
    @Autowired private PlatformTransactionManager manager;
    @Autowired private Flyway flyway;
    @SpyBean private RecommendationProperties properties;
    @SpyBean private RecommendationPreferenceRepository preferences;
    @SpyBean private RecommendationFeedbackRepository feedback;
    @MockBean private Clock clock;

    private static final Weights FIRST = weights("0.625", "0.225", "0.15");
    private final AtomicReference<Instant> now = new AtomicReference<>();
    private TransactionTemplate tx;
    private UUID customer;
    private UUID pet;

    private record Choice(UUID owner, UUID pet, UUID rec, UUID option) {}

    @BeforeEach
    void fixture() {
        tx = new TransactionTemplate(manager);
        tx.setTimeout(30);
        customer = owner();
        pet = pet(customer);
        when(clock.instant()).thenAnswer(call -> {
            var fixed = now.get();
            return fixed != null ? fixed : jdbc.queryForObject("SELECT clock_timestamp()", OffsetDateTime.class).toInstant();
        });
    }

    private UUID owner() {
        return jdbc.queryForObject("""
                INSERT INTO users(email, password, full_name)
                VALUES (gen_random_uuid() || '@example.invalid', 'test', 'Test') RETURNING id
                """, UUID.class);
    }

    private UUID pet(UUID owner) {
        return jdbc.queryForObject("INSERT INTO pets(owner_id, name, species) VALUES (?, 'Cat', 'CAT') RETURNING id",
                UUID.class, owner);
    }

    private static Weights weights(String price, String duration, String history) {
        return new Weights(new BigDecimal(price), new BigDecimal(duration), new BigDecimal(history));
    }

    private Saved offer(UUID owner, UUID petId, RankingMode mode) {
        var priority = mode == EXPLICIT_PRIORITY ? LOW_PRICE : null;
        var input = new Recommendation.Request(petId, List.of(BATH), BigDecimal.valueOf(200000), 90);
        var identity = RecommendationRequestIdentity.direct(owner, null, input, priority);
        var g = generation(identity, 3);
        var version = mode == ADAPTIVE || mode == EXPLICIT_PRIORITY
                ? ModelVersion.ADAPTIVE_V2 : ModelVersion.KNOWLEDGE_BASED_V1;
        var ranking = new Ranking(version, mode, priority, mode == COLD_START ? Weights.defaults() : g.ranking().weights(), 0);
        return tracking.recordGeneratedAndOffered(new Generation(identity, ranking, g.needs(), g.baselinePrice(),
                g.baselineDurationMinutes(), g.candidateCount(), g.minPrice(), g.minDuration(), g.plans(), g.message()),
                List.of(3, 1));
    }

    private Choice choice(Saved saved) {
        var r = saved.request();
        return new Choice(r.customerId(), r.petId(), r.recommendationId(), saved.options().getLast().optionId());
    }

    private Choice select(Saved saved) {
        var c = choice(saved);
        tracking.recordDirectSelection(c.owner, c.rec, c.option);
        return c;
    }

    private Choice selected() {
        return select(offer(customer, pet, ADAPTIVE));
    }

    private Instant selectedAt(Choice c) {
        return requests.findSelected(c.owner, c.rec).orElseThrow().exposure().selectedAt();
    }

    private FeedbackResult submit(Choice c, Criterion... reasons) {
        return service.submitFeedback(c.owner, c.rec, c.option, List.of(reasons));
    }

    private RecommendationPreference profile(Choice c) {
        return preferences.findByCustomerAndPet(c.owner, c.pet).orElseThrow();
    }

    private RecommendationFeedback stored(Choice c) {
        return feedback.findByRecommendationId(c.owner, c.rec).orElseThrow();
    }

    private static void rejected(ThrowingCallable call, Failure failure) {
        assertThatExceptionOfType(FeedbackException.class).isThrownBy(call)
                .extracting(FeedbackException::failure).isEqualTo(failure);
    }

    private void noLearning() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_feedback", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_preferences", Integer.class)).isZero();
    }

    // Read in actual committed revision order, independent of caller scheduling.
    private List<RecommendationFeedback> history(Choice c, int count) {
        var ids = jdbc.queryForList("""
                SELECT recommendation_id FROM recommendation_feedback
                WHERE customer_id = ? AND pet_id = ? ORDER BY profile_revision
                """, UUID.class, c.owner, c.pet);
        assertThat(ids).hasSize(count).doesNotHaveDuplicates();
        var rows = new ArrayList<RecommendationFeedback>();
        var before = Weights.defaults();
        for (var id : ids) {
            var row = feedback.findByRecommendationId(c.owner, id).orElseThrow();
            assertThat(row.profileRevision()).isEqualTo(rows.size() + 1L);
            assertThat(row.beforeWeights()).isEqualTo(before);
            assertThat(row.alpha()).isEqualByComparingTo("0.1");
            assertThat(row.afterWeights()).isEqualTo(PreferenceCalculator.update(before, row.reasons(), DEFAULT_ALPHA));
            rows.add(row);
            before = row.afterWeights();
        }
        var current = profile(c);
        assertThat(current.feedbackCount()).isEqualTo(count);
        assertThat(current.weights()).isEqualTo(before);
        return rows;
    }

    @Test
    void firstColdStartWithoutDisplayPreservesTrackingBookingAndPayment() {
        assertThat(AopUtils.isAopProxy(service)).isTrue();
        assertThat(AopUtils.isAopProxy(tracking)).isTrue();
        assertThat(manager).isInstanceOf(JpaTransactionManager.class);
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("47");
        flyway.validate();
        assertThat(properties.adaptiveEnabled()).isTrue();
        assertThat(jdbc.queryForObject("SHOW transaction_isolation", String.class)).isEqualTo("read committed");
        var booking = jdbc.queryForObject("""
                INSERT INTO bookings(customer_id, pet_id, total_amount, payment_status, payment_method)
                VALUES (?, ?, 150000, 'PARTIALLY_PAID', 'ONLINE') RETURNING id
                """, UUID.class, customer, pet);
        jdbc.update("""
                INSERT INTO booking_payment_receipts(reference, booking_id, received_amount)
                VALUES ('fixture', ?, 50000)
                """, booking);
        var bookings = jdbc.queryForList("SELECT * FROM bookings");
        var receipts = jdbc.queryForList("SELECT * FROM booking_payment_receipts");
        var c = select(offer(customer, pet, COLD_START));
        var request = requests.findById(customer, c.rec).orElseThrow();
        var options = requests.findOptions(customer, c.rec);
        assertThat(request.ranking().modelVersion()).isEqualTo(ModelVersion.KNOWLEDGE_BASED_V1);
        assertThat(options.getLast().exposure().displayedAt()).isNull();
        noLearning();
        now.set(selectedAt(c));
        var result = submit(c, LOW_PRICE);
        var row = stored(c);
        assertThat(result).isEqualTo(new FeedbackResult(row, false));
        assertThat(row.createdAt()).isEqualTo(now.get());
        assertThat(row.optionId()).isEqualTo(c.option);
        assertThat(row.afterWeights()).isEqualTo(FIRST);
        assertThat(history(c, 1)).containsExactly(row);
        assertThat(requests.findById(customer, c.rec)).contains(request);
        assertThat(requests.findOptions(customer, c.rec)).isEqualTo(options);
        assertThat(jdbc.queryForList("SELECT * FROM bookings")).isEqualTo(bookings);
        assertThat(jdbc.queryForList("SELECT * FROM booking_payment_receipts")).isEqualTo(receipts);
        assertThat(jdbc.queryForList("SELECT * FROM booking_payment_refunds")).isEmpty();
    }

    @Test
    void fourRevisionsUseCurrentProfileEvenForEarlierExplicitPriority() {
        var earlier = offer(customer, pet, EXPLICIT_PRIORITY);
        var first = selected();
        submit(first, LOW_PRICE);
        submit(selected(), LOW_PRICE);
        var latest = profile(first);
        var c = select(earlier);
        var ranking = requests.findById(customer, c.rec).orElseThrow().ranking();
        assertThat(ranking.priority()).isEqualTo(LOW_PRICE);
        assertThat(ranking.weights()).isNotEqualTo(latest.weights());
        submit(c, SHORT_DURATION);
        assertThat(stored(c).beforeWeights()).isEqualTo(latest.weights());
        assertThat(stored(c).reasons()).containsExactly(SHORT_DURATION);
        submit(selected(), FAMILIAR_SERVICE);
        assertThat(history(c, 4)).extracting(RecommendationFeedback::afterWeights).containsExactly(
                FIRST, weights("0.6625", "0.2025", "0.135"), weights("0.59625", "0.28225", "0.1215"),
                weights("0.536625", "0.254025", "0.209350"));
    }

    @Test
    void retriesAndConflictsPreserveOriginalEvenAfterProfileAdvancesExpiryAndDisable() {
        var saved = offer(customer, pet, ADAPTIVE);
        var c = select(saved);
        var next = selected();
        var pending = selected();
        var first = submit(c, SHORT_DURATION, LOW_PRICE, SHORT_DURATION);
        var original = stored(c);
        assertThat(original.reasons()).containsExactly(LOW_PRICE, SHORT_DURATION);
        assertThat(original.afterWeights()).isEqualTo(weights("0.575", "0.275", "0.15"));
        assertThat(first).isEqualTo(new FeedbackResult(original, false));
        var retry = new FeedbackResult(original, true);
        var before = profile(c);
        assertThat(submit(c, LOW_PRICE, SHORT_DURATION)).isEqualTo(retry);
        assertThat(profile(c)).isEqualTo(before);
        submit(next, FAMILIAR_SERVICE);
        var current = profile(c);
        rejected(() -> submit(c, LOW_PRICE), FEEDBACK_CONFLICT);
        rejected(() -> service.submitFeedback(customer, c.rec, saved.options().getFirst().optionId(), original.reasons()),
                FEEDBACK_CONFLICT);
        now.set(selectedAt(c).plusSeconds(86401));
        assertThat(submit(c, SHORT_DURATION, LOW_PRICE)).isEqualTo(retry);
        now.set(selectedAt(pending));
        doReturn(false).when(properties).adaptiveEnabled();
        assertThat(submit(c, SHORT_DURATION, LOW_PRICE, LOW_PRICE)).isEqualTo(retry);
        rejected(() -> submit(pending, LOW_PRICE), ADAPTIVE_DISABLED);
        assertThat(feedback.findByRecommendationId(customer, pending.rec)).isEmpty();
        assertThat(stored(c)).isEqualTo(original);
        assertThat(profile(c)).isEqualTo(current);
        history(c, 2);
    }

    @ParameterizedTest
    @EnumSource(value = RankingMode.class, names = {"MIXED_V1", "FEATURE_DISABLED", "INVALID_PROFILE"})
    void ineligibleRankingCannotInitialize(RankingMode mode) {
        var c = select(offer(customer, pet, mode));
        rejected(() -> submit(c, LOW_PRICE), FEEDBACK_NOT_ELIGIBLE);
        noLearning();
    }

    @Test
    void onlySelectedOptionInScopeIsEligible() {
        var saved = offer(customer, pet, ADAPTIVE);
        var c = choice(saved);
        var other = selected();
        tracking.recordDisplayed(customer, c.rec, c.option);
        rejected(() -> submit(c, LOW_PRICE), OPTION_NOT_SELECTED);
        rejected(() -> service.submitFeedback(customer, c.rec, other.option, List.of(LOW_PRICE)), OPTION_NOT_FOUND);
        rejected(() -> service.submitFeedback(customer, c.rec, saved.options().getLast().planId(), List.of(LOW_PRICE)),
                OPTION_NOT_FOUND);
        rejected(() -> service.submitFeedback(customer, c.rec, saved.options().get(1).optionId(), List.of(LOW_PRICE)),
                OPTION_NOT_SELECTED);
        tracking.recordDirectSelection(customer, c.rec, saved.options().getFirst().optionId());
        rejected(() -> submit(c, LOW_PRICE), OPTION_NOT_SELECTED);
        rejected(() -> submit(other), INVALID_FEEDBACK);
        noLearning();
    }

    @Test
    void foreignCustomerCannotReadOrChangeAnotherHistory() {
        var other = owner();
        var c = selected();
        var theirs = select(offer(other, pet(other), ADAPTIVE));
        submit(c, LOW_PRICE);
        rejected(() -> service.submitFeedback(other, c.rec, c.option, List.of(LOW_PRICE)), RECOMMENDATION_NOT_FOUND);
        submit(theirs, SHORT_DURATION);
        assertThat(history(c, 1).getFirst().afterWeights()).isEqualTo(FIRST);
        assertThat(history(theirs, 1).getFirst().afterWeights()).isEqualTo(weights("0.525", "0.325", "0.15"));
        assertThat(preferences.findByCustomerAndPet(other, pet)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = Source.class, names = {"CHAT_RULE", "CHAT_AGENT"})
    void chatRequiresSelectionPersistedByPlanFixture(Source source) {
        var c = choice(offer(customer, pet, ADAPTIVE));
        var chat = jdbc.queryForObject("""
                INSERT INTO booking_chat_sessions(id, customer_id, expires_at)
                VALUES (gen_random_uuid(), ?, now() + interval '1 hour') RETURNING id
                """, UUID.class, customer);
        jdbc.update("UPDATE recommendation_requests SET source = ?, conversation_id = ? WHERE id = ?",
                source.name(), chat, c.rec);
        rejected(() -> submit(c, LOW_PRICE), OPTION_NOT_SELECTED);
        assertThat(requests.findSelected(customer, c.rec)).isEmpty();
        noLearning();
        // Stand in for the future PLAN write only. Direct selection remains forbidden for Chat.
        assertThat(requests.markSelected(customer, c.rec, c.option))
                .isEqualTo(RecommendationTrackingRepository.Change.APPLIED);
        var chosen = requests.findSelected(customer, c.rec);
        assertThat(submit(c, LOW_PRICE).duplicate()).isFalse();
        assertThat(requests.findSelected(customer, c.rec)).isEqualTo(chosen);
        history(c, 1);
    }

    @Test
    void timeBoundsUseStoredSelectionAndServerMicroseconds() {
        var c = selected();
        jdbc.update("UPDATE recommendation_requests SET generated_at = now() - interval '2 days' WHERE id = ?", c.rec);
        var selected = selectedAt(c);
        var deadline = selected.plusSeconds(86400);
        now.set(selected.minus(1, MICROS));
        rejected(() -> submit(c, LOW_PRICE), FEEDBACK_NOT_ELIGIBLE);
        now.set(deadline);
        rejected(() -> submit(c, LOW_PRICE), FEEDBACK_EXPIRED);
        now.set(deadline.plus(1, MICROS));
        rejected(() -> submit(c, LOW_PRICE), FEEDBACK_EXPIRED);
        noLearning();
        now.set(deadline.minusNanos(1));
        submit(c, LOW_PRICE);
        assertThat(stored(c).createdAt()).isEqualTo(deadline.minus(1, MICROS));
        history(c, 1);
    }

    @Test
    void failedInsertRollsBackInitialization() {
        var c = selected();
        // Configure the spy behind MANDATORY. The service still calls through the transaction proxy.
        RecommendationFeedbackRepository target = AopTestUtils.getUltimateTargetObject(feedback);
        doAnswer(call -> {
            assertThat(profile(c).feedbackCount()).isZero();
            throw new DataAccessResourceFailureException("Injected insert failure");
        }).when(target).insertIfAbsent(any());
        assertThatThrownBy(() -> submit(c, LOW_PRICE)).isInstanceOf(DataAccessResourceFailureException.class);
        noLearning();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedUpdateUndoesRealInsertAndPreservesPreviousState(boolean existing) {
        var c = selected();
        if (existing) submit(selected(), SHORT_DURATION);
        var previous = preferences.findByCustomerAndPet(customer, pet);
        RecommendationPreferenceRepository target = AopTestUtils.getUltimateTargetObject(preferences);
        doAnswer(call -> {
            assertThat(stored(c).profileRevision()).isEqualTo(existing ? 2 : 1);
            throw new DataAccessResourceFailureException("Injected update failure");
        }).when(target).updateWeights(eq(customer), eq(pet), anyLong(), any());
        assertThatThrownBy(() -> submit(c, LOW_PRICE)).isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(feedback.findByRecommendationId(customer, c.rec)).isEmpty();
        assertThat(preferences.findByCustomerAndPet(customer, pet)).isEqualTo(previous);
        if (existing) history(c, 1);
        else noLearning();
    }

    @Test
    void rollbackOfParentRemovesBothWrites() {
        var c = selected();
        tx.executeWithoutResult(status -> {
            submit(c, LOW_PRICE);
            history(c, 1);
            status.setRollbackOnly();
        });
        noLearning();
    }

    @Test
    void missedInitialReadStillUsesPostgresDuplicateWithoutUpdating() {
        var c = selected();
        var original = submit(c, LOW_PRICE).feedback();
        var before = profile(c);
        // Hide just the first lookup. INSERT ON CONFLICT and the repository re-read run against PostgreSQL.
        doReturn(Optional.empty()).doCallRealMethod().when(feedback).findByRecommendationId(customer, c.rec);
        assertThat(submit(c, LOW_PRICE)).isEqualTo(new FeedbackResult(original, true));
        assertThat(profile(c)).isEqualTo(before);
        assertThat(history(c, 1)).containsExactly(original);
    }

    @Test
    void sixteenIndependentSelectionsLearnFromPriceThenDuration() {
        var ids = new ArrayList<UUID>();
        Choice last = null;
        for (int i = 1; i <= 16; i++) {
            var saved = offer(customer, pet, i == 1 ? COLD_START : ADAPTIVE);
            var c = choice(saved);
            ids.add(c.rec);
            if (i % 2 == 0) tracking.recordDisplayed(customer, c.rec, c.option);
            select(saved);
            var result = submit(c, i <= 10 ? LOW_PRICE : SHORT_DURATION);
            assertThat(result.duplicate()).isFalse();
            last = c;
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_requests", Integer.class)).isEqualTo(16);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_feedback", Integer.class)).isEqualTo(16);
        var rows = history(last, 16);
        assertThat(rows).extracting(RecommendationFeedback::recommendationId).containsExactlyElementsOf(ids);
        for (var row : rows) {
            var w = row.afterWeights();
            assertThat(row.reasons()).containsExactly(row.profileRevision() <= 10 ? LOW_PRICE : SHORT_DURATION);
            if (row.profileRevision() <= 15) assertThat(w.wPrice()).isGreaterThan(w.wDuration());
            else assertThat(w.wDuration()).isGreaterThan(w.wPrice());
            // Synthetic, identifier-free PostgreSQL results for the step 2.5 report.
            System.out.printf("EMA16 %d %s %s %s %s%n", row.profileRevision(), row.reasons().getFirst(),
                    w.wPrice().toPlainString(), w.wDuration().toPlainString(), w.wHistory().toPlainString());
        }
        assertThat(profile(last).weights()).isEqualTo(weights("0.454231825464506625",
                "0.514884504721296025", "0.030883669814197350"));
    }

    @Test
    @Timeout(180)
    void verySmallWeightsRoundTripAfterLongSeries() {
        var expected = Weights.defaults();
        Choice last = null;
        for (int i = 0; i < 800; i++) {
            last = selected();
            submit(last, LOW_PRICE);
            expected = PreferenceCalculator.update(expected, List.of(LOW_PRICE), DEFAULT_ALPHA);
        }
        assertThat(expected.wHistory()).isPositive().isLessThan(new BigDecimal("1e-36"));
        assertThat(profile(last).feedbackCount()).isEqualTo(800);
        assertThat(profile(last).weights()).isEqualTo(expected);
        assertThat(stored(last).afterWeights()).isEqualTo(expected);
    }

    @Test
    void simultaneousIdenticalSubmissionsApplyOnce() throws Exception {
        var c = selected();
        var results = compete(() -> submit(c, LOW_PRICE), () -> submit(c, LOW_PRICE));
        var row = history(c, 1).getFirst();
        assertThat(row.afterWeights()).isEqualTo(FIRST);
        assertThat(results).containsExactlyInAnyOrder(new Attempt(new FeedbackResult(row, false), null),
                new Attempt(new FeedbackResult(row, true), null));
    }

    @Test
    void simultaneousDifferentReasonsKeepOnlyWinner() throws Exception {
        var c = selected();
        var results = compete(() -> submit(c, LOW_PRICE), () -> submit(c, SHORT_DURATION));
        var row = history(c, 1).getFirst();
        assertThat(results).containsExactlyInAnyOrder(new Attempt(new FeedbackResult(row, false), null),
                new Attempt(null, FEEDBACK_CONFLICT));
        assertThat(row.reasons()).containsExactly(results.getFirst().result != null ? LOW_PRICE : SHORT_DURATION);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void concurrentRecommendationsSerializeByActualProfileRevision(boolean existing) throws Exception {
        var a = selected();
        var b = selected();
        if (existing) tx.executeWithoutResult(status -> preferences.getOrCreateForUpdate(customer, pet));
        var results = compete(() -> submit(a, LOW_PRICE), () -> submit(b, SHORT_DURATION));
        var rows = history(a, 2);
        assertThat(results).containsExactlyInAnyOrder(new Attempt(new FeedbackResult(rows.getFirst(), false), null),
                new Attempt(new FeedbackResult(rows.getLast(), false), null));
        assertThat(stored(a).reasons()).containsExactly(LOW_PRICE);
        assertThat(stored(b).reasons()).containsExactly(SHORT_DURATION);
    }

    private record Attempt(FeedbackResult result, Failure failure) {}

    private int pid() {
        return jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
    }

    private void assertBlocked(int holder, int waiter) {
        assertThat(waiter).isNotEqualTo(holder);
        await().atMost(10, SECONDS).until(() ->
                jdbc.queryForObject("SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, holder, waiter));
    }

    // Both workers enter independent transactions before either may submit.
    private List<Attempt> compete(Supplier<FeedbackResult> a, Supplier<FeedbackResult> b) throws Exception {
        var left = new CompletableFuture<Integer>();
        var right = new CompletableFuture<Integer>();
        var first = new AtomicBoolean(true);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var one = pool.submit(() -> attempt(a, left, right, first));
            var two = pool.submit(() -> attempt(b, right, left, first));
            return List.of(one.get(25, SECONDS), two.get(25, SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private Attempt attempt(Supplier<FeedbackResult> call, CompletableFuture<Integer> self,
                            CompletableFuture<Integer> peer, AtomicBoolean first) {
        try {
            var result = tx.execute(status -> {
                int me = pid();
                self.complete(me);
                int other = peer.orTimeout(10, SECONDS).join();
                var response = call.get();
                if (first.compareAndSet(true, false)) assertBlocked(me, other);
                return response;
            });
            return new Attempt(result, null);
        } catch (FeedbackException e) {
            return new Attempt(null, e.failure());
        }
    }

    @Test
    void siblingCommitsWhileFirstPetRemainsLocked() throws Exception {
        var a = selected();
        var b = select(offer(customer, pet(customer), ADAPTIVE));
        var result = whileHolding(status -> assertThat(submit(a, LOW_PRICE).duplicate()).isFalse(),
                () -> submit(b, SHORT_DURATION), null);
        assertThat(result.duplicate()).isFalse();
        assertThat(history(a, 1).getFirst().afterWeights()).isEqualTo(FIRST);
        assertThat(history(b, 1).getFirst().afterWeights()).isEqualTo(weights("0.525", "0.325", "0.15"));
    }

    private int deactivate() {
        return jdbc.update("UPDATE pets SET is_active = false WHERE id = ?", pet);
    }

    @Test
    void deactivationFirstRejectsWaitingFeedback() {
        var c = selected();
        rejected(() -> whileHolding(status -> assertThat(deactivate()).isOne(), () -> submit(c, LOW_PRICE),
                () -> assertThat(profileCount()).isZero()), PET_UNAVAILABLE);
        rejected(() -> submit(c, LOW_PRICE), PET_UNAVAILABLE);
        noLearning();
    }

    @Test
    void feedbackFirstDelaysDeactivationUntilCommitAndBlocksRetry() throws Exception {
        var c = selected();
        var changed = whileHolding(status -> assertThat(submit(c, LOW_PRICE).duplicate()).isFalse(),
                this::deactivate, () -> assertThat(profileCount()).isOne());
        assertThat(changed).isOne();
        rejected(() -> submit(c, LOW_PRICE), PET_UNAVAILABLE);
        assertThat(history(c, 1).getFirst().afterWeights()).isEqualTo(FIRST);
    }

    private int profileCount() {
        return jdbc.queryForObject("SELECT count(*) FROM recommendation_preferences", Integer.class);
    }

    @ParameterizedTest
    @EnumSource(WaitAt.class)
    void expiresWhilePostgresConfirmsLockWait(WaitAt point) {
        var c = selected();
        var deadline = selectedAt(c).plusSeconds(86400);
        now.set(deadline.minus(1, MICROS));
        if (point == WaitAt.PROFILE) tx.executeWithoutResult(status -> preferences.getOrCreateForUpdate(customer, pet));
        var before = preferences.findByCustomerAndPet(customer, pet);
        rejected(() -> whileHolding(status -> {
            switch (point) {
                case REQUEST -> requests.findForUpdate(customer, c.rec).orElseThrow();
                case PROFILE -> preferences.findForUpdate(customer, pet).orElseThrow();
                case INITIALIZATION -> {
                    // After rollback the waiter can insert its own new profile, which expiry must undo.
                    preferences.getOrCreateForUpdate(customer, pet);
                    status.setRollbackOnly();
                }
            }
        }, () -> submit(c, LOW_PRICE), () -> now.set(deadline)), FEEDBACK_EXPIRED);
        assertThat(preferences.findByCustomerAndPet(customer, pet)).isEqualTo(before);
        assertThat(feedback.findByRecommendationId(customer, c.rec)).isEmpty();
    }

    private enum WaitAt { REQUEST, PROFILE, INITIALIZATION }

    // A null callback requires the second transaction to commit before the holder releases its locks.
    private <T> T whileHolding(Consumer<TransactionStatus> hold, Supplier<T> call, Runnable onBlocked) throws Exception {
        var ready = new CountDownLatch(1);
        var waiter = new CompletableFuture<Integer>();
        var pool = Executors.newSingleThreadExecutor();
        try {
            var other = pool.submit(() -> {
                assertThat(ready.await(10, SECONDS)).isTrue();
                return tx.execute(status -> {
                    waiter.complete(pid());
                    return call.get();
                });
            });
            tx.executeWithoutResult(status -> {
                int holder = pid();
                hold.accept(status);
                ready.countDown();
                int peer = waiter.orTimeout(10, SECONDS).join();
                assertThat(peer).isNotEqualTo(holder);
                if (onBlocked == null) {
                    await().atMost(10, SECONDS).until(other::isDone);
                } else {
                    assertBlocked(holder, peer);
                    onBlocked.run();
                }
            });
            return other.get(10, SECONDS);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof FeedbackException failure) throw failure;
            throw e;
        } finally {
            ready.countDown();
            pool.shutdownNow();
        }
    }
}
