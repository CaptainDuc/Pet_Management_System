package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationTracking.*;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.Saved;
import com.petcare.platform.ai.service.RecommendationTrackingService.*;
import com.petcare.platform.integration.IntegrationTestBase;
import com.petcare.platform.pet.repository.PetRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static com.petcare.platform.ai.service.RecommendationTrackingService.EventType.*;
import static com.petcare.platform.ai.service.RecommendationTrackingService.InteractionFailure.*;
import static com.petcare.platform.ai.service.TrackingFixtures.*;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;

@Timeout(45)
class RecommendationInteractionIntegrationTest extends IntegrationTestBase {
    @Autowired private RecommendationTrackingService service;
    @Autowired private RecommendationTrackingRepository repository;
    @Autowired private PetRepository pets;
    @Autowired private PlatformTransactionManager manager;
    @Autowired private Flyway flyway;

    private TransactionTemplate tx;
    private UUID customer;
    private UUID pet;
    private UUID rec;
    private UUID a;
    private UUID b;
    private List<Option> initial;
    private List<Map<String, Object>> preferences = List.of();

    @BeforeEach
    void fixtures() {
        tx = new TransactionTemplate(manager);
        tx.setTimeout(30);
        customer = user();
        pet = jdbc.queryForObject("INSERT INTO pets(owner_id, name, species) VALUES (?, 'Cat', 'CAT') RETURNING id",
                UUID.class, customer);
        rec = offer("events").request().recommendationId();
        initial = options();
        a = initial.getLast().optionId();
        b = initial.getFirst().optionId();
    }

    private UUID user() {
        return jdbc.queryForObject("""
                INSERT INTO users(email, password, full_name)
                VALUES (gen_random_uuid() || '@example.invalid', 'test', 'Test') RETURNING id
                """, UUID.class);
    }

    private Saved offer(String key) {
        var input = identity(customer, pet, key, 200000, 90);
        return service.recordGeneratedAndOffered(generation(input, 5), List.of(3, 1));
    }

    @AfterEach
    void learningTablesUnchanged() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM recommendation_feedback", Integer.class)).isZero();
        assertThat(jdbc.queryForList("SELECT * FROM recommendation_preferences")).isEqualTo(preferences);
    }

    private List<Option> options() { return repository.findOptions(customer, rec); }
    private Interaction display() { return service.recordDisplayed(customer, rec, a); }
    private Interaction select() { return service.recordDirectSelection(customer, rec, a); }
    private Interaction selectOther() { return service.recordDirectSelection(customer, rec, b); }

    private void persisted(Instant displayed, Instant selected) {
        var actual = options();
        assertThat(actual.subList(0, 2)).isEqualTo(initial.subList(0, 2));
        assertThat(actual.getLast()).usingRecursiveComparison().ignoringFields("exposure").isEqualTo(initial.getLast());
        assertThat(actual.getLast().exposure()).isEqualTo(new Exposure(3, 1, displayed, selected));
        assertThat(repository.findSelected(customer, rec)).isEqualTo(
                selected == null ? Optional.empty() : Optional.of(actual.getLast()));
    }

    private static void rejected(Runnable call, InteractionFailure failure) {
        assertThatExceptionOfType(InteractionException.class).isThrownBy(call::run)
                .extracting(InteractionException::failure).isEqualTo(failure);
    }

    @Test
    void displayAndRetryReadFirstPostgresTimestamp() {
        assertThat(AopUtils.isAopProxy(service)).isTrue();
        assertThat(manager).isInstanceOf(JpaTransactionManager.class);
        assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("47");
        flyway.validate();
        var first = display();
        var time = jdbc.queryForObject("SELECT displayed_at FROM recommendation_options WHERE id = ?",
                OffsetDateTime.class, a).toInstant();
        assertThat(first).isEqualTo(new Interaction(rec, a, DISPLAYED, time, false, RankingMode.ADAPTIVE));
        assertThat(first.feedbackDeadline()).isNull();
        assertThat(display()).isEqualTo(new Interaction(rec, a, DISPLAYED, time, true, RankingMode.ADAPTIVE));
        persisted(time, null);
    }

    @Test
    void selectWithoutDisplayThenRetryAfterLateDisplayKeepsBothTimesAndSnapshots() {
        var before = repository.findById(customer, rec).orElseThrow();
        jdbc.update("INSERT INTO recommendation_preferences(customer_id, pet_id, feedback_count) VALUES (?, ?, 7)",
                customer, pet);
        preferences = jdbc.queryForList("SELECT * FROM recommendation_preferences");
        var first = select();
        var time = jdbc.queryForObject("SELECT selected_at FROM recommendation_options WHERE id = ?",
                OffsetDateTime.class, a).toInstant();
        assertThat(first).isEqualTo(new Interaction(rec, a, SELECTED, time, false, RankingMode.ADAPTIVE));
        assertThat(first.feedbackDeadline()).isEqualTo(time.plusSeconds(86400));
        persisted(null, time);

        var late = display();
        var retry = select();
        assertThat(retry).isEqualTo(new Interaction(rec, a, SELECTED, time, true, RankingMode.ADAPTIVE));
        assertThat(retry.feedbackDeadline()).isEqualTo(first.feedbackDeadline());
        assertThat(display()).isEqualTo(new Interaction(rec, a, DISPLAYED, late.recordedAt(), true, RankingMode.ADAPTIVE));
        persisted(late.recordedAt(), time);
        assertThat(repository.findById(customer, rec)).contains(before);
    }

    @Test
    void expiredSelectionRetryDoesNotExtendWindow() {
        jdbc.update("UPDATE recommendation_requests SET generated_at = now() - interval '26 hours' WHERE id = ?", rec);
        jdbc.update("""
                UPDATE recommendation_options SET selected_at = date_trunc('second', clock_timestamp())
                    - interval '25 hours' + interval '123456 microseconds' WHERE id = ?
                """, a);
        var time = jdbc.queryForObject("SELECT selected_at FROM recommendation_options WHERE id = ?",
                OffsetDateTime.class, a).toInstant();
        var retry = select();
        assertThat(retry.duplicate()).isTrue();
        assertThat(retry.recordedAt()).isEqualTo(time);
        assertThat(retry.recordedAt().getNano()).isEqualTo(123456000);
        assertThat(retry.feedbackDeadline()).isEqualTo(time.plusSeconds(86400));
        assertThat(retry.feedbackWindowOpen(jdbc.queryForObject("SELECT clock_timestamp()", OffsetDateTime.class)
                .toInstant())).isFalse();
        persisted(null, time);
    }

    @Test
    void secondOptionConflictsWithoutChangingEitherEvent() {
        var displayed = display();
        var selected = select();
        rejected(this::selectOther, CONFLICT);
        persisted(displayed.recordedAt(), selected.recordedAt());
    }

    @Test
    void unofferedOptionCannotBeDisplayedOrSelected() {
        var id = initial.get(1).optionId();
        rejected(() -> service.recordDisplayed(customer, rec, id), NOT_OFFERED);
        rejected(() -> service.recordDirectSelection(customer, rec, id), NOT_OFFERED);
        assertThat(options()).isEqualTo(initial);
    }

    @Test
    void foreignCustomerAndMissingRecommendationHaveSameFailure() {
        var other = user();
        rejected(() -> service.recordDisplayed(other, rec, a), RECOMMENDATION_NOT_FOUND);
        rejected(() -> service.recordDirectSelection(other, rec, a), RECOMMENDATION_NOT_FOUND);
        rejected(() -> service.recordDisplayed(customer, UUID.randomUUID(), a), RECOMMENDATION_NOT_FOUND);
        tx.executeWithoutResult(status -> {
            assertThat(pets.lockActiveOwnedPet(other, pet)).isEmpty();
            assertThat(pets.lockActiveOwnedPet(customer, UUID.randomUUID())).isEmpty();
        });
        assertThat(options()).isEqualTo(initial);
    }

    @Test
    void samePlanInAnotherRecommendationCannotCrossScope() {
        var other = offer("other");
        var option = other.options().getLast();
        assertThat(option.planId()).isEqualTo(initial.getLast().planId());
        rejected(() -> service.recordDisplayed(customer, rec, option.optionId()), OPTION_NOT_FOUND);
        rejected(() -> service.recordDirectSelection(customer, rec, option.optionId()), OPTION_NOT_FOUND);
        rejected(() -> service.recordDirectSelection(customer, rec, option.planId()), OPTION_NOT_FOUND);
        assertThat(options()).isEqualTo(initial);
        assertThat(repository.findOptions(customer, option.recommendationId())).isEqualTo(other.options());
    }

    private int deactivate() {
        return jdbc.update("UPDATE pets SET is_active = false WHERE id = ?", pet);
    }

    @Test
    void inactivePetRejectsBothEvents() {
        assertThat(deactivate()).isOne();
        rejected(this::display, PET_UNAVAILABLE);
        rejected(this::select, PET_UNAVAILABLE);
        assertThat(options()).isEqualTo(initial);
    }

    @ParameterizedTest
    @EnumSource(value = Source.class, names = {"CHAT_RULE", "CHAT_AGENT"})
    void chatRequiresPlanAndCanReportDisplayEvenAfterSessionDeletion(Source source) {
        var chat = jdbc.queryForObject("""
                INSERT INTO booking_chat_sessions(id, customer_id, expires_at)
                VALUES (gen_random_uuid(), ?, now() + interval '1 hour') RETURNING id
                """, UUID.class, customer);
        jdbc.update("UPDATE recommendation_requests SET source = ?, conversation_id = ? WHERE id = ?",
                source.name(), chat, rec);
        rejected(this::select, WRONG_SELECTION_FLOW);
        var event = display();
        jdbc.update("DELETE FROM booking_chat_sessions WHERE id = ?", chat);
        assertThat(repository.findById(customer, rec).orElseThrow().conversationId()).isNull();
        rejected(this::select, WRONG_SELECTION_FLOW);
        assertThat(display().duplicate()).isTrue();
        persisted(event.recordedAt(), null);
    }

    @ParameterizedTest
    @EnumSource(EventType.class)
    void callerRollbackRemovesEvent(EventType event) {
        tx.executeWithoutResult(status -> {
            var recorded = event == DISPLAYED ? display() : select();
            assertThat(recorded.duplicate()).isFalse();
            persisted(event == DISPLAYED ? recorded.recordedAt() : null, event == SELECTED ? recorded.recordedAt() : null);
            status.setRollbackOnly();
        });
        assertThat(options()).isEqualTo(initial);
    }

    @ParameterizedTest
    @EnumSource(EventType.class)
    void concurrentSameEventReturnsOneWriteAndOneRetry(EventType event) throws Exception {
        Supplier<Interaction> action = event == DISPLAYED ? this::display : this::select;
        var pair = race(action, action);
        var first = pair.first();
        var retry = pair.second();
        assertThat(first.duplicate()).isFalse();
        assertThat(first.eventType()).isEqualTo(event);
        assertThat(retry).isEqualTo(new Interaction(rec, a, event, first.recordedAt(), true, first.rankingMode()));
        assertThat(retry.feedbackDeadline()).isEqualTo(first.feedbackDeadline());
        if (event == DISPLAYED) {
            persisted(first.recordedAt(), null);
        } else {
            assertThat(first.feedbackDeadline()).isEqualTo(first.recordedAt().plusSeconds(86400));
            persisted(null, first.recordedAt());
        }
    }

    @Test
    void concurrentDifferentSelectionsConflict() {
        var error = assertThrows(ExecutionException.class, () -> race(this::select, this::selectOther));
        assertThat(error.getCause()).isInstanceOfSatisfying(InteractionException.class,
                e -> assertThat(e.failure()).isEqualTo(CONFLICT));
        var winner = repository.findSelected(customer, rec).orElseThrow();
        assertThat(winner.optionId()).isEqualTo(a);
        persisted(null, winner.exposure().selectedAt());
    }

    @ParameterizedTest
    @EnumSource(EventType.class)
    void concurrentMixedEventsPreserveBothColumns(EventType first) throws Exception {
        var pair = first == DISPLAYED ? race(this::display, this::select) : race(this::select, this::display);
        var displayed = first == DISPLAYED ? pair.first() : pair.second();
        var selected = first == SELECTED ? pair.first() : pair.second();
        assertThat(displayed.duplicate()).isFalse();
        assertThat(selected.duplicate()).isFalse();
        assertThat(displayed.eventType()).isEqualTo(DISPLAYED);
        assertThat(selected.eventType()).isEqualTo(SELECTED);
        persisted(displayed.recordedAt(), selected.recordedAt());
    }

    @ParameterizedTest
    @EnumSource(EventType.class)
    void deactivationFirstBlocksThenRejectsEvent(EventType event) {
        Supplier<Interaction> action = event == DISPLAYED ? this::display : this::select;
        var error = assertThrows(ExecutionException.class, () -> race(this::deactivate, action));
        assertThat(error.getCause()).isInstanceOfSatisfying(InteractionException.class,
                e -> assertThat(e.failure()).isEqualTo(PET_UNAVAILABLE));
        assertThat(options()).isEqualTo(initial);
    }

    @Test
    void selectionFirstHoldsPetUntilCommitThenBlocksFurtherEvents() throws Exception {
        var pair = race(this::select, this::deactivate);
        assertThat(pair.first().duplicate()).isFalse();
        assertThat(pair.second()).isOne();
        rejected(this::select, PET_UNAVAILABLE);
        rejected(this::display, PET_UNAVAILABLE);
        persisted(null, pair.first().recordedAt());
    }

    private record Pair<A, B>(A first, B second) {}

    // A keeps its write uncommitted until PostgreSQL confirms B is blocked on A.
    private <A, B> Pair<A, B> race(Supplier<A> first, Supplier<B> second) throws Exception {
        var written = new CountDownLatch(1);
        var waitingPid = new CompletableFuture<Integer>();
        var pool = Executors.newSingleThreadExecutor();
        try {
            var contender = pool.submit(() -> {
                assertThat(written.await(10, SECONDS)).isTrue();
                return tx.execute(status -> {
                    waitingPid.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return second.get();
                });
            });
            var winner = tx.execute(status -> {
                int owner = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var result = first.get();
                written.countDown();
                int waiter = waitingPid.orTimeout(10, SECONDS).join();
                assertThat(waiter).isNotEqualTo(owner);
                await().atMost(10, SECONDS).until(() ->
                        jdbc.queryForObject("SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, owner, waiter));
                return result;
            });
            return new Pair<>(winner, contender.get(10, SECONDS));
        } finally {
            written.countDown();
            pool.shutdownNow();
        }
    }
}
