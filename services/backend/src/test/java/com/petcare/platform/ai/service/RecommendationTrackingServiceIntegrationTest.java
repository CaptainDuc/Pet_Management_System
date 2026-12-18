package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationTracking.Option;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.RequestConflictException;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.Saved;
import com.petcare.platform.ai.service.RecommendationTrackingService.Generation;
import com.petcare.platform.ai.service.RecommendationTrackingService.OfferException;
import com.petcare.platform.integration.IntegrationTestBase;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static com.petcare.platform.ai.repository.RecommendationTrackingRepository.Change.*;
import static com.petcare.platform.ai.service.TrackingFixtures.*;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;

@Timeout(45)
class RecommendationTrackingServiceIntegrationTest extends IntegrationTestBase {
    @Autowired private RecommendationTrackingService service;
    @Autowired private PlatformTransactionManager manager;
    @Autowired private Flyway flyway;
    @SpyBean private RecommendationTrackingRepository repository;

    private UUID customer;
    private UUID pet;
    private RecommendationRequestIdentity identity;
    private TransactionTemplate tx;

    @BeforeEach
    void fixtures() {
        tx = new TransactionTemplate(manager);
        tx.setTimeout(30);
        customer = user();
        pet = pet(customer);
        identity = identity(customer, pet, "shared", 200000, 90);
    }

    private UUID user() {
        return jdbc.queryForObject("""
                INSERT INTO users(email, password, full_name)
                VALUES (gen_random_uuid() || '@example.invalid', 'test', 'Test') RETURNING id
                """, UUID.class);
    }

    private UUID pet(UUID owner) {
        return jdbc.queryForObject("INSERT INTO pets(owner_id, name, species) VALUES (?, 'Cat', 'CAT') RETURNING id",
                UUID.class, owner);
    }

    private static List<UUID> ids(Saved saved) {
        return saved.options().stream().map(Option::optionId).toList();
    }

    private void counts(int requests, int options) {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_requests", Integer.class)).isEqualTo(requests);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_options", Integer.class)).isEqualTo(options);
    }

    private void persisted(Saved saved) {
        var r = saved.request();
        assertThat(repository.findByKey(r.customerId(), r.requestKey(), r.callNo())).contains(r);
        assertThat(repository.findOptions(r.customerId(), r.recommendationId())).isEqualTo(saved.options());
    }

    @Test
    void atomicOfferRoundTripsWithApplicationTransactionManager() {
        assertThat(AopUtils.isAopProxy(service)).isTrue();
        assertThat(manager).isInstanceOf(JpaTransactionManager.class);
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("47");
        flyway.validate();
        var g = generation(identity, 5);
        assertThat(service.findExisting(identity)).isEmpty();
        counts(0, 0);
        var saved = service.recordGeneratedAndOffered(g, List.of(3, 1));
        assertThat(saved.created()).isTrue();
        counts(1, 3);
        persisted(saved);
        var r = saved.request();
        assertThat(r.candidates().candidateCount()).isEqualTo(5);
        assertThat(r.candidates().minPrice()).isEqualByComparingTo("80000");
        assertThat(r.candidates().minDuration()).isEqualTo(40);
        assertThat(r.candidates().baselinePrice()).isEqualByComparingTo(g.baselinePrice());
        assertThat(r.ranking()).isEqualTo(g.ranking());
        assertThat(r.ranking().weights().wPrice()).isEqualTo(WEIGHT);
        assertThat(r.generatedAt().getNano() % 1000).isZero();
        assertThat(r.engineSnapshot().at("/recommendations/0/rawScore").decimalValue()).isEqualTo(RAW);
        assertThat(saved.options()).extracting(o -> o.exposure().generatedRank()).containsExactly(1, 2, 3);
        assertThat(saved.options()).extracting(o -> o.exposure().offeredRank()).containsExactly(2, null, 1);
        assertThat(repository.findOffered(customer, r.recommendationId())).extracting(Option::optionId)
                .containsExactly(ids(saved).get(2), ids(saved).getFirst());
        for (int i = 0; i < saved.options().size(); i++) {
            var option = saved.options().get(i);
            var plan = g.plans().get(i);
            assertThat(option.exposure().displayedAt()).isNull();
            assertThat(option.exposure().selectedAt()).isNull();
            assertThat(option.scores().featureDuration()).isEqualTo(FEATURE);
            assertThat(option.scores().rawScore()).isEqualTo(RAW);
            assertThat(option.scores().componentScores()).isEqualTo(plan.scores().componentScores());
            assertThat(option.itemsSnapshot().at("/0/name").asText()).isEqualTo(plan.items().getFirst().name());
            assertThat(option.reasons()).isEqualTo(plan.reasons());
            assertThat(option.extraServices()).isEqualTo(plan.extraServices());
        }
    }

    @Test
    void zeroCandidatesAndEmptyOfferPersistNoOptions() {
        var none = identity(customer, pet, "zero", 0, 90);
        var saved = service.recordGeneratedAndOffered(generation(none, 0), List.of());
        persisted(saved);
        assertThat(saved.options()).isEmpty();
        assertThat(saved.request().candidates().minDuration()).isNull();
        assertThat(saved.request().candidates().minPrice()).isNull();
        assertThat(service.findExisting(none)).contains(new Saved(saved.request(), List.of(), false));
        counts(1, 0);
    }

    @Test
    void emptyOfferIsNotFinalButNonemptyOrderIsFinal() {
        var saved = service.recordGenerated(generation(identity, 3));
        var id = saved.request().recommendationId();
        var order = ids(saved).reversed();
        assertThat(service.markOffered(customer, id, List.of())).isEqualTo(RETRY);
        assertThat(repository.findOffered(customer, id)).isEmpty();
        assertThat(service.markOffered(customer, id, order)).isEqualTo(APPLIED);
        assertThat(service.markOffered(customer, id, order)).isEqualTo(RETRY);
        assertThatExceptionOfType(OfferException.class).isThrownBy(() -> service.markOffered(customer, id, ids(saved)))
                .extracting(OfferException::change).isEqualTo(CONFLICT);
        assertThat(repository.findOffered(customer, id)).extracting(Option::optionId).isEqualTo(order);
        assertThat(repository.findOptions(customer, id)).extracting(Option::optionId).isEqualTo(ids(saved));
    }

    @Test
    void retryKeepsSnapshotsIdsWeightsAndExistingInteractions() {
        var saved = service.recordGeneratedAndOffered(generation(identity, 5), List.of(3, 1));
        var id = saved.request().recommendationId();
        var chosen = ids(saved).getLast();
        // Seed interactions through the existing repository only.
        assertThat(repository.markDisplayed(customer, id, chosen)).isEqualTo(APPLIED);
        assertThat(repository.markSelected(customer, id, chosen)).isEqualTo(APPLIED);
        var original = new Saved(saved.request(), repository.findOptions(customer, id), false);
        assertThat(original.options().getLast().exposure().displayedAt()).isNotNull();
        assertThat(original.options().getLast().exposure().selectedAt()).isNotNull();
        var retry = identity(customer, pet, "shared", 200000, 90);
        assertThat(service.findExisting(retry)).contains(original);
        assertThat(service.recordGeneratedAndOffered(generation(retry, 2, true), List.of(2))).isEqualTo(original);
        assertThat(service.recordGenerated(generation(retry, 5))).isEqualTo(original);
        persisted(original);
        counts(1, 3);
    }

    @Test
    void differentHashCannotReplaceRequest() {
        var saved = service.recordGeneratedAndOffered(generation(identity, 3), List.of(1, 3));
        var other = identity(customer, pet, "shared", 180000, 90);
        assertThatThrownBy(() -> service.findExisting(other)).isInstanceOf(RequestConflictException.class);
        assertThatThrownBy(() -> service.recordGeneratedAndOffered(generation(other, 2), List.of(2)))
                .isInstanceOf(RequestConflictException.class);
        persisted(saved);
        counts(1, 3);
    }

    @Test
    void twoCustomersAndForeignOptionsStayIsolated() {
        var first = service.recordGenerated(generation(identity, 3));
        var other = user();
        assertThat(service.findExisting(identity(other, pet, "shared", 200000, 90))).isEmpty();
        var theirs = identity(other, pet(other), "shared", 200000, 90);
        var second = service.recordGenerated(generation(theirs, 1));
        assertThat(second.request().requestKey()).isEqualTo(first.request().requestKey());
        assertThat(second.request().recommendationId()).isNotEqualTo(first.request().recommendationId());
        assertThat(second.options().getFirst().planId()).isEqualTo(first.options().getFirst().planId());
        assertThat(ids(first)).doesNotContainAnyElementsOf(ids(second));
        var id = first.request().recommendationId();
        assertThatExceptionOfType(OfferException.class).isThrownBy(() -> service.markOffered(other, id, ids(first)))
                .extracting(OfferException::change).isEqualTo(NOT_FOUND);
        assertThatExceptionOfType(OfferException.class).isThrownBy(() -> service.markOffered(customer, id, ids(second)))
                .extracting(OfferException::change).isEqualTo(NOT_FOUND);
        assertThatExceptionOfType(OfferException.class).isThrownBy(() -> service.markOffered(customer, id, List.of(UUID.randomUUID())))
                .extracting(OfferException::change).isEqualTo(NOT_FOUND);
        var next = service.recordGenerated(generation(identity(customer, pet, "next", 200000, 90), 1));
        assertThatExceptionOfType(OfferException.class).isThrownBy(() -> service.markOffered(customer, id, ids(next)))
                .extracting(OfferException::change).isEqualTo(NOT_FOUND);
        persisted(first);
        persisted(second);
        persisted(next);
        counts(3, 5);
    }

    @Test
    void offerFailureAfterRealInsertRollsBackRequestAndOptions() {
        // Only this offer result is injected. The INSERTs and transaction are real.
        doAnswer(call -> {
            counts(1, 3);
            var options = repository.findOptions(customer, call.getArgument(1));
            assertThat(options).hasSize(3).allSatisfy(o -> assertThat(o.exposure().offeredRank()).isNull());
            return CONFLICT;
        }).when(repository).markOffered(eq(customer), any(), anyList());
        assertThatExceptionOfType(OfferException.class).isThrownBy(() ->
                service.recordGeneratedAndOffered(generation(identity, 3), List.of(1, 2)))
                .extracting(OfferException::change).isEqualTo(CONFLICT);
        counts(0, 0);
        assertThat(service.findExisting(identity)).isEmpty();
    }

    @Test
    void callerRollbackUndoesBothAtomicAndSplitWrites() {
        tx.executeWithoutResult(status -> {
            var saved = service.recordGeneratedAndOffered(generation(identity, 2), List.of(2, 1));
            persisted(saved);
            var next = identity(customer, pet, "next", 200000, 90);
            var split = service.recordGenerated(generation(next, 1));
            assertThat(service.markOffered(customer, split.request().recommendationId(), ids(split))).isEqualTo(APPLIED);
            counts(2, 3);
            status.setRollbackOnly();
        });
        counts(0, 0);
    }

    @Test
    void identicalConcurrentGenerationsReturnOneGraph() throws Exception {
        race(generation(identity, 5), List.of(3, 1), false);
    }

    @Test
    void concurrentDifferentHashConflictsAfterWaitingForCommit() throws Exception {
        var different = identity(customer, pet, "shared", 180000, 90);
        race(generation(different, 2, true), List.of(1), true);
    }

    @Test
    void concurrentChangedEngineOutputCannotMixSnapshotsOrOffers() throws Exception {
        race(generation(identity, 2, true), List.of(2), false);
    }

    // Keep A uncommitted until PostgreSQL reports B blocked on A after both observed NEW.
    private void race(Generation contender, List<Integer> offer, boolean conflict) throws Exception {
        var inserted = new CountDownLatch(1);
        var waitingPid = new CompletableFuture<Integer>();
        var pool = Executors.newSingleThreadExecutor();
        try {
            var second = pool.submit(() -> {
                assertThat(inserted.await(10, SECONDS)).isTrue();
                return tx.execute(status -> {
                    assertThat(service.findExisting(contender.identity())).isEmpty();
                    waitingPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return service.recordGeneratedAndOffered(contender, offer);
                });
            });
            var first = tx.execute(status -> {
                assertThat(service.findExisting(identity)).isEmpty();
                int a = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var winner = service.recordGeneratedAndOffered(generation(identity, 5), List.of(3, 1));
                inserted.countDown();
                int b = waitingPid.orTimeout(10, SECONDS).join();
                assertThat(a).isNotEqualTo(b);
                await().atMost(10, SECONDS).until(() ->
                        jdbc.queryForObject("SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, a, b));
                return winner;
            });
            assertThat(first.created()).isTrue();
            if (conflict) {
                assertThatThrownBy(() -> second.get(10, SECONDS))
                        .isInstanceOf(ExecutionException.class).hasCauseInstanceOf(RequestConflictException.class);
            } else {
                var loser = second.get(10, SECONDS);
                assertThat(loser).isEqualTo(new Saved(first.request(), first.options(), false));
            }
            counts(1, 3);
            persisted(first);
            assertThat(first.request().engineSnapshot().get("message").asText()).isEqualTo("Original result");
            assertThat(first.request().ranking().weights().wPrice()).isEqualTo(WEIGHT);
            assertThat(first.options()).extracting(o -> o.exposure().offeredRank()).containsExactly(2, null, 1);
            assertThat(repository.findOffered(customer, first.request().recommendationId())).extracting(Option::optionId)
                    .containsExactly(ids(first).getLast(), ids(first).getFirst());
        } finally {
            inserted.countDown();
            pool.shutdownNow();
        }
    }
}
