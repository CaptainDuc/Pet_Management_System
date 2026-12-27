package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationFeedback;
import com.petcare.platform.ai.domain.RecommendationPreference;
import com.petcare.platform.ai.domain.RecommendationPreference.Criterion;
import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.domain.RecommendationTracking.*;
import com.petcare.platform.ai.repository.RecommendationFeedbackRepository;
import com.petcare.platform.ai.repository.RecommendationFeedbackRepository.InsertResult;
import com.petcare.platform.ai.repository.RecommendationPreferenceRepository;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import com.petcare.platform.ai.service.RecommendationFeedbackService.*;
import com.petcare.platform.pet.repository.PetRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.*;
import static com.petcare.platform.ai.domain.RecommendationTracking.RankingMode.*;
import static com.petcare.platform.ai.service.PreferenceCalculator.DEFAULT_ALPHA;
import static com.petcare.platform.ai.service.RecommendationFeedbackService.Failure.*;
import static java.time.temporal.ChronoUnit.MICROS;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RecommendationFeedbackServiceTest {
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final UUID PET = UUID.randomUUID();
    private static final UUID REC = UUID.randomUUID();
    private static final UUID ID = UUID.randomUUID();
    private static final Instant SELECTED = Instant.parse("2026-12-18T03:00:00.123456Z");
    private static final Instant DEADLINE = SELECTED.plusSeconds(86400);
    private static final Weights SNAPSHOT = new Weights(BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO);
    private static final List<Criterion> PRICE = List.of(LOW_PRICE);

    private final RecommendationTrackingRepository tracking = mock(RecommendationTrackingRepository.class);
    private final RecommendationPreferenceRepository preferences = mock(RecommendationPreferenceRepository.class);
    private final RecommendationFeedbackRepository feedback = mock(RecommendationFeedbackRepository.class);
    private final PetRepository pets = mock(PetRepository.class);
    private final Clock clock = mock(Clock.class);
    private final Request request = mock(Request.class);
    private final Option option = mock(Option.class);
    private final RecommendationFeedbackService service = service(true);

    private RecommendationFeedbackService service(boolean enabled) {
        return new RecommendationFeedbackService(tracking, preferences, feedback, pets,
                new RecommendationProperties(enabled), clock);
    }

    @BeforeEach
    void fixture() {
        when(request.customerId()).thenReturn(CUSTOMER);
        when(request.petId()).thenReturn(PET);
        when(request.recommendationId()).thenReturn(REC);
        when(request.ranking()).thenReturn(new Ranking(ModelVersion.ADAPTIVE_V2, ADAPTIVE, null, SNAPSHOT, 17));
        when(tracking.findById(CUSTOMER, REC)).thenReturn(Optional.of(request));
        when(pets.lockActiveOwnedPet(CUSTOMER, PET)).thenReturn(Optional.of(PET));
        when(tracking.findForUpdate(CUSTOMER, REC)).thenReturn(Optional.of(request));
        when(tracking.findOption(CUSTOMER, REC, ID)).thenReturn(Optional.of(option));
        when(option.exposure()).thenReturn(new Exposure(1, 1, null, SELECTED));
        when(clock.instant()).thenReturn(SELECTED);
        when(preferences.getOrCreateForUpdate(CUSTOMER, PET)).thenReturn(profile(Weights.defaults(), 0));
        when(feedback.insertIfAbsent(any())).thenAnswer(c -> new InsertResult(c.getArgument(0), true));
        when(preferences.updateWeights(eq(CUSTOMER), eq(PET), anyLong(), any()))
                .thenAnswer(c -> profile(c.getArgument(3), c.<Long>getArgument(2) + 1));
    }

    @AfterEach
    void neverMutatesTracking() {
        verify(tracking, never()).save(any(), any());
        verify(tracking, never()).markOffered(any(), any(), any());
        verify(tracking, never()).markDisplayed(any(), any(), any());
        verify(tracking, never()).markSelected(any(), any(), any());
    }

    private RecommendationPreference profile(Weights weights, long count) {
        return new RecommendationPreference(CUSTOMER, PET, weights, count, SELECTED, SELECTED);
    }

    private FeedbackResult submit(Criterion... reasons) {
        return service.submitFeedback(CUSTOMER, REC, ID, List.of(reasons));
    }

    private static void rejected(Runnable call, Failure failure) {
        assertThatExceptionOfType(FeedbackException.class).isThrownBy(call::run)
                .extracting(FeedbackException::failure).isEqualTo(failure);
    }

    private void noLearning() {
        verifyNoInteractions(preferences);
        verify(feedback, never()).insertIfAbsent(any());
    }

    private static List<List<Criterion>> reasonSets() {
        return List.of(PRICE, List.of(SHORT_DURATION), List.of(FAMILIAR_SERVICE),
                List.of(LOW_PRICE, SHORT_DURATION), List.of(LOW_PRICE, FAMILIAR_SERVICE),
                List.of(SHORT_DURATION, FAMILIAR_SERVICE), List.of(Criterion.values()));
    }

    @ParameterizedTest
    @MethodSource("reasonSets")
    void canonicalInputDrivesOneUpdateInLockOrder(List<Criterion> reasons) {
        var input = new ArrayList<>(reasons.reversed());
        input.add(reasons.getFirst());
        var result = service.submitFeedback(CUSTOMER, REC, ID, input);
        input.clear();
        var after = PreferenceCalculator.update(Weights.defaults(), reasons, new BigDecimal("0.1"));
        var expected = new RecommendationFeedback(REC, ID, CUSTOMER, PET, reasons, DEFAULT_ALPHA,
                Weights.defaults(), after, 1, SELECTED);
        assertThat(result).isEqualTo(new FeedbackResult(expected, false));
        var order = inOrder(tracking, pets, feedback, preferences, clock);
        order.verify(tracking).findById(CUSTOMER, REC);
        order.verify(pets).lockActiveOwnedPet(CUSTOMER, PET);
        order.verify(tracking).findForUpdate(CUSTOMER, REC);
        order.verify(feedback).findByRecommendationId(CUSTOMER, REC);
        order.verify(tracking).findOption(CUSTOMER, REC, ID);
        order.verify(clock).instant();
        order.verify(preferences).getOrCreateForUpdate(CUSTOMER, PET);
        order.verify(clock).instant();
        order.verify(feedback).insertIfAbsent(expected);
        order.verify(preferences).updateWeights(CUSTOMER, PET, 0, after);
        verifyNoMoreInteractions(tracking, pets, feedback, preferences, clock);
    }

    @Test
    void invalidInputStopsBeforeLookup() {
        rejected(() -> service.submitFeedback(null, REC, ID, PRICE), INVALID_FEEDBACK);
        rejected(() -> service.submitFeedback(CUSTOMER, null, ID, PRICE), INVALID_FEEDBACK);
        rejected(() -> service.submitFeedback(CUSTOMER, REC, null, PRICE), INVALID_FEEDBACK);
        rejected(() -> service.submitFeedback(CUSTOMER, REC, ID, null), INVALID_FEEDBACK);
        rejected(this::submit, INVALID_FEEDBACK);
        rejected(() -> service.submitFeedback(CUSTOMER, REC, ID, Arrays.asList(LOW_PRICE, null)), INVALID_FEEDBACK);
        verifyNoInteractions(tracking, pets, preferences, feedback, clock);
    }

    @Test
    void unknownAndForeignRecommendationsHideEvenExistingFeedback() {
        when(feedback.findByRecommendationId(CUSTOMER, REC)).thenReturn(Optional.of(stored()));
        rejected(() -> service.submitFeedback(UUID.randomUUID(), REC, ID, PRICE), RECOMMENDATION_NOT_FOUND);
        rejected(() -> service.submitFeedback(CUSTOMER, UUID.randomUUID(), ID, PRICE), RECOMMENDATION_NOT_FOUND);
        verifyNoInteractions(pets, feedback, preferences);
    }

    @Test
    void foreignOrInactivePetBlocksRetriesBeforeReadingHistory() {
        when(pets.lockActiveOwnedPet(CUSTOMER, PET)).thenReturn(Optional.empty());
        rejected(() -> submit(LOW_PRICE), PET_UNAVAILABLE);
        verify(tracking, never()).findForUpdate(any(), any());
        verifyNoInteractions(feedback, preferences);
    }

    @Test
    void vanishedRequestOrChangedScopeAfterWaitingIsRejected() {
        var changed = mock(Request.class);
        when(changed.customerId()).thenReturn(CUSTOMER);
        when(changed.recommendationId()).thenReturn(REC);
        when(changed.petId()).thenReturn(UUID.randomUUID());
        when(tracking.findForUpdate(CUSTOMER, REC)).thenReturn(Optional.empty()).thenReturn(Optional.of(changed));
        rejected(() -> submit(LOW_PRICE), RECOMMENDATION_NOT_FOUND);
        rejected(() -> submit(LOW_PRICE), RECOMMENDATION_NOT_FOUND);
        verifyNoInteractions(feedback, preferences);
    }

    @Test
    void missingOrForeignOptionIsOutsideScope() {
        var foreign = UUID.randomUUID();
        when(tracking.findOption(CUSTOMER, UUID.randomUUID(), foreign)).thenReturn(Optional.of(option));
        rejected(() -> service.submitFeedback(CUSTOMER, REC, foreign, PRICE), OPTION_NOT_FOUND);
        rejected(() -> service.submitFeedback(CUSTOMER, REC, UUID.randomUUID(), PRICE), OPTION_NOT_FOUND);
        noLearning();
    }

    @Test
    void generatedOfferedOrDisplayedAloneCannotBeRatedEvenIfAnotherOptionWasChosen() {
        when(option.exposure()).thenReturn(new Exposure(1, null, null, null),
                new Exposure(1, 1, null, null), new Exposure(1, 1, SELECTED, null));
        for (int i = 0; i < 3; i++) rejected(() -> submit(LOW_PRICE), OPTION_NOT_SELECTED);
        noLearning();
    }

    @ParameterizedTest
    @CsvSource({"COLD_START,true", "ADAPTIVE,true", "EXPLICIT_PRIORITY,true",
            "MIXED_V1,false", "FEATURE_DISABLED,false", "INVALID_PROFILE,false"})
    void eligibilityComesFromLockedRanking(RankingMode mode, boolean allowed) {
        var model = mode == ADAPTIVE || mode == EXPLICIT_PRIORITY
                ? ModelVersion.ADAPTIVE_V2 : ModelVersion.KNOWLEDGE_BASED_V1;
        var ranking = new Ranking(model, mode, mode == EXPLICIT_PRIORITY ? LOW_PRICE : null, SNAPSHOT, 17);
        when(request.ranking()).thenReturn(ranking);
        if (!allowed) {
            rejected(() -> submit(SHORT_DURATION), FEEDBACK_NOT_ELIGIBLE);
            noLearning();
            return;
        }
        var latest = PreferenceCalculator.update(Weights.defaults(), List.of(Criterion.values()), DEFAULT_ALPHA);
        long count = 4_000_000_000L;
        when(preferences.getOrCreateForUpdate(CUSTOMER, PET)).thenReturn(profile(latest, count));
        var row = submit(SHORT_DURATION).feedback();
        assertThat(row.beforeWeights()).isEqualTo(latest);
        assertThat(row.reasons()).containsExactly(SHORT_DURATION);
        assertThat(row.afterWeights()).isEqualTo(PreferenceCalculator.update(latest, row.reasons(), DEFAULT_ALPHA));
        assertThat(row.profileRevision()).isEqualTo(count + 1);
        verify(preferences).updateWeights(CUSTOMER, PET, count, row.afterWeights());
    }

    @Test
    void applicationYamlDefaultsToDisabledAndRecognizesTheEnvironmentFlag() throws IOException {
        var env = new MockEnvironment();
        new YamlPropertySourceLoader().load("app", new ClassPathResource("application.yml"))
                .forEach(env.getPropertySources()::addLast);
        var prefix = "app.ai.recommendation";
        assertThat(Binder.get(env).bind(prefix, RecommendationProperties.class).get().adaptiveEnabled()).isFalse();
        env.setProperty("AI_RECOMMENDATION_V2_ENABLED", "true");
        assertThat(Binder.get(env).bind(prefix, RecommendationProperties.class).get().adaptiveEnabled()).isTrue();
    }

    @Test
    void disabledFlagRejectsNewLearning() {
        rejected(() -> service(false).submitFeedback(CUSTOMER, REC, ID, PRICE), ADAPTIVE_DISABLED);
        noLearning();
    }

    @Test
    void deadlineIsExclusiveAndAcceptanceUsesMicrosecondsAfterWaiting() {
        when(clock.instant()).thenReturn(SELECTED, DEADLINE.minusNanos(1));
        assertThat(submit(LOW_PRICE).feedback().createdAt()).isEqualTo(DEADLINE.minus(1, MICROS));
    }

    @Test
    void outsideWindowNeverInitializes() {
        when(clock.instant()).thenReturn(SELECTED.minus(1, MICROS), DEADLINE, DEADLINE.plus(1, MICROS));
        rejected(() -> submit(LOW_PRICE), FEEDBACK_NOT_ELIGIBLE);
        rejected(() -> submit(LOW_PRICE), FEEDBACK_EXPIRED);
        rejected(() -> submit(LOW_PRICE), FEEDBACK_EXPIRED);
        noLearning();
    }

    @Test
    void expiryWhileWaitingForProfileAbortsBeforeInsert() {
        when(clock.instant()).thenReturn(DEADLINE.minus(1, MICROS), DEADLINE);
        rejected(() -> submit(LOW_PRICE), FEEDBACK_EXPIRED);
        verify(preferences).getOrCreateForUpdate(CUSTOMER, PET);
        verifyNoMoreInteractions(preferences);
        verify(feedback, never()).insertIfAbsent(any());
    }

    private RecommendationFeedback stored() {
        return new RecommendationFeedback(REC, ID, CUSTOMER, PET, List.of(LOW_PRICE, SHORT_DURATION),
                new BigDecimal("0.5"), Weights.defaults(), SNAPSHOT, 3, SELECTED);
    }

    @Test
    void retryUsesOnlyOptionAndCanonicalReasonsAfterScopeChecks() {
        var original = stored();
        when(feedback.findByRecommendationId(CUSTOMER, REC)).thenReturn(Optional.of(original));
        when(clock.instant()).thenReturn(DEADLINE.plusSeconds(5));
        var disabled = service(false);
        for (var reasons : List.of(original.reasons(), original.reasons().reversed(),
                List.of(SHORT_DURATION, LOW_PRICE, LOW_PRICE))) {
            var retry = disabled.submitFeedback(CUSTOMER, REC, ID, reasons);
            assertThat(retry.duplicate()).isTrue();
            assertThat(retry.feedback()).isSameAs(original);
        }
        rejected(() -> disabled.submitFeedback(CUSTOMER, REC, ID, PRICE), FEEDBACK_CONFLICT);
        rejected(() -> disabled.submitFeedback(CUSTOMER, REC, UUID.randomUUID(), original.reasons()), FEEDBACK_CONFLICT);
        verify(pets, times(5)).lockActiveOwnedPet(CUSTOMER, PET);
        verify(tracking, times(5)).findForUpdate(CUSTOMER, REC);
        verifyNoInteractions(clock);
        noLearning();
    }

    @Test
    void wrongHistoryScopeNeverLeaksData() {
        var row = new RecommendationFeedback(REC, ID, CUSTOMER, UUID.randomUUID(), PRICE, DEFAULT_ALPHA,
                Weights.defaults(), SNAPSHOT, 1, SELECTED);
        when(feedback.findByRecommendationId(CUSTOMER, REC)).thenReturn(Optional.of(row));
        rejected(() -> submit(LOW_PRICE), RECOMMENDATION_NOT_FOUND);
        noLearning();
    }

    @Test
    void lateDuplicateUsesSameRetryRulesAndNeverUpdates() {
        var original = stored();
        when(preferences.getOrCreateForUpdate(CUSTOMER, PET)).thenReturn(profile(SNAPSHOT, 3));
        when(feedback.insertIfAbsent(any())).thenReturn(new InsertResult(original, false));
        assertThat(submit(SHORT_DURATION, LOW_PRICE, LOW_PRICE)).isEqualTo(new FeedbackResult(original, true));
        rejected(() -> submit(LOW_PRICE), FEEDBACK_CONFLICT);
        var other = UUID.randomUUID();
        when(tracking.findOption(CUSTOMER, REC, other)).thenReturn(Optional.of(option));
        rejected(() -> service.submitFeedback(CUSTOMER, REC, other, original.reasons()), FEEDBACK_CONFLICT);
        verify(preferences, never()).updateWeights(any(), any(), anyLong(), any());
    }

    @Test
    void failedInsertPropagatesAndStopsUpdate() {
        var error = new DataAccessResourceFailureException("Connection lost");
        when(feedback.insertIfAbsent(any())).thenThrow(error);
        assertThatThrownBy(() -> submit(LOW_PRICE)).isSameAs(error);
        verify(preferences, never()).updateWeights(any(), any(), anyLong(), any());
    }

    @Test
    void failedProfileUpdatePropagatesForRollback() {
        var error = new OptimisticLockingFailureException("Stale revision");
        doThrow(error).when(preferences).updateWeights(eq(CUSTOMER), eq(PET), eq(0L), any());
        assertThatThrownBy(() -> submit(LOW_PRICE)).isSameAs(error);
        verify(feedback).insertIfAbsent(any());
    }

    @Test
    void inconsistentUpdateCannotSucceed() {
        var expected = PreferenceCalculator.update(Weights.defaults(), PRICE, DEFAULT_ALPHA);
        doReturn(profile(expected, 2), profile(SNAPSHOT, 1))
                .when(preferences).updateWeights(CUSTOMER, PET, 0, expected);
        rejected(() -> submit(LOW_PRICE), FEEDBACK_UNAVAILABLE);
        rejected(() -> submit(LOW_PRICE), FEEDBACK_UNAVAILABLE);
    }
}
