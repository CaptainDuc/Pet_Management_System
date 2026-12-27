package com.petcare.platform.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import com.petcare.platform.ai.dto.Recommendation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.*;
import static com.petcare.platform.ai.service.RecommendationRequestIdentity.Decision.*;
import static com.petcare.platform.ai.service.RecommendationRequestIdentity.direct;
import static com.petcare.platform.ai.service.RecommendationRequestIdentity.chat;
import static org.assertj.core.api.Assertions.*;

class RecommendationRequestIdentityTest {
    private static final UUID CUSTOMER = new UUID(0, 100);
    private static final UUID PET = UUID.fromString("aaaaaaaa-1111-2222-3333-444444444444");
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(-1, -1);
    private static final List<UUID> SERVICES = List.of(B, A);
    private static final BigDecimal BUDGET = new BigDecimal("300000.00");
    private static final Recommendation.Request BODY = new Recommendation.Request(PET, SERVICES, BUDGET, null);
    // Python hashlib.sha256 over compact UTF-8 JSON, independently of Jackson and the Java digest.
    private static final String GOLDEN = "bb9c2977ba22ef0b67403bba1ebf2764e84941ab6aa4d2330c461df627c8825a";
    private static final String UNLIMITED = "8faa02af5fa32133ef686e65c3ec66db7f3612956bb0b1005ed4f34f4071b5bf";

    private static RecommendationRequestIdentity client(String id) {
        return direct(CUSTOMER, id, BODY, LOW_PRICE);
    }

    @Test void chatScopeIsIndependentOfNormalizedInputsAndDistinctFromDirect() {
        var session = UUID.randomUUID();
        String turn = "x:|\\\"".repeat(16);
        var rule = chat(CUSTOMER, session, turn, Source.CHAT_RULE, 0, BODY, false);
        var reordered = new Recommendation.Request(PET, List.of(A, B), new BigDecimal("300000"), 210);
        var retry = chat(CUSTOMER, session, turn, Source.CHAT_RULE, 0, reordered, false);
        assertThat(rule.requestKey()).isEqualTo(retry.requestKey()).hasSizeLessThanOrEqualTo(100);
        assertThat(rule.requestHash()).isEqualTo(retry.requestHash());
        var mixed = chat(CUSTOMER, session, turn, Source.CHAT_RULE, 0, BODY, true);
        assertThat(mixed.requestKey()).isEqualTo(rule.requestKey());
        assertThat(mixed.requestHash()).isNotEqualTo(rule.requestHash());
        var agent = chat(CUSTOMER, session, turn, Source.CHAT_AGENT, 0, BODY, false);
        var second = chat(CUSTOMER, session, turn, Source.CHAT_AGENT, 1, BODY, false);
        assertThat(second.requestKey()).isEqualTo(agent.requestKey());
        assertThat(second.callNo()).isOne();
        assertThat(List.of(rule.requestKey(), agent.requestKey(), client(turn).requestKey(),
                chat(CUSTOMER, UUID.randomUUID(), turn, Source.CHAT_AGENT, 0, BODY, false).requestKey(),
                chat(UUID.randomUUID(), session, turn, Source.CHAT_AGENT, 0, BODY, false).requestKey(),
                chat(CUSTOMER, session, "y" + turn.substring(1), Source.CHAT_AGENT, 0, BODY, false).requestKey()))
                .doesNotHaveDuplicates();
        assertThatIllegalArgumentException().isThrownBy(() -> chat(CUSTOMER, session, turn, Source.DIRECT, 0, BODY, false));
        assertThatIllegalArgumentException().isThrownBy(() -> chat(CUSTOMER, session, turn, Source.CHAT_RULE, -1, BODY, false));
    }

    private static RequestHash hash(UUID pet, List<UUID> ids, BigDecimal budget, Integer minutes, Criterion priority) {
        return direct(CUSTOMER, "req", new Recommendation.Request(pet, ids, budget, minutes), priority).requestHash();
    }

    @Test
    void clientKeyPreservesOpaqueIdAndDirectScope() {
        var first = client("Abc");
        assertThat(first.customerId()).isEqualTo(CUSTOMER);
        assertThat(first.source()).isEqualTo(Source.DIRECT);
        assertThat(first.callNo()).isZero();
        assertThat(first.requestKey()).isEqualTo("DIRECT:client:Abc").isEqualTo(client("Abc").requestKey());
        assertThat(List.of(first.requestKey(), client("abc").requestKey(), client(" Abc").requestKey(),
                client("Abc ").requestKey())).doesNotHaveDuplicates();
        assertThatNullPointerException().isThrownBy(() -> direct(null, "Abc", BODY, null));
    }

    @Test
    void clientIdLengthCountsPostgresCharacters() {
        for (var id : List.of("x".repeat(80), "🐾".repeat(80))) {
            var key = client(id).requestKey();
            assertThat(key).isEqualTo("DIRECT:client:" + id);
            assertThat(key.codePointCount(0, key.length())).isLessThanOrEqualTo(100);
            assertThatIllegalArgumentException().isThrownBy(() -> client(id + "x"));
        }
    }

    @Test
    void invalidPresentIdNeverFallsBackToServerKey() {
        for (var id : List.of("", " \t\n", "\u00a0\u2007", "\u0085", "bad\0id", "bad\ud800"))
            assertThatIllegalArgumentException().isThrownBy(() -> client(id));
    }

    @Test
    void missingIdGetsFreshServerKeyEvenForIdenticalV1Bodies() {
        var first = direct(CUSTOMER, null, BODY, null);
        var second = direct(CUSTOMER, null, BODY, null);
        assertThat(first.requestKey()).startsWith("DIRECT:server:").hasSizeLessThanOrEqualTo(100)
                .isNotEqualTo(second.requestKey());
        var uuid = UUID.fromString(first.requestKey().substring("DIRECT:server:".length()));
        var supplied = direct(CUSTOMER, uuid.toString(), BODY, null);
        assertThat(supplied.requestKey()).isNotEqualTo(first.requestKey());
        assertThat(first.requestHash()).isEqualTo(second.requestHash()).isEqualTo(supplied.requestHash());
        assertThat(first.input().priority()).isNull();
    }

    @Test
    void formatV1MatchesIndependentDigestAndProtectsBytes() {
        var identity = client("private-id");
        var expected = """
                {"v":1,"source":"DIRECT","petId":"aaaaaaaa-1111-2222-3333-444444444444",\
                "serviceIds":["00000000-0000-0000-0000-000000000001","ffffffff-ffff-ffff-ffff-ffffffffffff"],\
                "budget":"300000","maxDurationMinutes":210,"priority":"LOW_PRICE"}""";
        assertThat(identity.input().canonicalJson(identity.source())).isEqualTo(expected);
        byte[] copy = identity.requestHash().bytes();
        assertThat(copy).hasSize(32).containsExactly(HexFormat.of().parseHex(GOLDEN));
        copy[0] ^= 1;
        assertThat(identity.requestHash().bytes()).containsExactly(HexFormat.of().parseHex(GOLDEN));
        assertThat(identity.requestHash()).isEqualTo(client("private-id").requestHash())
                .isEqualTo(client("different-id").requestHash());
        assertThat(identity.toString() + identity.input() + identity.requestHash())
                .doesNotContain("private-id", PET.toString(), "300000", GOLDEN);
    }

    @Test
    void jsonFieldOrderUuidCaseAndServiceOrderAreIrrelevant() throws Exception {
        var reordered = new ObjectMapper().readValue("""
                {"maxDurationMinutes":210,"budget":300000,
                 "serviceIds":["00000000-0000-0000-0000-000000000001","FFFFFFFF-FFFF-FFFF-FFFF-FFFFFFFFFFFF"],
                 "petId":"AAAAAAAA-1111-2222-3333-444444444444"}
                """, Recommendation.Request.class);
        var identity = direct(CUSTOMER, "req", reordered, LOW_PRICE);
        var original = client("req");
        assertThat(identity.input()).isEqualTo(original.input());
        assertThat(identity.input().canonicalJson(identity.source()))
                .isEqualTo(original.input().canonicalJson(original.source()));
        assertThat(identity.requestHash()).isEqualTo(original.requestHash());
    }

    @Test
    void servicesAreAnImmutableSortedCopy() {
        var caller = new ArrayList<>(SERVICES);
        var request = new Recommendation.Request(PET, caller, BUDGET, null);
        var input = direct(CUSTOMER, "req", request, LOW_PRICE).input();
        assertThat(caller).containsExactly(B, A);
        caller.clear();
        assertThat(input.serviceIds()).containsExactly(A, B);
        assertThatExceptionOfType(UnsupportedOperationException.class).isThrownBy(() -> input.serviceIds().clear());
        assertThat(hash(PET, SERVICES.reversed(), BUDGET, null, LOW_PRICE)).isEqualTo(client("req").requestHash());
    }

    @Test
    void validatesPetAndOneToSixDistinctServices() {
        var seven = LongStream.rangeClosed(1, 7).mapToObj(i -> new UUID(0, i)).toList();
        assertThat(hash(PET, seven.subList(0, 6), null, null, null)).isNotNull();
        assertThat(hash(PET, List.of(A), null, null, null)).isNotNull();
        for (var ids : List.of(List.<UUID>of(), List.of(A, B, A), seven))
            assertThatIllegalArgumentException().isThrownBy(() -> hash(PET, ids, null, null, null));
        assertThatNullPointerException().isThrownBy(() -> hash(PET, null, null, null, null));
        assertThatNullPointerException().isThrownBy(() -> hash(PET, Arrays.asList(A, null), null, null, null));
        assertThatNullPointerException().isThrownBy(() -> hash(null, SERVICES, null, null, null));
    }

    @Test
    void budgetUsesExactDecimalValueAndDistinguishesNoLimitFromZero() {
        var original = client("req");
        for (var amount : List.of("300000", "300000.0", "300000.00", "300000.0000", "3E+5"))
            assertThat(hash(PET, SERVICES, new BigDecimal(amount), null, LOW_PRICE)).isEqualTo(original.requestHash());
        var unlimited = hash(PET, SERVICES, null, null, null);
        assertThat(unlimited.bytes()).containsExactly(HexFormat.of().parseHex(UNLIMITED));
        assertThat(hash(PET, SERVICES, BigDecimal.ZERO, null, null)).isNotEqualTo(unlimited);
        assertThat(hash(PET, SERVICES, new BigDecimal("300000.01"), null, LOW_PRICE))
                .isNotEqualTo(original.requestHash());
    }

    @Test
    void enforcesBudgetPrecisionAndDurationBoundsWithoutRounding() {
        assertThat(hash(PET, SERVICES, new BigDecimal("1000000000.00"), 15, null)).isNotNull();
        for (var amount : List.of("-0.01", "1000000000.01", "0.001", "299999.999"))
            assertThatIllegalArgumentException().isThrownBy(() ->
                    hash(PET, SERVICES, new BigDecimal(amount), null, null));
        for (int minutes : List.of(14, 211))
            assertThatIllegalArgumentException().isThrownBy(() -> hash(PET, SERVICES, null, minutes, null));
    }

    @Test
    void petServiceAndEffectiveDurationAffectContent() {
        var original = client("req");
        assertThat(original.input().maxDurationMinutes()).isEqualTo(210);
        assertThat(hash(PET, SERVICES, BUDGET, 210, LOW_PRICE)).isEqualTo(original.requestHash());
        assertThat(hash(PET, SERVICES, BUDGET, 209, LOW_PRICE)).isNotEqualTo(original.requestHash());
        assertThat(hash(new UUID(0, 9), SERVICES, BUDGET, null, LOW_PRICE)).isNotEqualTo(original.requestHash());
        assertThat(hash(PET, List.of(A, new UUID(0, 3)), BUDGET, null, LOW_PRICE)).isNotEqualTo(original.requestHash());
    }

    @Test
    void allThreePrioritiesAndNoPriorityDiffer() {
        var priorities = Arrays.asList(LOW_PRICE, SHORT_DURATION, FAMILIAR_SERVICE, null);
        assertThat(priorities.stream().map(p -> direct(CUSTOMER, "req", BODY, p).requestHash()).toList())
                .doesNotHaveDuplicates();
    }

    @Test
    @ResourceLock(Resources.LOCALE)
    @ResourceLock(Resources.TIME_ZONE)
    void digestIgnoresLocaleAndTimeZone() {
        var locale = Locale.getDefault();
        var format = Locale.getDefault(Locale.Category.FORMAT);
        var display = Locale.getDefault(Locale.Category.DISPLAY);
        var zone = TimeZone.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"));
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Kiritimati"));
            assertThat(client("req").requestHash().bytes()).containsExactly(HexFormat.of().parseHex(GOLDEN));
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            assertThat(client("req").requestHash().bytes()).containsExactly(HexFormat.of().parseHex(GOLDEN));
        } finally {
            Locale.setDefault(locale);
            Locale.setDefault(Locale.Category.FORMAT, format);
            Locale.setDefault(Locale.Category.DISPLAY, display);
            TimeZone.setDefault(zone);
        }
    }

    @Test
    void concurrentDigestsMatchBothGoldenInputs() throws Exception {
        var start = new CountDownLatch(1);
        var results = new ArrayList<Future<RequestHash>>();
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 128; i++) {
                boolean limited = i % 2 == 0;
                results.add(pool.submit(() -> {
                    start.await();
                    return limited ? client("req").requestHash() : hash(PET, SERVICES, null, null, null);
                }));
            }
            start.countDown();
            for (int i = 0; i < results.size(); i++) {
                var expected = HexFormat.of().parseHex(i % 2 == 0 ? GOLDEN : UNLIMITED);
                assertThat(results.get(i).get(5, TimeUnit.SECONDS).bytes()).containsExactly(expected);
            }
        }
    }

    private static Request stored(RecommendationRequestIdentity identity, int callNo, UUID id, Weights weights,
                                  long revision) {
        var input = identity.input();
        var ranking = new Ranking(ModelVersion.ADAPTIVE_V2, RankingMode.EXPLICIT_PRIORITY,
                input.priority(), weights, revision);
        var summary = new CandidateSummary(input.serviceIds(), input.budget(), input.maxDurationMinutes(),
                BUDGET, 60, 0, null, null);
        return new Request(id, identity.customerId(), input.petId(), null, identity.requestKey(), callNo,
                identity.requestHash(), identity.source(), ranking, summary, JsonNodeFactory.instance.objectNode(),
                "No results", Instant.EPOCH);
    }

    @Test
    void classifiesMissingRetryAndChangedContent() {
        var first = client("req");
        var id = UUID.randomUUID();
        var previous = stored(first, 0, id, Weights.defaults(), 0);
        assertThat(first.classify(Optional.empty())).isEqualTo(NEW);
        assertThat(client("req").classify(Optional.of(previous))).isEqualTo(RETRY);
        var changed = direct(CUSTOMER, "req", BODY, SHORT_DURATION);
        assertThat(changed.classify(Optional.of(previous))).isEqualTo(CONFLICT);
        assertThat(previous.recommendationId()).isEqualTo(id);
    }

    @Test
    void customerKeyAndCallAreIndependentEvenWithIdenticalHashes() {
        var first = client("req");
        var previous = stored(first, 0, UUID.randomUUID(), Weights.defaults(), 0);
        var other = direct(new UUID(0, 101), "req", BODY, LOW_PRICE);
        assertThat(other.requestKey()).isEqualTo(first.requestKey());
        assertThat(other.requestHash()).isEqualTo(first.requestHash());
        assertThat(other.classify(Optional.of(previous))).isEqualTo(NEW);
        var fresh = client("new-id");
        assertThat(fresh.requestHash()).isEqualTo(first.requestHash());
        assertThat(fresh.classify(Optional.empty())).isEqualTo(NEW);
        assertThat(fresh.classify(Optional.of(previous))).isEqualTo(NEW);
        assertThat(first.classify(Optional.of(stored(first, 1, UUID.randomUUID(), Weights.defaults(), 0))))
                .isEqualTo(NEW);
    }

    @Test
    void weightsRevisionAndRecommendationIdDoNotAffectRetry() {
        var identity = client("req");
        var id = UUID.randomUUID();
        var defaults = Weights.defaults();
        var changed = new Weights(BigDecimal.ZERO, BigDecimal.ONE, BigDecimal.ZERO);
        for (var row : List.of(stored(identity, 0, id, changed, 0), stored(identity, 0, id, defaults, 42),
                stored(identity, 0, UUID.randomUUID(), defaults, 0))) {
            var candidates = row.candidates();
            var body = new Recommendation.Request(row.petId(), candidates.serviceIds(), candidates.budget(),
                    candidates.maxDurationMinutes());
            var retry = direct(row.customerId(), "req", body, row.ranking().priority());
            assertThat(retry.requestHash()).isEqualTo(identity.requestHash());
            assertThat(retry.classify(Optional.of(row))).isEqualTo(RETRY);
        }
    }
}
