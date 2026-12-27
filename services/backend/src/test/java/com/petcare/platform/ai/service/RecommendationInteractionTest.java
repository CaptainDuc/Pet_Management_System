package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationTracking.*;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.Change;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.Saved;
import com.petcare.platform.ai.service.RecommendationTrackingService.*;
import com.petcare.platform.pet.repository.PetRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.TimeZone;
import java.util.UUID;

import static com.petcare.platform.ai.domain.RecommendationPreference.Criterion.LOW_PRICE;
import static com.petcare.platform.ai.domain.RecommendationTracking.RankingMode.*;
import static com.petcare.platform.ai.repository.RecommendationTrackingRepository.Change.APPLIED;
import static com.petcare.platform.ai.repository.RecommendationTrackingRepository.Change.RETRY;
import static com.petcare.platform.ai.service.RecommendationTrackingService.EventType.*;
import static com.petcare.platform.ai.service.RecommendationTrackingService.InteractionFailure.*;
import static com.petcare.platform.ai.service.TrackingFixtures.*;
import static java.time.temporal.ChronoUnit.MICROS;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RecommendationInteractionTest {
    private static final UUID CUSTOMER = UUID.randomUUID();
    private static final UUID PET = UUID.randomUUID();
    private static final Instant SELECT = Instant.parse("2026-12-18T03:00:00.123456Z");
    private static final Instant DEADLINE = Instant.parse("2026-12-19T03:00:00.123456Z");
    private static final Instant DISPLAY = SELECT.plusSeconds(90);
    private final RecommendationTrackingRepository repository = mock(RecommendationTrackingRepository.class);
    private final PetRepository pets = mock(PetRepository.class);
    private final Clock clock = Clock.fixed(DEADLINE.plusSeconds(1), ZoneOffset.UTC);
    private final RecommendationTrackingService service = new RecommendationTrackingService(repository, pets, clock);
    private Request request;
    private Option offered;
    private UUID rec;
    private UUID id;

    @BeforeEach
    void fixture() {
        when(repository.save(any(), anyList())).thenAnswer(c -> new Saved(c.getArgument(0), c.getArgument(1), true));
        var generator = new RecommendationTrackingService(repository, pets, Clock.fixed(SELECT.minusSeconds(60), ZoneOffset.UTC));
        var saved = generator.recordGenerated(generation(identity(CUSTOMER, PET, "event", 200000, 90), 3));
        clearInvocations(repository);
        request = saved.request();
        rec = request.recommendationId();
        var generated = saved.options().getLast();
        id = generated.optionId();
        offered = withExposure(generated, new Exposure(3, 1, null, null));
        when(repository.findById(CUSTOMER, rec)).thenReturn(Optional.of(request));
        when(pets.lockActiveOwnedPet(CUSTOMER, PET)).thenReturn(Optional.of(PET));
        when(repository.findOption(CUSTOMER, rec, id)).thenReturn(Optional.of(offered));
    }

    private static Option withExposure(Option o, Exposure exposure) {
        return new Option(o.optionId(), o.recommendationId(), o.planId(), o.serviceIds(), o.itemsSnapshot(),
                exposure, o.totalPrice(), o.durationMinutes(), o.savings(), o.scores(), o.reasons(), o.extraServices());
    }

    private void readBack(Instant displayed, Instant selected) {
        var after = withExposure(offered, new Exposure(3, 1, displayed, selected));
        when(repository.findOption(CUSTOMER, rec, id)).thenReturn(Optional.of(offered)).thenReturn(Optional.of(after));
    }

    private void storedContext(Source source, Ranking ranking) {
        var r = new Request(rec, CUSTOMER, PET, null, request.requestKey(), request.callNo(), request.requestHash(),
                source, ranking, request.candidates(), request.engineSnapshot(), request.message(), request.generatedAt());
        when(repository.findById(CUSTOMER, rec)).thenReturn(Optional.of(r));
    }

    private Interaction display() { return service.recordDisplayed(CUSTOMER, rec, id); }
    private Interaction select() { return service.recordDirectSelection(CUSTOMER, rec, id); }

    private static void rejected(Runnable call, InteractionFailure failure) {
        assertThatExceptionOfType(InteractionException.class).isThrownBy(call::run)
                .extracting(InteractionException::failure).isEqualTo(failure);
    }

    private void noWrites() {
        verify(repository, never()).markDisplayed(any(), any(), any());
        verify(repository, never()).markSelected(any(), any(), any());
        verify(repository, never()).markOffered(any(), any(), any());
        verify(repository, never()).save(any(), any());
    }

    private void onlyEventCalls() {
        verify(repository, times(2)).findById(CUSTOMER, rec);
        verify(pets, times(2)).lockActiveOwnedPet(CUSTOMER, PET);
        verify(repository, times(4)).findOption(CUSTOMER, rec, id);
        verifyNoMoreInteractions(repository, pets);
    }

    @Test
    void displayAndRetryOnlyRecordFirstDisplay() {
        var snapshot = request.engineSnapshot();
        var items = offered.itemsSnapshot();
        readBack(DISPLAY, null);
        when(repository.markDisplayed(CUSTOMER, rec, id)).thenReturn(APPLIED, RETRY);

        assertThat(display()).isEqualTo(new Interaction(rec, id, DISPLAYED, DISPLAY, false, ADAPTIVE));
        var retry = display();
        assertThat(retry).isEqualTo(new Interaction(rec, id, DISPLAYED, DISPLAY, true, ADAPTIVE));
        assertThat(retry.feedbackDeadline()).isNull();
        assertThat(retry.feedbackWindowOpen(DISPLAY)).isFalse();
        assertThat(offered.exposure()).isEqualTo(new Exposure(3, 1, null, null));
        assertThat(request.engineSnapshot()).isEqualTo(snapshot);
        assertThat(offered.itemsSnapshot()).isEqualTo(items);
        verify(repository, times(2)).markDisplayed(CUSTOMER, rec, id);
        onlyEventCalls();
    }

    @Test
    void lateDisplayReadsDisplayTimeAndNeverSelectsAgain() {
        offered = withExposure(offered, new Exposure(3, 1, null, SELECT));
        readBack(DISPLAY, SELECT);
        when(repository.markDisplayed(CUSTOMER, rec, id)).thenReturn(APPLIED);
        assertThat(display().recordedAt()).isEqualTo(DISPLAY);
        verify(repository, never()).markSelected(any(), any(), any());
    }

    @Test
    void directSelectionWithoutDisplayAndExpiredRetryUseDatabaseTime() {
        readBack(null, SELECT);
        when(repository.markSelected(CUSTOMER, rec, id)).thenReturn(APPLIED, RETRY);

        var first = select();
        assertThat(first).isEqualTo(new Interaction(rec, id, SELECTED, SELECT, false, ADAPTIVE));
        assertThat(first.feedbackDeadline()).isEqualTo(DEADLINE);
        var retry = select();
        assertThat(retry).isEqualTo(new Interaction(rec, id, SELECTED, SELECT, true, ADAPTIVE));
        assertThat(retry.feedbackDeadline()).isEqualTo(first.feedbackDeadline());
        assertThat(retry.feedbackWindowOpen(clock.instant())).isFalse();
        verify(repository, times(2)).markSelected(CUSTOMER, rec, id);
        onlyEventCalls();
    }

    @Test
    void deadlineIsExclusiveToTheMicrosecond() {
        readBack(null, SELECT);
        when(repository.markSelected(CUSTOMER, rec, id)).thenReturn(APPLIED);
        var event = select();
        assertThat(event.feedbackWindowOpen(SELECT.minus(1, MICROS))).isFalse();
        assertThat(event.feedbackWindowOpen(SELECT)).isTrue();
        assertThat(event.feedbackWindowOpen(DEADLINE.minus(1, MICROS))).isTrue();
        assertThat(event.feedbackWindowOpen(DEADLINE)).isFalse();
        assertThat(event.feedbackWindowOpen(DEADLINE.plus(1, MICROS))).isFalse();
    }

    @Test
    @ResourceLock(Resources.TIME_ZONE)
    void deadlineAcrossDaylightSavingIsAlways24Hours() {
        var original = TimeZone.getDefault();
        try {
            var event = new Interaction(rec, id, SELECTED, Instant.parse("2026-03-07T18:00:00Z"), false, ADAPTIVE);
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            assertThat(event.feedbackDeadline()).isEqualTo(Instant.parse("2026-03-08T18:00:00Z"));
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
            assertThat(event.feedbackDeadline()).isEqualTo(Instant.parse("2026-03-08T18:00:00Z"));
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void unofferedOptionRejectsBothEventsBeforeWrite() {
        var generated = withExposure(offered, new Exposure(3, null, null, null));
        when(repository.findOption(CUSTOMER, rec, id)).thenReturn(Optional.of(generated));
        rejected(this::display, NOT_OFFERED);
        rejected(this::select, NOT_OFFERED);
        noWrites();
    }

    @Test
    void unknownAndForeignRecommendationsAreIndistinguishable() {
        var other = UUID.randomUUID();
        var missing = UUID.randomUUID();
        rejected(() -> service.recordDisplayed(CUSTOMER, missing, id), RECOMMENDATION_NOT_FOUND);
        rejected(() -> service.recordDirectSelection(CUSTOMER, missing, id), RECOMMENDATION_NOT_FOUND);
        rejected(() -> service.recordDisplayed(other, rec, id), RECOMMENDATION_NOT_FOUND);
        rejected(() -> service.recordDirectSelection(other, rec, id), RECOMMENDATION_NOT_FOUND);
        verify(repository, times(2)).findById(other, rec);
        verify(repository, times(2)).findById(CUSTOMER, missing);
        verifyNoMoreInteractions(repository, pets);
    }

    @Test
    void unknownOptionOtherRecommendationsOptionAndPlanIdCannotBeUsed() {
        var otherRec = UUID.randomUUID();
        var otherId = UUID.randomUUID();
        when(repository.findOption(CUSTOMER, otherRec, otherId)).thenReturn(Optional.of(
                new Option(otherId, otherRec, offered.planId(), offered.serviceIds(), offered.itemsSnapshot(),
                        offered.exposure(), offered.totalPrice(), offered.durationMinutes(), offered.savings(),
                        offered.scores(), offered.reasons(), offered.extraServices())));
        rejected(() -> service.recordDisplayed(CUSTOMER, rec, UUID.randomUUID()), OPTION_NOT_FOUND);
        rejected(() -> service.recordDisplayed(CUSTOMER, rec, otherId), OPTION_NOT_FOUND);
        rejected(() -> service.recordDirectSelection(CUSTOMER, rec, otherId), OPTION_NOT_FOUND);
        rejected(() -> service.recordDirectSelection(CUSTOMER, rec, offered.planId()), OPTION_NOT_FOUND);
        verify(repository, times(2)).findOption(CUSTOMER, rec, otherId);
        verify(repository).findOption(CUSTOMER, rec, offered.planId());
        noWrites();
    }

    @Test
    void missingInactiveOrForeignPetHasNoMatchingLockedRow() {
        when(pets.lockActiveOwnedPet(CUSTOMER, PET)).thenReturn(Optional.empty());
        rejected(this::display, PET_UNAVAILABLE);
        rejected(this::select, PET_UNAVAILABLE);
        verify(pets, times(2)).lockActiveOwnedPet(CUSTOMER, request.petId());
        verify(repository, never()).findOption(any(), any(), any());
        noWrites();
    }

    @Test
    void missingIdsFailBeforeLookup() {
        assertThatIllegalArgumentException().isThrownBy(() -> service.recordDisplayed(null, rec, id));
        assertThatIllegalArgumentException().isThrownBy(() -> service.recordDisplayed(CUSTOMER, null, id));
        assertThatIllegalArgumentException().isThrownBy(() -> service.recordDisplayed(CUSTOMER, rec, null));
        assertThatIllegalArgumentException().isThrownBy(() -> service.recordDirectSelection(null, rec, id));
        assertThatIllegalArgumentException().isThrownBy(() -> service.recordDirectSelection(CUSTOMER, null, id));
        assertThatIllegalArgumentException().isThrownBy(() -> service.recordDirectSelection(CUSTOMER, rec, null));
        verifyNoInteractions(repository, pets);
    }

    @ParameterizedTest
    @EnumSource(value = Source.class, names = {"CHAT_RULE", "CHAT_AGENT"})
    void storedChatSourceEvenWithoutConversationRequiresPlanButAllowsDisplay(Source source) {
        storedContext(source, request.ranking());
        rejected(this::select, WRONG_SELECTION_FLOW);
        noWrites();
        readBack(DISPLAY, null);
        when(repository.markDisplayed(CUSTOMER, rec, id)).thenReturn(APPLIED);
        assertThat(display().recordedAt()).isEqualTo(DISPLAY);
        verify(repository, never()).markSelected(any(), any(), any());
    }

    @ParameterizedTest
    @CsvSource({"COLD_START,true", "ADAPTIVE,true", "EXPLICIT_PRIORITY,true",
            "MIXED_V1,false", "FEATURE_DISABLED,false", "INVALID_PROFILE,false"})
    void storedRankingControlsOnlyLearning(RankingMode mode, boolean allows) {
        var version = mode == ADAPTIVE || mode == EXPLICIT_PRIORITY
                ? ModelVersion.ADAPTIVE_V2 : ModelVersion.KNOWLEDGE_BASED_V1;
        storedContext(Source.DIRECT, new Ranking(version, mode, mode == EXPLICIT_PRIORITY ? LOW_PRICE : null,
                request.ranking().weights(), 0));
        readBack(null, SELECT);
        when(repository.markSelected(CUSTOMER, rec, id)).thenReturn(APPLIED);
        var event = select();
        assertThat(event.duplicate()).isFalse();
        assertThat(event.rankingMode()).isEqualTo(mode);
        assertThat(event.rankingAllowsFeedback()).isEqualTo(allows);
        assertThat(event.feedbackDeadline()).isEqualTo(DEADLINE);
        verify(repository).markSelected(CUSTOMER, rec, id);
    }

    @ParameterizedTest
    @CsvSource({"CONFLICT,CONFLICT", "NOT_FOUND,OPTION_NOT_FOUND", "NOT_OFFERED,NOT_OFFERED"})
    void repositoryRejectionIncludingAnotherSelectionIsPreserved(Change change, InteractionFailure failure) {
        when(repository.markSelected(CUSTOMER, rec, id)).thenReturn(change);
        rejected(this::select, failure);
        verify(repository).findOption(CUSTOMER, rec, id);
        verify(repository, never()).markDisplayed(any(), any(), any());
    }

    @Test
    void missingReadbackNeverInventsAnEventTime() {
        when(repository.markSelected(CUSTOMER, rec, id)).thenReturn(RETRY);
        assertThatIllegalStateException().isThrownBy(this::select).withMessage("Recorded timestamp missing");
        when(repository.markDisplayed(CUSTOMER, rec, id)).thenReturn(APPLIED);
        when(repository.findOption(CUSTOMER, rec, id)).thenReturn(Optional.of(offered)).thenReturn(Optional.empty());
        assertThatIllegalStateException().isThrownBy(this::display).withMessage("Recorded option missing");
    }

    @Test
    void dataAccessFailureIsNotAClientConflict() {
        var failure = new DataAccessResourceFailureException("Connection lost");
        when(repository.markSelected(CUSTOMER, rec, id)).thenThrow(failure);
        assertThatThrownBy(this::select).isSameAs(failure);
    }
}
