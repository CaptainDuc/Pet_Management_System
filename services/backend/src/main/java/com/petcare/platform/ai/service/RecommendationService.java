package com.petcare.platform.ai.service;

import com.petcare.platform.ai.dto.Recommendation.*;
import com.petcare.platform.common.exception.BusinessException;
import com.petcare.platform.common.exception.ResourceNotFoundException;
import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.pet.service.PetService;
import com.petcare.platform.servicecatalog.domain.CareService;
import com.petcare.platform.servicecatalog.repository.CareServiceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RecommendationService {
    private final PetRepository pets;
    private final CareServiceRepository services;
    private final PetService petService;
    private final RecommendationClient engine;

    private static boolean bookable(CareService s) {
        return s.isActive() && !s.isRequiresVeterinarian() && !ClinicFaq.isClinicalService(s.getName());
    }

    @Transactional(readOnly = true)
    public List<Item> needs() {
        return services.findAll().stream().filter(RecommendationService::bookable)
                .filter(s -> s.getIncludedServiceIds().isEmpty())
                .sorted(Comparator.comparing(CareService::getName).thenComparing(CareService::getId))
                .map(RecommendationService::item).toList();
    }

    @Transactional(readOnly = true)
    public Response recommend(UUID userId, Request request) {
        if (userId == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var pet = pets.findByIdAndActiveTrue(request.petId())
                .filter(p -> userId.equals(p.getOwnerId()))
                .orElseThrow(() -> new ResourceNotFoundException("Pet", request.petId()));
        if (new HashSet<>(request.serviceIds()).size() != request.serviceIds().size())
            throw new BusinessException("Mỗi nhu cầu chỉ được chọn một lần.");
        var catalog = services.findAll().stream().filter(RecommendationService::bookable)
                .collect(Collectors.toMap(CareService::getId, s -> s));
        var requested = request.serviceIds().stream().map(id -> {
            var service = catalog.get(id);
            if (service == null || !service.getIncludedServiceIds().isEmpty())
                throw new BusinessException("Nhu cầu không còn khả dụng. Hãy tải lại danh sách dịch vụ.");
            return service;
        }).sorted(Comparator.comparing(CareService::getId)).toList();
        int maxMinutes = request.maxDurationMinutes() == null ? 210 : request.maxDurationMinutes();
        var previous = petService.careHistory(userId, pet.getId()).stream()
                .map(PetService.CareVisit::serviceId).collect(Collectors.toSet());
        var features = catalog.values().stream().sorted(Comparator.comparing(CareService::getId))
                .map(s -> {
                    var coverage = s.coveredServiceIds();
                    coverage.addAll(CareService.expandCoverage(Set.of(s.getId())));
                    coverage.remove(s.getId());
                    return new CatalogItem(s.getId(), s.getName(), s.getBasePrice(), s.getDurationMinutes(),
                            Set.copyOf(s.getIncludedServiceIds()), coverage);
                }).toList();
        var result = engine.recommend(new EngineRequest(request.serviceIds(), features, previous, request.budget(), maxMinutes));
        validate(result, catalog, requested, request.budget(), maxMinutes);
        var options = result.recommendations().stream().map(o -> new Option(o.serviceIds(),
                o.serviceIds().stream().map(catalog::get).map(RecommendationService::item).toList(),
                o.totalPrice(), o.durationMinutes(), o.savings(), o.score(), o.scores(), o.reasons(), o.extraServices())).toList();
        return new Response(result.modelVersion(), pet.getId(), pet.getName(), requested.stream().map(RecommendationService::item).toList(),
                price(requested), duration(requested), request.budget(), maxMinutes,
                result.candidateCount(), options, result.message());
    }

    // The remote model selects and ranks; the core still owns catalogue and booking constraints.
    private static void validate(EngineResponse result, Map<UUID, CareService> catalog,
                                 List<CareService> requested, BigDecimal budget, int maxMinutes) {
        if (result == null || !"knowledge-based-v1".equals(result.modelVersion()) || result.recommendations() == null
                || result.candidateCount() < 0 || result.recommendations().size() != Math.min(3, result.candidateCount())
                || result.baselinePrice() == null || result.baselinePrice().compareTo(price(requested)) != 0
                || result.baselineDurationMinutes() != duration(requested) || result.message() == null)
            throw RecommendationClient.unavailable();
        var seen = new HashSet<Set<UUID>>();
        for (var option : result.recommendations()) {
            if (option == null || option.serviceIds() == null || option.serviceIds().isEmpty()
                    || option.serviceIds().stream().anyMatch(Objects::isNull)
                    || new HashSet<>(option.serviceIds()).size() != option.serviceIds().size()
                    || !seen.add(Set.copyOf(option.serviceIds())) || option.serviceIds().stream().anyMatch(id -> !catalog.containsKey(id)))
                throw RecommendationClient.unavailable();
            var plan = option.serviceIds().stream().map(catalog::get).toList();
            var coverage = new HashSet<UUID>();
            for (var s : plan) {
                var covered = new HashSet<>(s.coveredServiceIds()); covered.add(s.getId());
                if (!Collections.disjoint(coverage, covered) || s.getIncludedServiceIds().stream().anyMatch(id ->
                        !catalog.containsKey(id) || !catalog.get(id).getIncludedServiceIds().isEmpty()))
                    throw RecommendationClient.unavailable();
                coverage.addAll(covered);
            }
            BigDecimal total = price(plan);
            if (requested.stream().anyMatch(s -> !coverage.contains(s.getId()))
                    || option.totalPrice() == null || option.totalPrice().compareTo(total) != 0
                    || option.durationMinutes() != duration(plan) || option.durationMinutes() > maxMinutes
                    || (budget != null && total.compareTo(budget) > 0)
                    || option.savings() == null || option.savings().compareTo(price(requested).subtract(total).max(BigDecimal.ZERO)) != 0
                    || !Double.isFinite(option.score()) || option.score() < 0 || option.score() > 100
                    || option.scores() == null || option.reasons() == null || option.reasons().isEmpty() || option.extraServices() == null)
                throw RecommendationClient.unavailable();
        }
    }

    private static Item item(CareService s) { return new Item(s.getId(), s.getName(), s.getBasePrice(), s.getDurationMinutes()); }
    private static BigDecimal price(List<CareService> plan) { return plan.stream().map(CareService::getBasePrice).reduce(BigDecimal.ZERO, BigDecimal::add); }
    private static int duration(List<CareService> plan) { return plan.stream().mapToInt(CareService::getDurationMinutes).sum(); }
}
