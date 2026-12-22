package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.Recommendation.*;
import com.petcare.platform.common.exception.BusinessException;
import com.petcare.platform.common.exception.ResourceNotFoundException;
import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.pet.service.PetService;
import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.servicecatalog.service.CatalogService;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

import static com.petcare.platform.ai.domain.RecommendationTracking.ModelVersion.KNOWLEDGE_BASED_V1;

@Service
@RequiredArgsConstructor
public class RecommendationService {
    private final PetRepository pets;
    private final CareServiceRepository services;
    private final PetService petService;
    private final RecommendationClient engine;

    static boolean bookable(CareService s) {
        return s.isActive() && !s.isRequiresVeterinarian() && !ClinicFaq.isClinicalService(s.getName());
    }

    @Transactional(readOnly = true)
    public List<Item> needs() {
        return services.findAll().stream().filter(RecommendationService::bookable)
                .filter(s -> s.getIncludedServiceIds().isEmpty())
                .sorted(Comparator.comparing(CareService::getName).thenComparing(CareService::getId))
                .map(RecommendationService::item).toList();
    }

    String ownedPetName(UUID userId, UUID petId) {
        if (userId == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return pets.findByIdAndActiveTrue(petId).filter(p -> userId.equals(p.getOwnerId()))
                .orElseThrow(() -> new ResourceNotFoundException("Pet", petId)).getName();
    }

    record Catalog(List<Item> needs, List<CatalogItem> services, Set<UUID> history) {}

    // Materialize all lazy components before leaving the caller's read transaction.
    Catalog catalog(UUID userId, Request request) {
        if (new HashSet<>(request.serviceIds()).size() != request.serviceIds().size())
            throw new BusinessException("Mỗi nhu cầu chỉ được chọn một lần.");
        var catalog = services.findAll().stream().filter(RecommendationService::bookable)
                .collect(Collectors.toMap(CareService::getId, s -> s));
        var requested = request.serviceIds().stream().map(id -> {
            var service = catalog.get(id);
            if (service == null || !service.getIncludedServiceIds().isEmpty())
                throw new BusinessException("Nhu cầu không còn khả dụng. Hãy tải lại danh sách dịch vụ.");
            return item(service);
        }).sorted(Comparator.comparing(Item::id)).toList();
        CatalogService.validateSelection(request.serviceIds().stream().map(catalog::get).toList());
        var selection = request.selection();
        var excluded = selection.excludedServiceIds();
        if (!catalog.keySet().containsAll(excluded))
            throw new BusinessException("Dịch vụ cần loại trừ đã thay đổi. Bạn chọn lại nhé.");
        for (var id : request.serviceIds())
            if (!Collections.disjoint(CareService.expandCoverage(Set.of(id)), excluded))
                throw new BusinessException("Một dịch vụ vừa được yêu cầu vừa bị loại trừ. Bạn kiểm tra lại nhé.");
        var previous = petService.careHistory(userId, request.petId()).stream()
                .map(PetService.CareVisit::serviceId).collect(Collectors.toSet());
        // Keep the individual services for coverage and history. The engine only adds combos to the requested singles.
        var features = catalog.values().stream().filter(service -> {
            if (service.getIncludedServiceIds().isEmpty()) return true;
            if (selection.scope() == Scope.SINGLES || excluded.contains(service.getId())
                    || !Collections.disjoint(excluded, service.coveredServiceIds())) return false;
            return selection.scope() != Scope.EXACT || request.serviceIds().containsAll(service.performedComponents());
        }).sorted(Comparator.comparing(CareService::getId))
                .map(s -> {
                    var coverage = s.coveredServiceIds();
                    coverage.addAll(CareService.expandCoverage(Set.of(s.getId())));
                    coverage.remove(s.getId());
                    return new CatalogItem(s.getId(), s.getName(), s.getBasePrice(), s.getDurationMinutes(),
                            s.performedComponents(), coverage, s.conflictingServiceIds());
                }).toList();
        return new Catalog(requested, features, previous);
    }

    // Legacy V1 entry point for callers without diagnostics or tracking.
    @Transactional(readOnly = true)
    public Response recommend(UUID userId, Request request) {
        var name = ownedPetName(userId, request.petId());
        var catalog = catalog(userId, request);
        int minutes = request.maxDurationMinutes() == null ? 210 : request.maxDurationMinutes();
        var input = new EngineRequest(request.serviceIds(), catalog.services(), catalog.history(), request.budget(),
                minutes, KNOWLEDGE_BASED_V1.dbValue(), false, null);
        var result = engine.recommend(input);
        if (result == null || !input.modelVersion().equals(result.modelVersion()) || result.plans() == null
                || result.candidateCount() < 0 || result.plans().size() != Math.min(3, result.candidateCount())
                || result.baselinePrice() == null || result.baselinePrice().compareTo(price(catalog.needs())) != 0
                || result.baselineDurationMinutes() != duration(catalog.needs()) || result.message() == null)
            throw RecommendationClient.unavailable();

        var byId = catalog.services().stream().collect(Collectors.toMap(CatalogItem::id, s -> s));
        var options = new ArrayList<Option>();
        var seen = new HashSet<Set<UUID>>();
        for (var option : result.plans()) {
            if (option == null || option.serviceIds() == null || option.serviceIds().isEmpty()
                    || option.serviceIds().stream().anyMatch(id -> !byId.containsKey(id))
                    || new HashSet<>(option.serviceIds()).size() != option.serviceIds().size()
                    || !seen.add(Set.copyOf(option.serviceIds()))) throw RecommendationClient.unavailable();
            var plan = option.serviceIds().stream().map(byId::get).toList();
            if (RecommendationValidator.conflicts(plan, byId)) throw RecommendationClient.unavailable();
            var coverage = new HashSet<UUID>();
            for (var s : plan) {
                var covered = CareService.expandCoverage(s.includedServiceIds());
                covered.add(s.id());
                if (!Collections.disjoint(coverage, covered) || s.includedServiceIds().stream().anyMatch(id ->
                        !byId.containsKey(id) || !byId.get(id).includedServiceIds().isEmpty()))
                    throw RecommendationClient.unavailable();
                coverage.addAll(covered);
            }
            var items = plan.stream().map(RecommendationService::item).toList();
            var total = price(items);
            if (!coverage.containsAll(input.serviceIds())
                    || option.totalPrice() == null || option.totalPrice().compareTo(total) != 0
                    || option.durationMinutes() != duration(items) || option.durationMinutes() > minutes
                    || (input.budget() != null && total.compareTo(input.budget()) > 0)
                    || option.savings() == null || option.savings().compareTo(result.baselinePrice().subtract(total).max(BigDecimal.ZERO)) != 0
                    || option.score() == null || option.score().signum() < 0 || option.score().compareTo(BigDecimal.valueOf(100)) > 0
                    || option.scores() == null || option.reasons() == null || option.reasons().isEmpty() || option.extraServices() == null)
                throw RecommendationClient.unavailable();
            options.add(new Option(option.serviceIds(), items, total, option.durationMinutes(), option.savings(),
                    option.score(), option.scores(), option.reasons(), option.extraServices(), null));
        }
        return new Response(result.modelVersion(), request.petId(), name, catalog.needs(),
                price(catalog.needs()), duration(catalog.needs()), request.budget(), minutes,
                result.candidateCount(), options, result.message());
    }

    private static Item item(CareService s) { return new Item(s.getId(), s.getName(), s.getBasePrice(), s.getDurationMinutes()); }
    static Item item(CatalogItem s) { return new Item(s.id(), s.name(), s.price(), s.durationMinutes()); }
    static BigDecimal price(List<Item> plan) { return plan.stream().map(Item::price).reduce(BigDecimal.ZERO, BigDecimal::add); }
    static int duration(List<Item> plan) { return plan.stream().mapToInt(Item::durationMinutes).sum(); }
}
