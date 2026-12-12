package com.petcare.platform.ai.service;

import com.petcare.platform.common.exception.BusinessException;
import com.petcare.platform.pet.repository.PetRepository;
import com.petcare.platform.shop.ShopOrders;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ProductRecommendationService {
    private final JdbcClient db;
    private final PetRepository pets;
    private final ShopOrders orders;
    private final RecommendationClient engine;

    public record Request(@NotNull UUID petId, @Positive @Max(1000000000) long budget,
                          @Size(max=3) Set<@NotNull UUID> categoryIds, UUID bookingId) {}
    public record Pet(String species, BigDecimal weight, List<String> allergies) {}
    public record Candidate(UUID variantId, UUID categoryId, String category, String species, String label,
                            BigDecimal minWeightKg, BigDecimal maxWeightKg, List<String> allergenTags,
                            long price, boolean available) {}
    public record Input(Pet pet, long budget, Set<UUID> categoryIds, Set<UUID> bookingServiceIds,
                        Map<UUID,String> serviceNames, List<Candidate> catalog) {}
    public record Plan(List<UUID> variantIds, long totalPrice, double score, List<String> reasons) {}
    public record Result(String modelVersion, List<Plan> recommendations, String message) {}

    private static List<String> tags(String raw) {
        if (raw==null) return List.of();
        return Arrays.stream(raw.split("[,;/\\n]")).map(String::strip).filter(t -> !t.isEmpty()).distinct().toList();
    }

    public Result recommend(UUID customer, Request request) {
        orders.checkContext(customer,request.petId(),request.bookingId());
        var profile = pets.findByIdAndActiveTrue(request.petId()).filter(p -> customer.equals(p.getOwnerId()))
                .orElseThrow(() -> new BusinessException("Hồ sơ bé không khả dụng."));
        if ((profile.getAllergies()==null || profile.getAllergies().isBlank()) && profile.getNotes()!=null
                && profile.getNotes().toLowerCase(Locale.ROOT).contains("dị ứng"))
            throw new BusinessException("Ghi chú của bé có nhắc đến dị ứng. Hãy cập nhật ô Dị ứng trong hồ sơ trước khi xem gợi ý.");
        var pet = new Pet(profile.getSpecies(),profile.getWeight(),tags(profile.getAllergies()));
        Map<UUID,String> context = new HashMap<>();
        if (request.bookingId()!=null) {
            db.sql("""
                    select distinct s.id,s.name from booking_items i join services s on s.id=i.service_id
                    where i.booking_id=? and i.status not in ('CANCELLED','NO_SHOW')
                    """).param(request.bookingId()).query((rs,n) -> Map.entry(rs.getObject(1,UUID.class),rs.getString(2)))
                    .list().forEach(e -> context.put(e.getKey(),e.getValue()));
        }
        var catalog = db.sql("""
                select v.*,p.category_id,c.code,p.species,p.allergen_tags from product_variants v
                join products p on p.id=v.product_id join product_categories c on c.id=p.category_id
                where v.is_active and p.is_active and v.is_available and v.price<=?
                """).param(request.budget()).query((rs,n) -> new Candidate(rs.getObject("id",UUID.class),
                rs.getObject("category_id",UUID.class),rs.getString("code"),rs.getString("species"),
                rs.getString("label"),rs.getBigDecimal("min_weight_kg"),rs.getBigDecimal("max_weight_kg"),
                tags(rs.getString("allergen_tags")),rs.getLong("price"),rs.getBoolean("is_available"))).list();

        Set<UUID> categories = request.categoryIds()==null ? Set.of() : request.categoryIds();
        Result result = engine.products(new Input(pet,request.budget(),categories,context.keySet(),context,catalog));
        if (!"products-v1".equals(result.modelVersion()) || result.recommendations()==null
                || result.recommendations().size()>3) throw RecommendationClient.unavailable();
        var index = catalog.stream().collect(Collectors.toMap(Candidate::variantId,v -> v));
        for (Plan plan : result.recommendations()) {
            if (plan==null || plan.variantIds()==null || plan.variantIds().isEmpty() || plan.variantIds().size()>3
                    || plan.reasons()==null || plan.reasons().isEmpty()) throw RecommendationClient.unavailable();
            long total=0;
            var seen = new HashSet<UUID>();
            for (UUID id : plan.variantIds()) {
                Candidate v = index.get(id);
                if (v==null || !seen.add(v.categoryId()) || (!categories.isEmpty() && !categories.contains(v.categoryId()))
                        || !Set.of("BOTH",pet.species()).contains(v.species())) throw RecommendationClient.unavailable();
                if ("CLOTHING".equals(v.category()) && (pet.weight()==null || pet.weight().signum()<=0
                        || v.minWeightKg()==null || v.maxWeightKg()==null
                        || pet.weight().compareTo(v.minWeightKg())<0 || pet.weight().compareTo(v.maxWeightKg())>0))
                    throw RecommendationClient.unavailable();
                total+=v.price();
            }
            if (total!=plan.totalPrice() || total>request.budget()) throw RecommendationClient.unavailable();
        }
        return result;
    }
}
