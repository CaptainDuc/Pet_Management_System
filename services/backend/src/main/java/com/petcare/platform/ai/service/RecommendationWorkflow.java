package com.petcare.platform.ai.service;

import com.petcare.platform.ai.domain.RecommendationPreference.Weights;
import com.petcare.platform.ai.dto.Recommendation.*;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.RequestConflictException;
import com.petcare.platform.ai.repository.RecommendationTrackingRepository.Saved;
import com.petcare.platform.common.exception.ResourceNotFoundException;
import com.petcare.platform.pet.repository.PetRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.Comparator;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.petcare.platform.ai.domain.RecommendationTracking.ModelVersion.KNOWLEDGE_BASED_V1;
import static org.springframework.http.HttpStatus.*;

@Service
public class RecommendationWorkflow {
    private final RecommendationService services;
    private final RecommendationClient engine;
    private final RecommendationCore core;
    private final RecommendationTrackingService tracking;
    private final PetRepository pets;
    private final TransactionTemplate read;
    private final TransactionTemplate write;

    RecommendationWorkflow(RecommendationService services, RecommendationClient engine, RecommendationCore core,
                           RecommendationTrackingService tracking, PetRepository pets,
                           PlatformTransactionManager transactions) {
        this.services = services;
        this.engine = engine;
        this.core = core;
        this.tracking = tracking;
        this.pets = pets;
        read = new TransactionTemplate(transactions);
        read.setReadOnly(true);
        write = new TransactionTemplate(transactions);
    }

    private record Prepared(String petName, Saved existing, RecommendationService.Catalog legacy, RecommendationCore.Prepared tracked) {}

    @Transactional(propagation = Propagation.NEVER)
    public Response recommend(UUID customer, Request request) {
        try {
            var prepared = read.execute(status -> prepare(customer, request));
            if (prepared.existing != null) return response(prepared.existing, prepared.petName);
            if (prepared.tracked == null) return untrackedV1(request, prepared);

            var generation = core.generate(prepared.tracked);
            var input = generation.identity().input();
            var ranks = IntStream.rangeClosed(1, generation.plans().size()).boxed().toList();
            var saved = write.execute(status -> {
                // Ownership or activity can change while Python is running.
                if (pets.lockActiveOwnedPet(customer, input.petId()).isEmpty())
                    throw new ResourceNotFoundException("Pet", input.petId());
                return tracking.recordGeneratedAndOffered(generation, ranks);
            });
            return response(saved, prepared.petName);
        } catch (RequestConflictException conflict) {
            throw new ResponseStatusException(CONFLICT, "REQUEST_ID_CONFLICT");
        } catch (DataAccessException | TransactionException unavailable) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE, "RECOMMENDATION_UNAVAILABLE");
        }
    }

    private Prepared prepare(UUID customer, Request request) {
        var name = services.ownedPetName(customer, request.petId());
        // Pre-V47 clients could use sub-cent budgets. Never round a limit or promise retry for an untracked call.
        if (request.budget() != null && request.budget().stripTrailingZeros().scale() > 2) {
            if (request.requestId() != null || request.priority() != null)
                throw new ResponseStatusException(BAD_REQUEST, "INVALID_BUDGET_PRECISION");
            return new Prepared(name, null, services.catalog(customer, request), null);
        }
        RecommendationRequestIdentity identity;
        try {
            identity = RecommendationRequestIdentity.direct(customer, request.requestId(), request, request.priority());
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "INVALID_RECOMMENDATION");
        }
        var existing = tracking.findExisting(identity);
        if (existing.isPresent()) return new Prepared(name, existing.get(), null, null);
        return new Prepared(name, null, null, core.prepare(identity, request));
    }

    private Response untrackedV1(Request request, Prepared prepared) {
        var payload = new EngineRequest(request.serviceIds(), prepared.legacy.services(), prepared.legacy.history(),
                request.budget(), request.maxDurationMinutes() == null ? 210 : request.maxDurationMinutes(),
                KNOWLEDGE_BASED_V1.dbValue(), true, null);
        var result = engine.recommend(payload);
        RecommendationValidator.validate(payload, Weights.defaults(), result);
        var options = result.plans().stream().map(o -> new Option(o.serviceIds(), o.items(), o.totalPrice(),
                o.durationMinutes(), o.savings(), o.score(), o.scores(), o.reasons(), o.extraServices(), null)).toList();
        return new Response(result.modelVersion(), request.petId(), prepared.petName, prepared.legacy.needs(),
                result.baselinePrice(), result.baselineDurationMinutes(), request.budget(), payload.maxDurationMinutes(),
                result.candidateCount(), options, result.message());
    }

    private Response response(Saved saved, String petName) {
        var options = saved.options().stream().filter(o -> o.exposure().offeredRank() != null)
                .sorted(Comparator.comparingInt(o -> o.exposure().offeredRank())).toList();
        return core.response(saved.request(), options, petName);
    }
}
