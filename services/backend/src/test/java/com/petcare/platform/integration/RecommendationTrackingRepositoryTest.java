package com.petcare.platform.integration;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.RequestConflictException;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.Saved;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.DuplicateKeyException;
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

import static com.petcare.platform.ai.repository.RecommendationTrackingRepository.Change.*;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

@Testcontainers
@Timeout(45)
class RecommendationTrackingRepositoryTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))
            .withInitScript("init-test.sql");

    @EnableTransactionManagement
    static class Transactions {}

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final BigDecimal PRECISE = new BigDecimal("0.123456789012345678901234567890123456789");
    private static final BigDecimal FREE = new BigDecimal("0.00");
    private static final Instant TIME = Instant.parse("2026-12-17T10:59:03.123456Z");
    private static final String KEY = "test ' ? :retry";
    private static final List<String> REASONS = List.of("Tắm, sấy", "A \"quote\" & \\ slash", "NULL", "{giá}");
    private static final List<UUID> SERVICES = List.of(new UUID(0, 2), new UUID(0, 1), new UUID(0, 3));
    private static final UUID PLAN = UUID.randomUUID();
    private static final RequestHash HASH = hash(41);

    private static AnnotationConfigApplicationContext context;
    private static JdbcTemplate db;
    private static TransactionTemplate tx;
    private static RecommendationTrackingRepository repository;
    private UUID customer, pet, chat, other, otherPet;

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
        // Exercise the actual @Transactional proxy without loading the application's datasource.
        context = new AnnotationConfigApplicationContext();
        context.registerBean(JdbcTransactionManager.class, () -> manager);
        context.registerBean(JdbcClient.class, () -> JdbcClient.create(source));
        context.register(Transactions.class, RecommendationTrackingRepository.class);
        context.refresh();
        repository = context.getBean(RecommendationTrackingRepository.class);
    }

    @AfterAll
    static void close() {
        if (context != null) context.close();
    }

    @BeforeEach
    void fixtures() {
        customer = user();
        other = user();
        pet = newPet(customer);
        otherPet = newPet(other);
        chat = db.queryForObject("""
                INSERT INTO booking_chat_sessions(id, customer_id, expires_at)
                VALUES (gen_random_uuid(), ?, now() + interval '1 hour') RETURNING id
                """, UUID.class, customer);
    }

    private UUID user() {
        return db.queryForObject("""
                INSERT INTO users(email, password, full_name)
                VALUES (gen_random_uuid() || '@example.invalid', 'test', 'Test') RETURNING id
                """, UUID.class);
    }

    private UUID newPet(UUID owner) {
        return db.queryForObject("INSERT INTO pets(owner_id, name, species) VALUES (?, 'Mi', 'CAT') RETURNING id",
                UUID.class, owner);
    }

    private static RequestHash hash(int seed) {
        byte[] bytes = new byte[32];
        new Random(seed).nextBytes(bytes);
        return new RequestHash(bytes);
    }

    private Request request(int call, RequestHash hash) {
        var weights = new Weights(PRECISE, new BigDecimal("0.25"), new BigDecimal("0.75").subtract(PRECISE));
        var ranking = new Ranking(ModelVersion.ADAPTIVE_V2, RankingMode.EXPLICIT_PRIORITY, Criterion.SHORT_DURATION,
                weights, 4_000_000_000L);
        var candidates = new CandidateSummary(SERVICES, new BigDecimal("456789.12"), 135,
                new BigDecimal("345678.12"), 240, 5, FREE, 15);
        var snapshot = JSON.objectNode();
        snapshot.putArray("history").addObject().put("score", PRECISE).put("service", SERVICES.getFirst().toString());
        return new Request(UUID.randomUUID(), customer, pet, chat, KEY, call, hash, Source.CHAT_AGENT,
                ranking, candidates, snapshot, "Dịch vụ \"A\" ?", TIME);
    }

    private Request empty(UUID owner, UUID petId, int call, RequestHash hash) {
        return new Request(UUID.randomUUID(), owner, petId, null, KEY, call, hash, Source.DIRECT,
                new Ranking(ModelVersion.KNOWLEDGE_BASED_V1, RankingMode.COLD_START, null, Weights.defaults(), 0),
                new CandidateSummary(SERVICES, null, 210, FREE, 30, 0, null, null),
                JSON.objectNode(), "No options", TIME.plusNanos(999));
    }

    private Option option(Request r, int rank, UUID plan) {
        var services = SERVICES.subList(0, rank);
        var items = JSON.arrayNode();
        services.forEach(id -> items.addObject().put("id", id.toString()).put("price", PRECISE));
        var scores = new Scores(BigDecimal.ONE, PRECISE, new BigDecimal("0.375"),
                new BigDecimal("0.83213456789012345678901234567891"), new BigDecimal("89.93"),
                JSON.objectNode().put("duration", PRECISE));
        return new Option(UUID.randomUUID(), r.recommendationId(), plan, services, items,
                new Exposure(rank, null, null, null), rank == 1 ? FREE : new BigDecimal("123456.78"),
                rank * 15, new BigDecimal("222.15"), scores, REASONS, rank == 1 ? List.of() : List.of("B", "A"));
    }

    private List<Option> options(Request r) {
        return List.of(option(r, 1, PLAN), option(r, 2, UUID.randomUUID()), option(r, 3, UUID.randomUUID()));
    }

    private Saved save(int call) {
        var r = request(call, HASH);
        return repository.save(r, options(r));
    }

    private List<UUID> ids(Saved saved) {
        return saved.options().stream().map(Option::optionId).toList();
    }

    @Test
    void roundTripsAllColumnsAndGeneratedOrderWithoutOfferingAnything() {
        var r = request(2, HASH);
        var options = options(r);
        var saved = repository.save(r, options.reversed());
        var id = r.recommendationId();
        assertThat(saved.created()).isTrue();
        assertThat(saved.request()).isEqualTo(r);
        assertThat(saved.options()).containsExactlyElementsOf(options);
        assertThat(repository.findById(customer, id)).contains(r);
        assertThat(repository.findByKey(customer, KEY, 2)).contains(r);
        assertThat(repository.findOptions(customer, id)).containsExactlyElementsOf(options);
        assertThat(repository.findOption(customer, id, options.get(1).optionId())).contains(options.get(1));
        assertThat(repository.findOffered(customer, id)).isEmpty();
        assertThat(repository.findSelected(customer, id)).isEmpty();
        assertThat(saved.request().engineSnapshot().at("/history/0/score").decimalValue()).isEqualTo(PRECISE);
        assertThat(saved.options().getLast().itemsSnapshot().at("/1/price").decimalValue()).isEqualTo(PRECISE);
        assertThat(saved.options().getFirst().scores().componentScores().get("duration").decimalValue()).isEqualTo(PRECISE);
        assertThat(saved.request().requestHash().bytes()).containsExactly(HASH.bytes());
        assertThat(saved.request().candidates().minPrice()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(db.queryForObject("SELECT model_version FROM recommendation_requests WHERE id = ?",
                String.class, id)).isEqualTo("adaptive-v2");
        assertThat(db.queryForObject("SELECT generated_at FROM recommendation_requests WHERE id = ?",
                OffsetDateTime.class, id).toInstant()).isEqualTo(TIME);
    }

    @Test
    void emptyResultKeepsNullsAndTruncatesCallerTimeToMicroseconds() {
        var r = empty(customer, pet, 0, HASH);
        var saved = repository.save(r, List.of());
        assertThat(saved.options()).isEmpty();
        var actual = repository.findById(customer, r.recommendationId()).orElseThrow();
        assertThat(actual.generatedAt()).isEqualTo(TIME);
        assertThat(actual.conversationId()).isNull();
        assertThat(actual.ranking()).isEqualTo(r.ranking());
        assertThat(actual.candidates()).isEqualTo(r.candidates());
        assertThat(actual.candidates().minDuration()).isNull();
        assertThat(actual.candidates().minPrice()).isNull();
        assertThat(actual.candidates().baselinePrice()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(repository.findOptions(customer, r.recommendationId())).isEmpty();
    }

    @Test
    void retryUsesOriginalIdsSnapshotsWeightsAndOptionsEvenIfRegeneratedDifferently() {
        var first = save(0);
        var retry = empty(customer, pet, 0, HASH);
        var result = repository.save(retry, List.of());
        assertThat(result.created()).isFalse();
        assertThat(result.request()).isEqualTo(first.request());
        assertThat(result.options()).isEqualTo(first.options());
        assertThat(repository.findById(customer, retry.recommendationId())).isEmpty();
        var regenerated = request(0, HASH);
        assertThat(repository.save(regenerated, options(regenerated))).isEqualTo(result);
        assertThat(repository.save(first.request(), first.options())).isEqualTo(result);
        assertCounts(1, 3);
    }

    @Test
    void hashMismatchConflictsWithoutChangingOriginalAndCallAndCustomerAreIndependent() {
        var first = save(0);
        assertThatThrownBy(() -> repository.save(empty(customer, pet, 0, hash(99)), List.of()))
                .isInstanceOf(RequestConflictException.class);
        assertThat(repository.findByKey(customer, KEY, 0)).contains(first.request());
        assertThat(repository.findOptions(customer, first.request().recommendationId())).isEqualTo(first.options());
        assertThat(save(1).created()).isTrue();
        var theirs = repository.save(empty(other, otherPet, 0, hash(42)), List.of());
        assertThat(theirs.created()).isTrue();
        assertThat(repository.findByKey(other, KEY, 0)).contains(theirs.request());
        assertCounts(2, 6);
    }

    @Test
    void offersOnlyOrderedSubsetAndNeverRewritesExistingInteractions() {
        var saved = save(0);
        var id = saved.request().recommendationId();
        var ids = ids(saved);
        var subset = List.of(ids.getLast(), ids.getFirst());
        assertThat(repository.markOffered(customer, id, List.of())).isEqualTo(RETRY);
        assertThatIllegalArgumentException().isThrownBy(() ->
                repository.markOffered(customer, id, List.of(ids.getFirst(), ids.getFirst())));
        assertThat(repository.markOffered(customer, id, subset)).isEqualTo(APPLIED);
        var offered = repository.findOffered(customer, id);
        assertThat(offered).extracting(Option::optionId).containsExactlyElementsOf(subset);
        assertThat(offered).extracting(o -> o.exposure().offeredRank()).containsExactly(1, 2);
        assertThat(repository.findOptions(customer, id)).extracting(o -> o.exposure().generatedRank())
                .containsExactly(1, 2, 3);
        assertThat(repository.markDisplayed(customer, id, ids.get(1))).isEqualTo(NOT_OFFERED);
        assertThat(repository.markSelected(customer, id, ids.get(1))).isEqualTo(NOT_OFFERED);
        assertThat(repository.markDisplayed(customer, id, ids.getLast())).isEqualTo(APPLIED);
        assertThat(repository.markSelected(customer, id, ids.getLast())).isEqualTo(APPLIED);
        var before = repository.findOptions(customer, id);
        assertThat(repository.markOffered(customer, id, subset)).isEqualTo(RETRY);
        assertThat(repository.markOffered(customer, id, subset.reversed())).isEqualTo(CONFLICT);
        assertThat(repository.markOffered(customer, id, ids)).isEqualTo(CONFLICT);
        assertThat(repository.findOptions(customer, id)).isEqualTo(before);
        assertThat(repository.save(saved.request(), saved.options()).options()).isEqualTo(before);
    }

    @Test
    void firstDisplayAndLegacySelectionUseDatabaseTimeAndSurviveRetries() {
        var saved = save(0);
        var id = saved.request().recommendationId();
        var choice = ids(saved).getFirst();
        repository.markOffered(customer, id, ids(saved));
        var start = databaseTime();
        assertThat(repository.markSelected(customer, id, choice)).isEqualTo(APPLIED);
        var selected = repository.findSelected(customer, id).orElseThrow();
        assertThat(selected.exposure().displayedAt()).isNull();
        assertThat(selected.exposure().selectedAt()).isBetween(start, databaseTime());
        assertThat(repository.markSelected(customer, id, choice)).isEqualTo(RETRY);
        assertThat(repository.markSelected(customer, id, ids(saved).getLast())).isEqualTo(CONFLICT);
        assertThat(repository.findSelected(customer, id)).contains(selected);
        assertThat(repository.markDisplayed(customer, id, choice)).isEqualTo(APPLIED);
        var displayed = repository.findOption(customer, id, choice).orElseThrow();
        assertThat(displayed.exposure().displayedAt()).isBetween(selected.exposure().selectedAt(), databaseTime());
        assertThat(displayed.exposure().selectedAt()).isEqualTo(selected.exposure().selectedAt());
        assertThat(repository.markDisplayed(customer, id, choice)).isEqualTo(RETRY);
        assertThat(repository.findSelected(customer, id)).contains(displayed);
    }

    private Instant databaseTime() {
        return db.queryForObject("SELECT clock_timestamp()", OffsetDateTime.class).toInstant();
    }

    @Test
    void duplicatePlanOnSecondInsertRollsBackRequestAndFirstOption() {
        var r = request(0, HASH);
        var options = new ArrayList<>(options(r));
        options.set(1, option(r, 2, PLAN));
        assertThatThrownBy(() -> repository.save(r, options)).isInstanceOf(DuplicateKeyException.class)
                .hasStackTraceContaining("uq_rec_plan");
        assertCounts(0, 0);
        assertThat(db.queryForObject("SELECT count(*) FROM recommendation_options WHERE recommendation_id = ?",
                Integer.class, r.recommendationId())).isZero();
        assertThat(repository.save(r, options(r)).created()).isTrue();
    }

    @Test
    void refusesForeignOptionsWrongCountsAndPrematureExposure() {
        var r = request(0, HASH);
        var wrong = request(1, HASH);
        assertThatIllegalArgumentException().isThrownBy(() -> repository.save(r, options(wrong)));
        assertThatIllegalArgumentException().isThrownBy(() -> repository.save(r, List.of()));
        var options = new ArrayList<>(options(r));
        var o = options.getFirst();
        options.set(0, new Option(o.optionId(), o.recommendationId(), o.planId(), o.serviceIds(), o.itemsSnapshot(),
                new Exposure(1, 1, TIME, TIME), o.totalPrice(), o.durationMinutes(), o.savings(), o.scores(),
                o.reasons(), o.extraServices()));
        assertThatIllegalArgumentException().isThrownBy(() -> repository.save(r, options));
        assertCounts(0, 0);
    }

    @Test
    void joinsOuterTransactionAndLockRequiresCallerTransaction() {
        var r = request(0, HASH);
        var id = r.recommendationId();
        assertThatThrownBy(() -> repository.findForUpdate(customer, id))
                .isInstanceOf(IllegalTransactionStateException.class);
        tx.executeWithoutResult(status -> {
            var saved = repository.save(r, options(r));
            assertThat(repository.findForUpdate(customer, id)).contains(r);
            assertThat(repository.markOffered(customer, id, ids(saved))).isEqualTo(APPLIED);
            assertThat(repository.markDisplayed(customer, id, ids(saved).getFirst())).isEqualTo(APPLIED);
            assertThat(repository.markSelected(customer, id, ids(saved).getFirst())).isEqualTo(APPLIED);
            assertCounts(1, 3);
            status.setRollbackOnly();
        });
        assertCounts(0, 0);
        assertThat(repository.findSelected(customer, id)).isEmpty();
    }

    @Test
    void foreignOwnerAndUnknownRowsAreIndistinguishable() {
        var saved = save(0);
        var id = saved.request().recommendationId();
        var option = ids(saved).getFirst();
        assertThat(repository.markOffered(other, id, ids(saved))).isEqualTo(NOT_FOUND);
        assertThat(repository.findOffered(customer, id)).isEmpty();
        repository.markOffered(customer, id, ids(saved));
        assertThat(repository.markDisplayed(other, id, option)).isEqualTo(NOT_FOUND);
        assertThat(repository.markSelected(other, id, option)).isEqualTo(NOT_FOUND);
        assertThat(repository.findSelected(customer, id)).isEmpty();
        assertThat(repository.findOption(customer, id, option).orElseThrow().exposure().displayedAt()).isNull();
        repository.markSelected(customer, id, option);
        assertThat(repository.findByKey(other, KEY, 0)).isEmpty();
        assertThat(repository.findById(other, id)).isEmpty();
        assertThat(repository.findOptions(other, id)).isEmpty();
        assertThat(repository.findOffered(other, id)).isEmpty();
        assertThat(repository.findSelected(other, id)).isEmpty();
        assertThat(repository.findOption(other, id, option)).isEmpty();
        tx.executeWithoutResult(status -> assertThat(repository.findForUpdate(other, id)).isEmpty());
        var unknown = UUID.randomUUID();
        assertThat(repository.markOffered(customer, unknown, ids(saved))).isEqualTo(NOT_FOUND);
        assertThat(repository.markDisplayed(customer, unknown, option)).isEqualTo(NOT_FOUND);
        assertThat(repository.markSelected(customer, unknown, option)).isEqualTo(NOT_FOUND);
    }

    @Test
    void samePlanInTwoRecommendationsCannotCrossReadOfferDisplayOrSelect() {
        var a = save(0);
        var b = save(1);
        var id = a.request().recommendationId();
        var own = ids(a).getFirst();
        var foreign = ids(b).getFirst();
        assertThat(a.options().getFirst().planId()).isEqualTo(b.options().getFirst().planId());
        assertThat(repository.findOption(customer, id, foreign)).isEmpty();
        assertThat(repository.markOffered(customer, id, List.of(own, foreign))).isEqualTo(NOT_FOUND);
        assertThat(repository.findOffered(customer, id)).isEmpty();
        repository.markOffered(customer, id, ids(a));
        repository.markOffered(customer, b.request().recommendationId(), ids(b));
        assertThat(repository.markDisplayed(customer, id, foreign)).isEqualTo(NOT_FOUND);
        assertThat(repository.markSelected(customer, id, foreign)).isEqualTo(NOT_FOUND);
        assertThat(repository.markSelected(customer, id, own)).isEqualTo(APPLIED);
        assertThat(repository.findSelected(customer, b.request().recommendationId())).isEmpty();
        assertThat(repository.findOption(customer, b.request().recommendationId(), foreign)
                .orElseThrow().exposure().displayedAt()).isNull();
    }

    private void assertCounts(int requests, int options) {
        assertThat(db.queryForObject("SELECT count(*) FROM recommendation_requests WHERE customer_id = ?",
                Integer.class, customer)).isEqualTo(requests);
        assertThat(db.queryForObject("""
                SELECT count(*) FROM recommendation_options o JOIN recommendation_requests r
                ON r.id = o.recommendation_id WHERE r.customer_id = ?
                """, Integer.class, customer)).isEqualTo(options);
    }

    @Test
    void rolledBackInteractionChangesLeaveCommittedGenerationUntouched() {
        var saved = save(0);
        var id = saved.request().recommendationId();
        var option = ids(saved).getFirst();
        tx.executeWithoutResult(status -> {
            assertThat(repository.markOffered(customer, id, ids(saved))).isEqualTo(APPLIED);
            assertThat(repository.markDisplayed(customer, id, option)).isEqualTo(APPLIED);
            assertThat(repository.markSelected(customer, id, option)).isEqualTo(APPLIED);
            status.setRollbackOnly();
        });
        assertThat(repository.findOptions(customer, id)).isEqualTo(saved.options());
        assertCounts(1, 3);
    }

    @Test
    void competingHashCannotReplaceWinningRequest() throws Exception {
        var a = request(0, HASH);
        var b = request(0, hash(98));
        var first = options(a);
        var second = options(b);
        assertThatThrownBy(() -> race(() -> repository.save(a, first), () -> repository.save(b, second)))
                .isInstanceOf(ExecutionException.class).hasCauseInstanceOf(RequestConflictException.class);
        assertCounts(1, 3);
        assertThat(repository.findByKey(customer, KEY, 0)).contains(a);
        assertThat(repository.findOptions(customer, a.recommendationId())).isEqualTo(first);
    }

    @Test
    void concurrentSelectionOfSameOptionReusesTheFirstTime() throws Exception {
        var saved = save(0);
        var id = saved.request().recommendationId();
        var choice = ids(saved).getFirst();
        repository.markOffered(customer, id, ids(saved));
        String sql = "SELECT selected_at FROM recommendation_options WHERE id = ?";
        var first = new CompletableFuture<OffsetDateTime>();
        var changes = race(() -> {
            var result = repository.markSelected(customer, id, choice);
            first.complete(db.queryForObject(sql, OffsetDateTime.class, choice));
            return result;
        }, () -> repository.markSelected(customer, id, choice));
        assertThat(changes).containsExactly(APPLIED, RETRY);
        assertThat(db.queryForObject(sql, OffsetDateTime.class, choice)).isNotNull().isEqualTo(first.get(1, SECONDS));
        assertThat(repository.findSelected(customer, id).orElseThrow().optionId()).isEqualTo(choice);
    }

    @Test
    void concurrentInsertsReturnOnePersistedGraph() throws Exception {
        var a = request(0, HASH);
        var b = request(0, HASH);
        var first = options(a);
        var second = options(b);
        var results = race(() -> repository.save(a, first), () -> repository.save(b, second));
        assertThat(results).extracting(Saved::created).containsExactly(true, false);
        assertThat(results).extracting(Saved::request).containsOnly(a);
        assertThat(results.getLast().options()).isEqualTo(first);
        assertCounts(1, 3);
        assertThat(repository.findByKey(customer, KEY, 0)).contains(a);
        assertThat(repository.findOptions(customer, a.recommendationId())).isEqualTo(first);
        assertThat(repository.findById(customer, b.recommendationId())).isEmpty();
    }

    @Test
    void concurrentOffersCannotReplaceTheWinningList() throws Exception {
        var saved = save(0);
        var id = saved.request().recommendationId();
        var ids = ids(saved);
        var changes = race(() -> repository.markOffered(customer, id, ids),
                () -> repository.markOffered(customer, id, ids.reversed()));
        assertThat(changes).containsExactly(APPLIED, CONFLICT);
        assertThat(repository.findOffered(customer, id)).extracting(Option::optionId).isEqualTo(ids);
    }

    @Test
    void concurrentDisplaysPreserveFirstTimestamp() throws Exception {
        var saved = save(0);
        var id = saved.request().recommendationId();
        var choice = ids(saved).getFirst();
        repository.markOffered(customer, id, ids(saved));
        String sql = "SELECT displayed_at FROM recommendation_options WHERE id = ?";
        var first = new CompletableFuture<OffsetDateTime>();
        var changes = race(() -> {
            var change = repository.markDisplayed(customer, id, choice);
            first.complete(db.queryForObject(sql, OffsetDateTime.class, choice));
            return change;
        }, () -> repository.markDisplayed(customer, id, choice));
        assertThat(changes).containsExactly(APPLIED, RETRY);
        assertThat(db.queryForObject(sql, OffsetDateTime.class, choice)).isNotNull().isEqualTo(first.get(1, SECONDS));
        assertThat(db.queryForObject("SELECT count(displayed_at) FROM recommendation_options WHERE recommendation_id = ?",
                Integer.class, id)).isOne();
    }

    @Test
    void concurrentSelectionsKeepExactlyOneWinnerWithoutFabricatingDisplay() throws Exception {
        var saved = save(0);
        var id = saved.request().recommendationId();
        var ids = ids(saved);
        repository.markOffered(customer, id, ids);
        var changes = race(() -> repository.markSelected(customer, id, ids.getFirst()),
                () -> repository.markSelected(customer, id, ids.getLast()));
        assertThat(changes).containsExactly(APPLIED, CONFLICT);
        assertThat(db.queryForList("""
                SELECT id FROM recommendation_options WHERE recommendation_id = ? AND selected_at IS NOT NULL
                """, UUID.class, id)).containsExactly(ids.getFirst());
        assertThat(db.queryForObject("SELECT count(displayed_at) FROM recommendation_options WHERE recommendation_id = ?",
                Integer.class, id)).isZero();
    }

    // Hold the first write uncommitted until PostgreSQL confirms the other connection is blocked on it.
    private <T> List<T> race(Supplier<T> first, Supplier<T> second) throws Exception {
        var holder = new CompletableFuture<Integer>();
        var waiter = new CompletableFuture<Integer>();
        var release = new CompletableFuture<Void>();
        var pool = Executors.newFixedThreadPool(2);
        try {
            var a = pool.submit(() -> tx.execute(status -> {
                T value = first.get();
                holder.complete(db.queryForObject("SELECT pg_backend_pid()", Integer.class));
                release.orTimeout(20, SECONDS).join();
                return value;
            }));
            int pidA = holder.get(10, SECONDS);
            var b = pool.submit(() -> tx.execute(status -> {
                waiter.complete(db.queryForObject("SELECT pg_backend_pid()", Integer.class));
                return second.get();
            }));
            int pidB = waiter.get(5, SECONDS);
            assertThat(pidB).isNotEqualTo(pidA);
            await().atMost(10, SECONDS).until(() ->
                    db.queryForObject("SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, pidA, pidB));
            release.complete(null);
            return List.of(a.get(10, SECONDS), b.get(10, SECONDS));
        } finally {
            release.complete(null);
            pool.shutdownNow();
        }
    }
}
